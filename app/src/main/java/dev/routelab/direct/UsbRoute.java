package dev.routelab.direct;

import android.app.PendingIntent;
import android.content.*;
import android.hardware.usb.*;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

/** Lends the audio interfaces of one user-authorized DAC to one renderer at a time. */
final class UsbRoute implements Closeable {
    static final int ID=Integer.MAX_VALUE-1;
    static final String NAME="Route Player USB";
    static final String ACTION="dev.routelab.direct.USB_PERMISSION";
    private final Context context;
    private final UsbManager manager;
    private final Handler main;
    private final ExecutorService audit=Executors.newSingleThreadExecutor();
    private final Runnable ready,detached,changed;
    private final SharedPreferences models;
    private volatile UsbDevice device;
    private volatile LocalServerSocket server;
    private volatile String address;
    private String request;
    private boolean known,settling,declined;
    private static final String TOKEN="request";
    boolean familiar(){return known;}
    boolean awaitingPermission(){return request!=null;}
    private boolean same(UsbDevice d){
        UsbDevice current=device;
        return current!=null && current.equals(d) && current.getVendorId()==d.getVendorId()
                && current.getProductId()==d.getProductId();
    }
    boolean armed,checking,validated;
    String problem="",autoServer="";
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(!armed)return;
            if(ACTION.equals(i.getAction())){
                // A late result must never authorize or reject the next attachment.
                if(request==null || !request.equals(i.getStringExtra(TOKEN)))return;
                request=null;
                declined=true;
                scan(); // Re-enumerate and ask Android for the actual permission.
            }else if(UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())){
                UsbDevice lost=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if(same(lost))removed();
                schedule(350);
            }else if(UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(i.getAction())){
                schedule(250);
            }
        }
    };
    UsbRoute(Context c,Handler h,Runnable ready,Runnable lost,Runnable changed) {
        context=c;main=h;this.ready=ready;detached=lost;this.changed=changed;
        models=c.getSharedPreferences("usb-models",Context.MODE_PRIVATE);
        manager=c.getSystemService(UsbManager.class);
        IntentFilter filter=new IntentFilter(ACTION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        if(Build.VERSION.SDK_INT>=33)c.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerLegacy(c,filter);
    }
    // API 26–32 have no non-exported flag. Limit the callback to our signing key.
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerLegacy(Context c,IntentFilter filter){
        c.registerReceiver(receiver,filter,"dev.routelab.direct.USB_RESULT",main);
    }
    void event(String text){
        Log.i("UsbPcm",text);
        final String record=System.currentTimeMillis()+" "+text+"\n";
        if(audit.isShutdown())return;
        try{
            audit.execute(()->{
                File dir=context.getExternalFilesDir(null);
                if(dir==null)return;
                File file=new File(dir,"usb-events.log");
                if(file.length()>1024*1024)file.renameTo(new File(dir,"usb-old.log"));
                try(FileOutputStream out=new FileOutputStream(file,true)){
                    out.write(record.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }catch(IOException ignored){}
            });
        }catch(java.util.concurrent.RejectedExecutionException ignored){}
    }
    int route(){return armed && server!=null && (checking || validated)?ID:0;}
    String port(){return address;}
    private final Runnable poll=this::scan;
    void arm(String ip){
        if(armed)return;
        armed=true;problem="";autoServer=ip;
        event("ARM v"+BuildConfig.VERSION_NAME);
        scan();
    }
    String productName(){
        UsbDevice d=device;
        if(d==null)return "";
        // Read the attached device. Different DACs can share the same USB IDs.
        String model=descriptor(d.getProductName()),maker=descriptor(d.getManufacturerName());
        if(model.isEmpty() || model.equalsIgnoreCase("USB DAC") || model.equalsIgnoreCase("USB Audio") ||
                model.equalsIgnoreCase("USB Audio Device")){
            return (maker.isEmpty()?"USB DAC":maker)+" · "+label();
        }
        if(maker.isEmpty() || model.toLowerCase(java.util.Locale.ROOT).contains(maker.toLowerCase(java.util.Locale.ROOT)))
            return model;
        return maker+" "+model;
    }
    private static String descriptor(String text){
        if(text==null)return "";
        String value=text.replace('\n',' ').replace('\r',' ').replace('\t',' ').trim();
        return value.equalsIgnoreCase("unknown") || value.equalsIgnoreCase("null")?"":value;
    }
    String label(){
        UsbDevice d=device;
        return d==null?"Waiting for USB DAC":String.format(java.util.Locale.US,"%04x:%04x",d.getVendorId(),d.getProductId());
    }
    private static boolean audioOutput(UsbInterface f){
        if(f.getInterfaceClass()!=UsbConstants.USB_CLASS_AUDIO || f.getInterfaceSubclass()!=2)return false;
        for(int i=0;i<f.getEndpointCount();i++){
            UsbEndpoint ep=f.getEndpoint(i);
            if(ep.getDirection()==UsbConstants.USB_DIR_OUT && ep.getType()==UsbConstants.USB_ENDPOINT_XFER_ISOC)return true;
        }
        return false;
    }
    private static boolean audioDevice(UsbDevice d){
        for(int i=0;i<d.getInterfaceCount();i++)if(audioOutput(d.getInterface(i)))return true;
        return false;
    }
    private void schedule(long delay){
        main.removeCallbacks(poll);
        if(armed)main.postDelayed(poll,delay);
    }
    // Some hosts report audio route changes before delivering the USB broadcasts.
    // Check the physical list after it settles, without polling throughout music.
    void recheckDevices(){
        if(armed && (checking || validated || !problem.isEmpty()))schedule(400);
    }
    void retry(){
        if(!armed || problem.isEmpty())return;
        problem="";declined=false;
        scan();
        changed.run();
    }
    private void removed(){
        event("DETACH "+label());
        clearDevice();
        detached.run();
    }
    private void clearDevice(){
        device=null;request=null;problem="";
        known=settling=declined=checking=validated=false;
        closeServer();
        EqSession.selectModel(context,"");
    }
    private void scan(){
        main.removeCallbacks(poll);
        if(!armed)return;
        if(manager==null){fail("USB host mode unavailable.");return;}
        try{
            UsbDevice match=null;
            int outputs=0;
            boolean present=false;
            for(UsbDevice d:manager.getDeviceList().values()){
                if(!audioDevice(d))continue;
                if(same(d))present=true;
                match=d;outputs++;
            }
            if(device!=null && !present)removed();
            if(device==null){
                if(outputs>1){
                    if(problem.isEmpty())fail("Connect only one USB audio output.");
                    schedule(1000);return;
                }
                if(!problem.isEmpty()){problem="";changed.run();}
                if(match==null){schedule(800);return;}
                device=match;
                known=models.getBoolean(label(),false);
                event("ATTACH "+label()+(known?" KNOWN":" NEW"));
                settling=true;
                changed.run();
            }
            if(checking || validated){
                if(!manager.hasPermission(device))fail("USB access expired. Tap Retry USB.");
                return;
            }
            // Model history is a UI preference only. A fresh grant is required
            // even for another unit with identical USB vendor and product IDs.
            if(manager.hasPermission(device)){
                if(problem.isEmpty() || declined){
                    request=null;problem="";declined=settling=false;
                    authorize();
                }
                return;
            }
            if(!problem.isEmpty())return;
            if(declined){fail("USB access declined. Tap Retry USB to allow access.");return;}
            if(request==null){
                // Give Android's default USB handler a chance to grant access first.
                if(settling){settling=false;schedule(1500);return;}
                request=UUID.randomUUID().toString();
                Intent intent=new Intent(ACTION).setPackage(context.getPackageName()).putExtra(TOKEN,request);
                PendingIntent p=PendingIntent.getBroadcast(context,37,intent,
                        PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_CANCEL_CURRENT);
                manager.requestPermission(device,p);
                changed.run();
            }
            schedule(1000);
        }catch(RuntimeException e){fail("Cannot request USB access. "+e.getClass().getSimpleName());}
    }
    void checked(){
        checking=false;validated=true;
        if(!known)models.edit().putBoolean(label(),true).apply();
        EqSession.selectModel(context,label());
    }
    private void authorize(){
        try{
            final String name="routelab-"+UUID.randomUUID();
            LocalServerSocket listener=new LocalServerSocket(name);
            final UsbDevice target=device;
            address=name;server=listener;
            new Thread(()->serve(listener,target),"USB audio lease").start();
            checking=true;
            event("AUTHORIZED");
            ready.run();
        }catch(IOException e){fail("USB renderer socket unavailable.");}
    }
    void fail(String why){
        problem=why;validated=checking=false;request=null;
        event("STOP "+why);
        closeServer();
        detached.run();
    }
    private void closeServer(){
        LocalServerSocket old=server;
        server=null;address=null;
        if(old!=null)try{old.close();}catch(IOException ignored){}
    }
    void off(){
        armed=false;autoServer="";
        main.removeCallbacks(poll);
        clearDevice();
    }
    @Override public void close(){
        off();
        context.unregisterReceiver(receiver);
        audit.shutdown();
    }
    private void serve(LocalServerSocket listener,UsbDevice target){
        while(listener==server){
            try(LocalSocket socket=listener.accept()){
                if(listener!=server || socket.getPeerCredentials().getUid()!=android.os.Process.myUid())continue;
                lease(socket,target);
            }catch(IOException|RuntimeException e){
                if(listener==server)event("HANDOFF "+e.getClass().getSimpleName());
            }
        }
    }
    private void lease(LocalSocket socket,UsbDevice d)throws IOException{
        OutputStream out=socket.getOutputStream();
        UsbInterface ac=null,as=null;
        if(device!=d || !manager.hasPermission(d)){out.write(2);return;}
        UsbDeviceConnection link=manager.openDevice(d);
        if(link==null){out.write(3);return;}
        boolean control=false,stream=false;
        try{
            byte[] raw=link.getRawDescriptors();
            if(raw==null || raw.length<27 || raw.length>65535){out.write(4);return;}
            try(ParcelFileDescriptor copy=ParcelFileDescriptor.fromFd(link.getFileDescriptor())){
                socket.setFileDescriptorsForSend(new FileDescriptor[]{copy.getFileDescriptor()});
                out.write(new byte[]{1});
                socket.setFileDescriptorsForSend(null);
            }
            out.write(new byte[]{(byte)raw.length,(byte)(raw.length>>8)});
            out.write(raw);out.flush();
            // The renderer selects an alternate using the raw descriptors. Check the
            // requested pair independently against Android before detaching any driver.
            socket.setSoTimeout(6000);
            DataInputStream in=new DataInputStream(socket.getInputStream());
            int config=in.read();
            if(config<0)return;
            int controlId=in.readUnsignedByte(),streamId=in.readUnsignedByte(),alt=in.readUnsignedByte();
            socket.setSoTimeout(0);
            for(int i=0;i<d.getConfigurationCount();i++){
                UsbConfiguration c=d.getConfiguration(i);
                if(c.getId()!=config)continue;
                boolean output=false;
                for(int j=0;j<c.getInterfaceCount();j++){
                    UsbInterface f=c.getInterface(j);
                    if(f.getInterfaceClass()!=UsbConstants.USB_CLASS_AUDIO)continue;
                    if(f.getId()==streamId && f.getAlternateSetting()==alt && audioOutput(f))output=true;
                    if(f.getAlternateSetting()!=0)continue;
                    if(f.getId()==controlId && f.getInterfaceSubclass()==1)ac=f;
                    if(f.getId()==streamId && f.getInterfaceSubclass()==2)as=f;
                }
                if(!output){out.write(7);return;}
                break;
            }
            if(ac==null || as==null || controlId==streamId || alt==0 || device!=d || !manager.hasPermission(d)){
                out.write(2);return;
            }
            control=link.claimInterface(ac,true);
            if(!control){out.write(5);return;}
            stream=link.claimInterface(as,true);
            if(!stream){out.write(6);return;}
            event("CLAIM audio="+controlId+","+streamId+" descriptorBytes="+raw.length);
            out.write(1);out.flush();
            // Worker holds the other end until it drains/cancels the URBs.
            EqSession.serve(context,socket,in,out);
        }finally{
            try {
                if(stream)link.releaseInterface(as);
                if(control)link.releaseInterface(ac);
            }finally{
                link.close();
                if(stream)event("RELEASE audio="+ac.getId()+","+as.getId());
            }
        }
    }
}

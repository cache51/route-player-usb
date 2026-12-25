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
    private final Runnable ready,detached;
    private volatile UsbDevice device;
    private volatile LocalServerSocket server;
    private volatile String address;
    private boolean asking;
    boolean armed,checking,validated;
    String problem="",autoServer="";
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(!armed || device==null)return;
            if(ACTION.equals(i.getAction()) && asking){
                asking=false;
                if(manager.hasPermission(device))authorize();
                else fail("USB access declined. Cancel USB and try again.");
            }else if(UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())){
                UsbDevice lost=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if(lost!=null && device.equals(lost))fail("DAC disconnected. Playback stopped.");
            }
        }
    };
    UsbRoute(Context c,Handler h,Runnable ready,Runnable lost) {
        context=c;main=h;this.ready=ready;detached=lost;
        manager=c.getSystemService(UsbManager.class);
        IntentFilter filter=new IntentFilter(ACTION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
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
        event("ARM v0.4.1");
        scan();
    }
    private void scan(){
        if(!armed || device!=null || !problem.isEmpty())return;
        if(manager==null){fail("USB host mode unavailable.");return;}
        try{
            UsbDevice match=null;
            for(UsbDevice d:manager.getDeviceList().values()){
                if(d.getVendorId()==0x20b1 && d.getProductId()==0x307c){
                    if(match!=null){fail("Connect only one matching DAC.");return;}
                    match=d;
                }
            }
            if(match==null){main.postDelayed(poll,700);return;}
            device=match;
            event("ATTACH 20b1:307c");
            if(manager.hasPermission(match)){authorize();return;}
            asking=true;
            PendingIntent p=PendingIntent.getBroadcast(context,37,new Intent(ACTION).setPackage(context.getPackageName()),
                    PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            manager.requestPermission(match,p);
        }catch(RuntimeException e){fail("Cannot request USB access. "+e.getClass().getSimpleName());}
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
    private void fail(String why){
        problem=why;validated=checking=asking=false;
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
        armed=checking=validated=asking=false;
        device=null;problem=autoServer="";
        main.removeCallbacks(poll);
        closeServer();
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
        for(int i=0;i<d.getInterfaceCount();i++){
            UsbInterface f=d.getInterface(i);
            if(f.getInterfaceClass()!=UsbConstants.USB_CLASS_AUDIO || f.getAlternateSetting()!=0)continue;
            if(f.getId()==0 && f.getInterfaceSubclass()==1)ac=f;
            if(f.getId()==1 && f.getInterfaceSubclass()==2)as=f;
        }
        if(ac==null || as==null || !manager.hasPermission(d)){out.write(2);return;}
        UsbDeviceConnection link=manager.openDevice(d);
        if(link==null){out.write(3);return;}
        boolean control=false,stream=false;
        try{
            byte[] raw=link.getRawDescriptors();
            if(raw==null || raw.length<27 || raw.length>4096){out.write(4);return;}
            control=link.claimInterface(ac,true);
            if(!control){out.write(5);return;}
            stream=link.claimInterface(as,true);
            if(!stream){out.write(6);return;}
            try(ParcelFileDescriptor copy=ParcelFileDescriptor.fromFd(link.getFileDescriptor())){
                socket.setFileDescriptorsForSend(new FileDescriptor[]{copy.getFileDescriptor()});
                out.write(new byte[]{1});
                socket.setFileDescriptorsForSend(null);
            }
            out.write(new byte[]{(byte)raw.length,(byte)(raw.length>>8)});
            out.write(raw);out.flush();
            event("CLAIM audio=0,1 descriptorBytes="+raw.length);
            // Worker holds the other end until it drains/cancels the URBs.
            socket.getInputStream().read();
        }finally{
            try {
                if(stream)link.releaseInterface(as);
                if(control)link.releaseInterface(ac);
            }finally{
                link.close();
                event("RELEASE audio=0,1");
            }
        }
    }
}

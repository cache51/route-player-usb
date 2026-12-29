package dev.routelab.direct;

import java.lang.Process;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.media.*;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.util.Log;
import java.io.*;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class Playback extends Service {
    static final boolean SONY=Build.MODEL.equals("NW-WM1ZM2") && Build.DISPLAY.equals("1.09.00")
            && Build.VERSION.SDK_INT==30 && android.os.Process.is64Bit() && Build.SUPPORTED_ABIS[0].equals("arm64-v8a");
    static final String ZONE=SONY?"Walkman Direct":"Route Player";
    static final int[] RATES={44100,48000,88200,96000,176400,192000,352800,384000};
    static String khz(int rate) {
        return rate%1000==0 ? String.valueOf(rate/1000) : String.format(Locale.US,"%.1f",rate/1000.0);
    }
    static final class Item {
        final String name, codec;
        final File path;
        final int rate,bits;
        final long length;
        Item(String name,File file,String[] info) {
            this.name=name;
            path=file;
            codec=info[1];
            rate=Integer.parseInt(info[2]);
            bits=Integer.parseInt(info[3]);
            length=Long.parseLong(info[4]);
        }
    }
    final class Local extends Binder {
        Playback get() { return Playback.this; }
    }
    final Handler main=new Handler(Looper.getMainLooper());
    final ExecutorService io=Executors.newSingleThreadExecutor();
    final String[] passed=new String[RATES.length];
    private AudioManager audio;
    private MediaSession session;
    private AudioFocusRequest focus;
    private PowerManager.WakeLock wake;
    private final SamsungUsbPlayback samsungPlayback=new SamsungUsbPlayback();
    private volatile Process child;
    private volatile int generation;
    private File cache;
    private boolean foreground, focused;
    private int wiredId;
    Runnable listener;
    Item item;
    boolean playing, loading, direct, testing;
    private int androidDevice;
    String sampleFormat="";
    UsbRoute usb;
    String usbRecord="",usbClass="";
    private UsbReceipt completed;
    // A proof belongs to exactly one completion, even if the same track is replayed.
    UsbReceipt receipt(){
        return usb.validated && !playing && !loading && usb.problem.isEmpty() &&
                completed!=null && completed.proof==proof ? completed : null;
    }
    boolean silentSource(){return item.path!=null && !item.path.equals(cache);}
    private void rememberUsb(String[] done,String digest){
        if(wiredId==UsbRoute.ID && !silentSource())
            completed=UsbReceipt.capture(proof,usbRecord,done,digest,item.rate,item.bits,item.length,containerBits);
    }
    private boolean usbBoot,nominalClock,fixedUsbRate;
    private Item beforeCheck;
    private long checkFrame;
    boolean shared;
    String zoneName(){return usb.armed?UsbRoute.NAME:ZONE;}
    boolean usbLive(){return direct && wiredId==UsbRoute.ID;}
    private String boundary(){return wiredId==UsbRoute.ID?"USB completion":SONY?"AudioTrack":"AAudio";}
    void enableUsb(String ip) {
        if(playing || receiver!=null || loading || testing)return;
        stopPlayback();
        proof=usbRecord="";
        message="Connect your USB DAC and allow access";
        lastTest="";
        usb.arm(ip);
        // Let the user configure this endpoint while the Mac still occupies USB-C.
        // acquire() refuses a stream unless the silent DAC check has passed.
        if(!ip.isEmpty() && !usbBoot && usb.problem.isEmpty())connect(ip);
        update();
    }
    private void usbLost(){
        // Retire only the renderer. The zone, control socket and user-selected
        // server stay alive, with no route back to the Android media mixer.
        if(receiver!=null)receiver.suspendOutput();
        cancel();
        if(usbBoot){item=beforeCheck;frame=checkFrame;usbBoot=false;}
        if(testing){testing=false;frame=0;}
        if(receiver!=null){
            frame=0;
            item=new Item(zoneName(),null,new String[]{"INFO","PCM","44100","16","0"});
        }
        networkPaused=false;
        completed=null;streamHash=null;
        proof=usbRecord=usbClass=sampleFormat=lastTest="";
        nominalClock=fixedUsbRate=false;
        outputRate=containerBits=0;
        message=usb.problem.isEmpty()?"Waiting for USB DAC":usb.problem;
        if(receiver!=null){
            if(focused)audio.abandonAudioFocusRequest(focus);
            focused=false;
            publish();
        }else{
            releasePlayback();
            session.setActive(false);
        }
        update();
    }
    private void usbCheck(){
        if(playing||loading){usb.fail("Player busy. Retry when playback stops.");return;}
        beforeCheck=item;checkFrame=frame;
        item=fixture(0);frame=0;usbBoot=true;
        play();
    }
    void disableUsb() {
        stopPlayback();
        usb.off();usbBoot=false;message=proof="";
        lastTest=getSharedPreferences("status",MODE_PRIVATE).getString(SONY?"last":"shared","");update();
    }
    private void configureUsb(ProcessBuilder builder,int route)throws IOException{
        if(route==UsbRoute.ID){
            String socket=usb.port();
            if(socket==null)throw new IOException("USB detached");
            builder.environment().put("ROUTE_PLAYER_PORT",socket);
            // Never process USB authorization checks or rate-test fixtures.
            if("stream".equals(builder.command().get(1)) || cache.getAbsolutePath().equals(builder.command().get(2)))
                builder.environment().put("ROUTE_PLAYER_EQ","1");
        }
    }
    private void recordUsb(String line) {
        if(line.startsWith("USBPROOF ") || line.startsWith("USBDSP "))usbRecord=line;
        if(line.startsWith("UACTRACE ")){
            usbClass=line.contains(" uac=2 ")?"UAC 2":line.contains(" uac=1 ")?"UAC 1":"";
            nominalClock=line.contains(" sync=2 ") || line.contains(" sync=3 ");
            fixedUsbRate=line.contains(" rateMode=fixed");
        }
        if(!line.startsWith("TIME "))usb.event(line);
    }
    private boolean usbProof(String[] done){
        if(wiredId!=UsbRoute.ID)return true;
        String[] stats=usbRecord.split(" ");
        return stats.length==7 && stats[1].equals(Integer.toString(item.rate)) &&
            stats[2].equals(done[1]) && (nominalClock==stats[4].equals("0")) && stats[6].matches("[a-f0-9]{64}");
    }
    private String usbInfo(){
        if(wiredId!=UsbRoute.ID || usbRecord.isEmpty())return "";
        String[] a=usbRecord.split(" ");
        if(a.length==7 && a[0].equals("USBDSP"))
            return "EQ used during this track · Processed USB output\n"+a[1]+" Hz · "+a[3]+" packets\nPayload SHA-256\n"+a[6]+"\n\n";
        return a.length!=7?"":(fixedUsbRate?"Fixed USB rate ":"USB clock ")+a[1]+" Hz · "+a[3]+" packets\n"+sampleFormat+" payload SHA-256\n"+a[6]+"\n\n";
    }
    boolean opened() { return direct || shared; }
    String routeLabel() {
        if (usb.armed) return usb.validated?"USB DAC":"USB setup";
        if (SONY) return wired()>0?"Wired":"Unplugged";
        if (!shared || androidDevice<=0) return "Android media";
        for(AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if(d.getId()!=androidDevice) continue;
            return switch(d.getType()) {
                case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker";
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES,AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired";
                case AudioDeviceInfo.TYPE_USB_DEVICE,AudioDeviceInfo.TYPE_USB_HEADSET,AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB audio";
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                     AudioDeviceInfo.TYPE_BLE_HEADSET,AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth";
                default -> "Android media";
            };
        }
        return "Android media";
    }
    private boolean acceptRoute(String[] parts) {
        if(parts[0].equals("USB")){
            int width=Integer.parseInt(parts[3]);
            if(wiredId!=UsbRoute.ID || usb.route()!=wiredId || Integer.parseInt(parts[4])!=wiredId ||
               Integer.parseInt(parts[2])!=item.rate || width<item.bits || (width!=16 && width!=24 && width!=32))return false;
            direct=true; shared=false;output=1;outputRate=item.rate;containerBits=width;sampleFormat="PCM"+width;
            return true;
        }
        if(usb.armed || wiredId==UsbRoute.ID)return false;
        boolean isDirect=parts[0].equals("OPEN");
        if (isDirect!=SONY || Integer.parseInt(parts[2])!=item.rate || wired()!=wiredId
                || Integer.parseInt(parts[4])!=wiredId || (!isDirect && parts.length<9)) return false;
        output=Integer.parseInt(parts[1]);
        outputRate=Integer.parseInt(parts[2]);
        containerBits=Integer.parseInt(parts[3]);
        androidDevice=isDirect?wiredId:Integer.parseInt(parts[7]);
        sampleFormat=isDirect?"PCM"+containerBits:parts[8];
        direct=isDirect;
        shared=!isDirect;
        return true;
    }
    int step, output, containerBits, outputRate, underruns;
    long frame;
    String proof="",message="",lastTest="";
    private static final String CHANNEL="wired";

    private final BroadcastReceiver noisy=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent i) {
            if(!usb.armed && AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction()) && (playing || receiver!=null))
                pause("Audio device disconnected.");
        }
    };
    private final AudioDeviceCallback devices=new AudioDeviceCallback() {
        @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
            for(AudioDeviceInfo d:removed) if(shared && androidDevice==d.getId()) {
                pause("Audio device disconnected.");return;
            }
            recheck();
        }
        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) { recheck(); }
    };

    // Integer.MAX_VALUE tells the native worker to use Android media policy.
    // It is never used as a physical device ID.
    int wired() {
        if(usb!=null && usb.armed)return usb.route();
        if(!SONY) return Integer.MAX_VALUE;
        for (AudioDeviceInfo d:audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS))
            if (d.getType()==AudioDeviceInfo.TYPE_WIRED_HEADPHONES || d.getType()==AudioDeviceInfo.TYPE_WIRED_HEADSET)
                return d.getId();
        return 0;
    }

    SlimClient receiver;
    boolean networkPaused;
    private Item previous;
    private long previousFrame;
    private String streamHash;
    private SlimClient.Server selected;
    SlimClient.Server serverType(){
        if(receiver!=null)return receiver.server;
        if(selected!=null)return selected;
        return getSharedPreferences("zone",MODE_PRIVATE).getBoolean("last_lms",false)
                ?SlimClient.Server.LMS:SlimClient.Server.ROON;
    }
    String server(SlimClient.Server type){
        return getSharedPreferences("zone",MODE_PRIVATE).getString(type.addressKey,"");
    }
    String server(){return receiver!=null?receiver.address():server(serverType());}
    void startReceiver(SlimClient.Server type,String ip,boolean arm){
        if(receiver!=null || loading || testing || usbBoot || (arm && playing))return;
        selected=type;
        if(arm)enableUsb(ip); else connect(ip);
    }
    void connect(String address) {
        if(loading || receiver!=null || testing || usbBoot)return;
        if(!usb.armed && wired()==0){message="Connect wired headphones first.";update();return;}
        if(playing)stopPlayback();
        previous=item;
        previousFrame=frame;
        frame=0;
        proof="";
        item=new Item(zoneName(),null,new String[]{"INFO","PCM","44100","16","0"});
        SlimClient.Server type=serverType();
        message="Connecting to "+type.title+"…";
        SharedPreferences prefs=getSharedPreferences("zone",MODE_PRIVATE);
        String pref=type.identityKey(usb.armed);
        String key=prefs.getString(pref,null);
        byte[] id=new byte[6];
        if(key==null) {
            new java.security.SecureRandom().nextBytes(id);
            id[0]=(byte)((id[0]&252)|2);
            prefs.edit().putString(pref,android.util.Base64.encodeToString(id,2)).apply();
        }else id=android.util.Base64.decode(key,2);
        Zone zone=new Zone();
        receiver=zone.client=new SlimClient(zone,address,id,getApplicationInfo().nativeLibraryDir+"/libwired.so",zoneName(),type);
        if(usb.armed && !usb.validated)receiver.suspendOutput();
        zone.address=address;
        publish();
        update();
        new Thread(receiver,type.label+" control").start();
    }
    private void disconnect(String text){
        SlimClient r=receiver;
        if(r==null)return;
        receiver=null;
        if(usb.armed)usb.event("DISCONNECT "+text);
        usb.autoServer="";
        r.close();
        if(usbBoot){
            // Losing the server during the check must not strand USB setup.
            beforeCheck=previous;checkFrame=previousFrame;
            publish();update();return;
        }
        item=previous;
        proof="";
        frame=previousFrame;
        playing=direct=shared=networkPaused=false;
        message=text;
        releasePlayback();
        session.setActive(false);
        update();
    }
    private final class Zone implements SlimClient.Host {
        SlimClient client;
        String address;
        // SlimClient serializes its stream workers. Capture the service generation
        // before posting, so a release from a retired worker cannot stop a new check.
        private int streamGeneration;
        private void applyStream(Runnable r){
            int token=streamGeneration;
            apply(()->{if(token==generation)r.run();});
        }
        private void apply(Runnable r){main.post(()->{if(receiver==client)r.run();});}
        @Override public void trace(String s){Log.i("ZoneCheck",s);if(usb.armed)usb.event("ZONE "+s);}
        @Override public void configure(ProcessBuilder b,int route)throws IOException{
            configureUsb(b,route);
            if(streamGeneration!=generation)throw new IOException("Output changed");
        }
        @Override public void status(String text){
            apply(()->{
                if(usb.armed)usb.event("STATE "+text);
                if(text.startsWith("Connected"))getSharedPreferences("zone",MODE_PRIVATE).edit()
                        .putString(client.server.addressKey,address)
                        .putBoolean("last_lms",client.server==SlimClient.Server.LMS).apply();
                if(!text.startsWith("Ready") || proof.isEmpty())message=text;
                update();
            });
        }
        @Override public void disconnected(String text){apply(()->disconnect(text));}
        @Override public int acquire(){
            int token=generation;
            java.util.concurrent.FutureTask<Integer> task=new java.util.concurrent.FutureTask<>(()->{
                if(token!=generation || receiver!=client || wired()==0 || (usb.armed && !usb.validated))return 0;
                streamGeneration=token;
                wiredId=wired();
                if(!focused)focused=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                if(!focused)return 0;
                playing=true; direct=shared=networkPaused=false;
                frame=0; proof=usbRecord=""; streamHash=null;
                message="Receiving audio…";
                publish();
                update();
                return wiredId;
            });
            main.post(task);
            try{return task.get(5,java.util.concurrent.TimeUnit.SECONDS);}
            catch(Exception e){task.cancel(false);return 0;}
        }
        @Override public void hold(int worker,boolean pause){
            android.os.Process.sendSignal(worker,pause?android.system.OsConstants.SIGUSR1:android.system.OsConstants.SIGUSR2);

        }
        @Override public void released(){
            applyStream(()->{
                if(focused)audio.abandonAudioFocusRequest(focus);
                focused=playing=direct=shared=networkPaused=false;
                if(proof.isEmpty())frame=0;
                publish();update();
            });
        }
        @Override public void event(String line){
            String[] a=line.split(" ");
            applyStream(()->{
                if(wiredId==UsbRoute.ID)recordUsb(line);
                switch(a[0]){
                    case "INFO" -> {item=new Item(zoneName(),null,a);frame=0;}
                    case "OPEN","SHARED","USB" -> {
                        if(!acceptRoute(a)){disconnect("Unexpected output route.");return;}
                        Log.i(usb.armed?"UsbCheck":SONY?"PcmCheck":"SharedCheck",line);
                        publish();
                    }
                    case "TIME" -> frame=Long.parseLong(a[1]);
                    case "HOLD","RESUMED" -> {networkPaused=a[0].equals("HOLD");mediaState();}
                    case "SHA256" -> streamHash=a[1];
                    case "DONE" -> {
                        int count=Integer.parseInt(a[4]);
                        message=count==0?"Stream complete":"Finished with "+count+" underruns";
                        if(!usbProof(a)){message="USB completion unverified";return;}
                        if(streamHash!=null){
                            proof=usbInfo()+client.server.label+" stream · "+a[1]+" frames · "+count+" underruns\n"+sampleFormat+" · "+boundary()+"\nSHA-256\n"+streamHash+"\n\n";
                            rememberUsb(a,streamHash);
                            Log.i(usb.armed?"UsbCheck":SONY?"PcmCheck":"SharedCheck","END "+item.rate+" "+line+" "+streamHash);
                        }
                    }
                }
                update();
            });
        }
    }

    private void recheck() {
        if(usb.armed)usb.recheckDevices();
        if(receiver!=null && !usb.armed && wired()==0){disconnect("Headphones disconnected.");return;}
        if (playing && wiredId!=wired()) pause("Headphone route changed.");
        else update();
    }

    static final String KEEP_USB_MUSIC="keep_usb_music";
    static boolean keepUsbPlaying(int change, int route, boolean enabled) {
        return enabled && route==UsbRoute.ID && change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK;
    }
    private void audioFocusChanged(int change) {
        if(!focused || !playing)return;
        boolean keep=keepUsbPlaying(change,wiredId,
                getSharedPreferences("zone",MODE_PRIVATE).getBoolean(KEEP_USB_MUSIC,true));
        String event="FOCUS "+change+(keep?" USB continues":"");
        Log.i("RouteFocus",event);
        if(usb.armed)usb.event(event);
        // Only a duckable alert may be ignored. Never change the USB samples,
        // release a previous interruption, or take focus from another player.
        if(keep)return;
        if(receiver==null || usbBoot){
            if(change<0)pause("Audio focus lost.");
            return;
        }
        switch(change){
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                 AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> receiver.holdForFocus(true);
            case AudioManager.AUDIOFOCUS_GAIN -> {
                if(!receiver.waitingForFocus())return;
                if(wired()!=wiredId || (usb.armed && !usb.validated)){
                    pause("Audio device disconnected.");
                    return;
                }
                receiver.holdForFocus(false);
            }
            case AudioManager.AUDIOFOCUS_LOSS -> receiver.interruptStream();
            default -> {return;}
        }
        update();
    }

    @Override public void onCreate() {
        super.onCreate();
        audio=getSystemService(AudioManager.class);
        usb=new UsbRoute(this,main,this::usbCheck,this::usbLost,this::update);
        cache=new File(getCacheDir(),"selected.audio");
        cache.delete();
        item=fixture(0);
        lastTest=getSharedPreferences("status",MODE_PRIVATE).getString(SONY?"last":"shared","");
        audio.registerAudioDeviceCallback(devices,main);
        IntentFilter routes=new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if(Build.VERSION.SDK_INT>=33) registerReceiver(noisy,routes,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy,routes);
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RoutePlayer:Wired");
        wake.setReferenceCounted(false);
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                // Ask for the callback so the per-player preference works even
                // when the output is outside Android's mixer.
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(this::audioFocusChanged,main).build();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL,"Audio playback",NotificationManager.IMPORTANCE_LOW));
        session=new MediaSession(this,"RoutePlayer");
        session.setCallback(new MediaSession.Callback(){
            @Override public void onPause(){
                if(receiver!=null && !usbBoot)receiver.interruptStream();
                else pause("");
            }
            @Override public void onStop(){ stopPlayback(); }
            @Override public void onPlay(){ if(!playing && !loading) play(); }
            @Override public void onSeekTo(long ms){ if(!testing) seek(ms*item.rate/1000); }
        },main);
    }

    @Override public IBinder onBind(Intent intent) { return new Local(); }
    @Override public int onStartCommand(Intent i,int flags,int startId) {
        if (i!=null && "stop".equals(i.getAction())) { stopPlayback(); stopSelf(startId); }
        return START_NOT_STICKY;
    }

    private void publish() {
        if (!playing && receiver==null) return;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,PlayerActivity.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Playback.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        Notification n=new Notification.Builder(this,CHANNEL)
                .setSmallIcon(R.drawable.status).setContentTitle(item.name).setContentIntent(open)
                .setContentText(receiver!=null && !opened()?receiver.server.label+" receiver · Stop to disconnect":khz(item.rate)+" kHz  ·  "+(usbLive()?"USB Direct":direct?"Wired direct":shared?"Android shared":"Checking route"))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0))
                .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,"Stop",stop).build())
                .setOngoing(true).setOnlyAlertOnce(true).build();
        if (!foreground) {
            startService(new Intent(this,Playback.class));
            startForeground(7,n);
            foreground=true;
            wake.acquire(24*60*60*1000L);
        } else startForeground(7,n);
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,item.name)
                .putLong(MediaMetadata.METADATA_KEY_DURATION,item.length*1000/item.rate).build());
        session.setActive(true);
        mediaState();
    }

    private void mediaState() {
        // Samsung can't see the native USB stream in Android's media mixer.
        // Tie the silent Android track to actual playback, never an idle zone.
        if("samsung".equalsIgnoreCase(Build.MANUFACTURER)){
            boolean active=foreground && focused && playing && !networkPaused &&
                    usbLive() && !usbBoot && !testing;
            String event=samsungPlayback.update(audio,active);
            if(event!=null)usb.event(event);
        }
        session.setPlaybackState(new PlaybackState.Builder().setActions(receiver!=null?PlaybackState.ACTION_STOP:PlaybackState.ACTION_PLAY |
                PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SEEK_TO)
                .setState(playing && !networkPaused?PlaybackState.STATE_PLAYING:PlaybackState.STATE_PAUSED,
                        frame*1000/item.rate,playing && !networkPaused?1f:0f).build());
    }

    private void releasePlayback() {
        if (focused) audio.abandonAudioFocusRequest(focus);
        focused=false;
        if (wake.isHeld()) wake.release();
        if (foreground) { stopForeground(true); foreground=false; stopSelf(); }
        mediaState();
    }

    private Item fixture(int idx) {
        int rate=RATES[idx];
        return new Item("Silent reference",new File(getCacheDir(),rate+".flac"),
                new String[]{"INFO","FLAC",""+rate,idx<2?"16":"24",""+(rate*4L)});
    }

    private void update(){ if (listener!=null) listener.run(); }
    private void cancel() {
        generation++;
        Process p=child;
        if (p!=null) p.destroy();
        playing=false;
        direct=shared=false;
        loading=false;
    }
    void pause(String why) {
        if(usbBoot){usb.fail(why.isEmpty()?"Silent check stopped.":why);return;}
        if(receiver!=null){disconnect(why);return;}
        if (!playing) return;
        if (testing) {
            testing=false;
            why=why.isEmpty()?"Rate test stopped.":why;
            frame=0;
        }
        cancel();
        message=why;
        releasePlayback();
        update();
    }
    void stopPlayback() {
        usb.autoServer="";
        if(usbBoot)pause("");
        if(receiver!=null){disconnect(receiver.server.label+" disconnected");return;}
        pause("");
        frame=0;
        session.setActive(false);
        update();
    }

    void seek(long target) {
        if (testing||loading||receiver!=null||usbBoot) return;
        boolean playAfter=playing;
        if (playing) cancel();
        frame=Math.min(item.length-1,Math.max(0,target));
        if (playAfter) play(); else {mediaState(); update();}
    }

    void demo() {
        if (loading || receiver!=null || usbBoot) return;
        if (playing) stopPlayback();
        java.util.Arrays.fill(passed,null);
        testing=true;
        step=0;
        underruns=0;
        frame=0;
        item=fixture(step);
        play();
    }

    void play() {
        if (loading||playing||(receiver!=null && !usbBoot)) return;
        wiredId=wired();
        if(usb.armed && !usb.validated && !usbBoot)return;
        usbRecord="";
        if (wiredId==0) { fail("Connect wired headphones first."); return; }
        if (!focused) focused=audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!focused) { fail("Audio is busy. Pause other playback first.");return; }
        if (frame>=item.length) frame=0;
        int token=++generation;
        playing=true;
        direct=shared=false;
        message="";
        Item selected=item;
        proof="";
        long from=frame;
        int route=wiredId;
        publish();
        update();
        io.execute(()-> {
            try {
                if (!selected.path.equals(cache)) {
                    try (InputStream in=getAssets().open(selected.rate+".flac");
                         FileOutputStream file=new FileOutputStream(selected.path)){
                        copy(in,file,token);
                    }
                }
                if (token!=generation) return;
                execute(token,selected.name,selected.path,"play",Long.toString(from),""+route);
            } catch (Exception e) { post(token,()->fail("Cannot start the audio renderer.")); }
        });
    }

    private void fail(String reason) {
        if(usb.armed)usb.event("FAIL "+reason);
        if(usbBoot && item.rate==44100 && reason.startsWith("DAC did not advertise") && usb.route()==UsbRoute.ID){
            // Only retry the silent preflight. A real track never changes rate.
            cancel();item=fixture(1);frame=0;play();return;
        }
        if(usbBoot){usb.fail(reason);return;}
        testing=false;
        cancel();
        releasePlayback();
        message=reason;
        update();
    }

    void select(Uri uri) {
        stopPlayback();
        int token=++generation;
        loading=true;
        message="";
        update();
        io.execute(()->{
            File tmp=new File(getCacheDir(),"loading.audio");
            try {
                String name="Local file";
                try (Cursor cursor=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if (cursor!=null && cursor.moveToFirst() && !cursor.isNull(0)) name=cursor.getString(0);
                }
                try(InputStream in=getContentResolver().openInputStream(uri);
                    FileOutputStream file=new FileOutputStream(tmp)) {
                    if (in==null) throw new IOException();
                    copy(in,file,token);
                }
                if (token==generation) execute(token,name,tmp,"inspect");
            } catch (Exception e) {
                tmp.delete();
                post(token,()->fail("Cannot read the file. Check available space and try a local file."));
            }
        });
    }

    private void copy(InputStream in,OutputStream out,int token) throws IOException {
        byte[] buffer=new byte[131072];
        int n;
        long total=0;
        while ((n=in.read(buffer))!=-1) {
            if (token!=generation) throw new InterruptedIOException();
            total+=n;
            if (total>2147483648L || (total%(8*1024*1024)<n && getCacheDir().getUsableSpace()<128L*1024*1024))
                throw new IOException("Cache limit");
            out.write(buffer,0,n);
        }
    }
    private void post(int token,Runnable action){main.post(()->{if(token==generation) action.run();});}

    private void execute(int token,String name,File file,String operation,String... args) throws Exception {
        boolean inspect=operation.equals("inspect");
        ProcessBuilder builder=new ProcessBuilder(getApplicationInfo().nativeLibraryDir+"/libwired.so",operation,file.getAbsolutePath());
        java.util.Collections.addAll(builder.command(),args);
        if(!inspect)configureUsb(builder,Integer.parseInt(args[1]));
        if(token!=generation)return;
        Process proc=builder.redirectErrorStream(true).start();
        child=proc;
        String error=null,digest=null;
        String[] metadata=null,done=null;
        try (BufferedReader reader=new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
            if (token!=generation) return;
            String line;
            while ((line=reader.readLine())!=null && token==generation) {
                String[] parts=line.split(" ");
                if(!inspect && wiredId==UsbRoute.ID){
                    String event=line;
                    if(!event.startsWith("TIME "))post(token,()->recordUsb(event));
                }
                switch(parts[0]) {
                    case "INFO" -> metadata=parts;
                    case "OPEN","SHARED","USB" -> {
                        post(token,()->{
                            if (!acceptRoute(parts)){fail("Unexpected output route.");return;}
                            Log.i(usb.armed?"UsbCheck":!SONY?"SharedCheck":testing?"DirectCheck":"PcmCheck",String.join(" ",parts));
                            publish();
                            update();
                        });
                    }
                    case "TIME" -> {
                        long at=Long.parseLong(parts[1]);
                        post(token,()->{ frame=at; update(); });
                    }
                    case "SHA256" -> digest=parts[1];
                    case "DONE" -> done=parts;
                    case "ERROR" -> error=line.substring(6);
                }
            }
            if (token!=generation) return;
            int result=proc.waitFor();
            String failure=error;
            if (failure!=null || result!=0 || metadata==null || (!inspect && (done==null || digest==null))) {
                if (inspect) file.delete();
                post(token,()->fail(failure!=null?failure:"Audio renderer closed unexpectedly."));
            } else if (inspect) {
                Item loaded=new Item(name,cache,metadata);
                if (!file.renameTo(cache)) throw new IOException();
                post(token,()->{
                    item=loaded;
                    proof="";
                    frame=0;
                    loading=false;
                    message="";
                    update();
                });
            } else {
                String[] completion=done;
                String hash=digest;
                post(token,()->finishTrack(completion,hash));
            }
        } finally {
            if (proc.isAlive()) {
                proc.destroy();
                if (!proc.waitFor(450,java.util.concurrent.TimeUnit.MILLISECONDS)) proc.destroyForcibly();
            }
            child=null;
        }
    }

    private static String silentHash(long bytes){
        try{
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
            byte[] zero=new byte[8192];
            for(;bytes>0;bytes-=zero.length)digest.update(zero,0,(int)Math.min(bytes,zero.length));
            StringBuilder hex=new StringBuilder();
            for(byte b:digest.digest())hex.append(String.format(Locale.US,"%02x",b&255));
            return hex.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }

    private void finishTrack(String[] completion,String hash) {
        if (!opened()) {fail("No active route confirmed.");return;}
        if(!usbProof(completion)){fail("USB completion unverified.");return;}
        playing=false;
        direct=shared=false;
        int count=Integer.parseInt(completion[4]);
        if(usbBoot){
            if(count!=0 || !completion[1].equals(Long.toString(item.length)) ||
                    !usbRecord.endsWith(" "+silentHash(item.length*containerBits/4)) ||
                    !hash.equals(silentHash(item.length*4))){
                fail("USB silence verification failed.");return;
            }
            usbBoot=false;usb.checked();
            lastTest=getSharedPreferences("status",MODE_PRIVATE).getString("usb-"+usb.label(),"");
            usb.event("SILENCE_OK "+usbRecord);
            item=beforeCheck;frame=checkFrame;proof=usbInfo();message="USB Direct ready · "+khz(outputRate)+" kHz checked";
            if(receiver!=null){
                if(focused)audio.abandonAudioFocusRequest(focus);
                focused=false;
                receiver.allowOutput();
                message="Ready · Play on "+zoneName();
                publish();update();return;
            }
            releasePlayback();session.setActive(false);update();
            if(!usb.autoServer.isEmpty())connect(usb.autoServer);
            return;
        }
        if (testing) {
            if (Long.parseLong(completion[1])!=item.length) {fail("Incomplete test file.");return;}
            Log.i(usb.armed?"UsbCheck":SONY?"DirectCheck":"SharedCheck","END "+item.rate+" "+String.join(" ",completion));
            underruns+=count;
            passed[step]=khz(outputRate)+" kHz   ·   "+sampleFormat+(usb.armed?"   ·   USB":SONY?"   ·   #"+output:"   ·   Shared");
            if (++step<RATES.length) {
                item=fixture(step);
                frame=0;
                play();
                return;
            }
            testing=false;
            lastTest=String.join("\n",passed)+"\nBuffer underruns    "+underruns;
            getSharedPreferences("status",MODE_PRIVATE).edit().putString(usb.armed?"usb-"+usb.label():SONY?"last":"shared",lastTest).apply();
            message="8 / 8 "+(usb.armed?"USB rates":SONY?"direct":"shared inputs")+"   ·   "+underruns+" underruns";
            frame=0;
            item=fixture(0);
        } else {
            proof=usbInfo()+"Local file · "+(Long.parseLong(completion[1])==item.length?"Full track":"Partial track")+" · "+completion[1]+" frames · "+count+" underruns\n"+sampleFormat+" · "+boundary()+"\nSHA-256\n"+hash+"\n\n";
            rememberUsb(completion,hash);
            Log.i(usb.armed?"UsbCheck":SONY?"PcmCheck":"SharedCheck","END "+item.rate+" "+String.join(" ",completion)+" "+hash);
            frame=item.length;
            message=count==0?"Playback complete":"Finished with "+count+" buffer underruns";
        }
        releasePlayback();
        session.setActive(false);
        update();
    }

    @Override public void onDestroy(){
        if(receiver!=null)disconnect("");
        cancel();
        releasePlayback();
        usb.close();
        unregisterReceiver(noisy);
        audio.unregisterAudioDeviceCallback(devices);
        session.release();
        io.shutdownNow();
        cache.delete();
        super.onDestroy();
    }
}

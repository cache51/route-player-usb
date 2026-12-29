package dev.routelab.direct;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.LocalSocket;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Saved working copies are separate from named presets. USB owns one local lease per track. */
final class EqSession {
    static final String PREFS="usb-eq", A="slot-a", B="slot-b";
    static volatile int liveRate;
    final Peq[] slots=new Peq[2];
    boolean enabled,match;
    int active;

    EqSession(SharedPreferences p) {
        active=p.getBoolean("b",false)?1:0;
        match=p.getBoolean("match",false);
        for(int i=0;i<2;i++){
            String s=p.getString(i==0?A:B,null);
            slots[i]=s==null?Peq.factory(5-i):Peq.restore(s);
        }
        enabled=p.getBoolean("enabled",false);
    }
    static final String BY_MODEL="eq_by_model";
    private static volatile String profile=PREFS;
    static void selectModel(Context c,String model){
        boolean separate=!model.isEmpty() && c.getSharedPreferences("zone",Context.MODE_PRIVATE)
                .getBoolean(BY_MODEL,false);
        profile=separate?PREFS+"-"+model:PREFS;
    }
    static SharedPreferences prefs(Context c){return c.getSharedPreferences(profile,Context.MODE_PRIVATE);}
    void save(SharedPreferences p){
        synchronized(EqSession.class){
            p.edit().putString(A,slots[0].stored()).putString(B,slots[1].stored())
                    .putBoolean("b",active==1).putBoolean("enabled",enabled).putBoolean("match",match).apply();
        }
    }
    Peq selected(){return slots[active];}
    Peq.Response response(int rate){
        Peq.Response r=new Peq.Response(selected(),rate);
        if(match)r.match(new Peq.Response(slots[1-active],rate));
        return r;
    }

    // Called on the existing app-private USB lease thread. The renderer requests
    // control only for music. A silent diagnostic closes without sending a rate.
    static void serve(Context context,LocalSocket socket,DataInputStream in,OutputStream out)throws IOException{
        int first=in.read();
        if(first<0)return;
        int rate=(first<<24)|(in.readUnsignedByte()<<16)|(in.readUnsignedByte()<<8)|in.readUnsignedByte();
        if(rate<44100 || rate>384000)throw new IOException("Invalid USB rate");
        SharedPreferences prefs=prefs(context);
        ExecutorService sender=Executors.newSingleThreadExecutor();
        AtomicBoolean pending=new AtomicBoolean();
        byte[][] sent=new byte[1][];
        SharedPreferences.OnSharedPreferenceChangeListener changed=(values,key)->{
            if(!pending.compareAndSet(false,true))return;
            try{
                sender.execute(()->{
                    pending.set(false);
                    try{
                        // Read one consistent preference revision even while a band is moving.
                        EqSession state;
                        synchronized(EqSession.class){
                            state=values.getBoolean("enabled",false)?new EqSession(values):null;
                        }
                        // No preset parsing, coefficient design or gain calculation in bypass.
                        byte[] frame=state==null?Peq.bypass():state.response(rate).packet(true);
                        if(!java.util.Arrays.equals(frame,sent[0])){
                            out.write(frame);sent[0]=frame;
                        }
                    }catch(IOException|RuntimeException invalid){
                        try{socket.shutdownOutput();}catch(IOException ignored){}
                    }
                });
            }catch(RejectedExecutionException closed){ /* lease ended */ }
        };
        try{
            liveRate=rate;
            prefs.registerOnSharedPreferenceChangeListener(changed);
            changed.onSharedPreferenceChanged(prefs,null);
            in.read(); // EOF releases the DAC, as before
        }finally{
            liveRate=0;
            prefs.unregisterOnSharedPreferenceChangeListener(changed);
            sender.shutdownNow();
        }
    }
}

package dev.routelab.direct;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.os.Build;
import android.os.IBinder;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.Locale;

public final class PlayerActivity extends Activity {
    private static final int GOLD=0xffefca8d, WHITE=0xfff5f3ee, BG=0xff101214, GREY=0xffadb5bb,
            MUTED=0xff23272b, GREEN=0xff80e2b6, INK=0xff211b13, ORANGE=0xffffa382;
    private static final int FILL=-1, WRAP=-2;
    private Playback player;
    private static final int REFERENCE=64;
    private UsbReceipt pendingReceipt;
    private SignalPathDialog pathDialog;
    private final SignalLight signalLight=new SignalLight();
    private android.net.Uri pending;
    private TextView eq, title, source, message, elapsed, total, test, choose, device, roon, usb, retry, hint;
    private Boolean eqEnabled;
    private Transport play,back,stop;
    private View leftGap,rightGap;
    private Meter meter;
    private SeekBar slider;
    private boolean dragging;
    private final ServiceConnection connection=new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder){
            player=((Playback.Local)binder).get();
            player.listener=PlayerActivity.this::render;
            player.usb.recheckDevices();
            if (pending!=null){ player.select(pending); pending=null; }
            render();
        }
        @Override public void onServiceDisconnected(ComponentName n){player=null;message.setText("Player disconnected");}
    };

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout panel(LinearLayout root,boolean row) {
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER);
        if(root!=null) root.addView(v,FILL,WRAP);
        return v;
    }
    private void gap(LinearLayout parent,int n){parent.addView(new View(this),dp(n),dp(n));}
    private TextView label(LinearLayout parent,String value,int size,int color,boolean medium) {
        TextView t=new TextView(this);
        t.setGravity(Gravity.CENTER);
        t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        parent.addView(t,parent.getOrientation()==LinearLayout.HORIZONTAL?WRAP:FILL,WRAP);
        return t;
    }
    private void button(View v,int fill,int radius) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(radius));
        v.setFocusable(true);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x35ffffff),bg,null));
    }
    private void expand(View v) { v.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP,1)); }

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        ScrollView scroller=new ScrollView(this);
        scroller.setFillViewport(true);
        LinearLayout body=panel(null,false);
        scroller.addView(body,FILL,WRAP);
        body.setPadding(dp(22),dp(8),dp(22),dp(18));
        LinearLayout header=panel(body,true);
        ImageView mark=new ImageView(this);
        mark.setImageResource(R.drawable.mark);
        header.addView(mark,dp(33),dp(33));
        gap(header,10);
        TextView brand=label(header,"ROUTE PLAYER",13,GOLD,true);
        brand.setLetterSpacing(.14f);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        expand(brand);
        eq=label(header,"EQ",14,GREY,true);
        eq.setMinWidth(dp(46));eq.setMinHeight(dp(42));
        eq.setOnClickListener(v->startActivity(new Intent(this,EqActivity.class)));
        gap(header,4);
        ImageButton info=new ImageButton(this);
        button(info,Color.TRANSPARENT,24);
        info.setPadding(dp(4),dp(4),dp(4),dp(4));
        info.setScaleType(ImageView.ScaleType.FIT_XY);
        info.setImageDrawable(signalLight);
        info.setContentDescription("Signal Path");
        info.setTooltipText("Signal Path");
        header.addView(info,dp(48),dp(48));
        info.setOnClickListener(v->details());

        meter=new Meter();
        int h=getResources().getDisplayMetrics().heightPixels;
        int height=Math.max(196,Math.min(326,Math.round(h/getResources().getDisplayMetrics().density*.345f)));
        body.addView(meter,FILL,dp(height));
        gap(body,5);
        device=label(body,Build.MODEL,12,GREY,true);
        device.setLetterSpacing(.06f);
        device.setMaxLines(2);
        device.setEllipsize(TextUtils.TruncateAt.END);
        gap(body,17);
        title=label(body,"Loading…",23,WHITE,true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        title.setMaxLines(1);
        title.setOnClickListener(v->details());
        gap(body,7);
        source=label(body,"",14,GREY,false);
        gap(body,13);
        message=label(body,"",14,GOLD,true);
        message.setMinHeight(dp(23));
        gap(body,6);
        slider=new SeekBar(this);
        slider.setMax(10000);
        slider.setContentDescription("Seek");
        slider.setProgressTintList(ColorStateList.valueOf(GOLD));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(0xff42474a));
        body.addView(slider,FILL,dp(36));
        LinearLayout times=panel(body,true);
        times.setPadding(dp(9),0,dp(9),0);
        elapsed=label(times,"0:00",12,GREY,true);expand(elapsed);elapsed.setGravity(Gravity.START);
        total=label(times,"0:00",12,GREY,true);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar b){ dragging=true;}
            @Override public void onStopTrackingTouch(SeekBar b){
                dragging=false;
                if(player!=null)player.seek(player.item.length*b.getProgress()/10000);
            }
            @Override public void onProgressChanged(SeekBar b,int p,boolean byUser) {
                if(byUser&&player!=null)elapsed.setText(time(player.item.length*p/10000,player.item.rate));
            }
        });

        gap(body,9);
        LinearLayout controls=panel(body,true);
        back=new Transport(controls,0,"Restart",56); gap(controls,22);
        play=new Transport(controls,1,"Play",74); gap(controls,22);
        leftGap=controls.getChildAt(1);
        rightGap=controls.getChildAt(3);
        controls.setMinimumHeight(dp(74));
        stop=new Transport(controls,2,"Stop",56);
        back.setOnClickListener(v->{if(player!=null)player.seek(0);});
        play.setOnClickListener(v->{
            if(player==null)return;
            if(player.playing)player.pause(""); else player.play();
        });
        stop.setOnClickListener(v->{if(player!=null)player.stopPlayback();});
        gap(body,23);
        LinearLayout files=panel(body,true);
        choose=label(files,"Open file",15,WHITE,true);
        roon=label(files,"Roon / LMS",14,GREEN,true);
        test=label(files,"Test 8 rates",14,GOLD,true);
        roon.setOnClickListener(v->{
            if(player==null)return;
            if(player.receiver!=null){player.stopPlayback();return;}
            serverDialog(false);
        });
        for(TextView v:new TextView[]{choose,roon,test}){
            button(v,MUTED,15);v.setMinHeight(dp(51));expand(v);
        }
        ((LinearLayout.LayoutParams)choose.getLayoutParams()).rightMargin=dp(11);
        ((LinearLayout.LayoutParams)roon.getLayoutParams()).rightMargin=dp(11);
        choose.setOnClickListener(v->{
            if(player==null)return;
            if(player.playing)player.pause("");
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try {startActivityForResult(pick,63);}
            catch(ActivityNotFoundException e){notice("File picker unavailable","Use the Android file picker to choose a local WAV or FLAC.");}
        });
        test.setOnClickListener(v->{if(player!=null)player.demo();});
        gap(body,13);
        retry=label(body,"Retry USB",15,INK,true);
        button(retry,GOLD,15);retry.setMinHeight(dp(48));retry.setVisibility(View.GONE);
        retry.setOnClickListener(v->{if(player!=null)player.usb.retry();});
        usb=label(body,"USB Direct",15,GOLD,true);
        button(usb,MUTED,15);usb.setMinHeight(dp(48));
        usb.setOnClickListener(v->usbSetup());
        SharedPreferences prefs=getSharedPreferences("zone",MODE_PRIVATE);
        Switch alerts=new Switch(this);
        alerts.setText(R.string.keep_usb_music);
        alerts.setTextSize(15);
        alerts.setTextColor(WHITE);
        alerts.setSwitchPadding(dp(14));
        alerts.setMinHeight(dp(52));
        alerts.setPadding(dp(4),dp(8),dp(4),dp(6));
        alerts.setChecked(prefs.getBoolean(Playback.KEEP_USB_MUSIC,true));
        alerts.setOnCheckedChangeListener((button,enabled)->
                prefs.edit().putBoolean(Playback.KEEP_USB_MUSIC,enabled).apply());
        body.addView(alerts,FILL,WRAP);
        gap(body,10);
        hint=label(body,"",12,GREY,false);
        gap(body,14);
        LinearLayout links=panel(body,true);
        TextView updates=label(links,"Check for updates",13,GREY,true);
        gap(links,8);
        TextView support=label(links,"Buy me a coffee",13,GOLD,true);
        for(TextView link:new TextView[]{updates,support}){
            expand(link);
            button(link,0xff1b1e21,13);
            link.setMinHeight(dp(48));
            link.setPadding(dp(5),dp(7),dp(5),dp(7));
        }
        updates.setOnClickListener(v->ProjectLinks.check(this));
        support.setOnClickListener(v->ProjectLinks.support(this));
        support.setContentDescription("Buy me a coffee, opens the project website");
        setContentView(scroller);
        bindService(new Intent(this,Playback.class),connection,BIND_AUTO_CREATE);
    }

    @Override protected void onResume(){
        super.onResume();
        if(player!=null)player.usb.recheckDevices();
        refreshEq();
    }
    private void refreshEq(){
        // The shortcut reflects the saved switch. Signal Path reports the individual stream.
        boolean enabled=EqSession.prefs(this).getBoolean("enabled",false);
        if(eqEnabled!=null && eqEnabled==enabled)return;
        eqEnabled=enabled;
        eq.setTextColor(enabled?GOLD:GREY);
        button(eq,enabled?0xff312a20:MUTED,12);
        eq.setContentDescription(enabled?"Parametric EQ, on":"Parametric EQ, bypassed");
    }

    private void usbSetup(){
        if(player==null)return;
        if(player.usb.armed){
            if(!player.playing && player.receiver==null){player.disableUsb();return;}
            new AlertDialog.Builder(this).setTitle("End USB Direct?")
                .setMessage("This stops playback and closes the USB zone.")
                .setPositiveButton("End USB",(d,w)->{if(player!=null)player.disableUsb();})
                .setNegativeButton("Cancel",null).show();
            return;
        }
        serverDialog(true);
    }

    private void serverDialog(boolean arm){
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=panel(null,false);
        box.setPadding(dp(21),dp(10),dp(21),0);
        scroll.addView(box);
        if(arm){
            TextView warning=label(box,"Full-level USB audio. Disconnect headphones, speakers and amps. Turn down the DAC before listening.",15,GOLD,true);
            warning.setGravity(Gravity.START);
        }
        RadioGroup modes=new RadioGroup(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(modes,FILL,WRAP);
        java.util.Map<Integer,SlimClient.Server> buttons=new java.util.HashMap<>();
        java.util.Map<SlimClient.Server,String> drafts=new java.util.EnumMap<>(SlimClient.Server.class);
        int current=View.NO_ID;
        for(SlimClient.Server type:SlimClient.Server.values()){
            RadioButton radio=new RadioButton(this);
            radio.setId(View.generateViewId());
            radio.setText(type.label);
            radio.setMinHeight(dp(48));
            modes.addView(radio,new RadioGroup.LayoutParams(0,WRAP,1));
            buttons.put(radio.getId(),type);
            drafts.put(type,player.server(type));
            if(type==player.serverType())current=radio.getId();
        }
        EditText address=new EditText(this);
        address.setSingleLine();
        address.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        address.setHint(arm?"Server IPv4 (optional)":"Server IPv4 address");
        address.setSelectAllOnFocus(true);
        box.addView(address,FILL,WRAP);
        Switch separate=new Switch(this);
        SharedPreferences prefs=getSharedPreferences("zone",MODE_PRIVATE);
        if(arm){
            separate.setText(R.string.eq_by_model);
            separate.setChecked(prefs.getBoolean(EqSession.BY_MODEL,false));
            separate.setMinHeight(dp(48));
            separate.setSwitchPadding(dp(10));
            box.addView(separate,FILL,WRAP);
            TextView note=label(box,"When on, each new model starts with EQ off. Saved presets stay available.",13,GREY,false);
            note.setGravity(Gravity.START);
            gap(box,12);
        }
        TextView guide=label(box,"",15,WHITE,false);
        guide.setGravity(Gravity.START);
        String name=arm?UsbRoute.NAME:player.zoneName();
        modes.setOnCheckedChangeListener((group,id)->{
            SlimClient.Server type=buttons.get(id);
            if(type==null)return;
            if(address.getTag()!=null)drafts.put((SlimClient.Server)address.getTag(),address.getText().toString());
            address.setTag(type);
            address.setText(drafts.get(type));
            address.setSelection(address.length());
            String help=type==SlimClient.Server.LMS
                    ?"Enter the Lyrion (Logitech) Music Server IP on your LAN. Select "+name+" in LMS. Under Player → Audio → Volume Control, choose fixed output at 100%. Lower the "+(arm?"DAC":"device")+" volume first."
                    :"Enable Squeezebox support in Roon Setup. Enable "+name+" under Audio and select Fixed Volume. No RAAT or ARC.";
            guide.setText(help+"\n\n"+(arm?"Leave blank for local files. Swap DACs anytime. Choose Always if Android offers it. Wait for the silent check, then press Play.":"Use trusted Wi-Fi. Turn down the hardware volume first."));
        });
        modes.check(current);
        new AlertDialog.Builder(this).setTitle(arm?"USB Direct":"Music server")
            .setView(scroll).setPositiveButton(arm?"Arm USB":"Connect",(d,w)->{
                if(arm)prefs.edit().putBoolean(EqSession.BY_MODEL,separate.isChecked()).apply();
                if(player!=null)player.startReceiver(buttons.get(modes.getCheckedRadioButtonId()),address.getText().toString().trim(),arm);
            })
            .setNegativeButton("Cancel",null).show();
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==REFERENCE){
            UsbReceipt receipt=pendingReceipt;
            pendingReceipt=null;
            if(receipt!=null && result==RESULT_OK && data!=null && data.getData()!=null)
                compareReference(receipt,data.getData());
            return;
        }
        if(request==63&&result==RESULT_OK&&data!=null&&data.getData()!=null) {
            if (player==null) pending=data.getData(); else player.select(data.getData());
        }
    }
    @Override public void onDestroy(){
        if(pathDialog!=null)pathDialog.dismiss();
        if(player!=null)player.listener=null;
        unbindService(connection);
        super.onDestroy();
    }
    static String time(long n,int rate){
        long seconds=n/rate;
        return String.format(Locale.US,"%d:%02d",seconds/60,seconds%60);
    }
    private void render() {
        Playback p=player;
        if(p==null)return;
        UsbReceipt receipt=p.receipt();
        signalLight.verified(receipt!=null && receipt.verified);
        if(pathDialog!=null)pathDialog.refresh(p);
        Playback.Item i=p.item;
        boolean network=p.receiver!=null;
        boolean armed=p.usb.armed,setup=armed && !p.usb.validated;
        refreshEq();
        retry.setVisibility(setup && !p.usb.problem.isEmpty()?View.VISIBLE:View.GONE);
        usb.setText(armed?"End USB Direct":"USB Direct");
        usb.setEnabled(armed || (!network && !p.playing && !p.loading && !p.testing));
        usb.setAlpha(usb.isEnabled()?1f:.42f);
        String service=p.serverType().label;
        hint.setText(armed?"Full-level USB audio  ·  Use DAC volume":Playback.SONY?"Local files / Roon / LMS  ·  Wired only":"Android shared output  ·  Rate may change");
        roon.setText(network?"End zone":"Roon / LMS");
        boolean idle=network && !p.opened() && !p.playing;
        boolean waiting=setup && !p.usb.checking && !network;
        meter.rate=waiting?"—":idle?"Wi-Fi":Playback.khz(i.rate);
        meter.mode=waiting?"USB DIRECT":p.usbLive()?"USB":p.direct?"DIRECT":p.shared?"SHARED":idle?service.toUpperCase(Locale.ROOT):p.playing?"OPENING":p.loading?"LOADING":"SOURCE";
        meter.live=p.direct;
        meter.waiting=idle;
        meter.setContentDescription(waiting?"USB Direct waiting":idle?service+" receiver":meter.mode+" "+meter.rate+" kHz");
        meter.invalidate();
        if(p.testing || p.usb.checking)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        boolean wired=p.wired()>0;
        String dac=armed?p.usb.productName():"";
        String endpoint=dac.isEmpty()?p.routeLabel().toUpperCase(Locale.ROOT):dac;
        device.setText(getString(R.string.device_route,Build.MODEL,endpoint));
        title.setText(setup?(p.usb.checking?"Silent USB check":network?p.zoneName():"USB Direct"):p.loading?"Reading file…":p.testing?"Silent test  "+(p.step+1)+" / 8":i.name);
        if(setup){
            String state=dac.isEmpty()?p.usb.label():p.usb.familiar()?"Known DAC":"USB audio";
            source.setText(p.usb.checking?getString(R.string.checking_model,state,Playback.khz(i.rate)):state);
        }else if(idle)source.setText(armed?getString(R.string.usb_zone,service):"Wi-Fi    ·    Squeezebox    ·    Fixed gain");
        else source.setText(getString(R.string.source_format,i.codec,i.bits,Playback.khz(i.rate)));
        String caption=p.message;
        if(setup && p.usb.checking)caption="Testing USB with silence…";
        else if(setup && !p.usb.problem.isEmpty())caption=p.usb.problem;
        else if(setup && p.usb.awaitingPermission())caption="Allow USB access in Android";
        else if(setup && !dac.isEmpty())caption="Checking USB access…";
        else if(setup)caption=network?service+" zone active · Connect a DAC":"Connect a DAC · USB Direct stays on";
        else if(network && p.receiver.waitingForFocus())caption="Paused · Waiting for audio focus";
        else if(p.usbLive() && !p.networkPaused)caption="USB Direct   ·   "+Playback.khz(p.outputRate)+" kHz   ·   "+p.sampleFormat+
                (EqSession.prefs(this).getBoolean("enabled",false)?"   ·   EQ":"");
        else if(p.networkPaused)caption="Paused in "+service;
        else if(p.direct)caption="Direct   ·   "+Playback.khz(p.outputRate)+" kHz   ·   PCM"+p.containerBits;
        else if(p.shared)caption="Shared input   ·   "+Playback.khz(p.outputRate)+" kHz   ·   "+p.sampleFormat;
        else if(p.playing)caption=armed?"Opening USB DAC…":Playback.SONY?"Opening wired output…":"Opening Android output…";
        else if(!wired)caption="Connect wired headphones";
        else if(caption.isEmpty())caption=p.loading?"Checking the source format":p.frame>0?"Paused":
                i.name.equals("Silent reference")?"Play silence or open a file":"Check the hardware volume before play";
        message.setText(caption);
        message.setTextColor(p.shared?GOLD:p.direct||caption.startsWith("Ready")||caption.startsWith("Connected")||caption.startsWith("Stream complete")||caption.startsWith("8 / 8")?GREEN:(!wired||!p.message.isEmpty())?ORANGE:GOLD);
        if(!dragging){
            slider.setProgress(i.length==0?0:(int)(p.frame*10000/i.length));
            elapsed.setText(time(p.frame,i.rate));
        }
        total.setText(network?"Use "+service+" for playback":time(i.length,i.rate));
        play.pause=p.playing;
        play.setVisibility(network?View.GONE:View.VISIBLE);
        back.setVisibility(network?View.GONE:View.VISIBLE);
        leftGap.setVisibility(network?View.GONE:View.VISIBLE);
        rightGap.setVisibility(network?View.GONE:View.VISIBLE);
        stop.setContentDescription(network?"Disconnect "+service:"Stop");
        play.setContentDescription(p.playing?"Pause":"Play");
        play.invalidate();
        for(View v:new View[]{play,stop,back,test,choose,slider,roon}){
            boolean enabled=network?(v==stop || v==roon):!p.loading && (!p.testing || v==play || v==stop);
            enabled=enabled && !setup;
            v.setEnabled(enabled);
            v.setAlpha(enabled?1f:.42f);
        }
    }

    private void details() {
        if(player==null || pathDialog!=null)return;
        SignalPathDialog dialog=new SignalPathDialog(this,this::pickReference);
        pathDialog=dialog;
        dialog.setOnDismissListener(d->{if(pathDialog==d)pathDialog=null;});
        dialog.refresh(player);
        dialog.show();
    }

    private void pickReference(){
        if(player==null || player.receipt()==null)return;
        pendingReceipt=player.receipt();
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),REFERENCE);
        }catch(ActivityNotFoundException e){
            pendingReceipt=null;
            notice("File picker unavailable","Use Android’s file picker to open a USB reference JSON.");
        }
    }

    private void compareReference(UsbReceipt receipt,android.net.Uri uri){
        if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))return;
        new Thread(()->{
            boolean match=false;
            String result;
            try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
                byte[] bytes=new byte[32769];
                int size=0,n;
                while(size<bytes.length && (n=in.read(bytes,size,bytes.length-size))>0)size+=n;
                if(size==bytes.length)throw new java.io.IOException();
                org.json.JSONObject ref=new org.json.JSONObject(new String(bytes,0,size,java.nio.charset.StandardCharsets.UTF_8));
                match=receipt.matches(ref::opt);
                result=match?"USB checksum matched":"Reference did not match this play";
            }catch(Exception e){
                result="Choose a JSON file created by usb_reference.py";
            }
            boolean ok=match;
            String message=result;
            runOnUiThread(()->{
                if(isFinishing() || isDestroyed())return;
                if(player==null || player.receipt()!=receipt){
                    Toast.makeText(this,"Playback changed. Compare the latest track.",Toast.LENGTH_LONG).show();
                    return;
                }
                receipt.verified=ok;
                render();
                Toast.makeText(this,message,Toast.LENGTH_LONG).show();
            });
        },"USB reference").start();
    }
    private void notice(String heading,String text){
        new AlertDialog.Builder(this).setTitle(heading).setMessage(text).setPositiveButton("Close",null).show();
    }

    private final class Transport extends View {
        final int kind;
        final Path icon=new Path();
        boolean pause;
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Transport(LinearLayout row,int k,String label,int size){
            super(PlayerActivity.this); kind=k;
            setContentDescription(label);button(this,k==1?GOLD:MUTED,64);
            row.addView(this,dp(size),dp(size));
        }
        @Override protected void onDraw(Canvas c){
            float s=getWidth()/64f;
            c.scale(s,s);
            pen.setColor(kind==1?INK:WHITE);
            if(kind==0) {
                Path p=icon;p.reset();
                p.moveTo(42,21);p.lineTo(26,32);p.lineTo(42,43);p.close();
                c.drawPath(p,pen);c.drawRoundRect(21,21,25,43,1,1,pen);
            } else if(kind==2)c.drawRoundRect(23,23,41,41,2,2,pen);
            else if(!pause){
                Path p=icon;p.reset();
                p.moveTo(24,18);p.lineTo(46,32);p.lineTo(24,46);p.close();c.drawPath(p,pen);
            }else{
                c.drawRoundRect(22,20,29,44,2,2,pen);
                c.drawRoundRect(35,20,42,44,2,2,pen);
            }
        }
    }

    private final class Meter extends View {
        String rate="44.1",mode="SOURCE";
        boolean live,waiting;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Typeface light=Typeface.create("sans-serif-light",Typeface.NORMAL);
        final Typeface bold=Typeface.create("sans-serif-medium",Typeface.NORMAL);
        final RectF ring=new RectF(-108,-108,108,108);
        final Shader metal=new RadialGradient(0,-90,200,new int[]{0xff30353a,0xff202427,0xff131618},null,Shader.TileMode.CLAMP);
        Meter(){super(PlayerActivity.this);}
        @Override protected void onDraw(Canvas c){
            c.translate(getWidth()/2f,getHeight()/2f+getHeight()*.025f);
            float scale=Math.min(getWidth()/276f,getHeight()/238f);
            c.scale(scale,scale);
            p.setStyle(Paint.Style.FILL);p.setShader(metal);
            c.drawCircle(0,0,98,p);
            p.setShader(null);p.setStyle(Paint.Style.STROKE);
            p.setColor(0xff34393c);p.setStrokeWidth(1);
            c.drawCircle(0,0,98,p);
            for(int i=0;i<7;i++){
                p.setColor(0x164c585d); c.drawCircle(0,0,96-i*2,p);
            }
            int tint=live?GREEN:GOLD;
            p.setStrokeWidth(1.1f);p.setColor(0xff474949);c.drawArc(ring,145,250,false,p);
            for(int i=0;i<=60;i++){
                c.save(); c.rotate(-125+i*250f/60);
                boolean major=i%5==0;
                p.setColor(major?tint:0xff676a6c);
                p.setStrokeWidth(major?1.9f:1f);
                c.drawLine(0,-108,0,major?-118:-112,p);
                c.restore();
            }
            p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);
            p.setColor(tint);p.setTypeface(bold);p.setTextSize(11);p.setLetterSpacing(.18f);c.drawText(mode,0,-42,p);
            p.setColor(WHITE);p.setTypeface(light);p.setLetterSpacing(-.04f);p.setTextSize(rate.length()>4?52:64);
            c.drawText(rate,0,24,p);
            p.setColor(GREY);p.setLetterSpacing(.06f);p.setTextSize(16);p.setTypeface(bold);c.drawText(waiting?"ZONE":"kHz",0,52,p);
            p.setColor(tint);c.drawCircle(0,78,3,p);
        }
    }
}

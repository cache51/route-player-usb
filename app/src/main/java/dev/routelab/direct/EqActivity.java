package dev.routelab.direct;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** USB music editor. No audio session is opened by this activity. */
public final class EqActivity extends Activity {
    private static final int GOLD=0xffffcb81, MINT=0xff80dfc1, PAPER=0xfff5f3ef, GREY=0xffafb6c0,
            BASE=0xff101214, PANEL=0xff191d21, WELL=0xff252a30, LINE=0xff2a2f34, INK=0xff211a11;
    private static final int FILL=-1,WRAP=-2,IMPORT=81,EXPORT=82;
    private static final String[] NAMES={"Frequency","Gain","Q","Preamp","Tilt"};
    private static final double[] MIN={20,-24,.1,-60,-2},MAX={20000,24,100,0,2};
    private final SeekBar[] sliders=new SeekBar[5], dials=new SeekBar[4];
    private final TextView[] values=new TextView[5], toneValues=new TextView[4], tabs=new TextView[2], ab=new TextView[2], channels=new TextView[3];
    private final ArrayList<View> editors=new ArrayList<>();
    private static final class Snapshot {
        final int band;
        final String text;
        Snapshot(int band,String text){this.band=band;this.text=text;}
    }
    private final ArrayDeque<Snapshot> past=new ArrayDeque<>(),future=new ArrayDeque<>();
    private SharedPreferences prefs;
    private EqSession session;
    private TextView name,mode,rateText,band,type,headroom,description,legend;
    private Switch power,auto,match,bandOn;
    private View undo,redo,save,restore;
    private EqGraph graph;
    private Snapshot initial;
    private boolean simple;
    private ScrollView scroll;
    private LinearLayout simpleBox,advancedBox,slots;
    private TextView scope,allBands,remove,note,summary;
    private static final String[] DIALS={"Bass","Voices","Treble","Overall tone"};
    private static final String[] HINTS={"Lighter  /  Fuller","Softer  /  Clearer","Smoother  /  Crisper","Warmer  /  Brighter"};
    private int index=4,rate;
    private boolean locked,binding;
    private final Runnable rateWatch=new Runnable(){
        public void run(){
            if(profileChanged())return;
            if(rate!=EqSession.liveRate)refresh();
            graph.postDelayed(this,500);
        }
    };
    private boolean scheduled;
    private final Runnable write=()->{scheduled=false;session.save(prefs);};
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout row(LinearLayout parent,boolean horizontal){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        l.setGravity(horizontal?Gravity.CENTER_VERTICAL:Gravity.TOP);
        if(parent!=null)parent.addView(l,parent.getOrientation()==LinearLayout.HORIZONTAL?WRAP:FILL,WRAP);
        return l;
    }
    private void space(LinearLayout l,int n){l.addView(new View(this),dp(n),dp(n));}
    private void grow(View v){v.setLayoutParams(new LinearLayout.LayoutParams(0,v.getLayoutParams().height,1));}
    private void style(View v,int color,int r,boolean press){
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);g.setCornerRadius(dp(r));
        v.setBackground(press?new RippleDrawable(ColorStateList.valueOf(0x29ffffff),g,null):g);
    }
    private TextView text(LinearLayout root,String value,int sp,int color){
        TextView t=new TextView(this);
        t.setTextColor(color);t.setTextSize(sp);t.setText(value);
        t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);
        root.addView(t,root.getOrientation()==LinearLayout.HORIZONTAL?WRAP:FILL,WRAP);
        return t;
    }
    private TextView button(LinearLayout l,String label,int color,Runnable action){
        TextView v=text(l,label,14,color);
        v.setMinHeight(dp(40));v.setGravity(Gravity.CENTER);
        v.setOnClickListener(x->action.run());
        style(v,WELL,10,true);
        return v;
    }
    private void divider(LinearLayout l){
        View v=new View(this);v.setBackgroundColor(LINE);l.addView(v,FILL,dp(1));
    }
    private View icon(LinearLayout root,int kind,String desc,Runnable action){
        View v=new View(this){
            final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path bookmark=new Path();
            @Override protected void onDraw(Canvas c){
                c.translate(getWidth()/2f,getHeight()/2f);
                c.scale(dp(24)/24f,dp(24)/24f);
                p.setColor(PAPER);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);
                p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
                if(kind==2||kind==5)c.scale(-1,1);
                if(kind==3){
                    p.setStyle(Paint.Style.FILL);
                    for(int i=-6;i<=6;i+=6)c.drawCircle(0,i,1.65f,p);
                }else if(kind==1||kind==2){
                    c.drawLine(-8,-3,-3,-8,p);c.drawLine(-8,-3,-3,2,p);
                    c.drawLine(-8,-3,3,-3,p);c.drawArc(-2,-3,8,7,-90,180,false,p);c.drawLine(3,7,-2,7,p);
                }else if(kind==6){
                    Path b=bookmark;b.reset();b.moveTo(-6,-8);b.lineTo(6,-8);b.lineTo(6,8);
                    b.lineTo(0,4);b.lineTo(-6,8);b.close();c.drawPath(b,p);
                }else{
                    c.drawLine(2,-6,-4,0,p);c.drawLine(-4,0,2,6,p);
                    if(kind==0)c.drawLine(-4,0,10,0,p);
                }
            }
        };
        root.addView(v,dp(40),dp(44));style(v,0,20,true);v.setContentDescription(desc);
        v.setOnClickListener(x->action.run());v.setFocusable(true);return v;
    }
    private Switch toggle(LinearLayout row,String desc,Runnable action){
        Switch s=new Switch(this);
        s.setContentDescription(desc);s.setMinHeight(dp(44));
        s.setOnCheckedChangeListener((v,b)->{if(!binding)action.run();});
        row.addView(s,WRAP,WRAP);return s;
    }
    private Peq current(){return session.selected();}
    private Peq.Band selected(){return current().bands[index];}
    private int actualRate(){return rate==0?48000:rate;}
    private void remember(Snapshot snapshot){
        int size=snapshot.text.length();
        for(Snapshot s:past)size+=s.text.length();
        while(!past.isEmpty() && (past.size()>=40 || size>4*1024*1024))size-=past.removeFirst().text.length();
        past.addLast(snapshot);future.clear();
    }
    private void commit(){
        graph.removeCallbacks(write);write.run();refresh();
    }
    private void edit(Runnable action){
        if(locked)return;
        Snapshot before=new Snapshot(index,current().stored());
        action.run();
        if(!before.text.equals(current().stored()))remember(before);
        commit();
    }
    private void history(ArrayDeque<Snapshot> from,ArrayDeque<Snapshot> to){
        if(locked || from.isEmpty())return;
        to.addLast(new Snapshot(index,current().stored()));
        Snapshot previous=from.removeLast();
        session.slots[session.active]=Peq.restore(previous.text);index=previous.band;commit();
    }
    private void select(int i){index=Math.floorMod(i,current().bands.length);refresh();}
    private void beginDrag(){initial=new Snapshot(index,current().stored());}
    private void drag(){
        refresh();
        if(!scheduled){scheduled=true;graph.postDelayed(write,55);}
    }
    private void endDrag(boolean cancel){
        if(initial==null)return;
        if(cancel){session.slots[session.active]=Peq.restore(initial.text);index=initial.band;}
        else if(!initial.text.equals(current().stored()))remember(initial);
        initial=null;commit();
    }
    private void switchSlot(int i){
        if(i==session.active)return;
        session.active=i;index=0;past.clear();future.clear();commit();
    }
    private void eqPower(){
        boolean target=power.isChecked();
        if(target==session.enabled)return;
        refresh();
        if(!target && rate==0){session.enabled=false;commit();return;}
        new AlertDialog.Builder(this).setTitle(target?"Enable EQ for USB Direct?":"Return to full-level audio?")
                .setMessage("Turn down the DAC first. Changing EQ or bypassing attenuation can make music louder. "+
                        (target?"EQ processes USB music at its original rate. The result is no longer bit-perfect.":"For a bit-perfect test, start the track again with EQ off."))
                .setPositiveButton(target?"Enable EQ":"Bypass EQ",(d,w)->{session.enabled=target;commit();})
                .setNegativeButton("Cancel",null).show();
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=EqSession.prefs(this);
        session=new EqSession(prefs);
        locked=prefs.getBoolean("locked",false);
        simple=prefs.getBoolean("simple",true);
        index=state==null?0:state.getInt("index",0);
        int width=getResources().getConfiguration().screenWidthDp;
        int height=getResources().getConfiguration().screenHeightDp;
        boolean wide=width>=690;
        int margin=width<360?12:18;
        LinearLayout base=row(null,false);
        base.setBackgroundColor(BASE);
        LinearLayout top=row(base,true);
        top.setPadding(dp(4),dp(4),dp(4),dp(4));
        icon(top,0,"Return to player",this::finish);
        TextView title=text(top,"Parametric EQ",width<360?17:20,PAPER);
        title.setLetterSpacing(-.025f);grow(title);
        undo=icon(top,1,"Undo",()->history(past,future));
        redo=icon(top,2,"Redo",()->history(future,past));
        icon(top,3,"More EQ options",this::options);
        divider(base);
        LinearLayout switcher=row(base,true);
        switcher.setPadding(dp(margin),dp(10),dp(margin),dp(6));
        LinearLayout bar=row(switcher,true);grow(bar);style(bar,WELL,14,false);
        bar.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<2;i++){
            final boolean basic=i==0;
            tabs[i]=button(bar,basic?"Simple":"Advanced",PAPER,()->{
                simple=basic;prefs.edit().putBoolean("simple",simple).apply();
                refresh();
                scroll.scrollTo(0,0);
            });
            grow(tabs[i]);tabs[i].setMinHeight(dp(36));
        }
        scroll=new ScrollView(this);scroll.setFillViewport(true);
        base.addView(scroll,new LinearLayout.LayoutParams(FILL,0,1));
        LinearLayout body=row(null,false);
        scroll.addView(body,FILL,WRAP);
        body.setPadding(dp(margin),dp(8),dp(margin),dp(22));

        LinearLayout status=row(body,true);
        LinearLayout statusText=row(status,false);grow(statusText);
        mode=text(statusText,"",15,MINT);space(statusText,4);
        description=text(statusText,"",12,GREY);
        power=toggle(status,"Enable USB equalizer",this::eqPower);
        space(body,4);
        LinearLayout content=row(body,wide),primary=row(content,false);
        if(wide){grow(primary);space(content,18);content.setGravity(Gravity.TOP);}

        LinearLayout chooser=row(primary,true);
        name=text(chooser,"",18,PAPER);grow(name);name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setMinHeight(dp(46));name.setOnClickListener(v->presets());
        name.setContentDescription("Choose preset");style(name,0,10,true);
        TextView saveButton=button(chooser,"Save",GOLD,this::savePreset);
        saveButton.setContentDescription("Save preset");saveButton.setMinWidth(dp(54));save=saveButton;
        space(chooser,6);
        slots=row(chooser,true);style(slots,WELL,12,false);
        slots.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<2;i++){
            final int n=i;ab[i]=button(slots,i==0?"A":"B",PAPER,()->switchSlot(n));
            ab[i].setMinWidth(dp(42));ab[i].setMinHeight(dp(34));
        }
        space(primary,10);
        LinearLayout chart=row(primary,false);
        style(chart,PANEL,18,false);
        chart.setPadding(dp(4),dp(13),dp(4),dp(5));
        LinearLayout labels=row(chart,true);
        labels.setPadding(dp(10),0,dp(10),dp(3));
        legend=text(labels,"",11,GOLD);grow(legend);
        rateText=text(labels,"",11,GREY);
        graph=new EqGraph(this,new EqGraph.Listener(){
            public void select(int i){EqActivity.this.select(i);}
            public void begin(){beginDrag();}
            public void move(double hz,double gain){selected().hz=hz;selected().gain=gain;selected().on=true;drag();}
            public void end(boolean cancel){endDrag(cancel);}
        });
        chart.addView(graph,FILL,dp(wide?Math.max(202,Math.min(326,height-388)):Math.max(164,Math.min(240,height/4))));
        editors.add(graph);
        LinearLayout actions=row(primary,true);actions.setPadding(0,dp(10),0,0);
        TextView libraryBtn=button(actions,"AutoEq",GOLD,this::autoLibrary);
        editors.add(libraryBtn);grow(libraryBtn);space(actions,5);
        grow(button(actions,"Presets",PAPER,this::presets));space(actions,5);
        TextView savedBtn=button(actions,"My presets",PAPER,this::myPresets);
        savedBtn.setTextSize(width<370?12:13);
        savedBtn.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP,1.24f));space(actions,5);
        TextView importBtn=button(actions,"Import",PAPER,this::importOptions);
        grow(importBtn);editors.add(importBtn);
        restore=button(primary,"Restore baseline",GOLD,this::restoreOriginal);
        editors.add(restore);
        ((LinearLayout.LayoutParams)restore.getLayoutParams()).topMargin=dp(8);
        LinearLayout tools=row(content,false);if(wide)grow(tools);
        space(tools,wide?0:12);
        simpleBox=row(tools,false);
        LinearLayout simpleCard=row(simpleBox,false);style(simpleCard,PANEL,18,false);
        simpleCard.setPadding(dp(14),dp(4),dp(14),dp(7));
        for(int i=0;i<4;i++){
            if(i!=0)divider(simpleCard);
            dialControl(simpleCard,i);
        }
        space(simpleBox,10);
        summary=text(simpleBox,"",13,GREY);
        space(simpleBox,10);
        TextView reset=button(simpleBox,"Reset to neutral",PAPER,()->load(Peq.factory(4)));
        editors.add(reset);
        advancedBox=row(tools,false);
        LinearLayout editBox=row(advancedBox,false);style(editBox,PANEL,18,false);
        int side=width<360?9:14;
        editBox.setPadding(dp(side),dp(6),dp(side),dp(9));
        LinearLayout filter=row(editBox,true);
        icon(filter,4,"Previous band",()->select(index-1));
        band=text(filter,"",15,PAPER);band.setGravity(Gravity.CENTER);band.setMinWidth(dp(57));
        band.setOnClickListener(v->bandList());
        icon(filter,5,"Next band",()->select(index+1));
        type=button(filter,"",GOLD,this::kind);grow(type);
        editors.add(type);space(filter,9);
        bandOn=toggle(filter,"Enable selected band",()->edit(()->selected().on=bandOn.isChecked()));
        editors.add(bandOn);
        space(editBox,6);
        LinearLayout ears=row(editBox,true);style(ears,BASE,11,false);
        ears.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<3;i++){
            final int n=i;
            TextView t=button(ears,new String[]{"Stereo","Left","Right"}[i],GREY,
                    ()->edit(()->selected().ears=n==0?Peq.BOTH:n));
            grow(t);t.setMinHeight(dp(34));editors.add(t);channels[i]=t;
        }
        space(editBox,8);
        for(int i=0;i<3;i++)parameter(editBox,i);
        LinearLayout manage=row(editBox,true);
        allBands=button(manage,"",PAPER,this::bandList);grow(allBands);space(manage,7);
        TextView add=button(manage,"+ Band",GOLD,()->edit(()->index=current().addPeak()));
        grow(add);editors.add(add);space(manage,7);
        remove=button(manage,"Remove",PAPER,()->edit(()->current().remove(index)));
        grow(remove);
        LinearLayout levels=advancedBox;
        space(levels,12);
        LinearLayout level=row(levels,false);style(level,PANEL,18,false);
        level.setPadding(dp(14),dp(4),dp(14),dp(6));
        parameter(level,4);
        scope=button(level,"",GOLD,this::tiltScope);editors.add(scope);
        space(level,8);divider(level);
        LinearLayout autoLine=row(level,true);
        grow(text(autoLine,"Auto headroom",14,PAPER));
        headroom=text(autoLine,"",13,GOLD);space(autoLine,10);
        auto=toggle(autoLine,"Auto headroom",()->edit(()->current().auto=auto.isChecked()));
        editors.add(auto);
        parameter(level,3);
        divider(level);
        LinearLayout matching=row(level,true);
        grow(text(matching,"Level match A / B",14,PAPER));
        match=toggle(matching,"Match A and B levels",()->{session.match=match.isChecked();commit();});
        editors.add(match);
        note=text(wide?primary:advancedBox,"",12,GREY);
        note.setPadding(dp(3),dp(12),dp(3),0);note.setTypeface(Typeface.DEFAULT);

        setContentView(base);
        refresh();
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putInt("index",index);
    }
    private boolean profileChanged(){
        if(prefs==EqSession.prefs(this))return false;
        // onPause writes outstanding edits to the old working copy only.
        android.widget.Toast.makeText(this,"DAC changed. Reopen EQ for this output.",android.widget.Toast.LENGTH_SHORT).show();
        finish();
        return true;
    }
    @Override protected void onResume(){super.onResume();if(graph!=null && !profileChanged()){refresh();graph.postDelayed(rateWatch,500);}}
    @Override protected void onPause(){
        graph.removeCallbacks(rateWatch);graph.removeCallbacks(write);write.run();super.onPause();
    }

    private static String fmt(String format,Object... args){return String.format(Locale.US,format,args);}
    private double number(int id){
        return switch(id){case 0->selected().hz;case 1->selected().gain;case 2->selected().q;case 4->current().tilt;default->current().trim;};
    }
    private void assign(int id,double n){
        if(id==3){current().trim=n;return;}
        if(id==4){current().dial(3,n);return;}
        Peq.Band b=selected();b.on=true;
        switch(id){case 0->b.hz=n;case 1->b.gain=n;case 2->b.q=n;}
    }
    private void exact(int id){
        EditText field=new EditText(this);field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);
        field.setText(Double.toString(number(id)));field.selectAll();
        AlertDialog d=new AlertDialog.Builder(this).setTitle(NAMES[id]).setMessage(MIN[id]+" to "+MAX[id])
                .setView(field).setPositiveButton("Set",null).setNegativeButton("Cancel",null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                double n=Peq.check(Double.parseDouble(field.getText().toString().replace(',','.')),MIN[id],MAX[id]);
                double rounded=Math.round(n*100)/100.;
                edit(()->assign(id,rounded));d.dismiss();
            }catch(IllegalArgumentException e){field.setError("Enter a number from "+MIN[id]+" to "+MAX[id]);}
        });
    }
    private void parameter(LinearLayout root,int id){
        LinearLayout l=row(root,true);
        TextView label=text(l,NAMES[id],13,GREY);
        label.setMinWidth(dp(68));
        SeekBar slider=new SeekBar(this);
        slider.setMax(id==4?400:1000);slider.setContentDescription(NAMES[id]);
        slider.setProgressTintList(ColorStateList.valueOf(GOLD));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(0xff484d52));
        slider.setThumbTintList(ColorStateList.valueOf(GOLD));
        l.addView(slider,new LinearLayout.LayoutParams(0,dp(47),1));
        TextView value=button(l,"",PAPER,()->exact(id));
        value.setMinWidth(dp(77));value.setTextSize(13);
        value.setPadding(dp(4),0,dp(4),0);value.setMinHeight(dp(36));
        sliders[id]=slider;values[id]=value;
        editors.add(slider);editors.add(value);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){beginDrag();}
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                if(!user || locked || binding)return;
                double t=progress/(double)bar.getMax();
                double n=(id==0 || id==2)?MIN[id]*Math.pow(MAX[id]/MIN[id],t):MIN[id]+t*(MAX[id]-MIN[id]);
                double step=id==0?1:id==2||id==4?100:10;
                double v=Math.round(n*step)/step;
                if(initial==null)edit(()->assign(id,v));
                else{assign(id,v);drag();}
            }
            public void onStopTrackingTouch(SeekBar s){endDrag(false);}
        });
    }
    private void available(View v,boolean on){
        v.setEnabled(on);v.setAlpha(on?1f:.35f);
    }
    private void refresh(){
        binding=true;
        rate=EqSession.liveRate;
        index=Math.max(0,Math.min(index,current().bands.length-1));
        simpleBox.setVisibility(simple?View.VISIBLE:View.GONE);
        advancedBox.setVisibility(simple?View.GONE:View.VISIBLE);
        slots.setVisibility(simple?View.GONE:View.VISIBLE);
        note.setVisibility(simple?View.GONE:View.VISIBLE);
        restore.setVisibility(current().original==null?View.GONE:View.VISIBLE);
        for(int i=0;i<2;i++){
            boolean chosen=(i==0)==simple;
            tabs[i].setSelected(chosen);tabs[i].setTextColor(chosen?INK:GREY);
            style(tabs[i],chosen?GOLD:0,11,true);
        }
        Peq.Response response=session.response(actualRate());
        Peq.Band b=selected();
        power.setChecked(session.enabled);
        mode.setText(session.enabled?(rate==0?"USB Direct  ·  EQ on":"USB Direct  ·  EQ active"):"USB Direct  ·  EQ bypassed");
        mode.setTextColor(session.enabled?GOLD:GREY);
        description.setText(locked?"Controls locked  ·  Unlock in menu":
                session.enabled?(rate==0?"Waiting for USB music  ·  DSP enabled":"DSP active  ·  Samples modified"):"Original samples  ·  No EQ or trim");
        name.setTextSize(current().name.length()>20?16:18);
        name.setText(current().name+"  ▾");
        rateText.setText((rate==0?"Preview  ·  ":"USB  ·  ")+Playback.khz(actualRate())+" kHz");
        legend.setText(response.split?"L  /  R     ·     dB":simple?"EQ PREVIEW   ·   dB":"FILTER GAIN   ·   dB");
        if(response.split){
            android.text.SpannableString s=new android.text.SpannableString(legend.getText());
            s.setSpan(new android.text.style.ForegroundColorSpan(MINT),5,6,0);legend.setText(s);
        }
        for(int i=0;i<2;i++){
            boolean active=i==session.active;
            ab[i].setSelected(active);
            style(ab[i],active?GOLD:0,9,true);ab[i].setTextColor(active?INK:GREY);
        }
        for(int i=0;i<3;i++){
            boolean on=b.ears==(i==0?Peq.BOTH:i);
            channels[i].setSelected(on);
            channels[i].setTextColor(on?PAPER:GREY);style(channels[i],on?0xff363c44:0,8,true);
        }
        band.setText("Band "+(index+1));type.setText(Peq.TYPES[b.kind]+"  ▾");
        bandOn.setChecked(b.on);auto.setChecked(current().auto);match.setChecked(session.match);
        headroom.setText(fmt("%.1f dB",response.trim));
        boolean risk=response.trim+response.peak>.01;
        headroom.setTextColor(risk?0xffff9976:GOLD);
        if(risk)headroom.setText("Clip risk");
        graph.bind(current(),response,index,simple);
        int total=current().bands.length;
        allBands.setText("All "+total+(total==1?" band":" bands"));
        available(remove,!locked && total>1);
        scope.setText("Tilt  ·  "+Peq.MODES[current().scope]+"   ▾");
        note.setText("Points "+(index/10*10+1)+"–"+Math.min(total,index/10*10+10)+" of "+total+
                ". The curve includes every enabled filter before preamp. Tap a value for precise entry.");
        for(int i=0;i<4;i++){
            double value=current().dial(i);
            if(!dials[i].isPressed())dials[i].setProgress(dials[i].getMax()/2+(int)Math.round(value*(i==3?100:10)));
            toneValues[i].setText(i==3?fmt("%+.2f dB/oct",value):fmt("%+.1f dB",value));
        }
        summary.setText((current().hasBase()?"Adjustments build on this preset. ":"")+
                (risk?"Clipping possible. Turn on Auto headroom in Advanced.":fmt("Output trim  %+.1f dB",response.trim))+
                (current().scope!=0?"  ·  "+Peq.MODES[current().scope]:"")+(session.match?"  ·  Level matched":""));
        summary.setTextColor(risk?0xffff9976:GREY);
        for(int i=0;i<5;i++){
            double n=number(i);
            double fraction=(i==0||i==2)?Math.log(n/MIN[i])/Math.log(MAX[i]/MIN[i]):(n-MIN[i])/(MAX[i]-MIN[i]);
            if(!sliders[i].isPressed())sliders[i].setProgress((int)Math.round(sliders[i].getMax()*fraction));
            values[i].setText(i==0?fmt(n==Math.rint(n)?"%.0f Hz":"%.2f Hz",n)
                    :i==4?fmt("%+.2f dB/oct",n):i==2?fmt("%.2f",n):fmt(Math.abs(10*n-Math.rint(n*10))<1e-8?"%+.1f dB":"%+.2f dB",n));
        }
        for(View v:editors)available(v,!locked);
        available(undo,!locked&&!past.isEmpty());available(redo,!locked&&!future.isEmpty());
        available(save,!locked);
        binding=false;
    }
    private void kind(){
        new AlertDialog.Builder(this).setTitle("Filter type").setSingleChoiceItems(Peq.TYPES,selected().kind,
                (dlg,i)->{edit(()->selected().kind=i);dlg.dismiss();}).show();
    }
    private void bandList(){
        String[] rows=new String[current().bands.length];
        for(int i=0;i<rows.length;i++){
            Peq.Band b=current().bands[i];
            rows[i]=fmt("%d   ·   %.0f Hz   %s   %s",i+1,b.hz,b.ears==1?"L":b.ears==2?"R":"L+R",
                    b.on?fmt("%+.1f dB",b.gain):"Off");
        }
        new AlertDialog.Builder(this).setTitle("Select band").setItems(rows,(d,i)->select(i)).show();
    }
    private void message(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    private SharedPreferences library(){return getSharedPreferences("eq-library",MODE_PRIVATE);}
    private void load(Peq preset){
        edit(()->{session.slots[session.active]=preset;index=0;});
        scroll.scrollTo(0,0);
    }
    private void dialControl(LinearLayout parent,int id){
        LinearLayout line=row(parent,true);
        line.setPadding(0,dp(9),0,0);
        TextView label=text(line,DIALS[id],15,PAPER);
        grow(label);
        toneValues[id]=text(line,"",13,GOLD);
        toneValues[id].setOnClickListener(v->{
            if(!locked)edit(()->current().dial(id,0));
        });
        TextView hint=text(parent,HINTS[id],11,GREY);
        hint.setPadding(0,dp(2),0,0);
        SeekBar slider=new SeekBar(this);dials[id]=slider;
        slider.setMax(id==3?400:80);
        slider.setContentDescription(DIALS[id]);
        slider.setProgressTintList(ColorStateList.valueOf(GOLD));
        slider.setThumbTintList(ColorStateList.valueOf(GOLD));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(0xff484d52));
        parent.addView(slider,FILL,dp(38));editors.add(slider);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){beginDrag();}
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                if(!user || locked || binding)return;
                double value=(progress-bar.getMax()/2)/(id==3?100.:10.);
                Runnable change=()->{
                    current().dial(id,value);
                    current().auto=true;
                };
                if(initial==null)edit(change);
                else{change.run();drag();}
            }
            public void onStopTrackingTouch(SeekBar bar){endDrag(false);}
        });
    }
    private void tiltScope(){
        new AlertDialog.Builder(this).setTitle("Where should tilt apply?")
                .setSingleChoiceItems(Peq.MODES,current().scope,(dialog,i)->{
                    edit(()->current().scope=i);dialog.dismiss();
                }).setNegativeButton("Cancel",null).show();
    }
    private void guide(){
        new AlertDialog.Builder(this).setTitle("Tune by ear").setMessage(
                "1. Start with a familiar song. Turn the DAC down before switching EQ. Original samples pass through when EQ is off.\n\n"+
                "2. Choose your headphones in Presets or start with Neutral. For the ProPhile 8, match both physical switches.\n\n"+
                "3. Turn EQ on. Try a little more Bass for kick drums, Voices for lyrics, or less Treble for sharp cymbals. Overall tone shifts the balance from warmer to brighter. Tap a gold value in Simple to reset it.\n\n"+
                "4. The line shows what EQ changes before volume adjustment. It does not measure your headphones. Simple adjustments keep imported bands and add automatic headroom. Advanced lets you edit each band.\n\n"+
                "5. Tap Save, give the tuning a name and find it again in My presets. Turn EQ off to bypass all filters, trim and matching. Restart the track for a clean checksum.")
                .setPositiveButton("Done",null).show();
    }
    private String readPreset(InputStream in)throws IOException{
        if(in==null)throw new IOException();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[4096];int n;
        while((n=in.read(buffer))!=-1){
            if(out.size()+n>Peq.IMPORT_BYTES)throw new IllegalArgumentException("Choose a text file up to 1 MiB.");
            out.write(buffer,0,n);
        }
        return out.toString("UTF-8");
    }
    private void builtin(String key){
        try(InputStream in=getAssets().open("presets/"+key+".txt")){
            load(Peq.parse(readPreset(in)).asBaseline());
        }catch(IOException|IllegalArgumentException e){message("Preset could not be loaded.");}
    }
    private void switches(){
        LinearLayout header=row(null,false);header.setPadding(dp(24),dp(20),dp(24),dp(10));
        text(header,"InEar ProPhile 8",20,PAPER);space(header,8);
        text(header,"Match the switches on both earpieces.\n1  ·  Treble     2  ·  Bass\nUp is on. Down is off.",15,GREY);
        space(header,6);text(header,"AutoEq  ·  Measured by crinacle",13,GOLD);
        String[] choices={"Both off","Bass only","Treble only","Both on"};
        new AlertDialog.Builder(this).setCustomTitle(header)
                .setItems(choices,(dlg,i)->builtin("PP8-"+new String[]{"00","01","10","11"}[i]))
                .setNegativeButton("Cancel",null).show();
    }
    private void importOptions(){
        if(locked){message("Unlock controls first.");return;}
        new AlertDialog.Builder(this).setTitle("Import a preset")
                .setMessage("In GraphWorks, export the parametric EQ as Equalizer APO text. Choose the .txt file or paste its filter lines here. You can review it before applying.")
                .setPositiveButton("Open file",(d,i)->pick(false))
                .setNeutralButton("Paste text",(d,i)->pastePreset())
                .setNegativeButton("Cancel",null).show();
    }
    private void pastePreset(){
        EditText field=new EditText(this);field.setMinLines(4);field.setMaxLines(8);
        field.setGravity(Gravity.TOP);field.setTextSize(14);
        field.setHint("Preamp: -2 dB\nFilter 1: ON PK Fc 1000 Hz Gain 1 dB Q 1");
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog entry=new AlertDialog.Builder(this).setTitle("Paste EQ text").setView(field)
                .setPositiveButton("Review",null).setNegativeButton("Cancel",null).show();
        entry.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                String text=field.getText().toString();
                if(text.getBytes(StandardCharsets.UTF_8).length>Peq.IMPORT_BYTES)throw new IllegalArgumentException("Use up to 1 MiB of text.");
                review(Peq.parse(text),entry);
            }catch(IllegalArgumentException bad){field.setError(bad.getMessage());}
        });
    }
    private void review(Peq parsed,AlertDialog entry){
        if(isFinishing()||isDestroyed())return;
        Peq.Response response=new Peq.Response(parsed,actualRate());
        boolean risk=response.trim+response.peak>.01;
        StringBuilder summary=new StringBuilder(fmt("%d bands  ·  Preamp %+.2f dB",parsed.bands.length,parsed.trim));
        if(parsed.tilt!=0)summary.append(fmt("\nTilt %+.2f dB/oct  ·  %s",parsed.tilt,Peq.MODES[parsed.scope]));
        if(risk)summary.append("\nBoosts could clip. Auto headroom will reduce the level.");
        summary.append("\n\nReplaces slot ").append(session.active==0?"A":"B").append(". EQ stays ").append(session.enabled?"on. Lower DAC volume first.":"off.").append("\n");
        for(int i=0;i<Math.min(12,parsed.bands.length);i++){
            Peq.Band b=parsed.bands[i];
            summary.append(fmt("\n%d   %s %s  %.1f Hz  %+.2f dB  Q %.2f",i+1,b.on?Peq.TYPES[b.kind]:"Off",b.ears==1?"L":b.ears==2?"R":"",b.hz,b.gain,b.q));
        }
        if(parsed.bands.length>12)summary.append("\n+ ").append(parsed.bands.length-12).append(" more included");
        new AlertDialog.Builder(this).setTitle(parsed.name).setMessage(summary.toString())
                .setPositiveButton("Import",(d,i)->{
                    if(risk)parsed.auto=true;
                    load(parsed);if(entry!=null)entry.dismiss();
                }).setNegativeButton("Cancel",null).show();
    }
    private void presets(){
        if(locked){message("Unlock controls in the menu first.");return;}
        ArrayList<String> labels=new ArrayList<>();
        labels.add("Dan Clark Audio E3 · AutoEq");
        labels.add("InEar ProPhile 8 · AutoEq");
        int[] builtins={4,5,6,7,0,1,2,3};
        for(int i:builtins)labels.add(Peq.FACTORY[i]);
        labels.add("Browse AutoEq…");labels.add("My presets");
        labels.add("Import GraphWorks / APO…");
        new AlertDialog.Builder(this).setTitle("Preset "+(session.active==0?"A":"B"))
                .setItems(labels.toArray(new String[0]),(dlg,i)->{
                    if(i==0){builtin("E3");return;}
                    if(i==1){switches();return;}
                    if(i==labels.size()-1){importOptions();return;}
                    if(i<2+builtins.length){load(Peq.factory(builtins[i-2]));return;}
                    if(i==2+builtins.length)autoLibrary();else myPresets();
                }).show();
    }
    private void autoLibrary(){
        if(!locked)new AutoEqBrowser(this,this::load);
    }
    private void restoreOriginal(){
        if(locked || current().original==null)return;
        Peq original=current().resetBaseline();
        new AlertDialog.Builder(this).setTitle("Restore "+original.name+"?")
                .setMessage("This resets the current edits. Your named presets stay saved.")
                .setPositiveButton("Restore",(d,w)->load(original)).setNegativeButton("Cancel",null).show();
    }
    private void myPresets(){
        if(locked){message("Unlock controls in the menu first.");return;}
        ArrayList<String> names=new ArrayList<>(library().getAll().keySet());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        AlertDialog.Builder menu=new AlertDialog.Builder(this).setTitle("My presets");
        if(names.isEmpty())menu.setMessage("Tap Save after tuning your headphones. Your presets will appear here, even offline.")
                .setPositiveButton("Save current",(d,w)->savePreset());
        else menu.setItems(names.toArray(new String[0]),(dlg,i)->{
            String key=names.get(i);
            Peq copy=Peq.restore(library().getString(key,""));
            String source=copy.original==null?"":("Baseline  ·  "+copy.resetBaseline().name+"\n");
            new AlertDialog.Builder(this).setTitle(key)
                    .setMessage(source+copy.bands.length+" bands  ·  "+fmt("%+.2f dB/oct",copy.tilt)+
                            "\nLoads into the active slot. EQ stays "+(session.enabled?"on. Lower DAC volume first.":"off."))
                    .setPositiveButton("Load",(d,w)->load(copy)).setNegativeButton("Cancel",null)
                    .setNeutralButton("Delete",(d,w)->new AlertDialog.Builder(this).setTitle("Delete "+key+"?")
                    .setPositiveButton("Delete",(dd,ww)->library().edit().remove(key).apply())
                    .setNegativeButton("Cancel",null).show()).show();
        });
        menu.setNegativeButton("Cancel",null).show();
    }
    private void savePreset(){
        EditText field=new EditText(this);field.setSingleLine();
        field.setText(current().name);field.selectAll();
        new AlertDialog.Builder(this).setTitle("Save a preset").setView(field)
                .setPositiveButton("Save",(dialog,i)->{
                    String key=Peq.clean(field.getText().toString());
                    Runnable store=()->{
                        current().name=key;library().edit().putString(key,current().stored()).apply();
                        commit();message("Saved "+key);
                    };
                    if(library().contains(key))new AlertDialog.Builder(this).setTitle("Replace "+key+"?")
                            .setPositiveButton("Replace",(d,w)->store.run()).setNegativeButton("Cancel",null).show();
                    else store.run();
                }).setNegativeButton("Cancel",null).show();
    }
    private void options(){
        String[] actions={locked?"Unlock controls":"Lock controls","Save preset…","Import text…","Export text…",
                session.active==0?"Copy A to B":"Copy B to A","Reset to flat","About this EQ","Listening guide"};
        new AlertDialog.Builder(this).setItems(actions,(dlg,i)->{
            if(locked && i!=0 && i!=6 && i!=3 && i!=7){message("Unlock controls first.");return;}
            switch(i){
                case 0->{locked=!locked;prefs.edit().putBoolean("locked",locked).apply();refresh();}
                case 1->savePreset();
                case 2->importOptions();
                case 3->pick(true);
                case 4->new AlertDialog.Builder(this).setTitle("Replace the other slot?")
                        .setPositiveButton("Copy",(d,w)->{session.slots[1-session.active]=Peq.restore(current().stored());commit();})
                        .setNegativeButton("Cancel",null).show();
                case 5->load(new Peq());
                case 7->guide();
                case 6->new AlertDialog.Builder(this).setTitle("USB Direct EQ").setMessage(
                        BuildConfig.VERSION_NAME+"  ·  64-bit processing\n\nEQ affects only music sent to an external USB DAC. It leaves the sample rate unchanged. The editor previews 48 kHz when idle.\n\n"+
                        "Overall tone and Tilt share a 633 Hz pivot. Positive tilt brightens the sound. Negative tilt adds warmth. Each band affects stereo, left or right. Adjust Q to narrow or widen the filter. Auto headroom adds attenuation for predicted boosts. Preamp sets a minimum cut. Level match estimates loudness using A-weighted pink noise and turns down the louder preset.\n\n"+
                        "USB playback is buffered. Changes may take a moment. To verify original samples, switch EQ off and restart the track.\n\n"+
                        "AutoEq presets © Jaakko Pasanen (MIT). E3 measured by oratory1990. ProPhile 8 measured by crinacle.\n\n"+
                        "Text presets support PK, LSC, HSC, channel and preamp. Exports include the recommended preamp when Auto is enabled and exclude A/B matching.")
                        .setPositiveButton("Close",null).show();
            }
        }).show();
    }
    private void pick(boolean output){
        Intent intent=new Intent(output?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(output?"text/plain":"*/*");
        if(output){
            Peq p=Peq.parse(current().text());
            p.trim=session.response(actualRate()).preamp;
            if(p.trim< -60){message("This preset needs more than 60 dB of trim. Reduce boosts before exporting.");return;}
            // Keep large exports outside the Activity state bundle.
            prefs.edit().putString("export-pending",p.text()).apply();
            intent.putExtra(Intent.EXTRA_TITLE,p.name+".txt");
        }
        try{startActivityForResult(intent,output?EXPORT:IMPORT);}
        catch(ActivityNotFoundException e){message("No file picker available");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        String snapshot=request==EXPORT?prefs.getString("export-pending",null):null;
        if(request==EXPORT)prefs.edit().remove("export-pending").apply();
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){message("Choose a document from Files.");return;}

        new Thread(()->{
            try{
                if(request==EXPORT && snapshot!=null){
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();
                        out.write(snapshot.getBytes(StandardCharsets.UTF_8));
                    }
                    runOnUiThread(()->message("Preset exported"));
                }else if(request==IMPORT){
                    Peq parsed;
                    try(InputStream in=getContentResolver().openInputStream(uri)){
                        parsed=Peq.parse(readPreset(in));
                    }
                    runOnUiThread(()->review(parsed,null));
                }
            }catch(IOException|RuntimeException e){
                String why=e instanceof IllegalArgumentException?e.getMessage():"Could not open document.";
                runOnUiThread(()->message("Preset unchanged. "+why));
            }
        },"EQ preset file").start();
    }
}

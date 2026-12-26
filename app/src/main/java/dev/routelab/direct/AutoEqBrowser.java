package dev.routelab.direct;

import android.app.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.util.AtomicFile;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

/** Opened explicitly from the editor. Network activity is restricted to the public catalog
 * and a chosen model. A refresh never edits a working copy or the user's preset library. */
final class AutoEqBrowser {
    private static final int PAPER=0xfff5f3ef,MUTED=0xffafb6c0,GOLD=0xffffcb81,PANEL=0xff252a30,BASE=0xff101214;
    private static final int INDEX_LIMIT=3<<20;
    private static final long DAY=86400000L;
    private final Activity activity;
    private final Consumer<Peq> onLoad;
    private final Dialog dialog;
    private final TextView status,refresh;
    private final TextView[] groups=new TextView[4];
    private final EditText search;
    private final ListView list;
    private final Models adapter=new Models();
    private Map<String,AutoEq.Model> local;
    private List<AutoEq.Model> data=Collections.emptyList();
    private String origin="Loading offline catalog…";
    private int group;
    private boolean force;

    AutoEqBrowser(Activity a,Consumer<Peq> apply){
        activity=a;onLoad=apply;
        dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
        LinearLayout body=column();body.setBackgroundColor(BASE);
        body.setPadding(dp(14),dp(6),dp(14),0);
        LinearLayout top=line(body);
        TextView back=label("‹  EQ",16,GOLD);back.setMinHeight(dp(48));back.setMinWidth(dp(66));
        back.setOnClickListener(v->dialog.dismiss());top.addView(back);
        TextView title=label("AutoEq",20,PAPER);title.setGravity(Gravity.CENTER);
        top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        refresh=label("Refresh",14,GOLD);refresh.setGravity(Gravity.CENTER);
        refresh.setMinHeight(dp(48));refresh.setMinWidth(dp(66));refresh.setEnabled(false);
        refresh.setOnClickListener(v->check(true));top.addView(refresh);
        search=new EditText(a);search.setHint("Search by brand or model");search.setSingleLine(true);
        search.setTextSize(16);search.setTextColor(PAPER);search.setHintTextColor(MUTED);
        search.setPadding(dp(13),0,dp(13),0);search.setImeOptions(EditorInfo.IME_ACTION_DONE);
        search.setContentDescription("Search headphones");paint(search,PANEL);
        body.addView(search,-1,dp(48));
        LinearLayout filters=line(body);filters.setPadding(0,dp(10),0,dp(6));
        for(int i=0;i<groups.length;i++){
            final int id=i;
            TextView t=label(AutoEq.GROUPS[i],i==1?12:13,PAPER);
            t.setGravity(Gravity.CENTER);groups[i]=t;
            t.setOnClickListener(v->{group=id;filter();});
            filters.addView(t,new LinearLayout.LayoutParams(0,dp(40),i==1?1.5f:1));
        }
        status=label("",13,MUTED);status.setMinHeight(dp(32));body.addView(status);
        list=new ListView(a);list.setAdapter(adapter);list.setDividerHeight(1);list.setFastScrollEnabled(true);
        list.setOnItemClickListener((parent,v,i,id)->choose(adapter.getItem(i)));
        body.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        TextView info=label("Search stays on this device. AutoEq checks GitHub daily when opened and requests the preset you choose. Saved tunings stay local.",12,MUTED);
        info.setPadding(0,dp(10),0,dp(14));body.addView(info);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){filter();}
            public void afterTextChanged(Editable e){}
        });
        dialog.setContentView(body);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();filter();
        new Thread(()->{
            try{
                Map<String,AutoEq.Model> built=AutoEq.bundled(a.getAssets().open("autoeq/models.tsv"));
                String previous=cached("models.md",INDEX_LIMIT);
                List<AutoEq.Model> extra=Collections.emptyList();
                if(previous!=null)try{extra=AutoEq.remote(previous,built);}catch(IOException ignored){}
                List<AutoEq.Model> initial=AutoEq.merge(built,extra);
                boolean recent=!extra.isEmpty() && fresh("models.md");
                ui(()->{
                    local=built;data=initial;refresh.setEnabled(true);
                    origin=recent?"Catalog up to date":"Offline library";filter();
                    if(!recent)check(false);
                });
            }catch(IOException|RuntimeException e){ui(()->status.setText("Could not open the offline library."));}
        },"AutoEq offline").start();
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){
        LinearLayout v=new LinearLayout(activity);v.setOrientation(LinearLayout.VERTICAL);return v;
    }
    private LinearLayout line(LinearLayout parent){
        LinearLayout v=new LinearLayout(activity);v.setGravity(Gravity.CENTER_VERTICAL);parent.addView(v,-1,-2);return v;
    }
    private void paint(View v,int color){
        GradientDrawable g=new GradientDrawable();g.setCornerRadius(dp(12));g.setColor(color);v.setBackground(g);
    }
    private TextView label(String s,int sp,int color){
        TextView t=new TextView(activity);t.setText(s);t.setTextColor(color);t.setTextSize(sp);
        t.setGravity(Gravity.CENTER_VERTICAL);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;
    }
    private void ui(Runnable r){
        activity.runOnUiThread(()->{
            if(dialog.isShowing() && !activity.isFinishing() && !activity.isDestroyed())r.run();
        });
    }
    private void filter(){
        for(int i=0;i<groups.length;i++){
            TextView g=groups[i];g.setSelected(i==group);paint(g,i==group?GOLD:0);
            g.setTextColor(i==group?BASE:MUTED);
        }
        String query=AutoEq.key(search.getText().toString());
        adapter.shown.clear();
        for(AutoEq.Model m:data)if((group==0 || m.group==group) && m.search.contains(query))adapter.shown.add(m);
        adapter.notifyDataSetChanged();list.setSelection(0);
        int n=adapter.getCount();
        status.setText(!data.isEmpty() && n==0?"No match. Try a shorter name or choose All.":
                (data.isEmpty()?"":n+(n==1?" match":" models")+"  ·  ")+origin);
    }
    private final class Models extends BaseAdapter {
        final ArrayList<AutoEq.Model> shown=new ArrayList<>();
        public int getCount(){return shown.size();}
        public AutoEq.Model getItem(int i){return shown.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View recycle,ViewGroup parent){
            LinearLayout row=(LinearLayout)recycle;
            if(row==null){
                row=column();row.setPadding(dp(5),dp(11),dp(6),dp(11));
                row.addView(label("",16,PAPER));row.addView(label("",13,MUTED));
            }
            AutoEq.Model model=getItem(i);
            ((TextView)row.getChildAt(0)).setText(model.name);
            ((TextView)row.getChildAt(1)).setText(model.provider+"  ·  "+model.rig+(model.offset<0?"  ·  Online":""));
            return row;
        }
    }
    private File file(String key){return new File(activity.getFilesDir(),"autoeq-"+key);}
    private boolean fresh(String key){
        long age=System.currentTimeMillis()-file(key).lastModified();return age>=0 && age<DAY;
    }
    private String cached(String key,int limit){
        synchronized(AutoEqBrowser.class){
            try(InputStream input=new AtomicFile(file(key)).openRead()){return AutoEq.read(input,limit);}
            catch(IOException bad){return null;}
        }
    }
    private void cache(String key,String raw){
        synchronized(AutoEqBrowser.class){
            AtomicFile output=new AtomicFile(file(key));
            FileOutputStream stream=null;
            try{
                stream=output.startWrite();stream.write(raw.getBytes(StandardCharsets.UTF_8));output.finishWrite(stream);
            }catch(IOException bad){if(stream!=null)output.failWrite(stream);}
        }
    }
    private void check(boolean manual){
        if(local==null || !refresh.isEnabled())return;
        force=manual;refresh.setEnabled(false);origin="Checking GitHub…";filter();
        new Thread(()->{
            try{
                String latest=AutoEq.download("README.md",INDEX_LIMIT);
                List<AutoEq.Model> models=AutoEq.merge(local,AutoEq.remote(latest,local));
                cache("models.md",latest);
                ui(()->{data=models;origin="Catalog up to date";refresh.setEnabled(true);filter();});
            }catch(IOException|RuntimeException unavailable){
                ui(()->{origin="Offline  ·  Saved catalog";refresh.setEnabled(true);filter();});
            }
        },"AutoEq index").start();
    }
    private void choose(AutoEq.Model model){
        AlertDialog progress=new AlertDialog.Builder(activity).setTitle(model.name)
                .setMessage("Checking for the latest preset…").setNegativeButton("Cancel",null).show();
        boolean update=force;
        new Thread(()->{
            String key=model.cacheKey();
            String saved=cached(key,Peq.IMPORT_BYTES);
            Peq selected=null;
            String source="Saved AutoEq copy";
            if(update || saved==null || !fresh(key)){
                try{
                    String latest=AutoEq.download(model.target(),Peq.IMPORT_BYTES);
                    selected=model.prepare(latest);source="Latest from GitHub";cache(key,latest);
                }catch(IOException|RuntimeException ignored){ /* fall back to the last good copy */ }
            }
            if(selected==null && saved!=null)try{selected=model.prepare(saved);}catch(IllegalArgumentException ignored){}
            if(selected==null && model.offset>=0){
                try(InputStream in=activity.getAssets().open("autoeq/presets.txt")){
                    selected=model.offline(in);source="Bundled AutoEq copy";
                }catch(IOException|RuntimeException ignored){}
            }
            final Peq p=selected;final String from=source;
            ui(()->{
                if(!progress.isShowing())return;
                progress.dismiss();
                if(p==null){
                    new AlertDialog.Builder(activity).setTitle("Preset unavailable")
                            .setMessage("Connect to the internet to fetch this model. Your settings are unchanged.")
                            .setPositiveButton("OK",null).show();return;
                }
                new AlertDialog.Builder(activity).setTitle(model.name)
                        .setMessage(model.provider+"  ·  "+model.rig+"\n"+from+"\n\n"+
                                p.bands.length+" filters  ·  "+p.trim+" dB preamp\nAuto headroom is on.\n\n"+
                                "Replaces the active EQ slot. Saved presets stay intact. Lower DAC volume if EQ is on.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Use baseline",(d,w)->{
                            dialog.dismiss();onLoad.accept(p);
                        }).show();
            });
        },"AutoEq preset").start();
    }
}

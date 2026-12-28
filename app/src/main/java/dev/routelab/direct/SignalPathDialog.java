package dev.routelab.direct;

import android.app.*;
import android.content.SharedPreferences;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.Arrays;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A bottom sheet on phones and a floating panel on the unfolded display. */
final class SignalPathDialog extends Dialog {
    private static final int PANEL=0xff222223, GOLD=0xffffd599, WHITE=0xfffaf9f6,
            SECONDARY=0xffc5c5c8, MINT=0xff80e2b6;
    private static final int EQ=2, GREY=0xffafb6bf;
    private boolean eqActive;
    private final boolean wide,compact;
    private final int gutter,node,indent;
    private final LinearLayout body,heading;
    private final ScrollView scroll;
    private final Runnable compare;
    private Object[] previous;
    private int expanded=-1;

    SignalPathDialog(Activity owner,Runnable compare){
        super(owner,android.R.style.Theme_Material_Dialog_NoActionBar);
        this.compare=compare;
        Configuration config=owner.getResources().getConfiguration();
        wide=config.screenWidthDp>=560;
        compact=config.screenHeightDp<690;
        gutter=wide?26:compact?20:22;
        node=wide?42:compact?37:39;
        indent=node+(wide?17:compact?13:15);
        setTitle("Signal Path");
        Window window=getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(.67f);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        FrameLayout veil=new FrameLayout(getContext());
        veil.setOnClickListener(v->dismiss());
        veil.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        veil.setPadding(0,dp(wide?20:12),0,dp(wide?20:0));
        LinearLayout sheet=layout(false);
        sheet.setClickable(true);
        GradientDrawable panel=shape(PANEL,wide?21:23);
        if(!wide){
            float r=dp(23);
            panel.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});
        }
        sheet.setBackground(panel);
        sheet.setClipToOutline(true);
        veil.addView(sheet,new FrameLayout.LayoutParams(wide?dp(438):MATCH_PARENT,WRAP_CONTENT,wide?Gravity.CENTER:Gravity.BOTTOM));
        LinearLayout header=layout(true);
        header.setGravity(Gravity.TOP);
        header.setPadding(dp(gutter),dp(compact?12:16),dp(10),dp(compact?6:10));
        sheet.addView(header,MATCH_PARENT,WRAP_CONTENT);
        heading=layout(false);
        heading.setPadding(0,dp(5),0,0);
        header.addView(heading,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        ImageButton close=new ImageButton(getContext());
        close.setContentDescription("Close Signal Path");
        close.setImageResource(R.drawable.path_close);
        close.setColorFilter(0xffdadada);
        close.setBackground(ripple());
        close.setOnClickListener(v->dismiss());
        header.addView(close,dp(48),dp(48));
        scroll=new ScrollView(getContext());
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        body=layout(false);
        body.setPadding(dp(gutter),0,dp(gutter),dp(12));
        scroll.addView(body,MATCH_PARENT,WRAP_CONTENT);
        sheet.addView(scroll,MATCH_PARENT,WRAP_CONTENT);
        setContentView(veil);
        window.setLayout(MATCH_PARENT,MATCH_PARENT);
    }

    void refresh(Playback p){
        SharedPreferences prefs=EqSession.prefs(p);
        UsbReceipt receipt=p.receipt();
        // Ignore playhead ticks. Leave the open row, focus and scroll position untouched.
        Object[] next={p.item,p.receiver,p.direct,p.shared,p.playing,p.loading,p.networkPaused,
                p.testing,p.usb.armed,p.usb.checking,p.usb.validated,p.usb.problem,p.usb.label(),
                p.outputRate,p.sampleFormat,p.usbClass,p.output,p.routeLabel(),p.proof,p.lastTest,p.message,receipt,
                receipt!=null && receipt.verified,prefs.getBoolean("enabled",false)};
        if(Arrays.equals(previous,next))return;
        previous=next;
        drawPath(new SignalPath(p,prefs));
    }

    private void drawPath(SignalPath path){
        heading.removeAllViews();
        body.removeAllViews();
        LinearLayout title=layout(true);
        heading.addView(title,MATCH_PARENT,WRAP_CONTENT);
        TextView name=text("Signal Path",wide?25:23,WHITE,true);
        LinearLayout state=layout(true);
        if(path.verified)state.addView(icon(R.drawable.path_check,MINT,20),dp(21),dp(21));
        else state.addView(light(),dp(24),dp(24));
        TextView status=text(path.status,17,GOLD,false);
        status.setPadding(dp(3),0,0,0);
        state.addView(status);
        name.measure(0,0);
        state.measure(0,0);
        int available=dp((wide?438:getContext().getResources().getConfiguration().screenWidthDp)-gutter-58);
        boolean stack=name.getMeasuredWidth()+state.getMeasuredWidth()+dp(9)>available;
        if(stack){title.setOrientation(LinearLayout.VERTICAL);title.setGravity(Gravity.START);}
        else name.setPadding(0,0,dp(9),0);
        title.addView(name);
        title.addView(state);
        TextView hint=text("Tap a stage for details",14,SECONDARY,false);
        hint.setPadding(0,dp(4),0,0);
        heading.addView(hint);
        stage(0,path.source);
        stage(1,path.player);
        eqActive=path.eqActive;
        stage(EQ,path.eq);
        stage(3,path.output);
        divider();
        stage(4,path.endpoint);
        divider();

        int tint=path.verified?MINT:path.eqBypassed?GREY:GOLD;
        LinearLayout result=layout(true);
        result.setPadding(0,dp(compact?10:14),0,dp(5));
        result.addView(icon(path.badge,tint,19),dp(20),dp(20));
        TextView heading=text(path.headline,15,tint,true);
        heading.setPadding(dp(7),0,0,0);
        result.addView(heading);
        body.addView(result);
        body.addView(text(path.note,14,SECONDARY,false));
        if(path.compare){
            TextView button=action("Compare reference…");
            button.setOnClickListener(v->compare.run());
        }
        TextView record=action(path.verified?"View test record":"Diagnostics");
        TextView details=text(path.diagnostics,13,SECONDARY,false);
        details.setTextIsSelectable(true);
        body.addView(details,MATCH_PARENT,WRAP_CONTENT);
        disclosure(record,details,5);
        if(expanded>=0)reveal();
    }

    private void stage(int index,SignalPath.Stage stage){
        boolean endpoint=index==4;
        boolean muted=index==EQ && !eqActive;
        LinearLayout section=new LinearLayout(getContext()){
            private final Paint wire=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                if(endpoint)return;
                wire.setColor(0xff898989);
                wire.setStrokeWidth(dp(1));
                float x=dp(node)/2f,y=getChildAt(0).getHeight()/2f;
                c.drawLine(x,index==0?y:0,x,index==3?y:getHeight(),wire);
            }
        };
        section.setWillNotDraw(false);
        section.setOrientation(LinearLayout.VERTICAL);
        body.addView(section,MATCH_PARENT,WRAP_CONTENT);
        LinearLayout row=layout(true);
        row.setMinimumHeight(dp(compact?63:wide?74:71));
        row.setPadding(0,dp(8),0,dp(8));
        row.setBackground(ripple());
        section.addView(row,MATCH_PARENT,WRAP_CONTENT);
        ImageView glyph=icon(stage.icon(),endpoint?GOLD:WHITE,endpoint?24:21);
        GradientDrawable disk=shape(endpoint?0xff343435:PANEL,endpoint?11:node);
        if(!endpoint)disk.setStroke(Math.round(dp(1)*1.3f),0xffb9b9b8);
        glyph.setBackground(disk);
        row.addView(glyph,dp(node),dp(node));
        LinearLayout copy=layout(false);
        copy.setPadding(dp(indent-node),0,dp(4),0);
        row.addView(copy,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        TextView label=text(stage.title(),wide||endpoint?18:17,muted?SECONDARY:WHITE,true);
        if(!endpoint){
            Drawable marker=muted?new InsetDrawable(shape(GREY,4),dp(6)):new SignalLight();
            marker.setBounds(0,0,dp(19),dp(19));
            label.setCompoundDrawablesRelative(null,null,marker,null);
            label.setCompoundDrawablePadding(dp(4));
        }
        copy.addView(label,WRAP_CONTENT,WRAP_CONTENT);
        TextView value=text(stage.subtitle(),endpoint?14:wide?16:15,muted?GREY:endpoint?SECONDARY:GOLD,false);
        value.setPadding(0,dp(2),0,0);
        copy.addView(value);
        ImageView arrow=icon(R.drawable.path_arrow,0xffadadaf,16);
        row.addView(arrow,dp(17),dp(24));
        TextView more=text(stage.explanation(),14,0xffdadada,false);
        more.setPadding(dp(indent),0,dp(4),dp(12));
        section.addView(more,MATCH_PARENT,WRAP_CONTENT);
        disclosure(row,more,index);
    }

    private final View[] toggles=new View[6];
    private final TextView[] explanations=new TextView[6];
    private void disclosure(View button,TextView info,int index){
        toggles[index]=button;
        explanations[index]=info;
        button.setFocusable(true);
        button.setOnClickListener(v->{
            int old=expanded;
            expanded=old==index?-1:index;
            if(old>=0)showDetail(old);
            if(expanded>=0){showDetail(expanded);reveal();}
        });
        showDetail(index);
    }
    private void showDetail(int index){
        boolean open=expanded==index;
        View toggle=toggles[index];
        explanations[index].setVisibility(open?View.VISIBLE:View.GONE);
        String state=open?"Collapse":"Expand";
        if(toggle instanceof LinearLayout row){
            row.getChildAt(2).setRotation(open?90:0);
            ImageView glyph=(ImageView)row.getChildAt(0);
            boolean muted=index==EQ && !eqActive;
            glyph.setColorFilter(muted?GREY:open || index==4?GOLD:WHITE);
            if(index!=4){
                GradientDrawable bg=(GradientDrawable)glyph.getBackground();
                bg.setStroke(Math.round(dp(1)*1.3f),muted?0xff81868b:open?GOLD:0xffb9b9b8);
                bg.setColor(open?(muted?0xff303336:0xff302a22):PANEL);
            }
            LinearLayout copy=(LinearLayout)row.getChildAt(1);
            toggle.setContentDescription(((TextView)copy.getChildAt(0)).getText()+", "+
                    ((TextView)copy.getChildAt(1)).getText()+". "+state);
        }else{
            TextView text=(TextView)toggle;
            text.setContentDescription(text.getText()+". "+state);
            Drawable arrow=getContext().getDrawable(open?R.drawable.path_down:R.drawable.path_arrow);
            arrow.setTint(GOLD);
            arrow.setBounds(0,0,dp(16),dp(16));
            text.setCompoundDrawablesRelative(arrow,null,null,null);
            text.setCompoundDrawablePadding(dp(4));

        }
    }
    private void reveal(){
        scroll.post(()->{
            if(expanded<0)return;
            Rect area=new Rect();
            View start=toggles[expanded],end=explanations[expanded];
            start.getDrawingRect(area);
            body.offsetDescendantRectToMyCoords(start,area);
            int first=area.top;
            end.getDrawingRect(area);
            body.offsetDescendantRectToMyCoords(end,area);
            int last=area.bottom+dp(10)-scroll.getHeight();
            int current=scroll.getScrollY();
            if(first<current)scroll.scrollTo(0,first);
            else if(last>current)scroll.scrollTo(0,Math.min(first,last));
        });
    }
    private int dp(int n){return Math.round(n*getContext().getResources().getDisplayMetrics().density);}
    private LinearLayout layout(boolean horizontal){
        LinearLayout v=new LinearLayout(getContext());
        v.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        v.setGravity(horizontal?Gravity.CENTER_VERTICAL:Gravity.START);
        return v;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView v=new TextView(getContext());
        v.setText(value);
        v.setTextSize(size);
        v.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        v.setLineSpacing(dp(2),1);
        return v;
    }
    private TextView action(String label){
        TextView button=text(label,14,GOLD,true);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setMinHeight(dp(48));
        button.setBackground(ripple());
        body.addView(button,MATCH_PARENT,WRAP_CONTENT);
        return button;
    }
    private void divider(){
        View v=new View(getContext());
        v.setBackgroundColor(0x21ffffff);
        body.addView(v,MATCH_PARENT,Math.max(1,dp(1)/2));
    }
    private ImageView icon(int resource,int color,int size){
        ImageView v=new ImageView(getContext());
        v.setImageResource(resource);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if(size>=21){
            int pad=dp((node-size)/2);
            v.setPadding(pad,pad,pad,pad);
        }
        v.setColorFilter(color);
        return v;
    }
    private ImageView light(){
        ImageView v=new ImageView(getContext());
        v.setScaleType(ImageView.ScaleType.FIT_XY);
        v.setImageDrawable(new SignalLight());
        return v;
    }
    private GradientDrawable shape(int color,int radius){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }
    private RippleDrawable ripple(){
        return new RippleDrawable(ColorStateList.valueOf(0x25ffffff),null,shape(WHITE,10));
    }
}

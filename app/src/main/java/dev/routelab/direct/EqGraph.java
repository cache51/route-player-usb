package dev.routelab.direct;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** The graph is a filter preview, never a measurement of the headphones. */
final class EqGraph extends View {
    interface Listener {
        void select(int index);
        void begin();
        void move(double hz,double gain);
        void end(boolean cancel);
    }
    private final Listener listener;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final float density;
    private final RectF box=new RectF();
    private int selected,drag=-1;
    private float dx,dy;
    private Peq profile;
    private Peq.Response response;
    private final int gold=0xffffca80,mint=0xff72d6bd;
    private final Typeface medium=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private static final int[] TICKS={20,30,40,50,60,70,80,90,100,200,300,400,500,600,700,800,900,1000,2000,3000,4000,5000,6000,7000,8000,9000,10000,20000};
    // Page the handles only. Every enabled band contributes to the response.
    private static final int PAGE=10;
    private final float[] nodes=new float[PAGE*2];
    private int first,end,extent=12;
    private boolean simple;

    EqGraph(Context c,Listener listener){
        super(c);
        density=getResources().getDisplayMetrics().density;
        this.listener=listener;
        setClickable(true);
    }
    void bind(Peq p,Peq.Response r,int index,boolean compact){
        profile=p;response=r;selected=index;
        simple=compact;first=selected/PAGE*PAGE;end=Math.min(first+PAGE,p.bands.length);
        if(drag<0)extent=Math.max(simple?4:8,(int)Math.ceil(r.span/4)*4);
        setClickable(!simple);
        setContentDescription(simple?"EQ preview from bass through voices to treble.":"Filter response preview. Selected band "+(index+1)+". Use the sliders for precise changes.");
        invalidate();
    }
    private float d(float n){return density*n;}
    private float x(double f){return box.left+box.width()*(float)(Math.log10(f/20)/3);}
    private float y(double db){return box.centerY()-box.height()*(float)db/(extent*2);}
    private void stroke(Canvas canvas,int color,float width){
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(d(width));ink.setColor(color);
        canvas.drawPath(path,ink);
    }
    private void line(Canvas c,float x,float y,float x2,float y2,int color){
        ink.setStrokeWidth(d(.8f));ink.setColor(color);c.drawLine(x,y,x2,y2,ink);
    }
    private void label(Canvas c,String s,float x,float y,float size,int color){
        ink.setStyle(Paint.Style.FILL);ink.setColor(color);ink.setTextSize(d(size));ink.setTypeface(medium);
        ink.setTextAlign(Paint.Align.CENTER);c.drawText(s,x,y-(ink.ascent()+ink.descent())/2,ink);
    }
    private void curve(Canvas c,int ear,int color){
        path.reset();
        int count=(int)(box.width()/density*1.35);
        for(int i=0;i<=count;i++){
            double t=i/(double)count;
            float px=box.left+(float)t*box.width();
            float py=y(response.db(20*Math.pow(1000,t),ear));
            if(i==0)path.moveTo(px,py);else path.lineTo(px,py);
        }
        ink.setStrokeJoin(Paint.Join.ROUND);
        stroke(c,(color&0x00ffffff)|0x18000000,5);
        stroke(c,color,2.1f);
        path.lineTo(box.right,box.bottom);path.lineTo(box.left,box.bottom);path.close();
        ink.setStyle(Paint.Style.FILL);
        ink.setShader(new LinearGradient(0,box.top,0,box.bottom,(color&0xffffff)|0x62000000,color&0xffffff,Shader.TileMode.CLAMP));
        c.drawPath(path,ink);ink.setShader(null);
    }
    @Override protected void onDraw(Canvas c){
        if(profile==null)return;
        box.set(d(34),d(15),getWidth()-d(17),getHeight()-d(30));
        if(box.width()<d(40) || box.height()<d(60))return;
        for(int f:TICKS){
            float px=x(f);
            if(simple && f!=20 && f!=200 && f!=2000 && f!=20000)continue;
            boolean major=simple||f==20||f==100||f==1000||f==10000||f==20000;
            line(c,px,box.top,px,box.bottom,major?0x23ffffff:0x0fffffff);
            if(major || (box.width()>d(265) && (f==50||f==200||f==500||f==2000||f==5000)))
                label(c,f<1000?""+f:(f/1000)+"k",px,box.bottom+d(16),10,0xffadb2bb);
        }
        for(int db=-extent;db<=extent;db+=extent/2){
            float py=y(db);
            line(c,box.left,py,box.right,py,db==0?0x55ffffff:0x1fffffff);
            label(c,(db>0?"+":"")+db,d(14),py,10,db==0?0xffeee9e1:0xffa6a9b2);
        }
        c.save();c.clipRect(box);
        if(response.split)curve(c,2,mint);
        curve(c,1,gold);
        if(simple){c.restore();return;}
        float sx=x(profile.bands[selected].hz);
        line(c,sx,box.top,sx,box.bottom,0x70ffcf82);
        c.restore();
        for(int z=first;z<=end;z++){
            if(z==selected)continue;
            int i=z==end?selected:z;
            Peq.Band b=profile.bands[i];
            float px=nodes[(i-first)*2]=x(b.hz);
            float py=nodes[(i-first)*2+1]=Math.max(box.top,Math.min(box.bottom,y(response.db(b.hz,b.ears==2?2:1))));
            int accent=!b.on?0xff7b8591:b.ears==2?mint:gold;
            boolean focus=i==selected;
            ink.setStyle(Paint.Style.FILL);
            if(focus){
                ink.setColor((accent&0xffffff)|0x38_000000);
                c.drawCircle(px,py,d(14),ink);
            }
            ink.setColor(focus?accent:0xff191c20);c.drawCircle(px,py,d(focus?9:5),ink);
            ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(d(1.6f));ink.setColor(accent);
            c.drawCircle(px,py,d(focus?9:5),ink);
            if(focus && i<99)label(c,""+(i+1),px,py,11,0xff191614);
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(simple || !isEnabled() || profile==null)return false;
        float px=e.getX(),py=e.getY();
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN -> {
                double best=d(26);
                int nearest=-1;
                for(int i=first;i<end;i++){
                    double dist=Math.hypot(nodes[(i-first)*2]-px,nodes[(i-first)*2+1]-py);
                    if(dist<best){nearest=i;best=dist;}
                }
                if(nearest<0)return false;
                drag=nearest;
                dx=nodes[(drag-first)*2]-px;
                dy=profile.bands[drag].on?y(profile.bands[drag].gain)-py:0;
                getParent().requestDisallowInterceptTouchEvent(true);
                listener.select(drag);listener.begin();
            }
            case MotionEvent.ACTION_MOVE -> {
                if(drag<0)return false;
                double pos=Math.max(0,Math.min(1,(px+dx-box.left)/box.width()));
                double gain=Math.max(-24,Math.min(24,2*extent*(box.centerY()-py-dy)/box.height()));
                listener.move(Math.round(20*Math.pow(1000,pos)),Math.round(gain*10)/10.0);
            }
            case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> {
                if(drag>=0){
                    drag=-1;getParent().requestDisallowInterceptTouchEvent(false);
                    boolean cancel=e.getActionMasked()==MotionEvent.ACTION_CANCEL;
                    listener.end(cancel);if(!cancel)performClick();
                }
            }
        }
        return true;
    }
}

package dev.routelab.direct;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** One steady gold light. Size includes the halo, but not the button's touch padding. */
final class SignalLight extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path rays=new Path();
    private final Shader halo=new RadialGradient(0,0,1,
            new int[]{0xfffffff0,0xffffeeab,0xffffbe4d,0x92ffa527,0x35ff9d21,0x00ff9418},
            new float[]{0,.145f,.24f,.38f,.62f,1},Shader.TileMode.CLAMP);
    private boolean verified;

    SignalLight(){
        rays.moveTo(0,-.86f);
        rays.cubicTo(.09f,-.23f,.23f,-.09f,.86f,0);
        rays.cubicTo(.23f,.09f,.09f,.23f,0,.86f);
        rays.cubicTo(-.09f,.23f,-.23f,.09f,-.86f,0);
        rays.cubicTo(-.23f,-.09f,-.09f,-.23f,0,-.86f);
        rays.close();
    }
    void verified(boolean value){
        if(verified!=value){ verified=value; invalidateSelf(); }
    }
    @Override public void draw(Canvas canvas){
        Rect b=getBounds();
        canvas.save();
        canvas.translate(b.exactCenterX(),b.exactCenterY());
        float r=Math.min(b.width(),b.height())*.5f;
        canvas.scale(r,r);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x9affbb52);
        canvas.drawPath(rays,paint);
        paint.setColor(Color.WHITE);
        paint.setShader(halo);
        canvas.drawCircle(0,0,1,paint);
        paint.setShader(null);
        paint.setColor(0xfffffff1);
        canvas.drawCircle(0,0,.175f,paint);
        if(verified){
            paint.setColor(0xff80e2b6);
            canvas.drawCircle(.72f,.72f,.35f,paint);
            paint.setColor(0xff12342a);
            paint.setStrokeWidth(.093f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(.56f,.72f,.67f,.83f,paint);
            canvas.drawLine(.67f,.83f,.89f,.60f,paint);
        }
        canvas.restore();
    }
    @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}

// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Non-destructive overlay: drawn over the ImageView, not into saved frames. */
final class ProbeOverlay extends View {
    boolean enabled=false;
    float x=.5f,y=.5f,size=.2f;
    int bitmapW=0,bitmapH=0;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    ProbeOverlay(Context context){super(context);setClickable(false);}
    void configure(boolean enabled,float x,float y,float size,int w,int h){
        this.enabled=enabled;this.x=x;this.y=y;this.size=size;
        bitmapW=w;bitmapH=h;invalidate();
    }
    float[] pictureArea(){
        if(bitmapW<=0||bitmapH<=0||getWidth()<=0||getHeight()<=0)return null;
        float scale=Math.min(getWidth()/(float)bitmapW,getHeight()/(float)bitmapH);
        float width=bitmapW*scale,height=bitmapH*scale;
        return new float[]{(getWidth()-width)/2,(getHeight()-height)/2,width,height};
    }
    boolean setFromTouch(float px,float py){
        float[] rect=pictureArea();
        if(rect==null)return false;
        float xx=(px-rect[0])/rect[2],yy=(py-rect[1])/rect[3];
        if(xx<0||yy<0||xx>1||yy>1)return false;
        x=(float)SignalProbe.clamp(xx,.02,.98);
        y=(float)SignalProbe.clamp(yy,.02,.98);
        invalidate();return true;
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        if(!enabled)return;
        float[] rect=pictureArea();
        if(rect==null)return;
        float cx=rect[0]+x*rect[2],cy=rect[1]+y*rect[3];
        float half=Math.min(rect[2],rect[3])*size*.5f;
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(3);
        paint.setColor(0xff102332);
        canvas.drawRect(new RectF(cx-half-1,cy-half-1,cx+half+1,cy+half+1),paint);
        paint.setColor(0xffa7ff65);paint.setStrokeWidth(2);
        canvas.drawRect(new RectF(cx-half,cy-half,cx+half,cy+half),paint);
        canvas.drawLine(cx-9,cy,cx+9,cy,paint);
        canvas.drawLine(cx,cy-9,cx,cy+9,paint);
        paint.setStyle(Paint.Style.FILL);paint.setTextSize(24);
        canvas.drawText("ROI",cx-half,Math.max(25,cy-half-8),paint);
    }
}

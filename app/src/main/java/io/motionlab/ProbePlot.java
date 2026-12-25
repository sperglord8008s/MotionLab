// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** ROI/reference log-ratio trace; view only, never writes into video frames. */
final class ProbePlot extends View {
    private SignalProbe.Report report;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    ProbePlot(Context context){super(context);setMinimumHeight(140);}
    void setReport(SignalProbe.Report report){this.report=report;invalidate();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        final int w=getWidth(),h=getHeight();
        if(w<=0||h<=0)return;
        p.setColor(0xff132630);p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(0,0,w,h,12,12,p);
        float left=32,top=15,right=w-12,bottom=h-24;
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1);p.setColor(0xff375360);
        c.drawLine(left,(top+bottom)/2,right,(top+bottom)/2,p);
        p.setTextSize(11);p.setStyle(Paint.Style.FILL);p.setColor(0xffa6b8c7);
        c.drawText("ROI / background · detrended log ratio",left,h-7,p);
        SignalProbe.Report r=report;
        if(r==null||r.count<2)return;
        double[] t=r.seconds,ratio=r.tracePercent;
        if(t.length<2)return;
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(double val:ratio){low=Math.min(low,val);high=Math.max(high,val);}
        double scale=Math.max(.02,Math.max(Math.abs(low),Math.abs(high))*1.2);
        double span=Math.max(.001,t[t.length-1]-t[0]);
        path.reset();
        for(int i=0;i<t.length;i++){
            float x=left+(float)((t[i]-t[0])/span)*(right-left);
            float y=(top+bottom)/2-(float)(ratio[i]/scale)*(bottom-top)/2;
            if(i==0)path.moveTo(x,y);else path.lineTo(x,y);
        }
        p.setColor(0xff87f1d2);p.setStrokeWidth(2.2f);p.setStyle(Paint.Style.STROKE);
        c.drawPath(path,p);
        p.setStyle(Paint.Style.FILL);p.setTextSize(11);p.setColor(0xffa6b8c7);
        c.drawText(String.format(java.util.Locale.US,"±%.2f%%",scale),left+3,top+10,p);
        c.drawText(String.format(java.util.Locale.US,"%.1f s",r.elapsed),right-39,h-7,p);
    }
}

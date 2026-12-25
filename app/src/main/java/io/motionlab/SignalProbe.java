// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/**
 * Independent, non-medical reflectance signal inspector. Runs on UNPROCESSED
 * capture frames before registration, enhancement, quantization or Styling.
 *
 * Camera2 uses the packed native Y plane of NV21. CameraX uses 8-bit RGBA.
 * This is not Bayer RAW; both sources have passed the camera's ISP.
 *
 * The reference is sampled outside the selected ROI. log(ROI/reference)
 * reduces multiplicative global-illumination variation. It does NOT reject
 * differential shadows, camera motion, flicker aliases or sensor artefacts.
 */
final class SignalProbe {
    static final int RGBA=0, NV21=1;
    static final class Sample {
        final double t,roi,reference,ratio;
        final boolean clipped;
        Sample(double t,double roi,double reference,boolean clipped){
            this.t=t;this.roi=roi;this.reference=reference;
            this.ratio=100.0*Math.log((roi+1.0)/(reference+1.0));
            this.clipped=clipped;
        }
    }
    static final class Report {
        final int count;
        final double elapsed,peakHz,peakPercent,relativePeak,roiMean,referenceMean,rateHz;
        final String quality;
        final double[] seconds,tracePercent;
        Report(int count,double elapsed,double peakHz,double peakPercent,double relativePeak,
               double roiMean,double referenceMean,double rateHz,String quality,
               double[] seconds,double[] tracePercent){
            this.count=count;this.elapsed=elapsed;this.peakHz=peakHz;
            this.peakPercent=peakPercent;this.relativePeak=relativePeak;
            this.roiMean=roiMean;this.referenceMean=referenceMean;
            this.rateHz=rateHz;this.quality=quality;
            this.seconds=seconds;this.tracePercent=tracePercent;
        }
        String text(){
            if(count==0)return "Signal Inspector: collecting unamplified frames";
            if(peakHz<=0)return String.format(Locale.US,
                "ROI %.1f / ref %.1f (0–255) · %.1f s, %.1f fps\n%s",
                roiMean,referenceMean,elapsed,rateHz,quality);
            return String.format(Locale.US,
                "ROI %.1f / ref %.1f (0–255) · %.1f s, %.1f fps\n" +
                "Strongest %.2f Hz · ratio amplitude %.3f%% · prominence %.1fx\n%s",
                roiMean,referenceMean,elapsed,rateHz,peakHz,peakPercent,relativePeak,quality);
        }
    }
    private final ArrayDeque<Sample> samples=new ArrayDeque<>();
    private static final double KEEP_SECONDS=18.0;
    private static final int MAX_SAMPLES=720;
    private long firstNs=0,lastNs=0;
    private int sourceWidth=-1,sourceHeight=-1,sourceFormat=-1,rotationDegrees=-1;
    void reset(){
        synchronized(this){
            samples.clear();firstNs=lastNs=0;sourceWidth=sourceHeight=sourceFormat=rotationDegrees=-1;
        }
    }
    static double clamp(double v,double min,double max){return Math.max(min,Math.min(max,v));}
    static int luminance(byte[] pixels,int pixel,int format){
        if(format==NV21)return pixels[pixel]&255;
        int i=pixel*4;
        return (int)Math.round(.2126*(pixels[i]&255)+.7152*(pixels[i+1]&255)+.0722*(pixels[i+2]&255));
    }
    /** Samples a square selection defined in displayed, orientation-corrected
     * normalized coordinates. Display/camera transforms are rigid quarter-turns.
     * The UI ROI matches the source geometry approximately; ECC cropping and
     * shifting downstream are NOT applied to this raw-capture measurement.
     */
    static double[] sampleFrame(byte[] pixels,int w,int h,int format,int rotation,
                                float displayX,float displayY,float fraction){
        if(w<8||h<8||(format!=RGBA&&format!=NV21)||
           pixels.length<(format==RGBA?(long)w*h*4:(long)w*h*3/2))
            throw new IllegalArgumentException("Invalid Signal Inspector input");
        if(rotation!=0&&rotation!=90&&rotation!=180&&rotation!=270)
            throw new IllegalArgumentException("Invalid camera orientation");
        double dx=clamp(displayX,0.02,.98),dy=clamp(displayY,0.02,.98);
        double sx=dx,sy=dy;
        if(rotation==90){sx=dy;sy=1-dx;}
        else if(rotation==180){sx=1-dx;sy=1-dy;}
        else if(rotation==270){sx=1-dy;sy=dx;}
        int cx=(int)(sx*w),cy=(int)(sy*h);
        int half=Math.max(2,(int)(Math.min(w,h)*clamp(fraction,.04,.50)/2));
        int left=Math.max(0,cx-half),right=Math.min(w,cx+half);
        int top=Math.max(0,cy-half),bottom=Math.min(h,cy+half);
        int roiStep=Math.max(1,Math.min(w,h)/320);
        double roiTotal=0,backgroundTotal=0;
        int roiCount=0,backgroundCount=0,clippedCount=0;
        for(int y=top;y<bottom;y+=roiStep)for(int x=left;x<right;x+=roiStep){
            int v=luminance(pixels,y*w+x,format);
            roiTotal+=v;roiCount++;if(v<=3||v>=250)clippedCount++;
        }
        // Sample the whole frame on a coarser grid, excluding the ROI.
        // This is a light-flicker reference, NOT an automatic correction for
        // local shadows or rolling-shutter-induced scene movement.
        int step=Math.max(4,Math.min(w,h)/65);
        for(int y=step/2;y<h;y+=step)for(int x=step/2;x<w;x+=step){
            if(x>=left&&x<right&&y>=top&&y<bottom)continue;
            backgroundTotal+=luminance(pixels,y*w+x,format);backgroundCount++;
        }
        if(roiCount==0||backgroundCount==0)
            throw new IllegalArgumentException("Empty selection or ambient reference");
        return new double[]{roiTotal/roiCount,backgroundTotal/backgroundCount,
            (double)clippedCount/roiCount};
    }
    synchronized void add(byte[] pixels,int w,int h,int format,int rotation,long ns,
                          float x,float y,float fraction){
        if(ns<=0)return;
        if(lastNs!=0&&(ns<=lastNs||ns-lastNs>2_000_000_000L)||
           sourceWidth!=w||sourceHeight!=h||sourceFormat!=format||rotationDegrees!=rotation){
            samples.clear();firstNs=0;
        }
        sourceWidth=w;sourceHeight=h;sourceFormat=format;rotationDegrees=rotation;
        if(firstNs==0)firstNs=ns;
        double[] stats=sampleFrame(pixels,w,h,format,rotation,x,y,fraction);
        Sample sample=new Sample((ns-firstNs)/1e9,stats[0],stats[1],stats[2]>.03);
        samples.addLast(sample);lastNs=ns;
        while(samples.size()>MAX_SAMPLES||(!samples.isEmpty()&&sample.t-samples.peekFirst().t>KEEP_SECONDS))
            samples.removeFirst();
    }
    private static double median(double[] v){
        if(v.length==0)return 0;
        double[] copy=v.clone();Arrays.sort(copy);
        return copy.length%2==0?(copy[copy.length/2-1]+copy[copy.length/2])/2:copy[copy.length/2];
    }
    synchronized Report report(){
        int n=samples.size();
        if(n==0)return new Report(0,0,0,0,0,0,0,0,"No samples",new double[0],new double[0]);
        Sample[] a=samples.toArray(new Sample[0]);
        double t0=a[0].t,tn=a[n-1].t,span=Math.max(0,tn-t0);
        double[] t=new double[n],v=new double[n],dt=new double[Math.max(0,n-1)];
        double ySum=0,refSum=0,meanT=0,meanV=0;
        int clipped=0;
        for(int i=0;i<n;i++){
            t[i]=a[i].t-t0;v[i]=a[i].ratio;
            meanT+=t[i];meanV+=v[i];ySum+=a[i].roi;refSum+=a[i].reference;
            if(a[i].clipped)clipped++;
            if(i>0)dt[i-1]=t[i]-t[i-1];
        }
        meanT/=n;meanV/=n;
        double cov=0,var=0;
        for(int i=0;i<n;i++){cov+=(t[i]-meanT)*(v[i]-meanV);var+=(t[i]-meanT)*(t[i]-meanT);}
        double trend=var>1e-9?cov/var:0;
        for(int i=0;i<n;i++)v[i]-=meanV+trend*(t[i]-meanT);
        double medInterval=median(dt),rate=medInterval>0?1/medInterval:0;
        String status=n<45||span<6?"Gathering signal (at least 6 s and 45 frames)":
            "Peak is an unvalidated periodic component, not a physiological measurement";
        if(clipped>n*.1)status="Clipped/saturated ROI: reduce exposure or illumination";
        if(medInterval>0&&dt.length>0){
            int gaps=0;
            for(double d:dt)if(d>medInterval*1.8)gaps++;
            if(gaps>dt.length*.12)status="Irregular frame timing: frequency peak may alias";
        }
        double peakHz=0,peak=0,prominence=0;
        if(n>=45&&span>=6&&rate>2.5){
            final double lo=.5,hi=Math.min(3.0,rate*.43);
            if(hi>lo+.1){
                int count=(int)Math.floor((hi-lo)/.05)+1;
                double[] powers=new double[count];
                double totalWindow=0;
                for(int i=0;i<n;i++)totalWindow+=.5-.5*Math.cos(2*Math.PI*i/Math.max(1,n-1));
                for(int k=0;k<count;k++){
                    double f=lo+.05*k,re=0,im=0;
                    for(int i=0;i<n;i++){
                        double taper=.5-.5*Math.cos(2*Math.PI*i/Math.max(1,n-1));
                        double angle=2*Math.PI*f*t[i];
                        re+=taper*v[i]*Math.cos(angle);
                        im+=taper*v[i]*Math.sin(angle);
                    }
                    powers[k]=2*Math.hypot(re,im)/Math.max(1,totalWindow);
                    if(powers[k]>peak){peak=powers[k];peakHz=f;}
                }
                double[] background=new double[count];
                int idx=0;
                for(int k=0;k<count;k++)if(Math.abs(lo+.05*k-peakHz)>.20)
                    background[idx++]=powers[k];
                double floor=median(Arrays.copyOf(background,idx));
                prominence=peak/Math.max(1e-4,floor);
                // The arbitrary threshold is for display only, not a validation.
                if(peak<.03||prominence<2.5)status="No convincing narrowband peak above local spectral floor";
            }
        }
        return new Report(n,span,peakHz,peak,prominence,ySum/n,refSum/n,rate,status,t,v);
    }
    synchronized String csv(){
        StringBuilder b=new StringBuilder("# MotionLab Signal Inspector v1\n");
        b.append("# Unamplified ROI and outside-ROI means; normalised log ratio is NOT a medical measurement\n");
        b.append("# Camera2: 8-bit ISP-processed native Y plane; CameraX: 8-bit processed RGBA\n");
        b.append("t_seconds,roi_mean_y,reference_mean_y,log_ratio_percent\n");
        if(samples.isEmpty())return b.toString();
        double t0=samples.peekFirst().t;
        for(Sample s:samples)b.append(String.format(Locale.US,"%.6f,%.5f,%.5f,%.8f\n",
            s.t-t0,s.roi,s.reference,s.ratio));
        return b.toString();
    }
}

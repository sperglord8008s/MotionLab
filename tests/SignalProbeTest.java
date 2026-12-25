// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.util.Locale;

public final class SignalProbeTest {
    static void check(boolean ok,String description){
        if(!ok)throw new AssertionError(description);
        System.out.println("PASS "+description);
    }
    static byte[] frame(int w,int h,boolean nativeY,double time,boolean localSignal){
        int n=w*h;
        byte[] buffer=new byte[nativeY?n*3/2:n*4];
        int ambient=(int)Math.round(130+9*Math.sin(2*Math.PI*1.7*time));
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int local=(x>=w*.43&&x<w*.57&&y>=h*.40&&y<h*.60)&&localSignal?
                (int)Math.round(4*Math.sin(2*Math.PI*1.1*time)):0;
            int value=Math.max(0,Math.min(255,ambient+local));
            if(nativeY)buffer[y*w+x]=(byte)value;
            else{
                int i=4*(y*w+x);
                buffer[i]=buffer[i+1]=buffer[i+2]=(byte)value;
                buffer[i+3]=(byte)255;
            }
        }
        if(nativeY)for(int i=n;i<buffer.length;i++)buffer[i]=(byte)128;
        return buffer;
    }
    static void verify(int format){
        int w=64,h=48,Hz=30;
        SignalProbe probe=new SignalProbe();
        for(int f=0;f<450;f++){
            long ns=1_000_000_000L+(long)(f*1e9/Hz);
            probe.add(frame(w,h,format==SignalProbe.NV21,f/(double)Hz,true),
                w,h,format,0,ns,.5f,.5f,.2f);
        }
        SignalProbe.Report r=probe.report();
        System.out.printf(Locale.US,"Format %d: %.2f Hz, peak %.3f%%, relative %.1f, rate %.1f fps%n",
            format,r.peakHz,r.peakPercent,r.relativePeak,r.rateHz);
        check(r.count>=350,"probe retains capped 18-second sample window");
        check(Math.abs(r.peakHz-1.1)<.15,"probe locates synthetic 1.1Hz local reflectance pulse");
        check(r.peakPercent>.1,"local signal remains nonzero after ambient reference subtraction");
        check(r.relativePeak>2,"in-band temporal signal rises above spectral background");
        check(probe.csv().contains("t_seconds,roi_mean_y,reference_mean_y,log_ratio_percent"),
            "CSV exports timestamped unamplified region and reference measurements");

        probe.reset();
        for(int f=0;f<400;f++){
            double seconds=f/(double)Hz;
            probe.add(frame(w,h,format==SignalProbe.NV21,seconds,false),
                w,h,format,0,1_000_000_000L+(long)(f*1e9/Hz),.5f,.5f,.2f);
        }
        r=probe.report();
        check(r.peakPercent<.05,"global illumination flicker cancels from normalized region/reference");
        check(Math.abs(r.roiMean-r.referenceMean)<.2,"reference and ROI agree on uniform field");
        probe.reset();
        check(probe.report().count==0,"reset clears recorded measurements");
    }
    public static void main(String[] args){
        verify(SignalProbe.RGBA);
        verify(SignalProbe.NV21);
        int w=64,h=48;
        byte[] y=frame(w,h,true,0,true);
        double[] c=SignalProbe.sampleFrame(y,w,h,SignalProbe.NV21,0,.5f,.5f,.2f);
        check(c[0]>0&&c[1]>0,"native Y plane ROI and reference are sampled separately");
        byte[] field=frame(w,h,true,0,false);
        // Mark a bright patch near sensor bottom-right. In 90-degree preview
        // rotation, the corresponding displayed center is (1-rawY,rawX).
        for(int row=37;row<44;row++)for(int col=47;col<54;col++)field[row*w+col]=(byte)240;
        double[] base=SignalProbe.sampleFrame(field,w,h,SignalProbe.NV21,0,.79f,.83f,.10f);
        double[] rotated=SignalProbe.sampleFrame(field,w,h,SignalProbe.NV21,90,.17f,.79f,.10f);
        check(Math.abs(base[0]-rotated[0])<1,"orientation mapping preserves ROI location");
        SignalProbe p=new SignalProbe();
        p.add(frame(w,h,true,0,false),w,h,SignalProbe.NV21,0,1000000000L,.5f,.5f,.2f);
        p.add(frame(w,h,true,.03,false),w,h,SignalProbe.NV21,0,999999999L,.5f,.5f,.2f);
        check(p.report().count==1,"out-of-order sensor timestamp resets signal history");
        boolean rejected=false;
        try{SignalProbe.sampleFrame(new byte[10],w,h,SignalProbe.NV21,0,.5f,.5f,.2f);}
        catch(IllegalArgumentException ok){rejected=true;}
        check(rejected,"truncated native YUV plane is rejected");
    }
}

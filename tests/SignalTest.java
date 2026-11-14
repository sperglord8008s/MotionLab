package io.motionlab;
import java.util.Random;
public class SignalTest {
    static void check(boolean c,String s){if(!c)throw new AssertionError(s);System.out.println("PASS "+s);}
    public static void main(String[] args){
        Signal.FrameClock clock=new Signal.FrameClock();clock.tick(1_000_000_000L);
        check(clock.rate()==0,"sample rate unknown on initial frame");
        clock.tick(1_200_000_000L);check(Math.abs(clock.rate()-5)<.001&&Math.abs(clock.upper(9.4f)-2.25)<.001,"5 Hz input limits band to 2.25 Hz");
        check(!clock.discontinuity(1_850_000_000L),"650 ms processing gap does not reset history");
        check(clock.discontinuity(4_000_000_000L)&&clock.discontinuity(1_100_000_000L),"long gap or backwards timestamp resets");
        java.util.concurrent.ForkJoinPool pool=new java.util.concurrent.ForkJoinPool(4);
        try{
            Signal.Phase single=new Signal.Phase(64,32),multi=new Signal.Phase(64,32);
            for(int frame=0;frame<24;frame++){
                float[] a=new float[2048];for(int i=0;i<a.length;i++)a[i]=(float)(22*Math.cos(i%64*.8+Math.sin(frame*.2)*.09)+8*Math.sin(i/64*.34));
                float[] b=a.clone();single.apply(a,1./30,.2f,5,12,2,1,true,true);multi.apply(b,1./30,.2f,5,12,2,1,true,true,pool);
                if(!java.util.Arrays.equals(a,b))throw new AssertionError("parallel phase differs on frame "+frame);
            }
            check(true,"parallel phase is bit-identical to serial reference");
        }finally{pool.shutdown();}
        float[] flat=new float[64];java.util.Arrays.fill(flat,100);Signal.deblock(flat,8,8,4,1,12);check(flat[27]==100,"deblock preserves constant");
        for(int i=0;i<64;i++)flat[i]=i%8<4?100:108;Signal.deblock(flat,8,8,4,1,12);check(flat[4]-flat[3]==4,"deblock halves small boundary step");
        for(int i=0;i<64;i++)flat[i]=i%8<4?20:200;Signal.deblock(flat,8,8,4,1,12);check(flat[4]-flat[3]==180,"deblock preserves large contrast boundary");
        Signal.Temporal t=new Signal.Temporal();Random r=new Random(12);double raw=0,filtered=0;for(int i=0;i<1000;i++){float x=(float)(100+r.nextGaussian()*2);float[] a={x};t.apply(a,.8f,3,1./30);raw+=(x-100)*(x-100);filtered+=(a[0]-100)*(a[0]-100);}check(filtered<raw*.6,"temporal reduces stationary random noise");float[] step={200};t.apply(step,.8f,3,1./30);check(step[0]>199,"temporal preserves large step");
        int w=80,h=12;Signal.Phase p=new Signal.Phase(w,h);double sinIn=0,cosIn=0,sinOut=0,cosOut=0;int x0=34;double k=1.0;
        for(int f=0;f<450;f++){double tt=f/30.,ph=.025*Math.sin(2*Math.PI*tt);float[] b=new float[w*h];for(int y=0;y<h;y++)for(int x=0;x<w;x++)b[y*w+x]=(float)(35*Math.cos(k*x+ph));float in=b[6*w+x0];p.apply(b,1./30,.4f,4,8,.5f,1,true,true);float o=b[6*w+x0];if(f>150){double s=Math.sin(2*Math.PI*tt),c=Math.cos(2*Math.PI*tt);sinIn+=in*s;cosIn+=in*c;sinOut+=o*s;cosOut+=o*c;}}
        double ratio=Math.hypot(sinOut,cosOut)/Math.hypot(sinIn,cosIn);System.out.println("Measured 1 Hz response / input = "+ratio);check(ratio>3&&ratio<12,"phase magnifies synthetic 1 Hz motion");
        Signal.Phase p2=new Signal.Phase(w,h);for(int f=0;f<50;f++){float[] b=new float[w*h];java.util.Arrays.fill(b,4);p2.apply(b,1./30,.4f,4,80,3,1,true,true);for(float v:b)if(v!=4)throw new AssertionError("DC changed");}check(true,"static constant phase output remains unchanged");
    }
}

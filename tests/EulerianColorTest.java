// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

/** Pure JVM tests: no Android framework, camera or hardware acceleration required. */
public final class EulerianColorTest {
    static final int W=12,H=10,PIXELS=W*H;
    static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);System.out.println("PASS "+reason);}
    static byte[] frame(int r,int g,int b){byte[] a=new byte[PIXELS*4];
        for(int i=0;i<PIXELS;i++){int j=4*i;a[j]=(byte)r;a[j+1]=(byte)g;a[j+2]=(byte)b;a[j+3]=(byte)255;}return a;}
    static int u(byte b){return b&255;}
    static double amplitude(int hz,float low,float high,int mode,float yg,float ug,float vg){
        EulerianColor c=new EulerianColor();double sin=0,cos=0;int n=0;
        for(int t=0;t<720;t++){
            double s=Math.sin(2*Math.PI*hz*t/60.);
            int r=(int)Math.round(128+12*s),g=(int)Math.round(128-3.57*s);
            byte[] a=frame(r,g,128);
            c.apply(a,W,H,1./60,low,high,yg,ug,vg,mode,false,0,false,0,2,false);
            if(t>120){double diff=u(a[0])-r;sin+=diff*Math.sin(2*Math.PI*hz*t/60.);cos+=diff*Math.cos(2*Math.PI*hz*t/60.);n++;}
        }
        return 2*Math.hypot(sin,cos)/n;
    }
    public static void main(String[] args){
        EulerianColor c=new EulerianColor();
        for(int f=0;f<200;f++){
            byte[] a=frame(96,120,140);c.apply(a,W,H,1./60,.5f,3,0,12,12,0,true,.5f,false,0,2,false);
            if(u(a[0])!=96||u(a[1])!=120||u(a[2])!=140)throw new AssertionError("stationary RGB drift");
        }
        c.reset();
        check(c.warmFrames()==0,"reset clears temporal history");
        for(int f=0;f<200;f++){
            int v=(int)Math.round(125+8*Math.sin(2*Math.PI*f/60.));
            byte[] a=frame(v,v,v);
            c.apply(a,W,H,1./60,.5f,3,0,16,16,0,true,0,false,0,2,false);
            if(Math.abs(u(a[0])-v)>1||Math.abs(u(a[1])-v)>1||Math.abs(u(a[2])-v)>1)throw new AssertionError("gray produced chroma");
        }
        double pass=amplitude(1,.5f,3,EulerianColor.CHROMA,0,12,12);
        double high=amplitude(12,.5f,3,EulerianColor.CHROMA,0,12,12);
        double slow=amplitude(1,.05f,.25f,EulerianColor.CHROMA,0,12,12);
        System.out.println("Bandpass red output Δ amplitude: pass="+pass+", high="+high+", out-of-band="+slow);
        check(pass>4,"in-band temporal colour pulse amplified");
        check(pass>high*1.3,"upper band suppresses high-frequency chroma");
        check(pass>slow*1.15,"low-frequency-only band responds less at 1 Hz");
        c.reset();
        for(int t=0;t<3;t++){byte[] a=frame(120,120,120);
            c.apply(a,W,H,1./30,.5f,2,20,0,0,EulerianColor.LUMA,false,0,false,0,2,true);
            if(t==2)check(u(a[0])==128&&u(a[1])==128&&u(a[2])==128,
                "signed residual is neutral grey for static scene");
        }
        c.reset();
        for(int t=0;t<12;t++){byte[] a=frame(120+t,80,30);
            c.apply(a,W,H,1./10,5,9,30,30,30,EulerianColor.MIXED,false,0,false,0,2,false);
            if(u(a[0])!=120+t||u(a[1])!=80||u(a[2])!=30)throw new AssertionError("invalid band changed image");
        }
        check(c.effectiveHigh<5,"sampling-rate guard caps high frequency below lower cutoff");
        c.reset();
        for(int t=0;t<240;t++){byte[] a=frame(t%2==0?0:255,128,128);
            c.apply(a,W,H,1./60,.5f,12,0,32,32,EulerianColor.MIXED,true,0,false,0,2,false);
            if(u(a[3])!=255)throw new AssertionError("RGBA alpha changed");
        }
        boolean invalid=false;
        try{c.apply(new byte[1],W,H,1./60,.5f,3,0,10,10,0,true,0,false,0,2,false);}
        catch(IllegalArgumentException ok){invalid=true;}
        check(invalid,"malformed input rejected");
    }
}

// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.util.Arrays;

public final class MotionIsolationTest {
    static final int W=16,H=12,N=W*H;
    static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);System.out.println("PASS "+name);}
    static byte[] picture(int v){byte[] b=new byte[4*N];for(int i=0;i<N;i++){int j=i*4;b[j]=b[j+1]=b[j+2]=(byte)v;b[j+3]=(byte)255;}return b;}
    static float[] y(int v){float[] f=new float[N];Arrays.fill(f,v);return f;}
    static void patch(byte[] rgb,float[] y,int x,int yy,int size,int value){
        for(int py=yy;py<yy+size;py++)for(int px=x;px<x+size;px++){
            int i=py*W+px,k=4*i;rgb[k]=rgb[k+1]=rgb[k+2]=(byte)value;y[i]=value;
        }
    }
    static int testDetect(MotionIsolation d,byte[] b,float[] y,int mode,int support,double delta,float hold){
        return d.detect(b,y,W,H,delta,mode,6,8,20,hold,support,.4f);
    }
    static int pixel(byte[] a,int x,int y){return a[(y*W+x)*4]&255;}
    public static void main(String[] args){
        MotionIsolation detector=new MotionIsolation();
        byte[] bg=picture(80);float[] y0=y(80);
        check(testDetect(detector,bg,y0,MotionIsolation.TEMPORAL,2,.033,0)==0,"first reference frame remains invisible");
        byte[] moving=picture(80);float[] ym=y(80);patch(moving,ym,5,4,4,160);
        int count=testDetect(detector,moving,ym,MotionIsolation.TEMPORAL,2,.033,0);
        check(count>=12,"4x4 moving region segmented with local support");
        detector.composite(moving,MotionIsolation.ORIGINAL,1);
        check(pixel(moving,0,0)==0,"stationary RGB is exactly black");
        check(pixel(moving,6,6)==160,"moving RGB is preserved at full mask opacity");
        check(testDetect(detector,picture(80),y(80),MotionIsolation.TEMPORAL,2,.033,0)>0,"retreating object is detected");
        byte[] stable=picture(80);float[] ys=y(80);
        check(testDetect(detector,stable,ys,MotionIsolation.TEMPORAL,2,.033,0)==0,"temporal mask disappears when movement stops");

        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.BACKGROUND,2,.033,0);
        moving=picture(80);ym=y(80);patch(moving,ym,5,4,4,160);
        check(testDetect(detector,moving,ym,MotionIsolation.BACKGROUND,2,.033,0)>=12,"adaptive background reveals new foreground");
        moving=picture(80);ym=y(80);patch(moving,ym,5,4,4,160);
        check(testDetect(detector,moving,ym,MotionIsolation.BACKGROUND,2,.033,0)>=12,"foreground can remain after subject stops");
        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.INTERSECTION,2,.033,0);
        moving=picture(80);ym=y(80);patch(moving,ym,5,4,4,160);
        check(testDetect(detector,moving,ym,MotionIsolation.INTERSECTION,2,.033,0)>=12,"intersection retains moving foreground");
        check(testDetect(detector,moving,ym,MotionIsolation.INTERSECTION,2,.033,0)==0,"intersection rejects stopped foreground");

        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.TEMPORAL,0,.033,0);
        check(testDetect(detector,picture(100),y(100),MotionIsolation.TEMPORAL,0,.033,0)==0,"uniform exposure jump rejected by median shift");
        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.BACKGROUND,0,.033,0);
        check(testDetect(detector,picture(100),y(100),MotionIsolation.BACKGROUND,0,.033,0)==0,"uniform exposure jump rejected by background median");

        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.TEMPORAL,2,.033,0);
        byte[] noise=picture(80);float[] yn=y(80);patch(noise,yn,4,4,1,160);
        check(testDetect(detector,noise,yn,MotionIsolation.TEMPORAL,2,.033,0)==0,"isolated single pixel suppressed by 3x3 support");

        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.TEMPORAL,2,.033,.5f);
        moving=picture(80);ym=y(80);patch(moving,ym,5,4,4,160);
        testDetect(detector,moving,ym,MotionIsolation.TEMPORAL,2,.033,.5f);
        check(testDetect(detector,moving,ym,MotionIsolation.TEMPORAL,2,.1,.5f)>0,"motion hold decays rather than instantly disappearing");
        byte[] mask=picture(80);detector.composite(mask,MotionIsolation.MASK,1);
        check(pixel(mask,0,0)==0&&pixel(mask,6,6)>0,"diagnostic mask renders only the active region");

        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.TEMPORAL,0,.033,0);
        for(int py=4;py<9;py++)for(int px=4;px<9;px++)detector.mask[py*W+px]=1;
        detector.mask[6*W+6]=0; // one enclosed hole
        detector.mask[2*W+2]=1; // separate single pixel false-positive
        int active=detector.refine(3,2);
        check(detector.mask[2*W+2]==0,"component cleanup removes one-pixel island");
        check(detector.mask[6*W+6]==1,"hole cleanup fills a small enclosed gap");
        check(active==25,"cleanup preserves 5x5 subject without extraneous pixels");
        detector.reset();testDetect(detector,picture(80),y(80),MotionIsolation.TEMPORAL,0,.033,0);
        detector.mask[0]=0;detector.mask[1]=1;detector.mask[W+1]=1;
        detector.refine(0,5);
        check(detector.mask[0]==0,"border-connected background is never filled");
        boolean invalid=false;
        try{detector.detect(new byte[8],new float[2],W,H,.03,0,6,8,20,0,0,.4f);}
        catch(IllegalArgumentException e){invalid=true;}
        check(invalid,"inconsistent input geometry is rejected");
    }
}

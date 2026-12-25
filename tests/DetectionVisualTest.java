// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;
import java.util.Arrays;
public final class DetectionVisualTest {
    static void check(boolean b,String reason){if(!b)throw new AssertionError(reason);System.out.println("PASS "+reason);}
    static int at(int x,int y,int w){return y*w+x;}
    static int channel(byte[] a,int pixel,int offset){return a[pixel*4+offset]&255;}
    static byte[] image(int n){byte[] b=new byte[n*4];for(int i=0;i<n;i++){b[i*4]=90;b[i*4+1]=90;b[i*4+2]=90;b[i*4+3]=(byte)255;}return b;}
    public static void main(String[] args) {
        int w=16,h=16,n=w*h;
        float[] clean=new float[n];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)clean[at(x,y,w)]=x<8?30:220;
        float[] still=clean.clone();
        DetectionVisual d=new DetectionVisual();byte[] base=image(n);
        int count=d.apply(base,clean,still,w,h,DetectionVisual.CHROMA,1./30,2.5f,8,.16f,8,.9f,.4f);
        check(count==0,"static high-contrast scene produces no motion chroma");
        check(channel(base,at(7,8,w),0)==channel(base,at(7,8,w),2),"static contour has no false chromatic fringe");
        float[] moved=clean.clone();int pos=at(7,8,w),neg=at(8,8,w);moved[pos]+=16;moved[neg]-=16;
        byte[] overlay=image(n);
        count=d.apply(overlay,clean,moved,w,h,DetectionVisual.CHROMA,1./30,2.5f,8,.16f,8,.9f,.4f);
        check(count==2,"moving edge lights up two signed fringe pixels");
        check(channel(overlay,pos,0)>channel(overlay,pos,2),"positive luminance fringe is warm red");
        check(channel(overlay,neg,2)>channel(overlay,neg,0),"negative luminance fringe is cold cyan");
        byte[] held=image(n);
        count=d.apply(held,clean,still,w,h,DetectionVisual.CHROMA,.10,2.5f,8,.5f,8,.9f,.4f);
        check(count==2,"temporal peak hold decays rather than disappearing instantly");
        d.reset();
        byte[] strict=image(n);
        count=d.apply(strict,clean,moved,w,h,DetectionVisual.CHROMA,.033,25f,8,0,8,1,.4f);
        check(count==0,"threshold rejects sub-threshold residuals");
        d.reset();
        byte[] sketch=image(n);
        count=d.apply(sketch,clean,still,w,h,DetectionVisual.EDGE_STYLE,.033,2.5f,8,0,8,1,.5f);
        check(count>0,"static edge style intentionally renders motionless contours");
        d.reset();
        byte[] dark=image(n);
        count=d.apply(dark,clean,still,w,h,DetectionVisual.DARK,.033,2.5f,8,0,8,1,.5f);
        check(count==0&&channel(dark,pos,0)==0,"motion glow has black background without activity");
        d.reset();
        try{d.apply(new byte[4],clean,still,w,h,DetectionVisual.CHROMA,.03,2,8,0,8,1,.5f);throw new AssertionError("no geometry check");}
        catch(IllegalArgumentException expected){check(true,"invalid input geometry rejected");}
    }
}

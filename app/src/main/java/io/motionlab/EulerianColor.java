// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

/**
 * Causal, frequency-selective Eulerian video COLOUR amplification.
 *
 * Unlike MEMAD's moving-average RGB differencer or phase magnification,
 * this maintains two independent time-constant low-pass histories for each
 * Y, U=B-Y and V=R-Y pixel component. The difference of these filters is a
 * causal temporal band-pass; captured-frame timestamps set the coefficients.
 *
 * The three gains are independent; zero gain leaves a component unaltered.
 * This is NOT a calibrated physiological sensor, displacement estimator,
 * neural reconstruction, or direct implementation of a proprietary app.
 *
 * In gamma-encoded RGB space, luma Y=.2126R+.7152G+.0722B;
 * invert with R=Y+V, B=Y+U, G=Y-(.2126V+.0722U)/.7152.
 */
final class EulerianColor {
    static final int CHROMA=0, LUMA=1, MIXED=2;
    static final int ENHANCED=15, DIFFERENCE=16, ISOLATED=17;
    int w=-1,h=-1,frames=0;
    private float[] slow,fast,denoised,residual;
    private float[] work;
    private boolean denoiseReady=false;
    float effectiveLow=0,effectiveHigh=0;
    void reset(){w=h=-1;frames=0;slow=fast=denoised=residual=work=null;denoiseReady=false;effectiveLow=effectiveHigh=0;}
    int warmFrames(){return frames;}
    static float clip(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
    static int uint(byte b){return b&255;}
    static int asByte(float a){return Math.round(clip(a,0,255));}
    private void ensure(int width,int height){
        if(width==w&&height==h)return;
        reset();w=width;h=height;int n=3*w*h;
        fast=new float[n];slow=new float[n];denoised=new float[n];residual=new float[n];work=new float[n];
    }
    /**
     * Computes and applies filtered colour deviations in place. Returns 0 during
     * history warm-up and when the requested band is above the observed Nyquist limit.
     * There is no frame rate assumption: dt is the timestamp difference in seconds.
     */
    float apply(byte[] rgba,int width,int height,double seconds,float lowHz,float highHz,
              float lumaGain,float uGain,float vGain,int mode,boolean smoothSpatial,
              float noiseGate,boolean denoise,float denoiseStrength,float denoiseNoise,
              boolean differenceView) {
        int n=width*height;
        if(width<2||height<2||rgba.length<4*n||!Double.isFinite(seconds)||seconds<=0||
                !Float.isFinite(lowHz)||!Float.isFinite(highHz)||lowHz<=0||highHz<=0||
                !Float.isFinite(lumaGain)||!Float.isFinite(uGain)||!Float.isFinite(vGain)||
                mode<0||mode>2)throw new IllegalArgumentException("Eulerian colour parameters");
        ensure(width,height);
        float dt=(float)Math.min(2,seconds);
        float nyquistGuard=.45f/dt;
        effectiveLow=lowHz;effectiveHigh=Math.min(highHz,nyquistGuard);
        boolean usable=effectiveHigh>effectiveLow;
        float aHigh=usable?(float)(-Math.expm1(-2*Math.PI*effectiveHigh*dt)):0;
        float aLow=usable?(float)(-Math.expm1(-2*Math.PI*effectiveLow*dt)):0;
        float history=denoise?(float)(clip(denoiseStrength,0,1)*Math.exp(-dt/.08)):0;
        float noiseScale=Math.max(.01f,denoiseNoise*2.5f);
        float floor=Math.max(0,noiseGate);
        for(int pixel=0;pixel<n;pixel++){
            int src=pixel*4,t=pixel*3;
            float r=uint(rgba[src]),g=uint(rgba[src+1]),b=uint(rgba[src+2]);
            float y=.2126f*r+.7152f*g+.0722f*b;
            for(int c=0;c<3;c++){
                int i=t+c;
                float sample=c==0?y:c==1?b-y:r-y;
                if(denoise&&denoiseReady){
                    float d=sample-denoised[i],k=d/noiseScale;
                    sample-=history*d/(1+k*k*k*k);
                }
                denoised[i]=sample;
                if(frames==0){fast[i]=slow[i]=sample;residual[i]=0;}
                else if(usable){
                    fast[i]+=aHigh*(sample-fast[i]);
                    slow[i]+=aLow*(sample-slow[i]);
                    float v=fast[i]-slow[i];
                    residual[i]=Math.copySign(Math.max(0,Math.abs(v)-floor),v);
                }else{fast[i]=slow[i]=sample;residual[i]=0;}
            }
        }
        denoiseReady=denoise;
        if(frames<1000000)frames++;
        if(smoothSpatial&&usable&&frames>1){
            // 3x3 spatially smooth ONLY the temporal residual, not the image itself.
            for(int y=0;y<height;y++)for(int x=0;x<width;x++){
                int o=(y*width+x)*3;
                for(int c=0;c<3;c++){
                    float total=0,weight=0;
                    for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++){
                        int xx=x+dx,yy=y+dy;if(xx<0||yy<0||xx>=width||yy>=height)continue;
                        float ww=dx==0&&dy==0?4:(dx==0||dy==0?2:1);
                        total+=residual[(yy*width+xx)*3+c]*ww;weight+=ww;
                    }
                    work[o+c]=total/weight;
                }
            }
        }
        float[] effect=smoothSpatial&&usable&&frames>1?work:residual;
        float total=0;
        for(int pixel=0;pixel<n;pixel++){
            int src=pixel*4,i=pixel*3;
            float Y=mode==CHROMA?0:lumaGain*effect[i];
            float U=mode==LUMA?0:uGain*effect[i+1];
            float V=mode==LUMA?0:vGain*effect[i+2];
            float dr=Y+V,db=Y+U,dg=Y-(.2126f*V+.0722f*U)/.7152f;
            total+=Math.abs(dr)+Math.abs(dg)+Math.abs(db);
            if(differenceView){
                rgba[src]=(byte)asByte(128+dr);
                rgba[src+1]=(byte)asByte(128+dg);
                rgba[src+2]=(byte)asByte(128+db);
            }else{
                rgba[src]=(byte)asByte(uint(rgba[src])+dr);
                rgba[src+1]=(byte)asByte(uint(rgba[src+1])+dg);
                rgba[src+2]=(byte)asByte(uint(rgba[src+2])+db);
            }
            rgba[src+3]=(byte)255;
        }
        return total/(3*n);
    }
}

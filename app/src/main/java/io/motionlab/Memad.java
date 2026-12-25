// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

/**
 * Independent Motion Enhancement by Moving Average Differencing (MEMAD) implementation.
 *
 * Per-channel formulation from Voss, "Real-time motion amplification on mobile devices":
 *   O_k(t) = beta * I_k(t) + alpha * [I_k(t) - mean(I_k(t-1) ... I_k(t-m))].
 * This is a causal temporal high-pass / moving-average difference, NOT a
 * phase-derived motion displacement or a medical/structural measurement.
 *
 * RGB is the reference formulation. The luma/chroma options are our own
 * optional diagnostic decomposition of the channel residuals, not part of the
 * original reference formulation. All inputs/outputs are 8-bit gamma RGB.
 */
final class Memad {
    static final int RGB=0, LUMA=1, CHROMA=2;
    int w=-1,h=-1,window=-1,write=0,seen=0,lastActive=0;
    byte[][] ring; byte[] scratch; int[] sums; float[] smooth;
    boolean smoothReady=false;

    void reset(){w=h=window=-1;write=seen=lastActive=0;ring=null;scratch=null;sums=null;smooth=null;smoothReady=false;}
    static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    static int byteValue(float x){return (int)(clamp(x,0,255)+.5f);}
    int warmFrames(){return seen;}

    void process(byte[] rgba,int width,int height,int history,float amplification,float attenuation,
                 int channel,boolean differenceOnly,boolean denoise,float denoiseStrength,
                 float noise,double dt,float activityThreshold) {
        if(width<2||height<2||rgba.length<width*height*4||history<1||history>12||channel<0||channel>2)
            throw new IllegalArgumentException("MEMAD geometry/configuration");
        if(w!=width||h!=height||window!=history){
            reset();w=width;h=height;window=history;int len=w*h*3;
            ring=new byte[history][];scratch=new byte[len];sums=new int[len];smooth=new float[len];
        }
        int n=width*height;
        // Colour-preserving motion-gated temporal denoise runs AFTER global
        // rigid registration and BEFORE the moving-average differencer.
        float memory=(float)(clamp(denoiseStrength,0,1)*Math.exp(-Math.max(0,dt)/.080));
        float noiseScale=Math.max(.01f,noise*2.5f);
        for(int i=0;i<n;i++){
            int source=i*4, target=i*3;
            for(int c=0;c<3;c++){
                int raw=rgba[source+c]&255;float sample=raw;
                if(denoise&&smoothReady){
                    float delta=sample-smooth[target+c], ratio=delta/noiseScale;
                    sample-=memory*delta/(1+ratio*ratio*ratio*ratio);
                }
                smooth[target+c]=sample;
                scratch[target+c]=(byte)byteValue(sample);
            }
        }
        smoothReady=denoise;
        lastActive=0;
        for(int i=0;i<n;i++){
            int o=i*4,t=i*3;
            float r=scratch[t]&255,g=scratch[t+1]&255,b=scratch[t+2]&255;
            float dr=seen>0?r-(float)sums[t]/seen:0;
            float dg=seen>0?g-(float)sums[t+1]/seen:0;
            float db=seen>0?b-(float)sums[t+2]/seen:0;
            float dy=.2126f*dr+.7152f*dg+.0722f*db;
            if(channel==LUMA){dr=dg=db=dy;}
            else if(channel==CHROMA){dr-=dy;dg-=dy;db-=dy;}
            float amp=clamp(amplification,0,64),beta=clamp(attenuation,0,1);
            rgba[o]=(byte)byteValue((differenceOnly?128:beta*r)+amp*dr);
            rgba[o+1]=(byte)byteValue((differenceOnly?128:beta*g)+amp*dg);
            rgba[o+2]=(byte)byteValue((differenceOnly?128:beta*b)+amp*db);
            rgba[o+3]=(byte)255;
            if(Math.max(Math.abs(dr),Math.max(Math.abs(dg),Math.abs(db)))>activityThreshold)lastActive++;
        }
        byte[] slot=ring[write];
        if(slot==null){slot=new byte[scratch.length];ring[write]=slot;seen++;}
        else for(int i=0;i<slot.length;i++)sums[i]-=slot[i]&255;
        System.arraycopy(scratch,0,slot,0,scratch.length);
        for(int i=0;i<scratch.length;i++)sums[i]+=scratch[i]&255;
        write=(write+1)%window;
    }
}

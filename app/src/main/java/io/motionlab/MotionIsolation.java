// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

import java.util.Arrays;

/**
 * Causal foreground/motion matte for globally registered images.
 *
 * Detector 0: frame-to-frame temporal change (moving-only; stationary items disappear).
 * Detector 1: adaptive background difference (foreground; stopped objects can remain).
 * Detector 2: intersection (motion AND background, stricter but less sensitive).
 *
 * Independent of the visualizer: mask can gate raw, MEMAD or phase-amplified RGB.
 * No learned models, tracking, proprietary code or optical-flow deformation.
 *
 * Pixels are aligned RGBA, luma is the post-registration temporally denoised luma
 * when enabled. Whole-frame exposure correction is a robust median, not local
 * relighting. Black output is not evidence of zero physical motion.
 */
final class MotionIsolation {
    static final int TEMPORAL=0,BACKGROUND=1,INTERSECTION=2;
    static final int ORIGINAL=11,AMPLIFIED=12,MASK=13,PHASE=14;
    int width=-1,height=-1,active=0,frames=0;
    float[] backgroundY,previousY,backgroundRgb,previousRgb,mask,raw;
    final int[] histogram=new int[129];
    double totalAge=0;
    void reset(){width=height=-1;active=frames=0;totalAge=0;backgroundY=previousY=backgroundRgb=previousRgb=mask=raw=null;visited=queue=null;}
    static float clip(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    static int u(byte x){return x&255;}
    static int byteClip(float x){return (int)(clip(x,0,255)+.5f);}
    int medianShift(float[] current,float[] reference,int n){
        Arrays.fill(histogram,0);int samples=0,step=Math.max(1,n/2500);
        for(int i=0;i<n;i+=step){
            int delta=Math.round(current[i]-reference[i]);
            int b=Math.max(0,Math.min(128,delta+64));histogram[b]++;samples++;
        }
        int half=(samples+1)/2,sum=0;
        for(int i=0;i<histogram.length;i++){sum+=histogram[i];if(sum>=half)return i-64;}
        return 0;
    }
    /**
     * Update motion score and mask. Config ranges are checked at the UI/profile layer.
     * Returns the number of currently visible mask pixels (alpha > 0.10).
     */
    int detect(byte[] rgba,float[] y,int w,int h,double dt,int method,float threshold,
               float softness,float backgroundSeconds,float holdSeconds,int support,float chromaWeight){
        int n=w*h;
        if(w<2||h<2||rgba.length<n*4||y.length<n||method<0||method>2||support<0||support>8)
            throw new IllegalArgumentException("Motion mask geometry or settings");
        if(width!=w||height!=h){
            reset();width=w;height=h;
            backgroundY=y.clone();previousY=y.clone();
            backgroundRgb=new float[3*n];previousRgb=new float[3*n];raw=new float[n];mask=new float[n];
            for(int i=0;i<n;i++){int k=i*4,j=i*3;
                for(int c=0;c<3;c++)backgroundRgb[j+c]=previousRgb[j+c]=u(rgba[k+c]);
            }
            frames=1;return active=0;
        }
        dt=Math.max(0.001,Math.min(2,dt));
        float shiftPrev=medianShift(y,previousY,n),shiftBg=medianShift(y,backgroundY,n);
        float adaptation=(float)(1-Math.exp(-dt/Math.max(.1,backgroundSeconds)));
        float persistence=holdSeconds<=0?0:(float)Math.exp(-Math.log(2)*dt/holdSeconds);
        float chroma=clip(chromaWeight,0,2),thresholdSafe=Math.max(.01f,threshold);
        float softnessSafe=Math.max(.5f,softness);
        // Detection pass is independent of the compositing pass.
        for(int i=0;i<n;i++){
            int pix=4*i,j=3*i;float Y=y[i];
            float tdY=Y-previousY[i]-shiftPrev, bdY=Y-backgroundY[i]-shiftBg;
            float tdR=u(rgba[pix])-previousRgb[j],tdG=u(rgba[pix+1])-previousRgb[j+1],tdB=u(rgba[pix+2])-previousRgb[j+2];
            float bdR=u(rgba[pix])-backgroundRgb[j],bdG=u(rgba[pix+1])-backgroundRgb[j+1],bdB=u(rgba[pix+2])-backgroundRgb[j+2];
            float tl=.2126f*tdR+.7152f*tdG+.0722f*tdB;
            float bl=.2126f*bdR+.7152f*bdG+.0722f*bdB;
            float tColor=Math.max(Math.abs(tdR-tl),Math.max(Math.abs(tdG-tl),Math.abs(tdB-tl)));
            float bColor=Math.max(Math.abs(bdR-bl),Math.max(Math.abs(bdG-bl),Math.abs(bdB-bl)));
            float temporal=(float)Math.hypot(tdY,chroma*tColor);
            float background=(float)Math.hypot(bdY,chroma*bColor);
            float score=method==TEMPORAL?temporal:method==BACKGROUND?background:(float)Math.sqrt(temporal*background);
            float alpha=clip((score-thresholdSafe)/softnessSafe,0,1);
            raw[i]=alpha;
            // Learn stationary background; slowly absorb persistent foreground after many seconds.
            float update=adaptation*(background<thresholdSafe*1.5f?1:.015f);
            backgroundY[i]+=update*(Y-backgroundY[i]);
            for(int c=0;c<3;c++){
                float curr=u(rgba[pix+c]);
                backgroundRgb[j+c]+=update*(curr-backgroundRgb[j+c]);
                previousRgb[j+c]=curr;
            }
            previousY[i]=Y;
        }
        active=0;
        for(int yy=0;yy<h;yy++)for(int xx=0;xx<w;xx++){
            int i=yy*w+xx;float alpha=raw[i];
            if(support>0&&alpha>0){
                int count=0;
                for(int yy2=Math.max(0,yy-1);yy2<=Math.min(h-1,yy+1);yy2++)
                    for(int xx2=Math.max(0,xx-1);xx2<=Math.min(w-1,xx+1);xx2++)
                        if(raw[yy2*w+xx2]>.15f)count++;
                if(count<support)alpha=0;
            }
            mask[i]=Math.max(alpha,mask[i]*persistence);
            if(mask[i]>.1f)active++;
        }
        frames++;totalAge+=dt;
        return active;
    }
    int[] visited,queue;
    /**
     * Optional 4-connected postprocessing of the CURRENT temporal matte.
     * Removes small isolated foreground islands, then fills enclosed small holes.
     * Zero limits disable the corresponding operation; does not alter the
     * background model itself. These operations are intentionally CPU-side.
     */
    int refine(int minArea,int maxHoleArea){
        if(mask==null)return 0;
        if(minArea<0||maxHoleArea<0||minArea>4096||maxHoleArea>4096)
            throw new IllegalArgumentException("Mask cleanup limits");
        int n=mask.length;
        if((minArea<=1&&maxHoleArea==0)||n==0)return active;
        if(visited==null||visited.length!=n){visited=new int[n];queue=new int[n];}
        java.util.Arrays.fill(visited,0);
        if(minArea>1){
            for(int start=0;start<n;start++){
                if(visited[start]!=0||mask[start]<=.10f)continue;
                int head=0,tail=0;queue[tail++]=start;visited[start]=1;
                while(head<tail){
                    int index=queue[head++],x=index%width,y=index/width;
                    if(x>0)tail=addNeighbor(index-1,1,true,tail);
                    if(x+1<width)tail=addNeighbor(index+1,1,true,tail);
                    if(y>0)tail=addNeighbor(index-width,1,true,tail);
                    if(y+1<height)tail=addNeighbor(index+width,1,true,tail);
                }
                if(tail<minArea)for(int k=0;k<tail;k++)mask[queue[k]]=0;
            }
        }
        if(maxHoleArea>0){
            java.util.Arrays.fill(visited,0);
            for(int start=0;start<n;start++){
                if(visited[start]!=0||mask[start]>.10f)continue;
                int head=0,tail=0;boolean border=false;
                queue[tail++]=start;visited[start]=2;
                while(head<tail){
                    int index=queue[head++],x=index%width,y=index/width;
                    if(x==0||x==width-1||y==0||y==height-1)border=true;
                    if(x>0)tail=addNeighbor(index-1,2,false,tail);
                    if(x+1<width)tail=addNeighbor(index+1,2,false,tail);
                    if(y>0)tail=addNeighbor(index-width,2,false,tail);
                    if(y+1<height)tail=addNeighbor(index+width,2,false,tail);
                }
                if(!border&&tail<=maxHoleArea)for(int k=0;k<tail;k++)mask[queue[k]]=1;
            }
        }
        active=0;
        for(float v:mask)if(v>.10f)active++;
        return active;
    }
    private int addNeighbor(int index,int marker,boolean foreground,int tail){
        if(visited[index]==0&&(mask[index]>.10f)==foreground){
            visited[index]=marker;queue[tail++]=index;
        }
        return tail;
    }
    /** Only active mask pixels survive. The matte is always exact RGB black outside. */
    void composite(byte[] rgba,int mode,float strength){
        if(mask==null)throw new IllegalStateException("Motion isolation not initialized");
        if(rgba.length<4*mask.length)throw new IllegalArgumentException("Frame does not match mask");
        float opacity=clip(strength,0,1);
        for(int i=0;i<mask.length;i++){
            int j=i*4;float a=clip(mask[i]*opacity,0,1);
            if(mode==MASK){int v=byteClip(a*255);rgba[j]=rgba[j+1]=rgba[j+2]=(byte)v;}
            else {for(int c=0;c<3;c++)rgba[j+c]=(byte)byteClip(u(rgba[j+c])*a);}
            rgba[j+3]=(byte)255;
        }
    }
}

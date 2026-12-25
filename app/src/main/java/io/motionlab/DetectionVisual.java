// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

/**
 * Motion visualisation, not a physical motion vector estimator.
 * A positive luma residual is coloured warm; negative cold. Both have no
 * intrinsic direction/velocity meaning. Static edge style is explicitly separate.
 *
 * All arrays are full-frame, row-major; byte[] is RGBA in OpenCV order.
 */
final class DetectionVisual {
    static final int CHROMA=5, DARK=6, HEAT=7, EDGE_STYLE=8;
    private float[] held;
    private int width=-1,height=-1;
    int detected=0;

    void reset(){held=null;width=height=-1;detected=0;}

    static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    static int u(byte a){return a&255;}
    static int c(float v){return (int)(clamp(v,0,255)+.5f);}
    static float grad(float[] l,int w,int h,int x,int y){
        // Central differences; no wrapping at borders, cheap enough for a live overlay.
        int x0=Math.max(0,x-1),x1=Math.min(w-1,x+1);
        int y0=Math.max(0,y-1),y1=Math.min(h-1,y+1);
        float gx=.5f*(l[y*w+x1]-l[y*w+x0]);
        float gy=.5f*(l[y1*w+x]-l[y0*w+x]);
        return (float)Math.hypot(gx,gy);
    }

    /** New frame: update temporal hold, composite, and report current active pixel count.
      * threshold and residual are in 8-bit luminance units (post gain).
      */
    int apply(byte[] rgba,float[] clean,float[] amplified,int w,int h,int mode,
              double dt,float threshold,float sensitivity,float holdSeconds,
              float edgeFloor,float opacity,float backgroundDim) {
        int n=w*h;
        if(w<2||h<2||rgba.length<n*4||clean.length<n||amplified.length<n)throw new IllegalArgumentException("Geometry");
        if(width!=w||height!=h||held==null){held=new float[n];width=w;height=h;}
        float persistence=holdSeconds<=.001f?0:(float)Math.exp(-Math.log(2)*Math.min(2,Math.max(0,dt))/holdSeconds);
        float alphaLimit=clamp(opacity,0,1),dim=clamp(backgroundDim,0,1);
        detected=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x,k=4*i;
            float grad=grad(clean,w,h,x,y);
            float edgeGate=clamp(grad/Math.max(.001f,edgeFloor),0,1);
            float r=amplified[i]-clean[i];
            if(!Float.isFinite(r))r=0;
            float current=r*edgeGate;
            float decay=held[i]*persistence;
            // Signed peak hold: sign identifies brighter/darker displacement fringe.
            float value=Math.abs(current)>Math.abs(decay)?current:decay;
            held[i]=value;
            float magnitude=Math.max(0,Math.abs(value)-threshold);
            float activity=1-(float)Math.exp(-magnitude*Math.max(.01f,sensitivity)/20f);
            if(mode==EDGE_STYLE){
                // A purely illustrative edge rendering that may illuminate static edges.
                activity=1-(float)Math.exp(-Math.max(0,grad-edgeFloor)*Math.max(.01f,sensitivity)/90f);
                value=(clean[y*w+Math.min(w-1,x+1)]-clean[y*w+Math.max(0,x-1)])+
                      .35f*(clean[Math.min(h-1,y+1)*w+x]-clean[Math.max(0,y-1)*w+x]);
            }
            if(activity>.10f)detected++;
            int rr=u(rgba[k]),gg=u(rgba[k+1]),bb=u(rgba[k+2]);
            float base=mode==DARK?0:mode==HEAT?.16f:1-dim;
            float R=rr*base,G=gg*base,B=bb*base;
            float mix=alphaLimit*activity;
            if(mode==HEAT){
                // Ordered heat scale: blue -> cyan -> yellow -> red.
                float hr,hg,hb;
                if(activity<.33f){float t=activity/.33f;hr=0;hg=170*t;hb=240;}
                else if(activity<.66f){float t=(activity-.33f)/.33f;hr=255*t;hg=170+85*t;hb=240*(1-t);}
                else{float t=(activity-.66f)/.34f;hr=255;hg=255*(1-t);hb=0;}
                R=R*(1-mix)+hr*mix;G=G*(1-mix)+hg*mix;B=B*(1-mix)+hb*mix;
            }else{
                float hotR=value>=0?255:20,hotG=value>=0?70:235,hotB=value>=0?52:255;
                // High energy becomes nearly white along the core, mimicking bright fringe outlines.
                float white=clamp((activity-.68f)/.32f,0,1)*.6f;
                hotR=hotR*(1-white)+255*white;
                hotG=hotG*(1-white)+250*white;
                hotB=hotB*(1-white)+255*white;
                R=R*(1-mix)+hotR*mix;G=G*(1-mix)+hotG*mix;B=B*(1-mix)+hotB*mix;
            }
            rgba[k]=(byte)c(R);rgba[k+1]=(byte)c(G);rgba[k+2]=(byte)c(B);rgba[k+3]=(byte)255;
        }
        return detected;
    }
}

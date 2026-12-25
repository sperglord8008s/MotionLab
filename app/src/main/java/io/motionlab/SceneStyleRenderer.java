// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

/** Shared pure-Java display compositor. Does not select or modify the Scene engine.
 *  Input: aligned original RGBA and processed RGBA from the currently selected
 *  temporal Scene; the optional foreground matte is computed independently.
 *  Neither heat colours nor contours are calibrated physical measurements.
 */
final class SceneStyleRenderer {
    static float clamp(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
    static int channel(byte b){return b&255;}
    static int u8(float v){return Math.round(clamp(v,0,255));}
    static float luminance(float r,float g,float b){return .2126f*r+.7152f*g+.0722f*b;}
    static float edge(float[] y,int w,int h,int x,int row){
        int l=Math.max(0,x-1),r=Math.min(w-1,x+1);
        int t=Math.max(0,row-1),b=Math.min(h-1,row+1);
        return (float)Math.hypot((y[row*w+r]-y[row*w+l])*.5f,(y[b*w+x]-y[t*w+x])*.5f);
    }
    static float activity(float signal,float threshold,float sensitivity){
        float x=Math.max(0,signal-threshold);
        return 1-(float)Math.exp(-x*Math.max(.05f,sensitivity)/20f);
    }
    static void heat(float activity,float[] dest){
        float a=clamp(activity,0,1);
        if(a<.33f){float t=a/.33f;dest[0]=0;dest[1]=160*t;dest[2]=200+55*t;}
        else if(a<.67f){float t=(a-.33f)/.34f;dest[0]=255*t;dest[1]=160+95*t;dest[2]=255*(1-t);}
        else{float t=(a-.67f)/.33f;dest[0]=255;dest[1]=255*(1-t);dest[2]=0;}
    }
    static int render(byte[] original,byte[] amplified, float[] clean,int w,int h,
                      int style,float[] foreground,float sensitivity,float threshold,
                      float edgeFloor,float opacity,float dim){
        SceneStyleCatalog.style(style);
        int n=w*h;if(w<2||h<2||original.length<n*4||amplified.length<n*4||clean.length<n)
            throw new IllegalArgumentException("Scene/style frame dimensions");
        if(SceneStyleCatalog.needsForeground(style)&&(foreground==null||foreground.length<n))
            throw new IllegalArgumentException("Scene/style foreground unavailable");
        // Fast paths for simple outputs: no gradient, exponentials or RGB residual
        // measurements when the look only needs a copy or foreground alpha.
        if(style==0||style==9)return 0;
        if(style==17){
            for(int y=0;y<h;y++)System.arraycopy(original,4*y*w,amplified,4*y*w,4*(w/2));
            return 0;
        }
        if(style==3||style==4||style==5||style==7||style==13){
            int visible=0;
            for(int i=0;i<n;i++){
                int p=i*4;
                float matte=clamp(foreground[i],0,1);
                if(matte>.1f)visible++;
                if(style==5){
                    int grey=u8(matte*255);
                    amplified[p]=amplified[p+1]=amplified[p+2]=(byte)grey;
                }else{
                    byte[] src=(style==3||style==7)?original:amplified;
                    for(int c=0;c<3;c++)amplified[p+c]=(byte)u8(channel(src[p+c])*matte);
                }
                amplified[p+3]=(byte)255;
            }
            return visible;
        }
        if(style==10){
            for(int p=0;p<n*4;p+=4){
                for(int c=0;c<3;c++){
                    amplified[p+c]=(byte)u8(128+channel(amplified[p+c])-channel(original[p+c]));
                }
                amplified[p+3]=(byte)255;
            }
            return 0;
        }
        float alpha=clamp(opacity,0,1),shadow=1-clamp(dim,0,1);
        boolean requiresEdges=style==1||style==8||style==12||style==14||style==15;
        int detected=0;float[] color=new float[3]; // reused per-pixel; no allocations per pixel
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int i=y*w+x,p=i*4;
            int r=channel(original[p]),g=channel(original[p+1]),b=channel(original[p+2]);
            int R=channel(amplified[p]),G=channel(amplified[p+1]),B=channel(amplified[p+2]);
            float dr=R-r,dg=G-g,db=B-b;
            float dY=luminance(dr,dg,db);
            float dC=Math.max(Math.abs(dr-dY),Math.max(Math.abs(dg-dY),Math.abs(db-dY)));
            float magnitude=Math.max(Math.abs(dY),dC);
            float signed=Math.abs(dY)>=dC*.3f?dY:(Math.abs(dr)>=Math.abs(db)?dr:db);
            float edgeGate=requiresEdges?
                clamp(edge(clean,w,h,x,y)/Math.max(.5f,edgeFloor),0,1):1;
            float strength=activity(magnitude,threshold,sensitivity);
            float matte=foreground==null?0:clamp(foreground[i],0,1);
            float rr=R,gg=G,bb=B;
            if(style==1||style==12||style==14||style==15){
                float ink=clamp(strength*edgeGate*alpha,0,1);
                float hr=signed>=0?255:20,hg=signed>=0?62:240,hb=signed>=0?95:255;
                if(style==12){hr=signed>=0?245:25;hg=signed>=0?62:250;hb=signed>=0?255:228;}
                if(style==14||style==15){
                    float hot=activity(Math.abs(dY),threshold,sensitivity)*.4f;
                    rr=rr*(1-hot)+255*hot;
                    gg=gg*(1-hot)+155*hot;
                    bb=bb*(1-hot)+35*hot;
                }
                rr=rr*(1-ink)+hr*ink;gg=gg*(1-ink)+hg*ink;bb=bb*(1-ink)+hb*ink;
                if(style==15){rr*=matte;gg*=matte;bb*=matte;}
            }else if(style==2||style==11||style==16||style==18){
                float scalar=style==18?Math.abs(dY):style==2?Math.max(Math.abs(dY),dC*.75f):style==11?Math.max(dC,Math.abs(dY)*.65f):magnitude;
                float heatIntensity=activity(scalar,threshold,sensitivity);
                heat(heatIntensity,color);
                float mix=clamp(alpha*heatIntensity,0,1);
                rr=style==16?color[0]*mix:r*shadow*(1-mix)+color[0]*mix;
                gg=style==16?color[1]*mix:g*shadow*(1-mix)+color[1]*mix;
                bb=style==16?color[2]*mix:b*shadow*(1-mix)+color[2]*mix;
                if(style==16){rr*=matte;gg*=matte;bb*=matte;}
            }else if(style==3||style==7){rr=r*matte;gg=g*matte;bb=b*matte;}
            else if(style==4||style==13){rr=R*matte;gg=G*matte;bb=B*matte;}
            else if(style==5){rr=gg=bb=255*matte;}
            else if(style==6){
                float mix=clamp(matte*alpha,0,1);
                rr=r*shadow*(1-mix)+(signed>=0?255:50)*mix;
                gg=g*shadow*(1-mix)+(signed>=0?75:240)*mix;
                bb=b*shadow*(1-mix)+(signed>=0?60:250)*mix;
            }else if(style==8){
                // Illustrative static edges only; intentionally not classified as motion.
                float grad=edge(clean,w,h,x,y);
                float a=activity(grad,edgeFloor,sensitivity)*alpha;
                float dx=clean[y*w+Math.min(w-1,x+1)]-clean[y*w+Math.max(0,x-1)];
                rr=r*shadow*(1-a)+(dx>=0?250:45)*a;
                gg=g*shadow*(1-a)+(dx>=0?243:220)*a;
                bb=b*shadow*(1-a)+(dx>=0?255:250)*a;
            }else if(style==10){
                rr=128+dr;gg=128+dg;bb=128+db;
            }else if(style==17){
                if(x<w/2){rr=r;gg=g;bb=b;}
            }
            // 0 and 9: unmodified enhanced image.
            amplified[p]=(byte)u8(rr);amplified[p+1]=(byte)u8(gg);amplified[p+2]=(byte)u8(bb);amplified[p+3]=(byte)255;
            if(SceneStyleCatalog.needsForeground(style)){if(matte>.1f)detected++;}
            else if(strength>.1f)detected++;
        }
        return detected;
    }
}

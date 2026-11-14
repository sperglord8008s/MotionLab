package io.motionlab;

/** Pure Java, independently testable signal-processing primitives. Units: luma 0..255, radians, seconds. */
final class Signal {
    // Each row owns disjoint state; barriers between the update and reconstruction passes.
    static void rows(java.util.concurrent.ForkJoinPool pool,int height,java.util.function.IntConsumer row){
        if(pool==null||height<16){for(int y=0;y<height;y++)row.accept(y);return;}
        pool.invoke(new RowTask(0,height,Math.max(4,height/(pool.getParallelism()*3)),row));
    }
    static final class RowTask extends java.util.concurrent.RecursiveAction {
        final int a,b,chunk;final java.util.function.IntConsumer task;
        RowTask(int a,int b,int chunk,java.util.function.IntConsumer task){this.a=a;this.b=b;this.chunk=chunk;this.task=task;}
        protected void compute(){if(b-a<=chunk){for(int y=a;y<b;y++)task.accept(y);}else{int m=(a+b)/2;invokeAll(new RowTask(a,m,chunk,task),new RowTask(m,b,chunk,task));}}
    }
    static float clip(float v,float lo,float hi){return Math.max(lo,Math.min(hi,v));}
    /** Effective sample clock: never infer 30 Hz after a history reset. */
    static final class FrameClock {
        long last;
        double period;
        void reset(){last=0;period=0;}
        boolean discontinuity(long ns){return last!=0&&(ns<=last||ns-last>2_000_000_000L);}
        double tick(long ns){
            double dt=last==0?1./30:(ns-last)*1e-9;
            if(last!=0)period=period==0?dt:.75*period+.25*dt;
            last=ns;
            return dt;
        }
        double rate(){return period>0?1/period:0;}
        float upper(float requested){return period>0?Math.min(requested,(float)(.45/period)):requested;}
    }
    static final class Temporal {
        float[] previous;
        void reset(){previous=null;}
        void apply(float[] x,float strength,float sigma,double dt){
            if(previous==null || previous.length!=x.length){previous=x.clone();return;}
            // Noise-adaptive causal IIR: large changes bypass history. Time constant 80 ms at strength 1.
            float history=(float)(strength*Math.exp(-dt/.080));
            for(int i=0;i<x.length;i++){
                float d=x[i]-previous[i]; float r=d/Math.max(0.01f,sigma*2.5f);
                float w=history/(1+r*r*r*r);
                x[i]=previous[i]=x[i]-w*d;
            }
        }
    }
    /** Conservative grid-aware deblock. Do this before registration, while codec grid is still aligned. */
    static void deblock(float[] a,int w,int h,int grid,float strength,float threshold){
        if(strength<=0||grid<4)return;
        for(int y=0;y<h;y++)for(int x=grid;x<w-1;x+=grid){int i=y*w+x; boundary(a,i,1,strength,threshold);}
        for(int y=grid;y<h-1;y+=grid)for(int x=0;x<w;x++){int i=y*w+x;boundary(a,i,w,strength,threshold);}
    }
    private static void boundary(float[] a,int i,int step,float strength,float t){
        float p=a[i-step],q=a[i], d=q-p;
        float side=Math.abs(p-a[i-2*step])+Math.abs(a[i+step]-q);
        if(Math.abs(d)>t || Math.abs(d)<side*.75f || side>t*.6f)return;
        float correction=d*.25f*strength;
        a[i-step]+=correction; a[i]-=correction;
    }
    /** Approximate monogenic/Riesz phase, incremental quaternion-vector phase and causal bandpass. */
    static final class Phase {
        final int w,h,n; final float[] prev,px,py,fx,fy,sx,sy,bx,by,weight;
        boolean ready=false;
        Phase(int w,int h){this.w=w;this.h=h;n=w*h;prev=new float[n];px=new float[n];py=new float[n];fx=new float[n];fy=new float[n];sx=new float[n];sy=new float[n];bx=new float[n];by=new float[n];weight=new float[n];}
        void apply(float[] b,double dt,float low,float high,float gain,float noise,float maxPhase,boolean smooth,boolean reliability){
            apply(b,dt,low,high,gain,noise,maxPhase,smooth,reliability,null);
        }
        void apply(float[] b,double dt,float low,float high,float gain,float noise,float maxPhase,boolean smooth,boolean reliability,java.util.concurrent.ForkJoinPool pool){
            float df=(float)Math.exp(-2*Math.PI*high*dt), ds=(float)Math.exp(-2*Math.PI*low*dt);
            rows(pool,h,y->{for(int x=0;x<w;x++){
                int i=y*w+x;
                // Negative centered derivative approximates the two Riesz quadrature components.
                float qx=(b[y*w+Math.max(0,x-1)]-b[y*w+Math.min(w-1,x+1)])*.5f;
                float qy=(b[Math.max(0,y-1)*w+x]-b[Math.min(h-1,y+1)*w+x])*.5f;
                float c=b[i],p=prev[i],u=px[i],v=py[i];
                float amp2=c*c+qx*qx+qy*qy, old2=p*p+u*u+v*v;
                float minAmp2=Math.min(amp2,old2), floor=noise*noise;
                float conf=reliability?minAmp2/(minAmp2+floor+1e-8f):1;
                if(ready){
                    // q_current * conjugate(q_previous): retain in-plane phase components.
                    float dot=c*p+qx*u+qy*v, vx=qx*p-c*u, vy=qy*p-c*v, vz=qy*u-qx*v;
                    float norm=(float)Math.sqrt(vx*vx+vy*vy+vz*vz);
                    float k=norm>1e-8f?(float)Math.atan2(norm,dot)/norm:0;
                    float dx=vx*k*conf,dy=vy*k*conf;
                    fx[i]=df*(fx[i]+dx);fy[i]=df*(fy[i]+dy);
                    sx[i]=ds*(sx[i]+dx);sy[i]=ds*(sy[i]+dy);
                    bx[i]=sx[i]-fx[i];by[i]=sy[i]-fy[i];
                    weight[i]=conf;
                }
                prev[i]=c;px[i]=qx;py[i]=qy;
            }});
            if(!ready){ready=true;return;}
            rows(pool,h,y->{for(int x=0;x<w;x++){
                int i=y*w+x;float dx=bx[i],dy=by[i];
                if(smooth){float tx=0,ty=0,tw=0;
                    for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++){
                        int j=yy*w+xx;float wt=weight[j];tx+=bx[j]*wt;ty+=by[j]*wt;tw+=wt;
                    }
                    if(tw>1e-6f){dx=tx/tw;dy=ty/tw;}else{dx=dy=0;}
                }
                float c=prev[i],qx=px[i],qy=py[i];
                // Project phase vector onto local phase orientation; cap synthetic shift to avoid wrapping.
                if(qx*qx+qy*qy<1e-12f)continue;
                // Orientation chosen by local instantaneous phase; vector rotation avoids sign ambiguity at zero crossings.
                float ax=dx*gain*weight[i],ay=dy*gain*weight[i];
                float theta=(float)Math.sqrt(ax*ax+ay*ay);
                if(theta<1e-7f)continue;
                float t=Math.min(theta,maxPhase);
                b[i]=(float)(c*Math.cos(t)-(qx*ax+qy*ay)/theta*Math.sin(t));
            }});
        }
    }
}

package io.motionlab;

import android.opengl.*;
import java.nio.*;
import java.util.*;
import static android.opengl.GLES31.*;

/** Two compute passes per band. Persistent FP32 GPU temporal state; no vendor SDK. Worker-thread confined. */
final class GpuPhase implements AutoCloseable {
    EGLDisplay display=EGL14.EGL_NO_DISPLAY; EGLContext context=EGL14.EGL_NO_CONTEXT; EGLSurface surface=EGL14.EGL_NO_SURFACE;
    int update,reconstruct; String renderer="unknown"; final Map<Integer,Band> bands=new HashMap<>();
    static final String COMMON="""
        #version 310 es
        precision highp float;
        precision highp int;
        layout(local_size_x=16,local_size_y=8) in;
        layout(std430,binding=0) buffer Input { float b[]; };
        layout(std430,binding=1) buffer Prev { vec4 p[]; };
        layout(std430,binding=2) buffer State { vec4 s[]; };
        layout(std430,binding=3) buffer Delta { vec4 d[]; };
        uniform int w,h,ready;
        uniform float fastPole,slowPole,gain,noise2,limit;
        uniform int smoothPhase,reliable;
        int indexAt(ivec2 xy){ivec2 a=clamp(xy,ivec2(0),ivec2(w-1,h-1));return a.y*w+a.x;}
        """;
    static final String UPDATE=COMMON+"""
        void main(){
            ivec2 a=ivec2(gl_GlobalInvocationID.xy); if(a.x>=w||a.y>=h)return;
            int i=indexAt(a);
            vec3 q=vec3(b[i],.5*(b[indexAt(a-ivec2(1,0))]-b[indexAt(a+ivec2(1,0))]),.5*(b[indexAt(a-ivec2(0,1))]-b[indexAt(a+ivec2(0,1))]));
            vec3 old=p[i].xyz;
            if(ready==0){p[i]=vec4(q,0);s[i]=vec4(0);d[i]=vec4(0);return;}
            float m=min(dot(q,q),dot(old,old));
            float conf=reliable!=0?m/(m+noise2+1e-8):1.0;
            vec3 v=vec3(q.y*old.x-q.x*old.y,q.z*old.x-q.x*old.z,q.z*old.y-q.y*old.z);
            float n=length(v);float k=n>1e-8?atan(n,dot(q,old))/n:0.0;
            vec2 delta=v.xy*k*conf;
            vec4 st=s[i];st.xy=fastPole*(st.xy+delta);st.zw=slowPole*(st.zw+delta);
            s[i]=st;d[i]=vec4(st.zw-st.xy,conf,0);p[i]=vec4(q,0);
        }
        """;
    static final String RECON=COMMON+"""
        void main(){
            ivec2 a=ivec2(gl_GlobalInvocationID.xy);if(a.x>=w||a.y>=h)return;
            int i=indexAt(a);if(ready==0)return;
            vec3 q=p[i].xyz;vec2 motion=d[i].xy;
            if(smoothPhase!=0){
                vec2 sum=vec2(0);float wt=0.0;
                for(int y=-1;y<=1;y++)for(int x=-1;x<=1;x++){
                    ivec2 z=a+ivec2(x,y);if(z.x<0||z.x>=w||z.y<0||z.y>=h)continue;
                    vec3 v=d[indexAt(z)].xyz;sum+=v.xy*v.z;wt+=v.z;
                }
                motion=wt>1e-6?sum/wt:vec2(0);
            }
            if(dot(q.yz,q.yz)<1e-12)return;
            vec2 ax=motion*gain*d[i].z;float theta=length(ax);if(theta<1e-7)return;
            float t=min(theta,limit);b[i]=q.x*cos(t)-dot(q.yz,ax)/theta*sin(t);
        }
        """;
    static void require(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    static void check(String where){int e=glGetError();require(e==GL_NO_ERROR,where+" GL error 0x"+Integer.toHexString(e));}
    GpuPhase(){
        try{
            display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);require(display!=EGL14.EGL_NO_DISPLAY,"EGL display");
            int[] version=new int[2];require(EGL14.eglInitialize(display,version,0,version,1),"EGL init");
            int[] attr={EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_RENDERABLE_TYPE,0x40,EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_NONE};
            EGLConfig[] configs=new EGLConfig[1];int[] count=new int[1];require(EGL14.eglChooseConfig(display,attr,0,configs,0,1,count,0)&&count[0]>0,"EGL ES3 config");
            context=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,3,EGL14.EGL_NONE},0);
            require(context!=EGL14.EGL_NO_CONTEXT,"EGL context");
            surface=EGL14.eglCreatePbufferSurface(display,configs[0],new int[]{EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE},0);require(surface!=EGL14.EGL_NO_SURFACE,"EGL pbuffer");
            require(EGL14.eglMakeCurrent(display,surface,surface,context),"EGL current");
            int[] minor=new int[1],major=new int[1];glGetIntegerv(GL_MAJOR_VERSION,major,0);glGetIntegerv(GL_MINOR_VERSION,minor,0);require(major[0]>3||(major[0]==3&&minor[0]>=1),"GLES 3.1 required");
            renderer=glGetString(GL_RENDERER);update=program(UPDATE);reconstruct=program(RECON);selfTest();clear();
        }catch(RuntimeException ex){close();throw ex;}
    }
    static int program(String source){int sh=glCreateShader(GL_COMPUTE_SHADER);glShaderSource(sh,source);glCompileShader(sh);int[] ok=new int[1];glGetShaderiv(sh,GL_COMPILE_STATUS,ok,0);if(ok[0]==0){String log=glGetShaderInfoLog(sh);glDeleteShader(sh);throw new IllegalStateException("GPU shader: "+log);}
        int p=glCreateProgram();glAttachShader(p,sh);glLinkProgram(p);glDeleteShader(sh);glGetProgramiv(p,GL_LINK_STATUS,ok,0);if(ok[0]==0){String log=glGetProgramInfoLog(p);glDeleteProgram(p);throw new IllegalStateException("GPU link: "+log);}return p;}
    static final class Band {
        final int w,h,n;final int[] ids=new int[4];final FloatBuffer upload;boolean ready=false;
        Band(int w,int h){this.w=w;this.h=h;n=w*h;upload=ByteBuffer.allocateDirect(n*4).order(ByteOrder.nativeOrder()).asFloatBuffer();glGenBuffers(4,ids,0);
            for(int i=0;i<4;i++){glBindBuffer(GL_SHADER_STORAGE_BUFFER,ids[i]);glBufferData(GL_SHADER_STORAGE_BUFFER,n*(i==0?4:16),null,GL_DYNAMIC_COPY);}
            check("allocate");
        }
        void release(){glDeleteBuffers(4,ids,0);}
    }
    void clear(){for(Band b:bands.values())b.release();bands.clear();}
    static void ui(int p,String name,int val){glUniform1i(glGetUniformLocation(p,name),val);}
    static void uf(int p,String name,float val){glUniform1f(glGetUniformLocation(p,name),val);}
    void pass(int program,Band b,double dt,float low,float high,float gain,float noise,float limit,boolean smooth,boolean reliable){
        glUseProgram(program);ui(program,"w",b.w);ui(program,"h",b.h);ui(program,"ready",b.ready?1:0);
        uf(program,"fastPole",(float)Math.exp(-2*Math.PI*high*dt));uf(program,"slowPole",(float)Math.exp(-2*Math.PI*low*dt));uf(program,"gain",gain);uf(program,"noise2",noise*noise);uf(program,"limit",limit);ui(program,"smoothPhase",smooth?1:0);ui(program,"reliable",reliable?1:0);
        glDispatchCompute((b.w+15)/16,(b.h+7)/8,1);
    }
    void apply(int level,int w,int h,float[] values,double dt,float low,float high,float gain,float noise,float limit,boolean smooth,boolean reliable){
        Band b=bands.get(level);if(b==null||b.w!=w||b.h!=h){if(b!=null){b.release();bands.remove(level);}b=new Band(w,h);bands.put(level,b);}
        b.upload.clear();b.upload.put(values).flip();
        glBindBuffer(GL_SHADER_STORAGE_BUFFER,b.ids[0]);glBufferSubData(GL_SHADER_STORAGE_BUFFER,0,b.n*4,b.upload);
        for(int i=0;i<4;i++)glBindBufferBase(GL_SHADER_STORAGE_BUFFER,i,b.ids[i]);
        pass(update,b,dt,low,high,gain,noise,limit,smooth,reliable);glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);
        if(b.ready){pass(reconstruct,b,dt,low,high,gain,noise,limit,smooth,reliable);glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT|GL_BUFFER_UPDATE_BARRIER_BIT);
            glBindBuffer(GL_SHADER_STORAGE_BUFFER,b.ids[0]);Buffer mapped=glMapBufferRange(GL_SHADER_STORAGE_BUFFER,0,b.n*4,GL_MAP_READ_BIT);require(mapped instanceof ByteBuffer,"GPU readback");
            ((ByteBuffer)mapped).order(ByteOrder.nativeOrder()).asFloatBuffer().get(values);require(glUnmapBuffer(GL_SHADER_STORAGE_BUFFER),"GPU unmap");
        }
        b.ready=true;check("phase compute");
    }
    void selfTest(){int w=32,h=16;Signal.Phase ref=new Signal.Phase(w,h);double peak=0;
        for(int f=0;f<12;f++){float[] a=new float[w*h];for(int y=0;y<h;y++)for(int x=0;x<w;x++)a[y*w+x]=(float)(30*Math.cos(.9*x+.04*Math.sin(f*.3))+6*Math.sin(y*.8));float[] b=a.clone();
            ref.apply(a,1./30,.4f,4,8,1,1,true,true);apply(-1,w,h,b,1./30,.4f,4,8,1,1,true,true);
            for(int i=0;i<a.length;i++){require(Float.isFinite(b[i]),"GPU nonfinite");peak=Math.max(peak,Math.abs(a[i]-b[i]));}
        }require(peak<.10,"GPU numerical self-test error "+peak);
    }
    @Override public void close(){if(display!=EGL14.EGL_NO_DISPLAY){if(context!=EGL14.EGL_NO_CONTEXT&&EGL14.eglGetCurrentContext().equals(context)){clear();if(update!=0)glDeleteProgram(update);if(reconstruct!=0)glDeleteProgram(reconstruct);EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);}if(surface!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,surface);if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context);EGL14.eglReleaseThread();}display=EGL14.EGL_NO_DISPLAY;context=EGL14.EGL_NO_CONTEXT;}
}

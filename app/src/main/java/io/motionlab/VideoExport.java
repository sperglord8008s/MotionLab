package io.motionlab;

import android.graphics.Bitmap;
import android.media.*;
import android.opengl.*;
import android.os.Build;
import android.view.Surface;
import java.io.File;
import java.nio.*;
import java.util.concurrent.*;
import static android.opengl.GLES20.*;

/** Encodes the processed view to silent AVC/MP4 using MediaCodec's input surface. */
final class VideoExport {
    interface Done{void complete(File file,String error,int written,int dropped,String encoder);}
    static final class Frame{final Bitmap bitmap;final long ns;Frame(Bitmap b,long ns){bitmap=b;this.ns=ns;}}
    final ArrayBlockingQueue<Frame> frames=new ArrayBlockingQueue<>(6);
    final boolean offline;final File target;final Done done;
    volatile boolean finishing=false,failed=false;volatile int written=0,dropped=0;volatile String encoder="starting";
    VideoExport(File cache,boolean offline,Done done)throws Exception{this.offline=offline;this.done=done;target=File.createTempFile("motionlab-",".mp4",cache);new Thread(this::run,"MotionLab-encoder").start();}
    void offer(Bitmap b,long ns){
        if(finishing||failed)return;
        if(!offline&&frames.remainingCapacity()==0){dropped++;return;}
        Bitmap copy=b.copy(Bitmap.Config.ARGB_8888,false);
        if(copy==null){dropped++;return;}
        Frame f=new Frame(copy,ns);
        try{
            if(offline){while(!finishing&&!failed){if(frames.offer(f,100,TimeUnit.MILLISECONDS))return;}}
            else if(frames.offer(f))return;
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        copy.recycle();dropped++;
    }
    void finish(){finishing=true;}
    MediaCodec codec;MediaMuxer mux;Surface input;boolean muxStarted;int track=-1;
    EGLDisplay display=EGL14.EGL_NO_DISPLAY;EGLContext context=EGL14.EGL_NO_CONTEXT;EGLSurface surface=EGL14.EGL_NO_SURFACE;
    int program,texture,w,h;long firstNs=Long.MIN_VALUE,lastUs=-1;
    FloatBuffer vertices=ByteBuffer.allocateDirect(16*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    void run(){String error=null;try{
        while(!finishing||!frames.isEmpty()){Frame f=frames.poll(100,TimeUnit.MILLISECONDS);if(f==null)continue;
            try{if(codec==null)start(f.bitmap);render(f);drain(false);written++;}finally{f.bitmap.recycle();}
        }
        if(codec==null)throw new IllegalStateException("No frames received");
        codec.signalEndOfInputStream();drain(true);
    }catch(Exception e){failed=true;error=e.toString();}finally{
        finishing=true;Frame f;while((f=frames.poll())!=null)f.bitmap.recycle();
        try{if(muxStarted)mux.stop();}catch(Exception e){if(error==null)error=e.toString();}
        try{if(mux!=null)mux.release();}catch(Exception ignored){}
        if(display!=EGL14.EGL_NO_DISPLAY){EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);if(surface!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(display,surface);if(context!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(display,context);EGL14.eglReleaseThread();}
        try{if(codec!=null){codec.stop();codec.release();}}catch(Exception ignored){}
        if(input!=null)input.release();
        if(error!=null){target.delete();done.complete(null,error,written,dropped,encoder);}else done.complete(target,null,written,dropped,encoder);
    }}
    void start(Bitmap b)throws Exception{
        w=Math.max(32,b.getWidth()&~1);h=Math.max(32,b.getHeight()&~1);
        MediaFormat format=MediaFormat.createVideoFormat("video/avc",w,h);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        format.setInteger(MediaFormat.KEY_BIT_RATE,Math.max(1_500_000,Math.min(35_000_000,w*h*12)));
        format.setInteger(MediaFormat.KEY_FRAME_RATE,30);format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
        String name=null;
        if(Build.VERSION.SDK_INT>=29){for(MediaCodecInfo i:new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()){
            if(!i.isEncoder()||!i.isHardwareAccelerated())continue;try{MediaCodecInfo.CodecCapabilities c=i.getCapabilitiesForType("video/avc");boolean surf=false;for(int x:c.colorFormats)surf|=x==MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface;if(surf&&c.getVideoCapabilities().isSizeSupported(w,h)){name=i.getName();break;}}catch(Exception ignored){}
        }}
        codec=name==null?MediaCodec.createEncoderByType("video/avc"):MediaCodec.createByCodecName(name);
        encoder=codec.getName();codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);input=codec.createInputSurface();codec.start();
        mux=new MediaMuxer(target.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] ver=new int[2];ok(EGL14.eglInitialize(display,ver,0,ver,1),"EGL init");
        EGLConfig[] c=new EGLConfig[1];int[] n=new int[1];int[] attr={EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_WINDOW_BIT,0x3142,1,EGL14.EGL_NONE};
        ok(EGL14.eglChooseConfig(display,attr,0,c,0,1,n,0)&&n[0]>0,"EGL recordable config");
        context=EGL14.eglCreateContext(display,c[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
        surface=EGL14.eglCreateWindowSurface(display,c[0],input,new int[]{EGL14.EGL_NONE},0);
        ok(EGL14.eglMakeCurrent(display,surface,surface,context),"EGL encoder current");
        int vs=shader(GL_VERTEX_SHADER,"attribute vec2 a; attribute vec2 uv; varying vec2 t; void main(){gl_Position=vec4(a,0.,1.);t=uv;}");
        int fs=shader(GL_FRAGMENT_SHADER,"precision mediump float; varying vec2 t; uniform sampler2D tex; void main(){gl_FragColor=texture2D(tex,t);}");
        program=glCreateProgram();glAttachShader(program,vs);glAttachShader(program,fs);glLinkProgram(program);int[] check=new int[1];glGetProgramiv(program,GL_LINK_STATUS,check,0);ok(check[0]!=0,glGetProgramInfoLog(program));glDeleteShader(vs);glDeleteShader(fs);
        int[] ids=new int[1];glGenTextures(1,ids,0);texture=ids[0];glBindTexture(GL_TEXTURE_2D,texture);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
    }
    static void ok(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    static int shader(int t,String src){int s=glCreateShader(t);glShaderSource(s,src);glCompileShader(s);int[] q=new int[1];glGetShaderiv(s,GL_COMPILE_STATUS,q,0);ok(q[0]!=0,glGetShaderInfoLog(s));return s;}
    void render(Frame f){
        if(firstNs==Long.MIN_VALUE)firstNs=f.ns;
        long us=Math.max(lastUs+1,Math.max(0,(f.ns-firstNs)/1000));lastUs=us;
        glViewport(0,0,w,h);glClearColor(0,0,0,1);glClear(GL_COLOR_BUFFER_BIT);glUseProgram(program);
        float ratio=(float)f.bitmap.getWidth()/f.bitmap.getHeight(),dst=(float)w/h,sx=Math.min(1,ratio/dst),sy=Math.min(1,dst/ratio);
        vertices.clear();vertices.put(new float[]{-sx,-sy,0,1,sx,-sy,1,1,-sx,sy,0,0,sx,sy,1,0}).flip();
        int a=glGetAttribLocation(program,"a"),uv=glGetAttribLocation(program,"uv");vertices.position(0);glVertexAttribPointer(a,2,GL_FLOAT,false,16,vertices);glEnableVertexAttribArray(a);vertices.position(2);glVertexAttribPointer(uv,2,GL_FLOAT,false,16,vertices);glEnableVertexAttribArray(uv);
        glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture);GLUtils.texImage2D(GL_TEXTURE_2D,0,f.bitmap,0);glUniform1i(glGetUniformLocation(program,"tex"),0);glDrawArrays(GL_TRIANGLE_STRIP,0,4);
        ok(EGLExt.eglPresentationTimeANDROID(display,surface,us*1000),"encoder timestamp");ok(EGL14.eglSwapBuffers(display,surface),"encoder swap");
    }
    void drain(boolean eos){MediaCodec.BufferInfo bi=new MediaCodec.BufferInfo();long deadline=System.nanoTime()+15_000_000_000L;
        while(true){int k=codec.dequeueOutputBuffer(bi,eos?10_000:0);
            if(k==MediaCodec.INFO_TRY_AGAIN_LATER){if(!eos)return;if(System.nanoTime()>deadline)throw new IllegalStateException("Encoder drain timeout");continue;}
            if(k==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){ok(!muxStarted,"encoder changed format");track=mux.addTrack(codec.getOutputFormat());mux.start();muxStarted=true;continue;}
            if(k<0)continue;
            ByteBuffer b=codec.getOutputBuffer(k);
            if((bi.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0&&bi.size>0){ok(muxStarted&&b!=null,"encoder output format");b.position(bi.offset);b.limit(bi.offset+bi.size);mux.writeSampleData(track,b,bi);}
            codec.releaseOutputBuffer(k,false);if((bi.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0)return;
        }
    }
}

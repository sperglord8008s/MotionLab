package io.motionlab;

import org.opencv.core.*;
import org.opencv.imgproc.Imgproc;
import org.opencv.video.Video;
import org.opencv.android.Utils;
import android.graphics.Bitmap;
import java.util.*;

final class Engine {
    static final class Config {
        volatile boolean stab=true, denoise=true, phase=true, reliability=true, smooth=true, mono=false;
        // Camera2 lock requests are opt-in; an unsupported device remains in auto.
        volatile boolean cameraAeLock=false,cameraAwbLock=false;
        // CameraX is the default; direct Camera2 YUV is optional on any device.
        volatile int cameraBackend=0,cameraIso=400;
        volatile float cameraExposureMs=10;
        volatile boolean cameraTorch=false,cameraManual=false,cameraReduceIsp=false;
        volatile String cameraId=""; // Device-provided opaque ID; never assume fixed numbering.
        // Independent capture-input signal inspector; never changes the chosen Scene.
        volatile boolean probeEnabled=false;
        volatile float probeX=.5f,probeY=.5f,probeSize=.20f;
        // Separate axes: Scene chooses signal engine, Style chooses output rendering.
        // Legacy technical profiles are unchanged while sceneStyle=false.
        volatile boolean sceneStyle=false;
        volatile int sceneId=-1, sceneEngine=SceneStyleCatalog.PHASE, styleId=0;
        volatile float gain=12, low=.4f, high=4, noise=3, dn=.25f, block=0, blockThreshold=12, phaseLimit=1.0f, crop=.10f;
        volatile float isolationThreshold=7, isolationSoftness=10, isolationLearnSeconds=12,
                       isolationHold=.16f, isolationChroma=.4f,isolationOpacity=1;
        volatile int isolationMethod=0,isolationSupport=2, isolationMinArea=0,isolationHoleArea=0;
        volatile float eulerLow=.5f,eulerHigh=3,eulerY=0,eulerU=10,eulerV=10,eulerNoiseGate=.8f;
        volatile int eulerChannels=0;
        volatile boolean eulerSpatialSmooth=true;
        volatile float memadGain=4.27f, memadBackground=.54f;
        volatile int memadWindow=5,memadChannels=0;
        volatile float detectThreshold=2.5f, detectGain=6, detectHold=.16f,
                      detectEdgeFloor=8, detectOpacity=.85f, detectBaseDim=.40f;
        volatile int grid=8, levels=3, view=0, generation=0, threads=Math.max(1,Math.min(8,Runtime.getRuntime().availableProcessors())), backend=0, registrationSize=240, registrationIterations=18;
    }
    static final class Result {
        final Bitmap bitmap; final String diagnostic;
        Result(Bitmap b,String d){bitmap=b;diagnostic=d;}
    }
    final Config cfg; final Signal.Temporal temporal=new Signal.Temporal(); final DetectionVisual detector=new DetectionVisual(); final Memad memad=new Memad(); final MotionIsolation isolator=new MotionIsolation(); final EulerianColor eulerian=new EulerianColor(); boolean eulerianActive=false, foregroundActive=false;
    Mat anchor, fit; Signal.Phase[] phases; final Signal.FrameClock clock=new Signal.FrameClock(); int generation=-1, width=0,height=0, historyFrames=0, resets=0;
    double fps=0,cc=1,dx=0,dy=0,angle=0; String status="", resetReason="startup";
    GpuPhase gpu; boolean gpuFailed=false; String gpuFailure="", backendName="CPU";
    int appliedBackend=-1, appliedThreads=-1;
    java.util.concurrent.ForkJoinPool pool;
    Engine(Config c){cfg=c;}
    void setupCompute(){
        int n=Math.max(1,Math.min(16,cfg.threads));
        if(n!=appliedThreads){if(pool!=null)pool.shutdown();pool=n>1?new java.util.concurrent.ForkJoinPool(n):null;Core.setNumThreads(n);appliedThreads=n;}
        if(cfg.backend!=appliedBackend){if(gpu!=null){gpu.close();gpu=null;}gpuFailed=false;gpuFailure="";appliedBackend=cfg.backend;resetHistory();}
        if(cfg.backend==0&&gpu==null&&!gpuFailed){
            try{gpu=new GpuPhase();String r=gpu.renderer.toLowerCase(Locale.US);if(r.contains("swiftshader")||r.contains("llvmpipe")||r.contains("software"))throw new IllegalStateException("software renderer");}
            catch(RuntimeException|LinkageError ex){disableGpu(ex);}
        }
        backendName=gpu!=null?"GLES compute ("+gpu.renderer+")":"CPU ×"+appliedThreads+(gpuFailed?" [GPU fallback]":"");
    }
    void disableGpu(Throwable ex){
        gpuFailed=true;gpuFailure=ex.getMessage()==null?ex.getClass().getSimpleName():ex.getMessage();android.util.Log.w("MotionLab","GPU fallback",ex);
        if(gpu!=null){try{gpu.close();}catch(RuntimeException ignored){}gpu=null;}
        resetHistory();backendName="CPU ×"+appliedThreads+" [GPU fallback]";
    }
    void close(){reset();if(gpu!=null){gpu.close();gpu=null;}if(pool!=null){pool.shutdown();pool=null;}}
    void resetHistory(){temporal.reset();detector.reset();memad.reset();isolator.reset();eulerian.reset();eulerianActive=false;foregroundActive=false;phases=null;if(gpu!=null)gpu.clear();historyFrames=0;resets++;}
    void reset(){if(anchor!=null)anchor.release();if(fit!=null)fit.release();anchor=fit=null;clock.reset();fps=0;resetHistory();}
    static Mat keep(ArrayList<Mat> list,Mat m){list.add(m);return m;}
    Result process(Mat input,long ns){
        ArrayList<Mat> mem=new ArrayList<>();
        long started=System.nanoTime(), t0=started, tReg=0,tPhase=0,tMask=0,tStyle=0;
        try {
            setupCompute();
            int w=input.cols(),h=input.rows(); if(w<32||h<32)throw new IllegalArgumentException("Frame too small");
            int gen=cfg.generation;
            boolean geometry=w!=width||h!=height, gap=clock.discontinuity(ns);
            if(generation!=gen||geometry||gap){
                resetReason=gap?"timestamp gap/order":geometry?"geometry":"source/settings/reset";
                reset();generation=gen;width=w;height=h;
            }
            double dt=clock.tick(ns);fps=clock.rate();
            Mat gray8=keep(mem,new Mat()), gray=keep(mem,new Mat());Imgproc.cvtColor(input,gray8,Imgproc.COLOR_RGBA2GRAY);gray8.convertTo(gray,CvType.CV_32F);
            float[] luma=new float[w*h];gray.get(0,0,luma);Signal.deblock(luma,w,h,cfg.grid,cfg.block,cfg.blockThreshold);gray.put(0,0,luma);
            t0=System.nanoTime();
            Mat aligned=gray, rgb=input; status="off";cc=1;dx=dy=angle=0;
            if(cfg.stab){
                Mat small=keep(mem,new Mat());double scale=Math.min(1,(double)cfg.registrationSize/Math.max(w,h));int sw=Math.max(16,(int)Math.round(w*scale)),sh=Math.max(16,(int)Math.round(h*scale));
                Imgproc.resize(gray,small,new Size(sw,sh),0,0,Imgproc.INTER_AREA);Imgproc.GaussianBlur(small,small,new Size(5,5),0);small.convertTo(small,CvType.CV_32F,1./255);
                if(anchor==null){anchor=small.clone();fit=Mat.eye(2,3,CvType.CV_32F);status="anchor";}
                else {
                    try {
                        Mat mask=keep(mem,new Mat());cc=Video.findTransformECC(anchor,small,fit,Video.MOTION_EUCLIDEAN,new TermCriteria(TermCriteria.COUNT|TermCriteria.EPS,cfg.registrationIterations,1e-5),mask,5);
                        if(!Double.isFinite(cc)||cc<.78)throw new IllegalStateException("low correlation");status="locked";
                    } catch(Exception ex){reanchor(small);status="re-anchor: fit lost";cc=0;}
                }
                float[] a=new float[6];fit.get(0,0,a);float sx=(float)w/sw,sy=(float)h/sh;
                double theta=Math.atan2(a[3],a[0]),cs=Math.cos(theta),sn=Math.sin(theta);dx=a[2]*sx;dy=a[5]*sy;angle=Math.toDegrees(theta);
                int mx=(int)(w*cfg.crop),my=(int)(h*cfg.crop);
                if(!inside(cs,sn,dx,dy,w,h,mx,my)){reanchor(small);cs=1;sn=0;dx=dy=angle=0;status="re-anchor: crop limit";}
                Mat transform=keep(mem,new Mat(2,3,CvType.CV_64F));transform.put(0,0,cs,-sn,dx,sn,cs,dy);
                Mat fullY=keep(mem,new Mat()),fullRGB=keep(mem,new Mat());
                Imgproc.warpAffine(gray,fullY,transform,new Size(w,h),Imgproc.INTER_LINEAR|Imgproc.WARP_INVERSE_MAP,Core.BORDER_CONSTANT,Scalar.all(0));
                Imgproc.warpAffine(input,fullRGB,transform,new Size(w,h),Imgproc.INTER_LINEAR|Imgproc.WARP_INVERSE_MAP,Core.BORDER_CONSTANT,Scalar.all(0));
                Rect crop=new Rect(mx,my,w-2*mx,h-2*my);Mat ySlice=keep(mem,new Mat(fullY,crop)), rgbSlice=keep(mem,new Mat(fullRGB,crop));aligned=keep(mem,ySlice.clone());rgb=keep(mem,rgbSlice.clone());
            }
            tReg=System.nanoTime()-t0;
            int aw=aligned.cols(),ah=aligned.rows();float[] clean=new float[aw*ah];aligned.get(0,0,clean);
            if(cfg.denoise)temporal.apply(clean,cfg.dn,cfg.noise,dt);else temporal.reset();
            Mat y=keep(mem,new Mat(ah,aw,CvType.CV_32F));y.put(0,0,clean);Mat out=y;
            t0=System.nanoTime();
            float high=clock.upper(cfg.high),low=cfg.low;
            boolean composer=cfg.sceneStyle;
            boolean phaseRequested=composer?(cfg.sceneEngine==SceneStyleCatalog.PHASE&&cfg.phase):
                    (cfg.phase&&(cfg.view<9||cfg.view==MotionIsolation.PHASE));
            if(phaseRequested&&high>low){
                int n=cfg.levels; ArrayList<Mat> bands=new ArrayList<>();Mat cur=y;
                for(int j=0;j<n&&cur.cols()>=16&&cur.rows()>=16;j++){
                    Mat down=keep(mem,new Mat()),up=keep(mem,new Mat()),band=keep(mem,new Mat());Imgproc.pyrDown(cur,down);Imgproc.pyrUp(down,up,cur.size());Core.subtract(cur,up,band);bands.add(band);cur=down;
                }
                float[][] values=new float[bands.size()][];
                for(int j=0;j<bands.size();j++){Mat band=bands.get(j);values[j]=new float[band.rows()*band.cols()];band.get(0,0,values[j]);}
                if(gpu!=null){
                    try{for(int j=0;j<bands.size();j++){Mat band=bands.get(j);gpu.apply(j,band.cols(),band.rows(),values[j],dt,low,high,cfg.gain,cfg.noise/(float)Math.pow(1.4,j),cfg.phaseLimit,cfg.smooth,cfg.reliability);}}
                    catch(RuntimeException|LinkageError ex){disableGpu(ex);for(int j=0;j<bands.size();j++)bands.get(j).get(0,0,values[j]);}
                }
                if(gpu==null){
                    if(phases==null||phases.length!=bands.size())phases=new Signal.Phase[bands.size()];
                    for(int j=0;j<bands.size();j++){Mat band=bands.get(j);if(phases[j]==null||phases[j].w!=band.cols()||phases[j].h!=band.rows())phases[j]=new Signal.Phase(band.cols(),band.rows());
                        phases[j].apply(values[j],dt,low,high,cfg.gain,cfg.noise/(float)Math.pow(1.4,j),cfg.phaseLimit,cfg.smooth,cfg.reliability,pool);}
                }
                for(int j=0;j<bands.size();j++)bands.get(j).put(0,0,values[j]);
                for(int j=bands.size()-1;j>=0;j--){Mat up=keep(mem,new Mat()),sum=keep(mem,new Mat());Imgproc.pyrUp(cur,up,bands.get(j).size());Core.add(up,bands.get(j),sum);cur=sum;}out=cur;
                historyFrames++;
            }else {if(historyFrames>0){if(gpu!=null)gpu.clear();phases=null;historyFrames=0;}}
            tPhase=System.nanoTime()-t0;
            int mode=cfg.view;
            // Only allocate/read the phase reconstruction and legacy greyscale
            // buffers when the selected output actually consumes them.
            boolean needsModified=(composer&&cfg.sceneEngine==SceneStyleCatalog.PHASE)||
                (!composer&&(mode<=8||mode==MotionIsolation.PHASE));
            float[] modified=null;
            if(needsModified){modified=new float[aw*ah];out.get(0,0,modified);}
            Mat output=keep(mem,new Mat(ah,aw,CvType.CV_8UC4));
            byte[] rgba=new byte[aw*ah*4];rgb.get(0,0,rgba);
            byte[] base=null;
            if(!composer&&mode<DetectionVisual.CHROMA){
                Mat baseGray=keep(mem,new Mat());
                Imgproc.cvtColor(rgb,baseGray,Imgproc.COLOR_RGBA2GRAY);
                base=new byte[aw*ah];baseGray.get(0,0,base);
            }
            int activity=0;float colourEnergy=0;
            boolean eulerianMode=!composer&&mode>=EulerianColor.ENHANCED&&mode<=EulerianColor.ISOLATED;
            boolean eulerianNeeded=eulerianMode||
                    (composer&&cfg.sceneEngine==SceneStyleCatalog.EULERIAN);
            if(!eulerianNeeded&&eulerianActive){eulerian.reset();eulerianActive=false;}
            if(composer){
                int engine=cfg.sceneEngine,style=cfg.styleId;
                byte[] original=style==0||style==9?rgba:rgba.clone();
                if(engine==SceneStyleCatalog.PHASE){
                    for(int i=0;i<aw*ah;i++){
                        int j=i*4;float delta=modified[i]-clean[i];
                        for(int c=0;c<3;c++)rgba[j+c]=(byte)Math.round(Signal.clip((rgba[j+c]&255)+delta,0,255));
                    }
                }else if(engine==SceneStyleCatalog.EULERIAN){
                    if(!eulerianActive){eulerian.reset();eulerianActive=true;}
                    colourEnergy=eulerian.apply(rgba,aw,ah,dt,cfg.eulerLow,cfg.eulerHigh,
                        cfg.eulerY,cfg.eulerU,cfg.eulerV,cfg.eulerChannels,
                        cfg.eulerSpatialSmooth,cfg.eulerNoiseGate,cfg.denoise,cfg.dn,cfg.noise,false);
                }else if(engine==SceneStyleCatalog.MEMAD){
                    memad.process(rgba,aw,ah,cfg.memadWindow,cfg.memadGain,1f,
                        cfg.memadChannels,false,cfg.denoise,cfg.dn,cfg.noise,dt,cfg.detectThreshold);
                }else throw new IllegalArgumentException("Unknown Scene engine");
                // Mask detection is the most expensive display-stage operation.
                // Skip it for styles that do not use foreground pixels. Returning
                // to a masked style warms a new reference WITHOUT restarting the
                // phase / MEMAD / Eulerian Scene histories.
                boolean maskNeeded=SceneStyleCatalog.needsForeground(style);
                if(maskNeeded){
                    if(!foregroundActive){isolator.reset();foregroundActive=true;}
                    long maskStart=System.nanoTime();
                    int method=SceneStyleCatalog.adaptiveBackground(style)?
                            MotionIsolation.BACKGROUND:cfg.isolationMethod;
                    float holdSeconds=style==6?Math.max(cfg.isolationHold,.55f):cfg.isolationHold;
                    activity=isolator.detect(original,clean,aw,ah,dt,method,
                        cfg.isolationThreshold,cfg.isolationSoftness,
                        cfg.isolationLearnSeconds,holdSeconds,
                        cfg.isolationSupport,cfg.isolationChroma);
                    activity=isolator.refine(cfg.isolationMinArea,cfg.isolationHoleArea);
                    tMask=System.nanoTime()-maskStart;
                }else if(foregroundActive){
                    isolator.reset();foregroundActive=false;
                }
                long styleStart=System.nanoTime();
                activity=SceneStyleRenderer.render(original,rgba,clean,aw,ah,style,
                    maskNeeded?isolator.mask:null,
                    cfg.detectGain,cfg.detectThreshold,cfg.detectEdgeFloor,
                    cfg.detectOpacity,cfg.detectBaseDim);
                tStyle=System.nanoTime()-styleStart;
            }else if(eulerianMode){
                if(!eulerianActive){eulerian.reset();eulerianActive=true;}
                if(mode==EulerianColor.ISOLATED){
                    isolator.detect(rgba,clean,aw,ah,dt,cfg.isolationMethod,
                        cfg.isolationThreshold,cfg.isolationSoftness,
                        cfg.isolationLearnSeconds,cfg.isolationHold,
                        cfg.isolationSupport,cfg.isolationChroma);
                    activity=isolator.refine(cfg.isolationMinArea,cfg.isolationHoleArea);
                }
                colourEnergy=eulerian.apply(rgba,aw,ah,dt,cfg.eulerLow,cfg.eulerHigh,
                        cfg.eulerY,cfg.eulerU,cfg.eulerV,cfg.eulerChannels,
                        cfg.eulerSpatialSmooth,cfg.eulerNoiseGate,cfg.denoise,cfg.dn,cfg.noise,
                        mode==EulerianColor.DIFFERENCE);
                if(mode==EulerianColor.ISOLATED)isolator.composite(rgba,mode,cfg.isolationOpacity);
            }else if(mode>=MotionIsolation.ORIGINAL&&mode<=MotionIsolation.PHASE){
                activity=isolator.detect(rgba,clean,aw,ah,dt,cfg.isolationMethod,
                        cfg.isolationThreshold,cfg.isolationSoftness,
                        cfg.isolationLearnSeconds,cfg.isolationHold,
                        cfg.isolationSupport,cfg.isolationChroma);
                activity=isolator.refine(cfg.isolationMinArea,cfg.isolationHoleArea);
                if(mode==MotionIsolation.AMPLIFIED){
                    memad.process(rgba,aw,ah,cfg.memadWindow,cfg.memadGain,1f,
                            cfg.memadChannels,false,cfg.denoise,cfg.dn,cfg.noise,dt,cfg.detectThreshold);
                }else if(mode==MotionIsolation.PHASE){
                    for(int i=0;i<aw*ah;i++){
                        int j=i*4;
                        float delta=modified[i]-clean[i];
                        for(int c=0;c<3;c++)rgba[j+c]=(byte)Math.round(Signal.clip((rgba[j+c]&255)+delta,0,255));
                    }
                }
                isolator.composite(rgba,mode,cfg.isolationOpacity);
            }else if(mode>=9){
                memad.process(rgba,aw,ah,cfg.memadWindow,cfg.memadGain,cfg.memadBackground,cfg.memadChannels,mode==10,cfg.denoise,cfg.dn,cfg.noise,dt,cfg.detectThreshold);
                activity=memad.lastActive;
            }else if(mode>=DetectionVisual.CHROMA){
                activity=detector.apply(rgba,clean,modified,aw,ah,mode,dt,
                        cfg.detectThreshold,cfg.detectGain,cfg.detectHold,
                        cfg.detectEdgeFloor,cfg.detectOpacity,cfg.detectBaseDim);
            }else{
                for(int i=0;i<base.length;i++){
                    int p=i*4;float orig=base[i]&255, target=mode==1?orig:mode==2?clean[i]:modified[i];
                    if(mode==3&&i%aw<aw/2)target=orig;
                    if(mode==4)target=128+modified[i]-clean[i];
                    float d=target-orig;
                    for(int c=0;c<3;c++)rgba[p+c]=(byte)Math.round(Signal.clip(cfg.mono||mode==4?target:(rgba[p+c]&255)+d,0,255));
                    rgba[p+3]=(byte)255;
                }
            }
            output.put(0,0,rgba);Bitmap bm=Bitmap.createBitmap(aw,ah,Bitmap.Config.ARGB_8888);Utils.matToBitmap(output,bm);
            return new Result(bm,String.format(Locale.US,"%s sample Hz • %d×%d • fit %s (%.2f) • x %.1f y %.1f θ %.2f°\nBand %.2f–%.2f Hz%s • phase %s • resets %d (%s)",fps>0?String.format(Locale.US,"%.1f",fps):"measuring",aw,ah,status,cc,dx,dy,angle,low,high,high<=low?" INACTIVE":high<cfg.high?" (rate limit)":"",!cfg.phase?"off":historyFrames<2?"warming/idle":Integer.toString(historyFrames),resets,resetReason)+"\n"+backendName+String.format(Locale.US," • ECC %.1f ms • MA %.1f ms • total %.1f ms",tReg/1e6,tPhase/1e6,(System.nanoTime()-started)/1e6)+(gpuFailed?" • "+gpuFailure:"")+(composer?String.format(Locale.US," • Scene %s • Style %s%s%s • style %.1f ms • mask %.1f ms%s",
                    SceneStyleCatalog.engineName(cfg.sceneEngine),
                    SceneStyleCatalog.style(cfg.styleId).name,
                    SceneStyleCatalog.needsForeground(cfg.styleId)?
                        String.format(Locale.US," • mask %.1f%%",100.0*activity/(aw*ah)):
                        " • mask bypassed",
                    cfg.sceneEngine==SceneStyleCatalog.EULERIAN?
                        String.format(Locale.US," • YUV %.2f–%.2f Hz (Δ %.2f)",
                            cfg.eulerLow,eulerian.effectiveHigh,colourEnergy):"",
                    tStyle/1e6,tMask/1e6,
                    SceneStyleCatalog.needsForeground(cfg.styleId)&&isolator.frames==1?
                        " (mask warming)":""):
                    eulerianMode?String.format(Locale.US," • Eulerian YUV %.2f–%.2f Hz%s • mean Δ RGB %.2f • warm %d%s",
                    cfg.eulerLow,eulerian.effectiveHigh,
                    eulerian.effectiveHigh<=cfg.eulerLow?" (band inactive)":"",
                    colourEnergy,eulerian.warmFrames(),mode==EulerianColor.ISOLATED?
                    String.format(Locale.US," • mask %.1f%%",100.0*activity/(aw*ah)):""):
                    mode>=MotionIsolation.ORIGINAL&&mode<=MotionIsolation.PHASE?String.format(Locale.US," • Isolation %s • active %.1f%% • background %.1f sec",
                    new String[]{"temporal","adaptive BG","intersection"}[Math.max(0,Math.min(cfg.isolationMethod,2))],
                    100.0*activity/(aw*ah),isolator.totalAge):
                    mode>=9?String.format(Locale.US," • MEMAD %s %d/%d history • Δ RGB %.1f%%",new String[]{"RGB","luma","chroma"}[Math.max(0,Math.min(cfg.memadChannels,2))],memad.warmFrames(),cfg.memadWindow,100.0*activity/(aw*ah)):mode>=5?String.format(Locale.US," • %s pixels %.1f%%",mode==8?"styled edge":"motion activity",100.0*activity/(aw*ah)):""));
        }finally{for(int i=mem.size()-1;i>=0;i--)mem.get(i).release();}
    }
    void reanchor(Mat small){resetReason="registration re-anchor";anchor.release();anchor=small.clone();fit.release();fit=Mat.eye(2,3,CvType.CV_32F);resetHistory();}
    static boolean inside(double c,double s,double dx,double dy,int w,int h,int mx,int my){for(int x:new int[]{mx,w-1-mx})for(int y:new int[]{my,h-1-my}){double xx=c*x-s*y+dx,yy=s*x+c*y+dy;if(xx<-.01||yy<-.01||xx>w-1+.01||yy>h-1+.01)return false;}return true;}
}

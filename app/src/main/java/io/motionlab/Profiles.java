package io.motionlab;
import org.json.JSONObject;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Versioned settings plus application-specific starting points. */
final class Profiles {
    static final String[] NAMES={"General / balanced","Machinery / rotating (slow)","Structural / deflection","Structural / vibration","Fine mechanical vibration","Biological / pulse","Biological / respiration","Airflow / flexible material","Tripod / maximum sensitivity","Handheld / robust","Motion Chroma / mechanical","Edge Vision / illustration","MEMAD / reference look","MEMAD / chrominance only",
"Motion-only / MEMAD on black","Motion-only / natural on black",
"Adaptive foreground / matte","Motion mask / diagnostics","Motion-only / phase amplified",
"Eulerian / colour pulse","Eulerian / slow colour changes","Eulerian / colour motion on black",
"Near-IR reflectance / luminance bandpass"};
    // gain, low Hz, high Hz, noise, denoise, limit, levels, long edge; stabilization, smoothing
    static final float[][] VALUES={
        {12,.3f,4,3,.20f,1,3,480,1,1},
        {8,1,12,2,.08f,.65f,3,480,1,1},
        {20,.05f,.8f,2,.12f,.8f,5,720,1,1},
        {14,.4f,6,2,.10f,.8f,4,480,1,1},
        {18,3,20,1.5f,.03f,.65f,3,360,1,1},
        {15,.65f,3,2,.12f,.65f,4,480,1,1},
        {10,.10f,.7f,2,.10f,.75f,4,480,1,1},
        {8,.2f,5,2,.08f,.65f,4,480,1,1},
        {30,.15f,5,1.5f,.04f,.8f,4,720,0,1},
        {6,.5f,3,4,.25f,.5f,3,360,1,1},
        {18,.4f,8,2,.12f,.8f,4,480,1,1},
        {0,.3f,4,3,0,1,3,480,0,1},
        {0,.3f,4,3,.0f,1,3,480,1,1},
        {0,.3f,4,2,.0f,1,3,480,1,1},
        {0,.3f,4,3,.10f,1,3,480,1,1},
        {0,.3f,4,3,.10f,1,3,480,1,1},
        {0,.3f,4,3,.10f,1,3,480,1,1},
        {0,.3f,4,3,.10f,1,3,480,1,1},
        {16,.3f,4,2,.08f,.9f,4,480,1,1},
        {0,.7f,2.5f,2,0,1,3,480,1,1},
        {0,.10f,.7f,2,0,1,3,480,1,1},
        {0,.4f,5,2,0,1,3,480,1,1},
        {0,.7f,3,2,0,1,3,480,1,1}
    };
    static final String[] NOTES={
        "General exploratory use.",
        "Low-frequency machine motion and slow rotating equipment. Match band to a known shaft frequency; fast motors need high-speed capture.",
        "Slow flexure and oscillation. Keep stationary background in view and wait several low-cutoff periods.",
        "Beams, floors and fixtures. Use a tripod; watch for aliasing and reference movement.",
        "High-frequency small movement. Use high camera sampling rate; the runtime limit may reduce or disable this band.",
        "Subtle rhythmic motion, not a heart-rate or medical diagnostic tool. Lock exposure; avoid facial or body motion.",
        "Slow breathing-related motion. Use a stable camera and reference; not a respiratory monitor.",
        "Flutter or flexible parts; visible texture is required. Not a direct measurement of air velocity.",
        "Rigid tripod only. Stabilization off preserves global displacement; check noise and clipping.",
        "Moderate gain and stronger noise suppression. Handheld shake, parallax and rolling shutter can still invalidate results.",
        "Red/cyan motion fringes on a darkened view. Colours encode signed luma residual, not velocity direction; static edges require no highlighting.",
        "Stylised luminous contour view like the example screenshot. It highlights static edges too: NOT a motion detector.",
        "MEMAD RGB as in the published algorithm: five preceding frames, α=4.27, β=0.54, matching the controls in the reference recording. Stabilization is a MotionLab addition.",
        "Our MEMAD extension: subtract moving-average colour changes while suppressing luminance fluctuations. Not the published reference mode; sensitive to exposure and white balance changes.",
        "Moving objects and their RGB difference fringes against absolute black. The temporal mask rejects fully stationary material.",
        "Show moving subject pixels in their original colours, all stationary pixels black. Best for clean observation of moving objects.",
        "Show everything differing from a slowly learned background, including objects that later stop moving. Distinct from moving-only detection.",
        "White on black shows exactly what the segmentation considers active. Use to tune threshold, registration, light-shift rejection and speckle cleanup.",
        "Run phase magnification first, then reveal only regions in the independently determined temporal motion mask. Best with steady lighting and tripod.",
        "True causal temporal colour bandpass in YUV, with 0.7–2.5 Hz colour-only gain. Not a medical pulse monitor.",
        "A longer-term 0.10–0.7 Hz chrominance band for slow changes; requires a stable camera and longer capture.",
        "Band-limited colour and subtle luma changes, then independently isolated moving regions on black. Small components and holes are optionally cleaned.",
        "Edge-independent temporal luminance for a separately illuminated mono/near-IR camera; requires stable lighting/exposure. Not a cardiovascular diagnostic instrument."
    };
    static JSONObject save(Engine.Config c,int size,String name)throws Exception{
        JSONObject j=new JSONObject();j.put("schema",1);j.put("name",name);j.put("liveSize",size);
        for(Field field:Engine.Config.class.getDeclaredFields()){
            if(!allowed(field))continue;j.put(field.getName(),field.get(c));
        }return j;
    }
    static boolean allowed(Field f){return !Modifier.isStatic(f.getModifiers())&&!f.getName().equals("generation")&&(f.getType()==boolean.class||f.getType()==int.class||f.getType()==float.class||f.getType()==String.class);}
    static JSONObject preset(int index)throws Exception{
        Engine.Config c=new Engine.Config();float[] p=VALUES[index];c.gain=p[0];c.low=p[1];c.high=p[2];c.noise=p[3];c.dn=p[4];c.phaseLimit=p[5];c.levels=(int)p[6];c.stab=p[8]>0;c.smooth=p[9]>0;
        if(index==10){c.view=5;c.detectThreshold=2;c.detectGain=8;c.detectHold=.2f;c.detectBaseDim=.46f;c.detectEdgeFloor=7;}
        if(index==11){c.view=8;c.phase=false;c.detectGain=9;c.detectOpacity=.95f;c.detectBaseDim=.55f;c.detectEdgeFloor=5;}
        if(index==12){c.view=9;c.phase=false;c.denoise=false;c.memadGain=4.27f;c.memadBackground=.54f;c.memadWindow=5;c.memadChannels=0;}
        if(index==13){c.view=9;c.phase=false;c.denoise=false;c.memadGain=8;c.memadBackground=.75f;c.memadWindow=5;c.memadChannels=2;}
        if(index>=14&&index<19){
            c.view=index==14?12:index==15?11:index==16?11:index==17?13:14;
            c.isolationMethod=index==16?1:0;c.isolationHold=index==17?0:.16f;
            c.isolationThreshold=index==18?5:7;c.isolationSoftness=10;
            c.isolationSupport=index==18?0:2;c.isolationOpacity=1;
            c.memadGain=6;c.memadBackground=0;
            c.phase=index==18;
        }
        if(index>=19&&index<=21){
            c.view=index==21?17:15;c.phase=false;c.denoise=false;
            c.eulerChannels=index==21?2:0;c.eulerLow=index==19?.7f:index==20?.1f:.4f;
            c.eulerHigh=index==19?2.5f:index==20?.7f:5f;
            c.eulerY=index==21?2:0;c.eulerU=index==21?12:14;c.eulerV=index==21?12:14;
            c.eulerNoiseGate=.8f;c.eulerSpatialSmooth=true;
            if(index==21){c.isolationMethod=0;c.isolationThreshold=5;c.isolationSupport=1;
                c.isolationMinArea=4;c.isolationHoleArea=9;c.isolationHold=.12f;}
        }
        if(index==22){
            c.view=15;c.phase=false;c.denoise=false;c.stab=false;
            c.eulerChannels=EulerianColor.LUMA;c.eulerLow=.7f;c.eulerHigh=3;
            c.eulerY=18;c.eulerU=0;c.eulerV=0;c.eulerNoiseGate=.15f;
            c.eulerSpatialSmooth=true;c.detectThreshold=.5f;c.detectGain=12;
        }
        JSONObject j=save(c,(int)p[7],NAMES[index]);j.put("note",NOTES[index]);return j;
    }
    static double number(JSONObject j,String k,double fallback,double lo,double hi)throws Exception{
        double x=j.has(k)?j.getDouble(k):fallback;if(!Double.isFinite(x)||x<lo-1e-6||x>hi+1e-6)throw new IllegalArgumentException("Invalid "+k);return Math.max(lo,Math.min(hi,x));
    }
    static int integer(JSONObject j,String k,int fallback,int lo,int hi)throws Exception{double x=number(j,k,fallback,lo,hi);if(x!=Math.rint(x))throw new IllegalArgumentException("Invalid "+k);return (int)x;}
    static int apply(JSONObject j,Engine.Config dest)throws Exception{
        if(j.getInt("schema")!=1)throw new IllegalArgumentException("Unknown profile schema");
        Engine.Config c=new Engine.Config();
        for(String k:new String[]{"stab","denoise","phase","reliability","smooth","mono","eulerSpatialSmooth","sceneStyle","cameraAeLock","cameraAwbLock","cameraTorch","cameraManual","cameraReduceIsp","probeEnabled"}){Field f=Engine.Config.class.getDeclaredField(k);if(j.has(k))f.setBoolean(c,j.getBoolean(k));}
        c.gain=(float)number(j,"gain",c.gain,0,100);c.low=(float)number(j,"low",c.low,.05,5);c.high=(float)number(j,"high",c.high,.1,25);
        c.noise=(float)number(j,"noise",c.noise,.5,20);c.dn=(float)number(j,"dn",c.dn,0,1);c.block=(float)number(j,"block",c.block,0,1);c.blockThreshold=(float)number(j,"blockThreshold",c.blockThreshold,2,40);c.phaseLimit=(float)number(j,"phaseLimit",c.phaseLimit,.1,3);c.crop=(float)number(j,"crop",c.crop,0,.25);
        c.grid=integer(j,"grid",c.grid,4,32);c.levels=integer(j,"levels",c.levels,1,6);c.view=integer(j,"view",c.view,0,17);
        c.probeX=(float)number(j,"probeX",c.probeX,.02,.98);
        c.probeY=(float)number(j,"probeY",c.probeY,.02,.98);
        c.probeSize=(float)number(j,"probeSize",c.probeSize,.04,.50);
        c.cameraBackend=integer(j,"cameraBackend",c.cameraBackend,0,1);
        c.cameraIso=integer(j,"cameraIso",c.cameraIso,25,12800);
        c.cameraExposureMs=(float)number(j,"cameraExposureMs",c.cameraExposureMs,.1,1000);
        c.cameraId=j.optString("cameraId","");
        if(c.cameraId.length()>128)
            throw new IllegalArgumentException("Camera identifier too long");
        for(int i=0;i<c.cameraId.length();i++)
            if(Character.isISOControl(c.cameraId.charAt(i)))
                throw new IllegalArgumentException("Invalid camera identifier control character");
        c.sceneId=integer(j,"sceneId",c.sceneId,-1,SceneStyleCatalog.SCENES.length-1);
        c.sceneEngine=integer(j,"sceneEngine",c.sceneEngine,0,2);
        c.styleId=integer(j,"styleId",c.styleId,0,SceneStyleCatalog.STYLES.length-1);c.threads=integer(j,"threads",c.threads,1,16);c.backend=integer(j,"backend",c.backend,0,1);c.registrationSize=integer(j,"registrationSize",c.registrationSize,120,640);c.registrationIterations=integer(j,"registrationIterations",c.registrationIterations,5,60);
        c.isolationThreshold=(float)number(j,"isolationThreshold",c.isolationThreshold,1,35);
        c.isolationSoftness=(float)number(j,"isolationSoftness",c.isolationSoftness,.5,40);
        c.isolationLearnSeconds=(float)number(j,"isolationLearnSeconds",c.isolationLearnSeconds,.5,90);
        c.isolationHold=(float)number(j,"isolationHold",c.isolationHold,0,2);
        c.isolationChroma=(float)number(j,"isolationChroma",c.isolationChroma,0,2);
        c.isolationOpacity=(float)number(j,"isolationOpacity",c.isolationOpacity,0,1);
        c.isolationMethod=integer(j,"isolationMethod",c.isolationMethod,0,2);
        c.isolationSupport=integer(j,"isolationSupport",c.isolationSupport,0,8);
        c.isolationMinArea=integer(j,"isolationMinArea",c.isolationMinArea,0,200);
        c.isolationHoleArea=integer(j,"isolationHoleArea",c.isolationHoleArea,0,200);
        c.eulerLow=(float)number(j,"eulerLow",c.eulerLow,.05,5);
        c.eulerHigh=(float)number(j,"eulerHigh",c.eulerHigh,.1,25);
        c.eulerY=(float)number(j,"eulerY",c.eulerY,0,32);
        c.eulerU=(float)number(j,"eulerU",c.eulerU,0,32);
        c.eulerV=(float)number(j,"eulerV",c.eulerV,0,32);
        c.eulerNoiseGate=(float)number(j,"eulerNoiseGate",c.eulerNoiseGate,0,10);
        c.eulerChannels=integer(j,"eulerChannels",c.eulerChannels,0,2);
        c.memadGain=(float)number(j,"memadGain",c.memadGain,0,32);
        c.memadBackground=(float)number(j,"memadBackground",c.memadBackground,0,1);
        c.memadWindow=integer(j,"memadWindow",c.memadWindow,1,12);
        c.memadChannels=integer(j,"memadChannels",c.memadChannels,0,2);
        c.detectThreshold=(float)number(j,"detectThreshold",c.detectThreshold,0,25);
        c.detectGain=(float)number(j,"detectGain",c.detectGain,.5,20);
        c.detectHold=(float)number(j,"detectHold",c.detectHold,0,1.5);
        c.detectEdgeFloor=(float)number(j,"detectEdgeFloor",c.detectEdgeFloor,.5,40);
        c.detectOpacity=(float)number(j,"detectOpacity",c.detectOpacity,0,1);
        c.detectBaseDim=(float)number(j,"detectBaseDim",c.detectBaseDim,0,1);
        int size=integer(j,"liveSize",480,0,720);
        if(c.grid!=4&&c.grid!=8&&c.grid!=16&&c.grid!=32)throw new IllegalArgumentException("Invalid grid");
        if(size!=0&&size!=240&&size!=360&&size!=480&&size!=720)throw new IllegalArgumentException("Invalid resolution");
        if(c.low>=c.high||c.eulerLow>=c.eulerHigh)
            throw new IllegalArgumentException("Phase and Eulerian frequency ranges need low < high");
        if(c.sceneStyle&&c.sceneId>=0&&SceneStyleCatalog.scene(c.sceneId).engine!=c.sceneEngine)
            throw new IllegalArgumentException("Saved Scene engine does not match Scene identifier");
        for(Field field:Engine.Config.class.getDeclaredFields()){if(allowed(field))field.set(dest,field.get(c));}
        dest.generation++;return size;
    }
}

package io.motionlab;
import org.json.JSONObject;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Versioned settings plus application-specific starting points. */
final class Profiles {
    static final String[] NAMES={"General / balanced","Machinery / rotating (slow)","Structural / deflection","Structural / vibration","Fine mechanical vibration","Biological / pulse","Biological / respiration","Airflow / flexible material","Tripod / maximum sensitivity","Handheld / robust"};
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
        {6,.5f,3,4,.25f,.5f,3,360,1,1}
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
        "Moderate gain and stronger noise suppression. Handheld shake, parallax and rolling shutter can still invalidate results."
    };
    static JSONObject save(Engine.Config c,int size,String name)throws Exception{
        JSONObject j=new JSONObject();j.put("schema",1);j.put("name",name);j.put("liveSize",size);
        for(Field field:Engine.Config.class.getDeclaredFields()){
            if(!allowed(field))continue;j.put(field.getName(),field.get(c));
        }return j;
    }
    static boolean allowed(Field f){return !Modifier.isStatic(f.getModifiers())&&!f.getName().equals("generation")&&(f.getType()==boolean.class||f.getType()==int.class||f.getType()==float.class);}
    static JSONObject preset(int index)throws Exception{
        Engine.Config c=new Engine.Config();float[] p=VALUES[index];c.gain=p[0];c.low=p[1];c.high=p[2];c.noise=p[3];c.dn=p[4];c.phaseLimit=p[5];c.levels=(int)p[6];c.stab=p[8]>0;c.smooth=p[9]>0;
        JSONObject j=save(c,(int)p[7],NAMES[index]);j.put("note",NOTES[index]);return j;
    }
    static double number(JSONObject j,String k,double fallback,double lo,double hi)throws Exception{
        double x=j.has(k)?j.getDouble(k):fallback;if(!Double.isFinite(x)||x<lo-1e-6||x>hi+1e-6)throw new IllegalArgumentException("Invalid "+k);return Math.max(lo,Math.min(hi,x));
    }
    static int integer(JSONObject j,String k,int fallback,int lo,int hi)throws Exception{double x=number(j,k,fallback,lo,hi);if(x!=Math.rint(x))throw new IllegalArgumentException("Invalid "+k);return (int)x;}
    static int apply(JSONObject j,Engine.Config dest)throws Exception{
        if(j.getInt("schema")!=1)throw new IllegalArgumentException("Unknown profile schema");
        Engine.Config c=new Engine.Config();
        for(String k:new String[]{"stab","denoise","phase","reliability","smooth","mono"}){Field f=Engine.Config.class.getDeclaredField(k);if(j.has(k))f.setBoolean(c,j.getBoolean(k));}
        c.gain=(float)number(j,"gain",c.gain,0,100);c.low=(float)number(j,"low",c.low,.05,5);c.high=(float)number(j,"high",c.high,.1,25);
        c.noise=(float)number(j,"noise",c.noise,.5,20);c.dn=(float)number(j,"dn",c.dn,0,1);c.block=(float)number(j,"block",c.block,0,1);c.blockThreshold=(float)number(j,"blockThreshold",c.blockThreshold,2,40);c.phaseLimit=(float)number(j,"phaseLimit",c.phaseLimit,.1,3);c.crop=(float)number(j,"crop",c.crop,0,.25);
        c.grid=integer(j,"grid",c.grid,4,32);c.levels=integer(j,"levels",c.levels,1,6);c.view=integer(j,"view",c.view,0,4);c.threads=integer(j,"threads",c.threads,1,16);c.backend=integer(j,"backend",c.backend,0,1);c.registrationSize=integer(j,"registrationSize",c.registrationSize,120,640);c.registrationIterations=integer(j,"registrationIterations",c.registrationIterations,5,60);
        int size=integer(j,"liveSize",480,0,720);
        if(c.grid!=4&&c.grid!=8&&c.grid!=16&&c.grid!=32)throw new IllegalArgumentException("Invalid grid");
        if(size!=0&&size!=240&&size!=360&&size!=480&&size!=720)throw new IllegalArgumentException("Invalid resolution");
        if(c.low>=c.high)throw new IllegalArgumentException("Frequency range must have low < high");
        for(Field field:Engine.Config.class.getDeclaredFields()){if(allowed(field))field.set(dest,field.get(c));}
        dest.generation++;return size;
    }
}

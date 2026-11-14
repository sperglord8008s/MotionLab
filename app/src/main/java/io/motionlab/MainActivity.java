package io.motionlab;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.util.Size;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.*;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.opencv.imgproc.Imgproc;

public class MainActivity extends ComponentActivity {
    final Engine.Config cfg=new Engine.Config(); final Engine engine=new Engine(cfg);
    final ExecutorService worker=Executors.newSingleThreadExecutor(), acquisition=Executors.newSingleThreadExecutor();
    final AtomicBoolean displayPending=new AtomicBoolean(), processingScheduled=new AtomicBoolean();
    final AtomicReference<Packet> latest=new AtomicReference<>();
    static final class Packet {
        final byte[] pixels; final int w,h,rotation,token; final long ns;
        Packet(byte[] p,int w,int h,int r,int token,long ns){pixels=p;this.w=w;this.h=h;rotation=r;this.token=token;this.ns=ns;}
    }
    ProcessCameraProvider provider; ImageView image; TextView diagnostics; LinearLayout controls; ScrollView scroll; Bitmap lastImage;
    volatile int source=0; volatile boolean paused=false; boolean initialized=false, front=false; int resolution=640; volatile int liveSize=360;
    long lastWall=0; double renderFps=0;
    interface FloatSetter {void set(float f);}
    interface BoolSetter {void set(boolean b);}
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        initialized=OpenCVLoader.initLocal();
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff101318);root.setPadding(dp(10),dp(8),dp(10),dp(8));
        root.setOnApplyWindowInsetsListener((v,in)->{v.setPadding(dp(10)+in.getSystemWindowInsetLeft(),dp(8)+in.getSystemWindowInsetTop(),dp(10)+in.getSystemWindowInsetRight(),dp(8)+in.getSystemWindowInsetBottom());return in;});
        TextView title=label("MOTIONLAB / 0.1.1  •  PHASE ENGINE",18);root.addView(title);
        LinearLayout bar=new LinearLayout(this);root.addView(bar);
        button(bar,"Camera",()->{paused=false;startCamera();});button(bar,"Open video",()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("video/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,20);});
        button(bar,"Pause",()->{paused=!paused;if(!paused)cfg.generation++;diagnostics.setText(paused?"Paused":"Resuming…");});button(bar,"Reset",()->{cfg.generation++;});
        image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setBackgroundColor(0xff000000);root.addView(image,new LinearLayout.LayoutParams(-1,0,1));
        image.setOnClickListener(v->{scroll.setVisibility(scroll.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE);});
        diagnostics=label("Camera or local video • tap image to hide settings",12);root.addView(diagnostics);
        scroll=new ScrollView(this);controls=new LinearLayout(this);controls.setOrientation(LinearLayout.VERTICAL);scroll.addView(controls);root.addView(scroll,new LinearLayout.LayoutParams(-1,dp(290)));
        LinearLayout row=new LinearLayout(this);controls.addView(row);
        button(row,"Flip camera",()->{front=!front;paused=false;startCamera();});button(row,"480p / 720p",()->{resolution=resolution==640?1280:640;startCamera();});button(row,"Save PNG",this::saveImage);
        spinner("Display",new String[]{"Amplified","Aligned original","Stabilized + clean","Split original / result","Amplification residual (grey = zero)"},0,i->cfg.view=i);
        spinner("Live processing long edge (px)",new String[]{"240 — speed","360 — balanced","480 — detail","720 — high detail","Native — slow"},1,i->{liveSize=new int[]{240,360,480,720,0}[i];});
        controls.addView(label("Residual is signed difference: neutral grey means no current amplification. Start in Amplified or Split view.",12));
        toggle("Whole-frame rigid stabilization",true,b->{cfg.stab=b;cfg.generation++;},"Global X/Y translation and rotation; fixed crop. No mesh, perspective change, or local displacement field.");
        slider("Crop per edge (%)",0,25,10,1,v->{cfg.crop=v/100;cfg.generation++;},"Reserve border for the rigid transform. Larger margins tolerate greater shake, but reduce the field of view.");
        toggle("Temporal luma denoise",true,b->{cfg.denoise=b;cfg.generation++;},"After stabilization; motion-gated temporal IIR. Disable when testing the smallest signals.");
        slider("Denoise strength (%)",0,100,25,1,v->cfg.dn=v/100,"History blending. Large luminance changes bypass most history; small true changes can also be attenuated.");
        slider("Noise scale (luma units)",.5f,20,3,.5f,v->cfg.noise=v,"Estimated image noise in 8-bit luminance units. Also controls phase reliability.");
        slider("Deblock strength (%)",0,100,0,1,v->cfg.block=v/100,"Runs before alignment, on the original pixel grid. Off by default for raw camera imagery.");
        spinner("Deblock grid (pixels)",new String[]{"4","8","16","32"},1,i->{cfg.grid=4<<i;cfg.generation++;});
        slider("Deblock threshold",2,40,12,1,v->cfg.blockThreshold=v,"Only small block-boundary differences are smoothed; genuine edges may be altered if they coincide with the grid.");
        toggle("Phase magnification",true,b->{cfg.phase=b;cfg.generation++;},"Multiscale approximate Riesz phase, not a neural generator.");
        slider("Additional motion gain",0,100,12,1,v->cfg.gain=v,"Adds amplified band-limited phase to the current phase. Requested factor is not a calibrated displacement multiplier.");
        slider("Low cutoff (Hz)",.05f,5,.4f,.05f,v->cfg.low=v,"Lower edge of the causal temporal band. Must stay below upper cutoff.");
        slider("High cutoff (Hz)",.1f,25,4,.1f,v->cfg.high=v,"Upper edge; automatically limited below half the observed sample rate.");
        slider("Pyramid levels",1,6,3,1,v->{cfg.levels=(int)v;cfg.generation++;},"Laplacian scales; more levels include larger structures.");
        slider("Maximum added phase (rad)",.1f,3,1,.1f,v->cfg.phaseLimit=v,"Limits the phase change at each pixel to reduce wrapping and strong-gain distortion.");
        toggle("Phase reliability weighting",true,b->{cfg.reliability=b;cfg.generation++;},"Attenuates phase updates and output where local signal amplitude is near the noise floor.");
        toggle("Spatial phase smoothing",true,b->cfg.smooth=b,"Confidence-weighted 3×3 neighborhood. Can reduce isolated phase noise or blur motion boundaries.");
        toggle("Monochrome",false,b->cfg.mono=b,"The processing engine modifies luminance, not chromatic motion.");
        setContentView(root);root.requestApplyInsets();if(!initialized){diagnostics.setText("OpenCV initialization failed");return;}
    }
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(0xffe4e9ef);t.setPadding(0,dp(5),0,dp(5));return t;}
    void button(LinearLayout row,String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(11);row.addView(b,new LinearLayout.LayoutParams(0,-2,1));b.setOnClickListener(v->action.run());}
    void info(String text){new android.app.AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK",null).show();}
    void toggle(String name,boolean initial,BoolSetter setter,String help){LinearLayout r=new LinearLayout(this);Switch t=new Switch(this);t.setText(name);t.setTextColor(0xffe4e9ef);t.setChecked(initial);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));Button q=new Button(this);q.setText("?");r.addView(q,new LinearLayout.LayoutParams(dp(48),-2));q.setOnClickListener(v->info(help));t.setOnCheckedChangeListener((v,b)->setter.set(b));controls.addView(r);}
    void slider(String name,float min,float max,float initial,float step,FloatSetter setter,String help){LinearLayout r=new LinearLayout(this);TextView t=label(name+": "+String.format(Locale.US,"%.2f",initial),14);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));Button q=new Button(this);q.setText("?");r.addView(q,new LinearLayout.LayoutParams(dp(48),dp(42)));q.setOnClickListener(v->info(help));controls.addView(r);SeekBar b=new SeekBar(this);b.setMax(Math.round((max-min)/step));b.setProgress(Math.round((initial-min)/step));b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar x,int p,boolean user){float v=min+p*step;t.setText(name+": "+String.format(Locale.US,"%.2f",v));if(user)setter.set(v);}public void onStartTrackingTouch(SeekBar x){}public void onStopTrackingTouch(SeekBar x){}});controls.addView(b);}
    void spinner(String name,String[] options,int initial,java.util.function.IntConsumer selected){controls.addView(label(name,14));Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options);s.setAdapter(a);s.setSelection(initial);s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){selected.accept(pos);}public void onNothingSelected(AdapterView<?> p){}});controls.addView(s);}
    void startCamera(){if(!initialized)return;if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},10);return;}
        int token=++source;latest.set(null);cfg.generation++;diagnostics.setText("Starting camera…");
        com.google.common.util.concurrent.ListenableFuture<ProcessCameraProvider> future=ProcessCameraProvider.getInstance(this);
        future.addListener(()->{try{if(token!=source)return;provider=future.get();provider.unbindAll();ImageAnalysis.Builder builder=new ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).setTargetResolution(new Size(resolution,resolution==640?480:720));
            ImageAnalysis analysis=builder.build();analysis.setAnalyzer(acquisition,frame->{
                try {
                    if(paused||token!=source)return;
                    ImageProxy.PlaneProxy plane=frame.getPlanes()[0];int w=frame.getWidth(),h=frame.getHeight();
                    ByteBuffer bb=plane.getBuffer().duplicate();int start=bb.position();byte[] pixels=new byte[w*h*4];
                    for(int y=0;y<h;y++){bb.position(start+y*plane.getRowStride());bb.get(pixels,y*w*4,w*4);}
                    latest.set(new Packet(pixels,w,h,frame.getImageInfo().getRotationDegrees(),token,frame.getImageInfo().getTimestamp()));
                    scheduleLatest();
                }catch(Exception e){failure(e,token);}finally{frame.close();}
            });
            provider.bindToLifecycle(this,front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA,analysis);
        }catch(Exception e){failure(e,token);}},ContextCompat.getMainExecutor(this));
    }
    // Acquire promptly on a separate thread. One-slot mailbox drops obsolete frames, never queues them.
    void scheduleLatest(){
        if(worker.isShutdown()||!processingScheduled.compareAndSet(false,true))return;
        try{worker.execute(()->{
            try{
                Packet p=latest.getAndSet(null);
                if(p==null||paused||p.token!=source)return;
                Mat raw=new Mat(p.h,p.w,CvType.CV_8UC4),small=new Mat(),rot=new Mat();
                try{
                    raw.put(0,0,p.pixels);Mat use=raw;int cap=liveSize;
                    if(cap>0&&Math.max(p.w,p.h)>cap){
                        double s=(double)cap/Math.max(p.w,p.h);
                        Imgproc.resize(raw,small,new org.opencv.core.Size(Math.max(32,Math.round(p.w*s)),Math.max(32,Math.round(p.h*s))),0,0,Imgproc.INTER_AREA);use=small;
                    }
                    if(p.rotation!=0){Core.rotate(use,rot,p.rotation==90?Core.ROTATE_90_CLOCKWISE:p.rotation==180?Core.ROTATE_180:Core.ROTATE_90_COUNTERCLOCKWISE);use=rot;}
                    show(engine.process(use,p.ns),p.token);
                }catch(Exception e){failure(e,p.token);}finally{raw.release();small.release();rot.release();}
            }finally{processingScheduled.set(false);if(latest.get()!=null)scheduleLatest();}
        });}catch(RejectedExecutionException ignored){processingScheduled.set(false);}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] result){super.onRequestPermissionsResult(request,permissions,result);if(request==10&&result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED)startCamera();}
    @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;if(req==20)openVideo(data.getData());if(req==21&&lastImage!=null){try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData())){lastImage.compress(Bitmap.CompressFormat.PNG,100,out);Toast.makeText(this,"PNG saved",Toast.LENGTH_SHORT).show();}catch(Exception e){failure(e,source);}}}
    void openVideo(Uri uri){if(!initialized)return;int token=++source;latest.set(null);paused=false;cfg.generation++;if(provider!=null)provider.unbindAll();diagnostics.setText("Decoding local file…");worker.execute(()->{MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(this,uri);String count=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT),dur=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);int frames=Integer.parseInt(count);double seconds=Double.parseDouble(dur)/1000;double rate=frames/seconds;if(rate<=0||!Double.isFinite(rate))throw new IllegalArgumentException("Missing video frame timing");
        for(int index=0;index<frames&&token==source;index++){while(paused&&token==source)Thread.sleep(80);if(token!=source)break;long wall=System.nanoTime();Bitmap b=r.getFrameAtIndex(index);if(b==null)throw new IllegalStateException("Decode failed at "+index);int w=b.getWidth(),h=b.getHeight();float s=cfg.block>0?1:Math.min(1,640f/Math.max(w,h));if(s<1){Bitmap scaled=Bitmap.createScaledBitmap(b,Math.max(32,Math.round(w*s)),Math.max(32,Math.round(h*s)),true);if(scaled!=b)b.recycle();b=scaled;}Mat m=new Mat();try{Utils.bitmapToMat(b,m);show(engine.process(m,Math.round((index+1)*1e9/rate)),token);}finally{m.release();b.recycle();}long delay=Math.round(1000/rate)-(System.nanoTime()-wall)/1_000_000;if(delay>0)Thread.sleep(delay);}
        if(token==source)runOnUiThread(()->diagnostics.append(" • end of file (nominal CFR timing)"));
    }catch(Exception e){failure(e,token);}finally{try{r.release();}catch(Exception ignored){}}});}
    void show(Engine.Result r,int token){long now=System.nanoTime();if(lastWall!=0){double f=1e9/(now-lastWall);renderFps=renderFps==0?f:renderFps*.9+f*.1;}lastWall=now;String extra=String.format(Locale.US," • %.1f processing fps",renderFps);if(!displayPending.compareAndSet(false,true)){r.bitmap.recycle();return;}runOnUiThread(()->{try{if(token!=source||isDestroyed()){r.bitmap.recycle();return;}lastImage=r.bitmap;image.setImageBitmap(r.bitmap);diagnostics.setText(r.diagnostic+extra);}finally{displayPending.set(false);}});}
    void failure(Exception e,int token){android.util.Log.e("MotionLab","Processing",e);runOnUiThread(()->{if(token==source)diagnostics.setText(e.getClass().getSimpleName()+": "+e.getMessage());});}
    void saveImage(){if(lastImage==null)return;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("image/png");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_TITLE,"motionlab.png");startActivityForResult(i,21);}
    @Override protected void onDestroy(){++source;latest.set(null);if(provider!=null)provider.unbindAll();acquisition.shutdown();worker.execute(engine::reset);worker.shutdown();super.onDestroy();}
}

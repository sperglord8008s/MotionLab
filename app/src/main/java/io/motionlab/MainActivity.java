package io.motionlab;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CameraCharacteristics;
import androidx.camera.camera2.interop.Camera2CameraControl;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.CaptureRequestOptions;
import android.text.TextUtils;
import android.text.Editable;
import android.text.TextWatcher;
import android.graphics.Typeface;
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
import org.json.JSONObject;
import java.io.*;
import java.util.*;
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
        final byte[] pixels; final int w,h,rotation,token,format; final long ns;
        // 0=CameraX RGBA; 1=Camera2 NV21, already copied from ImageReader.
        Packet(byte[] p,int w,int h,int r,int token,long ns){this(p,w,h,r,token,ns,0);}
        Packet(byte[] p,int w,int h,int r,int token,long ns,int format){
            pixels=p;this.w=w;this.h=h;rotation=r;this.token=token;this.ns=ns;this.format=format;}
    }
    ProcessCameraProvider provider; androidx.camera.core.Camera boundCamera; Camera2Source directCamera;
    final SignalProbe signalProbe=new SignalProbe();
    ProbeOverlay probeOverlay;
    ProbePlot probePlot;
    TextView probeText;
    long probeUiUpdateMs=0;
    boolean aeLockSupported=false,awbLockSupported=false;
    volatile String cameraLockStatus="Camera AE/AWB: auto";
    ImageView image; TextView diagnostics, selectionLabel;
    LinearLayout controls, tabBar, activeGroup; ScrollView scroll; Bitmap lastImage;
    final Button[] tabButtons=new Button[3];
    final ArrayList<LinearLayout> expertSections=new ArrayList<>();
    final ArrayList<TextView> expertHeaders=new ArrayList<>();
    final ArrayList<String> expertSectionNames=new ArrayList<>();
    int activeTab=0, selectedShowcase=-1, lastShowcase=-1;
    int sceneStylePage=0, selectedStyleGroup=0; boolean quickTuneExpanded=false;
    String activeProfileTitle="Custom settings";
    String fullDiagnostics="Camera or local video • tap diagnostics for details";
    volatile int source=0; volatile boolean paused=false; boolean initialized=false, front=false; int resolution=640; volatile int liveSize=360;
    long lastWall=0; double renderFps=0;
    volatile VideoExport recording; volatile boolean fileMode=false; File pendingVideo; volatile String exportStatus=""; boolean buildingControls=false;
    Bitmap pendingPng;
    interface FloatSetter {void set(float f);}
    interface BoolSetter {void set(boolean b);}
    @Override public void onCreate(Bundle state){super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        initialized=OpenCVLoader.initLocal();directCamera=new Camera2Source(this);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(0xff101318);root.setPadding(dp(10),dp(8),dp(10),dp(8));
        root.setOnApplyWindowInsetsListener((v,in)->{v.setPadding(dp(10)+in.getSystemWindowInsetLeft(),dp(8)+in.getSystemWindowInsetTop(),dp(10)+in.getSystemWindowInsetRight(),dp(8)+in.getSystemWindowInsetBottom());return in;});
        LinearLayout masthead=new LinearLayout(this);masthead.setGravity(android.view.Gravity.CENTER_VERTICAL);root.addView(masthead);
        ImageView brandIcon=new ImageView(this);brandIcon.setImageResource(R.drawable.ic_motionlab_foreground);
        brandIcon.setContentDescription("MotionLab spectral hummingbird mark");
        masthead.addView(brandIcon,new LinearLayout.LayoutParams(dp(42),dp(42)));
        LinearLayout brandCopy=new LinearLayout(this);brandCopy.setPadding(dp(8),0,0,0);
        brandCopy.setOrientation(LinearLayout.VERTICAL);masthead.addView(brandCopy,new LinearLayout.LayoutParams(0,-2,1));
        TextView title=label("MotionLab  ·  v0.3.2",19);title.setTypeface(null,Typeface.BOLD);
        title.setTextColor(0xfff3f9fc);brandCopy.addView(title);
        TextView strap=label("Motion  /  Colour  /  Isolation",11);strap.setTextColor(0xff8fe4dc);brandCopy.addView(strap);
        TextView about=label("ⓘ",25);about.setContentDescription("About and licenses");
        about.setPadding(dp(12),0,dp(8),0);masthead.addView(about);about.setOnClickListener(v->showLicense());
        LinearLayout bar=new LinearLayout(this);root.addView(bar);
        button(bar,"Camera",()->{paused=false;startCamera();});button(bar,"Open video",()->pickVideo(false));
        button(bar,"Pause",()->{paused=!paused;if(!paused)cfg.generation++;setDiagnostics(paused?"Paused":"Resuming…");});button(bar,"Reset",()->{cfg.generation++;});
        android.widget.FrameLayout preview=new android.widget.FrameLayout(this);
        root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(0xff000000);
        preview.addView(image,new android.widget.FrameLayout.LayoutParams(-1,-1));
        probeOverlay=new ProbeOverlay(this);
        preview.addView(probeOverlay,new android.widget.FrameLayout.LayoutParams(-1,-1));
        image.setOnTouchListener((v,event)->{
            if(!cfg.probeEnabled)return false;
            if(event.getAction()==android.view.MotionEvent.ACTION_DOWN)return true;
            if(event.getAction()==android.view.MotionEvent.ACTION_UP){
                if(probeOverlay.setFromTouch(event.getX(),event.getY())){
                    cfg.probeX=probeOverlay.x;cfg.probeY=probeOverlay.y;
                    signalProbe.reset();markModified();
                    Toast.makeText(this,"Signal ROI moved · history cleared",Toast.LENGTH_SHORT).show();
                }
                return true;
            }
            return true;
        });
        image.setOnClickListener(v->{
            boolean show=scroll.getVisibility()!=View.VISIBLE;
            scroll.setVisibility(show?View.VISIBLE:View.GONE);
            tabBar.setVisibility(show?View.VISIBLE:View.GONE);
            selectionLabel.setVisibility(show?View.VISIBLE:View.GONE);
        });
        // Stable frame layout: no variable-height text can steal space from live preview.
        diagnostics=label("Camera or local video • tap diagnostics for details",11);
        diagnostics.setTypeface(Typeface.MONOSPACE);
        diagnostics.setMaxLines(2);
        diagnostics.setEllipsize(TextUtils.TruncateAt.END);
        diagnostics.setGravity(android.view.Gravity.CENTER_VERTICAL);
        diagnostics.setContentDescription("Processing diagnostics. Tap to see all details.");
        diagnostics.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
            .setTitle("Live processing diagnostics")
            .setMessage(fullDiagnostics)
            .setPositiveButton("Close",null).show());
        root.addView(diagnostics,new LinearLayout.LayoutParams(-1,dp(52)));
        selectionLabel=label("Custom settings • phase magnified",12);
        selectionLabel.setSingleLine(true);
        selectionLabel.setEllipsize(TextUtils.TruncateAt.END);
        selectionLabel.setGravity(android.view.Gravity.CENTER_VERTICAL);
        selectionLabel.setTextColor(0xff7fe2da);
        selectionLabel.setContentDescription("Selected processing profile. Tap to read full title.");
        selectionLabel.setOnClickListener(v->info(selectionLabel.getText().toString()));
        root.addView(selectionLabel,new LinearLayout.LayoutParams(-1,dp(28)));
        tabBar=new LinearLayout(this);tabBar.setOrientation(LinearLayout.HORIZONTAL);root.addView(tabBar);
        String[] pages={"SHOWCASE","ALL CONTROLS","CAPTURE"};
        for(int i=0;i<pages.length;i++){
            final int page=i;
            Button tab=new Button(this);tab.setText(pages[i]);tab.setAllCaps(false);tab.setTextSize(12);
            tab.setOnClickListener(v->showTab(page));
            tabBar.addView(tab,new LinearLayout.LayoutParams(0,dp(50),1));tabButtons[i]=tab;
        }
        scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(true);
        controls=new LinearLayout(this);controls.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(controls);
        int panelHeight=Math.min(dp(360),Math.round(getResources().getDisplayMetrics().heightPixels*.43f));
        root.addView(scroll,new LinearLayout.LayoutParams(-1,panelHeight));
        showTab(0);
        setContentView(root);root.requestApplyInsets();if(!initialized){setDiagnostics("OpenCV initialization failed");return;}
    }
    int sizeIndex(int n){return n==240?0:n==360?1:n==480?2:n==720?3:4;}

    LinearLayout target(){return activeGroup!=null?activeGroup:controls;}
    android.graphics.drawable.GradientDrawable panelDrawable(int fill,int border,int radius){
        android.graphics.drawable.GradientDrawable b=new android.graphics.drawable.GradientDrawable();
        b.setColor(fill);b.setCornerRadius(dp(radius));b.setStroke(dp(1),border);return b;
    }
    void setDiagnostics(String fullText){
        fullDiagnostics=fullText;
        String[] lines=fullText.split("\n",-1);
        // Two fixed-height rows: live sampling/fit, then backend/processing state.
        // Full multi-line diagnostics remain accessible by tapping the panel.
        String first=lines.length>0?lines[0]:"";
        String second=lines.length>1?lines[lines.length-1]:"";
        diagnostics.setText(first+(second.isEmpty()?"":"\n"+second));
    }
    void updateSelectionLabel(){
        if(selectionLabel==null)return;
        if(cfg.sceneStyle){
            String scene=cfg.sceneId>=0?SceneStyleCatalog.scene(cfg.sceneId).name:"Custom "+SceneStyleCatalog.engineName(cfg.sceneEngine);
            selectionLabel.setText("SCENE  "+scene+"    |    STYLE  "+SceneStyleCatalog.style(cfg.styleId).name);
        }else{
            selectionLabel.setText(activeProfileTitle+"  •  "+ShowcaseCatalog.outputName(cfg.view));
        }
    }
    void markModified(){
        selectedShowcase=-1;
        if(cfg.sceneStyle){cfg.sceneId=-1;activeProfileTitle="Custom scene tuning";}
        else activeProfileTitle="Custom settings";
        updateSelectionLabel();
    }
    void showTab(int page){
        activeTab=Math.max(0,Math.min(2,page));
        probeText=null;probePlot=null;
        controls.removeAllViews();activeGroup=controls;expertSections.clear();expertHeaders.clear();expertSectionNames.clear();
        for(int i=0;i<tabButtons.length;i++){
            Button button=tabButtons[i];if(button==null)continue;
            boolean selected=i==activeTab;
            button.setTextColor(selected?0xff111820:0xffd3dfeb);
            button.setBackground(panelDrawable(selected?0xff8fe4dc:0xff202934,selected?0xff8fe4dc:0xff3b4a5a,10));
        }
        if(activeTab==0)buildShowcase();
        else if(activeTab==1)buildExpertControls();
        else buildCapture();
        updateSelectionLabel();scroll.setVisibility(View.VISIBLE);scroll.scrollTo(0,0);
    }
    void section(String title,String description,boolean expanded){
        LinearLayout block=new LinearLayout(this);block.setOrientation(LinearLayout.VERTICAL);
        block.setBackground(panelDrawable(0xff161e28,0xff2a3b49,13));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(2),dp(6),dp(2),dp(6));
        controls.addView(block,lp);
        TextView heading=label((expanded?"▾  ":"▸  ")+title,16);
        heading.setTextColor(0xffe1eff7);heading.setPadding(dp(12),dp(10),dp(10),0);
        block.addView(heading);
        TextView subtitle=label(description,12);subtitle.setTextColor(0xff91a6b7);
        subtitle.setPadding(dp(12),0,dp(12),dp(6));block.addView(subtitle);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(10),dp(3),dp(10),dp(10));
        body.setVisibility(expanded?View.VISIBLE:View.GONE);block.addView(body);
        heading.setOnClickListener(v->{boolean opened=body.getVisibility()!=View.VISIBLE;
            body.setVisibility(opened?View.VISIBLE:View.GONE);
            heading.setText((opened?"▾  ":"▸  ")+title);
        });
        subtitle.setOnClickListener(v->heading.performClick());
        expertSections.add(body);expertHeaders.add(heading);expertSectionNames.add(title);activeGroup=body;
    }
    void expandAll(boolean visible){
        for(int i=0;i<expertSections.size();i++){
            expertSections.get(i).setVisibility(visible?View.VISIBLE:View.GONE);
            expertHeaders.get(i).setText((visible?"▾  ":"▸  ")+expertSectionNames.get(i));
        }
    }
    void focusExpertSection(int index){
        if(index<0||index>=expertSections.size())return;
        expertSections.get(index).setVisibility(View.VISIBLE);
        expertHeaders.get(index).setText("▾  "+expertSectionNames.get(index));
        View block=(View)expertSections.get(index).getParent();
        scroll.post(()->scroll.smoothScrollTo(0,block.getTop()));
    }
    void buildQuickTune(){
        LinearLayout group=new LinearLayout(this);group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(12),dp(8),dp(12),dp(12));
        group.setBackground(panelDrawable(0xff102b33,0xff315d65,12));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(dp(2),dp(8),dp(2),dp(8));controls.addView(group,lp);
        TextView heading=label("QUICK TUNE  ·  current output",16);
        heading.setTypeface(null,Typeface.BOLD);heading.setTextColor(0xff9cece1);group.addView(heading);
        group.addView(label("These are shortcuts to the same engine values in All Controls. Every other parameter stays available.",12));
        LinearLayout saved=activeGroup;activeGroup=group;
        if(cfg.sceneStyle){
            if(cfg.sceneEngine==SceneStyleCatalog.PHASE){
                slider("Scene phase magnification",0,100,cfg.gain,1,v->cfg.gain=v,"Amplified displacement, subject to actual frame rate and artifact limits.");
                slider("Scene phase lower cutoff (Hz)",.05f,5,cfg.low,.05f,v->cfg.low=v,"Which slow movements enter the phase magnification.");
                slider("Scene phase upper cutoff (Hz)",.1f,25,cfg.high,.1f,v->cfg.high=v,"Fastest accepted movement frequency.");
            }else if(cfg.sceneEngine==SceneStyleCatalog.EULERIAN){
                slider("Scene colour lower cutoff (Hz)",.05f,5,cfg.eulerLow,.05f,v->cfg.eulerLow=v,"Colour temporal bandpass lower cutoff.");
                slider("Scene colour upper cutoff (Hz)",.1f,25,cfg.eulerHigh,.1f,v->cfg.eulerHigh=v,"Colour temporal bandpass upper cutoff.");
                slider("Scene blue colour gain",0,32,cfg.eulerU,.25f,v->cfg.eulerU=v,"Blue difference temporal signal gain.");
                slider("Scene red colour gain",0,32,cfg.eulerV,.25f,v->cfg.eulerV=v,"Red difference temporal signal gain.");
            }else{
                slider("Scene RGB amplification",0,32,cfg.memadGain,.25f,v->cfg.memadGain=v,"MEMAD RGB temporal difference gain.");
                slider("Scene reference frames",1,12,cfg.memadWindow,1,v->cfg.memadWindow=(int)v,"Length of the RGB moving-average reference.");
            }
            if(SceneStyleCatalog.needsForeground(cfg.styleId)){
                slider("Style motion mask threshold",1,35,cfg.isolationThreshold,.5f,v->cfg.isolationThreshold=v,"How much movement must be detected before pixels become visible.");
            }else{
                slider("Style visibility",.5f,20,cfg.detectGain,.5f,v->cfg.detectGain=v,"Controls display contrast without changing the detection engine.");
            }
        }else if(cfg.view>=15&&cfg.view<=17){
            slider("Eulerian colour frequency (low Hz)",.05f,5,cfg.eulerLow,.05f,v->cfg.eulerLow=v,"Bandpass lower cutoff.");
            slider("Eulerian colour frequency (high Hz)",.1f,25,cfg.eulerHigh,.1f,v->cfg.eulerHigh=v,"Bandpass upper cutoff, subject to frame rate.");
            slider("Eulerian U / blue colour gain",0,32,cfg.eulerU,.25f,v->cfg.eulerU=v,"Increase filtered blue-difference sensitivity.");
            slider("Eulerian V / red colour gain",0,32,cfg.eulerV,.25f,v->cfg.eulerV=v,"Increase filtered red-difference sensitivity.");
            if(cfg.view==17)slider("Motion isolation threshold",1,35,cfg.isolationThreshold,.5f,v->cfg.isolationThreshold=v,"Lower exposes weaker changes, but more noise.");
        }else if(cfg.view==11||cfg.view==12||cfg.view==13||cfg.view==14){
            slider("Isolation threshold",1,35,cfg.isolationThreshold,.5f,v->cfg.isolationThreshold=v,"Controls sensitivity of the motion mask; smaller values detect more noise as well as more subtle movement.");
            slider("Motion persistence (seconds)",0,2,cfg.isolationHold,.05f,v->cfg.isolationHold=v,"Peak hold decays over time. Zero shows only current activity.");
            if(cfg.view==12)slider("MEMAD motion amplification",0,32,cfg.memadGain,.25f,v->cfg.memadGain=v,"Boost RGB temporal differences inside the motion mask.");
            if(cfg.view==14)slider("Phase motion gain",0,100,cfg.gain,1,v->cfg.gain=v,"Phase-domain movement amplification, subject to frequency band and aliasing.");
        }else if(cfg.view==9||cfg.view==10){
            slider("RGB / colour amplification",0,32,cfg.memadGain,.25f,v->cfg.memadGain=v,"Independent moving-average RGB differencing gain.");
            slider("Background visibility",0,1,cfg.memadBackground,.01f,v->cfg.memadBackground=v,"Darker background reveals differences; zero uses just amplified differences.");
            slider("Temporal reference frames",1,12,cfg.memadWindow,1,v->cfg.memadWindow=(int)v,"Number of past frames for the reference moving average.");
        }else if(cfg.view==5||cfg.view==6||cfg.view==7||cfg.view==8){
            slider("Contour visibility gain",.5f,20,cfg.detectGain,.5f,v->cfg.detectGain=v,"Controls visualisation contrast, not the actual displacement or velocity.");
            slider("Detection threshold",0,25,cfg.detectThreshold,.5f,v->cfg.detectThreshold=v,"Reject low-level residual and static false highlights.");
            slider("Contour persistence",0,1.5f,cfg.detectHold,.05f,v->cfg.detectHold=v,"Half-life of detected motion glow.");
        }else{
            slider("Phase amplification gain",0,100,cfg.gain,1,v->cfg.gain=v,"Phase magnification factor. Not calibrated displacement.");
            slider("Lower cutoff (Hz)",.05f,5,cfg.low,.05f,v->cfg.low=v,"Frequency lower boundary.");
            slider("Upper cutoff (Hz)",.1f,25,cfg.high,.1f,v->cfg.high=v,"Upper boundary is constrained by the effective frame rate.");
        }
        activeGroup=saved;
        LinearLayout actions=new LinearLayout(this);group.addView(actions);
        button(actions,"All expert settings",()->{
            showTab(1);
            int focus=cfg.sceneStyle?(cfg.sceneEngine==SceneStyleCatalog.EULERIAN?8:
                cfg.sceneEngine==SceneStyleCatalog.MEMAD?4:7):
                cfg.view>=15?8:cfg.view>=11?5:cfg.view==9||cfg.view==10?4:cfg.view>=5?3:7;
            focusExpertSection(focus);
        });
        button(actions,"Save these settings",this::profileMenu);
        if(lastShowcase>=0)button(actions,"Reapply look",()->applyShowcase(lastShowcase,false));
    }
    String searchableText(View v){
        if(v instanceof TextView)return ((TextView)v).getText().toString().toLowerCase(Locale.ROOT);
        StringBuilder text=new StringBuilder();
        if(v instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){
                String child=searchableText(group.getChildAt(i));
                if(!child.isEmpty())text.append(' ').append(child);
            }
        }
        return text.toString();
    }
    void filterExpertSections(String query){
        if(activeTab!=1)return;
        String needle=query.trim().toLowerCase(Locale.ROOT);
        for(int i=0;i<expertSections.size();i++){
            LinearLayout body=expertSections.get(i);
            View sectionBlock=(View)body.getParent();
            boolean match=needle.isEmpty()||
                    (expertSectionNames.get(i)+" "+searchableText(body)).toLowerCase(Locale.ROOT).contains(needle);
            sectionBlock.setVisibility(match?View.VISIBLE:View.GONE);
            if(!needle.isEmpty()&&match){
                body.setVisibility(View.VISIBLE);
                expertHeaders.get(i).setText("▾  "+expertSectionNames.get(i));
            }
        }
    }
    void buildShowcase(){
        activeGroup=controls;
        TextView heading=label("Scene  +  Style",21);
        heading.setTextColor(0xfff6f9ff);heading.setTypeface(null,Typeface.BOLD);
        controls.addView(heading);
        controls.addView(label("SCENE targets what changes. STYLE changes how those measurements appear. Choose either independently; neither limits expert control.",13));
        TextView current=label(cfg.sceneStyle?
            "Scene: "+(cfg.sceneId>=0?SceneStyleCatalog.scene(cfg.sceneId).name:"Custom "+SceneStyleCatalog.engineName(cfg.sceneEngine))+
            "    |    Style: "+SceneStyleCatalog.style(cfg.styleId).name:
            "Legacy processing mode • Select Scene to begin the independent workflow",12);
        current.setTextColor(0xff9eeae0);controls.addView(current);
        LinearLayout tabs=new LinearLayout(this);controls.addView(tabs);
        button(tabs,sceneStylePage==0?"1  SCENE  ✓":"1  SCENE",()->{sceneStylePage=0;showTab(0);});
        button(tabs,sceneStylePage==1?"2  STYLE  ✓":"2  STYLE",()->{sceneStylePage=1;showTab(0);});
        LinearLayout actions=new LinearLayout(this);controls.addView(actions);
        button(actions,"Suggested pairings",this::chooseRecipe);
        button(actions,"Saved profiles",this::profileMenu);
        LinearLayout additional=new LinearLayout(this);controls.addView(additional);
        button(additional,"22 technical presets",this::choosePreset);
        button(additional,"8 classic looks",this::chooseClassicLook);
        button(additional,"Signal Inspector",()->showTab(2));
        LinearLayout tuneBar=new LinearLayout(this);controls.addView(tuneBar);
        button(tuneBar,quickTuneExpanded?"Hide Quick Tune ▲":"Quick Tune ▼",()->{
            quickTuneExpanded=!quickTuneExpanded;showTab(0);
        });
        if(quickTuneExpanded)buildQuickTune();

        if(sceneStylePage==0){
            controls.addView(label("SCENES — signal processing targets (12)",17));
            String prior="";
            for(int i=0;i<SceneStyleCatalog.SCENES.length;i++){
                final int index=i;SceneStyleCatalog.Scene scene=SceneStyleCatalog.scene(i);
                if(!prior.equals(scene.category)){
                    prior=scene.category;
                    TextView section=label(scene.category.toUpperCase(Locale.ROOT),13);
                    section.setTextColor(0xff80dacd);controls.addView(section);
                }
                LinearLayout card=showcaseCard(scene.name,scene.description,scene.note,cfg.sceneStyle&&cfg.sceneId==i);
                TextView meta=label(SceneStyleCatalog.engineName(scene.engine),12);
                meta.setTextColor(0xff86bacf);card.addView(meta);
                LinearLayout row=new LinearLayout(this);card.addView(row);
                button(row,cfg.sceneStyle&&cfg.sceneId==i?"Selected ✓":"Select scene",()->applyScene(index,false));
                button(row,"Scene → styles",()->applyScene(index,true));
            }
        }else{
            controls.addView(label("STYLES — presentation only (18)",17));
            LinearLayout categories=new LinearLayout(this);controls.addView(categories);
            for(int i=0;i<3;i++){
                final int index=i;
                button(categories,(selectedStyleGroup==i?"✓ ":"")+SceneStyleCatalog.groupName(i),
                    ()->{selectedStyleGroup=index;showTab(0);});
            }
            TextView note=label(selectedStyleGroup==SceneStyleCatalog.MOTION?
                "Motion: detection, moving objects, heat, edge enhancement and background subtraction.":
                selectedStyleGroup==SceneStyleCatalog.COLOUR?
                "Colour: enhanced RGB, signed chrominance differences, false-colour heat and fringes.":
                "Combined: motion and colour together, including spectral blackout and before/after comparison.",12);
            controls.addView(note);
            for(int i=0;i<SceneStyleCatalog.STYLES.length;i++){
                final int index=i;SceneStyleCatalog.Style style=SceneStyleCatalog.style(i);
                if(style.group!=selectedStyleGroup)continue;
                LinearLayout card=showcaseCard(style.name,style.description,style.note,
                    cfg.sceneStyle&&cfg.styleId==i);
                LinearLayout row=new LinearLayout(this);card.addView(row);
                button(row,cfg.sceneStyle&&cfg.styleId==i?"Selected ✓":"Apply style",()->applyStyle(index));
                button(row,"Adjust appearance",()->{
                    applyStyle(index);showTab(1);
                    focusExpertSection(SceneStyleCatalog.needsForeground(index)?5:
                        index==8||index==1||index==2||index==11||index==12||index==14?3:2);
                });
            }
        }
        controls.addView(label("The raw algorithm modes, full technical presets and all manual parameters remain in All Controls. Export a named JSON profile to reproduce any Scene + Style combination.",12));
    }
    LinearLayout showcaseCard(String title,String detail,String caution,boolean selected){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12),dp(8),dp(12),dp(8));
        card.setBackground(panelDrawable(selected?0xff17363b:0xff17222e,
            selected?0xff8ee7dc:0xff304555,12));
        LinearLayout.LayoutParams margin=new LinearLayout.LayoutParams(-1,-2);
        margin.setMargins(dp(2),dp(5),dp(2),dp(5));controls.addView(card,margin);
        TextView name=label(title+(selected?"   ✓":""),16);
        name.setTypeface(null,Typeface.BOLD);name.setTextColor(0xfff0f7fa);card.addView(name);
        TextView text=label(detail,13);text.setTextColor(0xffcfdae7);card.addView(text);
        TextView warning=label(caution,11);warning.setTextColor(0xffa1b5c5);card.addView(warning);
        return card;
    }
    static final String[] SIGNAL_KEYS={
        "stab","denoise","phase","reliability","smooth","mono",
        "gain","low","high","noise","dn","phaseLimit","crop",
        "levels","registrationSize","registrationIterations",
        "eulerLow","eulerHigh","eulerY","eulerU","eulerV",
        "eulerNoiseGate","eulerChannels","eulerSpatialSmooth",
        "memadGain","memadWindow","memadChannels",
        "isolationThreshold","isolationChroma","isolationSupport"
    };
    void applyScene(int id,boolean openStyles){
        try{
            if(recording!=null){info("Stop recording or export before changing the Scene.");return;}
            SceneStyleCatalog.Scene scene=SceneStyleCatalog.scene(id);
            JSONObject source=Profiles.preset(scene.profile);
            JSONObject merged=Profiles.save(cfg,liveSize,scene.name);
            // Transfer signal-target settings only. Never overwrite the Style.
            for(String key:SIGNAL_KEYS)if(source.has(key))merged.put(key,source.get(key));
            merged.put("sceneStyle",true);merged.put("sceneId",id);
            merged.put("sceneEngine",scene.engine);
            merged.put("phase",scene.engine==SceneStyleCatalog.PHASE);
            if(scene.engine==SceneStyleCatalog.EULERIAN){
                merged.put("isolationChroma",id==12?0:1.35);
                merged.put("isolationThreshold",id==12?1.5:2.5);
                merged.put("isolationSupport",0);
            }
            if(id==12){
                // Luminance contrast on low-texture mono / IR imagery:
                // neither edge gating nor the motion-only foreground matte is used.
                merged.put("detectThreshold",.5);
                merged.put("detectGain",12);
            }
            // Source resolution is a performance setting, not a Style setting.
            merged.put("liveSize",source.getInt("liveSize"));
            liveSize=Profiles.apply(merged,cfg);
            selectedShowcase=-1;activeProfileTitle=scene.name;
            if(openStyles)sceneStylePage=1;
            showTab(0);
            Toast.makeText(this,"Scene: "+scene.name,Toast.LENGTH_SHORT).show();
        }catch(Exception e){failure(e,source);}
    }
    void applyStyle(int id){
        try{
            if(recording!=null){info("Stop recording or export before changing the Style.");return;}
            SceneStyleCatalog.style(id);
            if(!cfg.sceneStyle)applyScene(0,false);
            cfg.styleId=id;selectedShowcase=-1;
            // Motion Trails applies its minimum hold only in the render pipeline,
            // without silently rewriting a shared Scene or saved setting.
            activeProfileTitle="Scene + Style";
            showTab(0);
            Toast.makeText(this,"Style: "+SceneStyleCatalog.style(id).name,Toast.LENGTH_SHORT).show();
        }catch(Exception e){failure(e,source);}
    }
    void chooseRecipe(){
        String[] names=new String[SceneStyleCatalog.RECIPES.length];
        for(int i=0;i<names.length;i++)names[i]=SceneStyleCatalog.recipe(i).name;
        new android.app.AlertDialog.Builder(this).setTitle("Recommended Scene + Style pairings")
            .setItems(names,(d,index)->{
                SceneStyleCatalog.Recipe recipe=SceneStyleCatalog.recipe(index);
                applyScene(recipe.scene,false);
                if(cfg.sceneStyle){cfg.styleId=recipe.style;sceneStylePage=1;showTab(0);
                    info(recipe.name+"\n\n"+recipe.description+"\n\nAll settings can still be adjusted manually.");}
            }).setNegativeButton("Close",null).show();
    }
    void chooseClassicLook(){
        String[] names=new String[ShowcaseCatalog.ITEMS.length];
        for(int i=0;i<names.length;i++)names[i]=ShowcaseCatalog.get(i).title;
        new android.app.AlertDialog.Builder(this).setTitle("Classic complete looks")
            .setItems(names,(d,index)->applyShowcase(index,false))
            .setNegativeButton("Close",null).show();
    }
    void applyShowcase(int index,boolean fineTune){
        try{
            if(recording!=null){info("Finish the current recording/export before changing processing profiles.");return;}
            ShowcaseCatalog.Item item=ShowcaseCatalog.get(index);
            JSONObject p=Profiles.preset(item.basePreset);
            p.put("name",item.title);p.put("view",item.view);
            if(item.detectionHold>=0)p.put("detectHold",item.detectionHold);
            if(item.detectionGain>=0)p.put("detectGain",item.detectionGain);
            if(item.backgroundDim>=0)p.put("detectBaseDim",item.backgroundDim);
            if(item.isolationThreshold>=0)p.put("isolationThreshold",item.isolationThreshold);
            liveSize=Profiles.apply(p,cfg);
            selectedShowcase=index;lastShowcase=index;activeProfileTitle=item.title;
            showTab(fineTune?1:activeTab);
            if(fineTune){
                int focus=item.view>=15?8:item.view==5||item.view==7?3:
                          item.view==9?4:
                          item.view==12?5:7;
                focusExpertSection(focus);
            }
            Toast.makeText(this,item.title+" applied",Toast.LENGTH_SHORT).show();
        }catch(Exception e){failure(e,source);}
    }
    void syncProbeOverlay(){
        if(probeOverlay==null)return;
        int w=lastImage==null?0:lastImage.getWidth();
        int h=lastImage==null?0:lastImage.getHeight();
        probeOverlay.configure(cfg.probeEnabled,cfg.probeX,cfg.probeY,cfg.probeSize,w,h);
    }
    void configureProbe(boolean on){
        cfg.probeEnabled=on;
        signalProbe.reset();syncProbeOverlay();
        if(probeText!=null)probeText.setText(on?
            "Collecting raw camera samples · tap the preview to move the ROI.":
            "Signal Inspector disabled. Enable to sample raw incoming camera frames.");
    }
    void copyProbeCsv(){
        String csv=signalProbe.csv();
        android.content.ClipboardManager clipboard=
            (android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        if(clipboard==null){info("Clipboard service unavailable");return;}
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
            "MotionLab unamplified signal probe",csv));
        Toast.makeText(this,"Signal trace copied as CSV",Toast.LENGTH_SHORT).show();
    }
    void buildSignalInspector(){
        section("Signal Inspector · unamplified data",
            "Time trace, reference correction, periodic peak and CSV · works with any camera",true);
        toggle("Enable independent signal probe",cfg.probeEnabled,this::configureProbe,
            "Measures the original incoming camera values, before enhancement. On direct Camera2 the native 8-bit Y plane is sampled; CameraX uses 8-bit RGB luminance. It is not Bayer RAW, pulse oximetry or a validated heart-rate monitor. Tap the live preview to reposition the ROI.");
        slider("Probe ROI size (fraction of short edge)",.04f,.50f,cfg.probeSize,.01f,
            v->{cfg.probeSize=v;signalProbe.reset();syncProbeOverlay();},
            "Width of square ROI as a fraction of the shorter display dimension. Larger regions average out noise but may mix unrelated surfaces.");
        slider("Probe ROI X position",.02f,.98f,cfg.probeX,.01f,
            v->{cfg.probeX=v;signalProbe.reset();syncProbeOverlay();},
            "Position along the displayed frame from left (0) to right (1). Tapping the preview is easier; this slider also works with accessibility tools.");
        slider("Probe ROI Y position",.02f,.98f,cfg.probeY,.01f,
            v->{cfg.probeY=v;signalProbe.reset();syncProbeOverlay();},
            "Position from displayed top (0) to bottom (1). Sampled source coordinates account for camera quarter-turn rotation.");
        LinearLayout actions=new LinearLayout(this);target().addView(actions);
        button(actions,"Reset trace",()->{signalProbe.reset();probeUiUpdateMs=0;
            if(probePlot!=null)probePlot.setReport(signalProbe.report());});
        button(actions,"Copy CSV trace",this::copyProbeCsv);
        probeText=label(cfg.probeEnabled?"Collecting signal · preview taps select ROI":
            "Enable to inspect independent raw signal",12);
        probeText.setTextColor(0xffa9eddd);
        probeText.setMinLines(3);probeText.setMaxLines(4);
        probeText.setEllipsize(TextUtils.TruncateAt.END);
        target().addView(probeText,new LinearLayout.LayoutParams(-1,dp(90)));
        probePlot=new ProbePlot(this);
        target().addView(probePlot,new LinearLayout.LayoutParams(-1,dp(140)));
        target().addView(label(
            "The graph shows detrended log(ROI/reference) intensity, not the amplified video. A spectral peak can come from lighting flicker, motion, sensor noise or aliasing. The strongest component is NOT necessarily a biological pulse. Only live-camera source frames are analysed in this release.",12));
        syncProbeOverlay();
        if(cfg.probeEnabled){SignalProbe.Report r=signalProbe.report();
            probeText.setText(r.text());probePlot.setReport(r);}
    }
    void buildCapture(){
        activeGroup=controls;
        TextView title=label("Capture & export",21);title.setTextColor(0xfff5f8ff);controls.addView(title);
        controls.addView(label("All capture, file and profile actions remain available in the full controls tab too.",13));
        section("Live camera","Choose the source and manage live capture",true);
        LinearLayout source=new LinearLayout(this);target().addView(source);
        button(source,"Camera",()->{paused=false;startCamera();});
        button(source,"Open video",()->pickVideo(false));
        LinearLayout camera=new LinearLayout(this);target().addView(camera);
        button(camera,"Flip camera",this::flipCamera);
        button(camera,"480p / 720p",()->{resolution=resolution==640?1280:640;startCamera();});
        buildSignalInspector();
        section("Camera source, sensor & illumination",
            "CameraX RGBA fallback or direct Camera2 YUV; exact IDs, RAW capability report and controls",true);
        spinner("Camera processing source",new String[]{
            "CameraX compatibility — processed RGBA",
            "Direct Camera2 — native YUV_420_888 input"
        },cfg.cameraBackend,i->{cfg.cameraBackend=i;cfg.cameraId="";startCamera();});
        LinearLayout cameraIds=new LinearLayout(this);target().addView(cameraIds);
        button(cameraIds,"Select camera ID",this::chooseCameraId);
        button(cameraIds,"Bayer / RAW report",this::showCameraCapabilities);
        button(cameraIds,"Explore mono / NIR",this::chooseAuxiliaryCamera);
        target().addView(label("Camera2 YUV still passes through the ISP and generally includes demosaicing, binning, noise reduction and 8-bit chroma subsampling. RAW availability is reported; no RAW streaming or binning override is implied.",12));
        toggle("Standard camera torch",cfg.cameraTorch,this::setTorch,
            "Requests the standard Camera2 FLASH_MODE_TORCH or CameraX torch. On a night-vision camera this may NOT operate the manufacturer's separate infrared LEDs. Never assume white flash equals IR illumination.");
        target().addView(label("Illumination: standard Camera2 torch controls an available flash, usually visible white light. Dedicated infrared emitters may use vendor-only services and are not assumed to be controllable here. MotionLab enumerates cameras using their real device-reported IDs and labels any reported NIR/MONO CFA.",12));
        toggle("Manual sensor exposure / ISO (Camera2)",cfg.cameraManual,b->{cfg.cameraManual=b;updateDirectControls();},
            "When MANUAL_SENSOR is advertised, turn off AE and request fixed exposure time and ISO. Avoid sensor saturation and exposure longer than frame interval.");
        slider("Manual camera ISO",25,12800,cfg.cameraIso,25,v->{cfg.cameraIso=(int)v;updateDirectControls();},
            "Target ISO. Direct Camera2 clamps to the selected camera's reported sensitivity range.");
        slider("Manual exposure (milliseconds)",.1f,1000,cfg.cameraExposureMs,.1f,v->{cfg.cameraExposureMs=v;updateDirectControls();},
            "Exposure time, clamped to the camera range. Long exposures lower available frame rate and blur small changes.");
        toggle("Request ISP noise reduction / edge OFF",cfg.cameraReduceIsp,b->{cfg.cameraReduceIsp=b;updateDirectControls();},
            "Requests Camera2 NOISE_REDUCTION_MODE_OFF and EDGE_MODE_OFF only if advertised; the vendor may still apply other ISP processing. This is NOT RAW.");
        target().addView(label("Camera colour/exposure stability — optional hardware locks",14));
        toggle("Live AE (exposure) lock",cfg.cameraAeLock,b->setCameraLock(true,b),
            "Freeze camera auto-exposure at its current metered level. Wait for proper exposure before locking; works only on cameras reporting support. Disable to resume AE.");
        toggle("Live AWB (white balance) lock",cfg.cameraAwbLock,b->setCameraLock(false,b),
            "Freeze the current auto white-balance transform for colour amplification. Device support varies. Does not affect imported files.");
        button(camera,"Camera lock details",()->info(
            "AE lock: "+(aeLockSupported?"supported":"not reported")+
            "\nAWB lock: "+(awbLockSupported?"supported":"not reported")+
            "\n"+cameraLockStatus+
            "\nNote: CameraX drivers can ignore or override Camera2 interop options."));
        LinearLayout recordingRow=new LinearLayout(this);target().addView(recordingRow);
        button(recordingRow,"Record / Stop",this::toggleRecording);
        button(recordingRow,"Reset processing",()->{cfg.generation++;});
        section("Image & video output","Save the current processed view",true);
        LinearLayout exports=new LinearLayout(this);target().addView(exports);
        button(exports,"Save PNG",this::saveImage);
        button(exports,"Process & export video",()->pickVideo(true));
        LinearLayout saved=new LinearLayout(this);target().addView(saved);
        button(saved,"Save last MP4",this::savePendingVideo);
        target().addView(label("The selected visual mode is what is recorded or exported. Offline imported video is processed through the same engine.",12));
        section("Profiles & project","Save, load and share exact parameters",true);
        LinearLayout profileActions=new LinearLayout(this);target().addView(profileActions);
        button(profileActions,"Saved profiles / JSON",this::profileMenu);
        button(profileActions,"All original presets",this::choosePreset);
        TextView legal=label("AGPL-3.0-only · About & licences",12);legal.setTextColor(0xff8fe4dc);target().addView(legal);
        legal.setOnClickListener(v->showLicense());
    }
    void buildExpertControls(){
        activeGroup=controls;
        EditText search=new EditText(this);search.setSingleLine(true);
        search.setTextColor(0xfff2f8fd);search.setHintTextColor(0xff8697a7);
        search.setHint("Search all 41 settings (e.g. denoise, CPU, MEMAD...)");
        search.setPadding(dp(12),dp(8),dp(12),dp(8));
        search.setBackground(panelDrawable(0xff142330,0xff33505f,11));
        controls.addView(search,new LinearLayout.LayoutParams(-1,dp(50)));
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){filterExpertSections(s.toString());}
            public void afterTextChanged(Editable s){}
        });
        LinearLayout shortcuts=new LinearLayout(this);target().addView(shortcuts);
        button(shortcuts,"Expand all",()->expandAll(true));button(shortcuts,"Collapse all",()->expandAll(false));
        target().addView(label("Every original adjustment remains here. Open any section; preset selection only changes values, never hides controls.",12));
        TextView legal=label("Free & open source • AGPL-3.0-only • About / license",12);legal.setOnClickListener(v->showLicense());target().addView(legal);
        section("01  Camera, presets & files","All original capture and profile tools",true);
        LinearLayout row=new LinearLayout(this);target().addView(row);
        button(row,"Flip camera",this::flipCamera);button(row,"480p / 720p",()->{resolution=resolution==640?1280:640;startCamera();});button(row,"Save PNG",this::saveImage);
        LinearLayout p=new LinearLayout(this);target().addView(p);button(p,"Presets",this::choosePreset);button(p,"Profiles",this::profileMenu);button(p,"Record / Stop",this::toggleRecording);
        LinearLayout ex=new LinearLayout(this);target().addView(ex);button(ex,"Process & export video",()->pickVideo(true));button(ex,"Save last MP4",this::savePendingVideo);
        section("01B  Camera2 hardware","Camera selection, YUV input, RAW capability discovery and illumination",false);
        spinner("Camera processing source",new String[]{"CameraX RGBA compatibility","Direct Camera2 YUV"},
            cfg.cameraBackend,i->{cfg.cameraBackend=i;cfg.cameraId="";startCamera();});
        LinearLayout cameraOptions=new LinearLayout(this);target().addView(cameraOptions);
        button(cameraOptions,"Select camera ID",this::chooseCameraId);
        button(cameraOptions,"Sensor capability report",this::showCameraCapabilities);
        button(cameraOptions,"Explore mono / NIR",this::chooseAuxiliaryCamera);
        toggle("Standard camera torch",cfg.cameraTorch,this::setTorch,
            "Public standard torch control. Separate infrared LEDs may use proprietary vendor controls.");
        toggle("Manual sensor exposure / ISO (Camera2)",cfg.cameraManual,b->{cfg.cameraManual=b;updateDirectControls();},
            "Manual_SENSOR camera support is required; unavailable controls are not simulated.");
        slider("Manual camera ISO",25,12800,cfg.cameraIso,25,v->{cfg.cameraIso=(int)v;updateDirectControls();},
            "Clamped to the camera's reported physical ISO range.");
        slider("Manual exposure (milliseconds)",.1f,1000,cfg.cameraExposureMs,.1f,v->{cfg.cameraExposureMs=v;updateDirectControls();},
            "Sensor exposure. Excessive exposure time blurs and limits sample rate.");
        toggle("Request ISP noise reduction / edge OFF",cfg.cameraReduceIsp,b->{cfg.cameraReduceIsp=b;updateDirectControls();},
            "Disables optional Camera2 ISP filters only if the camera advertises OFF modes.");
        toggle("Live AE (exposure) lock",cfg.cameraAeLock,b->setCameraLock(true,b),
            "Hardware Camera2 AE lock for colour repeatability. Current exposure freezes only when supported and live camera bound.");
        toggle("Live AWB (white balance) lock",cfg.cameraAwbLock,b->setCameraLock(false,b),
            "Hardware Camera2 AWB lock. Critical for chrominance experiments, but changes from lighting may still remain.");
        section("02  Performance","GPU, threading and rigid-fit iterations",false);
        spinner("Compute backend",new String[]{"Auto — GPU compute with CPU fallback","CPU only"},cfg.backend,i->cfg.backend=i);
        slider("CPU threads",1,16,cfg.threads,1,v->cfg.threads=(int)v,"OpenCV thread limit and parallel phase row workers. Use eight on an eight-core phone; more can reduce throughput.");
        slider("Registration long edge (px)",120,640,cfg.registrationSize,10,v->{cfg.registrationSize=(int)v;cfg.generation++;},"Whole-frame rigid fit resolution. Higher improves spatial precision, but costs more compute.");
        slider("ECC iteration limit",5,60,cfg.registrationIterations,1,v->cfg.registrationIterations=(int)v,"Maximum whole-frame fit iterations per frame.");
        section("03  Display & resolution","Every existing visual mode remains selectable",true);
        spinner("Display",new String[]{"Amplified","Aligned original","Stabilized + clean","Split original / result","Amplification residual (grey = zero)","Motion Chroma — red/cyan detection","Motion Glow — dark background","Motion Heatmap — activity","Edge Vision — stylised, NOT motion detection","MEMAD RGB — background + amplified differences","MEMAD signed difference — neutral grey = zero",
"Motion-only / original — black background",
"Motion-only / MEMAD enhanced — black background",
"Motion segmentation / white mask",
"Motion-only / phase amplified — black background",
"Eulerian colour — frequency-selective YUV",
"Eulerian signed colour residual (grey = zero)",
"Eulerian colour isolated on black"},cfg.view,i->{cfg.view=i;cfg.sceneStyle=false;cfg.generation++;});
        spinner("Live processing long edge (px)",new String[]{"240 — speed","360 — balanced","480 — detail","720 — high detail","Native — slow"},sizeIndex(liveSize),i->{liveSize=new int[]{240,360,480,720,0}[i];});
        section("04  Motion visualisation","Chroma fringes, heatmaps, glow and edge detection",false);
        target().addView(label("Motion Chroma uses the amplified-minus-stabilized luminance residual. Warm/cool colours mean brighter/darker fringe, NOT a physical motion direction. Edge Vision is a stylistic edge filter that also lights up static details.",12));
        slider("Detection threshold (luma)",0,25,cfg.detectThreshold,.5f,v->cfg.detectThreshold=v,"Minimum signed amplified luminance residual, after edge-strength gating. Higher rejects camera/codec noise at the expense of small movements.");
        slider("Detection visibility gain",.5f,20,cfg.detectGain,.5f,v->cfg.detectGain=v,"Visualization brightness only, independent of the actual motion magnification gain. Does not improve measurement accuracy.");
        slider("Detection hold / decay (seconds)",0,1.5f,cfg.detectHold,.05f,v->cfg.detectHold=v,"Half-life of luminous motion fringes. Zero shows instantaneous motion; longer hold creates trails and may conceal precise timing.");
        slider("Edge selectivity (luma gradient)",.5f,40,cfg.detectEdgeFloor,.5f,v->cfg.detectEdgeFloor=v,"Lower shows weakly textured areas, but increases false positives. Higher limits coloured detection to high-contrast edges.");
        slider("Overlay strength (%)",0,100,cfg.detectOpacity*100,1,v->cfg.detectOpacity=v/100,"How strongly the colour-coded signal is mixed into the source image.");
        slider("Background darkening (%)",0,100,cfg.detectBaseDim*100,1,v->cfg.detectBaseDim=v/100,"Darkens the source view for bright contours, similar to the reference example. Motion Glow always uses black.");
        target().addView(label("Detection views are visual interpretations, not calibrated displacement measurements. Compare against Aligned original and inspect frequency and fit diagnostics.",12));
        section("05  Temporal RGB / MEMAD","Independent channel amplification and difference history",false);
        target().addView(label("MEMAD: moving-average differencing. Based on Voss (2022): attenuated RGB image + amplified difference from preceding frames. Separate from phase magnification; physical displacement is NOT directly estimated.",12));
        slider("MEMAD motion amplification",0,32,cfg.memadGain,.25f,v->cfg.memadGain=v,"Independent MEMAD gain α. Higher values highlight low-level temporal colour/luma changes, but amplify noise and clipping. Reference clip showed 4.27.");
        slider("MEMAD background attenuation",0,1,cfg.memadBackground,.01f,v->cfg.memadBackground=v,"Independent MEMAD background multiplier β. 0 = black, 1 = unchanged base. Reference clip showed 0.54.");
        slider("MEMAD history frames",1,12,cfg.memadWindow,1,v->cfg.memadWindow=(int)v,"Number of preceding frames in the moving average. This sets the temporal response along with actual sampling rate. Changing it clears the MEMAD history.");
        spinner("MEMAD channels",new String[]{"RGB — source paper","Luminance only (Y)","Chrominance only (colour residual)"},cfg.memadChannels,i->cfg.memadChannels=i);
        target().addView(label("MEMAD does not use phase frequency bands: the history window is its temporal filter. RGB is the published method; Y-only and chroma-only are diagnostic extensions. Temporal denoise, if enabled, precedes MEMAD.",12));
        section("06  Motion isolation","Foreground masks, background learning, trails and threshold",false);
        target().addView(label("MOTION ISOLATION — Blacken the stationary scene. Temporal mask shows only changing pixels; adaptive background mode retains objects differing from the learned background. 'Intersection' requires BOTH. Use Mask view to see false positives.",12));
        spinner("Motion-mask detection method",new String[]{"Temporal only — moving pixels","Adaptive background — foreground","Both / intersection — conservative"},cfg.isolationMethod,i->cfg.isolationMethod=i);
        slider("Motion-mask sensitivity threshold",1,35,cfg.isolationThreshold,.5f,v->cfg.isolationThreshold=v,"Post-stabilization luminance/chrominance change required before a pixel can appear. Lower detects weaker motion but also camera noise and misregistration.");
        slider("Mask softness / feather",.5f,40,cfg.isolationSoftness,.5f,v->cfg.isolationSoftness=v,"Alpha ramp above the threshold. Lower makes a hard motion-only cutout; higher blends faint movement in gradually.");
        slider("Background learning time (seconds)",.5f,90,cfg.isolationLearnSeconds,.5f,v->cfg.isolationLearnSeconds=v,"How quickly the adaptive background learns stationary pixels. For a subject that stops, use Temporal detection to make it disappear; adaptive foreground can remain visible.");
        slider("Motion trail half-life (seconds)",0,2,cfg.isolationHold,.05f,v->cfg.isolationHold=v,"How long an already detected pixel remains visible. Set zero for strict instantaneous changes; greater values leave short bright motion trails.");
        slider("Minimum local support (pixels)",0,8,cfg.isolationSupport,1,v->cfg.isolationSupport=(int)v,"Suppress isolated detections by requiring neighbouring active pixels in a 3×3 area. Zero disables cleanup, useful for extremely fine vibration.");
        slider("Remove motion specks below (pixels)",0,200,cfg.isolationMinArea,1,v->cfg.isolationMinArea=(int)v,"After detection, erase connected motion islands smaller than this many pixels. Zero disables; high settings can hide genuine micro-motion.");
        slider("Fill enclosed mask holes up to (pixels)",0,200,cfg.isolationHoleArea,1,v->cfg.isolationHoleArea=(int)v,"Optionally fill small holes inside detected movement. Works on the mask, not the original video, and preserves black background outside.");
        slider("Colour-motion sensitivity",0,2,cfg.isolationChroma,.05f,v->cfg.isolationChroma=v,"Relative weight of RGB chromatic changes versus luminance. Higher can reveal small colour changes but may increase low-light false positives.");
        slider("Motion mask opacity (%)",0,100,cfg.isolationOpacity*100,1,v->cfg.isolationOpacity=v/100,"Opacity of the motion region, all other pixels remain exactly black. Use 100% for full isolation.");
        target().addView(label("Processing: optional deblock → whole-frame rigid registration → temporal denoise → motion segmentation → isolated source / MEMAD / phase output. Neither black background nor a white mask proves physical motion; camera exposure shifts, moving shadows and parallax can also trigger detections.",12));
        section("07  Stabilisation & cleanup","Whole-frame registration, temporal denoising and deblock",false);
        toggle("Whole-frame rigid stabilization",cfg.stab,b->{cfg.stab=b;cfg.generation++;},"Global X/Y translation and rotation; fixed crop. No mesh, perspective change, or local displacement field.");
        slider("Crop per edge (%)",0,25,cfg.crop*100,1,v->{cfg.crop=v/100;cfg.generation++;},"Reserve border for the rigid transform. Larger margins tolerate greater shake, but reduce the field of view.");
        toggle("Temporal luma denoise",cfg.denoise,b->{cfg.denoise=b;cfg.generation++;},"After stabilization; motion-gated temporal IIR. Disable when testing the smallest signals.");
        slider("Denoise strength (%)",0,100,cfg.dn*100,1,v->cfg.dn=v/100,"History blending. Large luminance changes bypass most history; small true changes can also be attenuated.");
        slider("Noise scale (luma units)",.5f,20,cfg.noise,.5f,v->cfg.noise=v,"Estimated image noise in 8-bit luminance units. Also controls phase reliability.");
        slider("Deblock strength (%)",0,100,cfg.block*100,1,v->cfg.block=v/100,"Runs before alignment, on the original pixel grid. Off by default for raw camera imagery.");
        spinner("Deblock grid (pixels)",new String[]{"4","8","16","32"},Integer.numberOfTrailingZeros(cfg.grid)-2,i->{cfg.grid=4<<i;cfg.generation++;});
        slider("Deblock threshold",2,40,cfg.blockThreshold,1,v->cfg.blockThreshold=v,"Only small block-boundary differences are smoothed; genuine edges may be altered if they coincide with the grid.");
        section("08  Phase amplification","Bands, spatial pyramids, smoothing and phase limits",false);
        toggle("Phase magnification",cfg.phase,b->{cfg.phase=b;cfg.generation++;},"Multiscale approximate Riesz phase, not a neural generator.");
        slider("Additional motion gain",0,100,cfg.gain,1,v->cfg.gain=v,"Adds amplified band-limited phase to the current phase. Requested factor is not a calibrated displacement multiplier.");
        slider("Low cutoff (Hz)",.05f,5,cfg.low,.05f,v->cfg.low=v,"Lower edge of the causal temporal band. Must stay below upper cutoff.");
        slider("High cutoff (Hz)",.1f,25,cfg.high,.1f,v->cfg.high=v,"Upper edge; automatically limited below half the observed sample rate.");
        slider("Pyramid levels",1,6,cfg.levels,1,v->{cfg.levels=(int)v;cfg.generation++;},"Laplacian scales; more levels include larger structures.");
        slider("Maximum added phase (rad)",.1f,3,cfg.phaseLimit,.1f,v->cfg.phaseLimit=v,"Limits the phase change at each pixel to reduce wrapping and strong-gain distortion.");
        toggle("Phase reliability weighting",cfg.reliability,b->{cfg.reliability=b;cfg.generation++;},"Attenuates phase updates and output where local signal amplitude is near the noise floor.");
        toggle("Spatial phase smoothing",cfg.smooth,b->cfg.smooth=b,"Confidence-weighted 3×3 neighborhood. Can reduce isolated phase noise or blur motion boundaries.");
        toggle("Monochrome",cfg.mono,b->cfg.mono=b,"The processing engine modifies luminance, not chromatic motion.");
        section("09  Eulerian colour bandpass","Temporal Y/U/V filtering, independent channel gains and colour noise suppression",false);
        target().addView(label("TRUE EULERIAN COLOUR: independent causal band-limited temporal filter per pixel, in luma/chroma YUV. This is separate from MEMAD RGB differencing and from phase motion magnification.",12));
        spinner("Eulerian channel selection",new String[]{"Chrominance only (U, V)","Luminance only (Y)","Mixed Y / U / V"},cfg.eulerChannels,i->cfg.eulerChannels=i);
        slider("Eulerian lower frequency (Hz)",.05f,5,cfg.eulerLow,.05f,v->cfg.eulerLow=v,"Lower cutoff of the causal colour bandpass; slow changes take multiple seconds to develop.");
        slider("Eulerian upper frequency (Hz)",.1f,25,cfg.eulerHigh,.1f,v->cfg.eulerHigh=v,"Upper cutoff is limited below the Nyquist frequency of accepted timestamps, not the advertised camera frame rate.");
        slider("Eulerian luminance gain (Y)",0,32,cfg.eulerY,.25f,v->cfg.eulerY=v,"Amplifies band-limited brightness changes. Active in Y-only and mixed mode.");
        slider("Eulerian blue-difference gain (U)",0,32,cfg.eulerU,.25f,v->cfg.eulerU=v,"Amplifies B−Y temporal colour variations, without amplifying average luminance.");
        slider("Eulerian red-difference gain (V)",0,32,cfg.eulerV,.25f,v->cfg.eulerV=v,"Amplifies R−Y temporal colour variations. White balance changes can appear as colour pulses.");
        slider("Eulerian noise gate (colour units)",0,10,cfg.eulerNoiseGate,.25f,v->cfg.eulerNoiseGate=v,"Remove weak temporal-band residual before amplification. Increase to suppress colour noise; it can eliminate genuine subtle signals.");
        toggle("Spatial chroma residual smoothing",cfg.eulerSpatialSmooth,b->cfg.eulerSpatialSmooth=b,"Applies a 3×3 weighted smoothing kernel to the filtered difference only; it leaves the camera image unchanged.");
        target().addView(label("The new Eulerian modes are display choices in section 03. The isolated variant uses your separate motion mask and its cleanup controls. For repeatable colour analysis, disable automatic exposure and white balance in the camera when available; the app does not yet expose those hardware locks.",12));
    }
    void showLicense(){
        new android.app.AlertDialog.Builder(this).setTitle("MotionLab — free and open source")
            .setMessage("Official releases: free of charge, no ads, no subscriptions, no tracking.\n\nOriginal project code: GNU AGPL version 3 only.\n\nCorresponding source: https://github.com/sperglord8008s/MotionLab")
            .setPositiveButton("View license",(d,w)->showLegalText("legal/AGPL-3.0.txt","GNU AGPL v3"))
            .setNeutralButton("Third-party licenses",(d,w)->showLegalText("legal/THIRD_PARTY.txt","Third-party notices"))
            .setNegativeButton("Close",null).show();
    }
    void showLegalText(String path,String title){
        try(java.io.InputStream in=getAssets().open(path);java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            TextView view=label(out.toString("UTF-8"),12);
            ScrollView scroll=new ScrollView(this);scroll.addView(view);
            new android.app.AlertDialog.Builder(this).setTitle(title).setView(scroll).setPositiveButton("Close",null).show();
        }catch(Exception e){info(e.toString());}
    }
    void choosePreset(){
        new android.app.AlertDialog.Builder(this).setTitle("Application presets").setItems(Profiles.NAMES,(d,i)->{
            try{JSONObject p=Profiles.preset(i);applyProfile(p);info(Profiles.NOTES[i]);}catch(Exception e){failure(e,source);}
        }).show();
    }
    android.content.SharedPreferences profiles(){return getSharedPreferences("motionlab_profiles",MODE_PRIVATE);}
    JSONObject currentProfile(String name)throws Exception{return Profiles.save(cfg,liveSize,name);}
    void applyProfile(JSONObject p)throws Exception{
        if(recording!=null)throw new IllegalStateException("Stop video export before changing profiles");
        liveSize=Profiles.apply(p,cfg);selectedShowcase=-1;
        activeProfileTitle=p.optString("name","Imported profile");showTab(activeTab);
        if(cfg.cameraBackend==1&&directCamera!=null&&!fileMode){
            // Camera ID and backend are part of reproducible Scene configurations.
            startCamera();
        }else if(boundCamera!=null)applyCameraLocks();
        Toast.makeText(this,p.optString("name","Profile")+" loaded",Toast.LENGTH_SHORT).show();
    }
    void profileMenu(){
        new android.app.AlertDialog.Builder(this).setTitle("Settings profiles").setItems(new String[]{"Save named profile","Load named profile","Delete named profile","Export current profile (JSON)","Import profile (JSON)"},(d,i)->{
            if(i==0){EditText name=new EditText(this);name.setSingleLine();new android.app.AlertDialog.Builder(this).setTitle("Profile name").setView(name).setPositiveButton("Save",(a,b)->{try{String n=name.getText().toString().trim();if(n.isEmpty())throw new IllegalArgumentException("Enter a name");profiles().edit().putString(n,currentProfile(n).toString()).apply();Toast.makeText(this,"Saved "+n,Toast.LENGTH_SHORT).show();}catch(Exception e){failure(e,source);}}).setNegativeButton("Cancel",null).show();}
            else if(i==1||i==2){String[] names=profiles().getAll().keySet().toArray(new String[0]);Arrays.sort(names);if(names.length==0){info("No saved profiles");return;}new android.app.AlertDialog.Builder(this).setTitle(i==1?"Load":"Delete").setItems(names,(a,b)->{try{if(i==1)applyProfile(new JSONObject(profiles().getString(names[b],"{}")));else profiles().edit().remove(names[b]).apply();}catch(Exception e){failure(e,source);}}).show();}
            else if(i==3){Intent x=new Intent(Intent.ACTION_CREATE_DOCUMENT);x.setType("application/json");x.addCategory(Intent.CATEGORY_OPENABLE);x.putExtra(Intent.EXTRA_TITLE,"motionlab-profile.json");startActivityForResult(x,22);}
            else {Intent x=new Intent(Intent.ACTION_OPEN_DOCUMENT);x.setType("*/*");x.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(x,23);}
        }).show();
    }
    void pickVideo(boolean export){
        if(recording!=null){info("Stop the current recording first.");return;}
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("video/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,export?24:20);
    }
    boolean beginRecording(boolean offline){
        if(recording!=null)return false;
        if(pendingVideo!=null){info("Save the previous MP4 first.");return false;}
        try{recording=new VideoExport(getCacheDir(),offline,(file,error,written,dropped,encoder)->runOnUiThread(()->{
            recording=null;exportStatus="";
            if(isDestroyed()){if(file!=null)file.delete();return;}
            if(error!=null){info("MP4 export failed: "+error);return;}
            pendingVideo=file;info(String.format(Locale.US,"MP4 encoded: %d frames, %d dropped by encoder queue.\nEncoder: %s\nUse Save last MP4 to choose destination.",written,dropped,encoder));
        }));exportStatus=offline?" • exporting":" • REC";return true;}catch(Exception e){failure(e,source);return false;}
    }
    void stopRecording(){VideoExport x=recording;if(x!=null){exportStatus=" • finalizing";x.finish();}}
    void toggleRecording(){if(recording!=null){stopRecording();return;}if(source==0){info("Start camera or open a video first.");return;}if(beginRecording(fileMode))Toast.makeText(this,"Recording processed view",Toast.LENGTH_SHORT).show();}
    void savePendingVideo(){if(pendingVideo==null){info("No completed MP4 available");return;}Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("video/mp4");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_TITLE,"motionlab-processed.mp4");startActivityForResult(i,25);}
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView label(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(0xffe4e9ef);t.setPadding(0,dp(5),0,dp(5));return t;}
    void button(LinearLayout row,String s,Runnable action){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(11);row.addView(b,new LinearLayout.LayoutParams(0,-2,1));b.setOnClickListener(v->action.run());}
    void info(String text){new android.app.AlertDialog.Builder(this).setMessage(text).setPositiveButton("OK",null).show();}
    void toggle(String name,boolean initial,BoolSetter setter,String help){LinearLayout r=new LinearLayout(this);Switch t=new Switch(this);t.setText(name);t.setTextColor(0xffe4e9ef);t.setChecked(initial);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));Button q=new Button(this);q.setText("?");r.addView(q,new LinearLayout.LayoutParams(dp(48),-2));q.setOnClickListener(v->info(help));t.setOnCheckedChangeListener((v,b)->{setter.set(b);markModified();});target().addView(r);}
    void slider(String name,float min,float max,float initial,float step,FloatSetter setter,String help){LinearLayout r=new LinearLayout(this);TextView t=label(name+": "+String.format(Locale.US,"%.2f",initial),14);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));Button q=new Button(this);q.setText("?");r.addView(q,new LinearLayout.LayoutParams(dp(48),dp(42)));q.setOnClickListener(v->info(help));target().addView(r);SeekBar b=new SeekBar(this);b.setMax(Math.round((max-min)/step));b.setProgress(Math.round((initial-min)/step));b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar x,int p,boolean user){float v=min+p*step;t.setText(name+": "+String.format(Locale.US,"%.2f",v));if(user){setter.set(v);markModified();}}public void onStartTrackingTouch(SeekBar x){}public void onStopTrackingTouch(SeekBar x){}});target().addView(b);}
    void spinner(String name,String[] options,int initial,java.util.function.IntConsumer selected){
        target().addView(label(name,14));
        Spinner s=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options);
        s.setAdapter(adapter);s.setSelection(initial);
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            boolean first=true;
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){
                // Android dispatches an initial selection when attaching a spinner.
                // It must NOT overwrite a just-loaded preset or mark it as custom.
                if(first){first=false;return;}
                selected.accept(pos);markModified();
            }
            public void onNothingSelected(AdapterView<?> p){}
        });
        target().addView(s);
    }
    /** Camera2Interop only adjusts CameraX's repeating request; no manual
     * exposure time or colour temperature is invented. Locking is opt-in and
     * can be refused by the selected camera.
     */
    @SuppressWarnings("deprecation")
    void applyCameraLocks(){
        final androidx.camera.core.Camera active=boundCamera;
        if(active==null)return;
        boolean ae=cfg.cameraAeLock&&aeLockSupported;
        boolean awb=cfg.cameraAwbLock&&awbLockSupported;
        if(cfg.cameraAeLock&&!aeLockSupported||cfg.cameraAwbLock&&!awbLockSupported){
            cameraLockStatus="Camera lock unsupported: "+
                (cfg.cameraAeLock&&!aeLockSupported?"AE ":"")+
                (cfg.cameraAwbLock&&!awbLockSupported?"AWB":"");
        }
        try{
            CaptureRequestOptions.Builder options=new CaptureRequestOptions.Builder();
            if(aeLockSupported)options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK,ae);
            if(awbLockSupported)options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK,awb);
            if(!aeLockSupported&&!awbLockSupported)return;
            final com.google.common.util.concurrent.ListenableFuture<Void> result=
                Camera2CameraControl.from(active.getCameraControl()).setCaptureRequestOptions(options.build());
            result.addListener(()->{
                try{
                    result.get();
                    if(boundCamera==active){
                        cameraLockStatus="Camera AE: "+(cfg.cameraAeLock?
                            (aeLockSupported?"lock request applied":"unsupported"):"auto")+
                            " / AWB: "+(cfg.cameraAwbLock?
                            (awbLockSupported?"lock request applied":"unsupported"):"auto");
                    }
                }catch(Exception ex){
                    if(boundCamera==active){
                        cameraLockStatus="Camera lock request failed: "+ex.getClass().getSimpleName();
                        android.util.Log.w("MotionLab",cameraLockStatus,ex);
                    }
                }
            },ContextCompat.getMainExecutor(this));
        }catch(Exception ex){
            cameraLockStatus="Camera lock not available: "+ex.getClass().getSimpleName();
            android.util.Log.w("MotionLab",cameraLockStatus,ex);
        }
    }
    void setCameraLock(boolean exposure,boolean enabled){
        if(exposure)cfg.cameraAeLock=enabled;else cfg.cameraAwbLock=enabled;
        if(cfg.cameraBackend==1&&!fileMode&&directCamera!=null){
            directCamera.applySettings();cameraLockStatus=directCamera.status;
        }else if(fileMode||boundCamera==null){
            cameraLockStatus="Camera locks apply only to a live camera source";
        }else applyCameraLocks();
    }
    void updateDirectControls(){
        if(!fileMode&&cfg.cameraBackend==1&&directCamera!=null){
            directCamera.applySettings();cameraLockStatus=directCamera.status;
        }
    }
    void setTorch(boolean enabled){
        cfg.cameraTorch=enabled;
        if(fileMode){cameraLockStatus="Illumination unavailable for video files";return;}
        if(cfg.cameraBackend==1&&directCamera!=null){directCamera.applySettings();return;}
        if(boundCamera!=null){
            if(boundCamera.getCameraInfo().hasFlashUnit()){
                boundCamera.getCameraControl().enableTorch(enabled);
                cameraLockStatus="CameraX visible torch "+(enabled?"requested ON":"requested OFF");
            }else cameraLockStatus="Camera reports no standard flash/torch";
        }
    }
    void chooseCameraId(){
        if(directCamera==null){info("Direct Camera2 unavailable");return;}
        List<Camera2Source.Entry> cameras=directCamera.list();
        if(cameras.isEmpty()){info("No accessible Camera2 IDs. Check permission.");return;}
        String[] names=new String[cameras.size()];
        for(int i=0;i<names.length;i++)names[i]=cameras.get(i).summary;
        new android.app.AlertDialog.Builder(this)
            .setTitle("Select exact Camera2 camera ID")
            .setItems(names,(dialog,index)->{
                cfg.cameraId=cameras.get(index).id;cfg.cameraBackend=1;
                front=cameras.get(index).facing==CameraCharacteristics.LENS_FACING_FRONT;
                paused=false;showTab(activeTab);startCamera();
            }).setNeutralButton("Sensor capability report",(d,w)->showCameraCapabilities())
            .setNegativeButton("Cancel",null).show();
    }
    void chooseAuxiliaryCamera(){
        // Some Camera2 HALs advertise NIR or MONO CFA metadata, others
        // expose no spectral designation. The user can inspect ALL public
        // camera IDs and choose the real sensor by observed response.
        chooseCameraId();
    }
    void showCameraCapabilities(){
        if(directCamera==null){info("No Camera2 diagnostics available");return;}
        List<Camera2Source.Entry> entries=directCamera.list();
        if(entries.isEmpty()){info("Camera enumeration returned no public IDs");return;}
        StringBuilder report=new StringBuilder("MotionLab Camera2 sensor capability report");
        for(Camera2Source.Entry item:entries){
            report.append("\n\n====================\n")
                .append(item.summary).append("\n").append(directCamera.describe(item.id));
        }
        final String text=report.toString();
        new android.app.AlertDialog.Builder(this).setTitle("Bayer / RAW / camera capabilities")
            .setMessage(text).setPositiveButton("Copy report",(d,w)->{
                android.content.ClipboardManager clip=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                if(clip!=null)clip.setPrimaryClip(android.content.ClipData.newPlainText(
                    "MotionLab Camera2",text));
                Toast.makeText(this,"Sensor report copied",Toast.LENGTH_SHORT).show();
            }).setNegativeButton("Close",null).show();
    }
    void flipCamera(){front=!front;cfg.cameraId="";paused=false;startCamera();}
    void startDirectCamera(){
        if(!initialized||directCamera==null)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},10);return;
        }
        stopRecording();fileMode=false;boundCamera=null;
        signalProbe.reset();
        int token=++source;latest.set(null);cfg.generation++;
        setDiagnostics("Opening direct Camera2 YUV…");
        if(provider!=null)provider.unbindAll();
        String requested=cfg.cameraId;
        List<Camera2Source.Entry> entries=directCamera.list();
        String selected=null;
        for(Camera2Source.Entry entry:entries)if(entry.id.equals(requested)){selected=requested;break;}
        if(selected==null)for(Camera2Source.Entry entry:entries){
            if(entry.facing==(front?CameraCharacteristics.LENS_FACING_FRONT:CameraCharacteristics.LENS_FACING_BACK)){
                selected=entry.id;break;
            }
        }
        if(selected==null&&!entries.isEmpty())selected=entries.get(0).id;
        if(selected==null){
            info("No public Camera2 camera IDs. Reverting to CameraX.");
            cfg.cameraBackend=0;startCamera();return;
        }
        cfg.cameraId=selected;
        directCamera.start(selected,resolution,resolution==640?480:720,cfg,
            new Camera2Source.Listener(){
                @Override public void frame(byte[] nv21,int w,int h,int rotation,long timestampNs){
                    if(token!=source||paused)return;
                    latest.set(new Packet(nv21,w,h,rotation,token,timestampNs,1));
                    scheduleLatest();
                }
                @Override public void error(String message,Throwable problem){
                    if(token!=source)return;
                    runOnUiThread(()->{
                        if(token!=source)return;
                        android.util.Log.w("MotionLab",message,problem);
                        setDiagnostics(message+" • fallback to CameraX");
                        cfg.cameraBackend=0;cfg.cameraId="";
                        startCamera();
                    });
                }
            });
    }

    void startCamera(){if(cfg.cameraBackend==1){startDirectCamera();return;}
        if(directCamera!=null)directCamera.stop();
        if(!initialized)return;if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},10);return;}
        stopRecording();fileMode=false;boundCamera=null;cameraLockStatus="Camera initializing";
        signalProbe.reset();
        int token=++source;latest.set(null);cfg.generation++;setDiagnostics("Starting camera…");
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
            boundCamera=provider.bindToLifecycle(this,
                front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA,analysis);
            try{
                Camera2CameraInfo info=Camera2CameraInfo.from(boundCamera.getCameraInfo());
                aeLockSupported=Boolean.TRUE.equals(
                    info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE));
                awbLockSupported=Boolean.TRUE.equals(
                    info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE));
            }catch(RuntimeException ex){
                aeLockSupported=awbLockSupported=false;
                android.util.Log.w("MotionLab","Could not query AE/AWB lock capabilities",ex);
            }
            // Give automatic metering a brief opportunity to settle before a
            // saved AE/AWB lock request is reapplied after camera switch/start.
            cameraLockStatus="Camera AE/AWB: auto (metering)";
            final androidx.camera.core.Camera startedCamera=boundCamera;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
                if(token==source&&startedCamera==boundCamera&&!fileMode)applyCameraLocks();
            },1200);
        }catch(Exception e){failure(e,token);}},ContextCompat.getMainExecutor(this));
    }
    // Acquire promptly on a separate thread. One-slot mailbox drops obsolete frames, never queues them.
    void scheduleLatest(){
        if(worker.isShutdown()||!processingScheduled.compareAndSet(false,true))return;
        try{worker.execute(()->{
            try{
                Packet p=latest.getAndSet(null);
                if(p==null||paused||p.token!=source)return;
                if(cfg.probeEnabled&&!fileMode){
                    try{signalProbe.add(p.pixels,p.w,p.h,p.format,p.rotation,p.ns,
                        cfg.probeX,cfg.probeY,cfg.probeSize);}
                    catch(IllegalArgumentException ex){
                        android.util.Log.w("MotionLab","Signal sample dropped",ex);
                    }
                }
                Mat raw=new Mat(p.h,p.w,CvType.CV_8UC4),small=new Mat(),rot=new Mat(),packed=new Mat();
                try{
                    if(p.format==1){
                        packed.create(p.h*3/2,p.w,CvType.CV_8UC1);
                        packed.put(0,0,p.pixels);
                        Imgproc.cvtColor(packed,raw,Imgproc.COLOR_YUV2RGBA_NV21);
                    }else raw.put(0,0,p.pixels);
                    Mat use=raw;int cap=liveSize;
                    if(cap>0&&Math.max(p.w,p.h)>cap){
                        double s=(double)cap/Math.max(p.w,p.h);
                        Imgproc.resize(raw,small,new org.opencv.core.Size(Math.max(32,Math.round(p.w*s)),Math.max(32,Math.round(p.h*s))),0,0,Imgproc.INTER_AREA);use=small;
                    }
                    if(p.rotation!=0){Core.rotate(use,rot,p.rotation==90?Core.ROTATE_90_CLOCKWISE:p.rotation==180?Core.ROTATE_180:Core.ROTATE_90_COUNTERCLOCKWISE);use=rot;}
                    show(engine.process(use,p.ns),p.token,p.ns);
                }catch(Exception e){failure(e,p.token);}finally{raw.release();small.release();rot.release();packed.release();}
            }finally{processingScheduled.set(false);if(latest.get()!=null)scheduleLatest();}
        });}catch(RejectedExecutionException ignored){processingScheduled.set(false);}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] result){super.onRequestPermissionsResult(request,permissions,result);if(request==10&&result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED)startCamera();}
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null){if(req==21&&pendingPng!=null){pendingPng.recycle();pendingPng=null;}return;}
        Uri uri=data.getData();
        try{
            if(req==20)openVideo(uri,false);
            else if(req==24)openVideo(uri,true);
            else if(req==21&&pendingPng!=null){try(OutputStream out=getContentResolver().openOutputStream(uri)){if(out==null||!pendingPng.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException("PNG write failed");}finally{pendingPng.recycle();pendingPng=null;}Toast.makeText(this,"PNG saved",Toast.LENGTH_SHORT).show();}
            else if(req==22){try(OutputStream out=getContentResolver().openOutputStream(uri)){if(out==null)throw new IOException("Cannot open output");out.write(currentProfile("Exported settings").toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));}}
            else if(req==23){try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Cannot open profile");ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(bytes.size()+n>65536)throw new IOException("Profile too large");bytes.write(buf,0,n);}applyProfile(new JSONObject(bytes.toString("UTF-8")));}}
            else if(req==25&&pendingVideo!=null){File file=pendingVideo;new Thread(()->{try(InputStream in=new FileInputStream(file);OutputStream out=getContentResolver().openOutputStream(uri)){if(out==null)throw new IOException("Cannot open MP4 output");byte[] buf=new byte[262144];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);runOnUiThread(()->{if(pendingVideo==file){pendingVideo=null;file.delete();}Toast.makeText(this,"MP4 saved",Toast.LENGTH_SHORT).show();});}catch(Exception e){failure(e,source);}},"MotionLab-save").start();}
        }catch(Exception e){failure(e,source);}
    }
    void openVideo(Uri uri,boolean export){signalProbe.reset();if(directCamera!=null)directCamera.stop();if(!initialized)return;if(export&&!beginRecording(true))return;fileMode=true;int token=++source;latest.set(null);paused=false;cfg.generation++;if(provider!=null)provider.unbindAll();boundCamera=null;
    cameraLockStatus="Local file: camera lock N/A";setDiagnostics("Decoding local file…");worker.execute(()->{MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(this,uri);String count=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT),dur=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);int frames=Integer.parseInt(count);double seconds=Double.parseDouble(dur)/1000;double rate=frames/seconds;if(rate<=0||!Double.isFinite(rate))throw new IllegalArgumentException("Missing video frame timing");
        for(int index=0;index<frames&&token==source;index++){while(paused&&token==source)Thread.sleep(80);if(token!=source)break;long wall=System.nanoTime();Bitmap b=r.getFrameAtIndex(index);if(b==null)throw new IllegalStateException("Decode failed at "+index);int w=b.getWidth(),h=b.getHeight();float s=cfg.block>0||liveSize==0?1:Math.min(1,(float)liveSize/Math.max(w,h));if(s<1){Bitmap scaled=Bitmap.createScaledBitmap(b,Math.max(32,Math.round(w*s)),Math.max(32,Math.round(h*s)),true);if(scaled!=b)b.recycle();b=scaled;}Mat m=new Mat();try{Utils.bitmapToMat(b,m);long ns=Math.round((index+1)*1e9/rate);show(engine.process(m,ns),token,ns);}finally{m.release();b.recycle();}long delay=Math.round(1000/rate)-(System.nanoTime()-wall)/1_000_000;if(!export&&delay>0)Thread.sleep(delay);}
        if(token==source)runOnUiThread(()->setDiagnostics(fullDiagnostics+" • end of file (nominal CFR timing)"));
    }catch(Exception e){failure(e,token);}finally{if(token==source)stopRecording();try{r.release();}catch(Exception ignored){}}});}
    void show(Engine.Result r,int token,long ns){VideoExport x=recording;if(x!=null&&token==source)x.offer(r.bitmap,ns);long now=System.nanoTime();if(lastWall!=0){double f=1e9/(now-lastWall);renderFps=renderFps==0?f:renderFps*.9+f*.1;}lastWall=now;String extra=String.format(Locale.US," • %.1f processing fps",renderFps);if(android.os.Build.VERSION.SDK_INT>=29){android.os.PowerManager pm=(android.os.PowerManager)getSystemService(POWER_SERVICE);if(pm!=null)extra+=" • thermal "+pm.getCurrentThermalStatus();}final String report=extra;if(!displayPending.compareAndSet(false,true)){r.bitmap.recycle();return;}runOnUiThread(()->{try{if(token!=source||isDestroyed()){r.bitmap.recycle();return;}lastImage=r.bitmap;image.setImageBitmap(r.bitmap);syncProbeOverlay();
                if(cfg.probeEnabled&&activeTab==2&&probeText!=null){
                    long stamp=android.os.SystemClock.uptimeMillis();
                    if(stamp-probeUiUpdateMs>500){
                        probeUiUpdateMs=stamp;
                        SignalProbe.Report sample=signalProbe.report();
                        probeText.setText(sample.text());
                        if(probePlot!=null)probePlot.setReport(sample);
                    }
                }
                setDiagnostics(r.diagnostic+report+" • "+(cfg.cameraBackend==1&&directCamera!=null?
                directCamera.status+" • ISO "+directCamera.sensorIso+
                    " • exposure "+String.format(Locale.US,"%.2f",directCamera.sensorExposureNs/1e6)+"ms":
                cameraLockStatus)+exportStatus);}finally{displayPending.set(false);}});}
    void failure(Exception e,int token){android.util.Log.e("MotionLab","Processing",e);runOnUiThread(()->{if(token==source)setDiagnostics(e.getClass().getSimpleName()+": "+e.getMessage());});}
    void saveImage(){if(lastImage==null)return;if(pendingPng!=null)pendingPng.recycle();pendingPng=lastImage.copy(Bitmap.Config.ARGB_8888,false);Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType("image/png");i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_TITLE,"motionlab.png");startActivityForResult(i,21);}
    @Override protected void onDestroy(){++source;latest.set(null);if(directCamera!=null)directCamera.close();boundCamera=null;if(provider!=null)provider.unbindAll();acquisition.shutdown();stopRecording();worker.execute(engine::close);worker.shutdown();if(pendingVideo!=null)pendingVideo.delete();if(pendingPng!=null)pendingPng.recycle();super.onDestroy();}
}

// SPDX-License-Identifier: AGPL-3.0-only
package io.motionlab;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Range;
import android.util.Size;
import android.view.Surface;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Camera2 direct YUV_420_888 streaming, independent of CameraX.
 *
 * Hardware exposes ISP-processed YUV, not pristine Bayer data. The camera HAL
 * controls demosaicing and the format remains 8-bit 4:2:0. A RAW flag does not
 * imply video RAW or that full-resolution non-binned pixels are accessible.
 *
 * A single camera thread serialises all CameraDevice/Session/Reader actions.
 * Every Image is always closed. Callbacks are versioned to reject stale frames.
 */
final class Camera2Source {
    interface Listener {
        void frame(byte[] nv21,int width,int height,int rotation,long timestampNs);
        void error(String message,Throwable problem);
    }
    static final String TAG="MotionLab/Camera2";
    private final Activity owner;
    private final CameraManager cameras;
    private final HandlerThread thread;
    private final Handler handler;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private CameraCharacteristics chars;
    private String id;
    private Engine.Config settings;
    private Listener listener;
    private int epoch=0,rotation=0,frames=0;
    volatile String status="Camera2 not active";
    volatile boolean torchAvailable=false,manualAvailable=false,aeLockAvailable=false,awbLockAvailable=false,
                     rawAvailable=false,maxResolutionAvailable=false;
    volatile int sensorIso=0;
    volatile long sensorExposureNs=0;

    Camera2Source(Activity activity){
        owner=activity;
        cameras=(CameraManager)activity.getSystemService(Context.CAMERA_SERVICE);
        thread=new HandlerThread("MotionLab-Camera2-IO");
        thread.start();handler=new Handler(thread.getLooper());
    }
    static final class Entry {
        final String id;final int facing;final String summary;
        Entry(String id,int facing,String summary){this.id=id;this.facing=facing;this.summary=summary;}
    }
    List<Entry> list(){
        ArrayList<Entry> result=new ArrayList<>();
        try{
            for(String cameraId:cameras.getCameraIdList()){
                CameraCharacteristics ch=cameras.getCameraCharacteristics(cameraId);
                Integer face=ch.get(CameraCharacteristics.LENS_FACING);
                int facing=face==null?-1:face;
                float[] focal=ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                Integer cfa=ch.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
                boolean raw=contains(ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW);
                boolean max=contains(ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR);
                StringBuilder title=new StringBuilder("ID ").append(cameraId).append("  ·  ")
                    .append(facing==CameraCharacteristics.LENS_FACING_FRONT?"Front":
                        facing==CameraCharacteristics.LENS_FACING_BACK?"Rear":"External/unknown");
                if(focal!=null&&focal.length>0)title.append(String.format(Locale.US," · %.1f mm",focal[0]));
                if(cfa!=null){
                    if(cfa==CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR)
                        title.append(" · NIR metadata");
                    else if(cfa==CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO)
                        title.append(" · MONO metadata");
                }
                if(raw)title.append(" · RAW");if(max)title.append(" · MAX-RES");
                result.add(new Entry(cameraId,facing,title.toString()));
            }
        }catch(Exception e){status="Camera enumeration failed: "+e.getMessage();Log.w(TAG,status,e);}
        return result;
    }
    static boolean contains(int[] list,int item){
        if(list==null)return false;for(int v:list)if(v==item)return true;return false;
    }
    static String resolutions(Size[] list,int limit){
        if(list==null||list.length==0)return "none";
        Size[] copy=list.clone();Arrays.sort(copy,(a,b)->Long.compare((long)b.getWidth()*b.getHeight(),
                                                             (long)a.getWidth()*a.getHeight()));
        StringBuilder text=new StringBuilder();
        for(int i=0;i<Math.min(limit,copy.length);i++){
            if(i!=0)text.append(", ");
            text.append(copy[i].getWidth()).append("×").append(copy[i].getHeight());
        }
        if(copy.length>limit)text.append(" … (").append(copy.length).append(" sizes)");
        return text.toString();
    }
    String describe(String cameraId){
        try{
            CameraCharacteristics c=cameras.getCameraCharacteristics(cameraId);
            StringBuilder b=new StringBuilder("MotionLab Camera2 characteristics / ID ").append(cameraId);
            Integer facing=c.get(CameraCharacteristics.LENS_FACING);
            Integer level=c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
            Integer orientation=c.get(CameraCharacteristics.SENSOR_ORIENTATION);
            Integer cfa=c.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
            Integer white=c.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
            Size binning=android.os.Build.VERSION.SDK_INT>=31?
                c.get(CameraCharacteristics.SENSOR_INFO_BINNING_FACTOR):null;
            Size pixels=c.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
            Rect active=c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Range<Integer> iso=c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            Range<Long> exposure=c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            Boolean torch=c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            b.append("\nFacing: ").append(facing).append("  Orientation: ").append(orientation)
             .append("°\nHardware level: ").append(level)
             .append("\nCFA: ").append(cfaName(cfa))
             .append(" (metadata, not proof of spectral sensitivity)")
             .append("\nReported same-colour pixel grouping (binning factor): ").append(binning)
             .append("\nPixel array: ").append(pixels)
             .append("  Active array: ").append(active)
             .append("\nWhite level: ").append(white)
             .append("\nISO range: ").append(iso)
             .append("  Exposure range ns: ").append(exposure)
             .append("\nFlash/torch available: ").append(torch)
             .append("\nAE lock: ").append(c.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE))
             .append("  AWB lock: ").append(c.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE));
            Set<String> physical=c.getPhysicalCameraIds();
            b.append("\nPhysical camera IDs (not necessarily independently openable): ").append(physical);
            int[] caps=c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            b.append("\nCapabilities: ").append(Arrays.toString(caps));
            b.append("\nRAW advertised: ").append(contains(caps,CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW));
            b.append("\nUltra-high resolution: ").append(contains(caps,
                 CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR));
            StreamConfigurationMap config=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if(config!=null){
                b.append("\nDirect YUV_420_888 sizes: ").append(resolutions(config.getOutputSizes(ImageFormat.YUV_420_888),12));
                b.append("\nRAW_SENSOR sizes: ").append(resolutions(config.getOutputSizes(ImageFormat.RAW_SENSOR),10));
                b.append("\nRAW10 sizes: ").append(resolutions(config.getOutputSizes(ImageFormat.RAW10),8));
                b.append("\nRAW12 sizes: ").append(resolutions(config.getOutputSizes(ImageFormat.RAW12),8));
            }
            StreamConfigurationMap maximum=android.os.Build.VERSION.SDK_INT>=31?
                c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION):null;
            if(maximum!=null){
                b.append("\nMaximum-resolution RAW_SENSOR: ").append(resolutions(maximum.getOutputSizes(ImageFormat.RAW_SENSOR),8));
                b.append("\nMaximum-resolution YUV: ").append(resolutions(maximum.getOutputSizes(ImageFormat.YUV_420_888),8));
            }
            b.append("\nAE FPS ranges: ").append(Arrays.toString(c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)));
            b.append("\nNoise reduction modes: ").append(Arrays.toString(c.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)));
            b.append("\nSharpening/edge modes: ").append(Arrays.toString(c.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)));
            b.append("\n\nIMPORTANT: YUV is normally ISP-processed, 8-bit 4:2:0. RAW, Quad-Bayer and maximum-resolution output are separate capabilities. NIR/MONO are metadata hints, not guarantees of spectrum or direct sensor access. Vendor-specific auxiliary cameras and illuminators might not be publicly exposed.");
            return b.toString();
        }catch(Exception e){return "Cannot query camera "+cameraId+": "+e.toString();}
    }
    static String cfaName(Integer cfa){
        if(cfa==null)return "unknown";
        switch(cfa){
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB:return "RGGB";
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG:return "GRBG";
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG:return "GBRG";
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR:return "BGGR";
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGB:return "RGB";
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO:return "MONO";
            case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR:return "NIR";
            default:return "CFA code "+cfa;
        }
    }
    private static Size sizeFor(StreamConfigurationMap map,int width,int height){
        Size[] sizes=map==null?null:map.getOutputSizes(ImageFormat.YUV_420_888);
        if(sizes==null||sizes.length==0)throw new IllegalArgumentException("No direct YUV output");
        Size best=null;double score=Double.POSITIVE_INFINITY;
        double targetAspect=(double)width/height,area=(double)width*height;
        for(Size s:sizes){
            int w=s.getWidth(),h=s.getHeight();if((w&1)!=0||(h&1)!=0)continue;
            double aspect=(double)w/h,sz=(double)w*h;
            double cost=Math.abs(Math.log(sz/area))+
                3*Math.abs(Math.log(aspect/targetAspect))+
                (w*h>1920*1080?3:0);
            if(cost<score){score=cost;best=s;}
        }
        if(best==null)throw new IllegalArgumentException("Camera YUV stream sizes invalid");
        return best;
    }
    void start(String cameraId,int requestedW,int requestedH,Engine.Config config,Listener callback){
        final int token=++epoch;
        settings=config;listener=callback;id=cameraId;frames=0;status="Camera2 opening ID "+cameraId;
        if(owner.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            callback.error("Camera permission not granted",null);return;
        }
        handler.post(()->{
            if(token!=epoch)return;
            stopInternal();
            try{
                chars=cameras.getCameraCharacteristics(cameraId);
                StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size size=sizeFor(map,requestedW,requestedH);
                torchAvailable=Boolean.TRUE.equals(chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
                aeLockAvailable=Boolean.TRUE.equals(chars.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE));
                awbLockAvailable=Boolean.TRUE.equals(chars.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE));
                manualAvailable=contains(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR);
                rawAvailable=contains(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW);
                maxResolutionAvailable=contains(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR);
                Integer sensor=chars.get(CameraCharacteristics.SENSOR_ORIENTATION);
                Integer face=chars.get(CameraCharacteristics.LENS_FACING);
                int displayDegrees=displayRotationDegrees(owner.getWindowManager().getDefaultDisplay().getRotation());
                boolean front=face!=null&&face==CameraCharacteristics.LENS_FACING_FRONT;
                rotation=((sensor==null?0:sensor)+(front?displayDegrees:-displayDegrees)+360)%360;
                reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.YUV_420_888,3);
                final ImageReader images=reader;
                reader.setOnImageAvailableListener(r->{
                    Image image=null;
                    try{
                        image=r.acquireLatestImage();
                        if(image==null)return;
                        if(token!=epoch||listener!=callback||images!=reader)return;
                        Rect crop=image.getCropRect();
                        Image.Plane[] p=image.getPlanes();
                        byte[] nv21=Yuv420.packNv21(
                            p[0].getBuffer(),p[0].getRowStride(),p[0].getPixelStride(),
                            p[1].getBuffer(),p[1].getRowStride(),p[1].getPixelStride(),
                            p[2].getBuffer(),p[2].getRowStride(),p[2].getPixelStride(),
                            crop.left,crop.top,crop.width(),crop.height());
                        callback.frame(nv21,crop.width(),crop.height(),rotation,image.getTimestamp());
                        frames++;
                    }catch(Exception e){
                        Log.w(TAG,"Frame drop / unsupported YUV plane layout",e);
                        // Corrupted single frames should not close a good camera session.
                    }finally{if(image!=null)image.close();}
                },handler);
                cameras.openCamera(cameraId,new CameraDevice.StateCallback(){
                    @Override public void onOpened(CameraDevice opened){
                        if(token!=epoch){opened.close();return;}
                        device=opened;
                        try{
                            opened.createCaptureSession(Arrays.asList(images.getSurface()),
                                new CameraCaptureSession.StateCallback(){
                                    @Override public void onConfigured(CameraCaptureSession active){
                                        if(token!=epoch){active.close();return;}
                                        session=active;applySettingsInternal();
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession active){
                                        if(token==epoch)fail(token,"Camera2 YUV session configuration failed",null);
                                    }
                                },handler);
                        }catch(Exception e){fail(token,"Camera2 could not create YUV session",e);}
                    }
                    @Override public void onDisconnected(CameraDevice d){d.close();if(token==epoch)fail(token,"Camera2 disconnected",null);}
                    @Override public void onError(CameraDevice d,int error){d.close();if(token==epoch)fail(token,"Camera2 error "+error,null);}
                },handler);
                status="Camera2 ID "+cameraId+" · YUV_420_888 "+size+" · NOT sensor RAW";
            }catch(Exception e){fail(token,"Camera2 could not open "+cameraId,e);}
        });
    }
    static int displayRotationDegrees(int r){
        switch(r){case Surface.ROTATION_90:return 90;case Surface.ROTATION_180:return 180;
            case Surface.ROTATION_270:return 270;default:return 0;}
    }
    void applySettings(){handler.post(this::applySettingsInternal);}
    private void applySettingsInternal(){
        if(device==null||session==null||reader==null||chars==null||settings==null)return;
        try{
            CaptureRequest.Builder b=device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_MODE,CameraMetadata.CONTROL_MODE_AUTO);
            boolean manual=settings.cameraManual&&manualAvailable;
            if(manual){
                Range<Integer> iso=chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
                Range<Long> exp=chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
                if(iso==null||exp==null)manual=false;
                else{
                    b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);
                    b.set(CaptureRequest.SENSOR_SENSITIVITY,Math.max(iso.getLower(),Math.min(iso.getUpper(),settings.cameraIso)));
                    long ns=Math.round(settings.cameraExposureMs*1e6);
                    ns=Math.max(exp.getLower(),Math.min(exp.getUpper(),ns));
                    b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,ns);
                }
            }
            if(!manual){
                b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
                if(aeLockAvailable)b.set(CaptureRequest.CONTROL_AE_LOCK,settings.cameraAeLock);
            }
            if(awbLockAvailable)b.set(CaptureRequest.CONTROL_AWB_LOCK,settings.cameraAwbLock);
            b.set(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_AUTO);
            if(torchAvailable)b.set(CaptureRequest.FLASH_MODE,
                settings.cameraTorch?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF);
            if(settings.cameraReduceIsp){
                int[] nr=chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES);
                if(contains(nr,CaptureRequest.NOISE_REDUCTION_MODE_OFF))
                    b.set(CaptureRequest.NOISE_REDUCTION_MODE,CaptureRequest.NOISE_REDUCTION_MODE_OFF);
                int[] edges=chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES);
                if(contains(edges,CaptureRequest.EDGE_MODE_OFF))
                    b.set(CaptureRequest.EDGE_MODE,CaptureRequest.EDGE_MODE_OFF);
            }
            int[] stab=chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
            if(contains(stab,CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF))
                b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
            CaptureRequest request=b.build();
            session.setRepeatingRequest(request,new CameraCaptureSession.CaptureCallback(){
                int n=0;
                @Override public void onCaptureCompleted(CameraCaptureSession session,CaptureRequest request,
                                                           TotalCaptureResult result){
                    if(++n%20!=0)return;
                    Integer iso=result.get(CaptureResult.SENSOR_SENSITIVITY);
                    Long exposure=result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    sensorIso=iso==null?0:iso;sensorExposureNs=exposure==null?0:exposure;
                }
            },handler);
            status="Camera2 ID "+id+" YUV (ISP) • "+
                (manual?"manual ISO/exposure":settings.cameraAeLock&&aeLockAvailable?"AE lock":"auto AE")+
                " / "+(settings.cameraAwbLock&&awbLockAvailable?"AWB lock":"auto AWB")+
                (settings.cameraTorch&&torchAvailable?" • torch":"")+
                (settings.cameraReduceIsp?" • ISP NR/edge OFF requested":"")+
                (settings.cameraManual&&!manual?" • manual unsupported":"");
        }catch(Exception e){status="Camera2 settings rejected: "+e.getMessage();Log.w(TAG,status,e);}
    }
    private void fail(int token,String text,Throwable e){
        if(token!=epoch)return;
        status=text;Log.e(TAG,text,e);Listener cb=listener;
        if(cb!=null)cb.error(text,e);
    }
    void stop(){
        ++epoch;
        status="Camera2 stopped";
        handler.post(this::stopInternal);
    }
    private void stopInternal(){
        if(session!=null){try{session.stopRepeating();}catch(Exception ignored){}
            try{session.close();}catch(Exception ignored){}session=null;}
        if(device!=null){try{device.close();}catch(Exception ignored){}device=null;}
        if(reader!=null){try{reader.close();}catch(Exception ignored){}reader=null;}
    }
    void close(){++epoch;handler.post(()->{stopInternal();thread.quitSafely();});}
}

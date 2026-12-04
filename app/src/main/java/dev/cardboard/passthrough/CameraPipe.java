package dev.cardboard.passthrough;

import android.annotation.SuppressLint;
import android.graphics.Rect;
import android.graphics.ImageFormat;
import android.media.ImageReader;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.*;
import android.util.Range;
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;
import java.util.*;
import java.util.concurrent.*;

final class CameraPipe {
    final CameraManager manager;
    final HandlerThread thread=new HandlerThread("Passthrough camera",android.os.Process.THREAD_PRIORITY_DISPLAY);
    final Handler handler;
    final ConcurrentSkipListMap<Long,Long> centeredTimes=new ConcurrentSkipListMap<>();
    volatile Info info;
    volatile String note="Opening rear camera…";
    volatile boolean stopped;
    CameraDevice device;
    CameraCaptureSession session;
    Surface surface;
    ImageReader handReader;
    final HandTracker hands;
    String handStatus="";
    CameraPipe(CameraManager manager,HandTracker hands){this.manager=manager;this.hands=hands;thread.start();handler=new Handler(thread.getLooper());}
    static final class Info {
        final float[] focal,dist;
        final int sensor,width,height;
        final boolean realtime,wide;
        final String id;
        Info(float[] focal,float[] dist,int sensor,int width,int height,boolean realtime,boolean wide,String id){
            this.focal=focal;this.dist=dist;this.sensor=sensor;this.width=width;this.height=height;this.realtime=realtime;this.wide=wide;this.id=id;
        }
    }
    void start(SurfaceTexture tex,boolean wantWide){handler.post(()->open(tex,wantWide));}
    @SuppressLint("MissingPermission")
    void open(SurfaceTexture tex,boolean wantWide){
        try{
            if(stopped)return;
            String id=null;
            boolean wide=false;
            float zoom=1;
            List<String> backs=new ArrayList<>();
            for(String c:manager.getCameraIdList()){
                CameraCharacteristics ch=manager.getCameraCharacteristics(c);
                if(Objects.equals(ch.get(CameraCharacteristics.LENS_FACING),CameraCharacteristics.LENS_FACING_BACK))backs.add(c);
            }
            for(String c:backs){
                CameraCharacteristics ch=manager.getCameraCharacteristics(c);
                Range<Float> r=Build.VERSION.SDK_INT>=30?ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE):null;
                if(id==null) id=c;
                if(r!=null&&r.getLower()<.95f&&r.contains(1f)){
                    id=c;
                    if(wantWide){wide=true;zoom=r.getLower();}
                    break;
                }
            }
            if(id==null)throw new IllegalStateException("No rear camera");
            CameraCharacteristics logical=manager.getCameraCharacteristics(id);
            Size sz=chooseSize(logical);
            tex.setDefaultBufferSize(sz.getWidth(),sz.getHeight());
            surface=new Surface(tex);
            final String logicalId=id;
            final boolean wantedWide=wide;
            final float ratio=zoom;
            final boolean realtime=Objects.equals(logical.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE),CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME);
            boolean off=has(logical.get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES),CaptureRequest.DISTORTION_CORRECTION_MODE_OFF);
            final boolean disableDistortion=off;
            String guess=physicalBest(id,logical,wide);
            info=geometry(guess,logical,sz,realtime,wide,disableDistortion);
            manager.openCamera(id,new CameraDevice.StateCallback(){
                public void onOpened(CameraDevice d){
                    if(stopped){d.close();return;}
                    device=d;configure(d,logicalId,logical,sz,ratio,wantedWide,realtime,disableDistortion,wantWide,hands!=null&&!hands.forceTexture);
                }
                public void onDisconnected(CameraDevice d){d.close();note="Camera disconnected";}
                public void onError(CameraDevice d,int e){d.close();note="Camera error "+e;}
            },handler);
        }catch(Exception e){note="Camera: "+safe(e);}
    }
    String physicalBest(String id,CameraCharacteristics c,boolean wide){
        String selected=id; double best=Double.POSITIVE_INFINITY;
        for(String p:c.getPhysicalCameraIds())try{
            double v=equivalent(manager.getCameraCharacteristics(p));
            double cost=wide?v:Math.abs(v-equivalent(c));
            if(cost<best){best=cost;selected=p;}
        }catch(Exception ignored){}
        return selected;
    }
    double equivalent(CameraCharacteristics c){
        float[] f=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF s=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        return f==null||f.length==0||s==null?24:f[0]*36.0/s.getWidth();
    }
    static boolean has(int[] options,int v){if(options!=null)for(int n:options)if(n==v)return true;return false;}
    Size chooseSize(CameraCharacteristics c){
        StreamConfigurationMap m=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] choices=m==null?null:m.getOutputSizes(SurfaceTexture.class);
        if(choices==null||choices.length==0)throw new IllegalStateException("No camera texture stream");
        Size best=choices[0];double cost=Double.POSITIVE_INFINITY;
        for(Size s:choices){
            if(s.getWidth()<640||s.getHeight()<480||s.getWidth()>1920)continue;
            long dt=m.getOutputMinFrameDuration(SurfaceTexture.class,s);
            double aspect=(double)s.getWidth()/s.getHeight();
            double score=Math.abs(Math.log((double)s.getWidth()/1280))+3*Math.abs(Math.log(aspect/(4.0/3)))+(dt>35000000L?3:0);
            if(score<cost){cost=score;best=s;}
        }
        return best;
    }
    void configure(CameraDevice d,String id,CameraCharacteristics logical,Size sz,float ratio,boolean wantPhysicalWide,
                   boolean realtime,boolean disableDistortion,boolean requestedWide,boolean withHands){
        try{
            CaptureRequest.Builder b=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(surface);
            List<Surface> targets=new ArrayList<>();targets.add(surface);
            if(withHands){
                StreamConfigurationMap map=logical.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size[] yy=map==null?null:map.getOutputSizes(ImageFormat.YUV_420_888);
                Size best=null;double cost=Double.MAX_VALUE;
                if(yy!=null)for(Size size:yy){
                    double zoomAspect=(double)sz.getWidth()/sz.getHeight();
                    if(size.getWidth()>640||size.getWidth()<240||Math.abs((double)size.getWidth()/size.getHeight()-zoomAspect)>.025)continue;
                    double score=Math.abs(size.getWidth()-320);
                    if(score<cost){cost=score;best=size;}
                }
                if(best!=null){
                    handReader=ImageReader.newInstance(best.getWidth(),best.getHeight(),ImageFormat.YUV_420_888,3);
                    handReader.setOnImageAvailableListener(hands::frames,hands.worker);
                    Surface output=handReader.getSurface();targets.add(output);b.addTarget(output);
                    handStatus="";
                }else{
                    handStatus=" • no matching hand stream";
                    hands.handStreamFailed=true;
                }
            }
            final boolean usingHands=targets.size()>1;
            if(Build.VERSION.SDK_INT>=30&&logical.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)!=null)
                b.set(CaptureRequest.CONTROL_ZOOM_RATIO,ratio);
            // Keep the Camera2 stream in its native sensor orientation; orient it once in GLES.
            if(Build.VERSION.SDK_INT>=31&&has(logical.get(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES),
                    CaptureRequest.SCALER_ROTATE_AND_CROP_NONE))
                b.set(CaptureRequest.SCALER_ROTATE_AND_CROP,CaptureRequest.SCALER_ROTATE_AND_CROP_NONE);
            Range<Integer>[] ranges=logical.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            Range<Integer> fps=null;
            if(ranges!=null)for(Range<Integer> r:ranges)if(r.getUpper()==30&&(fps==null||r.getLower()>fps.getLower()))fps=r;
            if(fps!=null)b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,fps);
            if(disableDistortion)b.set(CaptureRequest.DISTORTION_CORRECTION_MODE,CaptureRequest.DISTORTION_CORRECTION_MODE_OFF);
            if(has(logical.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES),0))
                b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
            if(has(logical.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION),0))
                b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
            d.createCaptureSession(targets,new CameraCaptureSession.StateCallback(){
                public void onConfigured(CameraCaptureSession s){
                    if(stopped){s.close();return;}
                    session=s;
                    try{s.setRepeatingRequest(b.build(),new CameraCaptureSession.CaptureCallback(){
                        String last=null;
                        boolean lastOff;
                        public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest rq,TotalCaptureResult r){
                            if(stopped)return;
                            try{
                                Long ts=r.get(CaptureResult.SENSOR_TIMESTAMP);
                                Long exp=r.get(CaptureResult.SENSOR_EXPOSURE_TIME),skew=r.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
                                if(ts!=null){
                                    long mid=ts+(exp==null?0:exp/2)+(skew==null?0:skew/2);
                                    centeredTimes.put(ts,mid);
                                    while(centeredTimes.size()>48)centeredTimes.pollFirstEntry();
                                }
                                String active=r.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
                                Integer distortion=r.get(CaptureResult.DISTORTION_CORRECTION_MODE);
                                boolean raw=distortion==null?disableDistortion:distortion==CaptureResult.DISTORTION_CORRECTION_MODE_OFF;
                                String key=active==null?id:active;
                                if(!Objects.equals(last,key)||lastOff!=raw){
                                    last=key;lastOff=raw;
                                    String paramId=active==null?info.id:active;
                                    boolean wide=active==null?wantPhysicalWide
                                        :equivalent(manager.getCameraCharacteristics(active))<21;
                                    info=geometry(paramId,logical,sz,realtime,wide,raw);
                                    note=(active==null?(wide?"Ultrawide requested; lens ID unreported":"Main requested")
                                        :(wide?"Ultrawide":"Main")+" lens "+active)
                                        +(requestedWide&&!wide?" (ultrawide not active)":"")+" • "+sz.getWidth()+"×"+sz.getHeight()
                                        +(realtime?" • synchronized sensor clock":" • camera clock unknown")+handStatus;
                                }
                            }catch(Exception ex){note="Camera metadata: "+safe(ex);}
                        }
                    },handler);}catch(Exception e){
                        if(usingHands){s.close();disableHandStream();configure(d,id,logical,sz,ratio,wantPhysicalWide,realtime,disableDistortion,requestedWide,false);}
                        else note="Repeating camera: "+safe(e);
                    }
                }
                public void onConfigureFailed(CameraCaptureSession s){
                    s.close();
                    if(usingHands&&!stopped){disableHandStream();configure(d,id,logical,sz,ratio,wantPhysicalWide,realtime,disableDistortion,requestedWide,false);}
                    else note="Camera refused the preview configuration";
                }
            },handler);
        }catch(Exception e){
            if(withHands&&!stopped){disableHandStream();configure(d,id,logical,sz,ratio,wantPhysicalWide,realtime,disableDistortion,requestedWide,false);}
            else note="Configure: "+safe(e);
        }
    }
    void disableHandStream(){
        if(handReader!=null){handReader.close();handReader=null;}
        handStatus=" • camera declined hand stream";
        if(hands!=null){hands.handStreamFailed=true;hands.note="Camera declined hand stream • trying texture";}
    }
    Info geometry(String camera,CameraCharacteristics logical,Size size,boolean realtime,boolean wide,boolean raw)throws Exception{
        CameraCharacteristics c;
        try{c=manager.getCameraCharacteristics(camera);}catch(Exception e){c=logical;}
        Rect pre=c.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
        Rect active=raw?pre:c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(active==null)active=c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(active==null)throw new IllegalStateException("Missing camera active area");
        float w=size.getWidth(),h=size.getHeight();
        float scale=Math.max(w/active.width(),h/active.height());
        float[] f=c.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION);
        float[] focal;
        if(f!=null&&f.length>=4&&f[0]>0&&f[1]>0){
            float cropX=(active.width()-w/scale)*.5f,cropY=(active.height()-h/scale)*.5f;
            float offX=pre==null?0:active.left-pre.left,offY=pre==null?0:active.top-pre.top;
            focal=new float[]{f[0]*scale/w,f[1]*scale/h,(f[2]-offX-cropX)*scale/w,(f[3]-offY-cropY)*scale/h};
        }else{
            float[] fl=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            SizeF mm=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            float fx=mm!=null&&fl!=null&&fl.length>0?fl[0]*active.width()/mm.getWidth()*scale:scale*active.width()*(wide?.44f:.67f);
            focal=new float[]{fx/w,fx/h,.5f,.5f};
        }
        float[] d=raw?c.get(CameraCharacteristics.LENS_DISTORTION):null;
        // The SurfaceTexture is a logical camera output; use its orientation. The active physical
        // camera is still authoritative for focal length and principal point.
        Integer angle=logical.get(CameraCharacteristics.SENSOR_ORIENTATION);
        if(angle==null)angle=c.get(CameraCharacteristics.SENSOR_ORIENTATION);
        return new Info(focal,d==null?new float[5]:Arrays.copyOf(d,5),angle==null?90:angle,
            size.getWidth(),size.getHeight(),realtime,wide,camera);
    }
    long frameMid(long t){Long v=centeredTimes.get(t);return v==null?t:v;}
    void stop(){
        stopped=true;
        handler.post(()->{if(session!=null)session.close();if(device!=null)device.close();if(surface!=null)surface.release();if(handReader!=null)handReader.close();thread.quitSafely();});
    }
    static String safe(Exception e){return e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
}

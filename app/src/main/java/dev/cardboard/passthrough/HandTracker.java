package dev.cardboard.passthrough;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

final class HandTracker {
    final HandlerThread thread=new HandlerThread("Hand inference",android.os.Process.THREAD_PRIORITY_LESS_FAVORABLE);
    final Handler worker;
    final Context context;
    final AtomicBoolean gpuBusy=new AtomicBoolean();
    final long started=SystemClock.elapsedRealtimeNanos();
    volatile Sample sample;
    volatile String note="Loading hand model";
    volatile boolean stopped,ready,forceTexture,handStreamFailed;
    volatile int rotation;
    volatile long goodYuv,lastInput;
    HandLandmarker model;
    long lastMs,stat;
    int measured,serial;
    float fps;
    static final class Sample {
        final float x,y,tipX,tipY,ratio,palmWidth,tipZ,jointZ;
        final float[] joints;
        final long sensor,arrived;
        final int serial;
        Sample(float x,float y,float tipX,float tipY,float ratio,float palmWidth,float tipZ,float jointZ,float[] joints,long sensor,long arrived,int serial){
            this.x=x;this.y=y;this.tipX=tipX;this.tipY=tipY;this.ratio=ratio;this.palmWidth=palmWidth;this.tipZ=tipZ;this.jointZ=jointZ;this.joints=joints;
            this.sensor=sensor;this.arrived=arrived;this.serial=serial;
        }
    }
    HandTracker(Context c,boolean forceTexture){
        this.forceTexture=forceTexture;
        context=c.getApplicationContext();thread.start();worker=new Handler(thread.getLooper());
        worker.post(()->{
            try{
                var opts=HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                    .setNumHands(1).setRunningMode(RunningMode.VIDEO).setMinHandDetectionConfidence(.40f)
                    .setMinHandPresenceConfidence(.40f).setMinTrackingConfidence(.45f).build();
                model=HandLandmarker.createFromOptions(context,opts);ready=true;note="Model ready • waiting for frames";
            }catch(Exception | LinkageError e){note="Model failed: "+e.getClass().getSimpleName();}
        });
    }
    boolean wantsTexture(long now){
        return ready&&!stopped&&(forceTexture||handStreamFailed||now-started>1500000000L&&now-goodYuv>850000000L);
    }
    void submitTexture(int[] pixels,int w,int h,long sensor,long time){
        if(!worker.post(()->{
            try{if(!stopped)infer(pixels,w,h,sensor,time,"Texture");}
            finally{gpuBusy.set(false);}
        }))gpuBusy.set(false);
    }
    void frames(ImageReader r){
        try(Image im=r.acquireLatestImage()){
            if(im==null||stopped||!ready||forceTexture)return;
            long time=SystemClock.elapsedRealtimeNanos(),stamp=im.getTimestamp();
            if(time-lastInput<45000000L)return;
            int w=im.getWidth(),h=im.getHeight();
            Image.Plane[] plane=im.getPlanes();
            ByteBuffer y=plane[0].getBuffer(),u=plane[1].getBuffer(),v=plane[2].getBuffer();
            int sy=plane[0].getRowStride(),su=plane[1].getRowStride(),sv=plane[2].getRowStride();
            int py=plane[0].getPixelStride(),pu=plane[1].getPixelStride(),pv=plane[2].getPixelStride();
            int lo=255,hi=0,samples=0,green=0;
            int[] out=new int[w*h];
            for(int j=0;j<h;j++)for(int i=0;i<w;i++){
                int level=y.get(j*sy+i*py)&255,l=298*Math.max(0,level-16);
                int a=(u.get((j/2)*su+(i/2)*pu)&255)-128,b=(v.get((j/2)*sv+(i/2)*pv)&255)-128;
                int red=clamp((l+409*b+128)>>8),g=clamp((l-100*a-208*b+128)>>8),blue=clamp((l+516*a+128)>>8);
                out[j*w+i]=0xff000000|(red<<16)|(g<<8)|blue;
                if((j&15)==0&&(i&15)==0){lo=Math.min(lo,level);hi=Math.max(hi,level);samples++;if(g-red>48&&g-blue>48)green++;}
            }
            if(hi-lo<7||green*10>samples*9){note="Hand stream flat • trying preview texture";return;}
            goodYuv=time;
            infer(out,w,h,stamp,time,"YUV");
        }catch(Exception ex){if(!stopped){sample=null;note="YUV failed: "+ex.getClass().getSimpleName()+" • trying texture";goodYuv=0;}}
    }
    void infer(int[] out,int w,int h,long sensor,long time,String origin){
        long timestamp=Math.max(lastMs+1,time/1000000L);lastMs=timestamp;lastInput=time;
        int angle=Math.floorMod(rotation,360);
        Bitmap raw=Bitmap.createBitmap(out,w,h,Bitmap.Config.ARGB_8888);
        Bitmap upright=raw;
        if(angle!=0){Matrix m=new Matrix();m.postRotate(angle);upright=Bitmap.createBitmap(raw,0,0,w,h,m,false);}
        MPImage input=new BitmapImageBuilder(upright).build();
        try{
            var result=model.detectForVideo(input,timestamp);
            var hands=result.landmarks();
            if(hands.isEmpty())sample=null;
            else{
                var l=hands.get(0);float[] j=new float[42];
                for(int i=0;i<21;i++){
                    var a=l.get(i);
                    PointerLogic.unrotate(a.x(),a.y(),angle,j,i*2);
                }
                float span=(float)Math.hypot((j[10]-j[34])*w,(j[11]-j[35])*h);
                float gap=(float)Math.hypot((j[8]-j[16])*w,(j[9]-j[17])*h);
                if(span>=6){
                    float tipX=j[16],tipY=j[17],gain=.55f;
                    sample=new Sample(tipX+gain*(tipX-j[12]),tipY+gain*(tipY-j[13]),tipX,tipY,gap/span,span/w,l.get(8).z()*upright.getWidth()/w,l.get(6).z()*upright.getWidth()/w,j,sensor,time,++serial);
                }else sample=null;
            }
            if(stat==0)stat=time;
            measured++;
            if(time-stat>=1000000000L){fps=(float)(measured*1e9/(time-stat));measured=0;stat=time;}
            note=String.format(Locale.US,"%s • %s • %.0f Hz",sample!=null?"Hand tracked":"Show your palm",origin,fps);
        }catch(Exception e){sample=null;note="Inference failed: "+e.getClass().getSimpleName();}
        finally{input.close();if(upright!=raw)upright.recycle();raw.recycle();}
    }
    static int clamp(int v){return Math.max(0,Math.min(255,v));}
    void stop(){
        stopped=true;sample=null;
        worker.post(()->{if(model!=null){model.close();model=null;}thread.quitSafely();});
    }
}

package dev.cardboard.passthrough;
import android.content.Context;
import android.graphics.Bitmap;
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

final class HandTracker {
    final HandlerThread thread=new HandlerThread("Hand inference",android.os.Process.THREAD_PRIORITY_BACKGROUND);
    final Handler worker;
    final Context context;
    volatile Sample sample;
    volatile String note="Starting hand model…";
    volatile boolean stopped;
    HandLandmarker model;
    long lastMs,stat;
    int measured;
    float aspect=1.333f;
    static final class Sample {
        final float x,y,tipX,tipY,ratio;
        final long sensor,arrived;
        final int serial;
        Sample(float x,float y,float tipX,float tipY,float ratio,long sensor,long arrived,int serial){
            this.x=x;this.y=y;this.tipX=tipX;this.tipY=tipY;this.ratio=ratio;this.sensor=sensor;this.arrived=arrived;this.serial=serial;
        }
    }
    int serial;
    HandTracker(Context c){
        context=c.getApplicationContext();thread.start();worker=new Handler(thread.getLooper());
        worker.post(()->{
            try{
                var opts=HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
                    .setNumHands(1).setRunningMode(RunningMode.VIDEO).setMinHandDetectionConfidence(.50f)
                    .setMinHandPresenceConfidence(.50f).setMinTrackingConfidence(.50f).build();
                model=HandLandmarker.createFromOptions(context,opts);note="Hand model ready";
            }catch(Exception | LinkageError e){note="Hand model couldn't load: "+e.getClass().getSimpleName();}
        });
    }
    void frames(ImageReader r){
        try(Image im=r.acquireLatestImage()){
            if(im==null||stopped||model==null)return;
            long arriving=SystemClock.elapsedRealtimeNanos(),stamp=im.getTimestamp(),timestamp=stamp/1000000L;
            if(timestamp<=lastMs||timestamp-lastMs<47)return;
            lastMs=timestamp;
            int w=im.getWidth(),h=im.getHeight();
            Image.Plane[] plane=im.getPlanes();
            ByteBuffer y=plane[0].getBuffer(),u=plane[1].getBuffer(),v=plane[2].getBuffer();
            int sy=plane[0].getRowStride(),su=plane[1].getRowStride(),sv=plane[2].getRowStride();
            int py=plane[0].getPixelStride(),pu=plane[1].getPixelStride(),pv=plane[2].getPixelStride();
            int[] out=new int[w*h];
            for(int j=0;j<h;j++)for(int i=0;i<w;i++){
                int l=298*Math.max(0,(y.get(j*sy+i*py)&255)-16);
                int a=(u.get((j/2)*su+(i/2)*pu)&255)-128,b=(v.get((j/2)*sv+(i/2)*pv)&255)-128;
                out[j*w+i]=0xff000000|(clamp((l+409*b+128)>>8)<<16)|(clamp((l-100*a-208*b+128)>>8)<<8)|clamp((l+516*a+128)>>8);
            }
            Bitmap bitmap=Bitmap.createBitmap(out,w,h,Bitmap.Config.ARGB_8888);
            MPImage input=new BitmapImageBuilder(bitmap).build();
            try{
                var result=model.detectForVideo(input,timestamp);
                var hands=result.landmarks();
                if(hands.isEmpty())sample=null;
                else {
                    var l=hands.get(0);
                    var tip=l.get(8);var joint=l.get(6);var thumb=l.get(4);var a=l.get(5);var b=l.get(17);
                    float span=(float)Math.hypot((a.x()-b.x())*w,(a.y()-b.y())*h);
                    float gap=(float)Math.hypot((thumb.x()-tip.x())*w,(thumb.y()-tip.y())*h);
                    if(span>=8){
                        float gain=.55f;
                        sample=new Sample(tip.x()+gain*(tip.x()-joint.x()),tip.y()+gain*(tip.y()-joint.y()),
                            tip.x(),tip.y(),gap/span,stamp,arriving,++serial);
                    }else sample=null;
                }
                if(stat==0)stat=arriving;
                measured++;
                if(arriving-stat>=1000000000L){note=String.format(Locale.US,"Hands %.0f inference FPS",measured*1e9/(arriving-stat));measured=0;stat=arriving;}
            }finally{input.close();bitmap.recycle();}
        }catch(Exception ex){if(!stopped){sample=null;note="Hand tracking: "+ex.getClass().getSimpleName();}}
    }
    static int clamp(int v){return Math.max(0,Math.min(255,v));}
    void stop(){
        stopped=true;sample=null;
        worker.post(()->{if(model!=null){model.close();model=null;}thread.quitSafely();});
    }
}

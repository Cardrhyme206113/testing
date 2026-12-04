package dev.cardboard.passthrough;

import android.app.*;
import android.content.Context;
import android.graphics.*;
import android.opengl.*;
import android.os.*;
import android.view.Surface;
import java.io.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class HandSmoke extends Instrumentation {
    final StringBuilder output=new StringBuilder();
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    void ok(boolean b,String message){
        if(!b)throw new AssertionError(message);
        output.append("\nPASS ").append(message);
        android.util.Log.i("HandSmoke",message);
    }
    void spin(BooleanSupplier ready,long ms,String reason)throws Exception{
        long end=SystemClock.elapsedRealtime()+ms;
        while(!ready.getAsBoolean()&&SystemClock.elapsedRealtime()<end)Thread.sleep(25);
        if(!ready.getAsBoolean())throw new AssertionError(reason);
    }
    Bitmap asset(String name)throws IOException{
        try(InputStream stream=getContext().getAssets().open(name)){
            Bitmap bitmap=BitmapFactory.decodeStream(stream);
            if(bitmap==null)throw new IOException(name);
            float k=Math.min(1,320f/Math.max(bitmap.getWidth(),bitmap.getHeight()));
            if(k<1){
                Bitmap small=Bitmap.createScaledBitmap(bitmap,Math.round(bitmap.getWidth()*k),Math.round(bitmap.getHeight()*k),true);
                bitmap.recycle();return small;
            }
            return bitmap;
        }
    }
    HandTracker.Sample run(HandTracker tracker,Bitmap b,int angle)throws Exception{
        tracker.rotation=angle;
        int w=b.getWidth(),h=b.getHeight();int[] rgb=new int[w*h];
        b.getPixels(rgb,0,w,0,0,w,h);
        long now=SystemClock.elapsedRealtimeNanos();
        tracker.gpuBusy.set(true);tracker.submitTexture(rgb,w,h,now,now);
        spin(()->!tracker.gpuBusy.get(),12000,"Hand inference worker stalled");
        return tracker.sample;
    }
    void textureCheck(HandTracker tracker,Bitmap hand)throws Exception{
        EGLDisplay display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version=new int[2];
        ok(EGL14.eglInitialize(display,version,0,version,1),"Android EGL starts");
        EGLConfig[] chosen=new EGLConfig[1];int[] size=new int[1];
        ok(EGL14.eglChooseConfig(display,new int[]{EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_NONE},0,chosen,0,1,size,0)&&size[0]>0,"Android GLES2 config");
        EGLContext context=EGL14.eglCreateContext(display,chosen[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
        EGLSurface output=EGL14.eglCreatePbufferSurface(display,chosen[0],new int[]{EGL14.EGL_WIDTH,320,EGL14.EGL_HEIGHT,240,EGL14.EGL_NONE},0);
        ok(EGL14.eglMakeCurrent(display,output,output,context),"Android GLES2 context current");
        int[] tex=new int[1];GLES20.glGenTextures(1,tex,0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,tex[0]);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
        SurfaceTexture src=new SurfaceTexture(tex[0]);
        src.setDefaultBufferSize(hand.getWidth(),hand.getHeight());
        Surface producer=new Surface(src);
        HandTexture fallback=new HandTexture();
        try{
            Canvas c=producer.lockCanvas(null);
            c.drawBitmap(hand,null,new Rect(0,0,c.getWidth(),c.getHeight()),new Paint(Paint.FILTER_BITMAP_FLAG));
            producer.unlockCanvasAndPost(c);
            long start=SystemClock.elapsedRealtime();
            do{src.updateTexImage();if(src.getTimestamp()!=0)break;Thread.sleep(20);}while(SystemClock.elapsedRealtime()-start<2000);
            float[] transform=new float[16];src.getTransformMatrix(transform);
            long t=src.getTimestamp();
            ok(t!=0,"A real image reaches the same external texture type as the camera");
            tracker.rotation=0;tracker.sample=null;
            CameraPipe.Info meta=new CameraPipe.Info(new float[]{.4f,.55f,.5f,.5f},new float[5],0,hand.getWidth(),hand.getHeight(),false,true,"smoke");
            fallback.copy(tracker,meta,tex[0],transform,t,SystemClock.elapsedRealtimeNanos(),320,240);
            spin(()->!tracker.gpuBusy.get(),12000,"Preview readback inference stalled");
            ok(tracker.sample!=null&&tracker.sample.joints.length==42,"Real hand detected through production GLES readback path");
            ok(GLES20.glGetError()==GLES20.GL_NO_ERROR,"Texture fallback leaves GLES error-free");
        }finally{
            fallback.release();producer.release();src.release();
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display,output);EGL14.eglDestroyContext(display,context);EGL14.eglTerminate(display);
        }
    }
    @Override public void onStart(){
        HandTracker tracker=null;Bundle result=new Bundle();
        try{
            tracker=new HandTracker(getTargetContext(),true);
            final HandTracker worker=tracker;
            spin(()->worker.ready||worker.note.startsWith("Model failed"),12000,"Model startup timed out");
            ok(worker.ready,"APK's packaged native MediaPipe model loads: "+worker.note);
            Bitmap pointing=asset("pointing_up.jpg"),thumb=asset("thumb_up.jpg");
            HandTracker.Sample p=run(worker,pointing,0);
            ok(p!=null&&p.joints.length==42,"Pointing photo yields 21 landmarks");
            ok(p.tipX>=0&&p.tipX<=1&&p.tipY>=0&&p.tipY<=1&&p.ratio>.48f,"Open pointing hand provides image coordinates and does not start a pinch");
            HandTracker.Sample q=run(worker,thumb,0);
            ok(q!=null&&q.joints.length==42,"Second hand photo yields 21 landmarks");
            android.graphics.Matrix m=new android.graphics.Matrix();m.postRotate(-90);
            Bitmap rotated=Bitmap.createBitmap(pointing,0,0,pointing.getWidth(),pointing.getHeight(),m,false);
            HandTracker.Sample r=run(worker,rotated,90);
            ok(r!=null,"Sideways image detects after the app rotates it upright");
            float[] expected=new float[2];PointerLogic.unrotate(p.tipX,p.tipY,90,expected,0);
            ok(Math.hypot(expected[0]-r.tipX,expected[1]-r.tipY)<.09,"Detected fingertip maps back to sideways camera coordinates");
            Bitmap empty=Bitmap.createBitmap(320,240,Bitmap.Config.ARGB_8888);
            empty.eraseColor(0xff557780);
            HandTracker.Sample blank=run(worker,empty,0);
            if(blank!=null)blank=run(worker,empty,0);
            ok(blank==null,"No-hand image clears previous tracking");
            textureCheck(worker,pointing);
            empty.recycle();rotated.recycle();thumb.recycle();pointing.recycle();
            result.putString("stream",output+"\nHAND_SMOKE_PASS\n");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable t){
            result.putString("stream",output+"\nHAND_SMOKE_FAIL "+android.util.Log.getStackTraceString(t)+"\n");
            finish(Activity.RESULT_CANCELED,result);
        }finally{if(tracker!=null)tracker.stop();}
    }
}

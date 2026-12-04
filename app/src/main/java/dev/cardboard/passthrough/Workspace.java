package dev.cardboard.passthrough;
import android.graphics.SurfaceTexture;
import android.view.MotionEvent;
import java.util.Arrays;

final class Workspace {
    final MainActivity activity;
    final DirectTouch touch=new DirectTouch();
    volatile BrowserPane browser;
    volatile boolean panel,dead,calibrationRequested;
    volatile String calibrationStatus="";
    float[] follow,paneMatrix=Calibration.ID;
    float yaw,pitch,scale=1,grabScale,grabSpan;
    float grabYaw,grabPitch,downX,downY,webX,webY;
    float pointX,pointY;
    boolean shown,contactOnDock,depthReady;
    float smoothedDepth,depthScale;
    final float[] calibration=new float[7];
    int calibrationCount,serial=-1,activeArea,dockTarget;
    long calibrationUntil,lastDraw;
    Workspace(MainActivity a){activity=a;depthScale=a.prefs.getFloat("touch-depth-scale",1f);}
    void attach(SurfaceTexture tex){activity.ui.post(()->{if(!dead)browser=new BrowserPane(activity,tex);});}
    void close(){
        dead=true;BrowserPane b=browser;if(b!=null)b.close();browser=null;
    }
    void requestCalibration(){calibrationRequested=true;}
    void calibrate(float estimated,long now){
        if(calibrationUntil==0)return;
        if(now>calibrationUntil){calibrationUntil=0;calibrationStatus="Calibration expired • try again";return;}
        if(estimated<.15f||estimated>.85f)return;
        calibration[calibrationCount++]=estimated;
        if(calibrationCount<calibration.length){calibrationStatus="Hold at 40 cm • "+calibrationCount+"/"+calibration.length;return;}
        Arrays.sort(calibration);
        float mid=calibration[calibration.length/2];
        if(calibration[calibration.length-1]-calibration[0]>.065f){
            calibrationCount=0;calibrationStatus="Hold the finger still at 40 cm";return;
        }
        depthScale=HandRay.clamp(.40f/mid,.57f,1.75f);
        activity.prefs.edit().putFloat("touch-depth-scale",depthScale).apply();
        calibrationUntil=0;depthReady=false;calibrationStatus="40 cm touch calibrated";
    }
    static float[] apply(float[] a,float x,float y,float z){
        return new float[]{a[0]*x+a[3]*y+a[6]*z,a[1]*x+a[4]*y+a[7]*z,a[2]*x+a[5]*y+a[8]*z};
    }
    static float[] rotate(float yaw,float pitch){
        float y=(float)Math.toRadians(-yaw),p=(float)Math.toRadians(pitch);
        float a=(float)Math.cos(y),b=(float)Math.sin(y),c=(float)Math.cos(p),d=(float)Math.sin(p);
        return Calibration.mul(new float[]{a,0,-b,0,1,0,b,0,a},new float[]{1,0,0,0,c,d,0,-d,c});
    }
    void update(float[] latest,int display,HandTracker.Sample s,float[] handToNow,float[] focal,float fit,DepthEngine.Frame scene,long now){
        float dt=lastDraw==0?.016f:Math.min(.06f,(now-lastDraw)/1e9f);lastDraw=now;
        if(calibrationRequested){
            calibrationRequested=false;calibrationCount=0;calibrationUntil=now+8000000000L;
            calibrationStatus="Hold one fingertip 40 cm away";
            loseContact();
        }
        if(calibrationUntil!=0&&now>calibrationUntil){calibrationUntil=0;calibrationStatus="Calibration expired • try again";}
        float[] relative=Calibration.ID;
        if(latest!=null){
            if(follow==null)follow=latest.clone();
            if(!touch.active)follow=Calibration.interp(follow,latest,HandRay.followFactor(follow,latest,dt));
            relative=Calibration.viewToFrame(display,display,Calibration.matrix(follow),Calibration.matrix(latest));
        }
        paneMatrix=Calibration.mul(Calibration.transpose(rotate(yaw,pitch)),relative);
        if(s==null||focal==null||now-s.arrived>360000000L){loseContact();return;}
        if(s.serial==serial)return;
        serial=s.serial;
        float[] ray=apply(handToNow,(s.tipX-focal[2])/focal[0],(focal[3]-s.tipY)/focal[1],-1);
        if(ray[2]>=-.2f||s.tipX<.02f||s.tipX>.98f||s.tipY<.02f||s.tipY>.98f){loseContact();return;}
        float wrist=HandRay.distance(s.palmWidth/focal[0]);
        float raw=HandRay.clamp(wrist*(1+s.tipZ/focal[0]),.155f,.92f);
        if(!Float.isFinite(raw)){loseContact();return;}
        if(calibrationUntil!=0){calibrate(raw,now);return;}
        float depth=raw*depthScale;
        if(scene!=null&&Math.abs(scene.sensor-s.sensor)<140000000L){
            // Tap depth only if a local patch and the detected palm agree; treat it as a
            // small correction, not a new contact sensor.
            float tip=scene.at(s.tipX,s.tipY),palm=scene.at(s.joints[18],s.joints[19]);
            depth=DepthFusion.touch(depth,wrist*depthScale,tip,palm);
        }
        if(!depthReady){smoothedDepth=depth;depthReady=true;}
        else smoothedDepth+=.54f*(depth-smoothedDepth);
        float tx=ray[0]/(-ray[2]*fit),ty=ray[1]/(-ray[2]*fit);
        float[] tip=apply(paneMatrix,tx*smoothedDepth,ty*smoothedDepth,-smoothedDepth);
        float z=-tip[2];
        float x=tip[0]/DirectTouch.SURFACE,y=tip[1]/DirectTouch.SURFACE;
        float dx=tip[0]/DirectTouch.DOCK,dy=tip[1]/DirectTouch.DOCK;
        int area=DirectTouch.region(panel,scale,x,y,dx,dy);
        int event=touch.update(z,area);
        if(event==DirectTouch.DOWN){
            activeArea=area;downX=dx;downY=dy;dockTarget=DirectTouch.dockButton(dx);
            if(area==DirectTouch.WEB){
                webX=(x/scale+.43f)/.86f;webY=(.29f-y/scale)/.57f;
                sendTouch(MotionEvent.ACTION_DOWN,webX,webY);
            }else if(area==DirectTouch.DRAG){
                float[] d=apply(relative,tx,ty,-1);
                grabYaw=azimuth(d)-yaw;grabPitch=elevation(d)-pitch;
            }else if(area==DirectTouch.RESIZE){
                grabScale=scale;grabSpan=Math.max(.15f,x);
            }
        }else if(event==DirectTouch.MOVE){
            if(activeArea==DirectTouch.WEB){
                webX=HandRay.clamp((x/scale+.43f)/.86f,-.2f,1.2f);
                webY=HandRay.clamp((.29f-y/scale)/.57f,-.2f,1.2f);
                sendTouch(MotionEvent.ACTION_MOVE,webX,webY);
            }else if(activeArea==DirectTouch.DRAG){
                float[] d=apply(relative,tx,ty,-1);
                yaw=HandRay.clamp(azimuth(d)-grabYaw,-45,45);
                pitch=HandRay.clamp(elevation(d)-grabPitch,-26,26);
                paneMatrix=Calibration.mul(Calibration.transpose(rotate(yaw,pitch)),relative);
                // Keep the touch marker attached to the new pane position in the same frame.
                tip=apply(paneMatrix,tx*smoothedDepth,ty*smoothedDepth,-smoothedDepth);
                x=tip[0]/DirectTouch.SURFACE;y=tip[1]/DirectTouch.SURFACE;
            }else if(activeArea==DirectTouch.RESIZE)scale=HandRay.clamp(grabScale*x/grabSpan,.62f,1.20f);
        }else if(event==DirectTouch.UP){
            if(activeArea==DirectTouch.WEB)sendTouch(MotionEvent.ACTION_UP,webX,webY);
            else if(activeArea==DirectTouch.DOCK_TARGET&&Math.hypot(dx-downX,dy-downY)<.09f)button(dockTarget);
            else if(activeArea==DirectTouch.LAUNCH&&Math.hypot(dx-downX,dy-downY)<.14f)button(1);
            activeArea=DirectTouch.OUTSIDE;
        }else if(event==DirectTouch.CANCEL){
            if(activeArea==DirectTouch.WEB)sendTouch(MotionEvent.ACTION_CANCEL,webX,webY);
            activeArea=DirectTouch.OUTSIDE;
        }
        shown=touch.active;contactOnDock=activeArea==DirectTouch.DOCK_TARGET;
        pointX=contactOnDock?dx:x;pointY=contactOnDock?dy:y;
    }
    static float azimuth(float[] r){return (float)Math.toDegrees(Math.atan2(r[0],-r[2]));}
    static float elevation(float[] r){return (float)Math.toDegrees(Math.atan2(r[1],-r[2]));}
    void loseContact(){
        if(touch.lost()==DirectTouch.CANCEL&&activeArea==DirectTouch.WEB)sendTouch(MotionEvent.ACTION_CANCEL,webX,webY);
        activeArea=DirectTouch.OUTSIDE;shown=false;depthReady=false;
    }
    void sendTouch(int action,float x,float y){
        BrowserPane b=browser;
        if(b!=null&&!dead)activity.ui.post(()->{if(!dead)b.touch(action,x,y);});
    }
    void button(int button){
        BrowserPane b=browser;
        if(b!=null&&!dead)activity.ui.post(()->{
            if(dead)return;
            if(button==0){if(!panel)panel=b.start();b.back();}
            else if(button==1){if(!panel)panel=b.start();}
            else if(button==2){if(!panel)panel=b.start();if(panel)b.address();}
            else if(button==3)b.scroll(-1);
            else if(button==4)b.scroll(1);
        });
    }
}

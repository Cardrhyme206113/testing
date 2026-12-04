package dev.cardboard.passthrough;

import android.graphics.SurfaceTexture;

final class Workspace {
    final MainActivity activity;
    final PointerLogic cursor=new PointerLogic();
    volatile BrowserPane browser;
    volatile boolean panel,dead;
    float[] follow,paneMatrix=Calibration.ID;
    float yaw,pitch;
    float scale=1,grabScale,grabSpan;
    long lastDraw,lastAction;
    int serial=-1;
    boolean dragging,resizing,shown;
    float pointX,pointY,rayStartX,rayStartY,grabYaw,grabPitch,latchX,latchY;
    boolean latched;
    Workspace(MainActivity a){activity=a;}
    void attach(SurfaceTexture tex){
        activity.ui.post(()->{if(!dead)browser=new BrowserPane(activity,tex);});
    }
    void close(){
        dead=true;BrowserPane b=browser;if(b!=null)b.close();browser=null;
    }
    static float[] apply(float[] a,float x,float y,float z){
        return new float[]{a[0]*x+a[3]*y+a[6]*z,a[1]*x+a[4]*y+a[7]*z,a[2]*x+a[5]*y+a[8]*z};
    }
    static float[] rotate(float yaw,float pitch){
        float y=(float)Math.toRadians(-yaw),p=(float)Math.toRadians(pitch);
        float a=(float)Math.cos(y),b=(float)Math.sin(y),c=(float)Math.cos(p),d=(float)Math.sin(p);
        return Calibration.mul(new float[]{a,0,-b,0,1,0,b,0,a},new float[]{1,0,0,0,c,d,0,-d,c});
    }
    void update(float[] latest,int display,HandTracker.Sample s,float[] handToNow,float[] focal,float fit,long now){
        float dt=lastDraw==0?.016f:Math.min(.06f,(now-lastDraw)/1e9f);lastDraw=now;
        float[] relative=Calibration.ID;
        if(latest!=null){
            if(follow==null)follow=latest.clone();
            if(!dragging&&!resizing)follow=Calibration.interp(follow,latest,HandRay.followFactor(follow,latest,dt));
            relative=Calibration.viewToFrame(display,display,Calibration.matrix(follow),Calibration.matrix(latest));
        }
        paneMatrix=Calibration.mul(Calibration.transpose(rotate(yaw,pitch)),relative);
        if(s==null||focal==null||now-s.arrived>420000000L){
            shown=false;dragging=false;resizing=false;latched=false;cursor.reset();return;
        }
        float[] tip=apply(handToNow,(s.tipX-focal[2])/focal[0],(focal[3]-s.tipY)/focal[1],-1);
        float[] joint=apply(handToNow,(s.joints[12]-focal[2])/focal[0],(focal[3]-s.joints[13])/focal[1],-1);
        if(tip[2]>=-.1f||joint[2]>=-.1f){shown=false;return;}
        float tx=tip[0]/(-tip[2]*fit),ty=tip[1]/(-tip[2]*fit);
        float jx=joint[0]/(-joint[2]*fit),jy=joint[1]/(-joint[2]*fit);
        float dist=HandRay.distance(s.palmWidth/focal[0]);
        float[] aim=HandRay.aim(tx,ty,jx,jy,dist,s.tipZ/focal[0],s.jointZ/focal[0]);
        float hx=aim[0],hy=aim[1];
        if(s.serial!=serial){
            serial=s.serial;
            int before=cursor.state;
            int event=cursor.update(hx,hy,s.ratio);
            if(cursor.state==0)latched=false;
            if(event==2){dragging=false;resizing=false;}
            if(before==0&&cursor.state==1){
                float[] fixed=apply(paneMatrix,cursor.x,cursor.y,-1);
                latched=fixed[2]<-.2f;
                if(latched){latchX=fixed[0]/(-fixed[2]);latchY=fixed[1]/(-fixed[2]);}
            }
            if(dragging){
                float[] d=apply(relative,hx,hy,-1);
                yaw=PointerLogic.clamp((float)Math.toDegrees(Math.atan2(d[0],-d[2]))-grabYaw,-45,45);
                pitch=PointerLogic.clamp((float)Math.toDegrees(Math.atan2(d[1],-d[2]))-grabPitch,-26,26);
                paneMatrix=Calibration.mul(Calibration.transpose(rotate(yaw,pitch)),relative);
                cursor.x=hx;cursor.y=hy;
            }
            if(resizing){
                float[] v=apply(paneMatrix,hx,hy,-1);
                if(v[2]<-.2f)scale=PointerLogic.clamp(grabScale*(v[0]/(-v[2]))/grabSpan,.62f,1.20f);
                cursor.x=hx;cursor.y=hy;
            }
            if(event==1&&latched&&now-lastAction>200000000L){
                {
                    float x=latchX,y=latchY;
                    if(panel&&x/scale>.38f&&x/scale<.46f&&y/scale<-.225f&&y/scale>-.31f){
                        grabScale=scale;grabSpan=Math.max(.15f,x);resizing=true;
                    }else if(panel&&x/scale>-.43f&&x/scale<.43f&&y/scale>.29f&&y/scale<.37f){
                        float[] d=apply(relative,hx,hy,-1);
                        grabYaw=(float)Math.toDegrees(Math.atan2(d[0],-d[2]))-yaw;
                        grabPitch=(float)Math.toDegrees(Math.atan2(d[1],-d[2]))-pitch;dragging=true;
                    }else action(x,y);
                    lastAction=now;
                }
            }
        }
        float[] hit=apply(paneMatrix,cursor.x,cursor.y,-1);
        float[] start=apply(paneMatrix,tx,ty,-1);
        shown=hit[2]<-.1f;
        if(shown){
            pointX=latched&&!dragging&&!resizing?latchX:hit[0]/(-hit[2]);pointY=latched&&!dragging&&!resizing?latchY:hit[1]/(-hit[2]);
            rayStartX=start[0]/Math.max(.1f,-start[2]);rayStartY=start[1]/Math.max(.1f,-start[2]);
        }
    }
    void action(float x,float y){
        final BrowserPane b=browser;if(b==null||dead)return;
        activity.ui.post(()->{
            if(dead)return;
            if(y<-.31f&&y>-.44f&&x>-.30f&&x<.30f){
                if(x<-.18f){if(!panel)panel=b.start();b.back();}
                else if(x<-.05f){if(!panel)panel=b.start();}
                else if(x<.07f){if(!panel)panel=b.start();if(panel)b.address();}
                else if(x<.18f)b.scroll(-1);
                else b.scroll(1);
            }else if(!panel&&Math.abs(x)<.30f&&Math.abs(y)<.15f)panel=b.start();
            else if(panel&&x/scale>=-.43f&&x/scale<=.43f&&y/scale>=-.28f&&y/scale<=.29f)
                b.tap((x/scale+.43f)/.86f,(.29f-y/scale)/.57f);
        });
    }
}

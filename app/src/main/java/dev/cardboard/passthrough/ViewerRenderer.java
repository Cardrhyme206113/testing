package dev.cardboard.passthrough;

import android.graphics.SurfaceTexture;
import android.opengl.*;
import android.os.SystemClock;
import java.nio.*;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

final class ViewerRenderer implements GLSurfaceView.Renderer {
    static final String VS="attribute vec2 pos; varying highp vec2 panel; void main(){panel=pos*.5+.5;gl_Position=vec4(pos,0.0,1.0);}";
    static final String FS="""
        #extension GL_OES_EGL_image_external : require
        precision highp float;
        varying vec2 panel;
        uniform samplerExternalOES video;
        uniform mat4 textureMatrix;
        uniform mat3 rotation;
        uniform vec4 optics;
        uniform vec4 viewerMax;
        uniform vec4 lensA;
        uniform vec2 lensB;
        uniform vec4 cam;
        uniform vec4 camD;
        uniform float camD4;
        uniform float lensDistance;
        uniform vec2 eyeVerticalAndSpacing;
        uniform vec2 portal;
        uniform float fitScale;
        uniform float fill;
        uniform float mode;
        void main(){
            bool right=panel.x>=.5;
            float eyeX=.5*(optics.x+(right?eyeVerticalAndSpacing.y:-eyeVerticalAndSpacing.y));
            vec2 p=(panel*optics.xy-vec2(eyeX,eyeVerticalAndSpacing.x))/lensDistance;
            float r=dot(p,p);
            float gain=1.0+r*(lensA.x+r*(lensA.y+r*(lensA.z+r*(lensA.w+r*(lensB.x+r*lensB.y)))));
            vec2 ray=p*gain;
            vec2 lo=vec2(right?viewerMax.y:viewerMax.x,viewerMax.z);
            vec2 hi=vec2(right?viewerMax.x:viewerMax.y,viewerMax.w);
            float vis=min(min(ray.x+lo.x,hi.x-ray.x),min(ray.y+lo.y,hi.y-ray.y));
            if(mode>1.5){
                vec2 g=abs(fract(ray*5.0+.5)-.5);
                float line=1.0-smoothstep(.009,.027,min(g.x,g.y));
                float cross=1.0-smoothstep(.003,.012,min(abs(ray.x),abs(ray.y)));
                float ring=1.0-smoothstep(.004,.014,abs(length(ray)-.22));
                vec3 v=vec3(.025,.036,.052)+line*vec3(.22,.29,.34)+max(cross,ring)*vec3(.46,.74,.94);
                gl_FragColor=vec4(v*smoothstep(0.0,.035,vis),1.0);return;
            }
            if(fill>.5){
                // Fill the existing Cardboard field of view with a uniform camera crop.
                // Optical ray shape and eye-mask bounds do not change.
                ray*=fitScale;
            }else vis=min(vis,min(portal.x-abs(ray.x),portal.y-abs(ray.y)));
            if(mode<.5||vis<=0.0){gl_FragColor=vec4(0,0,0,1);return;}
            vec3 q=rotation*vec3(ray,-1.0);
            if(q.z>-.05){gl_FragColor=vec4(0,0,0,1);return;}
            vec2 n=vec2(q.x,-q.y)/(-q.z);
            float rr=dot(n,n);
            float d=1.0+rr*(camD.x+rr*(camD.y+rr*camD.z));
            vec2 corrected=n*d+vec2(2.0*camD.w*n.x*n.y+camD4*(rr+2.0*n.x*n.x),
              camD.w*(rr+2.0*n.y*n.y)+2.0*camD4*n.x*n.y);
            vec2 uv=cam.zw+cam.xy*corrected;
            float edge=min(min(uv.x,uv.y),min(1.0-uv.x,1.0-uv.y));
            if(edge<.002){gl_FragColor=vec4(0,0,0,1);return;}
            vec2 t=(textureMatrix*vec4(uv.x,1.0-uv.y,0.0,1.0)).xy;
            gl_FragColor=vec4(texture2D(video,t).rgb*smoothstep(0.0,.037,vis)*smoothstep(.002,.030,edge),1.0);
        }
        """;
    final MainActivity activity;
    final Calibration profile;
    final HeadPose pose;
    final CameraPipe pipe;
    final boolean grid,wide,warp,try60;
    final int maxFov,displayAngle;
    volatile int rotationAdjust;
    final float xdpi,ydpi,screenMm, focalAdjust;
    final AtomicBoolean pending=new AtomicBoolean();
    final float[] textureMatrix=new float[16];
    final FloatBuffer quad;
    final java.util.Map<String,Integer> uniforms=new java.util.HashMap<>();
    int program,texture,attribute,w,h;
    int draws,frames,warps;
    volatile long stamp;
    long statStart;
    float[] atFrame;
    SurfaceTexture source;
    volatile String diag="Waiting for camera or motion sensors";
    volatile boolean finished;
    ViewerRenderer(MainActivity a,Calibration c,HeadPose p,CameraPipe pipe,boolean grid,boolean wide,
                   boolean warp,boolean try60,int maxFov,int displayAngle,int rotationAdjust,float xdpi,float ydpi,float screenMm,float focalAdjust){
        activity=a;profile=c;pose=p;this.pipe=pipe;this.grid=grid;this.wide=wide;this.warp=warp;this.try60=try60;
        this.maxFov=maxFov;this.displayAngle=displayAngle;this.rotationAdjust=rotationAdjust;this.xdpi=xdpi;this.ydpi=ydpi;this.screenMm=screenMm;this.focalAdjust=focalAdjust;
        quad=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
    }
    public void onSurfaceCreated(javax.microedition.khronos.opengles.GL10 gl,javax.microedition.khronos.egl.EGLConfig cfg){
        if(finished)return;
        try{
            int vert=compile(GLES20.GL_VERTEX_SHADER,VS),frag=compile(GLES20.GL_FRAGMENT_SHADER,FS);
            program=GLES20.glCreateProgram();
            GLES20.glAttachShader(program,vert);GLES20.glAttachShader(program,frag);GLES20.glLinkProgram(program);
            int[] ok=new int[1];GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,ok,0);
            if(ok[0]!=GLES20.GL_TRUE)throw new IllegalStateException(GLES20.glGetProgramInfoLog(program));
            GLES20.glDeleteShader(vert);GLES20.glDeleteShader(frag);
            attribute=GLES20.glGetAttribLocation(program,"pos");uniforms.clear();
            int[] names=new int[1];GLES20.glGenTextures(1,names,0);texture=names[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
            Matrix.setIdentityM(textureMatrix,0);
            if(grid)return;
            if(source!=null)throw new IllegalStateException("Display surface changed. Reopen viewer.");
            source=new SurfaceTexture(texture);
            source.setOnFrameAvailableListener(t->pending.set(true),pipe.handler);
            pipe.start(source,wide,try60);
            statStart=SystemClock.elapsedRealtimeNanos();
        }catch(Exception e){program=0;diag="Renderer: "+e.getMessage();activity.showRendererError(diag);}
    }
    public void onSurfaceChanged(javax.microedition.khronos.opengles.GL10 gl,int w,int h){
        this.w=w;this.h=h;GLES20.glViewport(0,0,w,h);
    }
    public void onDrawFrame(javax.microedition.khronos.opengles.GL10 gl){
        GLES20.glClearColor(0,0,0,1);GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if(finished||program==0||w==0||h==0)return;
        CameraPipe.Info info=grid?null:pipe.info;
        if(source!=null&&pending.getAndSet(false)){
            try{
                source.updateTexImage();source.getTransformMatrix(textureMatrix);
                long next=source.getTimestamp();
                if(next!=stamp){stamp=next;frames++;atFrame=null;}
            }catch(IllegalStateException ignored){}
        }
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glUniform1i(u("video"),0);
        float sw=screenMm>0?screenMm/1000:w/xdpi*.0254f;
        float sh=screenMm>0?sw*h/w:h/ydpi*.0254f;
        // Keep physical geometry sane even if a device reports placeholder display DPI.
        if(sw<.10f||sw>.20f||sh<.045f||sh>.10f){sw=.1545f;sh=sw*h/w;}
        GLES20.glUniform4f(u("optics"),sw,sh,0,0);
        GLES20.glUniform2f(u("eyeVerticalAndSpacing"),profile.centerY(sh),profile.spacing);
        GLES20.glUniform1f(u("lensDistance"),profile.distance);
        float[] v=profile.fov,d=profile.coeff;
        GLES20.glUniform4f(u("viewerMax"),Calibration.radiansTan(v[0]),Calibration.radiansTan(v[1]),Calibration.radiansTan(v[2]),Calibration.radiansTan(v[3]));
        GLES20.glUniform4f(u("lensA"),d[0],d[1],d[2],d[3]);GLES20.glUniform2f(u("lensB"),d[4],d[5]);
        GLES20.glUniform1f(u("fill"),maxFov==0?1:0);
        GLES20.glUniform2f(u("portal"),Calibration.radiansTan(maxFov*.5f),Calibration.radiansTan(maxFov*.36f));
        GLES20.glUniformMatrix4fv(u("textureMatrix"),1,false,textureMatrix,0);
        GLES20.glUniform1f(u("mode"),grid?2:info!=null&&stamp>0?1:0);
        if(info!=null){
            float[] f=info.focal,k=info.dist;
            GLES20.glUniform4f(u("cam"),f[0]*focalAdjust,f[1]*focalAdjust,f[2],f[3]);
            float[] cap=Calibration.cameraCap(f,focalAdjust,info.sensor+rotationAdjust-displayAngle);
            GLES20.glUniform1f(u("fitScale"),Calibration.fitOpticalFov(cap,v));
            GLES20.glUniform4f(u("camD"),k[0],k[1],k[2],k[3]);GLES20.glUniform1f(u("camD4"),k[4]);
        }
        // Sample the latest fused pose immediately before the draw call, not on the camera callback.
        long now=SystemClock.elapsedRealtimeNanos();
        boolean comparable=info!=null&&info.realtime&&stamp>0&&now-stamp>-15000000L&&now-stamp<250000000L;
        int sensor=info==null?0:info.sensor+rotationAdjust;
        float[] rotation=info==null?Calibration.ID:Calibration.rotZ(sensor-displayAngle);
        if(warp&&comparable){
            if(atFrame==null){float[] old=pose.at(pipe.frameMid(stamp));if(old!=null)atFrame=Calibration.matrix(old);}
            float[] q=pose.latest(now);
            if(atFrame!=null&&q!=null){rotation=Calibration.viewToFrame(sensor,displayAngle,atFrame,Calibration.matrix(q));warps++;}
        }
        GLES20.glUniformMatrix3fv(u("rotation"),1,false,rotation,0);
        GLES20.glEnableVertexAttribArray(attribute);
        GLES20.glVertexAttribPointer(attribute,2,GLES20.GL_FLOAT,false,0,quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
        GLES20.glDisableVertexAttribArray(attribute);
        if(!grid&&++draws>0&&now-statStart>=1000000000L){
            double secs=(now-statStart)/1e9;
            diag=String.format(Locale.US,"%s\n%.0f sensor FPS • %.0f video FPS • %.0f render FPS • %s%s",pipe.note,pipe.sensorFps,frames/secs,draws/secs,
                !warp?"warp disabled":warps>0?String.format(Locale.US,"warp %.0f%%",100.0*warps/draws):"warp not synchronized",
                comparable?String.format(Locale.US," • newest frame age %.0f ms",(now-stamp)/1e6):"")
                +String.format(Locale.US,"\nCamera/display: %d°/%d° • override %+d°",info==null?0:info.sensor,displayAngle,rotationAdjust)
                +(pipe.rateNote.isEmpty()?"":"\n"+pipe.rateNote);
            draws=frames=warps=0;statStart=now;
        }
    }
    int u(String name){return uniforms.computeIfAbsent(name,n->GLES20.glGetUniformLocation(program,n));}
    static int compile(int type,String src){
        int id=GLES20.glCreateShader(type);GLES20.glShaderSource(id,src);GLES20.glCompileShader(id);
        int[] success=new int[1];GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,success,0);
        if(success[0]!=GLES20.GL_TRUE)throw new IllegalStateException(GLES20.glGetShaderInfoLog(id));
        return id;
    }
    void release(){if(source!=null){source.release();source=null;}}
}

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
        uniform float fitScale;
        uniform float mode,workMode,showCursor,hasPanel,hasWebFrame,paneScale;
        uniform mat3 workMat;
        uniform vec4 cursor;
        uniform samplerExternalOES webFeed;
        uniform mat4 webMatrix;
        float box(vec2 p,vec2 size,float roundness){
            vec2 d=abs(p)-size+roundness;
            return 1.0-smoothstep(0.0,.004,length(max(d,0.0))+min(max(d.x,d.y),0.0)-roundness);
        }
        vec3 workspaceColor(vec3 rgb,vec2 p){
            if(hasPanel>.5){
                vec2 a=p/paneScale;
                float bg=box(a-vec2(0.0,.045),vec2(.442,.335),.027);
                rgb=mix(rgb,vec3(.065,.085,.125),bg*.97);
                if(abs(a.x)<.43&&a.y>-.28&&a.y<.29&&hasWebFrame>.5){
                    vec2 uv=(a-vec2(-.43,-.28))/vec2(.86,.57);
                    rgb=texture2D(webFeed,(webMatrix*vec4(uv,0.0,1.0)).xy).rgb;
                }
                rgb=mix(rgb,vec3(.72,.77,.87),box(a-vec2(0.0,.333),vec2(.067,.009),.008));
                rgb=mix(rgb,vec3(.45,.55,.74),box(a-vec2(.421,-.268),vec2(.023,.022),.009)*.94);
            }else{
                float hint=box(p-vec2(0.0,.005),vec2(.105,.064),.024);
                rgb=mix(rgb,vec3(.07,.11,.19),hint*.86);
                float ring=1.0-smoothstep(.003,.006,abs(length(p-vec2(0.0,.005))-.033));
                rgb=mix(rgb,vec3(.68,.84,1.0),ring);
            }
            float dock=box(p-vec2(0.0,-.373),vec2(.302,.064),.037);
            rgb=mix(rgb,vec3(.054,.069,.105),dock*.90);
            float tile=box(p-vec2(-.115,-.373),vec2(.044,.042),.014);
            rgb=mix(rgb,vec3(.30,.50,.86),tile);
            vec2 g=p-vec2(-.115,-.373);
            float mark=1.0-smoothstep(.002,.005,abs(length(g)-.022));
            mark=max(mark,box(g,vec2(.019,.002),.001));
            mark=max(mark,box(g,vec2(.002,.019),.001));
            mark=max(mark,box(p-vec2(.005,-.373),vec2(.026,.014),.004));
            vec2 a=p-vec2(-.234,-.373),t=p-vec2(.124,-.368),b=p-vec2(.234,-.378);
            if(abs(a.y)<.018&&abs(a.x-abs(a.y)*.68)<.0035)mark=1.0;
            if(abs(t.x)<.018&&abs(t.y+abs(t.x)*.68)<.0035)mark=1.0;
            if(abs(b.x)<.018&&abs(b.y-abs(b.x)*.68)<.0035)mark=1.0;
            rgb=mix(rgb,vec3(.84,.89,.98),mark);
            if(showCursor>.5){
                vec2 ab=cursor.xy-cursor.zw;
                float r=clamp(dot(p-cursor.zw,ab)/max(.00001,dot(ab,ab)),0.0,1.0);
                float trail=1.0-smoothstep(.0012,.0035,length(p-(cursor.zw+ab*r)));
                float blob=1.0-smoothstep(.019,.025,length(p-cursor.xy));
                rgb=mix(rgb,vec3(.67,.70,.75),trail*.43);
                rgb=mix(rgb,vec3(.60,.62,.65),blob*.50);
            }
            return rgb;
        }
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
            if(vis<=0.0){gl_FragColor=vec4(0,0,0,1);return;}
            vec3 rgb=vec3(0.0);
            if(mode>.5){
                vec3 q=rotation*vec3(ray*fitScale,-1.0);
                if(q.z<-.05){
                    vec2 n=vec2(q.x,-q.y)/(-q.z);
                    float rr=dot(n,n);
                    float d=1.0+rr*(camD.x+rr*(camD.y+rr*camD.z));
                    vec2 corrected=n*d+vec2(2.0*camD.w*n.x*n.y+camD4*(rr+2.0*n.x*n.x),
                      camD.w*(rr+2.0*n.y*n.y)+2.0*camD4*n.x*n.y);
                    vec2 uv=cam.zw+cam.xy*corrected;
                    float edge=min(min(uv.x,uv.y),min(1.0-uv.x,1.0-uv.y));
                    if(edge>=.002){
                        vec2 t=(textureMatrix*vec4(uv.x,1.0-uv.y,0.0,1.0)).xy;
                        rgb=texture2D(video,t).rgb*smoothstep(.002,.030,edge);
                    }
                }
            }
            if(workMode>.5){
                vec3 wd=workMat*vec3(ray,-1.0);
                vec3 origin=workMat*vec3((right?.5:-.5)*eyeVerticalAndSpacing.y,0.0,0.0);
                if(wd.z<-.1)rgb=workspaceColor(rgb,origin.xy+wd.xy*((-1.0-origin.z)/wd.z));
            }
            gl_FragColor=vec4(rgb*smoothstep(0.0,.037,vis),1.0);
        }
        """;
    final MainActivity activity;
    final Calibration profile;
    final HeadPose pose;
    final CameraPipe pipe;
    final Workspace workspace;
    final HandTracker hands;
    SurfaceTexture webSource;
    int webOes;
    final float[] webMatrix=new float[16];
    final AtomicBoolean webDirty=new AtomicBoolean();
    boolean webReady;
    final boolean grid,wide,warp;
    final int displayAngle;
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
                   boolean warp,int displayAngle,int rotationAdjust,float xdpi,float ydpi,float screenMm,float focalAdjust,
                   Workspace workspace,HandTracker hands){
        activity=a;profile=c;pose=p;this.pipe=pipe;this.workspace=workspace;this.hands=hands;this.grid=grid;this.wide=wide;this.warp=warp;
        this.displayAngle=displayAngle;this.rotationAdjust=rotationAdjust;this.xdpi=xdpi;this.ydpi=ydpi;this.screenMm=screenMm;this.focalAdjust=focalAdjust;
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
            if(workspace!=null){
                GLES20.glGenTextures(1,names,0);webOes=names[0];
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,webOes);
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
                webSource=new SurfaceTexture(webOes);
                webSource.setOnFrameAvailableListener(t->webDirty.set(true));
                Matrix.setIdentityM(webMatrix,0);
                workspace.attach(webSource);
            }
            pipe.start(source,wide);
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
        if(webSource!=null&&webDirty.getAndSet(false)){
            try{webSource.updateTexImage();webSource.getTransformMatrix(webMatrix);webReady=true;}
            catch(IllegalStateException ignored){}
        }
        GLES20.glUniform1i(u("webFeed"),workspace==null?0:1);
        if(workspace!=null){
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,webOes);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glUniformMatrix4fv(u("webMatrix"),1,false,webMatrix,0);
        }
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
        GLES20.glUniformMatrix4fv(u("textureMatrix"),1,false,textureMatrix,0);
        GLES20.glUniform1f(u("mode"),grid?2:info!=null&&stamp>0?1:0);
        float fit=1;
        if(info!=null){
            float[] f=info.focal,k=info.dist;
            GLES20.glUniform4f(u("cam"),f[0]*focalAdjust,f[1]*focalAdjust,f[2],f[3]);
            float[] cap=Calibration.cameraCap(f,focalAdjust,info.sensor+rotationAdjust-displayAngle);
            fit=Calibration.fitOpticalFov(cap,v);
            GLES20.glUniform1f(u("fitScale"),fit);
            GLES20.glUniform4f(u("camD"),k[0],k[1],k[2],k[3]);GLES20.glUniform1f(u("camD4"),k[4]);
        }
        // Sample the latest fused pose immediately before the draw call, not on the camera callback.
        long now=SystemClock.elapsedRealtimeNanos();
        boolean comparable=info!=null&&info.realtime&&stamp>0&&now-stamp>-15000000L&&now-stamp<250000000L;
        int sensor=info==null?0:info.sensor+rotationAdjust;
        float[] rotation=info==null?Calibration.ID:Calibration.rotZ(sensor-displayAngle);
        float[] latest=pose==null?null:pose.latest(now);
        if(warp&&comparable){
            if(atFrame==null){float[] old=pose.at(pipe.frameMid(stamp));if(old!=null)atFrame=Calibration.matrix(old);}
            float[] q=latest;
            if(atFrame!=null&&q!=null){rotation=Calibration.viewToFrame(sensor,displayAngle,atFrame,Calibration.matrix(q));warps++;}
        }
        GLES20.glUniformMatrix3fv(u("rotation"),1,false,rotation,0);
        GLES20.glUniform1f(u("workMode"),workspace==null?0:1);
        if(workspace!=null){
            HandTracker.Sample hs=hands.sample;
            float[] handRotation=rotation;
            if(info!=null&&info.realtime&&hs!=null&&latest!=null&&now-hs.sensor<250000000L){
                float[] history=pose.at(pipe.frameMid(hs.sensor));
                if(history!=null)handRotation=Calibration.viewToFrame(sensor,displayAngle,Calibration.matrix(history),Calibration.matrix(latest));
            }
            float[] hf=info==null?null:info.focal.clone();
            if(hf!=null){hf[0]*=focalAdjust;hf[1]*=focalAdjust;}
            workspace.update(latest,displayAngle,hs,Calibration.transpose(handRotation),hf,fit,now);
            GLES20.glUniformMatrix3fv(u("workMat"),1,false,workspace.paneMatrix,0);
            GLES20.glUniform1f(u("hasPanel"),workspace.panel?1:0);
            GLES20.glUniform1f(u("paneScale"),workspace.scale);
            GLES20.glUniform1f(u("hasWebFrame"),webReady?1:0);
            GLES20.glUniform1f(u("showCursor"),workspace.shown?1:0);
            GLES20.glUniform4f(u("cursor"),workspace.pointX,workspace.pointY,workspace.rayStartX,workspace.rayStartY);
        }
        GLES20.glEnableVertexAttribArray(attribute);
        GLES20.glVertexAttribPointer(attribute,2,GLES20.GL_FLOAT,false,0,quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);
        GLES20.glDisableVertexAttribArray(attribute);
        if(!grid&&++draws>0&&now-statStart>=1000000000L){
            double secs=(now-statStart)/1e9;
            diag=String.format(Locale.US,"%s\n%.0f camera FPS • %.0f render FPS • %s%s",pipe.note,frames/secs,draws/secs,
                !warp?"warp disabled":warps>0?String.format(Locale.US,"warp %.0f%%",100.0*warps/draws):"warp not synchronized",
                comparable?String.format(Locale.US," • newest frame age %.0f ms",(now-stamp)/1e6):"")
                +String.format(Locale.US,"\nCamera/display: %d°/%d° • override %+d°",info==null?0:info.sensor,displayAngle,rotationAdjust);
            if(hands!=null)diag+="\n"+hands.note;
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
    void release(){
        if(source!=null){source.release();source=null;}
        if(webSource!=null){webSource.release();webSource=null;}
    }
}

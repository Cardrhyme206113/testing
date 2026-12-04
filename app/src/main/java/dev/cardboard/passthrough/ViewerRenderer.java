package dev.cardboard.passthrough;

import android.graphics.SurfaceTexture;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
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
        uniform float mode,workMode,showCursor,hasPanel,hasWebFrame,paneScale,touchDock;
        uniform mat3 workMat;
        uniform vec4 cursor;
        uniform samplerExternalOES webFeed;
        uniform mat4 webMatrix;
        uniform sampler2D hud;
        uniform sampler2D sceneDepth;
        uniform float depthMix;
        uniform vec2 handPts[21];
        uniform vec4 handBox;
        uniform float handVisible;
        float segmentDistance(vec2 pt,vec2 a,vec2 b){
            vec2 d=b-a;
            return length(pt-a-d*clamp(dot(pt-a,d)/max(dot(d,d),.000001),0.0,1.0));
        }
        float box(vec2 p,vec2 size,float roundness){
            vec2 d=abs(p)-size+roundness;
            return 1.0-smoothstep(0.0,.004,length(max(d,0.0))+min(max(d.x,d.y),0.0)-roundness);
        }
        vec3 handOverlay(vec3 rgb,vec2 ray){
            if(handVisible<.5||ray.x<handBox.x||ray.y<handBox.y||ray.x>handBox.z||ray.y>handBox.w)return rgb;
            float b=1.0;
            b=min(b,segmentDistance(ray,handPts[0],handPts[1]));
            b=min(b,segmentDistance(ray,handPts[1],handPts[2]));
            b=min(b,segmentDistance(ray,handPts[2],handPts[3]));
            b=min(b,segmentDistance(ray,handPts[3],handPts[4]));
            b=min(b,segmentDistance(ray,handPts[0],handPts[5]));
            b=min(b,segmentDistance(ray,handPts[5],handPts[6]));
            b=min(b,segmentDistance(ray,handPts[6],handPts[7]));
            b=min(b,segmentDistance(ray,handPts[7],handPts[8]));
            b=min(b,segmentDistance(ray,handPts[5],handPts[9]));
            b=min(b,segmentDistance(ray,handPts[9],handPts[10]));
            b=min(b,segmentDistance(ray,handPts[10],handPts[11]));
            b=min(b,segmentDistance(ray,handPts[11],handPts[12]));
            b=min(b,segmentDistance(ray,handPts[9],handPts[13]));
            b=min(b,segmentDistance(ray,handPts[13],handPts[14]));
            b=min(b,segmentDistance(ray,handPts[14],handPts[15]));
            b=min(b,segmentDistance(ray,handPts[15],handPts[16]));
            b=min(b,segmentDistance(ray,handPts[13],handPts[17]));
            b=min(b,segmentDistance(ray,handPts[17],handPts[18]));
            b=min(b,segmentDistance(ray,handPts[18],handPts[19]));
            b=min(b,segmentDistance(ray,handPts[19],handPts[20]));
            b=min(b,segmentDistance(ray,handPts[17],handPts[0]));
            float d=1.0;
            d=min(d,length(ray-handPts[0]));
            d=min(d,length(ray-handPts[1]));
            d=min(d,length(ray-handPts[2]));
            d=min(d,length(ray-handPts[3]));
            d=min(d,length(ray-handPts[4]));
            d=min(d,length(ray-handPts[5]));
            d=min(d,length(ray-handPts[6]));
            d=min(d,length(ray-handPts[7]));
            d=min(d,length(ray-handPts[8]));
            d=min(d,length(ray-handPts[9]));
            d=min(d,length(ray-handPts[10]));
            d=min(d,length(ray-handPts[11]));
            d=min(d,length(ray-handPts[12]));
            d=min(d,length(ray-handPts[13]));
            d=min(d,length(ray-handPts[14]));
            d=min(d,length(ray-handPts[15]));
            d=min(d,length(ray-handPts[16]));
            d=min(d,length(ray-handPts[17]));
            d=min(d,length(ray-handPts[18]));
            d=min(d,length(ray-handPts[19]));
            d=min(d,length(ray-handPts[20]));
            float bone=1.0-smoothstep(.0022,.0048,b);
            float joint=1.0-smoothstep(.0055,.009,d);
            rgb=mix(rgb,vec3(.035,.09,.13),max(1.0-smoothstep(.004,.0065,b),1.0-smoothstep(.008,.011,d))*.84);
            return mix(rgb,vec3(.33,.90,1.0),max(bone,joint)*.95);
        }
        vec3 workspaceColor(vec3 rgb,vec2 p){
            if(abs(p.x)<.31&&p.y>.405&&p.y<.465){
                vec2 uv=(p-vec2(-.31,.405))/vec2(.62,.060);
                vec4 chip=texture2D(hud,vec2(uv.x,1.0-uv.y));
                rgb=mix(rgb,chip.rgb,chip.a*.97);
            }
            if(hasPanel>.5){
                vec2 a=p/paneScale;
                float bg=box(a-vec2(0.0,.045),vec2(.442,.335),.027);
                rgb=mix(rgb,vec3(.90,.92,.95),bg*.98);
                if(abs(a.x)<.43&&a.y>-.28&&a.y<.29&&hasWebFrame>.5){
                    vec2 uv=(a-vec2(-.43,-.28))/vec2(.86,.57);
                    rgb=texture2D(webFeed,(webMatrix*vec4(uv,0.0,1.0)).xy).rgb;
                }
                rgb=mix(rgb,vec3(.38,.43,.50),box(a-vec2(0.0,.333),vec2(.067,.009),.008));
                rgb=mix(rgb,vec3(.36,.48,.66),box(a-vec2(.421,-.268),vec2(.023,.022),.009)*.94);
            }else{
                float hint=box(p-vec2(0.0,.005),vec2(.105,.064),.024);
                rgb=mix(rgb,vec3(.93,.95,.98),hint*.96);
                float ring=1.0-smoothstep(.003,.006,abs(length(p-vec2(0.0,.005))-.033));
                rgb=mix(rgb,vec3(.20,.35,.60),ring);
            }
            return rgb;
        }
        vec3 dockColor(vec3 rgb,vec2 p){
            float dock=box(p-vec2(0.0,-.373),vec2(.302,.064),.037);
            rgb=mix(rgb,vec3(.92,.93,.95),dock*.95);
            float tile=box(p-vec2(-.115,-.373),vec2(.044,.042),.014);
            rgb=mix(rgb,vec3(.76,.84,.99),tile);
            vec2 g=p-vec2(-.115,-.373);
            float mark=1.0-smoothstep(.002,.005,abs(length(g)-.022));
            mark=max(mark,box(g,vec2(.019,.002),.001));
            mark=max(mark,box(g,vec2(.002,.019),.001));
            mark=max(mark,box(p-vec2(.005,-.373),vec2(.026,.014),.004));
            vec2 a=p-vec2(-.234,-.373),t=p-vec2(.124,-.368),b=p-vec2(.234,-.378);
            if(abs(a.y)<.018&&abs(a.x-abs(a.y)*.68)<.0035)mark=1.0;
            if(abs(t.x)<.018&&abs(t.y+abs(t.x)*.68)<.0035)mark=1.0;
            if(abs(b.x)<.018&&abs(b.y-abs(b.x)*.68)<.0035)mark=1.0;
            rgb=mix(rgb,vec3(.18,.24,.34),mark);
            return rgb;
        }
        vec3 cursorColor(vec3 rgb,vec2 p){
            if(showCursor>.5){
                float contact=1.0-smoothstep(.011,.019,length(p-cursor.xy));
                rgb=mix(rgb,vec3(.18,.48,.96),contact*.65);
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
                        if(depthMix>0.0&&edge>.015){
                            float disp=texture2D(sceneDepth,uv).r*4.0;
                            float leftD=texture2D(sceneDepth,uv-vec2(.021,0.0)).r*4.0;
                            float rightD=texture2D(sceneDepth,uv+vec2(.021,0.0)).r*4.0;
                            float confidence=1.0-smoothstep(.30,.90,max(abs(leftD-disp),abs(rightD-disp)));
                            float baseline=(right?.5:-.5)*eyeVerticalAndSpacing.y;
                            vec3 shifted=q+rotation*vec3(baseline*disp*depthMix*confidence,0.0,0.0);
                            vec2 xy=vec2(shifted.x,-shifted.y)/max(.05,-shifted.z);
                            vec2 candidate=uv+cam.xy*(xy-n);
                            if(min(min(candidate.x,candidate.y),min(1.0-candidate.x,1.0-candidate.y))>.003)uv=candidate;
                        }
                        vec2 t=(textureMatrix*vec4(uv.x,1.0-uv.y,0.0,1.0)).xy;
                        rgb=texture2D(video,t).rgb*smoothstep(.002,.030,edge);
                    }
                }
            }
            if(workMode>.5){
                vec3 wd=workMat*vec3(ray,-1.0);
                vec3 origin=workMat*vec3((right?.5:-.5)*eyeVerticalAndSpacing.y,0.0,0.0);
                if(wd.z<-.1){
                    vec2 panePoint=(origin.xy+wd.xy*((-.40-origin.z)/wd.z))/.40;
                    vec2 dockPoint=(origin.xy+wd.xy*((-.39-origin.z)/wd.z))/.39;
                    rgb=workspaceColor(rgb,panePoint);
                    rgb=dockColor(rgb,dockPoint);
                    rgb=cursorColor(rgb,touchDock>.5?dockPoint:panePoint);
                }
                rgb=handOverlay(rgb,ray);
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
    final DepthEngine depth;
    DepthEngine.Frame uploadedDepth;
    int sceneTex;
    final boolean skeleton;
    HandTexture fallback;
    boolean fallbackFailed;
    int hudTex;
    Bitmap hudBitmap;
    String hudLine="";
    final float[] joints=new float[42];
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
                   Workspace workspace,HandTracker hands,boolean skeleton,DepthEngine depth){
        activity=a;profile=c;pose=p;this.pipe=pipe;this.workspace=workspace;this.hands=hands;this.skeleton=skeleton;this.depth=depth;this.grid=grid;this.wide=wide;this.warp=warp;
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
                GLES20.glGenTextures(1,names,0);hudTex=names[0];
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,hudTex);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
                hudBitmap=Bitmap.createBitmap(620,60,Bitmap.Config.ARGB_8888);
                workspace.attach(webSource);
            }
            if(depth!=null){
                GLES20.glGenTextures(1,names,0);sceneTex=names[0];
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,sceneTex);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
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
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                source.updateTexImage();source.getTransformMatrix(textureMatrix);
                long next=source.getTimestamp();
                if(next!=stamp){stamp=next;frames++;atFrame=null;}
            }catch(IllegalStateException ignored){}
        }
        if((hands!=null||depth!=null)&&info!=null){
            int upright=Math.floorMod(info.sensor+rotationAdjust-displayAngle,360);
            if(hands!=null)hands.rotation=upright;
            long inputNow=SystemClock.elapsedRealtimeNanos();
            HandTracker tracker=hands!=null&&hands.wantsTexture(inputNow)?hands:null;
            if(!fallbackFailed&&(tracker!=null||depth!=null))try{
                if(fallback==null)fallback=new HandTexture();
                fallback.copy(tracker,depth,info,texture,textureMatrix,stamp,inputNow,w,h,upright);
            }catch(RuntimeException e){
                fallbackFailed=true;if(hands!=null)hands.note="Preview texture input unavailable";
                if(depth!=null)depth.note="Depth preview unavailable";
            }
        }
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glUniform1i(u("video"),0);
        if(webSource!=null&&webDirty.getAndSet(false)){
            // updateTexImage implicitly binds the new external texture on the active unit.
            // Keep the browser's latching on unit 1; never overwrite camera sampler unit 0.
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            try{webSource.updateTexImage();webSource.getTransformMatrix(webMatrix);webReady=true;}
            catch(IllegalStateException ignored){}
            finally{
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
            }
        }
        GLES20.glUniform1i(u("webFeed"),workspace==null?0:1);
        GLES20.glUniform1i(u("hud"),2);
        GLES20.glUniform1i(u("sceneDepth"),3);
        DepthEngine.Frame scene=depth==null?null:depth.latest;
        if(scene!=null){
            GLES20.glActiveTexture(GLES20.GL_TEXTURE3);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,sceneTex);
            if(scene!=uploadedDepth){
                scene.inverse.rewind();
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_LUMINANCE,DepthEngine.N,DepthEngine.N,0,GLES20.GL_LUMINANCE,GLES20.GL_UNSIGNED_BYTE,scene.inverse);
                uploadedDepth=scene;
            }
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        }
        if(workspace!=null){
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,webOes);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glUniformMatrix4fv(u("webMatrix"),1,false,webMatrix,0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,hudTex);
            updateHud(workspace.calibrationStatus.isEmpty()?hands.note:workspace.calibrationStatus);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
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
        float parallax=scene==null?0:DepthFusion.stereoWeight(now-scene.time);
        if(parallax>0&&info!=null&&info.realtime&&latest!=null){
            float[] old=pose.at(pipe.frameMid(scene.sensor));
            if(old!=null){
                float dot=0;for(int i=0;i<4;i++)dot+=old[i]*latest[i];
                // Drop scene warping if the camera has turned too far since depth capture.
                parallax*=DepthFusion.clamp((Math.abs(dot)-.9914f)/.0072f,0,1);
            }
        }
        GLES20.glUniform1f(u("depthMix"),parallax);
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
            float[] handToNow=Calibration.transpose(handRotation);
            workspace.update(latest,displayAngle,hs,handToNow,hf,fit,parallax>0?scene:null,now);
            boolean valid=skeleton&&hs!=null&&hf!=null&&now-hs.arrived<420000000L;
            GLES20.glUniform1f(u("handVisible"),valid?1:0);
            if(valid){
                float x0=10,y0=10,x1=-10,y1=-10;
                for(int i=0;i<42;i+=2){
                    float[] t=Workspace.apply(handToNow,(hs.joints[i]-hf[2])/hf[0],(hf[3]-hs.joints[i+1])/hf[1],-1);
                    float z=Math.max(.10f,-t[2])*fit;
                    float a=t[0]/z,b=t[1]/z;
                    joints[i]=a;joints[i+1]=b;
                    x0=Math.min(x0,a);y0=Math.min(y0,b);x1=Math.max(x1,a);y1=Math.max(y1,b);
                }
                GLES20.glUniform2fv(u("handPts[0]"),21,joints,0);
                GLES20.glUniform4f(u("handBox"),x0-.025f,y0-.025f,x1+.025f,y1+.025f);
            }
            GLES20.glUniformMatrix3fv(u("workMat"),1,false,workspace.paneMatrix,0);
            GLES20.glUniform1f(u("hasPanel"),workspace.panel?1:0);
            GLES20.glUniform1f(u("paneScale"),workspace.scale);
            GLES20.glUniform1f(u("hasWebFrame"),webReady?1:0);
            GLES20.glUniform1f(u("showCursor"),workspace.shown?1:0);
            GLES20.glUniform1f(u("touchDock"),workspace.contactOnDock?1:0);
            GLES20.glUniform4f(u("cursor"),workspace.pointX,workspace.pointY,0,0);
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
            if(depth!=null)diag+=" • "+depth.note;
            draws=frames=warps=0;statStart=now;
        }
    }
    void updateHud(String text){
        if(hudBitmap==null||text.equals(hudLine))return;
        hudLine=text;hudBitmap.eraseColor(0);
        Canvas c=new Canvas(hudBitmap);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xffeef0f4);c.drawRoundRect(0,0,620,60,26,26,p);
        p.setColor(text.startsWith("Hand tracked")?0xff34875e:0xffab7b35);c.drawCircle(30,30,7,p);
        p.setColor(0xff1a2738);p.setTextSize(25);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        if(text.length()>45)text=text.substring(0,44)+"…";
        c.drawText(text,53,39,p);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,hudBitmap,0);
    }
    int u(String name){return uniforms.computeIfAbsent(name,n->GLES20.glGetUniformLocation(program,n));}
    static int compile(int type,String src){
        int id=GLES20.glCreateShader(type);GLES20.glShaderSource(id,src);GLES20.glCompileShader(id);
        int[] success=new int[1];GLES20.glGetShaderiv(id,GLES20.GL_COMPILE_STATUS,success,0);
        if(success[0]!=GLES20.GL_TRUE)throw new IllegalStateException(GLES20.glGetShaderInfoLog(id));
        return id;
    }
    void release(){
        if(fallback!=null){fallback.release();fallback=null;}
        if(hudBitmap!=null){hudBitmap.recycle();hudBitmap=null;}
        if(source!=null){source.release();source=null;}
        if(webSource!=null){webSource.release();webSource=null;}
    }
}

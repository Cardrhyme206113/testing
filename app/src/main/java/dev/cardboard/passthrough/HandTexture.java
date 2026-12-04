package dev.cardboard.passthrough;
import android.opengl.*;
import java.nio.*;
final class HandTexture {
    final FloatBuffer quad=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    int program,fbo,rgba,w,h;
    long sent,atStamp;
    ByteBuffer bytes;
    HandTexture(){
        quad.put(new float[]{-1,-1,1,-1,-1,1,1,1}).position(0);
        int v=ViewerRenderer.compile(GLES20.GL_VERTEX_SHADER,ViewerRenderer.VS);
        int f=ViewerRenderer.compile(GLES20.GL_FRAGMENT_SHADER,
          "#extension GL_OES_EGL_image_external : require\nprecision highp float; varying vec2 panel; uniform samplerExternalOES tex; uniform mat4 tm; void main(){gl_FragColor=texture2D(tex,(tm*vec4(panel,0.0,1.0)).xy);}");
        program=GLES20.glCreateProgram();GLES20.glAttachShader(program,v);GLES20.glAttachShader(program,f);GLES20.glLinkProgram(program);
        GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);
        int[] status={0};GLES20.glGetProgramiv(program,GLES20.GL_LINK_STATUS,status,0);if(status[0]==0)throw new IllegalStateException("Hand readback shader");
        GLES20.glGenFramebuffers(1,status,0);fbo=status[0];GLES20.glGenTextures(1,status,0);rgba=status[0];
    }
    void copy(HandTracker target,CameraPipe.Info camera,int texture,float[] tm,long stamp,long now,int sw,int sh){
        copy(target,null,camera,texture,tm,stamp,now,sw,sh,0);
    }
    void copy(HandTracker target,DepthEngine depth,CameraPipe.Info camera,int texture,float[] tm,long stamp,long now,int sw,int sh,int angle){
        if(stamp==0||stamp==atStamp||now-sent<74000000L)return;
        boolean hand=target!=null&&target.gpuBusy.compareAndSet(false,true);
        boolean scene=depth!=null&&depth.take(now);
        if(!hand&&!scene)return;
        boolean posted=false;
        try{
            int nw=320,nh=Math.max(128,Math.min(320,Math.round(nw*camera.height/(float)camera.width)));
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,fbo);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            if(w!=nw||h!=nh){
                w=nw;h=nh;bytes=ByteBuffer.allocateDirect(w*h*4);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,rgba);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D,0,GLES20.GL_RGBA,w,h,0,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,null);
                GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER,GLES20.GL_COLOR_ATTACHMENT0,GLES20.GL_TEXTURE_2D,rgba,0);
                if(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)!=GLES20.GL_FRAMEBUFFER_COMPLETE)
                    throw new IllegalStateException("Hand buffer unavailable");
            }
            GLES20.glViewport(0,0,w,h);GLES20.glUseProgram(program);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"tex"),0);
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program,"tm"),1,false,tm,0);
            int pos=GLES20.glGetAttribLocation(program,"pos");
            GLES20.glEnableVertexAttribArray(pos);GLES20.glVertexAttribPointer(pos,2,GLES20.GL_FLOAT,false,0,quad);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);GLES20.glDisableVertexAttribArray(pos);
            bytes.position(0);GLES20.glReadPixels(0,0,w,h,GLES20.GL_RGBA,GLES20.GL_UNSIGNED_BYTE,bytes);
            int[] pixels=new int[w*h];
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int i=((h-1-y)*w+x)*4;
                pixels[y*w+x]=0xff000000|((bytes.get(i)&255)<<16)|((bytes.get(i+1)&255)<<8)|(bytes.get(i+2)&255);
            }
            sent=now;atStamp=stamp;
            if(hand)target.submitTexture(pixels,w,h,stamp,now);
            if(scene)depth.submit(pixels,w,h,angle,stamp,now);
            posted=true;
        }finally{
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);GLES20.glViewport(0,0,sw,sh);
            if(!posted){if(hand)target.gpuBusy.set(false);if(scene)depth.busy.set(false);}
        }
    }
    void release(){
        GLES20.glDeleteFramebuffers(1,new int[]{fbo},0);GLES20.glDeleteTextures(1,new int[]{rgba},0);
        GLES20.glDeleteProgram(program);
    }
}

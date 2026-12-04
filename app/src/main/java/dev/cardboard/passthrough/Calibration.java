package dev.cardboard.passthrough;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Direct screen-to-ray mapping follows Google's public Cardboard DeviceParams
 * schema (Apache-2.0) at googlevr/cardboard/proto/cardboard_device.proto.
 * Nothing here sets an artificial camera zoom to compensate for a viewer.
 */
final class Calibration {
    final String name;
    final float distance, spacing, tray;
    final int align;
    final float[] coeff, fov;
    Calibration(String name,float distance,float spacing,float tray,int align,float[] c,float[] fov){
        if(!Float.isFinite(distance)||distance<.020f||distance>.090f||!Float.isFinite(spacing)||spacing<.040f||spacing>.095f
          ||!Float.isFinite(tray)||tray<.010f||tray>.100f||align<0||align>2||c.length>6||fov.length!=4)
            throw new IllegalArgumentException("Unsupported viewer dimensions");
        for(float v:c)if(!Float.isFinite(v)||Math.abs(v)>5)throw new IllegalArgumentException("Invalid lens distortion");
        for(float v:fov)if(!Float.isFinite(v)||v<12||v>80)throw new IllegalArgumentException("Invalid viewer FOV");
        this.name=name; this.distance=distance;this.spacing=spacing;this.tray=tray;this.align=align;
        this.coeff=Arrays.copyOf(c,6);this.fov=fov.clone();
    }
    static Calibration fallback(){
        return new Calibration("Generic • calibrate your viewer",.0393f,.0639f,.035f,1,
            new float[]{.33582564f,.55348791f},new float[]{40,40,40,40});
    }
    static Calibration parse(String qr){
        String raw=qr.trim();
        if(raw.contains("://")){
            String query=URI.create(raw).getRawQuery();
            if(query==null)throw new IllegalArgumentException("QR needs a full Cardboard link with p=");
            raw=null;
            for(String part:query.split("&"))if(part.startsWith("p=")){
                try{raw=URLDecoder.decode(part.substring(2),"UTF-8");}catch(java.io.UnsupportedEncodingException e){throw new IllegalArgumentException(e);}
                break;
            }
            if(raw==null)throw new IllegalArgumentException("QR needs a full Cardboard link with p=");
        }
        byte[] bytes=Base64.getUrlDecoder().decode(raw);
        if(bytes.length>4096)throw new IllegalArgumentException("Viewer profile is too large");
        ByteBuffer b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        String vendor="",model="Viewer";
        float dist=0,spacing=0,tray=.035f;
        int align=0;
        List<Float> c=new ArrayList<>(), fov=new ArrayList<>();
        while(b.hasRemaining()){
            int id=var(b),f=id>>>3,type=id&7;
            if(f==0)throw new IllegalArgumentException("Invalid profile tag");
            if(type==0){int val=var(b);if(f==11)align=val;}
            else if(type==5){
                float val=b.getFloat();
                if(f==3)dist=val;else if(f==4)spacing=val;else if(f==6)tray=val;
                else if(f==5)fov.add(val);else if(f==7)c.add(val);
            }else if(type==2){
                int n=var(b);if(n<0||n>b.remaining())throw new IllegalArgumentException("Truncated profile");
                int end=b.position()+n;
                if(f==1||f==2){
                    byte[] buf=new byte[n];b.get(buf);String v=new String(buf,StandardCharsets.UTF_8);
                    if(f==1)vendor=v;else model=v;
                }else if(f==5||f==7){
                    if(n%4!=0)throw new IllegalArgumentException("Invalid parameter list");
                    while(b.position()<end)(f==5?fov:c).add(b.getFloat());
                }
                b.position(end);
            }else if(type==1){b.getLong();}
            else throw new IllegalArgumentException("Unsupported QR profile");
        }
        return new Calibration((vendor+" "+model).trim(),dist,spacing,tray,align,array(c),array(fov));
    }
    static int var(ByteBuffer b){
        int v=0;
        for(int i=0;i<5;i++){int n=b.get()&255;v|=(n&127)<<(7*i);if(n<128)return v;}
        throw new IllegalArgumentException("Bad profile field");
    }
    static float[] array(List<Float> in){float[] f=new float[in.size()];for(int i=0;i<f.length;i++)f[i]=in.get(i);return f;}
    float centerY(float height){
        return align==1?height*.5f:align==2?height-tray-.003f:tray-.003f;
    }
    static float radiansTan(float deg){return (float)Math.tan(Math.toRadians(deg));}
    static float[] rotZ(float degrees){
        float c=(float)Math.cos(Math.toRadians(degrees)),s=(float)Math.sin(Math.toRadians(degrees));
        return new float[]{c,s,0,-s,c,0,0,0,1};
    }
    static float[] mul(float[] a,float[] b){
        float[] v=new float[9];
        for(int col=0;col<3;col++)for(int row=0;row<3;row++){
            for(int k=0;k<3;k++)v[col*3+row]+=a[k*3+row]*b[col*3+k];
        }
        return v;
    }
    static float[] transpose(float[] a){return new float[]{a[0],a[3],a[6],a[1],a[4],a[7],a[2],a[5],a[8]};}
    static float[] viewToFrame(float sensorDegrees,float displayDegrees,float[] frame,float[] now){
        return mul(rotZ(sensorDegrees),mul(mul(transpose(frame),now),rotZ(-displayDegrees)));
    }
    // Android game-rotation-vector quaternion gives device-to-world orientation.
    static float[] matrix(float[] q){
        float w=q[0],x=q[1],y=q[2],z=q[3];
        return new float[]{1-2*(y*y+z*z),2*(x*y+w*z),2*(x*z-w*y),
          2*(x*y-w*z),1-2*(x*x+z*z),2*(y*z+w*x),2*(x*z+w*y),2*(y*z-w*x),1-2*(x*x+y*y)};
    }
    static float[] normalize(float[] q){
        double n=0;for(float v:q)n+=v*v;
        if(n<1e-8)return new float[]{1,0,0,0};
        float scale=(float)(1/Math.sqrt(n));for(int i=0;i<q.length;i++)q[i]*=scale;return q;
    }
    static float[] interp(float[] a,float[] b,float t){
        float dot=0;for(int i=0;i<4;i++)dot+=a[i]*b[i];
        float s=dot<0?-1:1;
        return normalize(new float[]{a[0]*(1-t)+s*b[0]*t,a[1]*(1-t)+s*b[1]*t,a[2]*(1-t)+s*b[2]*t,a[3]*(1-t)+s*b[3]*t});
    }
    static float[] predict(float[] q,float x,float y,float z,double dt){
        double rate=Math.sqrt(x*x+y*y+z*z);
        if(rate<.0001||dt<=0)return q;
        double h=Math.min(.09,rate*dt*.5),v=Math.sin(h)/rate;
        float a=(float)Math.cos(h),b=(float)(x*v),c=(float)(y*v),d=(float)(z*v);
        return normalize(new float[]{q[0]*a-q[1]*b-q[2]*c-q[3]*d,q[0]*b+q[1]*a+q[2]*d-q[3]*c,
          q[0]*c-q[1]*d+q[2]*a+q[3]*b,q[0]*d+q[1]*c-q[2]*b+q[3]*a});
    }
    static float[] cameraCap(float[] f,float focalAdjust,int relativeDegrees){
        float x=Math.max(.08f,.92f*Math.min(f[2],1-f[2])/(f[0]*focalAdjust));
        float y=Math.max(.08f,.92f*Math.min(f[3],1-f[3])/(f[1]*focalAdjust));
        return Math.floorMod(relativeDegrees,180)==90?new float[]{y,x}:new float[]{x,y};
    }
    static float fitOpticalFov(float[] camera,float[] fov){
        float x=radiansTan(Math.max(fov[0],fov[1])),y=radiansTan(Math.max(fov[2],fov[3]));
        return Math.min(1,Math.min(camera[0]/x,camera[1]/y));
    }
    static int defaultRotation(boolean xiaomi14TPro,boolean wide){return xiaomi14TPro&&wide?270:0;}
    static final class FrameRate {
        long first,last;int samples;float value;
        void reset(){first=last=0;samples=0;value=0;}
        float add(long t){
            if(t<=0||t<=last)return value;
            last=t;
            if(first==0){first=t;return value;}
            samples++;
            if(t-first>=900000000L){
                value=(float)(samples*1e9/(t-first));first=t;samples=0;
            }
            return value;
        }
    }
    static final float[] ID={1,0,0,0,1,0,0,0,1};
}

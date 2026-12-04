package dev.cardboard.passthrough;
import java.util.Base64;
import java.nio.*;
public final class ViewerTest {
    static void check(boolean pass,String s){if(!pass)throw new AssertionError(s);System.out.println("PASS "+s);}
    static boolean close(float a,float b){return Math.abs(a-b)<.001f;}
    public static void main(String[] args){
        ByteBuffer b=ByteBuffer.allocate(160).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte)18).put((byte)4).put(new byte[]{'T','e','s','t'});
        b.put((byte)29).putFloat(.0393f).put((byte)37).putFloat(.0639f).put((byte)53).putFloat(.035f);
        b.put((byte)42).put((byte)16).putFloat(39).putFloat(42).putFloat(40).putFloat(38);
        b.put((byte)58).put((byte)8).putFloat(.33582564f).putFloat(.55348791f).put((byte)88).put((byte)1);
        byte[] bytes=new byte[b.position()];b.flip();b.get(bytes);
        String code=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Calibration viewer=Calibration.parse("https://google.com/cardboard/viewerprofile?x=y&p="+code);
        check(viewer.name.equals("Test")&&close(viewer.spacing,.0639f)&&close(viewer.distance,.0393f)
           &&close(viewer.fov[1],42)&&close(viewer.coeff[1],.55348791f),"Cardboard QR profile packed fields");
        check(close(viewer.centerY(.07f),.035f),"lens center alignment");
        boolean bad=false;try{Calibration.parse("bad data");}catch(RuntimeException e){bad=true;}
        check(bad,"invalid profile rejected");
        float[] id=Calibration.viewToFrame(90,90,Calibration.ID,Calibration.ID);
        for(int i=0;i<9;i++)check(close(id[i],Calibration.ID[i]),"same pose and sensor/display orientation component "+i);
        double rad=Math.PI/18;
        float[] q={(float)Math.cos(rad/2),0,(float)Math.sin(rad/2),0};
        float[] turned=Calibration.viewToFrame(0,0,Calibration.ID,Calibration.matrix(q));
        check(close(-turned[6],-(float)Math.sin(rad)),"late pose samples capture ray shifted by yaw");
        float[] inv=Calibration.viewToFrame(0,0,Calibration.matrix(q),Calibration.ID);
        check(close(turned[6],-inv[6]),"capture-to-current reversal");
        check(close(Calibration.interp(new float[]{1,0,0,0},new float[]{-1,0,0,0},.5f)[0],1),"quaternion sign continuity");
        float[] predicted=Calibration.predict(new float[]{1,0,0,0},0,4,0,.010);
        check(close(predicted[2],(float)Math.sin(.020)),"gyroscope prediction step");
        float[] wide=Calibration.cameraCap(new float[]{.42f,.56f,.5f,.5f},1,0);
        float[] portrait=Calibration.cameraCap(new float[]{.42f,.56f,.5f,.5f},1,90);
        check(wide[0]>wide[1]&&close(wide[0],portrait[1])&&close(wide[1],portrait[0]),"quarter-turn swaps camera limits without squeezing aspect");
        check(close(Calibration.cameraCap(new float[]{.42f,.56f,.5f,.5f},1,-90)[0],portrait[0]),"negative orientation correction");
        check(close(Calibration.fitOpticalFov(new float[]{2,2},new float[]{40,40,40,40}),1),"wide sensor leaves calibrated scale alone");
        check(close(Calibration.fitOpticalFov(new float[]{2,.5f},new float[]{45,45,45,45}),.5f),"fill crops both axes equally when height is limited");
        int correction=Calibration.defaultRotation(true,true);
        float[] ccw=Calibration.rotZ(correction);
        // The shader inverse samples the input's right ray for the output's up ray.
        check(close(ccw[3],1)&&close(ccw[4],0),"Xiaomi ultrawide correction moves image right to image top");
        check(Calibration.defaultRotation(true,false)==0&&Calibration.defaultRotation(false,true)==0,"main and other devices still use metadata");
        var fps=new Calibration.FrameRate();
        for(int i=0;i<72;i++){long t=1_000_000_000L+16_666_667L*i;fps.add(t);fps.add(t);}
        check(close(fps.value,60),"60 FPS sampled by monotonic sensor time; duplicates ignored");
        fps.reset();
        for(int i=0;i<36;i++)fps.add(1_000_000_000L+33_333_333L*i);
        check(close(fps.value,30),"30 FPS distinguished after reopening");
        System.out.println("All viewer math tests passed.");

    }
}

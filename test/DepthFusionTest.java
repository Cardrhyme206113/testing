package dev.cardboard.passthrough;
public class DepthFusionTest {
    static void yes(boolean v,String n){if(!v)throw new AssertionError(n);System.out.println("PASS "+n);}
    public static void main(String[] args){
        yes(DepthFusion.pack(.5f)>DepthFusion.pack(2),"near surfaces have larger stereo disparity");
        yes(DepthFusion.pack(Float.NaN)==0,"invalid depth cannot shift stereo");
        yes(DepthFusion.stereoWeight(500_000_000L)==0&&DepthFusion.stereoWeight(50_000_000L)>0,"stale maps return to mono");
        yes(DepthFusion.touch(.4f,.4f,2.8f,1.0f)==.4f,"background discontinuity cannot override touch");
        float adjusted=DepthFusion.touch(.4f,.4f,1.9f,2.0f);
        yes(adjusted<.4f&&adjusted>.375f,"model ratio refines the hand without allowing room scale to override contact");
    }
}

package dev.cardboard.passthrough;

final class DepthFusion {
    static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    static float touch(float base,float handAnchor,float tip,float palm){
        if(!Float.isFinite(tip)||!Float.isFinite(palm)||tip<.16f||palm<.16f)return base;
        float ratio=tip/palm;
        if(ratio<.76f||ratio>1.24f)return base;
        float candidate=handAnchor*ratio;
        if(Math.abs(candidate-base)>.12f)return base;
        // Indoor training data doesn't guarantee hand-depth accuracy. Keep the live calibrated
        // hand estimate primary and bound the influence from the scene-depth model.
        return base + clamp((candidate-base)*.27f,-.035f,.035f);
    }
    static int pack(float depth){
        if(!Float.isFinite(depth)||depth<=0)return 0;
        return Math.round(255*clamp(.25f/depth,0,1));
    }
    static float stereoWeight(long ageNs){
        if(ageNs<0||ageNs>330000000L)return 0;
        return .62f*clamp((330000000L-ageNs)/180000000f,0,1);
    }
}

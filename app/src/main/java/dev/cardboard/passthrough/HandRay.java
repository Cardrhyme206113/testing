package dev.cardboard.passthrough;

/** A single image can estimate, not measure, hand distance. All rays use normalized tangents. */
final class HandRay {
    static float clamp(float x,float low,float high){return Math.max(low,Math.min(high,x));}
    static float distance(float palmSpanOverFocal){return clamp(.080f/Math.max(.035f,palmSpanOverFocal),.22f,.80f);}
    static float[] aim(float tx,float ty,float jx,float jy,float wristDistance,float td,float jd){
        float dz0=clamp(wristDistance*(1+td),.18f,.89f);
        float dz1=clamp(wristDistance*(1+jd),.18f,.90f);
        float dx=tx-jx,dy=ty-jy;
        float ax=tx+.62f*dx,ay=ty+.62f*dy;
        float forward=dz0-dz1; // increasing distance is away from the camera
        if(forward>.010f){
            float along=clamp((1-dz0)/forward,0,9);
            float depth=dz0+along*forward;
            float ix=(tx*dz0+along*(tx*dz0-jx*dz1))/depth,iy=(ty*dz0+along*(ty*dz0-jy*dz1))/depth;
            float weight=clamp((forward-.010f)*18,.08f,.52f);
            ax+=weight*clamp(ix-ax,-.24f,.24f);
            ay+=weight*clamp(iy-ay,-.24f,.24f);
        }
        return new float[]{clamp(ax,tx-.30f,tx+.30f),clamp(ay,ty-.30f,ty+.30f)};
    }
    static float followFactor(float[] a,float[] b,float dt){
        float dot=0;for(int i=0;i<4;i++)dot+=a[i]*b[i];
        double difference=2*Math.toDegrees(Math.acos(clamp(Math.abs(dot),0,1)));
        return (1-(float)Math.exp(-dt/.43f))*clamp((float)((difference-13)/18),0,1);
    }
}

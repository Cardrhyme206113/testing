package dev.cardboard.passthrough;
public class HandRayTest {
    static void yes(boolean v,String text){if(!v)throw new AssertionError(text);System.out.println("PASS "+text);}
    public static void main(String[] args){
        yes(HandRay.distance(.38f)<HandRay.distance(.18f),"larger palm estimates a nearer hand");
        float[] left=HandRay.aim(-.25f,.2f,-.25f,.2f,.37f,.09f,0);
        float[] right=HandRay.aim(.25f,.2f,.25f,.2f,.37f,.09f,0);
        yes(left[0]<-.245&&right[0]>.245,"pointing follows changes in hand position");
        float[] aligned=HandRay.aim(.30f,.15f,.25f,.15f,.32f,.11f,0);
        yes(aligned[0]>.33f&&aligned[0]<.60f,"finger direction affects the target with a bounded offset");
        float[] initial={1,0,0,0},small=Calibration.predict(initial,0,1,0,.07);
        yes(HandRay.followFactor(initial,small,.016f)==0,"a small glance does not pull the browser");
        float half=(float)Math.toRadians(20);
        float[] large={(float)Math.cos(half),0,(float)Math.sin(half),0};
        yes(HandRay.followFactor(initial,large,.016f)>0&&HandRay.followFactor(initial,large,.016f)<.1f,"large head turn eases the panel along");
    }
}

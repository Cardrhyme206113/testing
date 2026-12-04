package dev.cardboard.passthrough;
public final class PointerTest {
    static void yes(boolean ok,String s){if(!ok)throw new AssertionError(s);System.out.println("PASS "+s);}
    public static void main(String[] args){
        float[] raw=new float[2];
        PointerLogic.unrotate(.3f,.6f,270,raw,0);
        yes(Math.abs(raw[0]-.4f)<.001f&&Math.abs(raw[1]-.3f)<.001f,"Xiaomi rotated inference points map back to camera");
        PointerLogic.unrotate(.7f,.4f,90,raw,0);
        yes(Math.abs(raw[0]-.4f)<.001f&&Math.abs(raw[1]-.3f)<.001f,"clockwise inference points map back to camera");
        PointerLogic p=new PointerLogic();
        yes(p.update(.2f,.3f,.18f)==0&&p.update(.2f,.3f,.18f)==0,"a hand that enters already pinched cannot click");
        p.update(.2f,.3f,.8f);p.update(.2f,.3f,.8f);
        yes(p.update(.3f,.4f,.4f)==0&&p.x==.2f,"early pinch locks the hover point");
        yes(p.update(.5f,.6f,.24f)==0,"one closed frame does not click");
        yes(p.update(.7f,.8f,.20f)==1&&p.x==.2f&&p.y==.3f,"confirmed click stays on the old target");
        yes(p.update(.8f,.8f,.15f)==0,"holding cannot double click");
        yes(p.update(.8f,.8f,.70f)==2,"full reopen releases latch");
        p.update(.8f,.8f,.7f);
        yes(p.x>.2f&&p.x<.8f,"hover motion smoothly resumes");
    }
}

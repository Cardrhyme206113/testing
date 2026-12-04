package dev.cardboard.passthrough;
public final class DirectTouchTest {
    static void yes(boolean b,String n){if(!b)throw new AssertionError(n);System.out.println("PASS "+n);}
    public static void main(String[] args){
        DirectTouch t=new DirectTouch();
        yes(t.update(.42f,DirectTouch.WEB)==0&&t.update(.42f,DirectTouch.WEB)==0,"a finger already behind the panel cannot tap");
        t.update(.32f,DirectTouch.WEB);t.update(.34f,DirectTouch.WEB);
        yes(t.update(.402f,DirectTouch.WEB)==0,"one noisy frame cannot start a tap");
        yes(t.update(.411f,DirectTouch.WEB)==DirectTouch.DOWN,"approach from the near side generates touch down");
        yes(t.update(.404f,DirectTouch.WEB)==DirectTouch.MOVE,"held touch can scroll and drag");
        yes(t.update(.360f,DirectTouch.WEB)==0&&t.update(.35f,DirectTouch.WEB)==DirectTouch.UP,"retraction sends one release");
        yes(t.update(.42f,DirectTouch.WEB)==0&&t.update(.42f,DirectTouch.WEB)==0,"contact must rearm before a second tap");
        t.update(.32f,DirectTouch.WEB);t.update(.33f,DirectTouch.WEB);t.update(.402f,DirectTouch.WEB);t.update(.410f,DirectTouch.WEB);
        yes(t.lost()==DirectTouch.CANCEL,"camera dropout cancels in-progress browser gesture");
        yes(DirectTouch.region(true,1,0,.33f,0,.34f)==DirectTouch.DRAG,"title grip gets drag, not a browser tap");
        yes(DirectTouch.region(true,1,0,.10f,0,.1f)==DirectTouch.WEB,"browser content receives normal touchscreen gestures");
        yes(DirectTouch.region(true,1,.41f,-.265f,.42f,-.27f)==DirectTouch.RESIZE,"pane corner resizes");
        yes(DirectTouch.region(true,1,-.12f,-.36f,-.12f,-.37f)==DirectTouch.DOCK_TARGET,"dock lies on its near plane");
    }
}

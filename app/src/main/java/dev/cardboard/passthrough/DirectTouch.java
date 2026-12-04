package dev.cardboard.passthrough;
/** Hysteresis for an estimated fingertip crossing a virtual screen from the near side. */
final class DirectTouch {
    static final int NONE=0,DOWN=1,MOVE=2,UP=3,CANCEL=4;
    static final float SURFACE=.40f,DOCK=.39f;
    static final int OUTSIDE=0,WEB=1,DRAG=2,RESIZE=3,DOCK_TARGET=4,LAUNCH=5;
    boolean armed,active;
    int near,press,retreat;
    void reset(){armed=active=false;near=press=retreat=0;}
    int lost(){boolean was=active;reset();return was?CANCEL:NONE;}
    int update(float z,int area){
        if(!Float.isFinite(z)||z<.10f||z>.60f)return lost();
        if(active){
            if(z<.367f){if(++retreat>=2){reset();return UP;}}
            else {retreat=0;return MOVE;}
            return NONE;
        }
        if(z<.365f){
            if(++near>=2)armed=true;
            press=0;return NONE;
        }
        if(!armed||z<.397f){press=0;return NONE;}
        if(area==OUTSIDE||z>.487f){reset();return NONE;}
        if(++press<2)return NONE;
        active=true;armed=false;retreat=0;return DOWN;
    }
    static int region(boolean panel,float scale,float x,float y,float dx,float dy){
        if(dy<-.31f&&dy>-.44f&&Math.abs(dx)<.30f)return DOCK_TARGET;
        if(!panel)return Math.abs(x)<.14f&&Math.abs(y-.005f)<.09f?LAUNCH:OUTSIDE;
        x/=scale;y/=scale;
        if(x>.38f&&x<.46f&&y<-.225f&&y>-.31f)return RESIZE;
        if(Math.abs(x)<.43f&&y>.29f&&y<.382f)return DRAG;
        if(Math.abs(x)<.43f&&y>=-.28f&&y<=.29f)return WEB;
        return OUTSIDE;
    }
    static int dockButton(float x){return x<-.18f?0:x<-.05f?1:x<.07f?2:x<.18f?3:4;}
}

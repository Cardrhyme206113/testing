package dev.cardboard.passthrough;
/** Frame-driven smoothing and an early pinch latch. One click until the hand reopens. */
final class PointerLogic {
    float x,y,lockX,lockY;
    int state,closed,openFrames;
    boolean initialized,armed;
    static final float BEGIN=.48f,CLICK=.28f,RELEASE=.64f;
    void reset(){state=closed=openFrames=0;initialized=false;armed=false;}
    // 1: down, 2: release. Coordinates of a down are taken from before the fingers closed.
    int update(float nextX,float nextY,float ratio){
        if(!initialized){x=nextX;y=nextY;initialized=true;}
        if(!armed){
            if(ratio>RELEASE){if(++openFrames>=2)armed=true;}else openFrames=0;
            x=nextX;y=nextY;return 0;
        }
        if(state==2){
            if(ratio>RELEASE){state=0;closed=0;return 2;}
            return 0;
        }
        if(state==1){
            if(ratio>RELEASE){state=closed=0;return 0;}
            if(ratio<CLICK){
                if(++closed>=2){state=2;x=lockX;y=lockY;return 1;}
            }else closed=0;
            return 0;
        }
        if(ratio<BEGIN){state=1;lockX=x;lockY=y;closed=ratio<CLICK?1:0;return 0;}
        float distance=(float)Math.hypot(nextX-x,nextY-y),alpha=distance>.10f?.42f:.24f;
        if(distance>.002f){x+=alpha*(nextX-x);y+=alpha*(nextY-y);}
        return 0;
    }
    static void unrotate(float u,float v,int degrees,float[] dest,int i){
        switch(degrees){
            case 90:dest[i]=v;dest[i+1]=1-u;break;
            case 180:dest[i]=1-u;dest[i+1]=1-v;break;
            case 270:dest[i]=1-v;dest[i+1]=u;break;
            default:dest[i]=u;dest[i+1]=v;break;
        }
    }
    static float clamp(float n,float lo,float hi){return Math.min(hi,Math.max(lo,n));}
}

package dev.cardboard.passthrough;

import android.content.Context;
import android.os.*;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.DataType;
import java.io.*;
import java.nio.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Locale;

final class DepthEngine {
    static final int S=224,N=96;
    final AtomicBoolean busy=new AtomicBoolean();
    final HandlerThread thread=new HandlerThread("Camera depth",android.os.Process.THREAD_PRIORITY_BACKGROUND);
    final Handler handler;
    final ByteBuffer input=ByteBuffer.allocateDirect(S*S*3).order(ByteOrder.nativeOrder());
    final ByteBuffer output=ByteBuffer.allocateDirect(S*S).order(ByteOrder.nativeOrder());
    ByteBuffer model;
    Interpreter infer;
    float outScale;
    int outZero;
    volatile boolean ready,stopped;
    volatile Frame latest;
    volatile String note="Depth model loading";
    long next;
    int n;long first;
    static final class Frame {
        final float[] meters;
        final ByteBuffer inverse;
        final long time,sensor;
        Frame(float[] m,ByteBuffer i,long time,long sensor){meters=m;inverse=i;this.time=time;this.sensor=sensor;}
        float at(float u,float v){
            if(u<=.026f||u>=.974f||v<=.026f||v>=.974f)return Float.NaN;
            int x=Math.round(u*(N-1)),y=Math.round(v*(N-1));
            float m=meters[y*N+x];
            float lo=m,hi=m;
            for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++){
                float z=meters[(y+j)*N+x+i];lo=Math.min(lo,z);hi=Math.max(hi,z);
            }
            return hi-lo>.22f?Float.NaN:m;
        }
    }
    DepthEngine(Context context){
        thread.start();handler=new Handler(thread.getLooper());Context app=context.getApplicationContext();
        handler.post(()->{
            try(InputStream stream=app.getAssets().open("fastdepth_224.tflite")){
                ByteArrayOutputStream data=new ByteArrayOutputStream();byte[] b=new byte[16384];
                for(int count;(count=stream.read(b))>=0;)data.write(b,0,count);
                byte[] m=data.toByteArray();model=ByteBuffer.allocateDirect(m.length).order(ByteOrder.nativeOrder());
                model.put(m);model.rewind();
                infer=new Interpreter(model,new Interpreter.Options().setNumThreads(2));
                var in=infer.getInputTensor(0);var out=infer.getOutputTensor(0);
                if(in.dataType()!=DataType.UINT8||out.dataType()!=DataType.UINT8||in.numBytes()!=S*S*3||out.numBytes()!=S*S)
                    throw new IllegalStateException("unexpected depth model tensor");
                outScale=out.quantizationParams().getScale();outZero=out.quantizationParams().getZeroPoint();
                ready=true;note="Depth ready";
            }catch(Exception|LinkageError e){note="Depth unavailable: "+e.getClass().getSimpleName();}
        });
    }
    boolean take(long now){return ready&&!stopped&&now>=next&&busy.compareAndSet(false,true);}
    void submit(int[] pixels,int w,int h,int angle,long sensor,long time){
        next=time+155000000L;
        if(!handler.post(()->{
            try{if(!stopped)run(pixels,w,h,Math.floorMod(angle,360),sensor,time);}
            catch(Exception e){latest=null;note="Depth error: "+e.getClass().getSimpleName();}
            finally{busy.set(false);}
        }))busy.set(false);
    }
    void run(int[] rgb,int w,int h,int angle,long sensor,long time){
        input.rewind();output.rewind();
        for(int y=0;y<S;y++)for(int x=0;x<S;x++){
            float u=(x+.5f)/S,v=(y+.5f)/S;
            float a=u,b=v;
            switch(angle){case 90:a=v;b=1-u;break;case 180:a=1-u;b=1-v;break;case 270:a=1-v;b=u;break;}
            int pixel=rgb[Math.min(h-1,(int)(b*h))*w+Math.min(w-1,(int)(a*w))];
            input.put((byte)(pixel>>16)).put((byte)(pixel>>8)).put((byte)pixel);
        }
        input.rewind();
        infer.run(input,output);
        float[] m=new float[N*N];ByteBuffer inv=ByteBuffer.allocateDirect(N*N);
        for(int y=0;y<N;y++)for(int x=0;x<N;x++){
            float u=(x+.5f)/N,v=(y+.5f)/N,a=u,b=v;
            switch(angle){case 90:a=1-v;b=u;break;case 180:a=1-u;b=1-v;break;case 270:a=v;b=1-u;break;}
            float z=((output.get(Math.min(S-1,(int)(b*S))*S+Math.min(S-1,(int)(a*S)))&255)-outZero)*outScale;
            m[y*N+x]=z;inv.put((byte)DepthFusion.pack(z));
        }
        inv.rewind();latest=new Frame(m,inv,time,sensor);
        if(first==0)first=time;
        if(++n>=5){note=String.format(Locale.US,"Depth %.0f Hz",(n-1)*1e9/Math.max(1,time-first));first=time;n=1;}
    }
    void stop(){stopped=true;handler.post(()->{if(infer!=null)infer.close();thread.quitSafely();});}
}

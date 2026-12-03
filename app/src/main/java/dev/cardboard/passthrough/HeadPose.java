package dev.cardboard.passthrough;
import android.hardware.*;
import android.os.*;

final class HeadPose implements SensorEventListener {
    final SensorManager manager;
    final HandlerThread sensorThread=new HandlerThread("Head pose",android.os.Process.THREAD_PRIORITY_DISPLAY);
    static final int N=256;
    final long[] stamp=new long[N];
    final float[][] data=new float[N][4];
    final float[] temp=new float[4];
    int next,count;
    long gyroTime;
    float gx,gy,gz;
    HeadPose(SensorManager m){manager=m;}
    void start(){
        sensorThread.start();Handler h=new Handler(sensorThread.getLooper());
        Sensor rot=manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        if(rot==null)rot=manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if(rot!=null)manager.registerListener(this,rot,SensorManager.SENSOR_DELAY_FASTEST,0,h);
        Sensor gyro=manager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if(gyro!=null)manager.registerListener(this,gyro,SensorManager.SENSOR_DELAY_FASTEST,0,h);
    }
    void stop(){manager.unregisterListener(this);sensorThread.quitSafely();}
    @Override public synchronized void onSensorChanged(SensorEvent e){
        if(e.sensor.getType()==Sensor.TYPE_GYROSCOPE){gx=e.values[0];gy=e.values[1];gz=e.values[2];gyroTime=e.timestamp;return;}
        if(count>0&&e.timestamp<=stamp[(next+N-1)%N])return;
        SensorManager.getQuaternionFromVector(temp,e.values);
        System.arraycopy(temp,0,data[next],0,4);stamp[next]=e.timestamp;
        next=(next+1)%N;count=Math.min(N,count+1);
    }
    @Override public void onAccuracyChanged(Sensor s,int a){}
    synchronized float[] at(long t){
        if(count<2)return null;
        int last=(next+N-1)%N,oldest=(next+N-count)%N;
        if(t<stamp[oldest]||t>stamp[last]+30000000L)return null;
        if(t>=stamp[last])return data[last].clone();
        for(int m=1;m<count;m++){
            int i=(last+N-m)%N;
            if(stamp[i]<=t){
                int j=(i+1)%N;
                if(stamp[j]-stamp[i]>80000000)return null;
                return Calibration.interp(data[i],data[j],(t-stamp[i])/(float)(stamp[j]-stamp[i]));
            }
        }
        return null;
    }
    synchronized float[] latest(long now){
        if(count==0)return null;
        int i=(next+N-1)%N;
        long poseAge=now-stamp[i],gyroAge=now-gyroTime;
        if(poseAge<0||poseAge>100000000L)return null;
        float[] q=data[i].clone();
        if(gyroAge>=0&&gyroAge<22000000L)
            q=Calibration.predict(q,gx,gy,gz,Math.min(.020,(poseAge+7000000L)/1e9));
        return q;
    }
}

package dev.stereoprobe;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.camera2.*;
import android.hardware.camera2.params.*;
import android.media.*;
import android.os.*;
import android.util.*;
import android.view.*;
import android.widget.*;
import java.nio.ByteBuffer;
import java.util.*;

public class MainActivity extends Activity {
    CameraManager manager;
    final Handler ui = new Handler(Looper.getMainLooper());
    final ArrayList<Pair> pairs = new ArrayList<>();
    final ArrayList<CameraDevice> devices = new ArrayList<>();
    final ArrayList<CameraCaptureSession> sessions = new ArrayList<>();
    final StringBuilder report = new StringBuilder();
    final FrameView[] views = new FrameView[2];
    final ImageReader[] readers = new ImageReader[2];
    final HandlerThread[] workers = new HandlerThread[2];
    final String[] names = new String[2];
    final long[] times = new long[2];
    Spinner picker, resolution, mode;
    int captureMode;
    static final int BOTH=0, A_ONLY=1, B_ONLY=2, ALTERNATE=3, ONE_OUTPUT=4;
    Button switchLens;
    CameraCaptureSession zoomSession;
    CameraDevice zoomDevice;
    float wideRatio;
    boolean zoomWide;
    int zoomSequence;
    final boolean[] greenReported = new boolean[2];
    TextView status, stats, trimLabel;
    CheckBox matched;
    SeekBar trim;
    Button start;
    volatile int generation;
    boolean running;
    double[] optics = {1,1};
    int rotation;
    static class Pair {
        String logical, a, b;
        double fa, fb;
        Pair(String l,String a,String b,double fa,double fb) {
            logical=l; this.a=a; this.b=b; this.fa=fa; this.fb=fb;
        }
        double score(){return Math.abs(fa-23)+Math.abs(fb-15)+(logical==null?3:0);}
        public String toString(){return (logical==null?"Separate IDs":"Logical "+logical)+" | "+a+" ("+Math.round(fa)+"mm eq) + "+b+" ("+Math.round(fb)+"mm eq)";}
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        manager=(CameraManager)getSystemService(CAMERA_SERVICE);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);
        final int side=dp(8), edge=dp(4);
        root.setPadding(side,edge,side,edge);root.setBackgroundColor(0xff101319);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets)->{
                Insets safe=insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(side+safe.left,edge+safe.top,side+safe.right,edge+safe.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER_VERTICAL);
        picker=new Spinner(this,Spinner.MODE_DIALOG);picker.setPrompt("Choose rear camera pair"); controls.addView(picker,new LinearLayout.LayoutParams(0,-2,1));
        resolution=new Spinner(this);controls.addView(resolution);
        resolution.setAdapter(adapter(Arrays.asList("640 × 480","320 × 240","1280 × 720")));
        start=new Button(this);start.setText("Start");start.setEnabled(false);controls.addView(start);
        Button copy=new Button(this);copy.setText("Copy log");controls.addView(copy);
        root.addView(controls);
        LinearLayout options=new LinearLayout(this);options.setGravity(Gravity.CENTER_VERTICAL);
        matched=new CheckBox(this);matched.setText("Match FOV");matched.setChecked(true);options.addView(matched);
        trimLabel=new TextView(this);trimLabel.setText("Crop trim 1.00×");options.addView(trimLabel);
        trim=new SeekBar(this);trim.setMax(100);trim.setProgress(50);options.addView(trim,new LinearLayout.LayoutParams(0,-2,1));
        stats=new TextView(this);stats.setText("30 FPS target");options.addView(stats);
        mode=new Spinner(this,Spinner.MODE_DIALOG);mode.setPrompt("Choose streams to test");
        mode.setAdapter(adapter(Arrays.asList("Both", "A only", "B only", "Alternate A/B", "One output: lens switch"))); options.addView(mode,0);
        switchLens=new Button(this);switchLens.setText("Try ultrawide");switchLens.setVisibility(View.GONE);options.addView(switchLens,1);
        switchLens.setOnClickListener(v->{if(zoomSession!=null)requestZoom(!zoomWide,generation);});
        root.addView(options);
        LinearLayout panes=new LinearLayout(this);panes.setOrientation(0);
        for(int i=0;i<2;i++){views[i]=new FrameView(this);panes.addView(views[i],new LinearLayout.LayoutParams(0,-1,1));}
        root.addView(panes,new LinearLayout.LayoutParams(-1,0,1));
        status=new TextView(this);status.setTextColor(0xffc5ccd7);status.setMaxLines(3);root.addView(status);
        setContentView(root);
        root.requestApplyInsets();
        start.setOnClickListener(v->{if(running)stop("Stopped");else begin();});
        copy.setOnClickListener(v->{String txt=report.toString()+"\n"+stats.getText()+"\n"+status.getText();((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Stereo Probe",txt));Toast.makeText(this,"Diagnostic copied",Toast.LENGTH_SHORT).show();});
        matched.setOnCheckedChangeListener((v,c)->updateCrop());
        trim.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean u){updateCrop();}
            public void onStartTrackingTouch(SeekBar s){} public void onStopTrackingTouch(SeekBar s){}
        });
        picker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> a,View v,int p,long id){if(!running && p>=0 && p<pairs.size())status.setText(pairs.get(p).toString());}
            public void onNothingSelected(AdapterView<?> a){}
        });
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{Manifest.permission.CAMERA},1);else discover();
        ui.postDelayed(tick,1000);
    }
    int dp(float d){return Math.round(d*getResources().getDisplayMetrics().density);}
    ArrayAdapter<String> adapter(List<String> items){ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,items);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);return a;}
    void log(String s){report.append(s).append('\n');Log.i("StereoProbe",s);}
    CameraCharacteristics cc(String id) throws CameraAccessException{return manager.getCameraCharacteristics(id);}
    double eq(String id) throws CameraAccessException{
        CameraCharacteristics c=cc(id);float[] f=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF s=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if(f==null||f.length==0||s==null||s.getWidth()<=0)return 23;
        return f[0]*36.0/s.getWidth();
    }
    boolean rear(String id) throws CameraAccessException {return Objects.equals(cc(id).get(CameraCharacteristics.LENS_FACING),CameraCharacteristics.LENS_FACING_BACK);}
    void addPair(String logical,String a,String b) throws CameraAccessException{
        double x=eq(a),y=eq(b);
        // Prefer the main lens first; preserve all choices including telephoto.
        if(Math.abs(x-23)>Math.abs(y-23)){String t=a;a=b;b=t;double d=x;x=y;y=d;}
        pairs.add(new Pair(logical,a,b,x,y));
    }
    void describe(String id) throws CameraAccessException{
        CameraCharacteristics c=cc(id);
        log("ID "+id+" rear="+rear(id)+" eq="+eq(id)+" physical="+c.getPhysicalCameraIds()+" focal="+Arrays.toString(c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS))+" sensor="+c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE));
        log("  active="+c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)+" intrinsics="+Arrays.toString(c.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION))+" distortion="+Arrays.toString(c.get(CameraCharacteristics.LENS_DISTORTION))+" poseR="+Arrays.toString(c.get(CameraCharacteristics.LENS_POSE_ROTATION))+" poseT="+Arrays.toString(c.get(CameraCharacteristics.LENS_POSE_TRANSLATION))+" poseRef="+c.get(CameraCharacteristics.LENS_POSE_REFERENCE)+" sync="+c.get(CameraCharacteristics.LOGICAL_MULTI_CAMERA_SENSOR_SYNC_TYPE));
        log("  fps="+Arrays.toString(c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)));
    }
    void discover(){
        pairs.clear();report.setLength(0);log(Build.MANUFACTURER+" "+Build.MODEL+" / Android "+Build.VERSION.RELEASE);
        try{
            String[] ids=manager.getCameraIdList();Set<String> seen=new HashSet<>();List<String> backs=new ArrayList<>();
            for(String id:ids){
                if(seen.add(id))describe(id);
                if(!rear(id))continue;
                backs.add(id);List<String> p=new ArrayList<>();
                for(String physical:cc(id).getPhysicalCameraIds())if(rear(physical)){p.add(physical);if(seen.add(physical))describe(physical);}
                for(int i=0;i<p.size();i++)for(int j=i+1;j<p.size();j++)addPair(id,p.get(i),p.get(j));
            }
            if(Build.VERSION.SDK_INT>=30)log("Advertised concurrent IDs: "+manager.getConcurrentCameraIds());
            for(int i=0;i<backs.size();i++)for(int j=i+1;j<backs.size();j++)addPair(null,backs.get(i),backs.get(j));
            pairs.sort(Comparator.comparingDouble(Pair::score));
            ArrayList<String> labels=new ArrayList<>();for(Pair p:pairs)labels.add(p.toString());
            if(labels.isEmpty())labels.add("No rear camera pair exposed");
            picker.setAdapter(adapter(labels));start.setEnabled(!pairs.isEmpty());
            status.setText(pairs.isEmpty()?"HyperOS did not expose two rear cameras. Copy log.":"Select pair, then Start. Both feeds are real cameras.");
        }catch(Exception e){log("Discovery: "+e);status.setText("Discovery failed: "+e);start.setEnabled(false);}
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==1&&g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)discover();else status.setText("Camera permission required");}
    List<Size> sizes(String id) throws CameraAccessException{
        StreamConfigurationMap m=cc(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size[] s=m==null?null:m.getOutputSizes(ImageFormat.YUV_420_888);
        return s==null?Collections.emptyList():Arrays.asList(s);
    }
    Size size(Pair p,int selected) throws CameraAccessException{
        if(selected==ONE_OUTPUT)return nearestSize(new ArrayList<>(sizes(p.logical)));
        List<Size> a=new ArrayList<>(sizes(selected==2?p.b:p.a));
        if(selected==BOTH||selected==ALTERNATE)a.retainAll(sizes(p.b));
        if((selected==BOTH||selected==ALTERNATE)&&p.logical!=null)a.retainAll(sizes(p.logical));
        return nearestSize(a);
    }
    Size nearestSize(List<Size> a){
        int[] w={640,320,1280},h={480,240,720};int q=resolution.getSelectedItemPosition();
        Size wanted=new Size(w[q],h[q]);if(a.contains(wanted))return wanted;
        a.sort(Comparator.comparingDouble(s->Math.abs(Math.log((double)s.getWidth()/wanted.getWidth()))+Math.abs(Math.log((double)s.getHeight()/wanted.getHeight()))));
        if(a.isEmpty())throw new IllegalStateException("No common YUV stream size");
        return a.get(0);
    }
    int orientation(String id)throws CameraAccessException{
        Integer s=cc(id).get(CameraCharacteristics.SENSOR_ORIENTATION);
        return ((s==null?90:s)-getWindowManager().getDefaultDisplay().getRotation()*90+360)%360;
    }
    void begin(){
        if(pairs.isEmpty())return;
        Pair p=pairs.get(picker.getSelectedItemPosition());
        captureMode=mode.getSelectedItemPosition();
        if(captureMode==ONE_OUTPUT&&(Build.VERSION.SDK_INT<30||p.logical==null)){
            status.setText("One output needs Android 11+ and a Logical camera pair.");return;
        }
        if(captureMode==ALTERNATE&&p.logical==null){
            status.setText("Alternate A/B needs a logical camera pair. Choose a pair labeled Logical.");
            return;
        }
        int g=++generation;running=true;start.setText("Stop");picker.setEnabled(false);resolution.setEnabled(false);mode.setEnabled(false);
        int[] indices=(captureMode==BOTH||captureMode==ALTERNATE)?new int[]{0,1}:(captureMode==B_ONLY?new int[]{1}:new int[]{0});
        Arrays.fill(greenReported,false);
        try{
            Size s=size(p,captureMode);names[0]=p.a;names[1]=p.b;optics[0]=p.fa;optics[1]=p.fb;
            if(captureMode==ONE_OUTPUT){
                Range<Float> ratios=cc(p.logical).get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                log("Logical zoom ratio range: "+ratios);
                if(ratios==null||ratios.getLower()>=1f||!ratios.contains(1f))
                    throw new IllegalStateException("Logical camera does not expose ultrawide zoom");
                wideRatio=ratios.getLower();
                views[1].setVisibility(View.GONE);
                switchLens.setVisibility(View.VISIBLE);switchLens.setEnabled(false);
            }
            log("Opening "+p+" at "+s+" | Mode: "+mode.getSelectedItem());status.setText("Opening "+p+" at "+s);
            synchronized(times){Arrays.fill(times,0);}
            for(int i=0;i<2;i++)views[i].reset("Not requested",0);
            for(int i:indices){
                views[i].reset(captureMode==ONE_OUTPUT?"Logical "+p.logical:names[i],orientation(captureMode==ONE_OUTPUT?p.logical:names[i]));
                readers[i]=ImageReader.newInstance(s.getWidth(),s.getHeight(),ImageFormat.YUV_420_888,3);
                workers[i]=new HandlerThread("YUV-"+i);workers[i].start();
                final int index=i;
                readers[i].setOnImageAvailableListener(r->readFrame(r,index,g),new Handler(workers[i].getLooper()));
            }
            updateCrop();
            if(p.logical!=null)open(p.logical,p,indices,g);
            else for(int i:indices)open(names[i],p,new int[]{i},g);
        }catch(Exception e){fail(g,"Start: "+e);}
    }
    void open(String id,Pair p,int[] indices,int g)throws CameraAccessException{
        manager.openCamera(id,new CameraDevice.StateCallback(){
            public void onOpened(CameraDevice d){if(g!=generation){d.close();return;}devices.add(d);configure(d,p,indices,g);}
            public void onDisconnected(CameraDevice d){d.close();fail(g,"Disconnected camera "+id);}
            public void onError(CameraDevice d,int e){d.close();fail(g,"Camera "+id+" error "+e+" (HAL may block dual access)");}
        },ui);
    }
    Range<Integer> fps(String id)throws CameraAccessException{
        Range<Integer>[] rs=cc(id).get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if(rs==null)return null;Range<Integer> best=null;int score=Integer.MAX_VALUE;
        for(Range<Integer> r:rs){int n=Math.abs(r.getUpper()-30)*10+Math.abs(r.getLower()-30);if(n<score){best=r;score=n;}}
        return best;
    }
    void configure(CameraDevice d,Pair p,int[] indices,int g){
        try{
            List<OutputConfiguration> outputs=new ArrayList<>();
            CaptureRequest.Builder req=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            for(int i:indices){
                Surface sf=readers[i].getSurface();OutputConfiguration oc=new OutputConfiguration(sf);
                if(p.logical!=null&&captureMode!=ONE_OUTPUT)oc.setPhysicalCameraId(names[i]);outputs.add(oc);req.addTarget(sf);
            }
            Range<Integer> r=fps(d.getId());if(r!=null)req.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,r);
            log("Requested AE FPS "+d.getId()+": "+r);
            SessionConfiguration cfg=new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,outputs,command->ui.post(command),new CameraCaptureSession.StateCallback(){
                public void onConfigured(CameraCaptureSession s){
                    if(g!=generation){s.close();return;}
                    sessions.add(s);
                    try{
                        if(captureMode==ONE_OUTPUT){
                            zoomDevice=d;zoomSession=s;requestZoom(false,g);
                        }else if(captureMode==ALTERNATE){
                            List<CaptureRequest> burst=new ArrayList<>(2);
                            for(int i:indices){
                                CaptureRequest.Builder one=d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                one.addTarget(readers[i].getSurface());
                                one.setTag("Lens "+names[i]);
                                if(r!=null)one.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,r);
                                burst.add(one.build());
                            }
                            s.setRepeatingBurst(burst,new CameraCaptureSession.CaptureCallback(){
                                int failures=0;
                                @Override public void onCaptureFailed(CameraCaptureSession ss,CaptureRequest rq,CaptureFailure f){
                                    if(g==generation&&failures++<6)log("Alternate capture failed: "+rq.getTag()+" frame "+f.getFrameNumber()+" reason "+f.getReason());
                                }
                                @Override public void onCaptureBufferLost(CameraCaptureSession ss,CaptureRequest rq,Surface target,long frame){
                                    if(g==generation&&failures++<6)log("Alternate buffer lost: "+rq.getTag()+" frame "+frame);
                                }
                            },ui);
                            status.setText("Alternating A → B in one session; waiting for both feeds");
                            log("Alternating session "+d.getId()+" | A="+names[0]+" B="+names[1]+" | one output per request");
                        }else{
                            s.setRepeatingRequest(req.build(),null,ui);
                            status.setText("Streaming "+p+" | Match FOV is display crop only");log("Streaming session "+d.getId());
                        }
                    }catch(Exception e){fail(g,"Repeating request: "+e);}
                }
                public void onConfigureFailed(CameraCaptureSession s){s.close();fail(g,"Session rejected by camera HAL. Try another pair or lower resolution.");}
            });
            d.createCaptureSession(cfg);
        }catch(Exception e){fail(g,"Configure: "+e);}
    }
    void requestZoom(boolean wide,int g){
        if(g!=generation||zoomSession==null||zoomDevice==null)return;
        final int seq=++zoomSequence;
        final float ratio=wide?wideRatio:1f;
        final String expected=names[wide?1:0];
        final long started=SystemClock.elapsedRealtime();
        try{
            CaptureRequest.Builder one=zoomDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            one.addTarget(readers[0].getSurface());
            one.set(CaptureRequest.CONTROL_ZOOM_RATIO,ratio);
            Range<Integer> range=fps(zoomDevice.getId());
            if(range!=null)one.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,range);
            zoomWide=wide;
            switchLens.setText(wide?"Try main":"Try ultrawide");switchLens.setEnabled(true);
            status.setText("Requested zoom "+ratio+"×; waiting for active lens ID");
            log("One output request zoom "+ratio+" expected physical ID "+expected);
            zoomSession.setRepeatingRequest(one.build(),new CameraCaptureSession.CaptureCallback(){
                String lastState="";
                boolean confirmed;
                @Override public void onCaptureCompleted(CameraCaptureSession ss,CaptureRequest rq,TotalCaptureResult result){
                    if(g!=generation||seq!=zoomSequence)return;
                    String active=result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
                    Float actual=result.get(CaptureResult.CONTROL_ZOOM_RATIO);
                    String state="Requested "+ratio+"× | Reported "+actual+"× | Active lens "+(active==null?"not reported":active);
                    if(!state.equals(lastState)){lastState=state;status.setText(state);log(state);}
                    if(!confirmed&&expected.equals(active)){
                        confirmed=true;log("Matched physical ID "+active+" after "+(SystemClock.elapsedRealtime()-started)+" ms");
                    }
                }
            },ui);
        }catch(Exception ex){fail(g,"One output zoom: "+ex);}
    }
    void readFrame(ImageReader reader,int i,int g){
        try(Image im=reader.acquireLatestImage()){
            if(im==null||g!=generation)return;
            views[i].frame(im,g);
            if(g==generation)synchronized(times){times[i]=im.getTimestamp();}
        }catch(Exception e){if(g==generation)Log.w("StereoProbe","YUV frame error",e);}
    }
    void updateCrop(){
        double t=0.75+trim.getProgress()*0.005;trimLabel.setText(String.format(Locale.US,"Crop trim %.2f×",t));
        int wide=optics[0]<=optics[1]?0:1;
        for(int i=0;i<2;i++){
            views[i].zoom=(float)(matched.isChecked()&&i==wide?Math.max(1,Math.max(optics[0],optics[1])/Math.max(1,Math.min(optics[0],optics[1]))*t):1);
            views[i].invalidate();
        }
    }
    final Runnable tick=new Runnable(){public void run(){
        if(running){
            long a,b;synchronized(times){a=times[0];b=times[1];}
            String dt=a==0||b==0?"—":String.format(Locale.US,"%.1f ms",Math.abs(a-b)/1e6);
            double af=views[0].fps(),bf=views[1].fps();
            stats.setText((captureMode==BOTH||captureMode==ALTERNATE)?String.format(Locale.US,"A %.1f / B %.1f FPS | Δ %s",af,bf,dt):
                    String.format(Locale.US,"%s %.1f FPS",captureMode==ONE_OUTPUT?"Logical":captureMode==1?"A":"B",captureMode==B_ONLY?bf:af));
            if(captureMode==ONE_OUTPUT){ui.postDelayed(this,1000);return;}
            boolean aGreen=views[0].isGreen(),bGreen=views[1].isGreen();
            for(int i=0;i<2;i++)if((i==0?aGreen:bGreen)&&!greenReported[i]){
                greenReported[i]=true;log("Camera "+names[i]+" produced consecutive flat green frames.");
            }
            if(aGreen||bGreen)status.setText((aGreen?(bGreen?"Both cameras":"Camera A"):"Camera B")+" returned flat green frames; buffers are arriving but the image is unusable. Try a single stream or another pair.");
            else if(captureMode==ALTERNATE&&a!=0&&b!=0)status.setText("Alternating buffers | Δ latest timestamp only; not synchronized stereo");
            else if(captureMode==ALTERNATE&&(a!=0||b!=0))status.setText("Alternate mode: waiting for camera "+(a==0?"A":"B")+" buffers");
            else if(captureMode==BOTH&&a!=0&&b!=0)status.setText("Both streams delivering buffers | Δ latest timestamp (not paired)");
            else if((captureMode==1&&a!=0)||(captureMode==2&&b!=0))status.setText("Single camera delivering buffers");
        }else stats.setText("30 FPS target");
        ui.postDelayed(this,1000);
    }};
    void fail(int g,String why){if(g==generation){log(why);stop(why);}}
    void stop(String why){
        ++generation;running=false;zoomSession=null;zoomDevice=null;
        views[1].setVisibility(View.VISIBLE);switchLens.setVisibility(View.GONE);
        for(CameraCaptureSession s:sessions)try{s.close();}catch(Exception ignored){}sessions.clear();
        for(CameraDevice d:devices)try{d.close();}catch(Exception ignored){}devices.clear();
        for(int i=0;i<2;i++){
            if(readers[i]!=null){readers[i].close();readers[i]=null;}
            if(workers[i]!=null){workers[i].quitSafely();workers[i]=null;}
            views[i].reset("Stopped",0);
        }
        start.setText("Start");picker.setEnabled(true);resolution.setEnabled(true);mode.setEnabled(true);status.setText(why);
    }
    @Override protected void onPause(){super.onPause();if(running)stop("Paused");}
    @Override protected void onDestroy(){ui.removeCallbacks(tick);super.onDestroy();}
    final class FrameView extends View{
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        Bitmap bmp;int[] rgba;byte[][] buffers=new byte[3][];int rotation;
        String label="Waiting";volatile float zoom=1;int frames, greenFrames;long last=SystemClock.elapsedRealtime();
        FrameView(Context c){super(c);}
        synchronized void reset(String s,int r){label=s;rotation=r;bmp=null;frames=0;greenFrames=0;last=SystemClock.elapsedRealtime();invalidate();}
        synchronized double fps(){long now=SystemClock.elapsedRealtime();double n=frames*1000.0/Math.max(1,now-last);frames=0;last=now;return n;}
        synchronized boolean isGreen(){return greenFrames>=5;}
        synchronized void frame(Image im,int g){
            if(g!=generation)return;
            int w=im.getWidth(),h=im.getHeight();Image.Plane[] p=im.getPlanes();
            if(p.length!=3)return;
            for(int j=0;j<3;j++){ByteBuffer bb=p[j].getBuffer();int n=bb.remaining();if(buffers[j]==null||buffers[j].length!=n)buffers[j]=new byte[n];bb.get(buffers[j]);}
            if(bmp==null||bmp.getWidth()!=w||bmp.getHeight()!=h){bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);rgba=new int[w*h];}
            int ys=p[0].getRowStride(),us=p[1].getRowStride(),vs=p[2].getRowStride();
            int yp=p[0].getPixelStride(),up=p[1].getPixelStride(),vp=p[2].getPixelStride();
            byte[] yb=buffers[0],ub=buffers[1],vb=buffers[2];
            for(int y=0;y<h;y++){
                int yr=y*ys,ur=(y/2)*us,vr=(y/2)*vs;
                for(int x=0;x<w;x++){
                    int Y=Math.max(0,(yb[yr+x*yp]&255)-16),U=(ub[ur+(x/2)*up]&255)-128,V=(vb[vr+(x/2)*vp]&255)-128;
                    int l=298*Y;int r=clamp((l+409*V+128)>>8),green=clamp((l-100*U-208*V+128)>>8),b=clamp((l+516*U+128)>>8);
                    rgba[y*w+x]=0xff000000|(r<<16)|(green<<8)|b;
                }
            }
            int samples=0, greenSamples=0, minG=255, maxG=0;
            for(int j=1;j<=8;j++)for(int i=1;i<=8;i++){
                int rgb=rgba[(j*h/9)*w+i*w/9], red=(rgb>>>16)&255, gr=(rgb>>>8)&255, blue=rgb&255;
                samples++;
                if(gr>=65&&gr-red>=55&&gr-blue>=55)greenSamples++;
                minG=Math.min(minG,gr);maxG=Math.max(maxG,gr);
            }
            greenFrames=greenSamples>=samples-1&&maxG-minG<=18?Math.min(5,greenFrames+1):0;
            bmp.setPixels(rgba,0,w,0,0,w,h);frames++;postInvalidateOnAnimation();
        }
        int clamp(int x){return Math.max(0,Math.min(255,x));}
        @Override protected synchronized void onDraw(Canvas c){
            super.onDraw(c);c.drawColor(0xff090b10);
            if(bmp!=null){
                int w=bmp.getWidth(),h=bmp.getHeight();boolean swap=rotation%180!=0;
                float rw=swap?h:w,rh=swap?w:h;
                float fit=Math.min((getWidth()-4)/rw,(getHeight()-30)/rh);
                float vw=rw*fit,vh=rh*fit,cx=getWidth()/2f,cy=getHeight()/2f-6;
                c.save();c.clipRect(cx-vw/2,cy-vh/2,cx+vw/2,cy+vh/2);c.translate(cx,cy);c.rotate(rotation);c.scale(fit*zoom,fit*zoom);paint.setColor(Color.WHITE);
                c.drawBitmap(bmp,null,new RectF(-w/2f,-h/2f,w/2f,h/2f),paint);c.restore();
                paint.setColor(0x88ffffff);paint.setStrokeWidth(1);c.drawLine(cx-10,cy,cx+10,cy,paint);c.drawLine(cx,cy-10,cx,cy+10,paint);
            }
            paint.setColor(Color.WHITE);paint.setTextSize(24);c.drawText(label+"  "+String.format(Locale.US,"%.2f×",zoom),12,getHeight()-8,paint);
        }
    }
}

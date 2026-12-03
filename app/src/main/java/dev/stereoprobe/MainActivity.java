package dev.stereoprobe;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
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
    Button depthShot, flashRef, flashLiveButton;
    boolean liveFlash, liveStarted;
    int liveFrames;
    long liveLastMs;
    FlashMath.Live liveMap;
    FlashMath.Average flashAverage;
    static final int FLASH_SAMPLES=7;
    static final int FLASH_MODE=5, FLASH_MAIN_MODE=6, F_OFF_A=4,F_ON=5,F_OFF_B=6,F_WORK=7;
    boolean flashMode, flashWide, flashReady;
    volatile int flashToken;
    float flashReference;
    FlashMath.Map flashMap;
    GrayFrame flashA, flashOn;
    final LinkedHashMap<Long,FlashMeta> flashResults=new LinkedHashMap<>();
    FlashMeta metaA, metaOn;
    static final class FlashMeta {
        final long exposure; final int iso; final Integer boost; final RggbChannelVector wb;
        FlashMeta(Long e,Integer i,Integer gain,RggbChannelVector color){
            exposure=e==null?0:e;iso=i==null?0:i;boost=gain;wb=color;
        }
        boolean valid(){return exposure>0&&iso>0;}
        static boolean close(double a,double b,double tolerance){
            return Math.abs(a-b)<=tolerance*Math.max(Math.abs(a),Math.abs(b));
        }
        boolean matches(FlashMeta other){
            if(other==null||!valid()||!other.valid()||!close(exposure,other.exposure,.01)
                    ||!close(iso,other.iso,.01))return false;
            if(boost!=null&&other.boost!=null&&!close(boost,other.boost,.01))return false;
            if(wb!=null&&other.wb!=null){
                for(int i=0;i<4;i++)if(!close(wb.getComponent(i),other.wb.getComponent(i),.02))return false;
            }
            return true;
        }
    }
    static final int NO_SHOT=0, SHOT_MAIN=1, SHOT_WIDE=2, SHOT_WORK=3;
    volatile int shotStage;
    GrayFrame mainShot;
    final LinkedHashMap<Long,GrayFrame> shotImages=new LinkedHashMap<>();
    final LinkedHashMap<Long,Integer> shotResults=new LinkedHashMap<>();
    static final class GrayFrame {
        final int w,h; final byte[] y; final long time;
        GrayFrame(int w,int h,byte[] y,long time){this.w=w;this.h=h;this.y=y;this.time=time;}
    }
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
        mode.setAdapter(adapter(Arrays.asList("Both", "A only", "B only", "Alternate A/B", "One output: lens switch", "Ultrawide + flashlight", "Main + flashlight"))); options.addView(mode,0);
        switchLens=new Button(this);switchLens.setText("Try ultrawide");switchLens.setVisibility(View.GONE);options.addView(switchLens,1);
        switchLens.setOnClickListener(v->{if(zoomSession!=null&&shotStage==NO_SHOT)requestZoom(!zoomWide,generation);});
        depthShot=new Button(this);depthShot.setText("Depth shot");depthShot.setVisibility(View.GONE);options.addView(depthShot,2);
        depthShot.setOnClickListener(v->{if(flashMode)beginFlash(false);else beginDepth();});
        root.addView(options);
        flashRef=new Button(this);flashRef.setText("Set 50 cm reference");flashRef.setVisibility(View.GONE);
        flashRef.setOnClickListener(v->setFlashReference());
        LinearLayout flashRow=new LinearLayout(this);
        flashRow.addView(flashRef,new LinearLayout.LayoutParams(0,-2,1));
        flashLiveButton=new Button(this);flashLiveButton.setText("Live flash");flashLiveButton.setVisibility(View.GONE);
        flashLiveButton.setOnClickListener(v->{
            if(liveFlash){
                abortFlash(generation,"Live stopped. Tap Live flash again to capture a fresh reference.");
            }else beginFlash(true);
        });
        flashRow.addView(flashLiveButton,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(flashRow);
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
        int chosen=mode.getSelectedItemPosition();
        flashWide=chosen==FLASH_MODE;
        flashMode=flashWide||chosen==FLASH_MAIN_MODE;
        captureMode=flashMode?ONE_OUTPUT:mode.getSelectedItemPosition();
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
                if(flashMode){
                    if(!Boolean.TRUE.equals(cc(p.logical).get(CameraCharacteristics.FLASH_INFO_AVAILABLE)))
                        throw new IllegalStateException("Logical rear camera does not expose a flashlight");
                    if(!Boolean.TRUE.equals(cc(p.logical).get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE)))
                        throw new IllegalStateException("Exposure lock is not available on the logical rear camera");
                    if(flashWide&&p.fb>=p.fa)throw new IllegalStateException("Select the logical main + ultrawide pair");
                }
                views[1].setVisibility(View.GONE);
                switchLens.setVisibility(flashMode?View.GONE:View.VISIBLE);switchLens.setEnabled(false);
                depthShot.setText(flashMode?"Flash shot":"Depth shot");
                trimLabel.setVisibility(flashMode?View.GONE:View.VISIBLE);trim.setVisibility(flashMode?View.GONE:View.VISIBLE);
                if(flashMode){
                    flashRef.setVisibility(View.VISIBLE);flashRef.setEnabled(false);
                    flashLiveButton.setVisibility(View.VISIBLE);flashLiveButton.setEnabled(false);
                }
                depthShot.setVisibility(View.VISIBLE);depthShot.setEnabled(false);
                matched.setVisibility(View.GONE);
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
                            zoomDevice=d;zoomSession=s;requestZoom(flashMode&&flashWide,g);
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
            if(flashMode){
                one.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
                one.set(CaptureRequest.CONTROL_AE_LOCK,false);
                one.set(CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);
            }
            switchLens.setText(wide?"Try main":"Try ultrawide");switchLens.setEnabled(shotStage==NO_SHOT);depthShot.setEnabled(shotStage==NO_SHOT&&(!flashMode||flashReady));
            if(!flashMode||!flashReady)status.setText("Requested zoom "+ratio+"×; waiting for active lens ID");
            log("One output request zoom "+ratio+" expected physical ID "+expected);
            zoomSession.setRepeatingRequest(one.build(),new CameraCaptureSession.CaptureCallback(){
                String lastState="";
                boolean confirmed;
                int settle;
                @Override public void onCaptureCompleted(CameraCaptureSession ss,CaptureRequest rq,TotalCaptureResult result){
                    if(g!=generation||seq!=zoomSequence)return;
                    String active=result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
                    Float actual=result.get(CaptureResult.CONTROL_ZOOM_RATIO);
                    String state="Requested "+ratio+"× | Reported "+actual+"× | Active lens "+(active==null?"not reported":active);
                    if(!state.equals(lastState)){lastState=state;if(shotStage==NO_SHOT&&!flashMode)status.setText(state);log(state);}
                    Long ts=result.get(CaptureResult.SENSOR_TIMESTAMP);
                    int stage=shotStage;
                    if(ts!=null&&expected.equals(active)&&((stage==SHOT_MAIN&&!wide)||(stage==SHOT_WIDE&&wide))){
                        shotResults.put(ts,seq);
                        while(shotResults.size()>8)shotResults.remove(shotResults.keySet().iterator().next());
                        matchShot(ts,g);
                    }
                    if(flashMode&&shotStage==NO_SHOT&&!flashReady&&expected.equals(active)){
                        Integer ae=result.get(CaptureResult.CONTROL_AE_STATE);
                        if(++settle>=5&&(ae==null||ae==CaptureResult.CONTROL_AE_STATE_CONVERGED||settle>=16)){
                            flashReady=true;depthShot.setEnabled(true);flashLiveButton.setEnabled(true);
                            status.setText((flashWide?"Ultrawide":"Main camera")+" ready. Brace the phone, then tap Live flash.");
                        }
                    }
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
            int captureStage=shotStage;
            final int token=flashToken;
            if(i==0&&(captureStage==SHOT_MAIN||captureStage==SHOT_WIDE||flashCapture(captureStage))){
                final Image.Plane y=im.getPlanes()[0];
                final int w=im.getWidth(),h=im.getHeight(),rs=y.getRowStride(),ps=y.getPixelStride();
                final ByteBuffer plane=y.getBuffer();
                final int base=plane.position();
                final GrayFrame f;
                if(flashCapture(captureStage)){
                    // Box downsampling trades unused spatial detail for better low-light signal.
                    int step=Math.max(1,(w+239)/240),ow=w/step,oh=h/step;
                    byte[] gray=new byte[ow*oh];
                    for(int row=0;row<oh;row++)for(int x=0;x<ow;x++){
                        int sum=0;
                        for(int j=0;j<step;j++)for(int k=0;k<step;k++)
                            sum+=plane.get(base+(row*step+j)*rs+(x*step+k)*ps)&255;
                        gray[row*ow+x]=(byte)((sum+step*step/2)/(step*step));
                    }
                    f=new GrayFrame(ow,oh,gray,im.getTimestamp());
                }else{
                    byte[] gray=new byte[w*h];
                    for(int row=0;row<h;row++)for(int x=0;x<w;x++)gray[row*w+x]=plane.get(base+row*rs+x*ps);
                    f=new GrayFrame(w,h,gray,im.getTimestamp());
                }
                ui.post(()->{
                    if(g!=generation||shotStage!=captureStage
                            ||(flashCapture(captureStage)&&token!=flashToken))return;
                    shotImages.put(f.time,f);
                    while(shotImages.size()>8)shotImages.remove(shotImages.keySet().iterator().next());
                    if(flashCapture(captureStage))matchFlash(f.time,g);else matchShot(f.time,g);
                });
            }
            views[i].frame(im,g);
            if(g==generation)synchronized(times){times[i]=im.getTimestamp();}
        }catch(Exception e){if(g==generation)Log.w("StereoProbe","YUV frame error",e);}
    }
    static boolean flashCapture(int stage){return stage>=F_OFF_A&&stage<=F_OFF_B;}
    void beginFlash(boolean live){
        if(!flashMode||!flashReady||zoomSession==null||shotStage!=NO_SHOT)return;
        final int g=generation,token=++flashToken;
        flashMap=null;flashRef.setEnabled(false);depthShot.setEnabled(false);
        liveFlash=live;liveStarted=false;liveFrames=0;liveMap=null;
        flashLiveButton.setText(live?"Stop live":"Live flash");flashLiveButton.setEnabled(live);
        flashA=null;flashOn=null;metaA=null;metaOn=null;
        views[1].setVisibility(View.VISIBLE);views[1].reset("Hold still…",0);
        flashRequest(F_OFF_A,g);
        ui.postDelayed(()->{
            if(g==generation&&token==flashToken&&flashCapture(shotStage)&&!liveStarted)
                abortFlash(g,"Timed out waiting for a verified flash captures. Copy log.");
        },3600);
    }
    void flashRequest(int stage,int g){
        if(g!=generation)return;
        shotStage=stage;shotImages.clear();flashResults.clear();flashAverage=null;
        final int seq=++zoomSequence;
        final boolean on=stage==F_ON;
        final int lamp=on?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF;
        final boolean awb;
        try{
            CameraCharacteristics chars=cc(zoomDevice.getId());
            awb=Boolean.TRUE.equals(chars.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE));
            CaptureRequest.Builder request=zoomDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            request.addTarget(readers[0].getSurface());
            request.set(CaptureRequest.CONTROL_ZOOM_RATIO,flashWide?wideRatio:1f);
            final String expected=names[flashWide?1:0];
            request.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
            request.set(CaptureRequest.CONTROL_AE_LOCK,true);
            if(awb)request.set(CaptureRequest.CONTROL_AWB_LOCK,true);
            request.set(CaptureRequest.FLASH_MODE,lamp);
            Range<Integer> range=fps(zoomDevice.getId());
            if(range!=null)request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,range);
            status.setText(on?"Torch on • hold still":stage==F_OFF_A?"Capturing baseline • hold still":"Torch off • checking motion");
            log("Flash stage "+stage+" requested mode="+lamp+" on physical "+expected+" AE lock, AWB lock="+awb);
            zoomSession.setRepeatingRequest(request.build(),new CameraCaptureSession.CaptureCallback(){
                int stable,seen;
                @Override public void onCaptureCompleted(CameraCaptureSession session,CaptureRequest rq,TotalCaptureResult result){
                    if(g!=generation||seq!=zoomSequence||shotStage!=stage)return;
                    String active=result.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
                    Integer fm=result.get(CaptureResult.FLASH_MODE);
                    Long ts=result.get(CaptureResult.SENSOR_TIMESTAMP);
                    FlashMeta m=new FlashMeta(result.get(CaptureResult.SENSOR_EXPOSURE_TIME),result.get(CaptureResult.SENSOR_SENSITIVITY),
                        result.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST),result.get(CaptureResult.COLOR_CORRECTION_GAINS));
                    if(++seen==1||seen==8)log("Flash result "+stage+" lens="+active+" mode="+fm
                        +" state="+result.get(CaptureResult.FLASH_STATE)+" shutter ns="+m.exposure+" ISO="+m.iso
                        +" AE lock="+result.get(CaptureResult.CONTROL_AE_LOCK));
                    if(ts==null||!expected.equals(active)||(fm!=null&&fm!=lamp)||!m.valid()
                            ||Boolean.FALSE.equals(result.get(CaptureResult.CONTROL_AE_LOCK))
                            ||(awb&&Boolean.FALSE.equals(result.get(CaptureResult.CONTROL_AWB_LOCK)))){stable=0;return;}
                    if(++stable<4)return;
                    flashResults.put(ts,m);
                    while(flashResults.size()>8)flashResults.remove(flashResults.keySet().iterator().next());
                    matchFlash(ts,g);
                }
            },ui);
            if(on)ui.postDelayed(()->{
                if(g==generation&&seq==zoomSequence&&shotStage==F_ON&&!liveStarted)
                    abortFlash(g,"Torch capture timed out or switched away from the selected lens.");
            },1400);
        }catch(Exception e){abortFlash(g,"Torch request failed: "+e);}
    }
    void abortFlash(int g,String message){
        if(g!=generation)return;
        ++flashToken;shotStage=NO_SHOT;
        flashA=null;flashOn=null;metaA=null;metaOn=null;flashResults.clear();shotImages.clear();
        flashAverage=null;liveFlash=false;liveStarted=false;liveMap=null;
        flashLiveButton.setText("Live flash");flashLiveButton.setEnabled(flashReady);
        views[1].reset("No flash result",0);
        requestZoom(flashWide,g); // restores unlocked torch-off preview; request failure closes the camera
        if(g==generation){status.setText(message);log(message);}
    }
    void matchFlash(long ts,int g){
        FlashMeta meta=flashResults.get(ts);
        GrayFrame frame=shotImages.get(ts);
        if(g!=generation||meta==null||frame==null)return;
        flashResults.remove(ts);shotImages.remove(ts);
        if(shotStage==F_OFF_A&&metaA==null)metaA=meta;
        if(metaA==null||!meta.matches(metaA)){abortFlash(g,"Exposure or white balance changed. Refresh the reference and retry.");return;}
        if(shotStage==F_ON&&liveFlash){showLiveFlash(frame,g);return;}
        if(flashAverage==null)flashAverage=new FlashMath.Average(frame);
        if(!flashAverage.add(frame))return;
        if(flashAverage.count<FLASH_SAMPLES)return;
        frame=flashAverage.finish();
        if(shotStage==F_OFF_A){flashA=frame;flashRequest(F_ON,g);return;}
        if(shotStage==F_ON){flashOn=frame;metaOn=meta;flashRequest(F_OFF_B,g);return;}
        if(shotStage!=F_OFF_B||flashA==null||flashOn==null)return;
        final GrayFrame a=flashA,b=flashOn,c=frame;
        final FlashMeta exposure=metaOn;
        flashA=null;flashOn=null;metaA=null;metaOn=null;shotStage=F_WORK;
        requestZoom(flashWide,g); // turn the lamp off and release the locks before any processing
        if(g!=generation)return;
        double gap=(c.time-a.time)/1e6;
        if(a.time>=b.time||b.time>=c.time||gap>2500){
            abortFlash(g,"Flash frames arrived too far apart. Retry on a steady surface.");return;
        }
        final int rot=views[0].rotation,token=flashToken;
        status.setText("Torch off. Processing three matched frames…");
        new Thread(()->{
            try{
                FlashMath.Map map=FlashMath.estimate(a,b,c,exposure.exposure*1e-6*exposure.iso/100.0);
                ui.post(()->{
                    if(g!=generation||token!=flashToken)return;
                    shotStage=NO_SHOT;depthShot.setEnabled(true);flashLiveButton.setEnabled(true);flashMap=map;
                    flashRef.setEnabled(map.failure==null&&map.center>0);
                    views[1].setMap(map.rgb,map.w,map.h,rot,"Flash proximity");
                    String summary=map.failure!=null?map.failure:
                        String.format(Locale.US,"%.0f ms • %.0f%% usable • warm = stronger return, gray = unknown",gap,map.coverage*100);
                    status.setText(summary+(map.failure==null?flashDistance():""));log(summary);
                });
            }catch(RuntimeException e){ui.post(()->abortFlash(g,"Flash processing failed: "+e));}
        },"FlashDepth").start();
    }
    void showLiveFlash(GrayFrame frame,int g){
        if(flashA==null)return;
        if(liveMap==null){
            liveMap=new FlashMath.Live(flashA);
            liveStarted=true;
            watchLiveFlash(g,flashToken);
            status.setText("Live torch return • keep phone still • gray = no reliable signal");
            log("Live torch confirmed on selected lens");
        }
        liveLastMs=SystemClock.elapsedRealtime();
        int[] pixels=liveMap.update(frame);
        if(pixels==null)return;
        views[1].setMap(pixels,liveMap.w,liveMap.h,views[0].rotation,"Live proximity");
        liveFrames++;
    }
    void watchLiveFlash(int g,int token){
        ui.postDelayed(()->{
            if(g!=generation||token!=flashToken||!liveStarted)return;
            if(SystemClock.elapsedRealtime()-liveLastMs>1100)
                abortFlash(g,"Live stopped: no verified torch frames.");
            else watchLiveFlash(g,token);
        },1250);
    }
    String flashDistance(){
        return flashMap!=null&&flashMap.center>0&&flashReference>0?
            String.format(Locale.US," • center ≈ %.2f m (same finish only)",.5*Math.sqrt(flashReference/flashMap.center)):"";
    }
    void setFlashReference(){
        if(flashMap==null||flashMap.failure!=null||flashMap.center<=0)return;
        new AlertDialog.Builder(this).setTitle("50 cm reference")
            .setMessage("Use a matte sample 50 cm from the phone, aligned with the center crosshair. The distance estimate only transfers to similarly bright, similarly angled surfaces.")
            .setNegativeButton("Cancel",null).setPositiveButton("Use this shot",(d,w)->{
                if(flashMap==null||flashMap.center<=0)return;
                flashReference=flashMap.center;
                flashRef.setText("Update 50 cm reference");status.setText("Reference saved for this session"+flashDistance());
                log("Flash reference set at 0.50 m");
            }).show();
    }
    void beginDepth(){
        if(zoomSession==null||shotStage!=NO_SHOT)return;
        int g=generation;
        mainShot=null;shotImages.clear();shotResults.clear();
        shotStage=SHOT_MAIN;
        views[1].setVisibility(View.VISIBLE);views[1].reset("Capturing stereo pair",0);
        status.setText("Hold phone and scene still. Capturing main, then ultrawide…");
        requestZoom(false,g);
        ui.postDelayed(()->{
            if(g==generation&&(shotStage==SHOT_MAIN||shotStage==SHOT_WIDE)){
                shotStage=NO_SHOT;mainShot=null;shotImages.clear();shotResults.clear();
                switchLens.setEnabled(true);depthShot.setEnabled(true);
                status.setText("No timestamp-matched frame from expected lens. Retry with phone held still.");
                log("Depth capture timeout");
            }
        },3800);
    }
    void matchShot(long ts,int g){
        GrayFrame frame=shotImages.get(ts);
        Integer seq=shotResults.get(ts);
        if(g!=generation||seq==null||seq!=zoomSequence||frame==null)return;
        shotImages.clear();shotResults.clear();
        if(shotStage==SHOT_MAIN){
            mainShot=frame;shotStage=SHOT_WIDE;
            requestZoom(true,g);
            return;
        }
        if(shotStage!=SHOT_WIDE||mainShot==null)return;
        GrayFrame a=mainShot,b=frame;
        mainShot=null;shotStage=SHOT_WORK;
        double gap=(b.time-a.time)/1e6;
        if(gap<=0||gap>900){
            shotStage=NO_SHOT;switchLens.setEnabled(true);depthShot.setEnabled(true);
            status.setText("Rejected pair: invalid or excessive exposure gap.");log("Rejected exposure gap "+gap+" ms");return;
        }
        status.setText(String.format(Locale.US,"Matched lenses • %.0f ms between sensor timestamps • processing…",gap));
        final float extra=(trim.getProgress()-50)/100f;
        try{
            Lens la=lens(names[0],a),lb=lens(names[1],b);
            float[] pa=cc(names[0]).get(CameraCharacteristics.LENS_POSE_TRANSLATION);
            float[] pb=cc(names[1]).get(CameraCharacteristics.LENS_POSE_TRANSLATION);
            if(pa==null||pb==null)throw new IllegalStateException("Lens separation metadata missing");
            float dx=pb[0]-pa[0],dy=pb[1]-pa[1];
            if(Math.hypot(dx,dy)<0.001||Math.min(Math.abs(dx),Math.abs(dy))>0.12*Math.max(Math.abs(dx),Math.abs(dy)))
                throw new IllegalStateException("Unsupported lens baseline for this prototype");
            boolean vertical=Math.abs(dy)>Math.abs(dx);
            int sign=(vertical?dy:dx)<0?1:-1;
            int displayRotation=orientation(names[0]);
            log(String.format(Locale.US,"Depth matched ID %s/%s sensor timestamp gap %.2f ms; %s disparity",names[0],names[1],gap,vertical?"vertical":"horizontal"));
            new Thread(()->{
                try{
                    int[] heat=StereoMath.depth(a,b,la,lb,extra,vertical,sign);
                    int valid=0;for(int color:heat)if(color!=StereoMath.UNKNOWN)valid++;
                    final int count=valid;
                    ui.post(()->{
                        if(g!=generation)return;
                        shotStage=NO_SHOT;switchLens.setEnabled(true);depthShot.setEnabled(true);
                        views[1].setDepth(heat,StereoMath.W,StereoMath.H,displayRotation);
                        String summary=String.format(Locale.US,"%.0f ms apart • %.0f%% matched • warm = near, gray = unknown",gap,100.0*count/heat.length);
                        status.setText(count<heat.length/15?summary+" • try a textured, still scene":summary);
                        log(summary);
                    });
                }catch(RuntimeException e){ui.post(()->{if(g==generation){shotStage=NO_SHOT;switchLens.setEnabled(true);depthShot.setEnabled(true);status.setText("Depth processing failed: "+e.getMessage());log("Depth processing: "+e);}});}
            },"StereoDepth").start();
        }catch(Exception e){
            shotStage=NO_SHOT;switchLens.setEnabled(true);depthShot.setEnabled(true);
            status.setText("Depth calibration: "+e.getMessage());log("Depth calibration: "+e);
        }
    }
    Lens lens(String id,GrayFrame frame)throws CameraAccessException{
        CameraCharacteristics c=cc(id);
        float[] k=c.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION);
        float[] d=c.get(CameraCharacteristics.LENS_DISTORTION);
        Rect active=c.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
        if(active==null)active=c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if(k==null||active==null||k[0]<=0||k[1]<=0)throw new IllegalStateException("Intrinsics unavailable for "+id);
        double scale=Math.max((double)frame.w/active.width(),(double)frame.h/active.height());
        return new Lens(k[0]*scale,k[1]*scale,k[2]*scale+(frame.w-active.width()*scale)/2,
                k[3]*scale+(frame.h-active.height()*scale)/2,d==null?new float[5]:d);
    }
    void updateCrop(){
        if(running&&captureMode==ONE_OUTPUT){
            trimLabel.setText(String.format(Locale.US,"Wide bend %.2f",(trim.getProgress()-50)/100f));
            views[0].zoom=flashMode?(float)(1/FlashMath.CROP):1;
            views[1].zoom=1;views[0].invalidate();views[1].invalidate();return;
        }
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
            if(captureMode==ONE_OUTPUT){
                if(liveStarted){stats.setText(liveFrames+" map FPS");liveFrames=0;}
                ui.postDelayed(this,1000);return;
            }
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
        shotStage=NO_SHOT;mainShot=null;shotImages.clear();shotResults.clear();
        flashResults.clear();flashA=null;flashOn=null;metaA=null;metaOn=null;
        flashAverage=null;liveFlash=false;liveStarted=false;liveMap=null;
        flashLiveButton.setVisibility(View.GONE);flashLiveButton.setText("Live flash");
        ++flashToken;flashReady=false;flashMap=null;flashReference=0;flashRef.setVisibility(View.GONE);
        flashRef.setText("Set 50 cm reference");
        trimLabel.setVisibility(View.VISIBLE);trim.setVisibility(View.VISIBLE);
        views[1].setVisibility(View.VISIBLE);switchLens.setVisibility(View.GONE);
        depthShot.setVisibility(View.GONE);matched.setVisibility(View.VISIBLE);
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
        synchronized void setDepth(int[] pixels,int w,int h,int r){
            setMap(pixels,w,h,r,"Relative depth");
        }
        synchronized void setMap(int[] pixels,int w,int h,int r,String name){
            label=name; rotation=r; zoom=1;
            if(bmp==null||bmp.getWidth()!=w||bmp.getHeight()!=h)bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            bmp.setPixels(pixels,0,w,0,0,w,h);invalidate();
        }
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

    static final class Lens {
        final double fx,fy,cx,cy;
        final float[] d;
        Lens(double fx,double fy,double cx,double cy,float[] d){
            this.fx=fx;this.fy=fy;this.cx=cx;this.cy=cy;this.d=Arrays.copyOf(d,5);
        }
    }
    static final class FlashMath {
        static final double CROP=.78;
        static final int UNKNOWN=0xff252a30;
        static final float[] LINEAR=new float[256];
        static {
            for(int i=0;i<256;i++){
                double v=Math.max(0,Math.min(1,(i-16)/219.0));
                LINEAR[i]=(float)(v<.081?v/4.5:Math.pow((v+.099)/1.099,1/.45));
            }
        }
        static final class Average {
            final int w,h; final int[] sum;
            int count;long time;
            Average(GrayFrame f){w=f.w;h=f.h;sum=new int[w*h];}
            boolean add(GrayFrame f){
                if(f.w!=w||f.h!=h||(count>0&&f.time<=time))return false;
                for(int i=0;i<sum.length;i++)sum[i]+=f.y[i]&255;
                time=f.time;count++;return true;
            }
            GrayFrame finish(){
                byte[] y=new byte[sum.length];
                for(int i=0;i<y.length;i++)y[i]=(byte)((sum[i]+count/2)/count);
                return new GrayFrame(w,h,y,time);
            }
        }
        static final class Live {
            final int w,h,x0,y0; final GrayFrame off;
            final float[] filtered;
            final int[] rgb;
            int frames;
            long ts;
            double white=.06;
            Live(GrayFrame baseline){
                off=baseline;w=Math.max(1,(int)(off.w*CROP));h=Math.max(1,(int)(off.h*CROP));
                x0=(off.w-w)/2;y0=(off.h-h)/2;
                filtered=new float[w*h];rgb=new int[w*h];
            }
            int[] update(GrayFrame on){
                if(on.w!=off.w||on.h!=off.h||(frames>0&&on.time<=ts))return null;
                ts=on.time;frames++;
                int[] hist=new int[64];
                int valid=0;
                for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                    int idx=y*w+x,p=(y+y0)*off.w+x+x0;
                    int fg=on.y[p]&255,bg=off.y[p]&255;
                    if(fg>=230||bg>=225){filtered[idx]=0;continue;}
                    float value=LINEAR[fg]-LINEAR[bg],old=filtered[idx];
                    // Temporal smoothing for weak signals; large scene changes react faster.
                    filtered[idx]=frames==1?value:old+(Math.abs(value-old)>.04f?.68f:.24f)*(value-old);
                    if(filtered[idx]>=.0018f){
                        valid++;hist[Math.min(63,(int)(filtered[idx]*128))]++;
                    }
                }
                if(valid>0&&frames<=12){
                    int i=0,c=0,rank=(valid*9+9)/10;
                    for(;i<63;i++){c+=hist[i];if(c>=rank)break;}
                    double target=Math.max(.009,(i+.5)/128);
                    white=frames==1?target:Math.max(.009,.8*white+.2*target);
                }
                for(int i=0;i<rgb.length;i++)rgb[i]=filtered[i]<.0018f?UNKNOWN:heat(Math.min(1,Math.sqrt(filtered[i]/white)));
                return rgb;
            }
        }
        static class Map {
            final int[] rgb;final int w,h;final float center;final double coverage;final String failure;
            Map(int[] rgb,int w,int h,float center,double coverage,String failure){
                this.rgb=rgb;this.w=w;this.h=h;this.center=center;this.coverage=coverage;this.failure=failure;
            }
        }
        static int block(GrayFrame f,int cx,int cy,int k){
            int sum=0;
            for(int y=cy;y<cy+k;y++)for(int x=cx;x<cx+k;x++)sum+=f.y[y*f.w+x]&255;
            return (sum+k*k/2)/(k*k);
        }
        static Map estimate(GrayFrame a,GrayFrame b,GrayFrame c,double gain){
            if(a.w!=b.w||a.h!=b.h||a.w!=c.w||a.h!=c.h||gain<=0)throw new IllegalArgumentException("Invalid burst");
            int k=Math.max(1,(a.w+399)/400),w=Math.max(1,(int)(a.w*CROP/k)),h=Math.max(1,(int)(a.h*CROP/k));
            int x0=(a.w-w*k)/2,y0=(a.h-h*k)/2,n=w*h;
            int[] out=new int[n];Arrays.fill(out,UNKNOWN);
            float[] values=new float[n],centerSample=new float[n];
            int motion=0,used=0,centerUsed=0,centerTotal=0;
            float peak=0;
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int xx=x0+x*k,yy=y0+y*k,i=y*w+x;
                int offA=block(a,xx,yy,k),on=block(b,xx,yy,k),offB=block(c,xx,yy,k);
                boolean center=Math.abs(x-w/2)<=Math.max(1,w/25)&&Math.abs(y-h/2)<=Math.max(1,h/25);
                if(center)centerTotal++;
                int change=Math.abs(offA-offB);
                if(change>10){motion++;continue;}
                if(change>6||on>=230||offA>=225||offB>=225||on-Math.max(offA,offB)<3)continue;
                // Approximate inverse camera curve. These are ISP luma frames, not linear RAW.
                float delta=LINEAR[on]-(LINEAR[offA]+LINEAR[offB])/2;
                if(delta<.0017f)continue;
                values[i]=delta;used++;peak=Math.max(peak,delta);
                if(center)centerSample[centerUsed++]=(float)(delta/gain);
            }
            double coverage=used/(double)n;
            String error=motion>n*.10?"Phone, scene, or room light changed. Brace the phone and retry.":
                coverage<.012?"Almost no usable flash return. Try a nearby matte target in a dim room.":"";
            if(!error.isEmpty())return new Map(out,w,h,0,coverage,error);
            // Use a scene percentile, not the brightest pixel, so a hot spot does not set the scale.
            float[] sorted=new float[used];int j=0;
            for(float q:values)if(q>0)sorted[j++]=q;
            Arrays.sort(sorted);float white=Math.max(.012f,Math.min(peak,sorted[(int)((used-1)*.92)]));
            for(int i=0;i<n;i++)if(values[i]>0)out[i]=heat(Math.min(1,Math.sqrt(values[i]/white)));
            Arrays.sort(centerSample,0,centerUsed);
            float center=centerUsed*2>=centerTotal?centerSample[centerUsed/2]:0;
            return new Map(out,w,h,center,coverage,null);
        }
        static int heat(double q){
            // Fixed cool-to-warm ramp for relative torch return.
            int r=(int)(255*Math.min(1,q*2)),g=(int)(70+145*q),b=(int)(230*(1-q));
            return 0xff000000|(r<<16)|(g<<8)|b;
        }
    }
    static final class StereoMath {
        static final int W=320,H=240,N=W*H,D=32,UNKNOWN=0xff252a30;
        static final byte INVALID=-1;
        static int[] remap(GrayFrame f,Lens lens,Lens ref,double extra){
            int[] dst=new int[N];
            double scale=Math.min((double)W/f.w,(double)H/f.h)/0.86;
            for(int y=0;y<H;y++)for(int x=0;x<W;x++){
                double nx=(x-(W-1)*0.5)/(ref.fx*scale),ny=(y-(H-1)*0.5)/(ref.fy*scale);
                double xx=nx*nx,yy=ny*ny,z=xx+yy,xy=2*nx*ny;
                double radial=1+z*(lens.d[0]+extra+z*(lens.d[1]+z*lens.d[2]));
                double a=lens.cx+lens.fx*(nx*radial+lens.d[3]*xy+lens.d[4]*(z+2*xx));
                double b=lens.cy+lens.fy*(ny*radial+lens.d[4]*xy+lens.d[3]*(z+2*yy));
                if(a<0||b<0||a>=f.w-1||b>=f.h-1){dst[y*W+x]=-1;continue;}
                int ix=(int)a,iy=(int)b,p=iy*f.w+ix;double u=a-ix,v=b-iy;
                dst[y*W+x]=(int)Math.round((1-v)*((1-u)*(f.y[p]&255)+u*(f.y[p+1]&255))
                        +v*((1-u)*(f.y[p+f.w]&255)+u*(f.y[p+f.w+1]&255)));
            }
            return dst;
        }
        static int[] census(int[] g){
            int[] c=new int[N];Arrays.fill(c,-1);
            for(int y=2;y<H-2;y++)for(int x=2;x<W-2;x++){
                int i=y*W+x,mid=g[i],bits=0,lo=255,hi=0;boolean valid=true;
                for(int j=-2;j<=2;j++)for(int k=-2;k<=2;k++){
                    int v=g[i+j*W+k];if(v<0)valid=false;
                    lo=Math.min(lo,v);hi=Math.max(hi,v);
                    if(j!=0||k!=0)bits=(bits<<1)|(v<mid?1:0);
                }
                if(valid&&hi-lo>=9)c[i]=bits;
            }
            return c;
        }
        static byte[] match(int[] a,int[] b,int[] guide,boolean vertical,int sign){
            byte[] cost=new byte[N*D];short[] sum=new short[N*D];
            for(int y=0;y<H;y++)for(int x=0;x<W;x++){
                int i=y*W+x;
                for(int d=0;d<D;d++){
                    int tx=x+(vertical?0:sign*d),ty=y+(vertical?sign*d:0);
                    int j=(tx<0||tx>=W||ty<0||ty>=H)?-1:ty*W+tx;
                    cost[i*D+d]=(byte)(a[i]<0||j<0||b[j]<0?48:Integer.bitCount(a[i]^b[j]));
                }
            }
            path(cost,sum,guide,0,1,true);path(cost,sum,guide,W-1,-1,true);
            path(cost,sum,guide,0,1,false);path(cost,sum,guide,H-1,-1,false);
            byte[] out=new byte[N];Arrays.fill(out,INVALID);
            for(int i=0;i<N;i++){
                if(a[i]<0)continue;
                int off=i*D,best=0;
                for(int d=1;d<D;d++)if(sum[off+d]<sum[off+best])best=d;
                int other=10000;
                for(int d=0;d<D;d++)if(Math.abs(d-best)>1)other=Math.min(other,sum[off+d]);
                if(cost[off+best]<=12&&other-sum[off+best]>=7)out[i]=(byte)best;
            }
            return out;
        }
        static void path(byte[] cost,short[] sum,int[] guide,int first,int step,boolean horizontal){
            int length=horizontal?W:H,lines=horizontal?H:W,p1=4;
            int[] prev=new int[D],cur=new int[D];
            for(int line=0;line<lines;line++){
                int oldGuide=0,minimum=0;
                for(int n=0;n<length;n++){
                    int where=first+n*step,i=horizontal?line*W+where:where*W+line,off=i*D;
                    int nextMin=10000,p2=Math.abs(guide[i]-oldGuide)>22?14:34;
                    for(int d=0;d<D;d++){
                        int c=cost[off+d];
                        if(n>0)c+=Math.min(Math.min(prev[d],minimum+p2),
                            Math.min(d==0?10000:prev[d-1]+p1,d==D-1?10000:prev[d+1]+p1))-minimum;
                        cur[d]=c;sum[off+d]+=c;nextMin=Math.min(nextMin,c);
                    }
                    oldGuide=guide[i];minimum=nextMin;int[] tmp=prev;prev=cur;cur=tmp;
                }
            }
        }
        static int[] depth(GrayFrame a,GrayFrame b,Lens la,Lens lb,float extra,boolean vertical,int sign){
            int[] ga=remap(a,la,la,0),gb=remap(b,lb,la,extra);
            int[] ca=census(ga),cb=census(gb);
            byte[] ab=match(ca,cb,ga,vertical,sign),ba=match(cb,ca,gb,vertical,-sign);
            int[] out=new int[N];Arrays.fill(out,UNKNOWN);
            for(int y=0;y<H;y++)for(int x=0;x<W;x++){
                int i=y*W+x,d=ab[i];if(d<0)continue;
                int tx=x+(vertical?0:sign*d),ty=y+(vertical?sign*d:0);
                if(tx<0||tx>=W||ty<0||ty>=H)continue;
                int reverse=ba[ty*W+tx];if(reverse<0||Math.abs(d-reverse)>1)continue;
                // Fixed disparity scale; higher disparity is nearer, not a metric distance.
                double t=Math.min(1,Math.sqrt(d/20.0));
                int r=(int)(30+218*t),g=(int)(75+115*(1-Math.abs(2*t-1))),bl=(int)(220-185*t);
                out[i]=0xff000000|(r<<16)|(g<<8)|bl;
            }
            return out;
        }
    }
}

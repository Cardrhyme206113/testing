package dev.cardboard.passthrough;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraManager;
import android.opengl.GLSurfaceView;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.util.Locale;

public final class MainActivity extends Activity {
    static final int CAMERA_ASK=20, QR_IMAGE=21;
    SharedPreferences prefs;
    Calibration profile;
    final Handler ui=new Handler(Looper.getMainLooper());
    CameraPipe pipe;
    HeadPose head;
    HandTracker hands;
    DepthEngine depth;
    Workspace workspace;
    ViewerRenderer renderer;
    GLSurfaceView view;
    Button run;
    TextView info;
    String previous="No capture yet";
    boolean grid;
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(Build.VERSION.SDK_INT>=28){
            WindowManager.LayoutParams a=getWindow().getAttributes();
            a.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(a);
        }
        prefs=getSharedPreferences("viewer-calibration",MODE_PRIVATE);
        loadProfile();showMenu();
    }
    void loadProfile(){
        profile=Calibration.fallback();
        try{
            String qr=prefs.getString("qr","");
            if(!qr.isEmpty())profile=Calibration.parse(qr);
            String manual=prefs.getString("manual","");
            if(!manual.isEmpty()){
                String[] m=manual.split(",");
                float[] c=profile.coeff.clone();c[0]=Float.parseFloat(m[3]);c[1]=Float.parseFloat(m[4]);
                profile=new Calibration(profile.name+" • adjusted",Float.parseFloat(m[0])/1000,Float.parseFloat(m[1])/1000,
                    Float.parseFloat(m[2])/1000,Math.round(Float.parseFloat(m[5])),c,profile.fov);
            }
        }catch(RuntimeException e){profile=Calibration.fallback();}
    }
    int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    TextView text(String s,int sp,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);return t;
    }
    Button action(String s,Runnable f){
        Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->f.run());return b;
    }
    void immersive(boolean on){
        getWindow().getDecorView().setSystemUiVisibility(on?
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            |View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY:0);
    }
    void showMenu(){
        immersive(false);
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(0xfff0f2f5);scroll.setFillViewport(true);
        LinearLayout menu=new LinearLayout(this);menu.setOrientation(LinearLayout.VERTICAL);
        menu.setPadding(dp(20),dp(12),dp(20),dp(22));scroll.addView(menu);
        if(Build.VERSION.SDK_INT>=30)scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            menu.setPadding(dp(20)+bars.left,dp(12)+bars.top,dp(20)+bars.right,dp(22)+bars.bottom);
            return insets;
        });
        menu.addView(text("Cardboard Passthrough",25,0xff192433));
        menu.addView(text("Single-camera view in both eyes. Gyro corrects rotation, not head translation.",14,0xff38495d));
        info=text("",13,0xff235976);
        updateInfo();menu.addView(info);
        LinearLayout buttons=new LinearLayout(this);
        run=action("Start passthrough",()->askViewer(false));buttons.addView(run);
        buttons.addView(action("Lens alignment grid",()->openViewer(true,false)));
        buttons.addView(action("Import viewer QR",this::qrMenu));
        buttons.addView(action("Optics setup",this::optics));
        menu.addView(buttons);
        menu.addView(action("Start touch workspace",()->askViewer(true)));
        LinearLayout handOptions=new LinearLayout(this);
        CheckBox showBones=new CheckBox(this);showBones.setText("Show detected hand");showBones.setChecked(prefs.getBoolean("skeleton",true));
        showBones.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("skeleton",on).apply());handOptions.addView(showBones);
        CheckBox textureHand=new CheckBox(this);textureHand.setText("Track from camera preview");textureHand.setChecked(prefs.getBoolean("forceTexture",true));
        textureHand.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("forceTexture",on).apply());handOptions.addView(textureHand);
        menu.addView(handOptions);
        CheckBox sceneDepth=new CheckBox(this);sceneDepth.setText("AI depth: stereo preview + touch assist");
        sceneDepth.setChecked(prefs.getBoolean("ai-depth",true));
        sceneDepth.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("ai-depth",on).apply());
        menu.addView(sceneDepth);
        menu.addView(text("Touch workspace: reach to the panel, tap with your index finger, and pull back to release. Slide a finger to scroll, or drag the title bar to move the pane. Volume Up calibrates a fingertip held 40 cm away.",13,0xff38495d));
        LinearLayout opts=new LinearLayout(this);
        CheckBox wide=new CheckBox(this);wide.setText("Ultrawide");wide.setChecked(prefs.getBoolean("wide",true));
        wide.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("wide",on).apply());opts.addView(wide);
        CheckBox warp=new CheckBox(this);warp.setText("Gyro reprojection");warp.setChecked(prefs.getBoolean("warp",true));
        warp.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("warp",on).apply());opts.addView(warp);
        menu.addView(opts);
        menu.addView(action("Camera orientation",this::rotationMenu));
        menu.addView(text("Import your viewer’s Cardboard QR before judging alignment. The camera fills the calibrated eye areas. Volume Up rotates the camera by 90°. Tap the screen, Volume Down, or Back to exit. Test seated; don’t walk using this experimental view.",14,0xff38495d));
        setContentView(scroll);
    }
    String rotationKey(){return prefs.getBoolean("wide",true)?"rotation-v3-wide":"rotation-v3-main";}
    int defaultRotation(){
        boolean xiaomi14TPro="2407FPN8EG".equalsIgnoreCase(Build.MODEL)
            ||"rothko".equalsIgnoreCase(Build.DEVICE)||"rothko_tr".equalsIgnoreCase(Build.DEVICE)
            ||"Xiaomi 14T Pro".equalsIgnoreCase(Build.MODEL);
        return Calibration.defaultRotation(xiaomi14TPro,prefs.getBoolean("wide",true));
    }
    int cameraRotation(){return prefs.getInt(rotationKey(),defaultRotation());}
    void rotationMenu(){
        int current=prefs.contains(rotationKey())?cameraRotation()/90+1:0;
        String[] angles={"Device default ("+defaultRotation()+"°)","0°","+90°","180°","−90°"};
        new AlertDialog.Builder(this).setTitle("Camera orientation").setSingleChoiceItems(angles,current,(dialog,choice)->{
            if(choice==0){
                prefs.edit().remove(rotationKey()).apply();
                if(renderer!=null)renderer.rotationAdjust=cameraRotation();
            }else setRotation((choice-1)*90);
            dialog.dismiss();
        }).setNegativeButton("Cancel",null).show();
    }
    void setRotation(int angle){
        angle=Math.floorMod(angle,360);
        prefs.edit().putInt(rotationKey(),angle).apply();
        if(renderer!=null)renderer.rotationAdjust=angle;
    }
    void updateInfo(){if(info!=null)info.setText(profile.name+"\n"+previous);}
    void qrMenu(){
        EditText e=new EditText(this);e.setSingleLine(true);e.setHint("Cardboard profile URL or p= data");e.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("Viewer QR profile").setMessage("Paste the link from your viewer’s QR, or choose an image containing the QR.")
          .setView(e).setNeutralButton("Choose QR image",(d,w)->{
            Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT);pick.addCategory(Intent.CATEGORY_OPENABLE);pick.setType("image/*");startActivityForResult(pick,QR_IMAGE);
          }).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->applyQr(e.getText().toString())).show();
    }
    void applyQr(String raw){
        try{
            profile=Calibration.parse(raw);
            prefs.edit().putString("qr",raw).remove("manual").apply();
            previous="Viewer QR loaded. Use the alignment grid.";updateInfo();
        }catch(RuntimeException e){toast("Could not read a Cardboard profile. Use a full QR link or a clear image.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=QR_IMAGE||result!=RESULT_OK||data==null||data.getData()==null)return;
        android.net.Uri uri=data.getData();
        new Thread(()->{
            try{
                Bitmap image=ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(),uri),(decoder,info,source)->{
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight(),m=Math.max(w,h);
                    if(m>1600)decoder.setTargetSize(w*1600/m,h*1600/m);
                });
                int w=image.getWidth(),h=image.getHeight();int[] p=new int[w*h];image.getPixels(p,0,w,0,0,w,h);image.recycle();
                BinaryBitmap bb=new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w,h,p)));
                String raw=new MultiFormatReader().decode(bb).getText();ui.post(()->applyQr(raw));
            }catch(Exception e){ui.post(()->toast("No readable QR in that image. Crop to the code and try again."));}
        },"Viewer QR").start();
    }
    EditText field(LinearLayout l,String name,float value){
        l.addView(text(name,13,0xff253347));
        EditText e=new EditText(this);
        e.setSingleLine();e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
        e.setText(String.format(Locale.US,"%.4g",value));l.addView(e);return e;
    }
    float number(EditText e){float v=Float.parseFloat(e.getText().toString());if(!Float.isFinite(v))throw new IllegalArgumentException();return v;}
    void optics(){
        ScrollView sc=new ScrollView(this);LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(16),0,dp(16),0);sc.addView(l);
        EditText width=field(l,"Physical display width (landscape, mm; 0 = auto)",prefs.getFloat("screen",0));
        EditText distance=field(l,"Screen to lens (mm)",profile.distance*1000);
        EditText spacing=field(l,"Lens center spacing (mm)",profile.spacing*1000);
        EditText tray=field(l,"Tray to lens center (mm)",profile.tray*1000);
        EditText align=field(l,"Vertical alignment: 0 = bottom, 1 = center, 2 = top",profile.align);
        EditText k1=field(l,"Lens K1",profile.coeff[0]),k2=field(l,"Lens K2",profile.coeff[1]);
        EditText focal=field(l,"Camera focal correction (1 = camera metadata)",prefs.getFloat("focal",1));
        new AlertDialog.Builder(this).setTitle("Optical calibration").setView(sc)
            .setNegativeButton("Cancel",null).setNeutralButton("Reset",(d,w)->{
                prefs.edit().remove("manual").remove("qr").remove("focal").remove("screen").apply();loadProfile();updateInfo();
            }).setPositiveButton("Save",(d,w)->{
                try{
                    float mm=number(width),a=number(distance),b=number(spacing),t=number(tray),k=number(k1),kB=number(k2),corr=number(focal);
                    int al=Math.round(number(align));
                    if((mm!=0&&(mm<110||mm>195))||corr<.7||corr>1.3)throw new IllegalArgumentException();
                    float[] c=profile.coeff.clone();c[0]=k;c[1]=kB;
                    new Calibration("test",a/1000,b/1000,t/1000,al,c,profile.fov);
                    prefs.edit().putFloat("screen",mm).putFloat("focal",corr)
                      .putString("manual",a+","+b+","+t+","+k+","+kB+","+al).apply();
                    loadProfile();updateInfo();
                }catch(RuntimeException ex){toast("Invalid optical measurements. No changes made.");}
            }).show();
    }
    boolean wantsWorkspace;
    void askViewer(boolean work){
        wantsWorkspace=work;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_ASK);return;
        }
        openViewer(false,work);
    }
    void openViewer(boolean gridOnly,boolean work){
        if(view!=null)return;
        grid=gridOnly;
        try{
            immersive(true);
            android.view.Display display=getWindowManager().getDefaultDisplay();
            DisplayMetrics m=new DisplayMetrics();display.getRealMetrics(m);
            WindowManager.LayoutParams lp=getWindow().getAttributes();Display.Mode current=display.getMode(),fast=current;
            for(Display.Mode mode:display.getSupportedModes())
                if(mode.getPhysicalWidth()==current.getPhysicalWidth()&&mode.getPhysicalHeight()==current.getPhysicalHeight()
                    &&mode.getRefreshRate()>fast.getRefreshRate())fast=mode;
            lp.preferredDisplayModeId=fast.getModeId();getWindow().setAttributes(lp);
            if(!grid){
                if(work){hands=new HandTracker(this,prefs.getBoolean("forceTexture",true));workspace=new Workspace(this);}
                if(prefs.getBoolean("ai-depth",true))depth=new DepthEngine(this);
                pipe=new CameraPipe((CameraManager)getSystemService(CAMERA_SERVICE),hands);
                head=new HeadPose((SensorManager)getSystemService(SENSOR_SERVICE));head.start();
            }
            renderer=new ViewerRenderer(this,profile,head,pipe,grid,prefs.getBoolean("wide",true),prefs.getBoolean("warp",true),
              display.getRotation()*90,cameraRotation(),
              Math.max(1,m.xdpi),Math.max(1,m.ydpi),prefs.getFloat("screen",0),prefs.getFloat("focal",1),workspace,hands,prefs.getBoolean("skeleton",true),depth);
            view=new GLSurfaceView(this);view.setEGLContextClientVersion(2);
            view.setEGLConfigChooser(8,8,8,0,0,0);
            view.setRenderer(renderer);view.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
            view.setOnClickListener(v->exitViewer());
            setContentView(view);
            final ViewerRenderer expected=renderer;
            if(!grid)ui.postDelayed(()->{
                if(renderer==expected&&pipe!=null&&(pipe.note.startsWith("Camera:")||pipe.note.startsWith("Camera error")||
                    pipe.note.startsWith("Configure:")||pipe.note.contains("refused")||expected.stamp==0)){
                    String s=pipe.note;exitViewer();previous=s+" • no preview frames";updateInfo();toast("No camera preview. Try 1× or reopen.");
                }
            },6000);
        }catch(RuntimeException e){showRendererError("Could not open viewer: "+e.getMessage());}
    }
    void showRendererError(String s){ui.post(()->{exitViewer();previous=s;updateInfo();toast("Viewer could not start.");});}
    void exitViewer(){
        if(view==null)return;
        if(!grid&&renderer!=null)previous=renderer.diag;
        closeViewer();showMenu();
    }
    void closeViewer(){
        if(renderer!=null)renderer.finished=true;
        if(workspace!=null){workspace.close();workspace=null;}
        if(hands!=null){hands.stop();hands=null;}
        if(depth!=null){depth.stop();depth=null;}
        if(pipe!=null){pipe.stop();pipe=null;}
        if(head!=null){head.stop();head=null;}
        if(view!=null){
            ViewerRenderer old=renderer;if(old!=null)view.queueEvent(old::release);view.onPause();
            view=null;
        }
        renderer=null;
        WindowManager.LayoutParams p=getWindow().getAttributes();p.preferredDisplayModeId=0;getWindow().setAttributes(p);
    }
    @Override public void onRequestPermissionsResult(int n,String[] p,int[] grants){
        super.onRequestPermissionsResult(n,p,grants);
        if(n==CAMERA_ASK&&grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED)openViewer(false,wantsWorkspace);
    }
    @Override public void onBackPressed(){if(view!=null)exitViewer();else super.onBackPressed();}
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if(key==KeyEvent.KEYCODE_VOLUME_DOWN&&view!=null){exitViewer();return true;}
        if(key==KeyEvent.KEYCODE_VOLUME_UP&&workspace!=null){
            if(e.getRepeatCount()==0)workspace.requestCalibration();
            return true;
        }
        if(key==KeyEvent.KEYCODE_VOLUME_UP&&view!=null&&!grid){
            if(e.getRepeatCount()==0){
                setRotation(cameraRotation()+90);
                Toast.makeText(this,"Camera correction: "+cameraRotation()+"°",Toast.LENGTH_SHORT).show();
            }return true;
        }
        return super.onKeyDown(key,e);
    }
    @Override protected void onPause(){if(view!=null)exitViewer();super.onPause();}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
}

package dev.cardboard.passthrough;
import android.app.*;
import android.content.*;
import android.graphics.SurfaceTexture;
import android.hardware.display.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.EditText;
import java.util.Locale;

final class BrowserPane {
    static final int W=864,H=576;
    final MainActivity owner;
    final SurfaceTexture output;
    VirtualDisplay display;
    Presentation presentation;
    Surface surface;
    WebView web;
    long touchDown;
    BrowserPane(MainActivity a,SurfaceTexture t){owner=a;output=t;}
    boolean start(){
        if(web!=null)return true;
        try{
            output.setDefaultBufferSize(W,H);
            surface=new Surface(output);
            DisplayManager dm=owner.getSystemService(DisplayManager.class);
            display=dm.createVirtualDisplay("Cardboard browser",W,H,145,surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION|DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            if(display==null||display.getDisplay()==null)throw new IllegalStateException("No virtual display");
            presentation=new Presentation(owner,display.getDisplay());
            presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
            web=new WebView(presentation.getContext());web.setBackgroundColor(0xfff0f2f5);
            WebSettings s=web.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
            s.setSupportZoom(false);s.setAllowFileAccess(false);s.setAllowContentAccess(false);
            CookieManager.getInstance().setAcceptCookie(true);
            web.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                    String u=req.getUrl().getScheme();return !"https".equals(u)&&!"http".equals(u);
                }
                @Override public void onPageFinished(WebView view,String url){save(url);}
            });
            presentation.setContentView(web);presentation.show();
            web.loadUrl(owner.prefs.getString("browser_url","https://www.google.com/"));
            return true;
        }catch(RuntimeException e){close();owner.toast("Browser panel: "+e.getClass().getSimpleName());return false;}
    }
    void save(String u){if(u!=null&&u.startsWith("https://"))owner.prefs.edit().putString("browser_url",u).apply();}
    void address(){
        if(!start())return;
        EditText field=new EditText(owner);field.setSingleLine(true);field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        field.setText(web.getUrl()==null?"":web.getUrl());field.setSelectAllOnFocus(true);
        AlertDialog dialog=new AlertDialog.Builder(owner).setTitle("Browser address").setView(field)
            .setPositiveButton("Open",(d,k)->{
                if(web==null)return;
                String input=field.getText().toString().trim();
                if(input.isEmpty())return;
                if(input.matches("(?i)^https://[^ ]+"))web.loadUrl(input);
                else if(!input.contains(" ")&&input.contains(".")&&!input.contains(":"))web.loadUrl("https://"+input);
                else web.loadUrl("https://www.google.com/search?q="+Uri.encode(input));
            }).setNegativeButton("Cancel",null).create();
        field.requestFocus();dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }
    void back(){if(web!=null&&web.canGoBack())web.goBack();}
    void scroll(int sign){if(web!=null)web.scrollBy(0,sign*H/2);}
    void touch(int action,float x,float y){
        if(web==null||web.getWidth()<2||web.getHeight()<2)return;
        long now=SystemClock.uptimeMillis();
        if(action==MotionEvent.ACTION_DOWN)touchDown=now;
        if(touchDown==0)return;
        float px=x*(web.getWidth()-1),py=y*(web.getHeight()-1);
        MotionEvent event=MotionEvent.obtain(touchDown,now,action,px,py,0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try{web.dispatchTouchEvent(event);}finally{event.recycle();}
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)touchDown=0;
    }
    void close(){
        if(web!=null){save(web.getUrl());web.stopLoading();}
        if(presentation!=null){presentation.dismiss();presentation=null;}
        if(web!=null){web.destroy();web=null;new Thread(()->CookieManager.getInstance().flush(),"Browser cookies").start();}
        if(display!=null){display.release();display=null;}
        if(surface!=null){surface.release();surface=null;}
    }
}

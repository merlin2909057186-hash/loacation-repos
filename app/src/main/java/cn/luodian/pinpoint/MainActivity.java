package cn.luodian.pinpoint;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.LocationManager;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.webkit.*;
import android.net.Uri;
import org.json.*;
import java.io.*;
import java.util.*;

public final class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private WebView web;
    private Intent pending;
    private DeviceFix deviceFix;
    private int locateId;
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { refresh(); }
    };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        deviceFix=new DeviceFix(this);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(249,250,245));
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.getSettings().setAllowContentAccess(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req) {
                Uri uri=req.getUrl();
                String host=uri.getHost();
                if ("https".equals(uri.getScheme()) && "tiles.openfreemap.org".equals(host)) return null;
                if ("https".equals(uri.getScheme()) && HOST.equals(host)) {
                    String path=uri.getPath().substring(1);
                    if (!path.contains("..")) {
                        try {
                            String mime=path.endsWith(".js")?"application/javascript":path.endsWith(".css")?"text/css":
                                path.endsWith(".html")?"text/html":path.endsWith(".json")?"application/json":"application/octet-stream";
                            return new WebResourceResponse(mime,mime.equals("application/octet-stream")?null:"utf-8",getAssets().open(path));
                        } catch (IOException ignored) { }
                    }
                }
                return new WebResourceResponse("text/plain","utf-8",404,"Not Found",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
        });
        web.addJavascriptInterface(new Bridge(),"Device");
        android.widget.FrameLayout frame=new android.widget.FrameLayout(this);
        frame.addView(web); setContentView(frame);
        frame.setOnApplyWindowInsetsListener((v,insets)->{
            if (Build.VERSION.SDK_INT >= 35 && getApplicationInfo().targetSdkVersion >= 35) {
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                frame.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            }
            return insets;
        });
        if (Build.VERSION.SDK_INT>=33) registerReceiver(changes,new IntentFilter(MockService.UPDATE),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changes,new IntentFilter(MockService.UPDATE));
        web.loadUrl("https://"+HOST+"/index.html");
    }
    @Override protected void onResume() {super.onResume(); MockService.restoreProviders(this); refresh();}
    private void refresh() {
        if (web==null) return;
        JSONObject data=new JSONObject();
        try {
            data.put("active",MockService.active).put("lat",MockService.latitude).put("lon",MockService.longitude)
                .put("name",MockService.title).put("error",MockService.error);
        } catch (JSONException ignored) { }
        web.evaluateJavascript("window.onServiceState && window.onServiceState("+data+")",null);
    }
    private void message(String text) { web.evaluateJavascript("window.feedback && window.feedback("+JSONObject.quote(text)+")",null); }
    private void launchSettings(String action) {
        try { startActivity(new Intent(action)); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }
    private void apply(Intent intent) {
        if (!LocationStatus.mockAllowed(this)) {
            web.evaluateJavascript("window.openSetup()",null); return;
        }
        if (!LocationStatus.enabled(this)) {
            new AlertDialog.Builder(this).setTitle("开启系统定位").setMessage("在系统设置中打开位置信息，返回后再应用此位置。")
                .setNegativeButton("取消",null).setPositiveButton("打开设置",(d,w)->launchSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS)).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            pending=intent;
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},11);
            return;
        }
        try { startForegroundService(intent); } catch (RuntimeException e) { message("请回到应用前台，再点一次应用此位置。"); }
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results) {
        super.onRequestPermissionsResult(code,names,results);
        if (code==12) {
            if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate(locateId,false);
            else sendFix(locateId,null,"未获得位置权限，可手动选点，或在应用设置中允许定位后重试。");
        }
        if (code==11 && pending!=null) {
            Intent requested=pending; pending=null;
            if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED) apply(requested);
            else new AlertDialog.Builder(this).setTitle("需要定位权限").setMessage("请在应用权限中允许使用期间访问位置信息。")
                .setPositiveButton("应用设置",(d,w)->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))))
                .setNegativeButton("取消",null).show();
        }
    }
    private void sendFix(int id, android.location.Location loc,String error) {
        String coords=loc==null?"null":"{lat:"+loc.getLatitude()+",lon:"+loc.getLongitude()+",accuracy:"+loc.getAccuracy()+"}";
        web.evaluateJavascript("window.gotDeviceFix && window.gotDeviceFix("+id+","+coords+","+JSONObject.quote(error)+")",null);
    }
    private void locate(int id,boolean prompt) {
        locateId=id;
        if(MockService.active){refresh();return;}
        if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            if(prompt)requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},12);
            return;
        }
        deviceFix.start((loc,error)->sendFix(id,loc,error));
    }
    private final class Bridge {
        @JavascriptInterface public void locate(int id) { runOnUiThread(()->MainActivity.this.locate(id,true)); }
        @JavascriptInterface public void cancelFix() { runOnUiThread(()->deviceFix.cancel()); }
        @JavascriptInterface public void applyPoint(double lat,double lon,String name) {
            if(!MockService.valid(lat,lon)) return;
            Intent intent=new Intent(MainActivity.this,MockService.class).putExtra("lat",lat).putExtra("lon",lon)
                .putExtra("title",name.substring(0,Math.min(64,name.length())));
            runOnUiThread(()->apply(intent));
        }
        @JavascriptInterface public void stop() { runOnUiThread(()->stopService(new Intent(MainActivity.this,MockService.class))); }
        @JavascriptInterface public void traceAmap() {
            runOnUiThread(()->{
                if (!MockService.active) {message("请先应用一个模拟位置。");return;}
                if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
                    message("请先允许落点使用精确位置，以便核对系统回读。");return;
                }
                Intent map=getPackageManager().getLaunchIntentForPackage("com.autonavi.minimap");
                if (map==null) {message("当前用户未安装高德地图。");return;}
                LocationTrace.begin(MainActivity.this);
                try {startActivity(map);}
                catch (ActivityNotFoundException e) {LocationTrace.finish(MainActivity.this,"高德未能打开");message("高德地图未能打开。");}
            });
        }
        @JavascriptInterface public void diagnose() {
            runOnUiThread(()->web.evaluateJavascript("window.showReport("+JSONObject.quote(LocationStatus.report(MainActivity.this))+")",null));
        }
        @JavascriptInterface public void settings() { runOnUiThread(()->launchSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)); }
        @JavascriptInterface public void state() { runOnUiThread(()->refresh()); }
    }
    @Override public void onBackPressed() { web.evaluateJavascript("window.backAction ? window.backAction() : false",v->{if(!"true".equals(v)) super.onBackPressed();}); }
    @Override public void onDestroy() { deviceFix.cancel(); unregisterReceiver(changes); web.removeJavascriptInterface("Device"); web.destroy(); super.onDestroy(); }
}
package cn.luodian.pinpoint;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import java.util.*;

final class DeviceFix implements LocationListener {
    interface Callback { void deliver(Location location,String error); }
    private final Activity activity;
    private final LocationManager manager;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Callback callback;
    private final Runnable timeout=()->complete(null,"暂时没有定位信号，可重试或在地图上选点。");
    DeviceFix(Activity activity) {this.activity=activity;manager=activity.getSystemService(LocationManager.class);}
    private boolean usable(Location value) {
        if(value==null || value.isFromMockProvider()) return false;
        long age=SystemClock.elapsedRealtimeNanos()-value.getElapsedRealtimeNanos();
        return age>=0 && age<60_000_000_000L && MockService.valid(value.getLatitude(),value.getLongitude());
    }
    void start(Callback result) {
        cancel();callback=result;
        boolean fine=activity.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        Location best=null;
        boolean listening=false;
        List<String> available=manager.getProviders(true);
        for(String provider:new String[]{LocationManager.GPS_PROVIDER,"fused",LocationManager.NETWORK_PROVIDER}){
            if(!available.contains(provider) || (!fine && LocationManager.GPS_PROVIDER.equals(provider))) continue;
            try {
                Location cached=manager.getLastKnownLocation(provider);
                if(usable(cached) && (best==null||cached.getAccuracy()<best.getAccuracy())) best=cached;
                manager.requestLocationUpdates(provider,1000L,0f,this,Looper.getMainLooper());
                listening=true;
            } catch(SecurityException|IllegalArgumentException ignored) { }
        }
        if(best!=null) complete(best,"");
        else if(!listening) complete(null,"请开启系统定位，也可以手动选点。");
        else handler.postDelayed(timeout,20000);
    }
    void cancel() {
        handler.removeCallbacks(timeout);
        try{manager.removeUpdates(this);}catch(RuntimeException ignored){}
        callback=null;
    }
    private void complete(Location location,String error){Callback result=callback;cancel();if(result!=null)result.deliver(location,error);}
    @Override public void onLocationChanged(Location location){if(usable(location))complete(location,"");}
    @Override public void onStatusChanged(String provider,int status,Bundle extras){}
    @Override public void onProviderEnabled(String provider){}
    @Override public void onProviderDisabled(String provider){}
}
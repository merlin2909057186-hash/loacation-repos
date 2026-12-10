package cn.luodian.pinpoint;

import android.app.*;
import android.content.*;
import android.location.*;
import android.os.*;

import java.util.*;

public final class MockService extends Service {
    static final String STOP = "cn.luodian.pinpoint.STOP";
    static final String UPDATE = "cn.luodian.pinpoint.UPDATE";
    static boolean active;
    static double latitude, longitude;
    static String title = "", error = "";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> providers = new LinkedHashSet<>();
    private final Map<String,Long> retryAt = new HashMap<>();
    private LocationManager manager;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try {
                LocationTrace.sample(MockService.this);
                publish();
                handler.postDelayed(this, 1000);
            } catch (RuntimeException e) { fail(e); }
        }
    };
    @Override public void onCreate() {
        super.onCreate();
        manager = getSystemService(LocationManager.class);
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel("mock", "模拟定位", NotificationManager.IMPORTANCE_LOW));
    }
    private Notification notification(String name) {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), flags);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, MockService.class).setAction(STOP), flags);
        return new Notification.Builder(this, "mock").setSmallIcon(R.drawable.notify)
            .setContentTitle("落点 · 正在模拟定位").setContentText(name).setContentIntent(open)
            .setOnlyAlertOnce(true).setOngoing(true).addAction(new Notification.Action.Builder(null,"停止定位",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) { finishSession(); return START_NOT_STICKY; }
        handler.removeCallbacks(tick);
        try {
            double lat = intent.getDoubleExtra("lat", Double.NaN);
            double lon = intent.getDoubleExtra("lon", Double.NaN);
            if (!valid(lat,lon)) throw new IllegalArgumentException("无效坐标");
            title = intent.getStringExtra("title");
            startForeground(8, notification(title));
            if (providers.isEmpty()) {
                install(LocationManager.GPS_PROVIDER);
                for (String optional : new String[]{LocationManager.NETWORK_PROVIDER, "fused"}) {
                    if (manager.getAllProviders().contains(optional)) {
                        try { install(optional); } catch (IllegalArgumentException ignored) { }
                    }
                }
            }
            latitude = lat;
            longitude = lon;
            publish();
            error = "";
            active = true;
            signal();
            handler.postDelayed(tick, 1000);
            return START_REDELIVER_INTENT;
        } catch (RuntimeException e) { fail(e); return START_NOT_STICKY; }
    }
    static boolean valid(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat)<=90 && Math.abs(lon)<=180;
    }
    @SuppressWarnings("deprecation")
    private void install(String name) {
        manager.addTestProvider(name,false,LocationManager.GPS_PROVIDER.equals(name),false,false,true,true,true,
            Criteria.POWER_LOW,Criteria.ACCURACY_FINE);
        providers.add(name);
        getSharedPreferences("mockProviders", MODE_PRIVATE).edit().putBoolean(name, true).commit();
        manager.setTestProviderEnabled(name,true);
    }
    private void publish() {
        if (!LocationStatus.enabled(this)) throw new IllegalStateException("location disabled");
        if (!LocationStatus.mockAllowed(this)) throw new SecurityException("mock permission revoked");
        for (String name : providers) {
            Long retry = retryAt.get(name);
            if (retry != null && SystemClock.elapsedRealtime()<retry) continue;
            retryAt.remove(name);
            Location loc = new Location(name);
            loc.setLatitude(latitude); loc.setLongitude(longitude);
            loc.setAccuracy(4f); loc.setAltitude(0); loc.setSpeed(0); loc.setBearing(0);
            loc.setTime(System.currentTimeMillis());
            loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            try {
                manager.setTestProviderLocation(name,loc);
            } catch (IllegalArgumentException missingProvider) {
                // Android can remove a test provider independently during a session.
                // Restore it via the same authorized API, without interrupting the other streams.
                try {
                    install(name);
                    manager.setTestProviderLocation(name,loc);
                } catch (IllegalArgumentException unsupported) {
                    if (LocationManager.GPS_PROVIDER.equals(name)) throw unsupported;
                    android.util.Log.w("Luodian","Provider unavailable: "+name,unsupported);
                    // Retry unavailable optional channels at a lower rate.
                    retryAt.put(name,SystemClock.elapsedRealtime()+15000L);
                }
            }
        }
    }
    private void fail(RuntimeException e) {
        android.util.Log.w("Luodian","Mock location unavailable",e);
        if (!LocationStatus.enabled(this)) error = "系统定位已关闭。请开启位置信息，再应用目标位置。";
        else if (!LocationStatus.mockAllowed(this)) error = "模拟位置授权已失效。请在开发者选项中重新选择落点。";
        else error = "系统未能接收模拟位置，请查看定位诊断并重新应用。";
        finishSession();
    }
    private void signal() { sendBroadcast(new Intent(UPDATE).setPackage(getPackageName())); }
    private void clear() {
        handler.removeCallbacks(tick);
        LocationTrace.finish(this,error.isEmpty() ? "服务已停止" : error);
        active = false;
        retryAt.clear();
        restoreProviders(this);
        providers.clear();
    }
    // If the process is killed or permission is revoked, retry release on the next authorized launch.
    static void restoreProviders(Context c) {
        if (active || !LocationStatus.mockAllowed(c)) return;
        SharedPreferences owned = c.getSharedPreferences("mockProviders", MODE_PRIVATE);
        LocationManager lm = c.getSystemService(LocationManager.class);
        for (String name : owned.getAll().keySet()) {
            try {
                lm.removeTestProvider(name);
                owned.edit().remove(name).commit();
            } catch (SecurityException ex) { return; }
            catch (IllegalArgumentException ex) {
                if (!lm.getAllProviders().contains(name)) owned.edit().remove(name).commit();
            }
        }
    }
    private void finishSession() {
        clear(); signal(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
    }
    @Override public void onDestroy() { clear(); signal(); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
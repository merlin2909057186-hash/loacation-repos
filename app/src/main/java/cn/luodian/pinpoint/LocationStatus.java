package cn.luodian.pinpoint;

import android.Manifest;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

final class LocationStatus {
    private static final String AMAP = "com.autonavi.minimap";

    static boolean mockAllowed(Context c) {
        return c.getSystemService(AppOpsManager.class).checkOpNoThrow(
                AppOpsManager.OPSTR_MOCK_LOCATION, android.os.Process.myUid(), c.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }
    static boolean enabled(Context c) {
        if (Build.VERSION.SDK_INT >= 28) return c.getSystemService(LocationManager.class).isLocationEnabled();
        return Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_OFF) != Settings.Secure.LOCATION_MODE_OFF;
    }
    static String classify(Location fix) {
        if (fix==null) return "无样本";
        if (!fix.isFromMockProvider()) return "普通定位";
        if (Math.abs(fix.getLatitude()-MockService.latitude)>=0.000001
                || Math.abs(fix.getLongitude()-MockService.longitude)>=0.000001) return "坐标不同";
        long age=SystemClock.elapsedRealtimeNanos()-fix.getElapsedRealtimeNanos();
        return age<0 || age>5_000_000_000L ? "更新超时" : "目标";
    }
    static String report(Context c) {
        LocationManager manager = c.getSystemService(LocationManager.class);
        boolean fine = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        StringBuilder report = new StringBuilder("系统定位　").append(enabled(c) ? "已开启" : "已关闭")
            .append("\n模拟位置应用　").append(mockAllowed(c) ? "已选择落点" : "请在开发者选项中选择落点")
            .append("\n模拟服务　").append(MockService.active ? "运行中" : "已停止");
        if (!MockService.error.isEmpty()) report.append("\n上次中断　").append(MockService.error);
        if (MockService.active) {
            report.append("\n\n系统坐标回读（WGS 84）");
            if (!fine) report.append("\n允许落点访问精确位置后可核对各通道。");
            else for (String name : new String[]{"gps","network","fused"}) {
                report.append("\n").append(name).append("　");
                try {
                    if (!manager.getAllProviders().contains(name)) { report.append("设备未提供"); continue; }
                    Location fix = manager.getLastKnownLocation(name);
                    if (fix == null) { report.append("等待首次定位"); continue; }
                    long age = (SystemClock.elapsedRealtimeNanos() - fix.getElapsedRealtimeNanos()) / 1_000_000L;
                    String label = classify(fix);
                    if ("目标".equals(label)) label = "已收到目标坐标";
                    report.append(label).append(String.format(java.util.Locale.ROOT,
                            "\n%.6f, %.6f · %d 秒前",fix.getLatitude(),fix.getLongitude(),Math.max(0,age/1000)));
                } catch (RuntimeException ex) { report.append("无法读取"); }
            }
        }
        PackageManager pm = c.getPackageManager();
        try {
            pm.getApplicationInfo(AMAP,0);
            report.append("\n\n高德地图定位权限　");
            if (pm.checkPermission(Manifest.permission.ACCESS_FINE_LOCATION,AMAP)==PackageManager.PERMISSION_GRANTED)
                report.append("精确位置");
            else if (pm.checkPermission(Manifest.permission.ACCESS_COARSE_LOCATION,AMAP)==PackageManager.PERMISSION_GRANTED)
                report.append("大致位置");
            else report.append("未授予");
        } catch (PackageManager.NameNotFoundException ignored) { }
        String trace=LocationTrace.latest(c);
        if (!trace.isEmpty()) report.insert(0,trace+"\n\n");
        return report.toString();
    }
}
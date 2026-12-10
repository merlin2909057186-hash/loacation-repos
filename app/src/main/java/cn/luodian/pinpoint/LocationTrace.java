package cn.luodian.pinpoint;

import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.os.SystemClock;
import java.util.Locale;

/** A short, user-started trace of Android's last fix before each service update. */
final class LocationTrace {
    private static final int DURATION_MS = 30_000;
    private static long start, previous;
    private static String lastChannels;
    private static final StringBuilder events = new StringBuilder();
    private static int samples;

    static void begin(Context c) {
        start = previous = SystemClock.elapsedRealtime();
        lastChannels = ""; samples = 0; events.setLength(0);
        sample(c);
    }
    static void sample(Context c) {
        if (start == 0) return;
        long now = SystemClock.elapsedRealtime();
        long seconds = (now-start)/1000;
        LocationManager manager = c.getSystemService(LocationManager.class);
        StringBuilder channels = new StringBuilder();
        for (String name : new String[]{"gps","network","fused"}) {
            if (channels.length()>0) channels.append(" / ");
            try {
                Location fix = manager.getLastKnownLocation(name);
                channels.append(LocationStatus.classify(fix));
            } catch (RuntimeException e) { channels.append("不可读"); }
        }
        boolean changed = !channels.toString().equals(lastChannels);
        if (changed || now-previous>3000) {
            events.append(String.format(Locale.ROOT,"\n%02d 秒　%s",seconds,channels));
            if(now-previous>3000) events.append("（采样间隔 ").append((now-previous)/1000).append(" 秒）");
        }
        previous=now; lastChannels=channels.toString(); samples++;
        if(now-start>=DURATION_MS) finish(c,"完成");
        else save(c,"记录中",now);
    }
    static void finish(Context c,String reason) {
        if(start==0) return;
        save(c,reason,SystemClock.elapsedRealtime()); start=0;
    }
    private static void save(Context c,String state,long now) {
        String report="高德切换记录 · "+state+"\n"+((now-start)/1000)+" 秒 · "+samples+" 次系统回读"
                +"\nGPS / 网络 / 融合"+events;
        c.getSharedPreferences("trace",Context.MODE_PRIVATE).edit().putString("report",report).apply();
    }
    static String latest(Context c) {
        String report=c.getSharedPreferences("trace",Context.MODE_PRIVATE).getString("report","");
        if(start==0 && report.contains("· 记录中")) return report.replace("· 记录中","· 进程中断");
        return report;
    }
}
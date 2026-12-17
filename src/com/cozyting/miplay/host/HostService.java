package com.cozyting.miplay.host;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

public class HostService extends Service {
    private static final String CH = "miplay";

    @Override public void onCreate() {
        super.onCreate();
        CastManager.get().init(this);
        CastManager.get().setServiceRunning(true);
        startNotification();
    }

    private void startNotification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel c = new NotificationChannel(CH, "MiPlay 妙播", NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(c);
            }
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_headset);
        b.setContentTitle("MiPlay 妙播");
        b.setContentText("妙播后台服务运行中");
        b.setOngoing(true);
        startForeground(1, b.build());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        CastManager.get().init(this);
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        CastManager.get().setServiceRunning(false);
        CastManager.get().shutdown();
        super.onDestroy();
    }
}

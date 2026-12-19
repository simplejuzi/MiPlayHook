package com.cozyting.miplay.host;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

public class HostService extends Service {
    public static final String EXTRA_NO_RESUME = "no_resume";
    public static final String ACTION_STOP_CAST = "com.cozyting.miplay.STOP_CAST";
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
        b.setContentText(CastManager.get().isCasting() ? "正在投送，后台保持运行" : "妙播后台服务运行中");
        b.setOngoing(true);
        Intent open = new Intent(this, HostActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        b.setContentIntent(PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | 0x04000000));
        Intent stop = new Intent(this, HostService.class).setAction(ACTION_STOP_CAST);
        b.addAction(new Notification.Action.Builder(android.R.drawable.ic_media_pause,
                "停止投送", PendingIntent.getService(this, 2, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | 0x04000000)).build());
        startForeground(1, b.build());
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        CastManager cm = CastManager.get();
        cm.init(this);
        if (intent != null && ACTION_STOP_CAST.equals(intent.getAction())) {
            cm.stopCast();
            startNotification();
            return START_STICKY;
        }
        boolean noResume = intent != null && intent.getBooleanExtra(EXTRA_NO_RESUME, false);
        if (!noResume) cm.resumeIfNeeded();
        if (cm.isCasting()) ServiceKeeper.schedule(this, 60000);
        startNotification();
        return START_STICKY;
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        if (CastManager.get().isCasting()) {
            DiagLog.log("service", "task removed while casting, schedule restart");
            ServiceKeeper.schedule(this, 1500);
            try {
                Intent i = new Intent(this, HostService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
            } catch (Throwable ignored) {}
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        CastManager cm = CastManager.get();
        if (cm.isCasting()) {
            DiagLog.log("service", "destroyed while casting, keep state");
            ServiceKeeper.schedule(this, 1500);
        } else {
            cm.setServiceRunning(false);
            cm.shutdown();
        }
        super.onDestroy();
    }
}

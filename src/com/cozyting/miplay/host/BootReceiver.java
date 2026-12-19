package com.cozyting.miplay.host;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        try {
            CastManager.get().init(context.getApplicationContext());
            if (!CastManager.get().isSetupDone()) return;
            String action = intent == null ? null : intent.getAction();
            boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action)
                    || "android.intent.action.QUICKBOOT_POWERON".equals(action);
            if (boot) {
                context.getSharedPreferences("miplay_host", Context.MODE_PRIVATE)
                        .edit().putBoolean("resume_casting", false).apply();
            }
            Intent i = new Intent(context, HostService.class);
            if (boot) i.putExtra(HostService.EXTRA_NO_RESUME, true);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Throwable ignored) {}
    }
}

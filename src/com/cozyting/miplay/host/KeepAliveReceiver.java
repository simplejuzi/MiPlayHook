package com.cozyting.miplay.host;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public class KeepAliveReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        try {
            boolean resume = context.getSharedPreferences("miplay_host", Context.MODE_PRIVATE)
                    .getBoolean("resume_casting", false);
            if (!resume) return;
            ServiceKeeper.schedule(context, 60000);
            Intent i = new Intent(context, HostService.class);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
            DiagLog.init(context);
            DiagLog.log("service", "keepalive alarm start");
        } catch (Throwable ignored) {}
    }
}

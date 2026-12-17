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
            Intent i = new Intent(context, HostService.class);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Throwable ignored) {}
    }
}

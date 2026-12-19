package com.cozyting.miplay.host;

import android.content.ContentProvider;
import android.content.Context;
import android.media.AudioManager;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

public class HostProvider extends ContentProvider {
    public static final String AUTHORITY = "com.cozyting.miplay.hook.hub";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY);

    @Override public boolean onCreate() {
        CastManager.get().init(getContext());
        return true;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        int uid = android.os.Binder.getCallingUid();
        if (!isAllowedCaller(uid)) {
            throw new SecurityException("MiPlayHook provider: caller uid " + uid + " not allowed");
        }
        CastManager cm = CastManager.get();
        cm.init(getContext());
        ensureService();
        Bundle out = new Bundle();
        try {
            if ("devices".equals(method)) {
                out.putBoolean("ok", true);
                out.putString("json", cm.statusJson());
            } else if ("discover".equals(method)) {
                cm.discoverNow();
                out.putBoolean("ok", true);
                out.putString("json", cm.statusJson());
            } else if ("toggleGroup".equals(method)) {
                String id = extras == null ? null : extras.getString("id");
                String pkg = extras == null ? null : extras.getString("pkg");
                cm.toggleGroup(id, pkg);
                out.putBoolean("ok", true);
            } else if ("nativeOutput".equals(method)) {
                String name = extras == null ? null : extras.getString("name");
                cm.setNativeOutput(name);
                out.putBoolean("ok", true);
            } else if ("moduleAlive".equals(method)) {
                cm.markModuleAlive(extras == null ? 0 : extras.getInt("vc", 0));
                out.putBoolean("ok", true);
            } else if ("select".equals(method)) {
                if (!cm.isSetupDone() || !cm.isServiceRunning()) {
                    out.putBoolean("ok", false);
                    out.putString("error", "请先在 MiPlay 妙播 App 中完成引导并启动后台服务");
                    return out;
                }
                String id = extras == null ? null : extras.getString("id");
                String pkg = extras == null ? null : extras.getString("pkg");
                cm.select(id, pkg);
                out.putBoolean("ok", true);
            } else if ("volume".equals(method)) {
                int level = extras == null ? 50 : extras.getInt("level", 50);
                out.putBoolean("ok", cm.setVolume(level));
            } else if ("volumeKey".equals(method)) {
                int raw = extras == null ? 50 : extras.getInt("level", 50);
                int max = 100;
                try {
                    AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
                    if (am != null) max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                } catch (Throwable ignored) {}
                if (max <= 0) max = 100;
                int level = Math.max(0, Math.min(100, Math.round(raw * 100f / max)));
                cm.setRemoteVolumeIfCasting(level);
                out.putBoolean("ok", true);
            } else if ("playback".equals(method)) {
                int state = extras == null ? -100 : extras.getInt("state", -100);
                cm.onPlaybackState(state);
                out.putBoolean("ok", true);
            } else if ("panelVisible".equals(method)) {
                boolean v = extras != null && extras.getBoolean("visible", false);
                cm.setPanelVisible(v);
                out.putBoolean("ok", true);
            } else if ("stop".equals(method)) {
                cm.stopCast();
                out.putBoolean("ok", true);
            } else {
                out.putBoolean("ok", false);
                out.putString("error", "unknown method");
            }
        } catch (Throwable t) {
            out.putBoolean("ok", false);
            out.putString("error", String.valueOf(t));
        }
        return out;
    }

    private boolean isAllowedCaller(int uid) {
        if (uid == android.os.Process.myUid() || uid == 1000 || uid == 0) return true;
        try {
            String[] pkgs = getContext().getPackageManager().getPackagesForUid(uid);
            if (pkgs != null) {
                for (String p : pkgs) if ("com.android.systemui".equals(p)) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void ensureService() {
        try {
            CastManager cm = CastManager.get();
            if (!cm.isSetupDone() || cm.isServiceRunning()) return;
            Intent i = new Intent(getContext(), HostService.class);
            if (Build.VERSION.SDK_INT >= 26) getContext().startForegroundService(i);
            else getContext().startService(i);
        } catch (Throwable ignored) {}
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}

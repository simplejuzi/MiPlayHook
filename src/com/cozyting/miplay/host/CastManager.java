package com.cozyting.miplay.host;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioDeviceCallback;
import android.media.AudioManager;
import android.media.MediaRouter;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.cozyting.app.NativeBridge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.Set;

public final class CastManager {
    private static final String TAG = "MiPlayHost";
    private static final CastManager INSTANCE = new CastManager();
    private static final Object D_LOCK = new Object();

    public static CastManager get() { return INSTANCE; }

    private Context ctx;
    private SharedPreferences prefs;
    private volatile boolean initialized;
    private volatile boolean casting;
    private final Set<String> activeIps = new LinkedHashSet<String>();
    private volatile int volume = 50;
    private volatile String lastError = "";
    private volatile boolean moduleAlive = false;
    private volatile int moduleAliveVersion = 0;
    private volatile int ownVersionCode = 0;
    private volatile boolean setupDone = false;
    private volatile boolean serviceRunning = false;
    private volatile long handle = 0;
    private volatile int targetUid = -1;
    private volatile boolean globalCapture = true;
    private volatile String targetPkg = "";
    private volatile boolean panelVisible = false;
    private volatile boolean uiVisible = false;
    private volatile String nativeOutput = "";
    private volatile long nativeOutputAt = 0;
    private volatile boolean mediaPaused = false;
    private volatile int lastPlaybackState = -100;
    private WifiManager.WifiLock wifiLock;
    private RootCapture capture;
    private AacEncoder encoder;
    private Thread discoveryThread;
    private volatile boolean discoveryOn;
    private String cachedDevices = "[]";
    private int sessionSeq = 0;
    private long lastReconnectAt = 0;
    private volatile long lastVolLogAt = 0;
    private int reconnectCount = 0;

    private CastManager() {}

    public void init(Context c) {
        if (initialized) return;
        synchronized (this) {
            if (initialized) return;
            ctx = c.getApplicationContext();
            DiagLog.init(ctx);
            prefs = ctx.getSharedPreferences("miplay_host", Context.MODE_PRIVATE);
            globalCapture = prefs.getBoolean("global_capture", true);
            volume = prefs.getInt("preferred_volume", 50);
            try {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.registerAudioDeviceCallback(new AudioDeviceCallback() {
                        @Override public void onAudioDevicesAdded(AudioDeviceInfo[] added) {
                            if (!casting || added == null) return;
                            for (AudioDeviceInfo d : added) {
                                int t = d.getType();
                                if (t == 8 || t == 7 || t == 3 || t == 4 || t == 11 || t == 22 || t == 26 || t == 27) {
                                    DiagLog.log("cast", "native output added type=" + t + ", stop cast");
                                    stopCast();
                                    break;
                                }
                            }
                        }
                    }, new Handler(Looper.getMainLooper()));
                }
            } catch (Throwable ignored) {}
            cachedDevices = prefs.getString("devices", "[]");
            moduleAlive = prefs.getBoolean("module_alive", false);
            moduleAliveVersion = prefs.getInt("module_alive_vc", 0);
            setupDone = prefs.getBoolean("setup_done", false);
            try {
                ownVersionCode = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode;
            } catch (Throwable t) { ownVersionCode = 0; }
            initialized = true;
        }
        discoveryOn = true;
        discoveryThread = new Thread(new Runnable() {
            @Override public void run() { discoveryLoop(); }
        }, "miplay-discovery");
        discoveryThread.setDaemon(true);
        discoveryThread.start();
    }

    private void discoveryLoop() {
        while (discoveryOn) {
            try {
                String before = cachedDevices;
                discoverNow();
                if (casting) saveResumeState();
                if (!before.equals(cachedDevices)) notifyChanged();
            } catch (Throwable t) {
                Log.w(TAG, "discover", t);
                lastError = "discover: " + t;
            }
            try {
                long wait = (panelVisible || casting || uiVisible) ? 6000 : 20000;
                Thread.sleep(wait);
            } catch (InterruptedException e) { break; }
        }
    }

    public void shutdown() {
        discoveryOn = false;
        if (discoveryThread != null) discoveryThread.interrupt();
        stopCast();
    }

    public boolean isModuleAlive() { return moduleAlive; }
    public int getModuleAliveVersion() { return moduleAliveVersion; }
    public int getOwnVersionCode() { return ownVersionCode; }
    public void markModuleAlive(int versionCode) {
        DiagLog.log("module", "alive vc=" + versionCode);
        moduleAlive = true;
        if (versionCode > 0) moduleAliveVersion = versionCode;
        if (prefs != null) {
            prefs.edit().putBoolean("module_alive", true)
                    .putInt("module_alive_vc", moduleAliveVersion).apply();
        }
    }
    public boolean isSetupDone() { return setupDone; }
    public void markSetupDone() {
        setupDone = true;
        if (prefs != null) prefs.edit().putBoolean("setup_done", true).apply();
    }
    public boolean isServiceRunning() { return serviceRunning; }
    public void setServiceRunning(boolean v) { serviceRunning = v; }

    public String discoverNow() {
        synchronized (D_LOCK) {
            try {
                WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm == null) return cachedDevices;
                WifiManager.MulticastLock lock = wm.createMulticastLock("miplay-mdns");
                lock.setReferenceCounted(false);
                lock.acquire();
                try {
                    String raw = NativeBridge.discoverJsonEx(localIp(wm), 3000, "", false);
                    JSONObject o = new JSONObject(raw);
                    JSONArray merged = o.optJSONArray("merged");
                    if (merged != null) {
                        String old = cachedDevices;
                        cachedDevices = merged.toString();
                        prefs.edit().putString("devices", cachedDevices).apply();
                        if (!old.equals(cachedDevices)) {
                            StringBuilder names = new StringBuilder();
                            for (int i = 0; i < merged.length(); i++) {
                                try {
                                    JSONObject d = merged.optJSONObject(i);
                                    if (d == null) continue;
                                    if (names.length() > 0) names.append(", ");
                                    names.append(d.optString("name", d.optString("id", "?")));
                                } catch (Throwable ignored) {}
                            }
                            DiagLog.log("discover", "devices=" + merged.length() + " names=" + names);
                        }
                    }
                } finally {
                    try { lock.release(); } catch (Throwable ignored) {}
                }
            } catch (Throwable t) {
                Log.w(TAG, "discoverNow", t);
            }
            return cachedDevices;
        }
    }

    private static String localIp(WifiManager wm) {
        try {
            int ip = wm.getConnectionInfo().getIpAddress();
            if (ip == 0) return "0.0.0.0";
            return ((ip & 0xff) + "." + ((ip >> 8) & 0xff) + "." + ((ip >> 16) & 0xff) + "." + ((ip >> 24) & 0xff));
        } catch (Throwable t) {
            return "0.0.0.0";
        }
    }

    private void saveResumeState() {
        if (prefs == null) return;
        try {
            String csv;
            synchronized (this) {
                StringBuilder sb = new StringBuilder();
                for (String s : activeIps) {
                    if (sb.length() > 0) sb.append(',');
                    sb.append(s);
                }
                csv = sb.toString();
            }
            prefs.edit()
                    .putBoolean("resume_casting", casting)
                    .putString("resume_ips", csv)
                    .putString("resume_pkg", targetPkg)
                    .putBoolean("resume_paused", mediaPaused)
                    .putLong("resume_at", System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) {}
    }

    public void resumeIfNeeded() {
        if (ctx == null || prefs == null) return;
        synchronized (this) {
            if (casting) return;
        }
        if (!prefs.getBoolean("resume_casting", false)) return;
        long at = prefs.getLong("resume_at", 0);
        if (at > 0 && System.currentTimeMillis() - at > 15 * 60 * 1000L) {
            prefs.edit().putBoolean("resume_casting", false).apply();
            return;
        }
        String csv = prefs.getString("resume_ips", "");
        final Set<String> ips = new LinkedHashSet<String>();
        if (csv != null) {
            for (String s : csv.split(",")) {
                s = s.trim();
                if (!s.isEmpty()) ips.add(s);
            }
        }
        if (ips.isEmpty()) {
            prefs.edit().putBoolean("resume_casting", false).apply();
            return;
        }
        String pkg = prefs.getString("resume_pkg", "");
        int uid = -1;
        if (!globalCapture && pkg != null && !pkg.isEmpty()) {
            try { uid = ctx.getPackageManager().getApplicationInfo(pkg, 0).uid; } catch (Throwable ignored) {}
        }
        final int seq;
        synchronized (this) {
            seq = ++sessionSeq;
            casting = true;
            activeIps.clear();
            activeIps.addAll(ips);
            targetUid = uid;
            targetPkg = pkg == null ? "" : pkg;
            mediaPaused = prefs.getBoolean("resume_paused", false);
            reconnectCount = 0;
            lastError = "";
        }
        DiagLog.log("cast", "resume after service restart ips=" + csv + " pkg=" + pkg);
        new Thread(new Runnable() {
            @Override public void run() { startCast(ips, seq); }
        }, "miplay-resume").start();
    }

    public String statusJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("devices", new JSONArray(cachedDevices));
            o.put("casting", casting);
            JSONArray act = new JSONArray();
            synchronized (this) {
                for (String ip : activeIps) act.put(ip);
            }
            o.put("activeIps", act);
            o.put("active", act.length() > 0 ? act.optString(0) : "");
            o.put("volume", currentVolumePercent());
            o.put("moduleAlive", moduleAlive);
            o.put("setupDone", setupDone);
            o.put("serviceRunning", serviceRunning);
            o.put("captureMode", targetUid >= 0 ? "single_app" : "global_media");
            o.put("targetPkg", targetPkg);
            o.put("paused", mediaPaused);
            if (!lastError.isEmpty()) o.put("error", lastError);
            return o.toString();
        } catch (Throwable t) {
            return "{\"devices\":[],\"casting\":false,\"volume\":50}";
        }
    }

    private int currentVolumePercent() {
        if (casting) return volume;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            return max <= 0 ? 0 : Math.round(cur * 100f / max);
        } catch (Throwable t) {
            return 50;
        }
    }

    public boolean isGlobalCapture() { return globalCapture; }

    public void setGlobalCapture(boolean global) {
        globalCapture = global;
        try {
            prefs.edit().putBoolean("global_capture", global).apply();
        } catch (Throwable ignored) {}
    }

    public void select(final String id, final String pkg) {
        if (id == null || id.isEmpty()) return;
        DiagLog.log("cast", "select " + id + " pkg=" + pkg);
        if ("this".equals(id)) { stopCast(); return; }
        synchronized (this) {
            if (casting && activeIps.size() == 1 && activeIps.contains(id)) return;
        }
        stopCast();
        int uid = -1;
        if (!globalCapture && pkg != null && !pkg.isEmpty()) {
            try { uid = ctx.getPackageManager().getApplicationInfo(pkg, 0).uid; } catch (Throwable ignored) {}
        }
        DiagLog.log("capture", "uid=" + uid + " mode=" + (uid >= 0 ? "single_app" : "global_media"));
        final int seq;
        final Set<String> ips = new LinkedHashSet<String>();
        synchronized (this) {
            seq = ++sessionSeq;
            casting = true;
            activeIps.clear();
            activeIps.add(id);
            ips.add(id);
            targetUid = uid;
            targetPkg = pkg == null ? "" : pkg;
            mediaPaused = (lastPlaybackState == 2);
            reconnectCount = 0;
            lastError = "";
        }
        saveResumeState();
        new Thread(new Runnable() {
            @Override public void run() { startCast(ips, seq); }
        }, "miplay-cast").start();
    }

    /** 长按设备：加入/移出多设备组合。 */
    public void toggleGroup(final String id, final String pkg) {
        if (id == null || id.isEmpty() || "this".equals(id)) return;
        synchronized (this) {
            if (casting) {
                long h = handle;
                if (h == 0) return;
                if (activeIps.contains(id)) {
                    try { NativeBridge.queueRemoveReceiver(h, id); } catch (Throwable ignored) {}
                    activeIps.remove(id);
                    if (activeIps.isEmpty()) { stopCast(); return; }
                } else {
                    try { NativeBridge.queueAddReceiver(h, id); } catch (Throwable ignored) {}
                    activeIps.add(id);
                }
                saveResumeState();
                notifyChanged();
                return;
            }
        }
        select(id, pkg);
    }

    private void startCast(final Set<String> ips, final int seq) {
        try {
            synchronized (this) {
                if (!casting || sessionSeq != seq) return;
            }
            NativeBridge.setAuthMode(0);
            NativeBridge.setVolumeGuardPolicy(true, 60);
            long h = NativeBridge.create(false);
            synchronized (this) {
                if (!casting || sessionSeq != seq) { NativeBridge.stop(h); return; }
                handle = h;
            }
            acquireWifiLock();
            AacEncoder enc = new AacEncoder(new AacEncoder.Sink() {
                @Override public void onAu(byte[] au) {
                    if (mediaPaused) return;
                    long cur = handle;
                    if (cur != 0) NativeBridge.pushAac(cur, au);
                }
            });
            encoder = enc;
            RootCapture cap = new RootCapture(ctx, enc, targetUid, new Runnable() {
                @Override public void run() { onCaptureFatal(seq); }
            });
            capture = cap;
            cap.start();
            synchronized (this) {
                if (!casting || sessionSeq != seq) return;
            }
            int delay = autoDelay();
            StringBuilder sb = new StringBuilder();
            for (String s : ips) {
                if (sb.length() > 0) sb.append(',');
                sb.append(s);
            }
            String res = NativeBridge.connectWithVolumeConfirm(
                    h, sb.toString(), delay, -1, -1, "",
                    Build.MODEL == null ? "Android" : Build.MODEL, false);
            Log.i(TAG, "connect result: " + res);
            DiagLog.log("cast", "connect: " + res);
            if (res == null || (res.contains("\"error\"") && !res.contains("\"receivers\""))) {
                throw new java.io.IOException("connect failed: " + res);
            }
            lastError = "";
            int original = -1;
            try {
                JSONObject ro = new JSONObject(res);
                JSONArray rs = ro.optJSONArray("receivers");
                if (rs != null && rs.length() > 0) {
                    original = rs.optJSONObject(0).optInt("volume_original", -1);
                }
            } catch (Throwable ignored) {}
            if (original > 0) {
                volume = original;
                DiagLog.log("cast", "volume kept " + original);
            } else {
                int initVol = volume > 0 ? volume : 50;
                long cur = handle;
                if (cur != 0) {
                    for (String ip : ips) NativeBridge.queueSetVolumeChecked(cur, ip, initVol, false);
                    volume = initVol;
                    DiagLog.log("cast", "initial volume " + initVol + " (speaker was " + original + ")");
                }
            }
            saveResumeState();
            if (ctx != null) ServiceKeeper.schedule(ctx, 60000);
            notifyChanged();
        } catch (Throwable t) {
            Log.e(TAG, "cast failed", t);
            DiagLog.log("cast", "failed: " + t);
            lastError = String.valueOf(t.getMessage());
            stopCast(seq);
            notifyChanged();
        }
    }

    private void onCaptureFatal(final int seq) {
        DiagLog.log("capture", "fatal seq=" + seq);
        synchronized (this) {
            if (!casting || sessionSeq != seq) return;
            long now = System.currentTimeMillis();
            if (now - lastReconnectAt > 30000) reconnectCount = 0;
            if (reconnectCount >= 2) {
                lastError = "采集中断，重连次数过多";
                stopCast(seq);
                return;
            }
            reconnectCount++;
            lastReconnectAt = now;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    RootCapture old;
                    AacEncoder enc;
                    synchronized (CastManager.this) {
                        if (!casting || sessionSeq != seq) return;
                        old = capture;
                        enc = encoder;
                    }
                    if (old != null) old.stop();
                    if (enc == null) throw new java.io.IOException("no encoder");
                    RootCapture fresh = new RootCapture(ctx, enc, targetUid, new Runnable() {
                        @Override public void run() { onCaptureFatal(seq); }
                    });
                    capture = fresh;
                    fresh.start();
                    Log.i(TAG, "capture reconnected");
                    lastError = "";
                    notifyChanged();
                } catch (Throwable t) {
                    lastError = "重连失败: " + t;
                    stopCast(seq);
                    notifyChanged();
                }
            }
        }, "miplay-reconnect").start();
    }

    private int autoDelay() {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int freq = wm.getConnectionInfo().getFrequency();
            return NativeBridge.delayForFrequency(freq);
        } catch (Throwable t) {
            return 1000;
        }
    }

    public void stopCast() { stopCast(-1); }

    private void stopCast(int expectSeq) {
        DiagLog.log("cast", "stop");
        RootCapture cap;
        AacEncoder enc;
        long h;
        synchronized (this) {
            if (expectSeq >= 0 && sessionSeq != expectSeq) return;
            ++sessionSeq;
            casting = false;
            activeIps.clear();
            cap = capture; capture = null;
            enc = encoder; encoder = null;
            h = handle; handle = 0;
        }
        if (prefs != null) prefs.edit().putBoolean("resume_casting", false).apply();
        ServiceKeeper.cancel(ctx);
        if (cap != null) { cap.stop(); cap.await(800); }
        if (h != 0) { try { NativeBridge.stop(h); } catch (Throwable ignored) {} }
        if (enc != null) enc.release();
        releaseWifiLock();
        notifyChanged();
    }

    public void setRemoteVolumeIfCasting(int level) {
        level = Math.max(0, Math.min(100, level));
        synchronized (this) {
            if (!casting) return;
            long h = handle;
            if (h == 0) return;
            try {
                for (String ip : activeIps) NativeBridge.queueSetVolumeChecked(h, ip, level, false);
                volume = level;
                if (prefs != null) prefs.edit().putInt("preferred_volume", level).apply();
                long now = System.currentTimeMillis();
                if (now - lastVolLogAt > 500) {
                    lastVolLogAt = now;
                    DiagLog.log("volume", "system->" + level);
                }
            } catch (Throwable t) { lastError = "volume: " + t; }
        }
    }

    public boolean setVolume(int level) {
        level = Math.max(0, Math.min(100, level));
        if (casting) {
            synchronized (this) {
                long h = handle;
                if (h != 0) {
                    try {
                        for (String ip : activeIps) NativeBridge.queueSetVolumeChecked(h, ip, level, false);
                        volume = level;
                        if (prefs != null) prefs.edit().putInt("preferred_volume", level).apply();
                        return true;
                    } catch (Throwable t) {
                        lastError = "volume: " + t;
                        return false;
                    }
                }
            }
        }
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * level / 100f), 0);
            return true;
        } catch (Throwable t) {
            lastError = "volume: " + t;
            return false;
        }
    }

    public void setNativeOutput(String name) {
        if (name == null) return;
        nativeOutput = name.trim();
        nativeOutputAt = System.currentTimeMillis();
    }

    public void setUiVisible(boolean v) {
        uiVisible = v;
        if (v) {
            new Thread(new Runnable() {
                @Override public void run() {
                    String before = cachedDevices;
                    discoverNow();
                    if (!before.equals(cachedDevices)) notifyChanged();
                }
            }, "miplay-discover-ui").start();
        }
    }

    private void setPhoneMediaVolume(int level) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            if (max <= 0) return;
            int idx = Math.max(0, Math.min(max, Math.round(level * max / 100f)));
            am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0);
        } catch (Throwable ignored) {}
    }

    private int currentMediaPercent() {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            if (max <= 0) return 50;
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            return Math.max(0, Math.min(100, Math.round(cur * 100f / max)));
        } catch (Throwable ignored) { return 50; }
    }

    public String systemOutputName() {
        long now = System.currentTimeMillis();
        String hookName = nativeOutput;
        if (hookName != null && !hookName.isEmpty() && now - nativeOutputAt < 6000) return hookName;
        try {
            MediaRouter mr = null;
            try {
                Class<?> mrc = Class.forName("android.media.MediaRouter");
                Object obj = mrc.getMethod("getInstance", Context.class).invoke(null, ctx);
                if (obj instanceof MediaRouter) mr = (MediaRouter) obj;
            } catch (Throwable ignored) {}
            if (mr != null) {
                MediaRouter.RouteInfo ri = mr.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO);
                if (ri != null) {
                    CharSequence n = ri.getName();
                    if (n != null && n.length() > 0) return n.toString();
                }
            }
        } catch (Throwable ignored) {}
        if (hookName != null && !hookName.isEmpty()) return hookName;
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    Class<?> ab = Class.forName("android.media.AudioAttributes$Builder");
                    Object b = ab.getConstructor().newInstance();
                    b = ab.getMethod("setUsage", int.class).invoke(b, 1);
                    b = ab.getMethod("setContentType", int.class).invoke(b, 2);
                    Object attr = ab.getMethod("build").invoke(b);
                    Object list = am.getClass().getMethod("getDevicesForAttributes",
                            Class.forName("android.media.AudioAttributes")).invoke(am, attr);
                    if (list instanceof java.util.List) {
                        java.util.List<?> l = (java.util.List<?>) list;
                        AudioDeviceInfo best = null;
                        int bestScore = -1;
                        for (Object o : l) {
                            if (!(o instanceof AudioDeviceInfo)) continue;
                            AudioDeviceInfo d = (AudioDeviceInfo) o;
                            int sc = outScore(d.getType());
                            if (sc > bestScore) { bestScore = sc; best = d; }
                        }
                        if (best != null) {
                            String n = outDeviceName(best);
                            if (n != null) return n;
                        }
                    }
                } catch (Throwable ignored) {}
            }
            AudioDeviceInfo[] outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            AudioDeviceInfo best = null;
            int bestScore = -1;
            for (AudioDeviceInfo d : outs) {
                int sc = outScore(d.getType());
                if (sc > bestScore) { bestScore = sc; best = d; }
            }
            if (best != null) {
                String n = outDeviceName(best);
                if (n != null) return n;
            }
        } catch (Throwable ignored) {}
        return "本机扬声器";
    }

    private static int outScore(int t) {
        if (t == 8 || t == 26 || t == 27) return 6;
        if (t == 7) return 5;
        if (t == 3 || t == 4) return 4;
        if (t == 22 || t == 11) return 3;
        if (t == 9) return 2;
        if (t == 2) return 1;
        return -1;
    }

    private static String outKind(int t) {
        if (t == 8 || t == 26 || t == 27 || t == 7) return "蓝牙音频设备";
        if (t == 3 || t == 4) return "有线耳机";
        if (t == 22 || t == 11) return "USB 音频设备";
        if (t == 9) return "HDMI 设备";
        if (t == 2) return "本机扬声器";
        return null;
    }

    private String outDeviceName(AudioDeviceInfo d) {
        try {
            CharSequence cs = d.getProductName();
            if (cs != null) {
                String pn = cs.toString().trim();
                if (!pn.isEmpty() && !"unknown".equalsIgnoreCase(pn)) return pn;
            }
        } catch (Throwable ignored) {}
        return outKind(d.getType());
    }

    public boolean isCasting() { return casting; }

    public void setPanelVisible(boolean v) {
        panelVisible = v;
        if (v) {
            new Thread(new Runnable() {
                @Override public void run() {
                    String before = cachedDevices;
                    discoverNow();
                    if (!before.equals(cachedDevices)) notifyChanged();
                }
            }, "miplay-discover-now").start();
        }
    }

    public void onPlaybackState(int state) {
        lastPlaybackState = state;
        boolean paused = (state == 2);
        boolean playing = (state == 3);
        synchronized (this) {
            if (!casting) { mediaPaused = false; return; }
            long h = handle;
            if (h == 0) return;
            if (paused) {
                mediaPaused = true;
                try { NativeBridge.pause(h); } catch (Throwable ignored) {}
            } else if (playing) {
                mediaPaused = false;
                try { NativeBridge.resume(h); } catch (Throwable ignored) {}
            }
        }
    }

    private void acquireWifiLock() {
        try {
            if (wifiLock == null) {
                WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "miplay-cast");
                    wifiLock.setReferenceCounted(false);
                }
            }
            if (wifiLock != null && !wifiLock.isHeld()) wifiLock.acquire();
        } catch (Throwable ignored) {}
    }

    private void releaseWifiLock() {
        try { if (wifiLock != null && wifiLock.isHeld()) wifiLock.release(); } catch (Throwable ignored) {}
    }

    private void notifyChanged() {
        try {
            if (ctx != null) ctx.sendBroadcast(new Intent("com.cozyting.miplay.STATE_CHANGED"));
        } catch (Throwable ignored) {}
    }
}

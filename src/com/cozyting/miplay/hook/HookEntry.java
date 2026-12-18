package com.cozyting.miplay.hook;

import android.content.Context;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class HookEntry extends XposedModule {
    private static final String TAG = "MiPlayHook";
    private static final String MERGED = "com.cozyting.miplay.hook.merge.MergedAdapter";
    private static String sApkPath;
    private static ClassLoader sHelperLoader;
    private static volatile Context sAppContext;
    private static volatile Object sSwitchController;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        Log.i(TAG, "onModuleLoaded process=" + param.getProcessName());
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        try {
            Log.i(TAG, "onPackageLoaded pkg=" + param.getPackageName());
            if (!"com.android.systemui".equals(param.getPackageName())) return;
            sApkPath = getModuleApplicationInfo().sourceDir;
            ClassLoader cl = param.getDefaultClassLoader();

            Class<?> page = findClassOrNull(cl,
                    "com.oplus.systemui.media.output.OplusMediaOutputSwitchingPage",
                    "com.oplus.systemui.media.OplusMediaOutputSwitchingPage",
                    "com.oplus.systemui.media.output.OplusMediaOutputPage");
            if (page != null) {
                try { safeHook(page.getDeclaredMethod("createDialogView")); } catch (Throwable t) { Log.w(TAG, "createDialogView hook: " + t); }
                try { safeHook(page.getDeclaredMethod("onShow")); } catch (Throwable t) { Log.w(TAG, "onShow hook: " + t); }
                try { safeHook(page.getDeclaredMethod("onDeviceListChanged")); } catch (Throwable t) { Log.w(TAG, "deviceList hook: " + t); }
            } else {
                Log.e(TAG, "ColorOS media output page class not found; UI injection disabled");
            }

            try {
                Class<?> adapter = findClassOrNull(cl,
                        "com.oplus.systemui.media.output.OplusMediaOutputAdapter",
                        "com.oplus.systemui.media.OplusMediaOutputAdapter");
                if (adapter != null) safeHook(adapter.getDeclaredMethod("updateItems"));
            } catch (Throwable t) {
                Log.e(TAG, "adapter hook failed", t);
            }

            // system volume keys / volume panel -> MiPlay device volume
            try {
                Class<?> vol = Class.forName("com.android.systemui.volume.VolumeDialogControllerImpl", false, cl);
                hook(vol.getDeclaredMethod("onVolumeChangedW", int.class, int.class, boolean.class, boolean.class))
                    .intercept(new XposedInterface.Hooker() {
                        @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                            Object r = chain.proceed();
                            try {
                                int stream = ((Number) chain.getArg(0)).intValue();
                                int index = ((Number) chain.getArg(1)).intValue();
                                if (stream == 3) scheduleVolumeKey(index);
                            } catch (Throwable t) { Log.w(TAG, "volume notify", t); }
                            return r;
                        }
                    });
            } catch (Throwable t) {
                Log.w(TAG, "volume hook failed: " + t);
            }

            try {
                Class<?> vol2 = Class.forName("com.android.systemui.volume.VolumeDialogControllerImpl", false, cl);
                hook(vol2.getDeclaredMethod("setStreamVolume", int.class, int.class, boolean.class))
                    .intercept(new XposedInterface.Hooker() {
                        @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                            Object r = chain.proceed();
                            try {
                                int stream = ((Number) chain.getArg(0)).intValue();
                                int index = ((Number) chain.getArg(1)).intValue();
                                if (stream == 3) scheduleVolumeKey(index);
                            } catch (Throwable t) { Log.w(TAG, "volume slider notify", t); }
                            return r;
                        }
                    });
            } catch (Throwable t) {
                Log.w(TAG, "setStreamVolume hook failed: " + t);
            }

            // page height: add room for extra rows when many devices
            try {
                Class<?> ctl0 = Class.forName("com.oplus.systemui.media.output.OplusMediaOutputPageController", false, cl);
                hook(ctl0.getDeclaredMethod("customHeight")).intercept(new XposedInterface.Hooker() {
                    @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        Object r = chain.proceed();
                        int h = (r instanceof Number) ? ((Number) r).intValue() : 0;
                        return Integer.valueOf(h + extraPanelHeightPx());
                    }
                });
            } catch (Throwable t) {
                Log.w(TAG, "height hook failed: " + t);
            }

            // tapping a native speaker / bluetooth row -> stop MiPlay cast
            try {
                Class<?> ctl = Class.forName("com.android.systemui.media.dialog.MediaSwitchingController", false, cl);
                Class<?> md = Class.forName("com.android.settingslib.media.MediaDevice", false, cl);
                hook(ctl.getDeclaredMethod("connectDevice", md)).intercept(new XposedInterface.Hooker() {
                    @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        Object r = chain.proceed();
                        try { requestStopCast(); } catch (Throwable t) { Log.w(TAG, "stop cast request", t); }
                        try {
                            Object self = chain.getThisObject();
                            if (self != null) { sSwitchController = self; reportNativeOutput(self, 350); }
                        } catch (Throwable t) { Log.w(TAG, "native output report", t); }
                        return r;
                    }
                });
            } catch (Throwable t) {
                Log.w(TAG, "native-route hook failed: " + t);
            }
            try {
                Class<?> appCls = Class.forName("android.app.Application", false, cl);
                hook(appCls.getDeclaredMethod("onCreate")).intercept(new XposedInterface.Hooker() {
                    @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                        Object r = chain.proceed();
                        try {
                            Object o = chain.getThisObject();
                            if (o instanceof Context) {
                                sAppContext = (Context) o;
                                notifyAlive((Context) o);
                            }
                        } catch (Throwable t) { Log.w(TAG, "alive notify", t); }
                        return r;
                    }
                });
            } catch (Throwable t) {
                Log.e(TAG, "application hook failed", t);
            }
            startAliveWatchdog();
            Log.i(TAG, "hooks installed");
        } catch (Throwable t) {
            Log.e(TAG, "hook load failed", t);
        }
    }

    private static volatile boolean sAliveSent = false;

    private static void notifyAlive(final Context ctx) {
        if (sAliveSent) return;
        new Thread(new Runnable() {
            @Override public void run() { reportAlive(ctx); }
        }, "miplay-alive").start();
    }

    private static void reportAlive(Context ctx) {
        if (sAliveSent) return;
        try {
            Bundle b = new Bundle();
            b.putString("src", "module");
            ctx.getContentResolver().call(
                    Uri.parse("content://com.cozyting.miplay.hook.hub"), "moduleAlive", null, b);
            sAliveSent = true;
            Log.i(TAG, "moduleAlive reported");
        } catch (Throwable t) {
            Log.w(TAG, "moduleAlive failed: " + t);
        }
    }

    private static void startAliveWatchdog() {
        new Thread(new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 120 && !sAliveSent; i++) {
                    try {
                        Class<?> at = Class.forName("android.app.ActivityThread");
                        Object app = at.getMethod("currentApplication").invoke(null);
                        if (app instanceof Context) reportAlive((Context) app);
                    } catch (Throwable ignored) {}
                    try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                }
            }
        }, "miplay-alive-watch").start();
    }

    private static Class<?> findClassOrNull(ClassLoader cl, String... names) {
        for (String n : names) {
            try { return Class.forName(n, false, cl); } catch (Throwable ignored) {}
        }
        return null;
    }

    private static void reportNativeOutput(final Object controller, final long delayMs) {
        if (controller == null) return;
        final Context c = currentContext();
        if (c == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                if (delayMs > 0) {
                    try { Thread.sleep(delayMs); } catch (InterruptedException e) { return; }
                }
                try {
                    Object dev = call(controller, "getCurrentConnectedMediaDevice");
                    if (dev == null) return;
                    Object name = call(dev, "getName");
                    if (name == null) return;
                    String s = name.toString();
                    if (s.isEmpty()) return;
                    Bundle b = new Bundle();
                    b.putString("name", s);
                    c.getContentResolver().call(
                            Uri.parse("content://com.cozyting.miplay.hook.hub"), "nativeOutput", null, b);
                } catch (Throwable ignored) {}
            }
        }, "miplay-native-output").start();
    }

    private static Context currentContext() {
        Context c = sAppContext;
        if (c != null) return c;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable ignored) {}
        return null;
    }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static int sPendingVolume = -1;
    private static final Runnable sVolumeRunnable = new Runnable() {
        @Override public void run() {
            int idx = sPendingVolume;
            if (idx >= 0) notifyVolumeKey(idx);
        }
    };

    private static int extraPanelHeightPx() {
        Context c = currentContext();
        if (c == null) return 0;
        int count = 0;
        try {
            Bundle b = c.getContentResolver().call(
                    Uri.parse("content://com.cozyting.miplay.hook.hub"), "devices", null, null);
            String json = b == null ? null : b.getString("json");
            if (json != null) {
                JSONObject o = new JSONObject(json);
                JSONArray a = o.optJSONArray("devices");
                if (a != null) count = a.length();
            }
        } catch (Throwable ignored) {}
        int extraRows = 1 + Math.min(2, Math.max(0, count - 2));
        return Math.round(extraRows * 56f * c.getResources().getDisplayMetrics().density);
    }

    private static void scheduleVolumeKey(int index) {
        sPendingVolume = index;
        sMain.removeCallbacks(sVolumeRunnable);
        sMain.postDelayed(sVolumeRunnable, 150);
    }

    private static void notifyVolumeKey(final int index) {
        final Context c = currentContext();
        if (c == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
                    int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                    int pct = max <= 0 ? 0 : Math.round(index * 100f / max);
                    Bundle b = new Bundle();
                    b.putInt("level", pct);
                    c.getContentResolver().call(
                            Uri.parse("content://com.cozyting.miplay.hook.hub"), "volumeKey", null, b);
                } catch (Throwable ignored) {}
            }
        }, "miplay-volume").start();
    }

    private static void requestStopCast() {
        final Context c = currentContext();
        if (c == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    c.getContentResolver().call(
                            Uri.parse("content://com.cozyting.miplay.hook.hub"), "stop", null, null);
                } catch (Throwable ignored) {}
            }
        }, "miplay-stop").start();
    }

    private void safeHook(final Method m) {
        try {
            hook(m).intercept(new XposedInterface.Hooker() {
                @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
                    Object result = chain.proceed();
                    try { attach(chain.getThisObject()); }
                    catch (Throwable t) { Log.e(TAG, "attach error", t); }
                    return result;
                }
            });
        } catch (Throwable t) {
            Log.e(TAG, "hook failed: " + m, t);
        }
    }

    private static void attach(Object obj) {
        if (obj == null) return;
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() { attach(obj); }
                });
                return;
            }
            Object page = obj;
            if (!obj.getClass().getName().endsWith("OplusMediaOutputSwitchingPage")) {
                page = getField(obj, "mediaOutputSwitchingPage");
                if (page == null) return;
            }
            Context ctx = (Context) call(page, "getContext");
            if (ctx == null) return;
            Object rv = getField(page, "devicesRecyclerView");
            if (rv == null) return;
            Object cur = call(rv, "getAdapter");
            if (cur == null) return;
            try {
                Object mctl = getField(cur, "mController");
                if (mctl != null) sSwitchController = mctl;
            } catch (Throwable ignored) {}
            if (sSwitchController != null) reportNativeOutput(sSwitchController, 0);
            if (MERGED.equals(cur.getClass().getName())) {
                try {
                    Object mc = getField(page, "mediaController");
                    if (mc != null) call(cur, "setController", mc);
                } catch (Throwable ignored) {}
                return;
            }

            ClassLoader cl = ctx.getClassLoader();
            Class<?> adapterCls = Class.forName("androidx.recyclerview.widget.RecyclerView$Adapter", false, cl);
            Class<?> merged = Class.forName(MERGED, true, helperLoader(ctx));
            Class<?> mcCls = Class.forName("android.media.session.MediaController", false, cl);
            Constructor<?> ctor = merged.getConstructor(adapterCls, Context.class, mcCls);
            Object mc = null;
            try { mc = getField(page, "mediaController"); } catch (Throwable ignored) {}
            Object wrapper = ctor.newInstance(cur, ctx, mc);
            call(rv, "setAdapter", wrapper);
            Log.i(TAG, "merged adapter attached, base=" + cur.getClass().getName());
        } catch (Throwable t) {
            Log.e(TAG, "attach error", t);
        }
    }

    private static ClassLoader helperLoader(Context ctx) throws Exception {
        if (sHelperLoader != null) return sHelperLoader;
        if (sApkPath == null) throw new IllegalStateException("module apk path unknown");
        ZipFile zf = new ZipFile(sApkPath);
        ZipEntry entry = zf.getEntry("assets/merge.dex");
        if (entry == null) { zf.close(); throw new IllegalStateException("assets/merge.dex missing"); }
        InputStream in = zf.getInputStream(entry);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        zf.close();
        byte[] dex = bos.toByteArray();
        ByteBuffer bb = ByteBuffer.allocateDirect(dex.length);
        bb.put(dex);
        bb.position(0);
        sHelperLoader = new dalvik.system.InMemoryDexClassLoader(bb, ctx.getClassLoader());
        Log.i(TAG, "helper loader ready, dex=" + dex.length);
        return sHelperLoader;
    }

    private static Object getField(Object target, String name) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object call(Object target, String name, Object... args) throws Exception {
        if (target == null) throw new NullPointerException("target null: " + name);
        Class<?> c = target.getClass();
        while (c != null) {
            for (Method m : c.getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
                try { return m.invoke(target, args); }
                catch (IllegalArgumentException ignored) {}
            }
            c = c.getSuperclass();
        }
        throw new NoSuchMethodException(name);
    }
}

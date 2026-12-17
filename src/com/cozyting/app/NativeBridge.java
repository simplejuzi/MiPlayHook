package com.cozyting.app;

/** JNI bridge into libcozyting_core.so (symbols are registered by the native library). */
public final class NativeBridge {
    static {
        System.loadLibrary("cozyting_core");
        init();
    }

    private NativeBridge() {}

    public static native void init();
    public static native String discoverJsonEx(String localIp, int timeoutMs, String cachedJson, boolean forceRefreshNames);
    public static native long create(boolean silent);
    public static native void setAuthMode(int mode);
    public static native void setVolumeGuardPolicy(boolean enabled, int safeLimit);
    public static native String connectWithVolumeConfirm(long handle, String ips, int delayMs,
            int premute, int volumeAfterPlay, String refFunction, String sourceName, boolean volumeConfirmed);
    public static native int pushAac(long handle, byte[] au);
    public static native String queueAddReceiver(long handle, String ip);
    public static native boolean queueRemoveReceiver(long handle, String ip);
    public static native String queueSetVolumeChecked(long handle, String ip, int volume, boolean confirmed);
    public static native String stats(long handle);
    public static native void stop(long handle);
    public static native int delayForFrequency(int mhz);
    public static native String pause(long handle);
    public static native String resume(long handle);
}

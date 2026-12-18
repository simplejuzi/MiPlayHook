package com.cozyting.miplay.host;

import android.content.Context;
import android.content.pm.PackageManager;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Client side of the CozyTing shell-capture protocol: the root helper (loaded
 * via app_process from the installed 窝爱听 APK) connects back on loopback and
 * streams 4096-byte 48k/s16/stereo PCM frames after token authentication.
 */
final class RootCapture {
    private static final String TAG = "MiPlayHost";
    private static final int FRAME = 4096;

    private final Context ctx;
    private final AacEncoder encoder;
    private final int targetUid;
    private final Runnable onFatal;
    private volatile boolean active;
    public volatile String helperStatus = "";
    private ServerSocket ctlSrv, pcmSrv;
    private Socket ctl, pcm;
    private BufferedReader ctlIn;
    private BufferedWriter ctlOut;
    private Thread hbThread, pcmThread;

    RootCapture(Context ctx, AacEncoder encoder, int targetUid, Runnable onFatal) {
        this.ctx = ctx;
        this.encoder = encoder;
        this.targetUid = targetUid;
        this.onFatal = onFatal;
    }

    void start() throws Exception {
        active = true;
        InetAddress loop = InetAddress.getByName("127.0.0.1");
        ctlSrv = new ServerSocket(0, 2, loop);
        pcmSrv = new ServerSocket(0, 2, loop);
        ctlSrv.setSoTimeout(8000);
        pcmSrv.setSoTimeout(8000);
        final int ctlPort = ctlSrv.getLocalPort();
        final int pcmPort = pcmSrv.getLocalPort();
        final byte[] token = new byte[32];
        new SecureRandom().nextBytes(token);
        final String tokenHex = hex(token);

        final Object lock = new Object();
        final int[] ready = { 0 };
        final String[] err = { null };

        Thread tCtl = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    for (int i = 0; i < 4; i++) {
                        Socket s = ctlSrv.accept();
                        s.setTcpNoDelay(true);
                        BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), "ISO-8859-1"));
                        String line = r.readLine();
                        String tok = null;
                        try { tok = new JSONObject(line).optString("auth", ""); } catch (Throwable ignored) {}
                        byte[] got = fromHex(tok);
                        if (got != null && MessageDigest.isEqual(token, got)) {
                            ctl = s;
                            ctlIn = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8"));
                            synchronized (lock) { ready[0]++; lock.notifyAll(); }
                            return;
                        }
                        s.close();
                    }
                    synchronized (lock) { if (err[0] == null) err[0] = "ctl auth failed"; lock.notifyAll(); }
                } catch (Throwable t) {
                    synchronized (lock) { if (err[0] == null) err[0] = "ctl " + t; lock.notifyAll(); }
                }
            }
        }, "miplay-cap-ctl");
        tCtl.start();

        Thread tPcm = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    for (int i = 0; i < 4; i++) {
                        Socket s = pcmSrv.accept();
                        s.setTcpNoDelay(true);
                        byte[] buf = new byte[32];
                        DataInputStream in = new DataInputStream(s.getInputStream());
                        in.readFully(buf);
                        if (MessageDigest.isEqual(token, buf)) {
                            pcm = s;
                            synchronized (lock) { ready[0]++; lock.notifyAll(); }
                            return;
                        }
                        s.close();
                    }
                    synchronized (lock) { if (err[0] == null) err[0] = "pcm auth failed"; lock.notifyAll(); }
                } catch (Throwable t) {
                    synchronized (lock) { if (err[0] == null) err[0] = "pcm " + t; lock.notifyAll(); }
                }
            }
        }, "miplay-cap-pcm");
        tPcm.start();

        String helperApk = extractHelper(ctx).getAbsolutePath();
        String cmd = "(CLASSPATH='" + helperApk.replace("'", "'\\''") + "' /system/bin/setsid /system/bin/app_process /system/bin "
                + "com.cozyting.app.capture.shell.ShellAudioHelperMain --ctl-port " + ctlPort
                + " --pcm-port " + pcmPort + " --token '" + tokenHex + "' </dev/null >/dev/null 2>&1 &); sleep 1";
        final Process[] proc = new Process[1];
        try {
            ProcessBuilder pb = new ProcessBuilder("su", "-c", cmd);
            pb.redirectErrorStream(true);
            proc[0] = pb.start();
        } catch (Exception e) {
            throw new IOException("root 启动失败: " + e.getMessage());
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    InputStream in = proc[0].getInputStream();
                    byte[] b = new byte[1024];
                    while (in.read(b) > 0) { /* drain */ }
                    proc[0].waitFor();
                } catch (Throwable ignored) {}
            }
        }, "miplay-cap-su").start();

        long deadline = System.currentTimeMillis() + 20000;
        synchronized (lock) {
            while (ready[0] < 2 && err[0] == null) {
                long wait = deadline - System.currentTimeMillis();
                if (wait <= 0) break;
                lock.wait(wait);
            }
            if (err[0] != null) throw new IOException(err[0]);
            if (ready[0] < 2) throw new IOException("采集 helper 握手超时（检查 su 授权）");
        }
        closeQuietly(ctlSrv);
        closeQuietly(pcmSrv);
        ctlSrv = null;
        pcmSrv = null;

        ctlOut = new BufferedWriter(new OutputStreamWriter(ctl.getOutputStream(), "UTF-8"));
        JSONObject cmdJson = new JSONObject();
        if (targetUid >= 0) {
            cmdJson.put("cmd", "start_single_uid");
            cmdJson.put("uid", targetUid);
        } else {
            cmdJson.put("cmd", "start_global_media");
        }
        cmdJson.put("mute_local", true);
        writeCtl(cmdJson.toString());
        ctl.setSoTimeout(4000);
        String resp = ctlIn.readLine();
        JSONObject ro = new JSONObject(resp == null ? "{}" : resp);
        if (!ro.optBoolean("ok", false)) throw new IOException("helper start failed: " + resp);
        helperStatus = ro.optString("status", "") + " | " + ro.optString("mute_handling", "");
        DiagLog.log("capture", "helper " + helperStatus);
        ctl.setSoTimeout(1500);

        pcmThread = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    DataInputStream in = new DataInputStream(pcm.getInputStream());
                    byte[] buf = new byte[FRAME];
                    while (active) {
                        in.readFully(buf);
                        encoder.encode(buf, FRAME);
                    }
                } catch (Throwable t) {
                    if (active) {
                        Log.w(TAG, "pcm stream ended: " + t);
                        active = false;
                        if (onFatal != null) onFatal.run();
                    }
                }
            }
        }, "miplay-cap-pcm");
        pcmThread.setPriority(Thread.MAX_PRIORITY);
        pcmThread.start();

        hbThread = new Thread(new Runnable() {
            @Override public void run() {
                int misses = 0;
                while (active) {
                    try {
                        Thread.sleep(500);
                        JSONObject p = new JSONObject();
                        p.put("cmd", "ping");
                        writeCtl(p.toString());
                        String line = ctlIn.readLine();
                        if (line == null) throw new IOException("ctl closed");
                        misses = 0;
                    } catch (InterruptedException ie) {
                        break;
                    } catch (Throwable t) {
                        if (++misses >= 3) break;
                    }
                }
                if (active) {
                    active = false;
                    if (onFatal != null) onFatal.run();
                }
            }
        }, "miplay-cap-hb");
        hbThread.start();
    }

    private synchronized void writeCtl(String line) throws IOException {
        ctlOut.write(line);
        ctlOut.newLine();
        ctlOut.flush();
    }

    void stop() {
        active = false;
        try {
            if (ctlOut != null) {
                JSONObject j = new JSONObject();
                j.put("cmd", "stop");
                writeCtl(j.toString());
            }
        } catch (Throwable ignored) {}
        closeQuietly(pcm);
        closeQuietly(ctl);
        closeQuietly(pcmSrv);
        closeQuietly(ctlSrv);
        pcm = null; ctl = null; pcmSrv = null; ctlSrv = null;
        if (pcmThread != null) pcmThread.interrupt();
        if (hbThread != null) hbThread.interrupt();
    }

    void await(long ms) {
        try { if (pcmThread != null) pcmThread.join(ms); } catch (InterruptedException ignored) {}
    }

    private static java.io.File extractHelper(Context ctx) throws IOException {
        java.io.File dst = new java.io.File(ctx.getFilesDir(), "cozyting_helper.jar");
        if (dst.exists() && dst.length() > 4096) return dst;
        java.io.File tmp = new java.io.File(dst.getAbsolutePath() + ".tmp");
        InputStream in = ctx.getAssets().open("helper.jar");
        java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        out.flush(); out.close(); in.close();
        if (dst.exists()) dst.delete();
        tmp.renameTo(dst);
        return dst;
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) { try { c.close(); } catch (Throwable ignored) {} }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    private static byte[] fromHex(String s) {
        if (s == null || s.length() != 64) return null;
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}

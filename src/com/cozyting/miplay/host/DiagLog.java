package com.cozyting.miplay.host;

import android.content.Context;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

public final class DiagLog {
    private static final int MAX = 400;
    private static final long MAX_FILE = 256 * 1024;
    private static final ArrayDeque<String> BUF = new ArrayDeque<String>();
    private static File file;
    private static volatile boolean enabled = false;

    private DiagLog() {}

    public static synchronized void init(Context c) {
        if (c == null) return;
        if (file == null) file = new File(c.getApplicationContext().getFilesDir(), "diag.log");
        enabled = c.getApplicationContext().getSharedPreferences("miplay_host", Context.MODE_PRIVATE)
                .getBoolean("diag_log", false);
    }

    public static boolean isEnabled() { return enabled; }

    public static synchronized void setEnabled(Context c, boolean on) {
        enabled = on;
        if (c != null) {
            c.getApplicationContext().getSharedPreferences("miplay_host", Context.MODE_PRIVATE)
                    .edit().putBoolean("diag_log", on).apply();
        }
    }

    public static synchronized void log(String tag, String msg) {
        String line = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date())
                + " [" + tag + "] " + msg;
        BUF.addLast(line);
        while (BUF.size() > MAX) BUF.removeFirst();
        if (enabled && file != null) {
            try {
                if (file.length() > MAX_FILE) file.delete();
                FileWriter fw = new FileWriter(file, true);
                fw.write(line);
                fw.write('\n');
                fw.close();
            } catch (Throwable ignored) {}
        }
    }

    public static synchronized String snapshot() {
        StringBuilder sb = new StringBuilder();
        for (String s : BUF) sb.append(s).append('\n');
        return sb.length() == 0 ? "暂无日志" : sb.toString();
    }

    public static synchronized void clear() {
        BUF.clear();
        try { if (file != null && file.exists()) file.delete(); } catch (Throwable ignored) {}
    }
}

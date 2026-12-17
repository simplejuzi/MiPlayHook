package com.cozyting.miplay.host;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;

public class HostActivity extends Activity {
    private static final int REQ_NOTIF = 11;
    private static final int BG = 0xFF0D1117;
    private static final int CARD = 0xFF161B22;
    private static final int TXT = 0xFFF2F5F8;
    private static final int SUB = 0xFF8B949E;
    private static final int BLUE = 0xFF2F6BFF;
    private static final int GREEN = 0xFF3FB950;
    private static final int RED = 0xFFF85149;
    private static final int DIS = 0xFF262C36;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Step[] steps = new Step[5];
    private volatile boolean rootChecked = false;
    private volatile boolean rootOk = false;
    private volatile boolean autoStarted = false;
    private TextView status;

    private static final class Step {
        TextView title;
        TextView state;
        Button btn;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        CastManager.get().init(getApplicationContext());

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(26), dp(18), dp(30));

        TextView header = new TextView(this);
        header.setText("MiPlayHook");
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        header.setTextColor(TXT);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(header);

        TextView sub = new TextView(this);
        sub.setText("妙播 · 首次设置");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(SUB);
        sub.setPadding(0, dp(6), 0, dp(18));
        root.addView(sub);

        addStep(root, 0, "通知权限", "用于常驻后台服务通知", "去开启", new View.OnClickListener() {
            @Override public void onClick(View v) { askNotification(); }
        });
        addStep(root, 1, "忽略电池优化", "防止投送时被系统清理", "去设置", new View.OnClickListener() {
            @Override public void onClick(View v) { askBattery(); }
        });
        addStep(root, 2, "Root 权限", "音频采集需要 Magisk 授权", "授权 Root", new View.OnClickListener() {
            @Override public void onClick(View v) { checkRoot(true); }
        });
        addStep(root, 3, "LSPosed 模块", "在 LSPosed 启用本模块并勾选「系统界面」，然后重启手机", "打开 LSPosed", new View.OnClickListener() {
            @Override public void onClick(View v) { openLsposed(); }
        });
        addStep(root, 4, "启动后台服务", "前面全部完成后才能启动", "启动服务", new View.OnClickListener() {
            @Override public void onClick(View v) { startHub(); }
        });

        Button restart = outlineButton("重启系统界面（SystemUI）");
        restart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { restartSystemUi(); }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        rlp.topMargin = dp(4);
        rlp.bottomMargin = dp(14);
        restart.setLayoutParams(rlp);
        root.addView(restart);

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        status.setTextColor(SUB);
        status.setLineSpacing(0, 1.2f);
        root.addView(status);

        sv.addView(root);
        setContentView(sv);

        checkRoot(false);
        schedule();
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(CARD);
        g.setCornerRadius(dp(16));
        box.setBackground(g);
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        box.setLayoutParams(lp);
        return box;
    }

    private Button primaryButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setPadding(dp(10), dp(9), dp(10), dp(9));
        b.setTextColor(0xFF7D8590);
        b.setBackground(bgRounded(DIS, 12));
        b.setEnabled(false);
        return b;
    }

    private Button outlineButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTextColor(BLUE);
        b.setPadding(dp(10), dp(9), dp(10), dp(9));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x00000000);
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), BLUE);
        b.setBackground(g);
        return b;
    }

    private GradientDrawable bgRounded(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private void styleButton(Button b, boolean enabled) {
        b.setEnabled(enabled);
        b.setBackground(bgRounded(enabled ? BLUE : DIS, 12));
        b.setTextColor(enabled ? 0xFFFFFFFF : 0xFF7D8590);
    }

    private void addStep(LinearLayout root, int i, String title, String desc, String btnText,
                         View.OnClickListener l) {
        LinearLayout box = card();
        Step s = new Step();
        s.title = new TextView(this);
        s.title.setText(title);
        s.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        s.title.setTextColor(TXT);
        box.addView(s.title);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        d.setTextColor(SUB);
        d.setPadding(0, dp(4), 0, dp(2));
        box.addView(d);
        s.state = new TextView(this);
        s.state.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        s.state.setPadding(0, dp(4), 0, dp(8));
        box.addView(s.state);
        Button btn = primaryButton(btnText);
        styleButton(btn, true);
        btn.setOnClickListener(l);
        box.addView(btn);
        steps[i] = s;
        steps[i].btn = btn;
        root.addView(box);
    }

    private void schedule() {
        h.postDelayed(new Runnable() {
            @Override public void run() {
                try { update(); } catch (Throwable ignored) {}
                h.postDelayed(this, 700);
            }
        }, 300);
    }

    private boolean notifOk() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            return nm == null || nm.areNotificationsEnabled();
        } catch (Throwable t) { return true; }
    }

    private boolean batteryOk() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable t) { return false; }
    }

    private void setStep(int i, boolean ok) {
        Step s = steps[i];
        if (s == null) return;
        s.state.setText(ok ? "✓ 已完成" : "○ 未完成");
        s.state.setTextColor(ok ? GREEN : SUB);
    }

    private void update() {
        boolean n = notifOk();
        boolean b = batteryOk();
        boolean r = rootChecked && rootOk;
        boolean m = CastManager.get().isModuleAlive();
        boolean ready = n && b && r && m;
        boolean svc = CastManager.get().isServiceRunning();
        if (ready && !CastManager.get().isSetupDone()) CastManager.get().markSetupDone();
        if (!ready) autoStarted = false;
        if (svc) autoStarted = false;
        if (ready && !svc && !autoStarted) {
            autoStarted = true;
            startServiceOnly();
        }
        setStep(0, n);
        setStep(1, b);
        setStep(2, r);
        setStep(3, m);
        setStep(4, ready && svc);
        styleButton(steps[4].btn, ready && !svc);
        steps[4].btn.setText(svc && ready ? "服务运行中" : "启动服务");

        try {
            JSONObject o = new JSONObject(CastManager.get().statusJson());
            JSONArray arr = o.optJSONArray("devices");
            int count = arr == null ? 0 : arr.length();
            boolean casting = o.optBoolean("casting", false);
            String err = o.optString("error", "");
            StringBuilder sb = new StringBuilder();
            sb.append("已发现设备 ").append(count).append(" 台  ·  ")
              .append(casting ? "投送中" : "未投送").append("  ·  服务")
              .append(svc ? "运行中" : "未运行");
            if (!err.isEmpty()) sb.append("\n").append(err);
            status.setText(sb.toString());
            status.setTextColor(err.isEmpty() ? SUB : RED);
        } catch (Throwable ignored) {}
    }

    private void askNotification() {
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
        } else {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); } catch (Throwable ignored) {}
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        try { update(); } catch (Throwable ignored) {}
    }

    private void askBattery() {
        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
        i.setData(Uri.parse("package:" + getPackageName()));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {}
        }
    }

    private void checkRoot(final boolean userAction) {
        if (userAction) Toast.makeText(this, "正在请求 Root 授权…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                boolean ok = false;
                try {
                    Process p = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                    int code = p.waitFor();
                    ok = code == 0 && sb.toString().contains("uid=0");
                } catch (Throwable ignored) {}
                rootOk = ok;
                rootChecked = true;
            }
        }, "miplay-rootcheck").start();
    }

    private void openLsposed() {
        String[] pkgs = { "org.lsposed.manager", "io.github.lsposed.manager", "com.lsposed.manager" };
        for (String p : pkgs) {
            Intent i = getPackageManager().getLaunchIntentForPackage(p);
            if (i != null) {
                try { startActivity(i); return; } catch (Throwable ignored) {}
            }
        }
        Toast.makeText(this,
                "请手动打开 LSPosed 管理器：启用「MiPlayHook」并勾选「系统界面」后重启手机",
                Toast.LENGTH_LONG).show();
    }

    private void restartSystemUi() {
        Toast.makeText(this, "正在重启系统界面…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Process p = new ProcessBuilder("su", "-c", "kill $(pidof com.android.systemui)")
                            .redirectErrorStream(true).start();
                    java.io.InputStream in = p.getInputStream();
                    byte[] buf = new byte[512];
                    while (in.read(buf) > 0) { }
                    p.waitFor();
                } catch (Throwable ignored) {}
            }
        }, "miplay-restart-sysui").start();
    }

    private void startServiceOnly() {
        try {
            CastManager.get().markSetupDone();
            Intent i = new Intent(this, HostService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable ignored) {}
    }

    private void startHub() {
        boolean ready = notifOk() && batteryOk() && rootOk && CastManager.get().isModuleAlive();
        if (!ready) {
            Toast.makeText(this, "请先完成前 4 步", Toast.LENGTH_SHORT).show();
            return;
        }
        CastManager.get().markSetupDone();
        Intent i = new Intent(this, HostService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        Toast.makeText(this, "后台服务已启动，可退出 App", Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

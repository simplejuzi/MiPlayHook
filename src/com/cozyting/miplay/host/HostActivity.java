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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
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
        TextView state;
        Button btn;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        CastManager.get().init(getApplicationContext());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(22), dp(16), dp(16));
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView header = new TextView(this);
        header.setText("MiPlayHook");
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23);
        header.setTextColor(TXT);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(header);

        TextView sub = new TextView(this);
        sub.setText("妙播 · 首次设置");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        sub.setTextColor(SUB);
        sub.setPadding(0, dp(4), 0, dp(14));
        root.addView(sub);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cg = new GradientDrawable();
        cg.setColor(CARD);
        cg.setCornerRadius(dp(16));
        card.setBackground(cg);
        card.setPadding(dp(14), dp(6), dp(14), dp(6));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        card.setLayoutParams(clp);

        addRow(card, 0, "通知权限", "未开启（可选）", "开启", new View.OnClickListener() {
            @Override public void onClick(View v) { askNotification(); }
        });
        addRow(card, 1, "电池优化", "未设置", "设置", new View.OnClickListener() {
            @Override public void onClick(View v) { askBattery(); }
        });
        addRow(card, 2, "Root 权限", "未授权", "授权", new View.OnClickListener() {
            @Override public void onClick(View v) { checkRoot(true); }
        });
        addRow(card, 3, "LSPosed 模块", "未生效", "打开", new View.OnClickListener() {
            @Override public void onClick(View v) { openLsposed(); }
        });
        addRow(card, 4, "后台服务", "未启动", "启动", new View.OnClickListener() {
            @Override public void onClick(View v) { startHub(); }
        });
        root.addView(card);

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        status = new TextView(this);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        status.setTextColor(SUB);
        status.setLineSpacing(0, 1.2f);
        status.setPadding(0, dp(10), 0, dp(10));
        root.addView(status);

        Button restart = outlineButton("重启系统界面（SystemUI）");
        restart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { restartSystemUi(); }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        restart.setLayoutParams(rlp);
        root.addView(restart);

        setContentView(root);
        checkRoot(false);
        schedule();
    }

    private void addRow(LinearLayout card, int i, String title, String defaultState, String btnText,
                        View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(9), 0, dp(9));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTextColor(TXT);
        left.addView(tv);
        TextView st = new TextView(this);
        st.setText(defaultState);
        st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        st.setTextColor(SUB);
        left.addView(st);
        row.addView(left);

        Button b = smallOutlineButton(btnText);
        b.setOnClickListener(l);
        row.addView(b);

        Step s = new Step();
        s.state = st;
        s.btn = b;
        steps[i] = s;
        card.addView(row);
    }

    private Button smallOutlineButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTextColor(BLUE);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinHeight(0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x00000000);
        g.setCornerRadius(dp(10));
        g.setStroke(dp(1), BLUE);
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(70), dp(34));
        b.setLayoutParams(lp);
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
        b.setBackground(bgRounded(enabled ? BLUE : DIS, 10));
        b.setTextColor(enabled ? 0xFFFFFFFF : 0xFF7D8590);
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

    private void stateColor(Step s, boolean ok) {
        s.state.setTextColor(ok ? GREEN : SUB);
    }

    private void update() {
        boolean n = notifOk();
        boolean b = batteryOk();
        boolean r = rootChecked && rootOk;
        boolean m = CastManager.get().isModuleAlive();
        boolean ready = b && r && m;
        boolean svc = CastManager.get().isServiceRunning();
        if (ready && !CastManager.get().isSetupDone()) CastManager.get().markSetupDone();
        if (!ready) autoStarted = false;
        if (svc) autoStarted = false;
        if (ready && !svc && !autoStarted) {
            autoStarted = true;
            startServiceOnly();
        }

        steps[0].state.setText(n ? "已开启" : "未开启（可选）");
        stateColor(steps[0], n);
        steps[1].state.setText(b ? "已忽略" : "未设置");
        stateColor(steps[1], b);
        steps[2].state.setText(r ? "已授权" : "未授权");
        stateColor(steps[2], r);
        steps[3].state.setText(m ? "已生效" : "未生效");
        stateColor(steps[3], m);
        steps[4].state.setText(svc && ready ? "运行中" : "未启动");
        stateColor(steps[4], svc && ready);
        styleButton(steps[4].btn, ready && !svc);
        steps[4].btn.setText(svc && ready ? "运行中" : "启动");

        try {
            JSONObject o = new JSONObject(CastManager.get().statusJson());
            JSONArray arr = o.optJSONArray("devices");
            int count = arr == null ? 0 : arr.length();
            boolean casting = o.optBoolean("casting", false);
            String err = o.optString("error", "");
            String line = "设备 " + count + " 台  ·  " + (casting ? "投送中" : "未投送")
                    + "  ·  服务" + (svc ? "运行中" : "未运行");
            if (!err.isEmpty()) line += "\n" + err;
            status.setText(line);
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
        boolean ready = batteryOk() && rootOk && CastManager.get().isModuleAlive();
        if (!ready) {
            Toast.makeText(this, "请先完成必要步骤：电池优化、Root、LSPosed 模块", Toast.LENGTH_SHORT).show();
            return;
        }
        startServiceOnly();
        Toast.makeText(this, "后台服务已启动，可退出 App", Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

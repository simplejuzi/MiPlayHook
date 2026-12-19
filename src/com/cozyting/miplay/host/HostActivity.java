package com.cozyting.miplay.host;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.IntentFilter;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.util.Linkify;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class HostActivity extends Activity {
    private static final int REQ_NOTIF = 11;
    private static final String UPSTREAM = "https://github.com/JasirVoriya/cozyting";
    private static final String GITHUB_REPO = "simplejuzi/MiPlayHook";
    private static final String REPO_URL = "https://github.com/" + GITHUB_REPO;
    private static final String UPDATE_API = "https://api.github.com/repos/" + GITHUB_REPO + "/releases/latest";
    private static final String ACTION_INSTALL_RESULT = "com.cozyting.miplay.hook.INSTALL_RESULT";

    private boolean dark;
    private int C_BG, C_CARD, C_TXT, C_SUB, C_BLUE, C_GREEN, C_RED, C_DIS, C_LINE;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Step[] steps = new Step[8];
    private volatile boolean rootChecked = false;
    private volatile boolean rootOk = false;
    private volatile boolean autoStarted = false;

    private FrameLayout pageContainer;
    private View[] pages = new View[5];
    private TextView[] navTabs = new TextView[4];
    private int currentPage = 0;

    private TextView stService, stModule, stDevices, stCapture, stCast, stError;
    private TextView diagResult;
    private TextView logText;
    private Switch logSwitch;
    private Switch capSwitch;
    private Switch autoUpdateSwitch;
    private boolean switchBusy = false;
    private boolean capBusy = false;
    private boolean autoBusy = false;
    private TextView updateStatus;
    private Button updateCheckBtn;
    private Button updateDownloadBtn;
    private volatile String updateUrl = "";
    private volatile String updateVersion = "";
    private volatile boolean downloadingUpdate = false;

    private static final class Step {
        TextView state;
        Button btn;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            C_BG = 0xFF0D1117; C_CARD = 0xFF161B22; C_TXT = 0xFFF2F5F8; C_SUB = 0xFF8B949E;
            C_BLUE = 0xFF2F6BFF; C_GREEN = 0xFF3FB950; C_RED = 0xFFF85149;
            C_DIS = 0xFF262C36; C_LINE = 0xFF30363D;
        } else {
            C_BG = 0xFFF5F7FA; C_CARD = 0xFFFFFFFF; C_TXT = 0xFF111827; C_SUB = 0xFF6B7280;
            C_BLUE = 0xFF2F6BFF; C_GREEN = 0xFF15803D; C_RED = 0xFFDC2626;
            C_DIS = 0xFFE5E7EB; C_LINE = 0xFFE5E7EB;
        }
        getWindow().setStatusBarColor(C_BG);
        getWindow().setNavigationBarColor(C_BG);
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        if (!dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);

        CastManager.get().init(getApplicationContext());
        DiagLog.init(getApplicationContext());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BG);

        pageContainer = new FrameLayout(this);
        root.addView(pageContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        pages[0] = buildHome();
        pages[1] = buildSettings();
        pages[2] = buildIntro();
        pages[3] = buildAbout();
        pages[4] = buildLogs();
        for (int i = 0; i < pages.length; i++) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            pageContainer.addView(pages[i], lp);
        }

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setBackgroundColor(C_CARD);
        nav.setPadding(0, dp(4), 0, dp(4));
        root.addView(nav, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54)));
        String[] labels = { "首页", "设置", "介绍", "关于" };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView t = new TextView(this);
            t.setText(labels[i]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            t.setGravity(Gravity.CENTER);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(idx); }
            });
            t.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
            nav.addView(t);
            navTabs[i] = t;
        }
        setContentView(root);

        showPage(0);
        checkRoot(false);
        schedule();
        if (autoUpdateEnabled()) {
            h.postDelayed(new Runnable() {
                @Override public void run() { checkUpdate(false); }
            }, 1200);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        try { CastManager.get().setUiVisible(true); } catch (Throwable ignored) {}
    }

    @Override protected void onPause() {
        try { CastManager.get().setUiVisible(false); } catch (Throwable ignored) {}
        super.onPause();
    }

    // ---------------- pages ----------------

    private ScrollView scrollWrap(LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        sv.setFillViewport(true);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(dp(16), dp(16), dp(16), dp(20));
        holder.setBackgroundColor(C_BG);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        holder.addView(content);
        sv.addView(holder);
        return sv;
    }

    private View buildHome() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("MiPlayHook");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTextColor(C_TXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ver = new TextView(this);
        ver.setText("v" + versionName());
        ver.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        ver.setTextColor(C_SUB);
        titleRow.addView(ver);
        col.addView(titleRow);

        // status card
        LinearLayout statusCard = card();
        TextView stTitle = new TextView(this);
        stTitle.setText("运行状态");
        stTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        stTitle.setTextColor(C_SUB);
        statusCard.addView(stTitle);
        stService = statusLine(statusCard, "后台服务");
        stModule = statusLine(statusCard, "模块注入");
        stDevices = statusLine(statusCard, "发现设备");
        stCapture = statusLine(statusCard, "采集范围");
        stCast = statusLine(statusCard, "当前输出");
        stError = new TextView(this);
        stError.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        stError.setTextColor(C_RED);
        stError.setPadding(0, dp(4), 0, 0);
        stError.setVisibility(View.GONE);
        statusCard.addView(stError);
        col.addView(statusCard);

        // guide card
        LinearLayout guideCard = card();
        TextView gTitle = new TextView(this);
        gTitle.setText("首次设置");
        gTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        gTitle.setTextColor(C_SUB);
        guideCard.addView(gTitle);
        addRow(guideCard, 0, "通知权限", "未开启（建议开启）", "开启", new View.OnClickListener() {
            @Override public void onClick(View v) { askNotification(); }
        });
        addRow(guideCard, 1, "电池优化", "未设置", "设置", new View.OnClickListener() {
            @Override public void onClick(View v) { askBattery(); }
        });
        addRow(guideCard, 2, "Root 权限", "未授权", "授权", new View.OnClickListener() {
            @Override public void onClick(View v) { checkRoot(true); }
        });
        addRow(guideCard, 3, "LSPosed 模块", "未生效", "打开", new View.OnClickListener() {
            @Override public void onClick(View v) { openLsposed(); }
        });
        addRow(guideCard, 4, "后台服务", "未启动", "启动", new View.OnClickListener() {
            @Override public void onClick(View v) { startHub(); }
        });
        addRow(guideCard, 5, "精确闹钟", "未授权", "授权", new View.OnClickListener() {
            @Override public void onClick(View v) { requestExactAlarm(); }
        });
        addRow(guideCard, 6, "后台运行 / 自启动", "需手动确认", "设置", new View.OnClickListener() {
            @Override public void onClick(View v) { openAppSettings(); }
        });
        addRow(guideCard, 7, "最近任务锁定", "建议锁定", "说明", new View.OnClickListener() {
            @Override public void onClick(View v) { showLockHelp(); }
        });
        col.addView(guideCard);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button logBtn = outlineButton("日志与检测");
        logBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(4); refreshLogs(); }
        });
        Button restart = outlineButton("重启系统界面");
        restart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { restartSystemUi(); }
        });
        Button stopCast = outlineButton("停止投送");
        stopCast.setTextColor(C_RED);
        stopCast.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CastManager.get().stopCast();
                DiagLog.log("cast", "stop from app");
                Toast.makeText(HostActivity.this, "已停止投送", Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp1.rightMargin = dp(6);
        actions.addView(logBtn, lp1);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp2.rightMargin = dp(6);
        actions.addView(restart, lp2);
        actions.addView(stopCast, new LinearLayout.LayoutParams(0, dp(44), 1f));
        col.addView(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return scrollWrap(col);
    }

    private View buildIntro() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(pageTitle("介绍"));
        col.addView(textCard("这是什么",
                "MiPlayHook 把小米妙播（MiPlay）音箱 / 电视接入 ColorOS 的系统「媒体输出」面板。"
                        + "在任意音乐 App 播放时，控制中心的输出设备面板里就能看到并切换妙播设备，"
                        + "体验接近小米手机原生的小米妙播。"));
        col.addView(textCard("工作原理",
                "1. LSPosed 模块注入 ColorOS SystemUI 的媒体输出页面\n"
                        + "2. 宿主 App 使用 CozyTing 的 MiPlay 协议核心发现设备并发起连接\n"
                        + "3. root 权限启动采集 helper，用 AudioPolicy 捕获音频\n"
                        + "4. AAC-LC 48kHz/256kbps 编码后通过局域网推送给音箱 / 电视"));
        col.addView(textCard("使用步骤",
                "1. 安装后打开本 App，完成引导并启动后台服务\n"
                        + "2. 在 LSPosed 中启用模块并勾选「系统界面」\n"
                        + "3. 重启手机或点「重启系统界面」\n"
                        + "4. 播放音乐 → 下拉控制中心 → 点输出设备 → 选择妙播设备\n"
                        + "5. 再点原生「扬声器」或耳机即可切回本机"));
        col.addView(textCard("设置说明",
                "• 全局媒体采集：开启时手机所有 App 的媒体声音都投送给妙播设备；关闭时只投送发起投送的那个 App\n"
                        + "• 检测日志：开启后把详细诊断日志写入应用私有文件，可在日志与检测中复制或清空\n"
                        + "• 自动检查更新：启动时从 GitHub Releases 检查新版本，可在关于页下载安装\n"
                        + "• 系统音量与妙播音量互相独立，妙播音量在输出面板选中的设备行内点击/拖动调节\n"
                        + "• 后台保活：设置页有 ColorOS 后台权限指引；划掉最近任务后服务会尝试重启并自动恢复投送（系统强行停止除外）"));
        col.addView(textCard("适用环境",
                "• ColorOS 17（OPPO / 一加 / realme）\n"
                        + "• arm64 设备，Android 10+\n"
                        + "• 已 root（Magisk / KernelSU）+ LSPosed（libxposed API 101/102）\n"
                        + "• 手机与接收设备在同一 Wi-Fi\n"
                        + "• 接收端需支持 MiPlay（小米 / Redmi 音箱、声明支持 MiPlay 的电视）"));
        col.addView(textCard("已知限制",
                "• 其它 ROM（HyperOS、OriginOS、One UI、AOSP 等）暂不支持\n"
                        + "• 采集依赖 root\n"
                        + "• 不支持 DLNA / AirPlay / Google Cast\n"
                        + "• ColorOS 升级后类名变化可能导致 hook 失效\n"
                        + "• 多设备同步与真实音箱完整流程仍在验证中"));
        col.addView(textCard("二改与致谢",
                "本项目由酷安作者「再多吃一口饭」基于 CozyTing（窝爱听）二改：\n"
                        + "原作者：JasirVoriya\n仓库：" + UPSTREAM + "\n"
                        + "酷安主页：https://www.coolapk.com/u/2456761\n"
                        + "沿用了 CozyTing 的 MiPlay 协议核心（libcozyting_core.so）与采集 helper，"
                        + "协议流程参考其实现。在此基础上增加了 ColorOS 媒体输出面板注入、宿主 App、"
                        + "权限引导、日志与检测、播放控制、音量映射、自动启动等功能。\n"
                        + "双方均以 AGPL-3.0-only 许可发布，二改同样遵守 AGPL-3.0。"));
        return scrollWrap(col);
    }

    private View buildAbout() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(pageTitle("关于"));

        LinearLayout c1 = card();
        TextView name = new TextView(this);
        name.setText("MiPlayHook");
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        name.setTextColor(C_TXT);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        c1.addView(name);
        c1.addView(smallText("版本 v" + versionName() + "  ·  AGPL-3.0-only"));
        col.addView(c1);

        LinearLayout c2 = card();
        TextView h = new TextView(this);
        h.setText("作者与仓库");
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        h.setTextColor(C_SUB);
        c2.addView(h);
        c2.addView(aboutLine("二改作者（酷安）", "再多吃一口饭"));
        c2.addView(aboutLine("原项目", "CozyTing（窝爱听）"));
        c2.addView(aboutLine("原作者", "JasirVoriya"));
        TextView cool = new TextView(this);
        cool.setText("酷安主页：\nhttps://www.coolapk.com/u/2456761");
        cool.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cool.setTextColor(C_BLUE);
        cool.setPadding(0, dp(6), 0, dp(4));
        cool.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl("https://www.coolapk.com/u/2456761"); }
        });
        c2.addView(cool);
        TextView link = new TextView(this);
        link.setText("上游仓库：\n" + UPSTREAM);
        link.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        link.setTextColor(C_BLUE);
        link.setAutoLinkMask(Linkify.WEB_URLS);
        link.setLinkTextColor(C_BLUE);
        link.setPadding(0, dp(6), 0, dp(4));
        link.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(UPSTREAM); }
        });
        c2.addView(link);
        TextView repo = new TextView(this);
        repo.setText("本模块仓库：\n" + REPO_URL);
        repo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        repo.setTextColor(C_BLUE);
        repo.setPadding(0, dp(6), 0, dp(4));
        repo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(REPO_URL); }
        });
        c2.addView(repo);
        c2.addView(smallText("二改说明：本项目由酷安作者「再多吃一口饭」基于 JasirVoriya 的 "
                + "CozyTing（https://github.com/JasirVoriya/cozyting）二改开发。"
                + "沿用其 MiPlay 协议核心与采集 helper，新增 ColorOS 面板注入、宿主 App、"
                + "引导、日志、播放控制、音量映射等。遵循 AGPL-3.0-only，分发需遵守 AGPL 开源义务。"));
        col.addView(c2);

        Button open = outlineButton("打开 GitHub 仓库");
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openUrl(REPO_URL); }
        });
        col.addView(open, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));

        LinearLayout c3 = card();
        TextView uh = new TextView(this);
        uh.setText("软件更新");
        uh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        uh.setTextColor(C_SUB);
        c3.addView(uh);
        updateStatus = new TextView(this);
        updateStatus.setText("启动后会自动检查更新");
        updateStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        updateStatus.setTextColor(C_TXT);
        updateStatus.setPadding(0, dp(4), 0, dp(6));
        c3.addView(updateStatus);
        LinearLayout urow = new LinearLayout(this);
        urow.setOrientation(LinearLayout.HORIZONTAL);
        updateCheckBtn = outlineButton("检查更新");
        updateCheckBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdate(true); }
        });
        updateDownloadBtn = outlineButton("下载更新");
        updateDownloadBtn.setVisibility(View.GONE);
        updateDownloadBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startUpdateDownload(); }
        });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        ulp.rightMargin = dp(6);
        urow.addView(updateCheckBtn, ulp);
        urow.addView(updateDownloadBtn, new LinearLayout.LayoutParams(0, dp(42), 1f));
        c3.addView(urow);
        col.addView(c3);
        return scrollWrap(col);
    }

    private boolean autoUpdateEnabled() {
        return getSharedPreferences("miplay_host", MODE_PRIVATE).getBoolean("auto_update", true);
    }

    private void setAutoUpdateEnabled(boolean on) {
        getSharedPreferences("miplay_host", MODE_PRIVATE).edit().putBoolean("auto_update", on).apply();
    }

    private Switch switchRow(LinearLayout card, String title, String desc, boolean checked,
                             android.widget.CompoundButton.OnCheckedChangeListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTextColor(C_TXT);
        left.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        d.setTextColor(C_SUB);
        left.addView(d);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setChecked(checked);
        sw.setThumbTintList(ColorStateList.valueOf(C_BLUE));
        sw.setTrackTintList(ColorStateList.valueOf(C_LINE));
        sw.setOnCheckedChangeListener(l);
        row.addView(sw);
        card.addView(row);
        return sw;
    }

    private View buildSettings() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(pageTitle("设置"));

        LinearLayout swCard = card();
        TextView sh = new TextView(this);
        sh.setText("功能开关");
        sh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sh.setTextColor(C_SUB);
        swCard.addView(sh);

        capSwitch = switchRow(swCard, "全局媒体采集",
                "开：所有 App（含抖音）都投送；关：只投送发起投送的 App",
                CastManager.get().isGlobalCapture(),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        if (capBusy) return;
                        CastManager.get().setGlobalCapture(on);
                        DiagLog.log("capture", "global=" + on);
                    }
                });

        logSwitch = switchRow(swCard, "检测日志",
                "开启后把详细诊断日志写入应用私有文件",
                DiagLog.isEnabled(),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        if (switchBusy) return;
                        DiagLog.setEnabled(getApplicationContext(), on);
                        DiagLog.log("diag", "log enabled=" + on);
                    }
                });

        autoUpdateSwitch = switchRow(swCard, "自动检查更新",
                "启动时从 GitHub Releases 检查新版本",
                autoUpdateEnabled(),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        if (autoBusy) return;
                        setAutoUpdateEnabled(on);
                        if (on) checkUpdate(false);
                    }
                });
        col.addView(swCard);

        LinearLayout tools = card();
        TextView th = new TextView(this);
        th.setText("工具");
        th.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        th.setTextColor(C_SUB);
        tools.addView(th);
        Button logBtn = outlineButton("日志与检测");
        logBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(4); refreshLogs(); }
        });
        tools.addView(logBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        col.addView(tools);

        LinearLayout keep = card();
        TextView kh = new TextView(this);
        kh.setText("后台保活（ColorOS）");
        kh.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        kh.setTextColor(C_SUB);
        keep.addView(kh);
        TextView kt = new TextView(this);
        kt.setText("划掉最近任务后，服务会尝试重启并自动恢复投送（系统强行停止除外）。建议同时完成：\n"
                + "1. 最近任务里长按/下拉 MiPlayHook 卡片 → 锁定\n"
                + "2. 应用设置 → 耗电管理：允许后台运行、允许自启动\n"
                + "3. 通知权限保持开启，常驻通知不要关闭\n"
                + "4. 允许「闹钟和提醒」（精确闹钟），服务重启会更及时");
        kt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        kt.setTextColor(C_TXT);
        kt.setLineSpacing(0, 1.25f);
        kt.setPadding(0, dp(4), 0, dp(6));
        keep.addView(kt);
        Button appSet = outlineButton("打开应用设置");
        appSet.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAppSettings(); }
        });
        keep.addView(appSet, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        col.addView(keep);
        return scrollWrap(col);
    }

    private View buildLogs() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("← 返回");
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        back.setTextColor(C_BLUE);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(0); }
        });
        head.addView(back);
        TextView t = new TextView(this);
        t.setText("日志与检测");
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setTextColor(C_TXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.leftMargin = dp(12);
        head.addView(t, hlp);
        col.addView(head);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        Button run = outlineButton("运行检测");
        run.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        run.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runDiagnostics(); }
        });
        Button copy = outlineButton("复制日志");
        copy.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { copyLogs(); }
        });
        Button clear = outlineButton("清空");
        clear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { DiagLog.clear(); refreshLogs(); }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        blp.rightMargin = dp(6);
        btns.addView(run, blp);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(0, dp(40), 1f);
        blp2.rightMargin = dp(6);
        btns.addView(copy, blp2);
        btns.addView(clear, new LinearLayout.LayoutParams(0, dp(40), 1f));
        col.addView(btns, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout resCard = card();
        TextView resTitle = new TextView(this);
        resTitle.setText("检测结果");
        resTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        resTitle.setTextColor(C_SUB);
        resCard.addView(resTitle);
        diagResult = new TextView(this);
        diagResult.setText("尚未运行检测");
        diagResult.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        diagResult.setTextColor(C_TXT);
        diagResult.setTypeface(Typeface.MONOSPACE);
        diagResult.setLineSpacing(0, 1.2f);
        diagResult.setPadding(0, dp(6), 0, 0);
        resCard.addView(diagResult);
        col.addView(resCard);

        LinearLayout logCard = card();
        TextView logTitle = new TextView(this);
        logTitle.setText("运行日志");
        logTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        logTitle.setTextColor(C_SUB);
        logCard.addView(logTitle);
        logText = new TextView(this);
        logText.setText(DiagLog.snapshot());
        logText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        logText.setTextColor(C_TXT);
        logText.setTypeface(Typeface.MONOSPACE);
        logText.setLineSpacing(0, 1.15f);
        logText.setPadding(0, dp(6), 0, 0);
        logCard.addView(logText);
        col.addView(logCard);

        return scrollWrap(col);
    }

    // ---------------- helpers ----------------

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(C_CARD);
        g.setCornerRadius(dp(16));
        box.setBackground(g);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        box.setLayoutParams(lp);
        return box;
    }

    private LinearLayout textCard(String title, String body) {
        LinearLayout c = card();
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(C_SUB);
        c.addView(t);
        TextView b = new TextView(this);
        b.setText(body);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTextColor(C_TXT);
        b.setLineSpacing(0, 1.25f);
        b.setPadding(0, dp(4), 0, 0);
        c.addView(b);
        return c;
    }

    private TextView pageTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        t.setTextColor(C_TXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(10));
        return t;
    }

    private TextView statusLine(LinearLayout card, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(4), 0, dp(4));
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        l.setTextColor(C_SUB);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = new TextView(this);
        v.setText("—");
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        v.setTextColor(C_TXT);
        row.addView(v);
        card.addView(row);
        return v;
    }

    private TextView aboutLine(String label, String value) {
        TextView t = new TextView(this);
        t.setText(label + "：" + value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(C_TXT);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private TextView smallText(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTextColor(C_SUB);
        t.setPadding(0, dp(4), 0, dp(4));
        return t;
    }

    private void addRow(LinearLayout card, int i, String title, String defaultState, String btnText,
                        View.OnClickListener l) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTextColor(C_TXT);
        left.addView(tv);
        TextView st = new TextView(this);
        st.setText(defaultState);
        st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        st.setTextColor(C_SUB);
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

    private Button primaryButton(String text) {
        Button b = outlineButton(text);
        styleButton(b, true);
        return b;
    }

    private Button smallOutlineButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        b.setTextColor(C_BLUE);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinHeight(0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x00000000);
        g.setCornerRadius(dp(10));
        g.setStroke(dp(1), C_BLUE);
        b.setBackground(g);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(66), dp(32)));
        return b;
    }

    private Button outlineButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTextColor(C_BLUE);
        b.setPadding(dp(8), dp(6), dp(8), dp(6));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x00000000);
        g.setCornerRadius(dp(12));
        g.setStroke(dp(1), C_BLUE);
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
        b.setBackground(bgRounded(enabled ? C_BLUE : C_DIS, 10));
        b.setTextColor(enabled ? 0xFFFFFFFF : (dark ? 0xFF7D8590 : 0xFF9CA3AF));
    }

    private void showPage(int idx) {
        currentPage = idx;
        for (int i = 0; i < pages.length; i++) {
            pages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < navTabs.length; i++) {
            navTabs[i].setTextColor(i == idx ? C_BLUE : C_SUB);
        }
        if (idx == 4) refreshLogs();
        else if (idx == 1) refreshSettings();
    }

    private void refreshLogs() {
        try {
            logText.setText(DiagLog.snapshot());
            refreshSettings();
        } catch (Throwable ignored) {}
    }

    private void refreshSettings() {
        try {
            switchBusy = true;
            if (logSwitch != null) logSwitch.setChecked(DiagLog.isEnabled());
            switchBusy = false;
            capBusy = true;
            if (capSwitch != null) capSwitch.setChecked(CastManager.get().isGlobalCapture());
            capBusy = false;
            autoBusy = true;
            if (autoUpdateSwitch != null) autoUpdateSwitch.setChecked(autoUpdateEnabled());
            autoBusy = false;
        } catch (Throwable ignored) {}
    }

    // ---------------- update ----------------

    private void checkUpdate(final boolean manual) {
        if (updateStatus == null) return;
        if (manual) updateStatus.setText("正在检查更新…");
        new Thread(new Runnable() {
            @Override public void run() {
                int code = -1;
                String body = null;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(UPDATE_API).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("User-Agent", "MiPlayHook");
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    code = c.getResponseCode();
                    InputStream in = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
                    if (in != null) {
                        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = r.readLine()) != null) sb.append(line);
                        r.close();
                        body = sb.toString();
                    }
                } catch (Throwable t) { body = null; }
                if (code != 200 || body == null) {
                    final boolean fm = manual;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (fm) updateStatus.setText("检查更新失败，请稍后重试");
                            else updateStatus.setText("自动检查更新失败，可点检查更新重试");
                        }
                    });
                    return;
                }
                try {
                    JSONObject o = new JSONObject(body);
                    String tag = o.optString("tag_name", "");
                    final String remote = tag.replaceFirst("^[vV]", "");
                    final String current = versionName();
                    String url = "";
                    JSONArray assets = o.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String n = a.optString("name", "");
                            if (n.endsWith(".apk")) {
                                url = a.optString("browser_download_url", "");
                                break;
                            }
                        }
                    }
                    final String u = url;
                    final boolean newer = compareVersion(remote, current) > 0;
                    updateUrl = u;
                    updateVersion = remote;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (newer && !u.isEmpty()) {
                                updateStatus.setText("发现新版本 v" + remote + "（当前 v" + current + "）");
                                updateDownloadBtn.setVisibility(View.VISIBLE);
                                updateDownloadBtn.setEnabled(true);
                                Toast.makeText(HostActivity.this, "发现新版本 v" + remote, Toast.LENGTH_SHORT).show();
                            } else {
                                updateStatus.setText("当前已是最新版本（v" + current + "）");
                                updateDownloadBtn.setVisibility(View.GONE);
                            }
                        }
                    });
                } catch (Throwable t) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            updateStatus.setText("检查更新失败，请稍后重试");
                        }
                    });
                }
            }
        }, "miplay-update-check").start();
    }

    private static int compareVersion(String a, String b) {
        int[] x = parseVer(a);
        int[] y = parseVer(b);
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? x[i] : 0;
            int yi = i < y.length ? y[i] : 0;
            if (xi != yi) return xi > yi ? 1 : -1;
        }
        return 0;
    }

    private static int[] parseVer(String s) {
        if (s == null) return new int[] { 0 };
        s = s.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int cut = s.length();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(Character.isDigit(c) || c == '.')) { cut = i; break; }
        }
        s = s.substring(0, cut);
        String[] parts = s.split("\\.");
        int[] out = new int[Math.max(1, parts.length)];
        for (int i = 0; i < parts.length; i++) {
            try { out[i] = Integer.parseInt(parts[i]); } catch (Throwable ignored) { out[i] = 0; }
        }
        return out;
    }

    private void startUpdateDownload() {
        if (downloadingUpdate || updateUrl.isEmpty()) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "请允许本应用安装未知应用后再试", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
            } catch (Throwable ignored) {}
            return;
        }
        downloadingUpdate = true;
        updateDownloadBtn.setEnabled(false);
        updateStatus.setText("开始下载…");
        final String url = updateUrl;
        new Thread(new Runnable() {
            @Override public void run() {
                File out = new File(getCacheDir(), "miplay_update.apk");
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(20000);
                    c.setRequestProperty("User-Agent", "MiPlayHook");
                    int code = c.getResponseCode();
                    if (code != 200) throw new java.io.IOException("HTTP " + code);
                    long total = c.getContentLengthLong();
                    InputStream in = c.getInputStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[32768];
                    long got = 0;
                    int n;
                    long last = 0;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        got += n;
                        long now = System.currentTimeMillis();
                        if (now - last > 250) {
                            last = now;
                            final int pct = total > 0 ? (int) (got * 100 / total) : -1;
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    updateStatus.setText(pct >= 0 ? "下载中 " + pct + "%" : "下载中…");
                                }
                            });
                        }
                    }
                    fos.close();
                    in.close();
                    if (got <= 0) throw new java.io.IOException("下载内容为空");
                    runOnUiThread(new Runnable() {
                        @Override public void run() { updateStatus.setText("下载完成，准备安装…"); }
                    });
                    installApk(out);
                } catch (Throwable t) {
                    downloadingUpdate = false;
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            updateDownloadBtn.setEnabled(true);
                            updateStatus.setText("下载失败：" + t.getMessage());
                        }
                    });
                }
            }
        }, "miplay-update-download").start();
    }

    private void installApk(File file) {
        try {
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setSize(file.length());
            int id = pi.createSession(params);
            PackageInstaller.Session session = pi.openSession(id);
            try {
                FileInputStream in = new FileInputStream(file);
                OutputStream out = session.openWrite("base.apk", 0, file.length());
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
                out.close();
                in.close();
            } catch (Throwable t) {
                session.abandon();
                throw t;
            }
            Intent intent = new Intent(this, InstallResultReceiver.class);
            PendingIntent pending = PendingIntent.getBroadcast(this, id, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | 0x02000000);
            session.commit(pending.getIntentSender());
            session.close();
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    downloadingUpdate = false;
                    updateDownloadBtn.setEnabled(true);
                    updateStatus.setText("等待系统确认安装");
                }
            });
        } catch (Throwable t) {
            downloadingUpdate = false;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    updateDownloadBtn.setEnabled(true);
                    updateStatus.setText("安装失败：" + t.getMessage());
                }
            });
        }
    }

    // ---------------- actions ----------------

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

        steps[0].state.setText(n ? "已开启" : "未开启（建议开启）");
        steps[0].state.setTextColor(n ? C_GREEN : C_SUB);
        steps[1].state.setText(b ? "已忽略" : "未设置");
        steps[1].state.setTextColor(b ? C_GREEN : C_SUB);
        steps[2].state.setText(r ? "已授权" : "未授权");
        steps[2].state.setTextColor(r ? C_GREEN : C_SUB);
        steps[3].state.setText(m ? "已生效" : "未生效");
        steps[3].state.setTextColor(m ? C_GREEN : C_SUB);
        steps[4].state.setText(svc && ready ? "运行中" : "未启动");
        steps[4].state.setTextColor(svc && ready ? C_GREEN : C_SUB);
        styleButton(steps[4].btn, ready && !svc);
        steps[4].btn.setText(svc && ready ? "运行中" : "启动");

        boolean exact = exactAlarmOk();
        steps[5].state.setText(exact ? "已允许" : "未授权");
        steps[5].state.setTextColor(exact ? C_GREEN : C_SUB);
        steps[5].btn.setEnabled(!exact);
        steps[5].btn.setText(exact ? "已允许" : "授权");
        steps[6].state.setText("需手动确认");
        steps[6].state.setTextColor(C_SUB);
        steps[7].state.setText("建议锁定");
        steps[7].state.setTextColor(C_SUB);

        try {
            JSONObject o = new JSONObject(CastManager.get().statusJson());
            JSONArray arr = o.optJSONArray("devices");
            int count = arr == null ? 0 : arr.length();
            boolean casting = o.optBoolean("casting", false);
            String err = o.optString("error", "");
            String captureMode = o.optString("captureMode", "");

            stService.setText(svc ? "运行中" : "未运行");
            stService.setTextColor(svc ? C_GREEN : C_SUB);
            stModule.setText(m ? "已生效" : "未生效");
            stModule.setTextColor(m ? C_GREEN : C_SUB);
            stDevices.setText(count + " 台");
            stDevices.setTextColor(C_TXT);
            stCapture.setText("single_app".equals(captureMode) ? "按 App 隔离" : "全局媒体");
            stCapture.setTextColor(C_TXT);

            String activeName = "";
            JSONArray act = o.optJSONArray("activeIps");
            if (act != null && act.length() > 0) {
                String ip = act.optString(0, "");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject d = arr.optJSONObject(i);
                        if (d != null && ip.equals(d.optString("id", ""))) {
                            activeName = d.optString("name", ip);
                            break;
                        }
                    }
                }
                if (activeName.isEmpty()) activeName = ip;
            }
            stCast.setText(casting ? activeName : CastManager.get().systemOutputName());
            stCast.setTextColor(casting ? C_BLUE : C_TXT);

            if (err.isEmpty()) {
                stError.setVisibility(View.GONE);
            } else {
                stError.setText("最近错误：" + err);
                stError.setVisibility(View.VISIBLE);
            }
        } catch (Throwable ignored) {}

        if (currentPage == 4 && logText != null) {
            String snap = DiagLog.snapshot();
            if (!snap.equals(logText.getText().toString())) logText.setText(snap);
        }
    }

    private boolean exactAlarmOk() {
        if (Build.VERSION.SDK_INT < 31) return true;
        try {
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am == null) return true;
            Object r = AlarmManager.class.getMethod("canScheduleExactAlarms").invoke(am);
            return Boolean.TRUE.equals(r);
        } catch (Throwable t) { return true; }
    }

    private void requestExactAlarm() {
        if (Build.VERSION.SDK_INT < 31) {
            Toast.makeText(this, "当前系统无需单独授权精确闹钟", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM",
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开精确闹钟设置，请在应用设置中手动允许", Toast.LENGTH_LONG).show();
            openAppSettings();
        }
    }

    private void showLockHelp() {
        Toast.makeText(this, "打开最近任务 → 找到 MiPlayHook 卡片 → 长按或下拉 → 锁定。锁定后划掉不会杀掉服务。",
                Toast.LENGTH_LONG).show();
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

    private void runDiagnostics() {
        diagResult.setText("检测中…");
        DiagLog.log("diag", "run diagnostics");
        new Thread(new Runnable() {
            @Override public void run() {
                boolean root = false;
                try {
                    Process p = new ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                    int code = p.waitFor();
                    root = code == 0 && sb.toString().contains("uid=0");
                } catch (Throwable ignored) {}
                boolean mod = CastManager.get().isModuleAlive();
                boolean svc = CastManager.get().isServiceRunning();
                int count = 0;
                boolean casting = false;
                String mode = "";
                String err = "";
                String helperStatus = "";
                try {
                    JSONObject o = new JSONObject(CastManager.get().statusJson());
                    JSONArray arr = o.optJSONArray("devices");
                    count = arr == null ? 0 : arr.length();
                    casting = o.optBoolean("casting", false);
                    mode = o.optString("captureMode", "");
                    err = o.optString("error", "");
                    helperStatus = o.optString("helperStatus", "");
                } catch (Throwable ignored) {}
                final StringBuilder sb = new StringBuilder();
                sb.append("Root 权限：").append(root ? "✓ 可用" : "✗ 不可用").append('\n');
                sb.append("LSPosed 模块：").append(mod ? "✓ 已注入" : "✗ 未注入").append('\n');
                sb.append("后台服务：").append(svc ? "✓ 运行中" : "✗ 未运行").append('\n');
                sb.append("设备发现：").append(count).append(" 台\n");
                sb.append("投送状态：").append(casting ? "投送中" : "未投送").append('\n');
                if (!mode.isEmpty()) sb.append("采集模式：").append(mode).append('\n');
                if (!helperStatus.isEmpty()) sb.append("采集状态：").append(helperStatus).append('\n');
                if (!err.isEmpty()) sb.append("最近错误：").append(err).append('\n');
                DiagLog.log("diag", "root=" + root + " module=" + mod + " service=" + svc + " devices=" + count + " casting=" + casting);
                final String text = sb.toString();
                runOnUiThread(new Runnable() {
                    @Override public void run() { diagResult.setText(text); refreshLogs(); }
                });
            }
        }, "miplay-diag").start();
    }

    private void copyLogs() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("MiPlayHook log", DiagLog.snapshot()));
                Toast.makeText(this, "日志已复制", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Toast.makeText(this, "复制失败: " + t, Toast.LENGTH_SHORT).show();
        }
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开应用设置", Toast.LENGTH_SHORT).show();
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable t) {
            Toast.makeText(this, "无法打开链接", Toast.LENGTH_SHORT).show();
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) { return "?"; }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

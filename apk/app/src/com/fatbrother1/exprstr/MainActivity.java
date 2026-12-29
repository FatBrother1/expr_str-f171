package com.fatbrother1.exprstr;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import rikka.shizuku.Shizuku;

/**
 * ExprStr f171 — KLDA-style pixel dashboard.
 * Runs the tracefs histogram expr_str() heap-overflow chain (CVE-less,
 * fixed in 6.6.163) from the Shizuku shell domain under SELinux Enforcing,
 * loading KernelSU v3.3.2 (official332 bundle: manager.ko + ksuhook.ko).
 */
public class MainActivity extends Activity {
    private PixelUI.Palette pal;
    private FrameLayout root;
    private LinearLayout content;
    private TextView statusChip, heroHeadline, tempValue, kernValue, logView, logToggle;
    private PixelUI.Panel logBox, runButton;
    private TextView runButtonText;
    private ScrollView logScroll;
    private final List<String> logs = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean running = false;
    private int runState = 0; // 0 idle, 1 running, 2 done, 3 failed
    private boolean logExpanded = false;
    private String themeMode = "system";
    private SharedPreferences prefs;
    private Runnable statsTick;
    private long runStartMs = 0;
    private boolean pendingRun = false;
    private final Shizuku.OnRequestPermissionResultListener permListener =
            new Shizuku.OnRequestPermissionResultListener() {
        @Override public void onRequestPermissionResult(int requestCode, int grantResult) {
            final boolean ok = grantResult == PackageManager.PERMISSION_GRANTED;
            ui.post(new Runnable() { @Override public void run() {
                addLog("[shizuku] " + (ok ? "权限已授予" : "权限被拒绝"));
                if (ok && pendingRun) { pendingRun = false; startRun(); }
            }});
        }
    };

    private int dp(float v) { return PixelUI.dp(this, v); }
    private float dpf(float v) { return PixelUI.dpf(this, v); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("exprstr", MODE_PRIVATE);
        themeMode = prefs.getString("theme_mode", "system");
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        buildUi();
        try { Shizuku.addRequestPermissionResultListener(permListener); } catch (Throwable ignored) {}
        if (logs.isEmpty()) {
            addLog("ExprStr f171 · tracefs hist overflow");
            addLog("device: " + Build.MANUFACTURER + " " + Build.MODEL);
            addLog("kernel: " + System.getProperty("os.version"));
            addLog("就绪：启动 Shizuku 后点击「一键提权」开始");
        }
        startStats();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (statsTick != null) ui.removeCallbacks(statsTick);
        try { Shizuku.removeRequestPermissionResultListener(permListener); } catch (Throwable ignored) {}
    }

    private PixelUI.Palette resolvePalette() {
        boolean dark;
        if ("night".equals(themeMode)) dark = true;
        else if ("day".equals(themeMode)) dark = false;
        else {
            int m = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            dark = (m == Configuration.UI_MODE_NIGHT_YES);
        }
        return dark ? PixelUI.darkPalette() : PixelUI.lightPalette();
    }

    private String themeShort() {
        if ("night".equals(themeMode)) return "夜间";
        if ("day".equals(themeMode)) return "日间";
        return "跟随";
    }

    private String themeFull() {
        if ("night".equals(themeMode)) return "夜间模式";
        if ("day".equals(themeMode)) return "日间模式";
        return "跟随系统";
    }

    private int withAlpha(int color, float a) {
        int al = Math.max(0, Math.min(255, Math.round(255f * a)));
        return (al << 24) | (color & 0x00ffffff);
    }

    /* ---------------- layout ---------------- */

    private void buildUi() {
        pal = resolvePalette();
        root = new FrameLayout(this);
        root.setBackground(new PixelUI.BackdropDrawable(this, pal.bg, pal.bgDot));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(16), dp(18), dp(32));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                Insets in = insets.getInsets(WindowInsets.Type.systemBars());
                content.setPadding(dp(18), in.top + dp(14), dp(18), in.bottom + dp(32));
                return insets;
            }
        });
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
            int mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(pal.dark ? 0 : mask, mask);
        }

        content.addView(buildHeader());
        gap(content, 12);

        content.addView(buildHero());
        gap(content, 12);

        content.addView(buildStats());
        gap(content, 12);

        content.addView(buildRunButton());
        gap(content, 10);

        content.addView(buildCheckButton());
        gap(content, 12);

        content.addView(buildLogPanel());
        gap(content, 12);

        content.addView(buildSafetyPanel());
        gap(content, 12);

        content.addView(buildModePicker());
        gap(content, 10);

        content.addView(buildPickersRow());
        gap(content, 14);

        content.addView(buildTip());
        gap(content, 12);

        content.addView(buildUsage());
        gap(content, 12);

        TextView tempNote = PixelUI.text(this, "临时授权 · 重启失效", 9, pal.subtle, false, 0.04f);
        tempNote.setGravity(Gravity.CENTER);
        content.addView(tempNote, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        gap(content, 10);
        content.addView(buildFooter());

        applyRunState();
        refreshLogView();
    }

    private void gap(LinearLayout parent, int dp) {
        View v = new View(this);
        parent.addView(v, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(dp)));
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    private View buildHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        PixelUI.Panel logo = new PixelUI.Panel(this, pal.coral, pal.border, pal.shadow);
        logo.shadowOffDp = 3f;
        logo.borderDp = 2f;
        logo.setGravity(Gravity.CENTER);
        TextView dw = PixelUI.text(this, "EX", 14, pal.heroText, true, 0f);
        dw.setGravity(Gravity.CENTER);
        logo.addView(dw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(dp(40), dp(40));
        row.addView(logo, llp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(10);
        TextView title = PixelUI.text(this, "EXPRSTR", 26, pal.ink, true, 0f);
        TextView sub = PixelUI.text(this,
                "HONOR " + Build.MODEL + " · TRACEFS HIST", 10, pal.muted, false, 0.06f);
        col.addView(title);
        col.addView(sub, topMargin(2));
        row.addView(col, clp);

        final TextView chip = PixelUI.chip(this, themeShort() + " v", pal.paperAlt,
                pal.border, pal.accent, 10, 1.5f);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showThemeDialog(); }
        });
        row.addView(chip);
        return row;
    }

    private LinearLayout.LayoutParams topMargin(int dp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(dp);
        return p;
    }

    private View buildHero() {
        PixelUI.Panel hero = new PixelUI.Panel(this, pal.coral, pal.border, pal.shadow);
        hero.shadowOffDp = 3f;
        hero.borderDp = 2f;
        hero.setPadding(dp(16), dp(14), dp(16) + dp(3), dp(14) + dp(3));

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        statusChip = PixelUI.chip(this, "待机", pal.statusOffBg, pal.border,
                pal.statusOffFg, 10, 1.5f);
        chips.addView(statusChip);
        View sp = new View(this);
        chips.addView(sp, lp(0, 1, 1f));
        int chipFace = Color.argb(56, Color.red(pal.heroText), Color.green(pal.heroText),
                Color.blue(pal.heroText));
        TextView rootChip = PixelUI.chip(this, "临时 root", chipFace, pal.heroText,
                pal.heroText, 10, 1.5f);
        chips.addView(rootChip);
        hero.addView(chips);

        gap(hero, 10);
        TextView kicker = PixelUI.text(this, "TRACEFS HIST / ENFORCING", 9,
                withAlpha(pal.heroSub, 0.85f), false, 0.10f);
        hero.addView(kicker);
        gap(hero, 3);
        heroHeadline = PixelUI.text(this, "准备就绪", 19, pal.heroText, true, 0f);
        hero.addView(heroHeadline);
        gap(hero, 2);
        hero.addView(PixelUI.text(this, "一键临时 root", 12, pal.heroSub, false, 0f));
        gap(hero, 4);
        TextView dev = PixelUI.text(this,
                "HONOR " + Build.MODEL + " · " + System.getProperty("os.version"),
                10, pal.heroDevice, false, 0f);
        dev.setMaxLines(2);
        hero.addView(dev);
        return hero;
    }

    private View buildStats() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        PixelUI.Panel left = new PixelUI.Panel(this, pal.teal, pal.border, pal.shadow);
        left.shadowOffDp = 2f;
        left.borderDp = 2f;
        left.setPadding(dp(10), dp(9), dp(10) + dp(2), dp(9) + dp(2));
        left.addView(PixelUI.text(this, "温度", 10, pal.tempLabel, true, 0.04f));
        gap(left, 5);
        LinearLayout tv = new LinearLayout(this);
        tv.setOrientation(LinearLayout.HORIZONTAL);
        tv.setGravity(Gravity.BOTTOM);
        tempValue = PixelUI.text(this, "--", 20, pal.tempValue, true, 0f);
        tv.addView(tempValue);
        TextView deg = PixelUI.text(this, "°C", 10, pal.tempLabel, false, 0f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = dp(2);
        dlp.bottomMargin = dp(2);
        tv.addView(deg, dlp);
        left.addView(tv);
        gap(left, 3);
        left.addView(PixelUI.text(this, "thermal zone / 每秒采样", 8, pal.tempSub, false, 0f));
        row.addView(left, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));

        PixelUI.Panel right = new PixelUI.Panel(this, pal.yellow, pal.border, pal.shadow);
        right.shadowOffDp = 2f;
        right.borderDp = 2f;
        right.setPadding(dp(10), dp(9), dp(10) + dp(2), dp(9) + dp(2));
        right.addView(PixelUI.text(this, "内核占用", 10, pal.kernLabel, true, 0.04f));
        gap(right, 5);
        LinearLayout kv = new LinearLayout(this);
        kv.setOrientation(LinearLayout.HORIZONTAL);
        kv.setGravity(Gravity.BOTTOM);
        kernValue = PixelUI.text(this, "--", 20, pal.kernValue, true, 0f);
        kv.addView(kernValue);
        TextView mb = PixelUI.text(this, "MB", 10, pal.kernLabel, false, 0f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.leftMargin = dp(2);
        mlp.bottomMargin = dp(2);
        kv.addView(mb, mlp);
        right.addView(kv);
        gap(right, 3);
        right.addView(PixelUI.text(this, "SUnreclaim", 8, pal.kernSub, false, 0f));
        row.addView(right, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private TextView logAction(String label, final Runnable r) {
        TextView t = PixelUI.text(this, label, 10, pal.accent, false, 0.02f);
        t.setPadding(dp(6), dp(2), dp(6), dp(2));
        t.setClickable(true);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { r.run(); }
        });
        return t;
    }

    private View buildLogPanel() {
        PixelUI.Panel panel = new PixelUI.Panel(this, pal.paper, pal.border, pal.shadow);
        panel.shadowOffDp = 3f;
        panel.borderDp = 2f;
        panel.setPadding(dp(12), dp(11), dp(12) + dp(3), dp(11) + dp(3));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = PixelUI.text(this, "运行日志", 12, pal.ink, true, 0.02f);
        header.addView(title, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(logAction("清空", new Runnable() {
            @Override public void run() {
                logs.clear();
                refreshLogView();
            }
        }));
        header.addView(logAction("全屏", new Runnable() {
            @Override public void run() { showFullLogDialog(); }
        }));
        logToggle = logAction("展开", new Runnable() {
            @Override public void run() {
                logExpanded = !logExpanded;
                logToggle.setText(logExpanded ? "收起" : "展开");
                ViewGroup.LayoutParams p = logBox.getLayoutParams();
                p.height = dp(logExpanded ? 300 : 150);
                logBox.setLayoutParams(p);
            }
        });
        header.addView(logToggle);
        panel.addView(header);
        gap(panel, 8);

        logBox = new PixelUI.Panel(this, pal.logInner, pal.border, pal.shadow);
        logBox.shadowOffDp = 2f;
        logBox.borderDp = 1.5f;
        logBox.setPadding(dp(8), dp(6), dp(8) + dp(2), dp(6) + dp(2));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(150));
        panel.addView(logBox, blp);

        logScroll = new ScrollView(this);
        logScroll.setVerticalScrollBarEnabled(false);
        logView = PixelUI.text(this, "", 10, pal.log, false, 0f);
        logView.setLineSpacing(0f, 1.16f);
        logView.setTextIsSelectable(true);
        logScroll.addView(logView, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        logBox.addView(logScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return panel;
    }

    private View buildSafetyPanel() {
        PixelUI.Panel panel = new PixelUI.Panel(this, pal.safety, pal.border, pal.shadow);
        panel.shadowOffDp = 3f;
        panel.borderDp = 2f;
        panel.setPadding(dp(12), dp(10), dp(12) + dp(3), dp(10) + dp(3));
        panel.addView(PixelUI.text(this, "安全边界", 11, pal.safetyText, true, 0.03f));
        gap(panel, 5);
        panel.addView(PixelUI.text(this, "全程 Enforcing · 不写分区 · 重启恢复", 9,
                withAlpha(pal.safetyText, 0.86f), false, 0f));
        gap(panel, 6);
        int warnColor = pal.dark ? pal.warnFg : 0xffffd98a;
        panel.addView(PixelUI.text(this,
                "! 需先启动 Shizuku · 仅限已备份设备", 9, warnColor, false, 0f));
        return panel;
    }

    private View buildPicker(String title, String value, int face, int valueColor,
                             final Runnable onClick) {
        PixelUI.Panel card = new PixelUI.Panel(this, face, pal.border, pal.shadow);
        card.shadowOffDp = 2f;
        card.borderDp = 2f;
        card.setPadding(dp(11), dp(9), dp(11) + dp(2), dp(9) + dp(2));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        card.addView(PixelUI.text(this, title, 9, pal.muted, false, 0.04f));
        gap(card, 4);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(PixelUI.text(this, value, 12, valueColor, true, 0f),
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(PixelUI.text(this, "v", 11, valueColor, false, 0f));
        card.addView(row);
        return card;
    }

    private View buildModePicker() {
        return buildPicker("显示模式", themeFull(), pal.paper, pal.accent,
                new Runnable() { @Override public void run() { showThemeDialog(); } });
    }

    private View buildPickersRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        View mgr = buildPicker("选择管理器", "KernelSU", pal.paperAlt, pal.managerText,
                new Runnable() { @Override public void run() {
                    showInfoDialog("选择管理器",
                            "KernelSU 官方（v3.3.2）\n\n"
                                    + "APK 内置 official332 bundle：manager.ko（kopatch 运行时修补）、"
                                    + "ksuhook.ko 与 ksud；加载后管理器显示「工作中 [越狱模式]」。");
                }});
        View chain = buildPicker("选择提权链路", "expr_str · f171", pal.paperAlt, pal.chainText,
                new Runnable() { @Override public void run() {
                    showInfoDialog("选择提权链路",
                            "expr_str · tracefs hist（无 CVE）\n\n"
                                    + "需 Shizuku shell 域（uid 2000）；全程 SELinux Enforcing，"
                                    + "通过直方图溢出写 cred 与 AVC 节点后 init_module 加载 KernelSU。"
                                    + "仅适配 f171 6.6.118，单次生效，重启恢复。");
                }});
        row.addView(mgr, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View gap = new View(this);
        row.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
        row.addView(chain, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private View buildRunButton() {
        runButton = new PixelUI.Panel(this, pal.runBg, pal.border, pal.shadow);
        runButton.shadowOffDp = 3f;
        runButton.borderDp = 2f;
        runButton.setGravity(Gravity.CENTER);
        runButton.setClickable(true);
        runButton.setPadding(0, dp(2), dp(3), dp(2) + dp(3));
        runButtonText = PixelUI.text(this, "一键提权", 15, pal.runFg, true, 0.04f);
        runButtonText.setGravity(Gravity.CENTER);
        runButton.addView(runButtonText, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        runButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (runButtonText != null) { /* no-op */ }
                startRun();
            }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        runButton.setLayoutParams(p);
        return runButton;
    }

    private View buildCheckButton() {
        PixelUI.Panel btn = new PixelUI.Panel(this, pal.paperAlt, pal.border, pal.shadow);
        btn.shadowOffDp = 3f;
        btn.borderDp = 2f;
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setPadding(0, dp(1), dp(3), dp(1) + dp(3));
        TextView t = PixelUI.text(this, "环境检查", 12, pal.ink, true, 0.04f);
        t.setGravity(Gravity.CENTER);
        btn.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { envCheck(); }
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        btn.setLayoutParams(p);
        return btn;
    }

    private View buildTip() {
        TextView t = PixelUI.text(this,
                "提示：expr_str 需 Shizuku 已启动并授权；通过 tracefs hist 溢出 + AVC 翻转加载 KernelSU。当前 boot 已加载过 KernelSU 时需重启，运行中请勿锁屏或切走。",
                9, pal.subtle, false, 0f);
        t.setLineSpacing(0f, 1.25f);
        return t;
    }

    private View buildUsage() {
        PixelUI.Panel panel = new PixelUI.Panel(this, pal.paper, pal.border, pal.shadow);
        panel.shadowOffDp = 2f;
        panel.borderDp = 2f;
        panel.setPadding(dp(11), dp(9), dp(11) + dp(2), dp(9) + dp(2));
        panel.addView(PixelUI.text(this, "使用顺序", 10, pal.ink, true, 0.04f));
        gap(panel, 7);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(PixelUI.chip(this, "1 启动 Shizuku", pal.selectBg, pal.border,
                pal.ink, 9, 1.2f));
        View g1 = new View(this);
        row.addView(g1, new LinearLayout.LayoutParams(dp(8), 1));
        row.addView(PixelUI.chip(this, "2 一键提权", pal.paperAlt, pal.border,
                pal.muted, 9, 1.2f));
        View g2 = new View(this);
        row.addView(g2, new LinearLayout.LayoutParams(dp(8), 1));
        row.addView(PixelUI.chip(this, "3 打开管理器", pal.paperAlt, pal.border,
                pal.muted, 9, 1.2f));
        panel.addView(row);
        return panel;
    }

    private View buildFooter() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView note = PixelUI.text(this, "* · 仅限本机授权测试", 9, pal.subtle, false, 0.02f);
        row.addView(note, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(logAction("复制日志", new Runnable() {
            @Override public void run() { copyLogs(); }
        }));
        return row;
    }

    /* ---------------- state / logs ---------------- */

    private void applyRunState() {
        if (statusChip == null) return;
        int bg, fg;
        String label, headline;
        if (runState == 0) {
            bg = pal.statusOffBg; fg = pal.statusOffFg; label = "待机"; headline = "准备就绪";
        } else if (runState == 1) {
            bg = pal.warnBg; fg = pal.warnFg; label = "运行中"; headline = "正在提权…";
        } else if (runState == 2) {
            bg = pal.okBg; fg = pal.okFg; label = "已完成"; headline = "提权完成";
        } else {
            bg = pal.warnBg; fg = pal.warnFg; label = "失败"; headline = "提权失败";
        }
        statusChip.setText(label);
        statusChip.setTextColor(fg);
        statusChip.setBackground(PixelUI.faceBg(bg, pal.border, dpf(1.5f)));
        heroHeadline.setText(headline);
        if (runButton != null && runButtonText != null) {
            runButtonText.setText(running ? "运行中…" : "一键提权");
            runButton.setAlpha(running ? 0.55f : 1f);
            runButton.setClickable(!running);
        }
    }

    private String stamp() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }

    private void addLog(final String line) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            ui.post(new Runnable() {
                @Override public void run() { addLog(line); }
            });
            return;
        }
        logs.add("[" + stamp() + "] " + line);
        if (logs.size() > 800) logs.subList(0, logs.size() - 800).clear();
        refreshLogView();
    }

    private void refreshLogView() {
        if (logView == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < logs.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(logs.get(i));
        }
        logView.setText(sb.toString());
        if (logScroll != null) {
            logScroll.post(new Runnable() {
                @Override public void run() { logScroll.fullScroll(View.FOCUS_DOWN); }
            });
        }
    }

    private void copyLogs() {
        StringBuilder sb = new StringBuilder();
        for (String l : logs) sb.append(l).append('\n');
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("DWRoot log", sb.toString()));
            addLog("日志已复制");
        } catch (Throwable t) {
            addLog("复制失败: " + t);
        }
    }

    /* ---------------- dialogs ---------------- */

    private PixelUI.Panel dialogPanel() {
        PixelUI.Panel p = new PixelUI.Panel(this, pal.paper, pal.border, pal.shadow);
        p.shadowOffDp = 3f;
        p.borderDp = 2f;
        p.setPadding(dp(16), dp(14), dp(16) + dp(3), dp(14) + dp(3));
        return p;
    }

    private Dialog baseDialog(View contentView) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout wrap = new FrameLayout(this);
        int pad = dp(20);
        wrap.setPadding(pad, pad, pad, pad);
        wrap.addView(contentView);
        d.setContentView(wrap);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return d;
    }

    private void showThemeDialog() {
        final PixelUI.Panel p = dialogPanel();
        p.addView(PixelUI.text(this, "显示模式", 12, pal.ink, true, 0.03f));
        gap(p, 8);
        final String[][] opts = {{"跟随系统", "system"}, {"日间模式", "day"}, {"夜间模式", "night"}};
        final Dialog d = baseDialog(p);
        for (final String[] o : opts) {
            boolean sel = themeMode.equals(o[1]);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            row.setBackground(PixelUI.faceBg(sel ? pal.selectBg : pal.paperAlt,
                    pal.border, dpf(1.3f)));
            row.addView(PixelUI.text(this, o[0], 12, sel ? pal.ink : pal.muted,
                    sel, 0.02f), lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sel) row.addView(PixelUI.text(this, "v", 12, pal.accent, true, 0f));
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    themeMode = o[1];
                    prefs.edit().putString("theme_mode", themeMode).apply();
                    d.dismiss();
                    buildUi();
                }
            });
            p.addView(row);
            gap(p, 6);
        }
        d.show();
    }

    private void showInfoDialog(String title, String message) {
        final PixelUI.Panel p = dialogPanel();
        p.addView(PixelUI.text(this, title, 12, pal.ink, true, 0.03f));
        gap(p, 8);
        TextView msg = PixelUI.text(this, message, 11, pal.ink, false, 0f);
        msg.setLineSpacing(0f, 1.25f);
        p.addView(msg);
        gap(p, 12);
        final Dialog d = baseDialog(p);
        PixelUI.Panel btn = new PixelUI.Panel(this, pal.runBg, pal.border, pal.shadow);
        btn.shadowOffDp = 2f;
        btn.borderDp = 2f;
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setPadding(0, dp(1), dp(2), dp(1) + dp(2));
        TextView bt = PixelUI.text(this, "确定", 12, pal.runFg, true, 0.03f);
        bt.setGravity(Gravity.CENTER);
        btn.addView(bt, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        });
        p.addView(btn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42)));
        d.show();
    }

    private void showFullLogDialog() {
        final PixelUI.Panel p = dialogPanel();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(PixelUI.text(this, "运行日志", 12, pal.ink, true, 0.03f),
                lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Dialog d = baseDialog(p);
        header.addView(logAction("清空", new Runnable() {
            @Override public void run() { logs.clear(); refreshLogView(); d.dismiss(); }
        }));
        header.addView(logAction("复制日志", new Runnable() {
            @Override public void run() { copyLogs(); }
        }));
        header.addView(logAction("关闭", new Runnable() {
            @Override public void run() { d.dismiss(); }
        }));
        p.addView(header);
        gap(p, 8);
        PixelUI.Panel box = new PixelUI.Panel(this, pal.logInner, pal.border, pal.shadow);
        box.shadowOffDp = 2f;
        box.borderDp = 1.5f;
        box.setPadding(dp(8), dp(6), dp(8) + dp(2), dp(6) + dp(2));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        TextView tv = PixelUI.text(this, logView != null ? logView.getText().toString() : "",
                10, pal.log, false, 0f);
        tv.setLineSpacing(0f, 1.16f);
        tv.setTextIsSelectable(true);
        sv.addView(tv, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int h = (int) (getResources().getDisplayMetrics().heightPixels * 0.58f);
        box.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
        p.addView(box);
        d.show();
    }

    /* ---------------- stats ---------------- */

    private void startStats() {
        statsTick = new Runnable() {
            @Override public void run() {
                updateStats();
                ui.postDelayed(this, 1000);
            }
        };
        ui.post(statsTick);
    }

    private void updateStats() {
        if (running && heroHeadline != null && runStartMs > 0) {
            long sec = Math.max(0, (System.currentTimeMillis() - runStartMs) / 1000);
            heroHeadline.setText("提权中 · 已用 " + sec + " 秒");
        }
        float t = readTemp();
        if (tempValue != null) {
            tempValue.setText(t > 0 ? String.format(Locale.US, "%.1f", t) : "--");
        }
        double sun = readSunreclaimMb();
        if (kernValue != null) {
            kernValue.setText(sun >= 0 ? String.format(Locale.US, "%.1f", sun) : "--");
        }
    }

    private float readTemp() {
        try {
            File dir = new File("/sys/class/thermal");
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (!f.getName().startsWith("thermal_zone")) continue;
                    File tf = new File(f, "temp");
                    if (!tf.canRead()) continue;
                    String s = readSmallFile(tf);
                    if (s == null) continue;
                    try {
                        int v = Integer.parseInt(s.trim());
                        if (v > 0 && v < 200000) return v / 1000f;
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (Throwable ignored) {}
        return -1f;
    }

    private double readSunreclaimMb() {
        try {
            File f = new File("/proc/meminfo");
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), StandardCharsets.UTF_8));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.startsWith("SUnreclaim:")) {
                        String[] parts = line.trim().split("\\s+");
                        if (parts.length >= 2) {
                            return Long.parseLong(parts[1]) / 1024.0;
                        }
                    }
                }
            } finally {
                r.close();
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private static String readSmallFile(File f) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] b = new byte[64];
            int n = in.read(b);
            if (n <= 0) return null;
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) {}
        }
    }

    /* ---------------- chain runner ---------------- */

    /* ---------------- Shizuku helpers ---------------- */

    private boolean shizukuAlive() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    private boolean shizukuGranted() {
        try {
            return shizukuAlive()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private int shizukuVersion() {
        try { return Shizuku.getVersion(); } catch (Throwable t) { return -1; }
    }

    private void requestShizuku() {
        try {
            if (!shizukuAlive()) {
                addLog("[shizuku] 未连接，请先启动 Shizuku");
                return;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                addLog("[shizuku] 已授权");
                return;
            }
            addLog("[shizuku] 请求权限…");
            Shizuku.requestPermission(1001);
        } catch (Throwable t) {
            addLog("[shizuku] 调用失败: " + t);
        }
    }

    private Process newShizukuProcess(String[] cmd) throws Exception {
        Method m = Shizuku.class.getDeclaredMethod("newProcess",
                String[].class, String[].class, String.class);
        m.setAccessible(true);
        Object r = m.invoke(null, cmd, null, null);
        if (r == null) throw new IOException("Shizuku.newProcess returned null");
        return (Process) r;
    }

    /* ---------------- environment check ---------------- */

    private void envCheck() {
        String rel = System.getProperty("os.version");
        addLog("环境检查:");
        addLog("  device: " + Build.MANUFACTURER + " " + Build.MODEL);
        addLog("  kernel: " + rel);
        addLog("  android: " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        addLog("  f171 match: " + (rel != null && rel.contains("gf171")));
        final boolean alive = shizukuAlive();
        addLog("  Shizuku: " + (alive ? "已连接 (API " + shizukuVersion() + ")"
                : "未连接，请先启动 Shizuku"));
        if (!alive) return;
        final boolean granted = shizukuGranted();
        addLog("  Shizuku 授权: " + (granted ? "已授权" : "未授权（点一键提权可申请）"));
        if (!granted) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String cmd = "echo \"  uid=$(id -u) ctx=$(cat /proc/self/attr/current 2>/dev/null)\"; "
                            + "echo \"  perf_event_paranoid=$(cat /proc/sys/kernel/perf_event_paranoid 2>&1)\"; "
                            + "[ -w /sys/kernel/tracing/events/kmem/rss_stat/trigger ] && echo '  tracefs trigger: 可写' || echo '  tracefs trigger: 不可写'; "
                            + "if [ -e /sys/module/kernelsu ] || grep -q '^kernelsu ' /proc/modules 2>/dev/null; then echo '  kernelsu: 已加载（需重启后再测）'; else echo '  kernelsu: 未加载（干净 boot）'; fi";
                    Process p = newShizukuProcess(new String[]{"sh", "-c", cmd});
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                    try {
                        String line;
                        while ((line = r.readLine()) != null) addLog(line);
                    } finally {
                        r.close();
                    }
                    p.waitFor();
                } catch (Throwable t) {
                    addLog("  [!] " + t);
                }
            }
        }, "exprstr-env").start();
    }

    /* ---------------- chain runner (Shizuku shell domain) ---------------- */

    private void startRun() {
        if (running) return;
        String rel = System.getProperty("os.version");
        if (rel == null || !rel.contains("gf171")) {
            addLog("[!] 当前内核不是 f171（" + rel + "），本工具仅适配 HONOR PTP-AN70 f171");
            return;
        }
        if (!shizukuAlive()) {
            addLog("[!] Shizuku 未连接：请先在 Shizuku 中启动服务（无线调试 / ADB）");
            requestShizuku();
            return;
        }
        if (!shizukuGranted()) {
            addLog("[*] 需要 Shizuku 授权，正在请求…");
            pendingRun = true;
            requestShizuku();
            return;
        }
        running = true;
        runState = 1;
        runStartMs = System.currentTimeMillis();
        applyRunState();
        addLog("========== 开始一键提权 ==========");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Thread t = new Thread(new Runnable() {
            @Override public void run() { runChain(); }
        }, "exprstr-run");
        t.start();
    }

    private File stageDir() {
        File ext = getExternalFilesDir("stage");
        return (ext != null) ? ext : new File(getFilesDir(), "stage");
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteRecursive(k);
        }
        f.delete();
    }

    private void copyAsset(String name, File dst) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null) parent.mkdirs();
        InputStream in = getAssets().open(name);
        try {
            OutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private File extractAssets() throws IOException {
        File stage = stageDir();
        if (!stage.exists() && !stage.mkdirs()) throw new IOException("mkdir " + stage);
        long apkVer = -1;
        try {
            apkVer = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
        } catch (Throwable ignored) {}
        String want = apkVer + ":" + Build.VERSION.SDK_INT;
        File marker = new File(stage, ".ver");
        boolean need = true;
        if (marker.exists()) {
            String got = readSmallFile(marker);
            need = got == null || !want.equals(got.trim());
        }
        if (!need && !new File(stage, "expr_opt").exists()) need = true;
        if (need) {
            addLog("  解压内置引擎与 bundle…");
            deleteRecursive(stage);
            if (!stage.mkdirs()) throw new IOException("mkdir " + stage);
            copyAsset("route/expr_opt", new File(stage, "expr_opt"));
            String[] bundle = {"manager.ko", "meta", "syms.txt", "kopatch", "ksuhook.ko", "ksud"};
            File bdir = new File(stage, "bundle");
            if (!bdir.mkdirs()) throw new IOException("mkdir " + bdir);
            for (String f : bundle) copyAsset("route/bundle/" + f, new File(bdir, f));
            OutputStream out = new FileOutputStream(marker);
            try {
                out.write(want.getBytes(StandardCharsets.UTF_8));
            } finally {
                out.close();
            }
        }
        return stage;
    }

    private String buildScript(String stagePath) {
        String S = stagePath.replace("'", "'\\''");
        StringBuilder sb = new StringBuilder();
        sb.append("exec 2>&1\n");
        sb.append("set +e\n");
        sb.append("S='").append(S).append("'\n");
        sb.append("D=/data/local/tmp/exprf171\n");
        sb.append("echo \"[*] shell: uid=$(id -u) ctx=$(cat /proc/self/attr/current 2>/dev/null)\"\n");
        sb.append("if [ -e /sys/module/kernelsu ] || grep -q '^kernelsu ' /proc/modules 2>/dev/null; then echo '[!] 本 boot 已加载过 KernelSU 模块，请重启手机后再试'; echo EXPRSTR_RC=9; exit 9; fi\n");
        sb.append("rm -rf \"$D\" 2>/dev/null; mkdir -p \"$D/bundle\" \"$D/out\" || exit 1\n");
        sb.append("cp -f \"$S/expr_opt\" \"$D/expr_opt\" || { echo '[!] 拷贝 expr_opt 失败'; exit 1; }\n");
        sb.append("cp -f \"$S/bundle/\"* \"$D/bundle/\" || { echo '[!] 拷贝 bundle 失败'; exit 1; }\n");
        sb.append("chmod 755 \"$D/expr_opt\" \"$D/bundle/kopatch\" \"$D/bundle/ksud\"\n");
        sb.append("chmod 644 \"$D/bundle/manager.ko\" \"$D/bundle/meta\" \"$D/bundle/syms.txt\" \"$D/bundle/ksuhook.ko\"\n");
        sb.append("cd \"$D\" || exit 1\n");
        sb.append("./expr_opt --enfroute --bundle \"$D/bundle\" --out \"$D/out\" --xko-params allow_shell=1\n");
        sb.append("RC=$?\n");
        sb.append("echo \"EXPRSTR_RC=$RC\"\n");
        sb.append("i=0; while [ ! -f \"$D/out/.launched\" ] && [ $i -lt 400 ]; do sleep 0.005; i=$((i+1)); done\n");
        sb.append("if [ -f \"$D/out/fd.out\" ]; then echo \"KFD: $(cat \"$D/out/fd.out\")\"; else echo 'KFD: no fd.out'; fi\n");
        sb.append("ok=0; i=0; O=''\n");
        sb.append("while [ $i -lt 60 ]; do\n");
        sb.append("  O=$(/system/bin/timeout 3 /system/bin/su -c 'id; cat /sys/fs/selinux/enforce' 2>&1)\n");
        sb.append("  case \"$O\" in *'uid=0'*) echo \"SU_CHECK OK: $(printf '%s' \"$O\" | tr '\\n' ' ')\"; ok=1; break;; esac\n");
        sb.append("  sleep 0.05; i=$((i+1))\n");
        sb.append("done\n");
        sb.append("if [ $ok -ne 1 ]; then echo \"SU_CHECK FAILED: $(printf '%s' \"$O\" | tr '\\n' ' ')\"; fi\n");
        sb.append("grep -E '^(kernelsu|ksuhook) ' /proc/modules 2>/dev/null | sed 's/^/MOD: /'\n");
        sb.append("exit $RC\n");
        return sb.toString();
    }

    private void runChain() {
        final long t0 = System.nanoTime();
        int exit = -1;
        boolean suOk = false;
        try {
            addLog("[*] 准备内置资产…");
            File stage = extractAssets();
            addLog("[*] stage: " + stage.getAbsolutePath());
            String script = buildScript(stage.getAbsolutePath());
            Process p = newShizukuProcess(new String[]{"sh", "-c", script});
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            try {
                String line;
                while ((line = r.readLine()) != null) {
                    if (line.contains("SU_CHECK OK")) suOk = true;
                    addLog(line);
                }
            } finally {
                r.close();
            }
            exit = p.waitFor();
            addLog("脚本退出码: " + exit);
        } catch (Throwable e) {
            addLog("[!] " + e);
        }
        final int fexit = exit;
        final boolean fsu = suOk;
        final double elapsedSec = (System.nanoTime() - t0) / 1e9;
        ui.post(new Runnable() {
            @Override public void run() {
                running = false;
                boolean ok = (fexit == 0) && fsu;
                runState = ok ? 2 : 3;
                if (ok) {
                    addLog(String.format(Locale.US, "完成：KernelSU 已加载，用时 %.1f 秒。", elapsedSec));
                    addLog("请打开 KernelSU 管理器查看「超级用户」。");
                } else if (fexit == 9) {
                    addLog("失败：本 boot 已加载过 KernelSU，请重启后再试");
                } else {
                    addLog("失败：exit=" + fexit + (fsu ? "" : "（su 验证未通过，见上方日志）"));
                }
                applyRunState();
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (ok) showSuccessDialog(elapsedSec);
            }
        });
    }

    private PixelUI.Panel successButton(String label, int bg, int fg, final Runnable onClick) {
        PixelUI.Panel btn = new PixelUI.Panel(this, bg, pal.border, pal.shadow);
        btn.shadowOffDp = 2f;
        btn.borderDp = 2f;
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setPadding(0, dp(1), dp(2), dp(1) + dp(2));
        TextView t = PixelUI.text(this, label, 13, fg, true, 0.02f);
        t.setGravity(Gravity.CENTER);
        btn.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return btn;
    }

    private void showSuccessDialog(final double seconds) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        PixelUI.Panel p = new PixelUI.Panel(this, pal.paper, pal.border, pal.shadow);
        p.shadowOffDp = 3f;
        p.borderDp = 2f;
        p.setPadding(dp(16), dp(16), dp(16) + dp(3), dp(16) + dp(3));

        p.addView(PixelUI.text(this, "提权成功", 18, pal.ink, true, 0f));
        gap(p, 9);
        p.addView(PixelUI.text(this, "路线：expr_str · tracefs hist", 13, pal.ink, false, 0f));
        gap(p, 4);
        p.addView(PixelUI.text(this,
                "耗时：" + String.format(Locale.US, "%.1f", seconds) + " 秒",
                13, pal.ink, true, 0f));
        gap(p, 9);
        TextView msg = PixelUI.text(this,
                "已获得 root。需要授权或管理模块时，可打开管理器。",
                12, pal.muted, false, 0f);
        msg.setLineSpacing(0f, 1.25f);
        p.addView(msg);
        gap(p, 14);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        PixelUI.Panel closeBtn = successButton("关闭", pal.paper, pal.ink, new Runnable() {
            @Override public void run() { d.dismiss(); }
        });
        row.addView(closeBtn, lp(0, dp(42), 1f));
        View g = new View(this);
        row.addView(g, new LinearLayout.LayoutParams(dp(8), 1));
        PixelUI.Panel openBtn = successButton("打开管理器", pal.coral, 0xfffff6e3,
                new Runnable() {
                    @Override public void run() {
                        d.dismiss();
                        openManager();
                    }
                });
        row.addView(openBtn, lp(0, dp(42), 1f));
        p.addView(row);

        FrameLayout wrap = new FrameLayout(this);
        int pad = dp(20);
        wrap.setPadding(pad, pad, pad, pad);
        wrap.addView(p, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        d.setContentView(wrap);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        d.show();
    }

    private void openManager() {
        final String pkg = "me.weishu.kernelsu";
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                addLog("[*] 已打开 " + pkg + "（已清理任务栈）");
                return;
            }
        } catch (Throwable t) {
            addLog("[!] 启动 " + pkg + " 失败: " + t);
        }
        try {
            Intent fallback = new Intent();
            fallback.setClassName(pkg, "me.weishu.kernelsu.ui.MainActivity");
            fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(fallback);
            addLog("[*] 已打开 " + pkg);
        } catch (Throwable t) {
            addLog("[!] 打开管理器失败: " + t);
        }
    }
}

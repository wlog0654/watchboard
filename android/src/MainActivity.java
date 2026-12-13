package dev.watchboard.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.appwidget.AppWidgetManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int EXPORT_PASS_RATE = 2;
    private static final int LIGHT = 0xffc0c5c2;
    private static final int MUTED = 0xff858e89;
    private static final int GREEN = 0xff8dbd9e;
    private static final int AMBER = 0xffc7a27a;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (prefs, key) -> refresh();
    private SharedPreferences preferences;
    private LinearLayout reading;
    private LinearLayout controls;
    private TextView state;
    private TextView detail;
    private TextView mode;
    private TextView passRate;
    private TextView passRateStatus;
    private TextView hint;
    private TextView reply;
    private Button toggle;
    private Button permission;
    private boolean charging;
    private int position;
    private final Runnable dimDisplay = () -> {
        setDimmed(true);
        ReplyWatch.openIfReady(this, preferences);
    };
    private final Runnable moveReading = new Runnable() {
        @Override public void run() {
            position = (position + 1) % 4;
            reading.setTranslationX(dp(position < 2 ? -9 : 9));
            reading.setTranslationY(dp(position % 2 == 0 ? -18 : 18));
            ui.postDelayed(this, 60_000);
        }
    };
    private final BroadcastReceiver powerChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updatePower(intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
        }
    };

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        preferences = getSharedPreferences("monitor", MODE_PRIVATE);
        if (preferences.getBoolean("demo", !BoardConfig.DEMO) != BoardConfig.DEMO) {
            preferences.edit().clear().putBoolean("demo", BoardConfig.DEMO).commit();
        }
        if (!preferences.contains(StockService.RING_ENABLED)) {
            preferences.edit().putBoolean(StockService.RING_ENABLED, preferences.contains("enabled")).apply();
        }
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= 28) getWindow().setNavigationBarDividerColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);

        FrameLayout screen = new FrameLayout(this);
        screen.setBackgroundColor(Color.BLACK);
        screen.setOnClickListener(view -> showControls());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(28), 0, dp(28), 0);
        int panelWidth = Math.min(getResources().getConfiguration().screenWidthDp, 440);
        FrameLayout.LayoutParams panelBounds = new FrameLayout.LayoutParams(dp(panelWidth), -2, Gravity.CENTER);
        screen.addView(panel, panelBounds);

        reading = new LinearLayout(this);
        reading.setOrientation(LinearLayout.VERTICAL);
        reading.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.addView(reading, new LinearLayout.LayoutParams(-1, -2));

        mode = label(reading, 14, MUTED, 0);
        state = label(reading, 34, LIGHT, 12);
        state.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        detail = label(reading, 14, MUTED, 12);
        passRate = label(reading, 46, 0xffe1e5e2, 14);
        passRate.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        passRate.setMaxLines(1);
        passRate.setHeight(dp(70));
        passRate.setAutoSizeTextTypeUniformWithConfiguration(24, 46, 1, TypedValue.COMPLEX_UNIT_SP);
        passRateStatus = label(reading, 12, MUTED, 4);
        reply = label(reading, 17, GREEN, 4);
        reply.setMaxLines(1);
        reply.setOnClickListener(v -> ReplyWatch.showReply(this, preferences));
        hint = label(reading, 13, MUTED, 6);
        hint.setText("点按显示控制");
        hint.setVisibility(View.GONE);

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams controlsBounds = new LinearLayout.LayoutParams(-1, -2);
        controlsBounds.topMargin = dp(6);
        panel.addView(controls, controlsBounds);

        toggle = button("启动监控", () -> {
            if (preferences.getBoolean("enabled", false)) {
                preferences.edit().putBoolean("enabled", false).apply();
                stopService(new Intent(this, StockService.class));
                StockWidget.updateAll(this);
                refresh();
            } else {
                start(false);
            }
        });
        button("设置与桌面小组件", this::showSettings);
        permission = button("授予后台启动时钟权限", () -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        setContentView(screen);
        refresh();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView label(LinearLayout parent, int size, int color, int top) {
        TextView label = new TextView(this);
        label.setTextSize(size);
        label.setTextColor(color);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
        bounds.topMargin = dp(top);
        parent.addView(label, bounds);
        return label;
    }

    private Button button(String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setTextColor(LIGHT);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setStateListAnimator(null);
        GradientDrawable outline = new GradientDrawable();
        outline.setColor(Color.BLACK);
        outline.setCornerRadius(dp(9));
        outline.setStroke(dp(1), 0xff323835);
        button.setBackground(outline);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, dp(48));
        bounds.bottomMargin = dp(10);
        button.setOnClickListener(view -> {
            showControls();
            action.run();
        });
        controls.addView(button, bounds);
        return button;
    }

    private void updatePower(boolean plugged) {
        if (charging == plugged) return;
        charging = plugged;
        showControls();
    }

    private boolean standMode() {
        return charging && preferences.getBoolean(StockService.RING_ENABLED, false);
    }

    private void showControls() {
        if (standMode()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        setDimmed(false);
        ui.removeCallbacks(dimDisplay);
        if (standMode()) ui.postDelayed(dimDisplay, 20_000);
    }

    private void setDimmed(boolean value) {
        controls.setVisibility(value ? View.GONE : View.VISIBLE);
        refresh();
        hint.setVisibility(value ? View.VISIBLE : View.GONE);
        ui.removeCallbacks(moveReading);
        if (value) {
            moveReading.run();
        } else {
            reading.setTranslationX(0);
            reading.setTranslationY(0);
        }
        WindowManager.LayoutParams window = getWindow().getAttributes();
        window.screenBrightness = standMode() ? (value ? 0.08f : 0.16f)
                : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(window);
    }

    private void start(boolean test) {
        if ((test || preferences.getBoolean(StockService.RING_ENABLED, false)) && !Settings.canDrawOverlays(this)) {
            detail.setText("请先授予后台启动时钟权限");
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            return;
        }
        if (!canScheduleAlarms()) {
            detail.setText("请允许精确闹钟，再返回启动监控");
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + getPackageName())));
            return;
        }
        if (!test) preferences.edit().putBoolean("enabled", true).apply();
        Intent service = new Intent(this, StockService.class);
        if (test) service.setAction(StockService.TEST);
        startForegroundService(service);
        StockWidget.updateAll(this);
        refresh();
    }

    private boolean canScheduleAlarms() {
        return Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    private void showSettings() {
        boolean ring = preferences.getBoolean(StockService.RING_ENABLED, false);
        String[] options = {"添加桌面小组件", "导出通过率 CSV", ring ? "切换为仅查看" : "开启补货响铃",
                "测试响铃（12 秒后启动倒计时）",
                preferences.getBoolean("watchChat", false) ? "停止 聊天回复看板" : "开启 聊天回复看板"};
        if (!BoardConfig.CHAT) options = java.util.Arrays.copyOf(options, 4);
        new AlertDialog.Builder(this).setTitle(ring ? "补货响铃已开启" : "仅查看状态")
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        AppWidgetManager manager = getSystemService(AppWidgetManager.class);
                        if (!manager.isRequestPinAppWidgetSupported() || !manager.requestPinAppWidget(
                                new ComponentName(this, StockWidget.class), null, null)) {
                            detail.setText("长按桌面空白处，从小组件列表添加Watchboard 补货状态");
                        }
                    } else if (which == 1) {
                        chooseHistoryFile();
                    } else if (which == 2) {
                        preferences.edit().putBoolean(StockService.RING_ENABLED, !ring).apply();
                        showControls();
                        refresh();
                    } else if (which == 4) {
                        ReplyWatch.toggle(this, preferences);
                    } else {
                        start(true);
                    }
                }).show();
    }

    private void chooseHistoryFile() {
        String date = new SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(new Date());
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/csv").putExtra(Intent.EXTRA_TITLE, "pass-rate-" + date + ".csv");
        startActivityForResult(save, EXPORT_PASS_RATE);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT_PASS_RATE || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri destination = data.getData();
        Context app = getApplicationContext();
        new Thread(() -> {
            String message;
            try (OutputStream stream = app.getContentResolver().openOutputStream(destination, "wt")) {
                if (stream == null) throw new IOException("Unable to open file");
                try (BufferedWriter csv = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
                    message = "已导出 " + PassRateHistory.get(app).writeCsv(csv) + " 条通过率记录";
                }
            } catch (IOException | RuntimeException error) {
                android.util.Log.e("RateSampler", "Could not export pass-rate history", error);
                message = "导出失败，请换一个保存位置重试";
            }
            String resultMessage = message;
            ui.post(() -> Toast.makeText(app, resultMessage, Toast.LENGTH_LONG).show());
        }, "pass-rate-export").start();
    }

    @Override protected void onStart() {
        super.onStart();
        registerReceiver(powerChanges, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    @Override protected void onResume() {
        super.onResume();
        ReplyWatch.hideBoard();
        preferences.registerOnSharedPreferenceChangeListener(listener);
        if (preferences.getBoolean("enabled", false) && canScheduleAlarms()) {
            startForegroundService(new Intent(this, StockService.class));
        }
        showControls();
        refresh();
    }

    @Override protected void onPause() {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
        ui.removeCallbacks(dimDisplay);
        ui.removeCallbacks(moveReading);
        super.onPause();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && controls != null && preferences.getBoolean("watchChat", false)) showControls();
    }

    @Override protected void onStop() {
        unregisterReceiver(powerChanges);
        super.onStop();
    }

    private void refresh() {
        boolean enabled = preferences.getBoolean("enabled", false);
        boolean watch = BoardConfig.CHAT && preferences.getBoolean("watchChat", false);
        reply.setVisibility(watch ? View.VISIBLE : View.GONE);
        if (watch) reply.setText(ReplyWatch.summary(preferences));
        if (getResources().getConfiguration().screenHeightDp < 430) {
            boolean compact = controls.getVisibility() == View.VISIBLE;
            mode.setVisibility(compact ? View.GONE : View.VISIBLE);
            detail.setVisibility(compact ? View.GONE : View.VISIBLE);
        } else mode.setVisibility(View.VISIBLE);
        String[] latest = preferences.getString("status", "等待首次查询").split(" · ", 2);
        String summary = latest[latest.length - 1];
        mode.setText(BoardConfig.DEMO ? "离线演示 · 合成数据" : enabled ? "补货监控 · 每 30 秒查询" : "补货监控");
        if (!enabled) {
            state.setText("监控已停止");
            state.setTextColor(MUTED);
        } else if (summary.startsWith("缺货")) {
            state.setText("等待补货");
            state.setTextColor(LIGHT);
        } else if (summary.startsWith("有货")) {
            state.setText("商品有货");
            state.setTextColor(GREEN);
        } else {
            state.setText(latest.length > 1 ? "正在重试" : summary);
            state.setTextColor(AMBER);
        }
        detail.setText(latest.length > 1 ? latest[0] + " · " + summary : "等待首次采样");
        long rateTime = preferences.getLong(RateSampler.UPDATED, 0);
        boolean rateFailed = preferences.getBoolean(RateSampler.FAILED, false);
        if (rateTime == 0) {
            passRate.setText("通过率 —");
        } else {
            float rate = preferences.getFloat(RateSampler.VALUE, 0);
            passRate.setText(String.format(Locale.ROOT, "通过率 %.1f%%", rate));
        }
        boolean staleRate = enabled && (rateFailed || (rateTime != 0 && System.currentTimeMillis() - rateTime > 60_000));
        passRateStatus.setText(rateTime == 0 ? "暂时无法获取" : "数据未更新");
        passRateStatus.setVisibility(staleRate ? View.VISIBLE : View.GONE);
        toggle.setText(enabled ? "停止监控" : "启动监控");
        permission.setVisibility(preferences.getBoolean(StockService.RING_ENABLED, false)
                && !Settings.canDrawOverlays(this) ? View.VISIBLE : View.GONE);
    }
}

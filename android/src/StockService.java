package dev.watchboard.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import org.json.JSONObject;

public final class StockService extends Service {
    static final String TEST = "dev.watchboard.app.TEST";
    static final String RUN_TEST = "dev.watchboard.app.RUN_TEST";
    static final String TICK = "dev.watchboard.app.TICK";
    static final String RING_ENABLED = "ring_enabled";
    private static final String TAG = "WatchboardStock";
    private static final String CHANNEL = "monitor";
    private static final int NOTICE_ID = 1;
    private static final int INTERVAL = 30;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private RateSampler rateSampler;
    private NotificationManager notifications;
    private AlarmManager alarms;
    private PowerManager power;
    private PowerManager.WakeLock wakeLock;
    private boolean polling;
    private long retry;

    private static final class HttpFailure extends IOException {
        final long minimumRetry;

        HttpFailure(int code, long minimumRetry) {
            super("HTTP " + code);
            this.minimumRetry = minimumRetry;
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("monitor", MODE_PRIVATE);
        rateSampler = new RateSampler(this, prefs);
        notifications = getSystemService(NotificationManager.class);
        alarms = getSystemService(AlarmManager.class);
        notifications.createNotificationChannel(new NotificationChannel(
                CHANNEL, "运行状态", NotificationManager.IMPORTANCE_LOW));
        power = getSystemService(PowerManager.class);
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WatchboardStock:polling");
        wakeLock.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent request, int flags, int id) {
        String action = request == null ? null : request.getAction();
        startForeground(NOTICE_ID, notification(prefs.getString("status", "正在准备查询")));
        if (prefs.getBoolean("enabled", false) && (!polling || TICK.equals(action))) {
            if (!polling) rateSampler.start();
            polling = true;
            worker.execute(this::poll);
        }
        if (TEST.equals(action)) {
            schedule(RUN_TEST, SystemClock.elapsedRealtime() + 12_000);
        } else if (RUN_TEST.equals(action)) {
            worker.execute(() -> {
                try {
                    startTimer("Watchboard 补货测试");
                } catch (RuntimeException error) {
                    report("测试失败：" + error.getClass().getSimpleName());
                } finally {
                    if (!prefs.getBoolean("enabled", false)) stopSelf(id);
                }
            });
        } else if (!polling) {
            stopSelf(id);
        }
        return polling ? START_STICKY : START_NOT_STICKY;
    }

    private JSONObject getProduct() throws Exception {
        if (BoardConfig.DEMO) return new JSONObject(BoardConfig.STOCK_JSON).getJSONObject("data");
        HttpURLConnection connection = (HttpURLConnection) new URL(BoardConfig.STOCK_URL).openConnection();
        try {
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(7000);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            if (code != 200) {
                long retryAfter = connection.getHeaderFieldInt("Retry-After", -1);
                if (retryAfter < 0) {
                    long until = connection.getHeaderFieldDate("Retry-After", 0);
                    retryAfter = Math.max(0, (until - System.currentTimeMillis() + 999) / 1000);
                }
                throw new HttpFailure(code, Math.max(retryAfter, code == 429 ? 60 : 0));
            }
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > 262144) throw new IllegalStateException("响应过大");
                    bytes.write(buffer, 0, count);
                }
                return new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8))
                        .getJSONObject("data");
            }
        } finally {
            connection.disconnect();
        }
    }

    private void poll() {
        if (!prefs.getBoolean("enabled", false) || worker.isShutdown()) return;
        long started = SystemClock.elapsedRealtime();
        wakeLock.acquire(20_000);
        try {
            JSONObject product = getProduct();
            if (!prefs.getBoolean("enabled", false) || worker.isShutdown()) return;
            boolean available = StockResponse.isAvailable(product);
            prefs.edit().putLong("stock_checked_at", System.currentTimeMillis()).apply();
            if (!available) {
                if (prefs.getBoolean("alerted", false)) prefs.edit().remove("alerted").commit();
                report("缺货，等待补货");
            } else {
                if (prefs.getBoolean(RING_ENABLED, true) && !prefs.getBoolean("alerted", false)) {
                    startTimer("商品已补货");
                    prefs.edit().putBoolean("alerted", true).commit();
                }
                report("有货（" + product.getString("stock_status") + "）");
            }
            retry = 0;
        } catch (Exception error) {
            if (!prefs.getBoolean("enabled", false) || worker.isShutdown()) return;
            retry = Math.max(15, Math.min(retry * 2, 300));
            if (error instanceof HttpFailure) retry = Math.max(retry, ((HttpFailure) error).minimumRetry);
            report("查询或提醒失败，" + retry + " 秒后重试：" + error.getClass().getSimpleName());
        } finally {
            if (wakeLock.isHeld()) wakeLock.release();
        }
        if (!worker.isShutdown() && prefs.getBoolean("enabled", false)) {
            long next = retry == 0 ? started + INTERVAL * 1000L : SystemClock.elapsedRealtime() + retry * 1000L;
            schedule(TICK, Math.max(SystemClock.elapsedRealtime() + 1000, next));
        }
    }

    private PendingIntent wakeIntent(String action) {
        Intent intent = new Intent(this, WakeReceiver.class).setAction(action);
        return PendingIntent.getBroadcast(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private void schedule(String action, long time) {
        PendingIntent wake = wakeIntent(action);
        if (power.isDeviceIdleMode()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, time, wake);
        } else {
            alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, time, wake);
        }
    }

    private void startTimer(String title) {
        if (!Settings.canDrawOverlays(this)) throw new IllegalStateException("缺少后台启动时钟权限");
        Intent timer = new Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, 5)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                .putExtra(AlarmClock.EXTRA_MESSAGE, title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(timer);

    }

    private Notification notification(String message) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(BoardConfig.DEMO ? "Watchboard 离线演示" : "Watchboard 补货监控").setContentText(message).setContentIntent(open)
                .setOngoing(true).setOnlyAlertOnce(true).build();
    }

    private void report(String message) {
        String status = DateFormat.getTimeInstance().format(new Date()) + " · " + message;
        prefs.edit().putString("status", status).apply();
        notifications.notify(NOTICE_ID, notification(status));
        StockWidget.updateAll(this);

    }

    @Override public IBinder onBind(Intent request) { return null; }

    @Override public void onDestroy() {
        rateSampler.stop();
        worker.shutdownNow();
        if (wakeLock.isHeld()) wakeLock.release();
        if (!prefs.getBoolean("enabled", false)) {
            alarms.cancel(wakeIntent(TICK));
            alarms.cancel(wakeIntent(RUN_TEST));
        }
        super.onDestroy();
    }
}

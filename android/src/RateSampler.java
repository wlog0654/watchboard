package dev.watchboard.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.json.JSONObject;

final class RateSampler {
    static final String VALUE = "sample_value";
    static final String UPDATED = "sample_updated";
    static final String FAILED = "sample_failed";
    private static final int INTERVAL = 15;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final SharedPreferences prefs;
    private final Context context;
    private final PassRateHistory history;

    RateSampler(Context context, SharedPreferences prefs) {
        this.context = context;
        this.prefs = prefs;
        history = PassRateHistory.get(context);
    }

    void start() {
        worker.execute(this::poll);
    }

    void stop() {
        worker.shutdownNow();
    }

    private void poll() {
        if (worker.isShutdown()) return;
        long delay = INTERVAL;
        try {
            if (BoardConfig.DEMO) {
                save(BoardConfig.DEMO_RATE);
            } else fetch();
        } catch (Exception error) {
            if (worker.isShutdown()) return;
            if (error instanceof Backoff) delay = ((Backoff) error).seconds;
            history.record(System.currentTimeMillis(), null);
            prefs.edit().putBoolean(FAILED, true).apply();
            Log.w("RateSampler", "Refresh failed; retry in " + delay + "s");
        }
        StockWidget.updateAll(context);
        try {
            worker.schedule(this::poll, delay, TimeUnit.SECONDS);
        } catch (RejectedExecutionException stopped) {
            // Stop raced with a completed request.
        }
    }

    private static final class Backoff extends IOException {
        final long seconds;
        Backoff(long seconds) { this.seconds = seconds; }
    }

    private void fetch() throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(BoardConfig.RATE_URL).openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            if (code == 429 || code == 503) throw new Backoff(Math.max(60, connection.getHeaderFieldInt("Retry-After", 0)));
            if (code != 200) throw new IOException("HTTP " + code);

            JSONObject response;
            try (InputStream input = connection.getInputStream();
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (bytes.size() + count > 262144) throw new IOException("Response too large");
                    bytes.write(buffer, 0, count);
                }
                response = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            }
            if (response.getInt("code") != 0) throw new IOException("Unsuccessful response");
            Object value = response.getJSONObject("data").get("passRate");
            if (!(value instanceof Number)) throw new IOException("Missing numeric pass rate");
            double rate = ((Number) value).doubleValue();
            if (!Double.isFinite(rate) || rate < 0 || rate > 100) throw new IOException("Invalid pass rate");
            save(rate);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void save(double rate) {
        if (worker.isShutdown()) return;
        long checkedAt = System.currentTimeMillis();
        history.record(checkedAt, rate);
        prefs.edit().putFloat(VALUE, (float) rate).putLong(UPDATED, checkedAt)
                .putBoolean(FAILED, false).apply();
    }
}

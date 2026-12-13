package dev.watchboard.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class StockWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        if (ids.length != 0) manager.updateAppWidget(ids, views(context));
    }

    static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, StockWidget.class));
        if (ids.length != 0) {
            try {
                manager.updateAppWidget(ids, views(context));
            } catch (RuntimeException error) {
                Log.w("WatchboardWidget", "Widget refresh failed", error);
            }
        }
    }

    private static RemoteViews views(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.stock_widget);
        views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        SharedPreferences prefs = context.getSharedPreferences("monitor", Context.MODE_PRIVATE);
        boolean enabled = prefs.getBoolean("enabled", false);
        String[] latest = prefs.getString("status", "").split(" · ", 2);
        String summary = latest[latest.length - 1];
        long stockTime = prefs.getLong("stock_checked_at", 0);
        long rateTime = prefs.getLong(RateSampler.UPDATED, 0);
        boolean stockStale = stockTime > 0 && System.currentTimeMillis() - stockTime > 90_000;
        boolean rateStale = prefs.getBoolean(RateSampler.FAILED, false)
                || (rateTime > 0 && System.currentTimeMillis() - rateTime > 60_000);
        String stock = "正在查库存";
        int stockColor = 0xffced6d0;
        if (!enabled) {
            stock = "点按开启监控";
        } else if (stockStale || summary.startsWith("查询或提醒失败")) {
            stock = "库存暂未更新";
            stockColor = 0xffe5c090;
        } else if (summary.startsWith("缺货")) {
            stock = "等待补货";
        } else if (summary.startsWith("有货")) {
            stock = "商品有货";
            stockColor = 0xffa1d7b4;
        }
        views.setTextViewText(R.id.widget_stock, BoardConfig.DEMO ? "演示 · " + stock : stock);
        views.setTextColor(R.id.widget_stock, stockColor);
        views.setTextViewText(R.id.widget_rate, rateTime == 0 ? "通过率 —" : String.format(Locale.ROOT,
                "通过率 %.1f%%", prefs.getFloat(RateSampler.VALUE, 0)));
        views.setTextColor(R.id.widget_rate, !enabled || rateStale ? 0xffa5b0a8 : 0xfff1f5f2);
        String update = "点按打开监控";
        if (enabled && rateStale) {
            update = "通过率暂未更新";
        } else if (enabled && (stockTime != 0 || rateTime != 0)) {
            SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            update = stockTime == 0 ? "通过率 " + clock.format(new Date(rateTime))
                    : "库存 " + clock.format(new Date(stockTime));
        }
        views.setTextViewText(R.id.widget_update, update);
        return views;
    }
}

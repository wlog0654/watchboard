package dev.watchboard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class WakeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (StockService.RUN_TEST.equals(action) || (StockService.TICK.equals(action)
                && context.getSharedPreferences("monitor", 0).getBoolean("enabled", false))) {
            Intent service = new Intent(context, StockService.class).setAction(action);
            context.startForegroundService(service);
        }
    }
}

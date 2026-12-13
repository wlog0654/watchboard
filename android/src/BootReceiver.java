package dev.watchboard.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!BoardConfig.DEMO && !context.getSharedPreferences("monitor", 0).getBoolean("demo", true)
                && Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && context.getSharedPreferences("monitor", 0).getBoolean("enabled", false)) {
            context.startForegroundService(new Intent(context, StockService.class));
        }
    }
}

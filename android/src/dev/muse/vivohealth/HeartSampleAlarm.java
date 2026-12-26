package dev.muse.vivohealth;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

import java.util.concurrent.TimeUnit;

/**
 * 15-minute heart-rate sampling wake-up, chained one shot at a time.
 * Deliberately separate from the hourly {@link SyncAlarm} upload chain
 * (different request code and receiver): sampling only reads the latest
 * heart value into the local history and never uploads, so it cannot
 * disturb the hourly sync or its next-sync display. Each firing
 * reschedules the next sample first, whatever happens below.
 *
 * Battery: one firing is a single provider query plus a tiny file
 * rewrite — milliseconds of CPU, no network, no wake lock held beyond
 * the broadcast. 96 firings/day is negligible next to the hourly
 * upload's network radio use.
 */
public class HeartSampleAlarm extends BroadcastReceiver {
    private static final int REQUEST_CODE = 1003;
    private static final long INTERVAL_MS = TimeUnit.MINUTES.toMillis(15);

    static void schedule(Context context) {
        AlarmManager alarms =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        PendingIntent pending = PendingIntent.getBroadcast(
                context, REQUEST_CODE,
                new Intent(context, HeartSampleAlarm.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long triggerAt = SystemClock.elapsedRealtime() + INTERVAL_MS;
        boolean exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms();
        if (exact) {
            alarms.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending);
        } else {
            alarms.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        schedule(context); // chain the next sample first
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                new HealthReader(context).sampleHeart();
            } catch (Exception ignored) {
                // A missed sample is just a gap in the curve.
            } finally {
                result.finish();
            }
        }, "muse-health-heart-sample").start();
    }
}

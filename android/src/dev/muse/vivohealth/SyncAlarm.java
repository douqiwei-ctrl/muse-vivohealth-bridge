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
 * Hourly wake-up via AlarmManager, chained one shot at a time.
 * JobScheduler periodic jobs get deferred indefinitely for rarely-opened
 * sideloaded apps on some OEM builds (observed on vivo OriginOS), while
 * allow-while-idle alarms still fire. Exact when the user granted the
 * exact-alarm permission, inexact otherwise; either is fine for hourly
 * health summaries. Each firing reschedules the next hour.
 */
public class SyncAlarm extends BroadcastReceiver {
    private static final int REQUEST_CODE = 1002;
    private static final long INTERVAL_MS = TimeUnit.HOURS.toMillis(1);

    static void schedule(Context context) {
        AlarmManager alarms =
                (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        PendingIntent pending = PendingIntent.getBroadcast(
                context, REQUEST_CODE,
                new Intent(context, SyncAlarm.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        long triggerAt = SystemClock.elapsedRealtime() + INTERVAL_MS;
        // Wall-clock estimate for the UI's "next sync" line. Inexact
        // alarms may fire later; the UI labels it as expected time.
        new SettingsStore(context)
                .setNextAlarmMs(System.currentTimeMillis() + INTERVAL_MS);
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
        schedule(context); // chain the next hour first, whatever happens below
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                new Uploader(context).syncNow();
            } finally {
                result.finish();
            }
        }, "muse-health-alarm-sync").start();
    }
}

package dev.muse.vivohealth;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Re-asserts the periodic job after reboot (persisted jobs should survive anyway). */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            SyncJobService.schedule(context);
            SyncAlarm.schedule(context);
            HeartSampleAlarm.schedule(context);
        }
    }
}

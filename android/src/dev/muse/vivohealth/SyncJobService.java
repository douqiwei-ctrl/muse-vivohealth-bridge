package dev.muse.vivohealth;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.TimeUnit;

/**
 * Periodic background sync via JobScheduler (framework API, no AndroidX).
 * Android 16/17 notes: periodic jobs have a 15-minute minimum period and are
 * inexact/batched by the system; quota and standby buckets can defer them.
 * We ask for 1h with a network constraint and persisted=true (survives
 * reboot, needs RECEIVE_BOOT_COMPLETED). No exact timing is promised —
 * health summaries are fine with hourly, possibly delayed, delivery.
 */
public class SyncJobService extends JobService {
    private static final int JOB_ID = 1001;
    private volatile Thread worker;

    static void schedule(Context context) {
        JobScheduler scheduler =
                (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID,
                new ComponentName(context, SyncJobService.class))
                .setPeriodic(TimeUnit.HOURS.toMillis(1), TimeUnit.MINUTES.toMillis(15))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build();
        scheduler.schedule(job);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        worker = new Thread(() -> {
            new Uploader(this).syncNow();
            jobFinished(params, false);
        }, "muse-health-sync");
        worker.start();
        return true; // work continues on the worker thread
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread t = worker;
        if (t != null) t.interrupt();
        return true; // reschedule if stopped by the system
    }
}

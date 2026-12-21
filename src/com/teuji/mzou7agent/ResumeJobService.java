package com.teuji.mzou7agent;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Intent;
import android.os.Build;

/**
 * v14 persisted JobScheduler wake-up (framework equivalent used
 * instead of WorkManager, which the manual no-Gradle build cannot
 * bundle). Tries to start the foreground service to resume the
 * durable queue; if Android blocks the background start, posts a
 * tap-to-resume notification. Never claims work ran when it did not.
 */
public class ResumeJobService extends JobService {

    @Override
    public boolean onStartJob(JobParameters params) {
        if (StopLock.isLocked(this)) return false; // v18 final stop
        try {
            if (WorkStore.hasActiveWork(this)
                    && !FloatingService.isRunning()) {
                Intent svc = new Intent(this, FloatingService.class);
                svc.setAction("mzou7.RESUME_WORK");
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
            } else if (WorkStore.hasActiveWork(this)) {
                Intent svc = new Intent(this, FloatingService.class);
                svc.setAction("mzou7.RESUME_WORK");
                startService(svc);
            }
        } catch (Exception e) {
            WorkScheduler.notifyResume(this);
        }
        // Keep a future wake-up while work remains.
        if (WorkStore.hasActiveWork(this)) {
            WorkScheduler.schedule(this, 300000);
        }
        return false;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return WorkStore.hasActiveWork(this);
    }
}

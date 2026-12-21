package com.teuji.mzou7agent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * v14: after reboot or app update, reschedule the durable work
 * queue and try to resume it. Android restricts foreground-service
 * starts from boot on newer versions, so if the direct start is
 * blocked we post a resume notification instead of pretending.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !"android.intent.action.MY_PACKAGE_REPLACED"
                        .equals(action)) {
            return;
        }
        WorkStore.load(context); // migrate legacy request if any
        AssistantActions.rescheduleStored(context);
        WorkScheduler.schedule(context, 30000);
        // Wake-name listener comes back after reboot/update too.
        WakeListenerService.start(context);
        // v18 final stop survives reboot: never auto-resume.
        if (StopLock.isLocked(context)) return;
        if (!WorkStore.hasActiveWork(context)) return;
        try {
            Intent svc = new Intent(context, FloatingService.class);
            svc.setAction("mzou7.RESUME_WORK");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
        } catch (Exception e) {
            // Background FGS start blocked: honest tap-to-resume.
            WorkScheduler.notifyResume(context);
        }
    }
}

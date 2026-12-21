package com.teuji.mzou7agent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;

/**
 * v14 persistence without androidx/WorkManager (manual build has
 * no libraries): framework JobScheduler (persisted across reboot)
 * + BootReceiver + foreground service + battery-exemption request.
 * Honest limit: Android/battery/force-stop can still stop the
 * work; the durable queue resumes it when the app/service returns.
 */
final class WorkScheduler {

    static final int JOB_ID = 1407;
    static final int NOTIF_ID = 1408;
    static final int DONE_NOTIF_ID = 1410;

    private WorkScheduler() {}

    /** Schedules a persisted wake-up to resume queued work. */
    static void schedule(Context ctx, long delayMs) {
        if (StopLock.isLocked(ctx)) return; // v18 final stop
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(
                    Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName comp = new ComponentName(ctx,
                    ResumeJobService.class);
            JobInfo.Builder b = new JobInfo.Builder(JOB_ID, comp)
                    .setPersisted(true)
                    .setMinimumLatency(Math.max(1000, delayMs))
                    .setOverrideDeadline(Math.max(60000, delayMs + 900000))
                    .setBackoffCriteria(30000,
                            JobInfo.BACKOFF_POLICY_EXPONENTIAL);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                b.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
            }
            js.schedule(b.build());
        } catch (Exception ignored) {
            // Scheduling is best-effort; the queue itself is durable.
        }
    }

    static boolean ignoringBatteryOptimizations(Context ctx) {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(
                    Context.POWER_SERVICE);
            return pm != null && pm.isIgnoringBatteryOptimizations(
                    ctx.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    /** Notification with a real resume tap when FGS start is blocked. */
    static void notifyResume(Context ctx) {
        if (StopLock.isLocked(ctx)) return; // v18 final stop
        try {
            WorkEngine.Job job = WorkStore.resumeCandidate(ctx);
            if (job == null || !job.isActive()) return;
            String channelId = "mzou7_work";
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        channelId, "MZOU/7 AI — الشغل",
                        NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("استئناف الشغل المحفوظ");
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(ctx, MainActivity.class);
            open.putExtra("resume_work", true);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 1408,
                    open, PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? new Notification.Builder(ctx, channelId)
                            : new Notification.Builder(ctx);
            b.setContentTitle("MZOU/7 AI — عندك شغل محفوظ")
                    .setContentText(job.describeAr()
                            + " — اضغط وبكمل من نفس النقطة.")
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(job.describeAr()
                                    + "\nاضغط وبكمل من نفس الأداة "
                                    + "ونفس الخطوة."))
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(NOTIF_ID, b.build());
        } catch (Exception ignored) {
        }
    }

    /** Completion/failure notice: text twin of the spoken report. */
    static void notifyDone(Context ctx, String title, String text,
                           boolean success) {
        try {
            String channelId = "mzou7_done";
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        channelId, "MZOU/7 AI — إخبار بالإنجاز",
                        NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("إخبارك عند انتهاء مهمة أو فشلها");
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, 1410,
                    open, PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? new Notification.Builder(ctx, channelId)
                            : new Notification.Builder(ctx);
            String shown = text == null ? "" : text.trim();
            b.setContentTitle(title)
                    .setContentText(shown)
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(shown))
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(DONE_NOTIF_ID, b.build());
        } catch (Exception ignored) {
        }
    }
}

package com.teuji.mzou7agent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/** v24 real phone notifications per type, each toggleable. */
final class AppNotify {

    static final String TASK = "task";
    static final String REMINDER = "reminder";
    static final String PRICE = "price";
    static final String REPLY = "reply";
    static final String WAKE = "wake";
    static final String UPDATE = "update";
    static final String[] TYPES = {TASK, REMINDER, PRICE, REPLY, WAKE, UPDATE};
    static final String[] LABELS_AR = {
            "انتهاء مهمة", "تذكير ومنبه", "تنبيه سعر",
            "رد جاهز", "نداء الاسم", "تحديث التطبيق"};

    private AppNotify() {}

    static boolean enabled(Context ctx, String type) {
        return ctx.getSharedPreferences("mzou7_notify",
                Context.MODE_PRIVATE)
                .getBoolean(type, true);
    }

    static void setEnabled(Context ctx, String type, boolean on) {
        ctx.getSharedPreferences("mzou7_notify",
                Context.MODE_PRIVATE).edit()
                .putBoolean(type, on).apply();
    }

    static void notify(Context ctx, String type, String title,
                       String body, String openTarget) {
        if (ctx == null || !enabled(ctx, type)) return;
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(
                            Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String channelId = "mzou7_" + type;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        channelId, "MZOU/7 AI — " + labelAr(type),
                        NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(ctx, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            open.putExtra("open_target",
                    openTarget == null ? "chat" : openTarget);
            int id = 2000 + Math.abs((type + title).hashCode()
                    % 500);
            PendingIntent pi = PendingIntent.getActivity(
                    ctx, id, open,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b =
                    Build.VERSION.SDK_INT
                            >= Build.VERSION_CODES.O
                            ? new Notification.Builder(ctx, channelId)
                            : new Notification.Builder(ctx);
            b.setContentTitle(title)
                    .setContentText(body)
                    .setStyle(new Notification.BigTextStyle()
                            .bigText(body))
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .setDefaults(Notification.DEFAULT_ALL);
            nm.notify(id, b.build());
        } catch (Exception ignored) {
        }
    }

    static String labelAr(String type) {
        for (int i = 0; i < TYPES.length; i++) {
            if (TYPES[i].equals(type)) return LABELS_AR[i];
        }
        return type;
    }
}

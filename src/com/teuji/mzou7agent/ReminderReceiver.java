package com.teuji.mzou7agent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Fires a stored reminder: notification + log line if service runs. */
public class ReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        int id = intent == null ? 0
                : intent.getIntExtra("reminder_id", 0);
        String text = intent == null ? ""
                : intent.getStringExtra("reminder_text");
        if (text == null || text.trim().isEmpty()) {
            text = "تذكيرك وصل";
        }
        AssistantActions.removeStoredReminder(context, id);
        AppNotify.notify(context, AppNotify.REMINDER,
                AssistantPersona.name(context) + " — تذكير",
                text, "chat");
        FloatingService.appendExternalLog("🔔 تذكير: " + text);
    }
}

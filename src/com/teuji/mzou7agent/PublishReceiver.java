package com.teuji.mzou7agent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * v27 scheduled publish fires: hand the prepared licensed/own
 * file to the linked target app and report honestly.
 */
public class PublishReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        int id = intent == null ? 0
                : intent.getIntExtra("publish_id", 0);
        String result = ContentAndroid.publishNow(context, id);
        AppNotify.notify(context, AppNotify.TASK,
                "MZOU/7 AI — نشر مجدول", result, "chat");
        FloatingService.appendExternalLog("📤 " + result);
    }
}

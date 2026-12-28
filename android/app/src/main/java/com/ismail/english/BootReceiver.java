package com.ismail.english;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart or an app update: put the reminders and the daily check back. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (action == null) {
            return;
        }
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            Reminders.scheduleNext(context);
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
                reopen(context);
            }
        }
    }

    /**
     * After an update: open the new version. Android 10 and up usually blocks
     * opening a screen from the background, so a notification is posted too;
     * one tap on it opens the app.
     */
    private static void reopen(Context context) {
        Notify.post(context, Notify.ID_UPDATE, Notify.CH_UPDATES,
                "التحديث اتثبّت ✓", "دوس هنا عشان تفتح English Daily وتشوف الجديد.");
        try {
            Intent open = new Intent(context, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(open);
        } catch (Exception ignored) {
            // blocked: the notification is there
        }
    }
}

package com.ismail.english;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/**
 * The app's notifications: two channels, all of them local (nothing is pushed
 * from a server). Reminders and the "new version" notice both open the app when
 * tapped.
 */
public final class Notify {

    public static final String CH_REMINDERS = "eng_reminders";
    public static final String CH_UPDATES = "eng_updates";

    public static final int ID_REMINDER = 2001;
    public static final int ID_UPDATE = 2002;
    public static final int ID_TEST = 2003;

    private Notify() {
    }

    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel reminders = new NotificationChannel(
                CH_REMINDERS, "تذكيرات English Daily", NotificationManager.IMPORTANCE_DEFAULT);
        reminders.setDescription("تذكير بالكلمات والمراجعة على مدار اليوم");
        nm.createNotificationChannel(reminders);

        NotificationChannel updates = new NotificationChannel(
                CH_UPDATES, "تحديثات English Daily", NotificationManager.IMPORTANCE_DEFAULT);
        updates.setDescription("خبر لما تنزل نسخة جديدة من التطبيق");
        nm.createNotificationChannel(updates);
    }

    /** True when the app is allowed to post notifications right now. */
    public static boolean allowed(Context context) {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(context, "android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    public static void post(Context context, int id, String channel, String title, String text) {
        if (!allowed(context)) {
            return;
        }
        ensureChannels(context);

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent tap = PendingIntent.getActivity(context, id, open, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(tap);

        try {
            NotificationManagerCompat.from(context).notify(id, builder.build());
        } catch (SecurityException ignored) {
            // permission was taken away between the check and the post
        }
    }
}

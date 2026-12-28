package com.ismail.english;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires at a reminder slot: posts the reminder, then books the next one. */
public class ReminderReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(final Context context, Intent intent) {
        if (Reminders.enabled(context)) {
            Notify.post(context, Notify.ID_REMINDER, Notify.CH_REMINDERS,
                    "English Daily 📚", Reminders.messageFor(context));
        }
        Reminders.scheduleNext(context);
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Notify.ensureChannels(context);
                    UpdateCheck.run(context);
                } finally {
                    pending.finish();
                }
            }
        }).start();
    }
}

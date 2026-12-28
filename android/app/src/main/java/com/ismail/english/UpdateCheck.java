package com.ismail.english;

import android.content.Context;

import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

/** Registers the once-a-day background check for a new version. */
public final class UpdateCheck {

    private static final String WORK = "eng_update_check";

    /** Where the published version lives: the same file the in-app check reads. */
    public static final String VERSION_URL = "https://ismail7-create.github.io/Ismail/version.json";

    private UpdateCheck() {
    }

    public static void schedule(Context context) {
        try {
            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build();
            PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(UpdateWorker.class, 1, TimeUnit.DAYS)
                    .setConstraints(constraints)
                    .build();
            WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request);
        } catch (Exception ignored) {
            // WorkManager unavailable: the in-app check still works
        }
    }
}

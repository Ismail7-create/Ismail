package com.ismail.english;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Once a day, with the app closed: read the published version.json and post one
 * notification if there is a newer build than the one installed. It notifies
 * once per version, not every day.
 */
public class UpdateWorker extends Worker {

    private static final String KEY_NOTIFIED = "notified_build";

    public UpdateWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        try {
            JSONObject json = new JSONObject(fetch(UpdateCheck.VERSION_URL));
            int remoteBuild = json.optInt("build", 0);
            String remoteVersion = json.optString("version", "");
            int installed = installedVersionCode(context);
            if (remoteBuild <= installed) {
                return Result.success();
            }
            SharedPreferences prefs = Reminders.prefs(context);
            if (prefs.getInt(KEY_NOTIFIED, 0) == remoteBuild) {
                return Result.success();
            }
            Notify.post(context, Notify.ID_UPDATE, Notify.CH_UPDATES,
                    "نسخة جديدة " + remoteVersion + " من English Daily",
                    "افتح التطبيق واضغط «التحميل» عشان تجيبها، وتقدمك هيفضل زي ما هو.");
            prefs.edit().putInt(KEY_NOTIFIED, remoteBuild).apply();
            return Result.success();
        } catch (Exception e) {
            return Result.retry();
        }
    }

    private static int installedVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String fetch(String address) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address + "?t=" + System.currentTimeMillis()).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setRequestProperty("Cache-Control", "no-store");
            connection.setUseCaches(false);
            InputStream in = connection.getInputStream();
            StringBuilder text = new StringBuilder();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                text.append(line);
            }
            reader.close();
            return text.toString();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}

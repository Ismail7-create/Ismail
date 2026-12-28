package com.ismail.english;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Background check for a new version, run from the alarm that drives the
 * reminders. It posts one notification per new build.
 */
public final class UpdateCheck {

    /** Where the published version lives: the same file the in-app check reads. */
    public static final String VERSION_URL = "https://ismail7-create.github.io/Ismail/version.json";

    private static final String KEY_NOTIFIED = "notified_build";

    private UpdateCheck() {
    }

    /** Blocking network call: never call it on the main thread. */
    static void run(Context context) {
        try {
            JSONObject json = new JSONObject(fetch(VERSION_URL));
            int remoteBuild = json.optInt("build", 0);
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            SharedPreferences prefs = Reminders.prefs(context);
            if (remoteBuild <= info.versionCode || prefs.getInt(KEY_NOTIFIED, 0) == remoteBuild) {
                return;
            }
            Notify.post(context, Notify.ID_UPDATE, Notify.CH_UPDATES,
                    "نسخة جديدة " + json.optString("version", "") + " من English Daily",
                    "افتح التطبيق واضغط «تحديث» عشان تنزّلها، وتقدمك هيفضل زي ما هو.");
            prefs.edit().putInt(KEY_NOTIFIED, remoteBuild).apply();
        } catch (Exception ignored) {
            // offline: the next alarm, or opening the app, checks again
        }
    }

    private static String fetch(String address) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address + "?t=" + System.currentTimeMillis()).openConnection();
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(4000);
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

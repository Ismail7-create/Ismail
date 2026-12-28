package com.ismail.mandoub;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * «تحقق من التحديثات» and the in-app update.
 *
 * The app is offline except for this one thing, and only when the rep presses
 * the button: it reads a small version.json, and if there is a newer build it
 * downloads the APK itself and hands it to the phone's installer. The browser
 * is never opened.
 */
final class Updater {

    /** The published build, next to the app's page on GitHub Pages. */
    static final String VERSION_URL =
            "https://ismail7-create.github.io/Ismail/mandoub/version.json";

    interface Progress {
        void onPercent(int pct);
    }

    private Updater() {
    }

    /** Blocking. Returns the parsed version.json. */
    static JSONObject fetchVersion() throws Exception {
        String body = get(VERSION_URL + "?t=" + System.currentTimeMillis(), 5000, 5000);
        return new JSONObject(body);
    }

    /** Blocking. Downloads one file to dir/name and returns it. */
    static File download(String address, File dir, String name, Progress progress) throws Exception {
        if (address == null || !address.trim().toLowerCase(java.util.Locale.US).startsWith("https://")) {
            throw new Exception("bad url");
        }
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("no dir");
        File target = new File(dir, name);
        File part = new File(dir, name + ".part");
        if (part.exists() && !part.delete()) throw new Exception("stale part");
        HttpURLConnection c = null;
        OutputStream out = null;
        try {
            c = (HttpURLConnection) new URL(address.trim()).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept", "application/octet-stream");
            c.setRequestProperty("User-Agent", "Mandoub/" + "1.2.0");
            c.connect();
            if (c.getResponseCode() != 200) throw new Exception("http " + c.getResponseCode());
            long total = c.getContentLengthLong();
            InputStream in = c.getInputStream();
            out = new FileOutputStream(part);
            byte[] buf = new byte[16384];
            long done = 0;
            int last = -1;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (total > 0 && progress != null) {
                    int pct = (int) (done * 100 / total);
                    if (pct != last) {
                        last = pct;
                        progress.onPercent(pct);
                    }
                }
            }
            out.flush();
            out.close();
            out = null;
            in.close();
            if (target.exists() && !target.delete()) throw new Exception("old file");
            if (!part.renameTo(target)) throw new Exception("rename");
            if (target.length() < 100000) {
                target.delete();
                throw new Exception("short file");
            }
            return target;
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
            if (c != null) c.disconnect();
            if (part.exists() && (!target.exists() || target.length() < 100000)) part.delete();
        }
    }

    private static String get(String address, int connectMs, int readMs) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(address).openConnection();
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestProperty("Cache-Control", "no-store");
            c.setUseCaches(false);
            InputStream in = c.getInputStream();
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            return sb.toString();
        } finally {
            if (c != null) c.disconnect();
        }
    }
}

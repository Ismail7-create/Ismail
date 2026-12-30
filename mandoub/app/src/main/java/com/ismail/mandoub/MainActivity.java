package com.ismail.mandoub;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.pm.PackageInfo;
import android.provider.Settings;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.content.ContentValues;
import android.hardware.fingerprint.FingerprintManager;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.exifinterface.media.ExifInterface;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Random;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * «المندوب» — حساب اليومية للمندوب.
 *
 * The whole interface (index.html, app.css, app.js) is bundled inside the APK's
 * assets and served to the WebView from a local https origin
 * (appassets.androidplatform.net) instead of a file:// URL, so that
 * localStorage behaves like it does on a normal web page and keeps working
 * after the phone restarts. Nothing is ever fetched from the network: the app
 * declares no permissions at all, and the asset loader answers every request
 * from inside the APK.
 *
 * A photo attached to an order is taken by the phone's own camera app or picked
 * from the gallery, through a plain Intent. That needs no CAMERA permission and
 * no storage permission: the camera writes one temporary file through a
 * FileProvider, and the gallery hands back a read-only URI. The photo is then
 * shrunk (longest side 1600 px, JPEG 80) into the app's private files folder
 * and served to the page from there.
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/assets/index.html";
    private static final String BG = "#F3F6F8";
    private static final String BAR = "#FFFFFF";

    /** Longest side of a stored photo, in pixels. */
    private static final int MAX_SIDE = 1600;
    /** JPEG quality of a stored photo. */
    private static final int JPEG_QUALITY = 80;

    private static final int REQ_CAMERA = 4101;
    private static final int REQ_GALLERY = 4102;
    private static final int REQ_CROP = 4103;

    /**
     * Asks the page what the back button should do. It answers 1 when it closed
     * something (a sheet, or went back to «اليوم») and 0 when there is nothing
     * left to close, and then the app itself closes.
     */
    private static final String BACK_JS =
            "(function(){try{return (window.__onBack&&window.__onBack())?1:0;}catch(e){return 0;}})()";

    private WebView web;
    private File photoDir;
    private File cameraDir;
    private File cameraTmp;
    private Uri cameraUri;
    private File cropTmp;
    private String pendingToken;

    /**
     * Reading a strip is a second of work: it runs on its own thread so the
     * page never freezes, and one at a time, because Tesseract is not
     * re-entrant.
     */
    private final ExecutorService ocrThread = Executors.newSingleThreadExecutor();

    /** The update check and the download run here, never on the page's thread. */
    private final ExecutorService netThread = Executors.newSingleThreadExecutor();
    private static final String APK_MIME = "application/vnd.android.package-archive";
    private File updateFile;
    private boolean installPending;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        photoDir = new File(getFilesDir(), "photos");
        if (!photoDir.isDirectory()) photoDir.mkdirs();
        cameraDir = new File(getCacheDir(), "camera");
        if (!cameraDir.isDirectory()) cameraDir.mkdirs();
        sweepCameraCache();
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor(BG));
        w.setNavigationBarColor(Color.parseColor(BAR));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        buildWebView(savedInstanceState);
        resumeUpdateIfAny();
    }

    /** Leftovers from a photo that was taken but never kept. */
    private void sweepCameraCache() {
        File[] old = cameraDir.listFiles();
        if (old == null) return;
        long cutoff = System.currentTimeMillis() - 3600_000L;
        for (File f : old) {
            if (f.isFile() && f.lastModified() < cutoff) f.delete();
        }
    }

    private void buildWebView(Bundle savedInstanceState) {
        final WebView view = new WebView(this);
        web = view;
        view.setBackgroundColor(Color.parseColor(BG));
        view.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = view.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        // Only needed for the file:// fallback below; the page itself is served
        // from the asset loader above.
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setGeolocationEnabled(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        // Every asset comes from the APK; a cached copy would only risk serving
        // an older interface after an update.
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                // The order photos live in the app's files folder and are handed
                // to the page from the same origin as the interface, so <img>
                // and the full-size view work exactly like on a web page.
                .addPathHandler("/photos/", new PhotosHandler())
                .build();

        bridge = new PhotoBridge();
        view.addJavascriptInterface(bridge, "MandoubNative");

        view.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                // Nothing leaves the app: there are no outside links in it.
                return true;
            }

            private boolean fellBack = false;

            /**
             * If the local https origin cannot be served (an unusual WebView build,
             * or a device that refuses https without the INTERNET permission), load
             * the very same files straight from the APK instead. Both paths carry
             * the same interface; only the storage origin differs.
             */
            private void fallback(WebView v) {
                if (fellBack) return;
                fellBack = true;
                v.loadUrl("file:///android_asset/index.html");
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) fallback(v);
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView v, int errorCode, String description, String failingUrl) {
                if (failingUrl != null && failingUrl.startsWith("https://" + HOST + "/")) fallback(v);
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                // The WebView's process died (low memory). Rebuild the view; the
                // saved orders are on disk, so nothing is lost.
                ViewGroup parent = (ViewGroup) v.getParent();
                if (parent != null) parent.removeView(v);
                v.destroy();
                if (web == v) {
                    web = null;
                    buildWebView(null);
                }
                return true;
            }
        });

        setContentView(view);
        if (savedInstanceState != null) {
            view.restoreState(savedInstanceState);
        } else {
            view.loadUrl(START_URL);
        }
    }

    /* ==================== photos ==================== */

    /** Serves /photos/<name>.jpg out of the app's private files folder. */
    private class PhotosHandler implements WebViewAssetLoader.PathHandler {
        @Override
        public WebResourceResponse handle(String path) {
            try {
                String name = path;
                int q = name.indexOf('?');
                if (q >= 0) name = name.substring(0, q);
                name = Uri.decode(name);
                if (!isPhotoName(name)) return notFound();
                File f = new File(photoDir, name);
                if (!f.isFile()) return notFound();
                WebResourceResponse r = new WebResourceResponse("image/jpeg", null, new FileInputStream(f));
                r.setStatusCodeAndReasonPhrase(200, "OK");
                return r;
            } catch (Exception e) {
                return notFound();
            }
        }

        private WebResourceResponse notFound() {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                    new java.util.HashMap<String, String>(), null);
        }
    }

    /** A name this app made up: no slashes, no surprises. */
    private static boolean isPhotoName(String name) {
        if (name == null) return false;
        if (!name.endsWith(".jpg")) return false;
        if (name.length() < 5 || name.length() > 60) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    /**
     * What the page can call: window.MandoubNative
     *
     *   photoDirUrl()      where the photo files live, for the file:// fallback
     *   listPhotos()       JSON array of the photo names on this phone
     *   pick(kind, token)  kind is "camera" or "gallery"; the answer comes back
     *                      in window.MandoubPhoto.onResult(token, name, error)
     *   deletePhoto(name)  removes one photo file
     */
    private class PhotoBridge {

        @JavascriptInterface
        public String photoDirUrl() {
            return "file://" + photoDir.getAbsolutePath() + "/";
        }

        @JavascriptInterface
        public String listPhotos() {
            StringBuilder sb = new StringBuilder("[");
            File[] files = photoDir.listFiles();
            if (files != null) {
                boolean first = true;
                for (File f : files) {
                    String n = f.getName();
                    if (!f.isFile() || !isPhotoName(n)) continue;
                    if (!first) sb.append(',');
                    sb.append(JSONObject.quote(n));
                    first = false;
                }
            }
            return sb.append(']').toString();
        }

        @JavascriptInterface
        public void pick(final String kind, final String token) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startPick(kind, token);
                }
            });
        }

        @JavascriptInterface
        public void deletePhoto(final String name) {
            if (!isPhotoName(name)) return;
            File f = new File(photoDir, name);
            if (f.isFile()) f.delete();
        }

        /**
         * Reads one stored photo and answers in
         * window.MandoubPhoto.onOcr(token, json). All of it is on the phone:
         * the two language models are inside the APK.
         */
        @JavascriptInterface
        public void ocr(final String name, final String token) {
            if (!isPhotoName(name)) {
                jsOcr(token, "{\"ok\":false,\"error\":\"badname\"}");
                return;
            }
            final File file = new File(photoDir, name);
            if (!file.isFile()) {
                jsOcr(token, "{\"ok\":false,\"error\":\"nophoto\"}");
                return;
            }
            ocrThread.execute(new Runnable() {
                @Override
                public void run() {
                    String json;
                    try {
                        Ocr.ensureModels(MainActivity.this);
                        json = Ocr.read(file).toString();
                    } catch (Throwable t) {
                        json = "{\"ok\":false,\"error\":\"read\"}";
                    }
                    jsOcr(token, json);
                }
            });
        }

        /**
         * Opens one of the app's own outside links (WhatsApp). The page itself
         * never navigates: only these addresses are allowed through.
         */
        @JavascriptInterface
        public void openLink(final String url) {
            if (url == null) return;
            String u = url.trim();
            if (!(u.startsWith("https://wa.me/") || u.startsWith("https://api.whatsapp.com/")
                    || u.startsWith("https://ismail7-create.github.io/")
                    || u.startsWith("https://github.com/Ismail7-create/"))) {
                return;
            }
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u.trim()));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                    } catch (Exception e) {
                        Toast.makeText(MainActivity.this, "مفيش تطبيق يفتح اللينك ده",
                                Toast.LENGTH_LONG).show();
                    }
                }
            });
        }

        /** Is there a newer build? Answers in window.MandoubUpdate.onCheck(json). */
        /** The phone's own light/dark setting, so the first run follows it. */
        @JavascriptInterface
        public String systemTheme() {
            int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return mode == Configuration.UI_MODE_NIGHT_YES ? "dark" : "light";
        }

        /** Keep the status and navigation bars in step with the page. */
        @JavascriptInterface
        public void setTheme(final String mode) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    boolean dark = "dark".equals(mode);
                    String bg = dark ? "#0E1519" : BG;
                    Window win = getWindow();
                    win.setStatusBarColor(Color.parseColor(bg));
                    win.setNavigationBarColor(Color.parseColor(dark ? "#0E1519" : BAR));
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        int flags = win.getDecorView().getSystemUiVisibility();
                        if (dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                        else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                        win.getDecorView().setSystemUiVisibility(flags);
                    }
                    if (web != null) web.setBackgroundColor(Color.parseColor(bg));
                }
            });
        }

        @JavascriptInterface
        public void checkUpdate() {
            netThread.execute(new Runnable() {
                @Override
                public void run() {
                    String json;
                    try {
                        JSONObject remote = Updater.fetchVersion();
                        int mine = 0;
                        try {
                            PackageInfo pi = getPackageManager()
                                    .getPackageInfo(getPackageName(), 0);
                            mine = pi.versionCode;
                        } catch (Exception ignored) {
                        }
                        int build = remote.optInt("build", remote.optInt("versionCode", 0));
                        org.json.JSONArray items = remote.optJSONArray("items");
                        json = new JSONObject()
                                .put("items", items == null ? new org.json.JSONArray() : items)
                                .put("ok", true)
                                .put("version", remote.optString("version", ""))
                                .put("build", build)
                                .put("current", mine)
                                .put("newer", build > mine)
                                .put("apk", remote.optString("apk", ""))
                                .put("notes", remote.optString("notes", ""))
                                .toString();
                    } catch (Throwable t) {
                        json = "{\"ok\":false,\"error\":\"net\"}";
                    }
                    jsUpdate("onCheck", json);
                }
            });
        }

        /** Downloads the new APK and hands it to the phone's installer. */
        @JavascriptInterface
        public void startUpdate(final String url, final String version) {
            getSharedPreferences("mandoub", MODE_PRIVATE).edit()
                    .putString("pendingUpdate", (url == null ? "" : url) + "|"
                            + (version == null ? "" : version)).apply();
            netThread.execute(new Runnable() {
                @Override
                public void run() {
                    File dir = new File(getCacheDir(), "updates");
                    String name = "Mandoub-" + (version == null || version.trim().isEmpty()
                            ? "update" : version.trim()) + ".apk";
                    try {
                        updateFile = Updater.download(url, dir, name, new Updater.Progress() {
                            @Override
                            public void onPercent(int pct) {
                                jsUpdate("onProgress", String.valueOf(pct));
                            }
                        });
                        getSharedPreferences("mandoub", MODE_PRIVATE).edit()
                                .remove("pendingUpdate").apply();
                        jsUpdate("onReady", "{}");
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                installUpdate();
                            }
                        });
                    } catch (Throwable t) {
                        getSharedPreferences("mandoub", MODE_PRIVATE).edit()
                                .remove("pendingUpdate").apply();
                        jsUpdate("onFailed", JSONObject.quote("التنزيل وقف. اتأكد من النت وجرّب تاني."));
                    }
                }
            });
        }

        /** Tries the install again, after the rep allowed it in the settings. */
        @JavascriptInterface
        public void installUpdate() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    MainActivity.this.installUpdate();
                }
            });
        }

        /* ---------------- export, backup, lock ---------------- */

        /**
         * Writes the export file and hands it to the phone's share sheet, so
         * the rep can send it to his manager on WhatsApp or keep it.
         * Answers in window.MandoubExport.onResult(ok, message).
         */
        @JavascriptInterface
        public void saveFile(final String name, final String content) {
            final String safe = safeFileName(name);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        File dir = new File(getCacheDir(), "exports");
                        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("mkdir");
                        File f = new File(dir, safe);
                        OutputStream out = new FileOutputStream(f);
                        try {
                            out.write(content.getBytes("UTF-8"));
                        } finally {
                            out.close();
                        }
                        Uri uri = FileProvider.getUriForFile(MainActivity.this,
                                getPackageName() + ".photofiles", f);
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType(safe.endsWith(".csv") ? "text/csv" : "text/plain");
                        i.putExtra(Intent.EXTRA_STREAM, uri);
                        i.putExtra(Intent.EXTRA_SUBJECT, safe);
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(i, "ابعت الملف"));
                        jsExport("onResult", "{\"ok\":true}");
                    } catch (Throwable t) {
                        jsExport("onResult", "{\"ok\":false,\"error\":\"write\"}");
                    }
                }
            });
        }

        /**
         * The weekly automatic copy: written quietly into the phone's
         * Downloads folder, no share sheet. Answers with the saved path.
         */
        @JavascriptInterface
        public void saveBackup(final String name, final String content) {
            final String safe = safeFileName(name);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    String path = "";
                    try {
                        byte[] bytes = content.getBytes("UTF-8");
                        if (Build.VERSION.SDK_INT >= 29) {
                            ContentValues v = new ContentValues();
                            v.put(MediaStore.Downloads.DISPLAY_NAME, safe);
                            v.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
                            v.put(MediaStore.Downloads.IS_PENDING, 1);
                            Uri uri = getContentResolver()
                                    .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                            if (uri == null) throw new Exception("insert");
                            OutputStream out = getContentResolver().openOutputStream(uri);
                            if (out == null) throw new Exception("open");
                            try {
                                out.write(bytes);
                            } finally {
                                out.close();
                            }
                            v.clear();
                            v.put(MediaStore.Downloads.IS_PENDING, 0);
                            getContentResolver().update(uri, v, null, null);
                            path = "Downloads/" + safe;
                        } else {
                            File dir = new File(getExternalFilesDir(null), "backups");
                            if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("mkdir");
                            File f = new File(dir, safe);
                            OutputStream out = new FileOutputStream(f);
                            try {
                                out.write(bytes);
                            } finally {
                                out.close();
                            }
                            path = f.getAbsolutePath();
                        }
                    } catch (Throwable t) {
                        path = "";
                    }
                    jsExport("onBackup", JSONObject.quote(path));
                }
            });
        }

        @JavascriptInterface
        public boolean hasFingerprint() {
            try {
                if (Build.VERSION.SDK_INT < 23) return false;
                FingerprintManager fm = (FingerprintManager)
                        getSystemService(FINGERPRINT_SERVICE);
                return fm != null && fm.isHardwareDetected() && fm.hasEnrolledFingerprints();
            } catch (Throwable t) {
                return false;
            }
        }

        /** The phone's own fingerprint prompt; answers in MandoubLock.onFingerprint. */
        @JavascriptInterface
        public void askFingerprint() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        FingerprintManager fm = (FingerprintManager)
                                getSystemService(FINGERPRINT_SERVICE);
                        if (fm == null || !fm.isHardwareDetected() || !fm.hasEnrolledFingerprints()) {
                            jsLock(false);
                            return;
                        }
                        fingerprintSignal = new CancellationSignal();
                        fm.authenticate(null, fingerprintSignal, 0,
                                new FingerprintManager.AuthenticationCallback() {
                                    @Override
                                    public void onAuthenticationSucceeded(
                                            FingerprintManager.AuthenticationResult result) {
                                        jsLock(true);
                                    }

                                    @Override
                                    public void onAuthenticationError(int code, CharSequence msg) {
                                        jsLock(false);
                                    }
                                }, new Handler(Looper.getMainLooper()));
                    } catch (Throwable t) {
                        jsLock(false);
                    }
                }
            });
        }
    }

    private CancellationSignal fingerprintSignal;
    private PhotoBridge bridge;

    /** A file name the phone's storage accepts, from a name the page made. */
    private static String safeFileName(String name) {
        String n = name == null ? "" : name.trim();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length() && sb.length() < 80; i++) {
            char c = n.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_') sb.append(c);
            else if (c == ' ') sb.append('-');
        }
        String out = sb.toString();
        if (out.isEmpty()) out = "mandoub.csv";
        if (out.indexOf('.') < 0) out = out + ".csv";
        return out;
    }

    private void jsExport(String fn, String arg) {
        final String js = "window.MandoubExport && window.MandoubExport." + fn + "(" + arg + ");";
        runJs(js);
    }

    private void jsLock(final boolean ok) {
        final String js = "window.MandoubLock && window.MandoubLock.onFingerprint(" + ok + ");";
        runJs(js);
    }

    private void runJs(final String js) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (web != null) web.evaluateJavascript(js, null);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** A download that was running when the app was closed starts again. */
    private void resumeUpdateIfAny() {
        try {
            final String pending = getSharedPreferences("mandoub", MODE_PRIVATE)
                    .getString("pendingUpdate", "");
            if (pending == null || pending.indexOf('|') < 0) return;
            final String url = pending.substring(0, pending.indexOf('|'));
            final String version = pending.substring(pending.indexOf('|') + 1);
            if (url.isEmpty()) return;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        bridge.startUpdate(url, version);
                    } catch (Throwable ignored) {
                    }
                }
            }, 2500);
        } catch (Throwable ignored) {
        }
    }

    private void startPick(String kind, String token) {
        if (pendingToken != null) {
            // One photo at a time; the page only asks again after an answer.
            return;
        }
        pendingToken = token;
        if ("camera".equals(kind)) {
            if (!startCamera()) {
                pendingToken = null;
                jsResult(token, null, "nocamera");
            }
        } else {
            if (!startGallery()) {
                pendingToken = null;
                jsResult(token, null, "nogallery");
            }
        }
    }

    private boolean startCamera() {
        try {
            cameraTmp = new File(cameraDir, "cap-" + System.currentTimeMillis() + ".jpg");
            cameraUri = FileProvider.getUriForFile(this, getPackageName() + ".photofiles", cameraTmp);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, cameraUri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // Some camera apps check the grant per activity instead of taking
            // the intent flag.
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(i, 0)) {
                if (ri.activityInfo == null) continue;
                grantUriPermission(ri.activityInfo.packageName, cameraUri,
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            startActivityForResult(i, REQ_CAMERA);
            return true;
        } catch (ActivityNotFoundException e) {
            cameraTmp = null;
            cameraUri = null;
            return false;
        } catch (Exception e) {
            cameraTmp = null;
            cameraUri = null;
            return false;
        }
    }

    private boolean startGallery() {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 33) {
                // The system photo picker: no permission, and it cannot see
                // anything the rep did not pick.
                i = new Intent(MediaStore.ACTION_PICK_IMAGES);
                i.setType("image/*");
            } else {
                i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/*");
            }
            startActivityForResult(i, REQ_GALLERY);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_CROP) {
            if (cropTmp != null) {
                cropTmp.delete();
                cropTmp = null;
            }
            String token = pendingToken;
            pendingToken = null;
            String name = (resultCode == RESULT_OK && data != null)
                    ? data.getStringExtra(CropActivity.EXTRA_NAME) : null;
            jsResult(token, name, name == null ? "cancel" : null);
            return;
        }
        if (requestCode != REQ_CAMERA && requestCode != REQ_GALLERY) return;

        final File tmp = cameraTmp;
        final Uri outUri = cameraUri;
        cameraTmp = null;
        cameraUri = null;

        Uri src = requestCode == REQ_CAMERA ? outUri : (data != null ? data.getData() : null);
        if (resultCode != RESULT_OK || src == null) {
            if (tmp != null) tmp.delete();
            String token = pendingToken;
            pendingToken = null;
            jsResult(token, null, "cancel");
            return;
        }

        // Whatever was taken or picked goes through «قصّ الصورة» first: the rep
        // drags the band onto one customer line and only that strip is kept.
        if (tmp != null) cropTmp = tmp;
        try {
            Intent i = new Intent(this, CropActivity.class);
            i.setData(src);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_CROP);
        } catch (Exception e) {
            if (cropTmp != null) {
                cropTmp.delete();
                cropTmp = null;
            }
            String token = pendingToken;
            pendingToken = null;
            jsResult(token, null, "save");
        }
    }

    /** Hands the downloaded APK to Android's installer (an update over the old one). */
    private void installUpdate() {
        File file = updateFile;
        if (file == null || !file.isFile()) {
            jsUpdate("onFailed", JSONObject.quote("ملف التحديث مش موجود. نزّله تاني."));
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            installPending = true;
            jsUpdate("onNeedPermission", "{}");
            openUnknownSources();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".photofiles", file);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, APK_MIME);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            jsUpdate("onFailed", JSONObject.quote("مش قادر أفتح شاشة التثبيت. اسمح للتطبيق بتثبيت التطبيقات وجرّب تاني."));
        }
    }

    /** The phone's «تثبيت تطبيقات مجهولة» screen for this app. */
    private void openUnknownSources() {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 26) {
                i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                i.setData(Uri.parse("package:" + getPackageName()));
            } else {
                i = new Intent(Settings.ACTION_SECURITY_SETTINGS);
            }
            startActivity(i);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (installPending && updateFile != null
                && getPackageManager().canRequestPackageInstalls()) {
            installPending = false;
            installUpdate();
        }
    }

    private void jsUpdate(String fn, String payload) {
        final WebView v = web;
        if (v == null) return;
        final String js = "window.MandoubUpdate&&window.MandoubUpdate." + fn + "(" + payload + ")";
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    v.evaluateJavascript(js, null);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** Hands the reading back to the page. */
    private void jsOcr(String token, String json) {
        final WebView v = web;
        if (v == null) return;
        final String js = "window.MandoubPhoto&&window.MandoubPhoto.onOcr("
                + JSONObject.quote(token == null ? "" : token) + "," + json + ")";
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    v.evaluateJavascript(js, null);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** Hands the answer back to the page. */
    private void jsResult(String token, String name, String error) {
        WebView v = web;
        if (v == null) return;
        String js = "window.MandoubPhoto&&window.MandoubPhoto.onResult("
                + JSONObject.quote(token == null ? "" : token) + ","
                + (name == null ? "null" : JSONObject.quote(name)) + ","
                + (error == null ? "null" : JSONObject.quote(error)) + ")";
        v.evaluateJavascript(js, null);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        final WebView view = web;
        if (view == null) {
            super.onBackPressed();
            return;
        }
        view.evaluateJavascript(BACK_JS, value -> {
            boolean handled = value != null && value.contains("1");
            if (!handled) finish();
        });
    }

    // The WebView is deliberately not destroyed here: a destroy() right after
    // the last save can drop that save before it reaches the disk. Letting the
    // activity's window go is enough, and the data stays in the app's storage.
}

package com.ismail.english;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * English Daily as a real Android app.
 *
 * The whole site (english.html, dict.json, icons, privacy.html) is bundled in
 * the APK's assets and served to the WebView from a local https origin
 * (appassets.androidplatform.net) so that fetch(), localStorage and the page's
 * own caching behave exactly like they do in a browser.
 *
 * Android's WebView has no speechSynthesis and no webkitSpeechRecognition, so
 * the page talks to Android instead: {@link Bridge} exposes speak/stopSpeak
 * (TextToSpeech) and startListening (SpeechRecognizer). When those are not
 * there (the same page opened in a browser) the page falls back to the browser
 * APIs on its own.
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/assets/english.html";
    private static final int REQ_MIC_SPEECH = 1001;
    private static final int REQ_MIC_RECORD = 1002;
    private static final int REQ_NOTIF = 1003;

    /**
     * Asks the page what the back button should do. It answers 1 when it closed
     * something (a sheet, a popup, or went back to the words tab) and 0 when
     * there is nothing left to close.
     */
    private static final String BACK_JS =
            "(function(){try{return (window.__onBack&&window.__onBack())?1:0;}catch(e){return 0;}})()";

    /** APK download states shared with the page. */
    private static final int UP_IDLE = 0;
    private static final int UP_DOWNLOADING = 1;
    private static final int UP_READY = 2;
    private static final int UP_FAILED = 3;
    private static final String APK_MIME = "application/vnd.android.package-archive";
    /** Last build the user was told about, so one build is announced once. */
    private static final String PREF_NOTIFIED = "notified_build";
    private static final String PREF_UI_STATE = "ui_state";

    private volatile int upState = UP_IDLE;
    private volatile int upPct = 0;
    private volatile String upError = "";
    private File upFile = null;
    /** True while we wait for "install unknown apps" to be granted. */
    private boolean pendingInstallRetry = false;

    private WebView web;

    /** "سجّل": his own voice, recorded to the app's cache and played straight back. */
    private MediaRecorder recorder;
    private MediaPlayer player;
    private File recFile;

    /** Android's own text-to-speech engine. */
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private String pendingText = null;
    private String pendingLang = "en-US";
    private float pendingRate = 1f;
    private float pendingVolume = 1f;

    /** Android's own speech recogniser (the microphone for "اختبر نطقي"). */
    private SpeechRecognizer recognizer;
    private boolean recognitionWanted = false;
    /** One quiet retry when the speech service answers "client" or "busy". */
    private boolean recognitionRetried = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        initTts();
        Notify.ensureChannels(this);
        Reminders.scheduleNext(this);
        cleanOldUpdate();

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .setDomain(HOST)
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web = new WebView(this);
        web.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        web.setBackgroundColor(Color.rgb(8, 8, 15));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setGeolocationEnabled(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        // The page plays the recorded voice back (and TTS needs to start from a
        // JS call), so the WebView must not demand a tap on the media element.
        s.setMediaPlaybackRequiresUserGesture(false);
        // The page ships inside the APK: a copy cached by an older build must
        // never be served instead of this version's page (that is how an old
        // version number can show up after an update).
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        // target="_blank" links have to reach onCreateWindow, which sends them
        // out to the phone's browser.
        s.setSupportMultipleWindows(true);

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                WebResourceResponse response = loader.shouldInterceptRequest(request.getUrl());
                if (response != null) {
                    Map<String, String> headers = new HashMap<>();
                    headers.put("Cache-Control", "no-store, no-cache, must-revalidate");
                    headers.put("Pragma", "no-cache");
                    response.setResponseHeaders(headers);
                }
                return response;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && HOST.equals(uri.getHost())) {
                    return false;
                }
                // Outside links (wa.me, GitHub, any http/https or app scheme)
                // never load inside the WebView - not in the page and not in
                // the privacy / licence frames either.
                openOutside(uri);
                return true;
            }

            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                // Android took the page's process while we were in the
                // background: build a fresh one (it restores his place).
                if (view == web) {
                    ((ViewGroup) view.getParent()).removeView(view);
                    view.destroy();
                    web = null;
                    recreate();
                }
                return true;
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                Uri uri = (url == null) ? null : Uri.parse(url);
                if (uri != null && HOST.equals(uri.getHost())) {
                    return false;
                }
                openOutside(uri);
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            /**
             * target="_blank" / window.open() from the page or from the privacy
             * and licence frames: that is an outside link, so it goes to the
             * phone's browser (or WhatsApp) instead of a blank WebView window.
             */
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                          android.os.Message resultMsg) {
                WebView.HitTestResult hit = view.getHitTestResult();
                String url = (hit == null) ? null : hit.getExtra();
                if (url != null && !url.isEmpty()) {
                    openOutside(Uri.parse(url));
                    return false;
                }
                final WebView probe = new WebView(MainActivity.this);
                probe.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                        openOutside(req.getUrl());
                        return true;
                    }
                });
                Object transport = (resultMsg == null) ? null : resultMsg.obj;
                if (!(transport instanceof WebView.WebViewTransport)) {
                    probe.destroy();
                    return false;
                }
                ((WebView.WebViewTransport) transport).setWebView(probe);
                resultMsg.sendToTarget();
                probe.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        probe.destroy();
                    }
                }, 4000);
                return true;
            }
        });

        // savedInstanceState != null means Android killed the app in the
        // background and is bringing it back: no splash, straight to his place.
        web.loadUrl(savedInstanceState != null ? START_URL + "?resume=1" : START_URL);
    }

    /* ------------------------------------------------------------------ */
    /* Text to speech                                                      */
    /* ------------------------------------------------------------------ */

    private void initTts() {
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            @Override
            public void onInit(int status) {
                if (status != TextToSpeech.SUCCESS || tts == null) {
                    ttsReady = false;
                    return;
                }
                ttsReady = true;
                int res = tts.setLanguage(Locale.US);
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale.UK);
                }
                if (pendingText != null) {
                    String text = pendingText;
                    String lang = pendingLang;
                    float rate = pendingRate;
                    float volume = pendingVolume;
                    pendingText = null;
                    speakNow(text, lang, rate, volume);
                }
            }
        });
    }

    private void speakNow(String text, String lang, float rate, float volume) {
        if (tts == null || !ttsReady) {
            return;
        }
        tts.stop();
        tts.setLanguage(localeFor(lang));
        tts.setSpeechRate(clamp(rate, 0.3f, 2.0f));
        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, clamp(volume, 0f, 1f));
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "eng-" + System.nanoTime());
    }

    private Locale localeFor(String lang) {
        if (lang == null || lang.trim().isEmpty()) {
            return Locale.US;
        }
        String tag = lang.trim().replace('_', '-');
        Locale locale = Locale.forLanguageTag(tag);
        return (locale.getLanguage().isEmpty()) ? Locale.US : locale;
    }

    private static float clamp(float value, float min, float max) {
        if (Float.isNaN(value)) {
            return max;
        }
        return Math.max(min, Math.min(max, value));
    }

    /* ------------------------------------------------------------------ */
    /* Microphone                                                          */
    /* ------------------------------------------------------------------ */

    /**
     * The microphone state is read from Android every single time. A value kept
     * from an earlier tap (or from the page) is never trusted: he can grant or
     * take the permission away in the phone's settings between two taps.
     */
    private boolean hasMicPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void askMic(int requestCode) {
        if (hasMicPermission()) {
            if (requestCode == REQ_MIC_SPEECH) {
                startRecognition();
            } else {
                startRecording();
            }
            return;
        }
        js("window.__speechAsk && window.__speechAsk()");
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, requestCode);
    }

    /* ---------- "سجّل": native recording ---------- */

    private void startRecording() {
        if (!hasMicPermission()) {
            askMic(REQ_MIC_RECORD);
            return;
        }
        cancelRecognition();
        js("window.__speechIdle && window.__speechIdle()");
        if (tts != null) {
            tts.stop();
        }
        releaseRecorder();
        releasePlayer();
        deleteRecordings();
        try {
            recFile = new File(getCacheDir(), "rec-" + System.currentTimeMillis() + ".m4a");
            recorder = (Build.VERSION.SDK_INT >= 31) ? new MediaRecorder(this) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(96000);
            recorder.setMaxDuration(60000);
            recorder.setOutputFile(recFile.getAbsolutePath());
            recorder.setOnInfoListener(new MediaRecorder.OnInfoListener() {
                @Override
                public void onInfo(MediaRecorder mr, int what, int extra) {
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                        stopRecording(true);
                    }
                }
            });
            recorder.prepare();
            recorder.start();
            js("window.__recStart && window.__recStart()");
        } catch (Exception e) {
            releaseRecorder();
            deleteRecordings();
            recError("مقدرتش أبدأ التسجيل (" + e.getClass().getSimpleName()
                    + "). اقفل أي تطبيق بيستخدم المايك وجرّب تاني.");
        }
    }

    private void stopRecording(boolean play) {
        if (recorder == null) {
            return;
        }
        boolean ok = true;
        try {
            recorder.stop();
        } catch (RuntimeException e) {
            ok = false; // stopped before anything was captured
        }
        releaseRecorder();
        if (!ok || recFile == null || recFile.length() == 0) {
            deleteRecordings();
            recError("مفيش تسجيل. اتكلم ثانية على الأقل وبعدين دوس «وقّف».");
            return;
        }
        js("window.__recStop && window.__recStop(" + play + ")");
        if (play) {
            playRecording();
        }
    }

    private void playRecording() {
        releasePlayer();
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            player.setDataSource(recFile.getAbsolutePath());
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    releasePlayer();
                }
            });
            player.prepare();
            player.start();
        } catch (Exception e) {
            releasePlayer();
            recError("التسجيل اتعمل بس مقدرتش أشغّله (" + e.getClass().getSimpleName() + ").");
        }
    }

    private void recError(String message) {
        js("window.__recError && window.__recError(" + JSONObject.quote(message) + ")");
    }

    private void releaseRecorder() {
        if (recorder != null) {
            try {
                recorder.release();
            } catch (Exception ignored) {
                // already gone
            }
            recorder = null;
        }
    }

    private void releasePlayer() {
        if (player != null) {
            try {
                player.release();
            } catch (Exception ignored) {
                // already gone
            }
            player = null;
        }
    }

    private void deleteRecordings() {
        File[] files = getCacheDir().listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.getName().startsWith("rec-")) {
                file.delete();
            }
        }
    }

    /* ---------- "شارك التطبيق": send the installed APK itself ---------- */

    private void shareInstalledApk() {
        final String source = getApplicationInfo().sourceDir;
        final String name = "EnglishDaily-" + versionName() + ".apk";
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(getCacheDir(), "share");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new IllegalStateException("mkdir");
                    }
                    final File copy = new File(dir, name);
                    InputStream in = new java.io.FileInputStream(source);
                    FileOutputStream out = new FileOutputStream(copy);
                    byte[] buffer = new byte[65536];
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                    }
                    out.close();
                    in.close();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                Uri uri = FileProvider.getUriForFile(MainActivity.this,
                                        getPackageName() + ".fileprovider", copy);
                                Intent send = new Intent(Intent.ACTION_SEND);
                                send.setType(APK_MIME);
                                send.putExtra(Intent.EXTRA_STREAM, uri);
                                send.setClipData(android.content.ClipData.newRawUri(name, uri));
                                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                Intent chooser = Intent.createChooser(send, "شارك English Daily");
                                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                startActivity(chooser);
                            } catch (Exception e) {
                                js("window.__shareFailed && window.__shareFailed()");
                            }
                        }
                    });
                } catch (Exception e) {
                    js("window.__shareFailed && window.__shareFailed()");
                }
            }
        }, "eng-share").start();
    }

    /** "اختبر نطقي": permission first, then the phone's speech service. */
    private void startRecognition() {
        if (recorder != null) {
            stopRecording(false);
        }
        releasePlayer();
        recognitionWanted = true;
        if (!hasMicPermission()) {
            // Not allowed yet: ask, and carry on by itself when he says yes.
            askMic(REQ_MIC_SPEECH);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            // The microphone is fine; the phone has no speech service at all.
            recognitionWanted = false;
            js("window.__speechError && window.__speechError('service')");
            return;
        }
        beginRecognition();
    }

    private void beginRecognition() {
        if (!hasMicPermission()) {
            askMic(REQ_MIC_SPEECH);
            return;
        }
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this);
                recognizer.setRecognitionListener(new Listener());
            }
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-US");
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            intent.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
            recognizer.startListening(intent);
            js("window.__speechStart && window.__speechStart()");
        } catch (Exception e) {
            resetRecognizer();
            recognitionWanted = false;
            js("window.__speechError && window.__speechError('service')");
        }
    }

    /** Throws away the recogniser so the next attempt starts from zero. */
    private void resetRecognizer() {
        if (recognizer != null) {
            try {
                recognizer.cancel();
                recognizer.destroy();
            } catch (Exception ignored) {
                // already gone
            }
            recognizer = null;
        }
    }

    private void requestNotifications() {
        boolean granted = Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
            return;
        }
        if (!Notify.allowed(this)) {
            // The permission is there but notifications are switched off for the app.
            openNotificationSettings();
            return;
        }
        js("window.__notifResult && window.__notifResult(true)");
    }

    private void openNotificationSettings() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 26) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.parse("package:" + getPackageName()));
            }
            startActivity(intent);
        } catch (Exception ignored) {
            // no settings screen to open
        }
    }

    private void cancelRecognition() {
        recognitionWanted = false;
        if (recognizer != null) {
            try {
                recognizer.cancel();
            } catch (Exception ignored) {
                // nothing to cancel
            }
        }
    }

    private String errorKey(int code) {
        switch (code) {
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                // Read the permission fresh: if it is granted, the phone's
                // speech service is the problem, not a refusal from him.
                return hasMicPermission() ? "service" : "denied";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                return "network";
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "no-speech";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
            case SpeechRecognizer.ERROR_AUDIO:
                return "busy";
            default:
                // ERROR_CLIENT and anything else: the speech service itself.
                return "service";
        }
    }

    private class Listener implements RecognitionListener {
        @Override
        public void onReadyForSpeech(Bundle params) {
            js("window.__speechStart && window.__speechStart()");
        }

        @Override
        public void onBeginningOfSpeech() {
        }

        @Override
        public void onRmsChanged(float rmsdB) {
        }

        @Override
        public void onBufferReceived(byte[] buffer) {
        }

        @Override
        public void onEndOfSpeech() {
        }

        @Override
        public void onError(int error) {
            // ERROR_CLIENT / ERROR_RECOGNIZER_BUSY usually mean the service is
            // still finishing the previous attempt: give it one more try
            // before bothering him with a message.
            if ((error == SpeechRecognizer.ERROR_CLIENT
                    || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
                    && !recognitionRetried) {
                recognitionRetried = true;
                resetRecognizer();
                web.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        beginRecognition();
                    }
                }, 400);
                return;
            }
            recognitionRetried = false;
            recognitionWanted = false;
            String key = errorKey(error);
            js("window.__speechError && window.__speechError('" + key + "')");
            if ("denied".equals(key)) {
                // Not allowed after all: ask for it, and the next attempt
                // carries on by itself.
                askMic(REQ_MIC_SPEECH);
            }
        }

        @Override
        public void onResults(Bundle results) {
            recognitionWanted = false;
            recognitionRetried = false;
            ArrayList<String> list = (results == null)
                    ? null
                    : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            JSONArray array = new JSONArray();
            if (list != null) {
                for (String item : list) {
                    if (item != null) {
                        array.put(item);
                    }
                }
            }
            js("window.__speechResult && window.__speechResult(" + array.toString() + ")");
        }

        @Override
        public void onPartialResults(Bundle partialResults) {
        }

        @Override
        public void onEvent(int eventType, Bundle params) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_MIC_SPEECH || requestCode == REQ_MIC_RECORD) {
            // Ask Android again instead of trusting the result array: an
            // interrupted dialog hands back an empty list, which is not a "no".
            boolean allowed = hasMicPermission();
            if (requestCode == REQ_MIC_SPEECH) {
                if (allowed) {
                    startRecognition();
                } else {
                    recognitionWanted = false;
                    js("window.__speechError && window.__speechError('"
                            + (grantResults.length > 0 ? "denied" : "service") + "')");
                }
            } else if (allowed) {
                startRecording();
            } else {
                js("window.__micDenied && window.__micDenied()");
            }
        } else if (requestCode == REQ_NOTIF) {
            if (granted && !Reminders.prefs(this).getBoolean(Reminders.KEY_SET, false)) {
                // First time he says yes: turn the daily reminders on for him.
                Reminders.setEnabled(this, true);
            }
            js("window.__notifResult && window.__notifResult(" + granted + ")");
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    /* ------------------------------------------------------------------ */
    /* What the page can call: window.AndroidBridge                        */
    /* ------------------------------------------------------------------ */

    public class Bridge {

        @JavascriptInterface
        public void speak(String text, String lang) {
            speakEx(text, lang, 1f, 1f);
        }

        @JavascriptInterface
        public void speakEx(String text, String lang, float rate, float volume) {
            if (text == null || text.trim().isEmpty()) {
                return;
            }
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    releasePlayer();
                }
            });
            if (tts == null || !ttsReady) {
                pendingText = text;
                pendingLang = (lang == null) ? "en-US" : lang;
                pendingRate = rate;
                pendingVolume = volume;
                return;
            }
            speakNow(text, lang, rate, volume);
        }

        @JavascriptInterface
        public void stopSpeak() {
            if (tts != null) {
                tts.stop();
            }
        }

        @JavascriptInterface
        public void startListening() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startRecognition();
                }
            });
        }

        @JavascriptInterface
        public void stopListening() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    cancelRecognition();
                }
            });
        }

        @JavascriptInterface
        public void startRecord() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startRecording();
                }
            });
        }

        @JavascriptInterface
        public void stopRecord() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    stopRecording(true);
                }
            });
        }

        /** True when this install is an update over an older one, not a first install. */
        @JavascriptInterface
        public boolean wasUpdated() {
            try {
                android.content.pm.PackageInfo info =
                        getPackageManager().getPackageInfo(getPackageName(), 0);
                return info.lastUpdateTime > info.firstInstallTime;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public void shareApp() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    shareInstalledApk();
                }
            });
        }

        /** Where he is in the app, kept natively so it survives a killed process. */
        @JavascriptInterface
        public void saveState(String json) {
            Reminders.prefs(MainActivity.this).edit()
                    .putString(PREF_UI_STATE, json == null ? "" : json).apply();
        }

        @JavascriptInterface
        public String loadState() {
            return Reminders.prefs(MainActivity.this).getString(PREF_UI_STATE, "");
        }

        @JavascriptInterface
        public boolean remindersEnabled() {
            return Reminders.enabled(MainActivity.this);
        }

        @JavascriptInterface
        public boolean setReminders(boolean on) {
            return Reminders.setEnabled(MainActivity.this, on);
        }

        @JavascriptInterface
        public boolean notificationsAllowed() {
            return Notify.allowed(MainActivity.this);
        }

        @JavascriptInterface
        public void askNotifications() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    requestNotifications();
                }
            });
        }

        @JavascriptInterface
        public void testNotification() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Notify.post(MainActivity.this, Notify.ID_TEST, Notify.CH_REMINDERS,
                            "English Daily 📚", "الإشعارات شغالة. كده هنقدر نفكّرك كل يوم.");
                }
            });
        }

        /** Posts the "new version" notification, at most once per build. */
        @JavascriptInterface
        public void checkUpdateNotice(String version, int build, String notes) {
            notifyUpdate(version, build, notes);
        }

        /** Starts the APK download; the page gets __upProgress / __upReady / __upFailed. */
        @JavascriptInterface
        public void startUpdate(final String url, final String version) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    MainActivity.this.startUpdate(url, version);
                }
            });
        }

        /** Opens the installer for the APK that was already downloaded. */
        @JavascriptInterface
        public void openInstaller() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    installDownloaded();
                }
            });
        }

        /** The "install unknown apps" screen, when it is switched off. */
        @JavascriptInterface
        public void openInstallSettings() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    openUnknownSources();
                }
            });
        }

        /** Any outside link from the page or from a frame inside it. */
        @JavascriptInterface
        public void openUrl(final String url) {
            if (url == null) {
                return;
            }
            final String address = url.trim();
            String lower = address.toLowerCase(Locale.US);
            boolean known = lower.startsWith("http://") || lower.startsWith("https://")
                    || lower.startsWith("whatsapp:") || lower.startsWith("mailto:")
                    || lower.startsWith("tel:");
            if (!known || address.isEmpty()) {
                return;
            }
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    openOutside(Uri.parse(address));
                }
            });
        }

        /** The phone's own screen for this app: permissions, notifications, install. */
        @JavascriptInterface
        public void openAppSettings() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    openAppDetails();
                }
            });
        }

        /** The microphone as Android sees it right now. */
        @JavascriptInterface
        public boolean hasMic() {
            return hasMicPermission();
        }

        /** Whether this phone has a speech recogniser at all. */
        @JavascriptInterface
        public boolean speechAvailable() {
            return SpeechRecognizer.isRecognitionAvailable(MainActivity.this);
        }

        /** "idle" / "downloading" / "ready" / "failed" plus the percentage. */
        @JavascriptInterface
        public String updateState() {
            return updateStateJson();
        }

        @JavascriptInterface
        public void exitApp() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    finish();
                }
            });
        }
    }

    /* ------------------------------------------------------------------ */
    /* Updates: tell him once, then download the APK and install it here   */
    /* ------------------------------------------------------------------ */

    /**
     * One system notification per build, no matter how many times the check
     * runs. The daily background worker writes the same preference, so the two
     * never announce the same build twice.
     */
    private void notifyUpdate(String version, int build, String notes) {
        if (build <= 0) {
            return;
        }
        SharedPreferences prefs = Reminders.prefs(this);
        if (prefs.getInt(PREF_NOTIFIED, 0) == build) {
            return;
        }
        prefs.edit().putInt(PREF_NOTIFIED, build).apply();
        String text = (notes == null || notes.trim().isEmpty())
                ? "اضغط «تحديث» جوه التطبيق عشان تنزّلها، وتقدمك هيفضل زي ما هو."
                : notes.trim() + " — اضغط «تحديث» جوه التطبيق.";
        Notify.post(this, Notify.ID_UPDATE, Notify.CH_UPDATES,
                "نسخة جديدة " + (version == null ? "" : version.trim()) + " من English Daily", text);
    }

    /** Downloads the release APK into the app's own folder and reports progress. */
    private void startUpdate(String url, String version) {
        if (url == null || !url.trim().toLowerCase(Locale.US).startsWith("https://")) {
            failUpdate("لينك التحديث مش صح.");
            return;
        }
        if (upState == UP_DOWNLOADING) {
            return;
        }
        String clean = (version == null) ? "" : version.trim();
        if (clean.isEmpty()) {
            clean = "update";
        }
        final String name = "EnglishDaily-" + clean + ".apk";
        final String address = url.trim();
        upState = UP_DOWNLOADING;
        upPct = 0;
        upError = "";
        js("window.__upProgress && window.__upProgress(0)");

        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection connection = null;
                FileOutputStream out = null;
                File part = null;
                try {
                    File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                    if (dir == null) {
                        dir = new File(getFilesDir(), "updates");
                    }
                    if (!dir.exists() && !dir.mkdirs()) {
                        failUpdate("مش قادر أجهّز مكان التنزيل.");
                        return;
                    }
                    File target = new File(dir, name);
                    part = new File(dir, name + ".part");
                    if (part.exists()) {
                        part.delete();
                    }
                    connection = (HttpURLConnection) new URL(address).openConnection();
                    connection.setConnectTimeout(20000);
                    connection.setReadTimeout(30000);
                    connection.setInstanceFollowRedirects(true);
                    connection.setRequestProperty("Accept", "application/octet-stream");
                    connection.setRequestProperty("User-Agent", "EnglishDaily/" + versionName());
                    connection.connect();
                    int code = connection.getResponseCode();
                    if (code != 200) {
                        failUpdate("السيرفر رجّع خطأ (" + code + "). جرّب تاني بعد شوية.");
                        return;
                    }
                    long total = connection.getContentLengthLong();
                    InputStream in = connection.getInputStream();
                    out = new FileOutputStream(part);
                    byte[] buffer = new byte[16384];
                    long done = 0;
                    long lastPost = 0;
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                        done += read;
                        if (total > 0) {
                            int pct = (int) (done * 100 / total);
                            long now = System.currentTimeMillis();
                            if (pct != upPct && now - lastPost > 150) {
                                upPct = pct;
                                lastPost = now;
                                js("window.__upProgress && window.__upProgress(" + pct + ")");
                            }
                        }
                    }
                    out.flush();
                    out.close();
                    out = null;
                    in.close();
                    if (target.exists()) {
                        target.delete();
                    }
                    if (!part.renameTo(target)) {
                        failUpdate("مش قادر أحفظ الملف على الفون.");
                        return;
                    }
                    if (target.length() < 100000) {
                        target.delete();
                        failUpdate("الملف اللي نزل مش سليم. جرّب تاني.");
                        return;
                    }
                    upFile = target;
                    upPct = 100;
                    upState = UP_READY;
                    js("window.__upReady && window.__upReady()");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            installDownloaded();
                        }
                    });
                } catch (Exception e) {
                    failUpdate("التنزيل وقف. اتأكد من النت وجرّب تاني.");
                } finally {
                    if (out != null) {
                        try {
                            out.close();
                        } catch (Exception ignored) {
                        }
                    }
                    if (connection != null) {
                        connection.disconnect();
                    }
                    if (part != null && part.exists() && upState != UP_READY) {
                        part.delete();
                    }
                }
            }
        }, "eng-update");
        thread.setDaemon(true);
        thread.start();
    }

    /** Hands the downloaded APK to Android's installer (update over the old one). */
    private void installDownloaded() {
        File file = upFile;
        if (file == null || !file.exists()) {
            failUpdate("ملف التحديث مش موجود. نزّله تاني.");
            return;
        }
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallRetry = true;
            js("window.__upNeedPermission && window.__upNeedPermission()");
            openUnknownSources();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, APK_MIME);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            failUpdate("مش قادر أفتح شاشة التثبيت. اسمح للتطبيق بتثبيت التطبيقات من الإعدادات وجرّب تاني.");
        }
    }

    /** The phone's "install unknown apps" screen for this app. */
    private void openUnknownSources() {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 26) {
                intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                intent.setData(Uri.parse("package:" + getPackageName()));
            } else {
                intent = new Intent(Settings.ACTION_SECURITY_SETTINGS);
            }
            startActivity(intent);
        } catch (Exception ignored) {
            // no such screen on this phone
        }
    }

    private void failUpdate(String message) {
        upState = UP_FAILED;
        upError = (message == null) ? "" : message;
        String safe = upError.replace("\\", " ").replace("'", " ").replace("\n", " ");
        js("window.__upFailed && window.__upFailed('" + safe + "')");
    }

    /** The download state as JSON, so the page can draw it after a restart. */
    private String updateStateJson() {
        String state = "idle";
        if (upState == UP_DOWNLOADING) {
            state = "downloading";
        } else if (upState == UP_READY) {
            state = "ready";
        } else if (upState == UP_FAILED) {
            state = "failed";
        }
        JSONObject json = new JSONObject();
        try {
            json.put("state", state);
            json.put("pct", upPct);
            json.put("error", upError);
            json.put("allowed", Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls());
        } catch (Exception ignored) {
        }
        return json.toString();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    /** Deletes the APK of a version that is already installed, and stale parts. */
    private void cleanOldUpdate() {
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) {
                return;
            }
            File[] files = dir.listFiles();
            if (files == null) {
                return;
            }
            String installed = versionName();
            for (File file : files) {
                String fileName = file.getName();
                if (fileName.endsWith(".part")) {
                    file.delete();
                } else if (fileName.startsWith("EnglishDaily-") && fileName.endsWith(".apk")) {
                    String version = fileName.substring("EnglishDaily-".length(), fileName.length() - 4);
                    if (version.equals(installed)) {
                        file.delete();
                    }
                }
            }
        } catch (Exception ignored) {
            // nothing to clean
        }
    }

    /** Run a snippet in the page from any thread. */
    private void js(final String code) {
        final WebView view = web;
        if (view == null) {
            return;
        }
        view.post(new Runnable() {
            @Override
            public void run() {
                if (web != null) {
                    web.evaluateJavascript(code, null);
                }
            }
        });
    }

    /** The phone's "App info" screen for English Daily (permissions live there). */
    private void openAppDetails() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception ignored) {
            // no settings screen to open
        }
    }

    /** Links to the outside world (wa.me, GitHub) open in the phone's browser. */
    private void openOutside(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception first) {
            // No app for that scheme: if it was a web address, say so instead
            // of failing silently.
            String scheme = (uri.getScheme() == null) ? "" : uri.getScheme().toLowerCase(Locale.US);
            if ("http".equals(scheme) || "https".equals(scheme)) {
                js("window.__openFailed && window.__openFailed()");
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) {
            web.saveState(outState);
        }
    }

    @Override
    protected void onPause() {
        if (tts != null) {
            tts.stop();
        }
        cancelRecognition();
        stopRecording(false);
        releasePlayer();
        if (web != null) {
            web.evaluateJavascript("window.__saveState&&window.__saveState()", null);
            web.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // "updated, tap to open" / "new version" has done its job once he is here.
        androidx.core.app.NotificationManagerCompat.from(this).cancel(Notify.ID_UPDATE);
        if (web != null) {
            web.onResume();
        }
        // Every return to the app re-runs the version check (the page throttles it).
        js("window.__appResume && window.__appResume()");
        // Coming back from "install unknown apps": try the install again.
        if (pendingInstallRetry && upFile != null && upFile.exists()) {
            pendingInstallRetry = false;
            installDownloaded();
        }
    }

    /**
     * The phone's back button never reloads the app and never lands on the start
     * page: the page gets the first say, and when it has nothing to close the app
     * goes to the background (so it comes back exactly where he left it).
     */
    @Override
    public void onBackPressed() {
        if (web == null) {
            moveTaskToBack(true);
            return;
        }
        // A real page navigation (privacy.html / LICENSE opened as a page) goes
        // back to the app page instead of closing the app.
        if (web.canGoBack()) {
            web.goBack();
            return;
        }
        try {
            web.evaluateJavascript(BACK_JS, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String value) {
                    if (!"1".equals(value)) {
                        moveTaskToBack(true);
                    }
                }
            });
        } catch (Exception e) {
            moveTaskToBack(true);
        }
    }

    @Override
    protected void onDestroy() {
        releaseRecorder();
        releasePlayer();
        if (recognizer != null) {
            try {
                recognizer.cancel();
                recognizer.destroy();
            } catch (Exception ignored) {
                // already gone
            }
            recognizer = null;
        }
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Exception ignored) {
                // already gone
            }
            tts = null;
        }
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}

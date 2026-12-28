package com.ismail.english;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.ValueCallback;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Locale;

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
    private static final int REQ_MIC_WEB = 1002;
    private static final int REQ_NOTIF = 1003;

    /**
     * Asks the page what the back button should do. It answers 1 when it closed
     * something (a sheet, a popup, or went back to the words tab) and 0 when
     * there is nothing left to close.
     */
    private static final String BACK_JS =
            "(function(){try{return (window.__onBack&&window.__onBack())?1:0;}catch(e){return 0;}})()";

    private WebView web;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        initTts();
        Notify.ensureChannels(this);
        Reminders.scheduleNext(this);
        UpdateCheck.schedule(this);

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

        web.addJavascriptInterface(new Bridge(), "AndroidBridge");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && HOST.equals(uri.getHost())) {
                    return false;
                }
                openOutside(uri);
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        boolean wantsAudio = false;
                        for (String resource : request.getResources()) {
                            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                                wantsAudio = true;
                            }
                        }
                        if (wantsAudio && hasMicPermission()) {
                            request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                        } else {
                            request.deny();
                        }
                    }
                });
            }
        });

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
        } else {
            web.loadUrl(START_URL);
        }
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

    private boolean hasMicPermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void askMic(int requestCode) {
        if (hasMicPermission()) {
            if (requestCode == REQ_MIC_SPEECH) {
                beginRecognition();
            } else {
                js("window.__micReady && window.__micReady()");
            }
            return;
        }
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, requestCode);
    }

    private void startRecognition() {
        recognitionWanted = true;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            js("window.__speechError && window.__speechError('unavailable')");
            return;
        }
        if (!hasMicPermission()) {
            askMic(REQ_MIC_SPEECH);
            return;
        }
        beginRecognition();
    }

    private void beginRecognition() {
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
        try {
            recognizer.startListening(intent);
            js("window.__speechStart && window.__speechStart()");
        } catch (Exception e) {
            js("window.__speechError && window.__speechError('client')");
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

    private static String errorKey(int code) {
        switch (code) {
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "denied";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
            case SpeechRecognizer.ERROR_SERVER:
                return "network";
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "no-speech";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "busy";
            case SpeechRecognizer.ERROR_AUDIO:
                return "audio";
            case SpeechRecognizer.ERROR_CLIENT:
                return "client";
            default:
                return "unknown";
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
            recognitionWanted = false;
            js("window.__speechError && window.__speechError('" + errorKey(error) + "')");
        }

        @Override
        public void onResults(Bundle results) {
            recognitionWanted = false;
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
        if (requestCode == REQ_MIC_SPEECH) {
            if (granted) {
                beginRecognition();
            } else {
                recognitionWanted = false;
                js("window.__speechError && window.__speechError('denied')");
            }
        } else if (requestCode == REQ_MIC_WEB) {
            if (granted) {
                js("window.__micReady && window.__micReady()");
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
        public void askMic() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    MainActivity.this.askMic(REQ_MIC_WEB);
                }
            });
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

    /** Links to the outside world (wa.me, GitHub) open in the phone's browser. */
    private void openOutside(Uri uri) {
        if (uri == null) {
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception ignored) {
            // no browser installed - nothing sensible to do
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
        if (web != null) {
            web.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            web.onResume();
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

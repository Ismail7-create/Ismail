package com.ismail.mandoub;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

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
 */
public class MainActivity extends Activity {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + HOST + "/assets/index.html";
    private static final String BG = "#F3F6F8";
    private static final String BAR = "#FFFFFF";

    /**
     * Asks the page what the back button should do. It answers 1 when it closed
     * something (a sheet, or went back to «اليوم») and 0 when there is nothing
     * left to close, and then the app itself closes.
     */
    private static final String BACK_JS =
            "(function(){try{return (window.__onBack&&window.__onBack())?1:0;}catch(e){return 0;}})()";

    private WebView web;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor(BG));
        w.setNavigationBarColor(Color.parseColor(BAR));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }
        buildWebView(savedInstanceState);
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
                .build();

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

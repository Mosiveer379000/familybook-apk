package com.familybook.app;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Settings & Privacy > Tab bar: assets/tab_bar_settings.html WebView-তে খোলে।
 * পেজে কোনো CDN/ফন্ট নেই, তাই নেট ছাড়াও পুরোপুরি চলে। সেভ হয় ফোনে (TabBarPrefs)।
 * Clay Store ও Members সক্রিয়; Groups/Birthday/Gaming/Feeds ডেমো (Inactive)।
 */
public class TabBarActivity extends AppCompatActivity {

    private static final String PAGE_URL = "file:///android_asset/tab_bar_settings.html";

    private WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        web.setBackgroundColor(DC.night() ? 0xFF18191A : 0xFFFFFFFF);
        WebDark.attach(web);   // অ্যাপ ডার্ক হলে পেজও ডার্ক
        web.setWebViewClient(new WebGuard.Client() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !r.getUrl().toString().startsWith("file:///android_asset/");
            }
        });
        web.addJavascriptInterface(new Bridge(), "FBTabApp");
        web.loadUrl(PAGE_URL);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                web.evaluateJavascript("window.fbTabBack?fbTabBack():false", v -> {
                    if (!"true".equals(v)) finish();
                });
            }
        });
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (web != null) web.destroy();
        web = null;
        super.onDestroy();
    }

    /** HTML থেকে ডাকা হয় */
    private class Bridge {
        @JavascriptInterface public void close() { h.post(TabBarActivity.this::finish); }

        /** সেভ করা অবস্থা (JSON) */
        @JavascriptInterface public String getState() { return TabBarPrefs.toJson(TabBarActivity.this); }

        /** পেজে বদলালেই সেভ */
        @JavascriptInterface public void save(final String json) {
            TabBarPrefs.saveJson(TabBarActivity.this, json);
        }
    }
}

package com.familybook.app;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Settings > Family center।
 * assets/family_Center/family_center.html (WebView) খোলে; এর ভেতর থেকে teen_supervise.html,
 * invited_supervising.html ও add_family/add_family.html-এ যাওয়া যায়।
 * Tailwind/ফন্ট WebGuard দিয়ে ক্যাশ হয়; নেট না থাকলে offline পেজ।
 */
public class FamilyCenterActivity extends AppCompatActivity {

    private static final String PAGE = "file:///android_asset/family_Center/family_center.html";
    private static final String ASSET_DIR = "file:///android_asset/";

    private WebView web;
    private View loading;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!SupabaseRest.isLoggedIn() || SupabaseRest.uid() == null) { finish(); return; }
        setContentView(R.layout.activity_family_center);

        web = findViewById(R.id.webFamilyCenter);
        loading = findViewById(R.id.progressFamilyCenter);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // পেজের সেভ করা অবস্থা (localStorage)
        s.setAllowFileAccess(false);           // android_asset এতে আটকায় না
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);

        web.setBackgroundColor(0xFFFFFFFF);
        web.setWebViewClient(new WebGuard.Client() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                loading.setVisibility(View.GONE);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // শুধু নিজের asset পেজ; বাইরের লিংকে যাওয়া বন্ধ
                return !r.getUrl().toString().startsWith(ASSET_DIR);
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        WebDark.attach(web);
        web.loadUrl(PAGE);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web != null && web.canGoBack()) web.goBack(); else finish();
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.removeJavascriptInterface("Android");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private class Bridge {
        @JavascriptInterface
        public void close() {
            runOnUiThread(FamilyCenterActivity.this::finish);
        }
    }
}

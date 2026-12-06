package com.familybook.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.ComponentActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

/**
 * Profile > Communities > "Your groups" পেজ (assets/favorite_groups.html, WebView)।
 *
 *  - Add more → আমার সব গ্রুপের তালিকা (সার্চসহ) → একটা চাপলে "Your groups" তালিকায় যোগ হয়
 *  - প্রতিটি গ্রুপে ঐচ্ছিক "Add comment"; ⊖ দিয়ে বাদ
 *  - Who can see: Public / Friends / Only me
 *  - Save → profiles.info.communities = [{id,name,comment}], info.priv.communities = public|friends|me
 *
 * অফলাইন: প্রথমবার নেট থেকে গ্রুপের তালিকা ও বাছাই ফোনে জমে (SharedPreferences)। জমা থাকলে নেট ছাড়াও পেজ খোলে;
 * না থাকলে SettingsGate আগেই assets/offline.html ("No internet connection") দেখায় — ভাঙা পেজ কখনো দেখা যায় না।
 */
public class FavoriteGroupsActivity extends ComponentActivity {

    private static final String PAGE = "file:///android_asset/favorite_groups.html";
    private static final String PREFS = "fav_groups_cache";

    private WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());
    private String uid;

    /** নেট ছাড়া খোলার মতো জমানো ডাটা আছে কি (SettingsGate এটা দেখে) */
    static boolean hasCache(Context c) {
        try {
            return c != null && c.getSharedPreferences(PREFS, MODE_PRIVATE).contains(key(Me.uid(), "groups"));
        } catch (Exception e) {
            return false;
        }
    }

    private static String key(String uid, String what) { return (uid == null ? "" : uid) + "_" + what; }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        uid = Me.uid();
        if (!Me.isLoggedIn() || uid == null) { finish(); return; }

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setTextZoom(100);

        web.setBackgroundColor(DC.bg());
        web.setWebViewClient(new WebGuard.Client() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                return !(u.startsWith("file:///android_asset/") || u.startsWith(WebGuard.OFFLINE));
            }
        });
        web.addJavascriptInterface(new Bridge(), "FBGroups");
        WebDark.attach(web);

        // নেট নেই এবং জমানো ডাটাও নেই (সরাসরি খোলা হলে) → ভাঙা পেজের বদলে "No internet connection"
        if (!Net.isOnline() && !hasCache(this)) web.loadUrl(WebGuard.OFFLINE);
        else web.loadUrl(PAGE);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web == null) { finish(); return; }
                web.evaluateJavascript("window.fbGroupsBack ? window.fbGroupsBack() : false", v -> {
                    if (!"true".equals(v)) finish();
                });
            }
        });
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (web != null) {
            web.removeJavascriptInterface("FBGroups");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private void js(String code) {
        if (web == null || isFinishing() || isDestroyed()) return;
        web.evaluateJavascript(code, null);
    }

    private SharedPreferences prefs() { return getSharedPreferences(PREFS, MODE_PRIVATE); }

    // ---------------------------------------------------------------- লোড

    private void load() {
        // ১) সার্ভার থেকে আমার প্রোফাইলের বাছাই + প্রাইভেসি; ২) আমার সব গ্রুপ; ব্যর্থ হলে জমানো কপি
        if (!Net.isOnline()) { sendCached(); return; }
        Db.getMine("profiles", (p, err) -> {
            if (isFinishing()) return;
            if (err != null) { sendCached(); return; }
            final JSONObject info = p != null && p.optJSONObject("info") != null ? p.optJSONObject("info") : new JSONObject();
            final JSONArray selected = new JSONArray();
            JSONArray a = info.optJSONArray("communities");
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null || o.optString("id", "").trim().isEmpty()) continue;
                    try {
                        selected.put(new JSONObject().put("id", o.optString("id").trim())
                                .put("name", o.optString("name", "").trim())
                                .put("comment", o.optString("comment", "").trim()));
                    } catch (Exception ignored) { }
                }
            }
            final String privacy = PersonalInfoStore.privOf(info.optJSONObject("priv"), "communities", ContactStore.PUBLIC);

            GroupsRepo.load(uid, (groups, gErr) -> {
                if (isFinishing()) return;
                if (gErr != null) { sendCached(); return; }
                JSONArray gl = groupsJson(groups);
                prefs().edit().putString(key(uid, "groups"), gl.toString())
                        .putString(key(uid, "selected"), selected.toString())
                        .putString(key(uid, "privacy"), privacy).apply();
                push(gl, selected, privacy, "");
            });
        });
    }

    private void sendCached() {
        SharedPreferences sp = prefs();
        String g = sp.getString(key(uid, "groups"), null);
        if (g == null) { push(new JSONArray(), new JSONArray(), ContactStore.PUBLIC, "offline"); return; }
        try {
            push(new JSONArray(g), new JSONArray(sp.getString(key(uid, "selected"), "[]")),
                    sp.getString(key(uid, "privacy"), ContactStore.PUBLIC), "");
        } catch (Exception e) {
            push(new JSONArray(), new JSONArray(), ContactStore.PUBLIC, "offline");
        }
    }

    private static JSONArray groupsJson(List<GroupItem> groups) {
        JSONArray arr = new JSONArray();
        if (groups == null) return arr;
        java.util.ArrayList<GroupItem> gs = new java.util.ArrayList<>(groups);
        java.util.Collections.sort(gs, (a, b) -> {
            String an = a.name == null ? "" : a.name, bn = b.name == null ? "" : b.name;
            return an.compareToIgnoreCase(bn);
        });
        for (GroupItem g : gs) {
            try {
                arr.put(new JSONObject().put("id", g.id).put("name", g.name == null ? "" : g.name)
                        .put("vis", g.isPublic ? "public" : "private").put("members", g.members));
            } catch (Exception ignored) { }
        }
        return arr;
    }

    private void push(JSONArray groups, JSONArray selected, String privacy, String error) {
        try {
            JSONObject o = new JSONObject().put("groups", groups).put("selected", selected)
                    .put("privacy", privacy).put("error", error);
            js("window.fbGroupsInit&&window.fbGroupsInit(" + JSONObject.quote(o.toString()) + ")");
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- সেভ

    private void save(String json) {
        if (!Net.check(this)) return;
        try {
            JSONObject in = new JSONObject(json);
            JSONArray src = in.optJSONArray("groups");
            String privacy = ContactStore.norm(in.optString("privacy", ContactStore.PUBLIC), ContactStore.PUBLIC);
            final JSONArray out = new JSONArray();
            if (src != null) {
                for (int i = 0; i < src.length(); i++) {
                    JSONObject o = src.optJSONObject(i);
                    if (o == null || o.optString("id", "").trim().isEmpty()) continue;
                    String c = o.optString("comment", "").trim();
                    if (c.length() > 100) c = c.substring(0, 100);
                    out.put(new JSONObject().put("id", o.optString("id").trim())
                            .put("name", o.optString("name", "").trim()).put("comment", c));
                }
            }
            final String priv = privacy;
            PersonalInfoStore.save(new JSONObject().put("communities", out),
                    new JSONObject().put("communities", priv), e -> {
                        if (isFinishing()) return;
                        if (e != null) { js("window.fbGroupsToast&&window.fbGroupsToast(" + JSONObject.quote(e) + ")"); return; }
                        prefs().edit().putString(key(uid, "selected"), out.toString())
                                .putString(key(uid, "privacy"), priv).apply();
                        TopToast.show(this, "Saved!");
                        finish();
                    });
        } catch (Exception ex) {
            js("window.fbGroupsToast&&window.fbGroupsToast('Could not save')");
        }
    }

    private final class Bridge {
        @JavascriptInterface public void load() { h.post(FavoriteGroupsActivity.this::load); }
        @JavascriptInterface public void save(final String json) { h.post(() -> FavoriteGroupsActivity.this.save(json)); }
        @JavascriptInterface public void close() { h.post(FavoriteGroupsActivity.this::finish); }
        @JavascriptInterface public void toast(final String m) { h.post(() -> TopToast.show(FavoriteGroupsActivity.this, m)); }
    }
}

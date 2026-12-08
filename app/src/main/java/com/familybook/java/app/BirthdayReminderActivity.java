package com.familybook.app;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import android.content.res.Configuration;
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
 * 3-dot Menu > Birthday  এবং  Settings > Birthday reminder: assets/birthday_reminder.html WebView-তে খোলে।
 *
 * অফলাইন নিয়ম:
 *  - খোলার আগে SettingsGate দেখে নেয়: নেট না থাকলেও জমানো ডাটা (BirthdayCache) থাকলে পেজ খোলে ও সেই ডাটা দেখায়;
 *    জমানো ডাটা না থাকলে OfflineActivity (assets/offline.html) খোলে। নেট ফিরলে "Try again" চাপলে এই পেজ খোলে।
 *  - পেজ খোলা অবস্থায় Tailwind/ফন্ট আনতে না পারলে WebGuard.Client নিজেই offline.html দেখায়;
 *    সেখানকার "Try again" নেট ফিরলে একই WebView-তে birthday_reminder.html আবার লোড করে।
 *
 * HTML <-> Java:
 *   window.FBBirthday.close() : স্ক্রিন বন্ধ (পেজের Back তীর)
 *   window.FBBirthday.dark()  : অ্যাপ এখন ডার্ক কি
 *   window.FBBirthday.load()  : সেভ করা সেটিং আনে → fbBirthdayLoaded(json, name)
 *   window.FBBirthday.save(j) : Apply-এর সেটিং সেভ (Supabase birthday_settings)
 *   window.FBBirthday.today() : আজ যাদের জন্মদিন (ফলো করা মানুষ) আনে → fbBirthdayTodayLoaded(jsonArray) + fbBirthdayAvatar(uid, dataUri)
 *   window.FBBirthday.sendWish(uid, name, text, card) : পেজের ভেতরের "Say what's good" বক্স থেকে সরাসরি তার টাইমলাইনে পোস্ট (composer খোলে না) → fbWishResult(uid, "ok"|"already"|"error", "wish", err)
 *   window.FBBirthday.postOwn() : নিজের জন্মদিনে (365/365) "Post on timeline" চাপলে Home-এর সাধারণ post composer খোলে
 *   window.FBBirthday.openProfile(uid, name) : তার প্রোফাইল খোলে
 *   window.FBBirthday.editBirthday() : Edit Profile স্ক্রিন খোলে (জন্মতারিখ এডিট)
 *   window.FBBirthday.message(uid, name) : Family Chat-এ সরাসরি মেসেজ (তার "Wishes from followers" বন্ধ থাকলে)
 *   Java -> HTML: fbBirthdayBack() (হার্ডওয়্যার Back: Settings ট্যাব খোলা থাকলে আগে সেটা বন্ধ, true ফেরায়),
 *                 fbTheme(isDark)
 *   window.FBOffline : offline.html-এর জন্য (lang / dark / close / retry)
 */
public class BirthdayReminderActivity extends AppCompatActivity {

    /** "wishes" দিলে পেজ খুলে সরাসরি "Your wishes" অংশে নামে */
    public static final String EXTRA_TARGET = "target";
    private static final String PAGE_URL = "file:///android_asset/birthday_reminder.html";

    private WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (!SupabaseRest.isLoggedIn()) {      // লগইন ছাড়া নিজের জন্মদিনের পেজ নয়
            finish();
            return;
        }

        // নেট নেই আর জমানো ডাটাও নেই → assets/offline.html (SettingsGate সেটাই খোলে); ডাটা থাকলে অফলাইনেও খোলে
        if (!SettingsGate.canOpen("BirthdayReminderActivity")) {
            SettingsGate.open(this, new android.content.Intent(this, BirthdayReminderActivity.class));
            finish();
            return;
        }

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);          // পেজের localStorage (নাইট মোড ইত্যাদি)
        s.setAllowFileAccess(false);           // android_asset এতে আটকায় না
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setTextZoom(100);
        s.setMediaPlaybackRequiresUserGesture(false);   // প্রিভিউর শব্দ (Daf / Blast) বাজাতে

        web.setBackgroundColor(DC.night() ? 0xFF18191A : 0xFFFFFFFF);   // লোডের আগের ফ্ল্যাশ এড়াতে
        web.setWebViewClient(new WebGuard.Client() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // শুধু নিজের asset পেজ; বাইরের লিংকে নেভিগেট করা যাবে না
                return !r.getUrl().toString().startsWith("file:///android_asset/");
            }
        });
        web.addJavascriptInterface(new Bridge(), "FBBirthday");
        web.addJavascriptInterface(new OfflineBridge(), "FBOffline");
        web.loadUrl(PAGE_URL);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web == null) { finish(); return; }
                web.evaluateJavascript("window.fbBirthdayBack?fbBirthdayBack():false", v -> {
                    if (!"true".equals(v)) finish();
                });
            }
        });
    }

    /** ফোনের ডার্ক/লাইট বদলালে পেজও সাথে সাথে বদলায় */
    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (web == null) return;
        web.setBackgroundColor(DC.night() ? 0xFF18191A : 0xFFFFFFFF);
        web.evaluateJavascript("window.fbTheme&&fbTheme(" + DC.night() + ")", null);
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    /** birthday_reminder.html থেকে ডাকা হয় */
    private class Bridge {
        @JavascriptInterface public void close() { h.post(BirthdayReminderActivity.this::finish); }
        @JavascriptInterface public boolean dark() { return DC.night(); }

        /** কোন অংশে নামতে হবে ("wishes" বা খালি) */
        @JavascriptInterface public String target() {
            String t = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_TARGET);
            return t == null ? "" : t;
        }

        /** সেভ করা সেটিং + নাম এনে JS-এর fbBirthdayLoaded(json, name) ডাকে (অফলাইনে জমানো কপি থেকে) */
        @JavascriptInterface public void load() {
            h.post(() -> {
                String cj = BirthdayPrefs.cachedJson(SupabaseRest.uid());      // জমানো কপি আগে — লোডিং ছাড়া সেটিং বসে
                if (cj != null || !BirthdayCache.myName().isEmpty()) pushLoaded(cj, BirthdayCache.myName());
            });
            h.post(() -> BirthdayPrefs.fetch(SupabaseRest.uid(), json -> {
                if (!Net.isOnline()) { pushLoaded(json, BirthdayCache.myName()); return; }
                PostOps.loadMyName(SupabaseRest.uid(), name -> pushLoaded(json, name));
            }));
        }

        private void pushLoaded(String json, String name) {
            if (web == null) return;
            web.evaluateJavascript("window.fbBirthdayLoaded&&fbBirthdayLoaded("
                    + org.json.JSONObject.quote(json == null ? "" : json) + ","
                    + org.json.JSONObject.quote(name == null ? "" : name) + ")", null);
        }

        /** Apply চাপলে: পুরো সেটিং JSON সেভ (প্রোফাইলে সবাই এটা পড়ে) */
        @JavascriptInterface public void save(final String json) {
            h.post(() -> BirthdayPrefs.save(json));
        }

        /** আজ যাদের জন্মদিন: তালিকা পাঠায়, তারপর একে একে ছোট প্রোফাইল ছবি (HTML সরাসরি ছবি আনতে পারে না) */
        @JavascriptInterface public void today() {
            h.post(() -> {
                if (!Net.isOnline()) {                  // অফলাইন: জমানো তালিকা থেকে আজকের জন্মদিন
                    pushToday(BirthdayCache.todayFromCache(), null);
                    return;
                }
                pushToday(BirthdayCache.todayFromCache(), null);     // জমানো তালিকা সাথে সাথে; নতুন তালিকা এলে বদলে যায়
                BirthdayToday.load(true, found -> checkSettings(found, list -> {
                    if (web == null) return;
                    JSONArray a = new JSONArray();
                    for (BirthdayToday.Person p : list) {
                        try {
                            a.put(new JSONObject().put("uid", p.uid).put("name", p.name == null ? "" : p.name)
                                    .put("mode", p.mode).put("wished", p.wished));
                        } catch (Exception ignored) { }
                    }
                    BirthdayCache.saveToday(a);
                    pushToday(a, list);
                }));
            });
        }

        private void pushToday(JSONArray a, java.util.List<BirthdayToday.Person> list) {
            if (web == null) return;
            web.evaluateJavascript("window.fbBirthdayTodayLoaded&&fbBirthdayTodayLoaded("
                    + JSONObject.quote(a.toString()) + ")", null);
            BirthdayToday.markSeen(BirthdayReminderActivity.this);   // নোটিফিকেশনের নীল ডট চলে যায়
            if (list != null) {
                for (BirthdayToday.Person p : list) sendAvatar(p);
            } else {
                for (int i = 0; i < a.length(); i++) {
                    BirthdayToday.Person p = new BirthdayToday.Person();
                    p.uid = a.optJSONObject(i) == null ? null : a.optJSONObject(i).optString("uid");
                    sendAvatar(p);                         // অফলাইনে জমানো ছবি
                }
            }
        }

        /** নিজের নাম, জন্মতারিখ, আসল প্রোফাইল ছবি (অফলাইনে জমানো কপি) */
        @JavascriptInterface public void me() {
            h.post(() -> BirthdayCache.fetchMe(out -> {
                if (web == null || out == null) return;
                try {
                    JSONObject o = new JSONObject(out);
                    web.evaluateJavascript("window.fbMeLoaded&&fbMeLoaded(" + JSONObject.quote(out) + ")", null);
                    BirthdayToday.Person p = new BirthdayToday.Person();
                    p.uid = o.optString("uid");
                    p.avatarKey = o.optString("avatarKey", "");
                    sendAvatar(p);
                } catch (Exception ignored) { }
            }, true));
        }

        /** Follower + Following সবার জন্মতারিখ (অফলাইনে জমানো তালিকা + চলতি মাসের গত হওয়া জন্মদিনের wished ও privacy স্ট্যাটাসসহ) */
        @JavascriptInterface public void upcoming() {
            h.post(() -> BirthdayCache.fetchUpcoming(body -> {
                if (web == null || body == null) return;
                pushUpcomingEnriched(body);
                try {
                    JSONArray a = new JSONArray(body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        BirthdayToday.Person p = new BirthdayToday.Person();
                        p.uid = o.optString("uid");
                        p.avatarKey = o.isNull("avatar_key") ? null : o.optString("avatar_key");
                        sendAvatar(p);
                    }
                } catch (Exception ignored) { }
            }, true));
        }

        private void pushUpcomingEnriched(final String body) {
            if (web == null || body == null) return;
            try {
                final JSONArray a = new JSONArray(body);
                java.util.Calendar cal = java.util.Calendar.getInstance();
                int curMonth = cal.get(java.util.Calendar.MONTH) + 1;
                int curDay = cal.get(java.util.Calendar.DAY_OF_MONTH);
                int curYear = cal.get(java.util.Calendar.YEAR);

                final java.util.List<String> pastMonthUids = new java.util.ArrayList<>();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    String uid = o.optString("uid", "");
                    if (uid.isEmpty()) continue;
                    // ক্যাশ থেকে আগেই wished স্টেট বসানো
                    if (BirthdayCache.isWishedInMonth(uid)) o.put("wished", true);
                    String[] p = o.optString("dob", "").trim().split("/");
                    if (p.length == 3) {
                        try {
                            int d = Integer.parseInt(p[0]);
                            int m = Integer.parseInt(p[1]);
                            if (m == curMonth && d < curDay) {
                                pastMonthUids.add(uid);
                            }
                        } catch (Exception ignored) { }
                    }
                }

                // সাথে সাথে রেন্ডার করে দেখানো
                web.evaluateJavascript("window.fbUpcomingLoaded&&fbUpcomingLoaded(" + JSONObject.quote(a.toString()) + ")", null);

                // অনলাইনে থাকলে চলতি মাসের গত হওয়া জন্মদিনগুলোর wished ও birthday_settings যাচাই
                final String me = SupabaseRest.uid();
                if (!Net.isOnline() || pastMonthUids.isEmpty() || me == null) return;

                StringBuilder in = new StringBuilder();
                for (String u : pastMonthUids) in.append(in.length() > 0 ? "," : "").append(u);
                final String inStr = in.toString();
                String since = curYear + "-01-01T00:00:00Z";

                SupabaseRest.call("GET", "/rest/v1/posts?user_id=eq." + me + "&birthday_for=in.(" + inStr
                        + ")&status=neq.trashed&created_at=gte." + since + "&select=id,birthday_for", null, null, true, r -> {
                    if (r.ok()) {
                        try {
                            JSONArray posts = new JSONArray(r.body);
                            java.util.Set<String> wishedSet = new java.util.HashSet<>();
                            for (int k = 0; k < posts.length(); k++) {
                                JSONObject po = posts.optJSONObject(k);
                                if (po == null) continue;
                                BirthdayPosts.addWish(po.optString("id"));
                                String to = po.optString("birthday_for", "");
                                if (!to.isEmpty()) {
                                    wishedSet.add(to);
                                    BirthdayCache.markWishedInMonth(to);
                                }
                            }
                            for (int i = 0; i < a.length(); i++) {
                                JSONObject o = a.optJSONObject(i);
                                if (o != null && wishedSet.contains(o.optString("uid"))) {
                                    o.put("wished", true);
                                }
                            }
                        } catch (Exception ignored) { }
                    }

                    // প্রাইভেসি সেটিং (followersWishes বন্ধ থাকলে mode = "message")
                    SupabaseRest.call("GET", "/rest/v1/birthday_settings?user_id=in.(" + inStr + ")&select=user_id,prefs",
                            null, null, true, r2 -> {
                        if (r2.ok()) {
                            try {
                                JSONArray sa = new JSONArray(r2.body);
                                for (int k = 0; k < sa.length(); k++) {
                                    JSONObject so = sa.optJSONObject(k);
                                    if (so == null) continue;
                                    JSONObject pr = so.optJSONObject("prefs");
                                    if (pr == null || pr.optBoolean("followersWishes", true)) continue;
                                    String targetUid = so.optString("user_id");
                                    for (int i = 0; i < a.length(); i++) {
                                        JSONObject o = a.optJSONObject(i);
                                        if (o != null && targetUid.equals(o.optString("uid"))) {
                                            o.put("mode", "message");
                                        }
                                    }
                                }
                            } catch (Exception ignored) { }
                        }
                        if (web != null) {
                            web.evaluateJavascript("window.fbUpcomingLoaded&&fbUpcomingLoaded(" + JSONObject.quote(a.toString()) + ")", null);
                        }
                    });
                });
            } catch (Exception ignored) {
                web.evaluateJavascript("window.fbUpcomingLoaded&&fbUpcomingLoaded(" + JSONObject.quote(body) + ")", null);
            }
        }

        /** দেখানোর আগে প্রত্যেকের সর্বশেষ সেটিং যাচাই: "Wishes from followers" অফ হলে message */
        private void checkSettings(final java.util.List<BirthdayToday.Person> list, final BirthdayToday.Cb done) {
            if (list.isEmpty()) { done.on(list); return; }
            StringBuilder in = new StringBuilder();
            for (BirthdayToday.Person p : list) in.append(in.length() > 0 ? "," : "").append(p.uid);
            SupabaseRest.call("GET", "/rest/v1/birthday_settings?user_id=in.(" + in + ")&select=user_id,prefs",
                    null, null, true, r -> {
                if (r.ok()) {
                    try {
                        JSONArray a = new JSONArray(r.body);
                        // সার্ভারের দেওয়া mode (যেমন আমি তাকে ফলো করি না → message) রেখে দিই; শুধু তার "Wishes from followers" অফ হলে message
                        for (int i = 0; i < a.length(); i++) {
                            JSONObject o = a.getJSONObject(i);
                            JSONObject pr = o.optJSONObject("prefs");
                            if (pr == null || pr.optBoolean("followersWishes", true)) continue;
                            for (BirthdayToday.Person p : list)
                                if (p.uid.equals(o.optString("user_id"))) p.mode = "message";
                        }
                    } catch (Exception ignored) { }
                }
                done.on(list);
            });
        }

        /** আগে জমানো ছবি (অফলাইনেও চলে) তখনই পাঠায়; নেট থাকলে নতুন ছবি এনে আবার জমিয়ে পাঠায় */
        private void sendAvatar(final BirthdayToday.Person p) {
            if (p == null || p.uid == null || p.uid.isEmpty()) return;
            String cached = BirthdayCache.avatar(p.uid);
            if (cached != null) pushAvatar(p.uid, cached);
            if (!Net.isOnline() || p.avatarKey == null || p.avatarKey.isEmpty()) return;
            BirthdayCache.fetchAvatar(p.uid, p.avatarKey, uri -> { if (uri != null) pushAvatar(p.uid, uri); });
        }

        private void pushAvatar(String uid, String uri) {
            if (web == null) return;
            web.evaluateJavascript("window.fbBirthdayAvatar&&fbBirthdayAvatar("
                    + JSONObject.quote(uid) + "," + JSONObject.quote(uri) + ")", null);
        }

        /**
         * পেজের ভেতরের বক্স থেকে শুভেচ্ছা: composer না খুলে সরাসরি সাধারণ পোস্ট (posts.birthday_for সহ, public)।
         * ফল জানানো হয় fbWishResult(uid, code, "wish", err) দিয়ে।
         */
        @JavascriptInterface public void sendWish(final String uid, final String name, final String text, final int card) {
            h.post(() -> {
                final String t = text == null ? "" : text.trim();
                if (t.isEmpty()) { wishResult(uid, "error", "Write your wish first."); return; }
                if (!Net.isOnline()) { wishResult(uid, "error", "No internet connection."); return; }
                if (PostQueue.isBusy()) { wishResult(uid, "error", "Your previous post is still uploading. Please wait."); return; }
                PostOps.loadMyName(SupabaseRest.uid(), myName -> {
                    if (web == null) return;
                    if (PostQueue.isBusy()) { wishResult(uid, "error", "Your previous post is still uploading. Please wait."); return; }
                    PostQueue.Job j = new PostQueue.Job();
                    j.uid = SupabaseRest.uid();
                    j.authorName = myName;
                    j.text = t;
                    j.privacy = "friends";   // শুভেচ্ছা: Friends (Followers)
                    j.birthdayFor = uid;
                    j.birthdayCard = card >= 1 && card <= BirthdayCards.COUNT ? card : 0;   // 0 = কার্ড ছাড়া (ক্রস দেওয়া / ৩০ অক্ষরের বেশি)
                    PostQueue.start(getApplicationContext(), j);
                    watchWish(uid);
                });
            });
        }

        /** নিজের জন্মদিনে: Home-এর মতো সাধারণ post composer (\"What's good\"), পোস্ট হয় নিজের টাইমলাইনে */
        @JavascriptInterface public void postOwn() {
            h.post(() -> PostOps.loadMyName(SupabaseRest.uid(), myName -> {
                if (isFinishing() || isDestroyed()) return;
                startActivity(new android.content.Intent(BirthdayReminderActivity.this, NewPostActivity.class)
                        .putExtra("name", myName == null ? "" : myName)
                        .putExtra("pickPhoto", false));
            }));
        }

        /** PostQueue-র অবস্থা দেখে (listener ছোঁয়া ছাড়া, যাতে Home-এর বার না বিগড়ায়) ফল জানায় */
        private void watchWish(final String uid) {
            final long t0 = System.currentTimeMillis();
            h.postDelayed(new Runnable() {
                @Override public void run() {
                    if (web == null) return;
                    if (!PostQueue.isBusy()) {                    // জব শেষ = পোস্ট হয়েছে
                        BirthdayToday.markWished(uid);
                        BirthdayCache.markWishedInMonth(uid);
                        wishResult(uid, "ok", "");
                        return;
                    }
                    if (PostQueue.isFailed() || PostQueue.isWaiting()) {
                        String err = PostQueue.isWaiting() ? "No internet connection." : PostQueue.error();
                        boolean already = err != null && err.toLowerCase(java.util.Locale.ROOT).contains("already");
                        PostQueue.dismiss();
                        wishResult(uid, already ? "already" : "error", already ? "" : (err == null ? "Could not send. Try again." : err));
                        return;
                    }
                    if (System.currentTimeMillis() - t0 > 30000) {
                        wishResult(uid, "error", "Taking too long. Please check again in a moment.");
                        return;
                    }
                    h.postDelayed(this, 300);
                }
            }, 300);
        }

        private void wishResult(String uid, String code, String err) {
            if (web == null) return;
            web.evaluateJavascript("window.fbWishResult&&fbWishResult(" + JSONObject.quote(uid) + ","
                    + JSONObject.quote(code) + ",\"wish\"," + JSONObject.quote(err == null ? "" : err) + ")", null);
        }

        @JavascriptInterface public void message(final String uid, final String name) {
            h.post(() -> FamilyChatOpen.open(BirthdayReminderActivity.this, uid, name));
        }

        /** Edit Birthday: Edit Profile স্ক্রিন খোলে (জন্মতারিখ সেখানে বদলানো যায়) */
        @JavascriptInterface public void editBirthday() {
            h.post(() -> startActivity(new android.content.Intent(BirthdayReminderActivity.this, EditProfileInfoActivity.class)));
        }

        @JavascriptInterface public void openProfile(final String uid, final String name) {
            h.post(() -> ProfileActivity.open(BirthdayReminderActivity.this, uid, name));
        }
    }

    /** offline.html এই WebView-তে দেখালে তার দরকারি ফাংশন */
    private class OfflineBridge {
        @JavascriptInterface public String lang() {
            String t = LanguagePrefs.tag(LanguagePrefs.getApp(BirthdayReminderActivity.this));
            if (t == null) return "en";
            int i = t.indexOf('-');
            return i > 0 ? t.substring(0, i) : t;
        }

        @JavascriptInterface public boolean dark() { return DC.night(); }

        @JavascriptInterface public void close() { h.post(BirthdayReminderActivity.this::finish); }

        /** Try again: নেট থাকলে birthday_reminder.html আবার লোড, নয়তো JS-কে জানায় এখনো নেট নেই */
        @JavascriptInterface public void retry() {
            h.post(() -> {
                if (web == null) return;
                if (Net.isOnline()) {
                    SettingsGate.warm();
                    web.loadUrl(PAGE_URL);
                } else {
                    web.evaluateJavascript("window.fbStillOffline&&fbStillOffline()", null);
                }
            });
        }
    }
}

package com.familybook.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import android.util.Base64;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Creator Dashboard: assets/dashboard/overview.html (WebView)।
 * পেজ, CSS ও ফন্ট সবই assets-এ, তাই নেট ছাড়াও খোলে ও CSS ভাঙে না।
 * 3-dot menu ও Profile-এর Dashboard চাপলে এটা খোলে: DashboardActivity.open(context)।
 *
 * HTML <-> Java (window.FBDash):
 *   close()                         — স্ক্রিন বন্ধ
 *   open(what)                      — settings | status | problem | rules (আসল অ্যাপ-স্ক্রিন)
 *   load()                          — আসল ডাটা আনে (Supabase) → JS: window.fbDashData(obj)
 *   activity()                      — Community > Members Activity → JS: window.fbActivity(obj)
 *   comments() / likeComment(id,on) — Community > Comments → JS: window.fbComments(obj), fbCommentLiked(id,ok,msg,on)
 *   openBirthdays()                 — Birthday reminder > Others Birthday > This Month
 *   openChat(uid,name)              — Top commenters > Messenger বাটন → Family Chat
 *   reply(parentId, postId, toUid, text) — কমেন্টে আসল রিপ্লাই → JS: window.fbDashReplied(parentId, ok, msg)
 *   stats(force)                    — Analytics / Content / Monitize-এর আসল ডাটা → JS: window.fbStats(obj)
 *   collabs() / trending()          — Collaborations / Inspiration hub → JS: fbCollabs / fbTrending
 *   challengesLoad() / challengeSave(level, started, completed, manual) — Weekly challenges (challenge_progress টেবিল)
 *   thumb(id, key)                  — থাম্বনেইল → JS: fbThumb(id, dataUrl)
 *   openPost / openStats / openShort / compose / createShort / createMemory / playlists / payout — আসল অ্যাপ-স্ক্রিন
 *   (createShort / createMemory সাপ্তাহিক আপলোড কোটা মেনে চলে — UploadQuota)
 * Family A.i ও Family Education এখনো "Coming soon" (HTML-এ); বাকি সব আসল ডাটা ও Family Book নিয়মে।
 * Back বাটন: পেজের ইতিহাস থাকলে এক পেজ পিছনে, না থাকলে স্ক্রিন বন্ধ।
 */
public class DashboardActivity extends AppCompatActivity {

    static final String EXTRA_PAGE = "page";
    private static final String BASE = "file:///android_asset/dashboard/";

    private WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());
    private String myName = "";
    private boolean loading = false;

    public static void open(Context c) { open(c, "overview"); }

    @Override protected void onResume() {
        super.onResume();
        if (web != null) web.evaluateJavascript("window.fbResume&&fbResume()", null);
    }

    /** page: overview | analytics | content | community | monitize | activity_status_updates | weekly_challenges */
    public static void open(Context c, String page) {
        c.startActivity(new Intent(c, DashboardActivity.class).putExtra(EXTRA_PAGE, page));
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Me.isLoggedIn() || Me.uid() == null) { finish(); return; }

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);          // file:///android_asset তবুও চলে
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setTextZoom(100);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        web.setBackgroundColor(0xFFF1F5F9);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // শুধু অ্যাপের নিজের dashboard পেজ; বাইরের লিংক খোলে না
                return !r.getUrl().toString().startsWith(BASE);
            }
        });
        web.addJavascriptInterface(new Bridge(), "FBDash");

        String page = getIntent().getStringExtra(EXTRA_PAGE);
        if (page == null || !page.matches("overview|analytics|content|community|monitize|activity_status_updates|weekly_challenges")) page = "overview";
        web.loadUrl(BASE + page + ".html");

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web != null && web.canGoBack()) web.goBack(); else finish();
            }
        });
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (web != null) {
            web.removeJavascriptInterface("FBDash");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }


    // ------------------------------------------------------------------ আসল ডাটা

    private void js(final String code) {
        if (web != null) web.evaluateJavascript(code, null);
    }

    private static String lit(String s) { return JSONObject.quote(s == null ? "" : s); }

    private final java.util.Set<String> replyBusy = new java.util.HashSet<>();   // এই কমেন্টে রিপ্লাই যাচ্ছে

    private void sendReply(final String parentId, final String postId, final String toUid, String text) {
        if (parentId != null && replyBusy.contains(parentId)) return;
        final String me = Me.uid();
        final String t = text == null ? "" : text.trim();
        if (me == null || parentId == null || postId == null || t.isEmpty()) {
            js("window.fbDashReplied&&fbDashReplied(" + lit(parentId) + ",false," + lit("Write something first") + ")");
            return;
        }
        try {
            JSONObject row = new JSONObject()
                    .put("post_id", postId)
                    .put("user_id", me)
                    .put("author_name", myName)
                    .put("text", t)
                    .put("parent_id", parentId);
            replyBusy.add(parentId);
            SupabaseRest.call("POST", "/rest/v1/comments", row.toString(), "return=minimal", true, r -> {
                replyBusy.remove(parentId);
                if (web == null) return;
                if (r.ok()) {
                    if (toUid != null && !toUid.isEmpty()) NotificationHelper.send(toUid, "comment", postId);
                    js("window.fbDashReplied&&fbDashReplied(" + lit(parentId) + ",true,\"\")");
                } else {
                    js("window.fbDashReplied&&fbDashReplied(" + lit(parentId) + ",false," + lit(SupabaseRest.errorText(r)) + ")");
                }
            });
        } catch (Exception e) {
            replyBusy.remove(parentId);
            js("window.fbDashReplied&&fbDashReplied(" + lit(parentId) + ",false," + lit("Reply could not be sent") + ")");
        }
    }

    private interface Rows { void on(boolean ok, JSONArray rows); }

    private static void get(String path, final Rows cb) {
        SupabaseRest.call("GET", path, null, null, true, r -> {
            JSONArray a = new JSONArray();
            if (r.ok()) {
                try { a = new JSONArray(r.body); } catch (Exception ignored) { }
            }
            cb.on(r.ok(), a);
        });
    }

    private static String ids(List<String> l, int max) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < l.size() && i < max; i++) {
            if (i > 0) b.append(',');
            b.append(l.get(i));
        }
        return b.toString();
    }

    private static String str(JSONObject o, String k) {
        return o.isNull(k) ? null : o.optString(k, null);
    }

    private static long ts(JSONObject o, String k) {
        String v = str(o, k);
        return v == null ? 0 : NotificationItem.parseIso(v);
    }

    private static long startOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** R2 ছবি → ছোট JPEG data-URL (WebView-তে দেখানোর জন্য); না পেলে "" */
    private void imageData(String key, final int px, final java.util.function.Consumer<String> done) {
        if (key == null || key.isEmpty()) { done.accept(""); return; }
        Media.loadBitmap(key, bm -> {
            if (bm == null) { done.accept(""); return; }
            try {
                int w = bm.getWidth(), hgt = bm.getHeight();
                float sc = Math.min(1f, (float) px / Math.max(w, hgt));
                Bitmap small = sc < 1f ? Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(w * sc)),
                        Math.max(1, Math.round(hgt * sc)), true) : bm;
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                small.compress(Bitmap.CompressFormat.JPEG, 80, bo);
                done.accept("data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP));
            } catch (Throwable t) {
                done.accept("");
            }
        }, (a, b2) -> done.accept(""));
    }

    private void loadAll() {
        final String me = Me.uid();
        if (me == null || loading) return;
        loading = true;

        final JSONObject out = new JSONObject();
        final long weekAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        final int[] pending = {4};
        final List<String> postIds = new ArrayList<>();
        final JSONArray posts = new JSONArray();
        final JSONArray shorts = new JSONArray();
        final JSONArray followers = new JSONArray();
        final String[] avatarKey = {null};
        final boolean[] followersDated = {true};
        final long[] today = {startOfToday()};

        final Runnable stageB = () -> {
            // posts: নতুন → পুরনো; আইডি লিস্ট
            final JSONArray reactions = new JSONArray();
            final JSONArray unanswered = new JSONArray();
            final int[] left = {2};
            final Runnable finish = () -> {
                if (--left[0] > 0) return;
                try {
                    out.put("reactions", reactions);
                    out.put("comments", unanswered);
                    out.put("ok", true);
                } catch (Exception ignored) { }
                final String latestKey = out.optString("_latestKey", "");
                out.remove("_latestKey");
                imageData(avatarKey[0], 160, av -> imageData(latestKey, 420, im -> {
                    try {
                        out.put("avatar", av);
                        JSONObject lp = out.optJSONObject("latest");
                        if (lp != null) lp.put("image", im);
                    } catch (Exception ignored) { }
                    loading = false;
                    final String data = out.toString().replace("\u2028", " ").replace("\u2029", " ");
                    UploadQuota.load(q -> {
                        String quota = !q.known ? "null" : "{p:" + (q.textUsed + q.photoUsed + q.gifUsed)
                                + ",pm:" + (q.textLimit + q.photoLimit + q.gifLimit)
                                + ",s:" + (q.shortUsed + q.videoUsed) + ",sm:" + (q.shortLimit + q.videoLimit) + "}";
                        js("(function(d){d.quota=" + quota + ";window.fbDashData&&fbDashData(d)})(" + data + ")");
                    });
                }));
            };

            if (postIds.isEmpty()) {
                left[0] = 1;
                finish.run();
                return;
            }
            final String in = ids(postIds, 150);

            // রিঅ্যাকশন (অন্যদের, আমার পোস্টে)
            get("/rest/v1/post_reactions?post_id=in.(" + in + ")&user_id=neq." + me + "&select=post_id,created_at&limit=20000", (ok, rows) -> {
                if (!ok) {
                    get("/rest/v1/post_reactions?post_id=in.(" + in + ")&user_id=neq." + me + "&select=post_id&limit=20000", (ok2, rows2) -> {
                        try { out.put("reactionsDated", false); } catch (Exception ignored) { }
                        for (int i = 0; i < rows2.length(); i++) reactions.put(0L);
                        finish.run();
                    });
                    return;
                }
                try { out.put("reactionsDated", true); } catch (Exception ignored) { }
                for (int i = 0; i < rows.length(); i++) reactions.put(ts(rows.optJSONObject(i), "created_at"));
                finish.run();
            });

            // উত্তর-না-দেওয়া কমেন্ট (আমার পোস্টে অন্যের টপ-লেভেল কমেন্ট, যেগুলোর রিপ্লাই আমি দিইনি)
            get("/rest/v1/comments?post_id=in.(" + in + ")&user_id=neq." + me
                    + "&parent_id=is.null&order=created_at.desc&limit=60&select=id,post_id,user_id,author_name,text,created_at", (ok, crow) -> {
                if (!ok || crow.length() == 0) { finish.run(); return; }
                final List<String> cids = new ArrayList<>();
                for (int i = 0; i < crow.length(); i++) cids.add(crow.optJSONObject(i).optString("id"));
                get("/rest/v1/comments?parent_id=in.(" + ids(cids, 60) + ")&user_id=eq." + me + "&select=parent_id", (ok2, mine) -> {
                    Set<String> answered = new HashSet<>();
                    for (int i = 0; i < mine.length(); i++) answered.add(mine.optJSONObject(i).optString("parent_id"));
                    final List<JSONObject> todo = new ArrayList<>();
                    for (int i = 0; i < crow.length(); i++) {
                        JSONObject c = crow.optJSONObject(i);
                        if (!answered.contains(c.optString("id"))) todo.add(c);
                    }
                    final int total = todo.size();
                    final List<String> uids = new ArrayList<>();
                    final int shown = Math.min(total, 5);
                    for (int i = 0; i < shown; i++) {
                        String u = todo.get(i).optString("user_id");
                        if (!uids.contains(u)) uids.add(u);
                    }
                    try { out.put("unansweredTotal", total); } catch (Exception ignored) { }
                    if (shown == 0) { finish.run(); return; }
                    get("/rest/v1/profiles?id=in.(" + ids(uids, 10) + ")&select=id,name", (ok3, pr) -> {
                        Map<String, String> nm = new HashMap<>();
                        for (int i = 0; i < pr.length(); i++) nm.put(pr.optJSONObject(i).optString("id"), str(pr.optJSONObject(i), "name"));
                        for (int i = 0; i < shown; i++) {
                            JSONObject c = todo.get(i);
                            try {
                                String n = nm.get(c.optString("user_id"));
                                if (n == null || n.isEmpty()) n = str(c, "author_name");
                                unanswered.put(new JSONObject()
                                        .put("id", c.optString("id"))
                                        .put("postId", c.optString("post_id"))
                                        .put("uid", c.optString("user_id"))
                                        .put("name", n == null ? "" : n)
                                        .put("text", str(c, "text") == null ? "" : str(c, "text"))
                                        .put("t", ts(c, "created_at")));
                            } catch (Exception ignored) { }
                        }
                        finish.run();
                    });
                });
            });
        };

        final Runnable stageA = () -> {
            if (--pending[0] > 0) return;
            try {
                out.put("followers", followers);
                out.put("followersDated", followersDated[0]);
                out.put("posts", posts);
                out.put("shorts", shorts);
                out.put("now", System.currentTimeMillis());
                out.put("today", today[0]);
                out.put("weekAgo", weekAgo);
            } catch (Exception ignored) { }
            stageB.run();
        };

        // প্রোফাইল
        get("/rest/v1/profiles?id=eq." + me + "&select=name,username,avatar_key&limit=1", (ok, rows) -> {
            JSONObject p = rows.optJSONObject(0);
            try {
                if (p != null) {
                    myName = str(p, "name") == null ? "" : str(p, "name");
                    avatarKey[0] = str(p, "avatar_key");
                    out.put("name", myName);
                    out.put("username", str(p, "username") == null ? "" : str(p, "username"));
                } else {
                    out.put("name", "").put("username", "");
                }
            } catch (Exception ignored) { }
            stageA.run();
        });

        // ফলোয়ার (created_at থাকলে ট্রেন্ডের জন্য)
        get("/rest/v1/follows?followee_id=eq." + me + "&select=created_at&limit=100000", (ok, rows) -> {
            if (ok) {
                for (int i = 0; i < rows.length(); i++) followers.put(ts(rows.optJSONObject(i), "created_at"));
                stageA.run();
            } else {
                followersDated[0] = false;
                get("/rest/v1/follows?followee_id=eq." + me + "&select=follower_id&limit=100000", (ok2, rows2) -> {
                    for (int i = 0; i < rows2.length(); i++) followers.put(0L);
                    stageA.run();
                });
            }
        });

        // পোস্ট (কার্ড ভিউ থেকে গণনাসহ)
        get("/rest/v1/post_cards_g?user_id=eq." + me + "&status=neq.trashed&order=created_at.desc&limit=1000"
                + "&select=id,text,hashtags,privacy,created_at,like_count,view_count,comment_count,share_count", (ok, rows) -> {
            int topViews = -1;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                postIds.add(o.optString("id"));
                try {
                    // সবচেয়ে বেশি ভিউয়ের পোস্ট (Updates > "Share your top performing post")
                    String ttx = str(o, "text") == null ? "" : str(o, "text").trim();
                    if (o.optInt("view_count", 0) > topViews && !ttx.isEmpty()) {
                        topViews = o.optInt("view_count", 0);
                        out.put("top", new JSONObject().put("id", o.optString("id"))
                                .put("text", clip(ttx, 60)).put("views", topViews));
                    }
                    posts.put(new JSONObject()
                            .put("t", ts(o, "created_at"))
                            .put("views", o.optInt("view_count", 0)));
                    if (i == 0) {
                        out.put("latest", new JSONObject()
                                .put("id", o.optString("id"))
                                .put("text", str(o, "text") == null ? "" : str(o, "text"))
                                .put("tags", str(o, "hashtags") == null ? "" : str(o, "hashtags"))
                                .put("privacy", str(o, "privacy") == null ? "public" : str(o, "privacy"))
                                .put("t", ts(o, "created_at"))
                                .put("views", o.optInt("view_count", 0))
                                .put("reactions", o.optInt("like_count", 0))
                                .put("comments", o.optInt("comment_count", 0))
                                .put("shares", o.optInt("share_count", 0)));
                    }
                } catch (Exception ignored) { }
            }
            if (rows.length() > 0) {
                // সবচেয়ে নতুন পোস্টের ছবির key
                get("/rest/v1/posts?id=eq." + rows.optJSONObject(0).optString("id") + "&select=image_key&limit=1", (ok2, r2) -> {
                    JSONObject p = r2.optJSONObject(0);
                    try { out.put("_latestKey", p == null || str(p, "image_key") == null ? "" : str(p, "image_key")); }
                    catch (Exception ignored) { }
                    stageA.run();
                });
            } else {
                stageA.run();
            }
        });

        // শর্টস
        get("/rest/v1/shorts?user_id=eq." + me + "&status=neq.deleted&limit=1000&select=created_at,views", (ok, rows) -> {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                try {
                    shorts.put(new JSONObject().put("t", ts(o, "created_at")).put("views", o.optLong("views", 0)));
                } catch (Exception ignored) { }
            }
            stageA.run();
        });
    }


    // ================================================================== Community > Comments

    private boolean commentsLoading = false;

    private static final java.util.regex.Pattern BN_QUESTION = java.util.regex.Pattern.compile(
            "(?<![\\p{L}\\p{M}])(কি|কী|কেন|কিভাবে|কীভাবে|কোথায়|কবে|কে|কত|কোন|কোনটা)(?![\\p{L}\\p{M}])");

    private static boolean isQuestion(String t) {
        return t.indexOf('?') >= 0 || t.indexOf('\u061F') >= 0 || t.indexOf('\uFF1F') >= 0
                || BN_QUESTION.matcher(t).find();
    }

    /**
     * Comments পেজ: আমার পোস্টে অন্যের টপ-লেভেল কমেন্ট (নতুন → পুরনো, সর্বোচ্চ ৮০) + পোস্টের ছবি/শিরোনাম
     * + কমেন্টারের ছোট অ্যাভাটার + ক্যাটাগরি ফ্ল্যাগ।
     * → JS: window.fbComments({posts:[{id,title,t,img}],
     *        comments:[{id,postId,uid,name,img,text,t,liked,replied,follower,important,q,mention,tag}], ok})
     */
    private void loadComments() {
        final String me = Me.uid();
        if (me == null || commentsLoading) return;
        commentsLoading = true;
        final Set<String> followers = new HashSet<>();
        final String[] mine = {"", ""};
        final int[] pending = {2};
        final Runnable next = () -> { if (--pending[0] == 0) loadCommentRows(me, followers, mine); };
        get("/rest/v1/profiles?id=eq." + me + "&select=name,username&limit=1", (ok, rows) -> {
            JSONObject p = rows.optJSONObject(0);
            if (p != null) {
                String n = str(p, "name"), u = str(p, "username");
                mine[0] = n == null ? "" : n.trim();
                mine[1] = u == null ? "" : u.trim();
            }
            next.run();
        });
        get("/rest/v1/follows?followee_id=eq." + me + "&select=follower_id&limit=100000", (ok, rows) -> {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                if (o != null) followers.add(o.optString("follower_id"));
            }
            next.run();
        });
    }

    private void sendComments(JSONArray posts, JSONArray comments, boolean ok) {
        commentsLoading = false;
        try {
            JSONObject out = new JSONObject();
            out.put("posts", posts);
            out.put("comments", comments);
            out.put("ok", ok);
            js("window.fbComments&&fbComments(" + out.toString().replace("\u2028", " ").replace("\u2029", " ") + ")");
        } catch (Exception ignored) { }
    }

    private void loadCommentRows(final String me, final Set<String> followers, final String[] mine) {
        get("/rest/v1/post_cards_g?user_id=eq." + me + "&status=neq.trashed&order=created_at.desc&limit=150"
                + "&select=id,text,created_at", (ok, prow) -> {
            if (!ok || prow.length() == 0) { sendComments(new JSONArray(), new JSONArray(), ok); return; }
            final Map<String, JSONObject> postMap = new HashMap<>();
            final List<String> pids = new ArrayList<>();
            for (int i = 0; i < prow.length(); i++) {
                JSONObject o = prow.optJSONObject(i);
                if (o == null) continue;
                pids.add(o.optString("id"));
                postMap.put(o.optString("id"), o);
            }
            final Set<String> tagPosts = new HashSet<>();
            final Set<String> completePosts = new HashSet<>();
            loadPostFlags(me, pids, postMap, tagPosts, completePosts, () ->
            get("/rest/v1/comments?post_id=in.(" + ids(pids, 150) + ")&user_id=neq." + me
                    + "&parent_id=is.null&order=created_at.desc&limit=120"
                    + "&select=id,post_id,user_id,author_name,text,created_at", (ok2, crow) -> {
                if (!ok2 || crow.length() == 0) { sendComments(new JSONArray(), new JSONArray(), ok2); return; }
                final List<String> cids = new ArrayList<>();
                final List<String> uids = new ArrayList<>();
                for (int i = 0; i < crow.length(); i++) {
                    JSONObject c = crow.optJSONObject(i);
                    if (c == null) continue;
                    cids.add(c.optString("id"));
                    String u = c.optString("user_id");
                    if (!uids.contains(u)) uids.add(u);
                }
                final Set<String> answered = new HashSet<>();
                final Set<String> likedByMe = new HashSet<>();
                final Map<String, String[]> prof = new HashMap<>();
                final int[] left = {3};
                final Runnable stage = () -> {
                    if (--left[0] > 0) return;
                    buildCommentJson(me, followers, mine, postMap, crow, answered, likedByMe, prof, tagPosts, completePosts);
                };
                get("/rest/v1/comments?parent_id=in.(" + ids(cids, 80) + ")&user_id=eq." + me + "&select=parent_id", (ok3, r1) -> {
                    for (int i = 0; i < r1.length(); i++) {
                        JSONObject o = r1.optJSONObject(i);
                        if (o != null) answered.add(o.optString("parent_id"));
                    }
                    stage.run();
                });
                get("/rest/v1/comment_reactions?comment_id=in.(" + ids(cids, 80) + ")&user_id=eq." + me + "&select=comment_id", (ok4, r2) -> {
                    for (int i = 0; i < r2.length(); i++) {
                        JSONObject o = r2.optJSONObject(i);
                        if (o != null) likedByMe.add(o.optString("comment_id"));
                    }
                    stage.run();
                });
                get("/rest/v1/profiles?id=in.(" + ids(uids, 80) + ")&select=id,name,avatar_key", (ok5, r3) -> {
                    for (int i = 0; i < r3.length(); i++) {
                        JSONObject o = r3.optJSONObject(i);
                        if (o == null) continue;
                        String n = str(o, "name"), k = str(o, "avatar_key");
                        prof.put(o.optString("id"), new String[]{n == null ? "" : n, k == null ? "" : k});
                    }
                    stage.run();
                });
            }));
        });
    }

    /**
     * পোস্ট-লেভেল ফ্ল্যাগ:
     *  completePosts : আমার যে পোস্টে location + music + hashtag তিনটাই দেওয়া (Important ট্যাবের জন্য)
     *  tagPosts      : (ক) আমার পোস্ট যেখানে কাউকে ট্যাগ করেছি, (খ) যে পোস্টে collab রিকোয়েস্ট আমি accept করেছি
     *                  (খ)-এর পোস্ট pids/postMap-এও যোগ হয়, যাতে ওই পোস্টের কমেন্টও লোড হয়।
     * কোনো কুয়েরি ব্যর্থ হলে ওই ফ্ল্যাগ খালি থাকে; বাকি সব চলে।
     */
    private void loadPostFlags(final String me, final List<String> pids, final Map<String, JSONObject> postMap,
                               final Set<String> tagPosts, final Set<String> completePosts, final Runnable done) {
        final List<String> mine = new ArrayList<>(pids);
        final int[] left = {3};
        final Runnable step = () -> { if (--left[0] == 0) done.run(); };

        // (ক) আমার পোস্টে ট্যাগ করা মানুষ  [ধরে নেওয়া টেবিল: post_tags(post_id, tagged_user_id)]
        get("/rest/v1/post_tags?post_id=in.(" + ids(mine, 150) + ")&select=post_id&limit=1000", (ok, rows) -> {
            if (ok) for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                if (o != null) tagPosts.add(o.optString("post_id"));
            }
            step.run();
        });

        // Important: location + music + hashtags  [ধরে নেওয়া কলাম: posts.location, posts.music_id]
        get("/rest/v1/posts?id=in.(" + ids(mine, 150) + ")&select=id,location,music_id", (ok, rows) -> {
            if (ok) for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id");
                JSONObject pr = postMap.get(id);
                String tags = pr == null ? null : str(pr, "hashtags");
                if (str(o, "location") != null && !str(o, "location").trim().isEmpty()
                        && str(o, "music_id") != null && !str(o, "music_id").trim().isEmpty()
                        && tags != null && !tags.trim().isEmpty()) completePosts.add(id);
            }
            step.run();
        });

        // (খ) আমি accept করা collaboration পোস্ট
        get("/rest/v1/post_collaborators?collaborator_id=eq." + me + "&status=eq.accepted&select=post_id&limit=50", (ok, rows) -> {
            final List<String> cp = new ArrayList<>();
            if (ok) for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                if (o != null && !postMap.containsKey(o.optString("post_id"))) cp.add(o.optString("post_id"));
            }
            if (cp.isEmpty()) { step.run(); return; }
            get("/rest/v1/post_cards_g?id=in.(" + ids(cp, 50) + ")&status=neq.trashed&select=id,text,created_at", (ok2, pr) -> {
                if (ok2) for (int i = 0; i < pr.length(); i++) {
                    JSONObject p = pr.optJSONObject(i);
                    if (p == null) continue;
                    String id = p.optString("id");
                    postMap.put(id, p);
                    pids.add(id);
                    tagPosts.add(id);
                }
                step.run();
            });
        });
    }

    private void buildCommentJson(String me, Set<String> followers, String[] mine, Map<String, JSONObject> postMap,
                                  JSONArray crow, Set<String> answered, Set<String> likedByMe, Map<String, String[]> prof,
                                  Set<String> tagPosts, Set<String> completePosts) {
        final Map<String, Integer> perUser = new HashMap<>();
        for (int i = 0; i < crow.length(); i++) {
            JSONObject c = crow.optJSONObject(i);
            if (c == null) continue;
            String u = c.optString("user_id");
            Integer n = perUser.get(u);
            perUser.put(u, n == null ? 1 : n + 1);
        }
        final String myName = mine[0].toLowerCase(java.util.Locale.ROOT);
        final String myUser = mine[1].toLowerCase(java.util.Locale.ROOT);
        final JSONArray comments = new JSONArray();
        final JSONArray posts = new JSONArray();
        final List<String> shownPosts = new ArrayList<>();
        final List<Object[]> jobs = new ArrayList<>();   // {imageKey, px, JSONObject target, field}
        final Set<String> avatarDone = new HashSet<>();
        final Map<String, JSONObject> avatarTarget = new HashMap<>();

        for (int i = 0; i < crow.length(); i++) {
            JSONObject c = crow.optJSONObject(i);
            if (c == null) continue;
            try {
                String id = c.optString("id"), pid = c.optString("post_id"), uid = c.optString("user_id");
                String text = str(c, "text") == null ? "" : str(c, "text");
                String low = text.toLowerCase(java.util.Locale.ROOT);
                String[] pf = prof.get(uid);
                String name = pf != null && !pf[0].isEmpty() ? pf[0] : str(c, "author_name");
                boolean follower = followers.contains(uid);
                boolean mention = (!myName.isEmpty() && (low.contains("@" + myName) || low.contains("#" + myName.replace(" ", ""))))
                        || (!myUser.isEmpty() && (low.contains("@" + myUser) || low.contains("#" + myUser)));
                boolean tag = tagPosts.contains(pid);
                // Important: সব ক্রাইটেরিয়াসহ আমার পোস্টে এসেছে কিন্তু এখনো রিপ্লাই করিনি
                boolean important = completePosts.contains(pid) && !answered.contains(id);
                JSONObject o = new JSONObject()
                        .put("id", id).put("postId", pid).put("uid", uid)
                        .put("name", name == null ? "" : name)
                        .put("img", "")
                        .put("text", text)
                        .put("t", ts(c, "created_at"))
                        .put("liked", likedByMe.contains(id))
                        .put("replied", answered.contains(id))
                        .put("follower", follower)
                        .put("important", important)
                        .put("q", isQuestion(text))
                        .put("mention", mention)
                        .put("tag", tag);
                comments.put(o);
                if (pf != null && !pf[1].isEmpty() && avatarDone.size() < 40) {
                    // একই মানুষের সব কমেন্টে একই ছবি; প্রথমটায় আনি, বাকিগুলোয় পরে বসাই
                    if (avatarDone.add(uid)) { avatarTarget.put(uid, o); jobs.add(new Object[]{pf[1], 72, o, "img"}); }
                }
                if (!shownPosts.contains(pid)) shownPosts.add(pid);
            } catch (Exception ignored) { }
        }

        final List<String> pidList = new ArrayList<>();
        for (String pid : shownPosts) {
            JSONObject po = postMap.get(pid);
            if (po == null) continue;
            String t = str(po, "text");
            String title = "";
            if (t != null) {
                for (String line : t.split("\\n")) {
                    if (!line.trim().isEmpty()) { title = line.trim(); break; }
                }
            }
            if (title.length() > 90) title = title.substring(0, 90) + "\u2026";
            if (title.isEmpty()) title = "Photo post";
            try {
                posts.put(new JSONObject().put("id", pid).put("title", title).put("t", ts(po, "created_at")).put("img", ""));
                pidList.add(pid);
            } catch (Exception ignored) { }
        }

        final Runnable run = () -> {
            // একই অ্যাভাটার বাকি কমেন্টেও বসাই
            for (int i = 0; i < comments.length(); i++) {
                JSONObject o = comments.optJSONObject(i);
                if (o == null || !o.optString("img").isEmpty()) continue;
                JSONObject src = avatarTarget.get(o.optString("uid"));
                try { if (src != null) o.put("img", src.optString("img")); } catch (Exception ignored) { }
            }
            sendComments(posts, comments, true);
        };
        final Runnable startJobs = () -> {
            if (jobs.isEmpty()) { run.run(); return; }
            final int[] left = {jobs.size()};
            for (final Object[] j : jobs) {
                imageData((String) j[0], (Integer) j[1], d -> {
                    try { ((JSONObject) j[2]).put((String) j[3], d == null ? "" : d); } catch (Exception ignored) { }
                    if (--left[0] == 0) run.run();
                });
            }
        };

        if (pidList.isEmpty()) { startJobs.run(); return; }
        get("/rest/v1/posts?id=in.(" + ids(pidList, 40) + ")&select=id,image_key", (ok, rows) -> {
            Map<String, String> keys = new HashMap<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                if (o != null && str(o, "image_key") != null) keys.put(o.optString("id"), str(o, "image_key"));
            }
            int n = 0;
            for (int i = 0; i < posts.length() && n < 15; i++) {
                JSONObject po = posts.optJSONObject(i);
                String k = po == null ? null : keys.get(po.optString("id"));
                if (k != null && !k.isEmpty()) { jobs.add(new Object[]{k, 160, po, "img"}); n++; }
            }
            startJobs.run();
        });
    }

    private void likeResult(String id, boolean ok, String msg, boolean on) {
        js("window.fbCommentLiked&&fbCommentLiked(" + lit(id) + "," + ok + "," + lit(msg) + "," + on + ")");
    }

    /** কমেন্টে লাইক দেওয়া / তোলা (comment_reactions; লাইক দিলে আগের Unlike সরে যায়) */
    private void setCommentLike(final String id, final boolean on) {
        final String me = Me.uid();
        if (me == null || id == null || !id.matches("[0-9a-zA-Z-]{1,64}")) {
            likeResult(id, false, "Could not update like", on);
            return;
        }
        if (!on) {
            SupabaseRest.call("DELETE", "/rest/v1/comment_reactions?comment_id=eq." + id + "&user_id=eq." + me,
                    null, "return=minimal", true,
                    r -> likeResult(id, r.ok(), r.ok() ? "" : SupabaseRest.errorText(r), false));
            return;
        }
        try {
            JSONObject row = new JSONObject().put("comment_id", id).put("user_id", me).put("reaction", "like");
            SupabaseRest.call("POST", "/rest/v1/comment_reactions?on_conflict=comment_id,user_id", row.toString(),
                    "resolution=merge-duplicates,return=minimal", true, r -> {
                if (r.ok()) {
                    SupabaseRest.call("DELETE", "/rest/v1/comment_dislikes?comment_id=eq." + id + "&user_id=eq." + me,
                            null, "return=minimal", true, x -> { });
                }
                likeResult(id, r.ok(), r.ok() ? "" : SupabaseRest.errorText(r), true);
            });
        } catch (Exception e) {
            likeResult(id, false, "Could not update like", true);
        }
    }


    // ================================================================== Community > Members Activity

    private boolean activityLoading = false;

    /** নাম থেকে প্রথম দুই অক্ষর (অ্যাভাটার না থাকলে ইনিশিয়াল) */
    private static JSONObject person(String id, String name, String avatarKey) throws Exception {
        return new JSONObject().put("id", id).put("name", name == null ? "" : name)
                .put("ak", avatarKey == null ? "" : avatarKey).put("img", "");
    }

    /**
     * Members Activity: টপ কমেন্টার (আমার পোস্টে সবচেয়ে বেশি কমেন্ট), গত ৭ দিনের নতুন ফলোয়ার,
     * এই মাসের জন্মদিন (ফলোয়ার + ফলো করা মানুষ; শুধু যাদের Birthday "public")।
     * → JS: window.fbActivity({commenters:[..], newFollowers:[..], birthdays:[..{day}], ok})
     * প্রতিটা কার্ডের প্রথম ৩ জনের অ্যাভাটার data-URL হয়ে যায়।
     */
    private void loadActivity() {
        final String me = Me.uid();
        if (me == null || activityLoading) return;
        activityLoading = true;

        final long weekAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
        final List<JSONObject> commenters = new ArrayList<>();
        final List<JSONObject> newFollowers = new ArrayList<>();
        final List<JSONObject> birthdays = new ArrayList<>();
        final boolean[] ok = {true};

        final Runnable publish = () -> {
            // প্রতিটা তালিকার প্রথম ৩ জনের অ্যাভাটার আনি
            final List<JSONObject> need = new ArrayList<>();
            for (List<JSONObject> l : java.util.Arrays.asList(commenters, newFollowers, birthdays))
                for (int i = 0; i < l.size() && i < (l == commenters || l == newFollowers ? 30 : 3); i++) need.add(l.get(i));
            final int[] left = {need.size()};
            final Runnable send = () -> {
                try {
                    JSONObject out = new JSONObject();
                    out.put("commenters", new JSONArray(commenters));
                    out.put("newFollowers", new JSONArray(newFollowers));
                    out.put("birthdays", new JSONArray(birthdays));
                    out.put("ok", ok[0]);
                    activityLoading = false;
                    String data = out.toString().replace("\u2028", " ").replace("\u2029", " ");
                    js("window.fbActivity&&fbActivity(" + data + ")");
                } catch (Exception e) {
                    activityLoading = false;
                }
            };
            if (need.isEmpty()) { send.run(); return; }
            for (final JSONObject o : need) {
                imageData(o.optString("ak"), 80, d -> {
                    try { o.put("img", d == null ? "" : d); } catch (Exception ignored) { }
                    if (--left[0] == 0) send.run();
                });
            }
        };

        final Set<String> followerSet = new HashSet<>();   // commenter ফলোয়ার কি না (Top commenters ফিল্টার)

        // ধাপ ২: নাম/অ্যাভাটার/জন্মদিনের জন্য প্রোফাইল
        final java.util.function.Consumer<Set<String>> fillProfiles = idSet -> {
            if (idSet.isEmpty()) { publish.run(); return; }
            final List<String> idList = new ArrayList<>(idSet);
            get("/rest/v1/profiles?id=in.(" + ids(idList, 200) + ")&select=id,name,avatar_key,info&limit=200", (okp, pr) -> {
                if (!okp) ok[0] = false;
                Map<String, JSONObject> byId = new HashMap<>();
                for (int i = 0; i < pr.length(); i++) byId.put(pr.optJSONObject(i).optString("id"), pr.optJSONObject(i));
                // নাম/অ্যাভাটার বসাই
                for (List<JSONObject> l : java.util.Arrays.asList(commenters, newFollowers)) {
                    for (JSONObject o : l) {
                        if (l == commenters) { try { o.put("f", followerSet.contains(o.optString("id"))); } catch (Exception ignored) { } }
                        JSONObject p = byId.get(o.optString("id"));
                        if (p == null) continue;
                        try {
                            if (str(p, "name") != null) o.put("name", str(p, "name"));
                            o.put("ak", str(p, "avatar_key") == null ? "" : str(p, "avatar_key"));
                        } catch (Exception ignored) { }
                    }
                }
                // এই মাসের জন্মদিন: info.dob = "d/m/yyyy", info.priv.birthday = public
                Calendar now = Calendar.getInstance();
                int month = now.get(Calendar.MONTH) + 1;
                for (JSONObject p : byId.values()) {
                    if (p.optString("id").equals(me)) continue;
                    JSONObject info = p.optJSONObject("info");
                    if (info == null) continue;
                    String dob = info.optString("dob", "").trim();
                    if (!dob.matches("\\d{1,2}/\\d{1,2}/\\d{4}")) continue;
                    if (!ContactStore.PUBLIC.equals(PersonalInfoStore.privOf(info.optJSONObject("priv"), "birthday", ContactStore.PUBLIC))) continue;
                    String[] d = dob.split("/");
                    int day = Integer.parseInt(d[0]), m = Integer.parseInt(d[1]);
                    if (m != month) continue;
                    try {
                        birthdays.add(person(p.optString("id"), str(p, "name"), str(p, "avatar_key")).put("day", day));
                    } catch (Exception ignored) { }
                }
                java.util.Collections.sort(birthdays, (a, b2) -> Integer.compare(a.optInt("day"), b2.optInt("day")));
                publish.run();
            });
        };

        // ধাপ ১: আমার পোস্ট → কমেন্ট; ফলোয়ার (সময়সহ); আমি যাদের ফলো করি
        final int[] pending = {3};
        final Set<String> allIds = new HashSet<>();
        final Runnable stage1 = () -> { if (--pending[0] == 0) fillProfiles.accept(allIds); };

        get("/rest/v1/post_cards_g?user_id=eq." + me + "&status=neq.trashed&order=created_at.desc&limit=200&select=id", (okc, posts) -> {
            final List<String> pids = new ArrayList<>();
            for (int i = 0; i < posts.length(); i++) pids.add(posts.optJSONObject(i).optString("id"));
            if (pids.isEmpty()) { stage1.run(); return; }
            get("/rest/v1/comments?post_id=in.(" + ids(pids, 150) + ")&user_id=neq." + me + "&select=user_id&limit=5000", (ok2, rows) -> {
                if (!ok2) ok[0] = false;
                Map<String, Integer> cnt = new HashMap<>();
                for (int i = 0; i < rows.length(); i++) {
                    String u = rows.optJSONObject(i).optString("user_id");
                    cnt.put(u, cnt.containsKey(u) ? cnt.get(u) + 1 : 1);
                }
                List<Map.Entry<String, Integer>> es = new ArrayList<>(cnt.entrySet());
                java.util.Collections.sort(es, (a, b2) -> b2.getValue() - a.getValue());
                for (int i = 0; i < es.size() && i < 50; i++) {   // Top commenters পেজের পুরো লিস্ট
                    try {
                        commenters.add(person(es.get(i).getKey(), "", null).put("n", es.get(i).getValue()));
                        allIds.add(es.get(i).getKey());
                    } catch (Exception ignored) { }
                }
                stage1.run();
            });
        });

        get("/rest/v1/follows?followee_id=eq." + me + "&select=follower_id,created_at&order=created_at.desc&limit=5000", (okf, rows) -> {
            if (!okf) { ok[0] = false; stage1.run(); return; }
            for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                String u = o.optString("follower_id");
                allIds.add(u);                                   // জন্মদিনের জন্য সব ফলোয়ার
                followerSet.add(u);
                long when = ts(o, "created_at");
                // New followers পেজের ফিল্টার (৭/১৪/৩০/৯০ দিন) এর জন্য ৯০ দিনের ফলোয়ার, সময়সহ; কার্ড গোনে শুধু ৭ দিন (JS-এ)
                if (when >= weekAgo - 83L * 24 * 3600 * 1000 && newFollowers.size() < 200) {
                    try { newFollowers.add(person(u, "", null).put("t", when)); } catch (Exception ignored) { }
                }
            }
            stage1.run();
        });

        get("/rest/v1/follows?follower_id=eq." + me + "&select=followee_id&limit=5000", (okg, rows) -> {
            for (int i = 0; i < rows.length(); i++) allIds.add(rows.optJSONObject(i).optString("followee_id"));
            stage1.run();
        });
    }

    /** Community: আমার পোস্টে রিঅ্যাক্ট করেছে কিন্তু আমাকে ফলো করে না */
    private void loadPeople() {
        final String me = Me.uid();
        get("/rest/v1/post_cards_g?user_id=eq." + me + "&status=neq.trashed&order=created_at.desc&limit=100&select=id", (ok, posts) -> {
            List<String> pids = new ArrayList<>();
            for (int i = 0; i < posts.length(); i++) pids.add(posts.optJSONObject(i).optString("id"));
            if (pids.isEmpty()) { js("window.fbPeople&&fbPeople([])"); return; }
            get("/rest/v1/post_reactions?post_id=in.(" + ids(pids, 100) + ")&user_id=neq." + me + "&select=user_id&limit=2000", (ok2, rs) ->
                get("/rest/v1/follows?followee_id=eq." + me + "&select=follower_id&limit=100000", (ok3, fr) ->
                    get("/rest/v1/follows?follower_id=eq." + me + "&select=followee_id&limit=5000", (ok4, fg) -> {
                        Set<String> skip = new HashSet<>();
                        for (int i = 0; i < fr.length(); i++) skip.add(fr.optJSONObject(i).optString("follower_id"));
                        for (int i = 0; i < fg.length(); i++) skip.add(fg.optJSONObject(i).optString("followee_id"));
                        List<String> u = new ArrayList<>();
                        for (int i = 0; i < rs.length(); i++) {
                            String id = rs.optJSONObject(i).optString("user_id");
                            if (!skip.contains(id) && !u.contains(id)) u.add(id);
                        }
                        if (!ok2 || !ok3 || !ok4 || u.isEmpty()) { js("window.fbPeople&&fbPeople([])"); return; }
                        get("/rest/v1/profiles?id=in.(" + ids(u, 30) + ")&select=id,name", (ok5, pr) ->
                                js("window.fbPeople&&fbPeople(" + pr.toString() + ")"));
                    })));
        });
    }

    // ================================================================== Analytics / Content (আসল ডাটা)

    private boolean statsLoading = false;
    private String lastStats = null;
    private long lastStatsAt = 0;
    /** থাম্বনেইল ক্যাশ: Analytics থেকে Content-এ গেলেও (নতুন পেজ) ছবি আবার পাঠানো যায় */
    private final Map<String, String> thumbCache = new HashMap<>();
    private final Set<String> thumbBusy = new HashSet<>();

    private static String clip(String s, int n) {
        if (s == null) return "";
        s = s.replace('\n', ' ').trim();
        return s.length() > n ? s.substring(0, n) : s;
    }

    private void sendStats(String data) {
        js("window.fbStats&&fbStats(" + data + ")");
    }

    /**
     * Analytics ও Content পেজের সব আসল ডাটা এক জায়গায় (Supabase):
     *  items      : আমার পোস্ট + Shorts (Short-এর ফিড-পোস্ট Short-এর সাথে মিলিয়ে একটাই)
     *  memories   : ২৪ ঘণ্টার Memory + ভিউ
     *  reactions  : অন্যদের রিঅ্যাকশন [সময়, ধরন, ফলোয়ার?]
     *  followers  : ফলোয়ারদের সময়
     *  warnings   : Community Standards স্ট্রাইক (Profile health)
     *  (Earnings এখনো ডেমো: $0.00 / Coming soon)
     *  quota      : সাপ্তাহিক আপলোড সীমা
     */
    // আমার কনটেন্টে দেখা/রিঅ্যাক্ট/কমেন্ট করা মানুষ: [সময়, ফলোয়ার?(1/0), uid] — Viewer type কার্ড তারিখ-ফিল্টার অনুযায়ী গোনে
    private JSONArray statsPeopleA;
    private Set<String> statsFollowers;
    private final Set<String> statsVideoPosts = new HashSet<>();   // posts.video_key থাকা পোস্ট (লং ভিডিও)

    private void addPerson(long t, String uid) {
        if (statsPeopleA == null || uid == null || uid.isEmpty()) return;
        statsPeopleA.put(new JSONArray().put(t).put(statsFollowers != null && statsFollowers.contains(uid) ? 1 : 0).put(uid));
    }

    private void loadStats(final boolean force) {
        final String me = Me.uid();
        if (me == null) return;
        if (!force && lastStats != null && System.currentTimeMillis() - lastStatsAt < 45000L) {
            sendStats(lastStats);
            return;
        }
        if (statsLoading) return;
        statsLoading = true;

        final JSONObject out = new JSONObject();
        final JSONArray cards = new JSONArray();
        final Map<String, JSONObject> meta = new HashMap<>();
        final JSONArray shortsA = new JSONArray();
        final JSONArray memsA = new JSONArray();
        final JSONArray followersA = new JSONArray();
        final Set<String> followerIds = new HashSet<>();
        final JSONArray warnA = new JSONArray();
        final boolean[] flags = {true, true};   // followersDated, warnOk
        final String[] names = {"", ""};
        final int[] pending = {8};
        final boolean[] bad = {false};   // মূল পোস্ট-ডাটাই আনা যায়নি (নেট নেই)
        statsVideoPosts.clear();
        final JSONArray peopleA = new JSONArray();
        statsPeopleA = peopleA;
        statsFollowers = followerIds;
        final Map<String, Long> postT = new HashMap<>();   // পোস্ট আইডি → প্রকাশের সময়
        final JSONArray watchA = new JSONArray();   // [সময়, w3, w60] — Views type কার্ড

        final Runnable stageB = () -> {
            final JSONArray reactions = new JSONArray();
            final JSONObject memViews = new JSONObject();
            final int[] left = {3};
            final Runnable fin = () -> {
                if (--left[0] > 0) return;
                try {
                    out.put("items", buildItems(cards, meta, shortsA));
                    JSONArray mems = new JSONArray();
                    for (int i = 0; i < memsA.length(); i++) {
                        JSONObject m = memsA.optJSONObject(i);
                        mems.put(new JSONObject()
                                .put("id", m.optString("id"))
                                .put("t", ts(m, "created_at"))
                                .put("v", memViews.optInt(m.optString("id"), 0))
                                .put("tk", str(m, "thumb_key") == null ? "" : str(m, "thumb_key")));
                    }
                    out.put("memories", mems);
                    out.put("reactions", reactions);
                    out.put("watch", watchA);
                    out.put("people", peopleA);
                    out.put("followers", followersA);
                    out.put("followersDated", flags[0]);
                    out.put("warnings", warnA);
                    out.put("warnOk", flags[1]);
                    out.put("name", names[0]);
                    out.put("username", names[1]);
                    out.put("now", System.currentTimeMillis());
                    out.put("today", startOfToday());
                    out.put("ok", !bad[0]);
                } catch (Exception ignored) { }
                UploadQuota.load(q -> {
                    try {
                        out.put("quota", !q.known ? JSONObject.NULL : new JSONObject()
                                .put("text", new JSONArray().put(q.textUsed).put(q.textLimit))
                                .put("photo", new JSONArray().put(q.photoUsed).put(q.photoLimit))
                                .put("gif", new JSONArray().put(q.gifUsed).put(q.gifLimit))
                                .put("short", new JSONArray().put(q.shortUsed).put(q.shortLimit))
                                .put("video", new JSONArray().put(q.videoUsed).put(q.videoLimit)));
                    } catch (Exception ignored) { }
                    statsLoading = false;
                    final String data = out.toString().replace("\u2028", " ").replace("\u2029", " ");
                    lastStats = data;
                    lastStatsAt = System.currentTimeMillis();
                    sendStats(data);
                });
            };

            // ১) অন্যদের রিঅ্যাকশন (আমার পোস্টে), ১০০টা করে পোস্ট-আইডি
            final List<String> pids = new ArrayList<>();
            for (int i = 0; i < cards.length(); i++) {
                pids.add(cards.optJSONObject(i).optString("id"));
                postT.put(cards.optJSONObject(i).optString("id"), ts(cards.optJSONObject(i), "created_at"));
            }
            fetchReactions(me, pids, 0, true, followerIds, reactions, ok -> {
                try { out.put("reactionsDated", ok); } catch (Exception ignored) { }
                fin.run();
            });

            // ১খ) পোস্ট ভিউয়ার + কমেন্টার + Short দেখার সময়
            loadPeopleAndWatch(me, pids, postT, watchA, fin);

            // ২) Memory ভিউ
            final List<String> mids = new ArrayList<>();
            final JSONObject memT = new JSONObject();
            for (int i = 0; i < memsA.length(); i++) {
                mids.add(memsA.optJSONObject(i).optString("id"));
                try { memT.put(memsA.optJSONObject(i).optString("id"), ts(memsA.optJSONObject(i), "created_at")); } catch (Exception ignored) { }
            }
            if (mids.isEmpty()) { fin.run(); return; }
            get("/rest/v1/memory_views?memory_id=in.(" + ids(mids, 100) + ")&select=memory_id,viewer_id&limit=20000", (ok, rows) -> {
                for (int i = 0; i < rows.length(); i++) {
                    String vu = rows.optJSONObject(i).optString("viewer_id");
                    String id = rows.optJSONObject(i).optString("memory_id");
                    if (!vu.isEmpty() && !vu.equals(me)) addPerson(memT.optLong(id, 0), vu);
                    try { memViews.put(id, memViews.optInt(id, 0) + 1); } catch (Exception ignored) { }
                }
                fin.run();
            });
        };

        final Runnable stageA = () -> { if (--pending[0] == 0) stageB.run(); };

        get("/rest/v1/profiles?id=eq." + me + "&select=name,username&limit=1", (ok, rows) -> {
            JSONObject p = rows.optJSONObject(0);
            if (p != null) {
                names[0] = str(p, "name") == null ? "" : str(p, "name");
                names[1] = str(p, "username") == null ? "" : str(p, "username");
                myName = names[0];
            }
            stageA.run();
        });

        get("/rest/v1/post_cards_g?user_id=eq." + me + "&status=neq.trashed&order=created_at.desc&limit=1000"
                + "&select=id,text,privacy,created_at,like_count,view_count,comment_count,share_count,group_id,group_name,shared_post_id", (ok, rows) -> {
            if (!ok) bad[0] = true;
            for (int i = 0; i < rows.length(); i++) cards.put(rows.optJSONObject(i));
            stageA.run();
        });

        get("/rest/v1/posts?user_id=eq." + me + "&order=created_at.desc&limit=1000&select=id,image_key,activity,birthday_for", (ok, rows) -> {
            if (ok) {
                for (int i = 0; i < rows.length(); i++) meta.put(rows.optJSONObject(i).optString("id"), rows.optJSONObject(i));
                stageA.run();
            } else {
                get("/rest/v1/posts?user_id=eq." + me + "&order=created_at.desc&limit=1000&select=id,image_key,activity", (ok2, r2) -> {
                    for (int i = 0; i < r2.length(); i++) meta.put(r2.optJSONObject(i).optString("id"), r2.optJSONObject(i));
                    stageA.run();
                });
            }
        });

        get("/rest/v1/shorts?user_id=eq." + me + "&status=neq.deleted&order=created_at.desc&limit=1000&select=id,created_at,views,title,thumb_key", (ok, rows) -> {
            for (int i = 0; i < rows.length(); i++) shortsA.put(rows.optJSONObject(i));
            stageA.run();
        });

        get("/rest/v1/memories?user_id=eq." + me + "&order=created_at.desc&limit=200&select=id,created_at,thumb_key", (ok, rows) -> {
            if (ok) {
                for (int i = 0; i < rows.length(); i++) memsA.put(rows.optJSONObject(i));
                stageA.run();
            } else {
                get("/rest/v1/memories?user_id=eq." + me + "&limit=200&select=id,thumb_key", (ok2, r2) -> {
                    for (int i = 0; i < r2.length(); i++) memsA.put(r2.optJSONObject(i));
                    stageA.run();
                });
            }
        });

        get("/rest/v1/follows?followee_id=eq." + me + "&select=follower_id,created_at&limit=100000", (ok, rows) -> {
            if (ok) {
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject o = rows.optJSONObject(i);
                    followerIds.add(o.optString("follower_id"));
                    followersA.put(ts(o, "created_at"));
                }
                stageA.run();
            } else {
                flags[0] = false;
                get("/rest/v1/follows?followee_id=eq." + me + "&select=follower_id&limit=100000", (ok2, r2) -> {
                    for (int i = 0; i < r2.length(); i++) {
                        followerIds.add(r2.optJSONObject(i).optString("follower_id"));
                        followersA.put(0L);
                    }
                    stageA.run();
                });
            }
        });

        // লং ভিডিও পোস্ট (posts.video_key); কলাম না থাকলে কুয়েরি ব্যর্থ হবে, তখন কিছুই বদলায় না
        get("/rest/v1/posts?user_id=eq." + me + "&video_key=not.is.null&select=id&limit=1000", (ok, rows) -> {
            if (ok) for (int i = 0; i < rows.length(); i++) statsVideoPosts.add(rows.optJSONObject(i).optString("id"));
            stageA.run();
        });

        get("/rest/v1/user_warnings?user_id=eq." + me + "&select=strike_number,created_at,lifted,cycle_closed&order=created_at.desc&limit=50", (ok, rows) -> {
            flags[1] = ok;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject w = rows.optJSONObject(i);
                warnA.put(new JSONArray().put(w.optInt("strike_number", 1))
                        .put(w.optBoolean("lifted", false) ? 1 : 0)
                        .put(w.optBoolean("cycle_closed", false) ? 1 : 0)
                        .put(ts(w, "created_at")));
            }
            stageA.run();
        });
    }

    private interface BoolCb { void on(boolean ok); }

    /** post_reactions: ১০০টা করে পোস্ট। created_at না থাকলে (পুরনো স্কিমা) তারিখ ছাড়া গোনে */
    /** পোস্ট ভিউয়ার (post_views, সময় = পোস্টের প্রকাশ) + কমেন্টার (comments) + Short দেখা (short_watch) → statsPeopleA / watchA। */
    private void loadPeopleAndWatch(final String me, final List<String> pids, final Map<String, Long> postT,
                                    final JSONArray watchA, final Runnable done) {
        final List<String> cap = pids.size() > 500 ? new ArrayList<>(pids.subList(0, 500)) : pids;
        collectPeople(me, "post_views", cap, 0, postT, () ->
            collectPeople(me, "comments", cap, 0, postT, () ->
                get("/rest/v1/short_watch?owner_id=eq." + me + "&select=viewer_id,w3,w60,created_at&limit=20000", (ok, rows) -> {
                    if (ok) for (int i = 0; i < rows.length(); i++) {
                        JSONObject o = rows.optJSONObject(i);
                        if (o == null) continue;
                        long t = ts(o, "created_at");
                        String v = o.optString("viewer_id");
                        if (!v.isEmpty() && !v.equals(me)) addPerson(t, v);
                        watchA.put(new JSONArray().put(t).put(o.optBoolean("w3") ? 1 : 0).put(o.optBoolean("w60") ? 1 : 0));
                    }
                    done.run();
                })));
    }

    private void collectPeople(final String me, final String table, final List<String> pids, final int from,
                               final Map<String, Long> postT, final Runnable next) {
        if (from >= pids.size()) { next.run(); return; }
        final boolean cm = "comments".equals(table);
        final List<String> chunk = pids.subList(from, Math.min(from + 100, pids.size()));
        get("/rest/v1/" + table + "?post_id=in.(" + ids(chunk, 100) + ")&user_id=neq." + me
                + "&select=post_id,user_id" + (cm ? ",created_at" : "") + "&limit=20000", (ok, rows) -> {
            if (ok) for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                long t = cm ? ts(o, "created_at") : (postT.containsKey(o.optString("post_id")) ? postT.get(o.optString("post_id")) : 0L);
                addPerson(t, o.optString("user_id"));
            }
            collectPeople(me, table, pids, from + 100, postT, next);
        });
    }

    private void fetchReactions(final String me, final List<String> pids, final int from, final boolean dated,
                                final Set<String> followerIds, final JSONArray out, final BoolCb done) {
        if (from >= pids.size()) { done.on(dated); return; }
        final List<String> chunk = pids.subList(from, Math.min(from + 100, pids.size()));
        final String sel = dated ? "post_id,user_id,reaction,created_at" : "post_id,user_id,reaction";
        get("/rest/v1/post_reactions?post_id=in.(" + ids(chunk, 100) + ")&user_id=neq." + me + "&select=" + sel + "&limit=20000", (ok, rows) -> {
            if (!ok && dated) { fetchReactions(me, pids, from, false, followerIds, out, done); return; }
            for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                addPerson(dated ? ts(o, "created_at") : 0L, o.optString("user_id"));
                String r = str(o, "reaction");
                out.put(new JSONArray().put(dated ? ts(o, "created_at") : 0L)
                        .put(r == null || r.isEmpty() ? "like" : ReactionKit.normalize(r))
                        .put(followerIds.contains(o.optString("user_id")) ? 1 : 0));
            }
            fetchReactions(me, pids, from + 100, dated, followerIds, out, done);
        });
    }

    /** পোস্টের ধরন: short | video | profile | shared | birthday | photo | text (Short-এর ফিড-পোস্ট Short-এর সাথে এক) */
    private JSONArray buildItems(JSONArray cards, Map<String, JSONObject> meta, JSONArray shorts) {
        final JSONArray items = new JSONArray();
        final Map<String, JSONObject> byThumb = new HashMap<>();
        final Set<String> used = new HashSet<>();
        for (int i = 0; i < shorts.length(); i++) {
            JSONObject s = shorts.optJSONObject(i);
            String tk = str(s, "thumb_key");
            if (tk != null && !tk.isEmpty()) byThumb.put(tk, s);
        }
        for (int i = 0; i < cards.length(); i++) {
            JSONObject c = cards.optJSONObject(i);
            JSONObject m = meta.get(c.optString("id"));
            String img = m == null ? null : str(m, "image_key");
            String act = m == null ? null : str(m, "activity");
            String bday = m == null ? null : str(m, "birthday_for");
            String shared = str(c, "shared_post_id");
            String kind;
            if (statsVideoPosts.contains(c.optString("id"))) kind = "video";
            else if (act != null && act.contains(ShortUploader.SHORT_PHRASE)) kind = "short";
            else if (act != null && act.startsWith(ProfilePhotoPost.MARK)) kind = "profile";
            else if (shared != null && !shared.isEmpty()) kind = "shared";
            else if (bday != null && !bday.isEmpty()) kind = "birthday";
            else if (statsVideoPosts.contains(c.optString("id"))) kind = "video";
            else if (img != null && !img.isEmpty()) kind = "photo";
            else kind = "text";

            long views = c.optLong("view_count", 0);
            long t = ts(c, "created_at");
            String title = clip(str(c, "text"), 140);
            String tk = img == null ? "" : img;
            String sid = "";
            if ("short".equals(kind)) {
                JSONObject s = img == null ? null : byThumb.get(img);
                if (s != null) {
                    used.add(s.optString("id"));
                    sid = s.optString("id");
                    views = Math.max(views, s.optLong("views", 0));
                    if (title.isEmpty()) title = clip(str(s, "title"), 140);
                    long st = ts(s, "created_at");
                    if (st > 0) t = st;
                }
            }
            try {
                items.put(new JSONObject()
                        .put("id", "short".equals(kind) && !sid.isEmpty() ? sid : c.optString("id"))
                        .put("pid", c.optString("id"))
                        .put("k", kind)
                        .put("pv", str(c, "privacy") == null ? "public" : str(c, "privacy"))
                        .put("g", str(c, "group_name") == null ? "" : str(c, "group_name"))
                        .put("tx", title)
                        .put("t", t)
                        .put("v", views)
                        .put("l", c.optInt("like_count", 0))
                        .put("c", c.optInt("comment_count", 0))
                        .put("s", c.optInt("share_count", 0))
                        .put("tk", tk));
            } catch (Exception ignored) { }
        }
        // ফিড-পোস্ট ছাড়া পড়ে থাকা Short
        for (int i = 0; i < shorts.length(); i++) {
            JSONObject s = shorts.optJSONObject(i);
            if (used.contains(s.optString("id"))) continue;
            try {
                items.put(new JSONObject().put("id", s.optString("id")).put("pid", "").put("k", "short")
                        .put("pv", "public").put("g", "").put("tx", clip(str(s, "title"), 140))
                        .put("t", ts(s, "created_at")).put("v", s.optLong("views", 0))
                        .put("l", 0).put("c", 0).put("s", 0)
                        .put("tk", str(s, "thumb_key") == null ? "" : str(s, "thumb_key")));
            } catch (Exception ignored) { }
        }
        return items;
    }

    /** Collaborations: আমাকে যে পোস্টে collaborator করা হয়েছে */
    private void loadCollabs() {
        final String me = Me.uid();
        if (me == null) return;
        get("/rest/v1/post_collaborators?collaborator_id=eq." + me + "&select=post_id,status&limit=100", (ok, rows) -> {
            if (!ok || rows.length() == 0) { js("window.fbCollabs&&fbCollabs([])"); return; }
            final Map<String, String> st = new HashMap<>();
            final List<String> pids = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                String id = rows.optJSONObject(i).optString("post_id");
                st.put(id, rows.optJSONObject(i).optString("status"));
                pids.add(id);
            }
            get("/rest/v1/post_cards_g?id=in.(" + ids(pids, 100) + ")&select=id,text,author_name,created_at,view_count,like_count,comment_count,share_count&order=created_at.desc", (ok2, cr) -> {
                JSONArray a = new JSONArray();
                for (int i = 0; i < cr.length(); i++) {
                    JSONObject c = cr.optJSONObject(i);
                    try {
                        a.put(new JSONObject().put("pid", c.optString("id")).put("st", st.get(c.optString("id")))
                                .put("by", str(c, "author_name") == null ? "" : str(c, "author_name"))
                                .put("tx", clip(str(c, "text"), 140)).put("t", ts(c, "created_at"))
                                .put("v", c.optInt("view_count", 0)).put("l", c.optInt("like_count", 0))
                                .put("c", c.optInt("comment_count", 0)).put("s", c.optInt("share_count", 0)));
                    } catch (Exception ignored) { }
                }
                js("window.fbCollabs&&fbCollabs(" + a + ")");
            });
        });
    }

    /** Inspiration hub: Family Book-এর ট্রেন্ডিং Shorts (র‍্যাংক: শেয়ার×৪, কমেন্ট×৩, লাইক×২, ভিউ×১) */
    private void loadTrending() {
        ShortStore.loadTrending(20, list -> {
            JSONArray a = new JSONArray();
            if (list != null) {
                for (ShortStore.Info i : list) {
                    try {
                        a.put(new JSONObject().put("id", i.id).put("tx", clip(i.title, 120))
                                .put("v", i.views).put("tk", i.thumbKey == null ? "" : i.thumbKey));
                    } catch (Exception ignored) { }
                }
            }
            js("window.fbTrending&&fbTrending(" + a + "," + (list != null) + ")");
        });
    }

    /** Activity & Status পেজ: ব্লু ব্যাজ + ওয়ার্নিং (SettingsCache মারফত, তাই অফলাইনে সর্বশেষ কপি) → JS: window.fbDashStatus(obj) */
    private void loadStatus() {
        final String me = Me.uid();
        if (me == null) return;
        final JSONObject out = new JSONObject();
        final int[] left = {2};
        final boolean[] okFlag = {false};
        final Runnable done = () -> {
            if (--left[0] > 0) return;
            try { out.put("ok", okFlag[0]); } catch (Exception ignored) { }
            final String data = out.toString().replace("\u2028", " ").replace("\u2029", " ");
            js("window.fbDashStatus&&fbDashStatus(" + data + ")");
        };
        try { out.put("badge", false).put("warnings", new JSONArray()); } catch (Exception ignored) { }

        SettingsCache.get(SettingsCache.statusProfilePath(me), r -> {
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() > 0) out.put("badge", a.getJSONObject(0).optBoolean("verified_badge", false));
                    okFlag[0] = true;
                } catch (Exception ignored) { }
            } else if (r.code == 400 || r.code == 404) {
                okFlag[0] = true;   // কলাম নেই: ব্যাজ "Not active" ধরে
            }
            done.run();
        });
        SettingsCache.get(SettingsCache.warningsPath(me), r -> {
            if (r.ok()) {
                try { out.put("warnings", new JSONArray(r.body)); } catch (Exception ignored) { }
            }
            done.run();
        });
    }

    // ================================================================== Weekly challenges (ডাটাবেজে সেভ)

    private static String isoUtc(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(ms));
    }

    /** challenge_progress থেকে আমার সব লেভেলের সারি → JS: window.fbChallenges({ok, rows:[{level,s,c,m}]}) */
    private void loadChallenges() {
        final String me = Me.uid();
        if (me == null) return;
        get("/rest/v1/challenge_progress?user_id=eq." + me + "&select=level,started_at,completed_at,manual_at,tasks_done&order=level.asc&limit=50", (ok, rows) -> {
            JSONArray a = new JSONArray();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject o = rows.optJSONObject(i);
                if (o == null) continue;
                try {
                    a.put(new JSONObject().put("level", o.optInt("level"))
                            .put("s", ts(o, "started_at")).put("c", ts(o, "completed_at")).put("m", ts(o, "manual_at")).put("td", o.optInt("tasks_done", 0)));
                } catch (Exception ignored) { }
            }
            try {
                JSONObject out = new JSONObject().put("ok", ok).put("rows", a);
                js("window.fbChallenges&&fbChallenges(" + out.toString().replace("\u2028", " ").replace("\u2029", " ") + ")");
            } catch (Exception ignored) { }
        });
    }

    /** একটা লেভেলের শুরু/শেষ/ম্যানুয়াল সময় সেভ (০ = নেই) → JS: window.fbChallengeSaved(level, ok) */
    private void saveChallenge(final int level, long started, long completed, long manual, int tasksDone) {
        final String me = Me.uid();
        if (me == null || level < 1 || level > 99) return;
        try {
            JSONObject row = new JSONObject().put("user_id", me).put("level", level);
            row.put("started_at", started > 0 ? isoUtc(started) : JSONObject.NULL);
            row.put("completed_at", completed > 0 ? isoUtc(completed) : JSONObject.NULL);
            row.put("manual_at", manual > 0 ? isoUtc(manual) : JSONObject.NULL);
            row.put("tasks_done", Math.max(0, tasksDone));
            SupabaseRest.call("POST", "/rest/v1/challenge_progress?on_conflict=user_id,level", row.toString(),
                    "resolution=merge-duplicates,return=minimal", true,
                    r -> js("window.fbChallengeSaved&&fbChallengeSaved(" + level + "," + r.ok() + ")"));
        } catch (Exception e) {
            js("window.fbChallengeSaved&&fbChallengeSaved(" + level + ",false)");
        }
    }

    private final class Bridge {
        /** Weekly challenges: ডাটাবেজ থেকে লেভেল-প্রগ্রেস → JS: window.fbChallenges({ok, rows}) */
        @JavascriptInterface public void challengesLoad() { h.post(DashboardActivity.this::loadChallenges); }

        /** Weekly challenges: লেভেল সেভ (সময় millis; ০ = নেই) → JS: window.fbChallengeSaved(level, ok) */
        @JavascriptInterface public void challengeSave(final int level, final String started, final String completed, final String manual) {
            h.post(() -> {
                long a = 0, b = 0, c = 0;
                try { a = (long) Double.parseDouble(started); } catch (Exception ignored) { }
                try { b = (long) Double.parseDouble(completed); } catch (Exception ignored) { }
                try { c = (long) Double.parseDouble(manual); } catch (Exception ignored) { }
                saveChallenge(level, a, b, c, 0);
            });
        }

        /** tasks_done (বিটমাস্ক: বিট i = লেভেলের i-তম টাস্ক পাকা কমপ্লিট) সহ সেভ */
        @JavascriptInterface public void challengeSave2(final int level, final String started, final String completed, final String manual, final int tasksDone) {
            h.post(() -> {
                long a = 0, b = 0, c = 0;
                try { a = (long) Double.parseDouble(started); } catch (Exception ignored) { }
                try { b = (long) Double.parseDouble(completed); } catch (Exception ignored) { }
                try { c = (long) Double.parseDouble(manual); } catch (Exception ignored) { }
                saveChallenge(level, a, b, c, tasksDone);
            });
        }

        /** Activity & Status: ব্লু ব্যাজ ও ওয়ার্নিং → JS: window.fbDashStatus({badge, warnings, ok}) */
        @JavascriptInterface public void status() { h.post(DashboardActivity.this::loadStatus); }

        /** Community > Members Activity → JS: window.fbActivity({commenters, newFollowers, birthdays, ok}) */
        @JavascriptInterface public void activity() { h.post(DashboardActivity.this::loadActivity); }

        @JavascriptInterface public void people() { h.post(DashboardActivity.this::loadPeople); }

        @JavascriptInterface public void follow(final String uid) {
            if (uid == null || !uid.matches("[0-9a-fA-F-]{36}")) return;
            h.post(() -> FollowState.follow(uid, ok ->
                    js("window.fbFollowed&&fbFollowed(" + lit(uid) + "," + ok + ")")));
        }

        @JavascriptInterface public void close() { h.post(DashboardActivity.this::finish); }

        /** Analytics / Content: আসল ডাটা (force = true হলে ক্যাশ না দেখে নতুন করে আনে) → JS: window.fbStats(obj) */
        @JavascriptInterface public void stats(final boolean force) { h.post(() -> loadStats(force)); }

        /** Collaborations → JS: window.fbCollabs([..]) */
        @JavascriptInterface public void collabs() { h.post(DashboardActivity.this::loadCollabs); }

        /** Inspiration hub (ট্রেন্ডিং Shorts) → JS: window.fbTrending([..], ok) */
        @JavascriptInterface public void trending() { h.post(DashboardActivity.this::loadTrending); }

        /** ছোট থাম্বনেইল (R2 → data-URL); একবার আনলে ক্যাশ থেকে → JS: window.fbThumb(id, dataUrl) */
        @JavascriptInterface public void thumb(final String id, final String key) {
            if (id == null || key == null || key.isEmpty()) return;
            h.post(() -> {
                String cached = thumbCache.get(id);
                if (cached != null) {
                    js("window.fbThumb&&fbThumb(" + lit(id) + "," + lit(cached) + ")");
                    return;
                }
                if (!thumbBusy.add(id)) return;
                imageData(key, 240, d -> {
                    thumbBusy.remove(id);
                    if (d != null && !d.isEmpty()) thumbCache.put(id, d);
                    js("window.fbThumb&&fbThumb(" + lit(id) + "," + lit(d) + ")");
                });
            });
        }

        /** Short খোলা (Shorts viewer) */
        @JavascriptInterface public void openShort(final String id) {
            if (id == null || !id.matches("[0-9a-fA-F-]{36}")) return;
            h.post(() -> {
                ArrayList<String> one = new ArrayList<>();
                one.add(id);
                ShortViewerActivity.open(DashboardActivity.this, one, 0);
            });
        }

        /** নতুন Short বানানো — সাপ্তাহিক Shorts সীমা মেনে */
        @JavascriptInterface public void createShort() {
            h.post(() -> UploadQuota.load(q -> {
                if (isFinishing()) return;
                if (q.shortFull()) {
                    android.widget.Toast.makeText(DashboardActivity.this,
                            "You have uploaded " + q.shortLimit + " Shorts this week. Please try again in a few days.",
                            android.widget.Toast.LENGTH_LONG).show();
                } else if (ShortUploader.isSubmitted()) {
                    android.widget.Toast.makeText(DashboardActivity.this,
                            "Previous Short is still uploading, please wait until it finishes",
                            android.widget.Toast.LENGTH_SHORT).show();
                } else {
                    startActivity(new Intent(DashboardActivity.this, ShortCreateActivity.class));
                }
            }));
        }

        /** লং ভিডিও (২-৩ মিনিট): Weekly challenge-এর ভিডিও টাস্কে ট্যাপ করলে video_picker.html (WebView) খোলে */
        @JavascriptInterface public void composeVideo() {
            h.post(() -> startActivity(new Intent(DashboardActivity.this, LongVideoActivity.class)));
        }

        /** নতুন Memory (২৪ ঘণ্টা) — সাপ্তাহিক ছবি/Memory কোটা মেনে */
        @JavascriptInterface public void createMemory() {
            h.post(() -> UploadQuota.load(q -> {
                if (isFinishing()) return;
                if (q.memoryFull()) {
                    android.widget.Toast.makeText(DashboardActivity.this, UploadQuota.LIMIT_MSG,
                            android.widget.Toast.LENGTH_LONG).show();
                } else {
                    MemoryRow.openCreate(DashboardActivity.this);
                }
            }));
        }

        /** Community > Comments: আমার পোস্টে কমেন্ট লোড → JS: window.fbComments(obj) */
        @JavascriptInterface public void comments() { h.post(DashboardActivity.this::loadComments); }

        /** কমেন্টে লাইক দেওয়া/তোলা → JS: window.fbCommentLiked(id, ok, msg, on) */
        @JavascriptInterface public void likeComment(final String id, final boolean on) {
            h.post(() -> setCommentLike(id, on));
        }

        /** Members Activity > Birthdays: Birthday reminder > Others Birthday > This Month খোলে */
        @JavascriptInterface public void openBirthdays() {
            h.post(() -> startActivity(new Intent(DashboardActivity.this, BirthdayReminderActivity.class)
                    .putExtra(BirthdayReminderActivity.EXTRA_TARGET, "others_month")));
        }

        /** Top commenters > Messenger বাটন: ওই মানুষের সাথে Family Chat খোলে */
        @JavascriptInterface public void openChat(final String uid, final String name) {
            if (uid == null || !uid.matches("[0-9a-fA-F-]{36}")) return;
            h.post(() -> FamilyChatOpen.open(DashboardActivity.this, uid, name));
        }

        /** পোস্ট খোলা */
        @JavascriptInterface public void openPost(final String pid) {
            if (pid == null || !pid.matches("[0-9a-fA-F-]{36}")) return;
            h.post(() -> PostViewActivity.open(DashboardActivity.this, pid, false));
        }

        /** রিঅ্যাকশন/কমেন্ট/শেয়ার-এর শিট (tab: 0 = রিঅ্যাকশন, 1 = কমেন্ট, 2 = শেয়ার) */
        @JavascriptInterface public void openStats(final String pid, final int likes, final int comments,
                                                   final int shares, final int tab) {
            if (pid == null || !pid.matches("[0-9a-fA-F-]{36}")) return;
            h.post(() -> PostStatsSheet.show(DashboardActivity.this, pid, likes, comments, shares, tab));
        }

        /** নতুন পোস্ট (What's on your mind) */
        @JavascriptInterface public void compose() {
            h.post(() -> startActivity(new Intent(DashboardActivity.this, NewPostActivity.class)));
        }

        /** Create a post শিটের ছবির আইকন: সরাসরি গ্যালারি */
        @JavascriptInterface public void composePhoto() {
            h.post(() -> startActivity(new Intent(DashboardActivity.this, NewPostActivity.class).putExtra("pickPhoto", true)));
        }

        /** GIF: GIPHY + FamilyBook GIF লাইব্রেরি (আপলোড বাটন শুধু অ্যাডমিনের) */
        @JavascriptInterface public void composeGif() {
            h.post(() -> startActivity(new Intent(DashboardActivity.this, NewPostActivity.class).putExtra("openGif", true)));
        }

        /** নিজের প্রোফাইল ছবি → JS: window.fbMyAvatar(dataUrl) */
        @JavascriptInterface public void myAvatar() {
            final String me = Me.uid();
            if (me == null) return;
            h.post(() -> get("/rest/v1/profiles?id=eq." + me + "&select=avatar_key&limit=1", (ok, rows) -> {
                JSONObject p = rows.optJSONObject(0);
                imageData(p == null ? null : str(p, "avatar_key"), 160, av -> {
                    if (av != null && !av.isEmpty()) js("window.fbMyAvatar&&fbMyAvatar(" + JSONObject.quote(av) + ")");
                });
            }));
        }

        /** Shorts প্লেলিস্ট */
        @JavascriptInterface public void playlists() {
            h.post(() -> startActivity(new Intent(DashboardActivity.this, ShortPlaylistActivity.class)));
        }

        /** আয় ও উত্তোলন (Payout) */
        @JavascriptInterface public void payout() {
            h.post(() -> startActivity(new Intent(DashboardActivity.this, PayoutActivity.class)));
        }

        /** আসল ডাটা চাওয়া (পেজ খোলার সময় ও রিফ্রেশে) */
        @JavascriptInterface public void load() { h.post(DashboardActivity.this::loadAll); }

        /** কমেন্টে রিপ্লাই: comments টেবিলে parent_id সহ সারি */
        @JavascriptInterface public void reply(final String parentId, final String postId,
                                               final String toUid, final String text) {
            h.post(() -> sendReply(parentId, postId, toUid, text));
        }

        /** settings | status | problem | rules | blue_badge | inbox */
        @JavascriptInterface public void open(final String what) {
            h.post(() -> {
                Context c = DashboardActivity.this;
                if ("settings".equals(what)) {
                    SettingsGate.open(c, new Intent(c, SettingsActivity.class));
                } else if ("status".equals(what)) {        // Family Status = Profile status
                    SettingsGate.open(c, new Intent(c, AccountStatusActivity.class)
                            .putExtra(AccountStatusActivity.EXTRA_START, "profile"));
                } else if ("problem".equals(what)) {       // Family Problem = Report a problem
                    SettingsGate.open(c, new Intent(c, ReportProblemActivity.class));
                } else if ("rules".equals(what)) {         // Family Rules = Terms & Conditions
                    c.startActivity(new Intent(c, TermsActivity.class).putExtra(TermsActivity.EXTRA_PAGE, "terms"));
                } else if ("blue_badge".equals(what)) {    // Activity & Status > Blue Badge
                    SettingsGate.open(c, new Intent(c, BlueBadgeActivity.class));
                } else if ("inbox".equals(what)) {         // Activity & Status > Updates: Report a Problem > Inbox
                    SettingsGate.open(c, new Intent(c, ReportProblemActivity.class)
                            .putExtra(ReportProblemActivity.EXTRA_START, "inbox"));
                }
            });
        }
    }
}

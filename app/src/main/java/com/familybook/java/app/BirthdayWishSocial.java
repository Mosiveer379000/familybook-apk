package com.familybook.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * জন্মদিনের শুভেচ্ছার Like / কমেন্ট / views (প্রোফাইলের শুভেচ্ছা কার্ডের জন্য)।
 * টেবিল: birthday_wish_reactions, birthday_wish_comments (sql/16), birthday_wish_views (sql/17)।
 * কোনো টেবিল না থাকলে (বা এরর হলে) ওই অংশ শূন্য ধরা হয়, অ্যাপ ভাঙে না।
 */
final class BirthdayWishSocial {

    static final class Comment {
        String id, uid, name = "", body;
        long at;
    }

    static final class Info {
        int likes, views;
        boolean liked;
        String myReaction;                                   // like / love / check / stop / angry / haha / wow
        final List<Comment> comments = new ArrayList<>();
    }

    interface Loaded { void on(Map<String, Info> byWish); }

    private BirthdayWishSocial() { }

    private static void get(String path, final Consumer<JSONArray> cb) {
        SupabaseRest.call("GET", path, null, null, true, r -> {
            JSONArray a = new JSONArray();
            if (r.ok()) { try { a = new JSONArray(r.body); } catch (Exception ignored) { } }
            cb.accept(a);
        });
    }

    private static String idList(List<BirthdayWishes.Wish> wishes) {
        StringBuilder in = new StringBuilder();
        for (BirthdayWishes.Wish w : wishes) {
            if (w.id == null || w.id.isEmpty()) continue;
            if (in.length() > 0) in.append(',');
            in.append(w.id);
        }
        return in.toString();
    }

    /** আমার view যোগ করে (একজন একবারই গোনা হয়); শেষে done ডাকে */
    static void recordViews(List<BirthdayWishes.Wish> wishes, final Runnable done) {
        final String me = SupabaseRest.uid();
        JSONArray rows = new JSONArray();
        try {
            for (BirthdayWishes.Wish w : wishes) {
                if (w.id == null || w.id.isEmpty() || me == null) continue;
                rows.put(new JSONObject().put("wish_id", w.id).put("user_id", me));
            }
        } catch (Exception ignored) { }
        if (rows.length() == 0) { done.run(); return; }
        SupabaseRest.call("POST", "/rest/v1/birthday_wish_views?on_conflict=wish_id,user_id", rows.toString(),
                "resolution=ignore-duplicates,return=minimal", true, r -> done.run());
    }

    /** সব শুভেচ্ছার like সংখ্যা, আমি like দিয়েছি কি না, কমেন্ট ও views */
    static void load(List<BirthdayWishes.Wish> wishes, final Loaded cb) {
        final String me = SupabaseRest.uid();
        final Map<String, Info> out = new HashMap<>();
        for (BirthdayWishes.Wish w : wishes) if (w.id != null && !w.id.isEmpty()) out.put(w.id, new Info());
        final String list = idList(wishes);
        if (list.isEmpty()) { cb.on(out); return; }
        final String ids = "in.(" + list + ")";

        get("/rest/v1/birthday_wish_reactions?wish_id=" + ids + "&select=wish_id,user_id,reaction", reacts ->
        get("/rest/v1/birthday_wish_views?wish_id=" + ids + "&select=wish_id", views ->
        get("/rest/v1/birthday_wish_comments?wish_id=" + ids
                + "&select=id,wish_id,user_id,body,created_at&order=created_at.asc&limit=500", comments -> {
            for (int i = 0; i < reacts.length(); i++) {
                JSONObject o = reacts.optJSONObject(i);
                Info f = o == null ? null : out.get(o.optString("wish_id"));
                if (f == null) continue;
                f.likes++;
                if (me != null && me.equals(o.optString("user_id"))) {
                    f.liked = true;
                    String k = ReactionKit.normalize(o.isNull("reaction") ? null : o.optString("reaction", null));
                    f.myReaction = k == null ? "like" : k;
                }
            }
            for (int i = 0; i < views.length(); i++) {
                JSONObject o = views.optJSONObject(i);
                Info f = o == null ? null : out.get(o.optString("wish_id"));
                if (f != null) f.views++;
            }
            final java.util.LinkedHashSet<String> uids = new java.util.LinkedHashSet<>();
            final List<Comment> all = new ArrayList<>();
            for (int i = 0; i < comments.length(); i++) {
                JSONObject o = comments.optJSONObject(i);
                Info f = o == null ? null : out.get(o.optString("wish_id"));
                if (f == null) continue;
                Comment c = new Comment();
                c.id = o.optString("id");
                c.uid = o.optString("user_id");
                c.body = o.optString("body", "");
                c.at = NotificationItem.parseIso(o.optString("created_at", ""));
                f.comments.add(c);
                all.add(c);
                uids.add(c.uid);
            }
            if (uids.isEmpty()) { cb.on(out); return; }
            StringBuilder in = new StringBuilder();
            for (String u : uids) in.append(in.length() > 0 ? "," : "").append(u);
            get("/rest/v1/profiles?id=in.(" + in + ")&select=id,name", rows -> {
                Map<String, String> names = new HashMap<>();
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject o = rows.optJSONObject(i);
                    if (o != null && !o.isNull("name")) names.put(o.optString("id"), o.optString("name"));
                }
                for (Comment c : all) { String n = names.get(c.uid); if (n != null) c.name = n; }
                cb.on(out);
            });
        })));
    }

    /** on = true: Like দাও; false: Like তুলে নাও */
    static void react(String wishId, boolean on) { react(wishId, on ? "like" : null); }

    /** key = like/love/check/stop/angry/haha/wow হলে সেই রিঅ্যাকশন (আগেরটা বদলে যায়); null হলে তুলে নাও */
    static void react(String wishId, String key) {
        final String me = SupabaseRest.uid();
        if (me == null || wishId == null || wishId.isEmpty()) return;
        if (key == null) {
            SupabaseRest.call("DELETE", "/rest/v1/birthday_wish_reactions?wish_id=eq." + wishId + "&user_id=eq." + me,
                    null, "return=minimal", true, r -> { });
            return;
        }
        try {
            String body = new JSONObject().put("wish_id", wishId).put("user_id", me).put("reaction", key).toString();
            SupabaseRest.call("POST", "/rest/v1/birthday_wish_reactions?on_conflict=wish_id,user_id", body,
                    "resolution=merge-duplicates,return=minimal", true, r -> { });
        } catch (Exception ignored) { }
    }

    /** কমেন্ট / ধন্যবাদের রিপ্লাই পাঠায়; শেষে done ডাকে */
    static void comment(String wishId, String text, final Runnable done) {
        final String me = SupabaseRest.uid();
        String t = text == null ? "" : text.trim();
        if (me == null || wishId == null || wishId.isEmpty() || t.isEmpty()) return;
        if (t.length() > 500) t = t.substring(0, 500);
        try {
            String body = new JSONObject().put("wish_id", wishId).put("user_id", me).put("body", t).toString();
            SupabaseRest.call("POST", "/rest/v1/birthday_wish_comments", body, "return=minimal", true, r -> done.run());
        } catch (Exception ignored) { }
    }
}

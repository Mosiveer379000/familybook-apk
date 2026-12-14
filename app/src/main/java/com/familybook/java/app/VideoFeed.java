package com.familybook.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * লং ভিডিও ("uploaded a video" পোস্ট) তালিকা — হোমের Shorts পেজের Videos ট্যাব ও প্রোফাইলের Videos ট্যাবের জন্য।
 * লং ভিডিও shorts টেবিলে যায় না, posts টেবিলে থাকে; তাই এখানে পোস্ট থেকে Short-এর মতো Info বানানো হয়
 * (Info.id = পোস্টের id, Info.post = ফিড-কার্ড), যাতে একই ফুল-স্ক্রিন ভিউয়ারে চলে।
 * গ্রুপের পোস্ট (group_id আছে) এখানে আসে না — সেগুলো গ্রুপের ভিতরে দেখায়।
 */
final class VideoFeed {

    interface Cb { void on(List<ShortStore.Info> list); }   // null = ব্যর্থ

    private VideoFeed() { }

    /** uid = null হলে সবার (পোস্টের প্রাইভেসি পরে ক্লায়েন্টে/সার্ভারে ছাঁকা হয়) */
    static void load(String uid, int limit, final Cb cb) {
        String path;
        try {
            path = "/rest/v1/posts?activity=eq." + URLEncoder.encode(ProfilePhotoPost.MARK + LongVideoActivity.PHRASE, "UTF-8")
                    + "&video_key=not.is.null&group_id=is.null"
                    + (uid == null ? "" : "&user_id=eq." + uid)
                    + "&select=id,user_id,image_key,video_key,text,created_at&order=created_at.desc&limit=" + limit;
        } catch (Exception e) { cb.on(null); return; }
        SupabaseRest.call("GET", path, null, null, true, r -> {
            if (!r.ok()) { cb.on(null); return; }
            final List<JSONObject> rows = new ArrayList<>();
            StringBuilder ids = new StringBuilder();
            try {
                JSONArray a = new JSONArray(r.body);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    String id = o.optString("id", "");
                    if (id.isEmpty() || o.isNull("video_key")) continue;
                    rows.add(o);
                    if (ids.length() > 0) ids.append(',');
                    ids.append(id);
                }
            } catch (Exception e) { cb.on(null); return; }
            if (rows.isEmpty()) { cb.on(new ArrayList<>()); return; }
            // ফিড-কার্ড (লাইক/কমেন্ট/প্রাইভেসি) একবারে এনে মেলাই
            SupabaseRest.call("GET", "/rest/v1/post_cards_g?id=in.(" + ids + ")", null, null, true, r2 -> {
                Map<String, Post> posts = new HashMap<>();
                if (r2.ok()) {
                    try {
                        JSONArray a = new JSONArray(r2.body);
                        for (int i = 0; i < a.length(); i++) {
                            Post p = Post.from(a.getJSONObject(i), SupabaseRest.uid());
                            if (p != null && p.id != null) posts.put(p.id, p);
                        }
                    } catch (Exception ignored) { }
                }
                List<ShortStore.Info> out = new ArrayList<>();
                for (JSONObject o : rows) {
                    Post p = posts.get(o.optString("id", ""));
                    if (p == null) continue;                 // দেখার অনুমতি নেই / কার্ড পাওয়া যায়নি
                    ShortStore.Info in = new ShortStore.Info();
                    in.id = o.optString("id", "");
                    in.uid = o.optString("user_id", "");
                    in.thumbKey = o.isNull("image_key") ? null : o.optString("image_key", null);
                    in.videoKey = o.optString("video_key", null);
                    in.title = o.isNull("text") ? "" : o.optString("text", "");
                    in.views = p.views;
                    in.createdAt = o.isNull("created_at") ? null : o.optString("created_at", null);
                    in.post = p;
                    ShortStore.registerOnly(in);
                    out.add(in);
                }
                cb.on(out);
            });
        });
    }
}

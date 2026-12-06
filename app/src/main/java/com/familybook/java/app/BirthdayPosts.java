package com.familybook.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * জন্মদিনের শুভেচ্ছা এখন সাধারণ পোস্ট: posts.birthday_for = যার জন্মদিন (sql/20_birthday_wish_posts.sql)।
 * এই ক্লাস চেনে কোন পোস্টগুলো শুভেচ্ছা, যাতে সেগুলো Home / Profile-এর সাধারণ টাইমলাইন / Search / Photos থেকে বাদ যায়
 * (শুভেচ্ছা দেখায় শুধু প্রোফাইলের "Birthday Wishes" সেকশনে)। post_cards ভিউ বদলাতে হয় না (PostAi-র মতোই আলাদা লুকআপ)।
 */
final class BirthdayPosts {

    private static final Set<String> WISH = new HashSet<>();      // জানা শুভেচ্ছা-পোস্টের id
    private static final Set<String> CHECKED = new HashSet<>();   // যাচাই হয়ে গেছে (শুভেচ্ছা হোক বা না হোক)
    private static final Map<String, String> TO = new HashMap<>();   // শুভেচ্ছা-পোস্ট id → যার জন্মদিন (প্রোফাইলের মালিক)
    private static final int CHUNK = 60;

    private BirthdayPosts() { }

    static synchronized boolean isWish(String id) { return id != null && WISH.contains(id); }

    static synchronized void addWish(String id) {
        if (id == null) return;
        WISH.add(id);
        CHECKED.add(id);
    }

    /** শুভেচ্ছা + কার (জন্মদিনের মানুষের uid) — পোস্টের হেডারে "লেখক ▶ জন্মদিনের মানুষ" দেখাতে */
    static synchronized void addWish(String id, String toUid) {
        addWish(id);
        if (id != null && toUid != null && !toUid.isEmpty()) TO.put(id, toUid);
    }

    /** এই শুভেচ্ছা-পোস্ট যার জন্মদিনের জন্য (না জানলে null) */
    static synchronized String recipient(String id) { return id == null ? null : TO.get(id); }

    /** জানা শুভেচ্ছাগুলো তালিকা থেকে সরায়; কিছু সরালে true */
    static boolean strip(List<Post> list) {
        if (list == null) return false;
        boolean any = false;
        for (Iterator<Post> it = list.iterator(); it.hasNext(); ) {
            Post p = it.next();
            if (isWish(p.id)) { it.remove(); any = true; }
        }
        return any;
    }

    /** তালিকার অযাচাই করা id-গুলো সার্ভারে জিজ্ঞেস করে; নতুন শুভেচ্ছা পেলে changed চালায় (মেইন থ্রেডে) */
    static void resolvePosts(List<Post> posts, Runnable changed) {
        List<String> ids = new ArrayList<>();
        if (posts != null) for (Post p : posts) if (p.id != null) ids.add(p.id);
        resolve(ids, changed);
    }

    static void resolve(Collection<String> all, final Runnable changed) {
        if (all == null || all.isEmpty() || !Net.isOnline()) return;
        final List<String> need = new ArrayList<>();
        synchronized (BirthdayPosts.class) {
            for (String id : all) if (id != null && !CHECKED.contains(id) && !need.contains(id)) need.add(id);
        }
        for (int i = 0; i < need.size(); i += CHUNK) {
            final List<String> part = need.subList(i, Math.min(need.size(), i + CHUNK));
            StringBuilder in = new StringBuilder();
            for (String id : part) in.append(in.length() > 0 ? "," : "").append(id);
            final List<String> asked = new ArrayList<>(part);
            SupabaseRest.call("GET", "/rest/v1/posts?id=in.(" + in + ")&birthday_for=not.is.null&select=id,birthday_for",
                    null, null, true, r -> {
                if (!r.ok()) return;                 // কলাম না থাকলে (SQL চালানো হয়নি) চুপচাপ বাদ
                boolean found = false;
                synchronized (BirthdayPosts.class) {
                    try {
                        JSONArray a = new JSONArray(r.body);
                        for (int k = 0; k < a.length(); k++) {
                            JSONObject o = a.optJSONObject(k);
                            if (o == null) continue;
                            String wid = o.optString("id");
                            String to = o.optString("birthday_for", "");
                            if (!to.isEmpty() && !"null".equals(to)) TO.put(wid, to);
                            if (WISH.add(wid)) found = true;
                        }
                    } catch (Exception ignored) { }
                    CHECKED.addAll(asked);
                }
                if (found && changed != null) changed.run();
            });
        }
    }
}

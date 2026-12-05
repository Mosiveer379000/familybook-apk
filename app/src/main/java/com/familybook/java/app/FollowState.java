package com.familybook.app;

import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** আমি যাদের ফলো করি তাদের uid-এর ক্যাশ: Home ফিডের নামের পাশে Follow বাটন দেখাবে কি না তা ঠিক করে */
public final class FollowState {
    private FollowState() { }

    private static final Set<String> FOLLOWING = new HashSet<>();
    private static boolean loaded;
    private static boolean loading;
    private static String owner;   // কোন অ্যাকাউন্টের তালিকা (লগআউট/লগইনে বদলালে আবার লোড)

    public static boolean isLoaded() {
        return loaded && me() != null && me().equals(owner);
    }

    public static boolean isFollowing(String uid) {
        return uid != null && FOLLOWING.contains(uid);
    }

    private static String me() { return Me.uid(); }

    /** তালিকা একবার লোড করে; শেষে cb চলে (মেইন থ্রেডে, SupabaseRest-এর callback যেখানে চলে) */
    public static void load(final Runnable cb) {
        final String my = me();
        if (my == null || loading) return;
        if (loaded && my.equals(owner)) return;
        loading = true;
        SupabaseRest.call("GET", "/rest/v1/follows?follower_id=eq." + my + "&select=followee_id&limit=5000",
                null, null, true, r -> {
            loading = false;
            if (!r.ok()) return;   // ব্যর্থ হলে loaded হবে না, বাটনও দেখাবে না; পরের বার আবার চেষ্টা
            try {
                JSONArray a = new JSONArray(r.body);
                FOLLOWING.clear();
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o != null) FOLLOWING.add(o.optString("followee_id"));
                }
                owner = my;
                loaded = true;
            } catch (Exception ignored) { return; }
            if (cb != null) cb.run();
        });
    }

    /** ফলো করে; সফল হলে ক্যাশে যোগ করে done(true) */
    public static void follow(final String target, final java.util.function.Consumer<Boolean> done) {
        final String my = me();
        if (my == null || target == null || my.equals(target)) { done.accept(false); return; }
        try {
            JSONObject row = new JSONObject().put("follower_id", my).put("followee_id", target);
            SupabaseRest.call("POST", "/rest/v1/follows?on_conflict=follower_id,followee_id",
                    row.toString(), "resolution=merge-duplicates,return=minimal", true, r -> {
                if (!r.ok()) { done.accept(false); return; }
                FOLLOWING.add(target);
                NotificationHelper.send(target, "follow", null);
                done.accept(true);
            });
        } catch (Exception e) {
            done.accept(false);
        }
    }

    public static void add(String uid) {
        if (uid != null) FOLLOWING.add(uid);
    }

    /** লগআউটে ক্যাশ মুছতে */
    public static void clear() {
        FOLLOWING.clear();
        loaded = false;
        owner = null;
    }

    /** প্রোফাইল থেকে Unfollow/Block করলে ক্যাশ ঠিক রাখতে */
    public static void remove(String uid) {
        if (uid != null) FOLLOWING.remove(uid);
    }
}

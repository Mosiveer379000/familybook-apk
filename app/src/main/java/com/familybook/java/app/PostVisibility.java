package com.familybook.app;

import org.json.JSONArray;

import java.util.HashSet;
import java.util.Set;

/**
 * কে কী দেখতে পারবে (Home ফিড, প্রোফাইল, Shorts): ফলো না করলেও পোস্ট / ভিডিও / ছবি / Memory দেখা যায়।
 * শুধু এই তিনটি বাদ:
 *   ১) Privacy = Only me ("me" / "only_me")
 *   ২) প্রাইভেট গ্রুপের পোস্ট (গ্রুপ Public না হলে)
 *   ৩) Lock করা প্রোফাইল — ফলোয়ার ছাড়া কিছুই দেখায় না
 * সার্ভারের RLS (sql/memory_menu_and_visibility.sql) একই নিয়ম মানে; এই ক্লাস অ্যাপের দিকে একই ফিল্টার দেয়।
 */
final class PostVisibility {
    private PostVisibility() { }

    private static final Set<String> LOCKED = new HashSet<>();

    /** Lock করা প্রোফাইলের uid তালিকা সার্ভার থেকে আনে (is_locked = true); শেষে done (মেইন থ্রেডে) */
    static void loadLocked(final Runnable done) {
        SupabaseRest.call("GET", "/rest/v1/profiles?is_locked=eq.true&select=id&limit=5000",
                null, null, true, r -> {
            if (r.ok()) {
                LOCKED.clear();
                try {
                    JSONArray a = new JSONArray(r.body);
                    for (int i = 0; i < a.length(); i++) LOCKED.add(a.getJSONObject(i).optString("id"));
                } catch (Exception ignored) { }
            }
            if (done != null) done.run();
        });
    }

    static boolean isLocked(String uid) { return uid != null && LOCKED.contains(uid); }

    /** privacy মান "Only me" কি? (পোস্টে "me", Memory/Short সেটিংসে "only_me") */
    static boolean isOnlyMe(String privacy) {
        return "me".equals(privacy) || "only_me".equals(privacy);
    }

    /** অন্যের (ফলো না করা) পোস্ট দেখানো যাবে কি: Only me নয় + প্রাইভেট গ্রুপের নয় */
    static boolean postShown(Post p) {
        if (p == null || isOnlyMe(p.privacy)) return false;
        return !(p.isGroupPost() && !"public".equals(p.groupVisibility));
    }

    /** ওই মানুষের কনটেন্ট আমি দেখতে পারব কি: নিজের হলে হ্যাঁ; Lock করা হলে শুধু ফলো করলে */
    static boolean ownerAllowed(String ownerUid, boolean iFollowOwner) {
        if (ownerUid == null) return true;
        if (ownerUid.equals(SupabaseRest.uid())) return true;
        return !isLocked(ownerUid) || iFollowOwner;
    }
}

package com.familybook.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * ব্লক লিস্ট Supabase ডেটাবেসের blocked_users টেবিলে সেভ হয়।
 * সব নেটওয়ার্ক কাজ SupabaseRest দিয়ে হয় (background thread, callback main thread-এ)।
 *
 * ব্যবহার:
 *   BlockManager.block(user.getId(), user.getName(), user.getPhotoUrl(), new BlockManager.Result<Void>() {
 *       public void onSuccess(Void v) { ... }
 *       public void onError(String msg) { ... }
 *   });
 */
public class BlockManager {

    public interface Result<T> {
        void onSuccess(T data);
        void onError(String message);
    }

    public static class BlockedUser {
        public String id, name, photoUrl;
        public BlockedUser(String id, String name, String photoUrl) {
            this.id = id;
            this.name = name;
            this.photoUrl = photoUrl;
        }
    }

    private static final String TABLE = "/rest/v1/blocked_users";

    /** আমি যাদের ব্লক করেছি + যারা আমাকে ব্লক করেছে — তাদের uid-গুলো (ফিডে এদের পোস্ট দেখানো হবে না) */
    public static void loadRelated(String myUid, Result<java.util.Set<String>> cb) {
        if (myUid == null) { cb.onError("no user"); return; }
        SupabaseRest.call("GET",
                TABLE + "?or=(blocker_id.eq." + myUid + ",blocked_id.eq." + myUid + ")&select=blocker_id,blocked_id&limit=5000",
                null, null, true, r -> {
                    if (!r.ok()) { cb.onError(SupabaseRest.errorText(r)); return; }
                    try {
                        JSONArray arr = new JSONArray(r.body);
                        java.util.Set<String> out = new java.util.HashSet<>();
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            String a = o.optString("blocker_id", ""), b = o.optString("blocked_id", "");
                            out.add(myUid.equals(a) ? b : a);
                        }
                        out.remove("");
                        cb.onSuccess(out);
                    } catch (Exception e) {
                        cb.onError("Parse error: " + e.getMessage());
                    }
                });
    }

    // ---------- ব্লক লিস্ট আনা ----------
    public static void getAll(Result<List<BlockedUser>> cb) {
        SupabaseRest.call("GET",
                TABLE + "?select=blocked_id,blocked_name,blocked_photo_url&order=created_at.desc",
                null, null, true, r -> {
                    if (!r.ok()) {
                        cb.onError(SupabaseRest.errorText(r));
                        return;
                    }
                    try {
                        JSONArray arr = new JSONArray(r.body);
                        List<BlockedUser> list = new ArrayList<>();
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            list.add(new BlockedUser(
                                    o.getString("blocked_id"),
                                    o.getString("blocked_name"),
                                    o.isNull("blocked_photo_url") ? "" : o.getString("blocked_photo_url")));
                        }
                        cb.onSuccess(list);
                    } catch (Exception e) {
                        cb.onError("Parse error: " + e.getMessage());
                    }
                });
    }

    // ---------- ব্লক করা ----------
    public static void block(String blockedId, String name, String photoUrl, Result<Void> cb) {
        try {
            JSONObject o = new JSONObject();
            o.put("blocked_id", blockedId);
            o.put("blocked_name", name);
            o.put("blocked_photo_url", photoUrl == null ? JSONObject.NULL : photoUrl);

            SupabaseRest.call("POST",
                    TABLE + "?on_conflict=blocker_id,blocked_id",
                    o.toString(),
                    "resolution=ignore-duplicates,return=minimal",
                    true, r -> done(r, cb));
        } catch (Exception e) {
            cb.onError(e.getMessage());
        }
    }

    // ---------- আনব্লক করা ----------
    public static void unblock(String blockedId, Result<Void> cb) {
        SupabaseRest.call("DELETE",
                TABLE + "?blocked_id=eq." + android.net.Uri.encode(blockedId),
                null, null, true, r -> done(r, cb));
    }


    // ---------- সব ৩-ডট মেনু থেকে ব্লক: একই কনফার্ম + একই কাজ ----------

    /** এই সেশনে ব্লক করা uid — নিচে খোলা প্রোফাইল পেজ ফিরে এসে নিজে বন্ধ হয় */
    public static final java.util.Set<String> sessionBlocked =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * কনফার্ম ডায়ালগ → blocked_users-এ সেভ → দুই দিকের follow ও follow-নোটিফিকেশন মোছা → ফিড রিফ্রেশ।
     * পোস্ট/রিল/প্রোফাইল — সব ৩-ডট মেনু এখান দিয়েই ব্লক করে। onDone মেইন থ্রেডে ডাকে।
     */
    public static void confirmAndBlock(final android.app.Activity a, final String targetUid,
                                       final String name, final String photoUrl, final Runnable onDone) {
        if (a == null || a.isFinishing() || targetUid == null || targetUid.isEmpty()) return;
        final String my = Me.uid();
        if (my == null || my.equals(targetUid)) return;
        final String nm = (name != null && !name.isEmpty()) ? name : "this user";
        new android.app.AlertDialog.Builder(a)
                .setTitle("Block " + nm + "?")
                .setMessage("They won't be able to find you in search or follow you. You will no longer follow each other.")
                .setPositiveButton("Block", (d, w) -> doBlock(a, my, targetUid, nm, photoUrl, onDone))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void doBlock(final android.app.Activity a, final String my, final String target,
                                final String name, final String photoUrl, final Runnable onDone) {
        if (!Net.check(a)) return;
        block(target, "this user".equals(name) ? "Family Member" : name, photoUrl, new Result<Void>() {
            @Override public void onSuccess(Void v) {
                String both = "or=(and(follower_id.eq." + my + ",followee_id.eq." + target + "),"
                        + "and(follower_id.eq." + target + ",followee_id.eq." + my + "))";
                SupabaseRest.call("DELETE", "/rest/v1/follows?" + both, null, "return=minimal", true, x -> { });
                SupabaseRest.call("DELETE", "/rest/v1/notifications?user_id=eq." + target
                        + "&actor_id=eq." + my + "&type=eq.follow", null, null, true, x -> { });
                FollowState.remove(target);
                sessionBlocked.add(target);
                if (a.isFinishing()) return;
                TopToast.show(a, "Blocked");
                PostOps.changed(a);          // Home/Profile ফিড নতুন করে লোড — ব্লক করা ইউজারের পোস্ট সরে যায়
                if (onDone != null) onDone.run();
            }
            @Override public void onError(String message) {
                if (!a.isFinishing()) TopToast.show(a, message == null ? "Could not block" : message);
            }
        });
    }

    private static void done(SupabaseRest.Resp r, Result<Void> cb) {
        if (r.ok()) cb.onSuccess(null);
        else cb.onError(SupabaseRest.errorText(r));
    }
}

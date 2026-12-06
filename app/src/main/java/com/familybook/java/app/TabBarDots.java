package com.familybook.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * নিচের বারের Members ও Groups আইকনের লাল ডট।
 *
 *  - Members: নতুন ফলোয়ার এলে। Members পেজ খুললে ডট চলে যায় (দেখা-হয়ে-গেছে সময় ফোনে জমা)।
 *    সময় ফোনের ঘড়ি থেকে নয়, সার্ভারের created_at থেকেই মেলানো হয় — তাই ঘড়ি ভুল থাকলেও ঠিক চলে।
 *    প্রথমবার চালুর সময় আগের ফলোয়ারদের জন্য ডট দেখায় না।
 *  - Groups: আমাকে কোনো গ্রুপে ইনভাইট করা হয়ে থাকলে (pending), অথবা আমি যে গ্রুপের অ্যাডমিন সেখানে
 *    কেউ জয়েন রিকোয়েস্ট (pending) পাঠালে। ইনভাইট/রিকোয়েস্ট সামলালে ডট নিজে নিজে চলে যায়।
 *
 * ডট দেখাবে কি না তা Settings > Tab bar > Manage notification dots-এর টগলে ঠিক হয় (TabBarKit দেখে)।
 */
public final class TabBarDots {
    private TabBarDots() { }

    private static final String FILE = "fb_tabbar_dots";
    private static final long FRESH_MS = 30_000L;

    private static boolean members, groups;
    private static long at = 0;
    private static String owner;
    private static boolean busy;

    public static boolean members() { return members; }

    public static boolean groups() { return groups; }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String key(String me) { return "mem_seen_" + me; }

    /** ডট নতুন করে হিসাব করে; শেষে done চলে (কিছু বদলালেই)। ৩০ সেকেন্ডের মধ্যে আবার ডাকলে কিছু করে না। */
    public static void refresh(final Context ctx, final boolean force, final Runnable done) {
        final String me = SupabaseRest.uid();
        if (me == null || busy) return;
        if (!me.equals(owner)) { owner = me; members = false; groups = false; at = 0; }
        if (!force && System.currentTimeMillis() - at < FRESH_MS) return;
        busy = true;
        at = System.currentTimeMillis();
        final Context app = ctx.getApplicationContext();

        // ১) Members: সবচেয়ে নতুন ফলোয়ারের created_at
        SupabaseRest.call("GET", "/rest/v1/follows?followee_id=eq." + me
                + "&select=created_at&order=created_at.desc&limit=1", null, null, true, r -> {
            if (r.ok()) {
                String latest = firstString(r.body, "created_at");
                SharedPreferences p = sp(app);
                String seen = p.getString(key(me), null);
                boolean dot;
                if (seen == null) {
                    // প্রথমবার: আগের ফলোয়ারদের জন্য ডট নয়
                    p.edit().putString(key(me), latest == null ? "" : latest).apply();
                    dot = false;
                } else {
                    dot = latest != null && latest.compareTo(seen) > 0;
                }
                members = dot;
            }
            loadGroups(app, me, done);
        });
    }

    /** ২) Groups: pending ইনভাইট, নইলে আমার অ্যাডমিন-গ্রুপের pending জয়েন রিকোয়েস্ট */
    private static void loadGroups(final Context app, final String me, final Runnable done) {
        SupabaseRest.call("GET", "/rest/v1/group_invites?invitee_id=eq." + me
                + "&status=eq.pending&select=group_id&limit=1", null, null, true, r1 -> {
            if (r1.ok() && count(r1.body) > 0) { finish(true, done); return; }
            SupabaseRest.call("GET", "/rest/v1/group_members?user_id=eq." + me
                    + "&role=eq.admin&status=eq.active&select=group_id&limit=200", null, null, true, r2 -> {
                if (!r2.ok()) { finish(groups, done); return; }
                String ids = ids(r2.body);
                if (ids.isEmpty()) { finish(false, done); return; }
                SupabaseRest.call("GET", "/rest/v1/group_members?group_id=in.(" + ids
                        + ")&status=eq.pending&select=user_id&limit=1", null, null, true, r3 -> {
                    finish(r3.ok() ? count(r3.body) > 0 : groups, done);
                });
            });
        });
    }

    private static void finish(boolean g, Runnable done) {
        boolean changed = g != groups;
        groups = g;
        busy = false;
        if (done != null) done.run();
    }

    /** Members পেজ খুললে: এখনকার সবচেয়ে নতুন ফলোয়ারকে "দেখা হয়েছে" ধরে ডট সরায় */
    public static void markMembersSeen(final Context ctx) {
        final String me = SupabaseRest.uid();
        if (me == null) return;
        members = false;
        final Context app = ctx.getApplicationContext();
        SupabaseRest.call("GET", "/rest/v1/follows?followee_id=eq." + me
                + "&select=created_at&order=created_at.desc&limit=1", null, null, true, r -> {
            if (!r.ok()) return;
            String latest = firstString(r.body, "created_at");
            sp(app).edit().putString(key(me), latest == null ? "" : latest).apply();
        });
    }

    // ---------- ছোট সাহায্যকারী ----------

    private static int count(String body) {
        try { return new JSONArray(body).length(); } catch (Exception e) { return 0; }
    }

    private static String firstString(String body, String field) {
        try {
            JSONArray a = new JSONArray(body);
            if (a.length() == 0) return null;
            JSONObject o = a.optJSONObject(0);
            String s = o == null ? "" : o.optString(field, "");
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        }
    }

    private static String ids(String body) {
        StringBuilder sb = new StringBuilder();
        try {
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String g = o.optString("group_id", "");
                if (g.isEmpty()) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(g);
            }
        } catch (Exception ignored) { }
        return sb.toString();
    }
}

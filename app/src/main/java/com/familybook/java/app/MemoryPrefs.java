package com.familybook.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * অন্যের Memory-র ৩-ডট মেনুর পছন্দ (sql/memory_menu_and_visibility.sql):
 *  - Interested      → memory_prefs (pref = 1)  : ওই মানুষের Memory Home-এর সারিতে আগে আসে
 *  - Not interested  → memory_prefs (pref = -1) : ওই মানুষের Memory Home-এর সারিতে আর আসে না
 *  - Mute            → memory_mutes             : ওই মানুষের Memory Home-এর সারিতে আর আসে না
 * টেবিল না থাকলে (SQL চালানো বাকি) চুপচাপ খালি ধরে নেয়; অ্যাপ ভাঙে না।
 */
final class MemoryPrefs {
    private MemoryPrefs() { }

    private static final Map<String, Integer> PREF = new HashMap<>();
    private static final Set<String> MUTED = new HashSet<>();

    /** সার্ভার থেকে আমার পছন্দ ও মিউট তালিকা আনে; সফল/ব্যর্থ যাই হোক শেষে done চলে (মেইন থ্রেডে) */
    static void load(final Runnable done) {
        final String me = SupabaseRest.uid();
        if (me == null) { if (done != null) done.run(); return; }
        SupabaseRest.call("GET", "/rest/v1/memory_prefs?user_id=eq." + me + "&select=target_id,pref&limit=2000",
                null, null, true, r1 -> {
            if (r1.ok()) {
                PREF.clear();
                try {
                    JSONArray a = new JSONArray(r1.body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        PREF.put(o.optString("target_id"), o.optInt("pref", 0));
                    }
                } catch (Exception ignored) { }
            }
            SupabaseRest.call("GET", "/rest/v1/memory_mutes?user_id=eq." + me + "&select=target_id&limit=2000",
                    null, null, true, r2 -> {
                if (r2.ok()) {
                    MUTED.clear();
                    try {
                        JSONArray a = new JSONArray(r2.body);
                        for (int i = 0; i < a.length(); i++) MUTED.add(a.getJSONObject(i).optString("target_id"));
                    } catch (Exception ignored) { }
                }
                if (done != null) done.run();
            });
        });
    }

    /** 1 = Interested, -1 = Not interested, 0 = কিছু না */
    static int pref(String uid) {
        Integer v = uid == null ? null : PREF.get(uid);
        return v == null ? 0 : v;
    }

    static boolean isMuted(String uid) { return uid != null && MUTED.contains(uid); }

    /** Home-এর সারিতে এই মানুষের Memory লুকাবে কি না (নিজেরটা কখনো নয়) */
    static boolean hiddenFromRow(String uid) {
        return !uid.equals(SupabaseRest.uid()) && (isMuted(uid) || pref(uid) < 0);
    }

    /** value: 1 = Interested, -1 = Not interested, 0 = সরাও */
    static void setPref(String target, int value) {
        final String me = SupabaseRest.uid();
        if (me == null || target == null) return;
        if (value == 0) {
            PREF.remove(target);
            SupabaseRest.call("DELETE", "/rest/v1/memory_prefs?user_id=eq." + me + "&target_id=eq." + target,
                    null, "return=minimal", true, null);
            return;
        }
        PREF.put(target, value);
        try {
            JSONObject o = new JSONObject().put("user_id", me).put("target_id", target).put("pref", value);
            SupabaseRest.call("POST", "/rest/v1/memory_prefs?on_conflict=user_id,target_id", o.toString(),
                    "resolution=merge-duplicates,return=minimal", true, null);
        } catch (Exception ignored) { }
    }

    static void mute(String target) {
        final String me = SupabaseRest.uid();
        if (me == null || target == null) return;
        MUTED.add(target);
        try {
            JSONObject o = new JSONObject().put("user_id", me).put("target_id", target);
            SupabaseRest.call("POST", "/rest/v1/memory_mutes?on_conflict=user_id,target_id", o.toString(),
                    "resolution=ignore-duplicates,return=minimal", true, null);
        } catch (Exception ignored) { }
    }

    static void unmute(String target) {
        final String me = SupabaseRest.uid();
        if (me == null || target == null) return;
        MUTED.remove(target);
        SupabaseRest.call("DELETE", "/rest/v1/memory_mutes?user_id=eq." + me + "&target_id=eq." + target,
                null, "return=minimal", true, null);
    }
}

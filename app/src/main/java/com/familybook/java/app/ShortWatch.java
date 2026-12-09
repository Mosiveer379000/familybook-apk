package com.familybook.app;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * Short দেখার সময় রেকর্ড (Analytics > Views type)।
 * level 0 = দেখা শুরু, 3 = অন্তত ৩ সেকেন্ড, 60 = অন্তত ১ মিনিট।
 * টেবিল: short_watch (supabase_short_watch.sql)। নিজের Short গোনা হয় না; একই সেশনে একই লেভেল একবারই যায়।
 */
final class ShortWatch {
    private static final Set<String> SENT = new HashSet<>();

    private ShortWatch() { }

    static void record(ShortStore.Info info, int level) {
        final String me = SupabaseRest.uid();
        if (me == null || info == null || info.id == null || info.uid == null || me.equals(info.uid)) return;
        if (!SENT.add(info.id + ":" + level)) return;
        try {
            JSONObject row = new JSONObject()
                    .put("short_id", info.id)
                    .put("viewer_id", me)
                    .put("owner_id", info.uid);
            if (level >= 3) row.put("w3", true);
            if (level >= 60) row.put("w60", true);
            SupabaseRest.call("POST", "/rest/v1/short_watch?on_conflict=short_id,viewer_id", row.toString(),
                    "resolution=merge-duplicates,return=minimal", true, r -> { });
        } catch (Exception ignored) { }
    }
}

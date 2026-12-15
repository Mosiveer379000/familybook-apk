package com.familybook.app;

import android.graphics.drawable.GradientDrawable;
import android.util.LruCache;
import android.view.View;
import android.widget.TextView;

import org.json.JSONArray;

/**
 * Weekly challenge level badge (small "L1".."L7" pill) next to the profile photo on Home post cards.
 * Level = highest COMPLETED level in challenge_progress (nothing is shown before Level 1 is completed).
 * Needs the SELECT policy from level_badge_policy.sql so other people's completed rows can be read.
 */
final class LevelBadge {
    private LevelBadge() { }

    private static final long TTL_MS = 5 * 60 * 1000L;
    private static final LruCache<String, long[]> CACHE = new LruCache<>(300);   // uid -> {level, time}

    private static final int[][] COLORS = {
            {0xFFF57C00, 0xFFF57C00},   // L1 orange
            {0xFF8E44AD, 0xFF8E44AD},   // L2 purple
            {0xFF2ECC40, 0xFFC6E31A},   // L3 green + lime
            {0xFFE41E3F, 0xFF8A8D91},   // L4 red + gray
            {0xFF31A24C, 0xFF1877F2},   // L5 green + blue
            {0xFFF9D423, 0xFFD4A017},   // L6 golden
            {0xFF31A24C, 0xFFFF8A00}    // L7 green + orange
    };

    static void bind(final TextView tv, final String uid) {
        if (tv == null) return;
        tv.setTag(uid);
        long[] c = uid == null ? null : CACHE.get(uid);
        if (c != null && System.currentTimeMillis() - c[1] < TTL_MS) { show(tv, (int) c[0]); return; }
        if (c != null) show(tv, (int) c[0]); else tv.setVisibility(View.GONE);
        if (uid == null) return;
        SupabaseRest.call("GET", "/rest/v1/challenge_progress?user_id=eq." + uid + "&select=level&completed_at=not.is.null&order=level.desc&limit=1",
                null, null, true, r -> {
            if (!r.ok() || r.body == null) return;   // failed: do not cache, try again next bind
            int lv = 0;
            try {
                JSONArray a = new JSONArray(r.body);
                if (a.length() > 0) lv = a.getJSONObject(0).optInt("level", 0);
            } catch (Exception ignored) { }
            CACHE.put(uid, new long[]{lv, System.currentTimeMillis()});
            if (uid.equals(tv.getTag())) show(tv, lv);
        });
    }

    private static void show(TextView tv, int lv) {
        if (lv < 1 || lv > 7) { tv.setVisibility(View.GONE); return; }
        float d = tv.getResources().getDisplayMetrics().density;
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, COLORS[lv - 1]);
        g.setCornerRadius(10 * d);
        g.setStroke(Math.round(1.5f * d), 0xFFFFFFFF);
        tv.setBackground(g);
        tv.setText("L" + lv);
        tv.setVisibility(View.VISIBLE);
    }
}

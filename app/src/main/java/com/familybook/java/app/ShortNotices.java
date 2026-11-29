package com.familybook.app;

/** নিজের Short-এর "আপলোড হয়েছে" ও ভিউ-ধাপের নোটিফিকেশন সার্ভারে তৈরি করায় (sql/15) */
final class ShortNotices {
    private static long last = 0;
    private static String lastUid = "";

    static void check(boolean force) {
        String uid = SupabaseRest.uid();
        if (uid == null) return;
        long now = System.currentTimeMillis();
        if (!force && uid.equals(lastUid) && now - last < 60_000L) return;   // মিনিটে একবার
        last = now;
        lastUid = uid;
        SupabaseRest.call("POST", "/rest/v1/rpc/fb_short_notices", "{}", null, true, r -> { });
    }
}

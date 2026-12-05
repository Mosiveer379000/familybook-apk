package com.familybook.app;

import android.app.Activity;
import android.content.Intent;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * প্রতিটি স্ক্রিন খোলার সময় (FamilyBookApp থেকে) ডাকা হয়।
 * Email verify না করে ৩ দিন পার হলে ForceVerifyActivity খুলে আটকে দেয় — Verify না করা পর্যন্ত অ্যাপ চলবে না।
 * অবস্থা ফোনে জমানো; না থাকলে (নতুন ফোন/ইনস্টল) প্রোফাইল থেকে একবার এনে বসায়।
 */
final class EmailVerifyGate {
    private EmailVerifyGate() { }

    static boolean showing = false;
    private static final Set<String> fetching = new HashSet<>();
    private static final Set<String> checkedLegacy = new HashSet<>();   // প্রতি অ্যাপ-চালুতে একবার

    static void check(final Activity a) {
        if (a instanceof LoginActivity || a instanceof RegisterActivity || a instanceof ForceVerifyActivity
                || a instanceof OfflineActivity || a instanceof ForgotPasswordActivity) return;
        if (showing || !SupabaseRest.isLoggedIn()) return;
        final String uid = SupabaseRest.uid();
        if (uid == null) return;

        String st = EmailVerifyReminder.state(a, uid);
        if (st.equals("verified")) return;

        if (st.equals("legacy")) {
            // পুরোনো অ্যাকাউন্ট: আটকানো নেই, কিন্তু verify না হলে ২ ঘণ্টা পর পর নোটিফিকেশন আসবে
            EmailVerifyReminder.start(a, uid);
            EmailVerifyReminder.askNotifPermission(a);
            if (Net.isOnline() && checkedLegacy.add(uid)) {          // অন্য ফোনে verify হয়ে থাকলে এখানে ধরা পড়ে
                Db.getMine("profiles", (row, err) -> {
                    if (err != null || row == null) { checkedLegacy.remove(uid); return; }
                    EmailVerifyReminder.applyFromProfile(a.getApplicationContext(), uid, row.optJSONObject("info"));
                });
            }
            return;
        }

        if (st.startsWith("pending:")) {
            EmailVerifyReminder.start(a, uid);                       // আগে থেকে থাকলে কিছু বদলায় না
            EmailVerifyReminder.askNotifPermission(a);
            if (EmailVerifyReminder.mustVerifyNow(a, uid)) force(a);
            return;
        }

        // অবস্থা অজানা: প্রোফাইল থেকে একবার জানি
        if (!Net.isOnline() || !fetching.add(uid)) return;
        Db.getMine("profiles", (row, err) -> {
            fetching.remove(uid);
            if (err != null || row == null) return;
            JSONObject info = row.optJSONObject("info");
            EmailVerifyReminder.applyFromProfile(a.getApplicationContext(), uid, info);
            if (!a.isFinishing()) EmailVerifyReminder.askNotifPermission(a);
            if (!a.isFinishing() && EmailVerifyReminder.mustVerifyNow(a, uid)) force(a);
        });
    }

    private static void force(Activity a) {
        if (showing) return;
        showing = true;
        a.startActivity(new Intent(a, ForceVerifyActivity.class));
    }
}

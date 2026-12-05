package com.familybook.app;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.TaskStackBuilder;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

/**
 * Email verify অবস্থা + ২ ঘণ্টা পর পর রিমাইন্ডার।
 *
 * অবস্থা (ফোনে, ইউজার অনুযায়ী): "" অজানা · "verified" · "legacy" (পুরোনো ইউজার, চাপ নেই) · "pending:<শুরুর সময় ms>"
 * - Skip করে ঢুকলে pending শুরু; Email verify না হওয়া পর্যন্ত প্রতি ২ ঘণ্টায় নোটিফিকেশন।
 * - "legacy" (পুরোনো, verify হয়নি এমন ইউজার): নোটিফিকেশন আসে (প্রতি ২ ঘণ্টায়), কিন্তু অ্যাপ আটকায় না।
 * - ৩ দিন পার হলে নোটিফিকেশন আরও জোরালো হয় এবং অ্যাপে ঢুকলে Verify না করা পর্যন্ত ForceVerifyActivity আটকে দেয়।
 * - নোটিফিকেশনে চাপলে Edit profile → Contact info সেকশনে যায়।
 */
public final class EmailVerifyReminder {
    private EmailVerifyReminder() { }

    static final String EXTRA_SCROLL_CONTACT = "scroll_contact";
    /** Skip করার ৩ দিন পর verify বাধ্যতামূলক */
    static final long GRACE_MS = 3L * 24 * 60 * 60 * 1000;

    private static final String PREFS = "fb_email_verify";
    private static final String WORK = "email_verify_reminder";
    private static final String CH_NORMAL = "email_verify";
    private static final String CH_URGENT = "email_verify_urgent";
    private static final int NOTIF_ID = 7201;
    private static final long HOURS = 2;

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------ অবস্থা

    static String state(Context c, String uid) {
        return uid == null ? "" : sp(c).getString("state_" + uid, "");
    }

    static void setState(Context c, String uid, String s) {
        if (uid != null) sp(c).edit().putString("state_" + uid, s).apply();
    }

    /** pending হলে শুরুর সময় (ms), নইলে 0 */
    static long pendingSince(Context c, String uid) {
        String s = state(c, uid);
        if (!s.startsWith("pending:")) return 0;
        try { return Long.parseLong(s.substring(8)); } catch (Exception e) { return 0; }
    }

    static boolean mustVerifyNow(Context c, String uid) {
        long t = pendingSince(c, uid);
        return t > 0 && System.currentTimeMillis() - t >= GRACE_MS;
    }

    /** সার্ভারের প্রোফাইল থেকে জানা অবস্থা বসায় (অন্য ফোনে লগইন করলেও চলে) */
    static void applyFromProfile(Context c, String uid, JSONObject info) {
        if (info != null && info.optBoolean("emailVerified", false)) {
            setState(c, uid, "verified");
        } else if (info != null && info.optLong("emailPendingSince", 0) > 0) {
            setState(c, uid, "pending:" + info.optLong("emailPendingSince"));
            start(c, uid);
        } else {
            setState(c, uid, "legacy");
            start(c, uid);      // verify না হওয়া পুরোনো অ্যাকাউন্টেও ২ ঘণ্টা পর পর রিমাইন্ডার (জোর করে আটকানো ছাড়া)
        }
    }

    // ------------------------------------------------------------ নোটিফিকেশন পারমিশন (Android 13+)

    private static boolean askedNotifPerm = false;

    /** Android 13+ এ POST_NOTIFICATIONS না থাকলে নোটিফিকেশন চুপচাপ বাদ পড়ে; তাই একবার চেয়ে নেয় */
    static void askNotifPermission(android.app.Activity a) {
        if (Build.VERSION.SDK_INT < 33 || askedNotifPerm) return;
        if (a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askedNotifPerm = true;
            a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIF_ID);
        }
    }

    // ------------------------------------------------------------ শুরু / শেষ

    /** Skip করে রেজিস্ট্রেশন শেষ হলে ডাকুন: ৩ দিনের ঘড়ি + ২ ঘণ্টার রিমাইন্ডার শুরু */
    public static void registerSkipped(Context c, String uid) {
        if (uid == null || uid.isEmpty()) return;
        long since = pendingSince(c, uid);
        if (since == 0) {
            since = System.currentTimeMillis();
            setState(c, uid, "pending:" + since);
        }
        try {
            Db.mergeMyInfo(new JSONObject().put("emailVerified", false).put("emailPendingSince", since), e -> { });
        } catch (Exception ignored) { }
        start(c, uid);
    }

    /** ২ ঘণ্টা পর থেকে প্রতি ২ ঘণ্টায়; আগে থেকে থাকলে অপরিবর্তিত (KEEP) */
    public static void start(Context c, String uid) {
        if (uid == null || uid.isEmpty()) return;
        sp(c).edit().putString("pending_uid", uid).apply();
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(Work.class, HOURS, TimeUnit.HOURS)
                .setInitialDelay(HOURS, TimeUnit.HOURS)
                .build();
        WorkManager.getInstance(c.getApplicationContext())
                .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req);
    }

    /** Email verify হলে ডাকুন: রিমাইন্ডার বন্ধ, নোটিফিকেশন মুছে যায়, অবস্থা verified */
    public static void markVerified(Context c) {
        Context app = c.getApplicationContext();
        setState(app, SupabaseRest.uid(), "verified");
        sp(app).edit().remove("pending_uid").apply();
        WorkManager.getInstance(app).cancelUniqueWork(WORK);
        NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(NOTIF_ID);
        try {
            Db.mergeMyInfo(new JSONObject().put("emailVerified", true), e -> { });
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------ Worker

    public static class Work extends Worker {
        public Work(@NonNull Context context, @NonNull WorkerParameters params) { super(context, params); }

        @NonNull @Override
        public Result doWork() {
            Context app = getApplicationContext();
            String pending = sp(app).getString("pending_uid", "");
            if (pending.isEmpty()) {
                WorkManager.getInstance(app).cancelUniqueWork(WORK);
                return Result.success();
            }
            String me = SupabaseRest.uid();
            if (me == null || !me.equals(pending)) return Result.success();   // লগআউট/অন্য অ্যাকাউন্ট: এবার বাদ
            String st = state(app, me);
            if (st.equals("verified")) {
                WorkManager.getInstance(app).cancelUniqueWork(WORK);
                return Result.success();
            }
            notifyNow(app, mustVerifyNow(app, me));
            return Result.success();
        }
    }

    private static void notifyNow(Context app, boolean urgent) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(
                    Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            String ch = urgent ? CH_URGENT : CH_NORMAL;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(urgent
                        ? new NotificationChannel(CH_URGENT, "Email verification (required)", NotificationManager.IMPORTANCE_HIGH)
                        : new NotificationChannel(CH_NORMAL, "Email verification", NotificationManager.IMPORTANCE_DEFAULT));
            }

            // চাপলে: Home → Edit profile (Profile info) → Contact info; Back দিলে Home-এ ফেরে
            Intent home = new Intent(app, HomeActivity.class);
            Intent edit = new Intent(app, ProfileInfoEditActivity.class)
                    .putExtra("uid", SupabaseRest.uid())
                    .putExtra(EXTRA_SCROLL_CONTACT, true);
            PendingIntent pi = TaskStackBuilder.create(app)
                    .addNextIntent(home)
                    .addNextIntent(edit)
                    .getPendingIntent(NOTIF_ID, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            String title = urgent ? "Action required: verify your email" : "Verify your email";
            String text = urgent
                    ? "Your 3-day grace period is over. Verify your email now or you can't keep using Family Book."
                    : "Verify your email to secure your Family Book account.";
            NotificationCompat.Builder b = new NotificationCompat.Builder(app, ch)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(text + " Tap to open Contact info."))
                    .setPriority(urgent ? NotificationCompat.PRIORITY_HIGH : NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(!urgent)
                    .setOnlyAlertOnce(false)
                    .setContentIntent(pi);
            nm.notify(NOTIF_ID, b.build());
        } catch (Exception ignored) { }
    }
}

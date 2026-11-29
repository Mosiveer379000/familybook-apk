package com.familybook.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * "আজ যাদের জন্মদিন" — যারা আমাকে ফলো করে (আগে) + আমি যাদের ফলো করি (Supabase RPC birthdays_today, sql/12_birthday_wishes.sql)।
 *
 * ব্যবহার:
 *  - NotificationActivity: "Today is X's birthday" সারি (ডাটাবেসে নোটিফিকেশন সারি বানানো হয় না — প্রতিদিন নিজে তৈরি হয়)
 *  - BirthdayWorker: ফোনের সিস্টেম নোটিফিকেশন (দিনে একবার)
 *  - BirthdayReminderActivity: birthday_reminder.html-এর "Today" তালিকা
 *
 * তারিখ ফোনের লোকাল সময়ে ধরা হয়।
 */
final class BirthdayToday {

    static final class Person {
        String uid, name, avatarKey;
        String mode = "wish";       // wish = টাইমলাইনে লেখার বক্স; message = "Message" বাটন (তার "Wishes from followers" বন্ধ, বা আমি তাকে ফলো করি না)
        boolean followsMe;          // সে আমাকে ফলো করে
        boolean wished;             // এ বছর আমি আগেই লিখেছি
    }

    interface Cb { void on(List<Person> list); }

    private static final String SP = "fb_bday_today";
    private static final long FRESH_MS = 10L * 60 * 1000;

    private static List<Person> cache = new ArrayList<>();
    private static String cacheDay = "";
    private static long cacheAt = 0;

    private BirthdayToday() { }

    static String dayKey() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1) + "-" + c.get(Calendar.DAY_OF_MONTH);
    }

    /** সর্বশেষ আনা তালিকা (আজকের হলে); নেট ছাড়া সাথে সাথে দেখানোর জন্য */
    static List<Person> cached() {
        return dayKey().equals(cacheDay) ? cache : new ArrayList<Person>();
    }

    static void load(boolean force, final Cb cb) {
        if (SupabaseRest.uid() == null) { cb.on(new ArrayList<Person>()); return; }
        final String key = dayKey();
        if (!force && key.equals(cacheDay) && System.currentTimeMillis() - cacheAt < FRESH_MS) {
            cb.on(cache);
            return;
        }
        Calendar c = Calendar.getInstance();
        try {
            JSONObject body = new JSONObject()
                    .put("p_day", c.get(Calendar.DAY_OF_MONTH))
                    .put("p_month", c.get(Calendar.MONTH) + 1)
                    .put("p_year", c.get(Calendar.YEAR));
            SupabaseRest.call("POST", "/rest/v1/rpc/birthdays_today", body.toString(), null, true, r -> {
                if (!r.ok()) { cb.on(cached()); return; }
                List<Person> out = new ArrayList<>();
                try {
                    JSONArray a = new JSONArray(r.body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o == null) continue;
                        Person p = new Person();
                        p.uid = o.optString("id", null);
                        p.name = o.isNull("name") ? "" : o.optString("name", "");
                        p.avatarKey = o.isNull("avatar_key") ? null : o.optString("avatar_key", null);
                        p.mode = "message".equals(o.optString("mode")) ? "message" : "wish";
                        p.wished = o.optBoolean("wished", false);
                        p.followsMe = o.optBoolean("follows_me", false);
                        if (p.uid != null) out.add(p);
                    }
                } catch (Exception e) { cb.on(cached()); return; }
                fillWished(out, () -> {
                    cache = out;
                    cacheDay = key;
                    cacheAt = System.currentTimeMillis();
                    cb.on(out);
                });
            });
        } catch (Exception e) {
            cb.on(cached());
        }
    }

    /**
     * "এ বছর আমি শুভেচ্ছা লিখেছি কি না": শুভেচ্ছা এখন সাধারণ পোস্ট (posts.birthday_for), তাই এ বছর আমার
     * লেখা শুভেচ্ছা-পোস্টগুলো দেখে ঠিক করি (সার্ভারের পুরনো birthday_wishes ফ্ল্যাগ আর ধরি না)।
     */
    private static void fillWished(final List<Person> list, final Runnable done) {
        final String me = SupabaseRest.uid();
        if (list.isEmpty() || me == null) { done.run(); return; }
        StringBuilder in = new StringBuilder();
        for (Person p : list) in.append(in.length() > 0 ? "," : "").append(p.uid);
        Calendar c = Calendar.getInstance();
        String since = c.get(Calendar.YEAR) + "-01-01T00:00:00Z";
        SupabaseRest.call("GET", "/rest/v1/posts?user_id=eq." + me + "&birthday_for=in.(" + in
                + ")&status=neq.trashed&created_at=gte." + since + "&select=id,birthday_for", null, null, true, r -> {
            for (Person p : list) p.wished = false;
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o == null) continue;
                        BirthdayPosts.addWish(o.optString("id"));
                        String to = o.optString("birthday_for");
                        for (Person p : list) if (p.uid.equals(to)) p.wished = true;
                    }
                } catch (Exception ignored) { }
            }
            done.run();
        });
    }

    /** আমি শুভেচ্ছা পাঠানোর পর ক্যাশেও "wished" বসিয়ে রাখি */
    static void markWished(String uid) {
        for (Person p : cache) if (p.uid.equals(uid)) p.wished = true;
    }

    // ---------- নোটিফিকেশন লিস্টের অবস্থা (আজ দেখা হয়েছে / মুছে ফেলা / সিস্টেম নোটিফিকেশন গেছে) ----------

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    static boolean isSeen(Context c) { return dayKey().equals(sp(c).getString("seen", "")); }
    static void markSeen(Context c) { sp(c).edit().putString("seen", dayKey()).apply(); }

    static boolean isDismissed(Context c) { return dayKey().equals(sp(c).getString("dismissed", "")); }
    static void dismiss(Context c) { sp(c).edit().putString("dismissed", dayKey()).apply(); }

    static boolean wasPosted(Context c) { return dayKey().equals(sp(c).getString("posted", "")); }
    static void markPosted(Context c) { sp(c).edit().putString("posted", dayKey()).apply(); }

    // ---------- নিজের জন্মদিন ----------
    private static String selfKey = "", selfName = null;   // selfName != null মানে আজ আমার জন্মদিন
    private static long selfAt = 0;

    static String selfName() { return (SupabaseRest.uid() + dayKey()).equals(selfKey) ? selfName : null; }

    static void loadSelf(final Runnable done) {
        final String key = SupabaseRest.uid() + dayKey();
        if (key.equals(selfKey) && System.currentTimeMillis() - selfAt < FRESH_MS) { done.run(); return; }
        SupabaseRest.call("GET", "/rest/v1/profiles?id=eq." + SupabaseRest.uid() + "&select=name,info",
                null, null, true, r -> {
            if (r.ok()) {
                selfKey = key; selfAt = System.currentTimeMillis(); selfName = null;
                try {
                    JSONObject o = new JSONArray(r.body).getJSONObject(0);
                    String[] d = o.getJSONObject("info").getString("dob").split("/");
                    Calendar c = Calendar.getInstance();
                    if (Integer.parseInt(d[0]) == c.get(Calendar.DAY_OF_MONTH)
                            && Integer.parseInt(d[1]) == c.get(Calendar.MONTH) + 1) selfName = o.optString("name", "");
                } catch (Exception ignored) { }
            }
            done.run();
        });
    }

    static boolean flag(Context c, String k) { return (SupabaseRest.uid() + dayKey()).equals(sp(c).getString(k, "")); }
    static void setFlag(Context c, String k) { sp(c).edit().putString(k, SupabaseRest.uid() + dayKey()).apply(); }

    /** Home-এর বেল ব্যাজে যোগ হবে */
    static int badgeExtra(Context c) {
        if (NotificationPrefs.isBlocked("birthday_today")) return 0;
        int n = 0;
        if (!cached().isEmpty() && !isSeen(c) && !isDismissed(c)) n++;
        if (selfName() != null && !flag(c, "selfSeen") && !flag(c, "selfDismissed")) n++;
        return n;
    }

    /** "Today is A's birthday" / "Today is A & B's birthday" / "Today is A & 30 others' birthday" */
    static String title(Context c, List<Person> list) {
        if (list == null || list.isEmpty()) return "";
        String a = nameOf(c, list.get(0));
        if (list.size() == 1) return c.getString(R.string.notif_bday_one, a);
        if (list.size() == 2) return c.getString(R.string.notif_bday_two, a, nameOf(c, list.get(1)));
        return c.getString(R.string.notif_bday_many, a, list.size() - 1);
    }

    private static String nameOf(Context c, Person p) {
        return p.name == null || p.name.isEmpty() ? c.getString(R.string.notif_someone) : p.name;
    }
}

package com.familybook.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Birthday reminder-এর অফলাইন ক্যাশ (প্রতিটি ইউজারের আলাদা)।
 *
 * জমা থাকে: নিজের তথ্য (me), সবার জন্মদিনের তালিকা (birthdays_upcoming-এর পুরো উত্তর), শেষ "Today" তালিকা
 * (শুভেচ্ছা দেওয়া হয়েছে কিনা মনে রাখতে) আর ছোট প্রোফাইল ছবি।
 *
 * অফলাইনে "Today" তালিকা আলাদা করে জমানো লাগে না: জমানো তালিকা থেকেই আজকের দিন-মাস মিলিয়ে বের করা হয়
 * (তাই পরের দিন নেট ছাড়া খুললেও আজকের জন্মদিন ঠিক দেখায়)।
 *
 * SettingsGate: নেট না থাকলে hasData() সত্য হলে পেজ খোলে, নয়তো assets/offline.html।
 * নেট থাকলে warm() ব্যাকগ্রাউন্ডে ক্যাশ নতুন রাখে, তাই পেজ একবারও না খুললেও অফলাইনে চলে।
 */
final class BirthdayCache {

    interface Str { void on(String s); }

    private static final String SP = "fb_bday_cache";
    private static final int MAX_AVATARS = 150;       // ফোনে সর্বোচ্চ এতগুলো ছবি রাখে (পুরোনোগুলো মোছে)
    private static final int WARM_AVATARS = 40;       // warm() একবারে এতগুলো নতুন ছবি আনে

    private static Context app;
    private static volatile boolean warming;
    private static long lastWarm = 0;
    private static final long WARM_EVERY_MS = 5L * 60 * 1000;   // বারবার সার্ভারে না গিয়ে ৫ মিনিটে একবার

    private BirthdayCache() { }

    static void init(Context c) { app = c.getApplicationContext(); }

    // ------------------------------------------------------------------ মূল জমা

    private static SharedPreferences sp() { return app.getSharedPreferences(SP, Context.MODE_PRIVATE); }

    private static String key(String name) { return SupabaseRest.uid() + "_" + name; }

    private static String get(String name) {
        if (app == null || SupabaseRest.uid() == null) return null;
        return sp().getString(key(name), null);
    }

    private static void put(String name, String v) {
        if (app == null || SupabaseRest.uid() == null || v == null) return;
        sp().edit().putString(key(name), v).apply();
    }

    /** নেট ছাড়া পেজ খোলার মতো ডাটা জমা আছে কি */
    static boolean hasData() { return get("me") != null; }

    static String me() { return get("me"); }

    static String upcoming() { return get("upcoming"); }

    static String myName() {
        try { return new JSONObject(me()).optString("name", ""); } catch (Exception e) { return ""; }
    }

    // ------------------------------------------------------------------ নিজের তথ্য

    /** অনলাইনে সার্ভার থেকে এনে জমায়; অফলাইনে বা ব্যর্থ হলে জমানো কপি দেয় (কিছু না থাকলে null) */
    static void fetchMe(final Str cb) { fetchMe(cb, false); }

    /** cacheFirst = true: জমানো কপি সাথে সাথে দেয় (লোডিং ছাড়া পেজ আঁকে), তারপর সার্ভার থেকে এনে আবার দেয় */
    static void fetchMe(final Str cb, boolean cacheFirst) {
        final String id = SupabaseRest.uid();
        if (id == null) { cb.on(null); return; }
        if (cacheFirst && Net.isOnline() && me() != null) cb.on(me());
        if (!Net.isOnline()) { cb.on(me()); return; }
        SupabaseRest.call("GET", "/rest/v1/profiles?id=eq." + id + "&select=name,avatar_key,info",
                null, null, true, r -> {
            if (!r.ok()) { cb.on(me()); return; }
            try {
                JSONObject o = new JSONArray(r.body).getJSONObject(0);
                JSONObject info = o.optJSONObject("info");
                String dob = info == null ? "" : info.optString("dob", "");
                boolean ver = info != null && !dob.isEmpty() && dob.equals(info.optString("nidVerDob", ""));
                JSONObject out = new JSONObject().put("uid", id).put("dob", dob).put("verified", ver)
                        .put("name", o.isNull("name") ? "" : o.optString("name"))
                        .put("avatarKey", o.isNull("avatar_key") ? "" : o.optString("avatar_key"));
                put("me", out.toString());
                cb.on(out.toString());
            } catch (Exception e) {
                cb.on(me());
            }
        });
    }

    // ------------------------------------------------------------------ সবার জন্মদিন

    /** birthdays_upcoming: অনলাইনে এনে জমায়; অফলাইনে বা ব্যর্থ হলে জমানো কপি */
    static void fetchUpcoming(final Str cb) { fetchUpcoming(cb, false); }

    static void fetchUpcoming(final Str cb, boolean cacheFirst) {
        if (SupabaseRest.uid() == null) { cb.on(null); return; }
        if (cacheFirst && Net.isOnline() && upcoming() != null) cb.on(upcoming());
        if (!Net.isOnline()) { cb.on(upcoming()); return; }
        SupabaseRest.call("POST", "/rest/v1/rpc/birthdays_upcoming", "{}", null, true, r -> {
            if (!r.ok()) { cb.on(upcoming()); return; }
            put("upcoming", r.body);
            cb.on(r.body);
        });
    }

    private static String monthKey() {
        Calendar c = Calendar.getInstance();
        return c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1);
    }

    /** চলতি মাসে কাকে শুভেচ্ছা জানানো হয়ে গেছে তা অফলাইনেও মনে রাখে (মাস বদলালে অটো রিসেট) */
    static void markWishedInMonth(String uid) {
        if (app == null || SupabaseRest.uid() == null || uid == null || uid.isEmpty()) return;
        String mk = monthKey();
        Set<String> set = new HashSet<>();
        if (mk.equals(get("wishedMonthKey"))) {
            String raw = get("wishedMonthUids");
            if (raw != null && !raw.isEmpty()) {
                for (String s : raw.split(",")) if (!s.isEmpty()) set.add(s);
            }
        }
        set.add(uid);
        StringBuilder sb = new StringBuilder();
        for (String s : set) sb.append(sb.length() > 0 ? "," : "").append(s);
        put("wishedMonthKey", mk);
        put("wishedMonthUids", sb.toString());
    }

    static boolean isWishedInMonth(String uid) {
        if (app == null || SupabaseRest.uid() == null || uid == null || uid.isEmpty()) return false;
        if (!monthKey().equals(get("wishedMonthKey"))) return false;
        String raw = get("wishedMonthUids");
        if (raw == null || raw.isEmpty()) return false;
        for (String s : raw.split(",")) if (uid.equals(s)) return true;
        return false;
    }

    /** অনলাইনে তৈরি "Today" তালিকা জমায় (কাকে শুভেচ্ছা দেওয়া হয়েছে মনে রাখতে) */
    static void saveToday(JSONArray a) {
        put("today", a.toString());
        put("todayDay", BirthdayToday.dayKey());
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optBoolean("wished", false)) {
                markWishedInMonth(o.optString("uid"));
            }
        }
    }

    /** অফলাইনে "Today": জমানো তালিকা থেকে আজকের দিন-মাস মেলানো মানুষ */
    static JSONArray todayFromCache() {
        JSONArray out = new JSONArray();
        String body = upcoming();
        if (body == null) return out;

        Set<String> wished = new HashSet<>();
        String t = get("today");
        if (t != null && BirthdayToday.dayKey().equals(get("todayDay"))) {
            try {
                JSONArray ta = new JSONArray(t);
                for (int i = 0; i < ta.length(); i++) {
                    JSONObject o = ta.optJSONObject(i);
                    if (o != null && o.optBoolean("wished", false)) wished.add(o.optString("uid"));
                }
            } catch (Exception ignored) { }
        }

        Calendar c = Calendar.getInstance();
        int day = c.get(Calendar.DAY_OF_MONTH), month = c.get(Calendar.MONTH) + 1;
        List<JSONObject> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                String[] p = o.optString("dob", "").trim().split("/");
                if (p.length != 3) continue;
                try {
                    if (Integer.parseInt(p[0]) != day || Integer.parseInt(p[1]) != month) continue;
                } catch (Exception e) { continue; }
                String uid = o.optString("uid");
                list.add(new JSONObject().put("uid", uid).put("name", o.optString("name", ""))
                        .put("mode", "message".equals(o.optString("mode")) ? "message" : "wish")
                        .put("wished", wished.contains(uid)));
            }
        } catch (Exception ignored) { }
        Collections.sort(list, (x, y) -> x.optString("name").compareToIgnoreCase(y.optString("name")));
        for (JSONObject o : list) out.put(o);
        return out;
    }

    // ------------------------------------------------------------------ প্রোফাইল ছবি (ছোট, ১২৮px)

    private static File avatarDir() {
        File d = new File(app.getFilesDir(), "bdayavatars/" + SupabaseRest.uid());
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    private static File avatarFile(String uid) { return new File(avatarDir(), uid.replaceAll("[^A-Za-z0-9_-]", "_") + ".txt"); }

    static String avatar(String uid) {
        if (app == null || SupabaseRest.uid() == null || uid == null || uid.isEmpty()) return null;
        File f = avatarFile(uid);
        if (!f.exists()) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = in.read(b);
            return n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void saveAvatar(String uid, String dataUri) {
        try {
            File dir = avatarDir();
            try (FileOutputStream o = new FileOutputStream(avatarFile(uid))) {
                o.write(dataUri.getBytes(StandardCharsets.UTF_8));
            }
            File[] all = dir.listFiles();
            if (all != null && all.length > MAX_AVATARS) {           // পুরোনো ছবি আগে মোছে
                java.util.Arrays.sort(all, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
                for (int i = 0; i < all.length - MAX_AVATARS; i++) //noinspection ResultOfMethodCallIgnored
                    all[i].delete();
            }
        } catch (Exception ignored) { }
    }

    /** সার্ভার থেকে ছবি এনে ছোট করে জমায়; cb-তে data URI (ব্যর্থ হলে null) */
    static void fetchAvatar(final String uid, String avatarKey, final Str cb) {
        if (uid == null || avatarKey == null || avatarKey.isEmpty() || !Net.isOnline()) { cb.on(null); return; }
        Media.loadBitmap(avatarKey, bm -> {
            if (bm == null) { cb.on(null); return; }
            try {
                int side = Math.min(bm.getWidth(), bm.getHeight());
                Bitmap sq = Bitmap.createBitmap(bm, (bm.getWidth() - side) / 2, (bm.getHeight() - side) / 2, side, side);
                Bitmap small = Bitmap.createScaledBitmap(sq, 128, 128, true);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                small.compress(Bitmap.CompressFormat.JPEG, 80, bo);
                String uri = "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
                saveAvatar(uid, uri);
                cb.on(uri);
            } catch (Throwable t) {
                cb.on(null);
            }
        }, null);
    }

    // ------------------------------------------------------------------ ব্যাকগ্রাউন্ডে ক্যাশ নতুন রাখা

    /** নেট থাকলে (অ্যাপ চালু / নেট ফিরলে) ডাটা ও ছবি আগেই জমায়, যাতে পেজ না খুলেও অফলাইনে চলে */
    static void warm() {
        if (app == null || SupabaseRest.uid() == null || !Net.isOnline() || warming) return;
        if (hasData() && upcoming() != null && System.currentTimeMillis() - lastWarm < WARM_EVERY_MS) return;
        lastWarm = System.currentTimeMillis();
        warming = true;
        fetchMe(me -> {
            if (me != null) {
                try {
                    String key = new JSONObject(me).optString("avatarKey", "");
                    fetchAvatar(SupabaseRest.uid(), key, u -> { });
                } catch (Exception ignored) { }
            }
            fetchUpcoming(body -> {
                warming = false;
                if (body == null) return;
                try {
                    JSONArray a = new JSONArray(body);
                    int n = 0;
                    for (int i = 0; i < a.length() && n < WARM_AVATARS; i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o == null || o.isNull("avatar_key")) continue;
                        String uid = o.optString("uid"), k = o.optString("avatar_key", "");
                        if (k.isEmpty() || avatar(uid) != null) continue;
                        n++;
                        fetchAvatar(uid, k, u -> { });
                    }
                } catch (Exception ignored) { }
            });
        });
    }
}

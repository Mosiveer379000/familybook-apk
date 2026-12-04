package com.familybook.app;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * অনলাইন স্ট্যাটাস → Supabase table presence (user_id, is_online, updated_at).
 * অ্যাপ হঠাৎ বন্ধ/লগআউট হলে is_online=true থেকে যেতে পারে — তাই অ্যাপ খোলা থাকলে প্রতি ১ মিনিটে
 * updated_at নতুন হয় (heartbeat), আর Members পেজ শুধু সদ্য (STALE_MS-এর মধ্যে) আপডেট হওয়া রো-কেই Online ধরে।
 */
public class Presence {

    private static int started = 0;

    private static final long BEAT_MS = 60_000L;
    /** এর চেয়ে পুরনো updated_at = অফলাইন (heartbeat বন্ধ মানে অ্যাপ আর চলছে না) */
    private static final long STALE_MS = 3 * 60_000L;
    private static final android.os.Handler H = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable BEAT = new Runnable() {
        @Override public void run() {
            if (started <= 0) return;
            setOnline(true);
            H.postDelayed(this, BEAT_MS);
        }
    };

    public static void onActivityStarted() {
        started++;
        setOnline(true);
        H.removeCallbacks(BEAT);
        H.postDelayed(BEAT, BEAT_MS);
    }

    public static void onActivityStopped() {
        started = Math.max(0, started - 1);
        if (started == 0) {
            H.removeCallbacks(BEAT);
            setOnline(false);
        }
    }

    /** Members-এর Online কুয়েরির জন্য: এই সময়ের পরে আপডেট হওয়া রো-ই সত্যিকারের অনলাইন (UTC ISO) */
    public static String freshSince() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(System.currentTimeMillis() - STALE_MS));
    }

    private static void setOnline(boolean on) {
        String uid = SupabaseRest.uid();
        if (uid == null) return;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            JSONObject row = new JSONObject()
                    .put("user_id", uid)
                    .put("is_online", on)
                    .put("updated_at", f.format(new Date()));
            SupabaseRest.call("POST", "/rest/v1/presence?on_conflict=user_id", row.toString(),
                    "resolution=merge-duplicates,return=minimal", true, r -> { });
        } catch (Exception ignored) { }
    }
}

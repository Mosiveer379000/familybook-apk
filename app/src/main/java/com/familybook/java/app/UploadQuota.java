package com.familybook.app;

import org.json.JSONObject;

/**
 * সাপ্তাহিক আপলোড কোটা (শেষ ৭ দিন)। আসল পাহারাদার সার্ভার (sql/upload_quota.sql);
 * এখানে শুধু আগেভাগে দেখে নেওয়া, যাতে ছবি/ভিডিও আপলোডের আগেই "Limit full" বলা যায়।
 *
 *   Text 20 | Photo+Memory 25 | GIF 10 | Shorts 8 | Video 5
 *   প্রতি ৩ ছবি = ১ কোটা; একবারে সর্বোচ্চ বাকি কোটা × ৩ (প্রতি পোস্টে ১০)
 */
final class UploadQuota {
    private UploadQuota() { }

    static final String LIMIT_MSG = "Limit full, try for next week";
    static final int MAX_PER_POST = 10;

    /** সার্ভার থেকে পাওয়া অবস্থা। জানা না গেলে (নেট নেই / SQL চালানো হয়নি) known = false */
    static final class State {
        boolean known;
        int textUsed, textLimit = 20;
        int gifUsed, gifLimit = 10;
        int shortUsed, shortLimit = 8;
        int videoUsed, videoLimit = 5;
        int photoUsed, photoLimit = 25;   // কোটা ইউনিট (ছবি/৩ + Memory)
        int photosLeft = 75;              // এখনো কয়টা ছবি দেওয়া যাবে
        boolean memoryOk = true;

        boolean textFull()  { return known && textUsed >= textLimit; }
        boolean gifFull()   { return known && gifUsed >= gifLimit; }
        boolean shortFull() { return known && shortUsed >= shortLimit; }
        boolean videoFull() { return known && videoUsed >= videoLimit; }
        boolean memoryFull() { return known && !memoryOk; }

        /** এই পোস্টে সর্বোচ্চ কয়টা ছবি: min(১০, বাকি কোটা × ৩ + জমা ঘর) */
        int maxPhotosPerPost() { return known ? Math.min(MAX_PER_POST, photosLeft) : MAX_PER_POST; }
    }

    interface Cb { void on(State s); }

    /** সবসময় main thread-এ উত্তর দেয়; ব্যর্থ হলে known = false (তখন সার্ভারই সীমা মানায়) */
    static void load(final Cb cb) {
        if (SupabaseRest.uid() == null) { cb.on(new State()); return; }
        SupabaseRest.call("POST", "/rest/v1/rpc/get_my_quota", "{}", null, true, r -> {
            State s = new State();
            if (r.ok() && r.body != null && !r.body.trim().equals("null")) {
                try {
                    JSONObject o = new JSONObject(r.body);
                    JSONObject t = o.getJSONObject("text");
                    s.textUsed = t.optInt("used"); s.textLimit = t.optInt("limit", 20);
                    JSONObject g = o.getJSONObject("gif");
                    s.gifUsed = g.optInt("used"); s.gifLimit = g.optInt("limit", 10);
                    JSONObject sh = o.getJSONObject("short");
                    s.shortUsed = sh.optInt("used"); s.shortLimit = sh.optInt("limit", 8);
                    JSONObject v = o.getJSONObject("video");
                    s.videoUsed = v.optInt("used"); s.videoLimit = v.optInt("limit", 5);
                    JSONObject p = o.getJSONObject("photo");
                    s.photoUsed = p.optInt("used"); s.photoLimit = p.optInt("limit", 25);
                    s.photosLeft = p.optInt("photos_left", 75);
                    s.memoryOk = p.optBoolean("memory_ok", true);
                    s.known = true;
                } catch (Exception ignored) { }
            }
            cb.on(s);
        });
    }

    /** সার্ভারের এরর কি কোটার? */
    static boolean isLimitError(String body) {
        return body != null && body.contains("weekly_limit");
    }
}

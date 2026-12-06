package com.familybook.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/**
 * নিচের বারের "Clay Store" ও "Members" আইটেমের সেটিং (ফোনে সেভ, নেট লাগে না)।
 * অবস্থা: pinned / auto / hidden — hidden হলে বারে দেখায় না। ডিফল্ট: দুটোই pinned, নোটিফিকেশন ডট চালু।
 * Settings > Tab bar পেজ (TabBarActivity) ও বারের লং-প্রেস শিট (TabBarKit) একই জায়গায় সেভ করে।
 */
public final class TabBarPrefs {
    private TabBarPrefs() { }

    public static final String CLAY = "clay-store";
    public static final String MEMBERS = "members";
    public static final String GROUPS = "groups";
    public static final String BIRTHDAY = "birthday";
    /** কাস্টমাইজেবল আইটেমের ক্রম (বারে এই ক্রমেই বসে) */
    public static final String[] IDS = {CLAY, MEMBERS, GROUPS, BIRTHDAY};
    /** বারে একসাথে সর্বোচ্চ কয়টা কাস্টমাইজেবল আইটেম দেখাবে */
    public static final int SLOTS = 2;
    public static final String PINNED = "pinned", AUTO = "auto", HIDDEN = "hidden";

    private static final String FILE = "fb_tabbar";
    private static final int MAX_PINNED = 2;

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static boolean known(String id) {
        for (String x : IDS) if (x.equals(id)) return true;
        return false;
    }

    private static String defStatus(String id) {
        return (GROUPS.equals(id) || BIRTHDAY.equals(id)) ? AUTO : PINNED;
    }

    private static boolean validStatus(String s) { return PINNED.equals(s) || AUTO.equals(s) || HIDDEN.equals(s); }

    public static String status(Context c, String id) {
        String s = sp(c).getString("s_" + id, defStatus(id));
        return validStatus(s) ? s : defStatus(id);
    }

    /**
     * বারে এখন কোনগুলো দেখাবে: আগে Pinned (ক্রম অনুযায়ী), তারপর বাকি জায়গায় Auto; Hidden কখনো নয়।
     * সর্বোচ্চ SLOTS টা। ফলাফল IDS-এর ক্রমে।
     */
    public static java.util.Set<String> shown(Context c) {
        java.util.ArrayList<String> pick = new java.util.ArrayList<>();
        for (String id : IDS) if (PINNED.equals(status(c, id)) && pick.size() < SLOTS) pick.add(id);
        for (String id : IDS) if (AUTO.equals(status(c, id)) && pick.size() < SLOTS) pick.add(id);
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String id : IDS) if (pick.contains(id)) out.add(id);
        return out;
    }

    public static boolean dotOn(Context c, String id) {
        return sp(c).getBoolean("d_" + id, true);
    }

    /** শিট থেকে বদলালে: সর্বোচ্চ ২টা pinned; বেশি হলে আগের pinned (ক্রমে প্রথমটা) auto হয়ে যায় */
    public static void setStatus(Context c, String id, String status) {
        if (!known(id) || !validStatus(status)) return;
        SharedPreferences.Editor e = sp(c).edit();
        if (PINNED.equals(status) && !PINNED.equals(status(c, id))) {
            int pinned = 0;
            String first = null;
            for (String o : IDS) {
                if (o.equals(id) || !PINNED.equals(status(c, o))) continue;
                pinned++;
                if (first == null) first = o;
            }
            if (pinned >= MAX_PINNED && first != null) e.putString("s_" + first, AUTO);
        }
        e.putString("s_" + id, status).apply();
    }

    /** HTML পেজের জন্য: {"clay-store":{"status":"pinned","dot":true},"members":{...}} */
    public static String toJson(Context c) {
        try {
            JSONObject root = new JSONObject();
            for (String id : IDS) {
                JSONObject o = new JSONObject();
                o.put("status", status(c, id));
                o.put("dot", dotOn(c, id));
                root.put(id, o);
            }
            return root.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** HTML পেজ থেকে সেভ: শুধু চেনা আইডি ও বৈধ মান নেয় */
    public static void saveJson(Context c, String json) {
        try {
            JSONObject root = new JSONObject(json);
            SharedPreferences.Editor e = sp(c).edit();
            for (String id : IDS) {
                JSONObject o = root.optJSONObject(id);
                if (o == null) continue;
                String s = o.optString("status", PINNED);
                if (validStatus(s)) e.putString("s_" + id, s);
                if (o.has("dot")) e.putBoolean("d_" + id, o.optBoolean("dot", true));
            }
            e.apply();
        } catch (Exception ignored) { }
    }
}

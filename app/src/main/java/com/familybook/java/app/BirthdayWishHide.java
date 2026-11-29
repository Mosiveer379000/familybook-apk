package com.familybook.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * শুভেচ্ছার Hide / Delete (মালিকের জন্য)।
 *  - Hide: শুধু এই ফোনে লুকায় (SharedPreferences), প্রোফাইল ও Birthday পেজ দুই জায়গাতেই কাজ করে।
 *  - Delete: সার্ভার থেকে মুছে (sql/19_birthday_wish_delete.sql লাগে)।
 */
final class BirthdayWishHide {

    private static final String PREF = "bday_wish_hidden";

    interface Done { void on(boolean ok); }

    private BirthdayWishHide() { }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static Set<String> hidden(Context c) {
        return new HashSet<>(sp(c).getStringSet("ids", new HashSet<String>()));
    }

    static void hide(Context c, List<String> ids) {
        Set<String> s = hidden(c);
        s.addAll(ids);
        sp(c).edit().putStringSet("ids", s).apply();
    }

    /** নিজের প্রোফাইলের তালিকা থেকে লুকানো শুভেচ্ছা বাদ দেয় */
    static void filter(Context c, List<BirthdayWishes.Wish> list) {
        Set<String> h = hidden(c);
        if (h.isEmpty()) return;
        for (int i = list.size() - 1; i >= 0; i--) {
            String id = list.get(i).id;
            if (id != null && h.contains(id)) list.remove(i);
        }
    }

    /** সার্ভার থেকে মোছা (receiver নিজে) */
    static void delete(List<String> ids, final Done cb) {
        if (ids == null || ids.isEmpty()) { if (cb != null) cb.on(true); return; }
        StringBuilder in = new StringBuilder();
        for (String id : ids) in.append(in.length() > 0 ? "," : "").append(id);
        SupabaseRest.call("DELETE", "/rest/v1/birthday_wishes?id=in.(" + in + ")&receiver_id=eq." + SupabaseRest.uid(),
                null, "return=minimal", true, r -> { if (cb != null) cb.on(r.ok()); });
    }
}

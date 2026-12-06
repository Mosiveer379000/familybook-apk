package com.familybook.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;

/**
 * প্রোফাইলের "Birthday Wishes" সেকশন।
 *
 * শুভেচ্ছা এখন সাধারণ পোস্ট (posts.birthday_for = প্রোফাইলের মালিক), তাই রিঅ্যাক্ট / কমেন্ট / রিপ্লাই / এডিট / ডিলিট
 * সব হুবহু সাধারণ পোস্টের মতো — PostAdapter-ই দেখায়। বছর ধরে সেকশন বানায় (নতুন বছর আগে), কিন্তু বছরের লেখা/টগল নেই:
 * প্রতি সেকশনের শিরোনাম শুধু "Birthday Wishes", প্রথমে ৪টা পোস্ট, "See more" চাপলে বাকিগুলো।
 *
 * কোথায় বসবে ঠিক করে ProfileActivity: প্রথম বছরের সেকশন ৩টা পোস্টের পর, পরের বছরেরটা তার পরের ৩টা পোস্টের পর...
 */
final class BirthdayWishesCard {

    private static final int PREVIEW = 4;

    private final Activity act;
    private final String ownerUid;
    private final Runnable onChanged;
    private PostAdapter.Actions actions;
    private int gen = 0;

    private final List<List<Post>> groups = new ArrayList<>();               // নতুন বছর আগে
    private final java.util.Set<Integer> expanded = new java.util.HashSet<>(); // See more খোলা সেকশন (index)
    private final List<PostAdapter> adapters = new ArrayList<>();

    BirthdayWishesCard(Activity act, String ownerUid, boolean isMe, Runnable onChanged) {
        this.act = act;
        this.ownerUid = ownerUid;
        this.onChanged = onChanged;
    }

    void setActions(PostAdapter.Actions a) { actions = a; }

    int groupCount() { return groups.size(); }

    void notifyAllChanged() { for (PostAdapter a : adapters) a.notifyDataSetChanged(); }

    void autoplayAll() { for (PostAdapter a : adapters) a.autoplayNow(); }

    /** সার্ভার থেকে এই প্রোফাইলের শুভেচ্ছা-পোস্ট আনে; শেষে onChanged চালায় */
    void refresh() {
        if (ownerUid == null) return;
        load(++gen, true);
    }

    /** withCard = false: birthday_card কলাম (sql/21) না থাকলে কার্ড ছাড়া আবার চেষ্টা, যাতে শুভেচ্ছার সেকশন হারিয়ে না যায় */
    private void load(final int g, final boolean withCard) {
        SupabaseRest.call("GET", "/rest/v1/posts?birthday_for=eq." + ownerUid
                + "&status=eq.active&order=created_at.desc&limit=300&select=id" + (withCard ? ",birthday_card" : ""), null, null, true, r -> {
            if (g != gen || act.isFinishing() || act.isDestroyed()) return;
            if (!r.ok() && withCard) { load(g, false); return; }
            if (!r.ok()) { setGroups(new ArrayList<Post>()); return; }   // কলাম না থাকলে সেকশন নেই
            final StringBuilder in = new StringBuilder();
            try {
                JSONArray a = new JSONArray(r.body);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id");
                    BirthdayPosts.addWish(id, ownerUid);
                    BirthdayCards.put(id, o.optInt("birthday_card", 0));
                    in.append(in.length() > 0 ? "," : "").append(id);
                }
            } catch (Exception ignored) { }
            if (in.length() == 0) { setGroups(new ArrayList<Post>()); return; }
            SupabaseRest.call("GET", "/rest/v1/post_cards_g?id=in.(" + in + ")&order=created_at.desc",
                    null, null, true, r2 -> {
                if (g != gen || act.isFinishing() || act.isDestroyed()) return;
                List<Post> out = new ArrayList<>();
                if (r2.ok()) {
                    try {
                        JSONArray a = new JSONArray(r2.body);
                        for (int i = 0; i < a.length(); i++) {
                            JSONObject o = a.optJSONObject(i);
                            if (o == null) continue;
                            Post p = Post.from(o, Me.uid());
                            if ("active".equals(p.status)) out.add(p);
                        }
                    } catch (Exception ignored) { }
                }
                setGroups(out);
            });
        });
    }

    private void setGroups(List<Post> posts) {
        Collections.sort(posts, (x, y) -> Long.compare(y.timestamp, x.timestamp));
        TreeMap<Integer, List<Post>> byYear = new TreeMap<>(Collections.reverseOrder());
        Calendar c = Calendar.getInstance();
        for (Post p : posts) {
            c.setTimeInMillis(p.timestamp);
            int y = c.get(Calendar.YEAR);
            List<Post> l = byYear.get(y);
            if (l == null) { l = new ArrayList<>(); byYear.put(y, l); }
            l.add(p);
        }
        groups.clear();
        groups.addAll(byYear.values());
        expanded.clear();
        if (onChanged != null) onChanged.run();
    }

    /** idx নম্বর বছরের সেকশন ভিউ; ভেতরে সাধারণ পোস্টকার্ড (PostAdapter) */
    View buildSection(final int idx) {
        final List<Post> items = groups.get(idx);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(ContextCompat.getColor(act, R.color.p_bg));

        TextView title = new TextView(act);
        title.setText("Birthday Wishes");
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(ContextCompat.getColor(act, R.color.p_text));
        title.setPadding(dp(16), dp(14), dp(16), dp(6));
        box.addView(title, new LinearLayout.LayoutParams(-1, -2));

        RecyclerView rv = new RecyclerView(act);
        rv.setLayoutManager(new LinearLayoutManager(act));
        rv.setNestedScrollingEnabled(false);
        final PostAdapter ad = new PostAdapter(actions, false, true);
        ad.setWishMode(true);          // শুধু Like · Comment · Message, সরু লাইন, নামে প্রোফাইল-লিংক, শুভেচ্ছার ⋮ মেনু
        rv.setAdapter(ad);
        adapters.add(ad);
        box.addView(rv, new LinearLayout.LayoutParams(-1, -2));

        final boolean open = expanded.contains(idx);
        ad.setItems(open || items.size() <= PREVIEW ? new ArrayList<>(items) : new ArrayList<>(items.subList(0, PREVIEW)));

        if (items.size() > PREVIEW) {
            final TextView more = new TextView(act);
            more.setText(act.getString(open ? R.string.bday_see_less : R.string.bday_see_more));
            more.setTextSize(15);
            more.setTypeface(Typeface.DEFAULT_BOLD);
            more.setTextColor(ContextCompat.getColor(act, R.color.p_text));
            more.setPadding(dp(16), dp(10), dp(16), dp(12));
            more.setOnClickListener(v -> {
                boolean nowOpen = !expanded.contains(idx);
                if (nowOpen) expanded.add(idx); else expanded.remove(Integer.valueOf(idx));
                ad.setItems(nowOpen ? new ArrayList<>(items) : new ArrayList<>(items.subList(0, PREVIEW)));
                more.setText(act.getString(nowOpen ? R.string.bday_see_less : R.string.bday_see_more));
            });
            box.addView(more, new LinearLayout.LayoutParams(-2, -2));
        }

        View line = new View(act);
        line.setBackgroundColor(ContextCompat.getColor(act, R.color.p_divider));
        box.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
        return box;
    }

    /** নতুন করে সেকশন বানানোর আগে পুরনো adapter-এর তালিকা ফেলে দেয় */
    void resetViews() { adapters.clear(); }

    private int dp(int v) { return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f); }
}

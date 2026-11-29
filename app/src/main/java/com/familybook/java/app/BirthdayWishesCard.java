package com.familybook.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * প্রোফাইলে জন্মদিনের শুভেচ্ছার স্থির কার্ড (পোস্টের তালিকার ঠিক ওপরে)।
 *  - সর্বশেষ PREVIEW টা শুভেচ্ছা দেখায়; বেশি থাকলে "See more" চাপলে সবগুলো একসাথে (ডায়ালগে)।
 *  - শুভেচ্ছা না থাকলে কার্ডই দেখা যায় না।
 *  - মালিক নিজে দেখলে প্রাইভেট মেসেজও (Message from Followers) আসে, "Private" লেবেল সহ।
 * ProfileActivity.onResume-এ refresh() ডাকা হয়।
 */
final class BirthdayWishesCard {

    private static final int PREVIEW = 3;

    private final Activity act;
    private final ViewGroup parent;
    private final View anchor;       // এই ভিউর ঠিক আগে কার্ড বসে (tvNoPosts)
    private final String ownerUid;
    private final boolean isMe;
    private View card;
    private int gen = 0;
    private View wishAnchor;          // শুভেচ্ছার কার্ড এর ঠিক আগে বসে (All ট্যাবে ২-৩ পোস্টের পরের জায়গা)
    private boolean visible = true;   // শুধু All ট্যাবে দেখায়

    BirthdayWishesCard(Activity act, ViewGroup parent, View anchor, String ownerUid, boolean isMe) {
        this.act = act;
        this.parent = parent;
        this.anchor = anchor;
        this.ownerUid = ownerUid;
        this.isMe = isMe;
    }

    /** কার্ড কোথায় বসবে; না দিলে আগের মতো anchor-এর আগে */
    void setWishAnchor(View v) { wishAnchor = v; }

    /** ট্যাব বদলালে কার্ড দেখানো/লুকানো (All ট্যাবে true) */
    void setVisible(boolean v) {
        visible = v;
        if (card != null) card.setVisibility(v ? View.VISIBLE : View.GONE);
    }

    private final Map<String, BirthdayWishSocial.Info> infos = new HashMap<>();   // wishId -> like/কমেন্ট/views
    private final List<Social> socials = new ArrayList<>();                       // স্ক্রিনে থাকা শুভেচ্ছার সোশ্যাল অংশ

    private View prompt;            // "Send your best wishes" কার্ড
    private String ownerName = "";

    void refresh() {
        final int g = ++gen;
        if (!isMe) BirthdayToday.load(false, people -> {
            if (g != gen || act.isFinishing() || act.isDestroyed()) return;
            BirthdayToday.Person found = null;
            for (BirthdayToday.Person p : people) if (ownerUid.equals(p.uid)) found = p;
            showPrompt(found);
        });
        PostOps.loadMyName(ownerUid, n -> {      // "Sender ▸ Owner" শিরোনামের জন্য
            if (g != gen || act.isFinishing() || act.isDestroyed()) return;
            ownerName = n == null ? "" : n;
            loadWishes(g);               // নাম এলে শিরোনামসহ আবার দেখায়
        });
        loadWishes(g);                   // নাম না এলেও শুভেচ্ছা দেখাবে
    }

    private void showPrompt(BirthdayToday.Person p) {
        if (prompt != null) { parent.removeView(prompt); prompt = null; }
        if (p == null || p.wished) return;
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(act, R.color.p_bg));
        bg.setCornerRadius(dp(12));
        box.setBackground(bg);
        box.setElevation(dp(3));
        box.addView(text("\uD83D\uDC65  Based on who you follow and your followers", 13, R.color.p_sub, false));
        String n = p.name == null || p.name.isEmpty() ? act.getString(R.string.notif_someone) : p.name;
        TextView t = text("Send your best wishes to " + n + " for their birthday \uD83C\uDF89", 16, R.color.p_text, false);
        t.setPadding(0, dp(8), 0, 0);
        box.addView(t);
        box.setOnClickListener(v -> SettingsGate.open(act,
                new android.content.Intent(act, BirthdayReminderActivity.class)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(14), dp(8), dp(14), dp(10));
        prompt = box;
        parent.addView(prompt, Math.max(0, parent.indexOfChild(anchor)), lp);
    }

    private void loadWishes(final int g) {
        BirthdayWishes.forProfile(ownerUid, isMe, list -> {
            if (g != gen || act.isFinishing() || act.isDestroyed()) return;
            show(list);
        });
    }

    private void show(final List<BirthdayWishes.Wish> list) {
        if (card != null) { parent.removeView(card); card = null; }
        if (list == null || list.isEmpty()) return;

        socials.clear();
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(8));
        box.setBackgroundColor(ContextCompat.getColor(act, R.color.p_bg));

        // "Birthday wishes (n)" শিরোনাম সরানো: শুভেচ্ছাগুলো সরাসরি পোস্টের মতো আসে
        int shown = Math.min(PREVIEW, list.size());
        for (int i = 0; i < shown; i++) box.addView(row(list.get(i)));

        if (list.size() > PREVIEW) {
            TextView more = text(act.getString(R.string.bday_see_more), 15, R.color.p_text, true);
            more.setPadding(0, dp(10), 0, dp(6));
            more.setOnClickListener(v -> {
                if (isMe) SettingsGate.open(act, new android.content.Intent(act, BirthdayReminderActivity.class)
                        .putExtra(BirthdayReminderActivity.EXTRA_TARGET, "wishes"));   // "Your wishes" অংশে
                else showAll(list);   // অন্যের প্রোফাইলে: তার সব শুভেচ্ছা
            });
            box.addView(more);
        }

        View line = new View(act);
        line.setBackgroundColor(ContextCompat.getColor(act, R.color.p_divider));
        box.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));

        card = box;
        card.setVisibility(visible ? View.VISIBLE : View.GONE);
        View at = wishAnchor != null && parent.indexOfChild(wishAnchor) >= 0 ? wishAnchor : anchor;
        parent.addView(card, Math.max(0, parent.indexOfChild(at)));
        loadSocial(list);
    }

    /** আমার view যোগ করে, তারপর like / কমেন্ট / views এনে সব সারি আপডেট করে */
    private void loadSocial(final List<BirthdayWishes.Wish> list) {
        final int g = gen;
        BirthdayWishSocial.recordViews(list, () -> BirthdayWishSocial.load(list, map -> {
            if (g != gen || act.isFinishing() || act.isDestroyed()) return;
            infos.putAll(map);
            for (Social s : socials) s.bind();
        }));
    }

    /** "See more": সব শুভেচ্ছা একসাথে */
    private void showAll(List<BirthdayWishes.Wish> list) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(8), dp(16), dp(8));
        for (BirthdayWishes.Wish w : list) col.addView(row(w));
        ScrollView sv = new ScrollView(act);
        sv.addView(col);
        new AlertDialog.Builder(act, R.style.FbAlertDialog)
                .setTitle(act.getString(R.string.bday_wishes_title) + " (" + list.size() + ")")
                .setView(sv)
                .setPositiveButton(R.string.bday_close, null)
                .show();
    }

    /** পোস্ট স্টাইল: ছবি, "Sender ▸ Owner", সময়, তারপর শুভেচ্ছা */
    private View row(final BirthdayWishes.Wish w) {
        LinearLayout post = new LinearLayout(act);
        post.setOrientation(LinearLayout.VERTICAL);
        post.setPadding(0, dp(10), 0, dp(4));

        LinearLayout head = new LinearLayout(act);
        ImageView av = new ImageView(act);
        head.addView(av, new LinearLayout.LayoutParams(dp(42), dp(42)));
        AvatarLoader.load(av, w.senderUid);
        av.setOnClickListener(v -> ProfileActivity.open(act, w.senderUid, w.senderName));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMarginStart(dp(10));
        head.addView(col, lp);

        String name = w.senderName.isEmpty() ? act.getString(R.string.notif_someone) : w.senderName;
        col.addView(text(ownerName.isEmpty() ? name : name + "  \u25B8  " + ownerName, 15, R.color.p_text, true));
        String meta = NotificationAdapter.relTime(act, w.at);
        if ("message".equals(w.kind)) meta = act.getString(R.string.bday_private) + " \u00B7 " + meta;
        col.addView(text(meta, 12, R.color.p_sub, false));
        post.addView(head);

        int len = w.message.codePointCount(0, w.message.length());
        TextView body = text(w.message, len <= 30 ? 28 : 16, R.color.p_text, len <= 30);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(8);
        if (len > 30 && len <= 160) {       // মাঝারি লেখা: গোলাপি ব্যাকগ্রাউন্ড কার্ড
            body.setTextSize(22);
            body.setTypeface(Typeface.DEFAULT_BOLD);
            body.setTextColor(0xFFFFFFFF);
            body.setGravity(Gravity.CENTER);
            body.setMinHeight(dp(250));
            body.setPadding(dp(24), dp(24), dp(24), dp(24));
            body.setBackground(new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFFFF4FB0, 0xFFE0147F, 0xFFFF6EC0}));
        }
        post.addView(body, bp);

        post.setPadding(0, dp(10), 0, dp(10));   // Message বাটন সরানো হয়েছে

        // Like / কমেন্ট / views + নিচে রিপ্লাই বক্স (১ নং ডিজাইনের মতো)
        if (w.id != null && !w.id.isEmpty()) {
            Social sc = new Social(w);
            socials.add(sc);
            post.addView(sc.build());
        }

        View line = new View(act);
        line.setBackgroundColor(ContextCompat.getColor(act, R.color.p_divider));
        post.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
        return post;
    }


    /** একটা শুভেচ্ছার নিচের অংশ, পোস্টের বারের মতোই: [👍 4] [💬 1] ............ [👁 14 views] */
    private final class Social {
        private static final int GRAY = 0xFF515151;      // item_post.xml এর #515151
        final BirthdayWishes.Wish w;
        ImageView like;
        TextView likeTv, cmtTv, viewsTv;

        Social(BirthdayWishes.Wish w) { this.w = w; }

        private TextView count() {
            TextView t = new TextView(act);
            t.setTextSize(13);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(GRAY);
            return t;
        }

        private LinearLayout.LayoutParams gap(int startDp) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(dp(startDp));
            return lp;
        }

        View build() {
            final int sub = GRAY;
            LinearLayout bar = new LinearLayout(act);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setBackgroundResource(R.drawable.bg_post_bar);       // পোস্টের নিচের বারের ব্যাকগ্রাউন্ড
            bar.setPadding(dp(14), 0, dp(14), 0);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(46));
            barLp.topMargin = dp(8);
            bar.setLayoutParams(barLp);

            like = new ImageView(act);
            bar.addView(like, new LinearLayout.LayoutParams(dp(20), dp(20)));
            likeTv = count();
            bar.addView(likeTv, gap(6));

            ImageView bubble = new ImageView(act);
            bubble.setImageResource(R.drawable.ic_comment);
            bubble.setColorFilter(sub);
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(20), dp(20));
            bl.setMarginStart(dp(24));
            bar.addView(bubble, bl);
            cmtTv = count();
            bar.addView(cmtTv, gap(6));

            bar.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));

            LinearLayout viewsBox = new LinearLayout(act);
            viewsBox.setGravity(Gravity.CENTER_VERTICAL);
            ImageView eye = new ImageView(act);
            eye.setImageResource(R.drawable.ic_views);
            eye.setColorFilter(sub);
            viewsBox.addView(eye, new LinearLayout.LayoutParams(dp(20), dp(20)));
            viewsTv = count();
            viewsBox.addView(viewsTv, gap(6));
            bar.addView(viewsBox);

            // টাচ: ট্যাপ = Like / Unlike, চেপে ধরা = রিঅ্যাকশন বার (পোস্টের মতো)
            like.setOnClickListener(v -> toggleLike());
            WishReactionBar.attach(act, like, this::pick);
            likeTv.setOnClickListener(v -> openSheet(WishStatsSheet.TAB_REACTIONS));
            bubble.setOnClickListener(v -> openSheet(WishStatsSheet.TAB_COMMENTS));
            cmtTv.setOnClickListener(v -> openSheet(WishStatsSheet.TAB_COMMENTS));
            viewsBox.setOnClickListener(v -> openSheet(WishStatsSheet.TAB_REACTIONS));

            bind();
            return bar;
        }

        private BirthdayWishSocial.Info info() {
            BirthdayWishSocial.Info f = infos.get(w.id);
            if (f == null) { f = new BirthdayWishSocial.Info(); infos.put(w.id, f); }
            return f;
        }

        void pick(String key) {
            BirthdayWishSocial.Info f = info();
            if (!f.liked) f.likes++;
            f.liked = true;
            f.myReaction = key;
            BirthdayWishSocial.react(w.id, key);
            rebindSame();
        }

        void toggleLike() {
            BirthdayWishSocial.Info f = info();
            if (f.liked) {
                f.liked = false;
                f.myReaction = null;
                f.likes = Math.max(0, f.likes - 1);
                BirthdayWishSocial.react(w.id, (String) null);
                rebindSame();
            } else {
                pick("like");
            }
        }

        private void rebindSame() {
            for (Social s : socials) if (s.w.id.equals(w.id)) s.bind();
        }

        /** কমেন্ট / রিঅ্যাকশনের শিট; বন্ধ হলে সংখ্যা নতুন করে আনে */
        private void openSheet(int tab) {
            WishStatsSheet.show(act, w.id, tab, () -> {
                if (act.isFinishing() || act.isDestroyed()) return;
                List<BirthdayWishes.Wish> one = new ArrayList<>();
                one.add(w);
                BirthdayWishSocial.load(one, map -> {
                    if (act.isFinishing() || act.isDestroyed()) return;
                    infos.putAll(map);
                    rebindSame();
                });
            });
        }

        void bind() {
            BirthdayWishSocial.Info f = infos.get(w.id);
            int likes = f == null ? 0 : f.likes;
            int cmts = f == null ? 0 : f.comments.size();
            int views = f == null ? 0 : f.views;
            // প্রোফাইলের পোস্টের মতো: ic_like, অন্য রিঅ্যাকশন দিলে তার নিজের আইকন
            String k = f != null && f.liked && f.myReaction != null ? f.myReaction : "like";
            like.setImageResource(ReactionKit.icon(act, k));
            like.clearColorFilter();
            likeTv.setText(String.valueOf(likes));
            cmtTv.setText(String.valueOf(cmts));
            viewsTv.setText(PostAdapter.compact(views) + (views == 1 ? " view" : " views"));
        }
    }

    private TextView text(String s, int sp, int colorRes, boolean bold) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(ContextCompat.getColor(act, colorRes));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) { return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f); }
}

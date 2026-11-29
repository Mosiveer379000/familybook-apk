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
 *  - প্রতি বছরের প্রথম PREVIEW (৩)টা শুভেচ্ছা দেখায়; বেশি থাকলে "See more" চাপলে (নিজের প্রোফাইলে) Birthday reminder পেজ খোলে।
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
    private List<BirthdayWishes.Wish> lastList = new ArrayList<>();
    private final java.util.Set<Integer> collapsedYears = new java.util.HashSet<>();   // হেডারের তীর: লুকানো বছর
    private final java.util.Set<Integer> expandedYears = new java.util.HashSet<>();   // See more খোলা বছর
    private boolean selMode = false;                     // Select / Select All (শুধু মালিক)
    private final java.util.Set<String> selected = new java.util.HashSet<>();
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
            if (isMe && list != null) BirthdayWishHide.filter(act, list);   // Hide করা শুভেচ্ছা বাদ
            show(list);
        });
    }

    private void show(final List<BirthdayWishes.Wish> list) {
        if (card != null) { parent.removeView(card); card = null; }
        if (list == null || list.isEmpty()) { lastList = new ArrayList<>(); selMode = false; selected.clear(); return; }
        lastList = list;

        socials.clear();
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(8));
        box.setBackgroundColor(ContextCompat.getColor(act, R.color.p_bg));

        if (selMode) box.addView(selectionBar());

        // প্রত্যেক বছরের শুভেচ্ছা আলাদা সেকশনে (নতুন বছর আগে); প্রতি সেকশনে প্রথমে ৩টা + See more / See less
        java.util.TreeMap<Integer, List<BirthdayWishes.Wish>> byYear = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        for (BirthdayWishes.Wish w : list) {
            List<BirthdayWishes.Wish> l = byYear.get(w.year);
            if (l == null) { l = new ArrayList<>(); byYear.put(w.year, l); }
            l.add(w);
        }
        for (final java.util.Map.Entry<Integer, List<BirthdayWishes.Wish>> e : byYear.entrySet()) {
            final int year = e.getKey();
            List<BirthdayWishes.Wish> items = e.getValue();
            final boolean collapsed = collapsedYears.contains(year);
            TextView hd = text("Your Friends wishes : " + year + (collapsed ? "  \u25B8" : "  \u25BE"), 14, R.color.p_text, true);
            hd.setOnClickListener(v -> {
                if (!collapsedYears.remove(year)) collapsedYears.add(year);
                show(lastList);
            });
            hd.setTextColor(0xFFFFFFFF);
            hd.setPadding(dp(12), dp(4), dp(12), dp(4));
            android.graphics.drawable.GradientDrawable hbg = new android.graphics.drawable.GradientDrawable();
            hbg.setColor(0xFF0E9F4B);
            hbg.setCornerRadius(dp(8));
            hd.setBackground(hbg);
            LinearLayout hrow = new LinearLayout(act);
            hrow.setGravity(Gravity.CENTER_VERTICAL);
            hrow.addView(hd, new LinearLayout.LayoutParams(-2, -2));
            hrow.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));
            if (isMe && !selMode) {                     // বছরের নিজস্ব ⋯ মেনু: "Delete 2026 posts"
                final List<String> yearIds = new ArrayList<>();
                for (BirthdayWishes.Wish w : items) if (w.id != null) yearIds.add(w.id);
                final TextView yd = text("\u22EF", 26, R.color.p_text, true);
                yd.setPadding(dp(8), 0, dp(4), dp(4));
                yd.setOnClickListener(v -> showYearMenu(yd, year, yearIds));
                hrow.addView(yd, new LinearLayout.LayoutParams(-2, -2));
            }
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
            hl.topMargin = dp(8);
            box.addView(hrow, hl);

            if (collapsed) continue;
            // নিজের প্রোফাইলে See more = Birthday reminder পেজ খোলে (সেখানে সব শুভেচ্ছা + See more / See less)
            // অন্যের প্রোফাইলে Birthday reminder পেজে ওই শুভেচ্ছা নেই, তাই সেখানে আগের মতো এখানেই খোলে/বন্ধ হয়
            boolean open = !isMe && expandedYears.contains(year);
            int shown = open ? items.size() : Math.min(PREVIEW, items.size());
            for (int i = 0; i < shown; i++) box.addView(row(items.get(i)));

            if (items.size() > PREVIEW) {
                TextView more = text(act.getString(open ? R.string.bday_see_less : R.string.bday_see_more),
                        15, R.color.p_text, true);
                more.setPadding(0, dp(10), 0, dp(6));
                more.setOnClickListener(v -> {
                    if (isMe) {
                        SettingsGate.open(act, new android.content.Intent(act, BirthdayReminderActivity.class));
                        return;
                    }
                    if (!expandedYears.remove(year)) expandedYears.add(year);
                    show(lastList);
                });
                box.addView(more);
            }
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

    // ---------------- ⋯ মেনু: Delete / Hide / Select / Select All (শুধু মালিক) ----------------

    private void showMenu(View anchorView, final BirthdayWishes.Wish w) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(8), dp(22), dp(8));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(act, R.color.p_bg));
        bg.setStroke(dp(1), 0xFF9A9DA3);
        bg.setCornerRadius(dp(8));
        col.setBackground(bg);
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(col, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setElevation(dp(6));
        String[] labels = {"Delete", "Hide", "Select", "Select All"};
        for (final String l : labels) {
            TextView t = text(l, 17, R.color.p_text, false);
            t.setPadding(0, dp(5), 0, dp(5));
            t.setOnClickListener(v -> {
                pw.dismiss();
                if (l.equals("Delete")) confirmDelete(single(w.id));
                else if (l.equals("Hide")) { BirthdayWishHide.hide(act, single(w.id)); refresh(); }
                else if (l.equals("Select")) { selMode = true; selected.clear(); selected.add(w.id); show(lastList); }
                else { selMode = true; selected.clear(); for (BirthdayWishes.Wish x : lastList) selected.add(x.id); show(lastList); }
            });
            col.addView(t);
        }
        pw.showAsDropDown(anchorView, -dp(110), 0);
    }

    private void showYearMenu(View anchorView, final int year, final List<String> ids) {
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), dp(8), dp(22), dp(8));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(ContextCompat.getColor(act, R.color.p_bg));
        bg.setStroke(dp(1), 0xFF9A9DA3);
        bg.setCornerRadius(dp(8));
        col.setBackground(bg);
        final android.widget.PopupWindow pw = new android.widget.PopupWindow(col, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setElevation(dp(6));
        TextView t = text("Delete " + year + " posts", 17, R.color.p_text, false);
        t.setPadding(0, dp(5), 0, dp(5));
        t.setOnClickListener(v -> { pw.dismiss(); confirmDelete(ids); });
        col.addView(t);
        pw.showAsDropDown(anchorView, -dp(150), 0);
    }

    private List<String> single(String id) { List<String> l = new ArrayList<>(); l.add(id); return l; }

    private void confirmDelete(final List<String> ids) {
        new AlertDialog.Builder(act, R.style.FbAlertDialog)
                .setMessage("Delete " + (ids.size() > 1 ? ids.size() + " wishes" : "this wish") + "? This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, i) -> BirthdayWishHide.delete(ids, ok -> {
                    if (!ok) BirthdayWishHide.hide(act, ids);      // সার্ভার না মুছলে অন্তত লুকাও
                    selMode = false; selected.clear();
                    refresh();
                }))
                .show();
    }

    /** Select মোডের ওপরের বার: "n selected   Delete  Hide  Cancel" */
    private View selectionBar() {
        LinearLayout bar = new LinearLayout(act);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, dp(6));
        TextView count = text(selected.size() + " selected", 15, R.color.p_text, true);
        bar.addView(count, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView del = text("Delete", 15, R.color.p_text, true);
        del.setTextColor(0xFFE41E3F);
        del.setPadding(dp(12), dp(6), dp(12), dp(6));
        del.setOnClickListener(v -> { if (!selected.isEmpty()) confirmDelete(new ArrayList<>(selected)); });
        TextView hide = text("Hide", 15, R.color.p_text, true);
        hide.setPadding(dp(12), dp(6), dp(12), dp(6));
        hide.setOnClickListener(v -> {
            if (selected.isEmpty()) return;
            BirthdayWishHide.hide(act, new ArrayList<>(selected));
            selMode = false; selected.clear(); refresh();
        });
        TextView cancel = text("Cancel", 15, R.color.p_sub, true);
        cancel.setPadding(dp(12), dp(6), 0, dp(6));
        cancel.setOnClickListener(v -> { selMode = false; selected.clear(); show(lastList); });
        bar.addView(del); bar.addView(hide); bar.addView(cancel);
        return bar;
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

    /** পোস্ট স্টাইল (৩ নং ছবি): রিং-সহ ছবি, "Sender ▶ Owner", সময়, ⋯ মেনু; বডি; Like / কমেন্ট / views; রিপ্লাই বক্স */
    private View row(final BirthdayWishes.Wish w) {
        LinearLayout post = new LinearLayout(act);
        post.setOrientation(LinearLayout.VERTICAL);
        post.setPadding(0, dp(10), 0, dp(4));

        LinearLayout head = new LinearLayout(act);
        head.setGravity(Gravity.TOP);

        if (selMode && isMe && w.id != null) {
            final android.widget.CheckBox cb = new android.widget.CheckBox(act);
            cb.setChecked(selected.contains(w.id));
            cb.setOnCheckedChangeListener((b, on) -> {
                if (on) selected.add(w.id); else selected.remove(w.id);
                show(lastList);
            });
            head.addView(cb, new LinearLayout.LayoutParams(-2, -2));
        }

        ImageView av = new ImageView(act);
        av.setPadding(dp(3), dp(3), dp(3), dp(3));
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setStroke(dp(3), 0xFF1D56C8);
        ring.setColor(0x00000000);
        av.setBackground(ring);
        head.addView(av, new LinearLayout.LayoutParams(dp(46), dp(46)));
        AvatarLoader.load(av, w.senderUid);
        av.setOnClickListener(v -> ProfileActivity.open(act, w.senderUid, w.senderName));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMarginStart(dp(10));
        head.addView(col, lp);

        String name = w.senderName.isEmpty() ? act.getString(R.string.notif_someone) : w.senderName;
        col.addView(text(ownerName.isEmpty() ? name : name + "  \u25B6  " + ownerName, 15, R.color.p_text, true));
        String meta = NotificationAdapter.relTime(act, w.at);
        if ("message".equals(w.kind)) meta = act.getString(R.string.bday_private) + " \u00B7 " + meta;
        col.addView(text(meta, 12, R.color.p_sub, false));

        if (isMe && !selMode && w.id != null) {          // ⋯ মেনু শুধু মালিকের
            final TextView dots = text("\u22EF", 26, R.color.p_text, true);
            dots.setPadding(dp(8), 0, dp(4), dp(4));
            dots.setOnClickListener(v -> showMenu(dots, w));
            head.addView(dots, new LinearLayout.LayoutParams(-2, -2));
        }
        post.addView(head);

        // বডি: ছোট শুভেচ্ছা (<=30) বেগুনি কার্ড (১ নং ছবি); বড় হলে নীল কোট বক্স (৩ নং ছবি)
        int len = w.message.codePointCount(0, w.message.length());
        TextView body = text(w.message, len <= 30 ? 22 : 16.5f, R.color.p_text, len <= 30);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(12);
        bp.setMarginStart(dp(58));                    // ছবির ডানে, নামের লাইনে
        android.graphics.drawable.GradientDrawable bbg = new android.graphics.drawable.GradientDrawable();
        if (len <= 30) {
            body.setTextColor(0xFFFFFFFF);
            body.setGravity(Gravity.CENTER);
            body.setMinHeight(dp(170));
            body.setPadding(dp(22), dp(22), dp(22), dp(22));
            bbg.setColor(0xFF673AB7);
            bbg.setCornerRadius(dp(16));
            body.setBackground(bbg);
        } else {
            body.setTextColor(0xFF1D5FC4);
            body.setLineSpacing(0, 1.25f);
            body.setPadding(dp(18), dp(14), dp(16), dp(14));
            bbg.setColor(0xFFEAF2FD);
            bbg.setCornerRadii(new float[]{dp(4), dp(4), dp(14), dp(14), dp(14), dp(14), dp(4), dp(4)});
            android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{bbg, new android.graphics.drawable.ColorDrawable(0xFF1877F2)});
            ld.setLayerGravity(1, Gravity.START | Gravity.FILL_VERTICAL);
            ld.setLayerWidth(1, dp(4));
            body.setBackground(ld);
        }
        post.addView(body, bp);

        // Like / কমেন্ট / views + নিচে "Write a thank you reply..." বক্স
        if (w.id != null && !w.id.isEmpty()) {
            Social sc = new Social(w);
            socials.add(sc);
            post.addView(sc.build());
            post.addView(sc.replyBox());
        }

        post.setPadding(0, dp(10), 0, dp(10));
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
            barLp.setMarginStart(dp(58));
            bar.setLayoutParams(barLp);

            like = new ImageView(act);
            bar.addView(like, new LinearLayout.LayoutParams(dp(20), dp(20)));
            likeTv = count();
            likeTv.setTextSize(14);
            likeTv.setTextColor(0xFF1877F2);               // "Like ( 4 )" নীল (৩ নং ছবি)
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

        /** [MA] [ Write a thank you reply...  ➤ ] — পাঠালে কমেন্ট হিসেবে যায় */
        View replyBox() {
            LinearLayout rowL = new LinearLayout(act);
            rowL.setGravity(Gravity.CENTER_VERTICAL);
            rowL.setPadding(dp(58), dp(8), 0, dp(4));

            final TextView ini = new TextView(act);
            ini.setGravity(Gravity.CENTER);
            ini.setTextColor(0xFFFFFFFF);
            ini.setTextSize(14);
            ini.setTypeface(Typeface.DEFAULT_BOLD);
            ini.setText("ME");
            android.graphics.drawable.GradientDrawable c = new android.graphics.drawable.GradientDrawable();
            c.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            c.setColor(0xFF1877F2);
            ini.setBackground(c);
            rowL.addView(ini, new LinearLayout.LayoutParams(dp(40), dp(40)));
            PostOps.loadMyName(Me.uid(), n -> {            // আমার নামের আদ্যক্ষর (MA)
                if (n == null || n.trim().isEmpty()) return;
                StringBuilder sb = new StringBuilder();
                for (String part : n.trim().split("\\s+")) {
                    if (sb.length() >= 2) break;
                    sb.appendCodePoint(part.codePointAt(0));
                }
                ini.setText(sb.toString().toUpperCase());
            });

            LinearLayout field = new LinearLayout(act);
            field.setGravity(Gravity.CENTER_VERTICAL);
            field.setPadding(dp(16), dp(2), dp(4), dp(2));
            android.graphics.drawable.GradientDrawable fb = new android.graphics.drawable.GradientDrawable();
            fb.setColor(0xFFF0F2F5);
            fb.setCornerRadius(dp(24));
            field.setBackground(fb);
            final android.widget.EditText et = new android.widget.EditText(act);
            et.setHint(isMe ? "Write a thank you reply..." : "Write a comment...");
            et.setSingleLine(true);
            et.setBackground(null);
            et.setTextSize(15);
            et.setTextColor(0xFF1C1E21);
            et.setHintTextColor(0xFF9A9DA3);
            et.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
            field.addView(et, new LinearLayout.LayoutParams(0, -2, 1f));
            ImageView send = new ImageView(act);
            send.setImageResource(android.R.drawable.ic_menu_send);
            send.setColorFilter(0xFFFFFFFF);
            send.setPadding(dp(8), dp(8), dp(8), dp(8));
            android.graphics.drawable.GradientDrawable sb2 = new android.graphics.drawable.GradientDrawable();
            sb2.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            sb2.setColor(0xFF1877F2);
            send.setBackground(sb2);
            field.addView(send, new LinearLayout.LayoutParams(dp(38), dp(38)));
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, -2, 1f);
            fl.setMarginStart(dp(10));
            rowL.addView(field, fl);

            send.setOnClickListener(v -> {
                String t = et.getText().toString().trim();
                if (t.isEmpty()) return;
                et.setText("");
                BirthdayWishSocial.comment(w.id, t, () -> openSheetRefresh());
            });
            return rowL;
        }

        /** কমেন্ট যাওয়ার পর সংখ্যা নতুন করে আনে */
        private void openSheetRefresh() {
            if (act.isFinishing() || act.isDestroyed()) return;
            List<BirthdayWishes.Wish> one = new ArrayList<>();
            one.add(w);
            BirthdayWishSocial.load(one, map -> {
                if (act.isFinishing() || act.isDestroyed()) return;
                infos.putAll(map);
                rebindSame();
            });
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
            likeTv.setText(likes > 0 ? "Like ( " + likes + " )" : "Like");
            cmtTv.setText(String.valueOf(cmts));
            viewsTv.setText(PostAdapter.compact(views) + (views == 1 ? " view" : " views"));
        }
    }

    private TextView text(String s, float sp, int colorRes, boolean bold) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(ContextCompat.getColor(act, colorRes));
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(int v) { return (int) (v * act.getResources().getDisplayMetrics().density + 0.5f); }
}

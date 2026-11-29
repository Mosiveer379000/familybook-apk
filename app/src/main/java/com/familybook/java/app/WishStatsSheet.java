package com.familybook.app;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * জন্মদিনের শুভেচ্ছার নিচে-থেকে-ওঠা শিট: PostStatsSheet-এর একই চেহারা (ট্যাব, রিঅ্যাকশন তালিকা, কমেন্ট, "Comment as ..." বক্স)।
 * ডেটা আসে birthday_wish_reactions / birthday_wish_comments থেকে। শেয়ার ট্যাব নেই (শুভেচ্ছা শেয়ার হয় না)।
 * ব্যবহার: WishStatsSheet.show(context, wishId, TAB_REACTIONS|TAB_COMMENTS, onClose)
 */
final class WishStatsSheet {
    static final int TAB_REACTIONS = 0, TAB_COMMENTS = 1;
    private static final int BLUE = 0xFF1877F2;

    private final Activity act;
    private final String wishId;
    private final Runnable onClose;
    private final float d;
    private final String myUid = SupabaseRest.uid();
    private BottomSheetDialog dialog;

    private final List<String[]> reactions = new ArrayList<>();   // {uid, key}
    private final List<String[]> comments = new ArrayList<>();    // {uid, body, createdAt}
    private final Map<String, String> names = new HashMap<>();
    private final Set<String> requested = new HashSet<>();
    private boolean reactionsLoaded, commentsLoaded;
    private int tab;
    private int lastTab = -1;
    private String filter = "all";
    private int commentSort = 0;   // 0 Most relevant (=Newest), 1 Newest, 2 All comments (পুরনো আগে)
    private String myName = "Family Member";

    private LinearLayout tabRow, body, inputBar;
    private ScrollView scroll;
    private EditText input;
    private ImageView sendBtn;

    static void show(Context c, String wishId, int tab, Runnable onClose) {
        Activity a = unwrap(c);
        if (a == null || a.isFinishing() || wishId == null) return;
        new WishStatsSheet(a, wishId, tab, onClose).open();
    }

    private static Activity unwrap(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    private WishStatsSheet(Activity a, String wishId, int tab, Runnable onClose) {
        this.act = a;
        this.wishId = wishId;
        this.tab = tab;
        this.onClose = onClose;
        this.d = a.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) { return Math.round(v * d); }

    private int cc(int resId) { return androidx.core.content.ContextCompat.getColor(act, resId); }

    private void open() {
        dialog = new BottomSheetDialog(act);

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cc(R.color.c_bg));
        bg.setCornerRadii(new float[]{dp(18), dp(18), dp(18), dp(18), 0, 0, 0, 0});
        root.setBackground(bg);

        View handle = new View(act);
        GradientDrawable hb = new GradientDrawable();
        hb.setColor(cc(R.color.c_handle));
        hb.setCornerRadius(dp(3));
        handle.setBackground(hb);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(dp(32), dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = dp(6);
        root.addView(handle, hp);

        tabRow = new LinearLayout(act);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setGravity(Gravity.CENTER_VERTICAL);
        tabRow.setPadding(dp(10), dp(8), dp(10), dp(2));
        android.widget.HorizontalScrollView tabScroll = new android.widget.HorizontalScrollView(act);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.addView(tabRow);
        root.addView(tabScroll, new LinearLayout.LayoutParams(-1, -2));

        scroll = new ScrollView(act);
        body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12), dp(2), dp(12), dp(12));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(buildInputBar(), new LinearLayout.LayoutParams(-1, -2));

        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.setContentView(root, new FrameLayout.LayoutParams(-1, -1));
        if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, -1);
        dialog.setOnShowListener(x -> {
            View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                sheet.setBackgroundColor(Color.TRANSPARENT);
                BottomSheetBehavior<View> b = BottomSheetBehavior.from(sheet);
                b.setSkipCollapsed(true);
                b.setFitToContents(false);
                sheet.getLayoutParams().height = -1;
                b.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        });
        dialog.setOnDismissListener(x -> { if (onClose != null) onClose.run(); });
        redraw();
        dialog.show();
        loadReactions();
        loadComments();
        PostOps.loadMyName(myUid, n -> {
            myName = n;
            if (input != null) input.setHint("Comment as " + myName);
        });
    }

    // ------------------------------------------------------------ ডেটা

    private void loadReactions() {
        SupabaseRest.call("GET", "/rest/v1/birthday_wish_reactions?wish_id=eq." + wishId + "&select=user_id,reaction",
                null, null, true, r -> {
            if (act.isFinishing()) return;
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        String uid = o.optString("user_id", "");
                        String key = ReactionKit.normalize(o.isNull("reaction") ? null : o.optString("reaction", null));
                        if (!uid.isEmpty()) reactions.add(new String[]{uid, key == null ? "like" : key});
                    }
                } catch (Exception ignored) { }
            }
            reactionsLoaded = true;
            List<String> u = new ArrayList<>();
            for (String[] e : reactions) u.add(e[0]);
            loadNames(u);
            redraw();
        });
    }

    private void loadComments() {
        SupabaseRest.call("GET", "/rest/v1/birthday_wish_comments?wish_id=eq." + wishId
                + "&select=user_id,body,created_at&order=created_at.asc&limit=500", null, null, true, r -> {
            if (act.isFinishing()) return;
            comments.clear();
            List<String> u = new ArrayList<>();
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        String uid = o.optString("user_id", "");
                        if (uid.isEmpty()) continue;
                        comments.add(new String[]{uid, o.optString("body", ""), o.optString("created_at", "")});
                        u.add(uid);
                    }
                } catch (Exception ignored) { }
            }
            commentsLoaded = true;
            loadNames(u);
            redraw();
        });
    }

    private void loadNames(List<String> uids) {
        final List<String> need = new ArrayList<>();
        for (String u : uids) if (requested.add(u)) need.add(u);
        if (need.isEmpty()) return;
        StringBuilder ids = new StringBuilder();
        for (String u : need) { if (ids.length() > 0) ids.append(','); ids.append(u); }
        SupabaseRest.call("GET", "/rest/v1/profiles?id=in.(" + ids + ")&select=id,name", null, null, true, r -> {
            if (act.isFinishing()) return;
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        String n = o.isNull("name") ? "" : o.optString("name", "").trim();
                        names.put(o.optString("id", ""), n.isEmpty() ? "User" : n);
                    }
                } catch (Exception ignored) { }
            }
            for (String u : need) if (!names.containsKey(u)) names.put(u, "User");
            redraw();
        });
    }

    private static String ago(long ts) {
        if (ts <= 0) return "";
        long s = Math.max(0, (System.currentTimeMillis() - ts) / 1000);
        if (s < 60) return "now";
        if (s < 3600) return (s / 60) + "m";
        if (s < 86400) return (s / 3600) + "h";
        if (s < 7 * 86400) return (s / 86400) + "d";
        if (s < 30L * 86400) return (s / (7 * 86400)) + "w";
        if (s < 365L * 86400) return (s / (30L * 86400)) + "mo";
        return (s / (365L * 86400)) + "y";
    }

    // ------------------------------------------------------------ UI

    private void redraw() {
        int likeCount = reactions.size();
        int commentCount = comments.size();

        tabRow.removeAllViews();
        tabRow.addView(tab(String.valueOf(likeCount), topReactionKeys(), tab == TAB_REACTIONS,
                () -> { tab = TAB_REACTIONS; redraw(); }));
        tabRow.addView(tab(commentCount + (commentCount == 1 ? " comment" : " comments"), null, tab == TAB_COMMENTS,
                () -> { tab = TAB_COMMENTS; redraw(); }));

        final int keepY = scroll.getScrollY();
        final boolean same = lastTab == tab;
        lastTab = tab;
        body.removeAllViews();
        if (tab == TAB_COMMENTS) drawComments(); else drawReactions();
        inputBar.setVisibility(tab == TAB_COMMENTS ? View.VISIBLE : View.GONE);
        scroll.post(() -> scroll.scrollTo(0, same ? keepY : 0));
    }

    private void drawComments() {
        final String[] labels = {"Most relevant", "Newest", "All comments"};
        TextView sort = new TextView(act);
        sort.setText(labels[commentSort] + " \u25BE");
        sort.setTextSize(14);
        sort.setTextColor(cc(R.color.c_text));
        sort.setTypeface(null, android.graphics.Typeface.BOLD);
        sort.setPadding(0, dp(6), 0, dp(6));
        sort.setOnClickListener(v -> {
            android.widget.PopupMenu pm = new android.widget.PopupMenu(act, v);
            for (int i = 0; i < labels.length; i++) pm.getMenu().add(0, i, i, labels[i]);
            pm.setOnMenuItemClickListener(it -> { commentSort = it.getItemId(); redraw(); return true; });
            pm.show();
        });
        body.addView(sort, new LinearLayout.LayoutParams(-2, -2));

        List<String[]> l = new ArrayList<>(comments);
        if (commentSort == 2) { /* পুরনো আগে: যেমন আছে */ } else Collections.reverse(l);
        for (String[] c : l) body.addView(commentRow(c));
        if (l.isEmpty()) body.addView(emptyText(commentsLoaded ? "No comments yet" : "Loading\u2026"));
    }

    private View commentRow(final String[] c) {
        LinearLayout line = new LinearLayout(act);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setPadding(0, dp(4), 0, dp(6));
        ImageView photo = new ImageView(act);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        AvatarLoader.load(photo, c[0]);
        final String n = names.get(c[0]);
        photo.setOnClickListener(v -> { dialog.dismiss(); ProfileActivity.open(act, c[0], n == null ? "" : n); });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(32), dp(32));
        plp.topMargin = dp(2);
        line.addView(photo, plp);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1f);
        cl.setMarginStart(dp(8));
        line.addView(col, cl);

        String nm = n == null ? "\u2026" : n;
        String t = ago(NotificationItem.parseIso(c[2]));
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(nm);
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, nm.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.ForegroundColorSpan(cc(R.color.c_text)), 0, nm.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!t.isEmpty()) {
            int s0 = sb.length();
            sb.append(" \u00B7 ").append(t);
            sb.setSpan(new android.text.style.ForegroundColorSpan(cc(R.color.c_text_sub)), s0, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView head = new TextView(act);
        head.setText(sb);
        head.setTextSize(12);
        col.addView(head);

        TextView tx = new TextView(act);
        tx.setText(c[1]);
        tx.setTextSize(14);
        tx.setTextColor(cc(R.color.c_text));
        tx.setPadding(0, dp(1), 0, 0);
        col.addView(tx);
        return line;
    }

    private View buildInputBar() {
        inputBar = new LinearLayout(act);
        inputBar.setOrientation(LinearLayout.VERTICAL);
        inputBar.setBackgroundColor(cc(R.color.c_bg));
        inputBar.setPadding(dp(10), dp(4), dp(10), dp(6));
        inputBar.setVisibility(View.GONE);

        View line = new View(act);
        line.setBackgroundColor(cc(R.color.c_divider));
        inputBar.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));

        LinearLayout pill = new LinearLayout(act);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable pb = new GradientDrawable();
        pb.setColor(cc(R.color.c_input_bg));
        pb.setCornerRadius(dp(28));
        pill.setBackground(pb);
        pill.setPadding(dp(14), 0, dp(6), 0);

        input = new EditText(act);
        input.setBackground(null);
        input.setHint("Comment as " + myName);
        input.setHintTextColor(cc(R.color.c_text_sub));
        input.setTextColor(cc(R.color.c_text));
        input.setTextSize(14);
        input.setMaxLines(4);
        input.setMinHeight(dp(38));
        pill.addView(input, new LinearLayout.LayoutParams(0, -2, 1f));

        sendBtn = new ImageView(act);
        sendBtn.setImageResource(R.drawable.ic_cm_send);
        sendBtn.setColorFilter(BLUE);
        sendBtn.setPadding(dp(5), dp(5), dp(5), dp(5));
        sendBtn.setVisibility(View.INVISIBLE);
        sendBtn.setOnClickListener(v -> sendComment());
        pill.addView(sendBtn, new LinearLayout.LayoutParams(dp(32), dp(32)));
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable e) {
                sendBtn.setVisibility(e.toString().trim().isEmpty() ? View.INVISIBLE : View.VISIBLE);
            }
        });
        inputBar.addView(pill, new LinearLayout.LayoutParams(-1, -2));
        return inputBar;
    }

    private void sendComment() {
        final String t = input.getText().toString().trim();
        if (t.isEmpty() || myUid == null) return;
        commentSort = 1;                       // নতুন কমেন্ট সবার উপরে
        BirthdayWishSocial.comment(wishId, t, () -> {
            if (act.isFinishing()) return;
            input.setText("");
            lastTab = -1;
            loadComments();
        });
    }

    private View tab(String label, List<String> icons, boolean on, final Runnable click) {
        LinearLayout t = new LinearLayout(act);
        t.setOrientation(LinearLayout.HORIZONTAL);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(on ? cc(R.color.c_tab_on) : Color.TRANSPARENT);
        t.setBackground(g);
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextSize(13);
        tv.setTextColor(on ? cc(R.color.c_tab_on_text) : cc(R.color.c_text));
        if (on) tv.setTypeface(null, android.graphics.Typeface.BOLD);
        t.addView(tv);
        if (icons != null) {
            for (int i = 0; i < icons.size(); i++) {
                ImageView iv = new ImageView(act);
                ReactionKit.setIcon(iv, icons.get(i));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(16), dp(16));
                lp.setMarginStart(i == 0 ? dp(4) : -dp(3));
                t.addView(iv, lp);
            }
        }
        t.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-2, -2);
        tl.setMarginEnd(dp(4));
        t.setLayoutParams(tl);
        return t;
    }

    private List<String> topReactionKeys() {
        final Map<String, Integer> counts = new LinkedHashMap<>();
        for (String[] e : reactions) {
            Integer o = counts.get(e[1]);
            counts.put(e[1], o == null ? 1 : o + 1);
        }
        List<String> keys = new ArrayList<>(counts.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) { return counts.get(b) - counts.get(a); }
        });
        if (keys.isEmpty()) keys.add("like");
        return keys.size() > 3 ? new ArrayList<>(keys.subList(0, 3)) : keys;
    }

    private void drawReactions() {
        final Map<String, Integer> counts = new LinkedHashMap<>();
        for (String[] e : reactions) {
            Integer o = counts.get(e[1]);
            counts.put(e[1], o == null ? 1 : o + 1);
        }
        if (!"all".equals(filter) && !counts.containsKey(filter)) filter = "all";

        LinearLayout fb = new LinearLayout(act);
        fb.setOrientation(LinearLayout.HORIZONTAL);
        fb.setGravity(Gravity.CENTER_VERTICAL);
        fb.setPadding(0, dp(6), 0, dp(6));
        if ("all".equals(filter)) {
            TextView t = new TextView(act);
            t.setText("All reactions");
            t.setTextSize(14);
            t.setTextColor(cc(R.color.c_text));
            t.setTypeface(null, android.graphics.Typeface.BOLD);
            fb.addView(t);
        } else {
            ImageView iv = new ImageView(act);
            ReactionKit.setIcon(iv, filter);
            fb.addView(iv, new LinearLayout.LayoutParams(dp(16), dp(16)));
            TextView t = new TextView(act);
            Integer c = counts.get(filter);
            t.setText(String.valueOf(c == null ? 0 : c));
            t.setTextSize(14);
            t.setPadding(dp(4), 0, 0, 0);
            t.setTextColor(cc(R.color.c_text));
            t.setTypeface(null, android.graphics.Typeface.BOLD);
            fb.addView(t);
        }
        TextView arrow = new TextView(act);
        arrow.setText(" \u25BE");
        arrow.setTextSize(14);
        arrow.setTextColor(cc(R.color.c_text));
        fb.addView(arrow);
        if (!counts.isEmpty()) fb.setOnClickListener(v -> showFilterMenu(v, counts));
        body.addView(fb, new LinearLayout.LayoutParams(-2, -2));

        int shown = 0;
        for (String[] e : reactions) {
            if (!"all".equals(filter) && !filter.equals(e[1])) continue;
            shown++;
            body.addView(personRow(e[0], e[1]));
        }
        if (shown == 0) body.addView(emptyText(reactionsLoaded ? "No reactions yet" : "Loading\u2026"));
    }

    private void showFilterMenu(View anchor, final Map<String, Integer> counts) {
        final LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(cc(R.color.c_bg));
        g.setCornerRadius(dp(16));
        g.setStroke(dp(1), cc(R.color.c_box_stroke));
        box.setBackground(g);
        box.setElevation(dp(8));

        final PopupWindow pw = new PopupWindow(box, dp(180), -2, true);
        pw.setOutsideTouchable(true);
        pw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));

        box.addView(menuRow(null, "All reactions", "all".equals(filter), () -> { filter = "all"; pw.dismiss(); redraw(); }));
        List<String> keys = new ArrayList<>(counts.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) { return counts.get(b) - counts.get(a); }
        });
        for (final String k : keys) {
            box.addView(menuRow(k, String.valueOf(counts.get(k)), k.equals(filter),
                    () -> { filter = k; pw.dismiss(); redraw(); }));
        }
        pw.showAsDropDown(anchor, 0, 0);
    }

    private View menuRow(String key, String label, boolean checked, final Runnable click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(6), dp(8), dp(6));
        if (key != null) {
            ImageView iv = new ImageView(act);
            ReactionKit.setIcon(iv, key);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
            lp.setMarginEnd(dp(10));
            row.addView(iv, lp);
        }
        TextView t = new TextView(act);
        t.setText(label);
        t.setTextSize(14);
        t.setTextColor(cc(R.color.c_text));
        if (key == null) t.setTypeface(null, android.graphics.Typeface.BOLD);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        if (checked) {
            TextView ck = new TextView(act);
            ck.setText("\u2713");
            ck.setTextSize(14);
            ck.setTextColor(cc(R.color.c_text));
            row.addView(ck);
        }
        row.setOnClickListener(v -> click.run());
        return row;
    }

    private View personRow(final String uid, String reactionKey) {
        LinearLayout line = new LinearLayout(act);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(4), 0, dp(4));

        FrameLayout av = new FrameLayout(act);
        ImageView photo = new ImageView(act);
        AvatarLoader.load(photo, uid);
        av.addView(photo, new FrameLayout.LayoutParams(dp(38), dp(38)));
        FrameLayout badge = new FrameLayout(act);
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(cc(R.color.c_bg));
        badge.setBackground(bb);
        int pad = dp(2);
        badge.setPadding(pad, pad, pad, pad);
        ImageView iv = new ImageView(act);
        ReactionKit.setIcon(iv, reactionKey);
        badge.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        av.addView(badge, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.BOTTOM | Gravity.END));
        line.addView(av, new LinearLayout.LayoutParams(dp(42), dp(42)));
        photo.setOnClickListener(v -> { dialog.dismiss(); ProfileActivity.open(act, uid, names.get(uid) == null ? "" : names.get(uid)); });

        TextView name = new TextView(act);
        String n = names.get(uid);
        name.setText(n == null ? "\u2026" : n);
        name.setTextSize(14);
        name.setTextColor(cc(R.color.c_text));
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, -2, 1f);
        nl.setMarginStart(dp(10));
        line.addView(name, nl);
        return line;
    }

    private TextView emptyText(String s) {
        TextView e = new TextView(act);
        e.setText(s);
        e.setTextColor(cc(R.color.c_text_sub));
        e.setTextSize(13);
        e.setPadding(0, dp(16), 0, 0);
        return e;
    }
}

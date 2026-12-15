package com.familybook.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * প্রোফাইলের Videos ট্যাব (Shorts-এর পরে) — লং ভিডিওগুলো Shorts-এর মতোই ৩ কলামের কার্ডে।
 * - নিজের প্রোফাইলে প্রথম ঘরে নীল "+New video" কার্ড (Shorts-এর লোগোর বদলে ভিডিও লোগো)
 * - ভিডিও না থাকলে ফাঁকা জায়গায় কম opacity-তে "No videos yet"
 * - কার্ডে চাপলে ফুল-স্ক্রিন ভিউয়ারে ওপর থেকে নিচে (Shorts ভিউয়ারই)
 * লং ভিডিও Shorts ট্যাবে আসে না, শুধু এখানে ও টাইমলাইনে।
 */
final class ProfileVideos {

    private static final int COLS = 3;
    private static final int BLUE = 0xFF0866FF;
    private static final float REF_W = 385f;
    private static final float RATIO = 1.63f;
    private static final float RADIUS = 42f;

    private final Activity act;
    private final LinearLayout box;
    private final float density;
    private final List<ShortStore.Info> items = new ArrayList<>();
    private boolean visible = false;
    private boolean mine = true;
    private String ownerUid;
    private boolean loaded = false;

    ProfileVideos(Activity act, ViewGroup parent, int index) {
        this.act = act;
        this.density = act.getResources().getDisplayMetrics().density;
        box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(DC.bg());
        box.setPadding(0, dp(1), 0, dp(24));
        parent.addView(box, index, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.setVisibility(View.GONE);
    }

    private int dp(int v) { return Math.round(v * density); }

    private static int ink(int light) { return DC.night() ? Color.WHITE : light; }

    void setVisible(boolean show) {
        boolean was = visible;
        visible = show;
        box.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            if (!was || box.getChildCount() == 0) build();
            if (!was) refresh();
        }
    }

    void setOwner(boolean isMe, String uid) {
        boolean diff = isMe != mine || (uid != null && !uid.equals(ownerUid));
        mine = isMe;
        ownerUid = uid;
        if (diff) {
            items.clear();
            loaded = false;
            if (visible) { build(); refresh(); }
        }
    }

    /** নতুন ভিডিও আপলোড করে ফিরলে তালিকা আবার আনে */
    void onResume() {
        if (visible) refresh();
    }

    void refresh() {
        final String target = mine ? SupabaseRest.uid() : ownerUid;
        if (target == null) return;
        VideoFeed.load(target, 60, list -> {
            if (list == null) return;
            items.clear();
            items.addAll(list);
            loaded = true;
            if (visible) build();
        });
    }

    private void build() {
        box.removeAllViews();
        int total = act.getResources().getDisplayMetrics().widthPixels;
        int cell = total / COLS;
        int pad = dp(6);
        int tileW = cell - 2 * pad;
        int tileH = Math.round(tileW * RATIO);

        LinearLayout first = new LinearLayout(act);
        first.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(first, new LinearLayout.LayoutParams(-1, -2));

        if (mine) {
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(tileW, tileH);
            cardLp.setMargins(pad, pad, pad, 0);
            first.addView(newVideoCard(tileW), cardLp);
        }

        if (items.isEmpty()) {
            LinearLayout none = new LinearLayout(act);
            none.setOrientation(LinearLayout.VERTICAL);
            none.setGravity(Gravity.CENTER);
            none.setAlpha(0.45f);
            ImageView noLogo = new ImageView(act);
            noLogo.setImageResource(R.drawable.ic_gp_video);
            noLogo.setColorFilter(ink(0xFF65676B));
            noLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int logoPx = Math.round(cell * 0.4f);
            none.addView(noLogo, new LinearLayout.LayoutParams(logoPx, logoPx));
            TextView noText = new TextView(act);
            noText.setText(loaded ? "No videos yet" : "Loading…");
            noText.setTextColor(ink(0xFF65676B));
            noText.setTextSize(TypedValue.COMPLEX_UNIT_PX, cell * 0.12f);
            noText.setTypeface(null, Typeface.BOLD);
            noText.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams nt = new LinearLayout.LayoutParams(-2, -2);
            nt.topMargin = dp(6);
            none.addView(noText, nt);
            first.addView(none, new LinearLayout.LayoutParams(0, mine ? tileH + pad : dp(200), 1f));
            return;
        }

        LinearLayout row = first;
        int col = mine ? 1 : 0;
        for (int i = 0; i < items.size(); i++) {
            if (col == COLS) {
                row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                box.addView(row, new LinearLayout.LayoutParams(-1, -2));
                col = 0;
            }
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(tileW, tileH);
            tp.setMargins(pad, pad, pad, 0);
            row.addView(tile(items.get(i), tileW), tp);
            col++;
        }
    }

    /** "+New video" কার্ড: Shorts কার্ডের মতো গোল কোণ, তবে ভিডিও লোগো */
    private View newVideoCard(int w) {
        final float r = RADIUS * w / REF_W;
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        // কার্ডের ব্যাকগ্রাউন্ড: drawable/bd_new_video_card (কোণের গোলতা কার্ডের সাইজ অনুযায়ী এখানে বসে)
        android.graphics.drawable.Drawable bg = androidx.core.content.ContextCompat
                .getDrawable(act, R.drawable.bg_new_video_card);
        if (bg instanceof GradientDrawable) {
            bg = bg.mutate();
            ((GradientDrawable) bg).setCornerRadius(r);
        }
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setContentDescription("New video");

        ImageView logo = new ImageView(act);
        logo.setImageResource(R.drawable.ic_gp_video);
        logo.setColorFilter(Color.WHITE);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int ls = Math.round(w * 0.42f);
        card.addView(logo, new LinearLayout.LayoutParams(ls, ls));

        TextView t = new TextView(act);
        t.setText("+ New video");
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.115f);
        t.setTypeface(null, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = Math.round(w * 0.06f);
        card.addView(t, tp);

        card.setClickable(true);
        card.setOnClickListener(v -> act.startActivity(new Intent(act, LongVideoActivity.class)));
        return card;
    }

    private View tile(final ShortStore.Info it, int w) {
        FrameLayout t = new FrameLayout(act);
        t.setBackgroundColor(0xFF3A3B3C);
        final float r = RADIUS * w / REF_W;
        t.setClipToOutline(true);
        t.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        GradientDrawable border = new GradientDrawable();
        border.setColor(Color.TRANSPARENT);
        border.setCornerRadius(r);
        border.setStroke(Math.max(2, Math.round(5 * w / REF_W)), BLUE);
        t.setForeground(border);

        ImageView thumb = new ImageView(act);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (it.thumbKey != null && !it.thumbKey.isEmpty()) AvatarLoader.loadKey(thumb, it.thumbKey);
        t.addView(thumb, new FrameLayout.LayoutParams(-1, -1));

        // মাঝখানে ছোট প্লে চিহ্ন: এটা লং ভিডিও
        ImageView play = new ImageView(act);
        play.setImageResource(R.drawable.ic_ctrl_play);
        play.setColorFilter(Color.WHITE);
        int ps = Math.round(w * 0.28f);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(ps, ps, Gravity.CENTER);
        t.addView(play, pp);

        LinearLayout views = new LinearLayout(act);
        views.setOrientation(LinearLayout.HORIZONTAL);
        views.setGravity(Gravity.CENTER_VERTICAL);
        ImageView eye = new ImageView(act);
        eye.setImageResource(R.drawable.ic_short_eye);
        int eyeSz = Math.round(w * 0.11f);
        views.addView(eye, new LinearLayout.LayoutParams(eyeSz, eyeSz));
        TextView tv = new TextView(act);
        tv.setText(fmt(it.views));
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, w * 0.10f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setShadowLayer(4f, 0f, 1f, 0xAA000000);
        tv.setSingleLine(true);
        tv.setIncludeFontPadding(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(Math.round(w * 0.03f));
        views.addView(tv, lp);
        FrameLayout.LayoutParams vp = new FrameLayout.LayoutParams(-2, -2);
        vp.gravity = Gravity.BOTTOM | Gravity.START;
        vp.leftMargin = Math.round(w * 0.11f);
        vp.bottomMargin = Math.round(w * 0.11f);
        t.addView(views, vp);

        t.setClickable(true);
        t.setOnClickListener(v -> openViewer(it));
        return t;
    }

    private void openViewer(ShortStore.Info it) {
        ArrayList<String> ids = new ArrayList<>();
        for (ShortStore.Info x : items) if (x.id != null && !x.id.isEmpty()) ids.add(x.id);
        int idx = Math.max(0, ids.indexOf(it.id));
        ShortPlayerView.stopAll();
        ShortViewerActivity.open(act, ids, idx);
    }

    private static String fmt(long n) {
        if (n < 1000) return String.valueOf(n);
        if (n < 1_000_000) return trim(n / 1000.0) + "K";
        return trim(n / 1_000_000.0) + "M";
    }

    private static String trim(double d) {
        String s = String.format(java.util.Locale.US, "%.1f", d);
        return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
    }
}

package com.familybook.app;

import android.app.Activity;
import android.graphics.Rect;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.DateUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class PostAdapter extends RecyclerView.Adapter<PostAdapter.VH> {
    // পোস্ট কার্ডের নামের সাইজ (sp) ও ছবির সাইজ (dp): ছোট/বড় করতে এই দুটো সংখ্যা বদলান
    private static final float NAME_SP = 16.0f;
    private static final float GROUP_SP = 15.0f;   // গ্রুপের নামের সাইজ
    private static final float SHARE_TEXT_SP = 15.0f; // শেয়ার করা পোস্টের ক্যাপশন (একদম ছোট)
    private static final float PHOTO_TEXT_SP = 15.0f; // ছবিসহ পোস্টের লেখা (ফেসবুকের মতো ছোট)
    private static final int AVATAR_DP = 44;
    // তিন ডট (⋮) মেনুর সাইজ (dp)
    private static final int MENU_DP = 30;
    // নিচের সারি: লাইক/কমেন্ট/শেয়ার আইকন, ভিউজ-চোখ ও রিঅ্যাকশন আইকন — সব একই সাইজ (dp); লেখার সাইজ (sp)
    private static final int BAR_ICON_DP = 26;
    private static final float BAR_TEXT_SP = 14.0f;

    private final Actions actions;
    private final List<Post> items = new ArrayList<>();
    private final boolean showHide;
    private final boolean homeStyle; // Home ফিডের ফেসবুক-স্টাইল (ডার্ক/লাইট) কার্ড
    private static final android.util.LruCache<String, Boolean> VERIFIED = new android.util.LruCache<>(200);
    private final Set<String> viewedNow = new HashSet<>(); // এই সেশনে যেগুলোর ভিউ লেখা হয়েছে
    private final Set<String> expandedPosts = new HashSet<>();   // "See more" চেপে পুরো খোলা পোস্টের id

    /** এর বেশি অক্ষর বা লাইন হলে লেখা অর্ধেক দেখায় + "See more" */
    private static final int COLLAPSE_CHARS = 280;
    private static final int COLLAPSE_LINES = 6;

    /** লম্বা লেখা হলে কেটে "… See more" দেয় (চাপলে পুরোটা খোলে, তখন "See less"); ছোট লেখা যেমন আছে তেমন */
    private CharSequence collapsibleBody(final VH h, final Post p, String body) {
        int lines = 1;
        int cutByLines = -1;
        for (int i = 0; i < body.length(); i++) {
            if (body.charAt(i) == '\n' && ++lines > COLLAPSE_LINES && cutByLines < 0) cutByLines = i;
        }
        if (body.length() <= COLLAPSE_CHARS && lines <= COLLAPSE_LINES) return body;
        if (p.id == null) return body;

        final boolean open = expandedPosts.contains(p.id);
        int cut = Math.min(body.length(), COLLAPSE_CHARS);
        if (cutByLines >= 0) cut = Math.min(cut, cutByLines);
        if (cut < body.length() && cut > 0 && Character.isHighSurrogate(body.charAt(cut - 1))) cut--;
        // শব্দের মাঝখানে না কেটে সম্ভব হলে শেষ ফাঁকায় কাটি
        int sp = body.lastIndexOf(' ', cut);
        if (cutByLines < 0 && sp > cut - 40 && sp > 0) cut = sp;

        SpannableStringBuilder sb = new SpannableStringBuilder(open ? body : body.substring(0, cut).trim());
        sb.append(open ? "  " : "\u2026 ");
        int st = sb.length();
        sb.append(open ? "See less" : "See more");
        final int color = p.bgColor != 0 ? (p.textColor != 0 ? p.textColor : 0xFFFFFFFF)
                : (homeStyle ? col(h.text, R.color.h_text_sub) : 0xFF65676B);
        sb.setSpan(new android.text.style.ClickableSpan() {
            @Override public void onClick(View widget) {
                if (open) expandedPosts.remove(p.id); else expandedPosts.add(p.id);
                int pos = h.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos);
            }
            @Override public void updateDrawState(android.text.TextPaint ds) {
                ds.setColor(color);
                ds.setUnderlineText(false);
                ds.setFakeBoldText(true);
            }
        }, st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        h.text.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        h.text.setHighlightColor(android.graphics.Color.TRANSPARENT);
        return sb;
    }


    public interface Actions {
        void onComments(Post post);

        void onHide(Post post);

        void onLike(Post post);

        void onMenu(Post post, View view);
    }

    /** প্রোফাইলে পিন করা পোস্টের id — সময়ের আগে "📌 Pinned" দেখায় */
    public String pinnedPostId;

    /** জন্মদিনের শুভেচ্ছা-কার্ড মোড (প্রোফাইলের Birthday Wishes) */
    private boolean wishMode = false;
    public void setWishMode(boolean on) { wishMode = on; }

    public PostAdapter(Actions actions, boolean showHide) {
        this(actions, showHide, false);
    }

    public PostAdapter(Actions actions, boolean showHide, boolean homeStyle) {
        this.actions = actions;
        this.showHide = showHide;
        this.homeStyle = homeStyle;
    }

    private int col(View v, int resId) {
        return androidx.core.content.ContextCompat.getColor(v.getContext(), resId);
    }

    /** AI label দেওয়া পোস্টে ৩-ডটের বামে ছোট A.i আইকন */
    private void bindAi(VH h, Post p) {
        if (h.aiBadge == null) return;
        boolean show = !p.hiddenByMe && PostAi.has(p.id);
        h.aiBadge.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    /** Community Standards "Strike" পড়া পোস্টে ৩-ডটের বামে লাল Strike ব্যাজ (সবাই দেখে) */
    private void bindStrike(VH h, Post p) {
        if (h.strikeBadge == null) return;
        h.strikeBadge.setVisibility(!p.hiddenByMe && PostStrike.has(p.id) ? View.VISIBLE : View.GONE);
    }

    /** Home ফিডে: যাকে ফলো করি না তার পোস্টের নামের পাশে ". Follow"; চাপলে ফলো হয়ে বাটনটা গায়েব (প্রোফাইলে যেতে হয় না) */
    private void bindFollow(final VH h, final Post p, boolean hid) {
        if (h.followBtn == null) return;
        final String my = SupabaseRest.uid();
        boolean show = homeStyle && !hid && my != null && p.uid != null && !p.uid.equals(my)
                && p.sharedPostId == null && !p.isGroupPost()
                && FollowState.isLoaded() && !FollowState.isFollowing(p.uid);
        if (!show) {
            h.followBtn.setVisibility(View.GONE);
            if (homeStyle && my != null && !FollowState.isLoaded()) {
                FollowState.load(() -> { if (!items.isEmpty()) notifyDataSetChanged(); });
            }
            return;
        }
        SpannableString ss = new SpannableString(".  Follow");
        ss.setSpan(new ForegroundColorSpan(col(h.name, R.color.h_text_sub)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new ForegroundColorSpan(col(h.name, R.color.h_link)), 3, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new StyleSpan(Typeface.BOLD), 3, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        h.followBtn.setText(ss);
        placeFollow(h);
        h.followBtn.setVisibility(View.VISIBLE);
        h.followBtn.setOnClickListener(v -> {
            if (!Net.check(v.getContext())) return;
            h.followBtn.setVisibility(View.GONE);   // সাথে সাথে গায়েব
            FollowState.follow(p.uid, ok -> {
                if (!ok) {
                    h.followBtn.setVisibility(View.VISIBLE);
                    return;
                }
                // একই ব্যক্তির ফিডের বাকি সব পোস্টেও বাটন সরে যাবে
                for (int i = 0; i < items.size(); i++) {
                    Post q = items.get(i);
                    if (q != p && p.uid.equals(q.uid)) notifyItemChanged(i);
                }
            });
        });
    }

    /**
     * নাম ছোট হলে ". Follow" নামের পরেই (আগের মতো); নাম লম্বা হলে ভেঙে না গিয়ে নিচের সারিতে,
     * প্রাইভেসি গ্লোবের (Public) ঠিক পরে ছোট করে বসে।
     */
    private void placeFollow(final VH h) {
        if (h.followBtn == null || h.privacy == null || h.name == null) return;
        if (!(h.name.getParent() instanceof ViewGroup) || !(h.privacy.getParent() instanceof ViewGroup)) return;
        ViewGroup top = (ViewGroup) h.name.getParent();      // নামের সারি
        ViewGroup low = (ViewGroup) h.privacy.getParent();   // সময় + গ্লোব সারি
        float d = h.name.getResources().getDisplayMetrics().density;
        int screenW = h.name.getResources().getDisplayMetrics().widthPixels;
        // হেডারের নাম-কলামের জায়গা: স্ক্রিন − (প্যাডিং + অ্যাভাটার + মার্জিন + ৩-ডট/ব্যাজ)
        float avail = screenW - (10 + 4 + 46 + 10 + 40 + 40) * d;
        float nameW = h.name.getPaint().measureText(String.valueOf(h.name.getText()));
        float verW = (h.verified != null && h.verified.getVisibility() == View.VISIBLE) ? 22 * d : 0;
        float needTop = nameW + verW + 74 * d;   // নাম + ব্যাজ + ". Follow" বাটন
        boolean below = needTop > avail;

        ViewGroup now = (ViewGroup) h.followBtn.getParent();
        ViewGroup want = below ? low : top;
        if (now != want) {
            if (now != null) now.removeView(h.followBtn);
            want.addView(h.followBtn);
        }
        if (below) {
            h.followBtn.setTextSize(2, 13f);
            h.followBtn.setPadding(Math.round(2 * d), Math.round(1 * d), Math.round(6 * d), Math.round(1 * d));
            h.followBtn.setIncludeFontPadding(false);
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) h.followBtn.getLayoutParams();
            lp.setMarginStart(Math.round(2 * d));
            h.followBtn.setLayoutParams(lp);
        } else {
            h.followBtn.setTextSize(2, 15f);
            h.followBtn.setPadding(Math.round(4 * d), Math.round(4 * d), Math.round(8 * d), Math.round(4 * d));
            h.followBtn.setIncludeFontPadding(true);
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) h.followBtn.getLayoutParams();
            lp.setMarginStart(0);
            h.followBtn.setLayoutParams(lp);
        }
    }

    /** profiles/{uid}/verifiedBadge == true হলে নামের পাশে ব্যাজ (শুধু Home-স্টাইলে) */
    private void bindVerified(final VH h, final String uid) {
        if (h.verified == null) return;
        h.verified.setTag(uid);
        if (uid != null && uid.equals(SupabaseRest.uid()) && BlueBadge.isAdmin()) {
            // অ্যাডমিনের নিজের পোস্টে: Activated থাকলে সরাসরি নীল ব্যাজ
            VERIFIED.put(uid, BlueBadge.showForMe());
        }
        Boolean c = uid == null ? Boolean.FALSE : VERIFIED.get(uid);
        if (c != null) {
            h.verified.setVisibility(c ? View.VISIBLE : View.GONE);
            return;
        }
        h.verified.setVisibility(View.GONE);
        if (uid == null) return;
        SupabaseRest.call("GET", "/rest/v1/profiles?id=eq." + uid + "&select=verified_badge",
                null, null, true, r -> {
            if (!r.ok()) return;   // ব্যর্থ হলে ক্যাশ করব না, পরের বার আবার চেষ্টা হবে
            boolean on = false;
            try {
                org.json.JSONArray arr = new org.json.JSONArray(r.body);
                on = arr.length() > 0 && arr.getJSONObject(0).optBoolean("verified_badge", false);
            } catch (Exception ignored) { }
            VERIFIED.put(uid, on);
            if (uid.equals(h.verified.getTag())) h.verified.setVisibility(on ? View.VISIBLE : View.GONE);
        });
    }

    // ---------- গ্রুপ পোস্টের হেডার (নামের উপরে গ্রুপ, নামের পাশে রোল) ----------

    private static int dpx(View v, float d) {
        return Math.round(d * v.getResources().getDisplayMetrics().density);
    }

    /** কার্ডের XML না বদলে কোডেই দুটো ভিউ বসানো: নামের কলামের উপরে গ্রুপের নাম, নামের পাশে রোল-চিপ */
    private static void buildGroupViews(VH h) {
        try {
            android.view.ViewParent row = h.name.getParent();                  // নাম + ব্যাজের সারি
            if (!(row instanceof android.widget.LinearLayout)) return;
            android.widget.LinearLayout nameRow = (android.widget.LinearLayout) row;
            android.view.ViewParent col = nameRow.getParent();                 // নাম/সময়ের কলাম
            if (!(col instanceof android.widget.LinearLayout)) return;

            android.content.Context cx = h.name.getContext();
            android.widget.LinearLayout wrap = new android.widget.LinearLayout(cx);
            wrap.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            wrap.setGravity(android.view.Gravity.CENTER_VERTICAL);

            TextView g = new TextView(cx);
            g.setTextSize(GROUP_SP);
            g.setTypeface(Typeface.DEFAULT_BOLD);
            g.setMaxLines(1);
            g.setEllipsize(android.text.TextUtils.TruncateAt.END);
            g.setMaxWidth(Math.max(dpx(h.name, 120),
                    h.name.getResources().getDisplayMetrics().widthPixels - dpx(h.name, 270)));
            g.setVisibility(View.GONE);
            wrap.addView(g, new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView j = new TextView(cx);
            j.setTextSize(12.5f);
            j.setTypeface(Typeface.DEFAULT_BOLD);
            j.setGravity(android.view.Gravity.CENTER);
            j.setPadding(dpx(h.name, 11), dpx(h.name, 3), dpx(h.name, 11), dpx(h.name, 3));
            j.setVisibility(View.GONE);
            android.widget.LinearLayout.LayoutParams jlp = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            jlp.setMarginStart(dpx(h.name, 8));
            wrap.addView(j, jlp);

            ((android.widget.LinearLayout) col).addView(wrap, 0, new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            h.groupTv = g;
            h.joinTv = j;

            TextView r = new TextView(h.name.getContext());
            r.setTextSize(12);
            r.setTypeface(Typeface.DEFAULT_BOLD);
            r.setVisibility(View.GONE);
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginStart(dpx(h.name, 6));
            nameRow.addView(r, lp);
            h.roleTv = r;
        } catch (Exception ignored) { }
    }

    private void bindGroup(VH h, final Post p) {
        if (h.groupTv == null || h.roleTv == null) return;
        if (!p.isGroupPost() || p.groupName == null || p.groupName.isEmpty()) {
            h.groupTv.setVisibility(View.GONE);
            h.roleTv.setVisibility(View.GONE);
            if (h.joinTv != null) h.joinTv.setVisibility(View.GONE);
            return;
        }
        int sub = homeStyle ? col(h.name, R.color.h_text) : 0xFF65676B;   // হোম-ফিডে গ্রুপের নাম কালো (h_text)
        h.groupTv.setText("\uD83D\uDC65 " + p.groupName);
        h.groupTv.setTextSize(homeStyle ? 18f : GROUP_SP);
        h.groupTv.setTextColor(sub);
        h.groupTv.setVisibility(View.VISIBLE);
        h.groupTv.setOnClickListener(v -> GroupDetailActivity.open(v.getContext(), p.groupId));

        String role = p.groupRole == null ? "member" : p.groupRole;
        String label = "admin".equals(role) ? "Admin" : "moderator".equals(role) ? "Moderator" : "Member";
        int fg = "admin".equals(role) ? (homeStyle ? col(h.roleTv, R.color.h_link) : 0xFF1877F2)
                : "moderator".equals(role) ? (homeStyle ? col(h.roleTv, R.color.h_role_mod) : 0xFF1B7F3B)
                : (homeStyle ? col(h.roleTv, R.color.h_text_sub) : 0xFF65676B);
        int bg = "admin".equals(role) ? 0x261877F2 : "moderator".equals(role) ? 0x261B7F3B : 0x1F65676B;
        GradientDrawable chip = new GradientDrawable();
        chip.setColor(bg);
        chip.setCornerRadius(dpx(h.roleTv, 8));
        if (homeStyle) {
            chip.setCornerRadius(dpx(h.roleTv, 12));
            if ("admin".equals(role)) chip.setColor(col(h.roleTv, R.color.h_chip_admin_bg));   // হালকা নীল পিল (ডার্কে গাঢ় নীল)
        }
        h.roleTv.setTextSize(homeStyle ? 14f : 12f);
        h.roleTv.setBackground(chip);
        h.roleTv.setTextColor(fg);
        h.roleTv.setText(label);
        if (homeStyle) h.roleTv.setPadding(dpx(h.roleTv, 10), dpx(h.roleTv, 3), dpx(h.roleTv, 10), dpx(h.roleTv, 3));
        else h.roleTv.setPadding(dpx(h.roleTv, 6), dpx(h.roleTv, 1), dpx(h.roleTv, 6), dpx(h.roleTv, 1));
        h.roleTv.setVisibility(View.VISIBLE);
        bindJoin(h, p);
        if (homeStyle) {
            // নামের সর্বোচ্চ প্রস্থ: স্ক্রিন − (অ্যাভাটার + ⋮/✕ বাটন + মার্জিন) − (Join দেখা গেলে তার জায়গা)
            int screen = h.name.getResources().getDisplayMetrics().widthPixels;
            int reserve = dpx(h.name, 150);
            if (h.joinTv != null && h.joinTv.getVisibility() == View.VISIBLE) reserve += dpx(h.name, 96);
            h.groupTv.setMaxWidth(Math.max(dpx(h.name, 120), screen - reserve));
            // লম্বা/বড় নাম কাটা পড়বে না — নিচের লাইনে ভেঙে যাবে; Join নামের পাশে (প্রথম লাইনের সারিতে) থাকবে
            h.groupTv.setMaxLines(Integer.MAX_VALUE);
            h.groupTv.setEllipsize(null);
            if (h.groupTv.getParent() instanceof android.widget.LinearLayout) {
                ((android.widget.LinearLayout) h.groupTv.getParent()).setGravity(android.view.Gravity.TOP);
            }
        }
    }

    /** গ্রুপ-নামের পাশে Join / Requested। Public = সাথে সাথে; Friends = অ্যাডমিন approve করলে */
    private void bindJoin(VH h, final Post p) {
        if (h.joinTv == null) return;
        String st = GroupJoin.status(p.groupId);
        boolean offerable = "public".equals(p.groupVisibility) || "friends".equals(p.groupVisibility);
        // সদস্য (active) হলে, নিজের পোস্ট হলে, বা সদস্যতার তথ্য এখনো না এলে Join দেখাবে না
        boolean mine = p.isMine(SupabaseRest.uid());
        if (st == null || !offerable || "active".equals(st) || mine) {
            h.joinTv.setVisibility(View.GONE);
            h.joinTv.setOnClickListener(null);
            return;
        }
        boolean pending = "pending".equals(st);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dpx(h.joinTv, 14));
        if (homeStyle) {
            pill.setCornerRadius(dpx(h.joinTv, 16));
            pill.setColor(col(h.joinTv, R.color.h_chip_bg));
            h.joinTv.setTextSize(17f);
            h.joinTv.setPadding(dpx(h.joinTv, 14), dpx(h.joinTv, 5), dpx(h.joinTv, 14), dpx(h.joinTv, 5));
            h.joinTv.setTextColor(pending ? col(h.joinTv, R.color.h_text_sub) : col(h.joinTv, R.color.h_link));
        } else {
            pill.setColor(pending ? 0x1F65676B : 0xFF1877F2);
            h.joinTv.setTextColor(pending ? 0xFF65676B : 0xFFFFFFFF);
        }
        h.joinTv.setBackground(pill);
        h.joinTv.setText(pending ? "Requested" : "Join");
        h.joinTv.setVisibility(View.VISIBLE);
        h.joinTv.setOnClickListener(v -> {
            final Context cx = v.getContext();
            final GroupJoin.Done refresh = () -> {
                if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "join");
            };
            if ("pending".equals(GroupJoin.status(p.groupId))) {
                new android.app.AlertDialog.Builder(cx).setTitle("Cancel join request?")
                        .setPositiveButton("Cancel request", (d, w) -> GroupJoin.cancel(cx, p.groupId, refresh))
                        .setNegativeButton("Keep", null).show();
            } else {
                GroupJoin.join(cx, p.groupId, p.groupVisibility, refresh);
            }
        });
    }

    public void setItems(List<Post> list) {
        this.items.clear();
        this.items.addAll(list);
        stopMusicIfRemoved();
        notifyDataSetChanged();
        // পোস্টগুলোর গানের তথ্য এনে শুধু স্পিকার আইকন আপডেট
        PostMusic.prefetch(list, () -> {
            if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "music");
        });
        // AI label দেওয়া পোস্টে ৩-ডটের বামে ছোট A.i আইকন
        PostAi.prefetch(list, () -> {
            if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "ai");
        });
        // Strike পড়া পোস্টে লাল Strike ব্যাজ (একই "ai" পেলোডে আপডেট)
        PostStrike.prefetch(list, () -> {
            if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "ai");
        });
        // আমার গ্রুপ-সদস্যতা এনে Join বাটন আপডেট
        GroupJoin.load(() -> {
            if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "join");
        });
        // পোস্টগুলোর ছবির লিংক এনে শুধু ছবি-ভিউ আপডেট
        PostImage.prefetch(list, () -> {
            if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "photo");
        });
        // প্রোফাইল ছবি/কভার ফটো পোস্ট চেনার তথ্য (সব তালিকায়: ফিড, প্রোফাইল, গ্রুপ, My Posts, Search) — এলে ছবি নিজের সাইজে বসে
        PostExtras.ensureLoaded(() -> {
            if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "photo");
        });
        // রিঅ্যাকশন প্রিফারেন্স (সংখ্যা লুকানো): মালিকদের সেটিং এনে সংখ্যা আপডেট
        ReactionPrefs.prefetch(list, () -> {
            if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "react");
        });
    }

    // গান চালু/বন্ধ হলে সংশ্লিষ্ট কার্ডের আইকন বদলাতে
    private final MusicPlayer.Listener musicListener = (key, playing) -> {
        if (key == null || !key.startsWith("post:")) return;
        String id = key.substring(5);
        for (int i = 0; i < items.size(); i++) {
            if (id.equals(items.get(i).id)) notifyItemChanged(i, "music");
        }
    };

    /** চালু গানের পোস্ট তালিকা থেকে মুছে গেলে বা ট্র্যাশে গেলে গান থামে */
    private void stopMusicIfRemoved() {
        String key = MusicPlayer.currentKey();
        if (key == null || !key.startsWith("post:")) return;
        String id = key.substring(5);
        for (Post p : items) {
            if (id.equals(p.id) && !"trashed".equals(p.status) && !"deleted".equals(p.status)) return;
        }
        MusicPlayer.stopIfKey(key);
    }

    // স্ক্রল করলে চালু গানের পোস্ট স্ক্রিন থেকে সরে গেছে কি না দেখতে
    private final RecyclerView.OnScrollListener musicScrollStop = new RecyclerView.OnScrollListener() {
        @Override
        public void onScrolled(RecyclerView rv, int dx, int dy) {
            stopMusicIfGone(rv);
        }

        @Override
        public void onScrollStateChanged(RecyclerView rv, int newState) {
            if (newState == RecyclerView.SCROLL_STATE_IDLE) stopMusicIfGone(rv);
        }
    };

    /** চালু গানের পোস্ট স্ক্রিন থেকে সরে গেলে (অর্ধেকের কম দেখা গেলে) গান বন্ধ হবে */
    private void stopMusicIfGone(final RecyclerView rv) {
        final String key = MusicPlayer.currentKey();
        if (key == null || !key.startsWith("post:")) return;
        final String id = key.substring(5);
        int pos = -1;
        for (int i = 0; i < items.size(); i++) {
            if (id.equals(items.get(i).id)) {
                pos = i;
                break;
            }
        }
        boolean visible = false;
        if (pos >= 0 && rv.getLayoutManager() != null) {
            View v = rv.getLayoutManager().findViewByPosition(pos);
            if (v != null) {
                Rect r = new Rect();
                if (v.getGlobalVisibleRect(r) && r.height() * 2 >= v.getHeight()) visible = true;
            }
        }
        // স্ক্রলের ভেতরে সরাসরি বন্ধ না করে পরে করি (RecyclerView হিসাব শেষ হওয়ার পর)
        if (!visible) rv.post(() -> MusicPlayer.stopIfKey(key));
    }

    // ---------- Short ভিডিও কার্ডের অটো-প্লে ----------
    private RecyclerView rvRef;
    private final Runnable autoRun = this::autoplayNow;
    // প্রোফাইলে RecyclerView নিজে স্ক্রল করে না (ScrollView-র ভেতরে), তাই যেকোনো স্ক্রলে ধরি
    private final android.view.ViewTreeObserver.OnScrollChangedListener treeScroll = this::scheduleAutoplay;

    private void scheduleAutoplay() {
        if (rvRef == null) return;
        rvRef.removeCallbacks(autoRun);
        rvRef.postDelayed(autoRun, 180);
    }

    /** স্ক্রিনে সবচেয়ে বেশি দেখা (৫৫%+) ভিডিও কার্ডটা চলে, বাকিগুলো থামে; Settings > Media (Never / Wi-Fi only / Mobile data & Wi-Fi) অনুযায়ী চলে */
    public void autoplayNow() {
        RecyclerView rv = rvRef;
        if (rv == null) return;
        boolean auto = AutoplayGuard.allowed() && MediaPrefs.canAutoplay(rv.getContext());
        View best = null;
        float bestFrac = 0.55f;
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder vh = rv.getChildViewHolder(rv.getChildAt(i));
            if (!(vh instanceof VH)) continue;
            for (View sv : new View[]{((VH) vh).shortView, ((VH) vh).sharedShort, ((VH) vh).sharedLong}) {
                if (sv == null || sv.getVisibility() != View.VISIBLE || sv.getHeight() <= 0) continue;
                Rect r = new Rect();
                float frac = sv.getGlobalVisibleRect(r) ? r.height() / (float) sv.getHeight() : 0f;
                if (frac > bestFrac) {
                    best = sv;
                    bestFrac = frac;
                }
            }
        }
        for (int i = 0; i < rv.getChildCount(); i++) {
            RecyclerView.ViewHolder vh = rv.getChildViewHolder(rv.getChildAt(i));
            if (!(vh instanceof VH)) continue;
            for (View sv : new View[]{((VH) vh).shortView, ((VH) vh).sharedShort, ((VH) vh).sharedLong}) {
                if (sv == null || sv == best) continue;
                if (sv instanceof ShortPlayerView && ((ShortPlayerView) sv).isWanted()) ((ShortPlayerView) sv).stop();
                else if (sv instanceof InlineVideoView && ((InlineVideoView) sv).isWanted()) ((InlineVideoView) sv).stop();
            }
        }
        // Settings > Media > Autoplay (Never / Wi-Fi only / Mobile data & Wi-Fi) অনুযায়ী; বন্ধ থাকলে কিছু নিজে চলে না
        if (best != null && auto) {
            if (best instanceof ShortPlayerView && !((ShortPlayerView) best).isWanted()) ((ShortPlayerView) best).play();
            else if (best instanceof InlineVideoView && !((InlineVideoView) best).isWanted()) ((InlineVideoView) best).play();
        }
    }

    @Override
    public void onViewRecycled(VH h) {
        if (h.shortView != null) h.shortView.stop();
        if (h.sharedShort != null) h.sharedShort.stop();
        if (h.sharedLong != null) h.sharedLong.stop();
        super.onViewRecycled(h);
    }

    /** ভিডিও কার্ডে ট্যাপ: ফুল-ব্ল্যাক-স্ক্রিনে এই ফিডের সব Short উপর থেকে নিচে, ট্যাপ করাটা থেকে শুরু */
    private void openViewer(View v, ShortStore.Info tapped) {
        ArrayList<String> ids = new ArrayList<>();
        int idx = 0;
        for (Post q : items) {
            if (q.hiddenByMe) continue;
            String k = PostImage.get(q.id);
            ShortStore.Info qi = (k != null && PostExtras.isShort(q.id)) ? ShortStore.byThumb(k) : null;
            if (qi == null) continue;
            if (qi == tapped) idx = ids.size();
            ids.add(qi.id);
        }
        AutoplayGuard.hold();   // ভিউয়ারে যাওয়ার মুহূর্তে ফিডের autoplay আর শুরু হবে না
        ShortPlayerView.stopAll();
        ShortViewerActivity.open(v.getContext(), ids, idx);
    }

    @Override
    public void onAttachedToRecyclerView(RecyclerView rv) {
        super.onAttachedToRecyclerView(rv);
        MusicPlayer.addListener(musicListener);
        rv.addOnScrollListener(musicScrollStop);
        rvRef = rv;
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(RecyclerView r, int s) { scheduleAutoplay(); }
        });
        rv.getViewTreeObserver().addOnScrollChangedListener(treeScroll);
    }

    @Override
    public void onDetachedFromRecyclerView(RecyclerView rv) {
        MusicPlayer.removeListener(musicListener);
        rv.removeOnScrollListener(musicScrollStop);
        try { rv.getViewTreeObserver().removeOnScrollChangedListener(treeScroll); } catch (Exception ignored) { }
        rv.removeCallbacks(autoRun);
        rvRef = null;
        super.onDetachedFromRecyclerView(rv);
    }

    @Override
    public void onBindViewHolder(VH h, int position, List<Object> payloads) {
        if (!payloads.isEmpty() && (payloads.contains("music") || payloads.contains("photo") || payloads.contains("join") || payloads.contains("ai"))) {
            Post pp = items.get(position);
            if (payloads.contains("ai")) { bindAi(h, pp); bindStrike(h, pp); }
            if (payloads.contains("join")) bindGroup(h, pp);
            if (payloads.contains("music") && h.music != null) {
                PostMusic.bindIcon(h.music, pp);
                if (PostExtras.isShort(pp.id)) h.music.setVisibility(View.GONE);   // শর্ট ভিডিওর সাউন্ড ভিডিওর উপরের বাটনেই
            }
            if (payloads.contains("photo")) { bindPhoto(h, pp, pp.hiddenByMe); BirthdayCards.apply(h.text, pp.id, pp.hiddenByMe); }
            return;
        }
        super.onBindViewHolder(h, position, payloads);
    }

    @Override
    public VH onCreateViewHolder(ViewGroup parent, int viewType) {
        return new VH(LayoutInflater.from(parent.getContext()).inflate(homeStyle ? R.layout.item_post_home : R.layout.item_post, parent, false));
    }

    @Override
    public void onBindViewHolder(VH h, int position) {
        final Post p = this.items.get(position);
        if (p.name == null || p.name.trim().isEmpty() || "null".equals(p.name)) {
            // author_name ফাঁকা (যেমন GIF পোস্ট): প্রোফাইল থেকে নাম এনে বসাই
            String cachedName = UserNames.cached(p.uid);
            if (cachedName != null) {
                p.name = cachedName;
            } else if (p.uid != null) {
                UserNames.fetch(p.uid, n -> {
                    if (n == null || n.isEmpty()) return;
                    p.name = n;
                    int at = items.indexOf(p);
                    if (at >= 0) notifyItemChanged(at);
                });
            }
        }
        h.name.setText(p.edited ? p.name + " · Edited" : p.name);
        final boolean isShare = p.sharedPostId != null;
        if (isShare) {
            final String who = p.name == null ? "" : p.name;
            final String orig = p.sharedName == null ? "someone" : p.sharedName;
            // "shared" ও "'s post" কালো নামের সাথে মিশে না যায়: গাঢ় ধূসর (নাইট মোডে হালকা ধূসর)
            int shDark = homeStyle ? col(h.name, R.color.h_text_sub) : 0xFF65676B;
            SpannableStringBuilder ss = new SpannableStringBuilder();
            ss.append(who);
            ss.setSpan(profileLink(p.uid, who), 0, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);          // যে শেয়ার করেছে: তার প্রোফাইল
            int a1 = ss.length();
            ss.append(" shared ");
            ss.setSpan(new StyleSpan(Typeface.NORMAL), a1, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new ForegroundColorSpan(shDark), a1, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int b1 = ss.length();
            ss.append(orig);
            ss.setSpan(new StyleSpan(Typeface.NORMAL), b1, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(profileLink(p.sharedUid, orig), b1, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);   // আসল পোস্টার: তার প্রোফাইল
            int c1 = ss.length();
            ss.append("'s post");
            ss.setSpan(new StyleSpan(Typeface.NORMAL), c1, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new ForegroundColorSpan(shDark), c1, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(postLink(p.sharedPostId), c1, ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);          // "post" লেখায় চাপলে আসল পোস্ট
            h.name.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            h.name.setHighlightColor(0);
            h.name.setText(ss);
        }

        // পোস্ট কার্ডে নাম ও ছবি ছোট, যাতে "— 😊 feeling happy." ডান পাশে একই লাইনে ধরে
        float dens = h.name.getResources().getDisplayMetrics().density;
        h.name.setTextSize(2, NAME_SP);
        if (h.avatar != null) {
            ViewGroup.LayoutParams alp = h.avatar.getLayoutParams();
            int want = Math.round(AVATAR_DP * dens);
            if (alp != null && (alp.width != want || alp.height != want)) {
                alp.width = want;
                alp.height = want;
                h.avatar.setLayoutParams(alp);
            }
        }

        // Feeling / Activity: নামের ডান পাশে, একই লাইনে (নিচে ভাঙবে না)
        h.name.setTypeface(h.nameTf);
        h.name.setTransformationMethod(h.nameTm);
        h.name.setMaxLines(h.nameMax);
        h.name.setEllipsize(h.nameEll);
        int extraNormal = homeStyle ? col(h.name, R.color.h_text_sub) : 0xFF65676B;
        int extraBold = homeStyle ? col(h.name, R.color.h_text) : 0xFF050505;
        CharSequence extra = isShare ? null : PostExtras.styled(p.id, extraNormal, extraBold);
        if (extra != null) {
            SpannableStringBuilder sb = new SpannableStringBuilder(h.name.getText());
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int st = sb.length();
            sb.append(extra);
            sb.setSpan(new RelativeSizeSpan(0.88f), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            h.name.setTypeface(Typeface.DEFAULT);
            // with/at যোগ হলে লাইন লম্বা হয়, তাই ৩ লাইন পর্যন্ত
            h.name.setMaxLines(3);
            h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            h.name.setText(sb);
        }

        // জন্মদিনের শুভেচ্ছা: Facebook-এর মতো "লেখক ▶ জন্মদিনের মানুষ"
        if (!isShare && BirthdayPosts.isWish(p.id)) bindWishHeader(h, p, extraNormal);

        String body = p.text == null ? "" : p.text;
        h.text.setText(collapsibleBody(h, p, body));
        h.text.setTextSize(2, isShare ? SHARE_TEXT_SP : sizeFor(body.length()));   // শেয়ার করা পোস্টের ক্যাপশন ছোট
        final boolean hideNum = ReactionPrefs.hideCount(p.uid);
        h.likes.setText(hideNum ? "" : String.valueOf(p.likes));
        bindReactIcons(h, p, hideNum);
        CharSequence t = DateUtils.getRelativeTimeSpanString(p.timestamp, System.currentTimeMillis(), 60000);
        if ("archived".equals(p.status)) {
            t = t + "  ·  Archived";
        } else if ("trashed".equals(p.status)) {
            t = t + "  ·  In trash";
        }
        if (pinnedPostId != null && !pinnedPostId.isEmpty() && pinnedPostId.equals(p.id)) {
            t = "\uD83D\uDCCC Pinned \u00B7 " + t;
        }
        h.time.setText(t);
        bindPrivacy(h, p.privacy);
        // নিজের পোস্ট কখনো Hide হয় না
        boolean hid = p.hiddenByMe && !p.isMine(SupabaseRest.uid());
        restoreFromHidden(h);   // আগে হিডেন কার্ড থাকলে সাধারণ ভিউ ফিরিয়ে আনি
        if (hid) {
            h.text.setText("");
        }
        h.text.setVisibility((isShare && !hid && body.isEmpty()) ? View.GONE : View.VISIBLE);
        if (h.sharedBox != null) {
            if (isShare && !hid) {
                GradientDrawable box = new GradientDrawable();
                box.setColor(homeStyle ? 0x14808080 : 0x14000000);
                box.setCornerRadius(24f);
                box.setStroke(2, homeStyle ? 0x66808080 : 0x33000000);
                h.sharedBox.setBackground(box);
                h.sharedName.setText(p.sharedName == null ? "" : p.sharedName);
                h.sharedText.setText(p.sharedText == null ? "" : p.sharedText);
                h.sharedBox.setVisibility(View.VISIBLE);
                // বক্সে চাপলে আসল পোস্ট; বক্সের ভেতরের নামে চাপলে আসল পোস্টারের প্রোফাইল
                h.sharedBox.setOnClickListener(v -> {
                    if (p.sharedPostId != null) PostViewActivity.open(v.getContext(), p.sharedPostId, false);
                    else ProfileActivity.open(v.getContext(), p.sharedUid, p.sharedName);
                });
                h.sharedName.setOnClickListener(v ->
                        ProfileActivity.open(v.getContext(), p.sharedUid, p.sharedName));
                bindSharedVideo(h, p);
            } else {
                h.sharedBox.setVisibility(View.GONE);
                if (h.sharedShort != null) { h.sharedShort.stop(); h.sharedShort.setVisibility(View.GONE); }
                if (h.sharedLong != null) { h.sharedLong.stop(); h.sharedLong.setVisibility(View.GONE); }
            }
        }
        styleBody(h, p, hid, homeStyle ? col(h.text, R.color.h_text) : 0xFF4A4A4F);
        if (!hid) {
            // লেখার ভেতরের #হ্যাশট্যাগ: ডাবল-ট্যাপ করলে Search খোলে
            HashtagLinker.apply(h.text, p.bgColor == 0 ? col(h.text, R.color.h_link) : 0);
        }
        bindVerified(h, p.uid);
        LevelBadge.bind(h.level, p.uid);
        bindFollow(h, p, hid);
        if (h.hashtags != null) {
            boolean showTags = !hid && p.hashtags != null && !p.hashtags.isEmpty();
            h.hashtags.setVisibility(showTags ? View.VISIBLE : View.GONE);
            if (showTags) {
                h.hashtags.setText(p.hashtags);
                HashtagLinker.apply(h.hashtags, 0);
            }
        }
        if (h.avatar instanceof ImageView) {
            AvatarLoader.load((ImageView) h.avatar, p.uid);
        }
        final String myUid = SupabaseRest.uid();
        if (!hid && myUid != null && !p.viewedByMe
                && "active".equals(p.status) && p.id != null && viewedNow.add(p.id)) {
            p.views++;
            p.viewedByMe = true;
            try {
                org.json.JSONObject row = new org.json.JSONObject()
                        .put("post_id", p.id)
                        .put("user_id", myUid);
                SupabaseRest.call("POST", "/rest/v1/post_views", row.toString(),
                        "resolution=ignore-duplicates,return=minimal", true, r -> { });
            } catch (Exception ignored) { }
        }
        if (h.music != null) {
            PostMusic.bindIcon(h.music, p);
            if (hid || PostExtras.isShort(p.id)) h.music.setVisibility(View.GONE);   // শর্ট ভিডিওর সাউন্ড ভিডিওর উপরের বাটনেই
        }
        bindPhoto(h, p, hid);
        BirthdayCards.apply(h.text, p.id, hid);   // জন্মদিনের শুভেচ্ছা কার্ড (কার্ড না থাকলে কিছুই বদলায় না)
        if (h.viewsBox != null) {
            h.viewsBox.setVisibility(hid ? View.GONE : View.VISIBLE);
            if (h.views != null) {
                h.views.setText(compact(p.views) + (p.views == 1 ? " view" : " views"));
            }
            h.viewsBox.setOnClickListener(v -> PostStatsSheet.show(v.getContext(), p.id, p.likes, p.comments, p.shares, PostStatsSheet.TAB_REACTIONS));
        }
        int vis = hid ? 8 : 0;
        h.like.setVisibility(vis);
        h.likes.setVisibility(vis);
        if (h.reactIcons != null && hid) h.reactIcons.setVisibility(View.GONE);
        // Who can comment = "Only me": পোস্ট থেকে কমেন্ট বক্স উঠে যায় (শুধু মালিক নিজে দেখে)
        final boolean commentsOff = "me".equals(p.commentPerm) && !p.isMine(myUid);
        int cvis = commentsOff ? 8 : vis;
        if (h.comment != null) {
            h.comment.setVisibility(cvis);
        }
        if (h.comments != null) {
            h.comments.setVisibility(cvis);
        }
        bindAi(h, p);
        bindStrike(h, p);
        // গ্রুপের Post Privacy = "Nobody can like, comment, share" হলে শুধু দেখা যাবে
        final boolean locked = p.isGroupPost() && GroupRules.viewOnly(p.groupId);
        if (p.isGroupPost() && !GroupRules.known(p.groupId)) {
            GroupRules.load(p.groupId, () -> { if (!items.isEmpty()) notifyDataSetChanged(); });
        }
        final View.OnClickListener lockedClick = v -> {
            Activity la = activityOf(v);
            if (la != null) TopToast.show(la, "Likes, comments and shares are turned off in this group");
        };
        View.OnClickListener doShare = v -> {
            if (locked) { lockedClick.onClick(v); return; }
            Activity act = activityOf(v);
            if (act != null) {
                PostOps.share(act, p);
            }
        };
        if (h.shares != null) {
            h.shares.setText(String.valueOf(p.shares));
            h.shares.setVisibility(vis);
            h.shares.setOnClickListener(doShare);
        }
        if (h.btnShare != null) {
            h.btnShare.setVisibility(vis);
            h.btnShare.setOnClickListener(doShare);
        }
        String react = p.likedByMe ? p.myReaction : null;
        if (p.likedByMe && react != null && !"like".equals(react)) {
            // Love / Check / Stop / Angry / Haha: নিজের আইকন ও রঙে
            h.like.setImageResource(ReactionKit.icon(h.like.getContext(), react));
            h.like.clearColorFilter();
        } else if (homeStyle && !p.likedByMe) {
            // লাইক দেওয়ার আগে: আউটলাইন থাম্ব — লাইটে ধূসর, ডার্কে সাদা
            h.like.setImageResource(R.drawable.ic_like_outline);
            h.like.setColorFilter(col(h.like, R.color.h_action));
        } else {
            // লাইক দেওয়ার পর: নীল ভরাট থাম্ব (ic_like), কোনো মোডেই রং বদলায় না
            h.like.setImageResource(R.drawable.ic_like);
            h.like.clearColorFilter();
        }
        h.like.setOnClickListener(v -> { if (locked) lockedClick.onClick(v); else actions.onLike(p); });
        float lockAlpha = locked ? 0.4f : 1f;
        h.like.setAlpha(lockAlpha);
        if (h.comment != null) h.comment.setAlpha(lockAlpha);
        if (h.btnShare != null) h.btnShare.setAlpha(lockAlpha);
        // Like বাটনে চেপে ধরলে রিঅ্যাকশন বার (Love, Check, Stop, Angry, Haha)
        if (!hid && !locked && myUid != null && p.id != null) {
            ReactionKit.attach(activityOf(h.like), h.like, p.id, p.uid, myUid, p.likedByMe, key -> {
                // সার্ভারের উত্তরের জন্য না থেকে সঙ্গে সঙ্গে আইকন ও সংখ্যা বদলাই
                if (!p.likedByMe) p.likes = p.likes + 1;
                p.likedByMe = true;
                p.myReaction = key;
                notifyDataSetChanged();
            });
        }
        if (h.hide != null) {
            // ✕ বাটন আর নেই: Hide/Unhide এখন শুধু ⋮ মেনুতে
            h.hide.setVisibility(View.GONE);
            h.hide.setOnClickListener(null);
        }
        if (h.menu != null) {
            // ⋮ মেনু একটু ছোট ও একদম ডানে
            ViewGroup.LayoutParams mlp = h.menu.getLayoutParams();
            if (mlp != null) {
                int ms = Math.round(MENU_DP * dens);
                mlp.width = ms;
                mlp.height = ms;
                if (mlp instanceof ViewGroup.MarginLayoutParams) {
                    ((ViewGroup.MarginLayoutParams) mlp).setMarginEnd(0);
                }
                h.menu.setLayoutParams(mlp);
            }
            if (h.menu instanceof ImageView) {
                int pd = Math.round(5 * dens);
                h.menu.setPadding(pd, pd, pd, pd);
            }
            h.menu.setOnClickListener(v -> actions.onMenu(p, v));
        }
        if (h.comment != null) {
            h.comment.setOnClickListener(v -> { if (locked) lockedClick.onClick(v); else actions.onComments(p); });
        }
        if (h.comments != null) {
            h.comments.setText(String.valueOf(p.comments));
            h.comments.setOnClickListener(v -> { if (locked) lockedClick.onClick(v); else actions.onComments(p); });
        }
        if (h.preview != null) {
            h.preview.bind(p, myUid, !hid && !commentsOff, locked,
                    () -> { if (locked) lockedClick.onClick(h.itemView); else actions.onComments(p); });
        }
        // গোল প্রোফাইল ছবি বা নামে ক্লিক করলে তার প্রোফাইল খুলবে
        View.OnClickListener openProfile = v ->
                ProfileActivity.open(v.getContext(), p.uid, p.name);
        bindGroup(h, p);
        h.name.setOnClickListener(openProfile);
        if (h.avatar != null) {
            h.avatar.setOnClickListener(openProfile);
        }
        // লেখায় চেপে ধরলে পুরো লেখা (status / ছবির ক্যাপশন / ভিডিওর ক্যাপশন) কপি + "Text Copied"
        TextCopy.attach(h.text, () -> p.text);
        if (h.sharedText != null) TextCopy.attach(h.sharedText, () -> p.sharedText);
        bindHiddenCard(h, p, hid);
        if (wishMode && !hid) applyWishStyle(h, p);
    }

    // ---------------- Hide করা পোস্টের "Post Hidden" কার্ড ----------------

    private final java.util.Map<String, String> hideReasons = new java.util.HashMap<>();   // postId -> বাছা কারণ

    /** হিডেন কার্ড থেকে সাধারণ ভিউ ফিরিয়ে আনে (রিসাইকেল/আনহাইড হলে) */
    private void restoreFromHidden(VH h) {
        if (h.hiddenCard == null || !h.hiddenActive) return;
        ViewGroup root = (ViewGroup) h.itemView;
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c == h.hiddenCard.root) continue;
            c.setVisibility(h.savedVis.get(i, View.VISIBLE));
        }
        h.hiddenCard.root.setVisibility(View.GONE);
        h.hiddenActive = false;
    }

    /** hid = true হলে পুরো কার্ডের সব অংশ লুকিয়ে শুধু "Post Hidden" ফিডব্যাক কার্ড দেখায় */
    private void bindHiddenCard(final VH h, final Post p, boolean hid) {
        if (h.hiddenCard == null || !hid) return;
        ViewGroup root = (ViewGroup) h.itemView;
        h.savedVis.clear();
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c == h.hiddenCard.root) continue;
            h.savedVis.put(i, c.getVisibility());
            c.setVisibility(View.GONE);
        }
        h.hiddenActive = true;
        if (h.shortView != null) h.shortView.stop();
        if (h.sharedShort != null) h.sharedShort.stop();
        if (h.sharedLong != null) h.sharedLong.stop();
        int bg = homeStyle ? col(h.itemView, R.color.h_bg) : 0xFFFFFFFF;
        int tx = homeStyle ? col(h.itemView, R.color.h_text) : 0xFF050505;
        int sub = homeStyle ? col(h.itemView, R.color.h_text_sub) : 0xFF65676B;
        h.hiddenCard.bind(p, hideReasons.get(p.id), tx, sub, bg, new HiddenPostCard.Host() {
            @Override public void onReason(String reason) {
                Activity a = activityOf(h.itemView);
                if (reason == null) {
                    hideReasons.remove(p.id);
                    if (a != null) TopToast.show(a, "Feedback selection cleared");
                } else {
                    hideReasons.put(p.id, reason);
                    // বাছা কারণ রিপোর্ট হিসেবে অ্যাডমিনের কাছে জমা হয়
                    ReportPostSheet.send(a, p, reason, "Feed (hidden post)", false);
                    if (a != null) TopToast.show(a, "Feedback saved: \"" + reason + "\"");
                }
                int pos = h.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos);
            }
            @Override public void onReport() {
                ReportPostSheet.show(activityOf(h.itemView), p);
            }
            @Override public void onUnhide() {
                Activity a = activityOf(h.itemView);
                if (a == null || !Net.check(a)) return;
                PostOps.sessionHidden.remove(p.id);
                p.hiddenByMe = false;
                hideReasons.remove(p.id);
                int pos = h.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos);
                PostOps.unhide(a, SupabaseRest.uid(), p.id);
                TopToast.show(a, "Post unhidden");
            }
            @Override public void onBlock() {
                final Activity a = activityOf(h.itemView);
                if (a == null || p.uid == null) return;
                final String nm = (p.name == null || p.name.trim().isEmpty()) ? "this person" : p.name;
                new android.app.AlertDialog.Builder(a, R.style.AppAlertDialog)
                        .setTitle("Block " + nm + "?")
                        .setMessage(nm + " will no longer be able to see things you post, tag you, or start a conversation with you.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Block", (dd, w) -> {
                            if (!Net.check(a)) return;
                            BlockManager.block(p.uid, p.name == null ? "" : p.name, null,
                                    new BlockManager.Result<Void>() {
                                        @Override public void onSuccess(Void data) {
                                            TopToast.show(a, nm + " has been blocked");
                                            PostOps.refreshHost(a);
                                        }
                                        @Override public void onError(String message) {
                                            TopToast.show(a, message == null ? "Could not block" : message);
                                        }
                                    });
                        }).show();
            }
        });
        h.hiddenCard.root.setVisibility(View.VISIBLE);
    }

    /** সংখ্যা লুকানো থাকলে ভিউজ-চোখের বাম পাশে শীর্ষ ≤৩ রিঅ্যাকশনের আইকন (নিজের পোস্টে মালিক সংখ্যাই দেখে, আইকন সারি নয়) */
    private void bindReactIcons(VH h, Post p, boolean hideNum) {
        if (h.reactIcons == null) return;
        h.reactIcons.removeAllViews();
        java.util.List<String> keys = hideNum ? ReactionPrefs.topIcons(p.id) : java.util.Collections.<String>emptyList();
        if (keys.isEmpty()) {
            h.reactIcons.setVisibility(View.GONE);
            return;
        }
        float d = h.reactIcons.getResources().getDisplayMetrics().density;
        int ring = Math.round(2 * d);
        for (int i = 0; i < keys.size(); i++) {
            // সাদা রিং-ঘেরা গোল আইকন, একটু ওভারল্যাপ করে (ডানেরটা উপরে)
            android.widget.FrameLayout cell = new android.widget.FrameLayout(h.reactIcons.getContext());
            GradientDrawable w = new GradientDrawable();
            w.setShape(GradientDrawable.OVAL);
            w.setColor(homeStyle ? col(h.reactIcons, R.color.h_bg) : 0xFFFFFFFF);   // রিং কার্ডের ব্যাকগ্রাউন্ডের সাথে মেলে
            cell.setBackground(w);
            cell.setPadding(ring, ring, ring, ring);
            ImageView iv = new ImageView(h.reactIcons.getContext());
            ReactionKit.setIcon(iv, keys.get(i));
            cell.addView(iv, new android.widget.FrameLayout.LayoutParams(Math.round(BAR_ICON_DP * d), Math.round(BAR_ICON_DP * d)));
            android.widget.LinearLayout.LayoutParams lp =
                    new android.widget.LinearLayout.LayoutParams(-2, -2);
            if (i > 0) lp.setMarginStart(-Math.round(7 * d));
            h.reactIcons.addView(cell, lp);
        }
        h.reactIcons.setVisibility(View.VISIBLE);
    }

    /** পোস্টে ছবি থাকলে লেখার নিচে দেখায়; শুধু ছবির পোস্টে ফাঁকা লেখা-ঘর লুকায় */
    private void bindPhoto(VH h, Post p, boolean hid) {
        if (h.photo == null) return;
        if (hid) {
            h.photo.setVisibility(View.GONE);
            if (h.shortView != null) { h.shortView.stop(); h.shortView.setVisibility(View.GONE); }
            if (h.sharedShort != null) { h.sharedShort.stop(); h.sharedShort.setVisibility(View.GONE); }
            if (h.sharedLong != null) { h.sharedLong.stop(); h.sharedLong.setVisibility(View.GONE); }
            return;
        }
        if (p.sharedPostId != null) bindSharedVideo(h, p);   // শেয়ার করা Short-এর ভিডিও তথ্য পরে এলেও আঁকে
        PostImage.bind(h.photo, p);
        // লং ভিডিও: থাম্বনেইলের উপর প্লে আইকন, ট্যাপে চালায় (রিসাইকেল হওয়া কার্ডে আইকন মুছি)
        if (android.os.Build.VERSION.SDK_INT >= 23) h.photo.setForeground(null);
        if (PostExtras.isVideo(p.id)) {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                android.graphics.drawable.LayerDrawable play = new android.graphics.drawable.LayerDrawable(
                        new android.graphics.drawable.Drawable[]{h.photo.getResources().getDrawable(android.R.drawable.ic_media_play)});
                play.setLayerGravity(0, android.view.Gravity.CENTER);
                h.photo.setForeground(play);
            }
            h.photo.setOnTouchListener(null);
            h.photo.setOnClickListener(v -> VideoPlayActivity.open(v.getContext(), p.id));
        }
        boolean has = PostImage.get(p.id) != null;
        // "uploaded a short" পোস্ট: ছবির জায়গায় অটো-প্লে ভিডিও কার্ড (ট্যাপে ফুল-স্ক্রিন, ডানে-নিচে মিউট)
        if (h.shortView != null) {
            ShortStore.Info si = null;
            String key = PostImage.get(p.id);
            if (key != null && PostExtras.isShort(p.id)) {
                si = ShortStore.byThumb(key);
                if (si == null) {
                    ShortStore.request(key, () -> {
                        if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "photo");
                    });
                }
            }
            if (si != null) {
                final ShortStore.Info fsi = si;
                h.photo.setVisibility(View.GONE);
                h.shortView.setVisibility(View.VISIBLE);
                h.shortView.bind(fsi);
                h.shortView.setOnClickListener(v -> openViewer(v, fsi));
                scheduleAutoplay();
            } else {
                h.shortView.stop();
                h.shortView.setVisibility(View.GONE);
            }
        }
        boolean noText = p.text == null || p.text.trim().isEmpty();
        if (has && noText && p.sharedPostId == null) h.text.setVisibility(View.GONE);
        // ছবিসহ পোস্টে লেখা ছোট (ফেসবুকের মতো); ছবি ছাড়া পোস্টে আগের মতো বড়
        if (p.sharedPostId == null) {
            if (has) {
                h.text.setTextSize(2, PHOTO_TEXT_SP);
            } else {
                h.text.setTextSize(2, sizeFor(noText ? 0 : p.text.length()));
            }
        }
    }

    /** শেয়ার করা পোস্টটা যদি Short ভিডিও হয়: বক্সের ভেতরেই ভিডিও প্লে হয় (ফেসবুকের শেয়ার করা ভিডিওর মতো) */
    private void bindSharedVideo(VH h, Post p) {
        if (h.sharedShort == null) return;
        final String origId = p.sharedPostId;
        ShortStore.Info si = null;
        String key = PostImage.get(origId);
        if (key == null && !PostImage.known(origId)) {
            // আসল পোস্টের ছবি/থাম্বের খবর এখনো আসেনি — এনে আবার আঁকি
            Post stub = new Post();
            stub.id = origId;
            PostImage.prefetch(java.util.Collections.singletonList(stub), () -> {
                if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "photo");
            });
        }
        if (key != null && PostExtras.isShort(origId)) {
            si = ShortStore.byThumb(key);
            if (si == null) {
                ShortStore.request(key, () -> {
                    if (!items.isEmpty()) notifyItemRangeChanged(0, items.size(), "photo");
                });
            }
        }
        // লং ভিডিও: থাম্বনেইল কার্ড + প্লে আইকন, ট্যাপে চলে (ফিডের লং ভিডিওর মতোই)
        if (h.sharedLong != null) {
            if (si == null && key != null && PostExtras.isVideo(origId)) {
                h.sharedLong.bind(origId);
                h.sharedLong.setVisibility(View.VISIBLE);
                scheduleAutoplay();
            } else {
                h.sharedLong.stop();
                h.sharedLong.setVisibility(View.GONE);
            }
        }
        if (si != null) {
            final ShortStore.Info fsi = si;
            h.sharedShort.setVisibility(View.VISIBLE);
            h.sharedShort.bind(fsi);
            h.sharedShort.setOnClickListener(v -> {
                ShortPlayerView.stopAll();
                ArrayList<String> one = new ArrayList<>();
                one.add(fsi.id);
                ShortViewerActivity.open(v.getContext(), one, 0);
            });
            scheduleAutoplay();
        } else {
            h.sharedShort.stop();
            h.sharedShort.setVisibility(View.GONE);
        }
    }

    /** পোস্টের নামের নিচে প্রাইভেসি আইকন: Only me = তালা, Public = গ্লোব, Friends = বন্ধু */
    private void bindPrivacy(VH h, String privacy) {
        if (h.privacy == null) {
            return;
        }
        String[] names;
        if ("me".equals(privacy)) {
            names = new String[]{"ic_privacy_lock", "ic_lock"};
        } else if ("friends".equals(privacy)) {
            names = new String[]{"ic_privacy_friends", "ic_people"};
        } else {
            names = new String[]{"ic_privacy_public", "ic_globe"};
        }
        int id = 0;
        for (String n : names) {
            id = h.privacy.getResources().getIdentifier(n, "drawable", h.privacy.getContext().getPackageName());
            if (id != 0) {
                break;
            }
        }
        if (id == 0) {
            // তালার আইকন ফাইল এখনো না থাকলে ইমোজি
            h.privacy.setVisibility(View.GONE);
            if ("me".equals(privacy)) {
                h.time.append("  \uD83D\uDD12");
            }
            return;
        }
        h.privacy.setVisibility(View.VISIBLE);
        h.privacy.setImageResource(id);
        h.privacy.setColorFilter(homeStyle ? col(h.privacy, R.color.h_text_sub) : 0xFFA0A0A0);
    }

    private static Activity activityOf(View v) {
        Context c = v.getContext();
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    /** রঙিন পোস্ট হলে লেখার রং + ব্যাকগ্রাউন্ড বক্স, নইলে সাধারণ লেখা */
    private static void styleBody(VH h, Post p, boolean plain, int plainColor) {
        TextView t = h.text;
        if (!plain && p.bgColor != 0) {
            GradientDrawable g = new GradientDrawable();
            g.setColor(p.bgColor);
            g.setCornerRadius(t.getResources().getDisplayMetrics().density * 22f);
            t.setBackground(g);
            int pd = Math.round(t.getResources().getDisplayMetrics().density * 16f);
            t.setPadding(pd, pd, pd, pd);
            t.setTextColor(p.textColor != 0 ? p.textColor : 0xFFFFFFFF);
        } else {
            t.setBackground(null);
            t.setPadding(0, 0, 0, 0);
            t.setTextColor(plainColor);
        }
    }

    /** 1200 -> 1.2K, 2000 -> 2K */
    static String compact(int n) {
        if (n < 1000) {
            return String.valueOf(n);
        }
        if (n < 10000) {
            String s = String.format(Locale.US, "%.1f", n / 1000f);
            return (s.endsWith(".0") ? s.substring(0, s.length() - 2) : s) + "K";
        }
        return (n / 1000) + "K";
    }

    /** লেখা যত ছোট, অক্ষর তত বড় (নতুন পোস্ট স্ক্রিন ও ফিড দুই জায়গায় একই) */
    /**
     * শুভেচ্ছা-কার্ডের নিচের অংশ Facebook-এর মতো: শুধু Like · Comment · Message আইকন (সংখ্যা/ভিউজ/কমেন্ট বক্স নেই),
     * নিচে সরু ১dp লাইন, প্রাইভেসি Friends আইকন; ⋮ মেনু: শুভেচ্ছা-লেখক = Edit + Delete
     */
    private void applyWishStyle(final VH h, final Post p) {
        final View v = h.itemView;
        float dens = v.getResources().getDisplayMetrics().density;
        final String me = SupabaseRest.uid();
        final String to = BirthdayPosts.recipient(p.id);

        if (h.likes != null) h.likes.setVisibility(View.GONE);
        if (h.comments != null) h.comments.setVisibility(View.GONE);
        if (h.shares != null) h.shares.setVisibility(View.GONE);
        if (h.viewsBox != null) h.viewsBox.setVisibility(View.GONE);
        if (h.reactIcons != null) h.reactIcons.setVisibility(View.GONE);
        if (h.preview != null) h.preview.root.setVisibility(View.GONE);      // "Write a comment…" বক্স ও প্রোফাইল আইকন
        if (h.music != null) h.music.setVisibility(View.GONE);

        // Share আইকনের জায়গায় Message (Messenger-স্টাইল)
        if (h.btnShare instanceof ImageView) {
            ImageView ms = (ImageView) h.btnShare;
            ms.setVisibility(View.VISIBLE);
            ms.setImageResource(R.drawable.ic_wish_messenger);
            ms.setColorFilter(col(ms, R.color.h_action));
            ms.setAlpha(1f);
            ViewGroup.LayoutParams lp = ms.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) ((ViewGroup.MarginLayoutParams) lp).setMarginStart(Math.round(24 * dens));
            ms.setOnClickListener(x -> {
                // আমি প্রেরক হলে যাকে শুভেচ্ছা দিয়েছি তার সাথে, নইলে প্রেরকের সাথে চ্যাট
                boolean mine = me != null && me.equals(p.uid);
                String uid = mine ? to : p.uid;
                String nm = mine ? UserNames.cached(to) : p.name;
                if (uid != null) FamilyChatOpen.open(x.getContext(), uid, nm == null ? "" : nm);
            });
        }
        if (h.comment instanceof ImageView) {
            ViewGroup.LayoutParams lp = h.comment.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) ((ViewGroup.MarginLayoutParams) lp).setMarginStart(Math.round(24 * dens));
        }

        // মোটা ৬dp ডিভাইডার → সরু ১dp লাইন
        if (v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 0) {
            ViewGroup root = (ViewGroup) v;
            View last = root.getChildAt(root.getChildCount() - 1);
            if (!(last instanceof ViewGroup)) {
                ViewGroup.LayoutParams lp = last.getLayoutParams();
                if (lp != null) {
                    lp.height = Math.max(1, Math.round(dens));
                    if (lp instanceof ViewGroup.MarginLayoutParams) ((ViewGroup.MarginLayoutParams) lp).topMargin = Math.round(4 * dens);
                    last.setLayoutParams(lp);
                }
            }
        }

        bindPrivacy(h, "friends");     // Public (গ্লোব) নয়, Friends = Followers

        // ⋮ মেনু
        if (h.menu != null) {
            h.menu.setOnClickListener(x -> {
                final Activity a = activityOf(x);
                boolean sender = me != null && me.equals(p.uid);
                // শুভেচ্ছা লেখকের নিজের পোস্ট: সে-ই Edit/Delete করে; অন্য কেউ (প্রাপকসহ) সাধারণ ⋮ মেনু পায়
                if (a == null || !sender) { actions.onMenu(p, x); return; }
                android.widget.PopupMenu pm = new android.widget.PopupMenu(a, x);
                pm.getMenu().add(0, 1, 0, "Edit");
                pm.getMenu().add(0, 2, 1, "Delete");
                pm.setOnMenuItemClickListener(it -> {
                    if (it.getItemId() == 1) PostOps.editPost(a, p);
                    else PostOps.confirmDelete(a, p);
                    return true;
                });
                pm.show();
            });
        }
    }

    /** নামে চাপলে সেই ইউজারের প্রোফাইল (আন্ডারলাইন/রং বদলায় না) */
    private static android.text.style.ClickableSpan profileLink(final String uid, final String name) {
        return new android.text.style.ClickableSpan() {
            @Override public void onClick(View w) { if (uid != null) ProfileActivity.open(w.getContext(), uid, name); }
            @Override public void updateDrawState(android.text.TextPaint ds) { ds.setUnderlineText(false); }
        };
    }

    /** "…'s post" লেখায় চাপলে আসল (শেয়ার করা) পোস্ট খোলে */
    private static android.text.style.ClickableSpan postLink(final String postId) {
        return new android.text.style.ClickableSpan() {
            @Override public void onClick(View w) { if (postId != null) PostViewActivity.open(w.getContext(), postId, false); }
            @Override public void updateDrawState(android.text.TextPaint ds) { ds.setUnderlineText(false); }
        };
    }

    /** শুভেচ্ছা-পোস্টের নাম-লাইন: "Sabit Hassan ▶ MD Al Amin" (লেখক ও প্রাপক বোল্ড, মাঝে ছোট ধূসর ত্রিভুজ) */
    private void bindWishHeader(final VH h, final Post p, int arrowColor) {
        final String to = BirthdayPosts.recipient(p.id);
        if (to == null || to.equals(p.uid)) return;          // প্রাপক অজানা, বা নিজের জন্মদিনে নিজেই লিখেছে
        String toName = UserNames.cached(to);
        if (toName == null) {
            UserNames.fetch(to, n -> {
                if (n == null || n.isEmpty()) return;
                int at = items.indexOf(p);
                if (at >= 0) notifyItemChanged(at);
            });
            return;
        }
        final String who = p.name == null ? "" : p.name;
        final String toNameF = toName;
        SpannableStringBuilder sb = new SpannableStringBuilder(who);
        sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(profileLink(p.uid, who), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);   // শুভেচ্ছা দাতার প্রোফাইল
        int a = sb.length();
        sb.append(" \u25B6\uFE0E ");                            // FE0E: ইমোজি নয়, সাধারণ ত্রিভুজ
        sb.setSpan(new android.text.style.ForegroundColorSpan(arrowColor), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(0.8f), a, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int b = sb.length();
        sb.append(toName);
        sb.setSpan(new StyleSpan(Typeface.BOLD), b, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(profileLink(to, toNameF), b, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);   // যাকে শুভেচ্ছা তার প্রোফাইল
        h.name.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
        h.name.setHighlightColor(0);
        h.name.setTypeface(Typeface.DEFAULT);
        h.name.setMaxLines(2);
        h.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        h.name.setText(sb);
    }

    static float sizeFor(int len) {
        if (len <= 50) {
            return 34.0f;
        }
        if (len <= 120) {
            return 26.0f;
        }
        if (len <= 220) {
            return 21.0f;
        }
        return 17.0f;
    }

    @Override
    public int getItemCount() {
        return this.items.size();
    }

    public static class VH extends RecyclerView.ViewHolder {
        View avatar;
        View comment;
        TextView comments;
        CommentPreview preview;   // সর্বশেষ কমেন্ট + কমেন্ট বক্স (কার্ডের নিচে)
        View hide;
        HiddenPostCard hiddenCard;                       // Hide করা পোস্টের ফিডব্যাক কার্ড
        boolean hiddenActive;
        final android.util.SparseIntArray savedVis = new android.util.SparseIntArray();
        ImageView like;
        TextView likes;
        android.widget.LinearLayout reactIcons;   // ভিউজ-চোখের বাম পাশে শীর্ষ রিঅ্যাকশনের আইকন (সংখ্যা লুকানো থাকলে)
        View menu;
        ImageView privacy;
        ImageView verified;
        TextView level;        // Weekly challenge level pill (Home style only)
        TextView followBtn;    // Home ফিডে নামের পাশে ". Follow" (যাকে ফলো করি না তার পোস্টে)
        View sharedBox;
        TextView sharedName;
        TextView sharedText;
        TextView shares;
        View btnShare;
        TextView hashtags;
        View viewsBox;
        ImageView music;       // কার্ডের ডানে-নিচের গান চালু/বন্ধ আইকন
        TextView groupTv;      // গ্রুপ পোস্ট: নামের উপরে গ্রুপের নাম
        TextView roleTv;       // গ্রুপ পোস্ট: নামের পাশে Admin / Moderator / Member
        TextView joinTv;       // গ্রুপ পোস্ট: গ্রুপ-নামের পাশে Join / Requested
        ImageView photo;       // পোস্টের ছবি (লেখার নিচে)
        ImageView aiBadge;     // ৩-ডটের বামে ছোট A.i আইকন (AI label দেওয়া পোস্টে)
        TextView strikeBadge;  // ৩-ডটের বামে লাল "Strike" ব্যাজ (Community Standards strike পড়া পোস্টে)
        ShortPlayerView shortView;   // "uploaded a short" পোস্টের ভিডিও কার্ড
        InlineVideoView sharedLong;  // শেয়ার করা লং ভিডিও (Autoplay সেটিং অনুযায়ী চলে)
        ShortPlayerView sharedShort; // শেয়ার করা বক্সের ভেতরের ভিডিও (শেয়ার করা Short সরাসরি চলে)
        TextView views;
        TextView name;
        Typeface nameTf;
        android.text.method.TransformationMethod nameTm;
        int nameMax;
        android.text.TextUtils.TruncateAt nameEll;
        TextView text;
        TextView time;

        VH(View v) {
            super(v);
            this.name = (TextView) v.findViewById(R.id.tvName);
            this.nameTf = this.name.getTypeface();
            this.nameTm = this.name.getTransformationMethod();
            this.nameMax = this.name.getMaxLines();
            this.nameEll = this.name.getEllipsize();
            this.time = (TextView) v.findViewById(R.id.tvTime);
            buildGroupViews(this);
            this.text = (TextView) v.findViewById(R.id.tvText);
            this.likes = (TextView) v.findViewById(R.id.tvLikes);
            this.like = (ImageView) v.findViewById(R.id.btnLike);
            this.avatar = opt(v, "imgAvatar");
            this.privacy = (ImageView) opt(v, "imgPrivacy");
            this.verified = (ImageView) opt(v, "imgVerified");
            this.level = (TextView) opt(v, "tvLevel");
            this.followBtn = (TextView) opt(v, "btnFollowInline");
            this.sharedBox = opt(v, "sharedBox");
            this.sharedName = (TextView) opt(v, "tvSharedName");
            this.sharedText = (TextView) opt(v, "tvSharedText");
            this.shares = (TextView) opt(v, "tvShares");
            this.btnShare = opt(v, "btnShare");
            this.hashtags = (TextView) opt(v, "tvHashtags");
            this.viewsBox = opt(v, "viewsBox");
            this.views = (TextView) opt(v, "tvViews");
            // সংখ্যা লুকানো থাকলে শীর্ষ রিঅ্যাকশনের আইকন: ভিউজ (চোখ) আইকনের ঠিক বাম পাশে, কোডেই বসানো হয়
            if (this.viewsBox != null && this.viewsBox.getParent() instanceof android.widget.LinearLayout) {
                android.widget.LinearLayout vrow = (android.widget.LinearLayout) this.viewsBox.getParent();
                android.widget.LinearLayout ri = new android.widget.LinearLayout(v.getContext());
                ri.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                ri.setGravity(android.view.Gravity.CENTER_VERTICAL);
                ri.setVisibility(View.GONE);
                android.widget.LinearLayout.LayoutParams rlp =
                        new android.widget.LinearLayout.LayoutParams(-2, -2);
                rlp.setMarginEnd(Math.round(10 * v.getResources().getDisplayMetrics().density));
                vrow.addView(ri, vrow.indexOfChild(this.viewsBox), rlp);
                this.reactIcons = ri;
            }
            // গানের আইকন: ভিউ-সংখ্যার ডান পাশে (সবার ডানে-নিচে) কোডেই বসানো হয়
            if (this.viewsBox != null && this.viewsBox.getParent() instanceof android.widget.LinearLayout) {
                android.widget.LinearLayout row = (android.widget.LinearLayout) this.viewsBox.getParent();
                float d = v.getResources().getDisplayMetrics().density;
                ImageView mi = new ImageView(v.getContext());
                android.widget.LinearLayout.LayoutParams lp =
                        new android.widget.LinearLayout.LayoutParams(Math.round(34 * d), Math.round(34 * d));
                lp.setMarginStart(Math.round(10 * d));
                mi.setLayoutParams(lp);
                int pad = Math.round(5 * d);
                mi.setPadding(pad, pad, pad, pad);
                mi.setVisibility(View.GONE);
                row.addView(mi);
                this.music = mi;
            }
            // ছবি-ভিউ: লেখার ঠিক নিচে, কোডেই বসানো হয়
            if (this.text.getParent() instanceof android.widget.LinearLayout) {
                android.widget.LinearLayout col = (android.widget.LinearLayout) this.text.getParent();
                float d2 = v.getResources().getDisplayMetrics().density;
                ImageView pi = new SquareImageView(v.getContext());   // ফিডে সবসময় ১:১
                pi.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pi.setVisibility(View.GONE);
                android.widget.LinearLayout.LayoutParams plp =
                        new android.widget.LinearLayout.LayoutParams(-1, -2);
                plp.topMargin = Math.round(8 * d2);
                col.addView(pi, col.indexOfChild(this.text) + 1, plp);
                this.photo = pi;
                ShortPlayerView sv = new ShortPlayerView(v.getContext(), false);   // ১:১ ভিডিও কার্ড
                sv.setVisibility(View.GONE);
                android.widget.LinearLayout.LayoutParams slp =
                        new android.widget.LinearLayout.LayoutParams(-1, -2);
                slp.topMargin = Math.round(8 * d2);
                col.addView(sv, col.indexOfChild(pi) + 1, slp);
                this.shortView = sv;
            }
            if (this.sharedBox instanceof android.widget.LinearLayout) {
                float d3 = v.getResources().getDisplayMetrics().density;
                ShortPlayerView ss = new ShortPlayerView(v.getContext(), false);   // শেয়ার করা ভিডিও, ফেসবুকের মতো বক্সের ভেতরেই
                ss.setVisibility(View.GONE);
                android.widget.LinearLayout.LayoutParams sslp =
                        new android.widget.LinearLayout.LayoutParams(-1, -2);
                sslp.topMargin = Math.round(8 * d3);
                ((android.widget.LinearLayout) this.sharedBox).addView(ss, sslp);
                this.sharedShort = ss;
                InlineVideoView vt = new InlineVideoView(v.getContext());
                vt.setVisibility(View.GONE);
                android.widget.LinearLayout.LayoutParams vlp =
                        new android.widget.LinearLayout.LayoutParams(-1, Math.round(220 * d3));
                vlp.topMargin = Math.round(8 * d3);
                ((android.widget.LinearLayout) this.sharedBox).addView(vt, vlp);
                this.sharedLong = vt;
            }
            this.hide = opt(v, "btnHide");
            this.menu = opt(v, "btnMenu");
            if (this.menu != null && this.menu.getParent() instanceof android.widget.LinearLayout) {
                android.widget.LinearLayout bar = (android.widget.LinearLayout) this.menu.getParent();
                float dd = v.getResources().getDisplayMetrics().density;
                ImageView ai = new ImageView(v.getContext());
                ai.setImageResource(R.drawable.ic_ai_label);
                ai.setColorFilter(0xFF65676B);
                ai.setContentDescription("AI generated");
                ai.setVisibility(View.GONE);
                android.widget.LinearLayout.LayoutParams alp =
                        new android.widget.LinearLayout.LayoutParams(Math.round(22 * dd), Math.round(22 * dd));
                alp.gravity = android.view.Gravity.TOP;
                alp.topMargin = Math.round(9 * dd);
                alp.setMarginEnd(Math.round(2 * dd));
                bar.addView(ai, bar.indexOfChild(this.menu), alp);
                this.aiBadge = ai;

                TextView sb = new TextView(v.getContext());
                sb.setText("Strike");
                sb.setTextSize(10.5f);
                sb.setTypeface(null, android.graphics.Typeface.BOLD);
                sb.setTextColor(0xFFFFFFFF);
                sb.setPadding(Math.round(7 * dd), Math.round(2 * dd), Math.round(7 * dd), Math.round(2 * dd));
                android.graphics.drawable.GradientDrawable sbg = new android.graphics.drawable.GradientDrawable();
                sbg.setColor(0xFFE41E3F);
                sbg.setCornerRadius(Math.round(10 * dd));
                sb.setBackground(sbg);
                sb.setVisibility(View.GONE);
                android.widget.LinearLayout.LayoutParams slp2 =
                        new android.widget.LinearLayout.LayoutParams(-2, -2);
                slp2.gravity = android.view.Gravity.TOP;
                slp2.topMargin = Math.round(11 * dd);
                slp2.setMarginEnd(Math.round(4 * dd));
                bar.addView(sb, bar.indexOfChild(ai), slp2);
                this.strikeBadge = sb;
            }
            this.comment = opt(v, "btnComment");
            this.comments = (TextView) opt(v, "tvComments");
            // সর্বশেষ কমেন্ট + কমেন্ট বক্স: লাইক/কমেন্ট সারির নিচে, শেষের ডিভাইডারের আগে
            if (v instanceof android.view.ViewGroup && v instanceof android.widget.LinearLayout) {
                android.widget.LinearLayout rootLl = (android.widget.LinearLayout) v;
                CommentPreview cp = new CommentPreview(v.getContext());
                int at = rootLl.getChildCount();
                if (at > 0 && !(rootLl.getChildAt(at - 1) instanceof android.view.ViewGroup)) at--;   // শেষের ডিভাইডার View
                rootLl.addView(cp.root, at, new android.widget.LinearLayout.LayoutParams(-1, -2));
                this.preview = cp;
            }
            // Hide-কার্ড: সবার উপরে বসে, সাধারণত লুকানো
            if (v instanceof android.widget.LinearLayout) {
                this.hiddenCard = new HiddenPostCard(v.getContext());
                ((android.widget.LinearLayout) v).addView(this.hiddenCard.root, 0,
                        new android.widget.LinearLayout.LayoutParams(-1, -2));
            }
            styleActionBar();
        }

        /** নিচের সারি: সব আইকন একই (ছোট) সাইজ, সংখ্যা/ভিউজ লেখা একই সাইজে হালকা বোল্ড, ভিউজ এক লাইনেই */
        private void styleActionBar() {
            float d = itemView.getResources().getDisplayMetrics().density;
            int px = Math.round(BAR_ICON_DP * d);
            resizeIcon(this.like, px);
            resizeIcon(this.comment, px);
            resizeIcon(this.btnShare, px);
            resizeIcon(this.viewsBox, px);   // ভিউজের চোখ আইকন
            TextView[] ts = {this.likes, this.comments, this.shares, this.views};
            for (TextView t : ts) {
                if (t == null) continue;
                t.setTextSize(2, BAR_TEXT_SP);
                t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            }
            if (this.views != null) {
                this.views.setSingleLine(true);          // "3 views" নিচের লাইনে ভাঙবে না
                this.views.setEllipsize(null);
            }
            if (this.viewsBox != null) {
                ViewGroup.LayoutParams lp = this.viewsBox.getLayoutParams();
                if (lp != null) {
                    lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    if (lp instanceof android.widget.LinearLayout.LayoutParams) {
                        ((android.widget.LinearLayout.LayoutParams) lp).weight = 0f;
                    }
                    this.viewsBox.setLayoutParams(lp);
                }
            }
        }

        /** v নিজে ImageView হলে নিজেকে, নইলে ভেতরের প্রথম ImageView-কে px × px করে */
        private static void resizeIcon(View v, int px) {
            ImageView iv = findImage(v);
            if (iv == null) return;
            ViewGroup.LayoutParams lp = iv.getLayoutParams();
            if (lp == null) return;
            lp.width = px;
            lp.height = px;
            iv.setLayoutParams(lp);
        }

        private static ImageView findImage(View v) {
            if (v instanceof ImageView) return (ImageView) v;
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    ImageView r = findImage(g.getChildAt(i));
                    if (r != null) return r;
                }
            }
            return null;
        }

        /** হালকা বোল্ড (medium ওজন, ফেসবুকের মতো); পুরোনো ফোনে সাধারণ bold-এ নামে না, সাধারণই থাকে */
        private static void medium(TextView t) {
            if (t == null) return;
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        @SuppressWarnings("unchecked")
        private static <T extends View> T opt(View root, String name) {
            int id = root.getResources().getIdentifier(name, "id", root.getContext().getPackageName());
            if (id == 0) {
                return null;
            }
            return (T) root.findViewById(id);
        }
    }
}

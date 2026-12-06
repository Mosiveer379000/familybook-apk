package com.familybook.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;


import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NotificationAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface OnItemClick { void onClick(NotificationGroup group); }
    public interface OnDelete { void onDelete(NotificationGroup group); }

    public interface OnSeeMore { void onSeeMore(); }

    /** rows-এ এটা থাকলে "See previous notifications" বাটন দেখায় */
    public static final Object SEE_MORE = new Object();

    private static final int HEADER = 0, ITEM = 1, SEE_MORE_TYPE = 2;
    private OnSeeMore seeMoreListener;

    public void setOnSeeMore(OnSeeMore l) { seeMoreListener = l; }

    private final List<Object> rows = new ArrayList<>(); // String = header, NotificationGroup = item
    private final OnItemClick listener;
    private final Map<String, String> names = new HashMap<>();
    private final Set<String> requested = new HashSet<>();

    private OnDelete deleteListener;

    public NotificationAdapter(OnItemClick listener) { this.listener = listener; }

    public void setOnDelete(OnDelete l) { deleteListener = l; }

    /** ডিলিট করা নোটিফিকেশন তালিকা থেকে সাথে সাথে সরাও */
    public void removeGroup(NotificationGroup g) {
        int i = rows.indexOf(g);
        if (i < 0) return;
        rows.remove(i);
        notifyDataSetChanged();
    }

    public void setRows(List<Object> newRows) {
        rows.clear();
        rows.addAll(newRows);
        notifyDataSetChanged();
    }

    /** আগে থেকে জানা নাম বসায় (জন্মদিনের সারির জন্য — আলাদা নেট কল লাগে না) */
    public void putName(String uid, String name) {
        if (uid != null && name != null) names.put(uid, name);
    }

    /** প্রোফাইল খোলার সময় নাম লাগে */
    public String nameOf(String uid) {
        String n = uid == null ? null : names.get(uid);
        return n == null ? "" : n;
    }

    @Override public int getItemViewType(int position) {
        Object r = rows.get(position);
        if (r == SEE_MORE) return SEE_MORE_TYPE;
        return r instanceof String ? HEADER : ITEM;
    }

    @NonNull @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        LayoutInflater inf = LayoutInflater.from(parent.getContext());
        if (type == HEADER) return new HeaderVH(inf.inflate(R.layout.item_notification_header, parent, false));
        if (type == SEE_MORE_TYPE) return new SeeMoreVH(inf.inflate(R.layout.item_notification_see_more, parent, false));
        return new ItemVH(inf.inflate(R.layout.item_notification, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int position) {
        Object row = rows.get(position);
        if (h instanceof HeaderVH) {
            ((HeaderVH) h).title.setText((String) row);
            return;
        }
        if (h instanceof SeeMoreVH) {
            TextView b = ((SeeMoreVH) h).btn;
            Context bc = b.getContext();
            // নীল বাটন, সাদা বোল্ড লেখা
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(bc, 8));
            bg.setColor(androidx.core.content.ContextCompat.getColor(bc, R.color.n_accent));
            b.setBackground(bg);
            b.setTextColor(Color.WHITE);
            b.setTypeface(null, Typeface.BOLD);
            b.setOnClickListener(v -> { if (seeMoreListener != null) seeMoreListener.onSeeMore(); });
            return;
        }
        NotificationGroup g = (NotificationGroup) row;
        NotificationItem n = g.latest;
        ItemVH vh = (ItemVH) h;
        Context c = vh.itemView.getContext();

        // প্রোফাইল ছবি (সবচেয়ে নতুন যে করেছে তার)
        if ("warning".equalsIgnoreCase(n.type)) {
            showAppIcon(vh.avatar);   // সিস্টেম ওয়ার্নিং: কোনো ইউজার নেই, অ্যাপের আইকন
        } else {
            loadAvatar(g.actors.isEmpty() ? null : g.actors.get(0),
                    n.type != null && n.type.toLowerCase().startsWith("group") ? n.groupId : null, vh.avatar);
        }

        // প্রোফাইল ছবির চারপাশে কোনো নীল বর্ডার/রিং নেই
        vh.avatar.setForeground(null);

        // ছোট ব্যাজ (like / comment ...)
        styleBadge(c, vh.badge, n.type);
        // Short-এ লাইক / রিঅ্যাকশন / কমেন্ট, ও নিজের Short-এর খবর: Shorts ব্যাজ
        String bt = n.type == null ? "" : n.type.toLowerCase();
        if (bt.equals("short_uploaded") || bt.equals("short_views")
                || ("video".equals(n.message) && (NotificationHelper.isReaction(bt) || bt.equals("comment")))) {
            vh.badge.setShadowLayer(0f, 0f, 0f, 0);
            vh.badge.setText("");
            vh.badge.setBackgroundResource(R.drawable.notify_shorts);
        }
        // জন্মদিনের শুভেচ্ছা-পোস্টের রিঅ্যাকশন / কমেন্ট / রিপ্লাই: প্রোফাইল ছবিতে জন্মদিনের আইকন (🎂)
        if (n.postId != null && BirthdayPosts.isWish(n.postId) && !bt.startsWith("birthday_")) {
            vh.badge.setShadowLayer(0f, 0f, 0f, 0);
            vh.badge.setText("");
            vh.badge.setBackgroundResource(R.drawable.notify_birthday);
        }

        // লেখা: নাম বোল্ড
        vh.msg.setText(buildText(c, g));

        long ms = n.timestamp > 0 ? n.timestamp : System.currentTimeMillis();
        vh.time.setText(relTime(c, ms));
        // সময় সবসময় ধূসর (n_sub), ডানের নীল বিন্দু নেই
        vh.time.setTextColor(androidx.core.content.ContextCompat.getColor(c, R.color.n_sub));
        vh.dot.setVisibility(View.GONE);

        vh.itemView.setBackgroundColor(g.read ? 0x00000000 : androidx.core.content.ContextCompat.getColor(c, R.color.n_unread_bg));
        vh.itemView.setOnClickListener(v -> { if (listener != null) listener.onClick(g); });

        // ছোট 3-dot: Delete (ডার্ক/লাইট থিমে পপআপ, লেখা অনুবাদ করা)
        vh.more.setOnClickListener(v -> {
            androidx.appcompat.widget.PopupMenu pm = new androidx.appcompat.widget.PopupMenu(
                    new ContextThemeWrapper(v.getContext(), R.style.FbPopupTheme), v);
            pm.getMenu().add(0, 1, 0, v.getContext().getString(R.string.notif_delete));
            pm.setOnMenuItemClickListener(it -> {
                if (deleteListener != null) deleteListener.onDelete(g);
                return true;
            });
            pm.show();
        });
    }

    // ---------- লেখা বানানো (সব লেখা strings.xml থেকে, অ্যাপের ভাষায়) ----------

    private static final Pattern P_INVITE = Pattern.compile("^(.*) invited you to join their group \"(.*)\"$", Pattern.DOTALL);
    private static final Pattern P_REQUEST = Pattern.compile("^(.*) wants to join your group \"(.*)\"$", Pattern.DOTALL);
    private static final Pattern P_JOIN_OK = Pattern.compile("^Your request to join \"(.*)\" was approved$", Pattern.DOTALL);
    private static final Pattern P_POST_OK = Pattern.compile("^Your post in \"(.*)\" was approved$", Pattern.DOTALL);
    private static final Pattern P_EDIT_OK = Pattern.compile("^Your edit in \"(.*)\" was approved$", Pattern.DOTALL);

    /**
     * সার্ভারে ইংরেজিতে সেভ হওয়া গ্রুপ নোটিফিকেশনের লেখা অ্যাপের ভাষায় বদলে দেয়।
     * চেনা না গেলে null (তখন আসল লেখাই দেখানো হয়)।
     */
    public static CharSequence localizeGroupMessage(Context c, String msg) {
        if (msg == null || msg.isEmpty()) return null;
        Matcher m = P_INVITE.matcher(msg);
        if (m.matches()) {
            String who = personName(c, m.group(1));
            return boldFirst(c.getString(R.string.notif_g_invite, who, m.group(2)), who);
        }
        m = P_REQUEST.matcher(msg);
        if (m.matches()) {
            String who = personName(c, m.group(1));
            return boldFirst(c.getString(R.string.notif_g_request, who, m.group(2)), who);
        }
        m = P_JOIN_OK.matcher(msg);
        if (m.matches()) return c.getString(R.string.notif_g_join_ok, m.group(1));
        m = P_POST_OK.matcher(msg);
        if (m.matches()) return c.getString(R.string.notif_g_post_ok, m.group(1));
        m = P_EDIT_OK.matcher(msg);
        if (m.matches()) return c.getString(R.string.notif_g_edit_ok, m.group(1));
        return null;
    }

    private static String personName(Context c, String raw) {
        return raw == null || raw.isEmpty() || "Someone".equals(raw) ? c.getString(R.string.notif_someone) : raw;
    }

    private static CharSequence boldFirst(String full, String part) {
        SpannableStringBuilder sb = new SpannableStringBuilder(full);
        int i = part == null || part.isEmpty() ? -1 : full.indexOf(part);
        if (i >= 0) sb.setSpan(new StyleSpan(Typeface.BOLD), i, i + part.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    private static boolean isKnownPlain(String t) {
        return t.startsWith("profile_photo_") || t.startsWith("cover_photo_")
                || t.equals("tag_request") || t.equals("collab_request")
                || t.equals("tag_accepted") || t.equals("collab_accepted")
                || t.equals("spouse_request") || t.equals("spouse_accepted")
                || t.equals("short_new") || t.equals("photo_new") || t.equals("birthday_wish")
                || isStatusType(t)
                || t.contains("follow") || t.contains("share") || t.contains("mention");
    }

    private CharSequence buildText(Context c, NotificationGroup g) {
        NotificationItem n = g.latest;
        String t = n.type == null ? "" : n.type.toLowerCase();
        boolean hasMsg = n.message != null && !n.message.isEmpty();
        boolean mediaType = NotificationHelper.isReaction(t) || t.contains("comment") || t.contains("like");

        // নিজের Short: আপলোড ও ভিউ
        if (t.equals("short_uploaded")) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            span(c, sb, "Your ", false);
            span(c, sb, "shorts", true);
            span(c, sb, " is uploaded & ready to view\uD83C\uDF89", false);
            return sb;
        }
        if (t.equals("short_views")) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            int v = 0;
            try { v = Integer.parseInt(n.message); } catch (Exception ignored) { }
            String count = v < 1000 ? String.valueOf(v)
                    : v % 1000 == 0 ? (v / 1000) + "K" : (v / 1000f) + "K";
            span(c, sb, "Congratulations!", true);
            span(c, sb, "\uD83C\uDF89 your short hits " + count + " views. go to shorts", false);
            return sb;
        }

        // আজ follower/following-দের জন্মদিন
        if (t.equals("birthday_today")) {
            int cnt = g.actors.size();
            SpannableStringBuilder sb = new SpannableStringBuilder();
            span(c, sb, "Today is ", false);
            span(c, sb, nameFor(c, cnt == 0 ? null : g.actors.get(0)), true);
            if (cnt >= 2) {
                span(c, sb, " & ", false);
                if (cnt == 2) {
                    span(c, sb, nameFor(c, g.actors.get(1)), true);
                    span(c, sb, "\u2019s birthday.", false);
                } else {
                    span(c, sb, PostAdapter.compact(cnt - 1) + " others birthday.", false);
                }
            } else {
                span(c, sb, "\u2019s birthday.", false);
            }
            span(c, sb, " See more", false);
            return sb;
        }
        // আমার নিজের জন্মদিন
        if (t.equals("birthday_self")) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            span(c, sb, "Today is ", false);
            span(c, sb, "your Birthday", true);
            span(c, sb, "\uD83C\uDF82 " + shortName(n.message) + "!\nSee how people celebrating your Birthday with love \u2764\uFE0F", false);
            return sb;
        }

        // গ্রুপ নোটিফিকেশন: সার্ভারের ইংরেজি লেখা চিনে অনুবাদ; না চিনলে আসল লেখা
        if (t.startsWith("group")) {
            CharSequence loc = localizeGroupMessage(c, n.message);
            if (loc != null) return loc;
            if (hasMsg) return n.message;
        }
        // অচেনা ধরন + নিজস্ব লেখা থাকলে আসল লেখাই
        if (!mediaType && !isKnownPlain(t) && hasMsg && g.actors.size() <= 1) return n.message;

        String who;
        int count = g.actors.size();
        if (count == 0) {
            who = c.getString(R.string.notif_someone);
        } else if (count == 1) {
            who = nameFor(c, g.actors.get(0));
        } else if (count == 2) {
            who = c.getString(R.string.notif_who_two, nameFor(c, g.actors.get(0)), nameFor(c, g.actors.get(1)));
        } else {
            int others = count - 2;
            who = others == 1
                    ? c.getString(R.string.notif_who_many_one, nameFor(c, g.actors.get(0)), nameFor(c, g.actors.get(1)))
                    : c.getString(R.string.notif_who_many, nameFor(c, g.actors.get(0)), nameFor(c, g.actors.get(1)),
                            PostAdapter.compact(others));
        }

        String kindStr = c.getString(R.string.notif_kind_post);
        if (n.message != null) {
            if (n.message.equals("photo")) kindStr = c.getString(R.string.notif_kind_photo);
            else if (n.message.equals("video")) kindStr = c.getString(R.string.notif_kind_video);
            else if (n.message.equals("gif")) kindStr = c.getString(R.string.notif_kind_gif);
        }

        String action;
        if (t.startsWith("profile_photo_")) action = c.getString(pronounRes(t.substring(14), true));
        else if (t.startsWith("cover_photo_")) action = c.getString(pronounRes(t.substring(12), false));
        else if (t.equals("tag_request")) action = c.getString(R.string.notif_tag_request);
        else if (t.equals("collab_request")) action = c.getString(R.string.notif_collab_request);
        else if (t.equals("spouse_request")) action = c.getString(R.string.notif_spouse_request);
        else if (t.equals("spouse_accepted")) action = c.getString(R.string.notif_spouse_accepted);
        else if (t.equals("tag_accepted")) action = c.getString(R.string.notif_tag_accepted);
        else if (t.equals("collab_accepted")) action = c.getString(R.string.notif_collab_accepted);
        else if (t.equals("short_new")) action = c.getString(R.string.notif_short_new);
        else if (t.equals("birthday_wish")) action = "wishes you on your birthday \uD83C\uDF82";
        else if (t.equals("photo_new")) action = c.getString(R.string.notif_photo_new);
        else if (isStatusType(t)) action = statusAction(t);
        else if (NotificationHelper.isReaction(t) || t.contains("like")) action = c.getString(reactionRes(t), kindStr);
        else if (t.contains("comment")) action = c.getString(R.string.notif_commented, kindStr);
        else if (t.contains("follow")) action = c.getString(R.string.notif_follow);
        else if (t.contains("share")) action = c.getString(R.string.notif_share);
        else if (t.contains("mention")) action = c.getString(R.string.notif_mention);
        else action = c.getString(R.string.notif_other);

        if (t.equals("tag_request") && "en".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage()))
            action = "tagged you in their post.";
        // সব ধরনে: শুধু নাম বোল্ড, বাকি লেখা নরমাল (সব কালো)
        SpannableStringBuilder sb = new SpannableStringBuilder();
        span(c, sb, who, true);
        span(c, sb, c.getString(R.string.notif_sep) + action, false);
        return sb;
    }

    /** bold = true হলে বোল্ড, নইলে নরমাল। রং সবসময় ডিফল্ট (কালো, n_text) — নীল নেই */
    private static void span(Context c, SpannableStringBuilder sb, String text, boolean bold) {
        int from = sb.length();
        sb.append(text);
        if (bold) sb.setSpan(new StyleSpan(Typeface.BOLD), from, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** "Mohammad Masud Alam" -> "Masud", "Kabir ahmed" -> "Kabir" */
    private static String shortName(String full) {
        String[] parts = full == null ? new String[0] : full.trim().split("\\s+");
        for (String p : parts)
            if (!p.matches("(?i)(mohammad|mohammed|muhammad|md\\.?|mohd\\.?|mst\\.?)")) return p;
        return parts.length > 0 ? parts[0] : "";
    }

    /** স্ট্যাটাস আপডেটের ধরন: status_new, status_his, status_her, status_their, post_new */
    private static boolean isStatusType(String t) {
        return t.equals("status_new") || t.equals("post_new") || t.startsWith("status_");
    }

    /** "updated his/her/their status" */
    private static String statusAction(String t) {
        String p = t.startsWith("status_") ? t.substring(7) : "";
        if (!"his".equals(p) && !"her".equals(p)) p = "their";
        return "updated " + p + " status";
    }

    /** his / her / their -> প্রোফাইল বা কভার ছবির লেখা */
    private static int pronounRes(String p, boolean profile) {
        if ("his".equals(p)) return profile ? R.string.notif_pp_his : R.string.notif_cp_his;
        if ("her".equals(p)) return profile ? R.string.notif_pp_her : R.string.notif_cp_her;
        return profile ? R.string.notif_pp_their : R.string.notif_cp_their;
    }

    /** Liked · Loved · Haha'd · Angered ... (অনুবাদ করা) */
    private static int reactionRes(String t) {
        switch (t) {
            case "love": return R.string.notif_r_love;
            case "haha": return R.string.notif_r_haha;
            case "angry": return R.string.notif_r_angry;
            case "wow": return R.string.notif_r_wow;
            case "check": return R.string.notif_r_check;
            case "stop": return R.string.notif_r_stop;
            default: return R.string.notif_r_like;
        }
    }

    /** "এইমাত্র / ৫ মি. / ২ ঘ. / ৩ দি. / ২ সপ্তাহ" — অ্যাপের ভাষায় (ফোনের ভাষায় নয়) */
    static String relTime(Context c, long ms) {
        long diff = Math.max(0, System.currentTimeMillis() - ms);
        long min = diff / 60000L;
        if (min < 1) return c.getString(R.string.notif_time_now);
        if (min < 60) return c.getString(R.string.notif_time_min, (int) min);
        long hr = min / 60;
        if (hr < 24) return c.getString(R.string.notif_time_hr, (int) hr);
        long day = hr / 24;
        if (day < 7) return c.getString(R.string.notif_time_day, (int) day);
        if (day < 28) return c.getString(R.string.notif_time_wk, (int) (day / 7));
        java.text.DateFormat f = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM,
                c.getResources().getConfiguration().getLocales().get(0));
        return f.format(new java.util.Date(ms));
    }

    private String nameFor(Context c, String uid) {
        if (uid == null) return c.getString(R.string.notif_someone);
        String cached = names.get(uid);
        if (cached != null) return cached.isEmpty() ? c.getString(R.string.notif_someone) : cached;
        if (requested.add(uid)) {
            SupabaseRest.call("GET", "/rest/v1/profiles?id=eq." + uid + "&select=name",
                    null, null, true, r -> {
                String v = null;
                if (r.ok()) {
                    try {
                        JSONArray arr = new JSONArray(r.body);
                        if (arr.length() > 0 && !arr.getJSONObject(0).isNull("name")) {
                            v = arr.getJSONObject(0).optString("name", null);
                        }
                    } catch (Exception ignored) { }
                }
                names.put(uid, v == null ? "" : v);   // খালি = নাম পাওয়া যায়নি (দেখানোর সময় "Someone"-এর অনুবাদ)
                notifyDataSetChanged();
            });
        }
        return c.getString(R.string.notif_someone);
    }

    /** বাইরে নীল রিং, ভেতরে ব্যাকগ্রাউন্ড রঙের ফাঁক (কোডেই আঁকা) */
    private static android.graphics.drawable.Drawable avatarRing(Context c) {
        GradientDrawable gap = new GradientDrawable();
        gap.setShape(GradientDrawable.OVAL);
        gap.setStroke(dp(c, 2), androidx.core.content.ContextCompat.getColor(c, R.color.n_bg));
        GradientDrawable blue = new GradientDrawable();
        blue.setShape(GradientDrawable.OVAL);
        blue.setStroke(dp(c, 3), androidx.core.content.ContextCompat.getColor(c, R.color.n_accent));
        android.graphics.drawable.LayerDrawable ring = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{gap, blue});
        int in = dp(c, 3);
        ring.setLayerInset(0, in, in, in, in);
        return ring;
    }

    /** ধরন অনুযায়ী ব্যাজ; 0 = notify.zip-এ এই ধরনের আইকন নেই */
    private static int badgeArt(String t) {
        switch (t) {
            case "like":  return R.drawable.notify_like;
            case "love":  return R.drawable.react_love;
            case "haha":  return R.drawable.react_haha;
            case "wow":   return R.drawable.react_wow;
            case "angry": return R.drawable.react_angry;
            case "check": return R.drawable.react_check;
            case "stop":  return R.drawable.react_stop;
            case "short_new": return R.drawable.notify_shorts;
            case "photo_new": return R.drawable.notify_photo;   // "uploaded a photo"
            default: break;
        }
        if (isStatusType(t)) return R.drawable.notify_post;     // "updated his/her status"
        if (t.startsWith("birthday_")) return R.drawable.notify_birthday;
        if (t.startsWith("group")) return 0;
        if (t.contains("comment")) return R.drawable.notify_comment;
        if (t.startsWith("tag_")) return R.drawable.notify_tag;
        if (t.contains("memory")) return R.drawable.notify_memory;
        if (t.contains("follow")) return R.drawable.notify_follower;
        return 0;
    }

    // ---------- ব্যাজ ----------

    private void styleBadge(Context c, TextView badge, String type) {
        String t = type == null ? "" : type.toLowerCase();
        int ring = androidx.core.content.ContextCompat.getColor(c, R.color.n_bg);

        // notify.zip-এর আইকন
        int art = badgeArt(t);
        if (art != 0) {
            badge.setShadowLayer(0f, 0f, 0f, 0);
            badge.setText("");
            badge.setBackgroundResource(art);
            return;
        }

        badge.setShadowLayer(0f, 0f, 0f, 0);
        badge.setTextSize(12);

        // কমেন্ট (সবুজ বৃত্ত + সাদা বাবল) আর লাইক (নীল বৃত্ত + সাদা থাম্বস-আপ)
        boolean isComment = t.contains("comment");
        boolean isLike = t.equals("like") || (t.contains("like") && !isComment);
        if (isComment || isLike) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(isComment ? 0xFF2E9E3F : 0xFF1877F2);   // কমেন্ট = সবুজ, লাইক = নীল
            circle.setStroke(dp(c, 2), ring);
            android.graphics.drawable.Drawable glyph = androidx.core.content.ContextCompat.getDrawable(c,
                    isComment ? R.drawable.ic_notif_comment_badge : R.drawable.ic_notif_like_badge);
            android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{circle, glyph});
            int in = dp(c, isComment ? 5 : 7);
            ld.setLayerInset(1, in, in, in, in);
            badge.setBackground(ld);
            badge.setText("");
            return;
        }

        String icon;
        int color;
        if (t.startsWith("profile_photo_") || t.startsWith("cover_photo_")) { icon = "\uD83D\uDDBC"; color = 0xFF1877F2; } // 🖼
        else if (t.equals("warning")) { icon = "!"; color = 0xFFF7931E; }
        else if (t.startsWith("group")) { icon = "\uD83D\uDC65"; color = 0xFF009688; }                       // 👥
        else if (t.equals("tag_request") || t.equals("tag_accepted")) { icon = "\uD83C\uDFF7"; color = 0xFF1877F2; }       // 🏷
        else if (t.equals("collab_request") || t.equals("collab_accepted")) { icon = "\uD83E\uDD1D"; color = 0xFF31A24C; } // 🤝
        else if (t.equals("spouse_request") || t.equals("spouse_accepted")) { icon = "\uD83D\uDC8D"; color = 0xFFE4405F; }   // 💍
        else if (t.equals("birthday_today") || t.equals("birthday_self") || t.equals("birthday_wish")) { icon = "\uD83C\uDF82"; color = 0xFFF7931E; }   // 🎂
        else if (t.equals("short_new")) { icon = "\uD83C\uDFAC"; color = 0xFFE41E3F; }             // 🎬
        else if (t.equals("photo_new")) { icon = "\uD83D\uDDBC"; color = 0xFF1877F2; }             // 🖼
        else if (t.equals("check")) { icon = "\u2714"; color = 0xFF31A24C; }                       // ✔
        else if (t.equals("stop")) { icon = "\u270B"; color = 0xFFE41E3F; }                         // ✋
        else if (t.contains("follow")) { icon = "\uD83D\uDC64"; color = 0xFF7B3FE4; }   // 👤
        else if (t.contains("share")) { icon = "\u21AA"; color = 0xFFF7B928; }          // ↪
        else if (t.contains("mention")) { icon = "@"; color = 0xFFE4405F; }
        else { icon = "\uD83D\uDD14"; color = 0xFF8A8D91; }                             // 🔔

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        bg.setStroke(dp(c, 2), ring);
        badge.setBackground(bg);
        badge.setText(icon);
    }

    // ---------- প্রোফাইল ছবি ----------

    private static final java.util.Map<String, String> GROUP_PHOTO = new java.util.HashMap<>();   // groupId -> cover_key ("" = নেই)

    private void showAppIcon(ImageView iv) {
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        iv.setTag(R.id.imgAvatar, "warning");
        iv.setImageResource(R.drawable.ic_familybook_new);
    }

    private void loadAvatar(final String uid, final ImageView iv) {
        loadAvatar(uid, null, iv);
    }

    /** সব ছবিই গোল: ইউজারের প্রোফাইল ছবি; গ্রুপ নোটিফিকেশনে গ্রুপের ছবি */
    private void loadAvatar(final String uid, final String groupId, final ImageView iv) {
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setOval(0, 0, v.getWidth(), v.getHeight());
            }
        });
        iv.setTag(R.id.imgAvatar, groupId);
        if (groupId == null || groupId.isEmpty()) {
            AvatarLoader.load(iv, uid);
            return;
        }
        iv.setImageResource(R.drawable.ic_profile);
        String known = GROUP_PHOTO.get(groupId);
        if (known != null) { showGroupPhoto(iv, groupId, known, uid); return; }
        SupabaseRest.call("GET", "/rest/v1/groups?id=eq." + groupId + "&select=cover_key&limit=1",
                null, null, true, r -> {
            String key = "";
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() > 0 && !a.getJSONObject(0).isNull("cover_key"))
                        key = a.getJSONObject(0).optString("cover_key", "");
                } catch (Exception ignored) { }
            }
            GROUP_PHOTO.put(groupId, key);
            showGroupPhoto(iv, groupId, key, uid);
        });
    }

    private void showGroupPhoto(final ImageView iv, final String groupId, final String key, final String fallbackUid) {
        if (!groupId.equals(iv.getTag(R.id.imgAvatar))) return;     // রিসাইকল হয়ে গেছে
        if (key == null || key.isEmpty()) { DefaultAvatar.apply(iv, null); return; }   // গ্রুপের ছবি নেই: ডিফল্ট অবতার
        Media.loadBitmap(key, bm -> {
            if (!groupId.equals(iv.getTag(R.id.imgAvatar))) return;
            androidx.core.graphics.drawable.RoundedBitmapDrawable d =
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(iv.getResources(), bm);
            d.setCircular(true);
            iv.setImageDrawable(d);
        }, null);
    }

    private static int dp(Context c, int v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override public int getItemCount() { return rows.size(); }

    static class HeaderVH extends RecyclerView.ViewHolder {
        TextView title;
        HeaderVH(View v) {
            super(v);
            title = v.findViewById(R.id.tvHeader);
            // New / Today / Earlier: বোল্ড, কালো (n_text), বর্তমান সাইজের চেয়ে ২% ছোট (একবারই, ভিউ বানানোর সময়)
            title.setTextColor(androidx.core.content.ContextCompat.getColor(v.getContext(), R.color.n_text));
            title.setTypeface(null, Typeface.BOLD);
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, title.getTextSize() * 0.98f);
        }
    }

    static class SeeMoreVH extends RecyclerView.ViewHolder {
        TextView btn;
        SeeMoreVH(View v) { super(v); btn = v.findViewById(R.id.tvSeeMore); }
    }

    static class ItemVH extends RecyclerView.ViewHolder {
        ImageView avatar;
        TextView badge, msg, time;
        View dot, more;
        ItemVH(View v) {
            super(v);
            avatar = v.findViewById(R.id.imgAvatar);
            badge = v.findViewById(R.id.tvBadge);
            msg = v.findViewById(R.id.tvMessage);
            time = v.findViewById(R.id.tvTime);
            dot = v.findViewById(R.id.unreadDot);
            more = v.findViewById(R.id.btnNotifMore);
        }
    }
}

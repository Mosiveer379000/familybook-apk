package com.familybook.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * নিচের বারের Clay Store ও Members আইটেম:
 *  - Members চাপলে MembersActivity খোলে
 *  - দুটোর যেকোনোটায় লং-প্রেস করলে নিচ থেকে Pin / Auto / Hide শিট ওঠে
 *  - Hide করলে বার থেকে সরে যায় (Settings > Tab bar থেকে আবার আনা যায়)
 * Home ও view_bottom_nav (Profile, Menu ইত্যাদি) — দুই জায়গাতেই একই কোড।
 */
public final class TabBarKit {
    private TabBarKit() { }

    /**
     * চারটা কাস্টমাইজেবল আইটেম: Clay Store, Members, Groups, Birthday। বারে সর্বোচ্চ ২টা দেখায়
     * (আগে Pinned, তারপর Auto; Hidden কখনো নয়)। বাকি আইটেম (Home, Shorts, Notification, Menu) ফিক্সড।
     */
    public static void bind(final Activity a, final View clay, final View members,
                            final View groups, final View birthday,
                            final View membersDot, final View groupsDot, final View birthdayDot) {
        if (a == null || clay == null || members == null || groups == null || birthday == null) return;

        members.setOnClickListener(v -> {
            if (a instanceof MembersActivity) return;
            a.startActivity(new Intent(a, MembersActivity.class));
        });
        groups.setOnClickListener(v -> {
            if (a instanceof GroupsActivity) return;
            a.startActivity(new Intent(a, GroupsActivity.class));
        });
        birthday.setOnClickListener(v -> {
            if (a instanceof BirthdayReminderActivity) return;
            SettingsGate.open(a, new Intent(a, BirthdayReminderActivity.class));   // অফলাইনে জমানো ডাটা না থাকলে offline.html
        });

        final View[] views = {clay, members, groups, birthday};
        final Runnable apply = () -> {
            java.util.Set<String> on = TabBarPrefs.shown(a);
            for (int i = 0; i < views.length; i++) {
                views[i].setVisibility(on.contains(TabBarPrefs.IDS[i]) ? View.VISIBLE : View.GONE);
            }
            // নোটিফিকেশন ডট: Manage notification dots-এ চালু থাকলে এবং ঘটনা থাকলে
            //  Members = নতুন ফলোয়ার · Groups = ইনভাইট/জয়েন রিকোয়েস্ট · Birthday = আজ কারো জন্মদিন
            setDot(membersDot, TabBarPrefs.dotOn(a, TabBarPrefs.MEMBERS) && TabBarDots.members());
            setDot(groupsDot, TabBarPrefs.dotOn(a, TabBarPrefs.GROUPS) && TabBarDots.groups());
            setDot(birthdayDot, TabBarPrefs.dotOn(a, TabBarPrefs.BIRTHDAY) && !BirthdayToday.cached().isEmpty());
        };
        apply.run();

        for (int i = 0; i < views.length; i++) {
            final String id = TabBarPrefs.IDS[i];
            views[i].setOnLongClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                showSheet(a, id, apply);
                return true;
            });
        }

        // ডটের ডাটা আনি (জন্মদিন + নতুন ফলোয়ার + গ্রুপ ইনভাইট/রিকোয়েস্ট); এলে বার নতুন করে সাজে
        try { BirthdayToday.load(false, list -> a.runOnUiThread(apply)); } catch (Exception ignored) { }
        TabBarDots.refresh(a, false, () -> a.runOnUiThread(apply));
        if (a instanceof LifecycleOwner) {
            ((LifecycleOwner) a).getLifecycle().addObserver(new DefaultLifecycleObserver() {
                @Override public void onResume(@NonNull LifecycleOwner owner) {
                    apply.run();
                    TabBarDots.refresh(a, false, () -> a.runOnUiThread(apply));   // ৩০ সেকেন্ডে একবারের বেশি আনে না
                }
            });
        }
    }

    private static void setDot(View dot, boolean show) {
        if (dot != null) dot.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    // ---------------- শিট ----------------

    private static int dp(Activity a, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()));
    }

    private static void showSheet(final Activity a, final String id, final Runnable onChanged) {
        if (a.isFinishing() || a.isDestroyed()) return;
        final boolean night = DC.night();
        final int bg = night ? 0xFF242526 : Color.WHITE;
        final int txt = night ? 0xFFE4E6EB : 0xFF050505;
        final int sub = night ? 0xFFB0B3B8 : 0xFF65676B;
        final int circle = night ? 0xFF3A3B3C : 0xFFE4E6EB;
        final int line = night ? 0xFF3E4042 : 0xFFE5E7EB;
        final int blue = 0xFF1877F2;

        final BottomSheetDialog d = new BottomSheetDialog(a);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(0, 0, 0, dp(a, 4));

        // হ্যান্ডেল
        View grip = new View(a);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(a, 2));
        gd.setColor(night ? 0xFF5A5C5F : 0xFFBCC0C4);
        grip.setBackground(gd);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(a, 38), dp(a, 4));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.topMargin = dp(a, 8);
        root.addView(grip, glp);

        // হেডার: নীল বৃত্তে সাদা আইকন + শিরোনাম
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 8));
        FrameLayout badge = new FrameLayout(a);
        GradientDrawable bd = new GradientDrawable();
        bd.setShape(GradientDrawable.OVAL);
        bd.setColor(blue);
        badge.setBackground(bd);
        ImageView bi = new ImageView(a);
        int headIcon = R.drawable.ic_people, headTitle = R.string.tb_members;
        if (TabBarPrefs.CLAY.equals(id)) { headIcon = R.drawable.marketplace; headTitle = R.string.tb_clay_store; }
        else if (TabBarPrefs.GROUPS.equals(id)) { headIcon = R.drawable.ic_tm_groups; headTitle = R.string.tb_groups; }
        else if (TabBarPrefs.BIRTHDAY.equals(id)) { headIcon = R.drawable.ic_birthday_reminder; headTitle = R.string.tb_birthday; }
        bi.setImageResource(headIcon);
        bi.setColorFilter(Color.WHITE);
        FrameLayout.LayoutParams bilp = new FrameLayout.LayoutParams(dp(a, 20), dp(a, 20), Gravity.CENTER);
        badge.addView(bi, bilp);
        head.addView(badge, new LinearLayout.LayoutParams(dp(a, 38), dp(a, 38)));
        TextView title = new TextView(a);
        title.setText(headTitle);
        title.setTextColor(txt);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(a, 4);
        head.addView(title, tlp);
        root.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View div = new View(a);
        div.setBackgroundColor(line);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 1)));

        final String cur = TabBarPrefs.status(a, id);
        addOption(a, d, root, id, TabBarPrefs.PINNED, R.drawable.ic_tb_pin, R.string.tb_pin, R.string.tb_pin_sub, cur, txt, sub, circle, blue, onChanged);
        addOption(a, d, root, id, TabBarPrefs.AUTO, R.drawable.ic_tb_auto, R.string.tb_auto, R.string.tb_auto_sub, cur, txt, sub, circle, blue, onChanged);
        addOption(a, d, root, id, TabBarPrefs.HIDDEN, R.drawable.ic_tb_hide, R.string.tb_hide, R.string.tb_hide_sub, cur, txt, sub, circle, blue, onChanged);

        d.setContentView(root);
        d.show();
    }

    private static void addOption(final Activity a, final BottomSheetDialog d, LinearLayout root,
                                  final String id, final String value, int iconRes, int titleRes, int subRes,
                                  String current, int txt, int sub, int circle, int blue, final Runnable onChanged) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(a, 16), dp(a, 6), dp(a, 16), dp(a, 6));
        TypedValue tv = new TypedValue();
        a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);

        FrameLayout ic = new FrameLayout(a);
        GradientDrawable cd = new GradientDrawable();
        cd.setShape(GradientDrawable.OVAL);
        cd.setColor(circle);
        ic.setBackground(cd);
        ImageView iv = new ImageView(a);
        iv.setImageResource(iconRes);
        iv.setColorFilter(txt);
        ic.addView(iv, new FrameLayout.LayoutParams(dp(a, 18), dp(a, 18), Gravity.CENTER));
        row.addView(ic, new LinearLayout.LayoutParams(dp(a, 34), dp(a, 34)));

        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(a);
        t1.setText(titleRes);
        t1.setTextColor(txt);
        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        t1.setTypeface(Typeface.DEFAULT_BOLD);
        TextView t2 = new TextView(a);
        t2.setText(subRes);
        t2.setTextColor(sub);
        t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        texts.addView(t1);
        texts.addView(t2);
        LinearLayout.LayoutParams txl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        txl.setMarginStart(dp(a, 12));
        row.addView(texts, txl);

        // রেডিও: বেছে নেওয়াটায় নীল রিং + নীল বিন্দু, বাকিগুলোয় ধূসর রিং
        boolean sel = value.equals(current);
        FrameLayout radio = new FrameLayout(a);
        GradientDrawable rd = new GradientDrawable();
        rd.setShape(GradientDrawable.OVAL);
        rd.setColor(Color.TRANSPARENT);
        rd.setStroke(dp(a, 2), sel ? blue : sub);
        radio.setBackground(rd);
        if (sel) {
            View dot = new View(a);
            GradientDrawable dd = new GradientDrawable();
            dd.setShape(GradientDrawable.OVAL);
            dd.setColor(blue);
            dot.setBackground(dd);
            radio.addView(dot, new FrameLayout.LayoutParams(dp(a, 10), dp(a, 10), Gravity.CENTER));
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(a, 20), dp(a, 20));
        rlp.setMarginStart(dp(a, 10));
        row.addView(radio, rlp);

        row.setOnClickListener(v -> {
            TabBarPrefs.setStatus(a, id, value);
            d.dismiss();
            if (onChanged != null) onChanged.run();
        });
        root.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
}

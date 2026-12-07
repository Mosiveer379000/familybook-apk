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
 * নিচের বারের কাস্টমাইজেবল আইটেম (Clay Store, Members, Groups, Birthday, Profile):
 *  - যেকোনোটায় লং-প্রেস করলে নিচ থেকে শিট ওঠে:
 *      Unpin from tab bar  → Auto হয়ে যায়, বারে তার জায়গায় আরেকটা Auto আইটেম এসে বসে
 *      Hide from tab bar   → Settings > Tab bar > Hidden সেকশনে যায়
 *      Customize your tab bar → Tab bar list খোলে; সেখান থেকে বেছে এই ট্যাবটা Replace করা যায়
 *  - Auto আইটেমে লং-প্রেস করলে প্রথম সারিটা "Pin to tab bar" হয়
 * Home ও view_bottom_nav — দুই জায়গাতেই একই কোড।
 */
public final class TabBarKit {
    private TabBarKit() { }

    /**
     * পাঁচটা কাস্টমাইজেবল আইটেম: Clay Store, Members, Groups, Birthday, Profile। বারে সর্বোচ্চ ২টা দেখায়
     * (আগে Pinned, তারপর Auto; Hidden কখনো নয়)। বাকি আইটেম (Home, Shorts, Notification, Menu) ফিক্সড।
     */
    public static void bind(final Activity a, final View clay, final View members,
                            final View groups, final View birthday, final View profile,
                            final View membersDot, final View groupsDot, final View birthdayDot) {
        if (a == null || clay == null || members == null || groups == null || birthday == null || profile == null) return;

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

        profile.setOnClickListener(v -> {
            if (a instanceof ProfileActivity) return;
            a.startActivity(new Intent(a, ProfileActivity.class));   // নিজের প্রোফাইল (uid না দিলে Me.uid())
        });

        final View[] views = {clay, members, groups, birthday, profile};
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

    private static int iconOf(String id) {
        if (TabBarPrefs.CLAY.equals(id)) return R.drawable.marketplace;
        if (TabBarPrefs.GROUPS.equals(id)) return R.drawable.ic_tm_groups;
        if (TabBarPrefs.BIRTHDAY.equals(id)) return R.drawable.ic_birthday_reminder;
        if (TabBarPrefs.PROFILE.equals(id)) return R.drawable.ic_profile;
        return R.drawable.ic_people;
    }

    private static int titleOf(String id) {
        if (TabBarPrefs.CLAY.equals(id)) return R.string.tb_clay_store;
        if (TabBarPrefs.GROUPS.equals(id)) return R.string.tb_groups;
        if (TabBarPrefs.BIRTHDAY.equals(id)) return R.string.tb_birthday;
        if (TabBarPrefs.PROFILE.equals(id)) return R.string.tb_profile;
        return R.string.tb_members;
    }

    /** শিটের রঙ (ডার্ক/লাইট) */
    private static final class Pal {
        final int bg, txt, sub, circle, line, grip;
        Pal() {
            boolean night = DC.night();
            bg = night ? 0xFF242526 : Color.WHITE;
            txt = night ? 0xFFE4E6EB : 0xFF050505;
            sub = night ? 0xFFB0B3B8 : 0xFF65676B;
            circle = night ? 0xFF3A3B3C : 0xFFE4E6EB;
            line = night ? 0xFF3E4042 : 0xFFD8DADF;
            grip = night ? 0xFF5A5C5F : 0xFFBCC0C4;
        }
    }

    /** গোল কোণা, রঙিন শিটের ভেতরের রুট; BottomSheet-এর নিজের ব্যাকগ্রাউন্ড স্বচ্ছ করা হয় */
    private static LinearLayout sheetRoot(Activity a, BottomSheetDialog d, Pal p) {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bgd = new GradientDrawable();
        float r = dp(a, 18);
        bgd.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        bgd.setColor(p.bg);
        root.setBackground(bgd);
        root.setPadding(0, 0, 0, dp(a, 10));
        d.setOnShowListener(x -> {
            View sheet = d.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) sheet.setBackgroundColor(Color.TRANSPARENT);
        });

        View grip = new View(a);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(a, 2));
        gd.setColor(p.grip);
        grip.setBackground(gd);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(a, 38), dp(a, 4));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.topMargin = dp(a, 10);
        root.addView(grip, glp);
        return root;
    }

    private static void addDivider(Activity a, LinearLayout root, Pal p) {
        View div = new View(a);
        div.setBackgroundColor(p.line);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 0.6f))));
    }

    /** ছবির মত হেডার: কালো বড় আইকন (বৃত্ত ছাড়া) + মোটা শিরোনাম (+ ঐচ্ছিক ছোট লেখা) */
    private static void addHead(Activity a, LinearLayout root, Pal p, int icon, CharSequence title, CharSequence subtitle) {
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setPadding(dp(a, 16), dp(a, 12), dp(a, 16), dp(a, 12));
        ImageView bi = new ImageView(a);
        bi.setImageResource(icon);
        bi.setColorFilter(p.txt);
        head.addView(bi, new LinearLayout.LayoutParams(dp(a, 56), dp(a, 56)));
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(p.txt);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(a, 2);
        head.addView(t, tlp);
        if (subtitle != null) {
            TextView s = new TextView(a);
            s.setText(subtitle);
            s.setTextColor(p.sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            s.setGravity(Gravity.CENTER);
            head.addView(s);
        }
        root.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    /** ছবির মত সারি: ধূসর বৃত্তে আইকন + মাঝারি-মোটা লেখা (+ ঐচ্ছিক ছোট লেখা) */
    private static LinearLayout addRow(Activity a, LinearLayout root, Pal p, int icon, CharSequence title, CharSequence sub, boolean enabled, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(a, 16), dp(a, 8), dp(a, 16), dp(a, 8));
        TypedValue tv = new TypedValue();
        a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);

        FrameLayout ic = new FrameLayout(a);
        GradientDrawable cd = new GradientDrawable();
        cd.setShape(GradientDrawable.OVAL);
        cd.setColor(p.circle);
        ic.setBackground(cd);
        ImageView iv = new ImageView(a);
        iv.setImageResource(icon);
        iv.setColorFilter(p.txt);
        ic.addView(iv, new FrameLayout.LayoutParams(dp(a, 22), dp(a, 22), Gravity.CENTER));
        row.addView(ic, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));

        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = new TextView(a);
        t1.setText(title);
        t1.setTextColor(p.txt);
        t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(t1);
        if (sub != null) {
            TextView t2 = new TextView(a);
            t2.setText(sub);
            t2.setTextColor(p.sub);
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            texts.addView(t2);
        }
        LinearLayout.LayoutParams txl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        txl.setMarginStart(dp(a, 16));
        row.addView(texts, txl);

        if (enabled) row.setOnClickListener(click);
        else { row.setAlpha(0.5f); row.setClickable(false); }
        root.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 62)));
        return row;
    }

    /** লং-প্রেস মেনু (ছবির মতই): Unpin / Hide / Customize */
    private static void showSheet(final Activity a, final String id, final Runnable onChanged) {
        if (a.isFinishing() || a.isDestroyed()) return;
        final Pal p = new Pal();
        final BottomSheetDialog d = new BottomSheetDialog(a);
        LinearLayout root = sheetRoot(a, d, p);
        addHead(a, root, p, iconOf(id), a.getString(titleOf(id)), null);
        addDivider(a, root, p);

        final boolean pinned = TabBarPrefs.PINNED.equals(TabBarPrefs.status(a, id));
        if (pinned) {
            addRow(a, root, p, R.drawable.ic_tb_unpin, a.getString(R.string.tb_unpin_bar), null, true, v -> {
                TabBarPrefs.unpin(a, id);   // Auto হয়; বারে তার জায়গায় আরেকটা Auto আইটেম আসে
                d.dismiss();
                if (onChanged != null) onChanged.run();
            });
        } else {
            addRow(a, root, p, R.drawable.ic_tb_pin, a.getString(R.string.tb_pin_bar), null, true, v -> {
                TabBarPrefs.setStatus(a, id, TabBarPrefs.PINNED);
                d.dismiss();
                if (onChanged != null) onChanged.run();
            });
        }
        addRow(a, root, p, R.drawable.ic_tb_hide, a.getString(R.string.tb_hide_bar), null, true, v -> {
            TabBarPrefs.hide(a, id);   // Settings > Tab bar > Hidden সেকশনে যায়
            d.dismiss();
            if (onChanged != null) onChanged.run();
        });
        addRow(a, root, p, R.drawable.ic_tb_customize, a.getString(R.string.tb_customize_bar), null, true, v -> {
            d.dismiss();
            showListSheet(a, id, onChanged);
        });

        d.setContentView(root);
        d.show();
    }

    /** Customize your tab bar → Tab bar list: এখান থেকে বেছে লং-প্রেস করা ট্যাবটা Replace করা যায় */
    private static void showListSheet(final Activity a, final String oldId, final Runnable onChanged) {
        if (a.isFinishing() || a.isDestroyed()) return;
        final Pal p = new Pal();
        final BottomSheetDialog d = new BottomSheetDialog(a);
        LinearLayout root = sheetRoot(a, d, p);
        addHead(a, root, p, R.drawable.ic_tb_customize, a.getString(R.string.tb_list_title),
                a.getString(R.string.tb_list_sub, a.getString(titleOf(oldId))));
        addDivider(a, root, p);

        java.util.Set<String> on = TabBarPrefs.shown(a);
        for (final String id : TabBarPrefs.IDS) {
            if (id.equals(oldId)) continue;
            boolean onBar = on.contains(id);
            String state = onBar ? a.getString(R.string.tb_on_bar)
                    : TabBarPrefs.HIDDEN.equals(TabBarPrefs.status(a, id)) ? a.getString(R.string.tb_hidden_tab)
                    : a.getString(R.string.tb_available_tab);
            addRow(a, root, p, iconOf(id), a.getString(titleOf(id)), state, !onBar, v -> {
                TabBarPrefs.replace(a, oldId, id);   // id পিন হয়ে বারে বসে; oldId Auto-তে নামে
                d.dismiss();
                if (onChanged != null) onChanged.run();
            });
        }

        d.setContentView(root);
        d.show();
    }
}

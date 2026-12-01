package com.familybook.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * অন্যের Memory-র ৩-ডট মেনু (নিচ থেকে ওঠা শিট) — ৪নং ছবির মতো:
 *   [ Interested · Not interested ]
 *   [ Share this memory · Mute X's memories · Find Support or Report ·
 *     Copy link to share this memory · Something went wrong · Create a memory ]
 * পছন্দগুলো MemoryPrefs-এর মাধ্যমে SQL টেবিলে (memory_prefs / memory_mutes) যায়।
 */
final class MemoryMenuSheet {

    /** শিট বন্ধ হলে ডাকা হয়; skipUser = true হলে (Not interested / Mute) ভিউয়ার পরের মানুষে চলে যাবে */
    interface Done { void onClosed(boolean skipUser); }

    private final Activity a;
    private final String ownerUid, ownerName, memoryId;
    private final Done done;
    private final Dialog dlg;
    private final LinearLayout sheet;
    private LinearLayout card;
    private boolean skip = false;

    static void show(Activity a, String ownerUid, String ownerName, String memoryId, Done done) {
        if (a == null || a.isFinishing() || ownerUid == null || memoryId == null) return;
        new MemoryMenuSheet(a, ownerUid, ownerName, memoryId, done).open();
    }

    private MemoryMenuSheet(Activity a, String ownerUid, String ownerName, String memoryId, Done done) {
        this.a = a;
        this.ownerUid = ownerUid;
        this.memoryId = memoryId;
        this.done = done;
        String n = ownerName == null ? "" : ownerName.trim();
        this.ownerName = n.isEmpty() ? "this person" : n;

        dlg = new Dialog(a);
        sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(10), dp(6), dp(10), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cc(R.color.c_bg));
        bg.setCornerRadii(new float[]{dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
        sheet.setBackground(bg);

        View handle = new View(a);
        GradientDrawable hg = new GradientDrawable();
        hg.setColor(cc(R.color.c_handle));
        hg.setCornerRadius(dp(3));
        handle.setBackground(hg);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(40), dp(4));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.topMargin = dp(4);
        hl.bottomMargin = dp(8);
        sheet.addView(handle, hl);

        build();
    }

    /** "Dr-Abdul Sami" → "Dr-Abdul's" (প্রথম শব্দ) */
    private String possessive() {
        String first = ownerName.split("\\s+")[0];
        return first + "'s";
    }

    private void build() {
        // ---- কার্ড ১: Interested / Not interested
        newCard();
        row(R.drawable.ic_rm_interested, "Interested", "More of your memories will be like this.", () -> {
            MemoryPrefs.setPref(ownerUid, 1);
            toast("We'll show you more memories like this");
        });
        row(R.drawable.ic_rm_not_interested, "Not interested", "Less of your memories will be like this.", () -> {
            MemoryPrefs.setPref(ownerUid, -1);
            skip = true;
            toast("We'll show you fewer memories like this");
        });

        // ---- কার্ড ২
        newCard();
        row(R.drawable.ic_menu_share, "Share this memory", null, this::shareLink);
        if (MemoryPrefs.isMuted(ownerUid)) {
            row(R.drawable.ic_mem_mute, "Unmute " + possessive() + " memories",
                    "Start seeing " + possessive() + " memories on FamilyBook again.", () -> {
                MemoryPrefs.unmute(ownerUid);
                toast("Unmuted");
            });
        } else {
            row(R.drawable.ic_mem_mute, "Mute " + possessive() + " memories",
                    "Stop seeing " + possessive() + " memories on FamilyBook.", () -> {
                MemoryPrefs.mute(ownerUid);
                skip = true;
                toast("Muted " + possessive() + " memories");
            });
        }
        row(R.drawable.ic_menu_report, "Find Support or Report", null, () -> {
            Post p = new Post();
            p.id = memoryId;
            p.uid = ownerUid;
            p.name = ownerName;
            ReportPostSheet.showMemory(a, p);
        });
        row(R.drawable.ic_link_item, "Copy link to share this memory",
                "Memories are visible to " + possessive() + " audience for 24 hours.", this::copyLink);
        row(R.drawable.ic_mem_bug, "Something went wrong", null, () ->
                a.startActivity(new Intent(a, ReportProblemActivity.class)));
        row(R.drawable.ic_rm_interested, "Create a memory", null, () -> MemoryRow.openCreate(a));
    }

    // ------------------------------------------------------------ কাজ

    private String link() { return "familybook://memory/" + memoryId; }

    private void copyLink() {
        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("memory link", link()));
            toast("Link copied");
        }
    }

    private void shareLink() {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, link());
        try { a.startActivity(Intent.createChooser(i, "Share this memory")); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------ UI (ShortMenuSheet-এর মতোই)

    private void newCard() {
        card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable g = new GradientDrawable();
        g.setColor(cc(R.color.c_card));
        g.setCornerRadius(dp(16));
        card.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(8);
        sheet.addView(card, lp);
    }

    private void row(int icon, String title, String sub, final Runnable action) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(10), dp(12), dp(10));
        r.setClickable(true);

        ImageView iv = new ImageView(a);
        iv.setImageResource(icon);
        iv.setColorFilter(cc(R.color.c_ink));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        r.addView(iv, new LinearLayout.LayoutParams(dp(26), dp(26)));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), 0, 0, 0);
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(cc(R.color.c_ink));
        t.setTextSize(16);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        col.addView(t);
        if (sub != null) {
            TextView s = new TextView(a);
            s.setText(sub);
            s.setTextColor(cc(R.color.c_text_sub));
            s.setTextSize(13);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

        r.setOnClickListener(v -> {
            action.run();     // আগে কাজ (skip সেট হয়), তারপর বন্ধ — নইলে onClosed ভুল skip পায়
            dlg.dismiss();
        });
        card.addView(r);
    }

    private void open() {
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(sheet, new ViewGroup.LayoutParams(-1, -2));

        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dlg.setContentView(sv);
        dlg.setCanceledOnTouchOutside(true);
        dlg.setOnDismissListener(d -> { if (done != null) done.onClosed(skip); });
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(0.45f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setWindowAnimations(R.style.ShortMenuAnim);
            DisplayMetrics dm = a.getResources().getDisplayMetrics();
            sheet.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int h = Math.min(sheet.getMeasuredHeight(), (int) (dm.heightPixels * 0.92f));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.gravity = Gravity.BOTTOM;
            w.setAttributes(lp);
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, h);
        }
        dlg.show();
    }

    private void toast(String m) { Toast.makeText(a, m, Toast.LENGTH_SHORT).show(); }

    private int cc(int resId) { return androidx.core.content.ContextCompat.getColor(a, resId); }

    private int dp(int v) { return Math.round(v * a.getResources().getDisplayMetrics().density); }
}

package com.familybook.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.TextView;

/**
 * ব্লাড গ্রুপ বাছাই — রেজিস্ট্রেশনের মতো: ৪টা করে আলাদা বক্সে (A+ A- B+ B- / O+ O- AB+ AB-)।
 * ড্রপডাউন লিস্ট নয়। প্রোফাইল পেজে ব্যবহার হয়।
 */
final class BloodPicker {
    private BloodPicker() { }

    interface OnPick { void on(String value); }

    private static final String[] ORDER = {"A+", "A-", "B+", "B-", "O+", "O-", "AB+", "AB-"};

    static void show(final Activity a, String current, final OnPick cb) {
        final float d = a.getResources().getDisplayMetrics().density;
        GridLayout grid = new GridLayout(a);
        grid.setColumnCount(4);
        int pad = Math.round(16 * d);
        grid.setPadding(pad, pad, pad, Math.round(6 * d));

        final AlertDialog[] dlg = new AlertDialog[1];
        for (final String b : ORDER) {
            TextView t = new TextView(a);
            t.setText(b);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(15);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            boolean sel = b.equals(current);
            t.setTextColor(sel ? Color.parseColor("#0055FF") : Color.parseColor("#111111"));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? Color.parseColor("#E8F0FE") : Color.WHITE);
            bg.setCornerRadius(3 * d);
            bg.setStroke(Math.round(d), sel ? Color.parseColor("#0055FF") : Color.parseColor("#B5B5B5"));
            t.setBackground(bg);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = Math.round(42 * d);
            int m = Math.round(4 * d);
            lp.setMargins(m, m, m, m);
            t.setOnClickListener((View v) -> {
                if (dlg[0] != null) dlg[0].dismiss();
                cb.on(b);
            });
            grid.addView(t, lp);
        }
        dlg[0] = new AlertDialog.Builder(a, R.style.FbAlertDialog)
                .setTitle("Blood group")
                .setView(grid)
                .setNegativeButton("Cancel", null)
                .setNeutralButton(current != null && !current.isEmpty() ? "Clear" : null,
                        (di, w) -> cb.on(""))
                .create();
        dlg[0].show();
    }
}

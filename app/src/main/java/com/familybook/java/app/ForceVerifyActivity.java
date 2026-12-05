package com.familybook.app;

import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

/**
 * Email verify না করে ৩ দিন পার হলে এই পেজ আটকে দেয়। Back চাপলে অ্যাপ ব্যাকগ্রাউন্ডে যায়, ফেরার উপায় নেই।
 * "Verify now" → ৮-ডিজিট কোড ইমেইলে → কোড মিললে অ্যাপ আবার চলে। চাইলে Log out করা যায়।
 */
public class ForceVerifyActivity extends AppCompatActivity {

    private TextView btnVerify;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EmailVerifyGate.showing = true;
        if (!SupabaseRest.isLoggedIn() || SupabaseRest.uid() == null) { finish(); return; }

        final float d = getResources().getDisplayMetrics().density;
        final String acc = SupabaseRest.email();

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setBackgroundColor(ContextCompat.getColor(this, R.color.d_bg));
        col.setPadding((int) (28 * d), (int) (64 * d), (int) (28 * d), (int) (28 * d));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_family_header);
        logo.setAdjustViewBounds(true);
        col.addView(logo, new LinearLayout.LayoutParams((int) (170 * d), -2));

        TextView title = new TextView(this);
        title.setText("Verify your email");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.d_text));
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = (int) (36 * d);
        col.addView(title, tl);

        TextView msg = new TextView(this);
        msg.setText("Your 3-day grace period is over. You must verify your email to keep using Family Book."
                + (acc == null ? "" : "\n\nWe'll send an 8-digit code to " + mask(acc) + "."));
        msg.setTextSize(15);
        msg.setGravity(Gravity.CENTER);
        msg.setTextColor(ContextCompat.getColor(this, R.color.d_sub));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2);
        ml.topMargin = (int) (14 * d);
        col.addView(msg, ml);

        btnVerify = new TextView(this);
        btnVerify.setText("Verify now");
        btnVerify.setTextColor(0xFFFFFFFF);
        btnVerify.setTextSize(17);
        btnVerify.setTypeface(null, Typeface.BOLD);
        btnVerify.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1565E8);
        bg.setCornerRadius(10 * d);
        btnVerify.setBackground(bg);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, (int) (50 * d));
        bl.topMargin = (int) (34 * d);
        col.addView(btnVerify, bl);

        TextView logout = new TextView(this);
        logout.setText("Log out");
        logout.setTextSize(15);
        logout.setGravity(Gravity.CENTER);
        logout.setTextColor(ContextCompat.getColor(this, R.color.d_sub));
        logout.setPadding(0, (int) (14 * d), 0, (int) (14 * d));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, -2);
        ll.topMargin = (int) (10 * d);
        col.addView(logout, ll);

        setContentView(col);

        btnVerify.setOnClickListener(v -> startVerify(acc));
        logout.setOnClickListener(v -> AuthRepo.logout(err -> {
            Intent i = new Intent(this, LoginActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            finish();
        }));

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { moveTaskToBack(true); }   // বন্ধ করা যাবে না
        });
    }

    private void startVerify(final String acc) {
        if (acc == null) { TopToast.show(this, "Please log in again"); return; }
        if (!Net.isOnline()) { TopToast.show(this, "No internet connection"); return; }
        btnVerify.setAlpha(0.6f);
        AuthRepo.sendLoginCode(acc, err -> {
            if (isFinishing()) return;
            btnVerify.setAlpha(1f);
            if (err != null) { TopToast.show(this, "Could not send code: " + err); return; }
            EmailCodeDialog.show(this, acc, true, new EmailCodeDialog.Listener() {
                @Override public void onVerified() {
                    EmailVerifyReminder.markVerified(ForceVerifyActivity.this);
                    TopToast.show(ForceVerifyActivity.this, "Email verified!");
                    finish();
                }
                @Override public void onCancel() { }
            });
        });
    }

    private static String mask(String mail) {
        int at = mail.indexOf('@');
        if (at <= 0) return mail;
        String local = mail.substring(0, at);
        return local.substring(0, Math.min(2, local.length())) + "..." + mail.substring(at);
    }

    @Override
    protected void onDestroy() {
        EmailVerifyGate.showing = false;
        super.onDestroy();
    }
}

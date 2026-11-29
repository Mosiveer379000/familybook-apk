package com.familybook.app;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;

/**
 * জন্মদিনের শুভেচ্ছার Like বাটনে চেপে ধরলে রিঅ্যাকশন বার (পোস্টের ReactionKit-এর হুবহু একই চেহারা ও আচরণ)।
 * পার্থক্য শুধু একটাই: বাছা রিঅ্যাকশন post_reactions-এ না গিয়ে picked কলব্যাকে আসে,
 * কলার সেটা birthday_wish_reactions-এ সেভ করে। ReactionKit অপরিবর্তিত।
 */
final class WishReactionBar {

    interface OnPicked { void on(String key); }

    private WishReactionBar() { }

    private static int dp(Activity a, int v) {
        return (int) (v * a.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static void play(Activity a, int resId) {
        try {
            final MediaPlayer mp = MediaPlayer.create(a, resId);
            if (mp == null) return;
            mp.setOnCompletionListener(MediaPlayer::release);
            mp.start();
        } catch (Exception ignored) { }
    }

    /** anchor (Like বাটন) এ ~0.35 সেকেন্ড চেপে ধরলে বার খোলে; সাধারণ ট্যাপ আগের মতোই কাজ করে */
    static void attach(final Activity act, final View anchor, final OnPicked picked) {
        if (act == null || anchor == null) return;
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] fired = {false};
        final float[] down = new float[2];
        final Runnable pressRun = () -> {
            fired[0] = true;
            if (anchor.getParent() != null) anchor.getParent().requestDisallowInterceptTouchEvent(true);
            anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            showBar(act, anchor, picked);
        };
        anchor.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                fired[0] = false;
                down[0] = e.getRawX();
                down[1] = e.getRawY();
                handler.postDelayed(pressRun, 350);
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (!fired[0] && (Math.abs(e.getRawX() - down[0]) > dp(act, 12)
                        || Math.abs(e.getRawY() - down[1]) > dp(act, 12))) {
                    handler.removeCallbacks(pressRun);
                }
                return fired[0];
            }
            if (action == MotionEvent.ACTION_UP) {
                handler.removeCallbacks(pressRun);
                if (fired[0]) { fired[0] = false; return true; }
                return false;
            }
            if (action == MotionEvent.ACTION_CANCEL) handler.removeCallbacks(pressRun);
            return false;
        });
    }

    private static void showBar(final Activity act, final View anchor, final OnPicked picked) {
        play(act, R.raw.react_open);
        final FrameLayout overlay = new FrameLayout(act);
        overlay.setClickable(true);
        overlay.setFocusableInTouchMode(true);
        final Runnable dismiss = () -> {
            ViewGroup p = (ViewGroup) overlay.getParent();
            if (p != null) p.removeView(overlay);
        };
        overlay.setOnClickListener(v -> dismiss.run());
        overlay.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                dismiss.run();
                return true;
            }
            return false;
        });

        final LinearLayout bar = new LinearLayout(act);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(act, 6), dp(act, 4), dp(act, 6), dp(act, 4));
        bar.setElevation((float) dp(act, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(androidx.core.content.ContextCompat.getColor(act, R.color.c_bg));
        bg.setCornerRadius((float) dp(act, 24));
        bg.setStroke(dp(act, 1), androidx.core.content.ContextCompat.getColor(act, R.color.c_stroke));
        bar.setBackground(bg);
        bar.setVisibility(View.INVISIBLE);

        for (final String key : ReactionKit.POST_KEYS) {
            ImageView iv = new ImageView(act);
            ReactionKit.setIcon(iv, key);
            iv.setPadding(dp(act, 3), dp(act, 3), dp(act, 3), dp(act, 3));
            iv.setOnClickListener(v -> {
                dismiss.run();
                if (!Net.check(act)) return;
                ReactionKit.playSelect(act, key);
                if (picked != null) picked.on(key);
            });
            bar.addView(iv, new LinearLayout.LayoutParams(dp(act, 38), dp(act, 38)));
        }
        overlay.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        try {
            act.addContentView(overlay, new ViewGroup.LayoutParams(-1, -1));
            overlay.requestFocus();
        } catch (Exception e) {
            Toast.makeText(act, "Reaction error: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        overlay.post(() -> {
            int[] a = new int[2];
            int[] o = new int[2];
            anchor.getLocationOnScreen(a);
            overlay.getLocationOnScreen(o);
            int w = bar.getWidth();
            int h = bar.getHeight();
            int x = Math.max(dp(act, 8), Math.min(a[0] - o[0], overlay.getWidth() - w - dp(act, 8)));
            int y = (a[1] - o[1]) - h - dp(act, 8);
            if (y < dp(act, 8)) y = (a[1] - o[1]) + anchor.getHeight() + dp(act, 8);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) bar.getLayoutParams();
            lp.gravity = Gravity.NO_GRAVITY;
            lp.leftMargin = x;
            lp.topMargin = y;
            bar.setLayoutParams(lp);
            bar.setVisibility(View.VISIBLE);
        });
    }
}

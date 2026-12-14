package com.familybook.app;

import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * Extend this instead of AppCompatActivity in EVERY screen.
 * Bell icon is shown ONLY in a screen's own white header via bindBell(); never in the blue toolbar.
 * If your layout has a Toolbar with id "toolbar", it is set up automatically.
 *
 * নতুন নোটিফিকেশন: প্রতি ১৫ সেকেন্ডে সার্ভারে জিজ্ঞেস করা হয় (পরে Realtime যোগ করা যাবে)।
 */
public class BaseActivity extends AppCompatActivity {

    private static final long POLL_MS = 15000;

    private TextView badgeView;
    private int unreadCount = 0;

    private final Handler poller = new Handler(Looper.getMainLooper());
    private final Runnable pollTask = this::fetchUnread;
    private boolean polling = false;
    private int gen = 0;

    @Override
    public void setContentView(int layoutResID) {
        super.setContentView(layoutResID);
        setupToolbar();
    }

    @Override
    public void setContentView(View view) {
        super.setContentView(view);
        setupToolbar();
    }

    /**
     * স্ট্যাটাস বার সবসময় দেখা যাবে: সময়, নেটওয়ার্ক, ওয়াইফাই, ব্যাটারি ও নোটিফিকেশন প্যানেল।
     * ডিফল্ট রং: লাইট মোডে সাদা (গাঢ় আইকন), ডার্ক মোডে কালো (সাদা আইকন)।
     * কোনো স্ক্রিন নিজের রং চাইলে onCreate-এ setStatusBarColor দিলে সেটাই থাকে।
     */
    private void showStatusBar() {
        try {
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            if (c != null) c.show(WindowInsetsCompat.Type.statusBars());
        } catch (Exception ignored) {}
    }

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            boolean night = (getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().setStatusBarColor(night ? 0xFF18191A : 0xFFFFFFFF);
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            if (c != null) c.setAppearanceLightStatusBars(!night);
        } catch (Exception ignored) {}
        showStatusBar();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) showStatusBar();
    }

    private void setupToolbar() {
        Toolbar tb = findViewById(R.id.toolbar);
        if (tb == null) return;
        if (getSupportActionBar() == null) {
            setSupportActionBar(tb);
        } else {
            tb.setVisibility(View.GONE); // theme already has an ActionBar
        }
    }

    /** Use when your screen has its own custom header (no Toolbar menu). */
    protected void bindBell(View container, TextView badge) {
        badgeView = badge;
        container.setOnClickListener(v -> {
            if (!(this instanceof NotificationActivity)) {
                startActivity(new Intent(this, NotificationActivity.class));
            }
        });
        updateBadge();
    }

    @Override
    protected void onStart() {
        super.onStart();
        refreshUnreadNow();
    }

    @Override
    protected void onStop() {
        super.onStop();
        polling = false;
        gen++;
        poller.removeCallbacksAndMessages(null);
    }

    /** এখনই unread সংখ্যা আনে এবং আবার প্রতি ১৫ সেকেন্ডে আনা শুরু করে */
    protected void refreshUnreadNow() {
        poller.removeCallbacksAndMessages(null);
        polling = true;
        gen++;
        fetchUnread();
    }

    private void fetchUnread() {
        if (!polling) return;
        final int g = gen;
        final String uid = SupabaseRest.uid();
        if (uid == null) {
            unreadCount = 0;
            updateBadge();
            poller.postDelayed(pollTask, POLL_MS);
            return;
        }
        ShortNotices.check(false);
        String path = "/rest/v1/notifications?user_id=eq." + uid
                + "&select=id,is_read,type&order=created_at.desc&limit=100";
        SupabaseRest.call("GET", path, null, null, true, r -> {
            if (!polling || g != gen) return;   // স্ক্রিন বন্ধ বা নতুন চক্র শুরু হয়েছে
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    int c = 0;
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.optJSONObject(i);
                        if (o != null && !o.optBoolean("is_read", false)) c++;
                    }
                    final int dbCount = c;
                    unreadCount = dbCount + BirthdayToday.badgeExtra(this);
                    handleNewForSound(a, uid);
                    updateBadge();
                    BirthdayToday.load(false, l -> BirthdayToday.loadSelf(() -> {
                        if (!polling || g != gen) return;
                        unreadCount = dbCount + BirthdayToday.badgeExtra(this);
                        updateBadge();
                    }));
                } catch (Exception ignored) { }
            }
            poller.postDelayed(pollTask, POLL_MS);
        });
    }

    // ---- sound for NEW notifications (only while app is open) ----
    private static final Set<String> knownIds = new HashSet<>();
    private static String knownUid = null;

    private void handleNewForSound(JSONArray a, String uid) {
        boolean first = !uid.equals(knownUid);
        if (first) { knownIds.clear(); knownUid = uid; }
        boolean fresh = false, freshWarning = false;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            boolean isNew = knownIds.add(o.optString("id", ""));
            if (isNew && !first && !o.optBoolean("is_read", false)) {
                fresh = true;
                if ("warning".equalsIgnoreCase(o.optString("type", ""))) freshWarning = true;
            }
        }
        if (freshWarning) playWarningSound();   // Community Standards ওয়ার্নিং: আলাদা সাউন্ড (res/raw/warning_sfx.mp3)
        else if (fresh) playSound();
    }

    private void playWarningSound() {
        try {
            final android.media.MediaPlayer mp = android.media.MediaPlayer.create(getApplicationContext(), R.raw.warning_sfx);
            if (mp == null) { playSound(); return; }
            mp.setOnCompletionListener(android.media.MediaPlayer::release);
            mp.setOnErrorListener((p, w, e) -> { p.release(); return true; });
            mp.start();
        } catch (Exception e) {
            playSound();
        }
    }

    private void playSound() {
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            RingtoneManager.getRingtone(getApplicationContext(), uri).play();
        } catch (Exception ignored) {}
    }

    private void updateBadge() {
        if (badgeView == null) return;
        if (unreadCount <= 0) {
            badgeView.setVisibility(View.GONE);
        } else {
            badgeView.setText(unreadCount > 9 ? "9+" : String.valueOf(unreadCount));
            badgeView.setVisibility(View.VISIBLE);
        }
    }
}

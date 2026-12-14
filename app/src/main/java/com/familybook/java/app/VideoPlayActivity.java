package com.familybook.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.*;

import org.json.JSONArray;

/** ফিডের লং ভিডিও চালায় */
public class VideoPlayActivity extends BaseActivity {
    static void open(Context c, String postId) {
        c.startActivity(new Intent(c, VideoPlayActivity.class).putExtra("post_id", postId));
    }

    private VideoView video;
    private android.media.MediaPlayer curMp;
    private TextView soundBtn;

    /** সাউন্ড অবস্থা ফিড/Short/শেয়ার করা ভিডিওর সাথে এক */
    private void applyVolume() {
        float v = ShortPlayerView.muted ? 0f : 1f;
        if (curMp != null) try { curMp.setVolume(v, v); } catch (Exception ignored) { }
        if (soundBtn != null) soundBtn.setText(ShortPlayerView.muted ? "\uD83D\uDD07" : "\uD83D\uDD0A");
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(Color.BLACK);
        video = new VideoView(this);
        box.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        soundBtn = new TextView(this);
        soundBtn.setTextSize(18);
        soundBtn.setGravity(Gravity.CENTER);
        soundBtn.setTextColor(Color.WHITE);
        android.graphics.drawable.GradientDrawable sb = new android.graphics.drawable.GradientDrawable();
        sb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        sb.setColor(0x80000000);
        soundBtn.setBackground(sb);
        float dn = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(Math.round(40 * dn), Math.round(40 * dn), Gravity.TOP | Gravity.END);
        slp.setMargins(0, Math.round(36 * dn), Math.round(14 * dn), 0);
        box.addView(soundBtn, slp);
        ShortPlayerView.initSound(this);
        soundBtn.setOnClickListener(v -> { ShortPlayerView.muted = !ShortPlayerView.muted; applyVolume(); });
        applyVolume();
        setContentView(box);
        MediaController mc = new MediaController(this);
        mc.setAnchorView(video);
        video.setMediaController(mc);

        String path = "/rest/v1/posts?id=eq." + getIntent().getStringExtra("post_id") + "&select=video_key";
        SupabaseRest.call("GET", path, null, null, true, r -> {
            String key = "";
            try { key = new JSONArray(r.body).getJSONObject(0).getString("video_key"); }
            catch (Exception ignored) { }
            if (!r.ok() || key.isEmpty()) { fail(); return; }
            Media.readUrl(key, (url, err) -> {
                if (err != null || url == null) { fail(); return; }
                if (isFinishing()) return;
                ShortPlayerView.initSound(this);
                video.setOnPreparedListener(mp -> {
                    curMp = mp;
                    applyVolume();
                });
                video.setVideoURI(Uri.parse(url));
                video.start();
            });
        });
    }

    private void fail() {
        Toast.makeText(this, "Couldn't play this video", Toast.LENGTH_SHORT).show();
        finish();
    }
}

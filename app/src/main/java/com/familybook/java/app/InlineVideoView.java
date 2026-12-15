package com.familybook.app;

import android.content.Context;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.Gravity;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.VideoView;

import org.json.JSONArray;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * শেয়ার করা লং ভিডিওর কার্ড: থাম্বনেইল + প্লে আইকন; Settings > Media-তে Autoplay চালু থাকলে
 * স্ক্রিনে বেশি দেখা গেলে নিজে থেকে (মিউট করে, লুপে) চলে। ট্যাপে VideoPlayActivity (ফুল-স্ক্রিন, সাউন্ডসহ)।
 */
final class InlineVideoView extends FrameLayout {
    private static final Map<String, String> URLS = new ConcurrentHashMap<>();   // postId -> প্লে URL

    private static final java.util.Set<InlineVideoView> ALL =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private final ImageView thumb;
    private final ImageView playIcon;
    private final VideoView video;
    private final TextView muteBtn;
    private MediaPlayer curMp;
    private String postId;
    private boolean wanted;      // play() ডাকা হয়েছে (চলছে বা লোড হচ্ছে)
    private int token;           // পুরনো লোডের উত্তর বাতিল করতে

    InlineVideoView(Context c) {
        super(c);
        setBackgroundColor(Color.BLACK);
        ALL.add(this);
        video = new VideoView(c);
        video.setVisibility(INVISIBLE);
        addView(video, new LayoutParams(-1, -1, Gravity.CENTER));
        thumb = new ImageView(c);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(thumb, new LayoutParams(-1, -1));
        playIcon = new ImageView(c);
        playIcon.setImageResource(android.R.drawable.ic_media_play);
        addView(playIcon, new LayoutParams(-2, -2, Gravity.CENTER));
        // মিউট বাটন: ফিডের Short কার্ডের মতোই; সাউন্ড অবস্থা সব ভিডিওর সাথে এক (ShortPlayerView.muted)
        ShortPlayerView.initSound(c);
        float d = c.getResources().getDisplayMetrics().density;
        muteBtn = new TextView(c);
        muteBtn.setTextSize(16);
        muteBtn.setGravity(Gravity.CENTER);
        muteBtn.setTextColor(Color.WHITE);
        GradientDrawable mb = new GradientDrawable();
        mb.setShape(GradientDrawable.OVAL);
        mb.setColor(0x80000000);
        muteBtn.setBackground(mb);
        LayoutParams mlp = new LayoutParams(Math.round(36 * d), Math.round(36 * d), Gravity.BOTTOM | Gravity.END);
        mlp.setMargins(0, 0, Math.round(10 * d), Math.round(10 * d));
        addView(muteBtn, mlp);
        refreshMute();
        muteBtn.setOnClickListener(v -> {
            ShortPlayerView.muted = !ShortPlayerView.muted;
            applyVolume();
            refreshMute();
        });
        setOnClickListener(v -> {
            AutoplayGuard.hold();   // অন্য পেজে যাওয়ার মুহূর্তে autoplay যেন আবার না চলে
            stop();
            if (postId != null) VideoPlayActivity.open(getContext(), postId);
        });
    }

    /** থাম্বনেইল দেখায়; আগের ভিডিও চললে থামায় */
    void bind(String origPostId) {
        if (origPostId != null && origPostId.equals(postId) && wanted) return;   // চলছে — আবার আঁকলেও থামে না
        if (origPostId == null || !origPostId.equals(postId)) stop();
        postId = origPostId;
        PostImage.bindFirst(thumb, origPostId);
        thumb.setVisibility(VISIBLE);
        playIcon.setVisibility(VISIBLE);
    }

    boolean isWanted() { return wanted; }

    /** চলা/লোড হওয়া সব লং ভিডিও কার্ড থামায় (পেজ ছাড়লে) */
    static void stopAll() {
        for (InlineVideoView v : new java.util.ArrayList<>(ALL)) if (v.wanted) v.stop();
    }

    void play() {
        if (postId == null || wanted) return;
        wanted = true;
        final int my = ++token;
        final String id = postId;
        String url = URLS.get(id);
        if (url != null) { start(url, my); return; }
        SupabaseRest.call("GET", "/rest/v1/posts?id=eq." + id + "&select=video_key", null, null, true, r -> {
            String key = "";
            try { key = new JSONArray(r.body).getJSONObject(0).getString("video_key"); }
            catch (Exception ignored) { }
            if (!r.ok() || key.isEmpty() || my != token) { if (my == token) wanted = false; return; }
            Media.readUrl(key, (u, err) -> {
                if (err != null || u == null || my != token) { if (my == token) wanted = false; return; }
                URLS.put(id, u);
                start(u, my);
            });
        });
    }

    private void start(String url, final int my) {
        if (my != token || !isAttachedToWindow()) { if (my == token) wanted = false; return; }
        video.setOnPreparedListener((MediaPlayer mp) -> {
            if (my != token) return;
            curMp = mp;
            applyVolume();               // সাউন্ড/মিউট: Settings > Media ও মিউট বাটনের অবস্থা অনুযায়ী
            mp.setLooping(true);
            video.setVisibility(VISIBLE);
            thumb.setVisibility(GONE);
            playIcon.setVisibility(GONE);
            video.start();
        });
        video.setOnErrorListener((mp, w, e) -> { if (my == token) stop(); return true; });
        video.setVideoURI(Uri.parse(url));
    }

    private void applyVolume() {
        if (curMp == null) return;
        float v = ShortPlayerView.muted ? 0f : 1f;
        try { curMp.setVolume(v, v); } catch (Exception ignored) { }
    }

    private void refreshMute() {
        muteBtn.setText(ShortPlayerView.muted ? "🔇" : "🔊");
    }

    void stop() {
        curMp = null;
        token++;
        wanted = false;
        try { video.stopPlayback(); } catch (Exception ignored) { }
        video.setVisibility(INVISIBLE);
        thumb.setVisibility(VISIBLE);
        playIcon.setVisibility(VISIBLE);
        refreshMute();
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}

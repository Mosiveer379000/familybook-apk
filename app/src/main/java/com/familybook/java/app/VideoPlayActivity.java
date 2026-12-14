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

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout box = new FrameLayout(this);
        box.setBackgroundColor(Color.BLACK);
        video = new VideoView(this);
        box.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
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

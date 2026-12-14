package com.familybook.app;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.*;

import org.json.JSONObject;

import java.io.*;

/** লং ভিডিও (সর্বোচ্চ ৩ মিনিট): গ্যালারি থেকে বাছাই → R2 → posts (video_key + থাম্বনেইল) */
public class LongVideoActivity extends BaseActivity {
    static final String PHRASE = "uploaded a video";
    private static final int PICK = 71;
    private static final long MAX_MS = 181_000L, MAX_BYTES = 150L * 1024 * 1024;

    private File file;
    private byte[] thumb;
    private boolean busy;
    private EditText caption;
    private ImageView preview;
    private TextView status;
    private Button choose, post;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int p = Math.round(16 * getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(p, p * 3, p, p);
        box.setBackgroundColor(Color.WHITE);

        TextView title = new TextView(this);
        title.setText("Upload video (max 3 minutes)");
        title.setTextSize(18);
        title.setTextColor(Color.BLACK);
        box.addView(title);
        caption = new EditText(this);
        caption.setHint("Write something about your video");
        caption.setTextColor(Color.BLACK);
        caption.setHintTextColor(Color.GRAY);
        box.addView(caption);
        preview = new ImageView(this);
        preview.setAdjustViewBounds(true);
        box.addView(preview, new LinearLayout.LayoutParams(-1, p * 16));
        status = new TextView(this);
        status.setTextColor(Color.DKGRAY);
        box.addView(status);
        choose = new Button(this);
        choose.setText("Choose video");
        choose.setOnClickListener(v -> pick());
        box.addView(choose);
        post = new Button(this);
        post.setText("Post");
        post.setEnabled(false);
        post.setOnClickListener(v -> upload());
        box.addView(post);
        setContentView(box);
        if (b == null) pick();
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, PICK);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        file = null;
        setBusy(true, "Preparing video…");
        new Thread(() -> {
            String err = null;
            File f = new File(getCacheDir(), "long_" + System.currentTimeMillis() + ".mp4");
            Bitmap frame = null;
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(f)) {
                byte[] buf = new byte[65536];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) throw new IOException("Video is larger than 150 MB");
                    out.write(buf, 0, n);
                }
                out.flush();
                MediaMetadataRetriever mr = new MediaMetadataRetriever();
                mr.setDataSource(f.getAbsolutePath());
                long ms = Long.parseLong(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                if (ms > MAX_MS) throw new IOException("Video must be 3 minutes or shorter");
                frame = mr.getFrameAtTime(Math.min(1000, ms) * 1000);
                mr.release();
                if (frame == null) throw new IOException("Couldn't read this video");
            } catch (Exception e) {
                err = e.getMessage();
                f.delete();
            }
            final String error = err;
            final Bitmap bm = frame;
            runOnUiThread(() -> {
                if (error != null) { setBusy(false, error); return; }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.JPEG, 82, bo);
                thumb = bo.toByteArray();
                file = f;
                preview.setImageBitmap(bm);
                setBusy(false, "Ready to post");
            });
        }).start();
    }

    private void setBusy(boolean on, String text) {
        busy = on;
        status.setText(text);
        choose.setEnabled(!on);
        post.setEnabled(!on && file != null);
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void upload() {
        final String me = SupabaseRest.uid();
        if (me == null || file == null) return;
        setBusy(true, "Uploading 0%");
        UploadQuota.load(q -> {
            if (q.videoFull()) { setBusy(false, UploadQuota.LIMIT_MSG); return; }
            String name = System.currentTimeMillis() + "_long.mp4";
            Media.uploadFile(file, "video", name, "video/mp4", (vkey, err) -> {
                if (err != null || vkey == null) { setBusy(false, "Upload failed: " + err); return; }
                Media.upload(thumb, "post", System.currentTimeMillis() + "_video.jpg", "image/jpeg", (tkey, terr) -> {
                    if (terr != null || tkey == null) { setBusy(false, "Upload failed: " + terr); return; }
                    insert(me, vkey, tkey);
                });
            }, (sent, total) -> runOnUiThread(() -> {
                if (total > 0 && busy) status.setText("Uploading " + (sent * 100 / total) + "%");
            }));
        });
    }

    private void insert(String me, String vkey, String tkey) {
        try {
            JSONObject row = new JSONObject()
                    .put("user_id", me)
                    .put("text", caption.getText().toString().trim())
                    .put("privacy", "public")
                    .put("image_key", tkey)
                    .put("video_key", vkey)
                    .put("activity", ProfilePhotoPost.MARK + PHRASE);
            SupabaseRest.call("POST", "/rest/v1/posts", row.toString(), "return=minimal", true, r -> {
                if (!r.ok()) { setBusy(false, "Couldn't post: " + SupabaseRest.errorText(r)); return; }
                file.delete();
                PostExtras.load(null);
                Toast.makeText(this, "Video posted", Toast.LENGTH_SHORT).show();
                finish();
            });
        } catch (Exception e) {
            setBusy(false, "Couldn't post the video");
        }
    }

    @Override public void onBackPressed() {
        if (busy) Toast.makeText(this, "Please wait, video is uploading", Toast.LENGTH_SHORT).show();
        else super.onBackPressed();
    }
}

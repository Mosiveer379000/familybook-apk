package com.familybook.app;

import android.annotation.SuppressLint;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Size;
import android.content.ContentUris;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Long video (max 3 minutes): assets/long_video/video_picker.html -> video_settings.html in a WebView.
 *
 * HTML <-> Java (window.FBVideo):
 *   publish(json) : {name, caption, hashtags[], privacy, trimStart, trimEnd, thumb(dataURL)}
 *                   uploads the video chosen in the picker (R2) and inserts the post.
 * Java -> HTML:
 *   fbVideoProgress(text) : progress text for the Post button
 *   fbVideoDone(ok, msg)  : result (on success the screen closes itself)
 * The picker's "Open Phone Gallery" input opens the system video chooser (onShowFileChooser).
 */
public class LongVideoActivity extends BaseActivity {
    static final String PHRASE = "uploaded a video";

    private static final String PICKER_URL = "file:///android_asset/long_video/video_picker.html";
    private static final String SETTINGS_PAGE = "video_settings.html";
    private static final int REQ_PICK = 71, REQ_PERM = 72;
    private static final long MIN_MS = 90_000L;
    private final Map<String, String> thumbCache = new java.util.concurrent.ConcurrentHashMap<>();   // gallery id -> jpeg data URL
    private int galleryGen;
    private static final long MAX_SEC = 180L, MAX_BYTES = 300L * 1024 * 1024;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Map<String, Uri> picked = new java.util.concurrent.ConcurrentHashMap<>();   // file name -> content Uri (from the chooser)
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private boolean busy, destroyed;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!SupabaseRest.isLoggedIn() || SupabaseRest.uid() == null) { finish(); return; }

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setTextZoom(100);
        web.setBackgroundColor(0xFF242120);

        web.setWebViewClient(new WebGuard.Client() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !r.getUrl().toString().startsWith("file:///android_asset/");
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    Intent pick = p.createIntent();
                    if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    startActivityForResult(pick, REQ_PICK);
                } catch (Throwable e) { fileCb = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "FBVideo");
        web.loadUrl(PICKER_URL);
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || fileCb == null) return;
        Uri[] r = WebChromeClient.FileChooserParams.parseResult(res, data);
        if (r != null) for (Uri u : r) {
            String n = displayName(u);
            if (n != null) picked.put(n, u);
        }
        fileCb.onReceiveValue(r);
        fileCb = null;
    }

    private String displayName(Uri u) {
        try (Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        String p = u.getLastPathSegment();
        return p == null ? null : p.substring(p.lastIndexOf('/') + 1);
    }

    // ------------------------------------------------------------------ phone gallery (videos >= 1:30)

    private String videoPerm() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_VIDEO : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    private void startGallery() {
        if (destroyed) return;
        if (checkSelfPermission(videoPerm()) == PackageManager.PERMISSION_GRANTED) { loadGalleryNow(); return; }
        requestPermissions(new String[]{videoPerm()}, REQ_PERM);
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_PERM || destroyed) return;
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (ok) loadGalleryNow();
        else {
            Toast.makeText(this, "Allow video access to see your gallery", Toast.LENGTH_LONG).show();
            if (web != null) web.evaluateJavascript("window.fbGalleryDenied&&fbGalleryDenied()", null);
        }
    }

    private void loadGalleryNow() {
        final int gen = ++galleryGen;
        new Thread(() -> {
            final List<long[]> ids = new ArrayList<>();
            final JSONArray arr = new JSONArray();
            Uri base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            String[] cols = {MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.DURATION, MediaStore.Video.Media.BUCKET_DISPLAY_NAME};
            try (Cursor c = getContentResolver().query(base, cols,
                    MediaStore.Video.Media.DURATION + ">=?", new String[]{String.valueOf(MIN_MS)},
                    MediaStore.Video.Media.DATE_ADDED + " DESC")) {
                int n = 0;
                while (c != null && c.moveToNext() && n < 300) {
                    long id = c.getLong(0);
                    String name = c.getString(1);
                    long dur = c.getLong(2);
                    String album = c.getString(3);
                    if (name == null || dur < MIN_MS) continue;
                    Uri u = ContentUris.withAppendedId(base, id);
                    picked.put(name, u);
                    JSONObject o = new JSONObject();
                    o.put("id", "g_" + id);
                    o.put("name", name);
                    o.put("album", album == null ? "Gallery" : album);
                    o.put("duration", dur / 1000.0);
                    arr.put(o);
                    ids.add(new long[]{id});
                    n++;
                }
            } catch (Exception ignored) { }
            final String json = arr.toString();
            h.post(() -> {
                if (destroyed || web == null || gen != galleryGen) return;
                web.evaluateJavascript("window.fbGallery&&fbGallery(" + json + ")", null);
            });
            for (long[] i : ids) {
                if (destroyed || gen != galleryGen) return;
                final String key = "g_" + i[0];
                String data;
                data = thumbCache.get(key);
                if (data == null) {
                    try {
                        Uri u = ContentUris.withAppendedId(base, i[0]);
                        Bitmap bm;
                        if (Build.VERSION.SDK_INT >= 29) bm = getContentResolver().loadThumbnail(u, new Size(300, 410), null);
                        else bm = MediaStore.Video.Thumbnails.getThumbnail(getContentResolver(), i[0], MediaStore.Video.Thumbnails.MINI_KIND, null);
                        if (bm == null) continue;
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        bm.compress(Bitmap.CompressFormat.JPEG, 70, bo);
                        data = "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
                        thumbCache.put(key, data);
                    } catch (Throwable e) { continue; }
                }
                final String js = "window.fbGalleryThumb&&fbGalleryThumb(" + JSONObject.quote(key) + "," + JSONObject.quote(data) + ")";
                h.post(() -> { if (!destroyed && web != null && gen == galleryGen) web.evaluateJavascript(js, null); });
            }
        }).start();
    }

    // ------------------------------------------------------------------ bridge

    private final class Bridge {
        @JavascriptInterface public void loadGallery() {
            h.post(() -> startGallery());
        }
        @JavascriptInterface public void publish(final String json) {
            h.post(() -> startPublish(json));
        }
    }

    private void startPublish(String json) {
        if (busy || destroyed) return;
        final String me = SupabaseRest.uid();
        JSONObject o;
        try { o = new JSONObject(json); } catch (Exception e) { done(false, "Couldn't read the video details"); return; }
        final Uri uri = picked.get(o.optString("name"));
        if (me == null || uri == null) { done(false, "Please choose the video again"); return; }

        final String text = buildText(o);
        final String privacy = privacyOf(o.optString("privacy"));
        final long startMs = Math.max(0, o.optLong("trimStart", 0)) * 1000L;
        final long endMs = Math.max(0, o.optLong("trimEnd", 0)) * 1000L;
        final String thumbUrl = o.optString("thumb", "");

        setBusy(true);
        progress("Preparing video…");
        new Thread(() -> {
            File src = new File(getCacheDir(), "long_src_" + System.currentTimeMillis() + ".mp4");
            File out = null;
            byte[] thumb = null;
            String err = null;
            try {
                copy(uri, src);
                MediaMetadataRetriever mr = new MediaMetadataRetriever();
                mr.setDataSource(src.getAbsolutePath());
                long ms = Long.parseLong(mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
                String rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                int rotation = rot == null ? 0 : Integer.parseInt(rot);

                long from = Math.min(startMs, Math.max(0, ms - 1000));
                long to = endMs > from ? Math.min(endMs, ms) : ms;
                if (to - from > MAX_SEC * 1000L) to = from + MAX_SEC * 1000L;   // 3-minute cap
                out = src;
                if (from > 0 || to < ms - 500) {
                    File t = new File(getCacheDir(), "long_" + System.currentTimeMillis() + ".mp4");
                    trim(src, t, from * 1000L, to * 1000L, rotation);
                    out = t;
                }

                if (thumbUrl.startsWith("data:image")) {
                    byte[] raw = Base64.decode(thumbUrl.substring(thumbUrl.indexOf(',') + 1), Base64.DEFAULT);
                    Bitmap bm = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                    if (bm != null) thumb = jpeg(bm);
                }
                if (thumb == null) {
                    Bitmap f = mr.getFrameAtTime(Math.min(1000, ms) * 1000);
                    if (f == null) throw new IOException("Couldn't read this video");
                    thumb = jpeg(f);
                }
                mr.release();
            } catch (Exception e) {
                err = e.getMessage() == null ? "Couldn't prepare this video" : e.getMessage();
            }
            if (out != src) src.delete();
            final String error = err;
            final File file = out;
            final byte[] th = thumb;
            h.post(() -> {
                if (destroyed) { if (file != null) file.delete(); return; }
                if (error != null) { if (file != null) file.delete(); done(false, error); return; }
                upload(me, file, th, text, privacy);
            });
        }).start();
    }

    private void upload(final String me, final File file, final byte[] thumb, final String text, final String privacy) {
        progress("Uploading 0%");
        UploadQuota.load(q -> {
            if (q.videoFull()) { file.delete(); done(false, UploadQuota.LIMIT_MSG); return; }
            String name = System.currentTimeMillis() + "_long.mp4";
            Media.uploadFile(file, "video", name, "video/mp4", (vkey, err) -> {
                if (err != null || vkey == null) { file.delete(); done(false, "Upload failed: " + err); return; }
                Media.upload(thumb, "post", System.currentTimeMillis() + "_video.jpg", "image/jpeg", (tkey, terr) -> {
                    if (terr != null || tkey == null) { file.delete(); done(false, "Upload failed: " + terr); return; }
                    insert(me, file, vkey, tkey, text, privacy);
                });
            }, (sent, total) -> runOnUiThread(() -> {
                if (total > 0 && busy) progress("Uploading " + (sent * 100 / total) + "%");
            }));
        });
    }

    private void insert(String me, File file, String vkey, String tkey, String text, String privacy) {
        try {
            JSONObject row = new JSONObject()
                    .put("user_id", me)
                    .put("text", text)
                    .put("privacy", privacy)
                    .put("image_key", tkey)
                    .put("video_key", vkey)
                    .put("activity", ProfilePhotoPost.MARK + PHRASE);
            SupabaseRest.call("POST", "/rest/v1/posts", row.toString(), "return=minimal", true, r -> {
                if (!r.ok()) { done(false, "Couldn't post: " + SupabaseRest.errorText(r)); return; }
                file.delete();
                PostExtras.load(null);
                Toast.makeText(this, "Video posted", Toast.LENGTH_SHORT).show();
                setBusy(false);
                finish();
            });
        } catch (Exception e) {
            done(false, "Couldn't post the video");
        }
    }

    // ------------------------------------------------------------------ helpers

    private static String buildText(JSONObject o) {
        StringBuilder sb = new StringBuilder(o.optString("caption", "").trim());
        JSONArray tags = o.optJSONArray("hashtags");
        if (tags != null) for (int i = 0; i < tags.length(); i++) {
            String t = tags.optString(i, "").replace("#", "").trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(i == 0 && o.optString("caption", "").trim().length() > 0 ? "\n" : " ");
            sb.append('#').append(t);
        }
        return sb.toString();
    }

    private static String privacyOf(String p) {
        return "Friends".equals(p) ? "friends" : "Only Me".equals(p) ? "me" : "public";
    }

    private static byte[] jpeg(Bitmap bm) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, 82, bo);
        return bo.toByteArray();
    }

    private void copy(Uri uri, File to) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(to)) {
            if (in == null) throw new IOException("Couldn't open this video");
            byte[] buf = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("Video is too large");
                out.write(buf, 0, n);
            }
        }
    }

    /** Lossless cut [fromUs, toUs] (starts at the nearest earlier keyframe). */
    private static void trim(File in, File out, long fromUs, long toUs, int rotation) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mux = null;
        boolean started = false;
        try {
            ex.setDataSource(in.getAbsolutePath());
            mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            mux.setOrientationHint(rotation);
            int n = ex.getTrackCount();
            int[] map = new int[n];
            int maxSize = 1 << 20;
            for (int i = 0; i < n; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && (mime.startsWith("video/") || mime.startsWith("audio/"))) {
                    ex.selectTrack(i);
                    map[i] = mux.addTrack(f);
                    if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) maxSize = Math.max(maxSize, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
                } else map[i] = -1;
            }
            ex.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            mux.start();
            started = true;
            ByteBuffer buf = ByteBuffer.allocate(maxSize);
            android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
            long base = -1;
            while (true) {
                buf.clear();
                int size = ex.readSampleData(buf, 0);
                if (size < 0) break;
                long t = ex.getSampleTime();
                if (t > toUs) break;
                int tr = ex.getSampleTrackIndex();
                if (map[tr] >= 0) {
                    if (base < 0) base = t;
                    info.set(0, size, Math.max(0, t - base), ex.getSampleFlags());
                    mux.writeSampleData(map[tr], buf, info);
                }
                ex.advance();
            }
        } catch (RuntimeException e) {
            throw new IOException("Couldn't trim this video");
        } finally {
            try { if (mux != null) { if (started) mux.stop(); mux.release(); } } catch (Exception ignored) { }
            ex.release();
        }
    }

    private void setBusy(boolean on) {
        busy = on;
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void progress(String t) {
        if (web != null) web.evaluateJavascript("window.fbVideoProgress&&fbVideoProgress(" + JSONObject.quote(t) + ")", null);
    }

    private void done(boolean ok, String msg) {
        setBusy(false);
        if (web != null) web.evaluateJavascript("window.fbVideoDone&&fbVideoDone(" + ok + "," + JSONObject.quote(msg == null ? "" : msg) + ")", null);
    }

    @Override public void onBackPressed() {
        if (busy) { Toast.makeText(this, "Please wait, video is uploading", Toast.LENGTH_SHORT).show(); return; }
        String u = web == null ? null : web.getUrl();
        if (u != null && u.endsWith(SETTINGS_PAGE)) web.loadUrl(PICKER_URL);   // settings -> picker, selection is kept
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        destroyed = true;
        h.removeCallbacksAndMessages(null);
        if (fileCb != null) { fileCb.onReceiveValue(null); fileCb = null; }
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}

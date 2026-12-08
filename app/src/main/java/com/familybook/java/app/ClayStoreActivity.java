package com.familybook.app;

import android.app.DownloadManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.graphics.Color;
import android.view.View;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/** ClayStore: HTML স্টোর WebView-তে। ডাউনলোড/ইনস্টল/আপডেট সবই এখানে (পুরোনো আপডেট পপআপ আর নেই) */
public class ClayStoreActivity extends AppCompatActivity {

    public static final String EXTRA_APP = "app";
    public static final String SELF_REPO = "familybook-apk";
    /** ClayStore HTML অ্যাপের assets/claystore/ ফোল্ডারে (index.html, app.js, style.css, clay_logo.png) */
    private static final String STORE_URL = "file:///android_asset/claystore/index.html";
    private static final String ACTION_STATUS = "com.familybook.app.CLAY_INSTALL_STATUS";

    private WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());
    private String name = "", avatar = "", avatarSmall = "", email = "", startRepo;
    private String curPkg, curRepo;
    private boolean updating, started;
    private static final int REQ_PICK = 7311;
    private ValueCallback<Uri[]> fileCb;

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && fileCb != null) {
            Uri[] picked = WebChromeClient.FileChooserParams.parseResult(res, data);
            android.content.ClipData clip = data == null ? null : data.getClipData();
            if (res == RESULT_OK && clip != null) {   // একাধিক ছবি
                picked = new Uri[clip.getItemCount()];
                for (int i = 0; i < picked.length; i++) picked[i] = clip.getItemAt(i).getUri();
            }
            fileCb.onReceiveValue(picked);
            fileCb = null;
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String uid = SupabaseRest.uid();
        if (!SupabaseRest.isLoggedIn() || uid == null) { finish(); return; }
        startRepo = getIntent().getStringExtra(EXTRA_APP);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        applyDark(getSharedPreferences("claystore", MODE_PRIVATE).getBoolean("dark", false));
        web.setWebViewClient(new WebViewClient());
        // Edit পেজে স্ক্রিনশট/GIF বাছাইয়ের ফাইল পিকার
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    Intent pick = p.createIntent();
                    if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    startActivityForResult(pick, REQ_PICK);
                }
                catch (Throwable e) { fileCb = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(uid), "ClayApp");

        // পেজ সাথে সাথে খোলে (নাম/ছবি/ইমেইলের নেট-কলের জন্য আর অপেক্ষা নেই); পরে এসে পৌঁছালে onClayUser দিয়ে পেজে বসে
        email = SupabaseRest.email() == null ? "" : SupabaseRest.email();
        startPage();
        if (email.isEmpty()) {   // পুরনো সেশনে ইমেইল সেভ নেই: পেছনে এনে পেজে পাঠায় (Admin চেনার জন্য)
            SupabaseRest.call("GET", "/auth/v1/user", null, null, true, r -> {
                try { if (r.ok()) email = new JSONObject(r.body).optString("email", ""); } catch (Exception ignored) { }
                pushUser();
            });
        }
        PostOps.loadMyName(uid, n -> { name = n == null ? "" : n; pushUser(); loadAvatar(uid, this::pushUser); });

        registerReceiver();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                web.evaluateJavascript("window.clayBack?clayBack():false", v -> {
                    if (!"true".equals(v)) finish();
                });
            }
        });
    }

    /**
     * প্রোফাইল ছবি: profiles.avatar_key দিয়ে AvatarLoader-এর মতো R2 থেকে আনে (Media.loadBitmap),
     * তারপর ছোট JPEG data-URI বানিয়ে ওয়েব পেজে দেয়। ছবি না থাকলে বা ৪ সেকেন্ডে না এলে ছবি ছাড়াই পেজ খোলে।
     * avatar = বড় (প্রোফাইল পেজ), avatarSmall = ছোট (রিভিউতে সেভ হয়)।
     */
    private void loadAvatar(String uid, Runnable next) {
        final boolean[] done = {false};
        final Runnable fin = () -> { if (!done[0]) { done[0] = true; next.run(); } };
        h.postDelayed(fin, 7000);
        SupabaseRest.call("GET", "/rest/v1/profiles?id=eq." + uid + "&select=avatar_key", null, null, true, r -> {
            String key = "";
            try {
                if (r.ok()) {
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() > 0 && !a.getJSONObject(0).isNull("avatar_key"))
                        key = a.getJSONObject(0).optString("avatar_key", "").trim();
                }
            } catch (Exception ignored) { }
            if (key.isEmpty()) { fin.run(); return; }
            Bitmap cached = AvatarLoader.cached(key);
            if (cached != null) { encodeAvatar(cached); fin.run(); return; }
            Media.loadBitmap(key, bm -> { encodeAvatar(bm); fin.run(); }, (v, err) -> fin.run());
        });
    }

    private void encodeAvatar(Bitmap bm) {
        try {
            avatar = dataUri(bm, 320, 85);
            avatarSmall = dataUri(bm, 72, 70);
        } catch (Throwable ignored) { }
    }

    private static String dataUri(Bitmap src, int px, int quality) {
        int side = Math.min(src.getWidth(), src.getHeight());
        Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
        Bitmap sm = Bitmap.createScaledBitmap(sq, px, px, true);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        sm.compress(Bitmap.CompressFormat.JPEG, quality, bo);
        return "data:image/jpeg;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
    }

    /** নাম/ছবি পরে পৌঁছালে খোলা পেজকে জানায় (পেজ onClayUser(json) নিলে আপডেট হয়) */
    private void pushUser() {
        if (web == null || isFinishing() || isDestroyed()) return;
        try {
            String j = new Bridge(SupabaseRest.uid()).user();
            web.evaluateJavascript("window.onClayUser&&onClayUser(" + j + ")", null);
        } catch (Throwable ignored) { }
    }

    private void startPage() {
        if (started || isFinishing()) return;
        started = true;
        web.loadUrl(STORE_URL + (startRepo != null ? "#" + startRepo : ""));
    }

    @Override protected void onResume() {
        super.onResume();
        if (started) web.evaluateJavascript("onClayState('','done')", null);   // ইনস্টল/আনইনস্টল শেষে তালিকা নতুন করে
        // ইনস্টলার ডায়ালগ থেকে ফিরে এলে (ক্যানসেল বা শেষ) "Updating..." অবস্থা আটকে না থাকার জন্য
        if (awaitingInstaller) h.postDelayed(() -> { if (awaitingInstaller && busy) endBusy(curPkg, null); }, 1500);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        try { unregisterReceiver(rec); } catch (Throwable ignored) { }
        web.destroy();
    }

    private void js(String pkg, String st) {
        h.post(() -> web.evaluateJavascript("onClayState('" + pkg + "','" + st + "')", null));
    }

    private void applyDark(boolean on) {
        if (web != null) web.setBackgroundColor(on ? 0xFF121212 : 0xFFFFFFFF);
        try {
            Window w = getWindow();
            w.setStatusBarColor(on ? 0xFF121212 : Color.WHITE);
            w.setNavigationBarColor(on ? 0xFF121212 : Color.WHITE);
            View d = w.getDecorView();
            int f = d.getSystemUiVisibility();
            f = on ? (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            if (Build.VERSION.SDK_INT >= 26) f = on ? (f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR) : (f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            d.setSystemUiVisibility(f);
        } catch (Throwable ignored) { }
    }

    /** ProfileActivity.confirmLogout-এর হুবহু একই: সেভ-লগইন চেকবক্স, SecureStore, AuthRepo.logout, তারপর LoginActivity */
    private void confirmLogout() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(64, 24, 64, 0);

        TextView msg = new TextView(this);
        msg.setText("Are you sure you want to log out?");
        msg.setTextColor(Color.parseColor("#1C1E21"));
        msg.setTextSize(16);
        box.addView(msg);

        final CheckBox save = new CheckBox(this);
        save.setText("Save login information");
        save.setTextColor(Color.parseColor("#1C1E21"));
        save.setChecked(true);
        box.addView(save);

        TextView hint = new TextView(this);
        hint.setText("Next time just tap your profile on the login page to sign in.");
        hint.setTextColor(Color.parseColor("#65676B"));
        hint.setTextSize(13);
        box.addView(hint);

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Log out")
                .setView(box)
                .setPositiveButton("Log out", (d, w) -> {
                    String u = SupabaseRest.uid();
                    if (save.isChecked()) {
                        boolean ok = SecureStore.commitCard(this, u, SupabaseRest.email(), name);
                        if (!ok) Toast.makeText(this, "Login information could not be saved", Toast.LENGTH_LONG).show();
                    } else {
                        SecureStore.discardLogin(this, u);
                    }
                    AuthRepo.logout(err -> {
                        Intent i = new Intent(ClayStoreActivity.this, LoginActivity.class);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                        startActivity(i);
                        finish();
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ---------------- ব্রিজ ----------------
    private class Bridge {
        final String uid;
        Bridge(String uid) { this.uid = uid; }

        @JavascriptInterface public String user() {
            try {
                return new JSONObject().put("uid", uid).put("email", email)
                        .put("name", name.isEmpty() ? "Family Member" : name).put("avatar", avatar).put("avatarSmall", avatarSmall).toString();
            } catch (Exception e) { return "{}"; }
        }
        /** লগইন করা ইউজারের access token (SupabaseRest.accessToken) */
        @JavascriptInterface public String token() { return SupabaseRest.accessToken(); }

        @JavascriptInterface public String installedVersion(String pkg) {
            try { String v = getPackageManager().getPackageInfo(pkg, 0).versionName; return v == null ? "" : v; }
            catch (Throwable e) { return ""; }
        }
        /** FamilyBook প্রজেক্টের What's New টেক্সট ফাইল (বিল্ডের সময় অ্যাপের ভেতরেই থাকে, GitHub লাগে না)।
         *  একাধিক সম্ভাব্য জায়গায় খোঁজে; কোথাও না পেলে ফাঁকা (তখন কার্ড দেখায় না) */
        @JavascriptInterface public String whatsNew() {
            String[] assetNames = {"whatsnew.txt", "whats_new.txt", "WhatsNew.txt", "whatsnew", "claystore/whatsnew.txt"};
            for (String n : assetNames) {
                try (InputStream in = getAssets().open(n)) { return readAll(in); } catch (Throwable ignored) { }
            }
            String[] rawNames = {"whatsnew", "whats_new"};   // res/raw/whatsnew.txt হলে
            for (String n : rawNames) {
                try {
                    int id = getResources().getIdentifier(n, "raw", getPackageName());
                    if (id != 0) try (InputStream in = getResources().openRawResource(id)) { return readAll(in); }
                } catch (Throwable ignored) { }
            }
            return "";
        }
        private String readAll(InputStream in) throws Exception {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
        /** ইনস্টল থাকা অ্যাপের আইকন (ছোট PNG data-URI); GitHub-এ icon.png না থাকলেও লোগো দেখায় */
        @JavascriptInterface public String installedIcon(String pkg) {
            try {
                android.graphics.drawable.Drawable d = getPackageManager().getApplicationIcon(pkg);
                int px = 96;
                Bitmap bm = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
                android.graphics.Canvas c = new android.graphics.Canvas(bm);
                d.setBounds(0, 0, px, px);
                d.draw(c);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.PNG, 100, bo);
                return "data:image/png;base64," + Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP);
            } catch (Throwable e) { return ""; }
        }
        /** অ্যাপ সর্বশেষ কখন ইনস্টল/আপডেট হয়েছে (মিলিসেকেন্ড); ইনস্টল না থাকলে 0 */
        @JavascriptInterface public String installedTime(String pkg) {
            try { return String.valueOf(getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime); }
            catch (Throwable e) { return "0"; }
        }
        @JavascriptInterface public void open(String pkg) {
            h.post(() -> {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) startActivity(i);
            });
        }
        @JavascriptInterface public void uninstall(String pkg) {
            if (pkg == null || pkg.equals(getPackageName())) return;   // FamilyBook নিজেকে Uninstall করা যাবে না
            h.post(() -> startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg))));
        }
        @JavascriptInterface public void install(String url, String pkg, String repo) {
            h.post(() -> startDownload(url, pkg, repo));
        }
        /** FamilyBook-এর নিজের Log out (Profile > Log out-এর মতোই: "Save login information" সহ) */
        @JavascriptInterface public void logout() { h.post(ClayStoreActivity.this::confirmLogout); }
        /** ডার্ক মোড: WebView ব্যাকগ্রাউন্ড + স্ট্যাটাস/নেভ বার; পছন্দ মনে রাখে */
        @JavascriptInterface public void setDark(boolean on) {
            getSharedPreferences("claystore", MODE_PRIVATE).edit().putBoolean("dark", on).apply();
            h.post(() -> applyDark(on));
        }
        @JavascriptInterface public String appVersion() { return "1.0"; }
        @JavascriptInterface public void close() { h.post(ClayStoreActivity.this::finish); }
    }

    // ---------------- ডাউনলোড ----------------
    private static final long STALL_MS = 60_000;            // ৬০ সেকেন্ড একটাও বাইট না এলে ব্যর্থ
    private static final long INSTALL_WATCHDOG_MS = 90_000; // কমিটের পর ৯০ সেকেন্ডে কিছু না হলে ব্যর্থ
    private boolean busy, awaitingInstaller;
    private long lastBytes = -1, lastMoveAt;

    private final Runnable installWatchdog = () -> {
        if (busy && !awaitingInstaller) endBusy(curPkg, "Install didn't start. Please try again.");
    };

    /** ওয়েব পেজে প্রোগ্রেস পাঠায়: pct 0-100 (অজানা হলে -1), phase = download | install */
    private void prog(String pkg, int pct, String phase) {
        h.post(() -> web.evaluateJavascript("onClayProgress('" + pkg + "'," + pct + ",'" + phase + "')", null));
    }

    /** ডাউনলোড/ইনস্টল শেষ বা ব্যর্থ: স্টেট পরিষ্কার করে পেজকে জানায় (main thread-এ ডাকতে হবে) */
    private void endBusy(String pkg, String msg) {
        busy = false; awaitingInstaller = false;
        h.removeCallbacks(installWatchdog);
        if (msg != null) {
            if (msg.startsWith("Install failed")) showInstallFail(msg);
            else Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        }
        js(pkg == null ? "" : pkg, "done");
    }

    /** ইনস্টল ব্যর্থ: সাদা গোল-কোণা কার্ডে লাল মোটা "Installation Failed" + নিচে ছোট করে কারণ */
    private void showInstallFail(String raw) {
        if (isFinishing()) return;
        String u = raw.toUpperCase(java.util.Locale.ROOT);
        java.util.List<String> why = new java.util.ArrayList<>();
        if (u.contains("INCOMPATIBLE") || u.contains("SIGNATURE") || u.contains("[5]") || u.contains("CONFLICT"))
            why.add("Signature does not match the installed app");
        if (u.contains("DOWNGRADE")) why.add("A newer version is already installed");
        if (u.contains("[2]") || u.contains("BLOCKED") || u.contains("USER_RESTRICTED") || u.contains("VERIFICATION"))
            why.add("Install blocked by phone security");
        if (u.contains("STORAGE") || u.contains("[6]")) why.add("Not enough storage space");
        if (u.contains("BAD APK") || u.contains("INVALID") || u.contains("[4]") || u.contains("PARSE"))
            why.add("Downloaded file is not a valid APK");
        if (u.contains("ABI") || u.contains("[7]") || u.contains("SDK")) why.add("APK is not compatible with this phone");
        if (why.isEmpty()) why.add("Unknown reason");

        float d = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (16 * d), (int) (20 * d), (int) (16 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(android.graphics.Color.WHITE);
        bg.setCornerRadius(16 * d);
        box.setBackground(bg);

        android.widget.TextView t = new android.widget.TextView(this);
        t.setText("Installation Failed");
        t.setTextColor(android.graphics.Color.parseColor("#E53935"));
        t.setTextSize(18);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(t);

        for (String w : why) {
            android.widget.TextView r = new android.widget.TextView(this);
            r.setText("\u2022 " + w);
            r.setTextColor(android.graphics.Color.parseColor("#333333"));
            r.setTextSize(13);
            r.setPadding(0, (int) (6 * d), 0, 0);
            box.addView(r);
        }
        android.widget.TextView det = new android.widget.TextView(this);
        det.setText(raw);
        det.setTextColor(android.graphics.Color.parseColor("#888888"));
        det.setTextSize(11);
        det.setPadding(0, (int) (8 * d), 0, 0);
        box.addView(det);

        final android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dlg.setContentView(box);
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            dlg.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.88f),
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.setCanceledOnTouchOutside(true);
        dlg.show();
        h.postDelayed(() -> { try { if (dlg.isShowing()) dlg.dismiss(); } catch (Throwable ignored) { } }, 8000);
    }

    private void startDownload(String url, String pkg, String repo) {
        if (busy) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Allow \"Install unknown apps\" for Family Book, then try again", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            js(pkg, "done");
            return;
        }
        curPkg = pkg; curRepo = repo; busy = true; awaitingInstaller = false;
        updating = !new Bridge("").installedVersion(pkg).isEmpty();
        js(pkg, updating ? "updating" : "installing");
        prog(pkg, 0, "download");
        File f = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "clay-" + pkg + ".apk");
        if (f.exists()) f.delete();
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
        r.setMimeType("application/vnd.android.package-archive");
        // লুকানো ডাউনলোডের জন্য DOWNLOAD_WITHOUT_NOTIFICATION অনুমতি লাগে (Manifest-এ দেওয়া আছে); না থাকলে সাধারণ নোটিফিকেশনসহ চলবে
        r.setNotificationVisibility(checkSelfPermission("android.permission.DOWNLOAD_WITHOUT_NOTIFICATION")
                == android.content.pm.PackageManager.PERMISSION_GRANTED
                ? DownloadManager.Request.VISIBILITY_HIDDEN : DownloadManager.Request.VISIBILITY_VISIBLE);
        r.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, f.getName());
        long id;
        try { id = dm.enqueue(r); }
        catch (Throwable e) { endBusy(pkg, "Download failed: " + e.getMessage()); return; }
        lastBytes = -1; lastMoveAt = SystemClock.uptimeMillis();
        poll(dm, id, f, pkg);
    }

    private void poll(DownloadManager dm, long id, File f, String pkg) {
        if (!busy) return;
        int st = -1, reason = 0; long got = 0, total = -1;
        try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (c != null && c.moveToFirst()) {
                st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                got = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            }
        } catch (Throwable ignored) { }
        if (st == DownloadManager.STATUS_SUCCESSFUL) { prog(pkg, 100, "install"); commit(f, pkg); return; }
        if (st == DownloadManager.STATUS_FAILED || st == -1) {
            try { dm.remove(id); } catch (Throwable ignored) { }
            endBusy(pkg, "Download failed (code " + reason + ")");   // কোড: ৪০৮/৪০৪ ইত্যাদি = HTTP স্ট্যাটাস, ১০০০+ = ডাউনলোড ম্যানেজারের এরর
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (got != lastBytes) { lastBytes = got; lastMoveAt = now; }
        if (now - lastMoveAt > STALL_MS) {   // PENDING/PAUSED/WAITING অবস্থায় আটকে থাকলে
            try { dm.remove(id); } catch (Throwable ignored) { }
            endBusy(pkg, "Download stalled. Check your internet and try again.");
            return;
        }
        prog(pkg, total > 0 ? (int) (got * 100 / total) : -1, "download");
        h.postDelayed(() -> poll(dm, id, f, pkg), 400);
    }

    // ---------------- ইনস্টল (PackageInstaller) ----------------
    private void commit(File f, String pkg) {
        new Thread(() -> {
            try {
                PackageInfo pi = getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(), 0);
                if (pi == null || !pkg.equals(pi.packageName)) throw new Exception("bad apk (file " + f.length() + " bytes)");
                PackageInstaller pin = getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(pkg);
                if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                int id = pin.createSession(p);
                try (PackageInstaller.Session s = pin.openSession(id)) {
                    // commit-এর আগে লেখার স্ট্রিম বন্ধ থাকতেই হবে, নইলে "files still open" error আসে
                    try (InputStream in = new FileInputStream(f);
                         OutputStream out = s.openWrite("base.apk", 0, f.length())) {
                        byte[] buf = new byte[65536]; int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        s.fsync(out);
                    }
                    Intent cb = new Intent(ACTION_STATUS).setPackage(getPackageName());
                    int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    s.commit(PendingIntent.getBroadcast(this, id, cb, fl).getIntentSender());
                }
                h.post(() -> h.postDelayed(installWatchdog, INSTALL_WATCHDOG_MS));
            } catch (Throwable e) {
                final String why = String.valueOf(e.getMessage());
                h.post(() -> endBusy(pkg, "Install failed: " + why));
            }
        }, "clay-install").start();
    }

    private final BroadcastReceiver rec = new BroadcastReceiver() {
        @SuppressWarnings("deprecation")
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                awaitingInstaller = true;
                h.removeCallbacks(installWatchdog);
                Intent ask = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) { ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(ask); }
            } else if (st == PackageInstaller.STATUS_SUCCESS) {
                recordInstall();
                endBusy(curPkg, null);
            } else {
                String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                boolean aborted = st == PackageInstaller.STATUS_FAILURE_ABORTED;   // ইউজার নিজে ক্যানসেল করলে মেসেজ নয়
                endBusy(curPkg, aborted ? null : "Install failed [" + st + "]" + (m != null && !m.isEmpty() ? ": " + m : ""));   // [কোড] 2=blocked 4=invalid 5=conflict/signature 6=storage 7=incompatible
            }
        }
    };

    private void registerReceiver() {
        IntentFilter f = new IntentFilter(ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rec, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(rec, f);
    }

    /** ফোনে ইনস্টল সফল হলে Download সংখ্যার হিসাব (প্রতি ইউজার-অ্যাপে একবার) */
    private void recordInstall() {
        if (curRepo == null) return;
        try {
            String body = new JSONObject().put("app", curRepo).put("user_id", SupabaseRest.uid()).toString();
            SupabaseRest.call("POST", "/rest/v1/clay_installs?on_conflict=app,user_id", body, null, true, r -> { });
        } catch (Exception ignored) { }
    }
}
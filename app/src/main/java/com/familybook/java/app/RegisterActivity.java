package com.familybook.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.util.Patterns;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Sign-up (৪ ধাপ: Name → Contacts → Verify → Terms) — assets/register_html/step1..step4.html WebView-এ চলে।
 * HTML শুধু UI ও ফর্ম-যাচাই; নেটওয়ার্ক, NID OCR, AGN, সেভ — সব এখানে (Java bridge "Android")।
 *
 * - পেজগুলো অফলাইনে ও অনলাইনে দুই অবস্থাতেই খোলে, ফর্ম পূরণ ও Back চলে।
 * - Next / NID verify চাপলে নেট না থাকলে উপরে "No internet connection" toast; পেজ একই থাকে।
 */
public class RegisterActivity extends AppCompatActivity {

    private static final String BASE = "file:///android_asset/register_html/";
    private static final String NO_NET = "No internet connection";

    private WebView web;
    private int cur = 1;

    /** ফর্মের সব মান (সব ধাপ মিলে): name, nation, day, month, year, gender, blood, nidName,
     *  email, pass, phone, recovery, agu, aguNo, aguTouched, code, verPass, home (Hometown) */
    private final JSONObject form = new JSONObject();

    private boolean busy = false;
    private boolean emailVerified = false;   // true = অ্যাকাউন্ট তৈরি + session তৈরি (verify skip হলেও)
    private boolean verifySkipped = false;   // Step 3 (Verify) বাদ: Step 2 → সোজা Step 4 (Terms)
    private boolean codeVerified = false;   // Email ৮-ডিজিট কোডে সত্যিই verify হয়েছে
    private boolean userSkipped = false;     // ইউজার Step 3-এ Skip চেপেছে (Email verify ছাড়া Step 4-এ)
    private boolean loginMode = false;
    /** true = আগে থেকে লগইন করা ইউজার শুধু Email verify করতে Step 3 খুলেছে (Profile > Contact > Email > Verify) */
    private boolean verifyOnly = false;
    private String signedEmail = null;
    private String signedPass = null;

    // AGU (সার্ভার থেকে পরের নম্বর)
    private int nextAgnCache = 0;
    private int agnReq = 0;

    // NID/BRC
    private boolean scanning = false, nidVerified = false;
    private String nidNumber = null;
    private String verName = "", verNation = "", verDob = "", verGender = "";
    private Uri certUri = null;
    private TextRecognizer recognizer;

    private final Net.Callback netListener = online -> js("onNetChange", online);

    private final ActivityResultLauncher<String> picker =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) {
                    certUri = uri;
                    verifyNid(uri);
                }
            });

    // Step-1 Hometown: ফোনের কাছাকাছি জায়গা (Say what's good-এর Add location-এর মতো)
    private int pendingPlaceReq = 0;
    private final ActivityResultLauncher<String> placePerm =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                int req = pendingPlaceReq;
                if (req == 0) return;
                if (granted) loadNearbyPlaces(req); else js("onPlaces", req, "[]", "noperm");
            });

    // ------------------------------------------------------------------ lifecycle
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        web = new WebView(this);
        web.setFitsSystemWindows(true);
        web.setBackgroundColor(Color.WHITE);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);

        // WebGuard.Client: Tailwind/ফন্ট ফোনে জমা থাকলে অফলাইনেও চলে।
        // Tailwind একেবারে না পেলেও offline.html-এ যাবে না — একই পেজে থাকবে।
        web.setWebViewClient(new WebGuard.Client() {
            @Override protected void onTailwindMissing(WebView v) { /* offline.html খুলবে না */ }
        });
        web.addJavascriptInterface(new Bridge(), "Android");

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (busy) return;
                // পেজের ভেতরে খোলা কিছু (যেমন Terms-এর ধাপ) থাকলে আগে সেটা বন্ধ হবে
                web.evaluateJavascript("(window.fbBack&&window.fbBack())===true", v -> {
                    if ("true".equals(v)) return;
                    if (verifyOnly || cur <= 1) finish(); else show(cur - 1);
                });
            }
        });

        Net.addListener(netListener);

        if (savedInstanceState != null) restore(savedInstanceState);

        verifyOnly = getIntent().getBooleanExtra("verify_only", false);
        if (verifyOnly) {
            // সরাসরি Step 3: অ্যাকাউন্টের ইমেইলে ৮-ডিজিট কোড পাঠিয়ে কোড বসানোর পেজ দেখায়
            final String acc = SupabaseRest.email();
            if (!SupabaseRest.isLoggedIn() || acc == null) { finish(); return; }
            signedEmail = acc;
            loginMode = true;
            cur = 3;
            if (savedInstanceState == null) {
                if (!Net.isOnline()) { toast(NO_NET); finish(); return; }
                AuthRepo.sendLoginCode(acc, err -> {
                    if (isFinishing()) return;
                    show(3);                      // পাঠানো ব্যর্থ হলেও পেজ খোলে — "Resend code" দিয়ে আবার চাওয়া যায়
                    if (err != null) toast("Could not send code: " + err);
                });
                return;
            }
        }
        show(cur);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        synchronized (form) { out.putString("form", form.toString()); }
        out.putInt("cur", cur);
        out.putBoolean("emailVerified", emailVerified);
        out.putBoolean("verifySkipped", verifySkipped);
        out.putBoolean("userSkipped", userSkipped);
        out.putBoolean("codeVerified", codeVerified);
        out.putBoolean("loginMode", loginMode);
        out.putBoolean("verifyOnly", verifyOnly);
        out.putString("signedEmail", signedEmail);
        out.putBoolean("nidVerified", nidVerified);
        out.putString("nidNumber", nidNumber);
        out.putString("verName", verName);
        out.putString("verNation", verNation);
        out.putString("verDob", verDob);
        out.putString("verGender", verGender);
        if (certUri != null) out.putString("certUri", certUri.toString());
    }

    private void restore(Bundle b) {
        try {
            JSONObject o = new JSONObject(b.getString("form", "{}"));
            synchronized (form) {
                java.util.Iterator<String> it = o.keys();
                while (it.hasNext()) { String k = it.next(); form.put(k, o.get(k)); }
            }
        } catch (Exception ignored) { }
        cur = b.getInt("cur", 1);
        emailVerified = b.getBoolean("emailVerified");
        verifySkipped = b.getBoolean("verifySkipped");
        userSkipped = b.getBoolean("userSkipped");
        codeVerified = b.getBoolean("codeVerified");
        loginMode = b.getBoolean("loginMode");
        signedEmail = b.getString("signedEmail");
        nidVerified = b.getBoolean("nidVerified");
        nidNumber = b.getString("nidNumber");
        verName = b.getString("verName", "");
        verNation = b.getString("verNation", "");
        verDob = b.getString("verDob", "");
        verGender = b.getString("verGender", "");
        String cu = b.getString("certUri");
        if (cu != null) certUri = Uri.parse(cu);
    }

    @Override
    protected void onDestroy() {
        Net.removeListener(netListener);
        if (recognizer != null) { try { recognizer.close(); } catch (Exception ignored) { } }
        if (web != null) {
            ViewGroup p = (ViewGroup) web.getParent();
            if (p != null) p.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private void show(int step) {
        cur = step;
        if (web != null) web.loadUrl(BASE + "step" + step + ".html");
    }

    // ------------------------------------------------------------------ JS bridge
    private final class Bridge {
        /** Full-name suggestion ডাটা (assets/register_html/names_register.json) */
        @JavascriptInterface public String names() {
            try (InputStream in = getAssets().open("register_html/names_register.json")) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                return o.toString("UTF-8");
            } catch (Exception e) {
                return "";
            }
        }

        /** সব ফর্মের মান + অবস্থা (পেজ খুললে ফিল্ড ভরতে) */
        @JavascriptInterface public String load() {
            JSONObject o = new JSONObject();
            try {
                synchronized (form) {
                    java.util.Iterator<String> it = form.keys();
                    while (it.hasNext()) { String k = it.next(); o.put(k, form.get(k)); }
                }
                o.put("emailVerified", emailVerified);
                o.put("nidVerified", nidVerified);
                o.put("nidUploaded", certUri != null);
                o.put("ver", verJson());
            } catch (Exception ignored) { }
            return o.toString();
        }

        /** পেজের মান জমা (merge) — Back/Next/pagehide-এ ডাকা হয় */
        @JavascriptInterface public void save(String json) { merge(json); }

        @JavascriptInterface public boolean online() { return Net.isOnline(); }

        @JavascriptInterface public void toast(final String m) {
            runOnUiThread(() -> TopToast.show(RegisterActivity.this, m));
        }

        @JavascriptInterface public String maskedEmail() {
            String mail = signedEmail != null ? signedEmail : email();
            return maskEmail(mail);
        }

        /** NID/BRC আপলোড → OCR। নেট না থাকলে উপরে toast, picker খুলবে না */
        @JavascriptInterface public void pickNid() {
            runOnUiThread(() -> {
                if (scanning || busy) return;
                if (!netOk()) return;
                picker.launch("image/*");
            });
        }

        @JavascriptInterface public void agnLookup(final String mail) {
            runOnUiThread(() -> lookupAgn(mail));
        }

        /** Step 3: Email verify না করে Skip → Step 4 (Terms) */
        @JavascriptInterface public void skip() {
            runOnUiThread(() -> {
                if (busy) return;
                if (verifyOnly) { finish(); return; }
                userSkipped = true;
                show(4);
            });
        }

        /** Back / ধাপ-লিংক: নেট লাগে না */
        @JavascriptInterface public void go(final int step) {
            runOnUiThread(() -> {
                if (busy) return;
                if (verifyOnly) { finish(); return; }      // Cancel: Step 2 নেই, আগের পেজে ফেরে
                show(step);
            });
        }

        /** Step 3 কি "শুধু Email verify" মোডে খোলা? */
        @JavascriptInterface public boolean verifyOnly() { return verifyOnly; }

        /** Resend code: অ্যাকাউন্টের ইমেইলে নতুন ৮-ডিজিট কোড */
        @JavascriptInterface public void resendCode() {
            runOnUiThread(() -> {
                if (busy || signedEmail == null || !netOk()) return;
                AuthRepo.sendLoginCode(signedEmail, err -> {
                    if (isFinishing()) return;
                    toast(err == null ? "A new code has been sent" : "Could not send code: " + err);
                });
            });
        }

        /** Next: নেট না থাকলে "No internet" toast, পেজ একই থাকে */
        @JavascriptInterface public void next(final int step, final String json) {
            runOnUiThread(() -> onNext(step, json));
        }

        /** Hometown বক্সে ট্যাপ (খালি): ফোনের কাছাকাছি জায়গার সাজেশন */
        @JavascriptInterface public void placeNearby(final int req) {
            runOnUiThread(() -> {
                if (!Net.isOnline()) { js("onPlaces", req, "[]", "offline"); return; }
                boolean ok = ContextCompat.checkSelfPermission(RegisterActivity.this,
                        Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        || ContextCompat.checkSelfPermission(RegisterActivity.this,
                        Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
                if (ok) loadNearbyPlaces(req);
                else { pendingPlaceReq = req; placePerm.launch(Manifest.permission.ACCESS_FINE_LOCATION); }
            });
        }

        /** Hometown বক্সে লিখলে: শহর/গ্রামের নাম খোঁজা */
        @JavascriptInterface public void placeSearch(final int req, final String q) {
            runOnUiThread(() -> {
                if (!Net.isOnline()) { js("onPlaces", req, "[]", "offline"); return; }
                new Thread(() -> {
                    PlaceLookup.Out o = PlaceLookup.search(q == null ? "" : q.trim());
                    js("onPlaces", req, o.list.toString(), o.status);
                }).start();
            });
        }

        @JavascriptInterface public void close() {
            runOnUiThread(RegisterActivity.this::finish);
        }
    }

    private void loadNearbyPlaces(final int req) {
        new Thread(() -> {
            PlaceLookup.Out o = PlaceLookup.nearby(RegisterActivity.this);
            js("onPlaces", req, o.list.toString(), o.status);
        }).start();
    }

    // ------------------------------------------------------------------ helpers
    private void js(final String fn, final Object... args) {
        final StringBuilder a = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            if (i > 0) a.append(',');
            Object o = args[i];
            if (o instanceof String) a.append(JSONObject.quote((String) o));
            else a.append(String.valueOf(o));
        }
        final String code = "if(window." + fn + ")window." + fn + "(" + a + ");";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    private void merge(String json) {
        if (json == null) return;
        try {
            JSONObject o = new JSONObject(json);
            synchronized (form) {
                java.util.Iterator<String> it = o.keys();
                while (it.hasNext()) { String k = it.next(); form.put(k, o.get(k)); }
            }
        } catch (Exception ignored) { }
    }

    private String f(String k) { synchronized (form) { return form.optString(k, "").trim(); } }

    private String pass() { synchronized (form) { return form.optString("pass", ""); } }

    private void put(String k, String v) {
        synchronized (form) { try { form.put(k, v == null ? "" : v); } catch (Exception ignored) { } }
    }

    private String email() { return f("email").toLowerCase(Locale.ROOT); }

    private JSONObject verJson() {
        JSONObject v = new JSONObject();
        try {
            v.put("name", verName == null ? "" : verName);
            v.put("nation", verNation == null ? "" : verNation);
            v.put("dob", verDob == null ? "" : verDob);
            v.put("gender", verGender == null ? "" : verGender);
        } catch (Exception ignored) { }
        return v;
    }

    private void toast(String m) { TopToast.show(this, m); }

    /** নেট নেই → উপরে toast, false */
    private boolean netOk() {
        if (Net.isOnline()) return true;
        toast(NO_NET);
        return false;
    }

    private void setBusy(boolean b) {
        busy = b;
        js("fbBusy", b);
    }

    private boolean fail(String field, String msg) {
        toast(msg);
        js("fbErr", field, msg);
        js("fbBusy", false);
        return false;
    }

    private static String maskEmail(String mail) {
        int at = mail.indexOf('@');
        if (at <= 0) return mail;
        String local = mail.substring(0, at);
        return local.substring(0, Math.min(2, local.length())) + "..." + mail.substring(at);
    }

    // ------------------------------------------------------------------ Next
    private void onNext(int step, String json) {
        if (busy) return;
        merge(json);
        if (!netOk()) { js("fbBusy", false); return; }
        switch (step) {
            case 1:
                if (validateStep1()) show(2);
                break;
            case 2:
                if (validateStep2()) continueFromContacts();
                break;
            case 3:
                verifyStep();
                break;
            case 4:
                finishRegister();      // Terms → Agree & Register
                break;
            default:
                js("fbBusy", false);
        }
    }

    /** ধাপ ১: নাম, জাতীয়তা, জেন্ডার, জন্মদিন লাগবে; ব্লাড ও NID/BRC ঐচ্ছিক */
    private boolean validateStep1() {
        if (f("name").length() < 2) return fail("name", "Enter your full name");
        if (f("nation").length() < 2) return fail("nation", "Select your nationality");
        if (f("gender").isEmpty()) return fail("gender", "Select your gender");
        if (dobValue() == null) return fail("dob", "Enter a valid date of birth");
        return true;
    }

    /** ধাপ ২: Email, AGU (username), Password লাগবে; Phone ও Recovery Email ঐচ্ছিক */
    private boolean validateStep2() {
        if (!Patterns.EMAIL_ADDRESS.matcher(email()).matches()) return fail("email", "Enter a valid email");
        if (!aguValid()) return fail("agu", "4-8 small letters (a-z) only");
        if (!isStrong(pass())) return fail("pass", "Password is not strong enough");
        String ph = phoneValue();
        if (!ph.isEmpty() && !ph.matches("^\\+?[0-9]{7,15}$")) return fail("phone", "Enter a valid phone number or leave it blank");
        String rec = f("recovery");
        if (!rec.isEmpty() && !Patterns.EMAIL_ADDRESS.matcher(rec).matches())
            return fail("recovery", "Enter a valid recovery email or leave it blank");
        return true;
    }

    /** Phone: স্পেস/ড্যাশ/ব্র্যাকেট বাদে (খালি হতে পারে) */
    private String phoneValue() { return f("phone").replaceAll("[\\s\\-()]", ""); }

    private boolean aguValid() { return AgnRules.USERNAME_AGN.matcher(f("agu")).matches(); }

    private static boolean isStrong(String p) {
        return p.length() >= 8 && p.matches(".*[A-Z].*") && p.matches(".*[a-z].*")
                && p.matches(".*[0-9].*") && p.matches(".*[^A-Za-z0-9].*");
    }

    /** সঠিক হলে dd/MM/yyyy, নাহলে null */
    private String dobValue() {
        String d = f("day"), m = f("month"), y = f("year");
        if (d.isEmpty() || m.isEmpty() || y.length() != 4) return null;
        try {
            int di = Integer.parseInt(d), mi = Integer.parseInt(m), yi = Integer.parseInt(y);
            Calendar c = Calendar.getInstance();
            c.setLenient(false);
            c.clear();
            c.set(yi, mi - 1, di);
            Date date = c.getTime();
            if (yi < 1900 || date.after(new Date())) return null;
            return String.format(Locale.US, "%02d/%02d/%04d", di, mi, yi);
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ AGU (সার্ভারের পরের নম্বর)
    /** Admin email = 379; বাকিদের পরের নম্বর সার্ভারের agn_next থেকে (AgnRules ক্রম, 157 থেকে) */
    private void lookupAgn(String mail) {
        mail = mail == null ? "" : mail.trim().toLowerCase(Locale.ROOT);
        agnReq++;
        if (AgnRules.ADMIN_EMAIL.equalsIgnoreCase(mail)) { js("onAgn", AgnRules.ADMIN_AGN); return; }
        if (!Patterns.EMAIL_ADDRESS.matcher(mail).matches()) { js("onAgn", 0); return; }
        if (nextAgnCache > 0) { js("onAgn", nextAgnCache); return; }
        if (!Net.isOnline()) { js("onAgn", 0); return; }   // এখানে toast নয়; Next-এ দেখাবে

        final int req = agnReq;
        SupabaseRest.call("POST", "/rest/v1/rpc/agn_next", "{}", null, false, r -> {
            if (isFinishing() || req != agnReq) return;
            int n = 0;
            if (r.ok() && r.body != null) {
                try { n = Integer.parseInt(r.body.trim()); } catch (Exception ignored) { }
            }
            if (n > 0) nextAgnCache = n;
            js("onAgn", n);
        });
    }

    // ------------------------------------------------------------------ ধাপ ২ → ৩ : অ্যাকাউন্ট + ৮-ডিজিট কোড
    private Map<String, String> buildMeta() {
        Map<String, String> meta = new HashMap<>();
        meta.put("name", f("name"));
        meta.put("firstName", f("name"));
        String dob = dobValue();
        if (dob != null) meta.put("dob", dob);
        meta.put("gender", f("gender"));
        meta.put("username", f("agu"));
        meta.put("birthNo", "");
        meta.put("nationality", f("nation"));
        meta.put("blood", f("blood"));
        if (!phoneValue().isEmpty()) meta.put("phone", phoneValue());
        if (!f("recovery").isEmpty()) meta.put("recoveryEmail", f("recovery"));
        return meta;
    }

    private void continueFromContacts() {
        final String email = email();
        final String pass = pass();

        if (emailVerified) { show(verifySkipped ? 4 : 3); return; }    // আগেই তৈরি/verified (ঘরগুলো লক)

        if (email.equals(signedEmail)) {           // একই ইমেইল: শুধু নতুন কোড
            setBusy(true);
            AuthRepo.Callback cb = error -> {
                setBusy(false);
                if (isFinishing()) return;
                if (error != null) toast("Could not send a new code: " + error);
                show(3);
            };
            if (loginMode) AuthRepo.sendLoginCode(email, cb); else AuthRepo.resendVerification(email, cb);
            return;
        }

        setBusy(true);
        AuthRepo.signUp(email, pass, buildMeta(), error -> {
            if (isFinishing()) return;
            if (error != null) {
                setBusy(false);
                if (AuthRepo.EMAIL_EXISTS.equals(error)) {
                    js("fbErr", "emailTaken", "");
                    return;
                }
                String low = error.toLowerCase(Locale.ROOT);
                if (low.contains("sending confirmation email") || low.contains("sending email")
                        || low.contains("rate limit")) {
                    toast("We could not send the verification email right now. Please try again in a few minutes.");
                } else {
                    toast("Registration failed: " + error);
                }
                return;
            }
            signedEmail = email;
            signedPass = pass;
            put("code", "");
            if (SupabaseRest.isLoggedIn()) {
                // "Confirm email" বন্ধ: সাইন-আপেই session এসেছে → Verify ধাপ skip
                skipVerify();
            } else {
                // session আসেনি: পাসওয়ার্ড দিয়ে সোজা লগইন চেষ্টা (সার্ভারে confirm বন্ধ থাকলে চলবে)
                AuthRepo.login(email, pass, loginErr -> {
                    if (isFinishing()) return;
                    if (loginErr == null && SupabaseRest.isLoggedIn()) { skipVerify(); return; }
                    // সার্ভারে "Confirm email" এখনো চালু — আগের মতো কোড-ধাপে যাই (কাজ আটকাবে না)
                    setBusy(false);
                    loginMode = false;
                    show(3);
                });
            }
        });
    }

    /** Verify ধাপ বাদ: session আছে → AGU বসিয়ে সোজা Step 4 (Terms)। Email verify পরে রিমাইন্ডারে হবে। */
    private void skipVerify() {
        emailVerified = true;
        verifySkipped = true;
        claimAgn(() -> ensurePassword(() -> {
            setBusy(false);
            if (isFinishing()) return;
            if (signedEmail == null) signedEmail = email();
            if (signedPass == null) signedPass = pass();
            SecureStore.savePending(RegisterActivity.this, signedEmail, signedPass);
            AccountPhoto.refresh(RegisterActivity.this);
            show(4);
        }));
    }

    // ------------------------------------------------------------------ ধাপ ৩ : কোড + পাসওয়ার্ড
    /** Verify-only: শুধু কোড মেলায়; মিললে Email verified চিহ্নিত হয়ে আগের পেজে (Profile) ফেরে */
    private void verifyOnlyStep() {
        String code = f("code").replaceAll("[^0-9]", "");
        if (code.length() < 8) {
            js("fbBusy", false);
            js("fbErr", "code", "Enter the 8-digit code from your email");
            toast("Enter the 8-digit code from your email");
            return;
        }
        setBusy(true);
        AuthRepo.verifyLoginCode(signedEmail, code, error -> {
            if (isFinishing()) return;
            setBusy(false);
            if (error != null) {
                toast("Wrong or expired code. Check your Gmail and try again.");
                return;
            }
            EmailVerifyReminder.markVerified(RegisterActivity.this);   // রিমাইন্ডার বন্ধ + প্রোফাইলে emailVerified = true
            setResult(RESULT_OK);
            finish();
        });
    }

    private void verifyStep() {
        if (verifyOnly) { verifyOnlyStep(); return; }
        String code = f("code").replaceAll("[^0-9]", "");
        if (!emailVerified && code.length() < 8) {
            js("fbBusy", false);
            js("fbErr", "code", "Enter the 8-digit code from your email");
            toast("Enter the 8-digit code from your email");
            return;
        }
        String pv = synchronizedGet("verPass");
        if (pv.isEmpty() || !pv.equals(pass())) {
            js("fbBusy", false);
            js("fbErr", "pw", "The password you entered in Step-2 is incorrect.");
            return;
        }
        setBusy(true);
        if (emailVerified) {
            ensurePassword(() -> { setBusy(false); show(4); });
            return;
        }
        AuthRepo.Callback done = error -> {
            if (isFinishing()) return;
            if (error != null) {
                setBusy(false);
                toast("Wrong or expired code. Check your Gmail and try again.");
                return;
            }
            emailVerified = true;
            codeVerified = true;
            try { Db.mergeMyInfo(new JSONObject().put("emailVerified", true), e -> { }); }
            catch (Exception ignored) { }
            // ইমেইল ভেরিফাই হওয়ার সাথে সাথেই AGU নাম ও নম্বর একবার বসে যায় (এরপর ঘরগুলো লক)
            claimAgn(() -> ensurePassword(() -> {
                setBusy(false);
                if (signedEmail == null) signedEmail = email();
                if (signedPass == null) signedPass = pass();
                SecureStore.savePending(RegisterActivity.this, signedEmail, signedPass);
                AccountPhoto.refresh(RegisterActivity.this);
                show(4);
            }));
        };
        if (loginMode) AuthRepo.verifyLoginCode(signedEmail, code, done);
        else AuthRepo.verifyEmailCode(signedEmail, code, done);
    }

    private String synchronizedGet(String k) { synchronized (form) { return form.optString(k, ""); } }

    /** কোড পাঠানোর পরে পাসওয়ার্ড বদলানো হলে, verified session দিয়ে সার্ভারের পাসওয়ার্ড মিলিয়ে দেয় */
    private void ensurePassword(final Runnable ok) {
        final String pass = pass();
        if (pass.equals(signedPass)) { ok.run(); return; }
        try {
            SupabaseRest.call("PUT", "/auth/v1/user", new JSONObject().put("password", pass).toString(),
                    null, true, r -> {
                        if (isFinishing()) return;
                        if (r.ok()) { signedPass = pass; ok.run(); }
                        else { setBusy(false); toast("Could not set password: " + SupabaseRest.errorText(r)); }
                    });
        } catch (Exception e) {
            setBusy(false);
            toast("Could not set password");
        }
    }

    // ------------------------------------------------------------------ ধাপ ৪ : Agree & Register → Home
    private void finishRegister() {
        if (busy) return;
        if (!emailVerified && userSkipped && signedEmail != null) {
            // Skip: Supabase-এ "Confirm email" চালু থাকলেও লগইন করে Home-এ যেতে দেয় (skip-verify Edge Function)
            if (!netOk()) { js("fbBusy", false); return; }
            skipLogin();
            return;
        }
        if (!emailVerified || !SupabaseRest.isLoggedIn()) {
            js("fbBusy", false);
            toast("Please verify your email first");
            show(3);
            return;
        }
        if (!validateStep1()) { show(1); return; }
        if (!validateStep2()) { show(2); return; }

        setBusy(true);
        if (signedEmail == null) signedEmail = email();
        if (signedPass == null) signedPass = pass();
        SecureStore.savePending(this, signedEmail, signedPass);
        // তথ্য সার্ভারে মিলিয়ে দাও → AGU → Hometown → Phone/Email → রিকভারি → NID ছবি → হোম
        syncMetadata(() -> claimAgn(() -> saveCityInfo(() -> saveRecovery(() -> {
            if (certUri != null) uploadCert(this::goHome); else goHome();
        }))));
    }

    /** Skip করা ইউজারকে লগইন করায়। "Email not confirmed" এলে skip-verify ফাংশন দিয়ে অ্যাকাউন্ট কনফার্ম করে আবার লগইন */
    private void skipLogin() {
        setBusy(true);
        AuthRepo.login(signedEmail, pass(), err -> {
            if (isFinishing()) return;
            if (err == null && SupabaseRest.isLoggedIn()) { skipLoggedIn(); return; }
            if (!AuthRepo.isUnverified(err)) {
                setBusy(false);
                toast("Login failed: " + err);
                return;
            }
            try {
                String body = new JSONObject().put("email", signedEmail).put("password", pass()).toString();
                SupabaseRest.call("POST", "/functions/v1/skip-verify", body, null, false, r -> {
                    if (isFinishing()) return;
                    if (!r.ok()) {
                        setBusy(false);
                        toast("Could not skip verification: " + SupabaseRest.errorText(r));
                        return;
                    }
                    AuthRepo.login(signedEmail, pass(), err2 -> {
                        if (isFinishing()) return;
                        if (err2 == null && SupabaseRest.isLoggedIn()) { skipLoggedIn(); return; }
                        setBusy(false);
                        toast("Login failed: " + err2);
                    });
                });
            } catch (Exception e) {
                setBusy(false);
                toast("Could not skip verification");
            }
        });
    }

    private void skipLoggedIn() {
        setBusy(false);
        emailVerified = true;
        verifySkipped = true;
        finishRegister();
    }

    /** AGU নাম ও নম্বর একবারই বসে (ইমেইল ভেরিফাই হওয়ার পর; পরে ডাকলে সার্ভার অপরিবর্তিত রাখে) */
    private void claimAgn(final Runnable next) {
        try {
            SupabaseRest.call("POST", "/rest/v1/rpc/claim_username",
                    new JSONObject().put("p_username", f("agu")).toString(), null, true, r -> {
                        if (!r.ok()) toast("AGU number could not be set: " + SupabaseRest.errorText(r));
                        next.run();
                    });
        } catch (Exception e) {
            next.run();
        }
    }

    private void syncMetadata(final Runnable next) {
        try {
            JSONObject body = new JSONObject().put("data", new JSONObject(buildMeta()));
            SupabaseRest.call("PUT", "/auth/v1/user", body.toString(), null, true, r -> {
                try {
                    Db.patchMyProfile(new JSONObject().put("name", f("name")), e -> next.run());
                } catch (Exception ex) {
                    next.run();
                }
            });
        } catch (Exception e) {
            next.run();
        }
    }

    /**
     * Profile info-তে অটো যোগ: Hometown (ঐচ্ছিক), Nationality, Birthday, Gender,
     * Blood (ঐচ্ছিক) — সবই Public; Recovery Email আলাদা কী। তারপর Contact info।
     */
    private void saveCityInfo(final Runnable next) {
        try {
            JSONObject info = new JSONObject();
            JSONObject priv = new JSONObject();
            String dob = dobValue();
            String[][] vals = {
                    {"hometown", f("home")}, {"nationality", f("nation")},
                    {"dob", dob == null ? "" : dob}, {"gender", f("gender")}, {"blood", f("blood")}};
            for (String[] v : vals) {
                if (v[1].isEmpty()) continue;
                info.put(v[0], v[1]);
                priv.put(v[0].equals("dob") ? "birthday" : v[0], "public");
            }
            if (!f("recovery").isEmpty()) info.put("recoveryEmail", f("recovery"));
            if (info.length() == 0) { saveContactInfo(next); return; }
            PersonalInfoStore.save(info, priv, e -> saveContactInfo(next));
        } catch (Exception e) {
            next.run();
        }
    }

    /** Contact info: Email (Only me), Phone (Only me, ঐচ্ছিক), Recovery Email (Only me, ঐচ্ছিক), AGU নাম+নম্বর (Public) */
    private void saveContactInfo(final Runnable next) {
        try {
            JSONObject c = new JSONObject();
            String em = email();
            if (!em.isEmpty()) { c.put("email", em); c.put("email_priv", "me"); }
            String phone = phoneValue();
            if (!phone.isEmpty()) { c.put("phone", phone); c.put("phone_priv", "me"); }
            // Recovery Email: Profile edit → Contact info এই contact অবজেক্ট থেকেই পড়ে (Only me)
            String rec = f("recovery");
            if (!rec.isEmpty()) { c.put("recoveryEmail", rec); c.put("recoveryEmail_priv", "me"); }
            String agu = f("agu");
            if (!agu.isEmpty()) {
                String no = f("aguNo");
                c.put("agu", agu + (no.matches("\\d+") && !no.equals("0") ? no : ""));
                c.put("agu_priv", "public");
            }
            if (c.length() == 0) { next.run(); return; }
            ContactStore.update(c, e -> next.run());
        } catch (Exception e) {
            next.run();
        }
    }

    // ------------------------------------------------------------------ NID/BRC ছবি → অটো-ফিল
    private TextRecognizer rec() {
        if (recognizer == null) recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        return recognizer;
    }

    private void verifyNid(final Uri uri) {
        scanning = true;
        js("onNidLoading");
        new Thread(() -> {
            final Bitmap bmp = loadBitmap(uri);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (bmp == null) { nidFailed("Could not read this image", false); return; }
                // ১ম পাস: আসল ছবি, ২য় পাস: কনট্রাস্ট বাড়ানো কপি
                recognize(bmp, t1 -> recognize(NidImagePrep.forOcr(bmp), t2 -> onNidText(t1 + "\n" + t2)));
            });
        }).start();
    }

    private interface TextDone { void on(String text); }

    private void recognize(Bitmap bmp, TextDone d) {
        rec().process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener(r -> d.on(r.getText()))
                .addOnFailureListener(e -> d.on(""));
    }

    private void onNidText(String text) {
        scanning = false;
        NidAutoFill.Result r = NidAutoFill.parse(text);
        if (r.country == null) {
            // দেশ চেনা যায়নি (সমর্থিত দেশের কার্ড নয় / ছবি অস্পষ্ট) — কিছুই ভেরিফাই বা অটো-ফিল হবে না
            nidFailed("This does not look like a supported NID or birth certificate (Bangladesh). Try a sharper photo.", false);
            return;
        }
        // যা যা পাওয়া গেছে ফর্মে বসাও (সবই পরে হাতে বদলানো যায়)
        if (r.name != null) { put("name", r.name); put("nidName", r.name); }
        put("nation", r.country.nationality);       // কার্ডের দেশ অনুযায়ী (এখন Bangladesh; নতুন দেশ NidAutoFill.COUNTRIES-এ)
        if (r.gender != null) put("gender", r.gender);
        if (r.dob != null) {
            String[] p = r.dob.split("/");
            put("day", p[0]); put("month", p[1]); put("year", p[2]);
        }

        if (r.verified()) {
            nidVerified = true;
            nidNumber = r.nid;
            verName = r.name; verNation = r.country.nationality; verDob = r.dob;
            verGender = r.gender != null ? r.gender : "";
            sendNidResult("verified", "NID verified");
        } else {
            nidFailed("Some details could not be read. Try a sharper photo.", true);
        }
    }

    private void nidFailed(String msg, boolean keepFilled) {
        scanning = false;
        nidVerified = false;
        nidNumber = null;
        certUri = null;
        sendNidResult("failed", msg);
    }

    private void sendNidResult(String state, String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("state", state);
            o.put("msg", msg);
            o.put("form", new JSONObject(new Bridge().load()));
            o.put("ver", verJson());
            js("onNid", o.toString());
        } catch (Exception ignored) { }
    }

    /** ছবি লোড (লম্বা দিক ≤ 3000px) ও EXIF ঘোরানো ঠিক করা */
    private Bitmap loadBitmap(Uri uri) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) { BitmapFactory.decodeStream(in, null, o); }
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / sample > 3000) sample *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = sample;
            Bitmap bm;
            try (InputStream in = getContentResolver().openInputStream(uri)) { bm = BitmapFactory.decodeStream(in, null, o); }
            if (bm == null) return null;
            int rot = 0;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                int ori = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
                rot = ori == 6 ? 90 : ori == 3 ? 180 : ori == 8 ? 270 : 0;
            } catch (Exception ignored) { }
            if (rot != 0) {
                Matrix m = new Matrix();
                m.postRotate(rot);
                bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            }
            return bm;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ রিকভারি টেবিলে সেভ (পাসওয়ার্ড রিসেটের জন্য)
    /** NID নম্বর সার্ভারে সিক্রেট পেপার দিয়ে হ্যাশ হয়; ব্যর্থ হলেও সাইন-আপ আটকায় না */
    private void saveRecovery(final Runnable done) {
        if (!nidVerified || nidNumber == null) { done.run(); return; }
        try {
            JSONObject b = new JSONObject()
                    .put("p_nid", nidNumber)
                    .put("p_nid_name", f("nidName"))
                    .put("p_birth", dobValue())
                    .put("p_email", email())
                    .put("p_agu", f("agu"))
                    .put("p_name", f("name"));
            SupabaseRest.call("POST", "/rest/v1/rpc/save_nid_recovery", b.toString(), null, true,
                    r -> markNidVerifiedInProfile(done));
        } catch (Exception e) {
            done.run();
        }
    }

    /** Settings যেন জানে রেজিস্ট্রেশনেই NID/BRC ভেরিফাই হয়েছে (profiles.info) */
    private void markNidVerifiedInProfile(final Runnable done) {
        Db.getMine("profiles", (row, err) -> {
            if (err != null) { done.run(); return; }
            try {
                JSONObject info = row != null && row.optJSONObject("info") != null
                        ? row.optJSONObject("info") : new JSONObject();
                String dobNow = dobValue();
                String gender = f("gender");

                boolean nameOk = verName != null && !verName.isEmpty() && f("name").equals(verName);
                boolean dobOk = verDob != null && verDob.equals(dobNow);
                boolean genderOk = verGender == null || verGender.isEmpty() || verGender.equals(gender);
                boolean match = nidVerified && nameOk && dobOk && genderOk;

                info.put("nidVerified", match);
                info.put("nidVerName", verName == null ? "" : verName);
                info.put("nidVerDob", verDob == null ? "" : verDob);
                info.put("nidVerGender", verGender == null ? "" : verGender);

                info.put("nidName", f("nidName"));
                info.put("nidNo", nidNumber);
                info.put("dob", dobNow == null ? "" : dobNow);
                info.put("nationality", f("nation"));
                info.put("gender", gender);
                info.put("genderVerified", verGender != null && !verGender.isEmpty() && verGender.equals(gender));
                info.put("blood", f("blood"));
                Db.patchMyProfile(new JSONObject().put("info", info), e2 -> done.run());
            } catch (Exception ex) {
                done.run();
            }
        });
    }

    // ------------------------------------------------------------------ জন্ম নিবন্ধনের ফাইল (ঐচ্ছিক)
    private void uploadCert(final Runnable done) {
        try {
            InputStream in = getContentResolver().openInputStream(certUri);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
            if (in != null) in.close();
            byte[] bytes = out.toByteArray();
            if (bytes.length > 5 * 1024 * 1024) {
                toast("File is larger than 5MB, not uploaded");
                done.run();
                return;
            }
            String mime = getContentResolver().getType(certUri);
            if (mime == null) mime = "image/jpeg";
            String ext = mime.contains("png") ? "png" : "jpg";
            Media.upload(bytes, "birth_cert", "birth_cert." + ext, mime, (key, e) -> {
                if (e != null) {
                    toast("File upload failed: " + e);
                    done.run();
                    return;
                }
                try {
                    JSONObject row = new JSONObject()
                            .put("user_id", SupabaseRest.uid())
                            .put("birth_cert_key", key);
                    Db.upsert("signup_extra", row, e2 -> done.run());
                } catch (Exception ex) {
                    done.run();
                }
            });
        } catch (Exception e) {
            done.run();
        }
    }

    private void goHome() {
        // Email verify ছাড়া ঢুকলে: ৩ দিনের ঘড়ি + ২ ঘণ্টা পর পর রিমাইন্ডার (চাপলে Edit profile > Contact info)
        if (!codeVerified) EmailVerifyReminder.registerSkipped(this, SupabaseRest.uid());
        Intent i = new Intent(this, HomeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }
}

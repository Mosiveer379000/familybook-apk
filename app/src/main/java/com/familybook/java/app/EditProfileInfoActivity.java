package com.familybook.app;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Patterns;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/**
 * Settings & Privacy > Edit Profile info  (আগের নাম: Account verification)
 *
 * পেজটি assets/edit_profile_info.html (WebView)। ডাটা profiles.info-তে সেভ হয় — Profile > Edit এর
 * Personal info / Contact info সেকশনও ঠিক একই জায়গা পড়ে, তাই এখানে বদলালে Profile-এ অটো বদলায়
 * (আর Profile থেকে বদলালে এখানে অটো দেখায়)। দুই জায়গায় আলাদা কপি নেই।
 *
 * HTML <-> Java (window.FBEdit):
 *   load()            : ডাটা আনে -> window.fbEditData(jsonString, partial)
 *   save(json)        : Save বাটন (নিয়ম আগের Account verification-এর মতোই) -> fbSaved(ok, msg)
 *   pickDoc(type)     : "nid" | "brc" — Camera/Gallery বেছে ছবি নেয়       -> fbDocPicked(type, name)
 *   verify()          : OCR দিয়ে NID/BRC যাচাই                            -> fbVerifyProgress(p, text), fbVerified(json), fbVerifyFailed(msg)
 *   reset()           : সার্ভারে reset_nid                                -> fbResetDone(ok, msg)
 *   syncReg()         : রেজিস্ট্রেশনের তথ্য থেকে খালি ঘর ভরে (AGU আইকন)  -> fbEditData(...)
 *   openEditor(name)  : Other informations / Relationship ইত্যাদির আগের Activity খোলে
 *   toast(msg), close()
 *   Back বাটন         : window.fbEditBack() (true = HTML নিজে সামলেছে)
 *
 * নিরাপত্তা: NID/BRC যাচাইয়ের ফলাফল (nidName, nidNo, verified, জাতীয়তা, জন্মদিন, লক করা জেন্ডার)
 * শুধু Java-তে থাকে; HTML থেকে আসা মান এগুলোর জন্য ধরা হয় না।
 */
public class EditProfileInfoActivity extends AppCompatActivity {

    private static final String PAGE = "file:///android_asset/edit_profile_info.html";
    private static final int AGN_EDITABLE_FROM = 1001;
    private static final String[] GENDERS = {"Male", "Female", "Other"};
    private static final String[] BLOODS = {"A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-"};

    private WebView web;
    private final Handler h = new Handler(Looper.getMainLooper());
    private TextRecognizer recognizer;

    private Uri uriNid, uriBrc, cameraUri;
    private boolean pickingNid = true;
    private ActivityResultLauncher<String> galleryLauncher, permLauncher;
    private ActivityResultLauncher<Uri> cameraLauncher;
    private ActivityResultLauncher<Intent> placeLauncher;

    // ---- সার্ভার থেকে আসা অবস্থা ----
    private boolean loaded = false, busy = false, saving = false;
    private String dbName = "", savedProfileName = "", savedUsername = "";
    private int agn = 0, nameEdits = 0;
    private long lastNameEdit = 0;
    private boolean nidVerified = false, nidNamePublic = false, genderVerified = false;
    private String nidFrontKey = "", nidBidKey = "", nidDoc = "", nidName = "", nidNo = "";
    private String verName = "", verDob = "", verGender = "";
    private String nationality = "", gender = "", dob = "";
    private final ArrayList<String> saveNotes = new ArrayList<>();
    private String pendingNote = null;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Me.isLoggedIn() || Me.uid() == null) { finish(); return; }

        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        initLaunchers();

        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);          // file:///android_asset ও android_res তবুও চলে
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setTextZoom(100);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        web.setBackgroundColor(DC.bg());
        web.setWebViewClient(new WebGuard.Client() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString();
                return !(u.startsWith("file:///android_asset/") || u.startsWith("file:///android_res/")
                        || u.startsWith(WebGuard.OFFLINE));
            }
        });
        web.addJavascriptInterface(new Bridge(), "FBEdit");
        WebDark.attach(web);
        web.loadUrl(PAGE);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web == null) { finish(); return; }
                web.evaluateJavascript("window.fbEditBack ? window.fbEditBack() : false", v -> {
                    if (!"true".equals(v)) finish();
                });
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        // Relationship / Bio / Links ইত্যাদি এডিটর থেকে ফিরলে শুধু ওই অংশ নতুন করে আনে (না-সেভ করা লেখা মোছে না)
        if (loaded && !busy) load(true);
    }

    @Override protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (web != null) {
            web.removeJavascriptInterface("FBEdit");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ JS helpers

    private void js(String code) {
        if (web == null || isFinishing() || isDestroyed()) return;
        web.evaluateJavascript(code, null);
    }

    private void jsCall(String fn, Object... args) {
        StringBuilder sb = new StringBuilder("window.").append(fn).append("&&window.").append(fn).append("(");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) sb.append(',');
            Object a = args[i];
            if (a instanceof String) sb.append(JSONObject.quote((String) a));
            else sb.append(String.valueOf(a));
        }
        js(sb.append(")").toString());
    }

    private void toast(String m) { TopToast.show(this, m); }

    // ------------------------------------------------------------------ লোড

    private void load(final boolean partial) {
        Db.getMine("profiles", (row, err) -> {
            if (isFinishing()) return;
            if (err != null) { toast(err); if (!loaded) finish(); return; }
            final JSONObject info = row != null && row.optJSONObject("info") != null
                    ? row.optJSONObject("info") : new JSONObject();

            if (!partial || !loaded) readState(row, info);

            // রেজিস্ট্রেশনের তথ্য থেকে খালি ঘর (সেভের আগ পর্যন্ত শুধু দেখায়, সার্ভারে লেখে না)
            RegSync.fetch(src -> {
                if (isFinishing()) return;
                if (!partial) fillEmptyFromRegistration(src);
                loaded = true;
                loadCategoriesThenPush(row, info, src, partial);
            });
        });
    }

    private void readState(JSONObject row, JSONObject info) {
        dbName = Db.s(row, "name");
        nidNamePublic = info.optBoolean("nidNamePublic", false);
        savedProfileName = info.optString("profileName", "");
        if (savedProfileName.isEmpty()) savedProfileName = nidNamePublic ? "" : dbName;
        savedUsername = Db.s(row, "username");
        agn = row == null ? 0 : row.optInt("agn", 0);
        nameEdits = info.optInt("nameEdits", 0);
        lastNameEdit = info.optLong("nameEditedAt", 0);
        nidVerified = info.optBoolean("nidVerified", false);
        genderVerified = nidVerified && info.optBoolean("genderVerified", false);
        nidFrontKey = info.optString("nidFrontKey", "");
        nidBidKey = info.optString("nidBidKey", "");
        nidDoc = info.optString("nidDoc", "");
        nidName = info.optString("nidName", "");
        nidNo = info.optString("nidNo", "");
        verName = info.optString("nidVerName", "");
        verDob = info.optString("nidVerDob", "");
        verGender = info.optString("nidVerGender", "");
        nationality = info.optString("nationality", "").trim();
        gender = info.optString("gender", "").trim();
        dob = info.optString("dob", "").trim();

        if (nidVerified) {
            if (verName.isEmpty()) verName = nidName;
            String why = nidMismatch(verName, verDob, verGender,
                    (nidNamePublic || !STRICT_MATCH) ? "" : savedProfileName, dob, gender);
            if (why != null) {
                dropVerification();
                if (savedProfileName.isEmpty()) savedProfileName = dbName;
                pendingNote = "NID not verified: your " + why + " does not match the NID/BRC.";
            }
        }
    }

    private void fillEmptyFromRegistration(JSONObject src) {
        if (nationality.isEmpty()) nationality = src.optString("nationality", "").trim();
        if (gender.isEmpty()) gender = src.optString("gender", "").trim();
        if (!dob.matches("\\d{1,2}/\\d{1,2}/\\d{4}")) {
            String d = src.optString("dob", "").trim();
            dob = d.matches("\\d{1,2}/\\d{1,2}/\\d{4}") ? d : "";
        }
    }

    private void loadCategoriesThenPush(JSONObject row, JSONObject info, JSONObject src, boolean partial) {
        SupabaseRest.call("GET", "/rest/v1/profile_categories?user_id=eq." + Me.uid()
                + "&select=categories&limit=1", null, null, true, r -> {
            if (isFinishing()) return;
            JSONArray cats = new JSONArray();
            try {
                if (r.ok()) {
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() > 0 && a.optJSONObject(0) != null
                            && a.optJSONObject(0).optJSONArray("categories") != null) {
                        cats = a.optJSONObject(0).optJSONArray("categories");
                    }
                }
            } catch (Exception ignored) { }
            pushData(row, info, src, cats, partial);
        });
    }

    private void pushData(JSONObject row, JSONObject info, JSONObject src, JSONArray cats, boolean partial) {
        try {
            JSONObject o = new JSONObject();
            JSONObject c = info.optJSONObject("contact") != null ? info.optJSONObject("contact") : new JSONObject();
            JSONObject priv = info.optJSONObject("priv");

            o.put("profileName", nidNamePublic ? nidName : savedProfileName);
            o.put("fullNameLocked", nidNamePublic);
            o.put("nameLocked", AgnRules.isNameLocked(nameEdits, lastNameEdit, System.currentTimeMillis()));
            o.put("nidName", nidVerified ? nidName : "");
            o.put("nidNo", nidVerified ? nidNo : "");
            o.put("nidVerified", nidVerified);
            o.put("nidDoc", nidVerified ? nidDoc : "");
            o.put("genderVerified", genderVerified);

            o.put("currentCity", info.optString("currentCity", "").trim());
            o.put("hometown", info.optString("hometown", "").trim());
            o.put("nationality", nationality);
            o.put("dob", dob);
            o.put("gender", gender);
            o.put("blood", fallback(info.optString("blood", "").trim(), src.optString("blood", "").trim()));

            String rel = info.optString("relationship", "").trim();
            JSONObject relWith = info.optJSONObject("relationshipWith");
            if (!rel.isEmpty() && relWith != null && !relWith.optString("name", "").isEmpty()) {
                rel = rel + " to " + relWith.optString("name");
            }
            o.put("relationship", rel);
            o.put("relationshipVerified", info.optBoolean("relationshipVerified", false));

            JSONObject p = new JSONObject();
            for (String k : new String[]{"currentCity", "hometown", "nationality", "birthday",
                    "relationship", "gender", "blood"}) {
                p.put(k, PersonalInfoStore.privOf(priv, k, "relationship".equals(k) ? "me" : "public"));
            }
            o.put("priv", p);

            // Contact (Profile > Contact info-এর সাথে একই: info.contact)
            String phone = fallback(c.optString("phone", "").trim(), fallback(info.optString("phone", "").trim(),
                    src.optString("phone", "").trim()));
            String rec = fallback(c.optString("recoveryEmail", "").trim(), fallback(info.optString("recoveryEmail", "").trim(),
                    src.optString("recoveryEmail", "").trim()));
            String un = savedUsername;
            String agu = c.optString("agu", "").trim();
            if (agu.isEmpty() && !un.isEmpty()) agu = un + (agn > 0 ? String.valueOf(agn) : "");
            String mail = Me.email() == null ? "" : Me.email();

            JSONObject ct = new JSONObject();
            ct.put("phone", phone);
            ct.put("phone_priv", ContactStore.norm(c.optString("phone_priv", ""), ContactStore.ME));
            ct.put("email", mail);
            ct.put("email_priv", ContactStore.norm(c.optString("email_priv", ""), ContactStore.ME));
            ct.put("recoveryEmail", rec);
            ct.put("recoveryEmail_priv", ContactStore.norm(c.optString("recoveryEmail_priv", ""), ContactStore.ME));
            ct.put("agu", agu);
            ct.put("agu_priv", ContactStore.norm(c.optString("agu_priv", ""), ContactStore.PUBLIC));
            ct.put("agn", agn);
            ct.put("aguNumberEditable", agn >= AGN_EDITABLE_FROM);
            ct.put("aguEditable", agn > 0);
            ct.put("socialCount", c.optJSONArray("social") == null ? 0 : c.optJSONArray("social").length());
            o.put("contact", ct);

            // Other informations: সারাংশ
            JSONObject other = new JSONObject();
            other.put("bio", row == null || row.isNull("bio") ? "" : row.optString("bio", ""));
            other.put("categories", cats);
            other.put("links", names(info.optJSONArray("links"), "title", "url"));
            other.put("communities", names(info.optJSONArray("communities"), "name", null));
            other.put("work", names(info.optJSONArray(CareerStore.WORK), "name", null));
            other.put("education", names(info.optJSONArray(CareerStore.EDU), "name", null));
            other.put("hobbies", strings(info.optJSONArray("hobbies")));
            other.put("travel", strings(info.optJSONArray("travel_places")));
            other.put("languages", strings(info.optJSONArray("languages")));
            JSONArray ints = new JSONArray();
            for (int k = 0; k < InterestKind.KEY.length; k++) {
                JSONArray a = strings(info.optJSONArray(InterestKind.KEY[k]));
                if (a.length() > 0) ints.put(new JSONObject().put("label", InterestKind.LABEL[k]).put("items", a));
            }
            other.put("interests", ints);
            o.put("other", other);

            if (pendingNote != null) { o.put("note", pendingNote); pendingNote = null; }
            jsCall("fbEditData", o.toString(), partial);
        } catch (Exception e) {
            toast("Could not load profile");
        }
    }

    private static String fallback(String a, String b) { return a.isEmpty() ? b : a; }

    private static JSONArray strings(JSONArray a) {
        JSONArray out = new JSONArray();
        for (int i = 0; a != null && i < a.length(); i++) {
            String s = a.optString(i, "").trim();
            if (!s.isEmpty()) out.put(s);
        }
        return out;
    }

    private static JSONArray names(JSONArray a, String key, String alt) {
        JSONArray out = new JSONArray();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            String s = o.optString(key, "").trim();
            if (s.isEmpty() && alt != null) s = o.optString(alt, "").trim();
            if (!s.isEmpty()) out.put(s);
        }
        return out;
    }

    // ------------------------------------------------------------------ ছবি বাছাই

    private void initLaunchers() {
        permLauncher = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
            if (ok) openCamera(); else toast("Camera permission denied");
        });
        galleryLauncher = registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
            if (uri != null) docPicked(uri);
        });
        cameraLauncher = registerForActivityResult(new ActivityResultContracts.TakePicture(), ok -> {
            if (ok && cameraUri != null) docPicked(cameraUri);
        });
        placeLauncher = registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() != RESULT_OK || r.getData() == null) return;
            String place = r.getData().getStringExtra(LocationActivity.EXTRA_LOCATION);
            if (place == null || place.trim().isEmpty()) return;
            addTravelPlace(place.trim());
        });
    }

    private void docPicked(final Uri uri) {
        final boolean nid = pickingNid;
        if (nid) uriNid = uri; else uriBrc = uri;
        final String name = fileName(uri);
        // ছোট প্রিভিউ শুধু স্ক্রিনে দেখানোর জন্য (কোথাও সেভ হয় না)
        new Thread(() -> {
            String thumb = "";
            try {
                Bitmap b = loadBitmap(uri);
                if (b != null) {
                    float sc = Math.min(1f, 200f / Math.max(b.getWidth(), b.getHeight()));
                    Bitmap t = Bitmap.createScaledBitmap(b, Math.max(1, (int) (b.getWidth() * sc)),
                            Math.max(1, (int) (b.getHeight() * sc)), true);
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    t.compress(Bitmap.CompressFormat.JPEG, 70, bo);
                    thumb = "data:image/jpeg;base64," + android.util.Base64.encodeToString(bo.toByteArray(), android.util.Base64.NO_WRAP);
                }
            } catch (Exception ignored) { }
            final String fthumb = thumb;
            runOnUiThread(() -> { if (!isFinishing()) jsCall("fbDocPicked", nid ? "nid" : "brc", name, fthumb); });
        }).start();
    }

    /** বাছাই করা ছবির ফাইলের নাম (যেমন nid_front.png) */
    private String fileName(Uri uri) {
        String n = null;
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) n = c.getString(0);
        } catch (Exception ignored) { }
        if (n == null || n.trim().isEmpty()) {
            String seg = uri.getLastPathSegment();
            n = seg == null ? "" : seg;
            int slash = n.lastIndexOf('/');
            if (slash >= 0) n = n.substring(slash + 1);
        }
        n = n.trim();
        return n.isEmpty() ? (pickingNid ? "nid_front.png" : "brc.png") : n;
    }

    private void showPicker(boolean nid) {
        if (busy) return;
        if (nidVerified) { toast("Already verified. Tap Reset to verify a different document."); return; }
        pickingNid = nid;
        new AlertDialog.Builder(this).setTitle("Select Image Source")
                .setItems(new CharSequence[]{"Camera", "Gallery"}, (d, which) -> {
                    if (which == 0) openCamera(); else galleryLauncher.launch("image/*");
                }).show();
    }

    private void openCamera() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            permLauncher.launch(android.Manifest.permission.CAMERA);
            return;
        }
        try {
            File f = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES),
                    "doc_" + System.currentTimeMillis() + ".jpg");
            cameraUri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            cameraLauncher.launch(cameraUri);
        } catch (Exception e) {
            toast("Could not open camera: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ NID / BRC ভেরিফাই

    private void startVerify() {
        if (busy) return;
        if (nidVerified) { toast("Already verified. Tap Reset to verify again."); return; }
        if (uriNid == null && uriBrc == null) { toast("Please provide NID (front) or BRC image first"); return; }
        final Uri target = uriNid != null ? uriNid : uriBrc;
        final boolean isBrc = uriNid == null;
        busy = true;
        jsCall("fbVerifyProgress", 0, "Scanning...");
        ValueAnimator an = ValueAnimator.ofInt(0, 90);
        an.setDuration(1200);
        an.addUpdateListener(a -> jsCall("fbVerifyProgress", (Integer) a.getAnimatedValue(), "Scanning..."));
        an.start();

        new Thread(() -> {
            final Bitmap bmp = loadBitmap(target);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (bmp == null) { verifyFailed("Could not read image, please provide a clearer picture."); return; }
                recognize(bmp, t1 -> recognize(NidImagePrep.forOcr(bmp), t2 -> onOcr(t1 + "\n" + t2, isBrc)));
            });
        }).start();
    }

    private interface TextDone { void on(String text); }

    private void recognize(Bitmap bmp, TextDone d) {
        recognizer.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener(r -> d.on(r.getText()))
                .addOnFailureListener(e -> d.on(""));
    }

    private void onOcr(String text, boolean isBrc) {
        final NidAutoFill.Result r = NidAutoFill.parse(text);
        if (r.country == null) {
            verifyFailed("This does not look like a supported NID or birth certificate (Bangladesh). Try a sharper photo.");
            return;
        }
        if (!r.verified()) { verifyFailed("Some details could not be read. Try a sharper photo."); return; }

        // Register page does not reject on mismatch: the card is the source of truth and its values fill the form.
        // Set STRICT_MATCH = true to also block when the card differs from the saved profile.
        if (STRICT_MATCH) {
            String why = nidMismatch(r.name == null ? "" : r.name, r.dob == null ? "" : r.dob,
                    r.gender == null ? "" : r.gender, nidNamePublic ? "" : currentTypedName, dob, gender);
            if (why != null) {
                verifyFailed("NID/BRC does not match your " + why + ". Verification not completed.");
                return;
            }
        }
        final String idNumber = (r.nid != null && !r.nid.isEmpty()) ? r.nid : IdentityLink.extractNumber(text);
        uploadDoc(isBrc ? uriBrc : uriNid, isBrc, () -> {
            IdentityLink.saveMine(isBrc ? "BID" : "NID", idNumber);
            completeVerify(r, idNumber, isBrc);
        });
    }

    /** HTML-এ এই মুহূর্তে লেখা Full Name (ভেরিফাইয়ের সময় মিলাতে) */
    private String currentTypedName = "";

    /** false = same as the Register page (card values win). true = reject when card differs from saved profile */
    static final boolean STRICT_MATCH = false;

    private void completeVerify(NidAutoFill.Result r, String idNumber, boolean isBrc) {
        nidName = r.name == null ? "" : r.name;
        nationality = r.country != null ? r.country.demonym : "Bangladeshi";
        if (r.gender != null) { gender = r.gender; genderVerified = true; }
        if (r.dob != null) dob = r.dob;
        nidNo = idNumber == null ? "" : idNumber;
        nidDoc = isBrc ? "BRC" : "NID";
        verName = nidName;
        verDob = r.dob == null ? "" : normDob(r.dob);
        verGender = r.gender != null ? r.gender : "";
        nidVerified = true;
        busy = false;
        clearPicked();   // ভেরিফাইয়ের পর ছবি ফোনে/স্ক্রিনে রাখা হয় না
        try {
            JSONObject o = new JSONObject()
                    .put("nidName", nidName).put("nidNo", nidNo).put("nidDoc", nidDoc)
                    .put("nationality", nationality).put("dob", dob).put("gender", gender)
                    .put("genderVerified", genderVerified).put("nidVerified", true);
            jsCall("fbVerified", o.toString());
        } catch (Exception ignored) { }
    }

    private void uploadDoc(Uri uri, boolean brc, Runnable ok) {
        jsCall("fbVerifyProgress", 92, "Uploading...");
        new Thread(() -> {
            byte[] data = null;
            String mime = getContentResolver().getType(uri);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while (in != null && (n = in.read(buf)) > 0) bo.write(buf, 0, n);
                data = bo.toByteArray();
            } catch (Exception ignored) { }
            final byte[] fd = data;
            final String mt = mime == null ? "image/jpeg" : mime;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (fd == null || fd.length == 0) { verifyFailed("Failed to read image data."); return; }
                Media.upload(fd, brc ? "birth_cert" : "nid", brc ? "bid.jpg" : "nid-front.jpg", mt, (key, err) -> {
                    if (isFinishing()) return;
                    if (err != null) { verifyFailed("Upload failed: " + err); return; }
                    if (brc) nidBidKey = key; else nidFrontKey = key;
                    ok.run();
                });
            });
        }).start();
    }

    private void verifyFailed(String msg) {
        busy = false;
        jsCall("fbVerifyFailed", msg);
    }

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

    // ------------------------------------------------------------------ রিসেট

    private void startReset() {
        if (busy) return;
        if (!nidVerified) { clearPicked(); jsCall("fbResetDone", true, "Uploads cleared"); return; }
        new AlertDialog.Builder(this).setTitle("NID Reset")
                .setMessage("NID/BRC images will be deleted and verification will reset. Do you want to continue?")
                .setPositiveButton("Reset", (d, w) -> resetOnServer())
                .setNegativeButton("Cancel", null).show();
    }

    private void resetOnServer() {
        busy = true;
        SupabaseRest.call("POST", "/rest/v1/rpc/reset_nid", "{}", null, true, r -> {
            if (isFinishing()) return;
            busy = false;
            if (!r.ok()) { jsCall("fbResetDone", false, SupabaseRest.errorText(r)); return; }
            dropVerification();
            nidFrontKey = ""; nidBidKey = "";
            clearPicked();
            jsCall("fbResetDone", true, "NID reset successfully. Please verify again.");
        });
    }

    private void clearPicked() { uriNid = null; uriBrc = null; }

    private void dropVerification() {
        nidVerified = false; genderVerified = false; nidNamePublic = false;
        nidDoc = ""; nidName = ""; nidNo = "";
        verName = ""; verDob = ""; verGender = "";
    }

    // ------------------------------------------------------------------ মিল যাচাই (আগের মতোই)

    private String nidMismatch(String vName, String vDob, String vGender,
                               String curName, String curDob, String curGender) {
        if (!vName.isEmpty() && !curName.isEmpty() && !namesMatch(vName, curName)) return "Profile Name";
        if (!vDob.isEmpty() && !curDob.isEmpty() && !normDob(vDob).equals(normDob(curDob))) return "Birthday";
        if (!vGender.isEmpty() && !curGender.isEmpty() && !vGender.equalsIgnoreCase(curGender)) return "Gender";
        return null;
    }

    private static String normDob(String d) {
        try {
            String[] p = d.trim().split("/");
            return Integer.parseInt(p[0]) + "/" + Integer.parseInt(p[1]) + "/" + Integer.parseInt(p[2]);
        } catch (Exception e) {
            return d == null ? "" : d.trim();
        }
    }

    private static Set<String> nameTokens(String s) {
        Set<String> out = new HashSet<>();
        for (String t : s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L} ]", " ").trim().split("\\s+")) {
            if (t.isEmpty()) continue;
            if (t.equals("md") || t.equals("mohd") || t.equals("mohammad") || t.equals("mohammed")
                    || t.equals("muhammad") || t.equals("mohammod") || t.equals("mr")) continue;
            out.add(t);
        }
        return out;
    }

    private static boolean namesMatch(String a, String b) {
        Set<String> x = nameTokens(a), y = nameTokens(b);
        if (x.isEmpty() || y.isEmpty()) return a.trim().equalsIgnoreCase(b.trim());
        return x.containsAll(y) || y.containsAll(x);
    }

    // ------------------------------------------------------------------ সেভ

    /** "Mosiveer" + 379 → username/number আলাদা করে */
    private static String[] splitAgu(String raw) {
        String t = raw == null ? "" : raw.trim().replace("@", "").replace(" ", "").toLowerCase(Locale.ROOT);
        int i = 0;
        while (i < t.length() && !Character.isDigit(t.charAt(i))) i++;
        return new String[]{t.substring(0, i), t.substring(i)};
    }

    private String phoneValue(String raw) {
        String p = raw == null ? "" : raw.replaceAll("[\\s-]", "");
        if (p.isEmpty()) return "";
        if (p.startsWith("+880")) p = p.substring(4);
        else if (p.startsWith("880")) p = p.substring(3);
        else if (p.startsWith("0")) p = p.substring(1);
        return p.matches("1[0-9]{9}") ? "+880" + p : null;
    }

    private String dobValue(String d0) {
        String s = d0 == null ? "" : d0.trim();
        if (s.isEmpty()) return "";
        String[] p = s.split("/");
        if (p.length != 3 || p[2].length() != 4) return null;
        try {
            int di = Integer.parseInt(p[0].trim()), mi = Integer.parseInt(p[1].trim()), yi = Integer.parseInt(p[2].trim());
            Calendar c = Calendar.getInstance();
            c.setLenient(false);
            c.clear();
            c.set(yi, mi - 1, di);
            Date date = c.getTime();
            if (yi < 1900 || date.after(new Date())) return null;
            return di + "/" + mi + "/" + yi;
        } catch (Exception e) {
            return null;
        }
    }

    /** নিয়ম: কোনো একটি তথ্য ভুল বা লক থাকলে শুধু সেটি আগের মতো থাকে, বাকি সব সেভ হয়। */
    private void submit(String json) {
        if (saving) return;
        if (!loaded) { saveDone(false, "Please wait, loading your profile"); return; }
        if (busy) { saveDone(false, "Please wait, verification is running"); return; }
        final JSONObject in;
        try { in = new JSONObject(json); } catch (Exception e) { saveDone(false, "Save failed"); return; }
        saveNotes.clear();
        saving = true;

        final long now = System.currentTimeMillis();
        final String typed = in.optString("profileName", "").trim();
        boolean nameChanged = false;
        String newName = savedProfileName;
        if (!nidNamePublic && !typed.equals(savedProfileName)) {
            if (!typed.matches("[\\p{L} .]{2,40}")) {
                saveNotes.add("Full Name unchanged (letters only, 2-40).");
            } else {
                String block = AgnRules.nameEditBlock(nameEdits, lastNameEdit, now);
                if (block == null) { nameChanged = true; newName = typed; }
                else saveNotes.add("LOCKED".equals(block) ? "Full Name is locked." : "Full Name unchanged. " + block);
            }
        }

        // AGU নাম ও নম্বর (157-1000: শুধু নাম; 1001+: নাম ও নম্বর; নম্বর নেই: লক)
        String[] want = splitAgu(in.optString("agu", ""));
        String uname = savedUsername;
        int wantAgn = 0;
        boolean claim = false;
        if (agn > 0) {
            boolean nameCh = !want[0].isEmpty() && !want[0].equals(savedUsername);
            if (nameCh && !AgnRules.USERNAME_AGN.matcher(want[0]).matches()) {
                saveNotes.add("AGU Name unchanged (4-8 small letters a-z only).");
                nameCh = false;
            }
            boolean numCh = false;
            if (agn >= AGN_EDITABLE_FROM && !want[1].isEmpty() && !want[1].equals(String.valueOf(agn))) {
                if (want[1].matches("\\d{4,6}") && Integer.parseInt(want[1]) >= AGN_EDITABLE_FROM) {
                    wantAgn = Integer.parseInt(want[1]);
                    numCh = true;
                } else {
                    saveNotes.add("AGU number unchanged (must be " + AGN_EDITABLE_FROM + " or higher).");
                }
            } else if (agn < AGN_EDITABLE_FROM && !want[1].isEmpty() && !want[1].equals(String.valueOf(agn))) {
                saveNotes.add("AGU number is locked.");
            }
            if (nameCh) uname = want[0];
            claim = nameCh || numCh;
        } else if (!want[0].isEmpty() && !want[0].equals(savedUsername)) {
            saveNotes.add("AGU Name unchanged (no AGU number was assigned at registration).");
        }

        final boolean fNameChanged = nameChanged;
        final String fNewName = newName;
        if (claim) claimUsername(uname, wantAgn, fNameChanged, fNewName, now, in);
        else persist(fNameChanged, fNewName, now, in);
    }

    private void claimUsername(String uname, int wantAgn, boolean nameChanged, String newName, long now, JSONObject in) {
        try {
            JSONObject body = new JSONObject().put("p_username", uname);
            if (wantAgn > 0) body.put("p_agn", wantAgn);
            SupabaseRest.call("POST", "/rest/v1/rpc/claim_username", body.toString(), null, true, r -> {
                if (isFinishing()) return;
                if (!r.ok()) {
                    saveNotes.add("AGU Name/number not changed: " + SupabaseRest.errorText(r));
                    persist(nameChanged, newName, now, in);
                    return;
                }
                try {
                    JSONObject o = new JSONObject(r.body);
                    savedUsername = o.optString("username", uname);
                    if (wantAgn > 0 && !o.isNull("agn")) agn = o.optInt("agn", agn);
                } catch (Exception ignored) { savedUsername = uname; }
                persist(nameChanged, newName, now, in);
            });
        } catch (Exception e) {
            saveNotes.add("AGU Name/number not changed.");
            persist(nameChanged, newName, now, in);
        }
    }

    private void persist(boolean nameChanged, String newName, long now, JSONObject in) {
        Db.getMine("profiles", (row, err) -> {
            if (isFinishing()) return;
            if (err != null) { saveDone(false, err); return; }
            try {
                JSONObject info = row != null && row.optJSONObject("info") != null
                        ? row.optJSONObject("info") : new JSONObject();
                String profileName = nameChanged ? newName : (savedProfileName.isEmpty() ? newName : savedProfileName);
                if (nameChanged) { nameEdits++; lastNameEdit = now; }

                // লক করা মান: ভেরিফাই হলে জাতীয়তা/জন্মদিন, আর জেন্ডার (NID থেকে এলে) HTML-এর মান ধরা হয় না
                String natIn = in.optString("nationality", "").trim();
                String dobIn = in.optString("dob", "").trim();
                String genIn = in.optString("gender", "").trim();
                if (!nidVerified) {
                    nationality = natIn;
                    String dv = dobValue(dobIn);
                    if (dv != null) dob = dv; else saveNotes.add("Birthday unchanged (invalid date).");
                }
                if (!genderVerified) {
                    if (genIn.isEmpty() || contains(GENDERS, genIn)) gender = genIn;
                    else saveNotes.add("Gender unchanged (Male / Female / Other).");
                }
                String blood = in.optString("blood", "").trim();
                if (!blood.isEmpty() && !contains(BLOODS, blood)) {
                    blood = info.optString("blood", "");
                    saveNotes.add("Blood group unchanged (A+, A-, B+, B-, AB+, AB-, O+, O-).");
                }

                if (nidVerified) {
                    String why = nidMismatch(verName, verDob, verGender, (nidNamePublic || !STRICT_MATCH) ? "" : profileName, dob, gender);
                    if (why != null) {
                        dropVerification();
                        saveNotes.add("NID verification removed: " + why + " does not match your NID/BRC.");
                    }
                }
                boolean nidPublic = nidNamePublic && nidVerified && !nidName.isEmpty();

                info.put("profileName", profileName);
                info.put("nameEdits", nameEdits);
                info.put("nameEditedAt", lastNameEdit);
                info.put("nidVerified", nidVerified);
                info.put("nidDoc", nidVerified ? nidDoc : "");
                info.put("nidName", nidVerified ? nidName : "");
                info.put("nidNo", nidVerified ? nidNo : "");
                info.put("nidVerName", nidVerified ? verName : "");
                info.put("nidVerDob", nidVerified ? verDob : "");
                info.put("nidVerGender", nidVerified ? verGender : "");
                info.put("nidFrontKey", nidVerified ? nidFrontKey : "");
                info.put("nidBidKey", nidVerified ? nidBidKey : "");
                info.put("nidNamePublic", nidPublic);
                info.put("genderVerified", nidVerified && genderVerified);
                info.put("currentCity", in.optString("currentCity", "").trim());
                info.put("hometown", in.optString("hometown", "").trim());
                info.put("nationality", nationality);
                info.put("gender", gender);
                info.put("blood", blood);
                if (!dob.isEmpty()) info.put("dob", dob);

                // প্রাইভেসি: info.priv (Public / Friends / Only me)
                JSONObject priv = info.optJSONObject("priv") != null ? info.getJSONObject("priv") : new JSONObject();
                JSONObject pin = in.optJSONObject("priv");
                if (pin != null) {
                    Iterator<String> it = pin.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        priv.put(k, ContactStore.norm(pin.optString(k, ""), ContactStore.PUBLIC));
                    }
                }
                info.put("priv", priv);

                // Contact: info.contact (Profile > Contact info একই জায়গা)
                JSONObject c = info.optJSONObject("contact") != null ? info.getJSONObject("contact") : new JSONObject();
                String phone = phoneValue(in.optString("phone", ""));
                if (phone != null) { c.put("phone", phone); info.put("phone", phone); }
                else saveNotes.add("Phone unchanged (invalid number).");

                String rec = in.optString("recoveryEmail", "").trim();
                if (rec.isEmpty() || Patterns.EMAIL_ADDRESS.matcher(rec).matches()) {
                    c.put("recoveryEmail", rec);
                    info.put("recoveryEmail", rec);
                } else saveNotes.add("Recovery email unchanged (invalid).");

                String mail = Me.email();
                if (mail != null) c.put("email", mail);
                if (!savedUsername.isEmpty()) c.put("agu", savedUsername + (agn > 0 ? String.valueOf(agn) : ""));
                JSONObject cp = in.optJSONObject("contactPriv");
                if (cp != null) {
                    for (String k : new String[]{"phone", "email", "recoveryEmail", "agu"}) {
                        if (cp.has(k)) c.put(k + "_priv", ContactStore.norm(cp.optString(k, ""),
                                "agu".equals(k) ? ContactStore.PUBLIC : ContactStore.ME));
                    }
                }
                info.put("contact", c);

                String shown = nidPublic ? nidName : profileName;
                JSONObject patch = new JSONObject().put("info", info);
                if (!shown.isEmpty()) patch.put("name", shown);
                if (!dob.isEmpty()) {
                    String bd = ProfileActivity.birthdayFromDob(dob);
                    if (bd != null) patch.put("birthday", bd);
                }

                final String fName = profileName;
                Db.patchMyProfile(patch, e2 -> {
                    if (isFinishing()) return;
                    if (e2 != null) { saveDone(false, e2); return; }
                    savedProfileName = fName;
                    saveDone(true, "Setting Saved");   // পেজ বন্ধ হয়ে Settings & privacy-তে ফেরে
                });
            } catch (Exception e) {
                saveDone(false, "Save failed");
            }
        });
    }

    private void saveDone(boolean ok, String msg) {
        saving = false;
        if (ok) {
            // সেভ হলে এই পেজ বন্ধ হয়ে Settings & privacy পেজে ফেরে; সেখানে উপরে "Setting Saved" টোস্ট দেখায়
            SettingsActivity.pendingBanner = saveNotes.isEmpty()
                    ? "Setting Saved"
                    : "Setting Saved. " + android.text.TextUtils.join(" ", saveNotes);
            finish();
            return;
        }
        jsCall("fbSaved", false, msg);
    }

    private static boolean contains(String[] arr, String v) {
        for (String s : arr) if (s.equalsIgnoreCase(v)) return true;
        return false;
    }

    // ------------------------------------------------------------------ Other informations / অন্য এডিটর

    private void addTravelPlace(final String place) {
        Db.getMine("profiles", (row, err) -> {
            if (err != null || isFinishing()) return;
            JSONObject info = row != null && row.optJSONObject("info") != null ? row.optJSONObject("info") : new JSONObject();
            JSONArray old = info.optJSONArray("travel_places");
            JSONArray a = new JSONArray();
            for (int i = 0; old != null && i < old.length(); i++) {
                String s = old.optString(i, "").trim();
                if (s.equalsIgnoreCase(place)) { toast("Already added"); return; }
                if (!s.isEmpty()) a.put(s);
            }
            a.put(place);
            try {
                Db.mergeMyInfo(new JSONObject().put("travel_places", a), e -> {
                    if (isFinishing()) return;
                    if (e != null) toast(e); else load(true);
                });
            } catch (Exception ignored) { }
        });
    }

    private void openEditor(String what) {
        final String uid = Me.uid();
        try {
            switch (what) {
                case "relationship": startActivity(new Intent(this, RelationshipActivity.class)); break;
                case "social": startActivity(new Intent(this, ContactSocialActivity.class)); break;
                case "password": startActivity(new Intent(this, PasswordSecurityActivity.class)); break;
                case "languages": {
                    Db.getMine("profiles", (row, err) -> {
                        if (isFinishing()) return;
                        JSONObject info = row != null && row.optJSONObject("info") != null ? row.optJSONObject("info") : new JSONObject();
                        JSONArray la = strings(info.optJSONArray("languages"));
                        String[] langs = new String[la.length()];
                        for (int i = 0; i < langs.length; i++) langs[i] = la.optString(i);
                        String lp = PersonalInfoStore.privOf(info.optJSONObject("priv"), "languages", "public");
                        startActivity(new Intent(this, LanguagesEditActivity.class)
                                .putExtra("langs", langs).putExtra("pub", !"me".equals(lp)));
                    });
                    break;
                }
                case "intro": {
                    Db.getMine("profiles", (row, err) -> {
                        if (isFinishing()) return;
                        String bio = row == null || row.isNull("bio") ? "" : row.optString("bio", "");
                        String bp = row == null || row.isNull("bio_privacy") ? "public" : row.optString("bio_privacy", "public");
                        startActivity(new Intent(this, BioEditActivity.class)
                                .putExtra("uid", uid).putExtra("bio", bio).putExtra("privacy", bp));
                    });
                    break;
                }
                case "category": {
                    SupabaseRest.call("GET", "/rest/v1/profile_categories?user_id=eq." + uid + "&select=categories&limit=1",
                            null, null, true, r -> {
                        if (isFinishing()) return;
                        ArrayList<String> cats = new ArrayList<>();
                        try {
                            JSONArray a = new JSONArray(r.body);
                            JSONArray c = a.length() > 0 ? a.getJSONObject(0).optJSONArray("categories") : null;
                            for (int i = 0; c != null && i < c.length(); i++) if (!c.optString(i).isEmpty()) cats.add(c.optString(i));
                        } catch (Exception ignored) { }
                        startActivity(new Intent(this, CategoryEditActivity.class)
                                .putExtra("uid", uid).putExtra("categories", cats.toArray(new String[0])));
                    });
                    break;
                }
                case "links": startActivity(new Intent(this, LinksEditActivity.class).putExtra("index", -1)); break;
                case "communities": startActivity(new Intent(this, ProfileInfoEditActivity.class).putExtra("uid", uid)); break;
                case "work":
                    startActivity(new Intent(this, CareerFormActivity.class)
                            .putExtra(CareerFormActivity.EXTRA_MODE, CareerFormActivity.WORK)
                            .putExtra(CareerFormActivity.EXTRA_INDEX, -1));
                    break;
                case "education":
                    new AlertDialog.Builder(this).setTitle("Education")
                            .setItems(new CharSequence[]{"Add college", "Add high school"}, (d, w) ->
                                    startActivity(new Intent(this, CareerFormActivity.class)
                                            .putExtra(CareerFormActivity.EXTRA_MODE,
                                                    w == 0 ? CareerFormActivity.COLLEGE : CareerFormActivity.SCHOOL)
                                            .putExtra(CareerFormActivity.EXTRA_INDEX, -1)))
                            .show();
                    break;
                case "hobbies": startActivity(new Intent(this, HobbiesPickActivity.class)); break;
                case "interests":
                    new AlertDialog.Builder(this).setTitle("Interests")
                            .setItems(InterestKind.LABEL, (d, w) ->
                                    startActivity(new Intent(this, InterestPickActivity.class)
                                            .putExtra(InterestPickActivity.EXTRA_KIND, w)))
                            .show();
                    break;
                case "travel": placeLauncher.launch(new Intent(this, LocationActivity.class)); break;
                default: break;
            }
        } catch (Exception e) {
            toast("Could not open");
        }
    }

    // ------------------------------------------------------------------ Bridge

    private final class Bridge {
        @JavascriptInterface public void load() { h.post(() -> EditProfileInfoActivity.this.load(false)); }

        @JavascriptInterface public void save(final String json) { h.post(() -> submit(json)); }

        @JavascriptInterface public void pickDoc(final String type) { h.post(() -> showPicker("nid".equals(type))); }

        /** verify করার আগে HTML-এর বর্তমান Full Name জানায় (প্রোফাইল নামের সাথে NID মেলাতে) */
        @JavascriptInterface public void verify(final String fullName) {
            h.post(() -> { currentTypedName = fullName == null ? "" : fullName.trim(); startVerify(); });
        }

        @JavascriptInterface public void reset() { h.post(EditProfileInfoActivity.this::startReset); }

        @JavascriptInterface public void syncReg() {
            h.post(() -> RegSync.fetch(src -> {
                if (isFinishing()) return;
                JSONObject ch = new JSONObject();
                try {
                    Db.getMine("profiles", (row, err) -> {
                        if (isFinishing() || err != null) return;
                        JSONObject info = row != null && row.optJSONObject("info") != null ? row.optJSONObject("info") : new JSONObject();
                        JSONObject c = info.optJSONObject("contact") != null ? info.optJSONObject("contact") : new JSONObject();
                        JSONObject contact = new JSONObject();
                        ArrayList<String> added = new ArrayList<>();
                        try {
                            String[][] map = {{"phone", "Phone"}, {"email", "Email"}, {"recoveryEmail", "Recovery Email"}, {"agu", "AGU"}};
                            for (String[] m : map) {
                                String have = c.optString(m[0], "").trim();
                                String val = src.optString(m[0], "").trim();
                                if (have.isEmpty() && !val.isEmpty()) {
                                    contact.put(m[0], val);
                                    contact.put(m[0] + "_priv", "agu".equals(m[0]) ? ContactStore.PUBLIC : ContactStore.ME);
                                    added.add(m[1]);
                                }
                            }
                        } catch (Exception ignored) { }
                        if (contact.length() == 0) { toast("Nothing new to add"); return; }
                        ContactStore.update(contact, e -> {
                            if (isFinishing()) return;
                            if (e != null) { toast(e); return; }
                            toast("Added: " + android.text.TextUtils.join(", ", added));
                            EditProfileInfoActivity.this.load(false);
                        });
                    });
                } catch (Exception ignored) { }
            }));
        }

        @JavascriptInterface public void openEditor(final String what) { h.post(() -> EditProfileInfoActivity.this.openEditor(what)); }

        @JavascriptInterface public void toast(final String m) { h.post(() -> EditProfileInfoActivity.this.toast(m)); }

        @JavascriptInterface public void close() { h.post(EditProfileInfoActivity.this::finish); }
    }
}

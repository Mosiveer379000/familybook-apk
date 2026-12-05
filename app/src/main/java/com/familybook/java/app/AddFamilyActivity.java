package com.familybook.app;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Profile info → Personal info → Family (পেন্সিল) → Add Family।
 * assets/family_Center/add_family/add_family.html (WebView) খোলে।
 * ডাটা আগের মতোই profiles.info.familyMembers-এ সেভ/লোড হয় (Profile পেজের Family ব্লক অপরিবর্তিত)।
 * Verification / NID / BRC আপলোড আর নেই।
 */
public class AddFamilyActivity extends BaseActivity {

    private static final String PAGE = "file:///android_asset/family_Center/add_family/add_family.html";
    private static final String ASSET_DIR = "file:///android_asset/";

    // privacy keys (profiles.info.familyMembers.priv)
    private static final String[] KEYS = {"father", "mother", "sister", "brother", "spouse", "son"};

    private WebView web;
    private View loading;
    private String gender = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Me.isLoggedIn()) { finish(); return; }
        setContentView(R.layout.activity_add_family);

        web = findViewById(R.id.webAddFamily);
        loading = findViewById(R.id.progressAddFamily);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);          // file:///android_asset তবুও চলে
        s.setAllowContentAccess(false);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);

        web.addJavascriptInterface(new Bridge(), "Android");
        // WebGuard.Client: ক্যাশ + অফলাইন সুরক্ষা (Family Center-এ গেলে Tailwind/ফন্ট ক্যাশ থেকে, না থাকলে offline.html)
        web.setWebViewClient(new WebGuard.Client() {
            @Override public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                loading.setVisibility(View.GONE);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // শুধু নিজের asset পেজে যাওয়া চলবে (যেমন Family Center)
                return !request.getUrl().toString().startsWith(ASSET_DIR);
            }
        });
        WebDark.attach(web);
        web.loadUrl(PAGE);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (web != null && web.canGoBack()) web.goBack(); else finish();
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.removeJavascriptInterface("Android");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------ result -> JS

    private void deliver(String id, int code, String body) {
        if (web == null || isFinishing() || isDestroyed()) return;
        String js = "window.__nativeResult(" + JSONObject.quote(id) + "," + code + ","
                + JSONObject.quote(body == null ? "" : body) + ");";
        web.evaluateJavascript(js, null);
    }

    private static String errJson(String msg) {
        try {
            return new JSONObject().put("error", msg == null ? "Something went wrong" : msg).toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    // ------------------------------------------------------------ local cache (দ্রুত লোড + অফলাইনে দেখা)

    private SharedPreferences prefs() { return getSharedPreferences("fb_family", MODE_PRIVATE); }

    private String cacheKey() {
        String u = SupabaseRest.uid();
        return "fam_" + (u == null ? "" : u);
    }

    private String cacheGet() { return prefs().getString(cacheKey(), ""); }

    private void cachePut(String gender, JSONObject fam) {
        try {
            JSONObject o = new JSONObject();
            o.put("gender", gender == null ? "" : gender.toLowerCase());
            o.put("family", fam == null ? new JSONObject() : fam);
            prefs().edit().putString(cacheKey(), o.toString()).apply();
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------ load

    private void doInit(final String id) {
        Db.getMine("profiles", (row, err) -> {
            if (isFinishing()) return;
            if (err != null) {
                // নেট নেই/সার্ভার সমস্যা: ফোনে জমানো কপি থাকলে সেটাই দেখাও
                String c = cacheGet();
                if (!c.isEmpty()) {
                    try { gender = new JSONObject(c).optString("gender", ""); } catch (Exception ignored) { }
                    deliver(id, 200, c);
                } else {
                    deliver(id, 500, errJson(err));
                }
                return;
            }
            JSONObject info = row != null && row.optJSONObject("info") != null
                    ? row.optJSONObject("info") : new JSONObject();
            gender = info.optString("gender", "").trim();
            final JSONObject fam = info.optJSONObject("familyMembers");

            if (!gender.isEmpty()) {
                sendInit(id, fam);
            } else {
                // info.gender না থাকলে রেজিস্ট্রেশনের user_metadata থেকে
                SupabaseRest.call("GET", "/auth/v1/user", null, null, true, r -> {
                    if (isFinishing()) return;
                    try {
                        JSONObject meta = new JSONObject(r.body).optJSONObject("user_metadata");
                        if (meta != null) gender = meta.optString("gender", "").trim();
                    } catch (Exception ignored) { }
                    sendInit(id, fam);
                });
            }
        });
    }

    private void sendInit(String id, JSONObject fam) {
        try {
            JSONObject out = new JSONObject();
            out.put("gender", gender.toLowerCase());
            out.put("family", fam == null ? new JSONObject() : fam);
            cachePut(gender, fam);
            deliver(id, 200, out.toString());
        } catch (Exception e) {
            deliver(id, 500, errJson("Could not load"));
        }
    }

    // ------------------------------------------------------------ save

    private static List<String> readList(JSONArray a) {
        List<String> out = new ArrayList<>();
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, "").trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    private static JSONArray toJson(List<String> list) {
        JSONArray a = new JSONArray();
        for (String s : list) a.put(s);
        return a;
    }

    /** ["Kohinoor", "Shahinur"] → "Kohinoor(1), Shahinur(2)" ; ফাঁকা হলে emptyText */
    private static String numbered(List<String> list, String emptyText) {
        if (list.isEmpty()) return emptyText;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            sb.append(list.get(i)).append("(").append(i + 1).append(")");
            if (i < list.size() - 1) sb.append(", ");
        }
        return sb.toString();
    }

    private void doSave(final String id, String json) {
        final JSONObject in;
        try {
            in = new JSONObject(json == null || json.isEmpty() ? "{}" : json);
        } catch (Exception e) {
            deliver(id, 400, errJson("Bad request"));
            return;
        }
        if (!Net.isOnline()) { deliver(id, 503, errJson("No internet connection")); return; }
        final boolean isFemale = gender.equalsIgnoreCase("female");
        final boolean isOther = gender.equalsIgnoreCase("other");
        final String spouseWord = isFemale ? "Husband" : "Spouse";

        Db.getMine("profiles", (row, err) -> {
            if (err != null) { deliver(id, 500, errJson(err)); return; }
            try {
                JSONObject info = row != null && row.optJSONObject("info") != null
                        ? row.optJSONObject("info") : new JSONObject();
                JSONObject fam = new JSONObject();

                String father = in.optString("father", "").trim();
                String mother = in.optString("mother", "").trim();
                List<String> sisters = readList(in.optJSONArray("sisters"));
                List<String> brothers = readList(in.optJSONArray("brother"));
                List<String> spouses = isOther ? new ArrayList<>() : readList(in.optJSONArray("spouse"));
                List<String> children = readList(in.optJSONArray("child"));
                if (isFemale && spouses.size() > 1) spouses = new ArrayList<>(spouses.subList(0, 1));

                fam.put("father", father);
                fam.put("mother", mother);
                // Profile info পেজে দেখানোর টেক্সট
                fam.put("sister", numbered(sisters, "(No Sister)"));
                fam.put("brother", numbered(brothers, "(No Brother)"));
                fam.put("spouse", isOther ? ""
                        : (isFemale ? (spouses.isEmpty() ? "(No Husband)" : spouses.get(0))
                                    : numbered(spouses, "(No Spouse)")));
                fam.put("son", numbered(children, "(No Son)"));
                // ফর্ম আবার খুললে ভরার জন্য আসল তালিকা
                fam.put("sisterList", toJson(sisters));
                fam.put("brotherList", toJson(brothers));
                fam.put("spouseList", toJson(spouses));
                fam.put("sonList", toJson(children));

                // priv: Public হলে true (Profile পেজ এটাই পড়ে); privLevel: Only me / Followers / Public
                JSONObject privIn = in.optJSONObject("priv");
                JSONObject priv = new JSONObject();
                JSONObject privLevel = new JSONObject();
                for (String k : KEYS) {
                    String lv = privIn == null ? "only_me" : privIn.optString(k, "only_me");
                    if (!lv.equals("public") && !lv.equals("followers")) lv = "only_me";
                    priv.put(k, lv.equals("public"));
                    privLevel.put(k, lv);
                }
                fam.put("priv", priv);
                fam.put("privLevel", privLevel);

                fam.put("spouseLabel", spouseWord);
                fam.put("verified", false);
                info.put("familyMembers", fam);

                Db.patchMyProfile(new JSONObject().put("info", info), e2 -> {
                    if (e2 != null) { deliver(id, 500, errJson(e2)); return; }
                    cachePut(gender, fam);
                    deliver(id, 200, "{\"ok\":true}");
                });
            } catch (Exception e) {
                deliver(id, 500, errJson("Save failed"));
            }
        });
    }

    // ------------------------------------------------------------ JS bridge

    private class Bridge {
        /** ফোনে জমানো কপি (থাকলে) — পেজ খোলার সাথে সাথে ফর্ম ভরতে; নেটের অপেক্ষা নেই */
        @JavascriptInterface
        public String cached() {
            return cacheGet();
        }

        @JavascriptInterface
        public void init(final String id) {
            runOnUiThread(() -> doInit(id));
        }

        @JavascriptInterface
        public void save(final String id, final String json) {
            runOnUiThread(() -> doSave(id, json));
        }

        /** সেভ শেষে মেসেজ দেখিয়ে পেজ বন্ধ (finish এর পর TopToast থাকে না, তাই সিস্টেম Toast) */
        @JavascriptInterface
        public void done(final String msg) {
            runOnUiThread(() -> {
                Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show();
                finish();
            });
        }

        @JavascriptInterface
        public void close() {
            runOnUiThread(AddFamilyActivity.this::finish);
        }
    }
}

package com.familybook.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Registration Step-1 "Hometown"-এর জায়গার তালিকা — Say what's good-এর Add location (LocationActivity)-এর
 * একই ডাটা: OpenStreetMap Nominatim (ফ্রি, API key লাগে না)।
 *
 *  nearby(): ফোনের শেষ জানা লোকেশন -> reverse geocode -> "Patenga, Chittagong, Bangladesh", "Chittagong, Bangladesh", ...
 *  search(): লিখলে শহর/গ্রামের নাম (settlement); কিছু না পেলে সব ধরনের জায়গায় আবার খোঁজে।
 *
 * ফল: JSON array [{title, sub, label}]; label-ই Hometown বক্সে বসে। ব্যাকগ্রাউন্ড থ্রেডে চালাতে হবে।
 */
final class PlaceLookup {
    private PlaceLookup() { }

    private static final String TAG = "PlaceLookup";
    private static final String UA = "FamilyBook/1.0 (Android)";
    private static final String BASE = "https://nominatim.openstreetmap.org";

    /** status: ok | empty | noloc | fail */
    static final class Out {
        String status = "fail";
        JSONArray list = new JSONArray();
    }

    @SuppressLint("MissingPermission")
    static Out nearby(Context ctx) {
        Out out = new Out();
        Location best = null;
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            for (String prov : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(prov);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (Exception e) {
            Log.w(TAG, "last location failed", e);
        }
        if (best == null) { out.status = "noloc"; return out; }
        try {
            JSONObject o = new JSONObject(get(BASE + "/reverse?format=jsonv2&addressdetails=1&zoom=18"
                    + "&accept-language=en&lat=" + best.getLatitude() + "&lon=" + best.getLongitude()));
            JSONObject a = o.optJSONObject("address");
            if (a != null) areaSuggestions(a, out.list);
            out.status = out.list.length() == 0 ? "empty" : "ok";
        } catch (Exception e) {
            Log.w(TAG, "reverse failed", e);
            out.status = "fail";
        }
        return out;
    }

    static Out search(String q) {
        Out out = new Out();
        try {
            fill(out.list, q, true);
            if (out.list.length() == 0) fill(out.list, q, false);
            out.status = out.list.length() == 0 ? "empty" : "ok";
        } catch (Exception e) {
            Log.w(TAG, "search failed", e);
            out.status = "fail";
        }
        return out;
    }

    private static void fill(JSONArray list, String q, boolean settlementOnly) throws Exception {
        JSONArray arr = new JSONArray(get(BASE + "/search?format=jsonv2&addressdetails=1&limit=10"
                + (settlementOnly ? "&featuretype=settlement" : "")
                + "&accept-language=en&q=" + URLEncoder.encode(q, "UTF-8")));
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            JSONObject a = o.optJSONObject("address");
            String name = o.optString("name", "");
            String disp = o.optString("display_name", "");
            String title = !name.isEmpty() ? name : firstPart(disp);
            String label = title;
            if (a != null) {
                String city = first(a, "city", "town", "municipality", "county", "state_district", "state");
                String country = a.optString("country", "");
                label = join(title, city.equals(title) ? "" : city, country);
            }
            if (!has(list, label)) list.put(item(title, disp, label));
        }
    }

    // ছোট এলাকা -> বড় এলাকা (LocationActivity.areaSuggestions-এর হুবহু নিয়ম)
    private static void areaSuggestions(JSONObject a, JSONArray out) {
        String local = first(a, "neighbourhood", "suburb", "quarter", "village", "hamlet", "city_district");
        String city = first(a, "city", "town", "municipality", "county", "state_district");
        String state = first(a, "state_district", "state");
        String country = a.optString("country", "");

        if (!local.isEmpty()) {
            String parent = !city.isEmpty() ? city : state;
            String label = join(local, parent, country);
            out.put(item(label, "Nearby", label));
        }
        if (!city.isEmpty() && !city.equals(local)) {
            out.put(item(city, join(state.equals(city) ? "" : state, country, ""), join(city, country, "")));
        }
        if (!state.isEmpty() && !state.equals(city)) {
            out.put(item(state, country, join(state, country, "")));
        }
        if (!country.isEmpty()) {
            out.put(item(country, "Country", country));
        }
    }

    private static JSONObject item(String title, String sub, String label) {
        JSONObject o = new JSONObject();
        try { o.put("title", title).put("sub", sub).put("label", label); } catch (Exception ignored) { }
        return o;
    }

    private static boolean has(JSONArray list, String label) {
        for (int i = 0; i < list.length(); i++) {
            if (label.equals(list.optJSONObject(i).optString("label"))) return true;
        }
        return false;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", UA);   // Nominatim-এর নিয়ম
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static String first(JSONObject a, String... keys) {
        for (String k : keys) {
            String v = a.optString(k, "");
            if (!v.isEmpty() && !"null".equals(v)) return v;
        }
        return "";
    }

    private static String firstPart(String disp) {
        int i = disp.indexOf(',');
        return i > 0 ? disp.substring(0, i).trim() : disp;
    }

    private static String join(String a, String b, String c) {
        StringBuilder sb = new StringBuilder();
        for (String s : new String[]{a, b, c}) {
            if (s == null || s.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }
}

package com.familybook.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * স্বামী/স্ত্রী রিকোয়েস্ট সিস্টেম (NID মিলিয়ে ভেরিফাই করার পুরনো নিয়ম বাদ)।
 *
 * ১) Relationship পেজে Married বেছে "Find partner" চাপলে পার্টনারের অ্যাকাউন্ট খুঁজে রিকোয়েস্ট পাঠানো হয়
 *    (সার্ভার RPC request_spouse → পার্টনারের কাছে "spouse_request" নোটিফিকেশন যায়)।
 * ২) পার্টনার নোটিফিকেশন থেকে Accept দিলে (RPC respond_spouse) সার্ভার দু'জনের প্রোফাইলেই
 *    relationship = Married, relationshipWith = {name, uid}, relationshipVerified = true বসায়
 *    এবং রিকোয়েস্টকারীকে "spouse_accepted" নোটিফিকেশন পাঠায়।
 * ৩) Decline দিলে কিছুই বদলায় না।
 *
 * সার্ভারের কোড: supabase_spouse_request.sql
 */
final class SpouseRequest {
    private SpouseRequest() { }

    interface SentCb { void on(String partnerUid, String partnerName); }

    interface InlineCb { void on(List<String[]> rows); }   // প্রতিটি সারি: {id, name, username, city}

    interface ResultCb { void on(boolean ok, String message); }

    private static final class Person {
        String id, name, username, city;
        String label() {
            StringBuilder sb = new StringBuilder(name == null || name.isEmpty() ? "(no name)" : name);
            String sub = "";
            if (username != null && !username.isEmpty()) sub += "@" + username;
            if (city != null && !city.isEmpty()) sub += (sub.isEmpty() ? "" : " · ") + city;
            if (!sub.isEmpty()) sb.append("\n").append(sub);
            return sb.toString();
        }
    }

    // ------------------------------------------------------------ পার্টনার খোঁজা + রিকোয়েস্ট

    /** পার্টনারের অ্যাকাউন্ট খোঁজার ডায়ালগ। বেছে নিলে নিশ্চিত করে রিকোয়েস্ট পাঠায়। */
    static void showPicker(final Activity a, final SentCb onSent) {
        final String me = SupabaseRest.uid();
        if (me == null) return;

        final float dn = a.getResources().getDisplayMetrics().density;
        final Handler h = new Handler(Looper.getMainLooper());

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * dn);
        box.setPadding(pad, pad / 2, pad, 0);

        final EditText et = new EditText(a);
        et.setHint("Search partner by name or username");
        et.setSingleLine(true);
        box.addView(et, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView empty = new TextView(a);
        empty.setText("Type at least 2 letters");
        empty.setPadding(0, Math.round(10 * dn), 0, Math.round(10 * dn));
        box.addView(empty);

        final List<Person> people = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        final ArrayAdapter<String> ad = new ArrayAdapter<>(a, android.R.layout.simple_list_item_1, labels);
        final ListView lv = new ListView(a);
        lv.setAdapter(ad);
        box.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(260 * dn)));

        final AlertDialog dlg = new AlertDialog.Builder(a, R.style.FbAlertDialog)
                .setTitle("Find your partner")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .create();

        final Runnable[] pending = new Runnable[1];
        final int[] seq = {0};

        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int x, int y, int z) { }
            @Override public void onTextChanged(CharSequence s, int x, int y, int z) { }
            @Override public void afterTextChanged(Editable s) {
                if (pending[0] != null) h.removeCallbacks(pending[0]);
                final String q = s.toString().trim();
                if (q.length() < 2) {
                    people.clear(); labels.clear(); ad.notifyDataSetChanged();
                    empty.setText("Type at least 2 letters");
                    empty.setVisibility(View.VISIBLE);
                    return;
                }
                pending[0] = () -> search(q, me, ++seq[0], seq, people, labels, ad, empty);
                h.postDelayed(pending[0], 300);
            }
        });

        lv.setOnItemClickListener((p, v, pos, id) -> {
            if (pos < 0 || pos >= people.size()) return;
            final Person who = people.get(pos);
            new AlertDialog.Builder(a, R.style.FbAlertDialog)
                    .setTitle("Send request?")
                    .setMessage("Send a spouse request to " + who.name + "?\n\n"
                            + "If they accept, both accounts become Married and verified automatically.")
                    .setPositiveButton("Send", (d, w) -> {
                        send(who.id, (ok, msg) -> {
                            if (a.isFinishing() || a.isDestroyed()) return;
                            TopToast.show(a, ok ? "Request sent to " + who.name : msg);
                            if (ok) {
                                dlg.dismiss();
                                if (onSent != null) onSent.on(who.id, who.name);
                            }
                        });
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        dlg.show();
    }

    private static void search(String q, String me, final int mySeq, final int[] seq,
                               final List<Person> people, final List<String> labels,
                               final ArrayAdapter<String> ad, final TextView empty) {
        String enc;
        try { enc = java.net.URLEncoder.encode(q, "UTF-8"); } catch (Exception e) { enc = q; }
        String path = "/rest/v1/profiles?or=(name.ilike.*" + enc + "*,username.ilike.*" + enc + "*)"
                + "&id=neq." + me + "&select=id,name,username,city&limit=20";
        SupabaseRest.call("GET", path, null, null, true, r -> {
            if (mySeq != seq[0]) return;   // নতুন লেখা এসে গেছে
            people.clear(); labels.clear();
            if (r.ok()) {
                try {
                    JSONArray arr = new JSONArray(r.body);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        Person p = new Person();
                        p.id = o.optString("id", "");
                        p.name = o.isNull("name") ? "" : o.optString("name", "");
                        p.username = o.isNull("username") ? "" : o.optString("username", "");
                        p.city = o.isNull("city") ? "" : o.optString("city", "");
                        if (p.id.isEmpty()) continue;
                        people.add(p);
                        labels.add(p.label());
                    }
                } catch (Exception ignored) { }
            }
            ad.notifyDataSetChanged();
            empty.setText(people.isEmpty() ? "No account found" : "");
            empty.setVisibility(people.isEmpty() ? View.VISIBLE : View.GONE);
        });
    }

    /** Relationship পেজের ইনলাইন রিয়েল-টাইম সার্চ */
    static void searchInline(String q, final InlineCb cb) {
        final String me = SupabaseRest.uid();
        if (me == null) return;
        String enc;
        try { enc = java.net.URLEncoder.encode(q, "UTF-8"); } catch (Exception e) { enc = q; }
        String path = "/rest/v1/profiles?or=(name.ilike.*" + enc + "*,username.ilike.*" + enc + "*)"
                + "&id=neq." + me + "&select=id,name,username,city&limit=8";
        SupabaseRest.call("GET", path, null, null, true, r -> {
            List<String[]> rows = new ArrayList<>();
            if (r.ok()) {
                try {
                    JSONArray arr = new JSONArray(r.body);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        String id = o.optString("id", "");
                        if (id.isEmpty()) continue;
                        rows.add(new String[]{id,
                                o.isNull("name") ? "" : o.optString("name", ""),
                                o.isNull("username") ? "" : o.optString("username", ""),
                                o.isNull("city") ? "" : o.optString("city", "")});
                    }
                } catch (Exception ignored) { }
            }
            cb.on(rows);
        });
    }

    /** সার্ভারে রিকোয়েস্ট পাঠায় (নোটিফিকেশনও সার্ভারই বানায়) */
    static void send(String toUid, final ResultCb cb) {
        try {
            JSONObject body = new JSONObject().put("p_to", toUid);
            SupabaseRest.call("POST", "/rest/v1/rpc/request_spouse", body.toString(), null, true, r -> {
                if (r.ok()) { cb.on(true, ""); return; }
                cb.on(false, SupabaseRest.errorText(r));
            });
        } catch (Exception e) {
            cb.on(false, "Request failed");
        }
    }

    // ------------------------------------------------------------ রিকোয়েস্টের উত্তর

    /** Accept দিলে সার্ভার দু'জনকেই Married + ভেরিফাইড করে; Decline দিলে শুধু বাতিল */
    static void respond(String fromUid, boolean accept, final ResultCb cb) {
        try {
            JSONObject body = new JSONObject().put("p_from", fromUid).put("p_accept", accept);
            SupabaseRest.call("POST", "/rest/v1/rpc/respond_spouse", body.toString(), null, true, r -> {
                if (r.ok()) { cb.on(true, ""); return; }
                cb.on(false, SupabaseRest.errorText(r));
            });
        } catch (Exception e) {
            cb.on(false, "Request failed");
        }
    }

    /** রিকোয়েস্ট এখনো pending কি না (true হলে callback-এ "pending") */
    static void status(String fromUid, final String me, final StatusCb cb) {
        SupabaseRest.call("GET", "/rest/v1/spouse_requests?from_id=eq." + fromUid + "&to_id=eq." + me
                + "&select=status&limit=1", null, null, true, r -> {
            String st = "";
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() > 0) st = a.getJSONObject(0).optString("status", "");
                } catch (Exception ignored) { }
            }
            cb.on(st);
        });
    }

    interface StatusCb { void on(String status); }
}

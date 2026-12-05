package com.familybook.app;

import android.app.Activity;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;

/**
 * Profile info পেজের "Hobbies" ও "Travel" সেকশন (একই ক্লাস, দুই রকম)।
 *  HOBBIES: তালিকা + "Add Your Hobbies" → HobbiesPickActivity (সার্চ বক্স)।  ডাটা: info.hobbies = [নাম]
 *  PLACES : "Places" শিরোনাম, জায়গার তালিকা + "Add Places" → LocationActivity (লোকেশন সার্চ বক্স)।
 *           ডাটা: info.travel_places = [নাম]
 * সারিতে চাপলে খোলে/বন্ধ হয়। নিজের প্রোফাইলে ✏ (edit পেন্সিল) চাপলে বদলানো/সরানো যায়:
 *   HOBBIES → হবির পিকার পেজ (সেখানে ✕ দিয়ে সরানো/নতুন যোগ); PLACES → ওই জায়গার লোকেশন পেজ (বদলানো, বা Remove)।
 * অন্যেরটায় শুধু দেখা যায়।
 *
 * ব্যবহার (ProfileInfoEditActivity.onCreate-এ):
 *   new ProfileListSection(this, findViewById(R.id.rowHobbies), uid, ProfileListSection.HOBBIES).attach();
 *   new ProfileListSection(this, findViewById(R.id.rowTravel),  uid, ProfileListSection.PLACES).attach();
 */
public class ProfileListSection {

    public static final int HOBBIES = 0, PLACES = 1;
    private static final int MAX_PLACES = 30;

    private final ComponentActivity act;
    private final View row;
    private final String uid;
    private final boolean isMe;
    private final int kind;
    private final String key;

    private final ArrayList<String> items = new ArrayList<>();
    private boolean loaded = false;
    private boolean open = true;
    private int editIndex = -1;          // Places: কোন সারির পেন্সিল চাপা হয়েছে (-1 = নতুন যোগ)

    private View section;
    private LinearLayout list;
    private ImageView arrow;

    private final ActivityResultLauncher<Intent> launcher;

    // অবশ্যই Activity-র onCreate-এর ভেতরে বানাতে হবে
    public ProfileListSection(ComponentActivity act, View row, String uid, int kind) {
        this.act = act;
        this.row = row;
        this.kind = kind;
        this.key = kind == HOBBIES ? "hobbies" : "travel_places";
        String me = Me.uid();
        this.uid = uid != null ? uid : me;
        this.isMe = this.uid != null && this.uid.equals(me);

        this.launcher = act.registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), r -> {
            if (r.getResultCode() != Activity.RESULT_OK) { editIndex = -1; return; }
            open = true;
            if (kind == HOBBIES) {
                load();                                   // পিকার নিজেই সেভ করেছে
            } else if (r.getData() != null) {
                String place = r.getData().getStringExtra(LocationActivity.EXTRA_LOCATION);
                place = place == null ? "" : place.trim();
                int idx = editIndex;
                editIndex = -1;
                if (idx >= 0 && idx < items.size()) replaceOrRemovePlace(idx, place);
                else if (!place.isEmpty()) addPlace(place);
            }
        });
    }

    public void attach() {
        ViewGroup parent = (ViewGroup) row.getParent();
        int idx = parent.indexOfChild(row);
        section = LayoutInflater.from(act).inflate(R.layout.layout_profile_communities_section, parent, false);
        section.setVisibility(View.GONE);
        parent.addView(section, idx + 1);
        list = section.findViewById(R.id.llCommunityItems);
        arrow = lastImageView(row);

        bindClick(row, v -> onRowTap());
        load();
    }

    private void onRowTap() {
        if (!loaded) {
            TopToast.show(act, "Loading, please wait");
            load();
            return;
        }
        open = !open;
        render();
    }

    // ---- সার্ভার থেকে লোড ----
    private void load() {
        Db.get("profiles", "id", uid, (r, err) -> {
            if (act.isFinishing()) return;
            if (err != null) { TopToast.show(act, err); return; }
            items.clear();
            JSONObject info = r != null ? r.optJSONObject("info") : null;
            JSONArray a = info != null ? info.optJSONArray(key) : null;
            for (int i = 0; a != null && i < a.length(); i++) {
                String s = a.optString(i, "").trim();
                if (!s.isEmpty() && !items.contains(s)) items.add(s);
            }
            loaded = true;
            render();
        });
    }

    private void save() {
        try {
            JSONArray a = new JSONArray();
            for (String s : items) a.put(s);
            Db.mergeMyInfo(new JSONObject().put(key, a), err -> {
                if (act.isFinishing()) return;
                if (err != null) { TopToast.show(act, err); load(); }
            });
        } catch (Exception e) {
            TopToast.show(act, "Could not save");
        }
    }

    private void addPlace(String place) {
        for (String s : items) if (s.equalsIgnoreCase(place)) { TopToast.show(act, "Already added"); render(); return; }
        if (items.size() >= MAX_PLACES) { TopToast.show(act, "You can add up to " + MAX_PLACES + " places"); return; }
        items.add(place);
        save();
        render();
    }

    /** Places-এর একটা সারির জায়গা বদলানো; খালি এলে (Remove) সারিটা সরে যায় */
    private void replaceOrRemovePlace(int idx, String place) {
        if (place.isEmpty()) {
            items.remove(idx);
        } else {
            for (int i = 0; i < items.size(); i++) {
                if (i != idx && items.get(i).equalsIgnoreCase(place)) {
                    TopToast.show(act, "Already added");
                    render();
                    return;
                }
            }
            items.set(idx, place);
        }
        save();
        render();
    }

    // ---- আঁকা ----
    private void render() {
        list.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(act);

        if (kind == PLACES) {
            TextView head = new TextView(act);
            head.setText("Places");
            head.setTextSize(14);
            head.setTextColor(0xFF65676B);
            head.setTypeface(null, android.graphics.Typeface.BOLD);
            head.setPadding(dp(2), dp(4), 0, dp(2));
            list.addView(head);
        }

        for (int i = 0; i < items.size(); i++) {
            final int idx = i;
            final String name = items.get(i);
            View it = inf.inflate(R.layout.item_profile_community_row, list, false);
            ((ImageView) it.findViewById(R.id.imgCommunity))
                    .setImageResource(kind == HOBBIES ? R.drawable.ic_ct_star : R.drawable.ic_ct_pin);
            ((TextView) it.findViewById(R.id.tvCommunityName)).setText(name);
            it.findViewById(R.id.btnRemoveCommunity).setVisibility(View.GONE);   // ✕ আর নেই
            if (isMe && it instanceof LinearLayout) {
                // Links সারির মতই edit পেন্সিল (ic_edit, 34dp, padding 7dp)
                ImageView edit = new ImageView(act);
                edit.setImageResource(R.drawable.ic_edit);
                edit.setPadding(dp(7), dp(7), dp(7), dp(7));
                edit.setContentDescription("Edit");
                android.util.TypedValue tv = new android.util.TypedValue();
                if (act.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
                    edit.setBackgroundResource(tv.resourceId);
                }
                edit.setOnClickListener(v -> {
                    if (kind == HOBBIES) {
                        launcher.launch(new Intent(act, HobbiesPickActivity.class));
                    } else {
                        editIndex = idx;
                        launcher.launch(new Intent(act, LocationActivity.class)
                                .putExtra(LocationActivity.EXTRA_LOCATION, name));
                    }
                });
                ((LinearLayout) it).addView(edit, new LinearLayout.LayoutParams(dp(34), dp(34)));
            }
            list.addView(it);
        }

        if (isMe) {
            list.addView(actionRow(kind == HOBBIES ? "Add Your Hobbies" : "Add Places", v -> {
                if (kind == HOBBIES) launcher.launch(new Intent(act, HobbiesPickActivity.class));
                else launcher.launch(new Intent(act, LocationActivity.class));
            }));
        } else if (items.isEmpty()) {
            TextView none = new TextView(act);
            none.setText(kind == HOBBIES ? "No hobbies to show" : "No places to show");
            none.setTextColor(0xFF65676B);
            none.setTextSize(14);
            none.setPadding(dp(2), dp(8), 0, dp(8));
            list.addView(none);
        }

        section.setVisibility(open ? View.VISIBLE : View.GONE);
        if (arrow != null) arrow.animate().rotation(open ? 180f : 0f).setDuration(150).start();
    }

    private View actionRow(String label, View.OnClickListener l) {
        View r = LayoutInflater.from(act).inflate(R.layout.item_profile_community_row, list, false);
        ((ImageView) r.findViewById(R.id.imgCommunity)).setImageResource(R.drawable.ic_gp_plus);
        TextView t = r.findViewById(R.id.tvCommunityName);
        t.setText(label);
        t.setTextColor(0xFF1877F2);
        r.setOnClickListener(l);
        r.findViewById(R.id.llCommunityText).setOnClickListener(l);
        return r;
    }

    // ---- helpers ----
    private int dp(int v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }

    private void bindClick(View v, View.OnClickListener l) {
        v.setOnClickListener(l);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) bindClick(g.getChildAt(i), l);
        }
    }

    private ImageView lastImageView(View v) {
        ImageView found = null;
        if (v instanceof ImageView) found = (ImageView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                ImageView c = lastImageView(g.getChildAt(i));
                if (c != null) found = c;
            }
        }
        return found;
    }
}

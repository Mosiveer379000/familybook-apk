package com.familybook.app;

import android.app.AlertDialog;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.ComponentActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Profile info পেজের "Communities" সেকশন।
 * - Communities সারিতে চাপলে খোলে/বন্ধ হয় (তীর ঘোরে)
 * - খুললে: শুরুতে শুধু দুটি অপশন; গ্রুপ যোগ করার পরেই তার নাম দেখায়। নামগুলো (চাপলে গ্রুপ খোলে, ✕ দিলে সরে), শেষে দুটি অপশন:
 *     "Add group"  → আমার বানানো ও জয়েন করা সব গ্রুপের তালিকা; টিক দিয়ে Save করলে এখানে নাম দেখায়
 *     "Add pages"  → আপাতত Demo
 * - ডাটা: profiles.info.communities = [{id, name}]
 *
 * ব্যবহার (ProfileInfoEditActivity.onCreate-এ):
 *   new ProfileCommunitiesSection(this, findViewById(R.id.rowCommunities), uid).attach();
 */
public class ProfileCommunitiesSection {

    private final ComponentActivity act;
    private final View rowCommunities;
    private final String uid;
    private final boolean isMe;

    private final ArrayList<String[]> items = new ArrayList<>();   // {groupId, name, comment}
    private String priv = ContactStore.PUBLIC;   // info.priv.communities
    private boolean isFriend = false;
    private boolean loaded = false;
    private boolean open = true;

    private View section;
    private LinearLayout list;
    private ImageView arrow;

    public ProfileCommunitiesSection(ComponentActivity act, View rowCommunities, String uid) {
        this.act = act;
        this.rowCommunities = rowCommunities;
        String me = Me.uid();
        this.uid = uid != null ? uid : me;
        this.isMe = this.uid != null && this.uid.equals(me);
    }

    public void attach() {
        ViewGroup parent = (ViewGroup) rowCommunities.getParent();
        int idx = parent.indexOfChild(rowCommunities);
        section = LayoutInflater.from(act).inflate(R.layout.layout_profile_communities_section, parent, false);
        section.setVisibility(View.GONE);
        parent.addView(section, idx + 1);
        list = section.findViewById(R.id.llCommunityItems);
        arrow = lastImageView(rowCommunities);

        bindClick(rowCommunities, v -> onRowTap());
        load();
        // "Your groups" পেজ থেকে ফিরলে নতুন বাছাই দেখাতে
        act.getLifecycle().addObserver((androidx.lifecycle.LifecycleEventObserver) (src, ev) -> {
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME && loaded) load();
        });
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
        Db.get("profiles", "id", uid, (row, err) -> {
            if (act.isFinishing()) return;
            if (err != null) {
                TopToast.show(act, err);
                return;
            }
            items.clear();
            JSONObject info = row != null ? row.optJSONObject("info") : null;
            JSONArray a = info != null ? info.optJSONArray("communities") : null;
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "").trim();
                    if (id.isEmpty()) continue;
                    items.add(new String[]{id, o.optString("name", "").trim(), o.optString("comment", "").trim()});
                }
            }
            priv = PersonalInfoStore.privOf(info != null ? info.optJSONObject("priv") : null,
                    "communities", ContactStore.PUBLIC);
            if (!isMe && ContactStore.FRIENDS.equals(priv)) {
                Db.list("friendships?user_id=eq." + Me.uid() + "&friend_id=eq." + uid
                        + "&select=friend_id&limit=1", (rows, e2) -> {
                    if (act.isFinishing()) return;
                    isFriend = rows != null && rows.length() > 0;
                    loaded = true;
                    render();
                });
                return;
            }
            loaded = true;
            render();
        });
    }

    private void save(final Runnable onOk) {
        try {
            JSONArray a = new JSONArray();
            for (String[] it : items) a.put(new JSONObject().put("id", it[0]).put("name", it[1]).put("comment", it.length > 2 ? it[2] : ""));
            Db.mergeMyInfo(new JSONObject().put("communities", a), err -> {
                if (act.isFinishing()) return;
                if (err != null) {
                    TopToast.show(act, err);
                    load();                       // সার্ভারের আসল অবস্থা আবার দেখাই
                    return;
                }
                if (onOk != null) onOk.run();
            });
        } catch (Exception e) {
            TopToast.show(act, "Could not save");
        }
    }

    // ---- আঁকা ----
    private void render() {
        list.removeAllViews();
        LayoutInflater inf = LayoutInflater.from(act);

        boolean canSee = isMe || ContactStore.visible(priv, false, isFriend);
        if (!items.isEmpty() && canSee) {
            View row = inf.inflate(R.layout.item_profile_groups_summary, list, false);
            LinearLayout names = row.findViewById(R.id.llGroupNames);
            for (final String[] it : items) {
                TextView t = new TextView(act);
                t.setText(it[1].isEmpty() ? "Group" : it[1]);
                t.setTextColor(0xFF050505);
                t.setTextSize(15f);
                t.setPadding(0, dp(2), 0, 0);
                t.setOnClickListener(v -> GroupDetailActivity.open(act, it[0]));
                names.addView(t);
                if (it.length > 2 && !it[2].isEmpty()) {
                    TextView c = new TextView(act);
                    c.setText(it[2]);
                    c.setTextColor(0xFF65676B);
                    c.setTextSize(12.5f);
                    names.addView(c);
                }
            }
            ((ImageView) row.findViewById(R.id.imgGroupsPriv)).setImageResource(ContactStore.icon(priv));
            ((TextView) row.findViewById(R.id.tvGroupsPriv)).setText(ContactStore.label(priv));
            View edit = row.findViewById(R.id.btnEditGroups);
            if (isMe) {
                edit.setOnClickListener(v -> openGroupsPage());
                row.findViewById(R.id.llGroupsText).setOnLongClickListener(v -> { openGroupsPage(); return true; });
            } else {
                edit.setVisibility(View.GONE);
            }
            list.addView(row);
        }

        if (isMe) {
            if (items.isEmpty()) list.addView(actionRow("Add group", v -> openGroupsPage()));
            list.addView(actionRow("Add pages", v -> TopToast.show(act, "Add pages \u2014 coming soon (Demo)")));
        }

        section.setVisibility(open ? View.VISIBLE : View.GONE);
        if (arrow != null) arrow.animate().rotation(open ? 180f : 0f).setDuration(150).start();
    }

    /** assets/favorite_groups.html (WebView) — নেট/ক্যাশ না থাকলে SettingsGate "No internet connection" দেখায় */
    private void openGroupsPage() {
        SettingsGate.open(act, new android.content.Intent(act, FavoriteGroupsActivity.class));
    }

    private View actionRow(String label, View.OnClickListener l) {
        View row = LayoutInflater.from(act).inflate(R.layout.item_profile_community_row, list, false);
        ((ImageView) row.findViewById(R.id.imgCommunity)).setImageResource(R.drawable.ic_gp_plus);
        TextView t = row.findViewById(R.id.tvCommunityName);
        t.setText(label);
        t.setTextColor(0xFF1877F2);
        row.setOnClickListener(l);
        row.findViewById(R.id.llCommunityText).setOnClickListener(l);
        return row;
    }

    private boolean contains(String id) { return indexOf(id) >= 0; }

    private int indexOf(String id) {
        for (int i = 0; i < items.size(); i++) if (items.get(i)[0].equals(id)) return i;
        return -1;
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

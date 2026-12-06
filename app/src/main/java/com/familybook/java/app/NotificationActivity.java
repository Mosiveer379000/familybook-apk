package com.familybook.app;

import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class NotificationActivity extends BaseActivity {
    private static final long POLL_MS = 15000;
    private NotificationAdapter adapter;
    private TextView tvEmpty;
    private PullRefreshLayout swipe;

    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean active = false;
    private int gen = 0;
    private String lastBody;      // সর্বশেষ নোটিফিকেশন JSON (জন্মদিনের সারি পরে এলে আবার সাজাতে)

    private static final String BDAY_TYPE = "birthday_today";
    private static final String BDAY_ID = "bday-today";
    // নোটিফিকেশনের বয়স (ঘণ্টা) অনুযায়ী ভাগ:
    //  New      = না-পড়া (যত পুরনোই হোক), অথবা পড়া কিন্তু বয়স < NEW_HOURS
    //  Today    = পড়া, বয়স NEW_HOURS .. TODAY_UNTIL_HOURS
    //  Earlier  = পড়া, বয়স TODAY_UNTIL_HOURS .. EARLIER_UNTIL_HOURS
    //  Previous = পড়া, বয়স >= EARLIER_UNTIL_HOURS ("See previous notifications" বাটনের পেছনে)
    private static final long NEW_HOURS = 2;
    private static final long TODAY_UNTIL_HOURS = 12;
    private static final long EARLIER_UNTIL_HOURS = 24;
    private static final int PREVIOUS_BUTTON_MIN = 6;   // এর কম পুরনো নোটিফিকেশন থাকলে বাটন ছাড়াই দেখায়
    private boolean showPrevious = false;           // "See previous notifications" চাপা হয়েছে কি না

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_notification);
        applyChrome();
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(getString(R.string.notif_title));
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        // ব্যাক অ্যারো (←) কালো (n_text: লাইটে কালো, ডার্কে সাদা যাতে দেখা যায়)
        final androidx.appcompat.widget.Toolbar tb = findViewById(R.id.toolbar);
        if (tb != null) tb.post(() -> {
            android.graphics.drawable.Drawable nav = tb.getNavigationIcon();
            if (nav != null) {
                nav = nav.mutate();
                nav.setTint(ContextCompat.getColor(this, R.color.n_text));
                tb.setNavigationIcon(nav);
            }
        });

        // উপরের ডানের সার্চ আইকন: হোম স্ক্রিনের সার্চের মতোই SearchActivity খোলে
        findViewById(R.id.btnNotifSearch).setOnClickListener(v ->
                startActivity(new Intent(this, SearchActivity.class)));

        tvEmpty = findViewById(R.id.tvEmpty);
        RecyclerView rv = findViewById(R.id.rvNotifications);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new NotificationAdapter(this::onGroupClick);
        adapter.setOnDelete(this::deleteGroup);
        adapter.setOnSeeMore(() -> {
            showPrevious = true;
            if (lastBody != null) show(lastBody);
        });
        rv.setAdapter(adapter);

        // উপর থেকে নিচে টানলে রিফ্রেশ (হোমের মতোই, নীল চাকা); পুরনো নোটিফিকেশন স্ক্রিনে থাকে, সাদা হয় না
        swipe = findViewById(R.id.swipeNotif);
        swipe.setColorSchemeColors(ContextCompat.getColor(this, R.color.h_logo));
        swipe.setOnRefreshListener(() -> {
            if (!Net.isOnline()) {
                swipe.setRefreshing(false);
                Toast.makeText(this, "No internet connection", Toast.LENGTH_SHORT).show();
                return;
            }
            Sfx.refresh();
            NotificationPrefs.refresh(this::load);
            BirthdayToday.load(false, l -> { if (active && lastBody != null) show(lastBody); });
            BirthdayToday.loadSelf(() -> { if (active && lastBody != null) show(lastBody); });
        });
    }

    /**
     * ডার্ক মোড: উইন্ডো ব্যাকগ্রাউন্ড, স্ট্যাটাস বার ও নেভিগেশন বার n_bg রঙে (রং আসে values / values-night থেকে),
     * আর সিস্টেম আইকন লাইটে কালো / ডার্কে সাদা।
     */
    private void applyChrome() {
        int bg = ContextCompat.getColor(this, R.color.n_bg);
        getWindow().setBackgroundDrawable(new ColorDrawable(bg));
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        try {
            WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
            if (c != null) {
                boolean night = DC.night();
                c.setAppearanceLightStatusBars(!night);
                c.setAppearanceLightNavigationBars(!night);
            }
        } catch (Exception ignored) { }
    }

    /** ক্লিক: পড়া হয়েছে মার্ক করো, তারপর পোস্ট / প্রোফাইলে নিয়ে যাও */
    private void onGroupClick(NotificationGroup g) {
        if ("birthday_self".equals(g.latest.type)) {
            BirthdayToday.setFlag(this, "selfSeen");
            SettingsGate.open(this, new Intent(this, BirthdayReminderActivity.class));
            return;
        }
        // "Today is X's birthday": ডাটাবেস সারি নয় — Birthday reminder পেজ খোলে
        if (BDAY_TYPE.equals(g.latest.type)) {
            BirthdayToday.markSeen(this);
            SettingsGate.open(this, new Intent(this, BirthdayReminderActivity.class));
            return;
        }
        for (NotificationItem it : g.items) {
            if (!it.read) NotificationHelper.markRead(it.id);
        }
        final NotificationItem n = g.latest;

        // ট্যাগ / কোলাব রিকোয়েস্ট: Approve / Decline ডায়ালগ
        String type = n.type == null ? "" : n.type.toLowerCase();

        // Community Standards ওয়ার্নিং: Report a Problem > Inbox খোলে
        if ("warning".equals(type)) {
            SettingsGate.open(this, new Intent(this, ReportProblemActivity.class)
                    .putExtra(ReportProblemActivity.EXTRA_START, "inbox"));
            return;
        }

        // "X wishes you on your birthday": শুভেচ্ছা এখন সাধারণ পোস্ট — postId থাকলে নিচের সাধারণ নিয়মে সেই পোস্ট খোলে।
        // (পুরনো শুভেচ্ছার সারি, যেখানে postId নেই: Birthday reminder পেজ)
        if ("birthday_wish".equals(type) && (n.postId == null || n.postId.isEmpty())) {
            SettingsGate.open(this, new Intent(this, BirthdayReminderActivity.class)
                    .putExtra(BirthdayReminderActivity.EXTRA_TARGET, "wishes"));
            return;
        }

        // "X started following you": Members পেজের Followers ট্যাবে (সেখানকার Notifications বক্সে ফলোয়ারের অ্যাক্টিভিটি)
        if (type.contains("follow")) {
            startActivity(new Intent(this, MembersActivity.class)
                    .putExtra("tab", "followers")
                    .putExtra("show_notifications", true));
            return;
        }

        // স্বামী/স্ত্রী রিকোয়েস্ট: Accept দিলে দু'জনেই Married + ভেরিফাইড হয়ে যায়
        if ("spouse_request".equals(type)) {
            openSpouseDialog(n);
            return;
        }
        if ("spouse_accepted".equals(type)) {
            startActivity(new Intent(this, RelationshipActivity.class));
            return;
        }

        // গ্রুপ ইনভাইট: Join / Decline; অন্য গ্রুপ নোটিফিকেশনে গ্রুপ খোলে
        if (type.startsWith("group") && n.groupId != null && !n.groupId.isEmpty()) {
            if ("group_invite".equals(type)) openInviteDialog(n);
            else GroupDetailActivity.open(this, n.groupId);
            return;
        }
        if (("tag_request".equals(type) || "collab_request".equals(type))
                && n.postId != null && !n.postId.isEmpty()) {
            openRequestDialog(n, "tag_request".equals(type));
            return;
        }

        // নিজের Short-এর নোটিফিকেশন: Short লোড করা থাকলে সরাসরি ভিউয়ার, নইলে মূল পোস্ট
        if (("short_uploaded".equals(type) || "short_views".equals(type)) && n.postId != null
                && ShortStore.byId(n.postId) != null && ShortStore.byId(n.postId).videoKey != null) {
            ShortViewerActivity.open(this, new java.util.ArrayList<>(java.util.Collections.singletonList(n.postId)), 0);
            return;
        }

        if (n.postId != null && !n.postId.isEmpty()) {
            // পোস্টটা এখনো আছে কিনা দেখে নিই (ডিলিট হয়ে গেলে ফাঁকা স্ক্রিন খুলবে না)
            SupabaseRest.call("GET", "/rest/v1/posts?id=eq." + n.postId + "&select=id",
                    null, null, true, r -> {
                if (!r.ok()) {
                    Toast.makeText(this, SupabaseRest.errorText(r), Toast.LENGTH_LONG).show();
                    return;
                }
                boolean exists = false;
                try { exists = new JSONArray(r.body).length() > 0; } catch (Exception ignored) { }
                if (exists) {
                    // আগে মূল পোস্ট; কমেন্ট/মেনশন হলে তার ওপর কমেন্ট খোলে
                    PostViewActivity.open(this, n.postId,
                            type.contains("comment") || type.contains("mention"));
                } else {
                    Toast.makeText(this, R.string.notif_post_gone, Toast.LENGTH_SHORT).show();
                }
            });
        } else if (n.actorUid != null) {
            // follow/mention ইত্যাদি — যে করেছে তার প্রোফাইলে
            ProfileActivity.open(this, n.actorUid, adapter.nameOf(n.actorUid));
        }
    }

    /** 3-dot > Delete: এই নোটিফিকেশন (গ্রুপ হলে ভেতরের সবগুলো) মুছে ফেলে */
    private void deleteGroup(final NotificationGroup g) {
        if ("birthday_self".equals(g.latest.type)) {
            BirthdayToday.setFlag(this, "selfDismissed");
            adapter.removeGroup(g);
            if (lastBody != null) show(lastBody);
            return;
        }
        if (BDAY_TYPE.equals(g.latest.type)) {      // আজকের জন্মদিনের সারি: শুধু আজকের জন্য লুকায়
            BirthdayToday.dismiss(this);
            adapter.removeGroup(g);
            if (lastBody != null) show(lastBody);
            return;
        }
        StringBuilder in = new StringBuilder();
        for (NotificationItem it : g.items) {
            if (it.id == null) continue;
            if (in.length() > 0) in.append(',');
            in.append(it.id);
        }
        if (in.length() == 0) return;
        adapter.removeGroup(g);
        SupabaseRest.call("DELETE", "/rest/v1/notifications?id=in.(" + in + ")",
                null, "return=minimal", true, r -> {
            if (isFinishing() || isDestroyed()) return;
            if (!r.ok()) Toast.makeText(this, SupabaseRest.errorText(r), Toast.LENGTH_LONG).show();
            load();
        });
    }

    /** স্বামী/স্ত্রী রিকোয়েস্ট এখনো pending থাকলে Accept / Decline ডায়ালগ */
    private void openSpouseDialog(final NotificationItem n) {
        final String me = SupabaseRest.uid();
        if (me == null || n.actorUid == null || n.actorUid.isEmpty()) return;
        final String from = n.actorUid;
        SpouseRequest.status(from, me, status -> {
            if (isFinishing() || isDestroyed()) return;
            if (!"pending".equals(status)) {
                Toast.makeText(this, "accepted".equals(status) ? getString(R.string.spouse_already_accepted)
                        : getString(R.string.spouse_no_longer_pending), Toast.LENGTH_SHORT).show();
                return;
            }
            new AlertDialog.Builder(this, R.style.FbAlertDialog)
                    .setTitle(R.string.spouse_request_title)
                    .setMessage(R.string.spouse_request_message)
                    .setPositiveButton(R.string.spouse_accept, (d, w) ->
                            SpouseRequest.respond(from, true, (ok, msg) -> {
                                if (isFinishing() || isDestroyed()) return;
                                Toast.makeText(this, ok ? getString(R.string.spouse_accepted_toast) : msg,
                                        Toast.LENGTH_LONG).show();
                            }))
                    .setNegativeButton(R.string.notif_decline, (d, w) ->
                            SpouseRequest.respond(from, false, (ok, msg) -> {
                                if (isFinishing() || isDestroyed()) return;
                                Toast.makeText(this, ok ? getString(R.string.notif_declined_toast) : msg,
                                        Toast.LENGTH_SHORT).show();
                            }))
                    .show();
        });
    }

    /** গ্রুপ ইনভাইট এখনো pending থাকলে Join / Decline ডায়ালগ, নইলে সরাসরি গ্রুপ খোলে */
    private void openInviteDialog(final NotificationItem n) {
        final String me = SupabaseRest.uid();
        if (me == null) return;
        SupabaseRest.call("GET", "/rest/v1/group_invites?group_id=eq." + n.groupId + "&invitee_id=eq." + me
                + "&select=status&limit=1", null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            String status = "";
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() > 0) status = a.getJSONObject(0).optString("status", "");
                } catch (Exception ignored) { }
            }
            if (!"pending".equals(status)) {
                GroupDetailActivity.open(this, n.groupId);
                return;
            }
            CharSequence msg = NotificationAdapter.localizeGroupMessage(this, n.message);
            if (msg == null) {
                msg = n.message != null && !n.message.isEmpty() ? n.message
                        : getString(R.string.notif_invite_default);
            }
            new AlertDialog.Builder(this, R.style.FbAlertDialog)
                    .setTitle(R.string.notif_invite_title)
                    .setMessage(msg)
                    .setPositiveButton(R.string.notif_join, (d, w) -> acceptInvite(n.groupId, me))
                    .setNegativeButton(R.string.notif_decline, (d, w) -> declineInvite(n.groupId, me))
                    .setNeutralButton(R.string.notif_view_group, (d, w) -> GroupDetailActivity.open(this, n.groupId))
                    .show();
        });
    }

    private void acceptInvite(final String groupId, final String me) {
        try {
            JSONObject b = new JSONObject().put("group_id", groupId).put("user_id", me)
                    .put("role", "member").put("status", "active");
            SupabaseRest.call("POST", "/rest/v1/group_members", b.toString(), "return=minimal", true, r -> {
                if (isFinishing() || isDestroyed()) return;
                if (!r.ok()) {
                    Toast.makeText(this, SupabaseRest.errorText(r), Toast.LENGTH_LONG).show();
                    return;
                }
                SupabaseRest.call("PATCH", "/rest/v1/group_invites?group_id=eq." + groupId
                        + "&invitee_id=eq." + me, "{\"status\":\"accepted\"}", "return=minimal", true, x -> { });
                GroupDetailActivity.open(this, groupId);
            });
        } catch (Exception e) {
            Toast.makeText(this, R.string.notif_join_fail, Toast.LENGTH_SHORT).show();
        }
    }

    private void declineInvite(String groupId, String me) {
        SupabaseRest.call("PATCH", "/rest/v1/group_invites?group_id=eq." + groupId + "&invitee_id=eq." + me,
                "{\"status\":\"declined\"}", "return=minimal", true, r -> {
            if (isFinishing() || isDestroyed()) return;
            Toast.makeText(this, r.ok() ? getString(R.string.notif_invite_declined) : SupabaseRest.errorText(r),
                    Toast.LENGTH_SHORT).show();
        });
    }

    /** রিকোয়েস্ট এখনো pending থাকলে ডায়ালগ, না থাকলে সরাসরি পোস্ট খোলে */
    private void openRequestDialog(final NotificationItem n, final boolean isTag) {
        final String me = SupabaseRest.uid();
        if (me == null) return;
        String path = isTag
                ? "/rest/v1/post_tags?post_id=eq." + n.postId + "&tagged_user_id=eq." + me + "&select=status"
                : "/rest/v1/post_collaborators?post_id=eq." + n.postId + "&collaborator_id=eq." + me + "&select=status";
        SupabaseRest.call("GET", path, null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            String status = "";
            if (r.ok()) {
                try {
                    JSONArray a = new JSONArray(r.body);
                    if (a.length() > 0) status = a.getJSONObject(0).optString("status", "");
                } catch (Exception ignored) { }
            }
            if ("pending".equals(status)) {
                CollabApproveDialog.show(this, n.postId, adapter.nameOf(n.actorUid), isTag,
                        accepted -> load());
            } else if (status.isEmpty()) {
                Toast.makeText(this, R.string.notif_req_gone, Toast.LENGTH_SHORT).show();
            } else {
                // আগেই approve/decline করা হয়েছে -> পোস্ট দেখাও
                PostViewActivity.open(this, n.postId, false);
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        active = true;
        // আগে Settings > Notifications এর সেটিং আনি, তারপর লিস্ট লোড (বন্ধ করা ধরন লুকাতে)
        NotificationPrefs.refresh(this::load);
        BirthdayToday.load(false, l -> { if (active && lastBody != null) show(lastBody); });
        BirthdayToday.loadSelf(() -> { if (active && lastBody != null) show(lastBody); });
    }

    @Override
    protected void onStop() {
        super.onStop();
        active = false;
        gen++;
        h.removeCallbacksAndMessages(null);
    }

    /** নোটিফিকেশন আনে; খোলা থাকলে প্রতি ১৫ সেকেন্ডে আবার */
    private void load() {
        h.removeCallbacksAndMessages(null);
        if (!active) return;
        final int g = ++gen;
        String me = SupabaseRest.uid();
        if (me == null) { if (swipe != null) swipe.setRefreshing(false); tvEmpty.setVisibility(View.VISIBLE); return; }

        String path = "/rest/v1/notifications?user_id=eq." + me
                + "&order=created_at.desc&limit=100";
        SupabaseRest.call("GET", path, null, null, true, r -> {
            if (swipe != null) swipe.setRefreshing(false);   // টানা রিফ্রেশের চাকা বন্ধ (সফল/ব্যর্থ দুই ক্ষেত্রেই)
            if (!active || g != gen) return;
            if (r.ok()) show(r.body);
            h.postDelayed(this::load, POLL_MS);
        });
    }

    private void show(String body) {
        lastBody = body;
        List<NotificationItem> all = new ArrayList<>();   // সার্ভার থেকেই নতুন আগে
        try {
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) all.add(NotificationItem.fromJson(o));
            }
        } catch (Exception e) {
            return;
        }

        // একই পোস্টের একই ধরনের রিঅ্যাকশন / কমেন্ট একসাথে গ্রুপ ("A, B & 5K other Loved your photo")
        final String me = SupabaseRest.uid();
        Map<String, NotificationGroup> map = new LinkedHashMap<>();
        for (NotificationItem n : all) {
            if (me != null && me.equals(n.actorUid)
                    && !"short_uploaded".equals(n.type) && !"short_views".equals(n.type)) continue;   // নিজের কাজের নোটিফিকেশন দেখাই না
            String t = n.type == null ? "" : n.type.toLowerCase();
            if (NotificationPrefs.isBlocked(t)) continue;        // Settings-এ বন্ধ করা ধরন দেখাই না
            boolean groupable = n.postId != null
                    && (NotificationHelper.isReaction(t) || t.contains("like") || t.contains("comment"));
            String key = groupable ? t + "|" + n.postId : "id|" + n.id;
            NotificationGroup g = map.get(key);
            if (g == null) map.put(key, new NotificationGroup(n));
            else g.add(n);
        }

        List<NotificationGroup> fresh = new ArrayList<>(), today = new ArrayList<>(),
                earlier = new ArrayList<>(), previous = new ArrayList<>();
        final long now = System.currentTimeMillis();
        for (NotificationGroup g : map.values()) {
            if (!g.read) { fresh.add(g); continue; }
            long ts = g.latest.timestamp;
            long ageH = ts == 0 ? 0 : Math.max(0, now - ts) / DateUtils.HOUR_IN_MILLIS;
            if (ageH < NEW_HOURS) fresh.add(g);
            else if (ageH < TODAY_UNTIL_HOURS) today.add(g);
            else if (ageH < EARLIER_UNTIL_HOURS) earlier.add(g);
            else previous.add(g);
        }

        // আজ যাদের জন্মদিন (ফলো করা মানুষ): সবার ওপরে একটাই সারি
        List<BirthdayToday.Person> bd = BirthdayToday.cached();
        if (!bd.isEmpty() && !BirthdayToday.isDismissed(this) && !NotificationPrefs.isBlocked(BDAY_TYPE)) {
            NotificationItem bn = new NotificationItem();
            bn.id = BDAY_ID;
            bn.type = BDAY_TYPE;
            bn.read = BirthdayToday.isSeen(this);
            bn.timestamp = System.currentTimeMillis();
            bn.actorUid = bd.get(0).uid;
            NotificationGroup bg = new NotificationGroup(bn);
            bg.actors.clear();
            for (BirthdayToday.Person p : bd) {
                bg.actors.add(p.uid);
                adapter.putName(p.uid, p.name);
            }
            if (bg.read) today.add(0, bg); else fresh.add(0, bg);
        }

        // নিজের জন্মদিনের শুভেচ্ছা (সবার ওপরে)
        String myName = BirthdayToday.selfName();
        if (myName != null && !BirthdayToday.flag(this, "selfDismissed") && !NotificationPrefs.isBlocked(BDAY_TYPE)) {
            NotificationItem sn = new NotificationItem();
            sn.id = "bday-self";
            sn.type = "birthday_self";
            sn.message = myName;   // লেখা বানায় NotificationAdapter
            sn.read = BirthdayToday.flag(this, "selfSeen");
            sn.timestamp = System.currentTimeMillis();
            sn.actorUid = me;
            adapter.putName(me, myName);
            if (sn.read) today.add(0, new NotificationGroup(sn)); else fresh.add(0, new NotificationGroup(sn));
        }

        List<Object> rows = new ArrayList<>();
        if (!fresh.isEmpty()) { rows.add(getString(R.string.notif_new)); rows.addAll(fresh); }
        if (!today.isEmpty()) { rows.add(getString(R.string.notif_today)); rows.addAll(today); }
        if (!earlier.isEmpty()) { rows.add(getString(R.string.notif_earlier)); rows.addAll(earlier); }
        if (!previous.isEmpty()) {
            // নোটিফিকেশন কম থাকলে (বা ওপরে কিছুই না থাকলে) "See previous notifications" বাটন লাগে না —
            // পুরনোগুলো সোজা দেখায়; নাহলে বাটন সবসময় সব সারির নিচে থাকে, কখনো একা ওপরে ওঠে না
            boolean upperEmpty = fresh.isEmpty() && today.isEmpty() && earlier.isEmpty();
            if (showPrevious || upperEmpty || previous.size() < PREVIOUS_BUTTON_MIN) {
                if (upperEmpty) rows.add(getString(R.string.notif_earlier));
                rows.addAll(previous);
            } else {
                rows.add(NotificationAdapter.SEE_MORE);          // "See previous notifications" বাটন
            }
        }
        adapter.setRows(rows);
        tvEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        // কোন নোটিফিকেশন জন্মদিনের শুভেচ্ছা-পোস্টের (রিঅ্যাকশন / কমেন্ট / রিপ্লাই) — তাদের ছবিতে 🎂 ব্যাজ
        java.util.List<String> wishCheck = new ArrayList<>();
        for (NotificationItem it : all) if (it.postId != null) wishCheck.add(it.postId);
        BirthdayPosts.resolve(wishCheck, () -> { if (!isFinishing() && !isDestroyed()) adapter.notifyDataSetChanged(); });
    }

    @Override
    public boolean onSupportNavigateUp() { finish(); return true; }
}

package com.familybook.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.graphics.Bitmap;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;


import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;

/**
 * Home-এর Search বাটনে খোলে।
 *  - ফাঁকা: Recent + People you may know
 *  - নাম / @username / পুরো Email দিয়ে মানুষ খোঁজা (Email: শুধু যিনি বন্ধ রাখেননি)
 *  - ব্লক: A যদি B-কে ব্লক করে, B সার্চ করলে A আসবে না
 *  - #হ্যাশট্যাগ দিয়ে পোস্ট খোঁজা (পোস্টের হ্যাশট্যাগে ডাবল-ট্যাপ করলেও এখানে আসে)
 *
 * Supabase: profiles, blocked_users, email_index, follows, post_cards
 */
public class SearchActivity extends BaseActivity {

    public static final String EXTRA_QUERY = "query";
    /** কোন ফিল্টার দিয়ে খুলবে (F_*): Groups/Shorts-এর সার্চ বাটন এটা পাঠায় */
    public static final String EXTRA_FILTER = "filter";

    // সার্চের পর সার্চ বারের নিচের অনুভূমিক ফিল্টার বাটন
    static final int F_ALL = 0, F_POSTS = 1, F_PEOPLE = 2, F_PHOTOS = 3, F_SHORTS = 4, F_GROUPS = 5, F_PAGES = 6;
    private static final String[] FILTER_LABELS = {"All", "Posts", "People", "Photos", "Shorts", "Groups", "Pages"};
    private static final int RECENT_SHOWN = 6;
    private static final int MAX_PEOPLE = 40;

    private String myUid;

    private EditText etSearch;
    private View panelHome, panelResults, scrollSuggest;
    private LinearLayout listRecent, rowSuggest;
    private TextView btnSeeAll, tvNoRecent, tvSuggestTitle, tvSuggestSeeAll, tvEmpty, tvForYouTitle;
    private LinearLayout rowFilters, listMixed, listForYou;
    private ScrollView scrollMixed;
    private final List<TextView> chips = new ArrayList<>();
    private int filter = F_ALL;
    private Integer pendingFilter = null;          // Groups/Shorts থেকে এলে প্রথম সার্চে এই ফিল্টার
    private String lastForcedHash = null;
    private RecyclerView rvPeople, rvPosts;
    private UserAdapter userAdapter;
    private PostAdapter postAdapter;

    // ডেটা
    private List<JSONObject> allProfiles;                       // null = এখনও লোড হয়নি
    private final Map<String, JSONObject> profileById = new HashMap<>();
    private List<Post> lastPosts;                                // null = এখনও লোড হয়নি
    private String lastPostsTag = null;
    private int postsToken = 0;
    private final Set<String> myBlocked = new HashSet<>();      // আমি যাদের ব্লক করেছি
    private final Set<String> blockedByIds = new HashSet<>();   // যারা আমাকে ব্লক করেছে
    private boolean blockedByLoaded = false;
    private final Set<String> myFollowing = new HashSet<>();
    private int baseLoaded = 0;
    private boolean emailSearchOn = true;

    // অবস্থা
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pending;
    private int searchToken = 0;
    private String currentQuery = "";
    private boolean lastWasHash = false;
    private boolean exactTag = false;        // হ্যাশট্যাগে ট্যাপ করে এলে পুরো ট্যাগ মিলবে
    private String programmaticText = null;
    private boolean showAllRecent = false;

    // ফলাফলের তালিকা (null = এখনও আসছে)
    private List<Match> lastPeople = new ArrayList<>();
    private List<GroupItem> groupHits = null;
    private List<MediaHit> mediaHits = null;
    private List<Post> shownPosts = new ArrayList<>();
    private List<GroupItem> myGroups = null;
    private final Set<String> myGroupIds = new HashSet<>();
    private int groupsToken = 0, mediaToken = 0;

    /** Photos / Shorts ফলাফল: পোস্টের id + প্রথম ছবির key */
    private static class MediaHit {
        final String id, uid, name, text, key;
        final boolean isShort;
        MediaHit(String id, String uid, String name, String text, String key, boolean isShort) {
            this.id = id; this.uid = uid; this.name = name; this.text = text; this.key = key; this.isShort = isShort;
        }
    }

    private static class Match {
        final String uid, name, sub;
        Match(String uid, String name, String sub) { this.uid = uid; this.name = name; this.sub = sub; }
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        myUid = SupabaseRest.uid();
        if (!SupabaseRest.isLoggedIn() || myUid == null) { finish(); return; }
        setContentView(R.layout.activity_search);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(color(R.color.h_bg)));

        etSearch = findViewById(R.id.etSearch);
        panelHome = findViewById(R.id.panelHome);
        panelResults = findViewById(R.id.panelResults);
        scrollSuggest = findViewById(R.id.scrollSuggest);
        listRecent = findViewById(R.id.listRecent);
        rowSuggest = findViewById(R.id.rowSuggest);
        btnSeeAll = findViewById(R.id.btnSeeAll);
        tvNoRecent = findViewById(R.id.tvNoRecent);
        tvSuggestTitle = findViewById(R.id.tvSuggestTitle);
        tvSuggestSeeAll = findViewById(R.id.tvSuggestSeeAll);
        tvSuggestSeeAll.setOnClickListener(v -> startActivity(new Intent(this, MembersActivity.class)));
        tvForYouTitle = findViewById(R.id.tvForYouTitle);
        listForYou = findViewById(R.id.listForYou);
        rowFilters = findViewById(R.id.rowFilters);
        listMixed = findViewById(R.id.listMixed);
        scrollMixed = findViewById(R.id.scrollMixed);
        tvEmpty = findViewById(R.id.tvEmpty);
        rvPeople = findViewById(R.id.rvPeople);
        rvPosts = findViewById(R.id.rvPosts);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        userAdapter = new UserAdapter();
        rvPeople.setLayoutManager(new LinearLayoutManager(this));
        rvPeople.setAdapter(userAdapter);

        postAdapter = new PostAdapter(new PostAdapter.Actions() {
            @Override public void onLike(Post p) { toggleLike(p); }
            @Override public void onHide(Post p) { }
            @Override public void onMenu(Post p, View anchor) {
                PostOps.showMenu(SearchActivity.this, myUid, p, anchor);
            }
            @Override public void onComments(Post p) {
                startActivity(new Intent(SearchActivity.this, CommentsActivity.class)
                        .putExtra("postId", p.id));
            }
        }, false, true);
        rvPosts.setLayoutManager(new LinearLayoutManager(this));
        rvPosts.setAdapter(postAdapter);

        buildFilterChips();
        int f0 = getIntent().getIntExtra(EXTRA_FILTER, -1);
        if (f0 > F_ALL && f0 <= F_PAGES) pendingFilter = f0;
        setFilter(F_ALL);

        btnSeeAll.setOnClickListener(v -> { showAllRecent = !showAllRecent; renderRecent(); });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (programmaticText == null || !s.toString().equals(programmaticText)) exactTag = false;
                if (pending != null) handler.removeCallbacks(pending);
                pending = SearchActivity.this::runSearch;
                handler.postDelayed(pending, 300);
            }
        });
        etSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                if (pending != null) handler.removeCallbacks(pending);
                runSearch();
                String q = etSearch.getText().toString().trim();
                if (!q.isEmpty()) saveRecentQuery(q);
                hideKeyboard();
                return true;
            }
            return false;
        });

        renderRecent();
        loadBase();
        buildForYou();

        String initial = getIntent().getStringExtra(EXTRA_QUERY);
        if (initial != null && !initial.trim().isEmpty()) {
            runQuery(initial.trim());
        } else {
            etSearch.requestFocus();
            etSearch.post(() -> {
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT);
            });
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (myUid != null && filter == F_POSTS) renderPosts();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pending != null) handler.removeCallbacks(pending);
    }

    /** হ্যাশট্যাগ ট্যাপ বা রিসেন্ট থেকে কোনো লেখা দিয়ে সার্চ চালায় */
    public void runQuery(String q) {
        exactTag = q.startsWith("#");
        programmaticText = q;
        etSearch.setText(q);
        etSearch.setSelection(q.length());
        if (pending != null) handler.removeCallbacks(pending);
        runSearch();
        saveRecentQuery(q);
    }

    // ------------------------------------------------------------------ ডেটা লোড

    private void loadBase() {
        baseLoaded = 0;

        SupabaseRest.call("GET", "/rest/v1/profiles?select=id,name,username,city&limit=5000",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            if (r.ok()) {
                List<JSONObject> list = new ArrayList<>();
                profileById.clear();
                try {
                    JSONArray a2 = new JSONArray(r.body);
                    for (int i = 0; i < a2.length(); i++) {
                        JSONObject o = a2.getJSONObject(i);
                        list.add(o);
                        profileById.put(o.optString("id"), o);
                    }
                } catch (Exception ignored) { }
                allProfiles = list;
            }
            baseDone();
            runSearch();
        });
        SupabaseRest.call("GET", "/rest/v1/blocked_users?blocker_id=eq." + myUid + "&select=blocked_id&limit=5000",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            myBlocked.clear();
            if (r.ok()) for (JSONObject o : rows(r.body)) myBlocked.add(o.optString("blocked_id"));
            baseDone();
        });
        SupabaseRest.call("GET", "/rest/v1/blocked_users?blocked_id=eq." + myUid + "&select=blocker_id&limit=5000",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            blockedByIds.clear();
            if (r.ok()) {
                for (JSONObject o : rows(r.body)) blockedByIds.add(o.optString("blocker_id"));
                blockedByLoaded = true;
            }
            baseDone();
            runSearch();      // ব্লকের তথ্য আসার আগে ফলাফল দেখানো হয় না
        });
        SupabaseRest.call("GET", "/rest/v1/follows?follower_id=eq." + myUid + "&select=followee_id&limit=5000",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            myFollowing.clear();
            if (r.ok()) for (JSONObject o : rows(r.body)) myFollowing.add(o.optString("followee_id"));
            baseDone();
        });
        SupabaseRest.call("GET", "/rest/v1/profiles?id=eq." + myUid + "&select=email_search",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            List<JSONObject> l = r.ok() ? rows(r.body) : new ArrayList<JSONObject>();
            // মান false হলেই বন্ধ; null/true মানে চালু
            emailSearchOn = l.isEmpty() || l.get(0).isNull("email_search") || l.get(0).optBoolean("email_search", true);
            updateEmailToggle();
        });
        updateEmailToggle();
    }

    private static List<JSONObject> rows(String body) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (Exception ignored) { }
        return out;
    }

    private void baseDone() {
        if (++baseLoaded >= 4) buildSuggestions();
    }

    // ------------------------------------------------------------------ Email ইনডেক্স

    static String emailKey(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** আমার ইমেইল ইনডেক্সে আছে কিনা ঠিক রাখে (Home খুললে একবার চালানো হয়) */
    public static void syncEmailIndex() {
        final String my = SupabaseRest.uid();
        final String email = SupabaseRest.email();
        if (my == null || email == null) return;
        final String key = emailKey(email);
        SupabaseRest.call("GET", "/rest/v1/profiles?id=eq." + my + "&select=email_search",
                null, null, true, r -> {
            List<JSONObject> l = r.ok() ? rows(r.body) : new ArrayList<JSONObject>();
            boolean on = l.isEmpty() || l.get(0).isNull("email_search") || l.get(0).optBoolean("email_search", true);
            applyEmailIndex(my, key, on);
        });
    }

    private static void applyEmailIndex(final String my, String key, final boolean on) {
        if (on) {
            try {
                String body = new JSONObject().put("email", key).put("user_id", my).toString();
                SupabaseRest.call("POST", "/rest/v1/email_index?on_conflict=email", body,
                        "resolution=merge-duplicates,return=minimal", true, r -> { });
            } catch (Exception ignored) { }
        } else {
            SupabaseRest.call("DELETE", "/rest/v1/email_index?user_id=eq." + my, null,
                    "return=minimal", true, r -> { });
        }
    }

    private void toggleEmailSearch() {
        if (!Net.check(this) || SupabaseRest.email() == null) return;
        emailSearchOn = !emailSearchOn;
        updateEmailToggle();
        try {
            Db.patchMyProfile(new JSONObject().put("email_search", emailSearchOn), null);
        } catch (Exception ignored) { }
        applyEmailIndex(myUid, emailKey(SupabaseRest.email()), emailSearchOn);
    }

    /** Email-খোঁজা চালু/বন্ধের বাটন এই স্ক্রিন থেকে সরানো হয়েছে; Settings-এ আসবে (toggleEmailSearch() তখন ডাকা হবে) */
    private void updateEmailToggle() { }

    // ------------------------------------------------------------------ সার্চ

    private void runSearch() {
        final String q = etSearch.getText().toString().trim();
        currentQuery = q;
        final int token = ++searchToken;
        if (q.isEmpty()) {
            lastWasHash = false;
            lastForcedHash = null;
            showResults(false);
            renderRecent();
            return;
        }
        showResults(true);
        boolean hash = q.startsWith("#");
        if (hash) {
            // হ্যাশট্যাগ: Posts ফিল্টার (একই ট্যাগে থাকলে ব্যবহারকারীর বাছা ফিল্টার বদলায় না)
            if (!q.equals(lastForcedHash)) { lastForcedHash = q; pendingFilter = null; setFilter(F_POSTS); }
        } else {
            lastForcedHash = null;
            if (pendingFilter != null) { int f = pendingFilter; pendingFilter = null; setFilter(f); }
            else if (lastWasHash) setFilter(F_ALL);
        }
        lastWasHash = hash;

        searchPeople(q, token);
        searchGroups(q);
        searchMedia(q);
        if (filter == F_ALL || filter == F_POSTS) renderPosts();
    }

    private void showResults(boolean on) {
        panelResults.setVisibility(on ? View.VISIBLE : View.GONE);
        panelHome.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    // ------------------------------------------------------------------ ফিল্টার বাটন (All · Posts · People · Photos · Shorts · Groups · Pages)

    private void buildFilterChips() {
        rowFilters.removeAllViews();
        chips.clear();
        for (int i = 0; i < FILTER_LABELS.length; i++) {
            final int f = i;
            TextView t = new TextView(this);
            t.setText(FILTER_LABELS[i]);
            t.setTextSize(16);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(dp(16), dp(8), dp(16), dp(8));
            t.setOnClickListener(v -> setFilter(f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            rowFilters.addView(t, lp);
            chips.add(t);
        }
    }

    private void setFilter(int f) {
        filter = f;
        for (int i = 0; i < chips.size(); i++) {
            TextView t = chips.get(i);
            boolean on = i == f;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(20));
            g.setColor(on ? 0xFFE7F3FF : 0xFFF0F2F5);
            t.setBackground(g);
            t.setTextColor(on ? color(R.color.h_nav_active) : color(R.color.h_text));
            t.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
        rvPeople.setVisibility(f == F_PEOPLE ? View.VISIBLE : View.GONE);
        rvPosts.setVisibility(f == F_POSTS ? View.VISIBLE : View.GONE);
        scrollMixed.setVisibility(f == F_PEOPLE || f == F_POSTS ? View.GONE : View.VISIBLE);
        if ((f == F_ALL || f == F_POSTS) && !currentQuery.isEmpty()) renderPosts();
        renderMixed();
        updateEmpty();
    }

    // ---- মানুষ খোঁজা

    private void searchPeople(final String q, final int token) {
        final List<Match> found = new ArrayList<>();
        if (q.startsWith("#")) { finishPeople(found, token); return; }

        String raw = q.startsWith("@") ? q.substring(1) : q;
        final String ql = raw.trim().toLowerCase(Locale.ROOT);
        final String my = myUid;

        if (allProfiles != null && !ql.isEmpty()) {
            final Map<String, Integer> score = new HashMap<>();
            for (JSONObject p : allProfiles) {
                String id = p.optString("id", "");
                // নিজেকেও খোঁজা যাবে (শুধু ব্লক করা ব্যক্তিরা বাদ)
                if (id.isEmpty() || myBlocked.contains(id)) continue;
                String name = str(p, "name").toLowerCase(Locale.ROOT);
                String un = str(p, "username").toLowerCase(Locale.ROOT);
                int s = 0;
                if (name.equals(ql) || un.equals(ql)) s = 3;
                else if (name.startsWith(ql) || un.startsWith(ql)) s = 2;
                else if (name.contains(ql) || un.contains(ql)) s = 1;
                else {
                    // একাধিক শব্দ হলে যেকোনো ক্রমে সব শব্দ মিললেই চলবে (যেমন "masud alam")
                    String[] words = ql.split("\\s+");
                    if (words.length > 1) {
                        boolean all = true;
                        for (String w : words) {
                            if (w.isEmpty()) continue;
                            if (!name.contains(w) && !un.contains(w)) { all = false; break; }
                        }
                        if (all) s = 1;
                    }
                }
                if (s > 0) { score.put(id, s); found.add(matchOf(p)); }
            }
            Collections.sort(found, (a, b) -> {
                int d = score.get(b.uid) - score.get(a.uid);
                return d != 0 ? d : a.name.compareToIgnoreCase(b.name);
            });
        }

        // পুরো ইমেইল লিখলে: email_index থেকে (যারা বন্ধ রেখেছে তারা ইনডেক্সে নেই)
        if (Patterns.EMAIL_ADDRESS.matcher(q).matches()) {
            SupabaseRest.call("GET", "/rest/v1/email_index?email=eq." + android.net.Uri.encode(emailKey(q))
                    + "&select=user_id&limit=1", null, null, true, r -> {
                if (token != searchToken) return;
                if (r.ok()) {
                    List<JSONObject> l = rows(r.body);
                    final String uid = l.isEmpty() ? null : l.get(0).optString("user_id", null);
                    if (uid != null && !myBlocked.contains(uid)) {
                        boolean dup = false;
                        for (Match m : found) if (m.uid.equals(uid)) dup = true;
                        if (!dup) {
                            JSONObject p = profileById.get(uid);
                            found.add(0, p != null ? matchOf(p) : new Match(uid, "Member", ""));
                        }
                    }
                }
                finishPeople(found, token);
            });
        } else {
            finishPeople(found, token);
        }
    }

    /** যারা আমাকে ব্লক করেছে তাদের বাদ দিয়ে তালিকা দেখায় (ব্লক-তথ্য আসার আগে অপেক্ষা করে) */
    private void finishPeople(List<Match> list, final int token) {
        if (!blockedByLoaded) return;      // লোড শেষে loadBase() আবার runSearch() ডাকবে
        List<Match> ok = new ArrayList<>();
        for (Match m : list) {
            if (ok.size() >= MAX_PEOPLE) break;
            if (!blockedByIds.contains(m.uid)) ok.add(m);
        }
        showPeople(ok, token);
    }

    private void showPeople(List<Match> list, int token) {
        if (token != searchToken) return;
        lastPeople = list;
        userAdapter.setItems(list);
        renderMixed();
        updateEmpty();
    }

    private Match matchOf(JSONObject p) {
        String un = str(p, "username");
        String city = str(p, "city");
        StringBuilder sb = new StringBuilder();
        if (!un.isEmpty()) sb.append('@').append(un);
        if (!city.isEmpty()) { if (sb.length() > 0) sb.append(" · "); sb.append(city); }
        return new Match(p.optString("id", ""), nameOf(p), sb.toString());
    }

    // ---- পোস্ট (হ্যাশট্যাগ)

    private static String normTag(String q) {
        String t = q.trim();
        while (t.startsWith("#")) t = t.substring(1);
        return t.toLowerCase(Locale.ROOT);
    }

    private static boolean hasTag(Post p, String tag, boolean exact) {
        return matchIn(p.hashtags, tag, exact) || matchIn(p.text, tag, exact);
    }

    private static boolean matchIn(String s, String tag, boolean exact) {
        if (s == null || s.indexOf('#') < 0) return false;
        Matcher m = HashtagLinker.PATTERN.matcher(s);
        while (m.find()) {
            String t = m.group().substring(1).toLowerCase(Locale.ROOT);
            if (exact ? t.equals(tag) : t.startsWith(tag)) return true;
        }
        return false;
    }

    /** "#" দিয়ে শুরু = হ্যাশট্যাগ; নইলে লেখার মধ্যে খোঁজা। key: "#tag" বা "t:লেখা" */
    private String postKey() {
        String q = currentQuery;
        return q.startsWith("#") ? "#" + normTag(q) : "t:" + textKey(q);
    }

    /** সার্ভার ফিল্টার ভাঙতে পারে এমন চিহ্ন বাদ, ছোট হাতের */
    private static String textKey(String q) {
        String t = q.startsWith("@") ? q.substring(1) : q;
        return t.trim().toLowerCase(Locale.ROOT).replaceAll("[*,()%]", " ").replaceAll("\\s+", " ").trim();
    }

    /** সার্চ বদলালে সার্ভার থেকে পোস্ট আনে; আগে থেকে আনা থাকলে সরাসরি দেখায় */
    private void renderPosts() {
        final String key = postKey();
        final boolean hash = key.startsWith("#");
        final String term = hash ? key.substring(1) : key.substring(2);
        if (term.isEmpty()) { shownPosts = new ArrayList<>(); postAdapter.setItems(new ArrayList<Post>()); renderMixed(); updateEmpty(); return; }
        if (lastPosts != null && key.equals(lastPostsTag)) { showPosts(key); return; }
        if (key.equals(lastPostsTag)) return;          // আনা চলছে
        lastPostsTag = key;
        lastPosts = null;
        updateEmpty();
        final int token = ++postsToken;
        String enc = android.net.Uri.encode(term);
        String path = hash
                ? "/rest/v1/post_cards_g?status=eq.active&or=(hashtags.ilike.*%23" + enc
                    + "*,text.ilike.*%23" + enc + "*)&order=created_at.desc&limit=200"
                : "/rest/v1/post_cards_g?status=eq.active&text=ilike.*" + enc + "*&order=created_at.desc&limit=100";
        SupabaseRest.call("GET", path, null, null, true, r -> {
            if (isFinishing() || isDestroyed() || token != postsToken) return;
            if (!r.ok()) {
                lastPostsTag = null;
                Toast.makeText(this, SupabaseRest.errorText(r), Toast.LENGTH_SHORT).show();
                return;
            }
            List<Post> list = new ArrayList<>();
            for (JSONObject o : rows(r.body)) list.add(Post.from(o, myUid));
            lastPosts = list;
            BirthdayPosts.resolvePosts(list, () -> showPosts(key));
            showPosts(key);
        });
    }

    private void showPosts(String key) {
        final boolean hash = key.startsWith("#");
        final String term = hash ? key.substring(1) : key.substring(2);
        List<Post> out = new ArrayList<>();
        if (lastPosts != null) {
            for (Post p : lastPosts) {
                if (!"active".equals(p.status)) continue;
                if (BirthdayPosts.isWish(p.id)) continue;   // জন্মদিনের শুভেচ্ছা সার্চে নয়
                if (!p.isMine(myUid)) {
                    // দৃশ্যমানতা (public/friends/me) post_cards ভিউ নিজেই ঠিক করে; এখানে শুধু ব্লক বাদ
                    if (p.uid == null || myBlocked.contains(p.uid)) continue;
                    if (!blockedByLoaded || blockedByIds.contains(p.uid)) continue;
                }
                if (hash) { if (!hasTag(p, term, exactTag)) continue; }
                else if (p.text == null || !p.text.toLowerCase(Locale.ROOT).contains(term)) continue;
                out.add(p);
            }
        }
        Collections.sort(out, (x, y) -> Long.compare(y.timestamp, x.timestamp));
        shownPosts = out;
        postAdapter.setItems(out);
        renderMixed();
        updateEmpty();
    }

    private void toggleLike(Post p) {
        if (!Net.check(this)) return;
        if (p.likedByMe) {
            ReactionKit.removeReaction(this, p.id, myUid);
            p.likedByMe = false;
            p.myReaction = null;
            p.likes = Math.max(0, p.likes - 1);
        } else {
            ReactionKit.setReaction(this, p.id, myUid, "like");   // নোটিফিকেশন ReactionKit নিজেই পাঠায়
            Sfx.like();
            p.likedByMe = true;
            p.myReaction = "like";
            p.likes = p.likes + 1;
        }
        postAdapter.notifyDataSetChanged();
    }

    private void updateEmpty() {
        if (tvEmpty == null) return;
        boolean showingPosts = filter == F_POSTS;
        if (!showingPosts && filter != F_PEOPLE) { tvEmpty.setVisibility(View.GONE); return; }   // বাকিগুলোর খালি-অবস্থা listMixed-এ
        boolean empty = showingPosts ? postAdapter.getItemCount() == 0 : userAdapter.getItemCount() == 0;
        boolean loading = !showingPosts && (allProfiles == null || !blockedByLoaded);
        if (showingPosts && lastPosts == null) {
            tvEmpty.setText("Searching…");
            tvEmpty.setVisibility(View.VISIBLE);
            return;
        }
        tvEmpty.setText(loading ? "Searching…"
                : showingPosts ? (currentQuery.startsWith("#") ? "No posts found for this hashtag" : "No posts found")
                : "No people found");
        tvEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------ গ্রুপ খোঁজা + For you

    private static GroupItem groupFrom(JSONObject o) {
        GroupItem g = new GroupItem();
        g.id = str(o, "id");
        g.name = str(o, "name");
        g.category = str(o, "category");
        g.location = str(o, "location");
        g.description = str(o, "description");
        g.visibility = str(o, "visibility");
        g.isPublic = "public".equals(g.visibility);
        return g;
    }

    /** আমার নিজের গ্রুপ (যেকোনো প্রাইভেসি) একবার আনে */
    private void ensureMyGroups(final Runnable done) {
        if (myGroups != null) { done.run(); return; }
        GroupsRepo.load(myUid, (list, err) -> {
            if (isFinishing() || isDestroyed()) return;
            myGroups = list == null ? new ArrayList<GroupItem>() : list;
            myGroupIds.clear();
            for (GroupItem g : myGroups) myGroupIds.add(g.id);
            done.run();
        });
    }

    private static boolean groupMatches(GroupItem g, String term) {
        String hay = ((g.name == null ? "" : g.name) + " " + (g.category == null ? "" : g.category)).toLowerCase(Locale.ROOT);
        for (String w : term.split(" ")) if (!w.isEmpty() && !hay.contains(w)) return false;
        return true;
    }

    private void searchGroups(final String q) {
        final int token = ++groupsToken;
        final String term = textKey(q);
        if (q.startsWith("#") || term.isEmpty()) { groupHits = new ArrayList<>(); renderMixed(); return; }
        groupHits = null;
        renderMixed();
        ensureMyGroups(() -> {
            if (token != groupsToken) return;
            final List<GroupItem> out = new ArrayList<>();
            final Set<String> seen = new HashSet<>();
            for (GroupItem g : myGroups) if (groupMatches(g, term) && seen.add(g.id)) out.add(g);
            String enc = android.net.Uri.encode(term);
            SupabaseRest.call("GET", "/rest/v1/groups?visibility=eq.public&or=(name.ilike.*" + enc
                    + "*,category.ilike.*" + enc + "*)&select=id,name,category,location,description,visibility&limit=30",
                    null, null, true, r -> {
                if (isFinishing() || isDestroyed() || token != groupsToken) return;
                if (r.ok()) for (JSONObject o : rows(r.body)) {
                    GroupItem g = groupFrom(o);
                    if (!g.id.isEmpty() && seen.add(g.id)) out.add(g);
                }
                groupHits = out;
                renderMixed();
            });
        });
    }

    /** "For you": সার্চ ফাঁকা থাকলে নিচে উপর-নিচ করে গ্রুপ সাজেশন (পেজ যোগ হলে এখানেই আসবে) */
    private void buildForYou() {
        listForYou.removeAllViews();
        tvForYouTitle.setVisibility(View.GONE);
        ensureMyGroups(() -> SupabaseRest.call("GET", "/rest/v1/groups?visibility=eq.public"
                + "&select=id,name,category,location,description,visibility&order=created_at.desc&limit=40",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed() || !r.ok()) return;
            List<GroupItem> cands = new ArrayList<>();
            for (JSONObject o : rows(r.body)) {
                GroupItem g = groupFrom(o);
                if (!g.id.isEmpty() && !myGroupIds.contains(g.id)) cands.add(g);
            }
            Collections.shuffle(cands);
            listForYou.removeAllViews();
            for (int i = 0; i < Math.min(6, cands.size()); i++) listForYou.addView(groupRow(cands.get(i), true));
            tvForYouTitle.setVisibility(listForYou.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        }));
    }

    private View groupRow(final GroupItem g, boolean suggestion) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(9), dp(4), dp(9));
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) row.setBackgroundResource(tv.resourceId);

        TextView av = new TextView(this);
        av.setText(g.initial());
        av.setGravity(Gravity.CENTER);
        av.setTextColor(color(R.color.h_nav_active));
        av.setTextSize(20);
        av.setTypeface(null, Typeface.BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xFFE7F3FF);
        av.setBackground(bg);
        row.addView(av, new LinearLayout.LayoutParams(dp(52), dp(52)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.setMarginStart(dp(14));
        TextView name = new TextView(this);
        name.setText(g.name == null || g.name.isEmpty() ? "Group" : g.name);
        name.setTextColor(color(R.color.h_text));
        name.setTextSize(18);
        name.setTypeface(null, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(name);
        StringBuilder sb = new StringBuilder(g.isPublic ? "Public group" : "Private group");
        if (g.category != null && !g.category.isEmpty()) sb.append(" · ").append(g.category);
        if (g.location != null && !g.location.isEmpty()) sb.append(" · ").append(g.location);
        TextView sub = new TextView(this);
        sub.setText(sb.toString());
        sub.setTextColor(color(R.color.h_text_sub));
        sub.setTextSize(14);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(sub);
        row.addView(col, cp);
        row.setOnClickListener(v -> GroupDetailActivity.open(this, g.id));
        return row;
    }

    // ------------------------------------------------------------------ Photos / Shorts (ছবি ও ভিডিও পোস্ট)

    /** ধাপ ১: posts থেকে ছবি/Short পোস্টের id; ধাপ ২: post_cards_g থেকে দৃশ্যমানতা-মেনে পোস্ট (ব্লক রেন্ডারে বাদ) */
    private void searchMedia(final String q) {
        final int token = ++mediaToken;
        final String term = q.startsWith("#") ? normTag(q) : textKey(q);
        if (term.isEmpty()) { mediaHits = new ArrayList<>(); renderMixed(); return; }
        mediaHits = null;
        renderMixed();
        String enc = android.net.Uri.encode(term);
        String cond = q.startsWith("#")
                ? "text=ilike.*%23" + enc + "*"
                : "or=(text.ilike.*" + enc + "*,author_name.ilike.*" + enc + "*)";
        SupabaseRest.call("GET", "/rest/v1/posts?status=eq.active&image_key=not.is.null&" + cond
                + "&select=id,image_key,activity&order=created_at.desc&limit=60", null, null, true, r -> {
            if (isFinishing() || isDestroyed() || token != mediaToken) return;
            if (!r.ok()) { mediaHits = new ArrayList<>(); renderMixed(); return; }
            final Map<String, String[]> info = new HashMap<>();     // id -> {key, isShort}
            final StringBuilder in = new StringBuilder();
            final String shortAct = ProfilePhotoPost.MARK + ShortUploader.SHORT_PHRASE;
            for (JSONObject o : rows(r.body)) {
                String id = str(o, "id"), val = str(o, "image_key");
                if (id.isEmpty() || val.isEmpty()) continue;
                String first = (val.startsWith("#B|") ? val.substring(3) : val).split("\\|")[0];
                if (first.isEmpty()) continue;
                info.put(id, new String[]{first, shortAct.equals(str(o, "activity")) ? "1" : "0"});
                if (in.length() > 0) in.append(',');
                in.append(id);
            }
            if (info.isEmpty()) { mediaHits = new ArrayList<>(); renderMixed(); return; }
            SupabaseRest.call("GET", "/rest/v1/post_cards_g?id=in.(" + in + ")&select=*&order=created_at.desc",
                    null, null, true, r2 -> {
                if (isFinishing() || isDestroyed() || token != mediaToken) return;
                List<MediaHit> out = new ArrayList<>();
                if (r2.ok()) for (JSONObject o : rows(r2.body)) {
                    Post p = Post.from(o, myUid);
                    String[] inf = p == null || p.id == null ? null : info.get(p.id);
                    if (inf == null || !"active".equals(p.status)) continue;
                    if (BirthdayPosts.isWish(p.id)) continue;
                    out.add(new MediaHit(p.id, p.uid, p.name, p.text, inf[0], "1".equals(inf[1])));
                }
                mediaHits = out;
                renderMixed();
            });
        });
    }

    /** ব্লক-তথ্য মেনে ছবি / Short আলাদা করে (ব্লক-তথ্য আসার আগে null = এখনও আসছে) */
    private List<MediaHit> visibleMedia(boolean shorts) {
        if (mediaHits == null || !blockedByLoaded) return null;
        List<MediaHit> out = new ArrayList<>();
        for (MediaHit m : mediaHits) {
            if (m.isShort != shorts) continue;
            boolean mine = myUid != null && myUid.equals(m.uid);
            if (!mine && (m.uid == null || myBlocked.contains(m.uid) || blockedByIds.contains(m.uid))) continue;
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------------ মিশ্র ফলাফল (All / Photos / Shorts / Groups / Pages)

    private void renderMixed() {
        if (listMixed == null || filter == F_PEOPLE || filter == F_POSTS) return;
        listMixed.removeAllViews();
        if (currentQuery.isEmpty()) return;
        switch (filter) {
            case F_PHOTOS: renderGrid(visibleMedia(false), false, Integer.MAX_VALUE, "No photos found"); break;
            case F_SHORTS: {
                List<MediaHit> sh = visibleMedia(true);
                if (sh == null) { note("Searching…"); break; }
                if (sh.isEmpty()) { note("No Shorts found"); break; }
                addShortsRow(sh, Integer.MAX_VALUE);       // অনুভূমিক মেনু
                break;
            }
            case F_GROUPS:
                if (groupHits == null) { note("Searching…"); break; }
                if (groupHits.isEmpty()) note("No groups found");
                for (GroupItem g : groupHits) listMixed.addView(groupRow(g, false));
                break;
            case F_PAGES:
                note("Pages are not available yet. Page search is coming soon.");
                break;
            default: renderAll(); break;
        }
    }

    private void note(String t) {
        TextView n = new TextView(this);
        n.setText(t);
        n.setGravity(Gravity.CENTER);
        n.setTextColor(color(R.color.h_text_sub));
        n.setTextSize(16);
        n.setPadding(dp(8), dp(36), dp(8), dp(36));
        listMixed.addView(n);
    }

    private void sectionHeader(String title, final int seeAllFilter) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, dp(18), 0, dp(4));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(color(R.color.h_text));
        t.setTextSize(19);
        t.setTypeface(null, Typeface.BOLD);
        h.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView all = new TextView(this);
        all.setText("See all");
        all.setTextColor(color(R.color.h_link));
        all.setTextSize(16);
        all.setPadding(dp(8), dp(6), dp(4), dp(6));
        all.setOnClickListener(v -> setFilter(seeAllFilter));
        h.addView(all);
        listMixed.addView(h);
    }

    private void renderAll() {
        final int PREVIEW = 3;
        List<MediaHit> photos = visibleMedia(false), shorts = visibleMedia(true);
        boolean loading = groupHits == null || photos == null || lastPosts == null || allProfiles == null || !blockedByLoaded;
        boolean any = false;

        if (!lastPeople.isEmpty()) {
            any = true;
            sectionHeader("People", F_PEOPLE);
            for (int i = 0; i < Math.min(PREVIEW, lastPeople.size()); i++) listMixed.addView(personRow(lastPeople.get(i)));
        }
        if (photos != null && !photos.isEmpty()) {
            any = true;
            sectionHeader("Photos", F_PHOTOS);
            addGrid(photos, false, 3);
        }
        if (shorts != null && !shorts.isEmpty()) {
            any = true;
            sectionHeader("Shorts", F_SHORTS);
            addShortsRow(shorts, 12);                        // অনুভূমিক মেনু (বামে-ডানে স্ক্রল)
        }
        if (groupHits != null && !groupHits.isEmpty()) {
            any = true;
            sectionHeader("Groups", F_GROUPS);
            for (int i = 0; i < Math.min(PREVIEW, groupHits.size()); i++) listMixed.addView(groupRow(groupHits.get(i), false));
        }
        if (!shownPosts.isEmpty()) {
            any = true;
            sectionHeader("Posts", F_POSTS);
            for (int i = 0; i < Math.min(PREVIEW, shownPosts.size()); i++) listMixed.addView(postRow(shownPosts.get(i)));
        }
        if (!any) note(loading ? "Searching…" : "Nothing found for “" + currentQuery + "”");
    }

    private View personRow(final Match m) {
        View row = getLayoutInflater().inflate(R.layout.item_search_user, listMixed, false);
        ImageView img = row.findViewById(R.id.imgAvatar);
        TextView name = row.findViewById(R.id.tvName), sub = row.findViewById(R.id.tvSub);
        name.setText(m.name);
        sub.setText(m.sub);
        sub.setVisibility(m.sub.isEmpty() ? View.GONE : View.VISIBLE);
        AvatarLoader.load(img, m.uid);
        row.setOnClickListener(v -> openUser(m.uid, m.name));
        return row;
    }

    private View postRow(final Post p) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(4), dp(10), dp(4), dp(10));
        TextView who = new TextView(this);
        who.setText(p.name == null || p.name.isEmpty() ? "Member" : p.name);
        who.setTextColor(color(R.color.h_text));
        who.setTextSize(17);
        who.setTypeface(null, Typeface.BOLD);
        c.addView(who);
        TextView tx = new TextView(this);
        tx.setText(p.text == null ? "" : p.text);
        tx.setTextColor(color(R.color.h_text_sub));
        tx.setTextSize(15);
        tx.setMaxLines(2);
        tx.setEllipsize(android.text.TextUtils.TruncateAt.END);
        c.addView(tx);
        c.setOnClickListener(v -> PostViewActivity.open(this, p.id, false));
        return c;
    }

    private void renderGrid(List<MediaHit> list, boolean shorts, int max, String emptyMsg) {
        if (list == null) { note("Searching…"); return; }
        if (list.isEmpty()) { note(emptyMsg); return; }
        addGrid(list, shorts, max);
    }

    /** ৩ কলামের বর্গ থাম্বনেইল গ্রিড (Photos → পোস্ট খোলে, Shorts → Short ভিউয়ার) */
    private void addGrid(final List<MediaHit> list, final boolean shorts, int max) {
        final int cols = 3, gap = dp(4);
        int side = (getResources().getDisplayMetrics().widthPixels - dp(28) - gap * (cols - 1)) / cols;
        final ArrayList<String> ids = new ArrayList<>();
        for (MediaHit m : list) ids.add(m.id);
        int n = Math.min(max, list.size());
        LinearLayout row = null;
        for (int i = 0; i < n; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rp.topMargin = i == 0 ? dp(6) : gap;
                listMixed.addView(row, rp);
            }
            final int idx = i;
            final MediaHit m = list.get(i);
            FrameLayout cell = new FrameLayout(this);
            GradientDrawable ph = new GradientDrawable();
            ph.setColor(0xFFE4E6EB);
            cell.setBackground(ph);
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(iv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (shorts) {
                TextView play = new TextView(this);
                play.setText("▶");
                play.setTextColor(Color.WHITE);
                play.setTextSize(22);
                play.setShadowLayer(6, 0, 0, Color.BLACK);
                cell.addView(play, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            }
            Media.loadBitmap(m.key, (Bitmap bm) -> { if (bm != null && !isDestroyed()) iv.setImageBitmap(bm); });
            cell.setOnClickListener(v -> {
                if (shorts) ShortViewerActivity.open(this, ids, idx);
                else PostViewActivity.open(this, m.id, false);
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(side, side);
            if (i % cols != 0) cp.setMarginStart(gap);
            row.addView(cell, cp);
        }
    }

    /** Shorts সার্চ ফল: অনুভূমিক স্ক্রল হওয়া লম্বা (৯:১৬) থাম্বনেইল — চাপলে Short ভিউয়ার খোলে */
    private void addShortsRow(final List<MediaHit> list, int max) {
        final ArrayList<String> ids = new ArrayList<>();
        for (MediaHit m : list) ids.add(m.id);
        int n = Math.min(max, list.size());
        int w = Math.round(getResources().getDisplayMetrics().widthPixels * 0.36f);
        int h = Math.round(w * 16f / 9f);

        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < n; i++) {
            final int idx = i;
            final MediaHit m = list.get(i);
            FrameLayout cell = new FrameLayout(this);
            GradientDrawable ph = new GradientDrawable();
            ph.setColor(0xFFE4E6EB);
            ph.setCornerRadius(dp(12));
            cell.setBackground(ph);
            cell.setClipToOutline(true);
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            TextView play = new TextView(this);
            play.setText("▶");
            play.setTextColor(Color.WHITE);
            play.setTextSize(22);
            play.setShadowLayer(6, 0, 0, Color.BLACK);
            cell.addView(play, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            if (m.name != null && !m.name.isEmpty()) {
                TextView nm = new TextView(this);
                nm.setText(m.name);
                nm.setTextColor(Color.WHITE);
                nm.setTextSize(12);
                nm.setTypeface(null, Typeface.BOLD);
                nm.setSingleLine(true);
                nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
                nm.setShadowLayer(6, 0, 0, Color.BLACK);
                nm.setPadding(dp(8), dp(4), dp(8), dp(8));
                cell.addView(nm, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            }
            Media.loadBitmap(m.key, (Bitmap bm) -> { if (bm != null && !isDestroyed()) iv.setImageBitmap(bm); });
            cell.setOnClickListener(v -> ShortViewerActivity.open(this, ids, idx));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(w, h);
            if (i > 0) cp.setMarginStart(dp(8));
            strip.addView(cell, cp);
        }
        hs.addView(strip, new FrameLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(6);
        listMixed.addView(hs, hp);
    }

    // ------------------------------------------------------------------ People you may know

    private void buildSuggestions() {
        rowSuggest.removeAllViews();
        if (allProfiles == null) return;
        List<JSONObject> cands = new ArrayList<>();
        for (JSONObject p : allProfiles) {
            String id = p.optString("id", "");
            if (id.isEmpty() || id.equals(myUid) || myFollowing.contains(id)
                    || myBlocked.contains(id) || blockedByIds.contains(id)) continue;
            cands.add(p);
        }
        Collections.shuffle(cands);
        int n = Math.min(10, cands.size());
        for (int i = 0; i < n; i++) rowSuggest.addView(suggestCard(cands.get(i)));
        int vis = n == 0 ? View.GONE : View.VISIBLE;
        tvSuggestTitle.setVisibility(vis);
        scrollSuggest.setVisibility(vis);
        tvSuggestSeeAll.setVisibility(vis);
    }

    private View suggestCard(final JSONObject p) {
        final String id = p.optString("id", "");
        final String name = nameOf(p);

        // ফেসবুকের মতো কার্ড (Members স্ক্রিনের সাথে একই লেআউট): উপরে বর্গ ছবি, নাম, ছোট লেখা, Follow / Remove
        final View card = getLayoutInflater().inflate(R.layout.item_suggest_card, rowSuggest, false);
        SuggestAdapter.sizeCard(card);
        ImageView img = card.findViewById(R.id.imgPhoto);
        TextView tn = card.findViewById(R.id.tvName);
        final TextView tm = card.findViewById(R.id.tvSub);
        final TextView btn = card.findViewById(R.id.btnFollow);
        View btnRemove = card.findViewById(R.id.btnRemove);

        AvatarLoader.load(img, id, false);
        tn.setText(name);
        tm.setText("Suggested for you");
        styleFollowBtn(btn, myFollowing.contains(id));

        btn.setOnClickListener(v -> toggleFollow(id, btn));
        img.setOnClickListener(v -> openUser(id, name));
        tn.setOnClickListener(v -> openUser(id, name));
        btnRemove.setOnClickListener(v -> {
            rowSuggest.removeView(card);
            if (rowSuggest.getChildCount() == 0) {
                tvSuggestTitle.setVisibility(View.GONE);
                scrollSuggest.setVisibility(View.GONE);
                tvSuggestSeeAll.setVisibility(View.GONE);
            }
        });

        // মিউচুয়াল: আমি যাদের ফলো করি তাদের কতজন ওকে ফলো করে
        SupabaseRest.call("GET", "/rest/v1/follows?followee_id=eq." + id + "&select=follower_id&limit=2000",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed() || !r.ok()) return;
            int mutual = 0;
            for (JSONObject o : rows(r.body)) if (myFollowing.contains(o.optString("follower_id"))) mutual++;
            tm.setText(mutual == 0 ? "Suggested for you"
                    : mutual + (mutual == 1 ? " mutual friend" : " mutual friends"));
        });
        return card;
    }

    private void styleFollowBtn(TextView b, boolean following) {
        SuggestAdapter.styleFollow(b, following);
    }

    private void toggleFollow(final String id, final TextView btn) {
        if (!Net.check(this)) return;
        final boolean was = myFollowing.contains(id);
        if (was) {
            SupabaseRest.call("DELETE", "/rest/v1/follows?follower_id=eq." + myUid + "&followee_id=eq." + id,
                    null, "return=minimal", true, r -> {
                if (!r.ok()) { toastErr(r); return; }
                myFollowing.remove(id);
                SupabaseRest.call("DELETE", "/rest/v1/notifications?user_id=eq." + id
                        + "&actor_id=eq." + myUid + "&type=eq.follow", null, null, true, x -> { });
                styleFollowBtn(btn, false);
            });
        } else {
            try {
                String body = new JSONObject().put("follower_id", myUid).put("followee_id", id).toString();
                SupabaseRest.call("POST", "/rest/v1/follows?on_conflict=follower_id,followee_id", body,
                        "resolution=ignore-duplicates,return=minimal", true, r -> {
                    if (!r.ok()) { toastErr(r); return; }
                    myFollowing.add(id);
                    NotificationHelper.send(id, "follow", null);
                    styleFollowBtn(btn, true);
                });
            } catch (Exception e) {
                Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private void toastErr(SupabaseRest.Resp r) {
        if (isFinishing() || isDestroyed()) return;
        Toast.makeText(this, SupabaseRest.errorText(r), Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------------ Recent (SharedPreferences)

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences("fb_search_" + myUid, MODE_PRIVATE);
    }

    /** প্রতিটি এন্ট্রি: {type "u"|"q", key, label} */
    private List<String[]> readRecent() {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs().getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new String[]{o.getString("t"), o.getString("k"), o.optString("l", "")});
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void writeRecent(List<String[]> list) {
        try {
            JSONArray a = new JSONArray();
            for (String[] e : list) {
                JSONObject o = new JSONObject();
                o.put("t", e[0]); o.put("k", e[1]); o.put("l", e[2]);
                a.put(o);
            }
            prefs().edit().putString("recent", a.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void addRecent(String type, String key, String label) {
        List<String[]> r = readRecent();
        for (int i = r.size() - 1; i >= 0; i--)
            if (r.get(i)[0].equals(type) && r.get(i)[1].equalsIgnoreCase(key)) r.remove(i);
        r.add(0, new String[]{type, key, label});
        while (r.size() > 30) r.remove(r.size() - 1);
        writeRecent(r);
    }

    private void saveRecentUser(String uid, String name) { addRecent("u", uid, name); }

    private void saveRecentQuery(String q) { if (!q.trim().isEmpty()) addRecent("q", q.trim(), q.trim()); }

    private void renderRecent() {
        if (listRecent == null) return;
        listRecent.removeAllViews();
        final List<String[]> r = readRecent();
        tvNoRecent.setVisibility(r.isEmpty() ? View.VISIBLE : View.GONE);
        btnSeeAll.setVisibility(r.size() > RECENT_SHOWN ? View.VISIBLE : View.GONE);
        btnSeeAll.setText(showAllRecent ? "Show less" : "See all");
        int limit = showAllRecent ? r.size() : Math.min(RECENT_SHOWN, r.size());
        for (int i = 0; i < limit; i++) listRecent.addView(recentRow(r.get(i)));
    }

    private View recentRow(final String[] e) {
        View row = getLayoutInflater().inflate(R.layout.item_search_user, listRecent, false);
        ImageView img = row.findViewById(R.id.imgAvatar);
        TextView name = row.findViewById(R.id.tvName);
        View more = row.findViewById(R.id.btnMore);
        name.setText(e[2]);
        if ("u".equals(e[0])) {
            AvatarLoader.load(img, e[1]);
            row.setOnClickListener(v -> openUser(e[1], e[2]));
        } else {
            img.setImageResource(R.drawable.ic_h_search);
            img.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            img.setPadding(dp(12), dp(12), dp(12), dp(12));
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(0xFFF0F2F5);
            img.setBackground(g);
            row.setOnClickListener(v -> runQuery(e[1]));
        }
        more.setVisibility(View.VISIBLE);
        more.setOnClickListener(v -> {
            PopupMenu pm = new PopupMenu(this, v);
            pm.getMenu().add("Remove from recent");
            pm.setOnMenuItemClickListener(item -> {
                List<String[]> all = readRecent();
                for (int i = all.size() - 1; i >= 0; i--)
                    if (all.get(i)[0].equals(e[0]) && all.get(i)[1].equals(e[1])) all.remove(i);
                writeRecent(all);
                renderRecent();
                return true;
            });
            pm.show();
        });
        return row;
    }

    // ------------------------------------------------------------------ ছোট সাহায্যকারী

    private void openUser(String uid, String name) {
        saveRecentUser(uid, name);
        ProfileActivity.open(this, uid, name);
    }

    private static String str(JSONObject p, String k) {
        if (p == null || p.isNull(k)) return "";
        return p.optString(k, "").trim();
    }

    private static String nameOf(JSONObject p) {
        String n = str(p, "name");
        return n.isEmpty() ? "Member" : n;
    }

    private int color(int res) { return ContextCompat.getColor(this, res); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(etSearch.getWindowToken(), 0);
    }

    // ------------------------------------------------------------------ People রেজাল্টের অ্যাডাপ্টার

    private class UserAdapter extends RecyclerView.Adapter<UserAdapter.VH> {
        private final List<Match> items = new ArrayList<>();

        void setItems(List<Match> l) { items.clear(); items.addAll(l); notifyDataSetChanged(); }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(getLayoutInflater().inflate(R.layout.item_search_user, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            final Match m = items.get(position);
            h.name.setText(m.name);
            h.sub.setText(m.sub);
            h.sub.setVisibility(m.sub.isEmpty() ? View.GONE : View.VISIBLE);
            h.more.setVisibility(View.GONE);
            AvatarLoader.load(h.avatar, m.uid);
            h.itemView.setOnClickListener(v -> openUser(m.uid, m.name));
        }

        @Override public int getItemCount() { return items.size(); }

        class VH extends RecyclerView.ViewHolder {
            final ImageView avatar;
            final TextView name, sub, more;
            VH(@NonNull View v) {
                super(v);
                avatar = v.findViewById(R.id.imgAvatar);
                name = v.findViewById(R.id.tvName);
                sub = v.findViewById(R.id.tvSub);
                more = v.findViewById(R.id.btnMore);
            }
        }
    }
}

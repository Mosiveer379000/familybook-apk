package com.familybook.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class HomeActivity extends BaseActivity implements PostOps.Refreshable {

    private String myUid;
    private PostAdapter adapter;
    private int navAccum = 0;
    private boolean navShown = true;
    private android.animation.ValueAnimator navAnim;

    private void setNavShown(boolean show) {
        final View nav = findViewById(R.id.bottomNav);
        if (nav == null || navShown == show) return;
        navShown = show;
        if (navAnim != null) navAnim.cancel();
        final ViewGroup.LayoutParams lp = nav.getLayoutParams();
        int full = Math.round(54 * getResources().getDisplayMetrics().density);
        navAnim = android.animation.ValueAnimator.ofInt(lp.height, show ? full : 0);
        navAnim.setDuration(180);
        navAnim.addUpdateListener(a -> { lp.height = (int) a.getAnimatedValue(); nav.setLayoutParams(lp); });
        navAnim.start();
    }
    private PullRefreshLayout swipe;
    private String myName = "Mahmood";

    // মেসেঞ্জার আইকনের ওপর Family Chat-এর না-পড়া মেসেজের লাল ডট
    private ChatBadge chatBadge;

    // ClayStore আইকনের ওপর আপডেট সংখ্যার লাল ডট (1, 2 ... 9+)
    private TextView shopBadge;
    private TextView shortsCountBadge;
    private long shortsCountAt = 0;

    // ইন্টারনেট ব্যানার
    private TextView banner;
    private boolean offlineShown = false;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable showOffline = () -> {
        offlineShown = true;
        banner.setBackgroundColor(0xFF424242);
        banner.setText("No internet connection");
        banner.setVisibility(View.VISIBLE);
    };
    private final Runnable hideBanner = () -> banner.setVisibility(View.GONE);

    // নিউজ ফিডের উপাদান
    private List<Post> loaded = null;               // সার্ভার থেকে আনা সব active পোস্ট
    private final Set<String> hiddenIds = new HashSet<>();
    private final Set<String> friendIds = new HashSet<>();
    private final Set<String> blockedIds = new HashSet<>();   // ব্লক করা / আমাকে ব্লক করা ইউজার — এদের পোস্ট ফিডে নেই
    private final java.util.Map<String, String> groupOwner = new java.util.HashMap<>();   // group id -> owner uid
    private final Set<String> followingIds = new HashSet<>();
    private boolean firstResume = true;

    // ফিড লোড না হলে দেখানো অবস্থা: ১ = Something went wrong (Try again), ২ = No internet (Refresh)
    private LinearLayout feedState, feedErrGroup, feedOffGroup;
    private boolean needsRefresh = false;           // লোড ব্যর্থ/অফলাইন ছিল — নেট এলে নিজে রিফ্রেশ

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Supabase-এ email confirm না হলে session-ই তৈরি হয় না, তাই session থাকা মানেই verified
        if (!SupabaseRest.isLoggedIn() || SupabaseRest.uid() == null) {
            SupabaseRest.clearSession();
            goLogin();
            return;
        }
        myUid = SupabaseRest.uid();

        setContentView(R.layout.activity_home);
        PostOps.sessionHidden.clear();   // নতুন করে খুললে আগের Hide-কার্ড আর থাকবে না
        MediaPrefs.refresh(this, null);  // Settings > Media (Supabase) ফোনে সিঙ্ক
        AccountPhoto.refresh(this);      // লগইন পেজের "সেভ করা অ্যাকাউন্ট" কার্ডের জন্য নাম ও ছবি ফোনে রাখে
        applyHomeTheme();

        // নোটিফিকেশন বেল (এখন নিচের বারে, Dashboard-এর জায়গায়)
        bindBell(findViewById(R.id.navNotif), findViewById(R.id.navBadge));

        Sfx.init(this);

        // নিজের প্রোফাইল ছবি ("What's on your mind?" এর পাশে)
        ImageView myAvatar = findViewById(R.id.imgMyAvatar);
        AvatarLoader.load(myAvatar, myUid);
        myAvatar.setOnClickListener(v -> ProfileActivity.open(this, myUid, myName));
        loadMemoryCardBg();   // "Add memory" কার্ডের পেছনে নিজের ছবি
        SearchActivity.syncEmailIndex(); // Email দিয়ে খোঁজার ইনডেক্স ঠিক রাখে

        // নিজের নাম লোড
        PostOps.loadMyName(myUid, n -> myName = n);

        RecyclerView rv = findViewById(R.id.rvPosts);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new PostAdapter(new PostAdapter.Actions() {
            @Override public void onLike(Post p) { toggleLike(p); }
            @Override public void onHide(Post p) {
                if (Net.check(HomeActivity.this)) PostOps.hide(HomeActivity.this, myUid, p.id);
            }
            @Override public void onMenu(Post p, View anchor) {
                PostOps.showMenu(HomeActivity.this, myUid, p, anchor, true);
            }
            @Override public void onComments(Post p) {
                startActivity(new Intent(HomeActivity.this, CommentsActivity.class)
                        .putExtra("postId", p.id));
            }
        }, true, true); // (Hide বাটন দেখাবে, ফেসবুক-স্টাইল কার্ড)
        rv.setAdapter(adapter);

        // স্ক্রলে স্টোরি/পোস্ট-বক্স/গ্যালারি আইকন ফিডের সাথে উপরে উঠে যাবে; শুধু উপরের হেডার ফিক্স থাকবে।
        // উপরে ফিরে এলে ওগুলো আবার ধীরে ধীরে নেমে আসবে।
        final View topSection = findViewById(R.id.homeTopSection);
        final Runnable syncTop = () -> {
            int topH = topSection.getHeight();
            if (topH <= 0) return;
            if (rv.getPaddingTop() != topH) rv.setPadding(rv.getPaddingLeft(), topH, rv.getPaddingRight(), rv.getPaddingBottom());
            RecyclerView.LayoutManager lm = rv.getLayoutManager();
            View first = (lm instanceof LinearLayoutManager) ? lm.findViewByPosition(0) : null;
            float ty = (first != null) ? Math.min(0f, first.getTop() - topH) : -topH;
            topSection.setTranslationY(Math.max(-topH, ty));
        };
        topSection.addOnLayoutChangeListener((tv, tl, tt, tr, tb, tol, tot, tor, tob) -> {
            if (tb - tt != tob - tot) topSection.post(syncTop);
        });
        rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView recv, int dx, int dy) {
                syncTop.run();
                // নিচে স্ক্রলে নেভিগেশন বার হাইড, উপরে স্ক্রলে আবার দেখায়
                navAccum = (dy > 0) == (navAccum > 0) ? navAccum + dy : dy;
                float th = 12 * getResources().getDisplayMetrics().density;
                if (navAccum > th) setNavShown(false);
                else if (navAccum < -th || !recv.canScrollVertically(-1)) setNavShown(true);
            }
        });
        rv.addOnLayoutChangeListener((tv, tl, tt, tr, tb, tol, tot, tor, tob) -> syncTop.run());
        rv.getAdapter().registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override public void onChanged() { rv.post(syncTop); }
            @Override public void onItemRangeInserted(int s, int c) { rv.post(syncTop); }
            @Override public void onItemRangeRemoved(int s, int c) { rv.post(syncTop); }
        });

        PostOps.cleanup(myUid);

        // উপর থেকে টেনে নিচে নামালে রিফ্রেশ
        swipe = findViewById(R.id.swipeRefresh);
        swipe.setColorSchemeColors(androidx.core.content.ContextCompat.getColor(this, R.color.h_logo));
        swipe.setOnRefreshListener(this::pullRefresh);

        // ইন্টারনেট নেই/এলো — উপরে ছোট হিন্ট
        setupBanner();
        setupPostBanner();
        setupShortBanner();
        setupFeedState();
        Net.setCallback(this::onNet);
        onNet(Net.isOnline());

        // নেভিগেশন (নিচের বার): Home · Shorts · ClayStore · Notification · Profile
        findViewById(R.id.navHome).setOnClickListener(v -> rv.smoothScrollToPosition(0));
        findViewById(R.id.navGallery).setOnClickListener(v ->
                ShortViewerActivity.openFeed(this));   // Shorts আইকন → Shorts ভিডিও ফিড
        shortsCountBadge = findViewById(R.id.navShortsDot);   // আমার আপলোড করা Short-এর সংখ্যা
        // আগের Marketplace/Shop আইকন এখন ClayStore: চাপলে সরাসরি ClayStore (HTML WebView) খোলে
        shopBadge = findViewById(R.id.navShopBadge);
        findViewById(R.id.navShopWrap).setOnClickListener(v ->
                startActivity(new Intent(this, ClayStoreActivity.class)));
        // Clay Store · Members · Groups · Birthday · Profile (কাস্টমাইজেবল, বারে সর্বোচ্চ ২টা): লং-প্রেসে Unpin / Hide / Customize
        TabBarKit.bind(this, findViewById(R.id.navShopWrap), findViewById(R.id.navMembersWrap),
                findViewById(R.id.navGroupsWrap), findViewById(R.id.navBirthdayWrap), findViewById(R.id.navProfileTabWrap),
                findViewById(R.id.navMembersDot), findViewById(R.id.navGroupsDot), findViewById(R.id.navBirthdayDot));
        // Profile আইকনে চাপলে সরাসরি প্রোফাইল নয়, আগে Menu (TreedotActivity) খুলবে
        findViewById(R.id.navProfile).setOnClickListener(v ->
                startActivity(new Intent(this, TreedotActivity.class)));
        ImageView navAvatar = findViewById(R.id.imgNavAvatar);
        AvatarLoader.load(navAvatar, myUid);

        // হেডার: + / সার্চ / মেসেঞ্জার  (LogOut এখন Profile আইকন > Menu > LogOut)
        findViewById(R.id.btnAddPost).setOnClickListener(v -> showPlusMenu(v));
        findViewById(R.id.btnSearch).setOnClickListener(v ->
                startActivity(new Intent(this, SearchActivity.class)));
        findViewById(R.id.btnMessenger).setOnClickListener(v -> openFamilyChat());
        // মেসেঞ্জার আইকনের ওপর ডানে-ওপরে লাল ডট (Family Chat-এ এখন যে অ্যাকাউন্ট লগইন, তার না-পড়া মেসেজ)
        chatBadge = ChatBadge.attach(this, findViewById(R.id.btnMessenger));
        // ছবির বাটন: সরাসরি গ্যালারি খুলে ছবি-সহ পোস্ট
        findViewById(R.id.btnPostImage).setOnClickListener(v -> showPostDialog(true));
        findViewById(R.id.tvWhatsOnMind).setOnClickListener(v -> showPostDialog(false));
        findViewById(R.id.cardCreateMemory).setOnClickListener(v -> MemoryRow.openCreate(this));

        loadCache();   // আগের ফিড সাথে সাথে (নেট না থাকলেও) দেখাই
        loadSets();
        loadPosts();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (myUid == null) return;
        if (chatBadge != null) chatBadge.start();   // Chat থেকে ফিরলেই সংখ্যা নতুন করে পড়ে
        // ClayStore আপডেট: ফিরে এলেই ফোনের ইনস্টল ভার্সনের সাথে নতুন করে মেলায় (আপডেট হলে ডট চলে যায়)
        UpdateChecker.setStoreListener(this::onStoreUpdates);
        UpdateChecker.refresh(getApplicationContext());
        MemoryRow.load(this, (android.widget.LinearLayout) findViewById(R.id.memRow));   // Memory সারি (২৪ ঘণ্টার)
        MemoryRow.bind(this, (android.widget.LinearLayout) findViewById(R.id.memRow));     // "Sharing…" কার্ড + রিং
        loadMemoryCardBg();   // MemoryRow সারি নতুন করে সাজালেও ছবি আবার বসে
        PostQueue.setListener(this::syncPostBanner);
        syncPostBanner();
        ShortUploader.addListener(shortListener);
        syncShortBanner();
        loadShortsCount(true);
        if (adapter != null) findViewById(R.id.rvPosts).postDelayed(adapter::autoplayNow, 400);   // ভিউয়ার থেকে ফিরে অটো-প্লে
        // Firebase-এর মতো লাইভ আপডেট নেই, তাই অন্য পেজ থেকে ফিরলে নতুন করে আনি
        if (firstResume) {
            firstResume = false;
            return;
        }
        refreshPosts();
    }

    /** ClayStore আপডেট সংখ্যা: আইকনে ডট + অ্যাপ খোলার সময় ছোট পপআপ (একই আপডেটের জন্য একবার) */
    private void onStoreUpdates(int count, List<String> names) {
        if (shopBadge == null || isFinishing() || isDestroyed()) return;
        if (count <= 0) {
            shopBadge.setVisibility(View.GONE);
            return;
        }
        shopBadge.setText(count > 9 ? "9+" : String.valueOf(count));
        // Settings > Tab bar > Manage notification dots-এ Clay Store ডট বন্ধ থাকলে ডট দেখায় না
        shopBadge.setVisibility(TabBarPrefs.dotOn(this, TabBarPrefs.CLAY) ? View.VISIBLE : View.GONE);
        if (!UpdateChecker.popupNeeded(names)) return;
        UpdateChecker.popupShown(names);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(count == 1 ? "1 update available" : count + " updates available")
                .setMessage(android.text.TextUtils.join("\n", names))
                .setPositiveButton("Update now", (d, w) ->
                        startActivity(new Intent(this, ClayStoreActivity.class)))
                .setNegativeButton("Later", null)
                .show();
    }

    /** "Add memory" কার্ডের পেছনে লগইন করা ইউজারের নিজের প্রোফাইল ছবি (চৌকো, পুরো কার্ড জুড়ে) */
    private void loadMemoryCardBg() {
        if (myUid == null) return;
        ImageView memBg = findViewById(R.id.ivMyProfileBg);
        if (memBg == null) return;   // MemoryRow কার্ডটি সরিয়ে ফেললে এড়িয়ে যায়
        AvatarLoader.load(memBg, myUid, false);   // false = গোল নয়
    }

    /** PostOps.Refreshable — পোস্ট বদলালে (hide/delete/archive...) নিজে থেকে ডাকা হয় */
    @Override
    public void refreshPosts() {
        if (myUid == null) return;
        loadSets();
        loadPosts();
    }

    // ---------- সার্ভার থেকে ডাটা আনা ----------

    /** আমার hidden পোস্ট, বন্ধু ও যাদের ফলো করি তাদের তালিকা */
    private void loadSets() {
        if (!Net.isOnline()) return;   // অফলাইনে ক্যাশের তালিকাই চলবে
        SupabaseRest.call("GET",
                "/rest/v1/hidden_posts?user_id=eq." + myUid + "&select=post_id",
                null, null, true, r -> {
            if (!r.ok()) return;
            FeedCache.put(getApplicationContext(), myUid, "hidden", r.body);
            fillSet(r.body, "post_id", hiddenIds);
            render();
        });
        BlockManager.loadRelated(myUid, new BlockManager.Result<Set<String>>() {
            @Override public void onSuccess(Set<String> ids) {
                if (isFinishing() || isDestroyed()) return;
                blockedIds.clear();
                blockedIds.addAll(ids);
                render();
            }
            @Override public void onError(String message) { }
        });
        SupabaseRest.call("GET",
                "/rest/v1/friendships?user_id=eq." + myUid + "&select=friend_id",
                null, null, true, r -> {
            if (!r.ok()) return;
            FeedCache.put(getApplicationContext(), myUid, "friends", r.body);
            fillSet(r.body, "friend_id", friendIds);
            render();
        });
        PostVisibility.loadLocked(this::render);   // Lock করা প্রোফাইলের পোস্ট (ফলো না করলে) ফিডে নেই
        SupabaseRest.call("GET",
                "/rest/v1/follows?follower_id=eq." + myUid + "&select=followee_id",
                null, null, true, r -> {
            if (!r.ok()) return;
            FeedCache.put(getApplicationContext(), myUid, "follows", r.body);
            fillSet(r.body, "followee_id", followingIds);
            render();
            rebuildMemories();
        });
    }

    private void loadPosts() {
        if (!Net.isOnline()) {            // নেট নেই: ক্যাশের পোস্টই থাকবে; কিছুই না থাকলে "No internet"
            swipe.setRefreshing(false);
            needsRefresh = true;
            if (adapter.getItemCount() == 0) showFeedState(2);
            return;
        }
        SupabaseRest.call("GET",
                "/rest/v1/post_cards_g?status=eq.active&order=created_at.desc&limit=200",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            swipe.setRefreshing(false);
            if (r.code == 401) {
                // refresh token সত্যিই অচল হলে SupabaseRest নিজেই সেশন মুছে ফেলে।
                // নেটওয়ার্ক/সাময়িক সমস্যায় লগআউট করা যাবে না।
                if (!SupabaseRest.isLoggedIn()) { goLogin(); return; }
                needsRefresh = true;
                feedLoadFailed(r.code);
                return;
            }
            if (!r.ok()) {
                needsRefresh = true;
                feedLoadFailed(r.code);
                return;
            }
            try {
                JSONArray a = new JSONArray(r.body);
                List<Post> out = new ArrayList<>();
                for (int i = 0; i < a.length(); i++) {
                    out.add(Post.from(a.getJSONObject(i), myUid));
                }
                loaded = out;
                BirthdayPosts.resolvePosts(out, () -> { if (!isFinishing() && !isDestroyed()) render(); });
                needsRefresh = false;
                hideFeedState();
                FeedCache.put(getApplicationContext(), myUid, "posts", r.body);
                render();
                loadFriendsGroupOwners(out);
                GroupJoin.load(this::render);
                // Feeling / Activity আলাদা করে এনে কার্ডে দেখানো
                PostExtras.load(() -> {
                    if (!isFinishing() && !isDestroyed()) adapter.notifyDataSetChanged();
                });
            } catch (Exception e) {
                Toast.makeText(this, "Could not load post", Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Friends-প্রাইভেসির গ্রুপগুলোর নির্মাতা কে — ফিডে দেখানো হবে কি না ঠিক করতে */
    private void loadFriendsGroupOwners(List<Post> posts) {
        Set<String> need = new HashSet<>();
        for (Post p : posts) {
            if (p.isGroupPost() && "friends".equals(p.groupVisibility) && !groupOwner.containsKey(p.groupId)) {
                need.add(p.groupId);
            }
        }
        if (need.isEmpty()) return;
        SupabaseRest.call("GET", "/rest/v1/groups?id=in.(" + android.text.TextUtils.join(",", need)
                + ")&select=id,owner_id&limit=300", null, null, true, r -> {
            if (!r.ok() || isFinishing() || isDestroyed()) return;
            try {
                JSONArray a = new JSONArray(r.body);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject o = a.getJSONObject(i);
                    groupOwner.put(o.optString("id", ""), o.optString("owner_id", ""));
                }
            } catch (Exception ignored) { }
            render();
        });
    }

    private static void fillSet(String body, String field, Set<String> target) {
        target.clear();
        try {
            JSONArray a = new JSONArray(body);
            for (int i = 0; i < a.length(); i++) {
                String v = a.getJSONObject(i).optString(field, "");
                if (!v.isEmpty()) target.add(v);
            }
        } catch (Exception ignored) { }
    }

    /** ফিডে কোন পোস্ট দেখানো হবে তা ঠিক করে: active + ফলো + প্রাইভেসি মিললে */
    private void render() {
        if (loaded == null) return;
        List<Post> list = new ArrayList<>();
        for (Post p : loaded) {
            if (!"active".equals(p.status)) continue; // আর্কাইভ/ট্রাশ ফিডে আসবে না
            if (BirthdayPosts.isWish(p.id)) continue;  // জন্মদিনের শুভেচ্ছা শুধু প্রোফাইলের "Birthday Wishes" সেকশনে
            if (!p.isMine(myUid) && p.uid != null && blockedIds.contains(p.uid)) continue;   // ব্লক করা ইউজারের পোস্ট দেখাই না
            if (p.isGroupPost()) {
                // নিউজ ফিডে: Public গ্রুপের পোস্ট সবসময়। Friends গ্রুপ: আমি সদস্য, বা নির্মাতা আমার বন্ধু
                // বা আমি তাকে ফলো করি। Secret (Group members only): শুধু সদস্য হলে।
                boolean member = "active".equals(GroupJoin.status(p.groupId));
                boolean showIt;
                if (p.isMine(myUid) || "public".equals(p.groupVisibility)) {
                    showIt = true;
                } else if ("friends".equals(p.groupVisibility)) {
                    String owner = groupOwner.get(p.groupId);
                    showIt = member || (owner != null
                            && (friendIds.contains(owner) || followingIds.contains(owner)));
                } else {
                    showIt = member;
                }
                if (!showIt) continue;
                p.hiddenByMe = !p.isMine(myUid) && hiddenIds.contains(p.id);
                if (p.hiddenByMe && !PostOps.sessionHidden.contains(p.id)) continue;   // রিফ্রেশের পর Hide করা পোস্ট ফিডে নেই
                list.add(p);
                continue;
            }
            if (!p.isMine(myUid)) {
                // ফলো না করলেও দেখাই। বাদ: Only me · Lock করা প্রোফাইল (ফলো না করলে) (প্রাইভেট গ্রুপ উপরে আলাদা)
                if (!PostVisibility.postShown(p)) continue;
                if (!PostVisibility.ownerAllowed(p.uid, followingIds.contains(p.uid))) continue;
            }
            p.hiddenByMe = !p.isMine(myUid) && hiddenIds.contains(p.id);
            if (p.hiddenByMe && !PostOps.sessionHidden.contains(p.id)) continue;   // রিফ্রেশের পর Hide করা পোস্ট ফিডে নেই
            list.add(p);
        }
        // নতুন পোস্ট সবার উপরে
        Collections.sort(list, (x, y) -> Long.compare(y.timestamp, x.timestamp));
        adapter.setItems(list);
    }

    /** টেনে রিফ্রেশ: সার্ভার থেকে নতুন করে পোস্ট আনে */
    private void pullRefresh() {
        if (!Net.isOnline()) {
            swipe.setRefreshing(false);
            Toast.makeText(this, "No internet connection", Toast.LENGTH_SHORT).show();
            return;
        }
        Sfx.refresh();
        PostOps.sessionHidden.clear();   // রিফ্রেশ দিলে "Post Hidden" কার্ড ফিড থেকে চলে যাবে
        MemoryRow.load(this, (android.widget.LinearLayout) findViewById(R.id.memRow));
        loadMemoryCardBg();
        refreshPosts();
    }

    // ---------- + মেনু ----------

    /**
     * + বাটনের মেনু (Facebook-এর মত): সাদা গোল-কোণা কার্ড, বাম দিকে আইকন, ডানে লেখা, সারির মাঝে হালকা দাগ।
     * অপশন: Post / Photo / Short / GIF — + বাটনের ঠিক নিচে, মাঝ বরাবর।
     * আইকন সরাসরি res/drawable থেকে: ic_h_postnew, ic_gallery, ic_shorts_logo, ic_plus_gif (GIF-এর আর কোনো আইকন ড্রয়েবলে নেই)
     */
    private void showPlusMenu(View anchor) {
        int bgc = androidx.core.content.ContextCompat.getColor(this, R.color.h_bg);
        int txt = androidx.core.content.ContextCompat.getColor(this, R.color.h_text);
        int line = isNight() ? 0xFF3E4042 : 0xFFD8DADF;

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        // চওড়া: লেখার মাপ অনুযায়ী, অতিরিক্ত ফাঁকা নয় (কমপক্ষে ১৫৫dp)
        col.setMinimumWidth(dp(155));
        col.setPadding(0, dp(6), 0, dp(6));

        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(bgc);
        bg.setCornerRadius(dp(22));

        // উচ্চতা: মেনুর নিচটা ঠিক প্রথম Short/Memory কার্ডের অর্ধেকে (মাঝ বরাবর) গিয়ে পড়ে।
        // কার্ড স্ক্রিনে না থাকলে (স্ক্রল করা) আগের মাপ (৬২dp সারি)।
        int rowH = dp(62);
        try {
            int[] ap = new int[2];
            anchor.getLocationOnScreen(ap);
            int anchorBottom = ap[1] + anchor.getHeight();
            View card = findViewById(R.id.cardCreateMemory);
            if (card != null && card.getHeight() > 0 && card.isShown()) {
                int[] cp = new int[2];
                card.getLocationOnScreen(cp);
                int target = cp[1] + card.getHeight() / 2;
                int avail = target - anchorBottom - dp(2) - dp(12) - 3 * Math.max(1, dp(1) / 2);
                if (avail > 0) rowH = Math.max(dp(52), Math.min(dp(90), avail / 4));
            }
        } catch (Exception ignored) { }

        final android.widget.PopupWindow pw = new android.widget.PopupWindow(col,
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(bg);
        pw.setElevation(dp(8));

        col.addView(plusRow(R.drawable.ic_h_postnew, "Post", txt, rowH, () -> {
            pw.dismiss();
            showPostDialog(false);
        }));
        col.addView(plusLine(line));
        col.addView(plusRow(R.drawable.ic_gallery, "Photo", txt, rowH, () -> {
            pw.dismiss();
            showPostDialog(true);
        }));
        col.addView(plusLine(line));
        col.addView(plusRow(R.drawable.ic_shorts_logo, "Short", txt, rowH, () -> {
            pw.dismiss();
            ShortUploader.openCreate(HomeActivity.this);
        }));
        col.addView(plusLine(line));
        col.addView(plusRow(R.drawable.ic_plus_gif, "GIF", txt, rowH, () -> {
            pw.dismiss();
            startActivity(new Intent(HomeActivity.this, NewPostActivity.class)
                    .putExtra("name", myName)
                    .putExtra("openGif", true));
        }));

        // + বাটনের ঠিক নিচে, বাটনের মাঝ বরাবর (মেনুর মাঝ = বাটনের মাঝ)
        col.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int xoff = (anchor.getWidth() - col.getMeasuredWidth()) / 2;
        pw.showAsDropDown(anchor, xoff, dp(2));
    }

    private View plusLine(int color) {
        View v = new View(this);
        v.setBackgroundColor(color);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));
        return v;
    }

    private View plusRow(int iconRes, String label, int txt, int rowH, final Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), 0, dp(22), 0);

        ImageView ic = new ImageView(this);
        ic.setImageResource(iconRes);
        ic.setColorFilter(txt);   // লাইটে কালো, ডার্কে সাদা
        ic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        row.addView(ic, new LinearLayout.LayoutParams(dp(28), dp(28)));

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(txt);
        t.setTextSize(19);
        t.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.setMarginStart(dp(18));
        row.addView(t, tp);

        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH));
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private boolean isNight() {
        return (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private int themeColor(int resId) {
        return androidx.core.content.ContextCompat.getColor(this, resId);
    }

    /** ডার্ক/লাইট/সিস্টেম মোডে উইন্ডো, স্ট্যাটাস বার ও নেভিগেশন-বারের রং মেলায় (মোড বদলালে অ্যাক্টিভিটি নিজেই নতুন করে সাজে) */
    private void applyHomeTheme() {
        int bg = androidx.core.content.ContextCompat.getColor(this, R.color.h_bg);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bg));
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        try {
            androidx.core.view.WindowInsetsControllerCompat c = androidx.core.view.WindowCompat
                    .getInsetsController(getWindow(), getWindow().getDecorView());
            if (c != null) {
                c.setAppearanceLightStatusBars(!isNight());
                c.setAppearanceLightNavigationBars(!isNight());
            }
        } catch (Exception ignored) { }
    }

    // ---------- Memory সারি ----------

    /** Memory সারি নতুন করে আনে (MemoryRow.java) */
    private void rebuildMemories() {
        // আগে এখানে ফলো করা মানুষদের প্রোফাইল-কার্ড বসত; এখন আসল Memory (২৪ ঘণ্টার) কার্ড বসে — MemoryRow
        final LinearLayout row = findViewById(R.id.memRow);
        if (row == null) return;
        MemoryRow.load(this, row);
        loadMemoryCardBg();
    }

    private View memoryCard(final String uid) {
        FrameLayout card = new FrameLayout(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(104), dp(175));
        lp.setMarginEnd(dp(8));
        card.setLayoutParams(lp);
        card.setBackgroundResource(R.drawable.bg_h_mem_card);
        card.setClipToOutline(true);
        card.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });

        // বড় ছবি: জেন্ডার অনুযায়ী ডিফল্ট (আসল ছবি R2 যুক্ত হলে AvatarLoader-এ আসবে)
        final ImageView photo = new ImageView(this);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setTag(uid);
        card.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        AvatarLoader.load(photo, uid, false);

        // ছোট রিং-অ্যাভাটার (ওপরে বামে)
        ImageView small = new ImageView(this);
        small.setBackgroundResource(R.drawable.bg_h_ring);
        small.setPadding(dp(2), dp(2), dp(2), dp(2));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(32), dp(32));
        sp.setMargins(dp(6), dp(6), 0, 0);
        card.addView(small, sp);
        AvatarLoader.load(small, uid);

        // নাম (নিচে)
        final TextView name = new TextView(this);
        name.setTextColor(Color.WHITE);
        name.setTextSize(12);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setSingleLine(true);
        name.setShadowLayer(4f, 0, 1f, 0xFF000000);
        name.setPadding(dp(6), 0, dp(6), dp(6));
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        card.addView(name, np);
        PostOps.loadMyName(uid, n -> name.setText(n));   // profiles.name পড়ে

        card.setOnClickListener(v -> ProfileActivity.open(this, uid, null));
        return card;
    }

    // ---------- পোস্ট কাজ ----------

    /** photo = true হলে নতুন-পোস্ট স্ক্রিন খুলেই গ্যালারি খোলে */
    private void showPostDialog(boolean photo) {
        // অফলাইনেও খোলে — Post চাপলে Draft হিসেবে জমা থাকে, নেট এলে নিজে আপলোড হয়
        startActivity(new Intent(this, NewPostActivity.class)
                .putExtra("name", myName)
                .putExtra("pickPhoto", photo));
    }

    private void toggleLike(Post p) {
        if (!Net.check(this)) return;
        if (p.likedByMe) {
            ReactionKit.removeReaction(this, p.id, myUid);
            p.likedByMe = false;
            p.myReaction = null;
            p.likes = Math.max(0, p.likes - 1);
        } else {
            ReactionKit.setReaction(this, p.id, myUid, "like");
            Sfx.like();
            NotificationHelper.send(p.uid, "like", p.id);
            p.likedByMe = true;
            p.myReaction = "like";
            p.likes = p.likes + 1;
        }
        adapter.notifyDataSetChanged();   // সার্ভারের উত্তরের জন্য না থেকে সাথে সাথে দেখাই
    }

    // ---------- "Posting… Keep FamilyBook open." বার ----------
    private LinearLayout postBanner;
    private ImageView pbThumb;
    private TextView pbTitle, pbSub, pbClose;
    private RingProgressView pbSpin;
    private TextView pbWait;
    private boolean postWasActive = false;

    private void setupPostBanner() {
        float d = getResources().getDisplayMetrics().density;
        postBanner = new LinearLayout(this);
        postBanner.setOrientation(LinearLayout.HORIZONTAL);
        postBanner.setGravity(Gravity.CENTER_VERTICAL);
        postBanner.setBackgroundColor(themeColor(R.color.h_banner_bg));
        int pad = Math.round(14 * d);
        postBanner.setPadding(pad, Math.round(10 * d), pad, Math.round(10 * d));
        postBanner.setVisibility(View.GONE);

        pbThumb = new ImageView(this);
        pbThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        postBanner.addView(pbThumb, new LinearLayout.LayoutParams(Math.round(52 * d), Math.round(52 * d)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = Math.round(14 * d);
        postBanner.addView(col, cp);
        pbTitle = new TextView(this);
        pbTitle.setTextColor(themeColor(R.color.h_text));
        pbTitle.setTextSize(19);
        pbTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(pbTitle);
        pbWait = new TextView(this);
        pbWait.setTextColor(themeColor(R.color.h_banner_sub));
        pbWait.setTextSize(12);
        pbWait.setPadding(dp(8), dp(3), 0, 0);
        pbWait.setVisibility(View.GONE);
        titleRow.addView(pbWait);
        col.addView(titleRow);
        pbSub = new TextView(this);
        pbSub.setTextColor(themeColor(R.color.h_banner_sub));
        pbSub.setTextSize(16);
        col.addView(pbSub);

        pbSpin = new RingProgressView(this);   // গোল, নীল, ছোট — ১–১০০%
        postBanner.addView(pbSpin, new LinearLayout.LayoutParams(Math.round(34 * d), Math.round(34 * d)));

        pbClose = new TextView(this);
        pbClose.setText("\u2715");
        pbClose.setTextSize(22);
        pbClose.setTextColor(themeColor(R.color.h_banner_sub));
        pbClose.setGravity(Gravity.CENTER);
        pbClose.setVisibility(View.GONE);
        pbClose.setOnClickListener(v -> PostQueue.dismiss());
        postBanner.addView(pbClose, new LinearLayout.LayoutParams(Math.round(40 * d), Math.round(40 * d)));

        // ব্যর্থ হলে বারে চাপলে আবার চেষ্টা
        postBanner.setOnClickListener(v -> { if (PostQueue.isFailed()) PostQueue.retry(); });

        ViewGroup parent = (ViewGroup) swipe.getParent();
        if (parent instanceof LinearLayout) {
            parent.addView(postBanner, parent.indexOfChild(swipe), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            addContentView(postBanner, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        }
    }

    private void syncPostBanner() {
        if (postBanner == null) return;
        if (!PostQueue.isActive()) {
            postBanner.setVisibility(View.GONE);
            if (postWasActive) {          // পোস্ট শেষ — ফিড নতুন করে আনি
                postWasActive = false;
                refreshPosts();
            }
            return;
        }
        postWasActive = true;
        postBanner.setVisibility(View.VISIBLE);
        android.graphics.Bitmap t = PostQueue.thumb();
        if (t != null) pbThumb.setImageBitmap(t);
        else pbThumb.setImageDrawable(new android.graphics.drawable.ColorDrawable(themeColor(R.color.h_thumb_ph)));
        int n = PostQueue.total();
        String title = n > 1 ? "Posting\u2026 (" + PostQueue.done() + "/" + n + ")" : "Posting\u2026";
        if (PostQueue.isFailed()) {
            pbTitle.setText("Post failed");
            pbWait.setVisibility(View.GONE);
            pbSub.setText(PostQueue.error() + " \u2022 Tap to retry");
            pbSpin.setVisibility(View.GONE);
            pbClose.setVisibility(View.VISIBLE);
        } else if (PostQueue.isScheduled()) {
            // Schedule: ছবি আপলোড শেষ, নির্ধারিত সময়ে পোস্ট হবে
            pbTitle.setText("Scheduled post");
            pbWait.setVisibility(View.GONE);
            pbSub.setText("Posts on " + new java.text.SimpleDateFormat("dd MMM, hh:mm a", java.util.Locale.US)
                    .format(new java.util.Date(PostQueue.scheduleAt())) + " \u2022 keep FamilyBook installed");
            pbSpin.setVisibility(View.GONE);
            pbClose.setVisibility(View.VISIBLE);       // চাইলে Schedule বাতিল
        } else if (PostQueue.isWaiting()) {
            // নেট নেই: Draft হিসেবে জমা, পাশে ছোট করে "waiting for network…"
            pbTitle.setText(title);
            pbWait.setText("waiting for network\u2026");
            pbWait.setVisibility(View.VISIBLE);
            pbSub.setText("Draft saved \u2022 uploads when you\u2019re online");
            pbSpin.setProgress(0);
            pbSpin.setVisibility(View.VISIBLE);
            pbClose.setVisibility(View.VISIBLE);       // চাইলে Draft বাতিল
        } else {
            pbTitle.setText(title);
            pbWait.setVisibility(View.GONE);
            pbSub.setText("Keep FamilyBook open.");
            pbSpin.setProgress(PostQueue.percent());
            pbSpin.setVisibility(View.VISIBLE);
            pbClose.setVisibility(View.GONE);
        }
    }

    // ---------- "Uploading short… Keep FamilyBook open." বার (পোস্টের বারের মতোই) ----------
    private LinearLayout shortBanner;
    private ImageView sbThumb;
    private TextView sbTitle, sbSub, sbClose;
    private RingProgressView sbRing;
    private boolean shortWasActive = false;
    private final ShortUploader.Listener shortListener = () -> { syncShortBanner(); loadShortsCount(false); };

    /** Shorts আইকনের লাল ব্লক: আমার মোট আপলোড করা (মুছে না ফেলা) Short; ৯-এর বেশি হলে 9+ */
    private void loadShortsCount(boolean force) {
        if (shortsCountBadge == null || myUid == null) return;
        long now = System.currentTimeMillis();
        if (!force && now - shortsCountAt < 5000) return;   // আপলোডের অগ্রগতিতে বারবার সার্ভার ডাকে না
        shortsCountAt = now;
        SupabaseRest.call("GET", "/rest/v1/shorts?user_id=eq." + myUid
                + "&status=neq.deleted&select=id&limit=1000", null, null, true, r -> {
            if (isFinishing() || isDestroyed() || !r.ok()) return;
            int n = 0;
            try { n = new JSONArray(r.body).length(); } catch (Exception ignored) { }
            if (n <= 0) { shortsCountBadge.setVisibility(View.GONE); return; }
            shortsCountBadge.setText(n > 9 ? "9+" : String.valueOf(n));
            shortsCountBadge.setVisibility(View.VISIBLE);
        });
    }

    private void setupShortBanner() {
        float d = getResources().getDisplayMetrics().density;
        shortBanner = new LinearLayout(this);
        shortBanner.setOrientation(LinearLayout.HORIZONTAL);
        shortBanner.setGravity(Gravity.CENTER_VERTICAL);
        shortBanner.setBackgroundColor(themeColor(R.color.h_banner_bg));
        int pad = Math.round(14 * d);
        shortBanner.setPadding(pad, Math.round(10 * d), pad, Math.round(10 * d));
        shortBanner.setVisibility(View.GONE);

        sbThumb = new ImageView(this);
        sbThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        shortBanner.addView(sbThumb, new LinearLayout.LayoutParams(Math.round(52 * d), Math.round(52 * d)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cp.leftMargin = Math.round(14 * d);
        shortBanner.addView(col, cp);
        sbTitle = new TextView(this);
        sbTitle.setTextColor(themeColor(R.color.h_text));
        sbTitle.setTextSize(19);
        sbTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        col.addView(sbTitle);
        sbSub = new TextView(this);
        sbSub.setTextColor(themeColor(R.color.h_banner_sub));
        sbSub.setTextSize(16);
        col.addView(sbSub);

        sbRing = new RingProgressView(this);
        shortBanner.addView(sbRing, new LinearLayout.LayoutParams(Math.round(34 * d), Math.round(34 * d)));

        sbClose = new TextView(this);
        sbClose.setText("\u2715");
        sbClose.setTextSize(22);
        sbClose.setTextColor(themeColor(R.color.h_banner_sub));
        sbClose.setGravity(Gravity.CENTER);
        sbClose.setVisibility(View.GONE);
        sbClose.setOnClickListener(v -> ShortUploader.dismiss());
        shortBanner.addView(sbClose, new LinearLayout.LayoutParams(Math.round(40 * d), Math.round(40 * d)));

        shortBanner.setOnClickListener(v -> {
            if (ShortUploader.state() == ShortUploader.State.FAILED) ShortUploader.retry();
        });

        ViewGroup parent = (ViewGroup) swipe.getParent();
        if (parent instanceof LinearLayout) {
            parent.addView(shortBanner, parent.indexOfChild(swipe), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            addContentView(shortBanner, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        }
    }

    private void syncShortBanner() {
        if (shortBanner == null) return;
        if (!ShortUploader.isSubmitted()) {
            shortBanner.setVisibility(View.GONE);
            if (shortWasActive) {         // Short শেষ — ফিডে "uploaded a short" পোস্ট আসবে
                shortWasActive = false;
                if (ShortUploader.state() == ShortUploader.State.DONE) refreshPosts();
            }
            return;
        }
        shortWasActive = true;
        shortBanner.setVisibility(View.VISIBLE);
        android.graphics.Bitmap t = ShortUploader.thumb();
        if (t != null) sbThumb.setImageBitmap(t);
        else sbThumb.setImageDrawable(new android.graphics.drawable.ColorDrawable(themeColor(R.color.h_thumb_ph)));
        if (ShortUploader.state() == ShortUploader.State.FAILED) {
            sbTitle.setText("Short failed");
            String e = ShortUploader.error();
            sbSub.setText((e == null ? "" : e + " \u2022 ") + "Tap to retry");
            sbRing.setVisibility(View.GONE);
            sbClose.setVisibility(View.VISIBLE);
        } else {
            sbTitle.setText("Uploading short\u2026");
            sbSub.setText("Keep FamilyBook open.");
            sbRing.setProgress(ShortUploader.displayPercent());
            sbRing.setVisibility(View.VISIBLE);
            sbClose.setVisibility(View.GONE);
        }
    }

    // ---------- ফিড ক্যাশ ও লোড-ব্যর্থ অবস্থা ----------

    /** ফোনে রাখা সর্বশেষ ফিড (নেট ছাড়াই) দেখায় */
    private void loadCache() {
        String pj = FeedCache.get(this, myUid, "posts");
        if (pj == null) return;
        try {
            JSONArray a = new JSONArray(pj);
            List<Post> out = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) out.add(Post.from(a.getJSONObject(i), myUid));
            loaded = out;
        } catch (Exception e) {
            return;
        }
        String h = FeedCache.get(this, myUid, "hidden");
        String f = FeedCache.get(this, myUid, "friends");
        String fo = FeedCache.get(this, myUid, "follows");
        if (h != null) fillSet(h, "post_id", hiddenIds);
        if (f != null) fillSet(f, "friend_id", friendIds);
        if (fo != null) fillSet(fo, "followee_id", followingIds);
        render();
        rebuildMemories();
    }

    /** সোয়াইপ-লেআউটকে FrameLayout-এ মুড়ে তার উপরে এরর-অবস্থার ভিউ বসায় */
    private void setupFeedState() {
        ViewGroup parent = (ViewGroup) swipe.getParent();
        int idx = parent.indexOfChild(swipe);
        ViewGroup.LayoutParams lp = swipe.getLayoutParams();
        parent.removeView(swipe);
        FrameLayout holder = new FrameLayout(this);
        parent.addView(holder, idx, lp);
        holder.addView(swipe, new FrameLayout.LayoutParams(-1, -1));

        int bg = androidx.core.content.ContextCompat.getColor(this, R.color.h_bg);
        int txt = androidx.core.content.ContextCompat.getColor(this, R.color.h_text);
        int sub = androidx.core.content.ContextCompat.getColor(this, R.color.h_text_sub);
        int pill = androidx.core.content.ContextCompat.getColor(this, R.color.h_divider);

        feedState = new LinearLayout(this);
        feedState.setOrientation(LinearLayout.VERTICAL);
        feedState.setGravity(Gravity.CENTER);
        feedState.setBackgroundColor(bg);
        feedState.setPadding(dp(24), dp(28), dp(24), dp(28));
        feedState.setClickable(true);
        feedState.setVisibility(View.GONE);

        // ১) Something went wrong
        feedErrGroup = new LinearLayout(this);
        feedErrGroup.setOrientation(LinearLayout.VERTICAL);
        feedErrGroup.setGravity(Gravity.CENTER_HORIZONTAL);
        feedErrGroup.addView(centerText("Something went wrong", 17, sub, false));
        feedErrGroup.addView(centerText("Please check your connection and try again.", 17, sub, false));
        TextView again = centerText("Try again", 17, txt, true);
        again.setPadding(dp(30), dp(13), dp(30), dp(13));
        again.setBackground(roundBg(pill, 14));
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
        ap.topMargin = dp(24);
        feedErrGroup.addView(again, ap);
        again.setOnClickListener(v -> retryFeed());
        feedState.addView(feedErrGroup, new LinearLayout.LayoutParams(-1, -2));

        // ২) No internet connection
        feedOffGroup = new LinearLayout(this);
        feedOffGroup.setOrientation(LinearLayout.VERTICAL);
        feedOffGroup.setGravity(Gravity.CENTER_HORIZONTAL);
        ImageView wifi = new ImageView(this);
        wifi.setImageResource(R.drawable.ic_no_wifi);
        feedOffGroup.addView(wifi, new LinearLayout.LayoutParams(dp(96), dp(96)));
        TextView t1 = centerText("No internet connection", 20, sub, true);
        LinearLayout.LayoutParams t1p = new LinearLayout.LayoutParams(-2, -2);
        t1p.topMargin = dp(16);
        feedOffGroup.addView(t1, t1p);
        feedOffGroup.addView(centerText("Check your service or refresh to try again.", 15, sub, false));
        TextView refresh = centerText("Refresh", 17, Color.WHITE, true);
        refresh.setPadding(dp(34), dp(13), dp(34), dp(13));
        refresh.setBackground(roundBg(0xFF0866FF, 14));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.topMargin = dp(24);
        feedOffGroup.addView(refresh, rp);
        refresh.setOnClickListener(v -> retryFeed());
        feedState.addView(feedOffGroup, new LinearLayout.LayoutParams(-1, -2));

        holder.addView(feedState, new FrameLayout.LayoutParams(-1, -1));
    }

    private TextView centerText(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private android.graphics.drawable.GradientDrawable roundBg(int color, int radiusDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** mode 1 = Something went wrong, 2 = No internet. পোস্ট না থাকলে পুরো জায়গা জুড়ে; থাকলে ফিডের নিচে */
    private void showFeedState(int mode) {
        if (feedState == null) return;
        boolean empty = adapter.getItemCount() == 0;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) feedState.getLayoutParams();
        lp.height = empty ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
        lp.gravity = empty ? Gravity.NO_GRAVITY : Gravity.BOTTOM;
        feedState.setLayoutParams(lp);
        feedErrGroup.setVisibility(mode == 1 ? View.VISIBLE : View.GONE);
        feedOffGroup.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
        feedState.setVisibility(View.VISIBLE);
    }

    private void hideFeedState() {
        if (feedState != null) feedState.setVisibility(View.GONE);
    }

    private void feedLoadFailed(int code) {
        if (adapter.getItemCount() > 0) {
            // পোস্ট দেখা যাচ্ছে: নেট না থাকলে ওপরের "No internet" বারই যথেষ্ট; নইলে নিচে Try again
            if (Net.isOnline()) showFeedState(1); else hideFeedState();
        } else {
            showFeedState(Net.isOnline() && code != -1 ? 1 : 2);
        }
    }

    private void retryFeed() {
        if (!Net.isOnline()) {
            Toast.makeText(this, "No internet connection", Toast.LENGTH_SHORT).show();
            return;
        }
        hideFeedState();
        swipe.setRefreshing(true);
        refreshPosts();
    }

    // ---------- ইন্টারনেট ব্যানার ----------
    private void setupBanner() {
        banner = new TextView(this);
        banner.setTextColor(Color.WHITE);
        banner.setTextSize(13);
        banner.setGravity(Gravity.CENTER);
        int pad = (int) (6 * getResources().getDisplayMetrics().density);
        banner.setPadding(pad, pad, pad, pad);
        banner.setVisibility(View.GONE);
        ViewGroup parent = (ViewGroup) swipe.getParent();
        if (parent instanceof LinearLayout) {
            parent.addView(banner, parent.indexOfChild(swipe), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            addContentView(banner, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP));
        }
    }

    private void onNet(boolean on) {
        if (banner == null) return;
        if (!on) {
            // কয়েক সেকেন্ড নেট না থাকলে তবেই দেখাও (শুরুতে ঝলকানি এড়াতে)
            uiHandler.removeCallbacks(hideBanner);
            uiHandler.removeCallbacks(showOffline);
            uiHandler.postDelayed(showOffline, 2500);
        } else {
            uiHandler.removeCallbacks(showOffline);
            if (needsRefresh && myUid != null) refreshPosts();   // আগে লোড হয়নি — নেট এলেই আবার
            if (offlineShown) {
                offlineShown = false;
                banner.setBackgroundColor(0xFF00A87E);
                banner.setText("Back online");
                banner.setVisibility(View.VISIBLE);
                uiHandler.removeCallbacks(hideBanner);
                uiHandler.postDelayed(hideBanner, 2500);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (chatBadge != null) chatBadge.stop();
        UpdateChecker.setStoreListener(null);
        PostQueue.setListener(null);
        MemoryRow.unbind();
        ShortUploader.removeListener(shortListener);
        ShortPlayerView.stopAll();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (chatBadge != null) chatBadge.stop();
        PostQueue.setListener(null);
        ShortUploader.removeListener(shortListener);
        Net.setCallback(null);
        uiHandler.removeCallbacksAndMessages(null);
    }

    // Family Chat অ্যাপের package name (Family Chat-এর build.gradle-এর applicationId)
    private static final String FAMILY_CHAT_PKG = "com.familychat.app";

    private void openFamilyChat() {
        ChatHandoff.fetch(this, this::openFamilyChatNow);   // Family Chat-এ নিজে থেকে লগইনের কোড আনে
    }

    private void openFamilyChatNow(String handoff) {
        // Family Chat-এর হোম পেজ (কনভারসেশন তালিকা) সরাসরি খোলে
        try {
            Intent home = new Intent(Intent.ACTION_VIEW, Uri.parse("familychat://home"));
            home.setPackage(FAMILY_CHAT_PKG);
            ChatHandoff.putExtras(home, handoff);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
            return;
        } catch (ActivityNotFoundException ignored) { }
        Intent intent = getPackageManager().getLaunchIntentForPackage(FAMILY_CHAT_PKG);
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } else {
            Toast.makeText(this, "Family Chat app is not installed", Toast.LENGTH_SHORT).show();
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("market://details?id=" + FAMILY_CHAT_PKG)));
            } catch (ActivityNotFoundException e) {
                // Play Store নেই — কিছু করার নেই, টোস্টই যথেষ্ট
            }
        }
    }

    private void goLogin() {
        Intent i = new Intent(this, LoginActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }
}

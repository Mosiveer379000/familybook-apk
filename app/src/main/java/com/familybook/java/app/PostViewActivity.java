package com.familybook.app;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** একটি মূল পোস্ট: নোটিফিকেশন থেকে খোলে; লাইক, কমেন্ট, শেয়ার সবই এখান থেকে করা যায়। */
public class PostViewActivity extends BaseActivity implements PostOps.Refreshable {

    private static final String EXTRA_COMMENTS = "openComments";
    private String myUid, postId;
    private PostAdapter adapter;
    private Post post;

    static void open(android.content.Context c, String postId, boolean openComments) {
        c.startActivity(new Intent(c, PostViewActivity.class)
                .putExtra("postId", postId).putExtra(EXTRA_COMMENTS, openComments));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        myUid = Me.uid();
        postId = getIntent().getStringExtra("postId");
        if (myUid == null || postId == null) { finish(); return; }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(ContextCompat.getColor(this, R.color.h_bg));

        TextView back = new TextView(this);
        back.setText("\u2190   Post");
        back.setTextSize(20);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setTextColor(ContextCompat.getColor(this, R.color.h_text));
        back.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        back.setPadding(pad, pad, pad, pad);
        back.setOnClickListener(v -> finish());
        root.addView(back, new LinearLayout.LayoutParams(-1, -2));

        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this));
        adapter = new PostAdapter(new PostAdapter.Actions() {
            @Override public void onComments(Post p) { openComments(); }
            @Override public void onHide(Post p) { }
            @Override public void onLike(Post p) { toggleLike(p); }
            @Override public void onMenu(Post p, View anchor) {
                PostOps.showMenu(PostViewActivity.this, myUid, p, anchor, true);
            }
        }, false, true);
        rv.setAdapter(adapter);
        root.addView(rv, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);

        // কমেন্ট / মেনশন নোটিফিকেশন: পোস্টের ওপর কমেন্ট খোলে; বন্ধ করলে মূল পোস্ট থাকে
        if (state == null && getIntent().getBooleanExtra(EXTRA_COMMENTS, false)) openCommentsFromNotification();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (adapter != null) refreshPosts();   // কমেন্ট থেকে ফিরলে সংখ্যা হালনাগাদ
    }

    @Override
    public void refreshPosts() {
        SupabaseRest.call("GET", "/rest/v1/post_cards_g?id=eq." + postId + "&limit=1",
                null, null, true, r -> {
            if (isFinishing() || isDestroyed()) return;
            if (!r.ok()) {
                Toast.makeText(this, SupabaseRest.errorText(r), Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                JSONArray a = new JSONArray(r.body);
                List<Post> out = new ArrayList<>();
                if (a.length() > 0) out.add(Post.from(a.getJSONObject(0), myUid));
                if (out.isEmpty() || "trashed".equals(out.get(0).status)) {
                    Toast.makeText(this, R.string.notif_post_gone, Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                post = out.get(0);
                adapter.setItems(Collections.singletonList(post));
            } catch (Exception ignored) { }
        });
    }

    private void openComments() {
        startActivity(new Intent(this, CommentsActivity.class).putExtra("postId", postId));
    }

    /** নোটিফিকেশন থেকে স্বয়ংক্রিয় খোলা: কমেন্ট শিটে "View post" বাটন থাকে, যা চাপলে নিচের মূল পোস্ট দেখা যায় */
    private void openCommentsFromNotification() {
        startActivity(new Intent(this, CommentsActivity.class)
                .putExtra("postId", postId).putExtra("fromNotification", true));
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
        adapter.notifyDataSetChanged();
    }
}

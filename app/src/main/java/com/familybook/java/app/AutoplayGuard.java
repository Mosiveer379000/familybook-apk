package com.familybook.app;

/**
 * Feed auto-play বন্ধের ব্যবস্থা: অন্য পেজ/স্ক্রিনে গেলে (Activity pause) ফিডের নিজে-চলা ভিডিও (Short কার্ড ও লং ভিডিও কার্ড)
 * থেমে যায়, আর ফিরে না আসা পর্যন্ত (Activity resume) নতুন করে নিজে থেকে চলে না।
 * FamilyBookApp-এর lifecycle callback আর ভিডিও কার্ডে ট্যাপ — দুই জায়গা থেকেই hold() ডাকা হয়।
 */
final class AutoplayGuard {
    private AutoplayGuard() { }

    private static boolean held;

    /** Autoplay এখন নতুন করে শুরু করা যাবে কি */
    static boolean allowed() { return !held; }

    /** অন্য পেজে যাচ্ছি: চলা ভিডিও থামাও, নতুন autoplay আটকাও */
    static void hold() {
        held = true;
        ShortPlayerView.stopFeed();
        InlineVideoView.stopAll();
    }

    /** পেজ আবার সামনে: autoplay আবার চলতে পারে (Activity নিজেই autoplayNow ডাকে) */
    static void release() { held = false; }
}

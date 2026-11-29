package com.familybook.app;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.TextView;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * জন্মদিনের শুভেচ্ছা কার্ড (১–১২): birthday_reminder.html-এ যে কার্ড আসে (posts.birthday_card, sql/21_birthday_wish_card.sql),
 * পোস্টেও হুবহু সেই কার্ড দেখায়। ইমোজি নয় — বেলুন, কনফেটি, তারা, ঢেউ, হৃদয়, বৃত্ত ইত্যাদি আকৃতি নিজেরাই আঁকা হয়।
 * কার্ড না থাকলে (null / ০) পোস্ট আগের মতোই সাধারণ।
 * PostAdapter শুধু apply() ডাকে; কোন পোস্টের কোন কার্ড তা put() দিয়ে মনে রাখা হয়
 * (পোস্ট করার সময় PostQueue, প্রোফাইলের শুভেচ্ছা তালিকা আনার সময় BirthdayWishesCard)।
 * COLORS ও SHAPES অবশ্যই HTML-এর CARDS তালিকার সাথে হুবহু মেলাতে হবে।
 * আকৃতির লেখা: "type,x,y,size,rot,#color,alpha" (x,y = কার্ডের অংশ; size = উচ্চতার অংশ):
 *   C/c বৃত্ত, r রিং, s তারা, k কনফেটি, t ত্রিভুজ, h হৃদয়, b বেলুন, w ঢেউ (size = মোটা, rot = ফেজ)
 */
final class BirthdayCards {

    private static final Map<String, Integer> CARD = new HashMap<>();

    // { উপরের রং, নিচের রং, লেখার রং }
    private static final int[][] COLORS = {
            {0xFF8FB8D8, 0xFF5E8FB8, 0xFF0F2F44},
            {0xFFFF9A9E, 0xFFFBC2EB, 0xFF5B1A34},
            {0xFF1B1040, 0xFF5B6FD6, 0xFFFFFFFF},
            {0xFF8EE3C0, 0xFFD4F0B8, 0xFF144B3B},
            {0xFFF6C453, 0xFFF58E6C, 0xFF4A2000},
            {0xFFD4B8F5, 0xFF7FB8F5, 0xFF2E2260},
            {0xFFFF7E5F, 0xFFFEB47B, 0xFF4E1D0D},
            {0xFF0F7C9B, 0xFF5CC8E0, 0xFFFFFFFF},
            {0xFFE94057, 0xFFF27121, 0xFFFFFFFF},
            {0xFF134E5E, 0xFF71B280, 0xFFFFFFFF},
            {0xFFFFF1D6, 0xFFFFD9C7, 0xFF5A2D2D},
            {0xFF7B2FF7, 0xFFF107A3, 0xFFFFFFFF}
    };

    private static final String[] SHAPES = {
            "C,1.000,1.000,1.197,0,#FFFFFF,0.15;C,0.000,0.000,1.083,0,#B39DDB,0.15;r,0.461,0.096,0.247,0,#B39DDB,0.75;r,0.164,0.932,0.212,0,#F9D56E,0.75;k,0.052,0.793,0.093,55,#F9D56E,0.90;k,0.875,0.680,0.083,73,#FFFFFF,0.90;k,0.031,0.776,0.102,65,#F28B82,0.90;k,0.142,0.858,0.089,168,#F9D56E,0.90;k,0.339,0.926,0.071,36,#B39DDB,0.90;k,0.643,0.126,0.085,6,#F28B82,0.90;k,0.149,0.926,0.077,128,#F28B82,0.90;k,0.878,0.357,0.108,177,#B39DDB,0.90;s,0.675,0.853,0.140,0,#FFFFFF,0.95;s,0.099,0.258,0.182,0,#F28B82,0.95;s,0.869,0.734,0.141,0,#FFFFFF,0.95;s,0.487,0.895,0.147,0,#B39DDB,0.95;b,0.075,0.271,0.271,0,#FFFFFF,0.95;b,0.180,0.322,0.315,0,#F9D56E,0.95;b,0.125,0.602,0.280,0,#F28B82,0.95",
            "C,0.000,0.000,1.414,0,#FFFFFF,0.15;C,0.000,1.000,1.069,0,#FFD166,0.22;k,0.960,0.702,0.078,56,#8E6BFF,0.90;k,0.885,0.477,0.116,62,#8E6BFF,0.90;k,0.792,0.085,0.075,129,#FFFFFF,0.90;k,0.886,0.523,0.114,3,#FFD166,0.90;k,0.744,0.154,0.086,165,#FFD166,0.90;k,0.112,0.404,0.113,73,#8E6BFF,0.90;h,0.899,0.379,0.125,0,#FFFFFF,0.90;h,0.567,0.919,0.188,0,#FFD166,0.90;h,0.159,0.128,0.138,0,#FFD166,0.90;h,0.372,0.915,0.168,0,#FFFFFF,0.90;h,0.813,0.747,0.121,0,#8E6BFF,0.90;s,0.234,0.188,0.117,0,#FFFFFF,0.95;s,0.562,0.851,0.132,0,#FF5D8F,0.95;s,0.174,0.449,0.182,0,#FFFFFF,0.95;b,0.925,0.275,0.287,0,#FFD166,0.95;b,0.820,0.325,0.297,0,#8E6BFF,0.95",
            "C,1.000,0.000,1.114,0,#FFFFFF,0.19;C,1.000,1.000,1.492,0,#FFD166,0.17;r,0.547,0.173,0.226,0,#FFFFFF,0.75;r,0.122,0.649,0.185,0,#FFFFFF,0.75;r,0.339,0.147,0.248,0,#FF7EB6,0.75;t,0.246,0.162,0.102,124,#FFD166,0.90;t,0.086,0.264,0.110,254,#FFFFFF,0.90;t,0.922,0.774,0.117,93,#7EE0FF,0.90;k,0.098,0.841,0.115,101,#FFFFFF,0.90;k,0.337,0.831,0.104,179,#FFD166,0.90;k,0.102,0.345,0.107,85,#FFFFFF,0.90;k,0.965,0.654,0.109,23,#FF7EB6,0.90;k,0.224,0.185,0.083,161,#FFFFFF,0.90;k,0.554,0.175,0.102,76,#FF7EB6,0.90;s,0.033,0.081,0.106,0,#FFFFFF,0.95;s,0.189,0.513,0.159,0,#FF7EB6,0.95;s,0.075,0.271,0.110,0,#FFFFFF,0.95;s,0.226,0.821,0.102,0,#7EE0FF,0.95;s,0.894,0.596,0.193,0,#FFFFFF,0.95;s,0.248,0.878,0.171,0,#FFD166,0.95;s,0.948,0.357,0.124,0,#FFFFFF,0.95;s,0.272,0.846,0.150,0,#FF7EB6,0.95",
            "C,1.000,0.000,1.204,0,#FFFFFF,0.19;C,0.000,1.000,1.298,0,#FF8A65,0.20;r,0.082,0.331,0.168,0,#FF8A65,0.75;r,0.455,0.078,0.214,0,#FFD54F,0.75;r,0.067,0.674,0.212,0,#4DB6AC,0.75;t,0.135,0.152,0.149,141,#4DB6AC,0.90;t,0.955,0.308,0.142,81,#FFFFFF,0.90;k,0.454,0.825,0.092,102,#FF8A65,0.90;k,0.754,0.849,0.097,32,#FFFFFF,0.90;k,0.959,0.387,0.083,170,#FF8A65,0.90;k,0.188,0.531,0.097,49,#4DB6AC,0.90;k,0.967,0.484,0.103,44,#FFD54F,0.90;k,0.633,0.130,0.116,5,#4DB6AC,0.90;k,0.962,0.652,0.078,168,#FFFFFF,0.90;k,0.089,0.614,0.105,153,#4DB6AC,0.90;k,0.361,0.836,0.097,66,#FFFFFF,0.90;k,0.867,0.606,0.119,38,#FF8A65,0.90;b,0.925,0.286,0.302,0,#4DB6AC,0.95;b,0.820,0.343,0.291,0,#FFFFFF,0.95;b,0.875,0.607,0.300,0,#FF8A65,0.95",
            "C,0.000,0.000,1.187,0,#FFFFFF,0.21;C,0.000,1.000,1.244,0,#C2185B,0.17;w,0.000,0.920,0.050,320,#FFFFFF,0.35;k,0.168,0.234,0.120,30,#C2185B,0.90;k,0.763,0.154,0.091,79,#C2185B,0.90;k,0.430,0.065,0.099,101,#FFF3B0,0.90;k,0.194,0.080,0.094,95,#7B1FA2,0.90;k,0.693,0.147,0.119,21,#7B1FA2,0.90;k,0.054,0.473,0.096,56,#7B1FA2,0.90;k,0.066,0.196,0.079,152,#C2185B,0.90;k,0.283,0.124,0.078,106,#FFF3B0,0.90;k,0.844,0.770,0.108,113,#FFFFFF,0.90;k,0.779,0.881,0.091,1,#FFFFFF,0.90;k,0.727,0.858,0.074,83,#7B1FA2,0.90;k,0.050,0.456,0.103,13,#FFFFFF,0.90;h,0.127,0.621,0.142,0,#C2185B,0.90;h,0.365,0.080,0.192,0,#7B1FA2,0.90;s,0.086,0.547,0.107,0,#FFFFFF,0.95;s,0.960,0.349,0.181,0,#7B1FA2,0.95;s,0.171,0.688,0.145,0,#FFFFFF,0.95;s,0.099,0.619,0.182,0,#FFFFFF,0.95",
            "C,1.000,0.000,1.453,0,#FFFFFF,0.19;C,0.000,0.000,1.370,0,#FFE082,0.19;r,0.959,0.531,0.124,0,#FFE082,0.75;r,0.950,0.753,0.186,0,#FFFFFF,0.75;r,0.055,0.182,0.202,0,#5C6BC0,0.75;h,0.930,0.319,0.126,0,#FFFFFF,0.90;h,0.420,0.904,0.138,0,#FFE082,0.90;h,0.182,0.320,0.122,0,#FF8FB8,0.90;s,0.061,0.398,0.117,0,#FFFFFF,0.95;s,0.366,0.869,0.139,0,#FFE082,0.95;s,0.125,0.241,0.185,0,#FFFFFF,0.95;s,0.194,0.503,0.168,0,#FFE082,0.95;s,0.152,0.293,0.104,0,#FFFFFF,0.95;b,0.925,0.254,0.281,0,#FF8FB8,0.95;b,0.820,0.313,0.307,0,#FFE082,0.95",
            "C,0.000,0.000,1.118,0,#FFFFFF,0.21;C,1.000,0.000,1.033,0,#FFFFFF,0.14;w,0.000,0.920,0.050,271,#FFFFFF,0.35;w,0.000,0.070,0.050,54,#FFFFFF,0.35;t,0.925,0.415,0.109,245,#FFFFFF,0.90;t,0.772,0.835,0.155,244,#7A1F5C,0.90;t,0.213,0.191,0.128,207,#FFE066,0.90;k,0.109,0.679,0.105,9,#FFFFFF,0.90;k,0.129,0.766,0.078,35,#7A1F5C,0.90;k,0.949,0.364,0.116,169,#FFFFFF,0.90;k,0.421,0.852,0.092,163,#FFE066,0.90;k,0.752,0.076,0.095,43,#7A1F5C,0.90;k,0.632,0.910,0.119,64,#FFE066,0.90;k,0.963,0.381,0.077,84,#FFFFFF,0.90;k,0.493,0.072,0.073,84,#FFE066,0.90;s,0.718,0.161,0.161,0,#FFFFFF,0.95;s,0.758,0.876,0.145,0,#FFFFFF,0.95;s,0.035,0.094,0.146,0,#FFFFFF,0.95",
            "C,1.000,0.000,1.037,0,#FFFFFF,0.16;C,0.000,0.000,1.166,0,#FFFFFF,0.20;w,0.000,0.920,0.050,304,#FFFFFF,0.35;w,0.000,0.070,0.050,32,#FFFFFF,0.35;r,0.926,0.657,0.174,0,#FFFFFF,0.75;r,0.134,0.194,0.186,0,#FFE082,0.75;r,0.854,0.703,0.212,0,#FFFFFF,0.75;s,0.927,0.544,0.195,0,#FFFFFF,0.95;s,0.512,0.801,0.125,0,#B2FF59,0.95;s,0.967,0.687,0.165,0,#FFFFFF,0.95;s,0.276,0.861,0.168,0,#FFFFFF,0.95;b,0.925,0.270,0.281,0,#B2FF59,0.95;b,0.820,0.317,0.274,0,#FFFFFF,0.95;b,0.875,0.609,0.314,0,#FFE082,0.95",
            "C,0.000,1.000,1.262,0,#FFFFFF,0.16;C,0.000,0.000,1.365,0,#FFE082,0.20;k,0.961,0.731,0.093,84,#FFE082,0.90;k,0.938,0.452,0.104,7,#FFB3C1,0.90;k,0.447,0.864,0.108,88,#FFB3C1,0.90;k,0.661,0.919,0.070,110,#FFFFFF,0.90;k,0.937,0.763,0.108,157,#FFE082,0.90;k,0.050,0.384,0.107,34,#FFFFFF,0.90;k,0.900,0.718,0.106,59,#FFE082,0.90;k,0.667,0.161,0.087,27,#FFE082,0.90;h,0.285,0.191,0.157,0,#FFE082,0.90;h,0.415,0.912,0.175,0,#FFFFFF,0.90;h,0.218,0.187,0.121,0,#4A148C,0.90;h,0.074,0.542,0.144,0,#FFE082,0.90;h,0.129,0.791,0.158,0,#FFE082,0.90;h,0.139,0.693,0.171,0,#FFE082,0.90;s,0.098,0.322,0.120,0,#FFFFFF,0.95;s,0.811,0.308,0.136,0,#FFB3C1,0.95;s,0.844,0.700,0.196,0,#FFFFFF,0.95;b,0.075,0.287,0.303,0,#FFFFFF,0.95;b,0.180,0.336,0.295,0,#FFE082,0.95",
            "C,1.000,1.000,1.393,0,#FFFFFF,0.23;C,0.000,0.000,1.470,0,#B9F6CA,0.19;r,0.210,0.166,0.190,0,#FFE082,0.75;r,0.098,0.360,0.237,0,#FFE082,0.75;t,0.764,0.920,0.127,170,#FFE082,0.90;t,0.741,0.160,0.107,148,#FFE082,0.90;t,0.813,0.312,0.103,98,#FFE082,0.90;t,0.927,0.647,0.145,258,#FF8A65,0.90;t,0.070,0.371,0.114,72,#FFFFFF,0.90;k,0.161,0.924,0.097,46,#FFE082,0.90;k,0.128,0.641,0.111,160,#FFFFFF,0.90;k,0.577,0.866,0.077,57,#FF8A65,0.90;k,0.566,0.117,0.120,134,#B9F6CA,0.90;k,0.105,0.898,0.089,32,#FF8A65,0.90;k,0.439,0.168,0.103,38,#FF8A65,0.90;k,0.786,0.087,0.084,107,#FF8A65,0.90;k,0.954,0.730,0.084,102,#FFFFFF,0.90;s,0.734,0.074,0.114,0,#FFFFFF,0.95;s,0.320,0.828,0.148,0,#B9F6CA,0.95;s,0.305,0.171,0.103,0,#FFFFFF,0.95;b,0.925,0.284,0.309,0,#FFE082,0.95;b,0.820,0.312,0.286,0,#FF8A65,0.95",
            "C,0.000,0.000,1.011,0,#FFFFFF,0.23;C,0.000,1.000,1.149,0,#FF8FA3,0.21;w,0.000,0.920,0.050,87,#FFFFFF,0.35;c,0.300,0.810,0.181,0,#FF8FA3,0.90;c,0.111,0.198,0.180,0,#FF8FA3,0.90;c,0.448,0.072,0.198,0,#A5D6A7,0.90;c,0.107,0.559,0.182,0,#A5D6A7,0.90;k,0.279,0.129,0.105,64,#7FB5FF,0.90;k,0.861,0.712,0.114,173,#7FB5FF,0.90;k,0.846,0.389,0.074,144,#FFD166,0.90;k,0.115,0.680,0.107,131,#FFD166,0.90;k,0.735,0.825,0.082,86,#7FB5FF,0.90;k,0.151,0.852,0.118,95,#7FB5FF,0.90;k,0.277,0.918,0.113,132,#A5D6A7,0.90;k,0.911,0.538,0.083,36,#7FB5FF,0.90;h,0.273,0.907,0.174,0,#A5D6A7,0.90;h,0.149,0.455,0.154,0,#FFD166,0.90;h,0.093,0.573,0.176,0,#A5D6A7,0.90;s,0.226,0.896,0.178,0,#FFFFFF,0.95;s,0.043,0.659,0.102,0,#A5D6A7,0.95;s,0.950,0.586,0.158,0,#FFFFFF,0.95",
            "C,1.000,0.000,1.293,0,#FFFFFF,0.21;C,0.000,0.000,1.336,0,#FFEB3B,0.19;r,0.098,0.247,0.184,0,#FF80AB,0.75;r,0.854,0.632,0.201,0,#FF80AB,0.75;r,0.486,0.178,0.144,0,#FF80AB,0.75;k,0.611,0.897,0.076,115,#FF80AB,0.90;k,0.070,0.607,0.097,20,#FFEB3B,0.90;k,0.175,0.934,0.073,150,#FF80AB,0.90;k,0.816,0.759,0.112,103,#00E5FF,0.90;k,0.801,0.610,0.092,106,#00E5FF,0.90;k,0.102,0.472,0.119,49,#FF80AB,0.90;k,0.700,0.104,0.096,20,#FFFFFF,0.90;k,0.353,0.191,0.072,67,#FFFFFF,0.90;k,0.199,0.689,0.080,168,#FF80AB,0.90;k,0.905,0.598,0.105,4,#00E5FF,0.90;s,0.606,0.847,0.157,0,#FFFFFF,0.95;s,0.097,0.841,0.176,0,#FFEB3B,0.95;s,0.057,0.170,0.188,0,#FFFFFF,0.95;s,0.222,0.185,0.175,0,#FF80AB,0.95;s,0.091,0.358,0.127,0,#FFFFFF,0.95;s,0.789,0.097,0.111,0,#FFEB3B,0.95;b,0.925,0.284,0.282,0,#FF80AB,0.95;b,0.820,0.311,0.296,0,#FFFFFF,0.95;b,0.875,0.618,0.295,0,#FFEB3B,0.95"
    };

    /** মোট কার্ড */
    static final int COUNT = COLORS.length;

    private static final int[][][] PARSED_COLOR = new int[COLORS.length][][];
    private static final float[][][] PARSED_NUM = new float[COLORS.length][][];
    private static final char[][] PARSED_TYPE = new char[COLORS.length][];

    static {
        for (int c = 0; c < SHAPES.length; c++) {
            String[] parts = SHAPES[c].split(";");
            PARSED_TYPE[c] = new char[parts.length];
            PARSED_NUM[c] = new float[parts.length][5];     // x, y, size, rot, alpha
            PARSED_COLOR[c] = new int[parts.length][1];
            for (int i = 0; i < parts.length; i++) {
                String[] q = parts[i].split(",");
                PARSED_TYPE[c][i] = q[0].charAt(0);
                PARSED_NUM[c][i][0] = Float.parseFloat(q[1]);
                PARSED_NUM[c][i][1] = Float.parseFloat(q[2]);
                PARSED_NUM[c][i][2] = Float.parseFloat(q[3]);
                PARSED_NUM[c][i][3] = Float.parseFloat(q[4]);
                PARSED_NUM[c][i][4] = Float.parseFloat(q[6]);
                PARSED_COLOR[c][i][0] = (int) (0xFF000000L | Long.parseLong(q[5].substring(1), 16));
            }
        }
    }

    /** apply() যে TextView-র আসল অবস্থা বদলেছে তার পুরনো মান (রিসাইকেলের সময় ফেরাতে) */
    private static final WeakHashMap<TextView, Object[]> ORIG = new WeakHashMap<>();

    private BirthdayCards() { }

    static synchronized void put(String postId, int card) {
        if (postId == null) return;
        if (card >= 1 && card <= COUNT) CARD.put(postId, card);
    }

    static synchronized int get(String postId) {
        Integer c = postId == null ? null : CARD.get(postId);
        return c == null ? 0 : c;
    }

    /** কার্ড থাকলে লেখার ভিউতে কার্ড-ব্যাকগ্রাউন্ড বসায়, না থাকলে আগের অবস্থা ফেরায় */
    static void apply(TextView t, String postId, boolean hidden) {
        int c = hidden ? 0 : get(postId);
        Object[] o = ORIG.get(t);
        if (c == 0) {
            if (o != null) {                       // এই ভিউ আগে কার্ড ছিল (রিসাইকেল) → সাধারণ করি
                t.setGravity((Integer) o[0]);
                t.setMinHeight((Integer) o[1]);
                t.setTypeface((Typeface) o[2]);
                ORIG.remove(t);
            }
            return;
        }
        if (o == null) ORIG.put(t, new Object[]{t.getGravity(), t.getMinHeight(), t.getTypeface()});
        float d = t.getResources().getDisplayMetrics().density;
        int[] col = COLORS[c - 1];
        t.setBackground(new CardDrawable(c - 1, d));
        t.setTextColor(col[2]);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(2, 24f);
        t.setMinHeight(Math.round(d * 200f));
        int ph = Math.round(d * 46f), pv = Math.round(d * 40f);
        t.setPadding(ph, pv, ph, pv);
    }

    /** গ্র্যাডিয়েন্ট + আঁকা আকৃতি (কার্ডের গোল কোণায় ছাঁটা) */
    private static final class CardDrawable extends Drawable {
        private final int idx;
        private final float d;
        private final GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[0]);
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final Path clip = new Path();
        private final RectF rect = new RectF();

        CardDrawable(int idx, float d) {
            this.idx = idx;
            this.d = d;
            bg.setColors(new int[]{COLORS[idx][0], COLORS[idx][1]});
            bg.setCornerRadius(22f * d);
        }

        @Override public void draw(Canvas cv) {
            android.graphics.Rect r = getBounds();
            bg.setBounds(r);
            bg.draw(cv);
            float w = r.width(), h = r.height();
            cv.save();
            clip.reset();
            rect.set(r);
            clip.addRoundRect(rect, 22f * d, 22f * d, Path.Direction.CW);
            cv.clipPath(clip);
            cv.translate(r.left, r.top);
            for (int i = 0; i < PARSED_TYPE[idx].length; i++) shape(cv, i, w, h);
            cv.restore();
        }

        private void shape(Canvas cv, int i, float w, float h) {
            char ty = PARSED_TYPE[idx][i];
            float[] n = PARSED_NUM[idx][i];
            float X = n[0] * w, Y = n[1] * h, S = n[2] * h, rot = n[3];
            int col = PARSED_COLOR[idx][i][0];
            int al = Math.round(n[4] * 255);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(col);
            paint.setAlpha(al);
            switch (ty) {
                case 'C': case 'c':
                    cv.drawCircle(X, Y, S / 2, paint);
                    break;
                case 'r':
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(S * .12f);
                    cv.drawCircle(X, Y, S / 2, paint);
                    break;
                case 's':
                    path.reset();
                    path.moveTo(X, Y - S / 2);
                    path.lineTo(X + S * .12f, Y - S * .12f); path.lineTo(X + S / 2, Y);
                    path.lineTo(X + S * .12f, Y + S * .12f); path.lineTo(X, Y + S / 2);
                    path.lineTo(X - S * .12f, Y + S * .12f); path.lineTo(X - S / 2, Y);
                    path.lineTo(X - S * .12f, Y - S * .12f); path.close();
                    cv.drawPath(path, paint);
                    break;
                case 'k':
                    cv.save();
                    cv.rotate(rot, X, Y);
                    cv.drawRoundRect(X - S / 2, Y - S * .2f, X + S / 2, Y + S * .2f, 1f * d, 1f * d, paint);
                    cv.restore();
                    break;
                case 't':
                    cv.save();
                    cv.rotate(rot, X, Y);
                    path.reset();
                    path.moveTo(X, Y - S / 2); path.lineTo(X + S / 2, Y + S * .4f); path.lineTo(X - S / 2, Y + S * .4f); path.close();
                    cv.drawPath(path, paint);
                    cv.restore();
                    break;
                case 'h':
                    path.reset();
                    path.moveTo(X, Y + S * .3f);
                    path.cubicTo(X - S * .6f, Y - S * .1f, X - S * .3f, Y - S * .55f, X, Y - S * .2f);
                    path.cubicTo(X + S * .3f, Y - S * .55f, X + S * .6f, Y - S * .1f, X, Y + S * .3f);
                    path.close();
                    cv.drawPath(path, paint);
                    break;
                case 'b': {
                    float by = Y + S * .46f;
                    rect.set(X - S * .36f, Y - S * .46f, X + S * .36f, Y + S * .46f);
                    cv.drawOval(rect, paint);
                    path.reset();
                    path.moveTo(X, by); path.lineTo(X - S * .1f, by + S * .14f); path.lineTo(X + S * .1f, by + S * .14f); path.close();
                    cv.drawPath(path, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setColor(0xFFFFFFFF);
                    paint.setAlpha(153);
                    paint.setStrokeWidth(Math.max(0.6f * d, S * .02f));
                    path.reset();
                    path.moveTo(X, by + S * .14f);
                    path.quadTo(X + S * .25f, by + S * .45f, X - S * .05f, by + S * .84f);
                    cv.drawPath(path, paint);
                    break;
                }
                case 'w':
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setStrokeWidth(S);
                    path.reset();
                    for (int k = 0; k <= 30; k++) {
                        float px = k / 30f * w;
                        float py = Y + 0.05f * h * (float) Math.sin(2 * Math.PI * 3 * k / 30 + Math.toRadians(rot));
                        if (k == 0) path.moveTo(px, py); else path.lineTo(px, py);
                    }
                    cv.drawPath(path, paint);
                    paint.setStrokeCap(Paint.Cap.BUTT);
                    break;
                default:
                    break;
            }
        }

        @Override public void setAlpha(int a) { bg.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { bg.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}

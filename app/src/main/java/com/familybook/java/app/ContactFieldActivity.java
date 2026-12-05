package com.familybook.app;

import android.os.Bundle;
import android.text.InputType;
import android.util.Patterns;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Phone number / Add email ফর্ম (একই পেজ)।
 * Intent extra "type": "phone" | "email" | "recoveryEmail"
 * Save → profiles.info.contact.{phone|email} ও {phone|email}_priv; সফল হলে RESULT_OK।
 * ফাঁকা রেখে Save করলে (আগে মান থাকলে) মুছে যায়।
 */
public class ContactFieldActivity extends BaseActivity {

    private boolean phone;
    private boolean recovery;
    private String key = "phone";
    private EditText et;
    private TextView tvPriv, btnSave;
    private ImageView ivPriv;
    private String priv = ContactStore.ME;      // ডিফল্ট: Only me
    private String oldValue = "";
    private boolean saving = false;
    private boolean accVerified = false;
    private TextView tvVerStatus, btnVerify;

    /** Verify → রেজিস্ট্রেশনের Step 3 (কোড দিয়ে verify); verify হলে এখানে ফিরে এসে প্রোফাইলে চলে যায় */
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> verifyLauncher =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), r -> {
                if (r.getResultCode() != RESULT_OK) return;
                accVerified = true;
                final String acc = SupabaseRest.email();
                if (acc != null) showVerifyState(acc);
                TopToast.show(this, "Email verified!");
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    if (isFinishing()) return;
                    setResult(RESULT_OK);      // প্রোফাইলের Contact সেকশন নতুন করে লোড হয়
                    finish();
                }, 1100);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Me.isLoggedIn() || Me.uid() == null) { finish(); return; }
        setContentView(R.layout.activity_contact_field);

        String type = getIntent().getStringExtra("type");
        recovery = "recoveryEmail".equals(type);
        phone = !"email".equals(type) && !recovery;
        key = recovery ? "recoveryEmail" : phone ? "phone" : "email";
        et = findViewById(R.id.etCf);
        tvPriv = findViewById(R.id.tvCfPriv);
        ivPriv = findViewById(R.id.ivCfPriv);
        btnSave = findViewById(R.id.btnCfSave);

        ((ImageView) findViewById(R.id.ivCfIcon)).setImageResource(
                recovery ? R.drawable.ic_recovery_mail : phone ? R.drawable.ic_ct_phone : R.drawable.ic_ct_mail);
        ((TextView) findViewById(R.id.tvCfTitle)).setText(
                recovery ? "Add Recovery Email" : phone ? "Phone number" : "Add email");
        ((TextView) findViewById(R.id.tvCfLabel)).setText(
                recovery ? "Recovery Email :" : phone ? "Phone number" : "Email :");
        et.setHint(phone ? "+100000000000" : "example@family.com");
        et.setInputType(phone ? InputType.TYPE_CLASS_PHONE
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);

        findViewById(R.id.btnCfClose).setOnClickListener(v -> finish());
        findViewById(R.id.chipCfPriv).setOnClickListener(v ->
                ContactStore.choose(this, priv, p -> { priv = p; showPriv(); }));
        btnSave.setOnClickListener(v -> save());
        showPriv();

        if (!phone && !recovery) setupVerifyRow();

        // আগের মান ও প্রাইভেসি বসানো
        ContactStore.load(Me.uid(), (c, links, err) -> {
            if (isFinishing()) return;
            oldValue = c.optString(key, "").trim();
            if (!oldValue.isEmpty()) {
                et.setText(oldValue);
                et.setSelection(et.getText().length());
            }
            priv = ContactStore.norm(c.optString(key + "_priv", ""), ContactStore.ME);
            showPriv();
        });
    }

    // ---------------------------------------------------------------- অ্যাকাউন্ট Email verify

    private static String mask(String mail) {
        int at = mail.indexOf('@');
        if (at <= 0) return mail;
        String local = mail.substring(0, at);
        return local.substring(0, Math.min(2, local.length())) + "..." + mail.substring(at);
    }

    /** Email ফর্মের নিচে: অ্যাকাউন্ট ইমেইলের verify অবস্থা + Verify বাটন */
    private void setupVerifyRow() {
        final String acc = SupabaseRest.email();
        if (acc == null) return;
        android.view.ViewGroup rel = (android.view.ViewGroup) btnSave.getParent();
        android.view.ViewGroup box = (android.view.ViewGroup) rel.getParent();
        final float d = getResources().getDisplayMetrics().density;

        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        tvVerStatus = new TextView(this);
        tvVerStatus.setTextSize(14);
        row.addView(tvVerStatus, new android.widget.LinearLayout.LayoutParams(0, -2, 1f));

        btnVerify = new TextView(this);
        btnVerify.setText("Verify");
        btnVerify.setTextColor(0xFFFFFFFF);
        btnVerify.setTextSize(15);
        btnVerify.setTypeface(null, android.graphics.Typeface.BOLD);
        btnVerify.setGravity(android.view.Gravity.CENTER);
        btnVerify.setBackgroundResource(R.drawable.bg_pi_save_btn);
        btnVerify.setPadding((int) (18 * d), 0, (int) (18 * d), 0);
        row.addView(btnVerify, new android.widget.LinearLayout.LayoutParams(-2, (int) (34 * d)));

        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = (int) (22 * d);
        box.addView(row, lp);

        btnVerify.setOnClickListener(v -> startAccountVerify(acc));
        showVerifyState(acc);

        Db.getMine("profiles", (r, err) -> {
            if (isFinishing() || err != null || r == null) return;
            JSONObject info = r.optJSONObject("info");
            if (info != null && info.optBoolean("emailVerified", false)) {
                accVerified = true;
                showVerifyState(acc);
            }
        });
    }

    private void showVerifyState(String acc) {
        if (tvVerStatus == null) return;
        if (accVerified) {
            tvVerStatus.setText("Account email " + mask(acc) + " : Verified \u2713");
            tvVerStatus.setTextColor(0xFF2E7D32);
            btnVerify.setVisibility(View.GONE);
        } else {
            tvVerStatus.setText("Account email " + mask(acc) + " : Not verified");
            tvVerStatus.setTextColor(0xFFE02020);
            btnVerify.setVisibility(View.VISIBLE);
        }
    }

    private void startAccountVerify(final String acc) {
        if (!Net.isOnline()) { TopToast.show(this, "No internet connection"); return; }
        // রেজিস্ট্রেশন ফর্মের Step 3 খোলে: অ্যাকাউন্ট ইমেইলে ৮-ডিজিট কোড যায়, কোড দিলে verify
        verifyLauncher.launch(new android.content.Intent(this, RegisterActivity.class)
                .putExtra("verify_only", true));
    }

    private void showPriv() {
        tvPriv.setText(ContactStore.label(priv));
        ivPriv.setImageResource(ContactStore.icon(priv));
    }

    private void save() {
        if (saving) return;
        String raw = et.getText().toString().trim();
        String value;
        if (raw.isEmpty()) {
            if (oldValue.isEmpty()) {
                TopToast.show(this, phone ? "Enter a phone number" : recovery ? "Enter a recovery email" : "Enter an email address");
                return;
            }
            value = "";                                   // মুছে ফেলা
        } else if (phone) {
            value = raw.replaceAll("[\\s\\-()]", "");
            if (!value.matches("^\\+?[0-9]{7,15}$")) {
                TopToast.show(this, "Enter a valid phone number");
                return;
            }
        } else {
            value = raw;
            if (!Patterns.EMAIL_ADDRESS.matcher(value).matches()) {
                TopToast.show(this, "Enter a valid email address");
                return;
            }
        }
        saving = true;
        btnSave.setAlpha(0.6f);
        try {
            JSONObject ch = new JSONObject().put(key, value).put(key + "_priv", priv);
            ContactStore.update(ch, e -> {
                if (isFinishing()) return;
                saving = false;
                btnSave.setAlpha(1f);
                if (e != null) { TopToast.show(this, e); return; }
                TopToast.show(this, value.isEmpty() ? "Removed" : "Saved!");
                setResult(RESULT_OK);
                finish();
            });
        } catch (Exception ex) {
            saving = false;
            btnSave.setAlpha(1f);
            TopToast.show(this, "Could not save");
        }
    }
}

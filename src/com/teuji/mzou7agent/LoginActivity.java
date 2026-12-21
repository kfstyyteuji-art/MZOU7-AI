package com.teuji.mzou7agent;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * v19 beautiful sign-in screen (ivory/caramel/silver, fox in
 * glowing ring): real local account on this device — sign up,
 * sign in, device-lock (biometric/PIN) unlock, profile photo,
 * sign out. Honest in-screen note: cloud sync and full Google
 * OAuth need a server + official developer credentials that do
 * not exist here; the local account is real and keeps its
 * settings/memory on this phone. Google account picking from
 * the device stays in Settings > Account.
 */
public class LoginActivity extends Activity {

    private static final int REQ_PHOTO = 7101;
    private static final int REQ_DEVICE_LOCK = 7102;

    private EditText nameInput;
    private EditText emailInput;
    private EditText passwordInput;
    private TextView statusView;
    private boolean signUpMode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(PlatformSettings.darkTheme(this));
        super.onCreate(savedInstanceState);
        signUpMode = !LocalAccount.hasAccount(this);
        buildUi();
    }

    private EditText field(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Ui.MUTED);
        e.setTextColor(Ui.TEXT);
        e.setTextSize(16);
        e.setInputType(inputType);
        e.setBackground(Ui.glassSoft(20, this));
        e.setPadding(Ui.dp(this, 18), Ui.dp(this, 14),
                Ui.dp(this, 18), Ui.dp(this, 14));
        e.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        e.setTextDirection(View.TEXT_DIRECTION_RTL);
        return e;
    }

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        frame.addView(new Ui.CosmicView(this),
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(Ui.dp(this, 22), Ui.dp(this, 28),
                Ui.dp(this, 22), Ui.dp(this, 28));
        scroll.addView(root);
        frame.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        MascotView fox = new MascotView(this);
        fox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ((MascotView) v).play();
                Ui.feedback(v);
            }
        });
        LinearLayout.LayoutParams foxParams =
                new LinearLayout.LayoutParams(
                        Ui.dp(this, 168), Ui.dp(this, 168));
        foxParams.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(fox, foxParams);

        TextView title = Ui.text(this, "MZOU/7 AI", 30,
                Ui.TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(0.04f);
        root.addView(title, Ui.matchWrap(this, 2));
        TextView mass = Ui.text(this, "M A S S", 14,
                Ui.ACCENT, true);
        mass.setGravity(Gravity.CENTER);
        mass.setLetterSpacing(0.35f);
        root.addView(mass, Ui.matchWrap(this, 1));

        boolean signedIn = LocalAccount.isSignedIn(this);
        TextView heading = Ui.text(this,
                signedIn ? "أهلاً، " + LocalAccount.name(this)
                        : signUpMode ? "إنشاء حساب"
                        : "تسجيل الدخول",
                22, Ui.TEXT, true);
        heading.setGravity(Gravity.CENTER);
        root.addView(heading, Ui.matchWrap(this, 14));

        statusView = Ui.text(this, "", 14, Ui.ACCENT, true);
        statusView.setGravity(Gravity.CENTER);
        root.addView(statusView, Ui.matchWrap(this, 6));

        if (signedIn) {
            TextView profile = Ui.text(this,
                    LocalAccount.name(this) + "\n"
                            + LocalAccount.email(this),
                    16, Ui.TEXT, false);
            profile.setGravity(Gravity.CENTER);
            profile.setBackground(Ui.glassSoft(24, this));
            profile.setPadding(Ui.dp(this, 18), Ui.dp(this, 14),
                    Ui.dp(this, 18), Ui.dp(this, 14));
            root.addView(profile, Ui.matchWrap(this, 10));

            Button photo = Ui.button(this,
                    "صورة الملف الشخصي", Ui.CARD2, Ui.ACCENT);
            photo.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.pressFeedback(v);
                    Intent pick = new Intent(
                            Intent.ACTION_OPEN_DOCUMENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("image/*");
                    pick.addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent
                                    .FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    try {
                        startActivityForResult(pick, REQ_PHOTO);
                    } catch (Exception e) {
                        status("ما قدرت أفتح منتقي الصور.");
                    }
                }
            });
            root.addView(photo, Ui.matchWrap(this, 12));

            final Button bio = Ui.button(this, "", Ui.CARD2,
                    Ui.TEXT);
            Runnable refreshBio = new Runnable() {
                @Override public void run() {
                    bio.setText("الدخول ببصمة/قفل الجهاز: "
                            + (LocalAccount.biometricEnabled(
                                    LoginActivity.this)
                                    ? "مفعّل ●" : "مطفأ ○"));
                }
            };
            refreshBio.run();
            bio.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.pressFeedback(v);
                    LocalAccount.setBiometricEnabled(
                            LoginActivity.this,
                            !LocalAccount.biometricEnabled(
                                    LoginActivity.this));
                    buildUi();
                }
            });
            root.addView(bio, Ui.matchWrap(this, 10));

            Button out = Ui.button(this, "تسجيل الخروج",
                    Ui.ACCENT, Color.WHITE);
            out.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.pressFeedback(v);
                    LocalAccount.signOut(LoginActivity.this);
                    signUpMode = false;
                    buildUi();
                }
            });
            root.addView(out, Ui.matchWrap(this, 10));
        } else {
            if (signUpMode) {
                nameInput = field("اسمك",
                        InputType.TYPE_CLASS_TEXT
                                | InputType
                                        .TYPE_TEXT_FLAG_CAP_WORDS);
                root.addView(nameInput, Ui.matchWrap(this, 12));
            }
            emailInput = field("البريد الإلكتروني",
                    InputType.TYPE_CLASS_TEXT
                            | InputType
                                    .TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            if (LocalAccount.hasAccount(this)) {
                emailInput.setText(LocalAccount.email(this));
            }
            root.addView(emailInput, Ui.matchWrap(this, 12));
            passwordInput = field("كلمة السر",
                    InputType.TYPE_CLASS_TEXT
                            | InputType
                                    .TYPE_TEXT_VARIATION_PASSWORD);
            root.addView(passwordInput, Ui.matchWrap(this, 12));

            Button main = Ui.button(this,
                    signUpMode ? "إنشاء الحساب" : "دخول",
                    Ui.ACCENT, Color.WHITE);
            main.setTextSize(17);
            main.setMinHeight(Ui.dp(this, 58));
            main.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.pressFeedback(v);
                    String error = signUpMode
                            ? LocalAccount.signUp(
                                    LoginActivity.this,
                                    nameInput.getText().toString(),
                                    emailInput.getText().toString(),
                                    passwordInput.getText()
                                            .toString())
                            : LocalAccount.signIn(
                                    LoginActivity.this,
                                    emailInput.getText().toString(),
                                    passwordInput.getText()
                                            .toString());
                    if (error != null) {
                        status(error);
                    } else {
                        status("تمام، صرت داخل حسابك.");
                        buildUi();
                    }
                }
            });
            root.addView(main, Ui.matchWrap(this, 16));

            if (!signUpMode
                    && LocalAccount.biometricEnabled(this)
                    && LocalAccount.hasAccount(this)) {
                Button bio = Ui.button(this,
                        "الدخول ببصمة/قفل الجهاز",
                        Ui.CARD2, Ui.ACCENT);
                bio.setOnClickListener(
                        new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Ui.pressFeedback(v);
                        KeyguardManager km = (KeyguardManager)
                                getSystemService(
                                        KEYGUARD_SERVICE);
                        if (km == null || !km.isDeviceSecure()) {
                            status("ما في قفل جهاز مفعّل "
                                    + "على هاتفك.");
                            return;
                        }
                        Intent intent = km
                                .createConfirmDeviceCredentialIntent(
                                        "MZOU/7 AI",
                                        "أكّد هويتك للدخول "
                                                + "لحسابك");
                        if (intent != null) {
                            startActivityForResult(intent,
                                    REQ_DEVICE_LOCK);
                        }
                    }
                });
                root.addView(bio, Ui.matchWrap(this, 10));
            }

            Button toggle = Ui.button(this,
                    signUpMode
                            ? "عندي حساب، بدي أدخل"
                            : "ما عندي حساب، إنشاء حساب",
                    Ui.CARD2, Ui.TEXT);
            toggle.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.pressFeedback(v);
                    signUpMode = !signUpMode;
                    buildUi();
                }
            });
            root.addView(toggle, Ui.matchWrap(this, 10));
        }

        TextView honest = Ui.text(this,
                "حسابك هاد حقيقي وبيحفظ إعداداتك وذاكرتك "
                        + "على هاتفك، وكلمة السر محفوظة مشفرة "
                        + "محلياً وما بتنخزن كنص. المزامنة "
                        + "السحابية بين الأجهزة ودخول Google "
                        + "الكامل بدهما خادماً وإعدادات مطوّر "
                        + "رسمية مو موجودة هلق، فما في ادعاء "
                        + "مزامنة. اختيار حساب Google من الجهاز "
                        + "موجود بالإعدادات ← الحساب.",
                12.5f, Ui.MUTED, false);
        honest.setGravity(Gravity.CENTER);
        honest.setBackground(Ui.glassSoft(20, this));
        honest.setPadding(Ui.dp(this, 16), Ui.dp(this, 12),
                Ui.dp(this, 16), Ui.dp(this, 12));
        root.addView(honest, Ui.matchWrap(this, 18));

        Button back = Ui.button(this, "رجوع", Ui.CARD2, Ui.TEXT);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.pressFeedback(v);
                finish();
            }
        });
        root.addView(back, Ui.matchWrap(this, 12));

        setContentView(frame);
        Ui.animateIn(root);
    }

    private void status(String text) {
        if (statusView != null) statusView.setText(text);
    }

    @Override
    protected void onActivityResult(int requestCode,
                                    int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PHOTO
                && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver()
                        .takePersistableUriPermission(uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            LocalAccount.setPhotoUri(this, uri.toString());
            status("انحفظت صورة ملفك الشخصي.");
        }
        if (requestCode == REQ_DEVICE_LOCK
                && resultCode == RESULT_OK) {
            LocalAccount.signInWithDeviceLock(this);
            buildUi();
        }
    }
}

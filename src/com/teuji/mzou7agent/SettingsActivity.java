package com.teuji.mzou7agent;

import android.Manifest;
import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * v15 full platform settings screen, phone-settings style:
 * collapsible sections (account, persona & voice, language, custom
 * prompt, models & providers, permissions, bubble & mascot,
 * gestures & motion, launch methods, memory & learning,
 * performance & battery, privacy, about) in the silver / white /
 * black / brown identity, Arabic RTL or English per
 * PlatformSettings.language.
 *
 * Every control reads/writes real state through PlatformSettings,
 * AssistantPersona, VoiceEngine.Settings, SecureKeyStore,
 * WakeWordEngine and the existing system-permission intents — no
 * decorative toggles. Notes/errors stay on screen (top note line),
 * never Toast-only, matching MainActivity's rule.
 *
 * Integration (parent/coordinator): register in AndroidManifest
 *   <activity android:name=".SettingsActivity"
 *       android:exported="false"
 *       android:screenOrientation="portrait"
 *       android:windowSoftInputMode="adjustResize|stateHidden" />
 * and open it from the gear:
 *   startActivity(new Intent(this, SettingsActivity.class));
 * No new permission is required by this screen itself. The Google
 * account picker uses AccountManager's system chooser (no
 * GET_ACCOUNTS permission, no password ever touches this app).
 */
public class SettingsActivity extends Activity {

    private static final int REQ_ACCOUNT = 41;
    private static final int REQ_PERMISSIONS = 42;

    private String lang = PlatformSettings.Pure.LANG_AR;
    private TextView noteView;
    private final Set<String> expanded = new HashSet<String>();
    private final List<Runnable> refreshers = new ArrayList<Runnable>();
    private MascotView mascotPreview;

    private interface BoolGetter { boolean get(); }
    private interface BoolSetter { void set(boolean value); }
    private interface StringGetter { String get(); }
    private interface StringSetter { void set(String value); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(PlatformSettings.darkTheme(this));
        super.onCreate(savedInstanceState);
        expanded.add("account");
        expanded.add("persona");
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Live permission/account/bubble statuses on return.
        for (Runnable r : new ArrayList<Runnable>(refreshers)) {
            try { r.run(); } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ACCOUNT) {
            String email = data == null ? null
                    : data.getStringExtra(
                            AccountManager.KEY_ACCOUNT_NAME);
            if (resultCode == RESULT_OK && email != null
                    && PlatformSettings.setGoogleAccount(
                            this, email, "")) {
                note(t("اخترت حساب Google: ", "Google account: ")
                        + email, false);
            } else if (resultCode != RESULT_CANCELED) {
                note(t("ما وصلني حساب من منتقي النظام. جرّب مرة "
                                + "ثانية أو اكتب البريد يدوياً تحت "
                                + "(للعرض فقط).",
                        "No account came back from the system "
                                + "picker. Try again or type the "
                                + "email below (display only)."), true);
            }
            onResume();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == REQ_PERMISSIONS) onResume();
    }

    // ------------------------------------------------------------------
    // Small bilingual helpers
    // ------------------------------------------------------------------

    private boolean en() {
        return PlatformSettings.Pure.LANG_EN.equals(lang);
    }

    private String t(String ar, String enText) {
        return en() ? enText : ar;
    }

    private int dir() {
        return en() ? View.LAYOUT_DIRECTION_LTR
                : View.LAYOUT_DIRECTION_RTL;
    }

    private VoiceEngine previewEngine;

    /** v29 instant voice preview in the current language. */
    private void previewVoice() {
        if (!PlatformSettings.voiceCloudConsent(this)) {
            note(t("فعّل الصوت المستقل أولاً عشان تسمع "
                            + "المعاينة.",
                    "Enable independent voice first to preview."),
                    true);
            return;
        }
        if (previewEngine == null) {
            previewEngine = new VoiceEngine(this,
                    new VoiceEngine.Listener() {
                        @Override public void onState(
                                VoiceEngine.State state,
                                String detail) {}
                        @Override public void onLevel(float l) {}
                        @Override public void onTranscript(
                                String text, String provider) {}
                        @Override public void onPartial(
                                String text) {}
                        @Override public void onError(
                                String message) {
                            runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    note(message, true);
                                }
                            });
                        }
                        @Override public void onSpeechDone(
                                boolean completed) {}
                    });
        }
        LanguageSense.Lang lang =
                PlatformSettings.lastDetectedLanguage(this);
        previewEngine.speak(
                LanguageSense.sampleLine(lang.code),
                PlatformSettings.voiceSettings(this), true);
        note(t("عم حضّر الصوت…", "Preparing voice…"), false);
    }

    private void note(String text, boolean error) {
        if (noteView != null) {
            noteView.setText(text);
            noteView.setTextColor(error ? Ui.RED : Ui.ACCENT);
        }
    }

    private void onClick(View v, final Runnable action) {
        v.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                Ui.feedback(view);
                action.run();
            }
        });
    }

    // ------------------------------------------------------------------
    // Layout construction
    // ------------------------------------------------------------------

    private void buildUi() {
        lang = PlatformSettings.language(this);
        refreshers.clear();
        mascotPreview = null;

        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(dir());
        root.addView(new Ui.CosmicView(this),
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));

        ScrollView scroll = new ScrollView(this);
        scroll.setLayoutDirection(dir());
        scroll.setFillViewport(true);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutDirection(dir());
        content.setPadding(Ui.dp(this, 14), Ui.dp(this, 14),
                Ui.dp(this, 14), Ui.dp(this, 28));

        content.addView(headerCard(), Ui.matchWrap(this, 0));
        noteView = Ui.text(this, "", 13.5f, Ui.ACCENT, true);
        content.addView(noteView, Ui.matchWrap(this, 8));

        content.addView(accountSection(), Ui.matchWrap(this, 10));
        content.addView(personaSection(), Ui.matchWrap(this, 10));
        content.addView(languageSection(), Ui.matchWrap(this, 10));
        content.addView(customPromptSection(), Ui.matchWrap(this, 10));
        content.addView(providersSection(), Ui.matchWrap(this, 10));
        content.addView(permissionsSection(), Ui.matchWrap(this, 10));
        content.addView(bubbleSection(), Ui.matchWrap(this, 10));
        content.addView(gesturesSection(), Ui.matchWrap(this, 10));
        content.addView(launchSection(), Ui.matchWrap(this, 10));
        content.addView(memorySection(), Ui.matchWrap(this, 10));
        content.addView(performanceSection(), Ui.matchWrap(this, 10));
        content.addView(privacySection(), Ui.matchWrap(this, 10));
        content.addView(aboutSection(), Ui.matchWrap(this, 10));

        scroll.addView(content);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        Ui.animateIn(content);
    }

    private LinearLayout headerCard() {
        LinearLayout card = card();
        card.setPadding(Ui.dp(this, 18), Ui.dp(this, 16),
                Ui.dp(this, 18), Ui.dp(this, 16));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setLayoutDirection(dir());
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout headings = new LinearLayout(this);
        headings.setOrientation(LinearLayout.VERTICAL);
        headings.setLayoutDirection(dir());
        headings.addView(Ui.text(this,
                t("الإعدادات", "Settings"), 28, Ui.TEXT, true));
        headings.addView(Ui.text(this,
                t("خصّص تجربتك مع ماس",
                        "Personalise your MASS experience"),
                13.5f, Ui.MUTED, false));
        top.addView(headings, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button back = Ui.button(this, t("رجوع", "Back"),
                Ui.CARD2, Ui.TEXT);
        onClick(back, new Runnable() {
            @Override public void run() { finish(); }
        });
        top.addView(back);
        card.addView(top, Ui.matchWrap(this, 0));

        // Fox profile card (v19 reference).
        LinearLayout profile = new LinearLayout(this);
        profile.setOrientation(LinearLayout.HORIZONTAL);
        profile.setLayoutDirection(dir());
        profile.setGravity(Gravity.CENTER_VERTICAL);
        profile.setBackground(Ui.glassCard(26, this));
        profile.setPadding(Ui.dp(this, 16), Ui.dp(this, 12),
                Ui.dp(this, 16), Ui.dp(this, 12));
        profile.setElevation(Ui.dp(this, 4));
        MascotView mascot = new MascotView(this);
        mascot.setState(FloatingService.state());
        mascot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ((MascotView) v).play();
                Ui.feedback(v);
            }
        });
        profile.addView(mascot, new LinearLayout.LayoutParams(
                Ui.dp(this, 96), Ui.dp(this, 96)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutDirection(dir());
        titles.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        final TextView nameView = Ui.text(this, "", 24,
                Ui.TEXT, true);
        titles.addView(nameView);
        TextView badge = Ui.text(this, "✦ M A S S", 12.5f,
                Ui.ACCENT, true);
        badge.setBackground(Ui.roundedStroke(Ui.CARD2,
                Ui.STROKE_SOFT, 1, 999, this));
        badge.setPadding(Ui.dp(this, 12), Ui.dp(this, 4),
                Ui.dp(this, 12), Ui.dp(this, 4));
        LinearLayout.LayoutParams badgeParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeParams.topMargin = Ui.dp(this, 4);
        titles.addView(badge, badgeParams);
        final TextView subtitle = Ui.text(this, "", 13,
                Ui.MUTED, false);
        titles.addView(subtitle, Ui.matchWrap(this, 6));
        refreshers.add(new Runnable() {
            @Override public void run() {
                nameView.setText(PlatformSettings.assistantName(
                        SettingsActivity.this));
                subtitle.setText(t("مساعدك الذكي دائماً · MZOU/7 AI",
                        "Your smart assistant · MZOU/7 AI"));
            }
        });
        profile.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(profile, Ui.matchWrap(this, 14));
        return card;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(dir());
        card.setBackground(Ui.glassSoft(28, this));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 6),
                Ui.dp(this, 16), Ui.dp(this, 14));
        card.setElevation(Ui.dp(this, 6));
        return card;
    }

    private String sectionIconKind(String id) {
        if ("account".equals(id)) return "account";
        if ("persona".equals(id)) return "wave";
        if ("language".equals(id)) return "globe";
        if ("prompt".equals(id)) return "pen";
        if ("providers".equals(id)) return "brain";
        if ("permissions".equals(id)) return "shield";
        if ("bubble".equals(id)) return "bubble";
        if ("gestures".equals(id)) return "gesture";
        if ("launch".equals(id)) return "rocket";
        if ("memory".equals(id)) return "memory";
        if ("performance".equals(id)) return "battery";
        if ("privacy".equals(id)) return "lock";
        if ("about".equals(id)) return "info";
        return "sparkle";
    }

    private int sectionIconTint(String id) {
        if ("account".equals(id)) return 0xFFB57E42;
        if ("persona".equals(id)) return 0xFFD29A63;
        if ("language".equals(id)) return 0xFF9AA3B2;
        if ("prompt".equals(id)) return 0xFFC68B59;
        if ("providers".equals(id)) return 0xFF8A5527;
        if ("permissions".equals(id)) return 0xFF7D9B76;
        if ("bubble".equals(id)) return 0xFFB57E42;
        if ("gestures".equals(id)) return 0xFFD29A63;
        if ("launch".equals(id)) return 0xFFA96A38;
        if ("memory".equals(id)) return 0xFFC08552;
        if ("performance".equals(id)) return 0xFFE0A968;
        if ("privacy".equals(id)) return 0xFF7E93B8;
        return 0xFFB57E42;
    }

    /**
     * Collapsible phone-settings section. Returns the body to fill;
     * the section view itself is body.getParent() via the holder.
     * We return a wrapper whose second child is the body, and
     * callers add rows through {@link #bodyOf(LinearLayout)}.
     */
    private LinearLayout section(final String id, String icon,
                                 String titleAr, String titleEn,
                                 String subAr, String subEn) {
        LinearLayout wrapper = card();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setLayoutDirection(dir());
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        header.setClickable(true);
        header.setFocusable(true);

        android.widget.ImageView iconView = Ui.iconTile(this,
                sectionIconKind(id), sectionIconTint(id));
        header.addView(iconView, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutDirection(dir());
        titles.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        titles.addView(Ui.text(this, t(titleAr, titleEn),
                17.5f, Ui.TEXT, true));
        if (subAr != null) {
            titles.addView(Ui.text(this, t(subAr, subEn),
                    12.5f, Ui.MUTED, false));
        }
        header.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final TextView chevron = Ui.text(this, "", 18, Ui.MUTED, true);
        header.addView(chevron);
        wrapper.addView(header, Ui.matchWrap(this, 0));

        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(dir());
        wrapper.addView(body, Ui.matchWrap(this, 2));

        final Runnable apply = new Runnable() {
            @Override public void run() {
                boolean open = expanded.contains(id);
                body.setVisibility(open ? View.VISIBLE : View.GONE);
                chevron.setText(open ? "▾" : (en() ? "▸" : "◂"));
            }
        };
        apply.run();
        onClick(header, new Runnable() {
            @Override public void run() {
                if (expanded.contains(id)) expanded.remove(id);
                else expanded.add(id);
                apply.run();
            }
        });
        wrapper.setTag(body);
        return wrapper;
    }

    private LinearLayout bodyOf(LinearLayout sectionWrapper) {
        return (LinearLayout) sectionWrapper.getTag();
    }

    private void addNote(LinearLayout body, String ar, String enText) {
        body.addView(Ui.text(this, t(ar, enText), 13, Ui.MUTED, false),
                Ui.matchWrap(this, 8));
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.STROKE_SOFT);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Math.max(1, Ui.dp(this, 1)));
        p.topMargin = Ui.dp(this, 10);
        v.setLayoutParams(p);
        return v;
    }

    /** Title + subtitle on the start side, control at the end. */
    private LinearLayout rowShell(String titleAr, String titleEn,
                                  String subAr, String subEn) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(dir());
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setLayoutDirection(dir());
        titles.addView(Ui.text(this, t(titleAr, titleEn),
                15.5f, Ui.TEXT, true));
        if (subAr != null) {
            titles.addView(Ui.text(this, t(subAr, subEn),
                    12.5f, Ui.MUTED, false));
        }
        row.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void addToggle(LinearLayout body, String titleAr,
                           String titleEn, String subAr, String subEn,
                           final BoolGetter getter,
                           final BoolSetter setter,
                           final String noteOnAr, final String noteOnEn,
                           final String noteOffAr,
                           final String noteOffEn) {
        LinearLayout row = rowShell(titleAr, titleEn, subAr, subEn);
        final Button pill = Ui.button(this, "", Ui.CARD2, Ui.TEXT);
        pill.setMinHeight(Ui.dp(this, 40));
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                boolean on = getter.get();
                pill.setText(on ? "●  " + t("مفعّل", "On")
                        : "○  " + t("مطفأ", "Off"));
                pill.setTextColor(on ? Color.WHITE : Ui.MUTED);
                pill.setBackground(on
                        ? Ui.gradient(999, SettingsActivity.this)
                        : Ui.roundedStroke(Ui.CARD2, Ui.STROKE,
                                1, 999, SettingsActivity.this));
            }
        };
        refresh.run();
        refreshers.add(refresh);
        onClick(pill, new Runnable() {
            @Override public void run() {
                boolean next = !getter.get();
                setter.set(next);
                refresh.run();
                if (noteOnAr != null) {
                    note(next ? t(noteOnAr, noteOnEn)
                            : t(noteOffAr, noteOffEn), false);
                }
            }
        });
        row.addView(pill);
        body.addView(row, Ui.matchWrap(this, 12));
    }

    /** Row whose value button opens a single-choice dialog. */
    private void addChoice(LinearLayout body, String titleAr,
                           String titleEn, String subAr, String subEn,
                           final StringGetter valueLabel,
                           final Runnable openDialog) {
        LinearLayout row = rowShell(titleAr, titleEn, subAr, subEn);
        final Button value = Ui.button(this, "", Ui.CARD2, Ui.TEXT);
        value.setMinHeight(Ui.dp(this, 40));
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                value.setText(valueLabel.get() + "  ▾");
            }
        };
        refresh.run();
        refreshers.add(refresh);
        onClick(value, openDialog);
        row.addView(value);
        body.addView(row, Ui.matchWrap(this, 12));
    }

    private void addAction(LinearLayout body, String labelAr,
                           String labelEn, boolean primary,
                           Runnable action) {
        Button b = Ui.button(this, t(labelAr, labelEn),
                primary ? Ui.ACCENT : Ui.CARD2,
                primary ? Color.WHITE : Ui.TEXT);
        onClick(b, action);
        body.addView(b, Ui.matchWrap(this, 10));
    }

    /** Edit field + save button; save receives the raw text. */
    private void addEdit(LinearLayout body, String labelAr,
                         String labelEn, String hintAr, String hintEn,
                         String initial, boolean multiline,
                         String saveAr, String saveEn,
                         final StringSetter onSave) {
        body.addView(Ui.text(this, t(labelAr, labelEn),
                15, Ui.TEXT, true), Ui.matchWrap(this, 14));
        final EditText input = new EditText(this);
        input.setText(initial == null ? "" : initial);
        input.setHint(t(hintAr, hintEn));
        input.setTextColor(Ui.TEXT);
        input.setHintTextColor(Ui.MUTED);
        input.setTextSize(15);
        input.setBackground(Ui.roundedStroke(Ui.CARD, Ui.STROKE,
                1, 16, this));
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 10),
                Ui.dp(this, 14), Ui.dp(this, 10));
        input.setLayoutDirection(dir());
        input.setGravity(Gravity.START | Gravity.TOP);
        if (multiline) {
            input.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            input.setMinLines(3);
            input.setMaxLines(6);
        } else {
            input.setInputType(InputType.TYPE_CLASS_TEXT);
            input.setSingleLine(true);
        }
        body.addView(input, Ui.matchWrap(this, 6));
        Button save = Ui.button(this, t(saveAr, saveEn),
                Ui.CARD2, Ui.ACCENT);
        onClick(save, new Runnable() {
            @Override public void run() {
                onSave.set(input.getText().toString());
            }
        });
        body.addView(save, Ui.matchWrap(this, 8));
    }

    /** Single-choice dialog; labels/values are parallel arrays. */
    private void choose(String titleAr, String titleEn,
                        final String[] labels, final String[] values,
                        String currentValue,
                        final StringSetter onPick) {
        int checked = -1;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(currentValue)) checked = i;
        }
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle(t(titleAr, titleEn))
                .setSingleChoiceItems(labels, checked,
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    DialogInterface d, int which) {
                                d.dismiss();
                                onPick.set(values[which]);
                                onResume();
                            }
                        })
                .setNegativeButton(t("إلغاء", "Cancel"), null)
                .show();
    }

    private void confirm(String titleAr, String titleEn,
                         String msgAr, String msgEn,
                         String yesAr, String yesEn,
                         final Runnable onYes) {
        new AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle(t(titleAr, titleEn))
                .setMessage(t(msgAr, msgEn))
                .setPositiveButton(t(yesAr, yesEn),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    DialogInterface d, int w) {
                                onYes.run();
                                onResume();
                            }
                        })
                .setNegativeButton(t("إلغاء", "Cancel"), null)
                .show();
    }

    // ------------------------------------------------------------------
    // 1) Account — Google label only, honest OAuth limits
    // ------------------------------------------------------------------

    private LinearLayout accountSection() {
        LinearLayout s = section("account", "👤",
                "الحساب", "Account",
                "حسابك المحلي وحساب Google على الجهاز",
                "Your local account and Google on this device");
        LinearLayout body = bodyOf(s);

        final TextView localCurrent = Ui.text(this, "", 15,
                Ui.TEXT, true);
        body.addView(localCurrent, Ui.matchWrap(this, 8));
        refreshers.add(new Runnable() {
            @Override public void run() {
                localCurrent.setText(LocalAccount.isSignedIn(
                        SettingsActivity.this)
                        ? LocalAccount.name(SettingsActivity.this)
                                + "\n" + LocalAccount.email(
                                        SettingsActivity.this)
                        : LocalAccount.hasAccount(
                                SettingsActivity.this)
                                ? t("حساب محلي موجود، مو داخل هلق",
                                        "Local account exists, "
                                                + "signed out")
                                : t("لا حساب محلي بعد",
                                        "No local account yet"));
            }
        });
        addAction(body,
                "تسجيل الدخول / إنشاء حساب محلي",
                "Sign in / create a local account", true,
                new Runnable() {
                    @Override public void run() {
                        startActivity(new Intent(
                                SettingsActivity.this,
                                LoginActivity.class));
                    }
                });
        addNote(body,
                "الحساب المحلي حقيقي على هاتفك وكلمة سره "
                        + "محفوظة مشفرة محلياً. المزامنة "
                        + "السحابية ودخول Google الكامل بدهما "
                        + "خادماً وإعدادات مطوّر رسمية مو "
                        + "موجودة، فما في ادعاء مزامنة.",
                "The local account is real on your phone "
                        + "with an encrypted password hash. "
                        + "Cloud sync and full Google sign-in "
                        + "need a server and official developer "
                        + "credentials that do not exist yet.");

        final TextView current = Ui.text(this, "", 15, Ui.TEXT, true);
        body.addView(current, Ui.matchWrap(this, 8));
        refreshers.add(new Runnable() {
            @Override public void run() {
                String email = PlatformSettings.googleAccountEmail(
                        SettingsActivity.this);
                String name = PlatformSettings.googleAccountName(
                        SettingsActivity.this);
                current.setText(email.isEmpty()
                        ? t("لا حساب مختار بعد", "No account chosen yet")
                        : (name.isEmpty() ? email
                                : name + "\n" + email));
            }
        });

        addAction(body, "اختيار حساب Google من الجهاز",
                "Choose a Google account on this device", true,
                new Runnable() {
                    @Override public void run() {
                        pickGoogleAccount();
                    }
                });
        addAction(body, "إزالة الحساب المختار",
                "Remove chosen account", false, new Runnable() {
                    @Override public void run() {
                        PlatformSettings.clearGoogleAccount(
                                SettingsActivity.this);
                        note(t("أزلت الحساب المختار من المنصة.",
                                "Removed the chosen account."),
                                false);
                        onResume();
                    }
                });

        addEdit(body, "أو اكتب البريد يدوياً (للعرض فقط)",
                "Or type the email manually (display only)",
                "example@gmail.com", "example@gmail.com",
                PlatformSettings.googleAccountEmail(this), false,
                "حفظ البريد", "Save email", new StringSetter() {
                    @Override public void set(String value) {
                        if (PlatformSettings.setGoogleAccount(
                                SettingsActivity.this, value, "")) {
                            note(t("حفظت البريد كاسم عرض للحساب.",
                                    "Saved the email as the "
                                            + "account label."), false);
                        } else {
                            note(t("هاد مش بريد صالح. اكتبه مثل "
                                            + "example@gmail.com",
                                    "That is not a valid email."),
                                    true);
                        }
                        onResume();
                    }
                });

        addNote(body,
                "بصراحة: الاختيار من منتقي النظام بيحفظ البريد "
                        + "كاسم/هوية عرض فقط داخل المنصة. ما في "
                        + "كلمة مرور بتنطلب أو بتنحفظ، وما في "
                        + "مزامنة Google فعلية (بريد/تقويم/ملفات) "
                        + "من هون: الدخول الكامل OAuth بيحتاج "
                        + "Client ID من حساب مطوّر مسجّل باسم "
                        + "التطبيق، وهو غير موجود بهالنسخة. "
                        + "لما يتوفر، هاد القسم هو مكان ربطه.",
                "Honestly: the system picker only stores the email "
                        + "as a display identity inside the platform. "
                        + "No password is requested or stored, and "
                        + "there is no real Google sync (mail/"
                        + "calendar/files) from here: full OAuth "
                        + "needs a developer Client ID registered "
                        + "for this app, which this build does not "
                        + "have. When it exists, this is where it "
                        + "will connect.");
        return s;
    }

    private void pickGoogleAccount() {
        try {
            Intent chooser = AccountManager.newChooseAccountIntent(
                    null, null, new String[]{"com.google"},
                    null, null, null, null);
            startActivityForResult(chooser, REQ_ACCOUNT);
            return;
        } catch (Exception ignored) {
            // Fall through to the direct list below.
        }
        try {
            Account[] accounts = AccountManager.get(this)
                    .getAccountsByType("com.google");
            if (accounts == null || accounts.length == 0) {
                note(t("ما في حساب Google مسجّل على الجهاز، أو "
                                + "النظام ما سمح بقراءته. أضف حساباً "
                                + "من إعدادات الهاتف ← الحسابات، أو "
                                + "اكتب البريد يدوياً تحت.",
                        "No Google account on this device, or the "
                                + "system blocked reading it. Add one "
                                + "in phone Settings → Accounts, or "
                                + "type the email below."), true);
                return;
            }
            final String[] emails = new String[accounts.length];
            for (int i = 0; i < accounts.length; i++) {
                emails[i] = accounts[i].name;
            }
            choose("اختر حساب Google", "Choose a Google account",
                    emails, emails,
                    PlatformSettings.googleAccountEmail(this),
                    new StringSetter() {
                        @Override public void set(String value) {
                            PlatformSettings.setGoogleAccount(
                                    SettingsActivity.this, value, "");
                            note(t("اخترت حساب Google: ",
                                    "Google account: ") + value,
                                    false);
                        }
                    });
        } catch (SecurityException e) {
            note(t("النظام منع قراءة الحسابات مباشرة. استخدم "
                            + "منتقي الحساب أو اكتب البريد يدوياً.",
                    "The system blocked reading accounts directly. "
                            + "Use the account picker or type the "
                            + "email manually."), true);
        }
    }

    // ------------------------------------------------------------------
    // 2) Persona & voice
    // ------------------------------------------------------------------

    private LinearLayout personaSection() {
        LinearLayout s = section("persona", "🎙",
                "الشخصية والصوت", "Persona & voice",
                "اسم النموذج، اسمك، الصوت ونداء الاسم",
                "Assistant name, your name, voice, wake name");
        LinearLayout body = bodyOf(s);

        addEdit(body, "اسم النموذج (تناديه فيه)",
                "Assistant name (what you call it)",
                "سبعة", "e.g. Seven",
                PlatformSettings.assistantName(this), false,
                "حفظ الاسم", "Save name", new StringSetter() {
                    @Override public void set(String value) {
                        String saved = PlatformSettings
                                .setAssistantName(
                                        SettingsActivity.this, value);
                        if (saved.isEmpty()) {
                            note(t("الاسم لازم يكون قصيراً "
                                            + "(كلمة إلى ثلاث كلمات، "
                                            + "بدون أرقام).",
                                    "Name must be short (1-3 words, "
                                            + "no digits)."), true);
                            return;
                        }
                        WakeListenerService.onNameChanged(
                                SettingsActivity.this, saved);
                        note(t("صار اسمي «" + saved + "». إذا نداء "
                                        + "الاسم مفعّل، علّمني صوت "
                                        + "الاسم الجديد من الشاشة "
                                        + "الرئيسية ⚙️.",
                                "My name is now “" + saved + "”. "
                                        + "If wake-by-name is on, "
                                        + "teach the new name from "
                                        + "the main screen ⚙️."),
                                false);
                        onResume();
                    }
                });

        addEdit(body, "اسم يناديك فيه النموذج",
                "Name the assistant calls you",
                "مثال: أبو السبعة", "e.g. Captain",
                PlatformSettings.userCallName(this), false,
                "حفظ اسمك", "Save your name", new StringSetter() {
                    @Override public void set(String value) {
                        String saved = PlatformSettings
                                .setUserCallName(
                                        SettingsActivity.this, value);
                        note(saved.isEmpty()
                                ? t("مسحت الاسم؛ رح أناديك بدون "
                                        + "اسم خاص.",
                                        "Cleared; no special name.")
                                : t("تمام، رح أناديك «" + saved
                                        + "».",
                                        "OK, I will call you “"
                                                + saved + "”."),
                                false);
                    }
                });

        body.addView(divider());
        addChoice(body, "الصوت", "Voice",
                "كريم الأردني هو العربي المجاني الوحيد",
                "Kareem (Jordanian) is the only free Arabic voice",
                new StringGetter() {
                    @Override public String get() {
                        VoiceEngine.Settings vs = PlatformSettings
                                .voiceSettings(SettingsActivity.this);
                        for (VoiceEngine.Voice v
                                : VoiceEngine.VOICES) {
                            if (v.id.equals(vs.voiceId)) {
                                return v.labelArabic;
                            }
                        }
                        return vs.voiceId;
                    }
                }, new Runnable() {
                    @Override public void run() {
                        String[] labels =
                                new String[VoiceEngine.VOICES.length];
                        String[] values =
                                new String[VoiceEngine.VOICES.length];
                        for (int i = 0;
                             i < VoiceEngine.VOICES.length; i++) {
                            labels[i] =
                                    VoiceEngine.VOICES[i].labelArabic;
                            values[i] = VoiceEngine.VOICES[i].id;
                        }
                        choose("اختر الصوت", "Choose a voice",
                                labels, values,
                                PlatformSettings.voiceSettings(
                                        SettingsActivity.this).voiceId,
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        VoiceEngine.Settings vs =
                                                PlatformSettings
                                                        .voiceSettings(
                                                                SettingsActivity.this);
                                        vs.voiceId = value;
                                        PlatformSettings
                                                .saveVoiceSettings(
                                                        SettingsActivity.this,
                                                        vs);
                                        note(t("غيّرت الصوت.",
                                                "Voice changed."),
                                                false);
                                    }
                                });
                    }
                });

        // v29: voice gender male/female + instant preview.
        addChoice(body, "صوت المحادثة: ذكر / أنثى",
                "Conversation voice: male / female",
                "بيتطبق فوراً على المحادثة الصوتية وكل لغة",
                "Applies instantly to voice chat, every language",
                new StringGetter() {
                    @Override public String get() {
                        return "female".equals(PlatformSettings
                                .voiceSettings(
                                        SettingsActivity.this)
                                .gender)
                                ? t("أنثى", "Female")
                                : t("ذكر", "Male");
                    }
                }, new Runnable() {
                    @Override public void run() {
                        choose("صوت المحادثة",
                                "Conversation voice",
                                new String[]{t("ذكر", "Male"),
                                        t("أنثى", "Female")},
                                new String[]{"male", "female"},
                                PlatformSettings.voiceSettings(
                                        SettingsActivity.this)
                                        .gender,
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        VoiceEngine.Settings vs =
                                                PlatformSettings
                                                        .voiceSettings(
                                                                SettingsActivity.this);
                                        vs.gender = value;
                                        PlatformSettings
                                                .saveVoiceSettings(
                                                        SettingsActivity.this,
                                                        vs);
                                        note(t("صار الصوت "
                                                        + ("female"
                                                                .equals(value)
                                                                ? "أنثى."
                                                                : "ذكر."),
                                                "Voice gender "
                                                        + "changed."),
                                                false);
                                        previewVoice();
                                    }
                                });
                    }
                });

        addAction(body, "اسمع الصوت هلا (معاينة)",
                "Preview voice now", false, new Runnable() {
                    @Override public void run() {
                        previewVoice();
                    }
                });

        // v29: reply language auto (user's language/dialect)
        // or fixed.
        addChoice(body, "لغة ولهجة الرد",
                "Reply language & dialect",
                "تلقائي: بيرد بنفس لغتك ولهجتك وبيبدّل معك",
                "Auto: replies in your language/dialect",
                new StringGetter() {
                    @Override public String get() {
                        String mode = PlatformSettings
                                .replyLanguageMode(
                                        SettingsActivity.this);
                        for (int i = 0;
                             i < LanguageSense.FIXED_CODES.length;
                             i++) {
                            if (LanguageSense.FIXED_CODES[i]
                                    .equals(mode)) {
                                return LanguageSense
                                        .FIXED_LABELS_AR[i];
                            }
                        }
                        return LanguageSense.FIXED_LABELS_AR[0];
                    }
                }, new Runnable() {
                    @Override public void run() {
                        choose("لغة ولهجة الرد",
                                "Reply language",
                                LanguageSense.FIXED_LABELS_AR,
                                LanguageSense.FIXED_CODES,
                                PlatformSettings.replyLanguageMode(
                                        SettingsActivity.this),
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings
                                                .setReplyLanguageMode(
                                                        SettingsActivity.this,
                                                        value);
                                        note(t("تمام، لغة الرد: "
                                                        + value,
                                                "Reply language: "
                                                        + value),
                                                false);
                                    }
                                });
                    }
                });

        addChoice(body, "سرعة النطق", "Speech speed", null, null,
                new StringGetter() {
                    @Override public String get() {
                        return PlatformSettings.voiceSettings(
                                SettingsActivity.this).speed + "×";
                    }
                }, new Runnable() {
                    @Override public void run() {
                        chooseSteps("سرعة النطق", "Speech speed",
                                new double[]{0.75, 0.9, 0.98, 1.0,
                                        1.15, 1.3},
                                PlatformSettings.voiceSettings(
                                        SettingsActivity.this).speed,
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        VoiceEngine.Settings vs =
                                                PlatformSettings
                                                        .voiceSettings(
                                                                SettingsActivity.this);
                                        vs.speed = Double
                                                .parseDouble(value);
                                        PlatformSettings
                                                .saveVoiceSettings(
                                                        SettingsActivity.this,
                                                        vs);
                                    }
                                });
                    }
                });

        addChoice(body, "نبرة الصوت", "Voice pitch", null, null,
                new StringGetter() {
                    @Override public String get() {
                        return String.valueOf(PlatformSettings
                                .voiceSettings(SettingsActivity.this)
                                .pitch);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        chooseSteps("نبرة الصوت", "Voice pitch",
                                new double[]{0.85, 0.98, 1.0, 1.15},
                                PlatformSettings.voiceSettings(
                                        SettingsActivity.this).pitch,
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        VoiceEngine.Settings vs =
                                                PlatformSettings
                                                        .voiceSettings(
                                                                SettingsActivity.this);
                                        vs.pitch = Double
                                                .parseDouble(value);
                                        PlatformSettings
                                                .saveVoiceSettings(
                                                        SettingsActivity.this,
                                                        vs);
                                    }
                                });
                    }
                });

        addToggle(body, "الصوت المستقل (سحابي بموافقتك)",
                "Independent cloud voice (with your consent)",
                "التسجيل يُفرّغ والنص يُنطق بخدمات مجانية",
                "Audio is transcribed and replies spoken by free "
                        + "services",
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings.voiceCloudConsent(
                                SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        if (!value) {
                            PlatformSettings.setVoiceCloudConsent(
                                    SettingsActivity.this, false);
                            note(t("أوقفت الصوت المستقل؛ صوت "
                                            + "النظام هو الاحتياط.",
                                    "Cloud voice off; system voice "
                                            + "is the fallback."),
                                    false);
                            onResume();
                            return;
                        }
                        confirm("موافقة الصوت المستقل",
                                "Cloud voice consent",
                                "عند التفعيل: تسجيلك الصوتي "
                                        + "يُرسل لخدمة تفريغ مجانية، "
                                        + "ونص الرد يُرسل لخدمة نطق "
                                        + "مجانية بصوت كريم الأردني، "
                                        + "وكلاهما يحتاج إنترنت. "
                                        + "حدود مجانية يومية قد "
                                        + "تُستنفد، وعندها يرجع صوت "
                                        + "النظام مع إعلان.",
                                "When on: your recording goes to a "
                                        + "free transcription service "
                                        + "and reply text to a free "
                                        + "speech service (Kareem). "
                                        + "Both need internet; free "
                                        + "daily limits may run out, "
                                        + "then the system voice "
                                        + "takes over with a notice.",
                                "موافق، فعّل", "Agree, turn on",
                                new Runnable() {
                                    @Override public void run() {
                                        PlatformSettings
                                                .setVoiceCloudConsent(
                                                        SettingsActivity.this,
                                                        true);
                                        note(t("فعّلت الصوت "
                                                        + "المستقل.",
                                                "Cloud voice on."),
                                                false);
                                    }
                                });
                    }
                }, null, null, null, null);

        body.addView(divider());
        addToggle(body, "نداء الاسم والتطبيق مسكّر",
                "Wake by name while the app is closed",
                "مستمع صغير محلي؛ المحرك نايم حتى تناديه",
                "Tiny local listener; engine sleeps until called",
                new BoolGetter() {
                    @Override public boolean get() {
                        // v18: the switch shows the user's intent;
                        // the status note below says honestly
                        // whether it is actually listening.
                        return WakeWordEngine.enabled(
                                SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        if (!value) {
                            WakeListenerService.stop(
                                    SettingsActivity.this);
                            note(t("وقفت مستمع النداء.",
                                    "Wake listener stopped."),
                                    false);
                            onResume();
                            return;
                        }
                        String name = PlatformSettings
                                .assistantName(SettingsActivity.this);
                        if (!WakeWordEngine.hasTemplatesFor(
                                SettingsActivity.this, name)) {
                            note(t("بدّه تعليم صوت الاسم أولاً "
                                            + "(3 مرات) من الشاشة "
                                            + "الرئيسية ⚙️ ← «علّمني "
                                            + "صوت الاسم».",
                                    "Teach the name first (3 "
                                            + "samples) from the main "
                                            + "screen ⚙️."), true);
                            onResume();
                            return;
                        }
                        confirm("تفعيل نداء الاسم؟",
                                "Enable wake by name?",
                                WakeListenerService
                                        .honestExplanationAr(name),
                                WakeListenerService
                                        .honestExplanationAr(name),
                                "موافق، فعّل", "Agree, turn on",
                                new Runnable() {
                                    @Override public void run() {
                                        WakeWordEngine.setEnabled(
                                                SettingsActivity.this,
                                                true);
                                        boolean started =
                                                WakeListenerService
                                                        .start(SettingsActivity.this);
                                        note(started
                                                ? t("فعّلت مستمع "
                                                        + "النداء.",
                                                        "Wake listener "
                                                                + "on.")
                                                : t("ما قدرت أشغّل "
                                                        + "المستمع. تأكد "
                                                        + "من إذن "
                                                        + "الميكروفون.",
                                                        "Could not "
                                                                + "start "
                                                                + "the "
                                                                + "listener. "
                                                                + "Check "
                                                                + "mic "
                                                                + "permission."),
                                                !started);
                                    }
                                });
                    }
                }, null, null, null, null);

        addNote(body, WakeListenerService.diagnoseAr(this),
                WakeListenerService.diagnoseAr(this));
        addAction(body, "علّمني صوت الاسم (الشاشة الرئيسية)",
                "Teach the wake name (main screen)", false,
                new Runnable() {
                    @Override public void run() {
                        startActivity(new Intent(
                                SettingsActivity.this,
                                MainActivity.class));
                    }
                });
        addChoice(body, "حساسية النداء", "Wake sensitivity",
                null, null, new StringGetter() {
                    @Override public String get() {
                        return WakeWordEngine.sensitivityLabelAr(
                                WakeWordEngine.sensitivity(
                                        SettingsActivity.this));
                    }
                }, new Runnable() {
                    @Override public void run() {
                        double[] steps = {0.7, 0.85, 1.0};
                        String[] labels = new String[steps.length];
                        String[] values = new String[steps.length];
                        for (int i = 0; i < steps.length; i++) {
                            labels[i] = WakeWordEngine
                                    .sensitivityLabelAr(steps[i]);
                            values[i] = String.valueOf(steps[i]);
                        }
                        choose("حساسية النداء", "Wake sensitivity",
                                labels, values,
                                String.valueOf(WakeWordEngine
                                        .sensitivity(
                                                SettingsActivity.this)),
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        WakeWordEngine
                                                .setSensitivity(
                                                        SettingsActivity.this,
                                                        Double.parseDouble(
                                                                value));
                                        if (WakeWordEngine.enabled(
                                                SettingsActivity.this)) {
                                            WakeListenerService.stop(
                                                    SettingsActivity.this);
                                            WakeWordEngine.setEnabled(
                                                    SettingsActivity.this,
                                                    true);
                                            WakeListenerService.start(
                                                    SettingsActivity.this);
                                        }
                                    }
                                });
                    }
                });
        return s;
    }

    private void chooseSteps(String titleAr, String titleEn,
                             double[] steps, double current,
                             StringSetter onPick) {
        String[] labels = new String[steps.length];
        String[] values = new String[steps.length];
        for (int i = 0; i < steps.length; i++) {
            labels[i] = steps[i] + "×";
            values[i] = String.valueOf(steps[i]);
        }
        choose(titleAr, titleEn, labels, values,
                String.valueOf(current), onPick);
    }

    // ------------------------------------------------------------------
    // 3) Language
    // ------------------------------------------------------------------

    private LinearLayout languageSection() {
        LinearLayout s = section("language", "🌐",
                "اللغة", "Language",
                "لغة المنصة والردود", "Platform and reply language");
        LinearLayout body = bodyOf(s);
        addChoice(body, "لغة المنصة", "Platform language",
                "العربية (RTL) أو English (LTR)",
                "Arabic (RTL) or English (LTR)",
                new StringGetter() {
                    @Override public String get() {
                        return en() ? "English" : "العربية";
                    }
                }, new Runnable() {
                    @Override public void run() {
                        choose("لغة المنصة", "Platform language",
                                new String[]{"العربية", "English"},
                                new String[]{
                                        PlatformSettings.Pure.LANG_AR,
                                        PlatformSettings.Pure.LANG_EN},
                                lang, new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings.setLanguage(
                                                SettingsActivity.this,
                                                value);
                                        buildUi();
                                        note(t("صارت لغة المنصة "
                                                        + "العربية.",
                                                "Platform language "
                                                        + "is now "
                                                        + "English."),
                                                false);
                                    }
                                });
                    }
                });
        // v16: white screen / black screen, saved, applies now.
        addChoice(body, "مظهر الشاشة", "Screen appearance",
                "شاشة بيضاء أو شاشة سوداء بكل الواجهات",
                "White screen or black screen everywhere",
                new StringGetter() {
                    @Override public String get() {
                        return PlatformSettings.darkTheme(
                                SettingsActivity.this)
                                ? t("شاشة سوداء", "Black screen")
                                : t("شاشة بيضاء", "White screen");
                    }
                }, new Runnable() {
                    @Override public void run() {
                        choose("مظهر الشاشة", "Screen appearance",
                                new String[]{
                                        t("شاشة بيضاء",
                                                "White screen"),
                                        t("شاشة سوداء",
                                                "Black screen")},
                                new String[]{"light", "dark"},
                                PlatformSettings.darkTheme(
                                        SettingsActivity.this)
                                        ? "dark" : "light",
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings.setDarkTheme(
                                                SettingsActivity.this,
                                                "dark".equals(value));
                                        buildUi();
                                        note(t("صارت الشاشة "
                                                        + ("dark".equals(
                                                                value)
                                                                ? "سوداء."
                                                                : "بيضاء."),
                                                "Screen is now "
                                                        + value + "."),
                                                false);
                                    }
                                });
                    }
                });
        addNote(body,
                "اللغة تنطبق على هالشاشة فوراً، وتدخل ببرومبت "
                        + "النموذج (لغة الرد). باقي الشاشات تتبعها "
                        + "عند ربطها بنفس الإعداد.",
                "Applies to this screen immediately and to the "
                        + "model prompt (reply language). Other "
                        + "screens follow when wired to the same "
                        + "setting.");
        return s;
    }

    // ------------------------------------------------------------------
    // 4) Custom prompt
    // ------------------------------------------------------------------

    private LinearLayout customPromptSection() {
        LinearLayout s = section("prompt", "✍️",
                "البرومبت المخصص", "Custom prompt",
                "تعليمات ثابتة للنموذج بكل محادثة",
                "Standing instructions for every chat");
        LinearLayout body = bodyOf(s);
        addEdit(body, "تعليماتك للنموذج", "Your instructions",
                "مثال: رد دائماً باختصار، وخاطبني كمهندس…",
                "e.g. Always be brief, talk to me like an "
                        + "engineer…",
                PlatformSettings.customPrompt(this), true,
                "حفظ البرومبت", "Save prompt", new StringSetter() {
                    @Override public void set(String value) {
                        String saved = PlatformSettings
                                .setCustomPrompt(
                                        SettingsActivity.this, value);
                        note(saved.isEmpty()
                                ? t("مسحت البرومبت المخصص.",
                                        "Custom prompt cleared.")
                                : t("حفظت البرومبت (" + saved.length()
                                                + " حرف).",
                                        "Prompt saved ("
                                                + saved.length()
                                                + " chars)."),
                                false);
                    }
                });
        addAction(body, "جرّب الشخصية هلا (معاينة فورية)",
                "Test the persona now", false,
                new Runnable() {
                    @Override public void run() {
                        note(t("عم جرّب الشخصية…",
                                "Testing persona…"), false);
                        new Thread(new Runnable() {
                            @Override public void run() {
                                ModelAi.Result r = ModelAi
                                        .generate(
                                                SettingsActivity.this,
                                                PlatformSettings
                                                        .systemPrompt(
                                                                SettingsActivity.this),
                                                "المستخدم: هلا، كيفك؟ "
                                                        + "احكيلي بجملة "
                                                        + "وحدة كيف رح "
                                                        + "تحكي معي من هلا.",
                                                null);
                                final String sample =
                                        r.text == null
                                                || r.text.trim()
                                                        .isEmpty()
                                                ? "هلا أخوي، كيف حالك؟ "
                                                        + "أنا هون جنبك."
                                                : ChatText.forChat(
                                                        r.text.trim());
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        new AlertDialog.Builder(
                                                SettingsActivity.this,
                                                R.style.DialogTheme)
                                                .setTitle(t(
                                                        "هيك صرت أحكي",
                                                        "How I talk now"))
                                                .setMessage(sample)
                                                .setPositiveButton(
                                                        t("تمام", "OK"),
                                                        null)
                                                .show();
                                    }
                                });
                            }
                        }, "mzou7-persona-test").start();
                    }
                });
        addAction(body, "إعادة الشخصية للافتراضي الودي",
                "Reset persona to friendly default", false,
                new Runnable() {
                    @Override public void run() {
                        PlatformSettings.setCustomPrompt(
                                SettingsActivity.this, "");
                        note(t("رجعت الشخصية للافتراضي الودي. "
                                        + "سكّر الإعدادات وافتحها "
                                        + "لتشوف الحقل فاضي.",
                                        "Persona reset to the "
                                                + "friendly default."),
                                false);
                    }
                });
        addAction(body, "معاينة برومبت النظام الكامل",
                "Preview the full system prompt", false,
                new Runnable() {
                    @Override public void run() {
                        new AlertDialog.Builder(
                                SettingsActivity.this,
                                R.style.DialogTheme)
                                .setTitle(t("برومبت النظام",
                                        "System prompt"))
                                .setMessage(PlatformSettings
                                        .systemPrompt(
                                                SettingsActivity.this))
                                .setPositiveButton(t("تمام", "OK"),
                                        null)
                                .show();
                    }
                });
        addNote(body,
                "البرومبت المخصص بينضاف فوق الشخصية واللغة واسمك، "
                        + "بس ما بيقدر يلغي الصدق أو السلامة أو "
                        + "طلب موافقتك قبل الأفعال الحساسة. الحد "
                        + "الأقصى 2000 حرف.",
                "Your prompt is added on top of persona, language "
                        + "and your name, but it cannot cancel "
                        + "honesty, safety, or approval before "
                        + "sensitive actions. Max 2000 chars.");
        return s;
    }

    // ------------------------------------------------------------------
    // 5) Models & providers
    // ------------------------------------------------------------------

    private LinearLayout providersSection() {
        LinearLayout s = section("providers", "🧠",
                "النماذج والمزودون", "Models & providers",
                "المزود المفضل وسلسلة المجاني",
                "Preferred provider and the free chain");
        LinearLayout body = bodyOf(s);

        addChoice(body, "المزود المفضل", "Preferred provider",
                "تلقائي = سلسلة مجانية بدون مفتاح",
                "Auto = free keyless chain",
                new StringGetter() {
                    @Override public String get() {
                        return ProviderRouter.modeLabel(
                                PlatformSettings.preferredProvider(
                                        SettingsActivity.this));
                    }
                }, new Runnable() {
                    @Override public void run() {
                        String[] values = {
                                ProviderRouter.MODE_AUTO,
                                ProviderRouter.MODE_KILO,
                                ProviderRouter.MODE_OVH,
                                ProviderRouter.MODE_GEMINI};
                        String[] labels = new String[values.length];
                        for (int i = 0; i < values.length; i++) {
                            labels[i] =
                                    ProviderRouter.modeLabel(values[i]);
                        }
                        choose("المزود المفضل",
                                "Preferred provider", labels, values,
                                PlatformSettings.preferredProvider(
                                        SettingsActivity.this),
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings
                                                .setPreferredProvider(
                                                        SettingsActivity.this,
                                                        value);
                                        note(t("المزود: ",
                                                "Provider: ")
                                                + ProviderRouter
                                                        .modeLabel(value),
                                                false);
                                    }
                                });
                    }
                });

        final TextView status = Ui.text(this, "", 13.5f,
                Ui.MUTED, false);
        body.addView(status, Ui.matchWrap(this, 10));
        refreshers.add(new Runnable() {
            @Override public void run() {
                boolean hasKey = SecureKeyStore.hasKey(
                        SettingsActivity.this);
                String mode = PlatformSettings.preferredProvider(
                        SettingsActivity.this);
                StringBuilder sb = new StringBuilder();
                sb.append(t("الحالة: ", "Status: "))
                        .append(ProviderRouter.modeLabel(mode))
                        .append("\n");
                if (hasKey) {
                    sb.append(t("🔑 مفتاح Gemini محفوظ مشفّراً (",
                            "🔑 Gemini key stored encrypted ("))
                            .append(SecureKeyStore.maskedHint(
                                    SettingsActivity.this))
                            .append(")");
                    String model = SecureKeyStore.modelOverride(
                            SettingsActivity.this);
                    if (model.isEmpty()) {
                        model = SecureKeyStore.chosenModel(
                                SettingsActivity.this);
                    }
                    if (!model.isEmpty()) {
                        sb.append(t(" — النموذج: ", " — model: "))
                                .append(model);
                    }
                } else if (ProviderRouter.MODE_GEMINI.equals(mode)) {
                    sb.append(t("⚠️ وضع Gemini يحتاج مفتاحاً — "
                                    + "حطه من الشاشة الرئيسية ⚙️ "
                                    + "أو بدّل للمجاني التلقائي.",
                            "⚠️ Gemini mode needs a key — add it "
                                    + "from the main screen ⚙️ or "
                                    + "switch to free auto."));
                } else {
                    sb.append(t("بيشتغل فوراً بدون مفتاح: Kilo ثم "
                                    + "OVH ثم LLM7 ثم Pollinations، "
                                    + "والانتقال بينهم تلقائي عند "
                                    + "الحد/العطل.",
                            "Runs keyless right away: Kilo, "
                                    + "then OVH, LLM7, Pollinations, "
                                    + "with automatic fallback."));
                }
                status.setText(sb.toString());
            }
        });

        addEdit(body, "نموذج Gemini محدد (اختياري)",
                "Specific Gemini model (optional)",
                "اتركه فارغاً للاختيار التلقائي",
                "Leave empty for automatic choice",
                SecureKeyStore.modelOverride(this), false,
                "حفظ النموذج", "Save model", new StringSetter() {
                    @Override public void set(String value) {
                        SecureKeyStore.saveModelOverride(
                                SettingsActivity.this, value);
                        note(value == null || value.trim().isEmpty()
                                ? t("رجع اختيار النموذج تلقائياً.",
                                        "Model choice is automatic "
                                                + "again.")
                                : t("حفظت النموذج: " + value.trim(),
                                        "Model saved: "
                                                + value.trim()),
                                false);
                        onResume();
                    }
                });

        // v31 optional free-tier keys: stored encrypted on this
        // phone only, never shown again. Empty value clears a key.
        addNote(body,
                "مفاتيح مجانية اختيارية: إذا عندك مفتاح من أي مزود "
                        + "حطه هون وبيصير بديلاً إضافياً بعد المسارات "
                        + "بدون مفتاح. بينحفظ مشفّراً على هاتفك بس. "
                        + "Cloudflare: اكتب accountId|token.",
                "Optional free-tier keys: add any provider key and "
                        + "it becomes an extra fallback after the "
                        + "keyless paths. Stored encrypted on this "
                        + "phone only. Cloudflare: accountId|token.");
        for (final String provider : ProviderRouter.KEYED_PROVIDERS) {
            final String label = ProviderRouter.keyedLabel(provider);
            boolean saved = SecureKeyStore.hasProviderKey(this, provider);
            addEdit(body, "مفتاح " + label + (saved ? " (محفوظ)" : ""),
                    label + " key" + (saved ? " (saved)" : ""),
                    "الصق المفتاح، أو اتركه فارغاً للحذف",
                    "Paste the key, or leave empty to clear",
                    "", false, "حفظ المفتاح", "Save key",
                    new StringSetter() {
                        @Override public void set(String value) {
                            try {
                                if (value == null
                                        || value.trim().isEmpty()) {
                                    SecureKeyStore.clearProviderKey(
                                            SettingsActivity.this,
                                            provider);
                                    note(t("انحذف مفتاح " + label + ".",
                                            label + " key cleared."),
                                            false);
                                } else {
                                    SecureKeyStore.saveProviderKey(
                                            SettingsActivity.this,
                                            provider, value);
                                    note(t("انحفظ مفتاح " + label
                                                    + " مشفّراً.",
                                            label + " key saved "
                                                    + "encrypted."),
                                            false);
                                }
                            } catch (Exception e) {
                                note(t("ما قدرت أحفظ المفتاح.",
                                        "Could not save the key."),
                                        true);
                            }
                            onResume();
                        }
                    });
        }

        addAction(body, "إدخال/تغيير مفتاح Gemini (الشاشة الرئيسية)",
                "Add/change Gemini key (main screen)", false,
                new Runnable() {
                    @Override public void run() {
                        openMainSettings();
                    }
                });
        return s;
    }

    private void openMainSettings() {
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("open_settings", true);
        startActivity(i);
    }

    // ------------------------------------------------------------------
    // 6) Permissions (live status, system intents)
    // ------------------------------------------------------------------

    private LinearLayout permissionsSection() {
        LinearLayout s = section("permissions", "🔐",
                "الأذونات", "Permissions",
                "حالة حية وتُفحص عند كل رجوع",
                "Live status, rechecked on return");
        LinearLayout body = bodyOf(s);

        addPermissionRow(body, "overlay", "الظهور فوق التطبيقات",
                "Display over other apps",
                "ضروري للفقاعة والأسهم السبعة",
                "Needed for the bubble and seven cursors",
                new BoolGetter() {
                    @Override public boolean get() {
                        return Settings.canDrawOverlays(
                                SettingsActivity.this);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        startActivity(new Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:"
                                        + getPackageName())));
                    }
                });

        addPermissionRow(body, "accessibility", "إمكانية الوصول",
                "Accessibility service",
                "قراءة الشاشة والضغط والكتابة داخل التطبيقات",
                "Read the screen, tap and type inside apps",
                new BoolGetter() {
                    @Override public boolean get() {
                        return isAccessibilityEnabled();
                    }
                }, new Runnable() {
                    @Override public void run() {
                        startActivity(new Intent(
                                Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    }
                });

        addPermissionRow(body, "mic", "الميكروفون والإشعارات",
                "Microphone & notifications",
                "أوامر صوتية وبقاء الفقاعة ظاهرة",
                "Voice commands and keeping the bubble alive",
                new BoolGetter() {
                    @Override public boolean get() {
                        boolean mic = checkSelfPermission(
                                Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED;
                        boolean notif = Build.VERSION.SDK_INT < 33
                                || checkSelfPermission(
                                        Manifest.permission
                                                .POST_NOTIFICATIONS)
                                        == PackageManager
                                                .PERMISSION_GRANTED;
                        return mic && notif;
                    }
                }, new Runnable() {
                    @Override public void run() {
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermissions(new String[]{
                                    Manifest.permission.RECORD_AUDIO,
                                    Manifest.permission
                                            .POST_NOTIFICATIONS},
                                    REQ_PERMISSIONS);
                        } else {
                            requestPermissions(new String[]{
                                    Manifest.permission.RECORD_AUDIO},
                                    REQ_PERMISSIONS);
                        }
                    }
                });

        addPermissionRow(body, "bell", "قراءة الإشعارات (اختيارية)",
                "Notification reading (optional)",
                "محلية على الجهاز وتقدر تمسحها أي وقت",
                "On-device only, clearable any time",
                new BoolGetter() {
                    @Override public boolean get() {
                        return NotificationReaderService.isEnabled(
                                SettingsActivity.this);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        PhoneTools.openSettings(
                                SettingsActivity.this,
                                "notification_access");
                    }
                });

        addPermissionRow(body, "battery", "استثناء البطارية",
                "Battery exemption",
                "حتى ما يوقف توفير البطارية الشغل الطويل",
                "So battery saver does not stop long work",
                new BoolGetter() {
                    @Override public boolean get() {
                        return WorkScheduler
                                .ignoringBatteryOptimizations(
                                        SettingsActivity.this);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        requestBatteryExemption();
                    }
                });

        addPermissionRow(body, "keyboard", "لوحة مفاتيح MASS",
                "MASS keyboard",
                "الوكيل يكتب ويضغط الكبسات داخل التطبيقات؛ "
                        + "كبساتك ما بتتسجل ولا بتنبعت",
                "Agent types and presses keys inside apps; "
                        + "your keystrokes are never recorded",
                new BoolGetter() {
                    @Override public boolean get() {
                        return MassKeyboardService.isCurrentIme(
                                SettingsActivity.this);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        if (!MassKeyboardService.isEnabledIme(
                                SettingsActivity.this)) {
                            note(MassKeyboardService
                                    .honestExplanationAr(), false);
                            startActivity(new Intent(
                                    Settings
                                            .ACTION_INPUT_METHOD_SETTINGS));
                        } else {
                            android.view.inputmethod
                                    .InputMethodManager imm =
                                    (android.view.inputmethod
                                            .InputMethodManager)
                                            getSystemService(
                                                    INPUT_METHOD_SERVICE);
                            if (imm != null) {
                                imm.showInputMethodPicker();
                            }
                        }
                    }
                });

        addAction(body, "إعدادات التطبيق في النظام",
                "App settings in the system", false, new Runnable() {
                    @Override public void run() {
                        startActivity(new Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:"
                                        + getPackageName())));
                    }
                });

        // v16 device-aware help: restricted settings steps for
        // THIS phone, reinstall "already installed", Play Protect.
        addNote(body,
                DeviceGuide.accessibilityStepsAr(
                        Build.MANUFACTURER, Build.BRAND, Build.MODEL,
                        Build.VERSION.RELEASE),
                "Restricted settings: App info → ⋮ → Allow "
                        + "restricted settings, then Accessibility → "
                        + "Installed apps → MZOU/7 AI → On.");
        Button appInfo = Ui.permissionButton(this, "gear",
                t("صفحة معلومات التطبيق (للإعدادات المقيدة)",
                        "App info page (restricted settings)"),
                false);
        onClick(appInfo, new Runnable() {
            @Override public void run() {
                startActivity(new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            }
        });
        body.addView(appInfo, Ui.matchWrap(this, 8));
        Button a11y = Ui.permissionButton(this, "accessibility",
                t("فتح إعدادات إمكانية الوصول",
                        "Open accessibility settings"), false);
        onClick(a11y, new Runnable() {
            @Override public void run() {
                startActivity(new Intent(
                        Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        body.addView(a11y, Ui.matchWrap(this, 8));
        addNote(body, DeviceGuide.reinstallHelpAr(),
                "If reinstall says already installed, uninstall "
                        + "the old copy from Settings → Apps first. "
                        + "From v15 the MASS signature is one, so "
                        + "new versions update in place.");
        addNote(body, DeviceGuide.playProtectHelpAr(),
                "Play Protect blocked: More details → Install "
                        + "anyway. Normal for apps outside the store.");
        return s;
    }

    private void addPermissionRow(LinearLayout body, String iconKind,
                                  String titleAr, String titleEn,
                                  String subAr, String subEn,
                                  final BoolGetter granted,
                                  final Runnable open) {
        LinearLayout row = rowShell(titleAr, titleEn, subAr, subEn);
        body.addView(row, Ui.matchWrap(this, 12));
        // v16: real drawn-icon permission button with live state,
        // no emoji. Tap opens the exact system page.
        final Button b = Ui.permissionButton(this, iconKind,
                t(titleAr, titleEn), granted.get());
        onClick(b, open);
        refreshers.add(new Runnable() {
            @Override public void run() {
                boolean ok = granted.get();
                Button fresh = Ui.permissionButton(
                        SettingsActivity.this, iconKind,
                        t(titleAr, titleEn), ok);
                b.setText(fresh.getText());
                b.setTextColor(fresh.getCurrentTextColor());
                b.setBackground(fresh.getBackground());
                b.setCompoundDrawablesRelative(
                        fresh.getCompoundDrawablesRelative()[0],
                        null, null, null);
            }
        });
        body.addView(b, Ui.matchWrap(this, 8));
    }

    private boolean isAccessibilityEnabled() {
        if (AgentAccessibilityService.isEnabled()) return true;
        String enabled = Settings.Secure.getString(
                getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName expected = new ComponentName(
                this, AgentAccessibilityService.class);
        String flat = expected.flattenToString();
        String shortFlat = expected.flattenToShortString();
        for (String part : enabled.split(":")) {
            if (part.equalsIgnoreCase(flat)
                    || part.equalsIgnoreCase(shortFlat)) {
                return true;
            }
        }
        return false;
    }

    private void requestBatteryExemption() {
        try {
            startActivity(new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent(
                        Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Exception e2) {
                note(t("⚠️ ما قدرت أفتح إعداد البطارية. افتح "
                                + "إعدادات الهاتف ← التطبيقات ← "
                                + "MZOU/7 AI ← البطارية ← غير مقيّد.",
                        "⚠️ Could not open battery settings. "
                                + "Phone Settings → Apps → MZOU/7 "
                                + "AI → Battery → Unrestricted."),
                        true);
            }
        }
    }

    // ------------------------------------------------------------------
    // 7) Bubble & mascot
    // ------------------------------------------------------------------

    private LinearLayout bubbleSection() {
        LinearLayout s = section("bubble", "🫧",
                "الفقاعة والشخصية", "Bubble & mascot",
                "تشغيل الفقاعة وحركات الشخصية",
                "Bubble on/off and mascot motion");
        LinearLayout body = bodyOf(s);

        addToggle(body, "الفقاعة العائمة", "Floating bubble",
                "لوحة مضغوطة فوق التطبيقات",
                "Compact panel over other apps",
                new BoolGetter() {
                    @Override public boolean get() {
                        return FloatingService.isRunning();
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        toggleBubble(value);
                    }
                }, null, null, null, null);

        addChoice(body, "عرض اللوحة", "Panel width",
                "نسبة من عرض الشاشة (60–78٪)",
                "Percent of screen width (60-78%)",
                new StringGetter() {
                    @Override public String get() {
                        return PlatformSettings.panelWidthPct(
                                SettingsActivity.this) + "٪";
                    }
                }, new Runnable() {
                    @Override public void run() {
                        choose("عرض اللوحة", "Panel width",
                                new String[]{"60٪", "66٪", "72٪",
                                        "78٪"},
                                new String[]{"60", "66", "72",
                                        "78"},
                                String.valueOf(PlatformSettings
                                        .panelWidthPct(
                                                SettingsActivity.this)),
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings
                                                .setPanelWidthPct(
                                                        SettingsActivity.this,
                                                        Integer.parseInt(
                                                                value));
                                        note(t("عرض اللوحة: "
                                                        + value + "٪",
                                                "Panel width: "
                                                        + value + "%"),
                                                false);
                                    }
                                });
                    }
                });

        addToggle(body, "خفت الفقاعة عند الخمول",
                "Fade bubble when idle", null, null,
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings.bubbleIdleFade(
                                SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings.setBubbleIdleFade(
                                SettingsActivity.this, value);
                    }
                }, "الفقاعة بتخفت لما تتركها.",
                "Bubble fades when left alone.",
                "الفقاعة بتضل واضحة دائماً.",
                "Bubble stays fully visible.");

        addToggle(body, "اهتزاز لمسي خفيف", "Light haptic tick",
                null, null, new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings.bubbleHaptics(
                                SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings.setBubbleHaptics(
                                SettingsActivity.this, value);
                    }
                }, "الاهتزاز اللمسي مفعّل.", "Haptics on.",
                "الاهتزاز اللمسي مطفأ.", "Haptics off.");

        body.addView(divider());
        mascotPreview = new MascotView(this);
        mascotPreview.setState(FloatingService.state());
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                Ui.dp(this, 120), Ui.dp(this, 120));
        mp.gravity = Gravity.CENTER_HORIZONTAL;
        mp.topMargin = Ui.dp(this, 12);
        body.addView(mascotPreview, mp);
        addAction(body, "🎉 جرّب حركة الاحتفال",
                "🎉 Try the celebrate move", false, new Runnable() {
                    @Override public void run() {
                        if (mascotPreview != null) {
                            mascotPreview.celebrate();
                        }
                    }
                });

        addChoice(body, "سرعة حركات الشخصية", "Mascot motion speed",
                null, null, new StringGetter() {
                    @Override public String get() {
                        return PlatformSettings.mascotSpeed(
                                SettingsActivity.this) + "×";
                    }
                }, new Runnable() {
                    @Override public void run() {
                        chooseSteps("سرعة حركات الشخصية",
                                "Mascot motion speed",
                                new double[]{0.5, 0.75, 1.0, 1.25,
                                        1.5, 2.0},
                                PlatformSettings.mascotSpeed(
                                        SettingsActivity.this),
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings
                                                .setMascotSpeed(
                                                        SettingsActivity.this,
                                                        Float.parseFloat(
                                                                value));
                                    }
                                });
                    }
                });

        addChoice(body, "تفاعل الشخصية", "Mascot reactivity",
                "هادئة / طبيعية / مرحة", "Calm / natural / playful",
                new StringGetter() {
                    @Override public String get() {
                        return PlatformSettings.Pure.reactivityLabel(
                                PlatformSettings.mascotReactivity(
                                        SettingsActivity.this), lang);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        String[] values = {"0", "1", "2"};
                        String[] labels = new String[values.length];
                        for (int i = 0; i < values.length; i++) {
                            labels[i] = PlatformSettings.Pure
                                    .reactivityLabel(i, lang);
                        }
                        choose("تفاعل الشخصية", "Mascot reactivity",
                                labels, values,
                                String.valueOf(PlatformSettings
                                        .mascotReactivity(
                                                SettingsActivity.this)),
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings
                                                .setMascotReactivity(
                                                        SettingsActivity.this,
                                                        Integer.parseInt(
                                                                value));
                                        if (mascotPreview != null
                                                && "2".equals(value)) {
                                            mascotPreview.celebrate();
                                        }
                                    }
                                });
                    }
                });
        return s;
    }

    private void toggleBubble(boolean on) {
        if (!on) {
            stopService(new Intent(this, FloatingService.class));
            note(t("🫧 أوقفت الفقاعة العائمة.",
                    "🫧 Floating bubble stopped."), false);
        } else if (!Settings.canDrawOverlays(this)) {
            note(t("⚠️ ما قدرت أشغّل الفقاعة: فعّل أولاً إذن "
                            + "الظهور فوق التطبيقات من قسم الأذونات.",
                    "⚠️ Cannot start the bubble: grant "
                            + "display-over-apps in Permissions "
                            + "first."), true);
        } else {
            Intent i = new Intent(this, FloatingService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            note(t("🫧 الفقاعة شغّالة — اسحبها وين ما بدك "
                            + "واضغطها لطلب مهمة.",
                    "🫧 Bubble is on — drag it anywhere and tap "
                            + "it to ask for a task."), false);
        }
        // Service state settles async; refresh shortly after.
        if (noteView != null) {
            noteView.postDelayed(new Runnable() {
                @Override public void run() { onResume(); }
            }, 600);
        }
    }

    // ------------------------------------------------------------------
    // 8) Gestures & motion
    // ------------------------------------------------------------------

    private LinearLayout gesturesSection() {
        LinearLayout s = section("gestures", "👆",
                "الإيماءات والحركات", "Gestures & motion",
                "شو تعمل كل إيماءة على الفقاعة",
                "What each bubble gesture does");
        LinearLayout body = bodyOf(s);

        for (final String gesture
                : PlatformSettings.Pure.GESTURES) {
            addChoice(body,
                    PlatformSettings.Pure.gestureLabel(gesture,
                            PlatformSettings.Pure.LANG_AR),
                    PlatformSettings.Pure.gestureLabel(gesture,
                            PlatformSettings.Pure.LANG_EN),
                    null, null, new StringGetter() {
                        @Override public String get() {
                            return PlatformSettings.Pure.actionLabel(
                                    PlatformSettings.gestureAction(
                                            SettingsActivity.this,
                                            gesture), lang);
                        }
                    }, new Runnable() {
                        @Override public void run() {
                            String[] values = PlatformSettings.Pure
                                    .allowedGestureActions(gesture);
                            String[] labels =
                                    new String[values.length];
                            for (int i = 0; i < values.length; i++) {
                                labels[i] = PlatformSettings.Pure
                                        .actionLabel(values[i], lang);
                            }
                            choose(PlatformSettings.Pure
                                            .gestureLabel(gesture,
                                                    PlatformSettings
                                                            .Pure
                                                            .LANG_AR),
                                    PlatformSettings.Pure
                                            .gestureLabel(gesture,
                                                    PlatformSettings
                                                            .Pure
                                                            .LANG_EN),
                                    labels, values,
                                    PlatformSettings.gestureAction(
                                            SettingsActivity.this,
                                            gesture),
                                    new StringSetter() {
                                        @Override public void set(
                                                String value) {
                                            PlatformSettings
                                                    .setGestureAction(
                                                            SettingsActivity.this,
                                                            gesture,
                                                            value);
                                            note(PlatformSettings
                                                            .Pure
                                                            .gestureLabel(
                                                                    gesture,
                                                                    lang)
                                                            + " ← "
                                                            + PlatformSettings
                                                                    .Pure
                                                                    .actionLabel(
                                                                            value,
                                                                            lang),
                                                    false);
                                        }
                                    });
                        }
                    });
        }

        addNote(body,
                "إيماءات الثعلب داخل المحادثة: اكبس عليه "
                        + "ليلعب، نقرة مزدوجة للاحتفال، "
                        + "وكبسة مطوّلة ليحكي معك. السحب "
                        + "يتبع إصبعك ويرجع بنابض.",
                "Fox gestures in chat: tap to play, "
                        + "double-tap to celebrate, long-press "
                        + "to talk. Drag follows your finger "
                        + "and springs back.");
        for (final String gesture
                : PlatformSettings.Pure.FOX_GESTURES) {
            addChoice(body,
                    "الثعلب · " + PlatformSettings.Pure
                            .gestureLabel(gesture,
                                    PlatformSettings.Pure
                                            .LANG_AR),
                    "Fox · " + PlatformSettings.Pure
                            .gestureLabel(gesture,
                                    PlatformSettings.Pure
                                            .LANG_EN),
                    null, null, new StringGetter() {
                        @Override public String get() {
                            return PlatformSettings.Pure
                                    .actionLabel(
                                            PlatformSettings
                                                    .foxGestureAction(
                                                            SettingsActivity.this,
                                                            gesture),
                                            lang);
                        }
                    }, new Runnable() {
                        @Override public void run() {
                            String[] values = PlatformSettings
                                    .Pure.FOX_ACTIONS;
                            String[] labels =
                                    new String[values.length];
                            for (int i = 0; i < values.length; i++) {
                                labels[i] = PlatformSettings.Pure
                                        .actionLabel(values[i],
                                                lang);
                            }
                            choose("الثعلب · "
                                            + PlatformSettings.Pure
                                                    .gestureLabel(
                                                            gesture,
                                                            PlatformSettings
                                                                    .Pure
                                                                    .LANG_AR),
                                    "Fox · " + PlatformSettings.Pure
                                            .gestureLabel(gesture,
                                                    PlatformSettings
                                                            .Pure
                                                            .LANG_EN),
                                    labels, values,
                                    PlatformSettings
                                            .foxGestureAction(
                                                    SettingsActivity.this,
                                                    gesture),
                                    new StringSetter() {
                                        @Override public void set(
                                                String value) {
                                            PlatformSettings
                                                    .setFoxGestureAction(
                                                            SettingsActivity.this,
                                                            gesture,
                                                            value);
                                            note("الثعلب ← "
                                                    + PlatformSettings
                                                            .Pure
                                                            .actionLabel(
                                                                    value,
                                                                    lang),
                                                    false);
                                        }
                                    });
                        }
                    });
        }

        addAction(body, "إعادة الإيماءات للافتراضي",
                "Reset gestures to defaults", false, new Runnable() {
                    @Override public void run() {
                        PlatformSettings.resetGestures(
                                SettingsActivity.this);
                        note(t("رجعت الإيماءات للافتراضي: نقرة "
                                        + "لوحة، مزدوجة صوت، مطوّلة "
                                        + "قائمة سريعة.",
                                "Gestures reset: tap panel, "
                                        + "double-tap voice, "
                                        + "long-press quick menu."),
                                false);
                        onResume();
                    }
                });
        addNote(body,
                "السحب والقذف إيماءات فيزيائية: خياراتها محدودة "
                        + "(تحريك/التصاق بالطرف/إخفاء/لا شيء) حتى "
                        + "ما تخرب حركة الفقاعة. الإعدادات تُحفظ "
                        + "فوراً.",
                "Drag and fling are physical gestures, so their "
                        + "options are limited (move / snap / hide "
                        + "/ nothing) to keep the bubble usable. "
                        + "Choices save immediately.");
        return s;
    }

    // ------------------------------------------------------------------
    // 9) Launch methods (honest about the power button)
    // ------------------------------------------------------------------

    private LinearLayout launchSection() {
        LinearLayout s = section("launch", "🚀",
                "طرق التشغيل", "Launch methods",
                "كيف توصل للمساعد بسرعة",
                "Fast ways to reach the assistant");
        LinearLayout body = bodyOf(s);

        addLaunchToggle(body, PlatformSettings.Pure.LAUNCH_TILE,
                "بلاطة في الإعدادات السريعة (اسحب من فوق). "
                        + "بعد التفعيل أضفها من زر تعديل البلاطات "
                        + "إذا ما ظهرت.",
                "Quick-settings tile (swipe down). If it does "
                        + "not appear, add it via the tile edit "
                        + "button.");
        addLaunchToggle(body,
                PlatformSettings.Pure.LAUNCH_BUBBLE_DOUBLE_TAP,
                "نقرتين على الفقاعة تفتح المحادثة الصوتية "
                        + "(حسب إيماءة النقرة المزدوجة).",
                "Double-tapping the bubble opens voice chat "
                        + "(per the double-tap gesture).");
        addLaunchToggle(body,
                PlatformSettings.Pure.LAUNCH_LONG_PRESS_BACK,
                "بيحتاج خدمة إمكانية الوصول لالتقاط الزر، وقد "
                        + "يتعارض مع بعض التطبيقات.",
                "Needs the accessibility service to catch the "
                        + "key; may clash with some apps.");
        addLaunchToggle(body,
                PlatformSettings.Pure.LAUNCH_VOLUME_KEYS,
                "زرا رفع وخفض الصوت معاً. بيحتاج إمكانية "
                        + "الوصول، ولا يشتغل والشاشة مطفأة.",
                "Volume up + down together. Needs "
                        + "accessibility; does not work with the "
                        + "screen off.");

        body.addView(divider());
        addNote(body,
                "بصراحة عن زر الباور: ضغطتا الباور محجوزتان "
                        + "بأندرويد (الكاميرا/المساعد الافتراضي) "
                        + "وما في تطبيق بيقدر ياخذهما لنفسه بشكل "
                        + "رسمي، فما وعدتك فيهم. البدائل الشغالة: "
                        + "البلاطة، الفقاعة، نداء الاسم بالصوت، "
                        + "وأيقونة التطبيق. وإذا هاتفك بيسمح "
                        + "بتغيير مساعد النظام من إعدادات الهاتف ← "
                        + "التطبيقات الافتراضية، هاد قرار نظام مو "
                        + "قرارنا.",
                "Honestly about the power button: double-press "
                        + "power is reserved by Android (camera / "
                        + "default assistant) and no app can "
                        + "officially claim it, so it is not "
                        + "promised here. Working alternatives: "
                        + "the tile, the bubble, wake-by-name, and "
                        + "the app icon. Changing the system "
                        + "assistant is a phone-settings decision, "
                        + "not ours.");
        return s;
    }

    private void addLaunchToggle(LinearLayout body,
                                 final String method,
                                 final String subAr,
                                 final String subEn) {
        addToggle(body,
                PlatformSettings.Pure.launchLabel(method,
                        PlatformSettings.Pure.LANG_AR),
                PlatformSettings.Pure.launchLabel(method,
                        PlatformSettings.Pure.LANG_EN),
                subAr, subEn, new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings.launchEnabled(
                                SettingsActivity.this, method);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings.setLaunchEnabled(
                                SettingsActivity.this, method,
                                value);
                    }
                }, "فعّلت: " + PlatformSettings.Pure.launchLabel(
                        method, PlatformSettings.Pure.LANG_AR),
                "Enabled: " + PlatformSettings.Pure.launchLabel(
                        method, PlatformSettings.Pure.LANG_EN),
                "أوقفت: " + PlatformSettings.Pure.launchLabel(
                        method, PlatformSettings.Pure.LANG_AR),
                "Disabled: " + PlatformSettings.Pure.launchLabel(
                        method, PlatformSettings.Pure.LANG_EN));
    }

    // ------------------------------------------------------------------
    // 10) Memory & learning
    // ------------------------------------------------------------------

    private LinearLayout memorySection() {
        LinearLayout s = section("memory", "🧩",
                "الذاكرة والتعلم", "Memory & learning",
                "مهارات متعلمة وسياق محادثة محلي",
                "Learned skills and local chat context");
        LinearLayout body = bodyOf(s);

        addToggle(body, "التعلّم من المهام المنتهية",
                "Learn from finished tasks",
                "مهارة محفوظة محلياً تختصر تكرار نفس المهمة",
                "A locally saved skill speeds up repeats",
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings.learningEnabled(
                                SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings.setLearningEnabled(
                                SettingsActivity.this, value);
                    }
                }, "التعلّم مفعّل.", "Learning on.",
                "التعلّم مطفأ؛ المهارات القديمة باقية حتى "
                        + "تمسحها.",
                "Learning off; old skills remain until cleared.");

        addToggle(body, "ذاكرة سياق المحادثة",
                "Conversation context memory",
                "آخر تبادلات قليلة محلياً (أرقام طويلة تُحذف)",
                "Last few exchanges on-device (long numbers "
                        + "redacted)",
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings
                                .conversationMemoryEnabled(
                                        SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings
                                .setConversationMemoryEnabled(
                                        SettingsActivity.this, value);
                    }
                }, "ذاكرة السياق مفعّلة.", "Context memory on.",
                "ذاكرة السياق مطفأة ومسحت المحفوظ.",
                "Context memory off and stored context cleared.");

        final TextView stats = Ui.text(this, "", 13.5f,
                Ui.MUTED, false);
        body.addView(stats, Ui.matchWrap(this, 12));
        refreshers.add(new Runnable() {
            @Override public void run() {
                int skills = SkillStore.skills(
                        SettingsActivity.this).size();
                int local = SkillStore.localTasks(
                        SettingsActivity.this);
                int api = SkillStore.apiTasks(
                        SettingsActivity.this);
                stats.setText(t("مهارات متعلمة: " + skills
                                + " · مهام نُفذت محلياً: " + local
                                + " · مهام عبر النماذج: " + api,
                        "Learned skills: " + skills
                                + " · local tasks: " + local
                                + " · model tasks: " + api));
            }
        });

        addAction(body, "مسح كل المهارات المتعلمة",
                "Clear all learned skills", false, new Runnable() {
                    @Override public void run() {
                        confirm("مسح المهارات؟",
                                "Clear skills?",
                                "بينمسح كل ما تعلّمه من مهام "
                                        + "سابقة على هالجهاز. ما "
                                        + "بيأثر على مشاريعك أو "
                                        + "حساباتك.",
                                "Everything learned from past "
                                        + "tasks on this device is "
                                        + "deleted. Projects and "
                                        + "accounts are untouched.",
                                "امسح", "Clear", new Runnable() {
                                    @Override public void run() {
                                        SkillStore.clearAll(
                                                SettingsActivity.this);
                                        note(t("مسحت المهارات "
                                                        + "المتعلمة.",
                                                "Learned skills "
                                                        + "cleared."),
                                                false);
                                    }
                                });
                    }
                });
        addAction(body, "مسح سياق المحادثة المحفوظ",
                "Clear stored conversation context", false,
                new Runnable() {
                    @Override public void run() {
                        PlatformSettings.clearConversationMemory(
                                SettingsActivity.this);
                        note(t("مسحت سياق المحادثة المحفوظ.",
                                "Stored conversation context "
                                        + "cleared."), false);
                    }
                });
        addNote(body,
                "التعلّم هون ذاكرة مهارات محلية، مو تدريب نموذج "
                        + "على هاتفك ولا تعديل كود ذاتي — هاد "
                        + "غير عملي على A05 وبقوله بصراحة.",
                "Learning here is a local skill memory, not "
                        + "training a model on your phone or "
                        + "self-modifying code — that is not "
                        + "practical on an A05, said plainly.");
        return s;
    }

    // ------------------------------------------------------------------
    // 11) Performance & battery
    // ------------------------------------------------------------------

    private LinearLayout performanceSection() {
        LinearLayout s = section("performance", "⚡",
                "الأداء والبطارية", "Performance & battery",
                "سرعة مقابل استهلاك", "Speed versus consumption");
        LinearLayout body = bodyOf(s);

        addChoice(body, "وضع الأداء", "Performance mode", null, null,
                new StringGetter() {
                    @Override public String get() {
                        return PlatformSettings.Pure
                                .performanceLabel(
                                        PlatformSettings
                                                .performanceMode(
                                                        SettingsActivity.this),
                                        lang);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        String[] values = {
                                PlatformSettings.Pure.PERF_BALANCED,
                                PlatformSettings.Pure.PERF_FAST,
                                PlatformSettings.Pure
                                        .PERF_BATTERY_SAVER};
                        String[] labels = new String[values.length];
                        for (int i = 0; i < values.length; i++) {
                            labels[i] = PlatformSettings.Pure
                                    .performanceLabel(values[i], lang);
                        }
                        choose("وضع الأداء", "Performance mode",
                                labels, values,
                                PlatformSettings.performanceMode(
                                        SettingsActivity.this),
                                new StringSetter() {
                                    @Override public void set(
                                            String value) {
                                        PlatformSettings
                                                .setPerformanceMode(
                                                        SettingsActivity.this,
                                                        value);
                                        note(t("وضع الأداء: ",
                                                "Performance: ")
                                                + PlatformSettings
                                                        .Pure
                                                        .performanceLabel(
                                                                value,
                                                                lang),
                                                false);
                                    }
                                });
                    }
                });

        addToggle(body, "تقليل الحركات", "Reduce animations",
                "أخف على البطارية والمعالج",
                "Lighter on battery and CPU",
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings.reduceAnimations(
                                SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings.setReduceAnimations(
                                SettingsActivity.this, value);
                    }
                }, "قللت الحركات.", "Animations reduced.",
                "الحركات كاملة.", "Full animations.");

        addToggle(body, "الشغل بالخلفية", "Background work",
                "طابور مهام دائم يستأنف بعد الإغلاق/إعادة التشغيل",
                "Durable task queue resumes after close/reboot",
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings
                                .backgroundWorkAllowed(
                                        SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings.setBackgroundWorkAllowed(
                                SettingsActivity.this, value);
                    }
                }, "الشغل بالخلفية مسموح.",
                "Background work allowed.",
                "الشغل بالخلفية موقوف؛ المهام تنتظر فتح "
                        + "التطبيق.",
                "Background work off; tasks wait until you "
                        + "open the app.");

        addPermissionRow(body, "battery", "استثناء البطارية",
                "Battery exemption",
                "لأطول استمرارية للشغل الطويل",
                "For the longest long-work continuity",
                new BoolGetter() {
                    @Override public boolean get() {
                        return WorkScheduler
                                .ignoringBatteryOptimizations(
                                        SettingsActivity.this);
                    }
                }, new Runnable() {
                    @Override public void run() {
                        requestBatteryExemption();
                    }
                });

        addNote(body,
                "بصراحة: أندرويد أو البطارية أو إغلاقك القسري "
                        + "قد يوقف الشغل مؤقتاً رغم كل شي؛ الطابور "
                        + "الدائم بيستأنف من نفس الخطوة عند "
                        + "العودة أو بقول «ارجعي كملي الشغل». ما "
                        + "في وعد مطلق إنه ما يوقف أبداً. نداء "
                        + "الاسم بيستهلك شوية بطارية لأنه مستمع "
                        + "محلي صغير شغال.",
                "Honestly: Android, the battery, or a force-stop "
                        + "can still pause work; the durable queue "
                        + "resumes from the same step when you "
                        + "return or say “continue the work”. No "
                        + "absolute never-stops promise. Wake-by-"
                        + "name uses some battery as a small "
                        + "always-on local listener.");
        return s;
    }

    // ------------------------------------------------------------------
    // 12) Privacy
    // ------------------------------------------------------------------

    private LinearLayout privacySection() {
        LinearLayout s = section("privacy", "🛡",
                "الخصوصية", "Privacy",
                "شو بيطلع من الجهاز وشو بيضل",
                "What leaves the device and what stays");
        LinearLayout body = bodyOf(s);

        addToggle(body, "لقطات الشاشة للمزودين المجانيين",
                "Screenshots to free providers",
                "عند الحاجة فقط؛ إيقافها = عناصر شاشة فقط",
                "Only when needed; off = screen elements only",
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings
                                .screenshotsToFreeProviders(
                                        SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        PlatformSettings
                                .setScreenshotsToFreeProviders(
                                        SettingsActivity.this, value);
                    }
                }, "📸 اللقطات للمزودين المجانيين مسموحة عند "
                        + "الحاجة.",
                "📸 Screenshots to free providers allowed when "
                        + "needed.",
                "🚫 أوقفت اللقطات للمزودين المجانيين — وضع "
                        + "عناصر الشاشة فقط.",
                "🚫 Screenshots to free providers off — screen "
                        + "elements only.");

        addToggle(body, "الصوت السحابي المستقل",
                "Independent cloud voice",
                "نفس موافقة قسم الشخصية والصوت",
                "Same consent as Persona & voice",
                new BoolGetter() {
                    @Override public boolean get() {
                        return PlatformSettings.voiceCloudConsent(
                                SettingsActivity.this);
                    }
                }, new BoolSetter() {
                    @Override public void set(boolean value) {
                        if (value) {
                            note(t("فعّله من قسم «الشخصية "
                                            + "والصوت» حتى تقرأ "
                                            + "الموافقة أولاً.",
                                    "Turn it on from Persona & "
                                            + "voice so you read the "
                                            + "consent first."), true);
                            onResume();
                            return;
                        }
                        PlatformSettings.setVoiceCloudConsent(
                                SettingsActivity.this, false);
                    }
                }, null, null,
                "أوقفت الصوت السحابي.", "Cloud voice off.");

        final TextView consent = Ui.text(this, "", 13.5f,
                Ui.MUTED, false);
        body.addView(consent, Ui.matchWrap(this, 12));
        refreshers.add(new Runnable() {
            @Override public void run() {
                consent.setText(SecureKeyStore.freeConsentGiven(
                        SettingsActivity.this)
                        ? t("موافقة المزودين المجانيين: معطاة "
                                        + "(قد يسجّلون الطلبات/"
                                        + "يستخدمونها للتدريب).",
                                "Free-provider consent: given "
                                        + "(they may log requests / "
                                        + "use them for training).")
                        : t("موافقة المزودين المجانيين: غير معطاة "
                                        + "بعد؛ بينطلب منك قبل أول "
                                        + "إرسال.",
                                "Free-provider consent: not given "
                                        + "yet; you will be asked "
                                        + "before the first send."));
            }
        });
        addAction(body, "سحب موافقة المزودين المجانيين",
                "Withdraw free-provider consent", false,
                new Runnable() {
                    @Override public void run() {
                        SecureKeyStore.clearFreeConsent(
                                SettingsActivity.this);
                        note(t("سحبت الموافقة؛ بينطلب منك من "
                                        + "جديد قبل أي إرسال مجاني.",
                                "Consent withdrawn; you will be "
                                        + "asked again before any "
                                        + "free send."), false);
                        onResume();
                    }
                });

        addAction(body, "مسح الإشعارات المحفوظة محلياً",
                "Clear locally stored notifications", false,
                new Runnable() {
                    @Override public void run() {
                        NotificationReaderService.clear(
                                SettingsActivity.this);
                        note(t("🗑 مسحت الإشعارات المحفوظة.",
                                "🗑 Stored notifications cleared."),
                                false);
                    }
                });

        addNote(body,
                "• كلمات السر ما بتنقرأ ولا بتنخزن أبداً.\n"
                        + "• الشراء والحذف والنشر والإرسال بموافقتك "
                        + "دائماً.\n"
                        + "• حساب Google هون اسم عرض فقط؛ ما في "
                        + "توكن أو مزامنة.\n"
                        + "• قراءة الإشعارات اختيارية ومحلية.\n"
                        + "• مستمع نداء الاسم ما بيبعت/يحفظ صوت "
                        + "قبل النداء.",
                "• Passwords are never read or stored.\n"
                        + "• Buying, deleting, posting and sending "
                        + "always need your approval.\n"
                        + "• The Google account here is a display "
                        + "label only; no token, no sync.\n"
                        + "• Notification reading is optional and "
                        + "on-device.\n"
                        + "• The wake-name listener sends/stores no "
                        + "audio before the call.");
        return s;
    }

    // ------------------------------------------------------------------
    // 13) About
    // ------------------------------------------------------------------

    private LinearLayout aboutSection() {
        LinearLayout s = section("about", "ℹ️",
                "حول", "About",
                "الإصدار وحدود صريحة", "Version and honest limits");
        LinearLayout body = bodyOf(s);

        String version = "?";
        try {
            version = getPackageManager().getPackageInfo(
                    getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        body.addView(Ui.text(this,
                "MZOU/7 AI · " + t("إصدار ", "version ") + version
                        + "\n" + getPackageName(),
                15, Ui.TEXT, true), Ui.matchWrap(this, 8));

        addNote(body,
                "• الأسهم السبعة عرض بصري؛ التنفيذ الفعلي "
                        + "متسلسل خطوة خطوة.\n"
                        + "• ما في إنشاء داخلي: البرمجة والمونتاج "
                        + "والتصميم و3D تتم بأداة خارجية يختارها "
                        + "المحرك ويفتحها فوراً.\n"
                        + "• Blender/Unreal/Unity ما بيشتغلوا "
                        + "أصلياً على أندرويد.\n"
                        + "• ضغطتا الباور محجوزتان للنظام (شوف طرق "
                        + "التشغيل).\n"
                        + "• دخول Google الكامل بيحتاج Client ID "
                        + "مطوّر (شوف الحساب).",
                "• The seven cursors are a visual layer; real "
                        + "execution is step by step.\n"
                        + "• No in-app creation: coding, editing, "
                        + "design and 3D happen in an external "
                        + "tool the engine picks and opens.\n"
                        + "• Blender/Unreal/Unity do not run "
                        + "natively on Android.\n"
                        + "• Double-press power is reserved by the "
                        + "system (see Launch methods).\n"
                        + "• Full Google sign-in needs a developer "
                        + "Client ID (see Account).");

        addAction(body, "فتح الشاشة الرئيسية",
                "Open the main screen", true, new Runnable() {
                    @Override public void run() {
                        startActivity(new Intent(
                                SettingsActivity.this,
                                MainActivity.class));
                        finish();
                    }
                });
        return s;
    }
}

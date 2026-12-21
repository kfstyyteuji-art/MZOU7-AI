package com.teuji.mzou7agent;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * In-app voice listening screen (v21).
 *
 * Before v21 this transparent activity launched the system
 * RecognizerIntent UI — on the user's phone that is Google's
 * conversation window, which he explicitly rejected: the voice
 * conversation must belong to the app itself. Now this screen is
 * the app's own fox speaker: it records with AudioRecord inside
 * the app (VoiceEngine: VAD + the app's transcription providers),
 * shows listening/thinking state, and returns the text through
 * the same callback. No Google window, service, or logo anywhere.
 *
 * Without the in-app voice consent it asks here, in the app's own
 * dialog, explaining honestly that audio goes to the app's free
 * voice provider over the internet. Refusal ends with a clear
 * message and the typing option — never a silent Google fallback.
 */
public class VoiceActivity extends Activity {

    interface Callback {
        void onText(String text);
        void onError(String arabicMessage);
        void onCancelled();
    }

    private static Callback pendingCallback;

    static void setCallback(Callback callback) {
        pendingCallback = callback;
    }

    private static final int REQ_PERMISSION = 72;

    private VoiceEngine engine;
    private MascotView mascot;
    private TextView status;
    private Ui.WaveView wave;
    private boolean finished = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Overall watchdog: voice input never hangs without a timeout. */
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            finishWithError("طال انتظار الصوت وانتهت المهلة. "
                    + "جرّب مرة ثانية واحكي على طول، أو اكتب طلبك.");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            status.setText("بدي إذن الميكروفون عشان أسمعك "
                    + "داخل التطبيق.");
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    REQ_PERMISSION);
            return;
        }
        ensureConsentThenListen();
    }

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        frame.addView(new Ui.CosmicView(this),
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 28),
                Ui.dp(this, 24), Ui.dp(this, 24));

        TextView brand = Ui.text(this, "MZOU/7 AI", 19,
                Ui.TEXT, true);
        brand.setGravity(Gravity.CENTER);
        brand.setLetterSpacing(0.06f);
        box.addView(brand, Ui.matchWrap(this, 0));
        TextView sub = Ui.text(this,
                "المحادثة الصوتية الخاصة بالتطبيق · MASS",
                12.5f, Ui.ACCENT, true);
        sub.setGravity(Gravity.CENTER);
        box.addView(sub, Ui.matchWrap(this, 2));

        mascot = new MascotView(this);
        mascot.setMode(MascotView.Mode.LISTENING);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(
                Ui.dp(this, 210), Ui.dp(this, 210));
        mp.topMargin = Ui.dp(this, 14);
        box.addView(mascot, mp);

        status = Ui.text(this, "عم بسمعك… احكي عادي.",
                15.5f, Ui.TEXT, true);
        status.setGravity(Gravity.CENTER);
        box.addView(status, Ui.matchWrap(this, 10));

        wave = new Ui.WaveView(this);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Ui.dp(this, 54));
        wp.topMargin = Ui.dp(this, 10);
        box.addView(wave, wp);

        // v29: male/female voice toggle right on the speaker.
        final Button genderBtn = Ui.button(this,
                genderLabel(), Ui.CARD2, Ui.TEXT);
        genderBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                VoiceEngine.Settings vs =
                        PlatformSettings.voiceSettings(
                                VoiceActivity.this);
                vs.gender = "female".equals(vs.gender)
                        ? "male" : "female";
                PlatformSettings.saveVoiceSettings(
                        VoiceActivity.this, vs);
                genderBtn.setText(genderLabel());
                status.setText("female".equals(vs.gender)
                        ? "صار الصوت أنثى."
                        : "صار الصوت ذكر.");
            }
        });
        box.addView(genderBtn, Ui.matchWrap(this, 14));

        Button cancel = Ui.button(this,
                "إلغاء — بكتب كتابة", Ui.CARD2, Ui.TEXT);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                finishCancelled();
            }
        });
        box.addView(cancel, Ui.matchWrap(this, 14));

        frame.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        setContentView(frame);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode != REQ_PERMISSION) return;
        if (grantResults.length > 0
                && grantResults[0]
                        == PackageManager.PERMISSION_GRANTED) {
            ensureConsentThenListen();
        } else {
            finishWithError(VoiceErrors.message(
                    VoiceErrors.ERR_PERMISSION));
        }
    }

    private String genderLabel() {
        return "female".equals(PlatformSettings
                .voiceSettings(this).gender)
                ? "الصوت: أنثى — كبسة للذكر"
                : "الصوت: ذكر — كبسة للأنثى";
    }

    private boolean voiceConsent() {
        return getSharedPreferences("mzou7_float", MODE_PRIVATE)
                .getBoolean("voice_cloud_consent", false);
    }

    private void ensureConsentThenListen() {
        if (finished) return;
        VoicePathPolicy.Path path = VoicePathPolicy.listenPath(
                voiceConsent(), true);
        if (path == VoicePathPolicy.Path.IN_APP) {
            startInAppListening();
            return;
        }
        // ASK_CONSENT: the app's own dialog, honest about the
        // provider; refusal = typing, never Google.
        mascot.setMode(MascotView.Mode.IDLE);
        status.setText(VoicePathPolicy.consentTitleAr());
        new AlertDialog.Builder(this)
                .setTitle(VoicePathPolicy.consentTitleAr())
                .setMessage(VoicePathPolicy.consentMessageAr())
                .setPositiveButton("موافق، فعّل واحكي",
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    DialogInterface d, int w) {
                                getSharedPreferences("mzou7_float",
                                        MODE_PRIVATE).edit()
                                        .putBoolean(
                                                "voice_cloud_consent",
                                                true).apply();
                                startInAppListening();
                            }
                        })
                .setNegativeButton("لا، بكتب كتابة",
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    DialogInterface d, int w) {
                                finishWithError(VoicePathPolicy
                                        .declinedMessageAr());
                            }
                        })
                .setOnCancelListener(
                        new DialogInterface.OnCancelListener() {
                            @Override public void onCancel(
                                    DialogInterface d) {
                                finishCancelled();
                            }
                        })
                .show();
    }

    private void startInAppListening() {
        if (finished) return;
        handler.removeCallbacks(watchdog);
        handler.postDelayed(watchdog, 90000);
        mascot.setMode(MascotView.Mode.LISTENING);
        wave.setActive(true);
        status.setText("عم بسمعك داخل التطبيق… احكي عادي.");
        engine = new VoiceEngine(this, new VoiceEngine.Listener() {
            @Override public void onState(VoiceEngine.State state,
                                          String detail) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (finished) return;
                        if (state == VoiceEngine.State.RECORDING) {
                            mascot.setMode(
                                    MascotView.Mode.LISTENING);
                        } else if (state
                                == VoiceEngine.State.TRANSCRIBING) {
                            mascot.setMode(
                                    MascotView.Mode.THINKING);
                            wave.setActive(false);
                        }
                        // v25: state only, no transcript text.
                        status.setText(VoiceStatusLabels
                                .forState(state.name()));
                    }
                });
            }
            @Override public void onLevel(float level01) {}
            @Override public void onPartial(String text) {}
            @Override public void onTranscript(String text,
                                               String provider) {
                finishWithText(text);
            }
            @Override public void onError(String message) {
                finishWithError(message);
            }
            @Override public void onSpeechDone(boolean completed) {}
        });
        engine.startListening(true,
                PlatformSettings.voiceSettings(this));
    }

    // ------------------------------------------------------------------
    // Finishing (exactly one callback)
    // ------------------------------------------------------------------

    private void finishWithText(String text) {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(watchdog);
        Callback cb = pendingCallback;
        pendingCallback = null;
        if (engine != null) engine.shutdown();
        finish();
        if (cb != null) cb.onText(text);
    }

    private void finishWithError(String message) {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(watchdog);
        Callback cb = pendingCallback;
        pendingCallback = null;
        if (engine != null) engine.shutdown();
        finish();
        if (cb != null) cb.onError(message);
    }

    private void finishCancelled() {
        if (finished) return;
        finished = true;
        handler.removeCallbacks(watchdog);
        Callback cb = pendingCallback;
        pendingCallback = null;
        if (engine != null) engine.shutdown();
        finish();
        if (cb != null) cb.onCancelled();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (engine != null) engine.shutdown();
        if (!finished) {
            finished = true;
            Callback cb = pendingCallback;
            pendingCallback = null;
            if (cb != null) cb.onCancelled();
        }
        super.onDestroy();
    }
}

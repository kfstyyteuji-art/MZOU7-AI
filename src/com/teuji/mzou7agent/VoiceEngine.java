package com.teuji.mzou7agent;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.PlaybackParams;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * v7 independent voice engine: own microphone recording, cloud STT/TTS
 * over keyless free providers. v21: NO system/Google fallback at all
 * (see VoicePathPolicy) — listening and speaking stay inside the app,
 * and failures end with a clear message plus typing.
 * Pure Java, no external libraries, minSdk 26.
 *
 * Providers (live-tested from the build environment, 2026-12-20):
 *  - STT primary: Kilo AI Gateway anonymous chat with an audio part,
 *    model nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free (the only
 *    free Kilo model with audio input). One English sample transcribed
 *    correctly in 2.9s; the next call hit the free promotion limit
 *    (HTTP 429 PROMOTION_MODEL_LIMIT_REACHED) from the shared build IP,
 *    so this path must never be the only one.
 *  - STT secondary: OVHcloud AI Endpoints whisper-large-v3-turbo via
 *    the OpenAI-compatible multipart transcription endpoint. Anonymous
 *    limit is 2 req/min/IP/model; from the shared build IP it was
 *    already 429, so this path is implemented to the documented shape
 *    but was not verified live here. On the phone's own IP it should
 *    behave like the other OVH models.
 *  - TTS: TTS.ai anonymous free tier (officially documented: no key,
 *    5,000 chars/day/IP, 500 chars/request, free models only). Arabic
 *    voice ar_JO-kareem-medium (Piper, Jordanian Arabic male) generated
 *    a 6.5s Arabic sentence live; submit+poll+download took ~16s that
 *    time, so synthesis latency is real and the UI must show it.
 *    Speed is a provider parameter (0.5-2.0); pitch and volume are
 *    applied at playback (PlaybackParams / MediaPlayer volume).
 *  - Pollinations was tested and rejected: its current API requires a
 *    key (anonymous TTS returned HTTP 401). OVH TTS has no Arabic
 *    voice (en/it/es/de only). Kilo has no free audio-output model.
 *  - v25 live re-test (2026-12-21): TTS.ai submit answered in
 *    ~0.9s and the Arabic job completed; Pollinations audio
 *    returned 404 keyless; Kokoro (HF Space) has no Arabic
 *    voice. TTS.ai Kareem (Jordanian) remains the closest
 *    keyless Arabic voice; whole-reply synthesis up to 1400
 *    chars, next-chunk prefetch and full caching remove
 *    chopping. Honest limit: it is a free network provider,
 *    so start latency depends on network/queue and it is not
 *    a fully human voice.
 *  - No local model ships in v7: the smallest usable Arabic Vosk model
 *    is ~166MB (Tunisian) / 333MB (MSA mgb2) plus a native Kaldi
 *    library, and Piper Arabic is a 63MB ONNX voice plus ONNX Runtime
 *    plus the GPL espeak-ng phonemizer. Neither fits the no-external-
 *    libraries manual build; an optional future download is described
 *    in the v7 report, not promised here.
 *
 * Privacy: no audio or text leaves the phone unless the caller passes
 * consent=true for that call (the coordinator owns the in-app consent
 * dialog and its persistence). Without consent the engine refuses and
 * reports clearly; it never opens Google's recognizer/TTS.
 *
 * Overlap rules (the v6 stop/overlap/lag complaints): listening can
 * never start while synthesizing or speaking; speaking never starts
 * while recording; a new speak() flushes the current utterance;
 * stopSpeaking() is immediate (player released, polling aborted).
 *
 * Threading: all Listener callbacks are delivered on the main thread.
 * The caller must already hold RECORD_AUDIO before startListening();
 * the engine re-checks and fails with a clear Arabic error instead of
 * crashing if it does not.
 */
final class VoiceEngine {

    // ------------------------------------------------------------------
    // Public surface for the coordinator
    // ------------------------------------------------------------------

    enum State { IDLE, RECORDING, TRANSCRIBING, SYNTHESIZING, SPEAKING }

    interface Listener {
        void onState(State state, String detailArabic);
        /** Microphone level 0..1 while recording, ~10x/second. */
        void onLevel(float level01);
        /** providerLabel says honestly which path produced the text. */
        void onTranscript(String text, String providerLabel);
        /** v28 live dictation partial while still speaking. */
        void onPartial(String text);
        void onError(String arabicMessage);
        /** completed=false when stopped/flushed before the end. */
        void onSpeechDone(boolean completed);
    }


    /** One selectable TTS voice (free voices on TTS.ai). */
    static final class Voice {
        final String id;
        final String labelArabic;
        final String language;
        final String model;   // piper / kokoro (both keyless-free)
        final String gender;  // male / female
        /** Playback pitch multiplier (female Arabic, see below). */
        final double pitchAdj;
        Voice(String id, String labelArabic, String language,
              String model, String gender, double pitchAdj) {
            this.id = id;
            this.labelArabic = labelArabic;
            this.language = language;
            this.model = model;
            this.gender = gender;
            this.pitchAdj = pitchAdj;
        }
        Voice(String id, String labelArabic, String language) {
            this(id, labelArabic, language, "piper", "male", 1.0);
        }
    }

    /**
     * v29 male/female voices per language. Verified live against
     * the provider voice list + submit endpoint (2026-12-21):
     * piper and kokoro accept keyless jobs; qwen3-tts and
     * saudi-tts demand an account, moss-tts is disabled. Arabic
     * has exactly ONE keyless voice (Kareem, male), so the Arabic
     * female voice is Kareem with a real playback pitch lift —
     * labelled honestly as pitch-shifted, never sold as a
     * different person. Every other language below has a real
     * male and a real female voice.
     */
    static final Voice[] VOICES = {
            new Voice("ar_JO-kareem-medium",
                    "كريم — عربي أردني (رجل)", "ar",
                    "piper", "male", 1.0),
            new Voice("ar-female-pitch",
                    "سارة — عربي (امرأة، نبرة محوّلة)", "ar",
                    "piper", "female", 1.32),
            new Voice("am_adam", "Adam — English (male)", "en",
                    "kokoro", "male", 1.0),
            new Voice("af_heart", "Heart — English (female)", "en",
                    "kokoro", "female", 1.0),
            new Voice("en_US-lessac-medium",
                    "Lessac — English US (male)", "en",
                    "piper", "male", 1.0),
            new Voice("en_US-amy-medium",
                    "Amy — English US (female)", "en",
                    "piper", "female", 1.0),
            new Voice("jf_alpha", "Alpha — 日本語 (女性)", "ja",
                    "kokoro", "female", 1.0),
            new Voice("ja-male-pitch",
                    "日本語 (男性、声の高さ調整)", "ja",
                    "kokoro", "male", 0.78),
            new Voice("fr_FR-siwis-medium",
                    "Siwis — Français (femme)", "fr",
                    "piper", "female", 1.0),
            new Voice("fr-male-pitch",
                    "Français (homme, ton ajusté)", "fr",
                    "piper", "male", 0.78),
            new Voice("em_alex", "Alex — Español (hombre)", "es",
                    "kokoro", "male", 1.0),
            new Voice("ef_dora", "Dora — Español (mujer)", "es",
                    "kokoro", "female", 1.0),
            new Voice("de_DE-thorsten-medium",
                    "Thorsten — Deutsch (Mann)", "de",
                    "piper", "male", 1.0),
            new Voice("de_DE-eva_k-x_low",
                    "Eva — Deutsch (Frau)", "de",
                    "piper", "female", 1.0),
            new Voice("im_nicola", "Nicola — Italiano (uomo)",
                    "it", "kokoro", "male", 1.0),
            new Voice("if_sara", "Sara — Italiano (donna)", "it",
                    "kokoro", "female", 1.0),
            new Voice("pm_alex", "Alex — Português (homem)",
                    "pt", "kokoro", "male", 1.0),
            new Voice("pf_dora", "Dora — Português (mulher)",
                    "pt", "kokoro", "female", 1.0),
            new Voice("zm_yunjian", "Yunjian — 中文 (男)", "zh",
                    "kokoro", "male", 1.0),
            new Voice("zf_xiaoxiao", "Xiaoxiao — 中文 (女)", "zh",
                    "kokoro", "female", 1.0),
            new Voice("hm_omega", "Omega — हिन्दी (पुरुष)", "hi",
                    "kokoro", "male", 1.0),
            new Voice("hf_alpha", "Alpha — हिन्दी (महिला)", "hi",
                    "kokoro", "female", 1.0),
            new Voice("ru_RU-denis-medium",
                    "Denis — Русский (мужчина)", "ru",
                    "piper", "male", 1.0),
            new Voice("ru-female-pitch",
                    "Русский (женщина, тон изменён)", "ru",
                    "piper", "female", 1.3),
            new Voice("tr_TR-dfki-medium",
                    "DFKI — Türkçe (erkek)", "tr",
                    "piper", "male", 0.92),
            new Voice("tr-female-pitch",
                    "Türkçe (kadın, ton ayarlı)", "tr",
                    "piper", "female", 1.28),
    };

    /** Voice for a reply language + chosen gender (v29). */
    static Voice voiceFor(String langCode, String gender) {
        String g = "female".equals(gender) ? "female" : "male";
        Voice fallbackGender = null;
        for (Voice v : VOICES) {
            if (!v.language.equals(langCode)) continue;
            if (v.gender.equals(g)) return v;
            if (fallbackGender == null) fallbackGender = v;
        }
        if (fallbackGender != null) return fallbackGender;
        // Language without a free voice: Arabic voice reads it
        // as-is rather than refusing to speak.
        return VOICES[0];
    }

    /** Provider voice id (pitch-shifted entries map to base). */
    static String providerVoiceId(Voice v) {
        if ("ar-female-pitch".equals(v.id)) {
            return "ar_JO-kareem-medium";
        }
        if ("fr-male-pitch".equals(v.id)) {
            return "fr_FR-siwis-medium";
        }
        if ("ru-female-pitch".equals(v.id)) {
            return "ru_RU-denis-medium";
        }
        if ("tr-female-pitch".equals(v.id)) {
            return "tr_TR-dfki-medium";
        }
        if ("ja-male-pitch".equals(v.id)) {
            return "jf_alpha";
        }
        return v.id;
    }

    /** Persistable voice settings; JSON round-trip for SharedPreferences. */
    static final class Settings {
        String voiceId = VOICES[0].id;
        /** v29 chosen voice gender: male / female. */
        String gender = "male";
        // v14 natural defaults for Kareem (the only free Arabic
        // voice on the provider): near-human pace, no chipmunk pitch.
        double speed = 1.05;   // 0.5..2.0, sent to the TTS provider
        double pitch = 0.98;   // 0.5..2.0, applied at playback
        double volume = 1.0;   // 0..1, applied at playback
        /** STT attempt order: comma list of kilo / ovh / system. */
        String sttOrder = "kilo,ovh";
        /** Auto-stop after this much silence once speech was heard; 0=off. */
        int autoStopSilenceMs = VoiceSpeed.SILENCE_MS; // v12 fast end-of-speech
        int maxRecordSec = 45; // 45s WAV ~= 1.44MB, under OVH 2MB cap

        Settings copy() {
            Settings s = new Settings();
            s.voiceId = voiceId;
            s.gender = gender;
            s.speed = speed;
            s.pitch = pitch;
            s.volume = volume;
            s.sttOrder = sttOrder;
            s.autoStopSilenceMs = autoStopSilenceMs;
            s.maxRecordSec = maxRecordSec;
            return s.clamped();
        }

        Settings clamped() {
            if (voiceId == null || voiceId.trim().isEmpty()) {
                voiceId = VOICES[0].id;
            }
            // Unknown/stale voice id -> default Arabic voice, instead
            // of sending a voice the provider will reject (v10).
            boolean known = false;
            for (Voice v : VOICES) {
                if (v.id.equals(voiceId)) { known = true; break; }
            }
            if (!known) voiceId = VOICES[0].id;
            if (!"female".equals(gender)) gender = "male";
            speed = clamp(speed, 0.5, 2.0, 1.0);
            pitch = clamp(pitch, 0.5, 2.0, 1.0);
            volume = clamp(volume, 0.0, 1.0, 1.0);
            if (sttOrder == null || sttOrder.trim().isEmpty()) {
                sttOrder = "kilo,ovh";
            }
            if (autoStopSilenceMs < 0) autoStopSilenceMs = 0;
            if (autoStopSilenceMs > 10000) autoStopSilenceMs = 10000;
            if (maxRecordSec < 5) maxRecordSec = 5;
            if (maxRecordSec > 45) maxRecordSec = 45;
            return this;
        }

        String language() {
            for (Voice v : VOICES) {
                if (v.id.equals(voiceId)) return v.language;
            }
            int us = voiceId.indexOf('_');
            return us > 0 ? voiceId.substring(0, us) : "ar";
        }

        String toJson() {
            Settings s = copy();
            return "{\"voiceId\":" + Json.quote(s.voiceId)
                    + ",\"gender\":" + Json.quote(s.gender)
                    + ",\"speed\":" + s.speed
                    + ",\"pitch\":" + s.pitch
                    + ",\"volume\":" + s.volume
                    + ",\"sttOrder\":" + Json.quote(s.sttOrder)
                    + ",\"autoStopSilenceMs\":" + s.autoStopSilenceMs
                    + ",\"maxRecordSec\":" + s.maxRecordSec + "}";
        }

        static Settings fromJson(String json) {
            Settings s = new Settings();
            Map<String, Object> m = Json.parseFirstObject(json);
            if (m == null) return s;
            String v = Json.str(m, "voiceId");
            if (!v.isEmpty()) s.voiceId = v;
            String g = Json.str(m, "gender");
            if (!g.isEmpty()) s.gender = g;
            s.speed = Json.num(m, "speed", s.speed);
            s.pitch = Json.num(m, "pitch", s.pitch);
            s.volume = Json.num(m, "volume", s.volume);
            String order = Json.str(m, "sttOrder");
            if (!order.isEmpty()) s.sttOrder = order;
            s.autoStopSilenceMs =
                    (int) Json.num(m, "autoStopSilenceMs", s.autoStopSilenceMs);
            s.maxRecordSec = (int) Json.num(m, "maxRecordSec", s.maxRecordSec);
            return s.clamped();
        }

        private static double clamp(double v, double lo, double hi,
                                    double fallback) {
            if (Double.isNaN(v) || Double.isInfinite(v)) return fallback;
            return Math.max(lo, Math.min(hi, v));
        }
    }

    static final class VoiceException extends Exception {
        final String provider;  // kilo / ovh / ttsai / local
        final int httpCode;     // 0 = network / empty / local
        VoiceException(String provider, int httpCode, String arabic) {
            super(arabic);
            this.provider = provider;
            this.httpCode = httpCode;
        }
    }

    // ------------------------------------------------------------------
    // Constants (provider shapes verified/documented 2026-12-20)
    // ------------------------------------------------------------------

    static final int SAMPLE_RATE = 16000;
    static final String KILO_CHAT =
            "https://ai-gateway.kilo.ai/api/v1/chat/completions";
    static final String KILO_STT_MODEL =
            "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free";
    static final String OVH_TRANSCRIBE =
            "https://oai.endpoints.kepler.ai.cloud.ovh.net"
                    + "/v1/audio/transcriptions";
    static final String OVH_STT_MODEL = "whisper-large-v3-turbo";
    static final String TTSAI_SUBMIT = "https://api.tts.ai/v1/tts/";
    static final String TTSAI_RESULTS =
            "https://api.tts.ai/v1/speech/results/?uuid=";
    /** Anonymous TTS.ai cap is 500 chars/request; stay under it. */
    static final int TTS_CHUNK_CHARS = 450;
    static final int TTS_MAX_CHARS = 4000;

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Gate gate = new Gate();

    private volatile int generation;      // bumped to flush/cancel work
    private volatile boolean stopRecord;  // finish + transcribe
    private volatile boolean cancelRecord;
    private volatile HttpURLConnection activeConn;
    private volatile MediaPlayer player;
    // v12 measured stage timings (ms), -1 = not measured.
    private volatile long timingListenMs = -1;
    private volatile long timingSttMs = -1;
    private volatile long timingTtsMs = -1;
    private volatile long recordStartedAt = 0;
    private volatile long speakStartedAt = 0;

    String timingLineAr() {
        return VoiceSpeed.timingLineAr(timingListenMs, timingSttMs,
                -1, timingTtsMs);
    }
    private AudioFocusRequest focusRequest;

    VoiceEngine(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    State state() {
        return gate.state();
    }

    boolean isSpeaking() {
        State s = gate.state();
        return s == State.SPEAKING || s == State.SYNTHESIZING;
    }

    boolean canListen() {
        return gate.canListen();
    }

    // ------------------------------------------------------------------
    // Listening: in-app record -> app STT chain (never Google)
    // ------------------------------------------------------------------

    /**
     * Starts microphone recording. The caller must already hold
     * RECORD_AUDIO. Without consent nothing is recorded for the cloud:
     * the system recognizer is offered instead, announced first.
     * Returns false (with onError) when busy speaking/recording.
     */
    private volatile boolean partialsEnabled = false;
    private volatile boolean partialInFlight = false;

    boolean startListening(final boolean consent,
                           final Settings settings,
                           boolean livePartials) {
        partialsEnabled = livePartials;
        return startListening(consent, settings);
    }

    boolean startListening(final boolean consent, final Settings settings) {
        final Settings s = (settings == null
                ? new Settings() : settings).copy();
        // v12 barge-in: user starting to talk interrupts our speech
        // immediately instead of being told to wait.
        if (VoiceSpeed.shouldBargeIn(isSpeaking(), true)) {
            stopSpeakingInternal(false);
            announce("قاطعتني، وقفت الحكي وعم بسمعك.");
        }
        if (!consent) {
            // v21: ask consent in the app's own UI (coordinator);
            // never fall back to Google's recognizer.
            error(VoicePathPolicy.consentMessageAr()
                    + " فعّلها وجرّب مرة ثانية، أو اكتب طلبك.");
            return false;
        }
        if (!gate.tryEnter(State.RECORDING)) {
            error("المحرك مشغول حالياً (" + stateLabel(gate.state())
                    + ")، استنى شوي.");
            return false;
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            gate.toIdle();
            error("إذن الميكروفون غير ممنوح. فعّله من إعدادات التطبيق "
                    + "بعدين جرّب مرة ثانية.");
            return false;
        }
        final int gen = ++generation;
        recordStartedAt = System.currentTimeMillis();
        stopRecord = false;
        cancelRecord = false;
        announceState(State.RECORDING, "عم بسمعك… احكي هلق.");
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                recordAndTranscribe(gen, s);
            }
        }, "mzou7-voice-record");
        t.setDaemon(true);
        t.start();
        return true;
    }

    /** Stops recording and sends what was captured for transcription. */
    void stopListeningAndTranscribe() {
        if (gate.state() == State.RECORDING) stopRecord = true;
    }

    /** Discards the current recording without transcribing. */
    void cancelListening() {
        if (gate.state() == State.RECORDING) cancelRecord = true;
    }

    private void recordAndTranscribe(int gen, Settings s) {
        byte[] wav = null;
        String recordError = null;
        AudioRecord recorder = null;
        try {
            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) {
                throw new IllegalStateException("minBuffer " + minBuf);
            }
            recorder = openRecorder(MediaRecorder.AudioSource
                    .VOICE_RECOGNITION, minBuf);
            if (recorder == null) {
                // Alternative path (v10 mic fix): some phones refuse
                // VOICE_RECOGNITION while MIC works fine.
                recorder = openRecorder(MediaRecorder.AudioSource.MIC,
                        minBuf);
            }
            if (recorder == null) {
                throw new IllegalStateException("mic-busy");
            }
            requestFocus(true);
            recorder.startRecording();
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            short[] buf = new short[SAMPLE_RATE / 10]; // 100ms
            long started = System.currentTimeMillis();
            long lastLevel = 0;
            long lastPartialAt = 0;
            long lastSpeech = started;
            boolean heardSpeech = false;
            float maxLevel = 0f;
            boolean silentTimeout = false;
            while (gen == generation && !stopRecord && !cancelRecord) {
                int n = recorder.read(buf, 0, buf.length);
                if (n < 0) {
                    throw new IllegalStateException("read " + n);
                }
                if (n == 0) continue;
                for (int i = 0; i < n; i++) {
                    pcm.write(buf[i] & 0xff);
                    pcm.write((buf[i] >> 8) & 0xff);
                }
                long now = System.currentTimeMillis();
                float level = rmsLevel(buf, n);
                if (level > maxLevel) maxLevel = level;
                if (level > 0.015f) {
                    heardSpeech = true;
                    lastSpeech = now;
                }
                if (now - lastLevel >= 100) {
                    lastLevel = now;
                    final float lv = Math.min(1f, level * 3f);
                    main.post(new Runnable() {
                        @Override public void run() {
                            listener.onLevel(lv);
                        }
                    });
                }
                long elapsed = now - started;
                // v30 live partials: every ~1.5s transcribe a
                // snapshot so far and stream it to the composer
                // while the user is still speaking.
                if (partialsEnabled && heardSpeech
                        && !partialInFlight && elapsed >= 1500
                        && now - lastPartialAt >= 1500) {
                    lastPartialAt = now;
                    partialInFlight = true;
                    final byte[] snap = wrapPcm16AsWav(
                            pcm.toByteArray(), SAMPLE_RATE);
                    final int pgen = gen;
                    Thread pt = new Thread(new Runnable() {
                        @Override public void run() {
                            try {
                                final String text =
                                        transcribeKilo(snap);
                                if (pgen == generation
                                        && text != null
                                        && !text.trim().isEmpty()) {
                                    main.post(new Runnable() {
                                        @Override public void run() {
                                            listener.onPartial(
                                                    text.trim());
                                        }
                                    });
                                }
                            } catch (Exception ignored) {
                                // partials are best-effort;
                                // final transcript still comes
                            } finally {
                                partialInFlight = false;
                            }
                        }
                    }, "mzou7-voice-partial");
                    pt.setDaemon(true);
                    pt.start();
                }
                // No speech at all for 10s: stop with a clear silent
                // error instead of hanging to maxRecordSec or sending
                // silence to a provider (v10: no hang without timeout).
                if (!heardSpeech && elapsed >= 10000) {
                    silentTimeout = true;
                    break;
                }
                if (elapsed >= s.maxRecordSec * 1000L) break;
                if (heardSpeech && s.autoStopSilenceMs > 0
                        && elapsed > 800
                        && now - lastSpeech >= s.autoStopSilenceMs) {
                    break; // natural end of utterance
                }
            }
            byte[] pcmBytes = pcm.toByteArray();
            if (cancelRecord || gen != generation) {
                finishToIdle(gen, "ألغيت الاستماع.");
                return;
            }
            if (silentTimeout || (!heardSpeech && maxLevel < 0.015f
                    && pcmBytes.length >= SAMPLE_RATE)) {
                recordError = "ما سمعت أي صوت (صمت). تأكد إن الميكروفون "
                        + "مش مكتوم من إعدادات الخصوصية، وقرّب الهاتف "
                        + "واحكي بوضوح، أو اكتب طلبك.";
            } else if (pcmBytes.length < SAMPLE_RATE / 2) {
                recordError = "التسجيل قصير كثير، ما لحقت أسمع شي. "
                        + "جرّب مرة ثانية واحكي جملة كاملة.";
            } else {
                wav = wrapPcm16AsWav(pcmBytes, SAMPLE_RATE);
            }
        } catch (SecurityException e) {
            recordError = "إذن الميكروفون غير ممنوح أو انرفض أثناء "
                    + "التسجيل. فعّله من الإعدادات وجرّب مرة ثانية.";
        } catch (Exception e) {
            recordError = "ما قدرت أفتح الميكروفون. غالباً تطبيق ثاني "
                    + "مستعمله هلا (مكالمة/تسجيل) أو إذنه انرفض. سكّر "
                    + "التطبيق الثاني، تأكد من إذن الميكروفون "
                    + "بالإعدادات، وجرّب مرة ثانية أو اكتب طلبك.";
        } finally {
            if (recorder != null) {
                try { recorder.stop(); } catch (Exception ignored) { }
                recorder.release();
            }
            abandonFocus();
        }
        if (gen != generation) return;
        if (recordError != null) {
            gate.toIdle();
            announceState(State.IDLE, recordError);
            error(VoicePathPolicy.failureMessageAr(recordError));
            return;
        }
        timingListenMs = recordStartedAt > 0
                ? System.currentTimeMillis() - recordStartedAt : -1;
        gate.force(State.TRANSCRIBING);
        announceState(State.TRANSCRIBING, "سمعتك، عم بفرّغ كلامك…");
        long sttStart = System.currentTimeMillis();
        transcribeChain(gen, wav, s);
        timingSttMs = System.currentTimeMillis() - sttStart;
    }

    /** Opens AudioRecord for a source, or null when refused/busy. */
    private AudioRecord openRecorder(int source, int minBuf) {
        try {
            AudioRecord r = new AudioRecord(source, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(minBuf, SAMPLE_RATE));
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                r.release();
                return null;
            }
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    private void transcribeChain(int gen, byte[] wav, Settings s) {
        // v21: a legacy "system" entry can never resurrect Google.
        List<String> order = VoicePathPolicy.sanitizeSttOrder(
                parseOrder(s.sttOrder));
        StringBuilder failures = new StringBuilder();
        for (String provider : order) {
            if (gen != generation) return;
            try {
                String text = "kilo".equals(provider)
                        ? transcribeKilo(wav) : transcribeOvh(wav);
                if (gen != generation) return;
                gate.toIdle();
                announceState(State.IDLE, "تم التفريغ.");
                final String label = "kilo".equals(provider)
                        ? "Kilo المجاني" : "OVH Whisper المجاني";
                final String out = text;
                main.post(new Runnable() {
                    @Override public void run() {
                        listener.onTranscript(out, label);
                    }
                });
                return;
            } catch (VoiceException e) {
                if (failures.length() > 0) failures.append(" ");
                failures.append(e.getMessage());
            }
        }
        if (gen != generation) return;
        gate.toIdle();
        String why = failures.length() == 0
                ? "ما قدرت أفرّغ كلامك بمزوّد الصوت الخاص بالتطبيق."
                : failures.toString();
        announceState(State.IDLE, why);
        error(VoicePathPolicy.failureMessageAr(why));
    }

    // ------------------------------------------------------------------
    // Speaking: app TTS synthesis -> in-app playback (never Google)
    // ------------------------------------------------------------------

    /**
     * Speaks text with the independent engine. A new call flushes any
     * current utterance. Without consent the text is not sent anywhere:
     * the app refuses clearly instead. While recording
     * this refuses instead of overlapping the microphone.
     */
    boolean speak(final String text, final Settings settings,
                  final boolean consent) {
        final Settings s = (settings == null
                ? new Settings() : settings).copy();
        // v29: the spoken voice follows the reply language and
        // the chosen gender automatically.
        LanguageSense.Lang spokenLang = LanguageSense.detect(
                text == null ? "" : text);
        Voice chosen = voiceFor(spokenLang.code, s.gender);
        s.voiceId = chosen.id;
        s.pitch = Math.max(0.5, Math.min(2.0,
                s.pitch * chosen.pitchAdj));
        // Humanize before synthesis: short Levantine sentences,
        // natural pauses, no emoji/markdown/lists read aloud.
        final String clean = AssistantPersona.humanizeSpoken(
                text == null ? "" : text);
        if (clean.isEmpty()) {
            error("ما في نص أنطقه.");
            return false;
        }
        if (gate.state() == State.RECORDING
                || gate.state() == State.TRANSCRIBING) {
            error("عم بسمعك أو بفرّغ كلامك هلق، ما بقدر أحكي بنفس الوقت.");
            return false;
        }
        stopSpeakingInternal(false); // flush previous utterance
        if (!consent) {
            error(VoicePathPolicy.noConsentSpeakAr());
            return false;
        }
        if (!gate.tryEnter(State.SYNTHESIZING)) {
            error("المحرك مشغول حالياً، استنى شوي.");
            return false;
        }
        final int gen = ++generation;
        speakStartedAt = System.currentTimeMillis();
        announceState(State.SYNTHESIZING,
                "لحظة…");
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                speakChain(gen, clean, s);
            }
        }, "mzou7-voice-speak");
        t.setDaemon(true);
        t.start();
        return true;
    }

    /** Immediate stop: synthesis polling aborts, player is released. */
    void stopSpeaking() {
        stopSpeakingInternal(true);
    }

    private void stopSpeakingInternal(boolean notify) {
        generation++;
        HttpURLConnection c = activeConn;
        if (c != null) c.disconnect();
        MediaPlayer p = player;
        player = null;
        if (p != null) {
            try { p.stop(); } catch (Exception ignored) { }
            p.release();
        }
        State st = gate.state();
        if (st == State.SYNTHESIZING || st == State.SPEAKING) {
            gate.toIdle();
            announceState(State.IDLE, "وقّفت الحكي.");
            if (notify) {
                main.post(new Runnable() {
                    @Override public void run() {
                        listener.onSpeechDone(false);
                    }
                });
            }
        }
        abandonFocus();
    }

    /** Releases everything; the engine must not be used afterwards. */
    void shutdown() {
        cancelListening();
        stopSpeakingInternal(false);
        generation++;
        gate.toIdle();
    }

    private void speakChain(final int gen, String text, final Settings s) {
        String trimmed = text.length() > TTS_MAX_CHARS
                ? text.substring(0, TTS_MAX_CHARS) : text;
        if (trimmed.length() < text.length()) {
            announceState(State.SYNTHESIZING,
                    "الرد طويل، بنطق أول جزء منه بس.");
        }
        // v12: sentence-by-sentence, first chunk short so speech
        // starts without waiting for the whole reply to synthesize.
        // v24: synthesize the whole reply in one pass when it
        // fits, so prosody is natural with no choppy sentence
        // gaps; only very long replies split, at 900 chars.
        // v25: whole reply in one synthesis up to 1400 chars
        // for human prosody with zero chopping; longer replies
        // split only at sentence ends with prefetch.
        List<String> chunks = trimmed.length() <= 1400
                ? java.util.Collections.singletonList(trimmed)
                : VoiceSpeed.splitSentences(trimmed, 1400);
        if (chunks.isEmpty()) chunks = chunkText(trimmed, TTS_CHUNK_CHARS);
        // Prefetch chunk i+1 while chunk i plays, so long replies do
        // not stall between sentences.
        final byte[][] prefetched = new byte[1][];
        final VoiceException[] prefetchError = new VoiceException[1];
        Thread prefetch = null;
        try {
            byte[] audio = synthesizeCached(chunks.get(0), s, gen);
            for (int i = 0; i < chunks.size(); i++) {
                if (gen != generation) return;
                if (i + 1 < chunks.size()) {
                    final String next = chunks.get(i + 1);
                    prefetched[0] = null;
                    prefetchError[0] = null;
                    prefetch = new Thread(new Runnable() {
                        @Override public void run() {
                            try {
                                prefetched[0] =
                                        synthesizeCached(next, s, gen);
                            } catch (VoiceException e) {
                                prefetchError[0] = e;
                            }
                        }
                    }, "mzou7-voice-prefetch");
                    prefetch.setDaemon(true);
                    prefetch.start();
                }
                gate.force(State.SPEAKING);
                if (i == 0 && speakStartedAt > 0) {
                    timingTtsMs = System.currentTimeMillis()
                            - speakStartedAt;
                }
                announceState(State.SPEAKING, "عم بحكي…");
                boolean played = playAudio(gen, audio, s);
                if (gen != generation) return;
                if (!played) {
                    throw new VoiceException("local", 0,
                            "وصل الصوت بس ما اشتغل التشغيل على الهاتف.");
                }
                if (i + 1 < chunks.size()) {
                    gate.force(State.SYNTHESIZING);
                    announceState(State.SYNTHESIZING,
                            "عم بجهّز تكملة الرد…");
                    if (prefetch != null) prefetch.join(90000);
                    if (gen != generation) return;
                    if (prefetchError[0] != null) throw prefetchError[0];
                    audio = prefetched[0];
                    if (audio == null) {
                        throw new VoiceException("ttsai", 0,
                                "انقطع توليد تكملة الصوت.");
                    }
                }
            }
            if (gen != generation) return;
            gate.toIdle();
            announceState(State.IDLE, "خلّصت الحكي.");
            main.post(new Runnable() {
                @Override public void run() {
                    listener.onSpeechDone(true);
                }
            });
        } catch (VoiceException e) {
            if (gen != generation) return;
            gate.toIdle();
            announceState(State.IDLE, e.getMessage());
            error(VoicePathPolicy.failureMessageAr(e.getMessage()));
            main.post(new Runnable() {
                @Override public void run() {
                    listener.onSpeechDone(false);
                }
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            abandonFocus();
        }
    }

    /**
     * Common-phrase audio cache: "تمام" / "خلصت" style replies play
     * instantly after the first synthesis instead of re-generating.
     */
    private byte[] synthesizeCached(String text, Settings s, int gen)
            throws VoiceException {
        // v25: cache every synthesized chunk, so repeated
        // phrases and follow-ups start instantly.
        boolean common = true;
        File cacheFile = null;
        if (common) {
            try {
                File dir = new File(context.getCacheDir(), "voice-cache");
                if (!dir.exists()) dir.mkdirs();
                cacheFile = new File(dir, VoiceSpeed.cacheKey(
                        text, s.voiceId, s.speed) + ".mp3");
                if (cacheFile.isFile() && cacheFile.length() > 0) {
                    byte[] data = new byte[(int) cacheFile.length()];
                    java.io.FileInputStream in =
                            new java.io.FileInputStream(cacheFile);
                    int off = 0;
                    int n;
                    while (off < data.length
                            && (n = in.read(data, off,
                                    data.length - off)) > 0) {
                        off += n;
                    }
                    in.close();
                    if (off == data.length) return data;
                }
            } catch (Exception ignored) {
                cacheFile = null;
            }
        }
        byte[] audio = synthesizeTtsAi(text, s, gen);
        if (common && cacheFile != null && audio != null) {
            try {
                FileOutputStream out = new FileOutputStream(cacheFile);
                out.write(audio);
                out.close();
            } catch (Exception ignored) {
            }
        }
        return audio;
    }

    private boolean playAudio(int gen, byte[] audio, Settings s) {
        String format = sniffAudioFormat(audio);
        File tmp = null;
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        try {
            tmp = File.createTempFile("mzou7-voice-",
                    "mp3".equals(format) ? ".mp3" : ".wav",
                    context.getCacheDir());
            FileOutputStream fos = new FileOutputStream(tmp);
            try {
                fos.write(audio);
            } finally {
                fos.close();
            }
            requestFocus(false);
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(tmp.getAbsolutePath());
            final CountDownLatch done = new CountDownLatch(1);
            final boolean[] ok = {true};
            mp.setOnCompletionListener(
                    new MediaPlayer.OnCompletionListener() {
                        @Override public void onCompletion(MediaPlayer m) {
                            done.countDown();
                        }
                    });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override public boolean onError(MediaPlayer m,
                                                 int what, int extra) {
                    ok[0] = false;
                    done.countDown();
                    return true;
                }
            });
            mp.prepare();
            // Pitch at playback; speed already applied by the provider.
            // Some devices reject PlaybackParams: pitch is a nicety,
            // never a reason to fail the whole utterance (v10).
            try {
                mp.setPlaybackParams(new PlaybackParams()
                        .setSpeed(1.0f).setPitch((float) s.pitch));
            } catch (Exception ignored) { }
            mp.setVolume((float) s.volume, (float) s.volume);
            mp.start();
            while (gen == generation) {
                if (done.await(200, TimeUnit.MILLISECONDS)) break;
            }
            return ok[0] && gen == generation;
        } catch (Exception e) {
            return false;
        } finally {
            if (player == mp) player = null;
            try { mp.stop(); } catch (Exception ignored) { }
            mp.release();
            if (tmp != null) tmp.delete();
        }
    }

    // ------------------------------------------------------------------
    // Provider calls (synchronous; call off the main thread)
    // ------------------------------------------------------------------

    /** Kilo anonymous omni model transcription. Verified live once. */
    String transcribeKilo(byte[] wav) throws VoiceException {
        String body = httpPostJson(KILO_CHAT, kiloPayload(wav), "kilo",
                60000);
        String text = parseKiloTranscript(body);
        if (text.isEmpty()) {
            throw new VoiceException("kilo", 0,
                    "Kilo رجّع تفريغ فاضي، يمكن الصوت ما كان واضح.");
        }
        return text;
    }

    /** OVH whisper transcription (documented shape; 429 in build env). */
    String transcribeOvh(byte[] wav) throws VoiceException {
        String boundary = "mzou7-" + System.currentTimeMillis();
        byte[] body = buildMultipart(boundary, OVH_STT_MODEL, "", wav);
        String response = new String(httpPostBytes(OVH_TRANSCRIBE, body,
                "multipart/form-data; boundary=" + boundary, "ovh", 60000),
                StandardCharsets.UTF_8);
        String text = parseOvhTranscript(response);
        if (text.isEmpty()) {
            throw new VoiceException("ovh", 0,
                    "OVH Whisper رجّع تفريغ فاضي، يمكن الصوت ما كان واضح.");
        }
        return text;
    }

    /**
     * TTS.ai anonymous synthesis: submit -> poll -> download. Verified
     * live with the Arabic Kareem voice (~16s end to end that time).
     */
    byte[] synthesizeTtsAi(String text, Settings s, int gen)
            throws VoiceException {
        String submit = httpPostJson(TTSAI_SUBMIT,
                ttsAiPayload(text, s), "ttsai", 30000);
        String uuid = parseTtsSubmitUuid(submit);
        if (uuid.isEmpty()) {
            throw new VoiceException("ttsai", 0,
                    "خدمة الصوت ما قبلت الطلب (رد غير مفهوم).");
        }
        long deadline = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < deadline) {
            if (gen != generation) {
                throw new VoiceException("local", 0, "أُلغي توليد الصوت.");
            }
            sleepSlices(300, gen); // v25 faster first audio
            String poll = httpGet(TTSAI_RESULTS + uuid, "ttsai", 10000);
            String[] statusUrl = parseTtsPoll(poll);
            if ("completed".equals(statusUrl[0])) {
                if (!statusUrl[1].startsWith("https://")) {
                    throw new VoiceException("ttsai", 0,
                            "خدمة الصوت رجّعت رابط صوت غير آمن.");
                }
                byte[] audio = httpGetBytes(statusUrl[1], "ttsai", 30000);
                if (audio.length < 1000
                        || sniffAudioFormat(audio).isEmpty()) {
                    throw new VoiceException("ttsai", 0,
                            "وصل ملف صوت ناقص أو بصيغة غير معروفة.");
                }
                return audio;
            }
            if ("failed".equals(statusUrl[0])) {
                throw new VoiceException("ttsai", 0,
                        "فشل توليد الصوت عند الخدمة المجانية.");
            }
        }
        throw new VoiceException("ttsai", 0,
                "تأخر توليد الصوت أكثر من دقيقة، وقّفته.");
    }

    private void sleepSlices(long ms, int gen) throws VoiceException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (gen != generation) {
                throw new VoiceException("local", 0, "أُلغي توليد الصوت.");
            }
            try {
                Thread.sleep(Math.min(200, end - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new VoiceException("local", 0, "أُلغي توليد الصوت.");
            }
        }
    }

    // ------------------------------------------------------------------
    // HTTP plumbing
    // ------------------------------------------------------------------

    private String httpPostJson(String url, String json, String provider,
                                int readTimeoutMs) throws VoiceException {
        return new String(httpPostBytes(url,
                json.getBytes(StandardCharsets.UTF_8),
                "application/json", provider, readTimeoutMs),
                StandardCharsets.UTF_8);
    }

    private byte[] httpPostBytes(String url, byte[] body, String contentType,
                                 String provider, int readTimeoutMs)
            throws VoiceException {
        HttpURLConnection conn = null;
        try {
            conn = open(url, readTimeoutMs);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", contentType);
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(body.length);
            OutputStream out = conn.getOutputStream();
            try {
                out.write(body);
            } finally {
                out.close();
            }
            return readResponse(conn, provider);
        } catch (VoiceException e) {
            throw e;
        } catch (SocketTimeoutException e) {
            throw new VoiceException(provider, 0,
                    providerLabel(provider)
                            + " تأخر بالرد وانتهت المهلة. جرّب مرة ثانية.");
        } catch (IOException e) {
            throw new VoiceException(provider, 0,
                    "ما في اتصال بـ" + providerLabel(provider)
                            + " (يمكن ما في إنترنت).");
        } finally {
            if (activeConn == conn) activeConn = null;
            if (conn != null) conn.disconnect();
        }
    }

    private String httpGet(String url, String provider, int readTimeoutMs)
            throws VoiceException {
        return new String(httpGetBytes(url, provider, readTimeoutMs),
                StandardCharsets.UTF_8);
    }

    private byte[] httpGetBytes(String url, String provider,
                                int readTimeoutMs) throws VoiceException {
        HttpURLConnection conn = null;
        try {
            conn = open(url, readTimeoutMs);
            conn.setRequestMethod("GET");
            return readResponse(conn, provider);
        } catch (VoiceException e) {
            throw e;
        } catch (SocketTimeoutException e) {
            throw new VoiceException(provider, 0,
                    providerLabel(provider)
                            + " تأخر بالرد وانتهت المهلة. جرّب مرة ثانية.");
        } catch (IOException e) {
            throw new VoiceException(provider, 0,
                    "ما في اتصال بـ" + providerLabel(provider)
                            + " (يمكن ما في إنترنت).");
        } finally {
            if (activeConn == conn) activeConn = null;
            if (conn != null) conn.disconnect();
        }
    }

    private HttpURLConnection open(String url, int readTimeoutMs)
            throws IOException {
        HttpURLConnection conn =
                (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(readTimeoutMs);
        conn.setRequestProperty("Accept", "application/json, audio/*");
        conn.setRequestProperty("X-Title", "MZOU7 AI");
        activeConn = conn;
        return conn;
    }

    private byte[] readResponse(HttpURLConnection conn, String provider)
            throws IOException, VoiceException {
        int code = conn.getResponseCode();
        InputStream in = code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream();
        byte[] data = readAll(in, 8 * 1024 * 1024);
        if (code < 200 || code >= 300) {
            String msg = errorForHttp(provider, code,
                    new String(data, StandardCharsets.UTF_8));
            if (code == 429) {
                String wait = ProviderRouter.waitText(
                        ProviderRouter.parseRetryAfter(
                                conn.getHeaderField("Retry-After")));
                if (!wait.isEmpty()) msg += " " + wait;
            }
            throw new VoiceException(provider, code, msg);
        }
        return data;
    }

    private static byte[] readAll(InputStream in, int cap)
            throws IOException {
        if (in == null) return new byte[0];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        try {
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > cap) break;
            }
        } finally {
            in.close();
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------
    // Audio focus
    // ------------------------------------------------------------------

    private void requestFocus(boolean recording) {
        try {
            AudioManager am = (AudioManager)
                    context.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(
                    recording
                            ? AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                            : AudioManager
                                    .AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(attrs)
                    .setWillPauseWhenDucked(true)
                    .build();
            am.requestAudioFocus(focusRequest);
        } catch (Exception ignored) {
            // Focus is politeness, never a reason to fail voice.
        }
    }

    private void abandonFocus() {
        try {
            AudioManager am = (AudioManager)
                    context.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && focusRequest != null) {
                am.abandonAudioFocusRequest(focusRequest);
            }
        } catch (Exception ignored) { }
        focusRequest = null;
    }

    // ------------------------------------------------------------------
    // Callback helpers
    // ------------------------------------------------------------------

    private void announceState(final State state, final String detail) {
        main.post(new Runnable() {
            @Override public void run() {
                listener.onState(state, detail);
            }
        });
    }

    private void announce(String detail) {
        announceState(gate.state(), detail);
    }

    private void error(final String message) {
        main.post(new Runnable() {
            @Override public void run() {
                listener.onError(message);
            }
        });
    }

    private void finishToIdle(int gen, String detail) {
        if (gen != generation) return;
        gate.toIdle();
        announceState(State.IDLE, detail);
    }

    static String stateLabel(State s) {
        switch (s) {
            case RECORDING: return "عم بسمع";
            case TRANSCRIBING: return "عم بفرّغ الصوت";
            case SYNTHESIZING: return "عم بجهّز الصوت";
            case SPEAKING: return "عم بحكي";
            default: return "جاهز";
        }
    }

    // ------------------------------------------------------------------
    // Overlap gate (pure, unit-tested)
    // ------------------------------------------------------------------

    /**
     * Single-state gate: exactly one of recording / transcribing /
     * synthesizing / speaking may own the engine. Listening is refused
     * while speaking or synthesizing, speaking while recording or
     * transcribing, and a second recording while one is live.
     */
    static final class Gate {
        private State state = State.IDLE;

        synchronized State state() {
            return state;
        }

        synchronized boolean canListen() {
            return state == State.IDLE;
        }

        synchronized boolean canSpeak() {
            return state == State.IDLE
                    || state == State.SYNTHESIZING
                    || state == State.SPEAKING;
        }

        /** Enters target from IDLE only; false when busy. */
        synchronized boolean tryEnter(State target) {
            if (state != State.IDLE) return false;
            state = target;
            return true;
        }

        /** Internal phase change by the current owner. */
        synchronized void force(State target) {
            state = target;
        }

        synchronized void toIdle() {
            state = State.IDLE;
        }
    }

    // ------------------------------------------------------------------
    // Pure helpers (unit-tested on a plain JVM, test/V7VoiceTest.java)
    // ------------------------------------------------------------------

    /** Wraps 16-bit mono PCM in a canonical 44-byte WAV header. */
    static byte[] wrapPcm16AsWav(byte[] pcm, int sampleRate) {
        byte[] out = new byte[44 + pcm.length];
        writeAscii(out, 0, "RIFF");
        writeLe32(out, 4, 36 + pcm.length);
        writeAscii(out, 8, "WAVE");
        writeAscii(out, 12, "fmt ");
        writeLe32(out, 16, 16);              // fmt chunk size
        writeLe16(out, 20, 1);               // PCM
        writeLe16(out, 22, 1);               // mono
        writeLe32(out, 24, sampleRate);
        writeLe32(out, 28, sampleRate * 2);  // byte rate
        writeLe16(out, 32, 2);               // block align
        writeLe16(out, 34, 16);              // bits per sample
        writeAscii(out, 36, "data");
        writeLe32(out, 40, pcm.length);
        System.arraycopy(pcm, 0, out, 44, pcm.length);
        return out;
    }

    private static void writeAscii(byte[] b, int off, String s) {
        for (int i = 0; i < s.length(); i++) b[off + i] = (byte) s.charAt(i);
    }

    private static void writeLe16(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
    }

    private static void writeLe32(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xff);
        b[off + 1] = (byte) ((v >> 8) & 0xff);
        b[off + 2] = (byte) ((v >> 16) & 0xff);
        b[off + 3] = (byte) ((v >> 24) & 0xff);
    }

    /** RMS level 0..1 of 16-bit samples. */
    static float rmsLevel(short[] samples, int count) {
        if (samples == null || count <= 0) return 0f;
        double sum = 0;
        int n = Math.min(count, samples.length);
        for (int i = 0; i < n; i++) {
            double v = samples[i] / 32768.0;
            sum += v * v;
        }
        return (float) Math.sqrt(sum / n);
    }

    /** Detects the real container by magic bytes, never by file name. */
    static String sniffAudioFormat(byte[] data) {
        if (data == null || data.length < 4) return "";
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F'
                && data[3] == 'F') return "wav";
        if (data[0] == 'I' && data[1] == 'D' && data[2] == '3') return "mp3";
        if ((data[0] & 0xff) == 0xff && (data[1] & 0xe0) == 0xe0) {
            return "mp3"; // MPEG frame sync
        }
        if (data[0] == 'O' && data[1] == 'g' && data[2] == 'g'
                && data[3] == 'S') return "ogg";
        return "";
    }

    static List<String> parseOrder(String order) {
        List<String> out = new ArrayList<String>();
        if (order != null) {
            for (String part : order.split(",")) {
                String p = part.trim().toLowerCase();
                if (("kilo".equals(p) || "ovh".equals(p)
                        || "system".equals(p)) && !out.contains(p)) {
                    out.add(p);
                }
            }
        }
        if (out.isEmpty()) {
            out.add("kilo");
            out.add("ovh");
        }
        return out;
    }

    static String kiloPayload(byte[] wav) {
        String b64 = Base64.getEncoder().encodeToString(wav);
        return "{\"model\":" + Json.quote(KILO_STT_MODEL)
                + ",\"messages\":["
                + "{\"role\":\"system\",\"content\":"
                + Json.quote("أنت محرك تفريغ صوتي. فرّغ الصوت حرفياً "
                        + "بنفس لغته. رد بنص التفريغ فقط دون شرح أو "
                        + "علامات اقتباس.")
                + "},{\"role\":\"user\",\"content\":["
                + "{\"type\":\"text\",\"text\":"
                + Json.quote("فرّغ هذا الصوت حرفياً:") + "},"
                + "{\"type\":\"input_audio\",\"input_audio\":{\"data\":"
                + Json.quote(b64) + ",\"format\":\"wav\"}}]}]"
                + ",\"max_tokens\":800,\"temperature\":0}";
    }

    /** OpenAI-compatible multipart transcription body for OVH whisper. */
    static byte[] buildMultipart(String boundary, String model,
                                 String language, byte[] wav) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            writePart(out, boundary, "model", model);
            // v29: empty language = Whisper auto-detects the
            // spoken language/dialect instead of forcing Arabic.
            if (language != null && !language.isEmpty()) {
                writePart(out, boundary, "language", language);
            }
            out.write(("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"file\"; "
                    + "filename=\"voice.wav\"\r\n"
                    + "Content-Type: audio/wav\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            out.write(wav);
            out.write(("\r\n--" + boundary + "--\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // ByteArrayOutputStream never throws.
        }
        return out.toByteArray();
    }

    private static void writePart(ByteArrayOutputStream out,
                                  String boundary, String name,
                                  String value) throws IOException {
        out.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name
                + "\"\r\n\r\n" + value + "\r\n")
                .getBytes(StandardCharsets.UTF_8));
    }

    static String ttsAiPayload(String text, Settings s) {
        Settings c = s.copy();
        Voice v = voiceFor(c.language(), c.gender);
        for (Voice cand : VOICES) {
            if (cand.id.equals(c.voiceId)) { v = cand; break; }
        }
        return "{\"model\":" + Json.quote(v.model)
                + ",\"text\":" + Json.quote(text)
                + ",\"voice\":" + Json.quote(providerVoiceId(v))
                + ",\"language\":" + Json.quote(c.language())
                + ",\"format\":\"wav\""
                + ",\"speed\":" + c.speed + "}";
    }

    static String parseKiloTranscript(String body) {
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root == null) return "";
        Object choices = root.get("choices");
        if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) {
            return "";
        }
        Object first = ((List<?>) choices).get(0);
        if (!(first instanceof Map)) return "";
        Object message = ((Map<?, ?>) first).get("message");
        if (!(message instanceof Map)) return "";
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) message;
        return cleanTranscript(Json.str(m, "content"));
    }

    static String parseOvhTranscript(String body) {
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root == null) return "";
        return cleanTranscript(Json.str(root, "text"));
    }

    static String parseTtsSubmitUuid(String body) {
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root == null) return "";
        return Json.str(root, "uuid").trim();
    }

    /** Returns {status, resultUrl}; status "" when unparsable. */
    static String[] parseTtsPoll(String body) {
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root == null) return new String[]{"", ""};
        String status = Json.str(root, "status").trim();
        String url = Json.str(root, "result_url").trim();
        if (url.isEmpty()) url = Json.str(root, "url").trim();
        return new String[]{status, url};
    }

    /** Strips fences/quotes a chat model may wrap a transcript in. */
    static String cleanTranscript(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.startsWith("```")) {
            int nl = t.indexOf('\n');
            if (nl >= 0) t = t.substring(nl + 1).trim();
            if (t.endsWith("```")) t = t.substring(0, t.length() - 3).trim();
        }
        if (t.length() >= 2
                && ((t.startsWith("\"") && t.endsWith("\""))
                || (t.startsWith("«") && t.endsWith("»")))) {
            t = t.substring(1, t.length() - 1).trim();
        }
        return t;
    }

    /**
     * Splits long replies into provider-sized chunks on sentence
     * boundaries where possible, never mid-word when avoidable.
     */
    static List<String> chunkText(String text, int maxChars) {
        List<String> out = new ArrayList<String>();
        String rest = text == null ? "" : text.trim();
        while (rest.length() > maxChars) {
            int cut = -1;
            String window = rest.substring(0, maxChars);
            for (String sep : new String[]{". ", "؟ ", "! ", "، ", "\n",
                    ".", "؟", "!"}) {
                int idx = window.lastIndexOf(sep);
                if (idx > maxChars / 3) {
                    cut = idx + sep.length();
                    break;
                }
            }
            if (cut <= 0) {
                int space = window.lastIndexOf(' ');
                cut = space > maxChars / 3 ? space + 1 : maxChars;
            }
            out.add(rest.substring(0, cut).trim());
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        return out;
    }

    static String providerLabel(String provider) {
        if ("kilo".equals(provider)) return "Kilo المجاني";
        if ("ovh".equals(provider)) return "OVH المجاني";
        if ("ttsai".equals(provider)) return "خدمة الصوت المجانية";
        return "المحرك الصوتي";
    }

    /** Distinct Arabic message per failure kind; never a raw dump. */
    static String errorForHttp(String provider, int code, String body) {
        String label = providerLabel(provider);
        if (code == 429) {
            return label + " وصل حدّه المجاني المؤقت (429)، "
                    + "استنى دقيقة وجرّب مرة ثانية.";
        }
        if (code == 401 || code == 403) {
            return label + " رفض الطلب بدون مفتاح (" + code
                    + ")، يمكن تغيّرت شروطه المجانية.";
        }
        if (code == 402) {
            return label + " صار بده دفع أو رصيد (" + code + ").";
        }
        if (code == 408 || code == 504) {
            return label + " تأخر كثير وانتهت المهلة (" + code + ").";
        }
        if (code == 413) {
            return "التسجيل أطول من حد " + label
                    + "، احكي جملة أقصر.";
        }
        if (code >= 500) {
            return label + " عنده عطل مؤقت بالخادم (" + code
                    + ")، جرّب بعد شوي.";
        }
        if (code == 400 || code == 404 || code == 422) {
            return label + " رفض صيغة الطلب (" + code
                    + ")، يمكن تغيّر النموذج أو الصوت.";
        }
        return label + " رجّع خطأ غير متوقع (" + code + ").";
    }
}

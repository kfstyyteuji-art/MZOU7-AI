package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v21: the voice conversation belongs to the app itself.
 *
 * The user reported that starting a voice conversation opened
 * Google's conversation/recognizer UI. Root cause: whenever the
 * in-app cloud-voice consent was off (the default) or a provider
 * failed, listening fell back to the system RecognizerIntent /
 * SpeechRecognizer (Google's UI and service on his phone) and
 * speaking fell back to the system TextToSpeech engine (Google
 * TTS). The main-screen microphone used the system recognizer
 * unconditionally.
 *
 * Policy from v21 on: listening and speaking ALWAYS stay inside
 * the app (AudioRecord + VAD + the app's own transcription/TTS
 * providers, fox speaker UI). There is no system/Google path at
 * all: without consent the app asks for consent in its own UI,
 * and on refusal or failure it says so clearly and offers typing.
 * It never silently opens a Google window.
 *
 * Pure Java so the policy is JVM-testable.
 */
final class VoicePathPolicy {

    enum Path {
        /** Record/synthesize inside the app. */
        IN_APP,
        /** Ask the in-app consent dialog first, then IN_APP. */
        ASK_CONSENT,
        /** No voice: clear message, typing offered. */
        TYPING_ONLY
    }

    private VoicePathPolicy() {}

    /** Listening never leaves the app, consent or not. */
    static Path listenPath(boolean consent, boolean micGranted) {
        if (!micGranted) return Path.TYPING_ONLY;
        return consent ? Path.IN_APP : Path.ASK_CONSENT;
    }

    /** Speaking never leaves the app either. */
    static Path speakPath(boolean consent) {
        return consent ? Path.IN_APP : Path.ASK_CONSENT;
    }

    /** After a provider failure: message + typing, never Google. */
    static Path afterFailure() {
        return Path.TYPING_ONLY;
    }

    /**
     * Strip any legacy "system" entry from a saved STT order so an
     * old setting can never resurrect the Google recognizer.
     */
    static List<String> sanitizeSttOrder(List<String> order) {
        List<String> out = new ArrayList<String>();
        if (order != null) {
            for (String p : order) {
                if (p == null) continue;
                String v = p.trim().toLowerCase(java.util.Locale.ROOT);
                if (v.isEmpty() || "system".equals(v)
                        || "google".equals(v)) {
                    continue;
                }
                if (!out.contains(v)) out.add(v);
            }
        }
        if (out.isEmpty()) {
            out.add("kilo");
            out.add("ovh");
        }
        return out;
    }

    static String consentTitleAr() {
        return "المحادثة الصوتية الخاصة بالتطبيق";
    }

    static String consentMessageAr() {
        return "المحادثة الصوتية بتشتغل داخل التطبيق نفسه، "
                + "بدون واجهة أو محرك Google. عشان أفرّغ كلامك "
                + "وأنطق الرد بصوت التطبيق، تسجيلك ونص الرد "
                + "بينبعتوا لمزوّد الصوت المجاني الخاص بالتطبيق "
                + "وبيحتاجوا إنترنت، وقد ياخدوا ثواني. "
                + "إذا رفضت، بتكتب طلبك كتابة بدل الصوت.";
    }

    static String declinedMessageAr() {
        return "تمام، ما فعّلت المحادثة الصوتية. اكتب طلبك "
                + "كتابة، ومتى ما بدك صوت فعّلها من الإعدادات.";
    }

    static String failureMessageAr(String why) {
        String base = (why == null || why.trim().isEmpty())
                ? "ما قدرت أكمّل بالصوت هالمرة."
                : why.trim();
        return base + " جرّب مرة ثانية أو اكتب طلبك كتابة.";
    }

    static String noConsentSpeakAr() {
        return "المحادثة الصوتية الخاصة بالتطبيق لسا مش مفعّلة، "
                + "فما نطقت الرد. فعّلها من زر الميكروفون أو "
                + "الإعدادات، أو اكتب طلبك.";
    }
}

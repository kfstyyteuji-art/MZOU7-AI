package com.teuji.mzou7agent;

/**
 * v22 voice-conversation loop policy (pure logic).
 *
 * The user's failure: «أنا احكي وهو ما يردش علي. بقول له ساكت» —
 * he speaks, the app stays silent. Root causes in the old loop:
 * speak() refusals (engine busy / still transcribing / no
 * consent) were ignored by callers, so onSpeechDone never fired
 * and the conversation died without a word; and a failed reply
 * generation had no spoken/written fallback.
 *
 * This policy makes silence impossible: every stage
 * (listening → thinking → speaking) has a visible Arabic state,
 * every failure produces a clear message with retry/type options,
 * a refused speak is retried once after a short delay and then
 * surfaced, and barge-in (user taps mic / starts talking while
 * the app speaks) always interrupts speech and listens.
 */
final class VoiceLoopPolicy {

    private VoiceLoopPolicy() {}

    enum Stage { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

    static String stageAr(Stage s) {
        switch (s) {
            case LISTENING: return "بسمعك… احكي عادي";
            case THINKING: return "بفكّر… لحظة";
            case SPEAKING: return "بحكي… اكبس الميكروفون "
                    + "إذا بدك تقاطعني";
            case ERROR: return "صار خطأ بالصوت";
            default: return "جاهز";
        }
    }

    /** What to do when speak() is refused. */
    enum SpeakRefusal { RETRY_ONCE, SURFACE_AND_LISTEN,
            SURFACE_AND_TYPE }

    /**
     * attempt 0 = first refusal. Busy/transcribing refusals are
     * transient: retry once. Consent/empty refusals never retry
     * silently: surface the reason and offer typing.
     */
    static SpeakRefusal onSpeakRefused(String reasonAr,
                                       int attempt) {
        String r = reasonAr == null ? "" : reasonAr;
        boolean transientBusy = r.contains("مشغول")
                || r.contains("بفرّغ") || r.contains("بسمعك");
        if (transientBusy && attempt < 1) {
            return SpeakRefusal.RETRY_ONCE;
        }
        if (transientBusy) return SpeakRefusal.SURFACE_AND_LISTEN;
        return SpeakRefusal.SURFACE_AND_TYPE;
    }

    static final int SPEAK_RETRY_DELAY_MS = 900;

    /**
     * A reply must never be empty: if generation produced nothing,
     * speak/write this honest fallback instead of silence.
     */
    static String ensureReply(String reply) {
        if (reply != null && !reply.trim().isEmpty()) {
            return reply.trim();
        }
        return "سمعتك، بس ما قدرت أجهّز رد هلا. جرّب تقولها "
                + "مرة ثانية، أو اكتبها كتابة وبرد فوراً.";
    }

    /** Error line always carries a next step (retry / type). */
    static String errorWithNextStep(String message) {
        String m = message == null || message.trim().isEmpty()
                ? "صار خطأ بالمحادثة الصوتية." : message.trim();
        if (m.contains("جرّب") || m.contains("اكتب")) return m;
        return m + " جرّب تحكي مرة ثانية، أو اكتب طلبك كتابة.";
    }

    /** Barge-in: user intent to talk interrupts app speech. */
    static boolean shouldBargeIn(boolean appSpeaking,
                                 boolean userTappedMic) {
        return appSpeaking && userTappedMic;
    }

    /**
     * After speech finishes (or fails) in conversation mode the
     * loop must reopen listening — including on failure, so one
     * bad synthesis never kills the conversation.
     */
    static boolean reopenListening(boolean conversationMode,
                                   boolean speechCompleted) {
        return conversationMode;
    }
}

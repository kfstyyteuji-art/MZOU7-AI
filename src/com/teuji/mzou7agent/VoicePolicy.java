package com.teuji.mzou7agent;

/**
 * v18 voice-speaker policy.
 *
 * - During a long/continuous task the speaker does NOT keep
 *   replying aloud every few seconds. It speaks only at a new
 *   task, an important event, or finish/stop.
 * - The speaker never reads what is written in the chat just to
 *   say it back. The reverse: what the speaker says aloud is
 *   written into the chat as text (its transcript shows in chat).
 * - Written chat is read aloud only when the user explicitly
 *   asks («اقرأ المحادثة» / «اقرأ الرد»).
 */
final class VoicePolicy {

    enum Event { NEW_TASK, IMPORTANT, DONE, STOPPED, PROGRESS,
            CHAT_TEXT, VOICE_REPLY }

    private VoicePolicy() {}

    /**
     * @param longTask      a long/continuous task is running
     * @param explicitRead  user explicitly asked to read chat aloud
     * @param voiceOrigin   the exchange started by voice (speaker
     *                      replying in a voice conversation)
     */
    static boolean shouldSpeak(Event event, boolean longTask,
                               boolean explicitRead,
                               boolean voiceOrigin) {
        if (explicitRead) return true;
        switch (event) {
            case NEW_TASK:
            case IMPORTANT:
            case DONE:
            case STOPPED:
                return true;
            case VOICE_REPLY:
                // Voice conversation replies are spoken (and then
                // transcribed into chat), but not as progress spam
                // during a long task.
                return voiceOrigin && !longTask;
            case PROGRESS:
            case CHAT_TEXT:
            default:
                return false;
        }
    }

    /** What the speaker says is written to chat as text. */
    static boolean transcribeSpokenToChat() {
        return true;
    }

    static boolean isExplicitReadCommand(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw).trim();
        String[] phrases = {"اقرا المحادثه", "اقرأ المحادثة",
                "اقرا الرد", "اقرأ الرد", "اقرا لي المحادثه",
                "اقرأ لي", "اقرا لي", "read the chat",
                "read it aloud", "اقرا بصوت"};
        for (String p : phrases) {
            if (t.contains(CommandParser.normalize(p))) return true;
        }
        return false;
    }
}

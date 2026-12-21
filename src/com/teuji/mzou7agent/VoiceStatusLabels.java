package com.teuji.mzou7agent;

/**
 * v25: voice-conversation screen shows only the fox and a
 * listening/thinking/speaking state — never a transcript of
 * what the user said. He talks, the app understands and
 * answers out loud like a natural conversation.
 */
public final class VoiceStatusLabels {
    private VoiceStatusLabels() {}

    public static String forState(String state) {
        if ("RECORDING".equals(state)) {
            return "عم بسمعك… احكي عادي";
        }
        if ("TRANSCRIBING".equals(state)
                || "SYNTHESIZING".equals(state)) {
            return "عم فكّر وبرد عليك…";
        }
        if ("SPEAKING".equals(state)) {
            return "عم احكي معك…";
        }
        return "اضغط الميكروفون واحكي عادي";
    }

    /** Shown the moment speech is understood, before replying. */
    public static String understood() {
        return "تمام، عم رد عليك…";
    }
}

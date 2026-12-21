package com.teuji.mzou7agent;

/**
 * v16: the chat shows what the assistant is DOING, never model or
 * provider names. Technical names stay in Settings / provider
 * section only. This sanitizer is applied to every line that
 * reaches the conversation (main chat + floating panel log), so
 * no engine path can leak a provider/model name into chat.
 * Pure Java, unit-tested.
 */
final class ChatText {

    private ChatText() {}

    private static final String[] PROVIDER_NAMES = {
        "Kilo", "OVHcloud", "OVH", "LLM7", "Pollinations",
        "Gemini", "OpenRouter", "HuggingFace", "Hugging Face",
        "Qwen", "Nemotron", "Gemma", "Llama", "Mistral",
        "DeepSeek", "Whisper", "TTS.ai", "espeak", "Piper"
    };

    /**
     * Clean one chat/log line: provider/model mentions become a
     * plain "what I'm doing" phrase; everything else is kept,
     * including honest errors (without the provider's name).
     */
    static String forChat(String line) {
        if (line == null) return "";
        String s = line;
        // Whole status lines that only named a model/provider.
        if (s.contains("النموذج الشغال هلا")
                || s.contains("بدّلت نموذج")
                || s.contains("بدلت نموذج")
                || s.contains("بكتب مع ")
                || s.contains("قائمة نماذج")) {
            return "بفكر وبجهّز الرد…";
        }
        if (s.contains("كل المزودين فشلوا")
                || s.contains("كل نماذج الرؤية")
                || s.contains("كل النماذج فشلت")) {
            return "ما قدرت أوصل لخدمة الذكاء هالمرة. "
                    + "تأكد من الإنترنت وجرّب بعد شوي.";
        }
        if (s.contains("عطل مؤقت عند مزوده")
                || s.contains("Provider returned error")) {
            return "الخدمة مشغولة هلا، بجرّب طريقاً ثانياً…";
        }
        // Strip parenthetical model ids: "(model/name:free)".
        s = s.replaceAll("\\([A-Za-z0-9_./:\\-]{3,}\\)", "");
        for (String name : PROVIDER_NAMES) {
            s = s.replaceAll("(?i)" + java.util.regex.Pattern.quote(name),
                    "الذكاء");
        }
        s = stripEmoji(s);
        // Tidy double spaces / dangling punctuation from removals.
        s = s.replaceAll(" {2,}", " ").replace(" .", ".")
                .replace(" ،", "،").trim();
        return s;
    }

    /**
     * v30: no emoji in any interface. Strip pictographs and
     * dingbats from displayed text (internal log markers are
     * matched before this runs; the user's own typed text is
     * shown as-is by the caller, never through here).
     */
    static String stripEmoji(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if ((cp >= 0x1F000 && cp <= 0x1FAFF)
                    || (cp >= 0x2600 && cp <= 0x27BF)
                    || (cp >= 0x2B00 && cp <= 0x2BFF)
                    || cp == 0xFE0F || cp == 0x200D
                    || cp == 0x20E3) {
                continue;
            }
            out.appendCodePoint(cp);
        }
        return out.toString().replaceAll(" {2,}", " ")
                .replaceAll("(?m)^ +", "").trim();
    }

    static boolean hasEmoji(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if ((cp >= 0x1F000 && cp <= 0x1FAFF)
                    || (cp >= 0x2600 && cp <= 0x27BF)) return true;
        }
        return false;
    }

    /** True if a line still leaks a provider/model name. */
    static boolean leaksProviderName(String line) {
        if (line == null) return false;
        String low = line.toLowerCase(java.util.Locale.ROOT);
        for (String name : PROVIDER_NAMES) {
            if (low.contains(name.toLowerCase(
                    java.util.Locale.ROOT))) return true;
        }
        return false;
    }
}

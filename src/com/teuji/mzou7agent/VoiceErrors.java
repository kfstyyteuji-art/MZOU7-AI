package com.teuji.mzou7agent;

/**
 * Pure-Java mapping of SpeechRecognizer error codes to precise Arabic
 * messages (v4). v3 blamed the microphone for every error, which is
 * why the user saw "تأكد من الميكروفون" even after granting permission:
 * the real causes were background-mic restrictions / language support.
 * Only a genuine permission error mentions the microphone permission.
 *
 * Error codes (android.speech.SpeechRecognizer):
 * 1 NETWORK_TIMEOUT, 2 NETWORK, 3 AUDIO, 4 SERVER, 5 CLIENT,
 * 6 SPEECH_TIMEOUT, 7 NO_MATCH, 8 RECOGNIZER_BUSY,
 * 9 INSUFFICIENT_PERMISSIONS, 10 TOO_MANY_REQUESTS,
 * 11 SERVER_DISCONNECTED, 12 LANGUAGE_NOT_SUPPORTED,
 * 13 LANGUAGE_UNAVAILABLE.
 */
final class VoiceErrors {

    private VoiceErrors() {}

    static final int ERR_NETWORK_TIMEOUT = 1;
    static final int ERR_NETWORK = 2;
    static final int ERR_AUDIO = 3;
    static final int ERR_SERVER = 4;
    static final int ERR_CLIENT = 5;
    static final int ERR_SPEECH_TIMEOUT = 6;
    static final int ERR_NO_MATCH = 7;
    static final int ERR_BUSY = 8;
    static final int ERR_PERMISSION = 9;
    static final int ERR_TOO_MANY = 10;
    static final int ERR_SERVER_DISCONNECTED = 11;
    static final int ERR_LANGUAGE_NOT_SUPPORTED = 12;
    static final int ERR_LANGUAGE_UNAVAILABLE = 13;

    /** Precise Arabic message for a recognizer error code. */
    static String message(int error) {
        switch (error) {
            case ERR_PERMISSION:
                return "🎤 إذن الميكروفون مرفوض للتطبيق. فعّله من إعدادات "
                        + "الهاتف ← التطبيقات ← MZOU/7 AI ← الأذونات، "
                        + "أو اكتب المهمة.";
            case ERR_LANGUAGE_NOT_SUPPORTED:
            case ERR_LANGUAGE_UNAVAILABLE:
                return "🎤 لغة التعرف على الصوت العربية غير مدعومة على "
                        + "هالهاتف حالياً. جرّب تنزيل حزمة العربية من إعدادات "
                        + "Google للصوت، أو اكتب المهمة.";
            case ERR_SPEECH_TIMEOUT:
                return "🎤 ما سمعت كلام (صمت). اضغط الميكروفون واحكي "
                        + "المهمة على طول، أو اكتبها.";
            case ERR_NO_MATCH:
                return "🎤 ما فهمت الكلام. قرّب الهاتف واحكي بوضوح "
                        + "وببطء، أو اكتب المهمة.";
            case ERR_BUSY:
                return "🎤 خدمة الصوت مشغولة هلا (يمكن تطبيق ثاني "
                        + "بيستخدم الميكروفون). استنى ثانية وجرّب تاني، "
                        + "أو اكتب المهمة.";
            case ERR_NETWORK_TIMEOUT:
            case ERR_NETWORK:
            case ERR_SERVER:
            case ERR_SERVER_DISCONNECTED:
                return "🎤 التعرف على الصوت يحتاج إنترنت وما وصل للخدمة. "
                        + "تأكد من الاتصال وجرّب تاني، أو اكتب المهمة.";
            case ERR_AUDIO:
                return "🎤 صار خطأ بالتقاط الصوت. إذا في تطبيق ثاني بيستخدم "
                        + "الميكروفون سكّره وجرّب تاني.";
            case ERR_TOO_MANY:
                return "🎤 وصلت حد طلبات الصوت المؤقت عند المزود. "
                        + "استنى دقيقة وجرّب تاني، أو اكتب المهمة.";
            case ERR_CLIENT:
            default:
                return "🎤 صار خطأ بخدمة الصوت (رمز " + error
                        + "). جرّب تاني أو اكتب المهمة.";
        }
    }

    /** True when retrying with the next fallback language makes sense. */
    static boolean isLanguageError(int error) {
        return error == ERR_LANGUAGE_NOT_SUPPORTED
                || error == ERR_LANGUAGE_UNAVAILABLE;
    }

    /** Language fallback chain: Jordanian Arabic → Arabic → device. */
    static String[] languageChain(String deviceLanguageTag) {
        String device = deviceLanguageTag == null
                || deviceLanguageTag.trim().isEmpty()
                ? "ar" : deviceLanguageTag.trim();
        if ("ar-JO".equals(device)) return new String[]{"ar-JO", "ar"};
        if ("ar".equals(device)) return new String[]{"ar-JO", "ar"};
        return new String[]{"ar-JO", "ar", device};
    }

    /** Next language to try after {@code current}, or null if exhausted. */
    static String nextLanguage(String current, String deviceLanguageTag) {
        String[] chain = languageChain(deviceLanguageTag);
        for (int i = 0; i < chain.length - 1; i++) {
            if (chain[i].equals(current)) return chain[i + 1];
        }
        return null;
    }

    /** Words that end voice-conversation mode. */
    static boolean isStopWord(String spoken) {
        String n = CommandParser.normalize(spoken);
        return n.equals("وقف") || n.equals("اوقف") || n.equals("ايقاف")
                || n.equals("خلص") || n.equals("بكفي") || n.equals("كفايه")
                || n.equals("stop") || n.startsWith("وقف ")
                || n.startsWith("اوقف ") || n.startsWith("ايقاف ")
                || n.startsWith("خلص ") || n.startsWith("بكفي ")
                || n.startsWith("كفايه ");
    }
}

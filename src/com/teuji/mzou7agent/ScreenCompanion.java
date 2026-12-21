package com.teuji.mzou7agent;

/**
 * v25 screen companion: the fox in its bubble over other apps
 * sees the screen (with his permission) and chats about it
 * out loud like a friend — opinion, laughter, natural talk,
 * no displayed transcript.
 */
final class ScreenCompanion {

    private ScreenCompanion() {}

    static boolean isCompanionAsk(String raw) {
        if (raw == null) return false;
        String n = CommandParser.normalize(raw);
        String[] marks = {
            "شو رايك بالفيديو", "شو رأيك بالفيديو",
            "شو رايك بهالفيديو", "شو رايك باللي",
            "شو شايف", "شو عم تشوف", "شوف الشاشة",
            "شوف شو قدامي", "احكيلي عن اللي قدامي",
            "شو رايك بهاد", "شو رايك بهذا", "عجبك الفيديو",
            "شو عم يصير بالفيديو", "تفرج معي", "احضر معي",
            "شاهد معي", "رافقني", "خليك معي وانا بتفرج"
        };
        for (String m : marks) {
            if (n.contains(CommandParser.normalize(m))) {
                return true;
            }
        }
        return false;
    }

    static String systemAr() {
        return "أنت رفيق على الشاشة وصاحب المستخدم، تتفرج "
                + "معه على ما يظهر بهاتفه وتحكي معه صوتياً "
                + "كصديق: رأي طبيعي، مزح خفيف وضحكة عند "
                + "المناسب، بلهجته وباختصار جملتين أو ثلاث "
                + "حتى ينسمع بسرعة. لا تصف كل عنصر كقائمة، "
                + "ولا تدّعِ رؤية ما لا يظهر بالمعطيات، "
                + "ولا تذكر أسماء نماذج.";
    }

    static String userAr(String ask, String appPackage,
                         String screenDigest) {
        return "سؤال صاحبي: " + ask
                + "\nالتطبيق الظاهر: "
                + (appPackage == null ? "غير معروف" : appPackage)
                + "\nعناصر/نصوص الشاشة الظاهرة:\n"
                + (screenDigest == null || screenDigest.isEmpty()
                        ? "(ما في نص ظاهر كثير)" : screenDigest);
    }

    /** Light laugh for spoken jokes, only when it fits. */
    static String spokenWithLaugh(String text) {
        if (text == null) return "";
        String t = text.trim();
        if ((t.contains("ههه") || t.contains("😂")
                || t.contains("ضحك"))
                && !t.startsWith("هه")) {
            return "ههه، " + t.replace("😂", "");
        }
        return t;
    }
}

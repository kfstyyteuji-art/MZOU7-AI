package com.teuji.mzou7agent;

/**
 * v25: understand the user's feelings from his words (typed or
 * transcribed voice) in his dialect, and reply with real
 * empathy — no medical diagnosis, no acting. Also remembers
 * what comforts him when he says so.
 */
final class EmotionSense {

    private EmotionSense() {}

    enum Mood { NONE, HAPPY, SAD, TIRED, STRESSED, BORED }

    static Mood detect(String raw) {
        if (raw == null) return Mood.NONE;
        String t = CommandParser.normalize(raw);
        if (has(t, "فرحان", "مبسوط", "سعيد", "كثير حلو",
                "حلوو", "رائع", "ممتاز", "نجحت", "كسبت",
                "فزت", "ضحك", "هههه", "😂", "🎉")) {
            return Mood.HAPPY;
        }
        if (has(t, "زعلان", "حزين", "مضايق", "مقهور",
                "ببكي", "بكيت", "وحيد", "مخنوق", "قلبي",
                "زعل", "😢", "💔")) {
            return Mood.SAD;
        }
        if (has(t, "تعبان", "نعسان", "مرهق", "بدي انام",
                "بدي أنام", "ما نمت", "صداع", "وجع",
                "مريض", "تعب")) {
            return Mood.TIRED;
        }
        if (has(t, "متوتر", "قلقان", "خايف", "ضغط",
                "عصبي", "معصب", "غضبان", "متضايق من",
                "مش قادر", "صعب علي", "توتر")) {
            return Mood.STRESSED;
        }
        if (has(t, "زهقان", "ملان", "ممل", "طفشان",
                "ما في شي اعمله", "زهق")) {
            return Mood.BORED;
        }
        return Mood.NONE;
    }

    /** Empathetic reply in his dialect; comfort may be "". */
    static String replyAr(Mood mood, String comfort) {
        String c = comfort == null ? "" : comfort.trim();
        String comfortBit = c.isEmpty() ? ""
                : " بعرف إنو " + c + " بيريحك، شو رأيك؟";
        switch (mood) {
            case HAPPY:
                return "يا سلام، فرحتك وصلتني! مبروك يا بطل، "
                        + "احكيلي شو صار وخلي الفرحة تكبر.";
            case SAD:
                return "سلامتك من الزعل يا أخوي، أنا هون "
                        + "وبسمعك على مهلك. احكيلي شو مضايقك،"
                        + " وما رح أستعجلك." + comfortBit;
            case TIRED:
                return "سلامتك، شكلك تعبان فعلاً. خد راحتك "
                        + "وارتاح، وأنا بكمل الشغل عنك أو "
                        + "بضبطلك منبه إذا بدك." + comfortBit;
            case STRESSED:
                return "حاسس فيك، التوتر صعب. خلينا ناخدها "
                        + "خطوة خطوة سوا، وقولّي شو أكتر شي "
                        + "ضاغطك هلا وبنرتبه." + comfortBit;
            case BORED:
                return "الزهق بده فكرة حلوة. شو رأيك نصمم "
                        + "شي، أو نلعب، أو أحكيلك شي يضحكك؟"
                        + comfortBit;
            default:
                return "";
        }
    }

    /** "بيريحني X" / "برتاح لما X" -> X, else "". */
    static String comfortFrom(String raw) {
        if (raw == null) return "";
        String[] marks = {"بيريحني", "برتاح لما", "بيريحني لما",
                "أرتاح لما", "ارتاح لما"};
        for (String m : marks) {
            int i = raw.indexOf(m);
            if (i >= 0) {
                String rest = raw.substring(i + m.length())
                        .trim();
                if (rest.length() > 2 && rest.length() <= 60) {
                    return rest;
                }
            }
        }
        return "";
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) {
                return true;
            }
        }
        return false;
    }
}

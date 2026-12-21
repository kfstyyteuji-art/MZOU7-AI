package com.teuji.mzou7agent;

import java.util.List;

/**
 * v18 resilience while working:
 * - target app suddenly closed/crashed -> detect, reopen it and
 *   resume from the saved checkpoint (work is never lost);
 * - ordinary dialogs (permissions, confirmations, choices,
 *   rating, update) -> understand and answer what fits the task;
 * - sensitive confirmations (buy/delete/send/publish/pay) stay
 *   with the user;
 * - human proof / captcha is NEVER solved or bypassed: stop
 *   safely, call the user to solve it, then resume where it stopped.
 * Pure classification, unit-tested.
 */
final class Resilience {

    enum Dialog { NONE, PERMISSION, CONFIRM, CHOICE, RATING,
            UPDATE, SENSITIVE, CAPTCHA }

    private Resilience() {}

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s);
    }

    private static String allText(List<AppUnderstanding.El> els) {
        StringBuilder sb = new StringBuilder();
        if (els != null) {
            for (AppUnderstanding.El e : els) {
                sb.append(norm(e.text)).append(' ')
                        .append(norm(e.desc)).append(' ');
            }
        }
        return sb.toString();
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(norm(n))) return true;
        }
        return false;
    }

    static boolean isCaptcha(List<AppUnderstanding.El> els) {
        String t = allText(els);
        return has(t, "captcha", "كابتشا", "انا لست روبوت",
                "أنا لست روبوت", "i'm not a robot",
                "im not a robot", "اثبات انك انسان",
                "إثبات أنك إنسان", "verify you are human",
                "تحقق انك انسان", "اختر كل الصور",
                "select all images", "recaptcha", "hcaptcha",
                "slide to verify", "اسحب للتحقق");
    }

    static Dialog classifyDialog(List<AppUnderstanding.El> els) {
        String t = allText(els);
        if (t.trim().isEmpty()) return Dialog.NONE;
        if (isCaptcha(els)) return Dialog.CAPTCHA;
        if (has(t, "شراء", "buy", "pay", "دفع", "حذف نهائي",
                "delete permanently", "ارسال", "إرسال", "send",
                "نشر", "publish", "post now")) {
            // Only sensitive when it looks like a confirmation.
            if (has(t, "تاكيد", "تأكيد", "confirm", "هل تريد",
                    "are you sure", "متاكد", "متأكد")) {
                return Dialog.SENSITIVE;
            }
        }
        if (has(t, "السماح", "allow", "permission", "اذن",
                "إذن", "while using the app", "اثناء استخدام")) {
            return Dialog.PERMISSION;
        }
        if (has(t, "قيمنا", "قيّمنا", "rate us", "rate the app",
                "تقييم التطبيق", "نجوم")) {
            return Dialog.RATING;
        }
        if (has(t, "تحديث متوفر", "update available",
                "نسخه جديده", "new version", "حدث الان",
                "update now")) {
            return Dialog.UPDATE;
        }
        if (has(t, "هل تريد", "are you sure", "تاكيد", "تأكيد",
                "confirm", "متابعه", "متابعة", "continue")) {
            return Dialog.CONFIRM;
        }
        if (has(t, "اختر", "choose", "select", "اختيار")) {
            return Dialog.CHOICE;
        }
        return Dialog.NONE;
    }

    /**
     * The safe button to tap for an ordinary dialog, or "" when
     * the user must decide (sensitive/captcha/unknown).
     */
    static String safeAnswer(Dialog d,
                             List<AppUnderstanding.El> els) {
        if (d == null || els == null) return "";
        String[] wanted;
        switch (d) {
            case PERMISSION:
                wanted = new String[]{"السماح", "allow",
                        "while using the app", "اثناء استخدام التطبيق"};
                break;
            case RATING:
                wanted = new String[]{"لاحقا", "لاحقاً", "later",
                        "not now", "ليس الان", "تخطي", "skip"};
                break;
            case UPDATE:
                wanted = new String[]{"لاحقا", "لاحقاً", "later",
                        "تخطي", "skip", "ليس الان"};
                break;
            case CONFIRM:
                wanted = new String[]{"متابعه", "متابعة", "continue",
                        "موافق", "ok", "نعم", "yes", "تاكيد", "تأكيد"};
                break;
            default:
                return "";
        }
        for (String w : wanted) {
            for (AppUnderstanding.El e : els) {
                if (e.clickable
                        && (norm(e.text).contains(norm(w))
                                || norm(e.desc).contains(norm(w)))) {
                    return e.text.isEmpty() ? e.desc : e.text;
                }
            }
        }
        return "";
    }

    /**
     * Target app vanished: we were inside it, now the launcher /
     * our own app / a crash dialog is in front.
     */
    static boolean targetAppGone(String targetPkg, String currentPkg,
                                 List<AppUnderstanding.El> els) {
        if (targetPkg == null || targetPkg.isEmpty()) return false;
        String t = allText(els);
        if (has(t, "توقف التطبيق", "app has stopped",
                "keeps stopping", "يستمر في التوقف",
                "اغلاق التطبيق", "close app")) {
            return true;
        }
        if (currentPkg == null || currentPkg.isEmpty()) return false;
        if (targetPkg.equals(currentPkg)) return false;
        return currentPkg.contains("launcher")
                || currentPkg.endsWith(".home")
                || currentPkg.contains("miui.home")
                || currentPkg.equals("com.teuji.mzou7agent");
    }

    static String captchaMessageAr() {
        return "وصلت لإثبات إنسان/كابتشا. أنا ما بحلّه ولا "
                + "بتجاوزه؛ وقفت بأمان. حلّه بنفسك وبعدين قل "
                + "«ارجعي كملي الشغل» وبكمل من حيث وقفت.";
    }
}

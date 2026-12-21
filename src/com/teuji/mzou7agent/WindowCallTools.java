package com.teuji.mzou7agent;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Build;
import android.telecom.TelecomManager;

/**
 * v12 phone windows + call speech, official Android surfaces only.
 *
 * Honest limits (stated to the user, never hidden):
 *  - Split screen / PiP depend on the ROM and the other app; we ask
 *    with official intent flags and report what actually happened.
 *  - No audio injection into a call/game microphone exists for a
 *    normal app. "Talking in the call" = speaking through the loud
 *    speaker so the phone microphone really picks the voice up.
 *  - Answering/ending calls uses TelecomManager with the user's
 *    ANSWER_PHONE_CALLS permission; without it we explain, not fake.
 */
final class WindowCallTools {

    private WindowCallTools() {}

    static final class Result {
        final boolean ok;
        final String arabic;
        Result(boolean ok, String arabic) {
            this.ok = ok;
            this.arabic = arabic;
        }
    }

    // ------------------------------------------------------------------
    // Windows
    // ------------------------------------------------------------------

    /**
     * Opens two apps side by side where the system supports it:
     * first app normally, second with FLAG_ACTIVITY_LAUNCH_ADJACENT.
     * Either may be null (then only the other opens, with a note).
     */
    static Result openSplitScreen(Context ctx, String pkgA, String labelA,
                                  String pkgB, String labelB) {
        boolean a = launch(ctx, pkgA, false);
        boolean b = launch(ctx, pkgB, true);
        if (a && b) {
            return new Result(true, "🪟 طلبت فتح «" + labelA + "» و«"
                    + labelB + "» بشاشة مقسومة. إذا روم هاتفك أو أحد "
                    + "التطبيقين ما بيدعم التقسيم، رح يفتح الثاني فوق "
                    + "الأول بدل جنبه — هاد قرار النظام مو مني.");
        }
        if (a || b) {
            return new Result(true, "🪟 فتحت واحداً بس من التطبيقين؛ "
                    + "الثاني ما له نشاط تشغيل ظاهر عندي. جرّب تسمّيه "
                    + "مثل ما بيظهر على شاشتك.");
        }
        return new Result(false, "⚠️ ما قدرت أفتح نافذتين: سمّي "
                + "التطبيقين مثل «افتح نافذتين: يوتيوب وواتساب»، "
                + "أو افتح واحداً وقل «شاشة مقسومة».");
    }

    /** Adjacent launch of one app next to whatever is in front. */
    static Result openAdjacent(Context ctx, String pkg, String label) {
        if (launch(ctx, pkg, true)) {
            return new Result(true, "🪟 طلبت فتح «" + label
                    + "» بنافذة جنب الحالية (شاشة مقسومة). الدعم "
                    + "الفعلي بيد النظام والتطبيق؛ إذا ما انقسمت "
                    + "الشاشة فالروم أو التطبيق رفض التقسيم.");
        }
        return new Result(false, "⚠️ ما لقيت نشاط تشغيل لـ«" + label
                + "» أفتحه بنافذة ثانية.");
    }

    static Result openRecents(Context ctx) {
        AgentAccessibilityService svc = AgentAccessibilityService.get();
        if (svc != null && svc.goRecents()) {
            return new Result(true, "🪟 فتحت النوافذ/التطبيقات الأخيرة؛ "
                    + "اختر نافذة أو اسحبها للتقسيم إن دعمها النظام.");
        }
        return new Result(false, "⚠️ تبديل النوافذ يحتاج إذن إمكانية "
                + "الوصول مفعّلاً. فعّله من ⚙️ ثم قل «بدّل النافذة».");
    }

    static String pipExplanationAr(String label) {
        return "🪟 صورة داخل صورة (PiP) بيقررها التطبيق نفسه: "
                + (label == null || label.isEmpty() ? "التطبيق الحالي"
                        : "«" + label + "»")
                + " إذا بيدعمها بيصغّر لنافذة عائمة لما تطلع منه "
                + "أثناء تشغيل فيديو/مكالمة، وما في تطبيق خارجي بيجبره. "
                + "اللي بقدر أعمله: أفتحه، أو أفتح تطبيقاً ثانياً جنبه "
                + "بشاشة مقسومة، أو أفتح لوحتي العائمة فوقه.";
    }

    private static boolean launch(Context ctx, String pkg,
                                  boolean adjacent) {
        if (pkg == null || pkg.trim().isEmpty()) return false;
        try {
            Intent i = ctx.getPackageManager()
                    .getLaunchIntentForPackage(pkg.trim());
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (adjacent && Build.VERSION.SDK_INT >= 24) {
                i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
                        | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            }
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Calls: speaker speech, answer/end with official permission
    // ------------------------------------------------------------------

    static boolean isInCall(Context ctx) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(
                    Context.AUDIO_SERVICE);
            if (am != null) {
                int mode = am.getMode();
                if (mode == AudioManager.MODE_IN_CALL
                        || mode == AudioManager.MODE_IN_COMMUNICATION) {
                    return true;
                }
            }
            if (Build.VERSION.SDK_INT >= 26) {
                TelecomManager tm = (TelecomManager) ctx
                        .getSystemService(Context.TELECOM_SERVICE);
                return tm != null && tm.isInCall();
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Routes audio to the loud speaker so spoken replies are really
     * heard in the room — and picked up by the microphone in a call
     * or game voice chat. This is NOT injection into the call.
     */
    static Result setSpeaker(Context ctx, boolean on) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(
                    Context.AUDIO_SERVICE);
            if (am == null) {
                return new Result(false, "⚠️ ما قدرت أوصل لإعدادات "
                        + "الصوت على هالهاتف.");
            }
            am.setSpeakerphoneOn(on);
            boolean now = am.isSpeakerphoneOn();
            return new Result(now == on, on
                    ? "🔊 شغّلت مكبر الصوت. ردودي المنطوقة رح تطلع من "
                            + "السبيكر، وبالمكالمة أو شات اللعبة "
                            + "الميكروفون بيلقطها فعلياً مثل صوتك — "
                            + "أندرويد ما بيسمح بحقن صوت داخل "
                            + "المكالمة مباشرة، وهاي الطريقة الحقيقية."
                    : "🔈 طفّيت مكبر الصوت ورجع الصوت لسماعة الهاتف.");
        } catch (Exception e) {
            return new Result(false, "⚠️ النظام رفض تغيير مكبر الصوت "
                    + "هلا. جرّب من شاشة المكالمة نفسها.");
        }
    }

    static Result answerCall(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) {
            return new Result(false, "⚠️ الرد على المكالمات من تطبيق "
                    + "خارجي يحتاج أندرويد 8 أو أحدث.");
        }
        if (ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS)
                != PackageManager.PERMISSION_GRANTED) {
            return new Result(false, "⚠️ الرد على المكالمة يحتاج إذن "
                    + "«الرد على المكالمات» من إعدادات التطبيق. "
                    + "فعّله وبعدين قل «رد على المكالمة»، أو رد "
                    + "بإيدك من شاشة الاتصال.");
        }
        try {
            TelecomManager tm = (TelecomManager) ctx.getSystemService(
                    Context.TELECOM_SERVICE);
            if (tm == null) {
                return new Result(false, "⚠️ خدمة الاتصال غير متاحة.");
            }
            tm.acceptRingingCall();
            return new Result(true, "📞 طلبت الرد على المكالمة الواردة "
                    + "رسمياً. إذا ما كان في مكالمة واردة، ما صار شي.");
        } catch (Exception e) {
            return new Result(false, "⚠️ النظام رفض الرد على المكالمة "
                    + "هلا.");
        }
    }

    static Result endCall(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) {
            return new Result(false, "⚠️ إنهاء المكالمات من تطبيق "
                    + "خارجي يحتاج أندرويد 9 أو أحدث.");
        }
        if (ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS)
                != PackageManager.PERMISSION_GRANTED) {
            return new Result(false, "⚠️ إنهاء المكالمة يحتاج إذن "
                    + "«الرد على المكالمات» من إعدادات التطبيق، "
                    + "أو أنهِها بإيدك من شاشة الاتصال.");
        }
        try {
            TelecomManager tm = (TelecomManager) ctx.getSystemService(
                    Context.TELECOM_SERVICE);
            if (tm == null || !tm.isInCall()) {
                return new Result(false, "⚠️ ما في مكالمة شغالة "
                        + "أنهيها، فما عملت شي.");
            }
            boolean done = tm.endCall();
            return new Result(done, done
                    ? "📞 أنهيت المكالمة."
                    : "⚠️ النظام رفض إنهاء المكالمة هلا.");
        } catch (Exception e) {
            return new Result(false, "⚠️ النظام رفض إنهاء المكالمة هلا.");
        }
    }

    static String callTalkExplanationAr(boolean inCall) {
        return (inCall
                ? "📞 أنت بمكالمة هلا. "
                : "📞 وضع الكلام بالمكالمة/اللعبة جاهز. ")
                + "رح أنطق ردودي من مكبر الصوت بسرعة، والميكروفون "
                + "بيلقطها فعلياً فبيسمعها الطرف الثاني أو شات "
                + "اللعبة. أندرويد ما بيسمح لتطبيق عادي يحقن صوته "
                + "داخل المكالمة مباشرة، فهاي الطريقة الحقيقية "
                + "الوحيدة. احكي وأنا برد عليك، وقل «وقف الكلام "
                + "بالمكالمة» للإيقاف.";
    }
}

package com.teuji.mzou7agent;

/**
 * v20 wake-toggle state machine (pure logic). Root cause of
 * "the switch does not respond": the enabled flag was saved
 * before the listener actually started, and a missing mic
 * permission / untaught name swallowed the tap with no next
 * step, so the switch looked on while nothing listened, or
 * flipped back off silently. Every tap now resolves to exactly
 * one visible next step, and "on" is only claimed when the
 * listener is verified running.
 */
final class WakeToggleLogic {

    private WakeToggleLogic() {}

    enum Step { TURN_OFF, NEED_MIC, NEED_NOTIFICATIONS,
                NEED_TEACH, START, RUNNING, FAILED }

    static Step nextStep(boolean enabled, boolean running,
                         boolean taught, boolean micGranted,
                         boolean notificationsNeeded,
                         boolean notificationsGranted) {
        if (enabled && running) return Step.TURN_OFF;
        if (!micGranted) return Step.NEED_MIC;
        if (notificationsNeeded && !notificationsGranted) {
            return Step.NEED_NOTIFICATIONS;
        }
        if (!taught) return Step.NEED_TEACH;
        return Step.START;
    }

    static String statusAr(boolean enabled, boolean running,
                           boolean taught, boolean micGranted,
                           String lastError, String name) {
        if (running) {
            return "🟢 شغال ويسمع «يا " + name
                    + "» بس. قول الاسم هلق للتجربة.";
        }
        if (!micGranted) {
            return "🔴 واقف: إذن الميكروفون مش ممنوح. اضغط"
                    + " المفتاح وبطلب الإذن خطوة خطوة.";
        }
        if (!taught) {
            return "🔴 واقف: لسا ما علّمتني صوت الاسم «يا "
                    + name + "» (3 مرات). اضغط المفتاح وببدأ"
                    + " التعليم فوراً.";
        }
        if (enabled) {
            return "🟠 المفتاح مفعّل بس المستمع مش شغال"
                    + (lastError == null || lastError.isEmpty()
                            ? "" : " (" + lastError + ")")
                    + ". اضغط المفتاح لإعادة المحاولة، وإذا"
                    + " أغلقت التطبيق قسرياً افتحه مرة وحدة،"
                    + " وفعّل استثناء البطارية من إعدادات"
                    + " سامسونج.";
        }
        return "⚪ واقف. اضغط المفتاح للتفعيل.";
    }

    static String testPromptAr(String name) {
        return "🎙 اختبار فوري: قول «يا " + name
                + "» هلق بصوتك العادي، وبأكدلك إذا سمعته"
                + " أو بقلك سبب الفشل.";
    }
}

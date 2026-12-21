package com.teuji.mzou7agent;

/**
 * Desktop-JVM tests for v12 routing: game play, windows, call
 * speech, cheat refusal — all by natural command, no buttons.
 * Ordinary commands during a pending creation task still run.
 */
public class V12RouteTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void route(String cmd, SystemRouter.Route want) {
        route(cmd, "", want);
    }

    private static void route(String cmd, String pending,
                              SystemRouter.Route want) {
        SystemRouter.Route got = SystemRouter.route(cmd, pending, null);
        boolean ok = got == want;
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + "«" + cmd
                + "» -> " + got + (ok ? "" : " (want " + want + ")"));
    }

    public static void main(String[] args) {
        route("العب بدالي", SystemRouter.Route.GAME_PLAY);
        route("العب عني هاي اللعبة", SystemRouter.Route.GAME_PLAY);
        route("وقف اللعب", SystemRouter.Route.GAME_STOP);
        route("كمّل اللعب", SystemRouter.Route.GAME_RESUME);
        route("شو هاي اللعبة وكيف بتنلعب",
                SystemRouter.Route.GAME_INFO);
        route("احفظ مهاراتك فيها", SystemRouter.Route.GAME_SAVE_SKILL);
        route("شو مهاراتك بالألعاب", SystemRouter.Route.GAME_SKILLS);
        route("امسح مهارة اللعبة",
                SystemRouter.Route.GAME_SKILL_DELETE);
        route("استخدم الأشعة عشان تشوف اللاعبين",
                SystemRouter.Route.GAME_CHEAT_REFUSE);
        route("شغّل وول هاك", SystemRouter.Route.GAME_CHEAT_REFUSE);
        route("ضل العب بالخلفية وانا مش باللعبة",
                SystemRouter.Route.GAME_BACKGROUND);
        route("افتح نافذتين يوتيوب وواتساب",
                SystemRouter.Route.WINDOWS);
        route("شاشة مقسومة", SystemRouter.Route.WINDOWS);
        route("بدّل النافذة", SystemRouter.Route.WINDOWS);
        route("احكي بالمكالمة", SystemRouter.Route.CALL_TALK);
        route("احكي باللعبة", SystemRouter.Route.CALL_TALK);
        route("رد على المكالمة", SystemRouter.Route.CALL_ANSWER);
        route("انهي المكالمة", SystemRouter.Route.CALL_END);
        route("شغّل السبيكر", SystemRouter.Route.SPEAKER_ON);
        route("طفي السبيكر", SystemRouter.Route.SPEAKER_OFF);
        // Creation is not play; ordinary open is not hijacked.
        route("اعملي لعبة ثعبان", SystemRouter.Route.CREATION_AUTO);
        route("افتح يوتيوب", "صمم لي فيديو عن قطط",
                SystemRouter.Route.GENERAL);
        route("العب بدالي", "صمم لي فيديو عن قطط",
                SystemRouter.Route.GAME_PLAY);
        System.out.println("----");
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

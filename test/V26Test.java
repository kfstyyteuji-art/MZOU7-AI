package com.teuji.mzou7agent;

import java.util.List;

/** v26: drawer X budget, fox mood, MASS/Lover Up identity,
 *  mode routing, in-app update parsing. */
public class V26Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }
    public static void main(String[] args) {
        // Drawer still fits with X row + 10 pinned buttons.
        check("A05 fits with X row",
                DrawerLayoutMath.fits(800, 72));
        check("720dp fits with X row",
                DrawerLayoutMath.fits(720, 48));
        check("600dp compact fits with X row",
                DrawerLayoutMath.fitsCompact(600, 48));
        check("close row present",
                DrawerLayoutMath.CLOSE_ROW_H >= 36);

        // Identity: company MASS, engine Lover Up, honest.
        String company = LoverUp.identityReply(
                "شو الشركة اللي صنعتك؟");
        check("company is MASS", company.contains("MASS"));
        check("company reply names Lover Up",
                company.contains("Lover Up"));
        String engine = LoverUp.identityReply("شو نموذجك؟");
        check("engine is Lover Up", engine.contains("Lover Up"));
        check("engine honest no from-scratch claim",
                engine.contains("مو نموذج مدرّب من الصفر"));
        check("ordinary text no identity hijack",
                LoverUp.identityReply("افتح يوتيوب").isEmpty());
        check("system hint identity MASS",
                LoverUp.systemHint(LoverUp.MODE_LOVER)
                        .contains("MASS"));

        // Modes valid + labels.
        check("six modes", LoverUp.MODES.length == 6);
        check("fast label", LoverUp.labelAr(LoverUp.MODE_FAST)
                .contains("سريع"));
        check("invalid mode rejected", !LoverUp.isValid("gpt"));

        // Routing really changes per mode.
        List<ProviderRouter.Attempt> base =
                ProviderRouter.attempts(
                        ProviderRouter.MODE_AUTO, false, false);
        List<ProviderRouter.Attempt> fast =
                LoverUp.orderAttempts(base, LoverUp.MODE_FAST);
        check("fast chain trimmed", fast.size() <= 3
                && fast.size() < base.size());
        check("fast starts kilo",
                ProviderRouter.KILO.equals(fast.get(0).provider));
        List<ProviderRouter.Attempt> deep =
                LoverUp.orderAttempts(base, LoverUp.MODE_DEEP);
        check("deep keeps all attempts",
                deep.size() == base.size());
        check("deep differs from base order or model-first",
                deep.get(0).model.toLowerCase().contains("gpt-oss")
                        || deep.get(0).model.toLowerCase()
                                .contains("qwen")
                        || deep.get(0).model.toLowerCase()
                                .contains("nemotron")
                        || deep.get(0).model.toLowerCase()
                                .contains("deepseek"));
        List<ProviderRouter.Attempt> code =
                LoverUp.orderAttempts(base, LoverUp.MODE_CODE);
        check("code keeps all attempts",
                code.size() == base.size());
        check("lover default unchanged order",
                LoverUp.orderAttempts(base, LoverUp.MODE_LOVER)
                        .get(0).provider
                        .equals(base.get(0).provider));

        // Fox mood.
        check("sleepy at 2am", FoxMood.compute(2,
                EmotionSense.Mood.NONE, 5, 0) == FoxMood.SLEEPY);
        check("excited when user happy", FoxMood.compute(14,
                EmotionSense.Mood.HAPPY, 1, 0) == FoxMood.EXCITED);
        check("a little sad with sad user", FoxMood.compute(14,
                EmotionSense.Mood.SAD, 5, 0)
                == FoxMood.A_LITTLE_SAD);
        check("missed him after long away", FoxMood.compute(14,
                EmotionSense.Mood.NONE, 0, 13 * 60)
                == FoxMood.A_LITTLE_SAD);
        check("happy daytime", FoxMood.compute(14,
                EmotionSense.Mood.NONE, 1, 0) == FoxMood.HAPPY);
        check("tail faster excited than sleepy",
                FoxMood.tailFactor(FoxMood.EXCITED)
                        > FoxMood.tailFactor(FoxMood.SLEEPY));
        check("mood label ar",
                FoxMood.labelAr(FoxMood.HAPPY).equals("فرحان"));
        check("mood prompt no consciousness claim",
                FoxMood.promptLine(FoxMood.HAPPY)
                        .contains("بلا ادعاء"));

        // Update parsing.
        AppUpdater.Release r = AppUpdater.parseRelease(
                "{\"versionCode\":27,\"versionName\":\"27.0\","
                + "\"apkUrl\":\"https://example.com/a.apk\","
                + "\"notes\":\"جديد\"}");
        check("release parsed", r != null
                && r.versionCode == 27
                && r.apkUrl.endsWith("a.apk"));
        check("newer detected", AppUpdater.isNewer(r, 26));
        check("same not newer", !AppUpdater.isNewer(r, 27));
        check("garbage rejected",
                AppUpdater.parseRelease("hello") == null);
        check("missing url rejected", AppUpdater.parseRelease(
                "{\"versionCode\":27}") == null);

        // Lover Up learning cycles.
        check("learn due when enabled never ran",
                LoverLearn.due(0, 1000000, 12, true));
        check("learn not due when disabled",
                !LoverLearn.due(0, 1000000, 12, false));
        check("learn not due before interval",
                !LoverLearn.due(1000000, 1000000 + 3600000,
                        12, true));
        check("learn due after interval",
                LoverLearn.due(1000000,
                        1000000 + 13 * 3600000L, 12, true));
        check("topic rotates",
                LoverLearn.topicIndex(0) == 0
                        && LoverLearn.topicIndex(
                                LoverLearn.TOPICS.length) == 0
                        && LoverLearn.topicIndex(-1)
                                == LoverLearn.TOPICS.length - 1);
        check("today query", LoverLearn.isTodayQuery(
                "شو تعلمت اليوم؟"));
        check("learn now command", LoverLearn.isLearnNowCommand(
                "طوّر حالك هلا"));
        check("ordinary not learn command",
                !LoverLearn.isLearnNowCommand("افتح يوتيوب"));

        System.out.println("V26Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

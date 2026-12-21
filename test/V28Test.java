package com.teuji.mzou7agent;

import java.util.Calendar;

/** v28: reference redesign logic — typo understanding,
 *  Lover Up always-on auto routing, daily from phone. */
public class V28Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // «كم الشاعة» -> الساعة, gentle note, answered intent.
        TypoFix.Result r = TypoFix.correct("كم الشاعة");
        check("sha3a corrected", r.corrected.contains("الساعة"));
        check("sha3a changed", r.changed());
        check("gentle note", r.noteAr().contains("قصدك الساعة؟"));
        DailyAssistant.Parsed p = DailyAssistant.parse("كم الشاعة");
        check("daily time from typo",
                p.kind == DailyAssistant.Kind.TIME);
        check("daily note present", p.note.contains("قصدك"));
        check("time answered from phone",
                DailyAssistant.timeAr(Calendar.getInstance())
                        .contains("بتوقيت هاتفك"));

        // Correct spelling: no correction shown.
        TypoFix.Result ok = TypoFix.correct("كم الساعة");
        check("correct spelling untouched", !ok.changed());
        check("no note when correct", ok.noteAr().isEmpty());
        check("daily time exact",
                DailyAssistant.parse("كم الساعة").kind
                        == DailyAssistant.Kind.TIME);

        // Every word analysed.
        TypoFix.Result multi = TypoFix.correct(
                "افتحلي الانستقرام وابحث عن رونالدو");
        check("multi corrected",
                multi.corrected.contains("إنستغرام"));
        check("username untouched",
                !TypoFix.correct("ابحث عن rose.0nl").changed());
        check("numbers untouched",
                !TypoFix.correct("احسب 15*4").changed());
        check("weather typo",
                DailyAssistant.parse("كيف الطقش اليوم").kind
                        == DailyAssistant.Kind.WEATHER);
        check("battery daily",
                DailyAssistant.parse("قديش الشحن").kind
                        == DailyAssistant.Kind.BATTERY);
        check("location daily",
                DailyAssistant.parse("وين موقعي").kind
                        == DailyAssistant.Kind.LOCATION);
        check("date daily",
                DailyAssistant.parse("شو تاريخ اليوم").kind
                        == DailyAssistant.Kind.DATE);

        // Lover Up always on, picks path itself.
        check("auto code", LoverUp.MODE_CODE.equals(
                LoverUp.autoMode("برمجلي تطبيق آلة حاسبة")));
        check("auto image", LoverUp.MODE_IMAGE.equals(
                LoverUp.autoMode("ارسم لي صورة سيارة")));
        check("auto voice", LoverUp.MODE_VOICE.equals(
                LoverUp.autoMode("احكي معي بصوتك")));
        check("auto deep", LoverUp.MODE_DEEP.equals(
                LoverUp.autoMode("حلل ليش خوارزمية انستغرام"
                        + " بتغير الوصول وقارن مع تيك توك"
                        + " واشرح بعمق كل العوامل المؤثرة"
                        + " على انتشار الريلز عندي وكيف"
                        + " أبني خطة محتوى كاملة لشهر")));
        check("auto fast short", LoverUp.MODE_FAST.equals(
                LoverUp.autoMode("كم الساعة")));
        check("auto never null",
                LoverUp.autoMode(null) != null
                        && LoverUp.autoMode("") != null);
        check("identity MASS",
                LoverUp.identityReply("شو الشركة اللي صنعتك")
                        .contains("MASS"));

        // Quick settings tiles.
        check("disconnect network",
                QuickSettings.parse("افصل الشبكة").tile
                        == QuickSettings.Tile.MOBILE
                        && !QuickSettings.parse("افصل الشبكة").on);
        check("wifi on",
                QuickSettings.parse("شغّل الواي فاي").tile
                        == QuickSettings.Tile.WIFI
                        && QuickSettings.parse("شغّل الواي فاي").on);
        QuickSettings.Parsed bt = QuickSettings.parse(
                "افصل البلوتوث عن السماعة");
        check("bt device", bt.tile
                == QuickSettings.Tile.BLUETOOTH
                && bt.device.contains("سماع"));
        check("airplane on",
                QuickSettings.parse("شغل وضع الطيران").tile
                        == QuickSettings.Tile.AIRPLANE);
        check("shade open",
                QuickSettings.parse("افتح الستارة").tile
                        == QuickSettings.Tile.SHADE);
        check("panel open",
                QuickSettings.parse("افتح الإعدادات السريعة").tile
                        == QuickSettings.Tile.PANEL);
        check("brightness level",
                QuickSettings.parse("حط السطوع 70").level == 70);
        check("bare mention not switch",
                QuickSettings.parse("شو حالة الواي فاي").tile
                        == QuickSettings.Tile.NONE);
        check("tile labels wifi",
                QuickSettings.labelsAr(QuickSettings.Tile.WIFI)
                        .length > 1);
        check("blocked honest",
                QuickSettings.blockedAr(QuickSettings.Tile.WIFI)
                        .contains("أندرويد"));

        System.out.println("V28Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

package com.teuji.mzou7agent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Desktop-JVM tests for v13 orders, updated for v14: obey his
 * orders as phrased and start creation at once. There is no
 * waiting-for-destination state to fit or hijack commands.
 */
public class V13Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void route(String cmd, String pending,
                              SystemRouter.Route want) {
        SystemRouter.Route got = SystemRouter.route(cmd, pending, null);
        boolean ok = got == want;
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + "«" + cmd
                + "» pending=«" + pending + "» -> " + got
                + (ok ? "" : " (want " + want + ")"));
    }

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        String video = "صمم لي فيديو عن قطط ترقص";
        String game = "اعملي لعبة ثعبان";
        Set<String> none = new HashSet<String>();

        // 1) User's exact complaint: category order, no pending.
        route("افتح تطبيق مونتاج", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح تطبيق منتاج", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتحلي تطبيق مونتاج", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("شغّل محرر فيديو", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("بدي تطبيق مونتاج", "",
                SystemRouter.Route.CATEGORY_OPEN);
        check("category montage -> capcut fallback",
                "capcut".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق مونتاج", none).id));
        Set<String> withVn = new HashSet<String>(
                Arrays.asList("com.frontrow.vlog"));
        check("category montage prefers installed VN",
                "vn".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق مونتاج", withVn).id));

        // 2) Other categories obeyed the same way.
        route("افتح تطبيق برمجة", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح موقع تصميم", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح تطبيق صور", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح تطبيق موسيقى", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح تطبيق 3D", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح تطبيق مستندات", "",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح محرر كود", "",
                SystemRouter.Route.CATEGORY_OPEN);
        check("category programming -> replit",
                "replit".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق برمجة", none).id));
        Set<String> withAcode = new HashSet<String>(
                Arrays.asList("com.foxdebug.acodefree"));
        check("category programming prefers installed Acode",
                "acode".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق برمجة", withAcode).id));
        check("category design -> canva",
                "canva".equals(ExternalTools.categoryChoice(
                        "افتح موقع تصميم", none).id));
        check("category images -> leonardo",
                "leonardo".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق صور", none).id));
        check("category music -> suno",
                "suno".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق موسيقى", none).id));
        check("category 3d -> meshy",
                "meshy".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق 3D", none).id));
        check("category docs -> gdocs",
                "gdocs".equals(ExternalTools.categoryChoice(
                        "افتح تطبيق مستندات", none).id));

        // 3) Category order opens at once (legacy arg ignored).
        route("افتح تطبيق مونتاج", video,
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح محرر فيديو", video,
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح تطبيق برمجة", game,
                SystemRouter.Route.CATEGORY_OPEN);
        check("category choice uses the category asked for",
                "capcut".equals(ExternalTools.freeChoice(
                        "افتح تطبيق مونتاج", video, none).id));

        // 4) Category = ordinary open; YouTube never hijacked.
        route("افتح تطبيق برمجة", video,
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح تطبيق مونتاج", game,
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح يوتيوب", video, SystemRouter.Route.GENERAL);

        // 5) You-choose / bare category execute at once.
        route("تطبيق مونتاج", video,
                SystemRouter.Route.CATEGORY_OPEN);
        route("أنت اختر", video, SystemRouter.Route.EXTERNAL_FREE);
        route("اختار أنت", video, SystemRouter.Route.EXTERNAL_FREE);
        route("أي شي", game, SystemRouter.Route.EXTERNAL_FREE);
        route("على ذوقك", video, SystemRouter.Route.EXTERNAL_FREE);
        check("you-choose picks a video tool",
                "capcut".equals(ExternalTools.freeChoice(
                        "أنت اختر", video, none).id));
        check("you-choose picks a game tool",
                "replit".equals(ExternalTools.freeChoice(
                        "أي شي", game, none).id));
        check("bare category reply picks its category",
                "capcut".equals(ExternalTools.freeChoice(
                        "تطبيق مونتاج", video, none).id));

        // 6) Category order with creation content carries the task.
        route("افتح تطبيق مونتاج واعمل فيديو عن قطط", "",
                SystemRouter.Route.CREATION_AUTO);
        check("bare category open recognised",
                ExternalTools.isBareCategoryOpen("افتح تطبيق مونتاج")
                        && !ExternalTools.isBareCategoryOpen(
                                "افتح تطبيق مونتاج واعمل فيديو"));

        // 7) Guards stay; creation starts, never asks.
        route("لا تفتح تطبيق مونتاج", "",
                SystemRouter.Route.NEGATED);
        route("ابحث عن تطبيق مونتاج", "",
                SystemRouter.Route.TOOL_TASK);
        route("صمم لي فيديو عن قطط", "",
                SystemRouter.Route.CREATION_AUTO);
        route("افتح محرر مجاني", video,
                SystemRouter.Route.EXTERNAL_FREE);
        check("no destination question anywhere in help",
                !SystemRouter.helpText().contains("وين بدك أشتغل")
                && !SystemRouter.helpText()
                        .contains("مهمة معلقة"));
        check("open guard allows category order",
                ExternalTools.openAppAllowed(
                        "com.lemon.lvoverseas", "افتح تطبيق مونتاج"));
        check("open guard allows engine-chosen creation app",
                ExternalTools.openAppAllowed(
                        "com.lemon.lvoverseas", "اعملي فيديو"));

        System.out.println("----");
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

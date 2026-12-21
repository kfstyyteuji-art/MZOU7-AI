package com.teuji.mzou7agent;

import java.util.List;

/**
 * Desktop-JVM tests for v11: pending task never hijacks ordinary
 * commands (user's exact scenario), Arabic common-app names,
 * destination-answer forms, pending show/cancel, friendly errors.
 */
public class V11Test {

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

        // 1) User's exact scenario: pending video, then open YouTube.
        route("افتح يوتيوب", video, SystemRouter.Route.GENERAL);
        route("افتح يوتوب", video, SystemRouter.Route.GENERAL);
        route("شغل اليوتيوب", video, SystemRouter.Route.GENERAL);
        route("افتح الواتس", video, SystemRouter.Route.GENERAL);
        route("افتح انستغرام", video, SystemRouter.Route.GENERAL);
        check("youtube parses as open-app",
                CommandParser.parse("افتح يوتيوب").type
                        == CommandParser.Type.OPEN_APP
                        && CommandParser.parse("افتح يوتيوب").app != null
                        && "com.google.android.youtube".equals(
                                CommandParser.parse("افتح يوتيوب")
                                        .app.packages[0]));
        check("يوتوب spelling resolves youtube",
                CommandParser.resolveApp("يوتوب") != null
                        && "يوتيوب".equals(
                                CommandParser.resolveApp("يوتوب")
                                        .display));

        // 2) Ordinary commands during pending run normally.
        route("ابحث في الانترنت عن أفضل محرك ألعاب", video,
                SystemRouter.Route.TOOL_TASK);
        // v20: «ابحث في X عن Y» is in-app search, not general.
        route("ابحث في يوتيوب عن قطط", video,
                SystemRouter.Route.IN_APP_SEARCH);
        route("شو الطقس اليوم؟", video, SystemRouter.Route.CHAT);
        route("كيف حالك", video, SystemRouter.Route.CHAT);
        route("شكرا", video, SystemRouter.Route.CHAT);
        route("مرر لتحت", video, SystemRouter.Route.GENERAL);
        route("وقف", video, SystemRouter.Route.STOP);
        route("افتح My Editor Pro", video,
                SystemRouter.Route.GENERAL);

        // 3) Named tools open at once; ordinary answers never hijack.
        route("CapCut", video, SystemRouter.Route.NAMED_OPEN);
        route("على CapCut", video, SystemRouter.Route.NAMED_OPEN);
        route("اشتغل بكاب كت", video,
                SystemRouter.Route.NAMED_OPEN);
        route("افتح CapCut", video,
                SystemRouter.Route.NAMED_OPEN);
        route("افتح كاب كت", video,
                SystemRouter.Route.NAMED_OPEN);
        route("افتح محرر مجاني", video,
                SystemRouter.Route.EXTERNAL_FREE);
        route("يوتيوب", video, SystemRouter.Route.GENERAL);
        route("على المعرض", video, SystemRouter.Route.GENERAL);
        route("https://example.com/editor", video,
                SystemRouter.Route.GENERAL);
        route("My Editor Pro", video,
                SystemRouter.Route.GENERAL);
        route("Lovable", game, SystemRouter.Route.NAMED_OPEN);
        route("افتح Lovable", game,
                SystemRouter.Route.NAMED_OPEN);

        // 4) Named tool opens ordinarily.
        route("افتح Lovable", video, SystemRouter.Route.NAMED_OPEN);
        route("افتح CapCut", game, SystemRouter.Route.NAMED_OPEN);

        // 5) Work show/cancel (no waiting-for-destination state).
        route("شو المهمة المعلقة؟", video,
                SystemRouter.Route.TASKS);
        route("شو المعلقة", video, SystemRouter.Route.TASKS);
        route("الغي المهمة المعلقة", video,
                SystemRouter.Route.CANCEL);
        route("انسى المهمة", video,
                SystemRouter.Route.CANCEL);
        route("الغي المهمة", video, SystemRouter.Route.CANCEL);

        // 6) Arabic common-app resolution (installed English label).
        List<String[]> installed = ExternalTools.pairs(
                "YouTube", "com.google.android.youtube",
                "WhatsApp", "com.whatsapp",
                "Instagram", "com.instagram.android",
                "Telegram", "org.telegram.messenger",
                "TikTok", "com.zhiliaoapp.musically",
                "Chrome", "com.android.chrome",
                "Gmail", "com.google.android.gm",
                "Maps", "com.google.android.apps.maps",
                "Play Store", "com.android.vending",
                "CapCut", "com.lemon.lvoverseas");
        check("يوتيوب -> youtube package",
                "com.google.android.youtube".equals(
                        ExternalTools.matchInstalled("يوتيوب",
                                installed)[1]));
        check("واتساب -> whatsapp package",
                "com.whatsapp".equals(ExternalTools.matchInstalled(
                        "واتساب", installed)[1]));
        check("انستا -> instagram package",
                "com.instagram.android".equals(
                        ExternalTools.matchInstalled("انستا",
                                installed)[1]));
        check("تيليغرام -> telegram package",
                "org.telegram.messenger".equals(
                        ExternalTools.matchInstalled("تيليغرام",
                                installed)[1]));
        check("تيك توك -> tiktok package",
                "com.zhiliaoapp.musically".equals(
                        ExternalTools.matchInstalled("تيك توك",
                                installed)[1]));
        check("كروم -> chrome package",
                "com.android.chrome".equals(
                        ExternalTools.matchInstalled("كروم",
                                installed)[1]));
        check("جيميل -> gmail package",
                "com.google.android.gm".equals(
                        ExternalTools.matchInstalled("جيميل",
                                installed)[1]));
        check("خرائط -> maps package",
                "com.google.android.apps.maps".equals(
                        ExternalTools.matchInstalled("خرائط",
                                installed)[1]));
        check("متجر بلاي -> play package",
                "com.android.vending".equals(
                        ExternalTools.matchInstalled("متجر بلاي",
                                installed)[1]));
        check("كاب كت -> capcut package",
                "com.lemon.lvoverseas".equals(
                        ExternalTools.matchInstalled("كاب كت",
                                installed)[1]));
        check("typo واتسابب fuzzy resolves",
                CommandParser.resolveApp("واتسابب") != null
                        && "واتساب".equals(CommandParser
                                .resolveApp("واتسابب").display));

        // 7) Destination resolution + official-site fallback.
        ExternalTools.Destination yt =
                ExternalTools.resolveDestination("يوتيوب", installed);
        check("bare يوتيوب destination is youtube app",
                yt.kind == ExternalTools.DEST_APP
                        && "com.google.android.youtube".equals(
                                yt.packageName));
        ExternalTools.Destination ytWeb =
                ExternalTools.resolveDestination("يوتيوب",
                        ExternalTools.pairs("WhatsApp",
                                "com.whatsapp"));
        check("youtube not installed -> official site",
                ytWeb.kind == ExternalTools.DEST_URL
                        && "https://www.youtube.com".equals(ytWeb.url));

        // 8) Friendly error: plain language + near suggestions,
        //    never the old technical wording.
        String err = ExternalTools.friendlyDestinationErrorAr(
                "يوتوب برو", video, installed);
        check("friendly error suggests youtube",
                err.contains("يوتيوب"));
        check("friendly error has no technical wording",
                !err.contains("https عام")
                        && !err.contains("ما عرفت الوجهة"));
        check("friendly error mentions resume phrase",
                err.contains("ارجعي كملي الشغل"));
        check("nearest names finds youtube",
                ExternalTools.nearestNames("يوتوب", installed, 3)
                        .contains("YouTube")
                        || ExternalTools.nearestNames("يوتوب",
                                installed, 3).contains("يوتيوب"));

        // 9) Tool/category fit.
        check("capcut fits video",
                ExternalTools.toolFitsCategory(
                        ToolCatalog.byId("capcut"),
                        ExternalTools.CAT_VIDEO));
        check("lovable does not fit video",
                !ExternalTools.toolFitsCategory(
                        ToolCatalog.byId("lovable"),
                        ExternalTools.CAT_VIDEO));
        check("lovable fits web app",
                ExternalTools.toolFitsCategory(
                        ToolCatalog.byId("lovable"),
                        ExternalTools.CAT_WEB_APP));

        System.out.println("V11Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

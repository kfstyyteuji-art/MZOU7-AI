package com.teuji.mzou7agent;

/**
 * Desktop-JVM tests for v8 routing, updated for v14: creation starts at once in an external tool
 * the engine chooses (no destination question, no waiting state).
 *
 * Run:  javac -encoding UTF-8 -cp $ANDROID_JAR -d /tmp/v8 \
 *         $(find src -name '*.java') test/V8Test.java
 *       java -cp /tmp/v8:$ANDROID_JAR com.teuji.mzou7agent.V8Test
 */
public class V8Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void route(String cmd, SystemRouter.Route want) {
        SystemRouter.Route got = SystemRouter.route(cmd);
        boolean ok = got == want;
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + "«" + cmd + "» -> "
                + got + (ok ? "" : " (want " + want + ")"));
    }

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // v14: creation with no destination starts immediately.
        route("اعملي لعبة ثعبان", SystemRouter.Route.CREATION_AUTO);
        route("صمم شخصية 3D فارس ذهبي",
                SystemRouter.Route.CREATION_AUTO);
        route("برمجلي موقع مطعم", SystemRouter.Route.CREATION_AUTO);
        route("اعمل لي مونتاج سينمائي",
                SystemRouter.Route.CREATION_AUTO);
        route("اعمل مونتاج", SystemRouter.Route.CREATION_AUTO);

        // Search / download / tools.
        route("ابحث في الانترنت عن أفضل محرك ألعاب مجاني وقارن بينهم",
                SystemRouter.Route.TOOL_TASK);
        route("ابحث عن أفضل هاتف رخيص", SystemRouter.Route.TOOL_TASK);
        route("نزّل أداة برمجة", SystemRouter.Route.TOOL_TASK);
        route("نزل لي أداة برمجة رسمية", SystemRouter.Route.TOOL_TASK);
        route("شو أدواتك؟", SystemRouter.Route.TOOLS);

        // Platforms.
        route("افتح منصة Replit",
                SystemRouter.Route.NAMED_OPEN);
        route("افتح ريبليت", SystemRouter.Route.NAMED_OPEN);
        route("شو المنصات اللي بتعرفها؟", SystemRouter.Route.PLATFORMS);
        route("افتح منصة", SystemRouter.Route.PLATFORMS);
        ToolCatalog.Tool p = ExternalTools.named("افتح منصة Replit");
        check("named Replit", p != null && "Replit".equals(p.name)
                && p.officialUrl.contains("replit.com"));

        // Memory / information as conversation.
        route("مساعدة", SystemRouter.Route.HELP);
        route("شو بتقدر تعمل؟", SystemRouter.Route.HELP);
        route("شو مهاراتك؟", SystemRouter.Route.SKILLS);
        route("امسح مهاراتي", SystemRouter.Route.SKILLS_CLEAR);
        route("شو مشاريعي؟", SystemRouter.Route.PROJECTS);
        route("افتح مشاريعي", SystemRouter.Route.PROJECTS);
        route("شو مهامي؟", SystemRouter.Route.TASKS);
        route("شو التطبيقات المثبتة عندي؟", SystemRouter.Route.APPS);

        // Voice / bubble / settings / task controls.
        route("احكي معي صوت", SystemRouter.Route.CONVERSATION);
        route("فعّل الصوت", SystemRouter.Route.VOICE_ON);
        route("فعّل الصوت المستقل", SystemRouter.Route.VOICE_ON);
        route("وقف الصوت", SystemRouter.Route.VOICE_OFF);
        route("شغّل الفقاعة", SystemRouter.Route.BUBBLE_SHOW);
        route("خبي الفقاعة", SystemRouter.Route.BUBBLE_HIDE);
        route("افتح الإعدادات", SystemRouter.Route.SETTINGS);
        route("وقف المهمة مؤقتاً", SystemRouter.Route.PAUSE);
        route("كمّل المهمة", SystemRouter.Route.RESUME);
        route("الغي المهمة", SystemRouter.Route.CANCEL);
        route("وقف", SystemRouter.Route.STOP);

        // Ordinary phone control must stay with the general agent.
        route("افتحلي الواتس وابعت لأحمد إني جاي",
                SystemRouter.Route.GENERAL);
        route("نزّل لتحت", SystemRouter.Route.GENERAL);
        // v20: in-app search route.
        route("ابحث في الواتس عن رسالة أحمد", SystemRouter.Route.IN_APP_SEARCH);
        route("دوّر على قطط", SystemRouter.Route.GENERAL);

        // Help is text with examples, not button instructions.
        String help = SystemRouter.helpText();
        check("help has examples", help.contains("منتج فيديو")
                && help.contains("مونتاج") && help.contains("CapCut"));
        check("help says no internal creation",
                help.contains("ما ببرمج ولا بمنتج"));

        System.out.println("V8: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

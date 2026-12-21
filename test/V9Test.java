package com.teuji.mzou7agent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Desktop-JVM tests, updated for v14: no internal creation, but
 * creation with no destination starts at once — the engine picks
 * the best installed free tool, else the official free site.
 * Named destinations are respected; there is no waiting state.
 *
 * Run:  javac -encoding UTF-8 -cp $ANDROID_JAR -d /tmp/v9 \
 *         $(find src -name '*.java') test/V9Test.java
 *       java -cp /tmp/v9:$ANDROID_JAR com.teuji.mzou7agent.V9Test
 */
public class V9Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void route(String cmd, boolean pending,
                              SystemRouter.Route want) {
        SystemRouter.Route got = SystemRouter.route(cmd, pending);
        boolean ok = got == want;
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + "«" + cmd
                + "» pending=" + pending + " -> " + got
                + (ok ? "" : " (want " + want + ")"));
    }

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // 1) Creation with NO destination: starts now, engine chooses.
        route("اعملي لعبة ثعبان", false,
                SystemRouter.Route.CREATION_AUTO);
        route("برمجلي موقع مطعم", false,
                SystemRouter.Route.CREATION_AUTO);
        route("اعمل لي مونتاج سينمائي", false,
                SystemRouter.Route.CREATION_AUTO);
        route("صمم شخصية 3D فارس ذهبي", false,
                SystemRouter.Route.CREATION_AUTO);
        route("صمم شعار لمحلي", false,
                SystemRouter.Route.CREATION_AUTO);
        route("اعمل أغنية عن عمان", false,
                SystemRouter.Route.CREATION_AUTO);
        route("اكتب سكربت بايثون يرتب ملفاتي", false,
                SystemRouter.Route.CREATION_AUTO);
        check("auto choice picks a game tool, no question",
                ExternalTools.autoChoice("اعملي لعبة ثعبان",
                        new HashSet<String>()) != null
                        && !SystemRouter.helpText()
                                .contains("وين بدك أشتغل"));

        // 2) Explicitly named destination opens exactly that one.
        route("افتح Lovable", false,
                SystemRouter.Route.NAMED_OPEN);
        route("اعملي موقع مطعم على Lovable", false,
                SystemRouter.Route.EXTERNAL_NAMED);
        route("منتجلي فيديو على CapCut", false,
                SystemRouter.Route.EXTERNAL_NAMED);
        route("اشتغل على Replit واعملي لعبة", false,
                SystemRouter.Route.EXTERNAL_NAMED);
        route("صمم شعار على كانفا", false,
                SystemRouter.Route.EXTERNAL_NAMED);
        check("named lovable", "lovable".equals(
                ExternalTools.named("اعملي موقع على لوفابل").id));
        check("named capcut arabic", "capcut".equals(
                ExternalTools.named("منتج على كاب كت").id));
        check("named none for plain task",
                ExternalTools.named("اعملي لعبة ثعبان") == null);
        route("نزّل CapCut", false, SystemRouter.Route.INSTALL_TOOL);

        // 3) Explicit free-editor request picks a free option.
        route("افتح محرر مجاني", false,
                SystemRouter.Route.EXTERNAL_FREE);
        route("افتح موقع برمجة مجاني", false,
                SystemRouter.Route.EXTERNAL_FREE);
        route("افتح محرر فيديو مجاني", false,
                SystemRouter.Route.EXTERNAL_FREE);
        Set<String> none = new HashSet<String>();
        check("free video -> capcut", "capcut".equals(
                ExternalTools.freeChoice("افتح محرر فيديو مجاني",
                        "", none).id));
        Set<String> withVn = new HashSet<String>(
                Arrays.asList("com.frontrow.vlog"));
        check("free video prefers installed VN", "vn".equals(
                ExternalTools.freeChoice("افتح محرر فيديو مجاني",
                        "", withVn).id));
        check("free code editor -> acode", "acode".equals(
                ExternalTools.freeChoice("افتح محرر كود مجاني",
                        "", none).id));
        check("free programming site -> lovable", "lovable".equals(
                ExternalTools.freeChoice("افتح موقع برمجة مجاني",
                        "", none).id));
        check("free reason honest about account",
                ExternalTools.freeReasonAr(
                        ToolCatalog.byId("lovable"))
                        .contains("حساب"));

        // 4) Named/free replies still execute at once (no waiting state).
        route("Lovable", true, SystemRouter.Route.NAMED_OPEN);
        route("على CapCut", true, SystemRouter.Route.NAMED_OPEN);
        route("افتح محرر مجاني", true,
                SystemRouter.Route.EXTERNAL_FREE);
        check("free choice uses pending video task",
                "capcut".equals(ExternalTools.freeChoice(
                        "افتح محرر مجاني",
                        "اعمل لي مونتاج سينمائي", none).id));
        check("free choice uses pending 3d task",
                "meshy".equals(ExternalTools.freeChoice(
                        "افتح محرر مجاني",
                        "صمم شخصية 3D فارس", none).id));

        // Catalog: verified packages/urls, desktop honesty.
        check("capcut package", "com.lemon.lvoverseas".equals(
                ToolCatalog.byId("capcut").androidPackage));
        check("lovable package", "dev.lovable.build".equals(
                ToolCatalog.byId("lovable").androidPackage));
        check("bolt has no fake package",
                ToolCatalog.byId("bolt").androidPackage == null);
        check("spline cloud only",
                ToolCatalog.byId("spline").androidPackage == null);
        check("unity desktop only",
                ToolCatalog.byId("unity").platform
                        == ToolCatalog.PLATFORM_DESKTOP);

        // Prompt travels; prefill only where documented (Lovable).
        String prompt = ExternalTools.promptFor(
                ToolCatalog.byId("lovable"), "اعملي موقع مطعم");
        check("prompt carries task + no fake data",
                prompt.contains("موقع مطعم")
                        && prompt.contains("دون معلومات وهمية"));
        String pre = ExternalTools.prefillUrl(
                ToolCatalog.byId("lovable"), prompt);
        check("lovable documented prefill",
                pre != null && pre.startsWith(
                        "https://lovable.dev/#prompt="));
        check("no undocumented prefill for bolt",
                ExternalTools.prefillUrl(
                        ToolCatalog.byId("bolt"), prompt) == null);
        String instr = ExternalTools.agentInstruction(
                ToolCatalog.byId("capcut"), "مونتاج سينمائي", false);
        check("agent stops at login/pay/publish",
                instr.contains("تسجيل دخول")
                        && instr.contains("لا تدّعِ"));

        // Search + phone control unchanged.
        route("ابحث في الانترنت عن أفضل محرك ألعاب مجاني", false,
                SystemRouter.Route.TOOL_TASK);
        route("افتحلي الواتس وابعت لأحمد إني جاي", false,
                SystemRouter.Route.GENERAL);
        route("شو المنصات؟", false, SystemRouter.Route.PLATFORMS);
        check("help states the principle",
                SystemRouter.helpText().contains(
                        "فوراً دون"));

        System.out.println("V9: " + pass + " passed, " + fail
                + " failed");
        if (fail > 0) System.exit(1);
    }
}

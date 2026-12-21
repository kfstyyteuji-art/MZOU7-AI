package com.teuji.mzou7agent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Desktop-JVM tests for v10 audit fixes: wider creation detection,
 * negation, search/download hijack guards, free-editor context,
 * destination replies outside the catalog, download URL/type
 * blocking, pending TTL, phone-command parsing, open_app guard.
 *
 * Run:  javac -encoding UTF-8 -cp $ANDROID_JAR -d /tmp/v10 \
 *         $(find src -name '*.java') test/V10Test.java
 *       java -cp /tmp/v10:$ANDROID_JAR com.teuji.mzou7agent.V10Test
 */
public class V10Test {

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

    private static void cat(String cmd, String want) {
        String got = ExternalTools.creationCategory(cmd);
        boolean ok = want == null ? got == null : want.equals(got);
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + "cat «" + cmd
                + "» -> " + got + (ok ? "" : " (want " + want + ")"));
    }

    public static void main(String[] args) {
        // 1) New creation phrasings start at once (v14).
        cat("بدي لعبة ثعبان", ExternalTools.CAT_GAME);
        cat("عايز لعبة سباق", ExternalTools.CAT_GAME);
        cat("ودي موقع لمطعم", ExternalTools.CAT_WEB_APP);
        cat("بدي موقع لمطعم", ExternalTools.CAT_WEB_APP);
        cat("مونتاج فيديو لعيد ميلاد", ExternalTools.CAT_VIDEO);
        cat("شعار لمحلي", ExternalTools.CAT_DESIGN);
        cat("حرر فيديو عيد ميلادي", ExternalTools.CAT_VIDEO);
        cat("قصّ فيديو القطط", ExternalTools.CAT_VIDEO);
        route("بدي لعبة ثعبان", false,
                SystemRouter.Route.CREATION_AUTO);
        route("مونتاج فيديو لعيد ميلاد", false,
                SystemRouter.Route.CREATION_AUTO);
        route("شعار لمحلي", false, SystemRouter.Route.CREATION_AUTO);
        route("بدي موقع لمطعم", false,
                SystemRouter.Route.CREATION_AUTO);
        // Phone control / search are not creation.
        cat("افتح الواتس", null);
        cat("ابحث عن فيديو قطط", null);
        route("افتحلي الواتس وابعت لأحمد إني جاي", false,
                SystemRouter.Route.GENERAL);
        route("ابحث عن فيديو قطط", false,
                SystemRouter.Route.TOOL_TASK);

        // 2) Hijack guards: search about a tool, download from a tool.
        route("ابحث على الانترنت عن CapCut", false,
                SystemRouter.Route.TOOL_TASK);
        route("ابحث في الانترنت عن Lovable", false,
                SystemRouter.Route.TOOL_TASK);
        check("download from tool is not install",
                SystemRouter.route("نزّل فيديو من CapCut", false)
                        != SystemRouter.Route.INSTALL_TOOL);
        route("نزّل CapCut", false, SystemRouter.Route.INSTALL_TOOL);

        // 3) Negation opens nothing.
        route("لا تفتح Lovable", false, SystemRouter.Route.NEGATED);
        route("ما بدي محرر مجاني", false, SystemRouter.Route.NEGATED);
        route("لا تفتح محرر مجاني", false, SystemRouter.Route.NEGATED);
        check("negated free tool not asked",
                !ExternalTools.asksFreeTool("ما بدي محرر مجاني"));
        check("مشي alone is not Meshy",
                ExternalTools.named("بدي امشي على البحر") == null);
        check("مشي with 3D context is Meshy",
                "meshy".equals(ExternalTools.named(
                        "اعمل مجسم على مشي").id));

        // 4) Free editor: named wins, no context asks type.
        Set<String> none = new HashSet<String>();
        check("free on named CapCut respects named",
                "capcut".equals(ExternalTools.freeChoice(
                        "افتح محرر مجاني على CapCut", "", none).id));
        check("free editor no context -> engine picks, no question",
                ExternalTools.autoChoice("افتح محرر مجاني",
                        none) != null);
        check("free editor with pending video task -> capcut",
                "capcut".equals(ExternalTools.freeChoice(
                        "افتح محرر مجاني", "مونتاج فيديو لعيد ميلاد",
                        none).id));
        check("bare type answer recognised",
                ExternalTools.isCategoryAnswer("فيديو")
                        && ExternalTools.isCategoryAnswer("تصميم"));
        route("فيديو", true, SystemRouter.Route.CATEGORY_OPEN);
        // Installed preference in every category, not only video.
        Set<String> withBase44 = new HashSet<String>(
                Arrays.asList("com.base44.android"));
        check("free web prefers installed Base44",
                "base44".equals(ExternalTools.freeChoice(
                        "افتح موقع برمجة مجاني", "", withBase44).id));
        Set<String> withGodot = new HashSet<String>(
                Arrays.asList("org.godotengine.editor.v4"));
        check("free game prefers installed Godot",
                "godot".equals(ExternalTools.freeChoice(
                        "افتح محرر ألعاب مجاني", "بدي لعبة ثعبان",
                        withGodot).id));
        Set<String> withTermux = new HashSet<String>(
                Arrays.asList("com.termux"));
        check("free code editor prefers installed Termux",
                "termux".equals(ExternalTools.freeChoice(
                        "افتح محرر كود مجاني", "", withTermux).id));

        // 5) Destination reply outside the catalog (pure logic).
        List<String[]> installed = ExternalTools.pairs(
                "واتساب", "com.whatsapp",
                "My Editor Pro", "com.example.editor",
                "المعرض", "com.example.gallery");
        ExternalTools.Destination d1 =
                ExternalTools.resolveDestination("My Editor Pro",
                        installed);
        check("reply installed app outside catalog",
                d1.kind == ExternalTools.DEST_APP
                        && "com.example.editor".equals(d1.packageName));
        ExternalTools.Destination d2 =
                ExternalTools.resolveDestination(
                        "افتح على المعرض", installed);
        check("reply arabic installed app",
                d2.kind == ExternalTools.DEST_APP
                        && "com.example.gallery".equals(d2.packageName));
        ExternalTools.Destination d3 =
                ExternalTools.resolveDestination(
                        "https://example.com/editor", installed);
        check("reply explicit https url",
                d3.kind == ExternalTools.DEST_URL
                        && "https://example.com/editor".equals(d3.url));
        check("reply http url refused",
                ExternalTools.resolveDestination(
                        "http://example.com/editor", installed).kind
                        == ExternalTools.DEST_NONE);
        check("reply unknown unresolved (NONE)",
                ExternalTools.resolveDestination(
                        "تطبيق ما بعرفه أبداً", installed).kind
                        == ExternalTools.DEST_NONE);
        route("My Editor Pro", true,
                SystemRouter.Route.GENERAL);
        route("https://example.com/editor", true,
                SystemRouter.Route.GENERAL);

        // 6) Download blocking: http / APK / executable / private IP.
        check("http download blocked",
                WebTools.downloadBlockReason(
                        "http://example.com/pic.png", "pic.png", null)
                        != null);
        check("apk download blocked",
                WebTools.downloadBlockReason(
                        "https://example.com/app.apk", "app.apk", null)
                        != null);
        check("exe download blocked by type",
                WebTools.downloadBlockReason(
                        "https://example.com/file", "file",
                        "application/x-msdownload") != null);
        check("private ip blocked",
                WebTools.isPrivateOrLocalHost("192.168.1.1")
                        && WebTools.isPrivateOrLocalHost("10.0.0.5")
                        && WebTools.isPrivateOrLocalHost("172.16.0.9")
                        && WebTools.isPrivateOrLocalHost("127.0.0.1")
                        && WebTools.isPrivateOrLocalHost("localhost")
                        && WebTools.isPrivateOrLocalHost("::1")
                        && WebTools.isPrivateOrLocalHost("2130706433"));
        check("public host allowed",
                !WebTools.isPrivateOrLocalHost("example.com")
                        && WebTools.isPublicHttpsUrl(
                                "https://example.com/pic.png"));
        check("private https url blocked",
                !WebTools.isPublicHttpsUrl("https://192.168.0.1/x"));
        check("expected type derived, not empty",
                "image/".equals(WebTools.expectedTypePrefixFor(
                        "pic.png", ""))
                        && "video/".equals(
                                WebTools.expectedTypePrefixFor(
                                        "", "https://x.com/v.mp4")));
        check("magic bytes png",
                "image".equals(WebTools.magicFamily(
                        new byte[]{(byte) 0x89, 'P', 'N', 'G'}, 4)));

        // 7) v14 durable work: a RUNNING job reloads as PAUSED
        // (resumable), never lost and never claimed done.
        WorkEngine.Job job = WorkEngine.newJob(
                "منتج فيديو عن قطط", "video", 1000L);
        job.status = WorkEngine.Status.RUNNING;
        job.step = "أضيف الموسيقى";
        java.util.List<WorkEngine.Job> restored =
                WorkEngine.deserialize(WorkEngine.serialize(
                        java.util.Collections.singletonList(job)));
        check("running job reloads paused/resumable",
                restored.size() == 1
                        && restored.get(0).status
                                == WorkEngine.Status.PAUSED
                        && "أضيف الموسيقى".equals(
                                restored.get(0).step));

        // 8) open_app guard.
        check("creation app allowed: engine chooses (v14)",
                ExternalTools.openAppAllowed(
                        "com.lemon.lvoverseas", "اعملي مونتاج"));
        check("creation app allowed when named",
                ExternalTools.openAppAllowed(
                        "com.lemon.lvoverseas", "منتج على CapCut"));
        check("creation app allowed on free-editor request",
                ExternalTools.openAppAllowed(
                        "com.foxdebug.acodefree", "افتح محرر مجاني"));
        check("ordinary app always allowed",
                ExternalTools.openAppAllowed("com.whatsapp",
                        "افتح الواتس وابعت لأحمد"));
        check("negated creation app blocked",
                !ExternalTools.openAppAllowed(
                        "dev.lovable.build", "لا تفتح Lovable"));

        // 9) Phone commands + memory/skill routes.
        check("pick file command",
                PhoneTools.CMD_PICK_FILE.equals(
                        PhoneTools.parseCommand("اختار ملف").kind));
        check("install apk command",
                PhoneTools.CMD_INSTALL_APK.equals(
                        PhoneTools.parseCommand("ثبّت APK").kind));
        check("app info command",
                PhoneTools.CMD_APP_INFO.equals(PhoneTools
                        .parseCommand("معلومات تطبيق الواتس").kind));
        check("shizuku steps command",
                PhoneTools.CMD_SHIZUKU_STEPS.equals(PhoneTools
                        .parseCommand("خطوات Shizuku").kind));
        check("ordinary whatsapp not phone command",
                PhoneTools.parseCommand(
                        "افتحلي الواتس وابعت لأحمد") == null);
        route("اختار صورة", false, SystemRouter.Route.PHONE_TASK);
        route("شو ذاكرة المشاريع؟", false,
                SystemRouter.Route.PROJECT_MEMORY);
        route("امسح ذاكرة المشاريع", false,
                SystemRouter.Route.PROJECT_MEMORY_CLEAR);
        route("امسح سجل المهام", false,
                SystemRouter.Route.TASKS_CLEAR);
        route("احذف مهارة رقم 2", false,
                SystemRouter.Route.SKILL_DELETE);
        check("skill match by number",
                SkillStore.matchSkillIndex(
                        Arrays.asList("أ", "ب", "ج"), "رقم 2") == 1);
        check("skill match ambiguous refused",
                SkillStore.matchSkillIndex(
                        Arrays.asList("فتح الواتس", "فتح الانستا"),
                        "فتح") == -1);

        // 10) Search supplement threshold + follow-up state.
        check("no Bing supplement when wiki enough",
                !WebTools.shouldSupplement(4, 6)
                        && WebTools.shouldSupplement(2, 6));
        check("follow state intervention",
                ExternalTasks.followStateAr(
                        "وصلت لتسجيل دخول ووقفت")
                        .contains("تدخّل"));
        check("follow state failure",
                ExternalTasks.followStateAr("صار خطأ ووقفت")
                        .contains("فشلت"));

        System.out.println("V10: " + pass + " passed, " + fail
                + " failed");
        if (fail > 0) System.exit(1);
    }
}

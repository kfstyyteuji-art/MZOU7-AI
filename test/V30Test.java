package com.teuji.mzou7agent;

/**
 * v30: reference-exact clean home, finger-following drawer,
 * drawn footer icons with no emoji, live voice dialogue,
 * greetings never tasks, programming brain with self-check.
 */
public class V30Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) throws Exception {
        // Greetings / personal questions are chat, never tasks.
        check("greeting personal chat",
                ChatIntent.classify("مرحبا كيف حالك انت من وين")
                        == ChatIntent.Intent.CHAT);
        check("greeting personal flag",
                ChatIntent.isGreetingOrPersonal(
                        "مرحبا كيف حالك انت من وين"));
        check("who are you chat",
                ChatIntent.classify("مين انت")
                        == ChatIntent.Intent.CHAT);
        check("where from chat",
                ChatIntent.classify("انت من وين")
                        == ChatIntent.Intent.CHAT);
        check("order still order",
                ChatIntent.classify("افتح يوتيوب")
                        == ChatIntent.Intent.ORDER);
        String reply = ChatReply.localReply(
                "مرحبا كيف حالك انت من وين", "سيري");
        check("greeting reply answers origin",
                reply.contains("MASS") && reply.contains("تمام"));

        // No emoji in any interface text.
        check("strip emoji", !ChatText.hasEmoji(
                ChatText.stripEmoji("تمام 👍 خلصت 🎉")));
        check("forChat strips emoji", !ChatText.hasEmoji(
                ChatText.forChat("⚠️ صار خطأ 🦊")));
        check("strip keeps arabic",
                ChatText.stripEmoji("هلا أخوي 👍")
                        .contains("هلا أخوي"));

        // Voice dialogue speed policy.
        check("silence fast", VoiceSpeed.SILENCE_MS <= 700);
        check("reopen fast", VoiceSpeed.REOPEN_DELAY_MS <= 150);
        check("first sentence",
                VoiceSpeed.firstSentence("هلا أخوي. كيفك؟")
                        .contains("هلا"));

        // Programming brain: detection by natural speech.
        check("detect game3d template",
                CodeCraft.detect("اعطيني قالب لعبة 3D بمجسمات")
                        == CodeCraft.Kind.GAME3D);
        check("detect api",
                CodeCraft.detect("اربط API الطقس بكود")
                        == CodeCraft.Kind.API);
        check("detect web code",
                CodeCraft.detect("اكتبلي كود موقع مطعم")
                        == CodeCraft.Kind.WEB);
        check("plain chat not code",
                CodeCraft.detect("مرحبا كيف حالك")
                        == CodeCraft.Kind.NONE);

        // Tested templates pass the self-check.
        String game = CodeCraft.template(
                CodeCraft.Kind.GAME3D, "لعبة");
        check("game3d template passes",
                CodeCraft.check(CodeCraft.Kind.GAME3D, game)
                        .ok());
        check("game3d has models",
                game.contains("CapsuleGeometry")
                        && game.contains("ConeGeometry")
                        && game.contains("shadow"));
        String web = CodeCraft.template(
                CodeCraft.Kind.WEB, "موقعي");
        check("web template passes",
                CodeCraft.check(CodeCraft.Kind.WEB, web).ok());
        String api = CodeCraft.template(
                CodeCraft.Kind.API, "ربط");
        check("api template passes",
                CodeCraft.check(CodeCraft.Kind.API, api).ok());
        check("api template no real key",
                api.contains("API_KEY=''")
                        || api.contains("API_KEY = ''")
                        || api.contains("const API_KEY=''"));

        // Self-check catches broken code.
        check("unbalanced caught",
                !CodeCraft.check(CodeCraft.Kind.SNIPPET,
                        "function x(){ if(true){ return 1; }")
                        .ok());
        check("todo caught",
                !CodeCraft.check(CodeCraft.Kind.SNIPPET,
                        "function x(){ /* TODO */ return 123456; }")
                        .ok());
        check("balanced strings ignored",
                CodeCraft.balanced(
                        "const s=\"}{\"; function x(){return s;}"));
        check("extract code",
                "let a=1;".equals(CodeCraft.extractCode(
                        "تمام\n```js\nlet a=1;\n```\nخلص")));
        check("repair prompt has problems",
                CodeCraft.repairPrompt("x",
                        CodeCraft.check(CodeCraft.Kind.SNIPPET,
                                "x")).contains("فحص"));

        // Reference home elements, from the source itself:
        // top bar + empty state exist; hero/badge/roaming
        // overlays are gone from the hierarchy.
        String main = new String(java.nio.file.Files
                .readAllBytes(java.nio.file.Paths.get(
                        "src/com/teuji/mzou7agent/"
                                + "MainActivity.java")),
                "UTF-8");
        check("top bar present", main.contains("topBar()"));
        check("empty state present",
                main.contains("مرحباً بك")
                        && main.contains("أنا هنا للمساعدة بهدوء"));
        check("no hero added",
                !main.contains("root.addView(hero()"));
        check("no badge added",
                !main.contains("frame.addView(workBanner"));
        check("no roaming fox overlay",
                !main.contains("frame.addView(roamingFox"));
        check("no active card added",
                !main.contains("root.addView(activeCard"));
        check("drawer left swipe",
                main.contains("dispatchTouchEvent")
                        && main.contains("Gravity.LEFT"));
        check("footer drawn icons",
                main.contains("footerIcon(\"copy\"")
                        && main.contains("footerIcon(\"like\"")
                        && main.contains("footerIcon(\"dislike\""));
        check("no emoji footer",
                !main.contains("footerButton(\"👍\""));
        String ui = new String(java.nio.file.Files
                .readAllBytes(java.nio.file.Paths.get(
                        "src/com/teuji/mzou7agent/Ui.java")),
                "UTF-8");
        check("drawn copy/like/dislike",
                ui.contains("\"copy\".equals(kind)")
                        && ui.contains("\"like\".equals(kind)")
                        && ui.contains("\"dislike\".equals(kind)"));
        check("voice loop reopens",
                main.contains("startVoiceListening()")
                        && main.contains("handleVoiceTurn"));

        // Phone coding + PC companion (Android only).
        check("pc companion intent",
                CompanionLogic.detect("بدي نسخة كمبيوتر")
                        == CompanionLogic.Action.PC_COMPANION);
        check("editor intent",
                CompanionLogic.detect(
                        "افتح المشروع بمحرر على الهاتف")
                        == CompanionLogic.Action.OPEN_EDITOR);
        check("preview intent",
                CompanionLogic.detect("عاين المشروع")
                        == CompanionLogic.Action.PREVIEW);
        check("export intent",
                CompanionLogic.detect("صدّر المشروع")
                        == CompanionLogic.Action.EXPORT);
        check("chat not companion",
                CompanionLogic.detect("مرحبا كيف حالك")
                        == CompanionLogic.Action.NONE);
        String pc = CompanionLogic.companionHtml();
        check("pc html real chat",
                pc.contains("text.pollinations.ai")
                        && pc.contains("MZOU/7 AI")
                        && pc.contains("srcdoc"));
        check("pc html no emoji no iphone",
                !ChatText.hasEmoji(pc)
                        && !pc.toLowerCase().contains("iphone")
                        && !pc.contains("آيفون"));
        check("pc reply honest",
                CompanionLogic.pcReplyAr("MZOU7-PC.html")
                        .contains("مش برنامج ويندوز أصلي"));
        check("previewable html only",
                CompanionLogic.previewable("game.html")
                        && !CompanionLogic.previewable("Main.java"));

        // Data analysis + defensive security.
        check("data intent", ShieldLogic.detect(
                "حلل البيانات هاي")
                == ShieldLogic.Action.DATA);
        check("link intent", ShieldLogic.detect(
                "افحص الرابط https://example.com")
                == ShieldLogic.Action.LINK);
        check("backup intent", ShieldLogic.detect(
                "اعمل نسخة احتياطية")
                == ShieldLogic.Action.BACKUP);
        check("restore intent", ShieldLogic.detect(
                "استعيد النسخة الاحتياطية")
                == ShieldLogic.Action.RESTORE);
        check("status intent", ShieldLogic.detect(
                "شو وضع حماية المنصة")
                == ShieldLogic.Action.STATUS);
        ShieldLogic.Verdict bad = ShieldLogic.checkUrl(
                "http://paypa1-secure.xyz/login");
        check("phishing flagged", bad.score >= 60);
        ShieldLogic.Verdict good = ShieldLogic.checkUrl(
                "https://www.google.com");
        check("clean link low", good.score < 15);
        check("double ext flagged", ShieldLogic
                .checkFileName("فاتورة.pdf.exe").score >= 60);
        ShieldLogic.Analysis an = ShieldLogic.analyze(
                "الشهر,المبيعات\n1,100\n2,150\n3,200\n4,300");
        check("analysis rows", an.rows == 4);
        check("analysis report", an.reportAr.contains("750")
                && an.reportAr.contains("صاعد"));
        check("chart html", an.chartHtml.contains("chart")
                && !ChatText.hasEmoji(an.chartHtml));

        System.out.println("V30Test: " + pass + " pass, "
                + fail + " fail");
        if (fail > 0) System.exit(1);
    }
}

package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Desktop-JVM tests for the v10 agent/provider/voice completeness
 * fixes: sensitive-action guard (download/uninstall, token matching,
 * coordinate taps), action validity, loop oscillation, sensitive
 * screens + redaction, skill matching safety (wrong-recipient cap,
 * dialect canonicalisation, failing-skill demotion, coordinate
 * sanitising), dialect parser fixes, voice error next-steps, and
 * provider response/error parsing.
 *
 * Run:  javac -encoding UTF-8 -cp $ANDROID_JAR -d /tmp/at \
 *         src/com/teuji/mzou7agent/Json.java \
 *         src/com/teuji/mzou7agent/CommandParser.java \
 *         src/com/teuji/mzou7agent/AgentProtocol.java \
 *         src/com/teuji/mzou7agent/ScreenDigest.java \
 *         src/com/teuji/mzou7agent/ProviderRouter.java \
 *         src/com/teuji/mzou7agent/OpenAiClient.java \
 *         src/com/teuji/mzou7agent/GeminiClient.java \
 *         src/com/teuji/mzou7agent/SkillMemory.java \
 *         src/com/teuji/mzou7agent/VoiceErrors.java \
 *         src/com/teuji/mzou7agent/VoiceEngine.java \
 *         test/V10CoreTest.java
 *       java -cp /tmp/at:$ANDROID_JAR com.teuji.mzou7agent.V10CoreTest
 */
public class V10CoreTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static AgentProtocol.Action tap(String text) {
        AgentProtocol.Action a = new AgentProtocol.Action();
        a.type = "tap_text";
        a.text = text;
        return a;
    }

    private static ScreenDigest.Element el(String text, boolean editable,
                                           boolean clickable) {
        ScreenDigest.Element e = new ScreenDigest.Element();
        e.text = text;
        e.editable = editable;
        e.clickable = clickable;
        e.centerX = 100;
        e.centerY = 100;
        e.width = 80;
        e.height = 40;
        return e;
    }

    public static void main(String[] args) {
        // --- Sensitive guard: new coverage (download/uninstall/…) ---
        check("download sensitive", AgentProtocol.isSensitive(tap("تنزيل")));
        check("install sensitive", AgentProtocol.isSensitive(tap("تثبيت")));
        check("uninstall sensitive",
                AgentProtocol.isSensitive(tap("إلغاء التثبيت")));
        check("delete account sensitive",
                AgentProtocol.isSensitive(tap("حذف الحساب")));
        check("pay now sensitive", AgentProtocol.isSensitive(tap("ادفع الآن")));
        check("subscribe sensitive", AgentProtocol.isSensitive(tap("اشترك")));
        check("logout sensitive",
                AgentProtocol.isSensitive(tap("تسجيل الخروج")));
        check("english download sensitive",
                AgentProtocol.isSensitive(tap("Download")));
        check("english uninstall sensitive",
                AgentProtocol.isSensitive(tap("Uninstall")));
        // Token matching: no false positives on tabs / substrings.
        check("posts tab not sensitive",
                !AgentProtocol.isSensitive(tap("المنشورات")));
        check("messages tab not sensitive",
                !AgentProtocol.isSensitive(tap("الرسائل")));
        check("recall not sensitive",
                !AgentProtocol.isSensitive(tap("Recall")));
        check("qr scan not sensitive",
                !AgentProtocol.isSensitive(tap("مسح ضوئي")));
        check("clear chat sensitive",
                AgentProtocol.isSensitive(tap("مسح المحادثة")));
        check("plain search not sensitive",
                !AgentProtocol.isSensitive(tap("بحث")));

        // --- Coordinate tap guard via resolved target label ---
        AgentProtocol.Action xy = new AgentProtocol.Action();
        xy.type = "tap_xy";
        xy.x = 50;
        xy.y = 90;
        check("tap_xy unknown label not sensitive",
                !AgentProtocol.isSensitive(xy));
        xy.targetLabel = "ادفع";
        check("tap_xy on pay sensitive", AgentProtocol.isSensitive(xy));
        check("tap_xy describe shows label",
                xy.describe().contains("ادفع"));

        // --- Action validity ---
        AgentProtocol.Action bad = new AgentProtocol.Action();
        bad.type = "tap_xy";
        bad.x = 150;
        bad.y = 50;
        check("coords over 100 invalid", !bad.isValid());
        AgentProtocol.Action search = new AgentProtocol.Action();
        search.type = "search";
        check("empty search invalid", !search.isValid());
        AgentProtocol.Action scroll = new AgentProtocol.Action();
        scroll.type = "scroll";
        scroll.direction = "sideways";
        check("bad scroll direction invalid", !scroll.isValid());
        scroll.direction = "down";
        check("good scroll valid", scroll.isValid());

        // --- Loop guard: A-B-A-B oscillation ---
        AgentProtocol.LoopGuard guard = new AgentProtocol.LoopGuard();
        guard.record("tap|a", "fp");
        guard.record("tap|b", "fp");
        check("oscillation counts repeats",
                guard.record("tap|a", "fp") == 2);
        guard.record("tap|b", "fp");
        check("oscillation reaches replan threshold",
                guard.record("tap|a", "fp") == 3);
        check("changed screen is fresh",
                guard.record("tap|a", "other") == 1);

        // --- Sensitive screens ---
        List<ScreenDigest.Element> otp = Arrays.asList(
                el("أدخل رمز التحقق", false, false),
                el("123456", true, false));
        check("otp screen reason",
                ScreenDigest.sensitiveScreenReason("com.example", otp)
                        != null);
        List<ScreenDigest.Element> bank = Arrays.asList(
                el("رقم البطاقة", false, false), el("", true, false));
        check("card screen reason",
                ScreenDigest.sensitiveScreenReason("com.example", bank)
                        != null);
        check("bank package reason",
                ScreenDigest.sensitiveScreenReason("com.mybank.app",
                        Arrays.asList(el("مرحبا", false, false))) != null);
        ScreenDigest.Element pw = el("", true, false);
        pw.password = true;
        check("unfocused password reason",
                ScreenDigest.sensitiveScreenReason("com.example",
                        Arrays.asList(pw)) != null);
        check("normal screen no reason",
                ScreenDigest.sensitiveScreenReason("com.whatsapp",
                        Arrays.asList(el("الرسائل", false, true))) == null);

        // --- Redaction ---
        String digest = ScreenDigest.serialize("com.example", otp, 400, 800);
        check("otp code masked in digest", !digest.contains("123456"));
        check("card masked",
                !ScreenDigest.redactSecrets("بطاقتي 4111 1111 1111 1111")
                        .contains("4111"));
        check("phone survives redactSecrets",
                ScreenDigest.redactSecrets("اتصل 0791234567")
                        .contains("0791234567"));
        check("typed code masked",
                "•••".equals(ScreenDigest.redactTyped("123456")));
        check("typed message kept",
                "إني جاي".equals(ScreenDigest.redactTyped("إني جاي")));

        // --- Digest dedupe ---
        List<ScreenDigest.Element> dup = new ArrayList<ScreenDigest.Element>();
        for (int i = 0; i < 10; i++) dup.add(el("إعجاب", false, true));
        String dupDigest = ScreenDigest.serialize("com.example", dup, 400, 800);
        long dupLines = dupDigest.lines()
                .filter(l -> l.startsWith("- ")).count();
        check("digest dedupes identical rows", dupLines == 1);

        // --- Skill matching safety ---
        double wrongRecipient = SkillMemory.similarity(
                "ابعت لمحمد إني جاي", "ابعت لأحمد إني جاي");
        check("wrong recipient below strong",
                wrongRecipient < SkillMemory.STRONG_MATCH);
        check("dialect canonical equal",
                SkillMemory.canonicalEqual("افتحلي الواتساب وابعث لأحمد",
                        "افتح الواتس وابعت لاحمد"));
        check("dialect similarity 1",
                SkillMemory.similarity("افتحلي الواتساب وابعث لأحمد",
                        "افتح الواتس وابعت لاحمد") == 1.0);
        check("different number below strong",
                SkillMemory.similarity("حط منبه الساعة 8",
                        "حط منبه الساعة 7") < SkillMemory.STRONG_MATCH);

        SkillMemory.Data data = new SkillMemory.Data();
        SkillMemory.Skill skill = new SkillMemory.Skill();
        skill.id = "1";
        skill.task = "ابعت لأحمد إني جاي";
        skill.pkg = "com.whatsapp";
        skill.success = 1;
        skill.fail = 3;
        AgentProtocol.Action open = new AgentProtocol.Action();
        open.type = "open_app";
        open.pkg = "com.whatsapp";
        skill.actions.add(open);
        data.skills.add(skill);
        SkillMemory.Match demoted = SkillMemory.bestMatch(data,
                "ابعت لأحمد إني جاي", "com.whatsapp");
        check("failing skill demoted below strong",
                demoted != null
                        && demoted.score < SkillMemory.STRONG_MATCH);
        skill.fail = 0;
        SkillMemory.Match strong = SkillMemory.bestMatch(data,
                "ابعت لأحمد إني جاي", "com.whatsapp");
        check("healthy exact skill strong",
                strong != null && strong.score >= SkillMemory.STRONG_MATCH);
        SkillMemory.Match wrong = SkillMemory.bestMatch(data,
                "ابعت لمحمد إني جاي", "com.whatsapp");
        check("wrong recipient never strong even same app",
                wrong == null || wrong.score < SkillMemory.STRONG_MATCH);

        // --- Sanitize: no coordinate actions, no typed secrets ---
        List<AgentProtocol.Action> raw = new ArrayList<AgentProtocol.Action>();
        AgentProtocol.Action coord = new AgentProtocol.Action();
        coord.type = "tap_xy";
        coord.x = 50;
        coord.y = 50;
        raw.add(coord);
        AgentProtocol.Action swipe = new AgentProtocol.Action();
        swipe.type = "swipe";
        swipe.x = 10; swipe.y = 10; swipe.x2 = 90; swipe.y2 = 10;
        raw.add(swipe);
        AgentProtocol.Action typeCode = new AgentProtocol.Action();
        typeCode.type = "type_text";
        typeCode.text = "123456";
        raw.add(typeCode);
        raw.add(tap("إرسال"));
        List<AgentProtocol.Action> clean =
                SkillMemory.sanitize("ابعت الرمز 123456", raw);
        check("sanitize drops coord+swipe", clean.size() == 2);
        check("sanitize placeholders typed code",
                SkillMemory.TEXT_PLACEHOLDER.equals(clean.get(0).text));

        // --- Parser fixes ---
        CommandParser.Parsed typed =
                CommandParser.parse("لو سمحت اكتب مرحبا كيفك");
        check("type raw arg skips filler+verb",
                typed.type == CommandParser.Type.TYPE
                        && "مرحبا كيفك".equals(typed.rawArg));
        CommandParser.Parsed want =
                CommandParser.parse("ودي افتح الواتس");
        check("widdi + verb is open not send",
                want.type == CommandParser.Type.OPEN_APP);
        CommandParser.Parsed send =
                CommandParser.parse("ابعت الرسالة");
        check("send still send", send.type == CommandParser.Type.SEND);

        // --- Voice errors: reason + next step ---
        for (int code = 1; code <= 13; code++) {
            String msg = VoiceErrors.message(code);
            check("voice error " + code + " has next step",
                    msg.contains("اكتب") || msg.contains("جرّب")
                            || msg.contains("فعّله") || msg.contains("تنزيل"));
        }
        check("stop word بكفي حكي", VoiceErrors.isStopWord("بكفي حكي"));
        check("not stop word خلصت المهمة",
                !VoiceErrors.isStopWord("خلصت المهمة"));

        // --- Voice settings: stale voice id resets ---
        VoiceEngine.Settings vs = VoiceEngine.Settings.fromJson(
                "{\"voiceId\":\"no-such-voice\",\"speed\":9}");
        check("stale voice resets to arabic",
                VoiceEngine.VOICES[0].id.equals(vs.voiceId));
        check("speed clamped", vs.speed == 2.0);

        // --- Provider parsing ---
        check("waitText zero", ProviderRouter.waitText(0).contains("هلق"));
        String listContent = "{\"choices\":[{\"message\":{\"content\":"
                + "[{\"type\":\"text\",\"text\":\"مرحبا\"}]}}]}";
        try {
            check("extractContent parts list",
                    "مرحبا".equals(OpenAiClient.extractContent(
                            listContent, ProviderRouter.KILO)));
        } catch (Exception e) {
            check("extractContent parts list", false);
        }
        String suffix = OpenAiClient.errorDetailSuffix(
                "{\"error\":{\"code\":\"PROMOTION_MODEL_LIMIT_REACHED\","
                        + "\"message\":\"limit\"}}");
        check("error detail surfaced",
                suffix.contains("PROMOTION_MODEL_LIMIT_REACHED"));
        check("gemini model id valid",
                GeminiClient.isValidModelId("gemini-2.5-flash"));
        check("gemini model id path rejected",
                !GeminiClient.isValidModelId("../models/x"));
        check("gemini model id space rejected",
                !GeminiClient.isValidModelId("gemini flash"));

        System.out.println("\nV10CoreTest: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

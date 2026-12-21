package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Desktop-JVM tests for v4: multi-step plan parsing, learned-skills
 * memory (similarity, matching, sanitising, serialisation round-trip),
 * voice error messages/language fallback/stop words, and screenshot
 * necessity heuristic.
 *
 * Run:  javac -encoding UTF-8 -d /tmp/at \
 *         src/com/teuji/mzou7agent/Json.java \
 *         src/com/teuji/mzou7agent/CommandParser.java \
 *         src/com/teuji/mzou7agent/AgentProtocol.java \
 *         src/com/teuji/mzou7agent/ScreenDigest.java \
 *         src/com/teuji/mzou7agent/SkillMemory.java \
 *         src/com/teuji/mzou7agent/VoiceErrors.java \
 *         test/V4Test.java
 *       java -cp /tmp/at com.teuji.mzou7agent.V4Test
 */
public class V4Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // --- Multi-step plan parsing ---
        AgentProtocol.Plan plan = AgentProtocol.parsePlan(
                "{\"thought\":\"بفتح الواتس وبدوّر على أحمد\",\"actions\":["
                        + "{\"action\":\"open_app\",\"package\":\"com.whatsapp\"},"
                        + "{\"action\":\"tap_text\",\"text\":\"بحث\"},"
                        + "{\"action\":\"type_text\",\"text\":\"أحمد\"},"
                        + "{\"action\":\"tap_text\",\"text\":\"أحمد\"}]}");
        check("plan 4 actions", plan != null && plan.actions.size() == 4
                && "open_app".equals(plan.actions.get(0).type)
                && plan.thought.contains("واتس"));

        AgentProtocol.Plan capped = AgentProtocol.parsePlan(
                "{\"thought\":\"x\",\"actions\":["
                        + "{\"action\":\"scroll\",\"direction\":\"down\"},"
                        + "{\"action\":\"scroll\",\"direction\":\"down\"},"
                        + "{\"action\":\"scroll\",\"direction\":\"down\"},"
                        + "{\"action\":\"scroll\",\"direction\":\"down\"},"
                        + "{\"action\":\"scroll\",\"direction\":\"down\"},"
                        + "{\"action\":\"scroll\",\"direction\":\"down\"},"
                        + "{\"action\":\"done\",\"summary\":\"خلصت\"}]}");
        check("plan capped at 5", capped != null
                && capped.actions.size() == 5);

        AgentProtocol.Plan single = AgentProtocol.parsePlan(
                "{\"thought\":\"برجع\",\"action\":\"back\"}");
        check("v3 single action still parses", single != null
                && single.actions.size() == 1
                && "back".equals(single.actions.get(0).type));

        AgentProtocol.Plan mixed = AgentProtocol.parsePlan(
                "تمام: {\"thought\":\"x\",\"actions\":["
                        + "{\"action\":\"tap_text\"},"
                        + "{\"action\":\"home\"}]}");
        check("invalid plan actions dropped", mixed != null
                && mixed.actions.size() == 1
                && "home".equals(mixed.actions.get(0).type));
        check("garbage plan -> null",
                AgentProtocol.parsePlan("ما بعرف") == null);

        // --- Skill similarity / matching ---
        check("similarity exact",
                SkillMemory.similarity("افتح الواتس وابعت لأحمد إني جاي",
                        "افتح الواتس وابعت لاحمد اني جاي") > 0.95);
        double near = SkillMemory.similarity(
                "افتح الواتس وابعت لأحمد إني رح أتأخر",
                "افتحلي الواتس وابعت لأحمد إني تأخرت");
        check("similarity near task strong-ish", near >= 0.55);
        check("similarity unrelated low",
                SkillMemory.similarity("افتح الواتس وابعت لأحمد",
                        "حط منبه بكرة الساعة سبعة") < 0.45);

        SkillMemory.Data data = new SkillMemory.Data();
        SkillMemory.Skill skill = new SkillMemory.Skill();
        skill.id = "1";
        skill.task = "افتح الواتس وابعت لأحمد إني جاي";
        skill.pkg = "com.whatsapp";
        AgentProtocol.Action open = new AgentProtocol.Action();
        open.type = "open_app";
        open.pkg = "com.whatsapp";
        skill.actions.add(open);
        data.skills.add(skill);
        SkillMemory.Match strong = SkillMemory.bestMatch(data,
                "افتح الواتس وابعت لأحمد إني جاي", "");
        check("strong skill match", strong != null
                && strong.score >= SkillMemory.STRONG_MATCH);
        check("unrelated task no match", SkillMemory.bestMatch(data,
                "شغّل أغاني هادية باليوتيوب", "") == null);

        // --- Sanitising: typed text only from user's own words ---
        List<AgentProtocol.Action> raw = new ArrayList<AgentProtocol.Action>();
        AgentProtocol.Action type1 = new AgentProtocol.Action();
        type1.type = "type_text";
        type1.text = "إني جاي";
        raw.add(type1);
        AgentProtocol.Action type2 = new AgentProtocol.Action();
        type2.type = "type_text";
        type2.text = "رسالة سرية مولدة من النموذج ما قالها المستخدم";
        raw.add(type2);
        AgentProtocol.Action wait = new AgentProtocol.Action();
        wait.type = "wait";
        raw.add(wait);
        List<AgentProtocol.Action> clean = SkillMemory.sanitize(
                "ابعت لأحمد إني جاي", raw);
        check("sanitize drops wait", clean.size() == 2);
        check("sanitize keeps user text",
                "إني جاي".equals(clean.get(0).text));
        check("sanitize placeholders invented text",
                SkillMemory.TEXT_PLACEHOLDER.equals(clean.get(1).text));
        check("trivial scroll not learned", SkillMemory.isTrivial(
                Arrays.asList(scrollAction())));
        check("open app is learnable", !SkillMemory.isTrivial(
                Arrays.asList(open)));

        // --- Serialisation round-trip ---
        data.localTasks = 7;
        data.apiTasks = 3;
        data.aliases.put("الواتس", "com.whatsapp");
        skill.success = 4;
        skill.fail = 1;
        AgentProtocol.Action tap = new AgentProtocol.Action();
        tap.type = "tap_text";
        tap.text = "إرسال";
        tap.needsConfirmation = true;
        skill.actions.add(tap);
        String json = SkillMemory.serialize(data);
        SkillMemory.Data back = SkillMemory.deserialize(json);
        check("round-trip counters", back.localTasks == 7
                && back.apiTasks == 3);
        check("round-trip skill", back.skills.size() == 1
                && back.skills.get(0).success == 4
                && back.skills.get(0).actions.size() == 2
                && back.skills.get(0).actions.get(1).needsConfirmation);
        check("round-trip alias",
                "com.whatsapp".equals(
                        SkillMemory.aliasPackage(back, "واتس")));
        check("describe actions", SkillMemory.describeActions(skill)
                .contains("إرسال"));

        // --- Voice errors: precise, mic blamed only for permission ---
        check("permission error mentions permission",
                VoiceErrors.message(9).contains("إذن الميكروفون"));
        check("language error not mic",
                VoiceErrors.message(12).contains("لغة")
                        && !VoiceErrors.message(12).contains("إذن الميكروفون"));
        check("no-match error precise",
                VoiceErrors.message(7).contains("ما فهمت"));
        check("busy error precise",
                VoiceErrors.message(8).contains("مشغولة"));
        check("network error precise",
                VoiceErrors.message(2).contains("إنترنت"));
        check("language error detection",
                VoiceErrors.isLanguageError(12)
                        && VoiceErrors.isLanguageError(13)
                        && !VoiceErrors.isLanguageError(7));
        check("language chain fallback",
                "ar".equals(VoiceErrors.nextLanguage("ar-JO", "en-US"))
                        && "en-US".equals(
                                VoiceErrors.nextLanguage("ar", "en-US"))
                        && VoiceErrors.nextLanguage("en-US", "en-US") == null);
        check("stop words", VoiceErrors.isStopWord("وقف")
                && VoiceErrors.isStopWord("خلص بكفي")
                && VoiceErrors.isStopWord("افتح الواتس") == false);

        // --- Screenshot necessity heuristic ---
        List<ScreenDigest.Element> rich = new ArrayList<ScreenDigest.Element>();
        for (int i = 0; i < 15; i++) {
            ScreenDigest.Element e = new ScreenDigest.Element();
            e.text = "عنصر " + i;
            e.clickable = true;
            rich.add(e);
        }
        check("rich tree: no screenshot",
                !ScreenDigest.needsScreenshot(rich));
        List<ScreenDigest.Element> icons =
                new ArrayList<ScreenDigest.Element>();
        for (int i = 0; i < 12; i++) {
            ScreenDigest.Element e = new ScreenDigest.Element();
            e.clickable = true;
            icons.add(e);
        }
        check("icon-only screen: screenshot",
                ScreenDigest.needsScreenshot(icons));
        check("empty screen: screenshot",
                ScreenDigest.needsScreenshot(
                        new ArrayList<ScreenDigest.Element>()));

        System.out.println("\n" + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    private static AgentProtocol.Action scrollAction() {
        AgentProtocol.Action a = new AgentProtocol.Action();
        a.type = "scroll";
        a.direction = "down";
        return a;
    }
}

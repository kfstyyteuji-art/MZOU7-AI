package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Desktop-JVM tests for the v3 general-agent protocol layer:
 * model-reply JSON parsing, sensitive-action detection, Flash model
 * auto-selection, screen-digest serialisation (passwords excluded),
 * and stuck-loop detection.
 *
 * Run:  javac -encoding UTF-8 -d /tmp/at \
 *         src/com/teuji/mzou7agent/Json.java \
 *         src/com/teuji/mzou7agent/CommandParser.java \
 *         src/com/teuji/mzou7agent/AgentProtocol.java \
 *         src/com/teuji/mzou7agent/ScreenDigest.java \
 *         test/AgentTest.java
 *       java -cp /tmp/at com.teuji.mzou7agent.AgentTest
 */
public class AgentTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // --- Clean JSON action ---
        AgentProtocol.Action a = AgentProtocol.parseAction(
                "{\"thought\":\"بفتح الواتساب\",\"action\":\"open_app\","
                        + "\"package\":\"com.whatsapp\",\"needs_confirmation\":false}");
        check("clean open_app", a != null && a.isValid()
                && "com.whatsapp".equals(a.pkg)
                && a.thought.contains("واتساب"));

        // --- JSON wrapped in prose / code fence ---
        AgentProtocol.Action b = AgentProtocol.parseAction(
                "تمام، الخطوة التالية:\n```json\n"
                        + "{\"thought\":\"بضغط بحث\",\"action\":\"tap_text\","
                        + "\"text\":\"بحث\"}\n```\nخلص");
        check("wrapped tap_text", b != null && b.isValid()
                && "بحث".equals(b.text));

        // --- Braces inside strings must not break extraction ---
        AgentProtocol.Action c = AgentProtocol.parseAction(
                "x {\"thought\":\"بكتب {مرحبا}\",\"action\":\"type_text\","
                        + "\"text\":\"مرحبا {يا} أحمد\"} y");
        check("braces in strings", c != null && c.isValid()
                && c.text.contains("{يا}"));

        // --- Coordinates as 0-1 fractions are scaled to percent ---
        AgentProtocol.Action d = AgentProtocol.parseAction(
                "{\"action\":\"tap_xy\",\"x\":0.5,\"y\":0.25}");
        check("fraction coords scaled", d != null && d.isValid()
                && Math.round(d.x) == 50 && Math.round(d.y) == 25);

        // --- Missing/invalid actions rejected ---
        check("no json -> null",
                AgentProtocol.parseAction("ما بعرف") == null);
        AgentProtocol.Action e = AgentProtocol.parseAction(
                "{\"action\":\"tap_text\"}");
        check("tap_text without text invalid", e != null && !e.isValid());
        AgentProtocol.Action f = AgentProtocol.parseAction(
                "{\"thought\":\"خلصت\",\"action\":\"done\","
                        + "\"summary\":\"بعتت الرسالة\"}");
        check("done valid", f != null && f.isValid()
                && f.summary.contains("رسالة"));

        // --- Sensitive actions always confirm ---
        check("send needs confirm", AgentProtocol.isSensitive(
                AgentProtocol.parseAction(
                        "{\"action\":\"tap_text\",\"text\":\"إرسال\"}")));
        check("delete needs confirm", AgentProtocol.isSensitive(
                AgentProtocol.parseAction(
                        "{\"action\":\"tap_text\",\"text\":\"Delete\"}")));
        check("model flag honoured", AgentProtocol.isSensitive(
                AgentProtocol.parseAction(
                        "{\"action\":\"tap_xy\",\"x\":90,\"y\":90,"
                                + "\"needs_confirmation\":true}")));
        check("plain tap not sensitive", !AgentProtocol.isSensitive(
                AgentProtocol.parseAction(
                        "{\"action\":\"tap_text\",\"text\":\"الرسائل\"}")));

        // --- Flash model auto-selection ---
        List<String> names = Arrays.asList(
                "models/gemini-2.5-flash",
                "models/gemini-3.8-flash",
                "models/gemini-3.8-flash-lite",
                "models/gemini-3.1-flash-image",
                "models/gemini-3.9-flash-preview",
                "models/text-embedding-004",
                "models/gemini-3.8-pro");
        List<List<String>> methods = new ArrayList<List<String>>();
        for (int i = 0; i < names.size(); i++) {
            methods.add(Arrays.asList("generateContent", "countTokens"));
        }
        check("picks fastest flash (lite, v4 speed)",
                "gemini-3.8-flash-lite".equals(
                        AgentProtocol.pickFastModel(names, methods)));
        check("old flash loses to newer flash",
                "gemini-3.8-flash".equals(AgentProtocol.pickFastModel(
                        Arrays.asList("models/gemini-2.5-flash-lite",
                                "models/gemini-3.8-flash"),
                        Arrays.asList(
                                Arrays.asList("generateContent"),
                                Arrays.asList("generateContent")))));

        List<List<String>> noGen = new ArrayList<List<String>>();
        for (int i = 0; i < names.size(); i++) {
            noGen.add(Arrays.asList("embedContent"));
        }
        check("no generateContent -> null",
                AgentProtocol.pickFlashModel(names, noGen) == null);

        // --- Screen digest: passwords excluded, cap respected ---
        List<ScreenDigest.Element> elements =
                new ArrayList<ScreenDigest.Element>();
        ScreenDigest.Element search = new ScreenDigest.Element();
        search.text = "بحث";
        search.className = "android.widget.EditText";
        search.editable = true;
        search.clickable = true;
        search.centerX = 540;
        search.centerY = 240;
        elements.add(search);
        ScreenDigest.Element password = new ScreenDigest.Element();
        password.password = true;
        password.text = "SECRET123";
        password.editable = true;
        password.centerX = 540;
        password.centerY = 600;
        elements.add(password);
        for (int i = 0; i < 200; i++) {
            ScreenDigest.Element el = new ScreenDigest.Element();
            el.text = "عنصر " + i;
            el.className = "android.widget.TextView";
            el.centerX = 100;
            el.centerY = 100 + i;
            elements.add(el);
        }
        String digest = ScreenDigest.serialize(
                "com.whatsapp", elements, 1080, 2400);
        check("digest has package", digest.contains("com.whatsapp"));
        check("digest has search field", digest.contains("بحث")
                && digest.contains("[حقل"));
        check("digest never leaks password", !digest.contains("SECRET123"));
        check("digest warns about password field",
                digest.contains("كلمة مرور"));
        long lines = digest.lines().filter(l -> l.startsWith("- ")).count();
        check("digest capped at 60 elements (v4)",
                lines <= ScreenDigest.MAX_ELEMENTS);

        // --- Captcha detection ---
        ScreenDigest.Element captcha = new ScreenDigest.Element();
        captcha.text = "أنا لست روبوت";
        check("captcha detected", ScreenDigest.hasCaptcha(
                Arrays.asList(captcha)));
        check("no captcha false positive", !ScreenDigest.hasCaptcha(
                Arrays.asList(search)));

        // --- Stuck-loop detection ---
        AgentProtocol.LoopGuard guard = new AgentProtocol.LoopGuard();
        check("loop 1st", guard.record("tap|بحث", "abc") == 1);
        check("loop 2nd same screen", guard.record("tap|بحث", "abc") == 2);
        check("loop 3rd same screen", guard.record("tap|بحث", "abc") == 3);
        check("screen changed resets", guard.record("tap|بحث", "xyz") == 1);
        check("different action resets",
                guard.record("scroll|down", "xyz") == 1);

        // --- JSON round-trip helpers ---
        String quoted = Json.quote("قال \"مرحبا\"\nوسطر");
        Object parsed = Json.parse(quoted);
        check("json quote round-trip",
                "قال \"مرحبا\"\nوسطر".equals(parsed));

        System.out.println("\n" + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Desktop-JVM tests for the v7 phone-tools module: tool catalog
 * integrity, installed status, compatibility verdicts, notification
 * sanitising/encoding/trimming, and PhoneTools pure helpers.
 *
 * PhoneTools and NotificationReaderService reference Android classes,
 * so android.jar is needed on the compile AND run classpath (their
 * pure static helpers never call Android APIs; the stub jar only
 * satisfies class loading).
 *
 * Run:  ANDROID_JAR=~/workspace/tools/android-sdk/platforms/android-34/android.jar
 *       javac -encoding UTF-8 -cp "$ANDROID_JAR" -d /tmp/at \
 *         src/com/teuji/mzou7agent/ToolCatalog.java \
 *         src/com/teuji/mzou7agent/PhoneTools.java \
 *         src/com/teuji/mzou7agent/NotificationReaderService.java \
 *         test/V7PhoneTest.java
 *       java -cp "/tmp/at:$ANDROID_JAR" com.teuji.mzou7agent.V7PhoneTest
 */
public class V7PhoneTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        catalogTests();
        compatTests();
        notificationTests();
        phonePureTests();
        System.out.println("----");
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    // =====================================================================
    private static void catalogTests() {
        check("catalog has 35 tools", ToolCatalog.ALL.size() == 35);

        String[] expected = {"termux", "acode", "godot", "unity", "blender",
                "github", "figma", "replit", "base44", "lovable", "bolt",
                "v0", "flutterflow", "roblox", "minecraft", "shizuku"};
        boolean allPresent = true;
        for (String id : expected) {
            if (ToolCatalog.byId(id) == null) allPresent = false;
        }
        check("all expected tools present", allPresent);

        Set<String> ids = new HashSet<>();
        boolean unique = true, urlsOk = true, fieldsOk = true;
        for (ToolCatalog.Tool t : ToolCatalog.ALL) {
            if (!ids.add(t.id)) unique = false;
            if (!t.officialUrl.startsWith("https://")) urlsOk = false;
            if (t.name.isEmpty() || t.whatItDoes.isEmpty()
                    || t.category.isEmpty() || t.compatNote.isEmpty()) {
                fieldsOk = false;
            }
            // Installable tools must name an official package; pure
            // cloud/desktop tools must not pretend to have one.
            if (t.platform == ToolCatalog.PLATFORM_ANDROID
                    && t.androidPackage == null) fieldsOk = false;
            if (t.platform == ToolCatalog.PLATFORM_CLOUD
                    && t.androidPackage != null) fieldsOk = false;
        }
        check("ids unique", unique);
        check("all official urls are https", urlsOk);
        check("all fields filled, platform/package consistent", fieldsOk);

        check("unity is desktop-only, no fake package",
                ToolCatalog.byId("unity").platform
                        == ToolCatalog.PLATFORM_DESKTOP
                        && ToolCatalog.byId("unity").androidPackage == null);
        check("blender is desktop-only",
                ToolCatalog.byId("blender").platform
                        == ToolCatalog.PLATFORM_DESKTOP);
        check("godot package is official editor v4",
                "org.godotengine.editor.v4".equals(
                        ToolCatalog.byId("godot").androidPackage));
        check("shizuku package is official",
                "moe.shizuku.privileged.api".equals(
                        ToolCatalog.byId("shizuku").androidPackage));
        check("v0 url is v0.app",
                "https://v0.app".equals(ToolCatalog.byId("v0").officialUrl));

        check("categories non-empty", ToolCatalog.categories().size() >= 4);
        check("byCategory games has godot+unity+roblox+minecraft",
                ToolCatalog.byCategory("صناعة ألعاب").size() == 4);
        check("search 'termux' finds termux",
                ToolCatalog.search("termux").size() == 1);
        check("search Arabic finds tools",
                !ToolCatalog.search("ألعاب").isEmpty());
        check("search empty returns empty",
                ToolCatalog.search("  ").isEmpty());

        // Installed status
        Set<String> installed = new HashSet<>(Arrays.asList(
                "com.termux", "com.foxdebug.acode", "com.roblox.client"));
        check("termux installed detected",
                ToolCatalog.isInstalled(ToolCatalog.byId("termux"), installed));
        check("acode alt package detected",
                ToolCatalog.isInstalled(ToolCatalog.byId("acode"), installed));
        check("godot not installed",
                !ToolCatalog.isInstalled(ToolCatalog.byId("godot"), installed));
        check("cloud tool never 'installed'",
                !ToolCatalog.isInstalled(ToolCatalog.byId("bolt"), installed));
        check("null set safe",
                !ToolCatalog.isInstalled(ToolCatalog.byId("termux"), null));
        check("status arabic installed",
                ToolCatalog.statusArabic(ToolCatalog.byId("termux"), installed)
                        .contains("مثبت"));
        check("status arabic cloud",
                ToolCatalog.statusArabic(ToolCatalog.byId("bolt"), installed)
                        .contains("سحابي"));
        check("status arabic desktop",
                ToolCatalog.statusArabic(ToolCatalog.byId("unity"), installed)
                        .contains("كمبيوتر"));
    }

    // =====================================================================
    private static void compatTests() {
        long gb = 1024L * 1024 * 1024;
        String[] arm64 = {"arm64-v8a", "armeabi-v7a"};

        ToolCatalog.CompatResult ok = ToolCatalog.checkCompat(
                33, arm64, 10 * gb, 26, new String[]{"arm64-v8a"}, gb);
        check("compat ok case", ok.ok && ok.arabic.contains("متوافق"));

        ToolCatalog.CompatResult oldSdk = ToolCatalog.checkCompat(
                25, arm64, 10 * gb, 26, null, 0);
        check("compat blocks old android", !oldSdk.ok
                && oldSdk.arabic.contains("API 26"));

        ToolCatalog.CompatResult abi = ToolCatalog.checkCompat(
                33, new String[]{"x86_64"}, 10 * gb, 26,
                new String[]{"arm64-v8a"}, 0);
        check("compat blocks abi mismatch", !abi.ok);

        check("arm64 device runs 32-bit build",
                ToolCatalog.abiMatches(new String[]{"arm64-v8a"},
                        new String[]{"armeabi-v7a"}));
        check("x86_64 device runs x86 build",
                ToolCatalog.abiMatches(new String[]{"x86_64"},
                        new String[]{"x86"}));
        check("arm device does not run x86 build",
                !ToolCatalog.abiMatches(arm64, new String[]{"x86_64"}));

        ToolCatalog.CompatResult storage = ToolCatalog.checkCompat(
                33, arm64, 100L * 1024 * 1024, 26, null, 2 * gb);
        check("compat blocks low storage", !storage.ok
                && storage.arabic.contains("المساحة"));

        ToolCatalog.CompatResult unknown = ToolCatalog.checkCompat(
                33, null, -1, 0, new String[]{"arm64-v8a"}, gb);
        check("unknowns are notes, not blockers", unknown.ok
                && unknown.arabic.contains("ملاحظة"));

        // Tool-level verdicts on a typical phone (API 33, arm64, 5GB free)
        check("godot compat on arm64 phone",
                ToolCatalog.compatForTool(ToolCatalog.byId("godot"),
                        33, arm64, 5 * gb).ok);
        check("minecraft blocked when storage tiny",
                !ToolCatalog.compatForTool(ToolCatalog.byId("minecraft"),
                        33, arm64, 200L * 1024 * 1024).ok);
        ToolCatalog.CompatResult cloud = ToolCatalog.compatForTool(
                ToolCatalog.byId("bolt"), 26, arm64, 0);
        check("cloud tool ok without storage", cloud.ok
                && cloud.arabic.contains("سحابية"));
        ToolCatalog.CompatResult desktop = ToolCatalog.compatForTool(
                ToolCatalog.byId("blender"), 33, arm64, 50 * gb);
        check("desktop tool honestly not ok", !desktop.ok
                && desktop.arabic.contains("لا تعمل على الهاتف"));
        check("null tool safe",
                !ToolCatalog.compatForTool(null, 33, arm64, gb).ok);
    }

    // =====================================================================
    private static void notificationTests() {
        check("sanitize strips control chars and collapses space",
                "a b c".equals(NotificationReaderService.sanitize(
                        "  a\n\t b\r\n  c  ", 100)));
        check("sanitize null -> empty",
                "".equals(NotificationReaderService.sanitize(null, 100)));
        String longText = NotificationReaderService.sanitize(
                repeat("x", 1000), NotificationReaderService.MAX_TEXT_CHARS);
        check("sanitize caps length",
                longText.length() <= NotificationReaderService.MAX_TEXT_CHARS);
        check("sanitize keeps Arabic",
                "مرحباً بالعالم".equals(NotificationReaderService.sanitize(
                        "مرحباً   بالعالم", 100)));

        // Encode/decode round trip, incl. Arabic and empty fields
        List<NotificationReaderService.Entry> entries = new ArrayList<>();
        entries.add(new NotificationReaderService.Entry(
                "com.whatsapp", "واتساب", "أحمد", "وصلت؟", 1_700_000_000_000L));
        entries.add(new NotificationReaderService.Entry(
                "com.example", "", "", "نص فقط", 1_700_000_100_000L));
        List<NotificationReaderService.Entry> back =
                NotificationReaderService.decode(
                        NotificationReaderService.encode(entries));
        check("encode/decode round trip size", back.size() == 2);
        check("encode/decode round trip fields",
                back.get(0).pkg.equals("com.whatsapp")
                        && back.get(0).appLabel.equals("واتساب")
                        && back.get(0).title.equals("أحمد")
                        && back.get(0).text.equals("وصلت؟")
                        && back.get(0).timeMs == 1_700_000_000_000L
                        && back.get(1).title.isEmpty());
        check("decode empty -> empty",
                NotificationReaderService.decode("").isEmpty()
                        && NotificationReaderService.decode(null).isEmpty());
        check("decode skips corrupt lines",
                NotificationReaderService.decode(
                        "garbage\nnotanumber\ta\tb\tc\td\n"
                        + NotificationReaderService.encode(entries)).size() == 2);
        check("encode strips tabs/newlines from fields",
                NotificationReaderService.decode(NotificationReaderService.encode(
                        Arrays.asList(new NotificationReaderService.Entry(
                                "p", "l", "a\tb", "c\nd", 5L))))
                        .get(0).title.equals("a b"));

        // Dedup
        NotificationReaderService.Entry e1 =
                new NotificationReaderService.Entry(
                        "com.a", "A", "t", "x", 100_000L);
        check("duplicate within window detected",
                NotificationReaderService.isDuplicate(
                        Arrays.asList(e1),
                        new NotificationReaderService.Entry(
                                "com.a", "A", "t", "x", 130_000L)));
        check("same text after window is not duplicate",
                !NotificationReaderService.isDuplicate(
                        Arrays.asList(e1),
                        new NotificationReaderService.Entry(
                                "com.a", "A", "t", "x", 500_000L)));
        check("different app is not duplicate",
                !NotificationReaderService.isDuplicate(
                        Arrays.asList(e1),
                        new NotificationReaderService.Entry(
                                "com.b", "B", "t", "x", 100_000L)));

        // Cap + prune
        List<NotificationReaderService.Entry> many = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            many.add(new NotificationReaderService.Entry(
                    "com.a", "A", "t" + i, "x", 1_000_000L + i));
        }
        List<NotificationReaderService.Entry> trimmed =
                NotificationReaderService.trimToCap(many);
        check("trim keeps cap", trimmed.size()
                == NotificationReaderService.MAX_ENTRIES);
        check("trim keeps newest",
                trimmed.get(trimmed.size() - 1).title.equals("t79")
                        && trimmed.get(0).title.equals("t30"));

        long now = 1_700_000_000_000L;
        List<NotificationReaderService.Entry> aged = Arrays.asList(
                new NotificationReaderService.Entry("p", "l", "old", "x",
                        now - NotificationReaderService.MAX_AGE_MS - 1),
                new NotificationReaderService.Entry("p", "l", "new", "x",
                        now - 1000));
        List<NotificationReaderService.Entry> pruned =
                NotificationReaderService.pruneOld(aged, now);
        check("prune drops older than max age",
                pruned.size() == 1 && pruned.get(0).title.equals("new"));

        check("privacy text mentions local-only",
                NotificationReaderService.PRIVACY_TEXT_ARABIC.contains("هاتفك فقط")
                        && NotificationReaderService.PRIVACY_TEXT_ARABIC
                                .contains("اختيارية"));
    }

    // =====================================================================
    private static void phonePureTests() {
        check("formatBytes GB",
                "1.5GB".equals(PhoneTools.formatBytes(1536L * 1024 * 1024)));
        check("formatBytes MB",
                "512MB".equals(PhoneTools.formatBytes(512L * 1024 * 1024)));
        check("formatBytes KB",
                "2KB".equals(PhoneTools.formatBytes(2048)));
        check("formatBytes unknown",
                "غير معروف".equals(PhoneTools.formatBytes(-1)));

        check("https url safe", PhoneTools.isSafeWebUrl("https://example.com"));
        check("http url refused (https only, v10)", !PhoneTools.isSafeWebUrl(" http://example.com "));
        check("javascript url refused",
                !PhoneTools.isSafeWebUrl("javascript:alert(1)"));
        check("file url refused", !PhoneTools.isSafeWebUrl("file:///etc/passwd"));
        check("intent url refused",
                !PhoneTools.isSafeWebUrl("intent://scan#Intent;scheme=zxing;end"));
        check("null url refused", !PhoneTools.isSafeWebUrl(null));

        check("phone sanitise intl",
                "+962790000000".equals(
                        PhoneTools.sanitizePhoneNumber("+962 79-000 0000")));
        check("phone sanitise brackets",
                "0790000000".equals(
                        PhoneTools.sanitizePhoneNumber("(079) 000.0000")));
        check("phone sanitise null",
                "".equals(PhoneTools.sanitizePhoneNumber(null)));
        check("phone sanitise drops inner plus",
                "123".equals(PhoneTools.sanitizePhoneNumber("1+2+3")));

        check("settings keys cover required screens",
                PhoneTools.settingsKeyList().containsAll(Arrays.asList(
                        "wifi", "bluetooth", "battery", "apps",
                        "accessibility", "notifications", "storage")));
        check("settings labels Arabic",
                PhoneTools.settingsLabelArabic("wifi").contains("واي فاي"));

        check("shizuku steps honest about reboot",
                PhoneTools.SHIZUKU_STEPS_ARABIC.contains("إعادة تشغيل")
                        && PhoneTools.SHIZUKU_STEPS_ARABIC
                                .contains("moe.shizuku.privileged.api"));
        check("force-stop explanation honest",
                PhoneTools.forceStopExplanationArabic("com.example")
                        .contains("غير متاح")
                        && PhoneTools.forceStopExplanationArabic("com.example")
                                .contains("معلومات التطبيق"));
        check("install permission explanation present",
                PhoneTools.INSTALL_PERMISSION_EXPLANATION_ARABIC
                        .contains("مصادر غير معروفة"));
    }

    private static String repeat(String s, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(s);
        return sb.toString();
    }
}

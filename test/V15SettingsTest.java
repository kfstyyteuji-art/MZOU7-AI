package com.teuji.mzou7agent;

/**
 * v15 platform settings: pure logic of PlatformSettings.Pure
 * (language, names, custom prompt + system-prompt assembly,
 * gesture defaults/validity, launch defaults, performance/mascot
 * clamps, provider normalisation, email label guard).
 *
 * Runs on a desktop JVM: no Android method is invoked. Compile the
 * app sources against android.jar (as build.sh does) plus this
 * file, then run with android.jar on the classpath:
 *   java -cp <classes>:<android.jar> \
 *       com.teuji.mzou7agent.V15SettingsTest
 */
public class V15SettingsTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static void eq(String name, Object want, Object got) {
        boolean ok = want == null ? got == null : want.equals(got);
        if (!ok) {
            System.out.println("  want=<" + want + "> got=<" + got
                    + ">");
        }
        check(name, ok);
    }

    public static void main(String[] args) {
        // ---- language ----
        eq("lang ar", "ar",
                PlatformSettings.Pure.normalizeLanguage("ar"));
        eq("lang en", "en",
                PlatformSettings.Pure.normalizeLanguage("EN"));
        eq("lang en-US -> en", "en",
                PlatformSettings.Pure.normalizeLanguage("en-US"));
        eq("lang null -> ar", "ar",
                PlatformSettings.Pure.normalizeLanguage(null));
        eq("lang junk -> ar", "ar",
                PlatformSettings.Pure.normalizeLanguage("fr"));
        check("rtl ar", PlatformSettings.Pure.isRtl("ar"));
        check("ltr en", !PlatformSettings.Pure.isRtl("en"));

        // ---- user call name ----
        eq("call name trim/collapse", "أبو السبعة",
                PlatformSettings.Pure
                        .sanitizeUserCallName("  أبو   السبعة "));
        eq("call name null", "",
                PlatformSettings.Pure.sanitizeUserCallName(null));
        String longName = PlatformSettings.Pure.sanitizeUserCallName(
                "123456789012345678901234567890123456789012345");
        check("call name capped at 40", longName.length() <= 40);

        // ---- custom prompt ----
        eq("prompt trim", "رد باختصار",
                PlatformSettings.Pure
                        .sanitizeCustomPrompt("  رد باختصار  "));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 3000; i++) big.append('x');
        check("prompt capped at 2000",
                PlatformSettings.Pure.sanitizeCustomPrompt(
                        big.toString()).length() == 2000);

        // ---- system prompt assembly ----
        String full = PlatformSettings.Pure.buildSystemPrompt(
                "شخصيتك اسمها «سبعة». احكي بلهجة شامية.",
                "سبعة", "أبو السبعة", "رد دائماً باختصار", "ar");
        check("prompt keeps persona",
                full.contains("شخصيتك اسمها «سبعة»"));
        check("prompt ar language line",
                full.contains("ردّ بالعربية"));
        check("prompt call name", full.contains("«أبو السبعة»"));
        check("prompt custom fenced",
                full.contains("تعليمات المستخدم المخصصة")
                        && full.contains("رد دائماً باختصار")
                        && full.contains("ما لم تتعارض مع الصدق"));
        check("prompt order persona<custom",
                full.indexOf("شخصيتك")
                        < full.indexOf("تعليمات المستخدم"));

        String enPrompt = PlatformSettings.Pure.buildSystemPrompt(
                "You are Seven.", "Seven", "", "", "en");
        check("prompt en language line",
                enPrompt.contains("Reply in English"));
        check("prompt no custom block when empty",
                !enPrompt.contains("تعليمات المستخدم المخصصة"));
        check("prompt no call-name line when empty",
                !enPrompt.contains("نادِ المستخدم"));

        String bare = PlatformSettings.Pure.buildSystemPrompt(
                "", "سبعة", null, null, null);
        check("prompt synthesises persona from name",
                bare.contains("شخصيتك اسمها «سبعة»")
                        && bare.contains("ردّ بالعربية"));
        String empty = PlatformSettings.Pure.buildSystemPrompt(
                null, null, null, null, "en");
        check("prompt never empty", empty.length() > 0);

        // ---- email label guard ----
        eq("email ok lowercased", "teuji@example.com",
                PlatformSettings.Pure
                        .sanitizeEmail(" Teuji@Example.COM "));
        eq("email no at", "",
                PlatformSettings.Pure.sanitizeEmail("teuji.example"));
        eq("email no dot in domain", "",
                PlatformSettings.Pure.sanitizeEmail("a@localhost"));
        eq("email double at", "",
                PlatformSettings.Pure.sanitizeEmail("a@@b.com"));
        eq("email spaces", "",
                PlatformSettings.Pure.sanitizeEmail("a b@c.com"));
        eq("email null", "",
                PlatformSettings.Pure.sanitizeEmail(null));

        // ---- gesture defaults match current bubble behaviour ----
        eq("tap default panel", "panel",
                PlatformSettings.Pure.defaultGestureAction("tap"));
        eq("double default voice", "voice",
                PlatformSettings.Pure
                        .defaultGestureAction("double_tap"));
        eq("long default quick menu", "quick_menu",
                PlatformSettings.Pure
                        .defaultGestureAction("long_press"));
        eq("drag default move", "move",
                PlatformSettings.Pure.defaultGestureAction("drag"));
        eq("fling default snap", "snap_edge",
                PlatformSettings.Pure.defaultGestureAction("fling"));
        eq("unknown gesture -> tap default", "panel",
                PlatformSettings.Pure.defaultGestureAction("pinch"));

        // ---- gesture validity ----
        check("tap can open app",
                PlatformSettings.Pure.validGestureAction(
                        "tap", "open_app"));
        check("tap cannot move",
                !PlatformSettings.Pure.validGestureAction(
                        "tap", "move"));
        check("drag only move/none",
                PlatformSettings.Pure.validGestureAction(
                        "drag", "move")
                        && PlatformSettings.Pure.validGestureAction(
                                "drag", "none")
                        && !PlatformSettings.Pure.validGestureAction(
                                "drag", "voice"));
        check("fling snap/hide/none",
                PlatformSettings.Pure.validGestureAction(
                        "fling", "snap_edge")
                        && PlatformSettings.Pure.validGestureAction(
                                "fling", "hide_bubble")
                        && !PlatformSettings.Pure.validGestureAction(
                                "fling", "panel"));
        check("null action invalid",
                !PlatformSettings.Pure.validGestureAction(
                        "tap", null));
        for (String g : PlatformSettings.Pure.GESTURES) {
            check("default valid for " + g,
                    PlatformSettings.Pure.validGestureAction(g,
                            PlatformSettings.Pure
                                    .defaultGestureAction(g)));
            check("labels exist for " + g,
                    PlatformSettings.Pure.gestureLabel(g, "ar")
                            .length() > 0
                            && PlatformSettings.Pure
                                    .gestureLabel(g, "en")
                                    .length() > 0);
        }
        eq("action label ar", "فتح اللوحة",
                PlatformSettings.Pure.actionLabel("panel", "ar"));
        eq("action label en", "Open panel",
                PlatformSettings.Pure.actionLabel("panel", "en"));

        // ---- launch methods ----
        check("tile default on",
                PlatformSettings.Pure.defaultLaunchEnabled("tile"));
        check("bubble double-tap default on",
                PlatformSettings.Pure.defaultLaunchEnabled(
                        "bubble_double_tap"));
        check("long-press back default off",
                !PlatformSettings.Pure.defaultLaunchEnabled(
                        "long_press_back"));
        check("volume keys default off",
                !PlatformSettings.Pure.defaultLaunchEnabled(
                        "volume_keys"));
        check("wake name default off (enrollment opt-in)",
                !PlatformSettings.Pure.defaultLaunchEnabled(
                        "wake_name"));
        eq("unknown launch -> tile", "tile",
                PlatformSettings.Pure.normalizeLaunchMethod("power"));

        // ---- performance / mascot / panel clamps ----
        eq("perf default balanced", "balanced",
                PlatformSettings.Pure.normalizePerformanceMode(null));
        eq("perf fast", "fast",
                PlatformSettings.Pure
                        .normalizePerformanceMode("FAST"));
        eq("perf junk -> balanced", "balanced",
                PlatformSettings.Pure
                        .normalizePerformanceMode("turbo"));
        check("mascot speed clamp low",
                PlatformSettings.Pure.clampMascotSpeed(0.1f) == 0.5f);
        check("mascot speed clamp high",
                PlatformSettings.Pure.clampMascotSpeed(9f) == 2.0f);
        check("mascot speed NaN -> 1",
                PlatformSettings.Pure.clampMascotSpeed(Float.NaN)
                        == 1.0f);
        check("reactivity clamp",
                PlatformSettings.Pure.normalizeReactivity(-3) == 0
                        && PlatformSettings.Pure
                                .normalizeReactivity(9) == 2
                        && PlatformSettings.Pure
                                .normalizeReactivity(1) == 1);
        check("panel width clamp 60..78",
                PlatformSettings.Pure.clampPanelWidthPct(10) == 60
                        && PlatformSettings.Pure
                                .clampPanelWidthPct(100) == 78
                        && PlatformSettings.Pure
                                .clampPanelWidthPct(72) == 72);

        // ---- provider normalisation pinned to ProviderRouter ----
        eq("provider auto", ProviderRouter.MODE_AUTO,
                PlatformSettings.Pure.normalizeProvider("auto"));
        eq("provider kilo", ProviderRouter.MODE_KILO,
                PlatformSettings.Pure.normalizeProvider("KILO"));
        eq("provider ovh", ProviderRouter.MODE_OVH,
                PlatformSettings.Pure.normalizeProvider("ovh"));
        eq("provider gemini", ProviderRouter.MODE_GEMINI,
                PlatformSettings.Pure.normalizeProvider("gemini"));
        eq("provider junk -> auto", ProviderRouter.MODE_AUTO,
                PlatformSettings.Pure.normalizeProvider("openai"));

        // ---- storage contract (keys other code depends on) ----
        eq("prefs file is mzou7_float", "mzou7_float",
                PlatformSettings.PREFS);
        eq("user call name key", "user_call_name",
                PlatformSettings.KEY_USER_CALL_NAME);

        System.out.println("V15SettingsTest: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

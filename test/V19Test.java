package com.teuji.mzou7agent;

/**
 * v19: premium redesign logic — fox-in-chat gesture defaults
 * and validity, and the seven-cursor frame engine math
 * (VSYNC easing, curved bezier paths, frame-rate independent
 * spring, delta clamping). Desktop JVM, pure logic only.
 */
public class V19Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static boolean near(float a, float b, float eps) {
        return Math.abs(a - b) <= eps;
    }

    public static void main(String[] args) {
        // ---------- fox gestures ----------
        check("fox tap defaults to play",
                PlatformSettings.Pure.ACTION_PLAY.equals(
                        PlatformSettings.Pure.defaultFoxAction(
                                PlatformSettings.Pure
                                        .GESTURE_TAP)));
        check("fox double defaults to celebrate",
                PlatformSettings.Pure.ACTION_CELEBRATE.equals(
                        PlatformSettings.Pure.defaultFoxAction(
                                PlatformSettings.Pure
                                        .GESTURE_DOUBLE_TAP)));
        check("fox long defaults to voice",
                PlatformSettings.Pure.ACTION_VOICE.equals(
                        PlatformSettings.Pure.defaultFoxAction(
                                PlatformSettings.Pure
                                        .GESTURE_LONG_PRESS)));
        check("fox actions valid",
                PlatformSettings.Pure.validFoxAction("play")
                        && PlatformSettings.Pure
                                .validFoxAction("celebrate")
                        && PlatformSettings.Pure
                                .validFoxAction("voice")
                        && PlatformSettings.Pure
                                .validFoxAction("none"));
        check("fox actions reject bubble-only",
                !PlatformSettings.Pure.validFoxAction("panel")
                        && !PlatformSettings.Pure
                                .validFoxAction("move")
                        && !PlatformSettings.Pure
                                .validFoxAction(null));
        check("fox labels arabic",
                "العب مع الثعلب".equals(
                        PlatformSettings.Pure.actionLabel(
                                "play", "ar"))
                        && "حركة احتفال".equals(
                                PlatformSettings.Pure
                                        .actionLabel(
                                                "celebrate",
                                                "ar")));

        // ---------- easing ----------
        check("ease endpoints",
                CursorOverlay.easeOutCubic(0f) == 0f
                        && CursorOverlay.easeOutCubic(1f) == 1f);
        check("ease clamps",
                CursorOverlay.easeOutCubic(-1f) == 0f
                        && CursorOverlay.easeOutCubic(2f) == 1f);
        check("ease fast start soft landing",
                CursorOverlay.easeOutCubic(0.5f) > 0.8f
                        && CursorOverlay.easeOutCubic(0.9f)
                                > 0.99f);
        boolean monotonic = true;
        float prev = -1f;
        for (int i = 0; i <= 60; i++) {
            float e = CursorOverlay.easeOutCubic(i / 60f);
            if (e < prev) monotonic = false;
            prev = e;
        }
        check("ease monotonic over 60 frames", monotonic);
        check("smootherstep endpoints + midpoint",
                CursorOverlay.smootherStep(0f) == 0f
                        && CursorOverlay.smootherStep(1f) == 1f
                        && near(CursorOverlay.smootherStep(0.5f),
                                0.5f, 0.001f));

        // ---------- curved path ----------
        check("bezier endpoints",
                near(CursorOverlay.bezier(10f, 90f, 200f, 0f),
                        10f, 0.001f)
                        && near(CursorOverlay.bezier(
                                        10f, 90f, 200f, 1f),
                                200f, 0.001f));
        check("bezier midpoint bows toward control",
                near(CursorOverlay.bezier(0f, 100f, 200f, 0.5f),
                        100f, 0.001f)
                        && CursorOverlay.bezier(0f, 160f, 200f,
                                0.5f) > 100f);
        // Simulated 60fps flight: no step jumps, arrives exactly.
        float lastX = 0f;
        float maxStep = 0f;
        for (int frame = 1; frame <= 18; frame++) {
            float t = frame / 18f;
            float x = CursorOverlay.bezier(0f, 140f, 600f,
                    CursorOverlay.easeOutCubic(t));
            maxStep = Math.max(maxStep, x - lastX);
            lastX = x;
        }
        check("flight arrives exactly", near(lastX, 600f, 0.01f));
        check("flight steps bounded (no teleport)",
                maxStep < 130f);

        // ---------- spring / delta ----------
        check("spring zero dt",
                CursorOverlay.springFactor(0f, 5f) == 0f);
        check("spring 60hz sane",
                CursorOverlay.springFactor(16.7f, 5.5f) > 0.05f
                        && CursorOverlay.springFactor(16.7f, 5.5f)
                                < 0.15f);
        // Two 60Hz steps ≈ one 30Hz step (frame-rate independent).
        float f1 = CursorOverlay.springFactor(16.7f, 5.5f);
        float twoSteps = 1f - (1f - f1) * (1f - f1);
        float oneStep = CursorOverlay.springFactor(33.4f, 5.5f);
        check("spring frame-rate independent",
                near(twoSteps, oneStep, 0.01f));
        check("spring never overshoots",
                CursorOverlay.springFactor(10000f, 5.5f) <= 1f);
        check("delta clamp hitch",
                CursorOverlay.clampDeltaMs(500000000L) == 50f
                        && near(CursorOverlay.clampDeltaMs(
                                        16670000L), 16.67f, 0.01f)
                        && CursorOverlay.clampDeltaMs(-5L) == 0f);

        // ---------- arrows unchanged contract ----------
        check("seven arrows", CursorOverlay.COUNT == 7);
        check("idle alpha zero",
                CursorOverlay.alphaForState(
                        Ui.AgentState.READY) == 0f);
        check("orbit states",
                CursorOverlay.isOrbitState(
                        Ui.AgentState.THINKING)
                        && !CursorOverlay.isOrbitState(
                                Ui.AgentState.EXECUTING));

        // ---------- drawing: app first, generation extra ----
        check("draw command detected",
                ImageGen.isImageCommand(
                        "ارسملي ثعلب بوشاح بني")
                        && ImageGen.isImageCommand(
                                "صمملي صورة سيارة")
                        && !ImageGen.isImageCommand(
                                "افتح يوتيوب"));
        check("ready image explicit only",
                ImageGen.wantsReadyImage("ولّد صورة جاهزة لقطة")
                        && !ImageGen.wantsReadyImage(
                                "ارسملي قطة"));
        check("subject extraction",
                "ثعلب بوشاح بني".equals(
                        ImageGen.subjectOf(
                                "ارسملي ثعلب بوشاح بني")));
        check("styles",
                ImageGen.detectStyle("ارسملي بنت أنمي")
                        == ImageGen.Style.ANIME
                        && ImageGen.detectStyle("صمملي شعار قهوة")
                                == ImageGen.Style.LOGO
                        && ImageGen.detectStyle("خلفية جبال")
                                == ImageGen.Style.WALLPAPER
                        && ImageGen.detectStyle("ارسملي حصان")
                                == ImageGen.Style.REALISTIC);
        check("prompt enhanced",
                ImageGen.enhancedPrompt("قطة",
                        ImageGen.Style.ANIME)
                        .contains("anime style"));
        check("image url official provider",
                ImageGen.imageUrl("cat",
                        ImageGen.Style.REALISTIC, 7)
                        .startsWith("https://image."
                                + "pollinations.ai/prompt/"));
        check("drawing plan inside app",
                ImageGen.drawingPlanTask("ثعلب",
                        ImageGen.Style.CARTOON, "ibis Paint X")
                        .contains("ibis Paint X"));
        check("download exact package",
                "jp.ne.ibis.ibispaintx.app".equals(
                        ImageGen.DOWNLOAD_PACKAGE)
                        && "jp.ne.ibis.ibispaintx.app".equals(
                                AppDownloadMatcher
                                        .knownPackage(
                                                "ايبس بينت")));
        check("jpeg sniff",
                ImageGen.isJpegOrPng(new byte[]{
                        (byte) 0xFF, (byte) 0xD8, 1, 2})
                        && !ImageGen.isJpegOrPng(
                                "hello".getBytes()));

        // ---------- local account ----------
        check("email validation",
                LocalAccount.validEmail("a@b.com")
                        && !LocalAccount.validEmail("a@b")
                        && !LocalAccount.validEmail("a b@c.com"));
        check("password validation",
                LocalAccount.validPassword("123456")
                        && !LocalAccount.validPassword("123"));
        try {
            byte[] salt = new byte[16];
            new java.security.SecureRandom().nextBytes(salt);
            byte[] hash = LocalAccount.hashPassword(
                    "secret1", salt);
            check("password hash matches",
                    LocalAccount.passwordMatches(
                            "secret1", salt, hash)
                            && !LocalAccount.passwordMatches(
                                    "wrong", salt, hash));
        } catch (Exception e) {
            check("password hash matches", false);
        }

        // Specialized arrows: one role per arrow, lead by task.
        check("seven roles", CursorOverlay.Role.values().length == 7);
        check("draw leads drawing",
                CursorOverlay.roleForTask("ارسملي ثعلب")
                        == CursorOverlay.Role.DRAW);
        check("code leads app build",
                CursorOverlay.roleForTask("ابني تطبيق مصروفي")
                        == CursorOverlay.Role.CODE);
        check("edit leads montage",
                CursorOverlay.roleForTask("مونتجلي فيديو سيارة")
                        == CursorOverlay.Role.EDIT);
        check("game leads play",
                CursorOverlay.roleForTask("العب بدالي")
                        == CursorOverlay.Role.GAME);
        check("web leads search",
                CursorOverlay.roleForTask("ابحث عن الطقس")
                        == CursorOverlay.Role.WEB);
        check("voice leads talk",
                CursorOverlay.roleForTask("احكي معي بصوتك")
                        == CursorOverlay.Role.VOICE);
        check("phone leads generic",
                CursorOverlay.roleForTask("افتح الإعدادات")
                        == CursorOverlay.Role.PHONE);
        check("role colors distinct",
                CursorOverlay.Role.DRAW.color
                        != CursorOverlay.Role.CODE.color
                        && CursorOverlay.Role.GAME.color
                        != CursorOverlay.Role.WEB.color);
        check("state coding -> code arrow",
                CursorOverlay.roleForState(Ui.AgentState.CODING,
                        CursorOverlay.Role.PHONE)
                        == CursorOverlay.Role.CODE);

        System.out.println("V19Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

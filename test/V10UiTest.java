package com.teuji.mzou7agent;

/**
 * Desktop-JVM tests for v10 UI/bubble/cursor pure logic: overlay
 * geometry (78% panel, bubble clamp/snap, RTL-proof absolute x),
 * shared agent-state inference, waiting/error text, seven-arrow
 * ring geometry/alpha, and voice-settings persistence round-trip.
 *
 * Run:  javac -encoding UTF-8 -cp $ANDROID_JAR -d /tmp/v10ui \
 *         $(find src -name '*.java') test/V10UiTest.java
 *       java -cp /tmp/v10ui:$ANDROID_JAR \
 *         com.teuji.mzou7agent.V10UiTest
 */
public class V10UiTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static void eq(String name, long got, long want) {
        check(name + " =" + got + " (want " + want + ")", got == want);
    }

    public static void main(String[] args) {
        // Panel width: ~78% of screen, capped, pct clamped to <=78.
        eq("panel 78% of 1080", Ui.panelWidthPx(1080, 78, 2000), 842);
        eq("panel capped", Ui.panelWidthPx(1080, 78, 700), 700);
        eq("panel pct>78 clamped", Ui.panelWidthPx(1000, 95, 2000), 780);
        eq("panel pct<60 clamped", Ui.panelWidthPx(1000, 30, 2000), 600);
        check("panel never full width",
                Ui.panelWidthPx(1080, 78, 2000) < 1080);

        // Bubble geometry: 64x76dp, tuck 12, snap by centre.
        eq("bubble W dp", FloatingService.BUBBLE_W_DP, 64);
        eq("bubble H dp", FloatingService.BUBBLE_H_DP, 76);
        eq("clampX left tuck", Ui.clampBubbleX(-999, 1080, 192, 36), -36);
        eq("clampX right tuck",
                Ui.clampBubbleX(9999, 1080, 192, 36), 1080 - 192 + 36);
        eq("clampY top", Ui.clampBubbleY(-50, 2400, 228, 72), 72);
        eq("clampY bottom",
                Ui.clampBubbleY(9999, 2400, 228, 72), 2400 - 228 - 72);
        eq("snap left", Ui.snapBubbleX(100, 1080, 192, 30), -30);
        eq("snap right", Ui.snapBubbleX(800, 1080, 192, 30),
                1080 - 192 + 30);
        eq("clampInt hi<lo", Ui.clampInt(5, 10, 3), 10);

        // Seven arrows: count, small size, ring geometry, alpha.
        eq("arrow count", CursorOverlay.COUNT, 7);
        eq("arrow size dp", CursorOverlay.SIZE_DP, 30);
        boolean ringOk = true;
        java.util.Set<String> seen = new java.util.HashSet<String>();
        for (int i = 0; i < CursorOverlay.COUNT; i++) {
            float[] pt = CursorOverlay.ringPoint(i, 500f, 500f, 120f,
                    90f, 0f);
            double cx = pt[0] + 45f - 500f;
            double cy = pt[1] + 45f - 500f;
            if (Math.abs(Math.hypot(cx, cy) - 120f) > 0.5) ringOk = false;
            seen.add(Math.round(pt[0]) + "," + Math.round(pt[1]));
        }
        check("ring radius exact", ringOk);
        eq("ring points distinct", seen.size(), 7);
        check("idle alpha fades to 0",
                CursorOverlay.alphaForState(Ui.AgentState.READY) == 0f);
        check("waiting alpha visible",
                CursorOverlay.alphaForState(
                        Ui.AgentState.WAITING_APPROVAL) > 0.9f);
        check("orbit states", CursorOverlay.isOrbitState(
                Ui.AgentState.CODING)
                && CursorOverlay.isOrbitState(Ui.AgentState.DESIGNING)
                && !CursorOverlay.isOrbitState(Ui.AgentState.EXECUTING)
                && !CursorOverlay.isOrbitState(Ui.AgentState.READY));

        // State inference from real status lines.
        check("infer waiting approval", Ui.inferState(
                "بانتظار موافقتك على الإرسال", true)
                == Ui.AgentState.WAITING_APPROVAL);
        check("infer waiting login", Ui.inferState(
                "وقف عند تسجيل دخولك", true)
                == Ui.AgentState.WAITING_APPROVAL);
        check("infer error", Ui.inferState("⚠️ فشل الاتصال", false)
                == Ui.AgentState.ERROR);
        check("infer searching", Ui.inferState("🔎 بدوّر بالويب", true)
                == Ui.AgentState.SEARCHING);
        check("infer designing wins over coding", Ui.inferState(
                "يصمم شخصية 3D وكود", true)
                == Ui.AgentState.DESIGNING);
        check("infer ready", Ui.inferState("✅ خلصت", false)
                == Ui.AgentState.READY);
        check("infer generic line keeps state",
                Ui.inferState("🙈 خبّيت الفقاعة", true) == null
                        && Ui.inferState(null, true) == null);
        check("waiting label explicit",
                Ui.AgentState.WAITING_APPROVAL.label
                        .contains("موافقتك"));

        // Waiting / error text stays explicit and persistent-worthy.
        check("waitingText approval",
                Ui.waitingText("إرسال رسالة").contains("ينتظر موافقتك"));
        check("waitingText login",
                Ui.waitingText("سجّل دخولك").contains("تسجيل دخولك"));
        check("isErrorLine", Ui.isErrorLine("⚠️ ما قدرت أفتح")
                && !Ui.isErrorLine("✅ تمّت المهمة")
                && !Ui.isErrorLine(null));

        // Voice settings chosen in UI persist via JSON round-trip.
        VoiceEngine.Settings vs = new VoiceEngine.Settings();
        vs.voiceId = VoiceEngine.VOICES[0].id;
        vs.speed = 0.9;
        vs.pitch = 1.15;
        VoiceEngine.Settings back =
                VoiceEngine.Settings.fromJson(vs.toJson());
        check("voice settings round-trip",
                back.voiceId.equals(vs.voiceId)
                        && Math.abs(back.speed - 0.9) < 0.001
                        && Math.abs(back.pitch - 1.15) < 0.001);

        System.out.println("V10UiTest: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

package com.teuji.mzou7agent;

/** v25: drawer bottom buttons must never clip off-screen. */
public class V25Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }
    public static void main(String[] args) {
        int fixed = DrawerLayoutMath.fixedHeightDp();
        System.out.println("fixed=" + fixed + " compactFixed="
                + DrawerLayoutMath.fixedHeightCompactDp());
        // Galaxy A05: 720x1600, density ~2.0 -> ~800dp tall,
        // minus status+nav insets.
        check("A05 fits", DrawerLayoutMath.fits(800, 72));
        check("A05 list height sane",
                DrawerLayoutMath.listHeightDp(800, 72) >= 96);
        // Shorter phones.
        check("720dp fits", DrawerLayoutMath.fits(720, 48));
        check("680dp boundary not compact",
                !DrawerLayoutMath.compact(728, 48));
        check("small screen compact",
                DrawerLayoutMath.compact(640, 48));
        check("640dp compact fits",
                DrawerLayoutMath.fitsCompact(640, 48));
        check("600dp compact fits",
                DrawerLayoutMath.fitsCompact(600, 48));
        check("ten pinned buttons (v26 +update)",
                DrawerLayoutMath.BOTTOM_BUTTONS == 10);
        check("button touch height",
                DrawerLayoutMath.BOTTOM_BUTTON_H >= 34);
        check("safe bottom padding",
                DrawerLayoutMath.PAD_BOTTOM >= 12);
        check("voice state listening no transcript",
                VoiceStatusLabels.forState("RECORDING")
                        .contains("بسمعك"));
        check("voice state thinking",
                VoiceStatusLabels.forState("TRANSCRIBING")
                        .contains("فكّر"));
        check("voice understood generic",
                VoiceStatusLabels.understood()
                        .contains("عم رد عليك"));
        java.util.List<WorkEngine.Job> jobs =
                new java.util.ArrayList<WorkEngine.Job>();
        WorkEngine.Job a = WorkEngine.newJob("أولى", "x", 1000);
        a.status = WorkEngine.Status.RUNNING;
        WorkEngine.Job b = WorkEngine.newJob("ثانية", "x", 2000);
        WorkEngine.Job c = WorkEngine.newJob("ثالثة", "x", 3000);
        c.status = WorkEngine.Status.CANCELLED;
        jobs.add(b); jobs.add(c); jobs.add(a);
        check("queue FIFO order",
                WorkEngine.activeInOrder(jobs).get(0) == a
                && WorkEngine.activeInOrder(jobs).get(1) == b);
        check("pending count excludes running/cancelled",
                WorkEngine.pendingCount(jobs) == 1);
        check("next queued is second task",
                WorkEngine.nextQueued(jobs) == b);
        check("emotion sad",
                EmotionSense.detect("أنا زعلان اليوم")
                        == EmotionSense.Mood.SAD);
        check("emotion happy",
                EmotionSense.detect("أنا فرحان كثير")
                        == EmotionSense.Mood.HAPPY);
        check("emotion stressed",
                EmotionSense.detect("متوتر من الضغط")
                        == EmotionSense.Mood.STRESSED);
        check("comfort remembered",
                EmotionSense.comfortFrom("بيريحني المشي بالليل")
                        .contains("المشي"));
        check("empathetic reply",
                EmotionSense.replyAr(EmotionSense.Mood.TIRED,
                        "المشي").contains("سلامتك"));
        check("memory extract fact",
                LongMemory.extract("اسمي تيوجي وبحب البرمجة",
                        1L) != null);
        check("memory extract project",
                "project".equals(LongMemory.extract(
                        "مشروعي تطبيق ذكاء اصطناعي", 1L).kind));
        check("memory ignores plain task",
                LongMemory.extract("افتح يوتيوب", 1L) == null);
        check("who am i detected",
                LongMemory.isWhoAmI("أنا مين؟"));
        check("who am i honest empty",
                LongMemory.whoAmIAr(
                        new java.util.ArrayList<LongMemory.Memory>())
                        .contains("ما حفظت"));
        check("companion ask detected",
                ScreenCompanion.isCompanionAsk(
                        "شو رأيك بالفيديو"));
        check("companion ignores task",
                !ScreenCompanion.isCompanionAsk("افتح يوتيوب"));
        check("spoken laugh",
                ScreenCompanion.spokenWithLaugh("هاد مضحك 😂")
                        .startsWith("ههه"));
        check("known online game",
                LinkedApps.isKnownOnlineGame(
                        "com.dts.freefireth"));
        check("offline unknown game",
                !LinkedApps.isKnownOnlineGame(
                        "com.example.truck"));
        check("ranked refused",
                GameEngine.isRankedAsk("العب رانكد فري فاير"));
        check("casual allowed",
                !GameEngine.isRankedAsk("العب لعبة شاحنات"));
        check("automation warning honest",
                GameEngine.automationWarningAr()
                        .contains("للبان"));
        System.out.println("V25Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

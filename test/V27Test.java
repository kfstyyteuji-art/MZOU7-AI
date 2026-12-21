package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/** v27: content brain (algorithms/ideas/routine/publish plan
 *  + rights), broader learning topics, calm UI analysis. */
public class V27Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static ScreenDigest.Element el(String text,
            boolean clickable, boolean editable, int x, int y) {
        ScreenDigest.Element e = new ScreenDigest.Element();
        e.text = text;
        e.clickable = clickable;
        e.editable = editable;
        e.centerX = x;
        e.centerY = y;
        e.width = 100;
        e.height = 50;
        return e;
    }

    public static void main(String[] args) {
        // Platform detection + dimensions.
        check("detect instagram",
                ContentBrain.INSTAGRAM.equals(
                        ContentBrain.detectPlatform(
                                "انشر على انستغرام")));
        check("detect tiktok",
                ContentBrain.TIKTOK.equals(
                        ContentBrain.detectPlatform("تيك توك")));
        check("reels vertical dims",
                ContentBrain.dimensionsFor(
                        ContentBrain.INSTAGRAM)[1] == 1920);
        check("x horizontal dims",
                ContentBrain.dimensionsFor(ContentBrain.X)[0]
                        == 1600);

        // Algorithm knowledge.
        check("algo query", ContentBrain.isAlgoQuery(
                "كيف خوارزمية انستغرام بتشتغل؟"));
        check("best time query", ContentBrain.isAlgoQuery(
                "ايمتى انشر على تيك توك؟"));
        String advice = ContentBrain.algoAdviceAr(
                ContentBrain.INSTAGRAM, "قطط");
        check("advice mentions saves/shares",
                advice.contains("الحفظ"));
        check("advice mentions hook", advice.contains("هوك"));
        check("advice personalised", advice.contains("قطط"));
        check("tiktok advice completion",
                ContentBrain.algoAdviceAr(ContentBrain.TIKTOK, "")
                        .contains("الإكمال"));
        check("live query built",
                ContentBrain.algoSearchQuery(
                        ContentBrain.TIKTOK).contains("TikTok"));

        // Ideas + routine + calendar queries.
        check("ideas query", ContentBrain.isIdeasQuery(
                "اعطيني افكار محتوى عن السيارات"));
        check("routine query", ContentBrain.isRoutineQuery(
                "اعملي روتين محتوى يومي"));
        check("calendar query", ContentBrain.isCalendarQuery(
                "شو مجدول عندي؟"));
        String ideas = ContentBrain.ideasAr("سيارات",
                ContentBrain.TIKTOK, 100);
        check("ideas numbered", ideas.contains("1.")
                && ideas.contains("7."));
        check("ideas rotate by seed",
                !ContentBrain.ideasAr("سيارات",
                        ContentBrain.TIKTOK, 100).equals(
                        ContentBrain.ideasAr("سيارات",
                                ContentBrain.TIKTOK, 101)));
        check("routine 2 posts times",
                ContentBrain.routineTimes(2).length == 2);
        check("routine text has reminder honesty",
                ContentBrain.routineAr(ContentBrain.INSTAGRAM, 1)
                        .contains("تذكيرات"));

        // Publish plan parsing (user's exact shape).
        ContentBrain.Plan plan = ContentBrain.parsePublish(
                "جيبي فيديوهات مضحكة من تيك توك وانشريها على "
                        + "انستغرام الساعة 8 بحجم 1080x1920");
        check("plan parsed", plan != null);
        check("plan topic funny", plan.topic.contains("مضحك"));
        check("plan source tiktok",
                ContentBrain.TIKTOK.equals(plan.sourcePlatform));
        check("plan target instagram",
                ContentBrain.INSTAGRAM.equals(
                        plan.targetPlatform));
        check("plan evening hour", plan.hour == 20);
        check("plan dims", plan.width == 1080
                && plan.height == 1920);
        check("social source flagged",
                plan.sourceKind == ContentBrain.SRC_SOCIAL);
        check("rights note blocks repost",
                ContentBrain.rightsNoteAr(plan)
                        .contains("ما بقدر آخد فيديوهات ناس"));
        check("summary honest licensed",
                ContentBrain.planSummaryAr(plan)
                        .contains("مرخّصة"));

        ContentBrain.Plan own = ContentBrain.parsePublish(
                "انشر فيديوهاتي على يوتيوب الساعة 7 الصبح");
        check("own content kind",
                own != null
                        && own.sourceKind == ContentBrain.SRC_OWN);
        check("morning hour kept", own.hour == 7);
        check("confirm publish", ContentBrain.isConfirmPublish(
                "أكد النشر"));
        check("ordinary chat not publish",
                !ContentBrain.isPublishCommand("كيفك اليوم"));
        check("licensed query funny",
                ContentBrain.licensedQuery("مضحكة")
                        .contains("funny"));
        check("caption hashtags",
                ContentBrain.captionAr("قطط",
                        ContentBrain.INSTAGRAM).contains("#"));

        // Broader learning topics.
        check("topics expanded", LoverLearn.TOPICS.length >= 20);
        boolean hasAlgo = false, hasLife = false;
        for (String[] t : LoverLearn.TOPICS) {
            if (t[0].contains("خوارزمية")) hasAlgo = true;
            if (t[0].contains("صحة")) hasLife = true;
        }
        check("algo topics in learning", hasAlgo);
        check("life topics in learning", hasLife);
        check("topic rotation wraps",
                LoverLearn.topicIndex(LoverLearn.TOPICS.length)
                        == 0);

        // Calm UI analysis.
        List<ScreenDigest.Element> els =
                new ArrayList<ScreenDigest.Element>();
        els.add(el("بحث", true, false, 900, 100));
        els.add(el("إنشاء مشروع", true, false, 500, 900));
        els.add(el("الرئيسية", true, false, 100, 1900));
        els.add(el("حسابي", true, false, 900, 1900));
        els.add(el("اكتب هنا", false, true, 500, 1200));
        els.add(el("", true, false, 200, 600));
        UiAnalysis.Analysis a = UiAnalysis.analyze(
                "com.example.app", els, 1080, 2000);
        check("analysis counts buttons", a.buttons == 5);
        check("analysis counts fields", a.fields == 1);
        check("analysis bottom tabs",
                a.bottomTabs.contains("الرئيسية")
                        && a.bottomTabs.contains("حسابي"));
        check("analysis top bar", a.topBar.contains("بحث"));
        check("analysis search+create", a.hasSearch && a.hasCreate);
        check("summary brief", a.summaryAr().contains("حلّلت"));
        check("prompt forbids random tap",
                a.promptBlock().contains("ممنوع الضغط العشوائي"));
        check("screen changed by pkg",
                UiAnalysis.screenChanged("a", "1", "b", "1"));
        check("screen unchanged",
                !UiAnalysis.screenChanged("a", "1", "a", "1"));
        check("entered new app",
                UiAnalysis.enteredNewApp("a", "b")
                        && !UiAnalysis.enteredNewApp("a", "a"));
        List<String> steps = new ArrayList<String>();
        steps.add("اضغط بحث");
        steps.add("اكتب الاسم");
        check("plan numbered",
                UiAnalysis.planAr("بدور على الحساب", steps)
                        .contains("1. اضغط بحث"));
        check("step now label",
                UiAnalysis.stepNowAr(2, 5, "اكتب")
                        .contains("2 من 5"));

        System.out.println("V27Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

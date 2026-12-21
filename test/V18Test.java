package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v18: final stop lock, exact app-download matching (never the
 * first result), new-project button understanding per app,
 * keyboard logic, continuous loop tasks (flip reels) and the
 * voice-speaker policy. Desktop JVM, no Android method invoked
 * (pure logic classes only).
 */
public class V18Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static AppUnderstanding.El el(String text, String desc,
                                          boolean clickable) {
        return new AppUnderstanding.El(text, desc, clickable,
                500, 800, 160, 90);
    }

    public static void main(String[] args) {
        // ---------- final stop lock ----------
        check("stop exact", StopLock.isStopCommand("وقف"));
        check("stop phrases", StopLock.isStopCommand("وقف الشغل")
                && StopLock.isStopCommand("إيقاف")
                && StopLock.isStopCommand("اوقف المهمه"));
        check("not stop chat", !StopLock.isStopCommand("شو الأخبار"));
        check("resume phrase",
                StopLock.isResumeCommand("ارجعي كملي الشغل")
                && StopLock.isResumeCommand("كمل"));
        check("locked never auto-starts",
                !StopLock.mayAutoStart(true)
                && StopLock.mayAutoStart(false));
        check("router stop", SystemRouter.route("وقف الشغل")
                == SystemRouter.Route.STOP);
        check("router resume", SystemRouter.route("ارجعي كملي الشغل")
                == SystemRouter.Route.RESUME);

        // ---------- exact download matching ----------
        List<AppDownloadMatcher.Candidate> results =
                new ArrayList<AppDownloadMatcher.Candidate>();
        results.add(new AppDownloadMatcher.Candidate(
                "TikTok Lite", "TikTok Pte. Ltd.",
                "com.ss.android.ugc.trill"));
        results.add(new AppDownloadMatcher.Candidate(
                "TikTok Downloader", "Someone", "com.fake.dl"));
        results.add(new AppDownloadMatcher.Candidate(
                "TikTok", "TikTok Pte. Ltd.",
                "com.zhiliaoapp.musically"));
        AppDownloadMatcher.Candidate chosen =
                AppDownloadMatcher.choose("تيك توك", results);
        check("not first result: exact TikTok chosen",
                chosen != null
                        && "com.zhiliaoapp.musically".equals(chosen.pkg));
        check("known package arabic",
                "com.lemon.lvoverseas".equals(
                        AppDownloadMatcher.knownPackage("كاب كات")));
        check("verify page ok", AppDownloadMatcher.verifyPage(
                "يوتيوب", "YouTube", "Google LLC",
                "com.google.android.youtube"));
        check("verify page rejects clone",
                !AppDownloadMatcher.verifyPage("يوتيوب",
                        "YouTube Downloader", "Fake", "com.fake"));
        List<AppDownloadMatcher.Candidate> noMatch =
                new ArrayList<AppDownloadMatcher.Candidate>();
        noMatch.add(new AppDownloadMatcher.Candidate(
                "Photo Editor Pro", "X", "com.x.photo"));
        check("no confident match -> null (never wrong app)",
                AppDownloadMatcher.choose("كانفا", noMatch) == null);
        check("install name extract",
                "تيك توك".equals(AppDownloadMatcher.requestedName(
                        "نزّل تطبيق تيك توك")));
        check("explain mentions not first",
                AppDownloadMatcher.explainAr("تيك توك", chosen, 3)
                        .contains("مو أول نتيجة"));

        // ---------- new-project understanding ----------
        List<AppUnderstanding.El> capcut =
                new ArrayList<AppUnderstanding.El>();
        capcut.add(el("قوالب", "", true));
        capcut.add(el("مشروع جديد", "", true));
        capcut.add(el("الإعدادات", "", true));
        check("finds مشروع جديد",
                AppUnderstanding.findNewProject(capcut) != null
                        && "مشروع جديد".equals(AppUnderstanding
                                .findNewProject(capcut).text));
        List<AppUnderstanding.El> canva =
                new ArrayList<AppUnderstanding.El>();
        canva.add(el("", "Create a design", true));
        canva.add(el("Templates", "", true));
        check("finds create design desc",
                AppUnderstanding.findNewProject(canva) != null);
        List<AppUnderstanding.El> fab =
                new ArrayList<AppUnderstanding.El>();
        fab.add(el("+", "", true));
        fab.add(el("الرئيسية", "", true));
        check("finds + FAB",
                AppUnderstanding.findNewProject(fab) != null);
        List<AppUnderstanding.El> none =
                new ArrayList<AppUnderstanding.El>();
        none.add(el("الرئيسية", "", true));
        none.add(el("حذف الحساب", "", true));
        check("no button -> null",
                AppUnderstanding.findNewProject(none) == null);
        List<AppUnderstanding.El> editor =
                new ArrayList<AppUnderstanding.El>();
        editor.add(el("تصدير", "", true));
        editor.add(el("نص", "", true));
        editor.add(el("عناصر", "", true));
        check("project screen opened verified",
                AppUnderstanding.projectScreenOpened(capcut, editor));
        check("same screen not opened",
                !AppUnderstanding.projectScreenOpened(capcut, capcut));
        check("new project command",
                AppUnderstanding.isNewProjectCommand(
                        "إنشاء مشروع جديد")
                && AppUnderstanding.isNewProjectCommand(
                        "اعمل مشروع جديد هلا"));

        // ---------- keyboard logic ----------
        check("arabic rows", KeyboardLogic.rows(true, false,
                KeyboardLogic.Page.LETTERS).size() == 4);
        check("english shift caps", KeyboardLogic.rows(false, true,
                KeyboardLogic.Page.LETTERS).get(0).contains("Q"));
        check("numbers page", KeyboardLogic.rows(true, false,
                KeyboardLogic.Page.NUMBERS).get(0).contains("1"));
        check("emoji page", KeyboardLogic.rows(true, false,
                KeyboardLogic.Page.EMOJI).get(0).size() >= 8);
        check("key actions",
                KeyboardLogic.actionOf("⌫")
                        == KeyboardLogic.KeyAction.DELETE
                && KeyboardLogic.actionOf("⏎")
                        == KeyboardLogic.KeyAction.ENTER
                && KeyboardLogic.actionOf("مسافة")
                        == KeyboardLogic.KeyAction.SPACE);
        check("canonical keys",
                KeyboardLogic.KEY_ENTER.equals(
                        KeyboardLogic.canonicalKey("enter"))
                && KeyboardLogic.KEY_DELETE.equals(
                        KeyboardLogic.canonicalKey("حذف")));
        check("arabic text detect",
                KeyboardLogic.isArabicText("مرحبا")
                && !KeyboardLogic.isArabicText("hello"));

        // ---------- continuous loop ----------
        check("flip reels loop", ContinuousTasks.parse(
                "ضلك اقلب ريلزات")
                == ContinuousTasks.Kind.FLIP_VIDEOS);
        check("flip videos loop", ContinuousTasks.parse(
                "ضل غير فيديوهات")
                == ContinuousTasks.Kind.FLIP_VIDEOS);
        check("scroll loop", ContinuousTasks.parse("ضلك مرر")
                == ContinuousTasks.Kind.SCROLL);
        check("flip now", ContinuousTasks.isFlipNowCommand(
                "غيّر الفيديو"));
        check("not loop chat", ContinuousTasks.parse("شو الأخبار")
                == ContinuousTasks.Kind.NONE);
        check("advance on loop/end",
                ContinuousTasks.shouldAdvance(9000, 3, false));
        check("no advance early",
                !ContinuousTasks.shouldAdvance(3000, 5, false));
        check("advance hard cap",
                ContinuousTasks.shouldAdvance(46000, 0, true));
        check("no advance while changing",
                !ContinuousTasks.shouldAdvance(9000, 1, true));

        // ---------- voice policy ----------
        check("progress silent in long task",
                !VoicePolicy.shouldSpeak(VoicePolicy.Event.PROGRESS,
                        true, false, true));
        check("chat text never read aloud",
                !VoicePolicy.shouldSpeak(VoicePolicy.Event.CHAT_TEXT,
                        false, false, false));
        check("done speaks", VoicePolicy.shouldSpeak(
                VoicePolicy.Event.DONE, true, false, false));
        check("new task speaks", VoicePolicy.shouldSpeak(
                VoicePolicy.Event.NEW_TASK, true, false, false));
        check("stopped speaks", VoicePolicy.shouldSpeak(
                VoicePolicy.Event.STOPPED, true, false, false));
        check("voice reply speaks when not long",
                VoicePolicy.shouldSpeak(VoicePolicy.Event.VOICE_REPLY,
                        false, false, true));
        check("voice reply quiet in long task",
                !VoicePolicy.shouldSpeak(VoicePolicy.Event.VOICE_REPLY,
                        true, false, true));
        check("explicit read speaks",
                VoicePolicy.shouldSpeak(VoicePolicy.Event.CHAT_TEXT,
                        true, true, false));
        check("spoken transcribed to chat",
                VoicePolicy.transcribeSpokenToChat());
        check("explicit read command",
                VoicePolicy.isExplicitReadCommand("اقرأ المحادثة"));

        // ---------- resilience ----------
        List<AppUnderstanding.El> captcha =
                new ArrayList<AppUnderstanding.El>();
        captcha.add(el("أنا لست روبوت", "", true));
        check("captcha detected, never solved",
                Resilience.isCaptcha(captcha)
                && Resilience.classifyDialog(captcha)
                        == Resilience.Dialog.CAPTCHA
                && Resilience.safeAnswer(
                        Resilience.Dialog.CAPTCHA, captcha).isEmpty());
        List<AppUnderstanding.El> perm =
                new ArrayList<AppUnderstanding.El>();
        perm.add(el("السماح للتطبيق بالوصول إلى الصور؟", "", false));
        perm.add(el("السماح", "", true));
        perm.add(el("رفض", "", true));
        check("permission dialog answered",
                Resilience.classifyDialog(perm)
                        == Resilience.Dialog.PERMISSION
                && "السماح".equals(Resilience.safeAnswer(
                        Resilience.Dialog.PERMISSION, perm)));
        List<AppUnderstanding.El> rating =
                new ArrayList<AppUnderstanding.El>();
        rating.add(el("قيّمنا بنجوم", "", false));
        rating.add(el("لاحقاً", "", true));
        check("rating dialog deferred",
                "لاحقاً".equals(Resilience.safeAnswer(
                        Resilience.classifyDialog(rating), rating)));
        List<AppUnderstanding.El> buy =
                new ArrayList<AppUnderstanding.El>();
        buy.add(el("تأكيد الشراء؟", "", false));
        buy.add(el("شراء", "", true));
        check("sensitive stays with user",
                Resilience.classifyDialog(buy)
                        == Resilience.Dialog.SENSITIVE
                && Resilience.safeAnswer(
                        Resilience.Dialog.SENSITIVE, buy).isEmpty());
        check("crash detected",
                Resilience.targetAppGone("com.lemon.lvoverseas",
                        "com.miui.home",
                        new ArrayList<AppUnderstanding.El>())
                && !Resilience.targetAppGone(
                        "com.lemon.lvoverseas",
                        "com.lemon.lvoverseas",
                        new ArrayList<AppUnderstanding.El>()));

        // ---------- media picking ----------
        List<AppUnderstanding.El> editorUi =
                new ArrayList<AppUnderstanding.El>();
        editorUi.add(el("المعرض", "", true));
        editorUi.add(el("نص", "", true));
        check("find gallery button",
                MediaPicking.findAddMedia(editorUi) != null);
        List<AppUnderstanding.El> grid =
                new ArrayList<AppUnderstanding.El>();
        grid.add(new AppUnderstanding.El("صورة قطط", "", true,
                200, 400, 220, 220));
        grid.add(new AppUnderstanding.El("فيديو سيارة BMW 0:15",
                "", true, 500, 400, 220, 220));
        grid.add(new AppUnderstanding.El("فيديو طبخ 12:40", "",
                true, 800, 400, 220, 220));
        AppUnderstanding.El pick = MediaPicking.chooseMedia(
                "فيديو سيارة", grid);
        check("chooses fitting video by relevance+duration",
                pick != null && pick.text.contains("BMW"));
        check("duration parse",
                MediaPicking.durationSeconds("0:15") == 15
                && MediaPicking.durationSeconds("1:02:30") == 3750);

        // ---------- licensed assets ----------
        check("asset kind font",
                "font".equals(AssetSources.kindOf("نزّل خط عربي")));
        check("asset kind music",
                "music".equals(AssetSources.kindOf("بدي موسيقى")));
        check("licensed hosts only",
                AssetSources.isLicensedHost(
                        "https://commons.wikimedia.org/wiki/File:X")
                && !AssetSources.isLicensedHost(
                        "https://free-mp3-download.example/x.mp3"));
        check("sources explain names source",
                AssetSources.explainAr("video", "سيارة")
                        .contains("Wikimedia"));

        System.out.println("V18Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

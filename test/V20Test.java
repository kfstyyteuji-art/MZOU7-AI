package com.teuji.mzou7agent;

import java.util.Arrays;
import java.util.List;

/**
 * v20 regression tests for the user's three real failures:
 * 1) keyboard control/key presses did not work,
 * 2) «ابحث بالانستغرام عن حساب كريستيانو رونالدو» opened his
 *    profile/followers instead of Instagram search,
 * 3) CapCut montage added one video and exported empty.
 * Pure JVM logic only.
 */
public class V20Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static AppUnderstanding.El el(String text,
                                          boolean clickable) {
        return new AppUnderstanding.El(text, "", clickable,
                100, 100, 200, 60);
    }

    public static void main(String[] args) {
        // ---------- 2) in-app search parsing ----------
        InAppSearch.Request r = InAppSearch.parse(
                "ابحث بالانستغرام عن حساب كريستيانو رونالدو");
        check("instagram search parses", r != null);
        check("instagram package", r != null
                && "com.instagram.android".equals(r.pkg));
        check("query is the name", r != null
                && r.query.contains("كريستيانو"));
        check("known handle cristiano", r != null
                && "cristiano".equals(r.handle));
        check("typed query is handle", r != null
                && "cristiano".equals(InAppSearch.typedQuery(r)));
        check("not own profile", r != null && !r.ownProfile);
        check("route is IN_APP_SEARCH",
                SystemRouter.route(
                        "ابحث بالانستغرام عن حساب كريستيانو رونالدو")
                        == SystemRouter.Route.IN_APP_SEARCH);
        check("tiktok search parses",
                InAppSearch.parse("ابحث بتيك توك عن حساب ميسي")
                        != null);
        check("web search is not in-app",
                InAppSearch.parse("ابحث على الانترنت عن رونالدو")
                        == null);
        check("no app named is not in-app",
                InAppSearch.parse("ابحث عن حساب كريستيانو") == null);
        check("own followers explicit",
                InAppSearch.parse("ابحث بمتابعيني بالانستغرام عن احمد")
                        != null
                        && InAppSearch.parse(
                                "ابحث بمتابعيني بالانستغرام عن احمد")
                                .ownProfile);

        // Forbidden targets: profile/followers/settings.
        check("profile forbidden",
                InAppSearch.isForbiddenTarget("Profile", r));
        check("followers forbidden",
                InAppSearch.isForbiddenTarget("Followers", r));
        check("settings forbidden",
                InAppSearch.isForbiddenTarget("Settings", r));
        check("search tab not forbidden",
                !InAppSearch.isForbiddenTarget("Search", r));

        // Search tab scoring: bottom magnifier wins.
        check("bottom search tab scores high",
                InAppSearch.searchTabScore("", "Search", 2200, 2400)
                        >= 100);
        check("profile tab scores zero",
                InAppSearch.searchTabScore("", "Profile", 2200, 2400)
                        == 0);

        // Screen classification: deviation detection.
        check("profile screen detected",
                InAppSearch.classify(Arrays.asList(
                        "Edit profile", "Followers", "Following"), r)
                        == InAppSearch.Screen.PROFILE);
        check("search field detected",
                InAppSearch.classify(Arrays.asList("Search"), r)
                        == InAppSearch.Screen.SEARCH_FIELD);
        check("account screen detected",
                InAppSearch.classify(Arrays.asList(
                        "cristiano", "Posts", "Follow"), r)
                        == InAppSearch.Screen.ACCOUNT);

        // Result scoring: official verified beats fan pages.
        List<String> rows = Arrays.asList(
                "cristiano.fanpage Fan page 2M followers",
                "cristiano Cristiano Ronaldo verified 660M followers",
                "cristiano_ronaldo7 500K followers");
        check("official account wins",
                InAppSearch.bestResult(rows, r) == 1);
        check("followers parse M",
                InAppSearch.parseFollowers("660M followers")
                        == 660_000_000L);
        check("followers parse arabic",
                InAppSearch.parseFollowers("٦٦٠ مليون متابع")
                        == 660_000_000L);
        check("no credible result",
                InAppSearch.bestResult(
                        Arrays.asList("random person"), r) == -1);

        // ---------- 1) keyboard key-by-key ----------
        List<String> keys = KeyboardLogic.keySequence(
                "cristiano", true);
        check("lang switch first", keys.get(0)
                .equals(KeyboardLogic.KEY_LANG));
        check("letters one by one", keys.size() == 10
                && keys.get(1).equals("c")
                && keys.get(9).equals("o"));
        List<String> ar = KeyboardLogic.keySequence(
                "كريستيانو رونالدو", true);
        check("arabic space key", ar.contains(
                KeyboardLogic.KEY_SPACE));
        check("arabic no lang switch",
                !ar.contains(KeyboardLogic.KEY_LANG));
        List<String> mixed = KeyboardLogic.keySequence(
                "BMW 2026", false);
        check("shift for capitals", mixed.contains(
                KeyboardLogic.KEY_SHIFT));
        check("numbers page for digits", mixed.contains(
                KeyboardLogic.KEY_NUMBERS));
        check("search key is enter",
                KeyboardLogic.KEY_ENTER.equals(
                        KeyboardLogic.canonicalKey("بحث")));
        check("delete key canonical",
                KeyboardLogic.KEY_DELETE.equals(
                        KeyboardLogic.canonicalKey("حذف")));
        check("readiness not enabled",
                KeyboardLogic.readiness(false, false, false, false)
                        == KeyboardLogic.Readiness.NOT_ENABLED);
        check("readiness not selected",
                KeyboardLogic.readiness(true, false, false, false)
                        == KeyboardLogic.Readiness
                                .ENABLED_NOT_SELECTED);
        check("readiness not shown",
                KeyboardLogic.readiness(true, true, false, false)
                        == KeyboardLogic.Readiness
                                .SELECTED_NOT_SHOWN);
        check("readiness ready",
                KeyboardLogic.readiness(true, true, true, true)
                        == KeyboardLogic.Readiness.READY);
        check("samsung guidance steps",
                KeyboardLogic.guidanceAr(
                        KeyboardLogic.Readiness.NOT_ENABLED,
                        "samsung").contains("الإدارة العامة"));

        // ---------- 3) montage checklist ----------
        check("montage task detected",
                MontageChecklist.isMontageTask(
                        "منتجلي فيديو على كاب كات"));
        MontageChecklist c = MontageChecklist.forTask(
                "منتجلي فيديو سيارة BMW بأغنية SEM SAIDA على CapCut");
        check("export blocked at start", !c.canExport());
        check("missing lists materials",
                c.missingAr().contains("المواد"));
        // The exact failure: add one video then export.
        c.observeAction("add_media", "سيارة",
                "أضفت العنصر المناسب من المعرض للخط الزمني");
        check("one video is not a montage", !c.canExport());
        check("export label detected",
                MontageChecklist.isExportLabel("تصدير"));
        check("export label english",
                MontageChecklist.isExportLabel("Export"));
        check("non-export label",
                !MontageChecklist.isExportLabel("مشروع جديد"));
        // Complete the checklist with real evidence.
        c.mark(MontageChecklist.Item.MATERIALS, "مواد منزلة");
        c.observeAction("new_project", "",
                "ضغطت زر المشروع الجديد وفتحت شاشة المشروع");
        c.setTimelineItems(3);
        c.observeStep("قص وترتيب المقاطع");
        c.observeLabels("audio music track");
        c.observeLabels("edit text font");
        c.observeLabels("transition effect");
        c.observeLabels("preview");
        check("complete checklist allows export", c.canExport());
        check("progress complete",
                c.progressAr().contains("مكتملة"));
        MontageChecklist c2 = MontageChecklist.forTask(
                "منتج فيديو عن قطط");
        c2.observeLabels("audio music");
        check("music tab alone is not a track",
                !c2.isDone(MontageChecklist.Item.MUSIC));
        check("instruction mentions no empty export",
                MontageChecklist.instructionAr("منتج فيديو")
                        .contains("ممنوع ضغط تصدير"));


        // ---- 4) destination constraints: manual/free/no-AI ----
        String prog = "برمجلي تطبيق على منصة مجانية وبرمجة "
                + "يدوية مش بالذكاء الاصطناعي";
        DestinationConstraints.Constraints cons =
                DestinationConstraints.parse(prog);
        check("manual parsed", cons.manual);
        check("no-ai parsed", cons.noAi);
        check("free parsed", cons.freeOnly);
        check("replit excluded by description",
                !DestinationConstraints.allowed("replit", cons));
        check("lovable excluded by description",
                !DestinationConstraints.allowed("lovable", cons));
        check("acode allowed manual",
                DestinationConstraints.allowed("acode", cons));
        check("vscode web allowed manual",
                DestinationConstraints.allowed("vscodeweb", cons));
        java.util.Set<String> none =
                new java.util.HashSet<String>();
        ToolCatalog.Tool choice =
                ExternalTools.autoChoice(prog, none);
        check("auto choice is manual editor not replit",
                choice != null && !"replit".equals(choice.id)
                        && DestinationConstraints.allowed(
                                choice.id, cons));
        java.util.List<ToolCatalog.Tool> cands =
                ExternalTools.candidatesForCategory(
                        ExternalTools.jobCategory(prog), prog, none);
        boolean anyAi = false;
        for (ToolCatalog.Tool t : cands) {
            if (DestinationConstraints.isAiBuilder(t.id)) {
                anyAi = true;
            }
        }
        check("fallbacks contain no AI builder", !anyAi
                && !cands.isEmpty());
        DestinationConstraints.Constraints excl =
                DestinationConstraints.parse(
                        "برمجلي تطبيق مش Replit");
        check("replit excluded by name",
                excl.excludedIds.contains("replit")
                        && !DestinationConstraints.allowed(
                                "replit", excl));
        ToolCatalog.Tool named = ExternalTools.autoChoice(
                "افتح Replit وبرمجلي تطبيق", none);
        check("replit when named positively",
                named != null && "replit".equals(named.id));
        check("reason announces constraint",
                DestinationConstraints.reasonAr(choice, cons)
                        .contains("يدوية"));
        check("instruction binds resume",
                DestinationConstraints.instructionAr(cons)
                        .contains("استئناف"));

        // ---- 5) Google sign-in flow ----
        java.util.List<AppUnderstanding.El> login =
                new java.util.ArrayList<AppUnderstanding.El>();
        login.add(el("تسجيل الدخول", true));
        login.add(el("المتابعة باستخدام Google", true));
        login.add(el("المتابعة بالبريد الإلكتروني", true));
        check("google button found",
                SignInFlow.googleButtonIndex(login) == 1);
        check("login classified google",
                SignInFlow.classify(login)
                        == SignInFlow.Step.GOOGLE_BUTTON);
        java.util.List<AppUnderstanding.El> picker =
                new java.util.ArrayList<AppUnderstanding.El>();
        picker.add(el("اختر حساباً", false));
        picker.add(el("Teuji user@example.com", true));
        picker.add(el("استخدام حساب آخر", true));
        check("account picker classified",
                SignInFlow.classify(picker)
                        == SignInFlow.Step.ACCOUNT_PICKER);
        check("own account row picked",
                SignInFlow.accountRowIndex(picker) == 1);
        java.util.List<AppUnderstanding.El> consent =
                new java.util.ArrayList<AppUnderstanding.El>();
        consent.add(el("يريد الوصول إلى حسابك", false));
        consent.add(el("متابعة", true));
        consent.add(el("إلغاء", true));
        check("consent classified",
                SignInFlow.classify(consent)
                        == SignInFlow.Step.CONSENT);
        java.util.List<AppUnderstanding.El> pwd =
                new java.util.ArrayList<AppUnderstanding.El>();
        pwd.add(el("أدخل كلمة المرور", false));
        pwd.add(el("المتابعة باستخدام Google", true));
        check("password is user-only",
                SignInFlow.classify(pwd)
                        == SignInFlow.Step.USER_ONLY);

        // ---- 6) wake toggle state machine ----
        check("wake need mic first",
                WakeToggleLogic.nextStep(false, false, false,
                        false, true, false)
                        == WakeToggleLogic.Step.NEED_MIC);
        check("wake need notifications",
                WakeToggleLogic.nextStep(false, false, true,
                        true, true, false)
                        == WakeToggleLogic.Step.NEED_NOTIFICATIONS);
        check("wake need teach",
                WakeToggleLogic.nextStep(false, false, false,
                        true, true, true)
                        == WakeToggleLogic.Step.NEED_TEACH);
        check("wake start when ready",
                WakeToggleLogic.nextStep(false, false, true,
                        true, true, true)
                        == WakeToggleLogic.Step.START);
        check("wake running tap turns off",
                WakeToggleLogic.nextStep(true, true, true,
                        true, true, true)
                        == WakeToggleLogic.Step.TURN_OFF);
        check("wake enabled-but-dead retries not off",
                WakeToggleLogic.nextStep(true, false, true,
                        true, true, true)
                        == WakeToggleLogic.Step.START);
        check("wake status honest when dead",
                WakeToggleLogic.statusAr(true, false, true,
                        true, "سبب", "ماس")
                        .contains("مش شغال"));
        check("wake status running invites test",
                WakeToggleLogic.statusAr(true, true, true,
                        true, "", "ماس").contains("قول الاسم"));


        // ---- 7) new chat / history / no welcome ----
        ChatHistoryLogic.Conversation cur =
                new ChatHistoryLogic.Conversation();
        cur.startedAt = 123L;
        cur.texts.add("🧑 أنت: ابحث بالانستغرام\nعن رونالدو");
        cur.kinds.add(0);
        cur.texts.add("✅ فتحت حسابه: نص:مع:نقطتين");
        cur.kinds.add(1);
        String enc = ChatHistoryLogic.encode(cur);
        ChatHistoryLogic.Conversation dec =
                ChatHistoryLogic.decode(enc);
        check("chat roundtrip texts",
                dec.texts.equals(cur.texts)
                        && dec.kinds.equals(cur.kinds));
        java.util.List<ChatHistoryLogic.Conversation> archive =
                new java.util.ArrayList<
                        ChatHistoryLogic.Conversation>();
        ChatHistoryLogic.Conversation fresh =
                ChatHistoryLogic.startNew(archive, cur, 999L);
        check("new chat is empty", fresh.isEmpty());
        check("old chat archived", archive.size() == 1
                && archive.get(0) == cur);
        check("archive title from user",
                archive.get(0).titleAr().contains("ابحث"));
        String archEnc = ChatHistoryLogic.encodeArchive(archive);
        java.util.List<ChatHistoryLogic.Conversation> archDec =
                ChatHistoryLogic.decodeArchive(archEnc);
        check("archive roundtrip", archDec.size() == 1
                && archDec.get(0).texts.equals(cur.texts));
        ChatHistoryLogic.Conversation fresh2 =
                ChatHistoryLogic.startNew(archive, fresh, 1000L);
        check("empty chat not archived", archive.size() == 1
                && fresh2.isEmpty());


        // ---- 8) ordinary talk is never a task ----
        String[] chatPhrases = {
            "انتا تحبني", "بتحبني؟", "كيفك", "شو رأيك",
            "زهقان", "ملان كتير", "تعبان اليوم", "زعلان منك",
            "اشتقتلك", "وحشتني", "شو اخبارك", "عامل ايه",
            "بحبك", "حبيبي", "شو عم تعمل", "وينك يا قلبي",
            "مبسوط اليوم", "حزين شوي", "خايف من الامتحان",
            "شو رأيك بالتصميم", "مرحبا", "صباح الخير",
            "شكرا الك", "هههه ضحكتني", "انا جوعان",
            "بدي احكي معك", "خلينا نحكي شوي", "احكيلي نكتة",
            "تنصحني بايش", "ليش هيك صار", "مين انتا",
            "بتحب القهوة", "عجبني الشكل الجديد",
        };
        for (String phrase : chatPhrases) {
            check("chat not task: " + phrase,
                    ChatIntent.classify(phrase)
                            == ChatIntent.Intent.CHAT
                    && (SystemRouter.route(phrase)
                            == SystemRouter.Route.CHAT
                        || SystemRouter.route(phrase)
                            == SystemRouter.Route.CONVERSATION));
        }
        String[] orderPhrases = {
            "افتح يوتيوب", "ابحث بالانستغرام عن حساب كريستيانو رونالدو",
            "منتجلي فيديو عن سيارة", "برمجلي تطبيق",
            "بدي تطبيق مونتاج", "نزل تطبيق رسم",
            "ابعت رسالة لأحمد", "شغل الموسيقى",
            "ممكن تفتح الانستغرام؟", "صورلي الشاشة",
            "احذف الصورة", "العب لعبة سباق",
        };
        for (String phrase : orderPhrases) {
            check("order stays order: " + phrase,
                    ChatIntent.classify(phrase)
                            == ChatIntent.Intent.ORDER
                    && SystemRouter.route(phrase)
                            != SystemRouter.Route.CHAT);
        }
        check("uncertain asks not executes",
                ChatIntent.classify(
                        "الترتيبات الجديدة بخصوص الموضوع "
                                + "الثاني والثالث والرابع")
                        == ChatIntent.Intent.UNCERTAIN);
        check("local reply loves back",
                ChatReply.localReply("انتا تحبني", "ماس")
                        .contains("بحبك"));


        // ---- 9) installed-first: truck game, not Play ----
        String truckTask = "افتح لعبة شاحنات والعبها وخلص أول مهمة";
        check("truck target parsed",
                InstalledFirst.parseTarget(truckTask)
                        .contains("شاحنات"));
        check("truck task not download",
                !InstalledFirst.wantsDownload(truckTask));
        check("explicit download detected",
                InstalledFirst.wantsDownload(
                        "نزّل لعبة شاحنات من المتجر"));
        java.util.List<String[]> installed =
                new java.util.ArrayList<String[]>();
        installed.add(new String[]{"Truck Simulator Europe",
                "com.truck.simulator"});
        installed.add(new String[]{"Grand Truck Simulator 2",
                "com.grand.truck"});
        installed.add(new String[]{"Candy Crush Saga",
                "com.candy.crush"});
        installed.add(new String[]{"يوتيوب", "com.google.youtube"});
        java.util.List<InstalledFirst.Match> truckMatches =
                InstalledFirst.rank(installed,
                        InstalledFirst.parseTarget(truckTask));
        check("installed truck game found first",
                !truckMatches.isEmpty()
                        && truckMatches.get(0).label
                                .contains("Truck"));
        check("announce names installed game",
                InstalledFirst.announceAr(truckMatches,
                        "لعبة شاحنات").contains("مثبتة"));
        check("no match does not go to store alone",
                InstalledFirst.rank(installed, "لعبة غواصات")
                        .isEmpty()
                        && InstalledFirst.announceAr(
                                new java.util.ArrayList<
                                        InstalledFirst.Match>(),
                                "لعبة غواصات")
                                .contains("ما رحت للمتجر"));
        check("arabic label matches",
                InstalledFirst.score("لعبة الشاحنات الكبيرة",
                        "com.example", "لعبة شاحنات") >= 50);
        check("route is game play",
                SystemRouter.route(truckTask)
                        == SystemRouter.Route.GAME_PLAY);

        System.out.println("V20Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

package com.teuji.mzou7agent;

/**
 * v14 natural-language system router. No feature buttons and no
 * internal creation, and — per the user's latest order — NO
 * waiting state and NO destination question: every creation
 * request starts at once, the engine picks the best installed
 * free tool (else official free site), opens it and works inside
 * it. A named tool/category is respected. "ارجعي كملي الشغل"
 * resumes the durable job from the same step. Pure Java so
 * routing is unit-tested on JVM.
 */
final class SystemRouter {

    enum Route {
        HELP, SKILLS, SKILLS_CLEAR, PROJECTS, TASKS, TOOLS, PLATFORMS,
        APPS, CONVERSATION, VOICE_ON, VOICE_OFF,
        BUBBLE_SHOW, BUBBLE_HIDE, SETTINGS, PAUSE, RESUME, CANCEL,
        STOP, EXTERNAL_NAMED, EXTERNAL_FREE, CREATION_AUTO,
        INSTALL_TOOL, TOOL_TASK, GENERAL,
        NEGATED, PHONE_TASK,
        PROJECT_MEMORY, PROJECT_MEMORY_CLEAR, TASKS_CLEAR,
        SKILL_DELETE, NAMED_OPEN,
        GAME_PLAY, GAME_STOP, GAME_RESUME, GAME_INFO, GAME_SAVE_SKILL,
        GAME_SKILLS, GAME_SKILL_DELETE, GAME_CHEAT_REFUSE,
        GAME_BACKGROUND, WINDOWS, CALL_TALK, CALL_ANSWER, CALL_END,
        SPEAKER_ON, SPEAKER_OFF, CATEGORY_OPEN, CHAT,
        IN_APP_SEARCH
    }

    private SystemRouter() {}

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    private static boolean is(String t, String... exact) {
        for (String n : exact) {
            if (t.equals(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    static Route route(String raw) {
        return route(raw, false);
    }

    static Route route(String raw, boolean hasPending) {
        return route(raw, "", null);
    }

    static Route route(String raw, String ignoredTask) {
        return route(raw, ignoredTask, null);
    }

    /**
     * Legacy parameters are ignored (v14): there is no
     * waiting-for-destination state, so ordinary commands can never
     * be hijacked and creation never waits for an answer.
     */
    static Route route(String raw, String ignoredTask,
                       String ignoredCategory) {
        if (raw == null || raw.trim().isEmpty()) return Route.GENERAL;
        String t = CommandParser.normalize(raw);

        // Task controls first: they must never be swallowed as tasks.
        if (has(t, "وقف المهمه مؤقت", "ايقاف مؤقت", "اوقف مؤقتا",
                "pause")) return Route.PAUSE;
        if (has(t, "ارجعي كملي الشغل", "ارجع كمل الشغل",
                "ارجعي كمل الشغل", "كملي الشغل", "كمل الشغل",
                "كمل المهمه", "كملي المهمه", "استأنف المهمه",
                "استئناف المهمه", "كمل من وين وقفت",
                "ارجع كمّل", "ارجعي كمّلي", "resume")
                || is(t, "كمل", "كمّل", "كملي", "كمّلي")) {
            return Route.RESUME;
        }
        if (has(t, "الغي المهمه", "الغاء المهمه", "انسى المهمه",
                "الغي الشغل", "cancel task")) {
            return Route.CANCEL;
        }
        if (is(t, "وقف", "اوقف", "ايقاف", "stop")
                || StopLock.isStopCommand(raw)) return Route.STOP;

        // Help / capabilities as conversation text, never buttons.
        if (is(t, "مساعده", "help", "شو بتقدر تعمل", "شو بتعرف تعمل",
                "شو قدراتك", "قدراتك", "امكانياتك", "شو المزايا",
                "شو فيك تعمل", "شو بتسوي", "عرفني عليك")) {
            return Route.HELP;
        }

        // v12 game commands before generic skills: "شو مهاراتك
        // بالألعاب" is game skills, not learned task skills.
        GameEngine.Cmd gameCmd = GameEngine.parseCommand(raw);
        switch (gameCmd) {
            case CHEAT_REFUSE: return Route.GAME_CHEAT_REFUSE;
            case BACKGROUND_PLAY: return Route.GAME_BACKGROUND;
            case STOP_PLAY: return Route.GAME_STOP;
            case RESUME_PLAY: return Route.GAME_RESUME;
            case PLAY: return Route.GAME_PLAY;
            case GAME_INFO: return Route.GAME_INFO;
            case SAVE_SKILL: return Route.GAME_SAVE_SKILL;
            case SHOW_SKILLS: return Route.GAME_SKILLS;
            case DELETE_SKILL: return Route.GAME_SKILL_DELETE;
            default: break;
        }

        // System information surfaces (answered in chat/log).
        if (has(t, "امسح المهارات", "امسح مهاراتي", "احذف المهارات",
                "نسي المهارات")) return Route.SKILLS_CLEAR;
        if (has(t, "احذف مهاره", "امسح مهاره", "احذف المهاره",
                "امسح المهاره")) return Route.SKILL_DELETE;
        if (has(t, "مهاراتك", "مهاراتي المتعلمه", "شو تعلمت",
                "المهارات المتعلمه")) return Route.SKILLS;
        if (has(t, "امسح ذاكره المشاريع", "احذف ذاكره المشاريع",
                "مسح ذاكره المشاريع")) {
            return Route.PROJECT_MEMORY_CLEAR;
        }
        if (has(t, "ذاكره المشاريع", "شو ذاكره مشاريعي",
                "ذاكره مشاريعي")) return Route.PROJECT_MEMORY;
        if (has(t, "امسح سجل المهام", "احذف سجل المهام",
                "امسح مهامي المحفوظه", "مسح سجل التنفيذ")) {
            return Route.TASKS_CLEAR;
        }
        if (has(t, "مشاريعي", "المشاريع المحفوظه", "مهامي الخارجيه")
                || is(t, "ملفاتي", "شو ملفاتي", "افتح ملفاتي")) {
            return Route.PROJECTS;
        }
        if (has(t, "مهامي المحفوظه", "سجل التنفيذ", "شو مهامي",
                "قائمه المهام", "شو الشغل", "شو المهمه المعلقه",
                "شو المعلقه")) return Route.TASKS;
        if (has(t, "كتالوج الادوات", "ادواتك", "شو الادوات",
                "الادوات الرسميه", "شو عندك ادوات")) return Route.TOOLS;
        if (has(t, "شو التطبيقات المثبته", "قائمه التطبيقات",
                "التطبيقات المثبته عندي", "شو عندي تطبيقات")) {
            return Route.APPS;
        }
        if (ExternalTools.named(raw) == null
                && has(t, "منصاتك", "شو المنصات",
                        "المنصات اللي بتعرفها", "شو بتعرف منصات",
                        "قائمه المنصات", "افتح منصه", "افتح المنصات",
                        "وريني المنصات", "شو المواقع",
                        "مواقع البرمجه")) {
            return Route.PLATFORMS;
        }

        // v12 game play / windows / call speech: engine capabilities
        // by natural command, never feature buttons. Cheat requests
        // (rays/wallhack/aimbot) refuse with a lawful alternative.
        if (has(t, "احكي بالمكالمه", "احكي بالمكالمة", "تكلم بالمكالمه",
                "احكي باللعبه", "احكي باللعبة", "وضع المكالمه",
                "رد علي بالمكالمه", "احكي معي بالمكالمه")) {
            return Route.CALL_TALK;
        }
        if (has(t, "رد على المكالمه", "رد عالمكالمه", "جاوب المكالمه",
                "اقبل المكالمه")) return Route.CALL_ANSWER;
        if (has(t, "انهي المكالمه", "سكر المكالمه", "اقفل المكالمه",
                "انهاء المكالمه")) return Route.CALL_END;
        if (has(t, "شغل السبيكر", "شغل مكبر الصوت", "فعل السبيكر")) {
            return Route.SPEAKER_ON;
        }
        if (has(t, "طفي السبيكر", "اطفي مكبر الصوت", "وقف السبيكر")) {
            return Route.SPEAKER_OFF;
        }
        if (has(t, "افتح نافذتين", "نافذتين", "شاشه مقسومه",
                "شاشة مقسومة", "قسم الشاشه", "بدل النافذه",
                "بدّل النافذة", "النوافذ الاخيره", "صوره داخل صوره",
                "صورة داخل صورة", "نافذه عائمه", "افتح نافذه")) {
            return Route.WINDOWS;
        }

        // Voice as a system capability, not a button.
        if (has(t, "محادثه صوتيه", "احكي معي صوت", "كلميني صوت",
                "تحدث معي", "شغل الصوت واحكي")) {
            return Route.CONVERSATION;
        }
        if (has(t, "فعل الصوت", "شغل الصوت", "تفعيل الصوت")) {
            return Route.VOICE_ON;
        }
        if (has(t, "وقف الصوت", "اطفي الصوت", "اوقف الصوت المستقل",
                "اسكت")) return Route.VOICE_OFF;

        // Bubble + app settings (system necessities).
        if (has(t, "شغل الفقاعه", "اظهر الفقاعه", "افتح الفقاعه")) {
            return Route.BUBBLE_SHOW;
        }
        if (has(t, "اخفي الفقاعه", "خبي الفقاعه", "وقف الفقاعه",
                "اطفي الفقاعه", "سكر الفقاعه")) return Route.BUBBLE_HIDE;
        if (is(t, "الاعدادات", "اعدادات التطبيق", "افتح الاعدادات",
                "افتح اعدادات التطبيق", "settings")) {
            return Route.SETTINGS;
        }

        // v20: «ابحث بالانستغرام عن حساب كريستيانو رونالدو» is
        // the app's own search tab, deterministically — never
        // free model planning (which opened his profile and
        // followers), never web search.
        if (InAppSearch.isInAppSearch(raw)) {
            return Route.IN_APP_SEARCH;
        }

        // Negation opens nothing: "لا تفتح Lovable",
        // "ما بدي محرر مجاني" get a confirmation, not an opening.
        if (ExternalTools.isNegatedOpen(raw)) return Route.NEGATED;

        // v20: ordinary talk is conversation before any tool/
        // phone/category route can hijack it («انتا تحبني»,
        // «بدي احكي معك»). Only executable orders proceed.
        if (ChatIntent.classify(raw) == ChatIntent.Intent.CHAT) {
            return Route.CHAT;
        }

        // Search about a tool is a search, not an opening:
        // "ابحث على الانترنت عن CapCut".
        if (ExternalTools.isWebSearchIntent(raw)) {
            return Route.TOOL_TASK;
        }

        // Downloading content FROM a tool is not installing it:
        // "نزّل فيديو من CapCut" stays with the general agent inside
        // the tool the user named.
        if (ExternalTools.isDownloadFromTool(raw)) {
            return Route.GENERAL;
        }

        // Phone tools by natural command (pickers, APK install,
        // app info, Shizuku, share/SMS/call drafts).
        if (PhoneTools.parseCommand(raw) != null) {
            return Route.PHONE_TASK;
        }

        // Explicit free-editor / you-choose: pick and open at once.
        if (ExternalTools.asksFreeTool(raw)
                || ExternalTools.isYouChoose(raw)) {
            return Route.EXTERNAL_FREE;
        }

        // Category order: bare open obeys at once; with creation
        // content it starts the work in that category immediately.
        String catOpen = ExternalTools.categoryOpenCategory(raw);
        if (catOpen != null && ExternalTools.named(raw) == null) {
            if (!ExternalTools.isBareCategoryOpen(raw)
                    && ExternalTools.isCreationRequest(raw)) {
                return Route.CREATION_AUTO;
            }
            return Route.CATEGORY_OPEN;
        }
        // Bare category phrase alone ("تطبيق مونتاج") opens it.
        if (ExternalTools.isCategoryAnswer(raw)
                && ExternalTools.named(raw) == null
                && !has(t, "اعمل", "صمم", "برمج", "منتج", "بدي",
                        "عايز", "ودي", "نزل", "ابحث", "اكتب",
                        "حرر", "قص")
                && t.split(" ").length <= 2
                && (t.split(" ").length == 1
                        || ExternalTools.categoryPhraseCategory(raw)
                                != null)) {
            return Route.CATEGORY_OPEN;
        }

        // Explicitly named creation tool: respected exactly.
        ToolCatalog.Tool named = ExternalTools.named(raw);
        if (named != null && ChatIntent.isConversation(raw)) {
            return Route.CHAT;
        }
        if (named != null) {
            if (has(t, "نزل", "تنزيل", "ثبت", "تثبيت", "حمل",
                    "تحميل")) {
                return Route.INSTALL_TOOL;
            }
            if (ExternalTools.isCreationRequest(raw)) {
                return Route.EXTERNAL_NAMED;
            }
            return Route.NAMED_OPEN;
        }

        // Download-a-tool and bare web search, said naturally.
        if (has(t, "نزل", "تنزيل", "حمل", "تحميل")
                && has(t, "اداه", "ادوات", "برنامج رسمي")) {
            return Route.TOOL_TASK;
        }
        if ((t.startsWith("ابحث") || t.startsWith("ابحثلي"))
                && !has(t, "في الواتس", "في الانستا", "في التطبيق",
                        "في المحادثه", "داخل", "في يوتيوب",
                        "في تيك توك")) {
            return Route.TOOL_TASK;
        }

        // v16: ordinary talk is conversation, never a task.
        // Questions/greetings/feelings/opinions get a natural
        // reply; only executable orders reach the task engine.
        if (ChatIntent.isConversation(raw)) return Route.CHAT;

        // v14: creation starts NOW. The engine chooses the best
        // installed free tool, else the official free site, opens
        // it and works inside it. No question, no waiting state.
        if (ExternalTools.isCreationRequest(raw)) {
            return Route.CREATION_AUTO;
        }

        if (CoreHub.looksLikeToolTask(raw)) return Route.TOOL_TASK;
        return Route.GENERAL;
    }

    /** Capabilities as plain conversation text with examples. */
    static String helpText() {
        return "أنا MZOU/7 AI. أنا ما ببرمج ولا بمنتج ولا بصمم "
                + "جواتي؛ الشغل بيصير بالأداة الخارجية المناسبة، "
                + "وأنا بختارها وبفتحها وبشتغل جواتها فوراً دون "
                + "ما أسألك وين نشتغل ودون أي انتظار:\n"
                + "• إنشاء مباشر: «منتج فيديو عن قطط»، «اعملي "
                + "لعبة ثعبان»، «صمم شعار لمحلي»، «برمج موقع "
                + "مطعم» — بختار أنسب تطبيق مثبت مجاني أولاً، "
                + "وإلا موقعاً رسمياً مجانياً، وبفتحه وبنقل وصفك "
                + "وبكمل جواته. وإذا سمّيت أداة («على CapCut») "
                + "بحترمها، وإذا قلت «افتح تطبيق مونتاج» بنفّذ "
                + "فوراً\n"
                + "• إكمال الشغل: كل شغل محفوظ بمراحله وخطوته. "
                + "إذا وقف عند خطأ أو حد نموذج أو شاشة غريبة، "
                + "بجرّب بديلاً لحالي؛ وإذا قلت «ارجعي كملي "
                + "الشغل» برجع لنفس الأداة ونفس النقطة وبكمل. "
                + "الشغل بيكمل بالطابور واحد ورا الثاني، وبيستأنف "
                + "بعد إعادة فتح التطبيق أو الجهاز قدر ما بيسمح "
                + "أندرويد والبطارية — ما في وعد مطلق إن النظام "
                + "ما يوقفني إذا أغلقتني قسراً\n"
                + "• نماذج مجانية كثيرة بسلسلة سقوط: إذا نموذج "
                + "وصل حدّه أو بطّأ، بنتقل لنموذج/مزود مجاني "
                + "ثاني لحالي حتى ما ينقطع الشغل، والسجل بيبين "
                + "أي نموذج شغال هلا\n"
                + "• تحكم بالهاتف: «افتحلي الواتس وابعت لأحمد إني "
                + "جاي»، «افتح يوتيوب»، «نزّل لتحت»\n"
                + "• بحث وإنترنت: «ابحث في الانترنت عن أفضل محرك "
                + "ألعاب مجاني وقارن بينهم»\n"
                + "• هاتف: «اختار ملف»، «اختار صورة»، «ثبّت APK»، "
                + "«معلومات تطبيق الواتس»، «خطوات Shizuku»، "
                + "«شارك هالنص: …»\n"
                + "• معلومات: «شو مهاراتك؟»، «شو مشاريعي؟»، "
                + "«شو مهامي؟»، «شو المنصات؟»\n"
                + "• اسمي «سبعة» افتراضياً؛ ناديني «يا سبعة، "
                + "اضبطي منبه 7 الصبح» أو «يا سبعة اتصلي بأحمد» "
                + "داخل المحادثة الصوتية/اللوحة وبنفّذ وبخبرك بس "
                + "أخلّص. غيّر اسمي بـ«سمّي حالك X». وإذا فعّلت "
                + "«نداء الاسم» من ⚙️ وعلّمتني صوت الاسم، برد "
                + "عليك حتى والتطبيق مسكّر: المحرك بيضل نايم "
                + "ومستمع صغير بس بينتظر الاسم محلياً بإشعار "
                + "ظاهر وزر إيقاف، وبيصحى بس تناديني\n"
                + "• صوت: «احكي معي صوت»، «فعّل الصوت المستقل»، "
                + "«وقف الصوت» — محادثة سريعة برد قصير أولاً ونطق "
                + "جملة جملة ومقاطعة فورية إذا حكيت\n"
                + "• نوافذ ومكالمات: «افتح نافذتين»، «شاشة "
                + "مقسومة»، «بدّل النافذة»، «احكي بالمكالمة»، "
                + "«رد على المكالمة»، «شغّل السبيكر» — كلامي "
                + "بالمكالمة/اللعبة بيطلع من مكبر الصوت وبيلقطه "
                + "الميكروفون فعلياً، لأن أندرويد ما بيسمح بحقن "
                + "صوت داخل المكالمة\n"
                + "• لعب مشروع: افتح لعبة فردية وقل «العب بدالي» "
                + "— ببحث عنها وبحفظ مهارتها وبلعب بمؤشرات بدل "
                + "الأسهم، و«وقف اللعب» و«كمّل اللعب». ما في "
                + "أشعة/وول هاك/أيم بوت ولا لعب تنافسي أونلاين "
                + "بدالك (غش وبيعرّض حسابك للبان)، وما في لعب "
                + "خفي بالخلفية لأن أندرويد بيوقف اللعبة — بكمل "
                + "فور ما ترجع لها\n"
                + "• تحكم بالشغل: «ارجعي كملي الشغل»، «وقف "
                + "المهمة مؤقتاً»، «الغي المهمة»، «شو مهامي؟»\n"
                + "تسجيل الدخول وكلمات المرور والكابتشا والدفع "
                + "والنشر بيضلوا بإيدك؛ بوقف عندهم وبطلب ضغطتك "
                + "وبعدين بكمل لحالي.";
    }
}

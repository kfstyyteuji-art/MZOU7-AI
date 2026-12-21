package com.teuji.mzou7agent;

/**
 * v16 intent split: ordinary conversation vs an executable order.
 * The user complained that plain talk ("لما احكي معو ما اطلب منو
 * مهما احكي معو بفكرها مهما") was treated as a task. Pure Java,
 * unit-tested with Levantine/Jordanian dialect phrases.
 *
 * Rule of thumb: an order carries an imperative verb or a
 * "بدي/عايز/ودي + action" shape, or names an app/tool to act in.
 * Questions, greetings, feelings, opinions and small talk are
 * conversation and get a natural reply, never the task engine.
 */
final class ChatIntent {

    private ChatIntent() {}

    // Imperative / action verbs (normalized forms). Presence of one
    // of these as a word start means "do something".
    private static final String[] ACTION_VERBS = {
        "افتح", "افتحلي", "افتحي", "سكر", "اغلق", "اقفل", "شغل",
        "طفي", "اطفي", "فعل", "عطل", "ابعت", "ارسل", "ابعث",
        "اتصل", "اتصلي", "كلم", "اضبط", "حط", "حطي", "ضيف",
        "احذف", "امسح", "نزل", "نزلي", "حمل", "ثبت", "منتج",
        "تنمتجلي", "تمنتجلي", "منتجلي", "سويلي", "شغلي",
        "صمم", "برمج", "اعمل", "اعملي", "سوي", "سوّي", "اكتب",
        "اكتبلي", "ارسم", "صور", "العب", "ابحث", "دور", "دوّر",
        "اشتري", "اطلب", "احجز", "انشر", "شارك", "ارفع", "قص",
        "حرر", "عدل", "صلح", "ترجم", "لخص", "احسب", "حول",
        "شوفلي", "وريني", "جيب", "جيبلي", "خد", "خذ", "روح",
        "ادخل", "اطلع", "انزل", "اصعد", "مرر", "اضغط", "اكبس",
        "سجل", "اشتغل", "اشتغلي", "صورلي", "اقرأ", "اقرا", "شغللي", "وقف", "اوقف",
        "كمل", "كملي", "الغي", "ابدأ", "ابدا", "خلص", "جهز",
        "رتب", "نظم", "غير", "بدل", "سمي", "سمّي", "ذكرني",
        "فيقني", "صحيني", "نبهني", "open", "close", "send",
        "call", "play", "search", "download", "install", "make",
        "create", "design", "write", "draw", "edit", "buy"
    };

    // "I want ..." only counts as an order when what follows is an
    // action or a thing to produce/open, not a feeling/opinion.
    private static final String[] WANT_WORDS = {
        "بدي", "بدّي", "عايز", "عاوز", "ودي", "بدك", "اريد",
        "أريد", "حابب", "حابّة", "نفسي"
    };
    private static final String[] WANT_ACTIONS = {
        "افتح", "منتج", "صمم", "برمج", "اعمل", "سوي", "نزل",
        "ابعت", "اتصل", "العب", "اكتب", "ارسم", "فيديو",
        "لعبه", "لعبة", "موقع", "تطبيق", "صوره", "صورة",
        "شعار", "اغنيه", "أغنية", "منبه", "تذكير", "مكالمه",
        "مكالمة", "رساله", "رسالة", "اشتري", "احجز", "ابحث",
        "ترجم", "لخص", "محادثه صوتيه", "محادثة صوتية"
    };

    private static final String[] QUESTION_STARTS = {
        "شو", "ليش", "ليه", "كيف", "متى", "ايمتى", "وين", "مين",
        "هل", "شقد", "قديش", "كم", "ايش", "إيش", "شو رأيك",
        "شو رايك", "بتعرف", "بتقدر", "فيك", "معقول", "صح",
        "what", "why", "how", "when", "where", "who", "is",
        "are", "can you tell", "do you"
    };

    private static final String[] CHAT_PHRASES = {
        "مرحبا", "هلا", "اهلا", "أهلا", "السلام عليكم",
        "صباح الخير", "مسا الخير", "مساء الخير", "كيفك",
        "كيف حالك", "شو اخبارك", "شو أخبارك", "عامل ايه",
        "تمام", "الحمد لله", "مبسوط", "زعلان", "تعبان",
        "ممل", "زهقان", "ملان", "جوعان", "عطشان", "نعسان", "بحبك",
        "تحبني", "بتحبني", "حبني", "حبيبي", "حبيبتي", "عشقان",
        "اشتقتلك", "اشتقت لك", "وحشتني", "فقدتك", "زعلان منك",
        "مبسوط منك", "فرحان", "سعيد", "حزين", "مضايق", "خايف",
        "قلقان", "متوتر", "عصبي", "معصب", "مرتاح", "مروق",
        "شو رايك", "شو رأيك", "رايك شو", "بتحب", "بتكره",
        "احبك", "أحبك", "اكرهك", "صديقي", "رفيقي", "يا قلبي",
        "انتا", "انت", "انتي", "شو بتعمل", "شو عم تعمل",
        "وينك", "شو صار", "احكيلي عنك", "عرفني عنك",
        "شكرا", "شكراً", "يسلمو", "يعطيك العافيه",
        "يعطيك العافية", "ههه", "هههه", "ضحكتني", "حلو",
        "رائع", "ممتاز", "زفت", "مش حلو", "عجبني", "ما عجبني",
        "رأيي", "برأيي", "نفسي", "أنا", "انا", "بحس", "حاسس", "فكرت", "تذكرت",
        "امبارح", "مبارح", "اليوم كان", "صار معي", "حصل معي",
        "بدي احكي", "بدي أحكي", "خلينا نحكي", "احكيلي قصه",
        "احكيلي قصة", "احكيلي نكته", "احكيلي نكتة",
        "شو رأيك", "شو رايك", "تنصحني", "شو بتنصحني",
        "hello", "hi", "hey", "thanks", "thank you",
        "how are you", "good morning", "good night"
    };

    enum Intent { CHAT, ORDER, UNCERTAIN }

    /**
     * v20 root fix: «انتا تحبني» was treated as a task because
     * any short phrase counted as shorthand order. Now short
     * phrases are orders only with a real action/app/tool/
     * creation noun; feelings/questions/opinions are chat;
     * genuinely ambiguous text is UNCERTAIN and the caller asks
     * one short question instead of executing a task.
     */
    static Intent classify(String raw) {
        if (raw == null || raw.trim().isEmpty()) return Intent.CHAT;
        String t = CommandParser.normalize(raw).trim();
        boolean action = hasActionVerb(t);
        boolean question = raw.contains("؟") || raw.contains("?")
                || startsWithAny(t, QUESTION_STARTS);
        // v30: greetings + personal questions are ALWAYS chat,
        // checked before every handler («مرحبا كيف حالك انت
        // من وين» became a task on the user's phone).
        if (isGreetingOrPersonal(t)) return Intent.CHAT;
        boolean wantAction = startsWithAny(t, WANT_WORDS)
                && containsAny(t, WANT_ACTIONS)
                && !containsAny(t, "احكي", "نحكي", "احكيلك");
        if (containsAny(t, "ممكن تفتح", "ممكن تبعت", "ممكن تعمل",
                "ممكن تصمم", "ممكن تمنتج", "بتقدر تفتح",
                "فيك تفتح", "تقدر تفتح", "can you open",
                "can you send", "can you make", "can you create")) {
            return Intent.ORDER;
        }
        if (startsWithAny(t, ACTION_VERBS)) return Intent.ORDER;
        if (wantAction && !question) return Intent.ORDER;
        // Feelings / opinions / personal talk win over nouns.
        if (containsAny(t, "تحبني", "بتحبني", "بحبك", "احبك",
                "اشتقت", "وحشتني", "زهقان", "ملان", "تعبان",
                "زعلان", "مبسوط", "حزين", "خايف", "قلقان",
                "شو رايك", "شو رأيك", "كيفك", "كيف حالك",
                "شو اخبارك", "عامل ايه", "بحب", "بكره",
                "عجبني", "ما عجبني", "حاسس", "بحس")) {
            return Intent.CHAT;
        }
        if (question) return Intent.CHAT;
        // Bare destination / you-choose shorthand is an order:
        // «CapCut», «يوتيوب», «على CapCut», «أنت اختر».
        if (ExternalTools.named(raw) != null
                || ExternalTools.isYouChoose(raw)
                || CommandParser.resolveApp(raw) != null) {
            return Intent.ORDER;
        }
        if ((t.startsWith("على ") || t.startsWith("علي "))
                && t.split(" ").length <= 3) {
            return Intent.ORDER;
        }

        if (containsAny(t, CHAT_PHRASES) && !action) {
            return Intent.CHAT;
        }
        if (action) return Intent.ORDER;
        if (t.startsWith("http") || t.contains("www.")) {
            return Intent.ORDER;
        }
        if (containsAny(t, "شعار", "فيديو", "لعبه", "موقع",
                "تطبيق", "صوره", "اغنيه", "مونتاج", "برمجه")
                && t.split(" ").length <= 4) {
            return Intent.ORDER;
        }
        // Short Latin name = app/tool shorthand («My Editor Pro»).
        if (t.matches("[a-z0-9 .+-]{2,40}")
                && t.split(" ").length <= 3
                && !containsAny(t, "hello", "hi", "hey",
                        "thanks", "thank you", "how are you",
                        "good morning", "good night", "love you")) {
            return Intent.ORDER;
        }
        // Short unknown phrase: talk, never a guessed task.
        if (t.split(" ").length <= 3) return Intent.CHAT;
        return Intent.UNCERTAIN;
    }

    /** Greeting / personal question, never a task. */
    static boolean isGreetingOrPersonal(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw).trim();
        if (t.isEmpty()) return false;
        boolean explicitOrder = startsWithAny(t, ACTION_VERBS)
                || containsAny(t, "ممكن تفتح", "بتقدر تفتح",
                        "can you open", "can you send");
        if (explicitOrder) return false;
        if (containsAny(t, "انت من وين", "انتي من وين",
                "من وين انت", "من وين انتي", "مين انت",
                "مين انتي", "شو اسمك", "اسمك شو",
                "عرفني عنك", "احكيلي عنك", "شو انت",
                "where are you from", "who are you",
                "what is your name")) {
            return true;
        }
        boolean greeting = startsWithAny(t, new String[]{
                "مرحبا", "هلا", "اهلا", "السلام عليكم",
                "صباح الخير", "مسا الخير", "مساء الخير",
                "hello", "hi", "hey", "good morning",
                "good evening"});
        if (greeting && !actionVerbInside(t)) return true;
        return containsAny(t, "كيف حالك", "كيفك",
                "شو اخبارك", "عامل ايه", "how are you")
                && !actionVerbInside(t);
    }

    private static boolean actionVerbInside(String t) {
        return hasActionVerb(t);
    }

    static String clarifyAr(String raw) {
        return "بدك نحكي عنها ولا أنفّذها كمهمة؟ قلّي بكلمة "
                + "وبمشي على قصدك.";
    }

    /** True when the text is conversation, not an order. */
    static boolean isConversation(String raw) {
        return classify(raw) != Intent.ORDER;
    }

    private static boolean legacyIsConversation(String raw) {
        if (raw == null) return true;
        String t = CommandParser.normalize(raw).trim();
        if (t.isEmpty()) return true;

        // normalize() strips ؟/? to spaces: check the raw text.
        boolean question = raw.contains("؟") || raw.contains("?")
                || startsWithAny(t, QUESTION_STARTS);
        boolean action = hasActionVerb(t);
        boolean wantAction = startsWithAny(t, WANT_WORDS)
                && containsAny(t, WANT_ACTIONS)
                && !containsAny(t, "احكي", "أحكي", "نحكي", "احكيلك");

        // Polite orders: "ممكن تفتح يوتيوب؟" is an order.
        if (containsAny(t, "ممكن تفتح", "ممكن تبعت", "ممكن تعمل",
                "ممكن تصمم", "ممكن تمنتج", "بتقدر تفتح",
                "فيك تفتح", "تقدر تفتح", "can you open",
                "can you send", "can you make", "can you create")) {
            return false;
        }
        // Feelings/opinions about a thing are talk, even when the
        // thing is a creation noun: "بحب فيديوهات السيارات".
        if (!action && containsAny(t, "بحب", "بكره", "عجبني",
                "ما عجبني", "بعشق", "بفضل")) {
            return true;
        }
        // Bare shorthand (app/tool/creation noun, URL) is an
        // order/destination, not small talk: "CapCut", "يوتيوب",
        // "شعار لمحلي", a link.
        if (!question && !containsAny(t, CHAT_PHRASES)
                && (t.startsWith("http") || t.contains("www.")
                || containsAny(t, "شعار", "فيديو", "لعبه",
                        "موقع", "تطبيق", "صوره", "اغنيه")
                || t.split(" ").length <= 3)) {
            return false;
        }
        // Explicit order shapes win even inside a question mark:
        // "افتح يوتيوب؟" is still an order to open.
        if (action && !question) return false;
        if (wantAction && !question) return false;
        if (action && question && startsWithAny(t, ACTION_VERBS)) {
            return false;
        }
        // Questions are conversation (answered, not executed),
        // unless they are really "can you open X" style orders.
        if (question) {
            if (containsAny(t, "بتقدر تفتح", "فيك تفتح",
                    "تقدر تفتح", "ممكن تفتح", "ممكن تبعت",
                    "ممكن تعمل", "ممكن تصمم", "ممكن تمنتج",
                    "can you open", "can you send",
                    "can you make", "can you create")) {
                return false;
            }
            return true;
        }
        if (containsAny(t, CHAT_PHRASES) && !action) return true;
        // Short talk with no action verb: conversation.
        if (!action && !wantAction) return true;
        return false;
    }

    private static boolean hasActionVerb(String t) {
        String padded = " " + t + " ";
        for (String v : ACTION_VERBS) {
            String n = CommandParser.normalize(v);
            if (padded.contains(" " + n + " ")
                    || padded.contains(" " + n + "،")
                    || t.startsWith(n + " ") || t.equals(n)) {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWithAny(String t, String[] starts) {
        for (String s : starts) {
            String n = CommandParser.normalize(s);
            if (t.equals(n) || t.startsWith(n + " ")
                    || t.startsWith(n + "،")) return true;
        }
        return false;
    }

    private static boolean containsAny(String t, String... needles) {
        for (String s : needles) {
            if (t.contains(CommandParser.normalize(s))) return true;
        }
        return false;
    }
}

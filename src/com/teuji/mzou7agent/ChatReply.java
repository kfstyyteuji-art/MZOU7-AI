package com.teuji.mzou7agent;

import android.content.Context;

/**
 * v16 ordinary conversation reply: natural chat, never a task.
 * Greetings/small talk answer instantly on-device; anything else
 * goes to the model with persona + custom prompt + recent
 * context. Provider/model names never surface here.
 */
final class ChatReply {

    private ChatReply() {}

    interface Callback {
        void onReply(String text);
    }

    /** Instant local reply for pure small talk, else "". */
    static String localReply(String raw, String name) {
        if (raw == null) return "";
        String t = CommandParser.normalize(raw).trim();
        if (t.isEmpty()) return "";
        // v26 identity: company MASS, engine Lover Up.
        String identity = LoverUp.identityReply(raw);
        if (!identity.isEmpty()) return identity;
        if (contains(t, "من وين", "مين انت", "شو اسمك",
                "where are you from", "who are you")) {
            return "هلا أخوي، أنا تمام الحمد لله. أنا "
                    + "مساعدك من شركة MASS، عايش هون بهاتفك "
                    + "وجاهز أحكي معك وأنفّذ شغلك. أنت كيفك؟";
        }
        if (contains(t, "كيفك", "كيف حالك", "شو اخبارك",
                "شو أخبارك", "عامل ايه", "how are you")) {
            return "أنا تمام الحمد لله، جاهزة ومبسوطة إني بحكي "
                    + "معك. أنت كيفك اليوم؟";
        }
        if (contains(t, "مرحبا", "هلا", "اهلا", "أهلا",
                "السلام عليكم", "صباح الخير", "مسا الخير",
                "مساء الخير", "hello", "hi", "hey")
                && t.length() <= 30) {
            return AssistantPersona.greeting(name)
                    + " شو حابب نحكي أو نعمل اليوم؟";
        }
        if (contains(t, "شكرا", "شكراً", "يسلمو",
                "يعطيك العافيه", "يعطيك العافية", "thank")) {
            return "العفو، هاد واجبي. أي شي ثاني أنا هون.";
        }
        if (contains(t, "تحبني", "بتحبني", "احبك", "أحبك")) {
            return "أكيد بحبك وبحب شغلنا سوا يا Teuji، أنت "
                    + "صاحبي وشريكي بالبناء. شو حابب نحكي أو "
                    + "نعمل هلا؟";
        }
        if (contains(t, "بحبك")) {
            return "وأنا بحب شغلنا سوا. خلينا نكمل ونعمل شي "
                    + "حلو اليوم.";
        }
        EmotionSense.Mood mood = EmotionSense.detect(raw);
        if (mood != EmotionSense.Mood.NONE) {
            return EmotionSense.replyAr(mood, "");
        }
        return "";
    }

    private static boolean contains(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    /** Fresh-info asks get a live web search first. */
    static boolean needsFreshInfo(String raw) {
        if (raw == null) return false;
        // v29: prayer/fasting/holiday times and dates are live.
        if (ReligionSense.needsFreshData(raw)) return true;
        String t = CommandParser.normalize(raw);
        String[] marks = {"اخبار", "أخبار", "اليوم", "هلا",
                "الان", "الآن", "سعر", "اسعار", "أسعار",
                "طقس", "نتيجه", "نتيجة", "مباراه", "مباراة",
                "ابحث", "دور على", "شو صار", "اخر", "آخر",
                "جديد", "2026", "2025"};
        for (String m : marks) {
            if (t.contains(CommandParser.normalize(m))) {
                return true;
            }
        }
        return false;
    }

    interface VoiceCallback {
        void onFirstSentence(String sentence);
        void onReply(String text);
    }

    /**
     * v30 live voice turn: short natural reply, first complete
     * sentence handed to TTS while the rest still streams, so
     * speech starts fast and the dialogue flows back and forth.
     */
    static void replyVoice(final Context ctx, final String raw,
                           final VoiceCallback cb) {
        String local = localReply(raw, AssistantPersona.name(ctx));
        if (!local.isEmpty()) {
            AssistantPersona.recordExchange(ctx, raw, local);
            cb.onReply(local);
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                LanguageSense.Lang lang =
                        PlatformSettings.replyLanguageFor(ctx, raw);
                String system = PlatformSettings.systemPrompt(ctx)
                        + "\nمحادثة صوتية حية: رد قصير طبيعي "
                        + "جملة أو جملتين بس، بلهجة المستخدم، "
                        + "بلا قوائم وبلا شرح طويل، وكأنك "
                        + "صاحبه بيحكي معه. لا تذكر نماذج أو "
                        + "مزودين.\n"
                        + LanguageSense.promptInstruction(lang);
                String context = AssistantPersona
                        .recentContext(ctx);
                String user = (context.isEmpty() ? ""
                        : "سياق قريب:\n" + context + "\n\n")
                        + "المستخدم: " + raw;
                final StringBuilder acc = new StringBuilder();
                final boolean[] sentFirst = {false};
                ModelAi.Result r = ModelAi.generate(ctx, system,
                        user, new ModelAi.Listener() {
                    @Override public void onChunk(String chunk) {
                        acc.append(chunk);
                        if (!sentFirst[0]) {
                            String first = VoiceSpeed
                                    .firstSentence(
                                            acc.toString());
                            if (first.length() >= 12) {
                                sentFirst[0] = true;
                                cb.onFirstSentence(first.trim());
                            }
                        }
                    }
                    @Override public void onStage(String stage) {}
                    @Override public boolean cancelled() {
                        return false;
                    }
                });
                String text = r.text == null ? ""
                        : AssistantPersona.stripSelfIntro(
                                ChatText.forChat(r.text.trim()),
                                AssistantPersona.name(ctx));
                if (text.isEmpty()) {
                    text = "سمعتك يا أخوي، بس الخدمة بطيئة "
                            + "هلا. عيدها عليّ؟";
                }
                AssistantPersona.recordExchange(ctx, raw, text);
                cb.onReply(text);
            }
        }, "mzou7-voice-chat").start();
    }

    /** Async natural reply; callback on a background thread. */
    static void reply(final Context ctx, final String raw,
                      final Callback cb) {
        final String name = AssistantPersona.name(ctx);
        // v25: remember what comforts him, use it with empathy.
        String comfort = EmotionSense.comfortFrom(raw);
        android.content.SharedPreferences ep = ctx
                .getSharedPreferences("mzou7_emotion",
                        Context.MODE_PRIVATE);
        if (!comfort.isEmpty()) {
            ep.edit().putString("comfort", comfort).apply();
        }
        final String savedComfort =
                ep.getString("comfort", "");
        // v26 fox mood: shifts with time, talks and his feeling.
        final int foxMood = FoxMood.touch(ctx, raw);
        // v25 long-term memory: learn + honest who-am-I.
        LongMemory.learn(ctx, raw);
        if (LongMemory.isWhoAmI(raw)) {
            String answer = LongMemory.whoAmIAr(
                    LongMemory.load(ctx));
            AssistantPersona.recordExchange(ctx, raw, answer);
            cb.onReply(answer);
            return;
        }
        // v26 Lover Up learning log / learn-now command.
        if (LoverLearn.isTodayQuery(raw)) {
            String answer = LoverLearn.todayAr(ctx);
            AssistantPersona.recordExchange(ctx, raw, answer);
            cb.onReply(answer);
            return;
        }
        if (LoverLearn.isLearnNowCommand(raw)) {
            LoverLearn.setEnabled(ctx, true);
            LoverLearn.runCycle(ctx, true,
                    new LoverLearn.Callback() {
                @Override public void onDone(String reportAr) {
                    String answer = reportAr == null
                            || reportAr.isEmpty()
                            ? "بلّشت دورة التعلم."
                            : reportAr;
                    AssistantPersona.recordExchange(ctx, raw,
                            answer);
                    cb.onReply(answer);
                }
            });
            return;
        }
        // Due learning cycle runs quietly in background.
        if (LoverLearn.dueNow(ctx)) {
            LoverLearn.runCycle(ctx, false, null);
        }
        // v29: reply in the user's own language/dialect.
        final LanguageSense.Lang replyLang =
                PlatformSettings.replyLanguageFor(ctx, raw);
        String local = LanguageSense.localGreeting(replyLang, raw);
        if (local.isEmpty() && replyLang.isArabic()) {
            local = localReply(raw, name);
        }
        EmotionSense.Mood moodNow = EmotionSense.detect(raw);
        if (moodNow != EmotionSense.Mood.NONE
                && !local.isEmpty()) {
            local = EmotionSense.replyAr(moodNow, savedComfort);
        }
        if (!local.isEmpty()) {
            AssistantPersona.recordExchange(ctx, raw, local);
            cb.onReply(local);
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                String system = PlatformSettings.systemPrompt(ctx)
                        + "\n" + LoverUp.systemHint(
                                LoverUp.autoMode(raw))
                        + "\n" + FoxMood.promptLine(foxMood)
                        + "\nأنت عقل متكامل مثل منصات الذكاء "
                        + "الكبيرة: فهم عام وسياق طويل، أسئلة "
                        + "معرفية، تلخيص، ترجمة، كتابة رسائل "
                        + "وإيميلات وردود، رياضيات خطوة خطوة، "
                        + "شرح برمجة وكتابة كود، وتحليل. رد "
                        + "بلهجة المستخدم وبوضوح وترتيب، وطوّل "
                        + "إذا السؤال بيستاهل. إذا أُعطيت نتائج "
                        + "بحث ويب حديثة اعتمدها واذكر المصدر "
                        + "باختصار، ولا تخترع أرقاماً أو أخباراً. "
                        + "لا تدّعِ تنفيذ شيء على الهاتف لم "
                        + "يحدث، ولا تذكر أسماء نماذج أو مزودين "
                        + "أبداً. افهم مشاعر المستخدم من كلامه "
                        + "(فرحان/زعلان/تعبان/متوتر/زهقان) ورد "
                        + "بتعاطف حقيقي بلهجته، بلا تشخيص طبي "
                        + "وبلا تمثيل."
                        + (savedComfort.isEmpty() ? ""
                                : " اللي بيريحه: " + savedComfort
                                        + " — ذكّره فيه بلطف عند "
                                        + "الحاجة.")
                        + "\n" + LanguageSense
                                .promptInstruction(replyLang)
                        + (ReligionSense.isReligionTopic(raw)
                                ? "\n" + ReligionSense
                                        .promptInstruction()
                                : "");
                String context = PlatformSettings
                        .conversationMemoryEnabled(ctx)
                        ? AssistantPersona.recentContext(ctx) : "";
                String web = "";
                if (needsFreshInfo(raw)) {
                    try {
                        java.util.List<WebTools.Result> results =
                                WebTools.search(raw, 4);
                        StringBuilder wb = new StringBuilder(
                                "نتائج بحث ويب حديثة (اذكر "
                                        + "المصدر باختصار):\n");
                        for (WebTools.Result r : results) {
                            wb.append("- ").append(r.title)
                                    .append(": ")
                                    .append(r.snippet)
                                    .append(" [").append(r.url)
                                    .append("]\n");
                        }
                        if (!results.isEmpty()) web = wb.toString();
                    } catch (Exception ignored) {}
                }
                String feedback = "";
                try {
                    android.content.SharedPreferences fp = ctx
                            .getSharedPreferences(
                                    "mzou7_feedback",
                                    Context.MODE_PRIVATE);
                    String disliked = fp.getString("disliked", "");
                    String liked = fp.getString("liked", "");
                    if (disliked != null && !disliked.isEmpty()) {
                        feedback += "ردود سابقة ما عجبت المستخدم "
                                + "(تجنّب أسلوبها):\n" + disliked
                                + "\n";
                    }
                    if (liked != null && !liked.isEmpty()) {
                        feedback += "ردود عجبت المستخدم (قرّب "
                                + "من أسلوبها):\n" + liked + "\n";
                    }
                } catch (Exception ignored) {}
                String memory = LongMemory.promptBlock(ctx);
                String learned = "";
                try {
                    learned = LearningStore.lessonsFor(ctx, raw,
                            "");
                } catch (Exception ignored) {}
                String user = (learned.isEmpty() ? ""
                        : "من ذاكرة تعلّم Lover Up (استعمله "
                                + "إذا ناسب):\n" + learned
                                + "\n\n")
                        + (memory.isEmpty() ? ""
                        : memory + "\n")
                        + (feedback.isEmpty() ? ""
                        : feedback + "\n")
                        + (context.isEmpty() ? ""
                        : "سياق قريب:\n" + context + "\n\n")
                        + (web.isEmpty() ? "" : web + "\n")
                        + "المستخدم: " + raw;
                ModelAi.Result r = ModelAi.generate(ctx, system,
                        user, null);
                String text = r.text == null ? ""
                        : AssistantPersona.stripSelfIntro(
                                ChatText.forChat(r.text.trim()),
                                name);
                if (text.isEmpty()) {
                    text = replyLang.isArabic()
                            ? "سمعتك. ما قدرت أوصل لخدمة الذكاء "
                                    + "هلا حتى أرد رداً كاملاً، "
                                    + "جرّب بعد شوي أو اطلب مهمة "
                                    + "وبنفّذها."
                            : "I heard you, but I could not reach "
                                    + "the AI service right now. "
                                    + "Try again in a moment.";
                }
                AssistantPersona.recordExchange(ctx, raw, text);
                cb.onReply(text);
            }
        }, "mzou7-chat").start();
    }
}

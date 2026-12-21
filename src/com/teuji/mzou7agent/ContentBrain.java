package com.teuji.mzou7agent;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v27 content brain (pure logic, JVM-tested): platform
 * algorithm knowledge (how videos spread, hooks, retention,
 * posting times, hashtags, dimensions), content ideas,
 * daily routine/calendar planning, and scheduled fetch+publish
 * plan parsing with an honest rights policy — only licensed
 * or the user's own content is ever fetched for reposting;
 * other people's protected posts are never re-uploaded.
 * Live refresh of the algorithm knowledge happens through
 * LoverLearn learning cycles (web search -> LearningStore),
 * and advice here is the always-available seed knowledge.
 */
final class ContentBrain {

    private ContentBrain() {}

    // ------------------------------------------------ platforms

    static final String INSTAGRAM = "instagram";
    static final String TIKTOK = "tiktok";
    static final String YOUTUBE = "youtube";
    static final String FACEBOOK = "facebook";
    static final String X = "x";
    static final String SNAPCHAT = "snapchat";

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    private static String norm(String raw) {
        return CommandParser.normalize(raw == null ? "" : raw);
    }

    private static final String[][] PLATFORM_WORDS = {
            {INSTAGRAM, "انستغرام", "انستقرام", "انستا",
                    "instagram", "insta", "ريلز", "reels"},
            {TIKTOK, "تيك توك", "تيكتوك", "tiktok", "tik tok"},
            {YOUTUBE, "يوتيوب", "youtube", "شورتس", "shorts"},
            {FACEBOOK, "فيسبوك", "فيس بوك", "facebook"},
            {SNAPCHAT, "سناب", "snapchat"},
            {X, "تويتر", "twitter"},
    };

    /** Earliest platform named in the text, or "" when none.
     *  Earliest wins so «من تيك توك … على إنستغرام» reads the
     *  source correctly. */
    static String detectPlatform(String raw) {
        String t = norm(raw);
        String best = "";
        int bestIdx = Integer.MAX_VALUE;
        for (String[] row : PLATFORM_WORDS) {
            for (int i = 1; i < row.length; i++) {
                int idx = t.indexOf(
                        CommandParser.normalize(row[i]));
                if (idx >= 0 && idx < bestIdx) {
                    bestIdx = idx;
                    best = row[0];
                }
            }
        }
        return best;
    }

    static String platformNameAr(String platform) {
        if (INSTAGRAM.equals(platform)) return "إنستغرام";
        if (TIKTOK.equals(platform)) return "تيك توك";
        if (YOUTUBE.equals(platform)) return "يوتيوب";
        if (FACEBOOK.equals(platform)) return "فيسبوك";
        if (SNAPCHAT.equals(platform)) return "سناب شات";
        if (X.equals(platform)) return "إكس (تويتر)";
        return "المنصة";
    }

    static String packageFor(String platform) {
        if (INSTAGRAM.equals(platform)) {
            return "com.instagram.android";
        }
        if (TIKTOK.equals(platform)) {
            return "com.zhiliaoapp.musically";
        }
        if (YOUTUBE.equals(platform)) {
            return "com.google.android.youtube";
        }
        if (FACEBOOK.equals(platform)) return "com.facebook.katana";
        if (SNAPCHAT.equals(platform)) return "com.snapchat.android";
        if (X.equals(platform)) return "com.twitter.android";
        return "";
    }

    /** Recommended publish dimensions {width,height}. */
    static int[] dimensionsFor(String platform) {
        if (YOUTUBE.equals(platform)) return new int[]{1080, 1920};
        if (X.equals(platform)) return new int[]{1600, 900};
        if (FACEBOOK.equals(platform)) return new int[]{1080, 1350};
        return new int[]{1080, 1920}; // reels/tiktok/snap vertical
    }

    static String dimensionsAr(String platform) {
        int[] d = dimensionsFor(platform);
        String shape = d[1] > d[0] ? "عمودي 9:16"
                : (d[0] > d[1] ? "أفقي 16:9" : "مربع");
        if (FACEBOOK.equals(platform)) shape = "عمودي 4:5";
        return d[0] + "×" + d[1] + " (" + shape + ")";
    }

    // ------------------------------------------ algorithm knowledge

    static boolean isAlgoQuery(String raw) {
        String t = norm(raw);
        if (has(t, "خوارزميه", "خوارزمية", "algorithm",
                "كيف ينتشر", "كيف بينتشر", "كيف اوصل اكسبلور",
                "اكسبلور", "explore", "فور يو", "for you",
                "ليش ما بينتشر", "ليش مشاهداتي", "زياده المشاهدات",
                "زيادة المشاهدات", "كيف اكبر حسابي",
                "كيف ازيد متابعين", "افضل وقت للنشر",
                "احسن وقت للنشر", "متى انشر", "ايمتى انشر")) {
            return true;
        }
        return has(t, "نصايح", "نصائح", "نصيحه")
                && !detectPlatform(raw).isEmpty()
                && has(t, "محتوى", "نشر", "فيديو", "ريلز", "حساب");
    }

    /** Live-search query that refreshes this platform's algo KB. */
    static String algoSearchQuery(String platform) {
        String name = INSTAGRAM.equals(platform) ? "Instagram Reels"
                : TIKTOK.equals(platform) ? "TikTok"
                : YOUTUBE.equals(platform) ? "YouTube Shorts"
                : FACEBOOK.equals(platform) ? "Facebook Reels"
                : SNAPCHAT.equals(platform) ? "Snapchat Spotlight"
                : "X Twitter";
        return name + " algorithm how videos go viral retention "
                + "hook best posting time 2026";
    }

    static String bestTimesAr(String platform) {
        if (INSTAGRAM.equals(platform)) {
            return "أقوى أوقات إنستغرام غالباً 7-9 الصبح و"
                    + "12-2 الظهر و7-10 المسا، والمسا عادة الأقوى "
                    + "للريلز عند جمهورنا.";
        }
        if (TIKTOK.equals(platform)) {
            return "تيك توك بيشتغل طول اليوم، بس الذروة غالباً "
                    + "6-10 المسا و11-1 بالليل للشباب.";
        }
        if (YOUTUBE.equals(platform)) {
            return "يوتيوب شورتس ذروته 12-3 الظهر و6-9 المسا، "
                    + "والفيديو الطويل بينتشر أكثر بعطلة نهاية "
                    + "الأسبوع.";
        }
        if (FACEBOOK.equals(platform)) {
            return "فيسبوك ذروته 9 الصبح-1 الظهر و7-9 المسا.";
        }
        if (SNAPCHAT.equals(platform)) {
            return "سناب ذروته المسا 7-11، خصوصاً للشباب.";
        }
        return "جرّب المسا 7-10 أولاً وقارن بنتائج حسابك، "
                + "لأن وقت جمهورك أنت هو الحكم الأخير.";
    }

    /** Practical, personalised algorithm advice (seed knowledge). */
    static String algoAdviceAr(String platform, String niche) {
        String p = platform == null || platform.isEmpty()
                ? INSTAGRAM : platform;
        StringBuilder sb = new StringBuilder();
        sb.append("خوارزمية ").append(platformNameAr(p))
                .append(" باختصار عملي");
        if (niche != null && !niche.trim().isEmpty()) {
            sb.append(" لمحتوى «").append(niche.trim())
                    .append("»");
        }
        sb.append(":\n");
        if (INSTAGRAM.equals(p)) {
            sb.append("• الريلز بينتشر بإشارات: وقت المشاهدة "
                    + "والإكمال أولاً، بعدين الحفظ والمشاركة "
                    + "بالرسائل، بعدين اللايك والتعليق. الحفظ "
                    + "والمشاركة أقوى من اللايك بكثير.\n"
                    + "• أول ثانيتين هوك: نتيجة أو سؤال أو مشهد "
                    + "غريب، وبلا مقدمة طويلة ولا شعار.\n"
                    + "• فيديو 7-30 ثانية بينعاد وبيكمل أسهل؛ "
                    + "اختم بخلاصة أو سؤال يخلي الناس تعلّق.\n"
                    + "• 3-5 هاشتاغ دقيقة عن الموضوع أحسن من 30 "
                    + "عامة، وكابشن فيه كلمات بحث حقيقية.\n"
                    + "• انشر بثبات (ريلز يومياً أو يوم بعد يوم) "
                    + "ورد على التعليقات بأول ساعة.\n");
        } else if (TIKTOK.equals(p)) {
            sb.append("• تيك توك بيجرّب الفيديو على دفعة صغيرة "
                    + "أولاً؛ إذا كملوه وأعادوه بيوسّع الانتشار "
                    + "على دفعات. الإكمال وإعادة المشاهدة هما "
                    + "الملك.\n"
                    + "• هوك بأول ثانية: جملة صادمة أو نتيجة "
                    + "قبل الشرح، ونص كبير على الشاشة.\n"
                    + "• فيديو قصير 15-40 ثانية بينعاد بسهولة، "
                    + "وخاتمة ترجع للبداية (لوب) بتزيد الإعادة.\n"
                    + "• صوت ترند بيساعد الاكتشاف إذا ناسب "
                    + "المحتوى، و3 هاشتاغ دقيقة تكفي.\n"
                    + "• انشر 1-3 مرات يومياً بثبات، وأول ساعة "
                    + "رد على التعليقات بفيديو أو نص.\n");
        } else if (YOUTUBE.equals(p)) {
            sb.append("• الشورتس بينتشر بنسبة اللي ما بيمرّروا "
                    + "(swipe away) ووقت المشاهدة؛ أول ثانية "
                    + "لازم تشد.\n"
                    + "• عنوان فيه كلمة بحث واضحة، ووصف قصير "
                    + "فيه نفس الكلمات.\n"
                    + "• الفيديو الطويل: صورة مصغرة بوجه/نتيجة "
                    + "وعنوان فضولي، وأول 30 ثانية وعد واضح "
                    + "بالمحتوى.\n"
                    + "• ثبات النشر وموضوع واحد واضح للقناة "
                    + "بيساعد الخوارزمية تفهم جمهورك.\n");
        } else if (FACEBOOK.equals(p)) {
            sb.append("• فيسبوك بيكافئ المشاركة والتعليقات "
                    + "الطويلة ووقت المشاهدة، والريلز عمودي "
                    + "بيوصل لناس برا متابعينك.\n"
                    + "• هوك سريع ونص على الشاشة لأن كثير بيشوفوا "
                    + "بلا صوت.\n"
                    + "• محتوى عائلي/محلي بينتشر بالمشاركة "
                    + "للمجموعات والصفحات.\n");
        } else if (SNAPCHAT.equals(p)) {
            sb.append("• سبوتلايت بيكافئ الإكمال والمشاركة "
                    + "للأصدقاء؛ فيديو عمودي قصير بهوك فوري.\n"
                    + "• محتوى يومي عفوي بيشتغل أحسن من المصنوع "
                    + "زيادة على سناب.\n");
        } else {
            sb.append("• الانتشار بيجي من إعادة النشر والردود "
                    + "ووقت التوقف عند المنشور؛ بداية قوية "
                    + "وسؤال بآخره.\n");
        }
        sb.append("• الأبعاد الصح: ").append(dimensionsAr(p))
                .append("، وبلا علامة مائية من منصة ثانية "
                        + "(بتضعف الوصول).\n");
        sb.append("• ").append(bestTimesAr(p)).append('\n');
        sb.append("هاي معرفتي الأساسية، وبدورات التعلم بقرأ "
                + "آخر تحديثات الخوارزمية من الإنترنت وبحدّثها. "
                + "بدك خطة محتوى أسبوعية على هالأساس؟ قول "
                + "«اعملي روتين محتوى يومي».");
        return sb.toString();
    }

    // ------------------------------------------------ ideas/routine

    static boolean isIdeasQuery(String raw) {
        String t = norm(raw);
        return has(t, "افكار محتوى", "أفكار محتوى", "فكره محتوى",
                "شو انشر", "شو أنشر", "محتوى ابدا", "محتوى أبدأ",
                "اعطيني افكار", "أعطيني أفكار", "بدي افكار فيديو",
                "افكار فيديو", "أفكار فيديو", "شو اصور",
                "شو أصور");
    }

    static boolean isRoutineQuery(String raw) {
        String t = norm(raw);
        return has(t, "روتين يومي", "روتين محتوى", "خطه محتوى",
                "خطة محتوى", "تقويم محتوى", "جدول نشر",
                "جدول محتوى", "خطه نشر", "خطة نشر",
                "روتين نشر");
    }

    static boolean isCalendarQuery(String raw) {
        String t = norm(raw);
        return has(t, "تقويمي", "شو عندي نشر", "منشوراتي المجدوله",
                "المنشورات المجدوله", "شو مجدول", "جدولتي",
                "تقويم النشر");
    }

    private static final String[][] IDEA_TEMPLATES = {
            {"قبل/بعد", "ورّي النتيجة أول ثانية وبعدين كيف وصلتلها"},
            {"غلط شائع", "«أكبر غلط بيعملوه الناس بـ%s» وصحّحه بسرعة"},
            {"تحدي 7 أيام", "جرّب شي بـ%s كل يوم ووثّق الفرق"},
            {"سؤال جمهور", "جاوب على أكثر سؤال بيوصلك عن %s بفيديو قصير"},
            {"سر صغير", "حيلة ما حدا بيحكيها عن %s بهوك صادم"},
            {"مقارنة", "قارن طريقتين بـ%s وخلي الناس تختار بالتعليقات"},
            {"قصة حقيقية", "موقف صار معك بـ%s وخلاصته بآخر الفيديو"},
            {"ترند بنكهتك", "خد صوت/ترند طالع وطبّقه على %s بطريقتك"},
            {"تعليم سريع", "علّم مهارة %s بـ30 ثانية خطوة خطوة"},
            {"رد على تعليق", "رد بفيديو على تعليق مثير عن %s"},
            {"يوميات", "يوم كامل مع %s بلقطات سريعة ونص على الشاشة"},
            {"أسطورة أو حقيقة", "اختبر خرافة مشهورة عن %s قدام الكاميرا"},
    };

    /** Rotating ideas for a niche; seed changes daily. */
    static String ideasAr(String niche, String platform, int seed) {
        String n = niche == null || niche.trim().isEmpty()
                ? "مجالك" : niche.trim();
        String p = platform == null || platform.isEmpty()
                ? INSTAGRAM : platform;
        StringBuilder sb = new StringBuilder();
        sb.append("أفكار محتوى تبدأ فيها على ")
                .append(platformNameAr(p)).append(":\n");
        int count = 7;
        for (int i = 0; i < count; i++) {
            String[] tpl = IDEA_TEMPLATES[
                    Math.abs(seed + i) % IDEA_TEMPLATES.length];
            sb.append(i + 1).append(". ").append(tpl[0])
                    .append(": ").append(String.format(tpl[1], n))
                    .append('\n');
        }
        sb.append("كل فكرة: هوك بأول ثانيتين، أبعاد ")
                .append(dimensionsAr(p))
                .append("، واختم بسؤال للتعليقات. بدك أحوّل "
                        + "وحدة لروتين نشر يومي؟ قول «اعملي "
                        + "روتين محتوى يومي».");
        return sb.toString();
    }

    /** Posting times per day count (hour,minute pairs). */
    static int[][] routineTimes(int postsPerDay) {
        if (postsPerDay <= 1) return new int[][]{{19, 30}};
        if (postsPerDay == 2) {
            return new int[][]{{12, 30}, {19, 30}};
        }
        return new int[][]{{8, 0}, {13, 0}, {20, 0}};
    }

    static String routineAr(String platform, int postsPerDay) {
        String p = platform == null || platform.isEmpty()
                ? INSTAGRAM : platform;
        int[][] times = routineTimes(postsPerDay);
        StringBuilder sb = new StringBuilder();
        sb.append("روتين محتوى يومي على ")
                .append(platformNameAr(p)).append(" (")
                .append(times.length).append(" منشور/يوم):\n");
        String[] jobs = {"صوّر/جهّز محتوى اليوم بهوك قوي",
                "انشر وتابع التعليقات أول ساعة",
                "انشر الثاني ورد على تعليقات الأول",
                "راجع أرقام اليوم: شو كمل الناس مشاهدته؟"};
        for (int i = 0; i < times.length; i++) {
            sb.append("• ").append(times[i][0]).append(':')
                    .append(times[i][1] < 10 ? "0" : "")
                    .append(times[i][1]).append(" — ")
                    .append(jobs[Math.min(i + 1, jobs.length - 1)])
                    .append('\n');
        }
        sb.append("• 9:30 المسا — ")
                .append(jobs[jobs.length - 1]).append('\n');
        sb.append(bestTimesAr(p))
                .append("\nحفظت الروتين وفعّلت تذكيراته، "
                        + "وبتقدر تقول «شو مجدول» لتشوف تقويمك.");
        return sb.toString();
    }

    static String captionAr(String topic, String platform) {
        String t = topic == null ? "" : topic.trim();
        String tag = t.replaceAll("\\s+", "_");
        StringBuilder sb = new StringBuilder();
        if (!t.isEmpty()) sb.append(t).append(" 🔥\n");
        sb.append("شو رأيكم؟ اكتبولي بالتعليقات 👇\n");
        if (!tag.isEmpty()) sb.append('#').append(tag).append(' ');
        if (TIKTOK.equals(platform)) {
            sb.append("#fyp #اكسبلور #ترند");
        } else if (YOUTUBE.equals(platform)) {
            sb.append("#shorts #اكسبلور");
        } else {
            sb.append("#ريلز #اكسبلور #ترند");
        }
        return sb.toString().trim();
    }

    // ------------------------------------------- publish plan parse

    static final int SRC_LICENSED = 1;   // licensed/free search
    static final int SRC_OWN = 2;        // user's own media
    static final int SRC_SOCIAL = 3;     // other people's posts

    static final class Plan {
        String topic = "";
        String sourcePlatform = "";
        String targetPlatform = "";
        int hour = -1;
        int minute = 0;
        int width = 0;
        int height = 0;
        int sourceKind = SRC_LICENSED;
        boolean fetch = false;
    }

    static boolean isPublishCommand(String raw) {
        String t = norm(raw);
        boolean publish = has(t, "انشر", "انشري", "نشر",
                "ارفع فيديو", "ارفعي", "publish", "post it");
        boolean fetch = has(t, "جيبي", "جيب", "جبلي", "هاتي",
                "هات", "نزلي", "نزل فيديوهات", "اجلب");
        return publish && (fetch || has(t, "فيديو", "فيديوهات",
                "محتوى", "ريلز", "منشور"));
    }

    static boolean isConfirmPublish(String raw) {
        String t = norm(raw).trim();
        return t.equals("اكد النشر") || t.equals("أكد النشر")
                || t.equals("اكد") || t.contains("اكد النشر")
                || t.contains("تمام انشر")
                || t.contains("اي انشر")
                || t.contains("نعم انشر");
    }

    private static String platformAfter(String t, String... marks) {
        for (String mark : marks) {
            int i = t.indexOf(CommandParser.normalize(mark));
            if (i >= 0) {
                String rest = t.substring(i + mark.length());
                String p = detectPlatform(rest);
                if (!p.isEmpty()) return p;
            }
        }
        return "";
    }

    /** Parse «جيبي فيديوهات مضحكة من تيك توك وانشريها على
     *  إنستغرام الساعة 8 بحجم 1080x1920» and variants. */
    static Plan parsePublish(String raw) {
        if (raw == null) return null;
        String t = norm(raw);
        if (!isPublishCommand(raw)) return null;
        Plan plan = new Plan();
        plan.fetch = has(t, "جيبي", "جيب", "جبلي", "هاتي", "هات",
                "نزلي", "اجلب");
        plan.sourcePlatform = platformAfter(t, "من منصه",
                "من منصة", "من");
        plan.targetPlatform = platformAfter(t, "على منصه",
                "على منصة", "علي", "على");
        if (plan.targetPlatform.isEmpty()) {
            plan.targetPlatform = detectPlatform(raw);
        }
        if (plan.targetPlatform.equals(plan.sourcePlatform)) {
            // «من تيك توك وانشر» with no target named twice:
            // keep source, target stays for the caller default.
            plan.targetPlatform = "";
        }
        // Topic: words between فيديوهات/فيديو and من/على/وانشر.
        Matcher m = Pattern.compile(
                "فيديوهات\\s+(.+?)(?:\\s+من\\s|\\s+على\\s|\\s+وانشر|\\s+الساعه|$)")
                .matcher(t);
        if (m.find()) plan.topic = m.group(1).trim();
        if (plan.topic.isEmpty()) {
            m = Pattern.compile(
                    "فيديو\\s+(.+?)(?:\\s+من\\s|\\s+على\\s|\\s+وانشر|\\s+الساعه|$)")
                    .matcher(t);
            if (m.find()) plan.topic = m.group(1).trim();
        }
        if (plan.topic.isEmpty()
                && has(t, "مضحك", "مضحكه", "ضحك", "كوميدي")) {
            plan.topic = "مضحكة";
        }
        if (has(t, "فيديوهاتي", "فيديوي", "من عندي", "من هاتفي",
                "من المعرض", "صوري", "محتواي")) {
            plan.sourceKind = SRC_OWN;
        } else if (!plan.sourcePlatform.isEmpty()) {
            plan.sourceKind = SRC_SOCIAL;
        } else {
            plan.sourceKind = SRC_LICENSED;
        }
        int[] clock = DailyAssistant.parseClockTime(t);
        if (clock != null) {
            plan.hour = clock[0];
            plan.minute = clock[1];
            // Bare «الساعة 8» for publishing means evening
            // unless morning was said.
            if (plan.hour < 12 && !has(t, "الصبح", "صباحا",
                    "صباحاً", "الفجر")) {
                plan.hour += 12;
            }
        }
        Matcher dim = Pattern.compile(
                "(\\d{3,4})\\s*[x×*]\\s*(\\d{3,4})").matcher(t);
        if (dim.find()) {
            plan.width = Integer.parseInt(dim.group(1));
            plan.height = Integer.parseInt(dim.group(2));
        }
        if (plan.width <= 0 && !plan.targetPlatform.isEmpty()) {
            int[] d = dimensionsFor(plan.targetPlatform);
            plan.width = d[0];
            plan.height = d[1];
        }
        return plan;
    }

    static String rightsNoteAr(Plan plan) {
        if (plan.sourceKind == SRC_SOCIAL) {
            return "ملاحظة حقوق: ما بقدر آخد فيديوهات ناس من "
                    + platformNameAr(plan.sourcePlatform)
                    + " وأعيد نشرها، هاد محتوى محمي وبيعرض "
                    + "حسابك للحظر. بدل هيك بجيبلك محتوى "
                    + "مرخّص/مجاني بنفس الموضوع «"
                    + plan.topic + "» من مكتبات رسمية مع ذكر "
                    + "المصدر، أو بنشر من محتواك أنت.";
        }
        if (plan.sourceKind == SRC_OWN) {
            return "المحتوى من عندك، فحقوقه إلك.";
        }
        return "المحتوى من مكتبات مرخّصة/مجانية رسمية مع ذكر "
                + "المصدر بالكابشن.";
    }

    static String planSummaryAr(Plan plan) {
        StringBuilder sb = new StringBuilder("خطة النشر:\n");
        sb.append("• المحتوى: فيديو «")
                .append(plan.topic.isEmpty() ? "حسب طلبك"
                        : plan.topic).append("»\n");
        sb.append("• المصدر: ")
                .append(plan.sourceKind == SRC_OWN ? "محتواك أنت"
                        : "مكتبات مرخّصة/مجانية")
                .append('\n');
        sb.append("• النشر على: ")
                .append(plan.targetPlatform.isEmpty()
                        ? "إنستغرام (افتراضي، سمّي منصة إذا بدك غيرها)"
                        : platformNameAr(plan.targetPlatform))
                .append('\n');
        sb.append("• الأبعاد: ").append(plan.width)
                .append('×').append(plan.height).append('\n');
        if (plan.hour >= 0) {
            sb.append("• الوقت: الساعة ").append(plan.hour)
                    .append(':')
                    .append(plan.minute < 10 ? "0" : "")
                    .append(plan.minute)
                    .append(" (إذا مرّ اليوم بينتقل لبكرة)\n");
        } else {
            sb.append("• الوقت: فوراً بعد تجهيز المحتوى\n");
        }
        sb.append(rightsNoteAr(plan));
        return sb.toString();
    }

    /** English search terms for licensed funny/topic media. */
    static String licensedQuery(String topic) {
        String t = norm(topic);
        if (has(t, "مضحك", "ضحك", "كوميدي")) return "funny cat";
        if (has(t, "قطط", "قطه", "قطة")) return "cat";
        if (has(t, "كلاب", "كلب")) return "dog";
        if (has(t, "سياره", "سيارة", "سيارات")) return "car";
        if (has(t, "طبيعه", "طبيعة")) return "nature";
        if (has(t, "بحر")) return "ocean waves";
        if (has(t, "اكل", "طعام", "طبخ")) return "food cooking";
        if (has(t, "رياضه", "رياضة", "كوره", "كرة")) {
            return "football sport";
        }
        if (has(t, "مدينه", "مدينة")) return "city street";
        return topic == null || topic.trim().isEmpty()
                ? "funny animal" : topic.trim();
    }
}

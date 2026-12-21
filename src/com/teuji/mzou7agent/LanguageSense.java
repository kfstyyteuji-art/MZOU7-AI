package com.teuji.mzou7agent;

import java.util.Locale;

/**
 * v29 automatic language + dialect sense (pure logic, JVM-tested).
 *
 * The user asked: whoever talks to the app, in whatever language
 * or dialect, gets answered in that same language/dialect
 * automatically — English->English, Japanese->Japanese,
 * Tunisian->Tunisian, Jordanian->Jordanian — switching the moment
 * the user switches, in chat, voice and dictation, with an
 * optional fixed-language setting.
 *
 * Detection is on-device and instant: script ranges first
 * (kana/hangul/han/cyrillic/devanagari/hebrew/greek/thai), then
 * stopword scoring for Latin-script languages, then dialect
 * marker scoring inside Arabic. The model still does the actual
 * replying; this class only decides WHICH language/dialect the
 * reply (and the spoken voice) must use, and says so in the
 * prompt so the switch is immediate and consistent.
 */
final class LanguageSense {

    private LanguageSense() {}

    /** Detected language: ISO-ish code + Arabic dialect key. */
    static final class Lang {
        final String code;      // ar en ja fr es de it pt tr ru zh ko hi he el th id fa ur
        final String dialect;   // jordanian tunisian moroccan egyptian gulf levantine msa "" 
        final String labelAr;   // human label for settings/status
        Lang(String code, String dialect, String labelAr) {
            this.code = code;
            this.dialect = dialect;
            this.labelAr = labelAr;
        }
        boolean isArabic() { return "ar".equals(code); }
    }

    static final Lang AR_JO = new Lang("ar", "jordanian", "عربي أردني");
    static final Lang AR_MSA = new Lang("ar", "msa", "عربي فصيح");

    /** Detect from user text; never null (Arabic Jordanian default). */
    static Lang detect(String raw) {
        if (raw == null) return AR_JO;
        String t = raw.trim();
        if (t.isEmpty()) return AR_JO;
        int kana = 0, hangul = 0, han = 0, cyrillic = 0, deva = 0;
        int hebrew = 0, greek = 0, thai = 0, arabic = 0, latin = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= 0x3040 && c <= 0x30FF) kana++;
            else if (c >= 0xAC00 && c <= 0xD7AF) hangul++;
            else if (c >= 0x4E00 && c <= 0x9FFF) han++;
            else if (c >= 0x0400 && c <= 0x04FF) cyrillic++;
            else if (c >= 0x0900 && c <= 0x097F) deva++;
            else if (c >= 0x0590 && c <= 0x05FF) hebrew++;
            else if (c >= 0x0370 && c <= 0x03FF) greek++;
            else if (c >= 0x0E00 && c <= 0x0E7F) thai++;
            else if (c >= 0x0600 && c <= 0x06FF) arabic++;
            else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= 0x00C0 && c <= 0x024F)) latin++;
        }
        if (kana > 0) return new Lang("ja", "", "ياباني");
        if (hangul > 0) return new Lang("ko", "", "كوري");
        if (han > 0 && arabic == 0) return new Lang("zh", "", "صيني");
        if (cyrillic > 0 && arabic == 0)
            return new Lang("ru", "", "روسي");
        if (deva > 0) return new Lang("hi", "", "هندي");
        if (hebrew > 0 && arabic == 0)
            return new Lang("he", "", "عبري");
        if (greek > 0 && arabic == 0)
            return new Lang("el", "", "يوناني");
        if (thai > 0) return new Lang("th", "", "تايلندي");
        if (arabic > 0 && arabic >= latin) return arabicDialect(t);
        if (latin > 0) return latinLanguage(t);
        return AR_JO;
    }

    /** Arabic dialect by marker words (user's own spellings). */
    static Lang arabicDialect(String t) {
        String s = " " + CommandParser.normalize(t) + " ";
        int tn = score(s, "برشا", "شنوة", "شنو", "توة", "نحب",
                "يعيشك", "باهي", "عسلامة", "لاباس", "يزي", "بربي");
        int ma = score(s, "بزاف", "دابا", "بغيت", "واخا", "شنو",
                "كيفاش", "علاش", "مزيان", "صافي", "لاباس");
        int eg = score(s, "ازيك", "عامل ايه", "عايز", "عاوز",
                "كده", "اوي", "قوي", "علشان", "دلوقتي", "ازاي",
                "معلش", "حاضر يا", "يا عم");
        int gulf = score(s, "شلونك", "وايد", "ابي", "ابغى",
                "الحين", "زين", "وش", "ليش ما", "هلا والله",
                "شلون", "عساك");
        int jo = score(s, "شو", "هيك", "بدي", "هسا", "هلق",
                "كثير", "هلا", "يسلمو", "عشان", "منيح", "زاكي",
                "قاعد", "احكيلي", "قوللي");
        int best = Math.max(tn, Math.max(ma,
                Math.max(eg, Math.max(gulf, jo))));
        if (best == 0) return AR_MSA;
        if (best == tn && tn > ma)
            return new Lang("ar", "tunisian", "عربي تونسي");
        if (best == ma)
            return new Lang("ar", "moroccan", "عربي مغربي");
        if (best == eg)
            return new Lang("ar", "egyptian", "عربي مصري");
        if (best == gulf)
            return new Lang("ar", "gulf", "عربي خليجي");
        return AR_JO;
    }

    private static int score(String s, String... markers) {
        int n = 0;
        for (String m : markers) {
            if (s.contains(CommandParser.normalize(m))) n++;
        }
        return n;
    }

    /** Latin-script language by stopwords. */
    static Lang latinLanguage(String t) {
        String s = " " + t.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-zà-ÿ ]", " ") + " ";
        int en = score(s, " the ", " and ", " you ", " what ",
                " how ", " please ", " hello ", " thanks ",
                " i ", " my ", " can you ", " make ");
        int fr = score(s, " le ", " la ", " les ", " je ",
                " tu ", " merci ", " bonjour ", " comment ",
                " est ", " une ", " pour ");
        int es = score(s, " el ", " la ", " los ", " yo ",
                " gracias ", " hola ", " como ", " que ",
                " por ", " una ", " quiero ");
        int de = score(s, " der ", " die ", " und ", " ich ",
                " danke ", " hallo ", " wie ", " ist ",
                " ein ", " nicht ", " bitte ");
        int it = score(s, " il ", " lo ", " io ", " grazie ",
                " ciao ", " come ", " che ", " per ",
                " una ", " voglio ");
        int pt = score(s, " o ", " a ", " eu ", " obrigado ",
                " ola ", " como ", " que ", " para ",
                " uma ", " quero ");
        int tr = score(s, " bir ", " ve ", " ben ", " merhaba ",
                " nasil ", " tesekkur ", " lutfen ", " ne ",
                " cok ", " istiyorum ");
        int id = score(s, " yang ", " dan ", " saya ", " halo ",
                " terima ", " kasih ", " bagaimana ", " apa ",
                " tolong ", " mau ");
        int best = en;
        String code = "en", label = "إنجليزي";
        if (fr > best) { best = fr; code = "fr"; label = "فرنسي"; }
        if (es > best) { best = es; code = "es"; label = "إسباني"; }
        if (de > best) { best = de; code = "de"; label = "ألماني"; }
        if (it > best) { best = it; code = "it"; label = "إيطالي"; }
        if (pt > best) { best = pt; code = "pt"; label = "برتغالي"; }
        if (tr > best) { best = tr; code = "tr"; label = "تركي"; }
        if (id > best) { best = id; code = "id"; label = "إندونيسي"; }
        // Franco-Arab (Arabizi): Arabic written in Latin letters.
        int franco = score(s, " kifak ", " shu ", " halla ",
                " baddi ", " ktir ", " yalla ", " habibi ",
                " kif ", " ana ", " enta ", " shukran ");
        if (franco >= 2 && franco >= best) return AR_JO;
        return new Lang(code, "", label);
    }

    /**
     * Prompt line forcing the reply language/dialect. Appended
     * last so it wins over the platform-language default.
     */
    static String promptInstruction(Lang lang) {
        if (lang == null) lang = AR_JO;
        if (lang.isArabic()) {
            String d;
            if ("tunisian".equals(lang.dialect)) {
                d = "باللهجة التونسية (برشا، شنوة، توة، باهي)";
            } else if ("moroccan".equals(lang.dialect)) {
                d = "بالدارجة المغربية (بزاف، دابا، بغيت، واخا)";
            } else if ("egyptian".equals(lang.dialect)) {
                d = "باللهجة المصرية (ازيك، عايز، كده، أوي)";
            } else if ("gulf".equals(lang.dialect)) {
                d = "باللهجة الخليجية (شلونك، وايد، الحين، زين)";
            } else if ("msa".equals(lang.dialect)) {
                d = "بالعربية الفصيحة البسيطة";
            } else {
                d = "باللهجة الأردنية الشامية العامية "
                        + "(هلا أخوي، شو، هيك، بدي، هسا)";
            }
            return "لغة الرد إلزامية: رد " + d
                    + " لأن المستخدم كتب/حكى بها، وبدّل فوراً "
                    + "إذا بدّل لغته أو لهجته.";
        }
        return "Reply language is mandatory: the user wrote/spoke "
                + "in " + languageNameEn(lang.code)
                + ", so reply ONLY in " + languageNameEn(lang.code)
                + ", naturally and friendly, and switch immediately "
                + "if the user switches language. Never reply in "
                + "Arabic unless the user uses Arabic.";
    }

    static String languageNameEn(String code) {
        if ("en".equals(code)) return "English";
        if ("ja".equals(code)) return "Japanese";
        if ("fr".equals(code)) return "French";
        if ("es".equals(code)) return "Spanish";
        if ("de".equals(code)) return "German";
        if ("it".equals(code)) return "Italian";
        if ("pt".equals(code)) return "Portuguese";
        if ("tr".equals(code)) return "Turkish";
        if ("ru".equals(code)) return "Russian";
        if ("zh".equals(code)) return "Chinese";
        if ("ko".equals(code)) return "Korean";
        if ("hi".equals(code)) return "Hindi";
        if ("he".equals(code)) return "Hebrew";
        if ("el".equals(code)) return "Greek";
        if ("th".equals(code)) return "Thai";
        if ("id".equals(code)) return "Indonesian";
        return "the user's language";
    }

    /** Instant greeting in the detected language, else "". */
    static String localGreeting(Lang lang, String raw) {
        if (lang == null || raw == null) return "";
        String t = raw.trim().toLowerCase(Locale.ROOT);
        boolean greet = t.length() <= 40 && (t.contains("hello")
                || t.contains("hi") || t.contains("hey")
                || t.contains("こんにちは") || t.contains("やあ")
                || t.contains("bonjour") || t.contains("salut")
                || t.contains("hola") || t.contains("hallo")
                || t.contains("ciao") || t.contains("olá")
                || t.contains("ola") || t.contains("merhaba")
                || t.contains("привет") || t.contains("你好")
                || t.contains("안녕") || t.contains("नमस्ते")
                || t.contains("how are you")
                || t.contains("元気") || t.contains("comment ça va")
                || t.contains("como estas")
                || t.contains("cómo estás")
                || t.contains("wie geht"));
        if (!greet) return "";
        if ("en".equals(lang.code))
            return "Hey! I'm doing great, happy to talk with you. "
                    + "How are you today?";
        if ("ja".equals(lang.code))
            return "やあ！元気だよ、一緒に話せて嬉しいな。"
                    + "今日はどう？";
        if ("fr".equals(lang.code))
            return "Salut ! Je vais très bien, content de "
                    + "discuter avec toi. Et toi, ça va ?";
        if ("es".equals(lang.code))
            return "¡Hola! Estoy muy bien, feliz de hablar "
                    + "contigo. ¿Cómo estás hoy?";
        if ("de".equals(lang.code))
            return "Hallo! Mir geht es gut, schön mit dir zu "
                    + "reden. Wie geht es dir heute?";
        if ("it".equals(lang.code))
            return "Ciao! Sto benissimo, felice di parlare "
                    + "con te. Tu come stai oggi?";
        if ("pt".equals(lang.code))
            return "Olá! Estou muito bem, feliz em falar "
                    + "contigo. Como estás hoje?";
        if ("tr".equals(lang.code))
            return "Merhaba! Çok iyiyim, seninle konuşmak "
                    + "güzel. Sen bugün nasılsın?";
        if ("ru".equals(lang.code))
            return "Привет! У меня всё отлично, рад поговорить "
                    + "с тобой. Как ты сегодня?";
        if ("zh".equals(lang.code))
            return "你好！我很好，很开心和你聊天。你今天怎么样？";
        if ("ko".equals(lang.code))
            return "안녕! 나는 잘 지내, 너랑 얘기해서 좋아. "
                    + "오늘 어때?";
        if ("hi".equals(lang.code))
            return "नमस्ते! मैं बढ़िया हूँ, तुमसे बात करके "
                    + "खुशी हुई। तुम आज कैसे हो?";
        return "";
    }

    /** Short spoken sample per language for voice preview. */
    static String sampleLine(String code) {
        if ("en".equals(code))
            return "Hey, this is my voice. Nice to meet you!";
        if ("ja".equals(code))
            return "やあ、これは私の声だよ。よろしくね！";
        if ("fr".equals(code))
            return "Salut, voici ma voix. Ravi de te parler !";
        if ("es".equals(code))
            return "Hola, esta es mi voz. ¡Encantado de hablar contigo!";
        if ("de".equals(code))
            return "Hallo, das ist meine Stimme. Schön, mit dir zu reden!";
        if ("it".equals(code))
            return "Ciao, questa è la mia voce. Piacere di parlare con te!";
        if ("pt".equals(code))
            return "Olá, esta é a minha voz. Prazer em falar contigo!";
        if ("tr".equals(code))
            return "Merhaba, bu benim sesim. Seninle konuşmak güzel!";
        if ("ru".equals(code))
            return "Привет, это мой голос. Рад поговорить с тобой!";
        if ("zh".equals(code)) return "你好，这是我的声音，很高兴和你聊天！";
        if ("ko".equals(code)) return "안녕, 이게 내 목소리야. 반가워!";
        if ("hi".equals(code))
            return "नमस्ते, यह मेरी आवाज़ है। तुमसे मिलकर खुशी हुई!";
        return "هلا أخوي، هاد صوتي. مبسوط إني بحكي معك!";
    }

    /** Fixed-language choices for settings: auto + codes. */
    static final String[] FIXED_CODES = {
            "auto", "ar", "en", "ja", "fr", "es", "de", "it",
            "pt", "tr", "ru", "zh", "ko", "hi"};
    static final String[] FIXED_LABELS_AR = {
            "تلقائي — نفس لغة ولهجة المستخدم",
            "عربي أردني", "English", "日本語", "Français",
            "Español", "Deutsch", "Italiano", "Português",
            "Türkçe", "Русский", "中文", "한국어", "हिन्दी"};

    static Lang forFixedCode(String code) {
        if (code == null || "auto".equals(code)) return null;
        if ("ar".equals(code)) return AR_JO;
        return new Lang(code, "", code);
    }
}

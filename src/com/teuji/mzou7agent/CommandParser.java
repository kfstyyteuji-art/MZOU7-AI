package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java Arabic (Jordanian/Levantine dialect) command parser.
 * No Android imports on purpose: it can be unit-tested on a desktop JVM
 * (see test/ParserTest.java).
 *
 * Understands things like:
 *   "افتحلي الواتس لو سمحت"  "شغّل اليوتيوب"  "روح على الانستا"
 *   "دوّر على قطط"  "اكبس على الرسائل"  "نزّل لتحت"  "ارجع لورا"
 *   "افتح انستغرام ثم ابحث عن rose"  (chains)
 */
public final class CommandParser {

    public enum Type {
        OPEN_APP, SEARCH, CLICK, TYPE, SEND,
        SCROLL_DOWN, SCROLL_UP, BACK, HOME, RECENTS, UNKNOWN
    }

    /** One known app: display name, candidate packages, spoken aliases. */
    public static final class AppEntry {
        public final String display;
        public final String[] packages;
        public final String[] aliases; // already normalised

        AppEntry(String display, String[] packages, String... aliases) {
            this.display = display;
            this.packages = packages;
            this.aliases = new String[aliases.length];
            for (int i = 0; i < aliases.length; i++) {
                this.aliases[i] = normalize(aliases[i]);
            }
        }
    }

    public static final class Parsed {
        public Type type = Type.UNKNOWN;
        public String arg = "";          // normalised argument (app/query/text)
        public String rawArg = "";       // argument as typed (for typing text)
        public AppEntry app;             // resolved known app, if any
        public String understood = "";   // "فهمت: فتح واتساب"
        public final List<String> suggestions = new ArrayList<String>();
    }

    // ------------------------------------------------------------------
    // App catalogue (aliases in dialect + spelling variants)
    // ------------------------------------------------------------------

    public static final List<AppEntry> APPS = new ArrayList<AppEntry>();

    private static void app(String display, String[] pkgs, String... aliases) {
        APPS.add(new AppEntry(display, pkgs, aliases));
    }

    static {
        app("انستغرام", new String[]{"com.instagram.android"},
                "انستغرام", "انستجرام", "انستقرام", "انستا", "instagram", "insta");
        app("واتساب", new String[]{"com.whatsapp", "com.whatsapp.w4b"},
                "واتساب", "واتس اب", "واتس", "الواتس", "whatsapp");
        app("يوتيوب", new String[]{"com.google.android.youtube",
                        "app.rvx.android.youtube"},
                "يوتيوب", "اليوتيوب", "يوتوب", "يو تيوب", "youtube");
        app("تيك توك", new String[]{"com.zhiliaoapp.musically",
                        "com.ss.android.ugc.trill", "com.zhiliaoapp.musically.go"},
                "تيك توك", "تيكتوك", "tiktok", "tik tok");
        app("فيسبوك", new String[]{"com.facebook.katana", "com.facebook.lite"},
                "فيسبوك", "فيس بوك", "فيس", "facebook");
        app("تيليجرام", new String[]{"org.telegram.messenger",
                        "org.thunderdog.challegram", "org.telegram.messenger.web"},
                "تيليجرام", "تليغرام", "تلغرام", "تيليغرام", "telegram");
        app("سناب شات", new String[]{"com.snapchat.android"},
                "سناب شات", "سنابشات", "سناب", "snapchat", "snap");
        app("إكس (تويتر)", new String[]{"com.twitter.android"},
                "تويتر", "اكس", "twitter");
        app("كروم", new String[]{"com.android.chrome", "com.chrome.beta"},
                "كروم", "المتصفح", "متصفح", "chrome");
        app("جيميل", new String[]{"com.google.android.gm"},
                "جيميل", "الايميل", "ايميل", "البريد", "بريد", "gmail", "mail");
        app("خرائط جوجل", new String[]{"com.google.android.apps.maps"},
                "خرائط", "الخرائط", "خرائط جوجل", "خرائط قوقل", "الماب", "الخريطة", "maps");
        app("الكاميرا", new String[]{"com.google.android.GoogleCamera",
                        "com.sec.android.app.camera", "com.android.camera",
                        "com.miui.camera", "com.oneplus.camera"},
                "الكاميرا", "كاميرا", "camera");
        app("المعرض", new String[]{"com.google.android.apps.photos",
                        "com.sec.android.gallery3d", "com.miui.gallery",
                        "com.android.gallery3d", "com.oneplus.gallery"},
                "المعرض", "معرض", "الصور", "صور", "الاستديو", "الاستوديو",
                "gallery", "photos");
        app("الهاتف", new String[]{"com.google.android.dialer",
                        "com.samsung.android.dialer", "com.android.dialer",
                        "com.android.contacts"},
                "الهاتف", "هاتف", "الاتصال", "المكالمات", "phone", "dialer");
        app("الرسائل", new String[]{"com.google.android.apps.messaging",
                        "com.samsung.android.messaging", "com.android.mms"},
                "الرسائل", "رسائل", "المسجات", "مسجات", "المسج", "messages", "sms");
        app("الإعدادات", new String[]{"com.android.settings"},
                "الاعدادات", "اعدادات", "الإعدادات", "الضبط", "settings");
        app("متجر بلاي", new String[]{"com.android.vending"},
                "المتجر", "متجر", "متجر بلاي", "بلاي ستور", "جوجل بلاي", "قوقل بلاي", "play store", "google play");
        app("الملفات", new String[]{"com.google.android.apps.nbu.files",
                        "com.sec.android.app.myfiles",
                        "com.mi.android.globalFileexplorer",
                        "com.android.documentsui"},
                "الملفات", "ملفات", "مدير الملفات", "files");
        app("الساعة", new String[]{"com.google.android.deskclock",
                        "com.sec.android.app.clockpackage",
                        "com.android.deskclock", "com.miui.clock"},
                "الساعة", "ساعة", "المنبه", "منبه", "clock", "alarm");
        app("الحاسبة", new String[]{"com.google.android.calculator",
                        "com.sec.android.app.popupcalculator",
                        "com.miui.calculator", "com.android.calculator2"},
                "الحاسبة", "حاسبة", "calculator");
        app("الملاحظات", new String[]{"com.google.android.keep",
                        "com.samsung.android.app.notes", "com.miui.notes"},
                "الملاحظات", "ملاحظات", "النوت", "notes", "keep");
        app("سبوتيفاي", new String[]{"com.spotify.music"},
                "سبوتيفاي", "spotify");
        app("نتفليكس", new String[]{"com.netflix.mediaclient"},
                "نتفليكس", "netflix");
        app("ديسكورد", new String[]{"com.discord"},
                "ديسكورد", "discord");
        app("مسنجر", new String[]{"com.facebook.orca"},
                "مسنجر", "ماسنجر", "messenger");
        app("لينكدإن", new String[]{"com.linkedin.android"},
                "لينكدإن", "لينكدان", "linkedin");
        app("بنترست", new String[]{"com.pinterest"},
                "بنترست", "pinterest");
        app("ريديت", new String[]{"com.reddit.frontpage"},
                "ريديت", "reddit");
        app("زوم", new String[]{"com.zoom.videomeetings"},
                "زوم", "zoom");
        app("كاب كت", new String[]{"com.lemon.lvoverseas"},
                "كاب كت", "كابكت", "كاب كات", "capcut");
        app("كانفا", new String[]{"com.canva.editor"},
                "كانفا", "canva");
    }

    // ------------------------------------------------------------------
    // Normalisation
    // ------------------------------------------------------------------

    /** Arabic text normalisation: diacritics, hamza/taa/yaa variants, punctuation. */
    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            // Strip diacritics (tashkeel), superscript alef, tatweel.
            if ((c >= '\u064B' && c <= '\u0652') || c == '\u0670' || c == '\u0640') {
                continue;
            }
            switch (c) {
                case 'إ': case 'أ': case 'آ': case 'ٱ': c = 'ا'; break;
                case 'ة': c = 'ه'; break;
                case 'ى': c = 'ي'; break;
                case 'ؤ': c = 'و'; break;
                case 'ئ': c = 'ي'; break;
                default: break;
            }
            // Punctuation -> space, except '.'/'_'/'@' inside usernames
            // like rose.0nl or @rose_7 (searching those must stay intact).
            if (c == '.' || c == '_' || c == '@') {
                char prev = i > 0 ? s.charAt(i - 1) : ' ';
                char next = i + 1 < s.length() ? s.charAt(i + 1) : ' ';
                boolean insideWord = (Character.isLetterOrDigit(prev)
                        || c == '@') && Character.isLetterOrDigit(next);
                if (!insideWord) c = ' ';
            } else if (",!?؟،؛;:\"'()[]{}<>«»/\\|#$%^&*+=~`-…".indexOf(c) >= 0) {
                c = ' ';
            }
            out.append(c);
        }
        return out.toString().toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ").trim();
    }

    /** Removes a leading definite article from the first token: الواتس -> واتس. */
    public static String stripAl(String normalized) {
        if (normalized.startsWith("ال") && normalized.length() > 3) {
            return normalized.substring(2);
        }
        return normalized;
    }

    private static final Set<String> FILLER = new HashSet<String>(Arrays.asList(
            "لو", "سمحت", "يعني", "هلا", "هسه", "هسا", "بسرعه", "يا", "زلمه",
            "من", "فضلك", "بليز", "please", "ممكن", "بدي", "بدك", "عايز",
            "عاوز", "ارجوك", "طيب", "يلا", "ميوز", "muse", "شوي", "كمان"));

    /** Removes filler words from the start and end (middle is preserved). */
    private static String stripFiller(String normalized) {
        List<String> tokens = new ArrayList<String>(
                Arrays.asList(normalized.split(" ")));
        while (!tokens.isEmpty() && FILLER.contains(tokens.get(0))) {
            tokens.remove(0);
        }
        while (tokens.size() > 1
                && FILLER.contains(tokens.get(tokens.size() - 1))) {
            tokens.remove(tokens.size() - 1);
        }
        StringBuilder sb = new StringBuilder();
        for (String t : tokens) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Verb tables (normalised at class-load)
    // ------------------------------------------------------------------

    private static String[] verbs(String... v) {
        String[] out = new String[v.length];
        for (int i = 0; i < v.length; i++) out[i] = normalize(v[i]);
        // Longest first so "ابحث عن" wins over "ابحث".
        // (Anonymous class, not a lambda: javac -bootclasspath android.jar
        // cannot emit invokedynamic lambdas for this manual build.)
        Arrays.sort(out, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) {
                return b.length() - a.length();
            }
        });
        return out;
    }

    private static final String[] OPEN_VERBS = verbs(
            "افتحلي", "افتح لي", "افتح", "شغلي", "شغل لي", "شغل",
            "روح على", "روح ع", "روح ل", "روح", "ادخل على", "ادخل",
            "وديني على", "وديني ل", "وديني", "خذني على", "خذني ل",
            "وصلني على", "وصلني", "open", "launch", "go to");
    private static final String[] SEARCH_VERBS = verbs(
            "ابحثلي عن", "ابحث عن", "ابحثلي", "ابحث", "دورلي على", "دور على",
            "دورلي", "دور", "فتش عن", "فتشلي عن", "فتش", "شوفلي",
            "search for", "search");
    private static final String[] CLICK_VERBS = verbs(
            "اضغطلي على", "اضغط على", "اضغطلي", "اضغط", "اكبس على", "اكبس",
            "دوس على", "دوس", "انقر على", "انقر", "كبس على",
            "click on", "click", "tap on", "tap");
    private static final String[] TYPE_VERBS = verbs(
            "اكتبلي", "اكتب لي", "اكتب", "دون", "type", "write");
    private static final String[] SEND_VERBS = verbs(
            "ابعثها", "ابعتها", "ارسلها", "ابعث", "ابعت", "ارسل", "ودي", "send");
    private static final String[] SCROLL_VERBS = verbs(
            "مرر", "اسحب", "نزل", "انزل", "اطلع", "ارفع", "scroll", "swipe");
    private static final String[] BACK_PHRASES = verbs(
            "ارجع لورا", "ارجع", "رجوع", "عوده", "سكر", "اغلق", "اطلع من",
            "اطلع", "back", "close");
    private static final String[] HOME_PHRASES = verbs(
            "الشاشه الرئيسيه", "الرئيسيه", "الهوم", "روح للرئيسيه",
            "روح على الرئيسيه", "روح للهوم", "للهوم", "للرئيسيه", "home");
    private static final String[] RECENTS_PHRASES = verbs(
            "التطبيقات الحديثه", "اخر التطبيقات", "الحديثه", "recents");

    /** Returns the remainder after a matching verb prefix, or null. */
    private static String afterVerb(String normalized, String[] verbList) {
        for (String v : verbList) {
            if (normalized.equals(v)) return "";
            if (normalized.startsWith(v + " ")) {
                return normalized.substring(v.length()).trim();
            }
        }
        return null;
    }

    private static boolean isPhrase(String normalized, String[] phrases) {
        for (String p : phrases) {
            if (normalized.equals(p) || normalized.startsWith(p + " ")) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // App resolution
    // ------------------------------------------------------------------

    /** Resolves a spoken app name to a catalogue entry, or null. */
    public static AppEntry resolveApp(String normalizedArg) {
        String arg = stripFiller(normalize(normalizedArg));
        if (arg.isEmpty()) return null;
        String argNoAl = stripAl(arg);

        // 1) Exact alias match (with or without ال).
        for (AppEntry e : APPS) {
            for (String alias : e.aliases) {
                if (arg.equals(alias) || argNoAl.equals(stripAl(alias))) return e;
            }
        }
        // 2) Longest alias contained in the argument ("افتح تطبيق الواتس").
        AppEntry best = null;
        int bestLen = 0;
        for (AppEntry e : APPS) {
            for (String alias : e.aliases) {
                String a = stripAl(alias);
                if (a.length() >= 3 && argNoAl.contains(a) && a.length() > bestLen) {
                    best = e;
                    bestLen = a.length();
                }
            }
        }
        if (best != null) return best;
        // 3) Argument is a prefix of an alias ("انست" -> انستغرام).
        if (argNoAl.length() >= 3) {
            for (AppEntry e : APPS) {
                for (String alias : e.aliases) {
                    if (stripAl(alias).startsWith(argNoAl)) return e;
                }
            }
        }
        // 4) Fuzzy typo match ("واتسابب" -> واتساب), clear winner only.
        if (argNoAl.length() >= 4) {
            AppEntry fuzzy = null;
            double bestSim = 0;
            double secondSim = 0;
            for (AppEntry e : APPS) {
                double sim = 0;
                for (String alias : e.aliases) {
                    sim = Math.max(sim, similarity(argNoAl,
                            stripAl(alias)));
                }
                if (sim > bestSim) {
                    secondSim = bestSim;
                    bestSim = sim;
                    fuzzy = e;
                } else if (sim > secondSim) {
                    secondSim = sim;
                }
            }
            if (fuzzy != null && bestSim >= 0.75
                    && bestSim > secondSim) {
                return fuzzy;
            }
        }
        return null;
    }

    private static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1,
                        prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return prev[b.length()];
    }

    private static double similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 1;
        return 1.0 - (double) editDistance(a, b)
                / Math.max(a.length(), b.length());
    }

    // ------------------------------------------------------------------
    // Parsing
    // ------------------------------------------------------------------

    /** Splits a chain: "افتح انستغرام ثم ابحث عن قطط وبعدين مرر لتحت". */
    public static List<String> splitChain(String raw) {
        List<String> steps = new ArrayList<String>();
        if (raw == null) return steps;
        String[] parts = raw.split(
                "\\s+(?:ثم|وبعدين|وبعدها|بعدين|بعدها|و\\s+بعدين)\\s+");
        for (String p : parts) {
            if (!p.trim().isEmpty()) steps.add(p.trim());
        }
        return steps;
    }

    public static Parsed parse(String rawStep) {
        Parsed p = new Parsed();
        String norm = stripFiller(normalize(rawStep));
        // «ودي افتح الواتس» = "I want to open…", not "send". Only
        // «ودي الرسالة/وديها» means send (handled by SEND_VERBS).
        if (norm.startsWith("ودي ") || norm.startsWith("ودّي ")) {
            String rest = norm.substring(4).trim();
            if (afterVerb(rest, OPEN_VERBS) != null
                    || afterVerb(rest, SEARCH_VERBS) != null
                    || afterVerb(rest, CLICK_VERBS) != null
                    || afterVerb(rest, TYPE_VERBS) != null) {
                norm = rest;
            }
        }
        if (norm.isEmpty()) {
            p.suggestions.addAll(defaultSuggestions());
            return p;
        }

        // Whole-phrase navigation first.
        if (isPhrase(norm, RECENTS_PHRASES)) {
            return done(p, Type.RECENTS, "", "عرض التطبيقات الحديثة");
        }
        if (isPhrase(norm, HOME_PHRASES)) {
            return done(p, Type.HOME, "", "الشاشة الرئيسية");
        }

        // Scroll (direction from the words around the verb).
        String scrollArg = afterVerb(norm, SCROLL_VERBS);
        if (scrollArg != null && isScrollCommand(norm)) {
            boolean up = norm.contains("لفوق") || norm.contains("للاعلى")
                    || norm.contains("فوق") || norm.contains("اطلع")
                    || norm.contains("ارفع") || norm.contains(" up");
            return done(p, up ? Type.SCROLL_UP : Type.SCROLL_DOWN, "",
                    up ? "تمرير لفوق" : "تمرير لتحت");
        }

        if (isPhrase(norm, BACK_PHRASES)) {
            return done(p, Type.BACK, "", "رجوع");
        }

        // Send: verb alone, or verb + "الرسالة" style filler argument.
        String sendArg = afterVerb(norm, SEND_VERBS);
        if (sendArg != null) {
            String a = stripAl(stripFiller(sendArg));
            if (a.isEmpty() || a.equals("رساله") || a.equals("مسج")
                    || a.equals("رسالتي")) {
                return done(p, Type.SEND, "", "إرسال");
            }
        }

        // Open app.
        String openArg = afterVerb(norm, OPEN_VERBS);
        if (openArg != null) {
            if (isPhrase(openArg, HOME_PHRASES)) {
                return done(p, Type.HOME, "", "الشاشة الرئيسية");
            }
            p.app = resolveApp(openArg);
            String shown = p.app != null ? p.app.display : openArg;
            return done(p, Type.OPEN_APP, openArg, "فتح " + shown);
        }

        // Search.
        String searchArg = afterVerb(norm, SEARCH_VERBS);
        if (searchArg != null) {
            return done(p, Type.SEARCH, stripFiller(searchArg),
                    "بحث عن «" + searchArg + "»");
        }

        // Type (keep the argument as close to the original as possible).
        String typeArg = afterVerb(norm, TYPE_VERBS);
        if (typeArg != null) {
            p.rawArg = rawRemainder(rawStep);
            return done(p, Type.TYPE, typeArg, "كتابة «" + typeArg + "»");
        }

        // Click.
        String clickArg = afterVerb(norm, CLICK_VERBS);
        if (clickArg != null) {
            return done(p, Type.CLICK, stripFiller(clickArg),
                    "ضغط على «" + clickArg + "»");
        }

        // Bare app name alone means "open it": "واتساب" / "الانستا".
        // Exact alias only, so a sentence merely mentioning an app
        // ("احكيلي نكتة عن الواتساب") is not mistaken for a command.
        AppEntry bare = null;
        for (AppEntry e : APPS) {
            for (String alias : e.aliases) {
                if (norm.equals(alias)
                        || stripAl(norm).equals(stripAl(alias))) {
                    bare = e;
                    break;
                }
            }
            if (bare != null) break;
        }
        if (bare != null) {
            p.app = bare;
            return done(p, Type.OPEN_APP, norm, "فتح " + bare.display);
        }

        // Unknown: suggest the closest useful commands as tappable chips.
        p.type = Type.UNKNOWN;
        p.arg = norm;
        for (AppEntry e : APPS) {
            for (String alias : e.aliases) {
                if (alias.length() >= 3 && norm.contains(stripAl(alias))) {
                    p.suggestions.add("افتح " + e.display);
                    break;
                }
            }
            if (p.suggestions.size() >= 2) break;
        }
        if (norm.contains("بحث") || norm.contains("دور")) {
            p.suggestions.add("ابحث عن …");
        }
        for (String s : defaultSuggestions()) {
            if (p.suggestions.size() >= 4) break;
            if (!p.suggestions.contains(s)) p.suggestions.add(s);
        }
        return p;
    }

    private static boolean isScrollCommand(String norm) {
        // "نزل" alone is scroll; but "نزل تطبيق X" (download) is not.
        if (norm.contains("تطبيق") || norm.contains("برنامج")) return false;
        return norm.contains("تحت") || norm.contains("فوق")
                || norm.contains("لتحت") || norm.contains("لفوق")
                || norm.contains("اسفل") || norm.contains("اعلى")
                || norm.equals("مرر") || norm.equals("نزل")
                || norm.equals("انزل") || norm.equals("اطلع")
                || norm.equals("ارفع") || norm.startsWith("مرر")
                || norm.startsWith("اسحب") || norm.startsWith("scroll")
                || norm.startsWith("swipe");
    }

    /**
     * Original-case text after the type verb (for TYPE arguments).
     * v10: skips leading filler and the verb itself, so
     * «لو سمحت اكتب مرحبا» types «مرحبا», not «سمحت اكتب مرحبا»
     * (the old first-word strip did exactly that).
     */
    private static String rawRemainder(String rawStep) {
        String t = rawStep == null ? "" : rawStep.trim();
        if (t.isEmpty()) return "";
        String[] tokens = t.split("\\s+");
        int i = 0;
        while (i < tokens.length
                && FILLER.contains(normalize(tokens[i]))) {
            i++;
        }
        // Skip the type verb (one token, or «اكتب لي» two).
        if (i < tokens.length
                && afterVerb(normalize(tokens[i]), TYPE_VERBS) != null) {
            i++;
            if (i < tokens.length && "لي".equals(normalize(tokens[i]))) {
                i++;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (; i < tokens.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(tokens[i]);
        }
        return sb.toString().trim();
    }

    private static Parsed done(Parsed p, Type type, String arg, String what) {
        p.type = type;
        p.arg = arg == null ? "" : arg;
        p.understood = "فهمت: " + what;
        return p;
    }

    public static List<String> defaultSuggestions() {
        return Arrays.asList("افتح انستغرام", "افتح واتساب", "مرر لتحت", "ارجع");
    }
}

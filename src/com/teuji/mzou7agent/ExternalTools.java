package com.teuji.mzou7agent;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v14 external tools. The app does NOT create anything inside
 * itself; every creation request starts at once in an external
 * tool the engine picks itself (best installed free app first,
 * else official free site). A named tool/category is respected.
 * No waiting-for-destination state and no destination question.
 * Negation ("لا تفتح Lovable") opens nothing.
 *
 * Pure Java, unit-tested on a desktop JVM.
 */
final class ExternalTools {

    private ExternalTools() {}

    static final String CAT_WEB_APP = "web_app";
    static final String CAT_CODE = "code";
    static final String CAT_GAME = "game";
    static final String CAT_VIDEO = "video";
    static final String CAT_IMAGE = "image";
    static final String CAT_DESIGN = "design";
    static final String CAT_3D = "3d";
    static final String CAT_MUSIC = "music";
    static final String CAT_DOC = "doc";
    static final String CAT_SLIDES = "slides";

    static final String[][] TOOL_ALIASES = {
            {"lovable", "lovable|لوفابل|لوفبل"},
            {"base44", "base44|بيس44|بيس 44|بيس فورتي فور"},
            {"replit", "replit|ريبليت|ربليت"},
            {"bolt", "bolt|بولت"},
            {"v0", "v0|في زيرو|في0"},
            {"github", "github|قيت هب|جيت هب|غيت هب|قيتهب"},
            {"flutterflow", "flutterflow|فلاتر فلو|فلاترفلو"},
            {"acode", "acode|اي كود|ايكود"},
            {"termux", "termux|تيرمكس|ترمكس"},
            {"capcut", "capcut|كاب كت|كابكت|كاب كات"},
            {"vn", "vn|في ان|في إن"},
            {"youcut", "youcut|يو كت|يوكت"},
            {"canva", "canva|كانفا|كانفا برو"},
            {"figma", "figma|فيجما|فيغما"},
            {"leonardo", "leonardo|ليوناردو"},
            {"spline", "spline|سبلاين"},
            {"tinkercad", "tinkercad|تينكركاد|تنكر كاد"},
            // "مشي" alone is ordinary dialect (walking); Meshy by that
            // spelling only counts with explicit 3D context (named()).
            {"meshy", "meshy|ميشي"},
            {"blender", "blender|بلندر|بليندر"},
            {"unity", "unity|يونيتي|يونتي"},
            {"godot", "godot|جودو|غودو|قودو"},
            {"roblox", "roblox|روبلوكس|روبلوکس"},
            {"minecraft", "minecraft|ماين كرافت|ماينكرافت"},
            {"suno", "suno|سونو"},
            {"gdocs", "google docs|جوجل دوكس|قوقل دوكس|مستندات جوجل"},
            {"gslides", "google slides|جوجل سلايدز|شرائح جوجل"},
            {"vscodeweb", "vs code|vscode|في اس كود|فيجوال ستوديو كود"},
            {"codesandbox", "codesandbox|كود ساندبوكس|كود ساند بوكس"},
            {"jsfiddle", "jsfiddle|جي اس فيدل"},
    };

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    private static boolean hasWord(String t, String... words) {
        String padded = " " + t + " ";
        for (String w : words) {
            if (padded.contains(" " + CommandParser.normalize(w) + " ")) {
                return true;
            }
        }
        return false;
    }

    /** The catalog tool the user named explicitly, or null. */
    static ToolCatalog.Tool named(String raw) {
        if (raw == null) return null;
        String t = " " + CommandParser.normalize(raw) + " ";
        ToolCatalog.Tool best = null;
        int bestLen = 0;
        for (String[] row : TOOL_ALIASES) {
            for (String alias : row[1].split("\\|")) {
                String a = CommandParser.normalize(alias);
                boolean hit = a.length() <= 2
                        ? t.contains(" " + a + " ")
                        : t.contains(a);
                if (hit && a.length() > bestLen) {
                    ToolCatalog.Tool tool = ToolCatalog.byId(row[0]);
                    if (tool != null) {
                        best = tool;
                        bestLen = a.length();
                    }
                }
            }
        }
        if (best == null && t.contains(" مشي ")
                && has(t, "مجسم", "شخصيه", "3d", "موديل", "ثلاثي")) {
            best = ToolCatalog.byId("meshy");
        }
        return best;
    }

    /**
     * Does this creation tool fit the pending category? Used so
     * "افتح CapCut" completes a pending video edit, while opening an
     * unrelated tool during it stays an ordinary open (v11).
     */
    static boolean toolFitsCategory(ToolCatalog.Tool tool, String cat) {
        if (tool == null || cat == null || cat.isEmpty()) return false;
        String id = tool.id;
        if (CAT_VIDEO.equals(cat)) {
            return id.equals("capcut") || id.equals("vn")
                    || id.equals("youcut") || id.equals("canva");
        }
        if (CAT_WEB_APP.equals(cat)) {
            return id.equals("lovable") || id.equals("base44")
                    || id.equals("bolt") || id.equals("v0")
                    || id.equals("replit") || id.equals("flutterflow")
                    || id.equals("figma");
        }
        if (CAT_CODE.equals(cat)) {
            return id.equals("replit") || id.equals("github")
                    || id.equals("acode") || id.equals("termux")
                    || id.equals("lovable") || id.equals("bolt");
        }
        if (CAT_GAME.equals(cat)) {
            return id.equals("replit") || id.equals("godot")
                    || id.equals("unity") || id.equals("bolt")
                    || id.equals("roblox") || id.equals("minecraft")
                    || id.equals("lovable") || id.equals("base44")
                    || id.equals("v0");
        }
        if (CAT_3D.equals(cat)) {
            return id.equals("meshy") || id.equals("spline")
                    || id.equals("tinkercad") || id.equals("blender")
                    || id.equals("godot") || id.equals("unity");
        }
        if (CAT_IMAGE.equals(cat)) {
            return id.equals("leonardo") || id.equals("canva")
                    || id.equals("figma");
        }
        if (CAT_DESIGN.equals(cat)) {
            return id.equals("canva") || id.equals("figma")
                    || id.equals("leonardo");
        }
        if (CAT_MUSIC.equals(cat)) return id.equals("suno");
        if (CAT_DOC.equals(cat)) return id.equals("gdocs");
        if (CAT_SLIDES.equals(cat)) return id.equals("gslides");
        return false;
    }

    /**
     * Explicit negation of opening/using a destination or a free
     * editor: "لا تفتح Lovable", "ما بدي محرر مجاني". Opens nothing.
     *
     * v17: negation must govern an open/want verb directly. A bare
     * "لا/ما/مش" anywhere in the sentence is NOT negation — the
     * user writes "لا سياره" for "لـ سيارة", and v16 read that as
     * "don't open", killing his compound order with a dead reply.
     */
    static boolean isNegatedOpen(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        boolean negatedVerb = has(t,
                "لا تفتح", "لا تفتحي", "ما تفتح", "ما تفتحي",
                "متفتحش", "ما تفتحش", "لا تشغل", "ما تشغل",
                "لا تستخدم", "ما تستخدم", "لا تشتغل", "ما تشتغل",
                "لا تروح", "ما تروح", "اوعى تفتح", "اياك تفتح",
                "اوعى تشغل", "اياك تشغل");
        boolean dontWant = has(t, "ما بدي", "مابدي", "مش عايز",
                "مش عاوز", "ما عايز", "ما اريد", "لا اريد",
                "مش بدي", "مو بدي", "لا بدي");
        if (!negatedVerb && !dontWant) return false;
        boolean freeEditor = asksFreeToolWords(t);
        boolean namedTool = named(raw) != null;
        boolean toolNoun = has(t, "محرر", "موقع", "اداه", "تطبيق",
                "منصه", "برنامج");
        return (negatedVerb && (namedTool || freeEditor || toolNoun))
                || (dontWant && (freeEditor || namedTool || toolNoun));
    }

    private static boolean asksFreeToolWords(String t) {
        boolean free = has(t, "مجاني", "مجانا", "free");
        boolean tool = has(t, "محرر", "موقع برمجه", "موقع", "اداه",
                "تطبيق", "برنامج", "منصه", "editor");
        return free && tool;
    }

    /** True for "افتح محرر مجاني" style explicit free-tool requests. */
    static boolean asksFreeTool(String raw) {
        if (raw == null || isNegatedOpen(raw)) return false;
        String t = CommandParser.normalize(raw);
        boolean open = has(t, "افتح", "شغل", "وديني", "روح", "بدي",
                "اريد", "عطيني", "هات", "عايز", "ودي");
        return asksFreeToolWords(t) && open;
    }

    /**
     * v13: category named as a tool type — "تطبيق مونتاج", "محرر
     * فيديو", "موقع تصميم", "تطبيق برمجة", "تطبيق صور/موسيقى/3D/
     * مستندات". Requires a tool noun (تطبيق/برنامج/موقع/محرر/أداة/
     * منصة) next to the category word, so plain creation requests
     * ("اعملي فيديو") never match. Returns the category or null.
     */
    static String categoryPhraseCategory(String raw) {
        if (raw == null || isNegatedOpen(raw)) return null;
        String t = CommandParser.normalize(raw);
        boolean toolNoun = has(t, "تطبيق", "برنامج", "موقع", "محرر",
                "اداه", "منصه", "editor", "app");
        if (!toolNoun) return null;
        if (has(t, "مونتاج", "منتاج", "ايديت", "محرر فيديو",
                "محرر فيديوهات", "فيديوهات", "تعديل فيديو",
                "قص فيديو")) return CAT_VIDEO;
        if (has(t, "مجسم", "3d", "ثلاثي")) return CAT_3D;
        if (has(t, "موسيقى", "اغاني", "اغنيه", "صوتيات")) {
            return CAT_MUSIC;
        }
        if (has(t, "شرائح", "عروض تقديمي", "سلايدات",
                "بوربوينت")) return CAT_SLIDES;
        if (has(t, "مستندات", "مستند")) return CAT_DOC;
        if (has(t, "صناعه العاب", "صناعه لعبه", "تطوير العاب",
                "محرر العاب", "محرك العاب")) return CAT_GAME;
        if (has(t, "محرر كود", "محرر اكواد", "تعديل كود")) {
            return CAT_CODE;
        }
        if (has(t, "موقع برمجه", "منصه برمجه", "موقع بناء",
                "بناء مواقع", "انشاء مواقع", "صناعه مواقع",
                "بناء تطبيقات", "انشاء تطبيقات")) {
            return CAT_WEB_APP;
        }
        if (has(t, "برمجه", "كود", "اكواد")) return CAT_CODE;
        if (has(t, "تصميم", "شعارات", "بوستر")) return CAT_DESIGN;
        if (has(t, "صور", "صوره", "رسم")) return CAT_IMAGE;
        if (has(t, "فيديو")) return CAT_VIDEO;
        return null;
    }

    /**
     * v13: explicit category-open order — "افتح تطبيق مونتاج",
     * "شغّل محرر فيديو", "بدي تطبيق برمجة". This is an order to
     * obey immediately (choose the best installed, else official
     * free site, open it, say its name), exactly like "افتح محرر
     * مجاني" — never a reason to ask him to rephrase.
     */
    static String categoryOpenCategory(String raw) {
        if (raw == null || isNegatedOpen(raw)
                || isWebSearchIntent(raw)) return null;
        String cat = categoryPhraseCategory(raw);
        if (cat == null) return null;
        String t = CommandParser.normalize(raw);
        boolean open = has(t, "افتح", "افتحي", "افتحلي", "شغل",
                "شغلي", "شغللي", "وديني", "روح على", "ادخل",
                "هات", "عطيني", "جيب", "خذني", "open", "launch");
        return (open || wantWord(t)) ? cat : null;
    }

    /** "أنت اختر" / "أي شي" — he delegates the choice after asking. */
    static boolean isYouChoose(String raw) {
        if (raw == null || isNegatedOpen(raw)) return false;
        String t = CommandParser.normalize(raw);
        if (t.split(" ").length > 5) return false;
        return has(t, "انت اختر", "اختر انت", "انت اختار",
                "اختار انت", "انت قرر", "قرر انت", "على ذوقك",
                "اي شي", "اي حاجه", "اللي بدك ياه", "اللي يعجبك",
                "ما بيفرق", "مابفرق", "اختارلي", "اخترلي",
                "you choose", "any");
    }

    /** Does a requested category complete this pending category? */
    static boolean categoryFitsPending(String cat, String pendingCat) {
        if (cat == null || pendingCat == null
                || pendingCat.isEmpty()) return false;
        if (cat.equals(pendingCat)) return true;
        if (CAT_WEB_APP.equals(pendingCat)) return CAT_CODE.equals(cat);
        if (CAT_CODE.equals(pendingCat)) return CAT_WEB_APP.equals(cat);
        if (CAT_GAME.equals(pendingCat)) {
            return CAT_CODE.equals(cat) || CAT_WEB_APP.equals(cat);
        }
        if (CAT_IMAGE.equals(pendingCat)) return CAT_DESIGN.equals(cat);
        if (CAT_DESIGN.equals(pendingCat)) return CAT_IMAGE.equals(cat);
        return false;
    }

    /** Bare category open with no extra creation content. */
    static boolean isBareCategoryOpen(String raw) {
        if (categoryOpenCategory(raw) == null) return false;
        String t = CommandParser.normalize(raw);
        // v17: a compound order ("افتح محرر فيديو وسويلي فيديو")
        // carries a creation verb — it must start the work inside
        // the tool, not merely open it, however short it is.
        // (Not creationVerb(): "حرر" hides inside "محرر" itself.)
        if (has(t, "واعمل", "واعملي", "وسوي", "وسويلي", "ومنتج",
                "وتنمتج", "وتمنتج", "وصمم", "وصمملي", "وبرمج",
                "واكتب", "وارسم", "منتجلي", "تنمتجلي", "تمنتجلي",
                "اعملي", "سويلي", "صمملي", "برمجلي")) {
            return false;
        }
        return t.split(" ").length <= 5
                && !has(t, "عن ", "لعيد", "لمطعم", "لشخصيه",
                        "لا سياره", "باغنيه", "بأغنيه");
    }

    /** Web-search intent: a search, never a destination opening. */
    static boolean isWebSearchIntent(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        boolean searchVerb = t.startsWith("ابحث") || t.startsWith("ابحثلي")
                || has(t, "ابحث على الانترنت", "ابحث في الانترنت",
                        "ابحث بالانترنت", "ابحث في الويب", "دور في الانترنت",
                        "دور على الانترنت", "فتش في الانترنت",
                        "ابحث عن", "دور عن", "فتش عن");
        if (!searchVerb) return false;
        return !has(t, "في الواتس", "في الانستا", "في التطبيق",
                "في المحادثه", "داخل", "في يوتيوب", "في تيك توك");
    }

    /** "نزّل فيديو من CapCut" is not installing the tool. */
    static boolean isDownloadFromTool(String raw) {
        if (raw == null || named(raw) == null) return false;
        String t = CommandParser.normalize(raw);
        if (!has(t, "نزل", "تنزيل", "حمل", "تحميل", "صدر")) {
            return false;
        }
        return has(t, "فيديو من", "فيديو على", "المونتاج من",
                "تصميم من", "صوره من", "صور من", "ملف من",
                "شغلي من", "شغلي على", "من عند");
    }

    private static boolean creationVerb(String t) {
        return has(t, "اعمل", "اعملي", "اصنع", "انشئ", "انشاء", "سوي",
                "سويلي", "صمم", "برمج", "اكتب", "منتج", "تنمتج",
                "تمنتج", "ولد", "جهز",
                "ابني", "بناء", "طور", "عدل", "اصلح", "ارسم", "الف",
                "حرر", "قص", "ركب", "make", "create", "build",
                "design", "edit");
    }

    private static boolean wantWord(String t) {
        return hasWord(t, "بدي", "عايز", "عاوز", "ودي", "ابي", "ابغى",
                "اريد", "محتاج", "لازمني", "بدنا", "عايزين");
    }

    private static String categoryNoun(String t) {
        if (has(t, "اغنيه", "موسيقى", "لحن", "راب",
                "انشوده", "نشيد")) return CAT_MUSIC;
        if (has(t, "مونتاج", "ايديت", "amv", "velocity",
                "ريلز")) return CAT_VIDEO;
        if (has(t, "3d", "مجسم", "شخصيه ثلاثيه", "ثلاثي الابعاد",
                "موديل ثلاثي")) return CAT_3D;
        if (has(t, "عرض تقديمي", "سلايدات", "شرائح", "بوربوينت",
                "بريزنتيشن")) return CAT_SLIDES;
        if (has(t, "مستند", "سيره ذاتيه", "سي في", "بحث مدرسي",
                "مقال")) return CAT_DOC;
        if (has(t, "شعار", "لوجو", "بوستر", "منشور", "غلاف",
                "تصميم واجهه", "واجهه تطبيق")) return CAT_DESIGN;
        if (has(t, "صوره", "صور", "رسمه", "لوحه")) return CAT_IMAGE;
        if (has(t, "لعبه", "العاب")) return CAT_GAME;
        if (has(t, "موقع", "متجر", "تطبيق ويب", "منصه", "لوحه تحكم",
                "تطبيق جوال", "تطبيق اندرويد")) return CAT_WEB_APP;
        if (has(t, "كود", "سكربت", "بايثون", "python",
                "جافا")) return CAT_CODE;
        return null;
    }

    /**
     * Creation category, or null. Covers verb forms ("اعملي لعبة"),
     * want forms ("بدي لعبة ثعبان", "بدي موقع لمطعم"), strong words
     * alone ("مونتاج فيديو لعيد ميلاد", "شعار لمحلي") and edit verbs
     * ("حرر/قصّ فيديو"). Phone control/searches are not creation.
     */
    static String creationCategory(String raw) {
        if (raw == null) return null;
        if (isWebSearchIntent(raw) || isNegatedOpen(raw)) return null;
        String t = CommandParser.normalize(raw);
        if (has(t, "شغل فيديو", "شغلي فيديو", "افتح فيديو",
                "اتفرج", "اسمع اغنيه", "شغل اغنيه")) {
            return null;
        }
        String noun = categoryNoun(t);
        boolean verb = creationVerb(t);
        boolean want = wantWord(t);
        if (has(t, "فيديو", "فيديوهات", "ريلز") && has(t, "حرر",
                "قص", "منتج", "تنمتج", "تمنتج", "مونتاج",
                "ايديت", "ركب")) {
            return CAT_VIDEO;
        }
        if (verb && has(t, "فيديو", "ريلز")) return CAT_VIDEO;
        if (verb && has(t, "شخصيه")) return CAT_3D;
        if (verb && has(t, "برمج")) {
            return noun != null ? noun : CAT_CODE;
        }
        if (verb && has(t, "تطبيق", "برنامج") && noun == null) {
            return CAT_WEB_APP;
        }
        if (noun != null && (verb || want)) return noun;
        if (has(t, "مونتاج")) return CAT_VIDEO;
        if (hasWord(t, "شعار", "لوجو") || has(t, "شعار ل", "لوجو ل")) {
            return CAT_DESIGN;
        }
        return null;
    }

    static boolean isCreationRequest(String raw) {
        return creationCategory(raw) != null;
    }

    /** Category implied by type words in a free-editor request. */
    static String freeTypeCategory(String raw) {
        if (raw == null) return null;
        String t = CommandParser.normalize(raw);
        if (has(t, "فيديو", "مونتاج", "ايديت")) return CAT_VIDEO;
        if (has(t, "مجسم", "3d", "ثلاثي")) return CAT_3D;
        if (has(t, "اغنيه", "موسيقى")) return CAT_MUSIC;
        if (has(t, "شرائح", "عرض تقديمي", "سلايدات")) return CAT_SLIDES;
        if (has(t, "مستند", "مقال", "سيره ذاتيه")) return CAT_DOC;
        if (has(t, "شعار", "تصميم", "بوستر")) return CAT_DESIGN;
        if (has(t, "صوره", "صور", "رسم")) return CAT_IMAGE;
        if (has(t, "لعبه", "العاب")) return CAT_GAME;
        if (has(t, "محرر كود", "محرر اكواد", "تعديل كود", "كود")) {
            return CAT_CODE;
        }
        if (has(t, "موقع", "برمجه", "تطبيق", "منصه")) {
            return CAT_WEB_APP;
        }
        return null;
    }

    /** A bare type answer after "أي نوع؟": "فيديو", "تصميم", "كود"… */
    static boolean isCategoryAnswer(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        if (t.split(" ").length > 4) return false;
        return categoryPhraseCategory(raw) != null
                || freeTypeCategory(raw) != null
                || hasWord(t, "فيديو", "تصميم", "كود", "برمجه", "صور",
                        "موسيقى", "مستندات", "شرائح", "العاب", "مجسمات");
    }

    private static String[] freeCandidates(String cat, String raw) {
        String t = CommandParser.normalize(raw == null ? "" : raw);
        if (CAT_VIDEO.equals(cat)) {
            return new String[]{"vn", "youcut", "capcut", "canva"};
        }
        DestinationConstraints.Constraints cons =
                DestinationConstraints.parse(raw);
        if (CAT_CODE.equals(cat)) {
            if (cons.manual || cons.noAi) {
                return new String[]{"acode", "vscodeweb",
                        "codesandbox", "jsfiddle", "termux",
                        "github"};
            }
            if (has(t, "محرر")) {
                return new String[]{"acode", "termux", "replit"};
            }
            return new String[]{"replit", "acode", "termux"};
        }
        if (CAT_WEB_APP.equals(cat)) {
            if (cons.manual || cons.noAi) {
                return new String[]{"acode", "vscodeweb",
                        "codesandbox", "jsfiddle", "termux"};
            }
            return new String[]{"lovable", "base44", "replit", "bolt", "v0", "flutterflow"};
        }
        if (CAT_GAME.equals(cat)) {
            return new String[]{"replit", "godot", "bolt", "unity"};
        }
        if (CAT_DESIGN.equals(cat)) {
            return new String[]{"canva", "figma", "leonardo"};
        }
        if (CAT_IMAGE.equals(cat)) {
            // v19: drawing requests go to real drawing apps
            // first (installed preferred), generation is extra.
            if (has(t, "رسم", "لوحه", "ارسم")) {
                return new String[]{"ibispaint", "krita",
                        "sketchbook", "medibang",
                        "infinitepainter", "leonardo", "canva"};
            }
            return new String[]{"leonardo", "canva", "figma"};
        }
        if (CAT_3D.equals(cat)) {
            return new String[]{"meshy", "tinkercad", "spline", "blender"};
        }
        if (CAT_MUSIC.equals(cat)) return new String[]{"suno"};
        if (CAT_DOC.equals(cat)) return new String[]{"gdocs"};
        if (CAT_SLIDES.equals(cat)) return new String[]{"gslides", "canva"};
        return new String[0];
    }

    private static boolean toolInstalled(ToolCatalog.Tool tool,
                                         Set<String> installed) {
        if (tool == null || installed == null) return false;
        if (tool.androidPackage != null
                && installed.contains(tool.androidPackage)) return true;
        for (String alt : tool.altPackages) {
            if (installed.contains(alt)) return true;
        }
        return false;
    }

    /**
     * Free destination for an explicit "افتح محرر مجاني". A tool named
     * in the same sentence wins. No context at all returns null: the
     * caller asks which type instead of guessing. Prefers an
     * installed free app in every category.
     */
    static ToolCatalog.Tool freeChoice(String raw, String pendingTask,
                                       Set<String> installed) {
        ToolCatalog.Tool namedTool = named(raw);
        if (namedTool != null && DestinationConstraints.allowed(
                namedTool.id,
                DestinationConstraints.parse(raw))) {
            return namedTool;
        }
        // v13: a category he named ("افتح تطبيق مونتاج", reply
        // "تطبيق مونتاج") decides the tool, not the pending task.
        String cat = categoryPhraseCategory(raw);
        if (cat == null) cat = creationCategory(pendingTask);
        if (cat == null) cat = freeTypeCategory(raw);
        if (cat == null) cat = creationCategory(raw);
        if (cat == null) return null;
        return choiceForCategory(cat, raw, installed);
    }

    /** Best tool for a category he asked to open (v13). */
    static ToolCatalog.Tool categoryChoice(String raw,
                                           Set<String> installed) {
        ToolCatalog.Tool namedTool = named(raw);
        if (namedTool != null && DestinationConstraints.allowed(
                namedTool.id,
                DestinationConstraints.parse(raw))) {
            return namedTool;
        }
        String cat = categoryPhraseCategory(raw);
        if (cat == null) cat = freeTypeCategory(raw);
        if (cat == null) return null;
        return choiceForCategory(cat, raw, installed);
    }

    /**
     * v14 auto choice: the engine picks the tool itself and starts
     * at once — named tool wins, then a category he named, then the
     * creation category of the task. Installed free apps first,
     * else the official free site. Never asks where to work.
     */
    static ToolCatalog.Tool autoChoice(String raw,
                                       java.util.Set<String> installed) {
        ToolCatalog.Tool namedTool = named(raw);
        if (namedTool != null && DestinationConstraints.allowed(
                namedTool.id,
                DestinationConstraints.parse(raw))) {
            return namedTool;
        }
        String cat = categoryPhraseCategory(raw);
        if (cat == null) cat = creationCategory(raw);
        if (cat == null) cat = freeTypeCategory(raw);
        if (cat == null) cat = CAT_VIDEO;
        return choiceForCategory(cat, raw, installed);
    }

    /** Ordered fallback tools for a category: installed first. */
    static java.util.List<ToolCatalog.Tool> candidatesForCategory(
            String cat, String raw, java.util.Set<String> installed) {
        java.util.List<ToolCatalog.Tool> out =
                new java.util.ArrayList<ToolCatalog.Tool>();
        String[] ids = freeCandidates(cat, raw);
        DestinationConstraints.Constraints cons =
                DestinationConstraints.parse(raw);
        for (String id : ids) {
            if (!DestinationConstraints.allowed(id, cons)) continue;
            ToolCatalog.Tool t = ToolCatalog.byId(id);
            if (t != null && toolInstalled(t, installed)
                    && !out.contains(t)) out.add(t);
        }
        for (String id : ids) {
            if (!DestinationConstraints.allowed(id, cons)) continue;
            ToolCatalog.Tool t = ToolCatalog.byId(id);
            if (t != null && !out.contains(t)) out.add(t);
        }
        if (out.isEmpty()) {
            ToolCatalog.Tool t = choiceForCategory(
                    cat == null ? CAT_VIDEO : cat, raw, installed);
            if (t != null) out.add(t);
        }
        return out;
    }

    /** Category of a job/task for auto choice and fallbacks. */
    static String jobCategory(String raw) {
        String cat = categoryPhraseCategory(raw);
        if (cat == null) cat = creationCategory(raw);
        if (cat == null) cat = freeTypeCategory(raw);
        return cat == null ? CAT_VIDEO : cat;
    }

    private static ToolCatalog.Tool choiceForCategory(
            String cat, String raw, Set<String> installed) {
        String[] candidates = freeCandidates(cat, raw);
        DestinationConstraints.Constraints cons =
                DestinationConstraints.parse(raw);
        ToolCatalog.Tool fallback = null;
        for (String id : candidates) {
            if (!DestinationConstraints.allowed(id, cons)) continue;
            ToolCatalog.Tool tool = ToolCatalog.byId(id);
            if (tool == null) continue;
            if (fallback == null) fallback = tool;
            if (toolInstalled(tool, installed)) return tool;
        }
        switch (cat) {
            case CAT_VIDEO: return ToolCatalog.byId("capcut");
            case CAT_WEB_APP: return ToolCatalog.byId("lovable");
            case CAT_CODE: {
                String t = CommandParser.normalize(
                        raw == null ? "" : raw);
                if (cons.manual || cons.noAi
                        || cons.excludedIds.contains("replit")) {
                    return ToolCatalog.byId("acode");
                }
                return ToolCatalog.byId(has(t, "محرر")
                        ? "acode" : "replit");
            }
            default: return fallback;
        }
    }

    static String freeReasonAr(ToolCatalog.Tool tool) {
        if (tool == null) return "";
        switch (tool.id) {
            case "capcut":
                return "اخترت CapCut لأنه محرر فيديو مجاني قوي على "
                        + "الهاتف والمتصفح، والمزايا الأساسية دون دفع.";
            case "vn":
                return "اخترت VN لأنه مثبت عندك ومجاني أساساً "
                        + "ويعمل دون حساب.";
            case "youcut":
                return "اخترت YouCut لأنه مثبت عندك ومجاني "
                        + "ويعمل دون حساب.";
            case "acode":
                return "اخترت Acode لأنه محرر كود مجاني على الهاتف "
                        + "ويعمل دون حساب.";
            case "termux":
                return "اخترت Termux لأنه مثبت عندك ومجاني ومفتوح "
                        + "المصدر، وبيشغّل الكود على الهاتف نفسه.";
            case "godot":
                return "اخترت Godot لأنه مثبت عندك ومحرك ألعاب "
                        + "مجاني ومفتوح المصدر على الهاتف.";
            case "lovable":
                return "اخترت Lovable لأنه يبني مواقع وتطبيقات ويب "
                        + "من وصف، وله رصيد مجاني يومي (يحتاج حساباً).";
            case "base44":
                return "اخترت Base44 لأنه مثبت عندك ويبني تطبيقات "
                        + "ويب من وصف، وله رصيد مجاني محدود "
                        + "(يحتاج حساباً).";
            case "replit":
                return "اخترت Replit لأنه بيئة برمجة سحابية تشغّل "
                        + "الكود فعلياً، وله خطة مجانية محدودة "
                        + "(يحتاج حساباً).";
            case "tinkercad":
                return "اخترت Tinkercad لأنه مجاني بالكامل للنمذجة "
                        + "3D (يحتاج حساب Autodesk).";
            case "meshy":
                return "اخترت Meshy لأنه مثبت عندك ويولّد مجسمات "
                        + "3D برصيد مجاني عند التسجيل (يحتاج حساباً).";
            case "leonardo":
                return "اخترت Leonardo لأنه يولّد صوراً برصيد مجاني "
                        + "يومي (يحتاج حساباً).";
            case "canva":
                return "اخترت Canva لأنه تصميم مجاني بقوالب جاهزة "
                        + "(يحتاج حساباً، وبعض القوالب Pro).";
            case "figma":
                return "اخترت Figma لأنه مثبت عندك ومجاني أساساً، "
                        + "بس انتبه: تطبيق الهاتف للمعاينة والتعليق، "
                        + "والتحرير الكامل من متصفح كمبيوتر.";
            case "suno":
                return "اخترت Suno لأنه ينشئ أغاني برصيد مجاني "
                        + "يومي (يحتاج حساباً).";
            case "vscodeweb":
                return "اخترت VS Code for Web لأنه محرر كود"
                        + " يدوي مجاني بالمتصفح، والكود بينكتب"
                        + " ملف ملف.";
            case "codesandbox":
                return "اخترت CodeSandbox لأنه محرر كود يدوي"
                        + " مجاني بالمتصفح مع معاينة فورية.";
            case "jsfiddle":
                return "اخترت JSFiddle لأنه محرر ويب يدوي"
                        + " مجاني وبسيط للتجربة الفورية.";
            case "gdocs":
                return "اخترت Google Docs لأنه مجاني بحساب Google.";
            case "gslides":
                return "اخترت Google Slides لأنه مجاني بحساب Google.";
            default:
                return "اخترت " + tool.name + " لأنه الخيار المجاني "
                        + "الأنسب لهذا النوع من الشغل.";
        }
    }

    static String suggestionsAr(String category) {
        if (category == null) return "";
        switch (category) {
            case CAT_VIDEO: return "أمثلة: CapCut أو VN أو Canva";
            case CAT_3D: return "أمثلة: Meshy أو Spline أو Tinkercad";
            case CAT_IMAGE: return "أمثلة: Leonardo أو Canva";
            case CAT_DESIGN: return "أمثلة: Canva أو Figma";
            case CAT_MUSIC: return "مثال: Suno";
            case CAT_DOC: return "مثال: Google Docs";
            case CAT_SLIDES: return "مثال: Google Slides";
            case CAT_GAME: return "أمثلة: Replit أو Bolt أو Godot";
            case CAT_CODE: return "أمثلة: Replit أو Acode أو GitHub";
            case CAT_WEB_APP:
                return "أمثلة: Lovable أو Base44 أو Replit أو Bolt";
            default: return "";
        }
    }

    // ---- Destination reply (catalog / installed app / https URL) ----

    static final int DEST_NONE = 0;
    static final int DEST_CATALOG = 1;
    static final int DEST_APP = 2;
    static final int DEST_URL = 3;

    static final class Destination {
        int kind = DEST_NONE;
        ToolCatalog.Tool tool;
        String label = "";
        String packageName = "";
        String url = "";
    }

    private static final Pattern HTTPS_URL = Pattern.compile(
            "https://[^\\s\"'<>]+", Pattern.CASE_INSENSITIVE);

    /** First explicit public https URL, or null. http is refused. */
    static String explicitHttpsUrl(String raw) {
        if (raw == null) return null;
        Matcher m = HTTPS_URL.matcher(raw);
        if (!m.find()) return null;
        String url = m.group();
        while (url.length() > 8
                && ".,!?؟،؛:)]}»".indexOf(
                        url.charAt(url.length() - 1)) >= 0) {
            url = url.substring(0, url.length() - 1);
        }
        return WebTools.isPublicHttpsUrl(url) ? url : null;
    }

    static String replyName(String raw) {
        String t = CommandParser.normalize(raw == null ? "" : raw);
        String[] prefixes = {"افتحلي على", "افتح على", "افتحلي", "افتح",
                "روح على", "ادخل على", "وديني على", "اشتغل على",
                "باستخدام", "استخدم", "على", "في", "ب"};
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String p : prefixes) {
                String np = CommandParser.normalize(p);
                if (t.equals(np)) return "";
                if (t.startsWith(np + " ")) {
                    t = t.substring(np.length()).trim();
                    changed = true;
                }
            }
        }
        return t;
    }

    /**
     * Matches a spoken name against installed labels (label, package
     * pairs). Exact match wins, then contained label (longest).
     * Ambiguous near matches return null — never a guess.
     */
    static String[] matchInstalled(String raw, List<String[]> installed) {
        if (raw == null || installed == null) return null;
        String reply = replyName(raw);
        if (reply.isEmpty()) return null;
        String replyNoAl = CommandParser.stripAl(reply);
        // Known app by Arabic name -> installed package candidate,
        // even when the installed label is English (يوتيوب/YouTube).
        CommandParser.AppEntry known = CommandParser.resolveApp(reply);
        if (known != null) {
            for (String pkg : known.packages) {
                for (String[] pair : installed) {
                    if (pair != null && pair.length >= 2
                            && pkg.equals(pair[1])) {
                        return pair;
                    }
                }
            }
        }
        String[] common = commonApp(raw);
        if (common != null) {
            for (String pkg : common[2].split(",")) {
                for (String[] pair : installed) {
                    if (pair != null && pair.length >= 2
                            && pkg.trim().equals(pair[1])) {
                        return pair;
                    }
                }
            }
        }
        String[] best = null;
        int bestScore = 0;
        int secondScore = 0;
        for (String[] pair : installed) {
            if (pair == null || pair.length < 2) continue;
            String label = CommandParser.normalize(pair[0]);
            String labelNoAl = CommandParser.stripAl(label);
            int score = 0;
            if (label.equals(reply) || labelNoAl.equals(replyNoAl)) {
                score = 100;
            } else if (pair[1].equalsIgnoreCase(reply.trim())) {
                score = 90;
            } else if (labelNoAl.length() >= 3
                    && (replyNoAl.contains(labelNoAl)
                        || labelNoAl.contains(replyNoAl))) {
                score = 60 + labelNoAl.length();
            } else if (replyNoAl.length() >= 4
                    && labelNoAl.length() >= 4) {
                double sim = nameSimilarity(replyNoAl, labelNoAl);
                if (sim >= 0.72) score = 58 + (int) (sim * 20);
            }
            if (score > bestScore) {
                secondScore = bestScore;
                bestScore = score;
                best = pair;
            } else if (score > secondScore) {
                secondScore = score;
            }
        }
        if (best == null || bestScore < 60) return null;
        if (bestScore < 100 && bestScore == secondScore) return null;
        return best;
    }

    // ---- Common apps by Arabic/English spoken name (v11) ----
    // display | aliases | packages | official site. Lets "يوتيوب"
    // resolve even when the installed label is English "YouTube",
    // and falls back to the official site when not installed.
    private static final String[][] COMMON_APPS = {
            {"يوتيوب", "يوتيوب|يوتوب|يو تيوب|youtube",
                    "com.google.android.youtube",
                    "https://www.youtube.com"},
            {"واتساب", "واتساب|واتس|الواتس|whatsapp",
                    "com.whatsapp,com.whatsapp.w4b",
                    "https://www.whatsapp.com"},
            {"انستغرام", "انستغرام|انستجرام|انستقرام|انستا|instagram|insta",
                    "com.instagram.android",
                    "https://www.instagram.com"},
            {"تيليغرام", "تيليغرام|تليغرام|تلغرام|telegram",
                    "org.telegram.messenger,org.thunderdog.challegram",
                    "https://telegram.org"},
            {"تيك توك", "تيك توك|تيكتوك|tiktok|tik tok",
                    "com.zhiliaoapp.musically,com.ss.android.ugc.trill",
                    "https://www.tiktok.com"},
            {"فيسبوك", "فيسبوك|فيس بوك|فيس|facebook",
                    "com.facebook.katana,com.facebook.lite",
                    "https://www.facebook.com"},
            {"مسنجر", "مسنجر|ماسنجر|messenger",
                    "com.facebook.orca", "https://www.messenger.com"},
            {"سناب شات", "سناب شات|سنابشات|سناب|snapchat",
                    "com.snapchat.android", "https://www.snapchat.com"},
            {"إكس (تويتر)", "تويتر|اكس|twitter",
                    "com.twitter.android", "https://x.com"},
            {"كروم", "كروم|المتصفح|chrome", "com.android.chrome",
                    "https://www.google.com/chrome/"},
            {"جيميل", "جيميل|gmail|الايميل|البريد",
                    "com.google.android.gm", "https://mail.google.com"},
            {"خرائط جوجل", "خرائط|الخرائط|خرائط جوجل|خرائط قوقل|maps",
                    "com.google.android.apps.maps",
                    "https://maps.google.com"},
            {"متجر بلاي",
                    "متجر بلاي|بلاي ستور|جوجل بلاي|قوقل بلاي|المتجر|play store|google play",
                    "com.android.vending", "https://play.google.com"},
            {"كاب كت", "كاب كت|كابكت|كاب كات|capcut",
                    "com.lemon.lvoverseas", "https://www.capcut.com"},
            {"كانفا", "كانفا|canva", "com.canva.editor",
                    "https://www.canva.com"},
            {"سبوتيفاي", "سبوتيفاي|spotify", "com.spotify.music",
                    "https://open.spotify.com"},
            {"نتفليكس", "نتفليكس|netflix", "com.netflix.mediaclient",
                    "https://www.netflix.com"},
            {"ديسكورد", "ديسكورد|discord", "com.discord",
                    "https://discord.com"},
            {"بنترست", "بنترست|pinterest", "com.pinterest",
                    "https://www.pinterest.com"},
            {"زوم", "زوم|zoom", "com.zoom.videomeetings",
                    "https://zoom.us"},
            {"لينكدإن", "لينكدإن|لينكدان|linkedin",
                    "com.linkedin.android", "https://www.linkedin.com"},
            {"ريديت", "ريديت|reddit", "com.reddit.frontpage",
                    "https://www.reddit.com"},
    };

    /** Common-app row for a spoken name, or null. */
    static String[] commonApp(String raw) {
        String reply = replyName(raw);
        if (reply.isEmpty()) return null;
        String replyNoAl = CommandParser.stripAl(reply);
        String[] best = null;
        int bestLen = 0;
        for (String[] row : COMMON_APPS) {
            for (String alias : row[1].split("\\|")) {
                String a = CommandParser.stripAl(
                        CommandParser.normalize(alias));
                if ((replyNoAl.equals(a)
                        || (a.length() >= 3
                            && replyNoAl.contains(a)))
                        && a.length() > bestLen) {
                    best = row;
                    bestLen = a.length();
                }
            }
        }
        return best;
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

    /** 0..1 similarity for fuzzy app-name matching (typos/dialect). */
    static double nameSimilarity(String a, String b) {
        String x = CommandParser.stripAl(CommandParser.normalize(a));
        String y = CommandParser.stripAl(CommandParser.normalize(b));
        if (x.isEmpty() || y.isEmpty()) return 0;
        if (x.equals(y)) return 1;
        int max = Math.max(x.length(), y.length());
        return 1.0 - (double) editDistance(x, y) / max;
    }

    /** Closest installed/common names to suggest, best first. */
    static List<String> nearestNames(String raw,
                                     List<String[]> installed,
                                     int limit) {
        String reply = replyName(raw);
        List<String[]> scored = new ArrayList<String[]>();
        java.util.Set<String> seen = new java.util.HashSet<String>();
        if (installed != null) {
            for (String[] pair : installed) {
                if (pair == null || pair.length < 1) continue;
                double sim = nameSimilarity(reply, pair[0]);
                if (sim >= 0.45 && seen.add(pair[0])) {
                    scored.add(new String[]{pair[0],
                            String.valueOf((int) (sim * 1000))});
                }
            }
        }
        for (String[] row : COMMON_APPS) {
            double sim = nameSimilarity(reply, row[0]);
            for (String alias : row[1].split("\\|")) {
                sim = Math.max(sim, nameSimilarity(reply, alias));
            }
            if (sim >= 0.45 && seen.add(row[0])) {
                scored.add(new String[]{row[0],
                        String.valueOf((int) (sim * 1000))});
            }
        }
        java.util.Collections.sort(scored,
                new java.util.Comparator<String[]>() {
                    @Override public int compare(String[] a,
                                                 String[] b) {
                        return Integer.parseInt(b[1])
                                - Integer.parseInt(a[1]);
                    }
                });
        List<String> out = new ArrayList<String>();
        for (String[] row : scored) {
            if (out.size() >= limit) break;
            out.add(row[0]);
        }
        return out;
    }

    /** Plain-language destination failure with near suggestions. */
    static String friendlyDestinationErrorAr(String raw, String pending,
                                             List<String[]> installed) {
        List<String> near = nearestNames(raw, installed, 3);
        StringBuilder sb = new StringBuilder();
        sb.append("ما فهمت اسم الأداة «").append(raw)
                .append("». ");
        if (!near.isEmpty()) {
            sb.append("قصدك واحد من هدول: ");
            for (int i = 0; i < near.size(); i++) {
                if (i > 0) sb.append("، ");
                sb.append(near.get(i));
            }
            sb.append("؟ ");
        }
        sb.append("سمّي التطبيق أو الموقع مثل ما بيظهر عندك، ")
                .append("أو قل نوعه مثل «تطبيق مونتاج»، أو الصق ")
                .append("رابطه، وبنفّذ فوراً.\n")
                .append("شغلك «").append(pending)
                .append("» محفوظ بالطابور وما ضاع؛ قل «ارجعي ")
                .append("كملي الشغل» وبكمل من نفس النقطة.");
        return sb.toString();
    }

    static Destination resolveDestination(String raw,
                                          List<String[]> installed) {
        Destination d = new Destination();
        if (raw == null || isNegatedOpen(raw)) return d;
        String url = explicitHttpsUrl(raw);
        if (url != null) {
            d.kind = DEST_URL;
            d.url = url;
            d.label = url;
            return d;
        }
        ToolCatalog.Tool tool = named(raw);
        if (tool != null) {
            d.kind = DEST_CATALOG;
            d.tool = tool;
            d.label = tool.name;
            return d;
        }
        String[] app = matchInstalled(raw, installed);
        if (app != null) {
            d.kind = DEST_APP;
            d.label = app[0];
            d.packageName = app[1];
            return d;
        }
        // Known common app, not installed: its official site.
        String[] common = commonApp(raw);
        if (common != null) {
            d.kind = DEST_URL;
            d.label = common[0];
            d.url = common[3];
            return d;
        }
        return d;
    }

    // ---- open_app guard ----

    static boolean isCreationToolPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        for (ToolCatalog.Tool tool : ToolCatalog.ALL) {
            if ("shizuku".equals(tool.id)) continue;
            if (pkg.equals(tool.androidPackage)) return true;
            for (String alt : tool.altPackages) {
                if (pkg.equals(alt)) return true;
            }
        }
        return false;
    }

    /**
     * A catalog creation app may open via the general agent only when
     * the user's original task named that tool, asked for a free
     * editor, or is the follow-up instruction for that named tool.
     */
    static boolean openAppAllowed(String pkg, String originalTask) {
        if (!isCreationToolPackage(pkg)) return true;
        if (originalTask == null) return false;
        if (isNegatedOpen(originalTask)) return false;
        if (asksFreeTool(originalTask)) return true;
        // v14: a creation request authorizes the engine-chosen tool,
        // and the follow-up instruction inside that tool.
        if (isCreationRequest(originalTask)) return true;
        if (originalTask.contains("المهمة الأصلية")) return true;
        if (categoryOpenCategory(originalTask) != null) return true;
        if (isYouChoose(originalTask)) return true;
        ToolCatalog.Tool namedTool = named(originalTask);
        if (namedTool != null
                && (pkg.equals(namedTool.androidPackage)
                    || contains(namedTool.altPackages, pkg))) {
            return true;
        }
        String t = CommandParser.normalize(originalTask);
        for (ToolCatalog.Tool tool : ToolCatalog.ALL) {
            if (pkg.equals(tool.androidPackage)
                    || contains(tool.altPackages, pkg)) {
                if (t.contains(CommandParser.normalize(tool.name))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean contains(String[] arr, String v) {
        if (arr == null) return false;
        for (String s : arr) if (s != null && s.equals(v)) return true;
        return false;
    }

    static String promptFor(ToolCatalog.Tool tool, String task) {
        return promptFor(tool == null ? "" : tool.name, task);
    }

    static String promptFor(String toolName, String task) {
        StringBuilder sb = new StringBuilder();
        sb.append("المهمة: ").append(task == null ? "" : task.trim())
                .append("\n\n");
        String cat = creationCategory(task);
        if (CAT_VIDEO.equals(cat)) {
            sb.append("نفّذ مونتاجاً احترافياً داخل هذه الأداة "
                    + "الخارجية: قصّ المقاطع على الإيقاع، انتقالات "
                    + "ناعمة، تصحيح ألوان، نصوص عربية واضحة، "
                    + "وموسيقى مناسبة من المكتبة المسموحة. اسألني "
                    + "عن اختيار الصور/المقاطع والموسيقى من هاتفي "
                    + "قبل التصدير، وصدّر بجودة عالية دون علامة "
                    + "مائية إن أمكن مجاناً.");
        } else if (CAT_3D.equals(cat)) {
            sb.append("أنشئ مجسماً/شخصية 3D مفصّلة بالوصف أعلاه "
                    + "داخل هذه الأداة الخارجية: خامات واقعية، "
                    + "إضاءة جيدة، وقابلية تصدير GLB/OBJ منها. "
                    + "اعرض معاينة من أكثر من زاوية قبل الاعتماد "
                    + "النهائي.");
        } else if (CAT_IMAGE.equals(cat) || CAT_DESIGN.equals(cat)) {
            sb.append("صمّم بجودة عالية وأسلوب نظيف داخل هذه "
                    + "الأداة الخارجية، بنص عربي صحيح إن وُجد نص، "
                    + "ومقاس مناسب للاستخدام المذكور. اعرض أكثر "
                    + "من خيار إن أمكن.");
        } else if (CAT_MUSIC.equals(cat)) {
            sb.append("أنشئ أغنية/مقطوعة بالوصف أعلاه داخل هذه "
                    + "الأداة الخارجية: كلمات عربية إن طُلب غناء، "
                    + "إيقاع واضح، وبنية (مقدمة/لازمة/مقطع).");
        } else if (CAT_DOC.equals(cat) || CAT_SLIDES.equals(cat)) {
            sb.append("اكتب محتوى منظماً بالعربية الفصيحة "
                    + "المبسطة داخل هذه الأداة الخارجية، بعناوين "
                    + "واضحة، دون اختلاق معلومات؛ واذكر المصادر "
                    + "عند الحاجة.");
        } else {
            sb.append("ابنِه كاملاً وشغّالاً فعلياً لا نموذجاً "
                    + "شكلياً داخل هذه الأداة الخارجية: واجهة "
                    + "عربية RTL متجاوبة مع الجوال، كل الأزرار "
                    + "والوظائف تعمل، بيانات حقيقية أو حالات "
                    + "فارغة صادقة دون معلومات وهمية، ومعاينة "
                    + "مباشرة أجرّبها. استخدم المزايا المجانية "
                    + "فقط، ولا تنشر ولا تدفع ولا تربط حسابات "
                    + "دون سؤالي أولاً.");
        }
        if (toolName != null && !toolName.trim().isEmpty()) {
            sb.append("\n(الأداة المختارة: ").append(toolName.trim())
                    .append(")");
        }
        return sb.toString();
    }

    /**
     * Officially documented prompt prefill URL, or null. Only
     * Lovable documents this (https://lovable.dev/#prompt=<encoded>,
     * opens unsubmitted).
     */
    static String prefillUrl(ToolCatalog.Tool tool, String prompt) {
        if (tool == null || prompt == null) return null;
        if (!"lovable".equals(tool.id)) return null;
        try {
            String enc = URLEncoder.encode(prompt, "UTF-8")
                    .replace("+", "%20");
            return "https://lovable.dev/#prompt=" + enc;
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    static String agentInstruction(ToolCatalog.Tool tool, String task,
                                   boolean prefilled) {
        return agentInstruction(tool == null ? "" : tool.name, task,
                prefilled, false);
    }

    static String agentInstruction(String toolName, String task,
                                   boolean prefilled,
                                   boolean clipboardVerified) {
        String prompt = promptFor(toolName, task);
        return "المهمة الأصلية: " + task + "\n"
                + "فتحت أداة " + toolName
                + " لأنها الأنسب لطلب المستخدم. اشتغل داخل هذه "
                + "الأداة، وإذا وقفت عند حد أو خطأ لا تستسلم: "
                + "جرّب طريقة ثانية جواتها وبلّغ بالنتيجة "
                + "الحقيقية حتى أكمل بأداة بديلة إن لزم. "
                + (prefilled
                        ? "وصف المهمة مُعبّأ مسبقاً في حقل الإدخال؛ "
                                + "راجعه ثم اضغط إرسال/إنشاء."
                        : clipboardVerified
                                ? "وصف المهمة المفصّل منسوخ ومتحقق منه "
                                        + "في الحافظة؛ اضغط حقل الإدخال "
                                        + "المناسب واستخدم فعل paste "
                                        + "للصقه ثم اضغط إرسال/إنشاء."
                                : "حاولت نسخ وصف المهمة للحافظة وما "
                                        + "قدرت أتحقق من النسخ، فاكتب "
                                        + "الوصف التالي بنفسك في حقل "
                                        + "الإدخال:\n" + prompt)
                + "\nتابع التقدم على الشاشة وبلّغ بالنتيجة الحقيقية. "
                + "إذا ظهر تسجيل دخول أو كابتشا أو دفع أو نشر، "
                + "توقّف فوراً واطلب تدخّل المستخدم ثم تابع بعده. "
                + "لا تدّعِ إنشاء أو إدخالاً لم يحدث فعلياً.";
    }

    static List<String[]> pairs(String... labelPkg) {
        List<String[]> out = new ArrayList<String[]>();
        for (int i = 0; i + 1 < labelPkg.length; i += 2) {
            out.add(new String[]{labelPkg[i], labelPkg[i + 1]});
        }
        return out;
    }
}

package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * v7 tool catalog: official-source creative/dev tools the agent can
 * recommend, open, or help install. Pure Java (no Android imports) so
 * the catalog, installed-status, and compatibility logic are unit
 * tested on a desktop JVM (test/V7PhoneTest.java).
 *
 * Honesty rules baked into the data:
 *  - Only official URLs / official Android package names.
 *  - Tools with no Android editor (Unity, Blender, Roblox Studio,
 *    Minecraft Java) say so and name the real alternative instead of
 *    pretending a phone version exists.
 *  - minSdk / size figures are approximate ("تقريبي") and 0 means
 *    "not verified", never invented precision.
 */
final class ToolCatalog {

    private ToolCatalog() {}

    // ---- Platform kinds -------------------------------------------------
    static final int PLATFORM_ANDROID = 1;        // real Android app
    static final int PLATFORM_CLOUD = 2;          // runs in the browser
    static final int PLATFORM_DESKTOP = 3;        // computer only
    static final int PLATFORM_ANDROID_CLOUD = 4;  // app + web version

    static String platformArabic(int platform) {
        switch (platform) {
            case PLATFORM_ANDROID: return "تطبيق أندرويد";
            case PLATFORM_CLOUD: return "سحابي (بالمتصفح)";
            case PLATFORM_DESKTOP: return "كمبيوتر فقط";
            case PLATFORM_ANDROID_CLOUD: return "أندرويد + سحابي";
            default: return "غير معروف";
        }
    }

    static final class Tool {
        final String id;
        final String name;
        final String category;       // Arabic category label
        final String whatItDoes;     // Arabic, one or two lines
        final String officialUrl;    // official site / download page
        final String androidPackage; // official package, or null
        final String[] altPackages;  // other official packages (free/paid)
        final int platform;
        final int minSdk;            // approximate; 0 = n/a or unverified
        final String[] abis;         // supported ABIs; null = any / n/a
        final int approxSizeMb;      // approximate download size; 0 = n/a
        final String compatNote;     // Arabic honest caveats / alternative

        Tool(String id, String name, String category, String whatItDoes,
             String officialUrl, String androidPackage, String[] altPackages,
             int platform, int minSdk, String[] abis, int approxSizeMb,
             String compatNote) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.whatItDoes = whatItDoes;
            this.officialUrl = officialUrl;
            this.androidPackage = androidPackage;
            this.altPackages = altPackages == null ? new String[0] : altPackages;
            this.platform = platform;
            this.minSdk = minSdk;
            this.abis = abis;
            this.approxSizeMb = approxSizeMb;
            this.compatNote = compatNote;
        }

        /** True when this tool can actually be installed on the phone. */
        boolean installableOnAndroid() {
            return androidPackage != null
                    && (platform == PLATFORM_ANDROID
                        || platform == PLATFORM_ANDROID_CLOUD);
        }
    }

    private static final String[] ABI_COMMON =
            {"arm64-v8a", "armeabi-v7a", "x86_64", "x86"};

    static final List<Tool> ALL = Collections.unmodifiableList(Arrays.asList(
        new Tool("termux", "Termux", "برمجة وطرفية",
            "طرفية لينكس حقيقية على الهاتف: بايثون وNode وGit وأدوات سطر أوامر كاملة.",
            "https://termux.dev", "com.termux", null,
            PLATFORM_ANDROID, 24, ABI_COMMON, 110,
            "نسخة Google Play قديمة ومتوقفة؛ النسخة الرسمية الحديثة من F-Droid أو GitHub (روابطها في termux.dev). الحجم يكبر مع الحزم المثبتة داخله."),
        new Tool("acode", "Acode", "برمجة وطرفية",
            "محرر أكواد قوي على الهاتف مع معاينة ويب وإضافات وطرفية مدمجة.",
            "https://acode.app", "com.foxdebug.acodefree",
            new String[]{"com.foxdebug.acode"},
            PLATFORM_ANDROID, 26, null, 30,
            "النسخة المجانية على Google Play (com.foxdebug.acodefree)؛ المدفوعة/F-Droid باسم com.foxdebug.acode. أندرويد 8 أو أحدث تقريباً."),
        new Tool("vscodeweb", "VS Code for Web", "برمجة وطرفية",
            "محرر كود يدوي كامل بالمتصفح (vscode.dev) من مايكروسوفت، مجاني ودون تثبيت.",
            "https://vscode.dev", null, null,
            PLATFORM_CLOUD, 0, null, 0,
            "سحابي بالمتصفح؛ فتح مجلدات محلية محدود على الجوال، والملفات تُحفظ/تُنزّل من المتصفح."),
        new Tool("codesandbox", "CodeSandbox", "برمجة وطرفية",
            "محرر كود يدوي سحابي مجاني مع معاينة فورية ومشاريع ويب كاملة.",
            "https://codesandbox.io", null, null,
            PLATFORM_CLOUD, 0, null, 0,
            "سحابي بالمتصفح؛ المجاني محدود الموارد، والدخول بحساب Google/GitHub."),
        new Tool("jsfiddle", "JSFiddle", "برمجة وطرفية",
            "محرر ويب يدوي مجاني وبسيط: HTML/CSS/JavaScript مع تشغيل فوري.",
            "https://jsfiddle.net", null, null,
            PLATFORM_CLOUD, 0, null, 0,
            "سحابي بالمتصفح؛ مناسب لتجارب الويب الصغيرة لا للمشاريع الكبيرة."),
        new Tool("godot", "Godot Engine", "صناعة ألعاب",
            "محرك ألعاب 2D/3D مجاني ومفتوح المصدر، وله محرر أندرويد رسمي لصنع الألعاب من الهاتف.",
            "https://godotengine.org/download/android/",
            "org.godotengine.editor.v4", null,
            PLATFORM_ANDROID, 24, ABI_COMMON, 160,
            "محرر الأندرويد رسمي لكنه تجريبي: الواجهة غير مهيأة للمس تماماً (كيبورد/ماوس يساعدان كثيراً)، وتصدير اللعبة النهائي أسهل من الكمبيوتر. يحتاج OpenGL ES 3 على الأقل."),
        new Tool("unity", "Unity / Unity Hub", "صناعة ألعاب",
            "محرك ألعاب احترافي (C#) لألعاب الجوال والكمبيوتر والكونسول.",
            "https://unity.com/download", null, null,
            PLATFORM_DESKTOP, 0, null, 0,
            "لا يوجد محرر Unity للأندرويد؛ Unity Hub والمحرر للكمبيوتر فقط. البديل العملي على الهاتف: Godot، أو كمبيوتر سحابي تشغّل عليه Unity عن بُعد."),
        new Tool("blender", "Blender", "ثلاثي الأبعاد وتصميم",
            "برنامج مجسمات وأنيميشن ومونتاج 3D مجاني ومفتوح المصدر.",
            "https://www.blender.org/download/", null, null,
            PLATFORM_DESKTOP, 0, null, 0,
            "لا توجد نسخة أندرويد رسمية من Blender. البدائل على الهاتف: Meshy/Spline/Tinkercad، أو كمبيوتر/كمبيوتر سحابي لـBlender الكامل."),
        new Tool("github", "GitHub", "برمجة وطرفية",
            "استضافة أكواد ومشاريع: مستودعات، مراجعة، Issues، ونشر صفحات ويب.",
            "https://github.com", "com.github.android", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 60,
            "تطبيق الأندرويد الرسمي للتصفح والمراجعة؛ العمل الكامل على الأكواد من المتصفح أو Termux مع Git."),
        new Tool("figma", "Figma", "ثلاثي الأبعاد وتصميم",
            "تصميم واجهات وتطبيقات تعاونياً من المتصفح.",
            "https://www.figma.com", "com.figma.mirror", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 40,
            "تطبيق الأندرويد الرسمي (Figma Mirror) للمعاينة والتعليق على التصاميم، لا للتحرير الكامل؛ التحرير الحقيقي من متصفح كمبيوتر."),
        new Tool("replit", "Replit", "بناء تطبيقات بالذكاء الاصطناعي",
            "بيئة برمجة سحابية مع وكيل ذكاء اصطناعي يبني تطبيقات ومواقع من وصف.",
            "https://replit.com", "com.replit.app", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 80,
            "له تطبيق أندرويد رسمي، والموقع يعمل بالمتصفح أيضاً. يحتاج حساباً وإنترنت؛ الخطة المجانية محدودة."),
        new Tool("base44", "Base44", "بناء تطبيقات بالذكاء الاصطناعي",
            "بناء تطبيقات ويب كاملة (واجهة + قاعدة بيانات + تسجيل دخول) من وصف نصي.",
            "https://base44.com", "com.base44.android", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "له تطبيق أندرويد رسمي والموقع يعمل بالمتصفح. يحتاج حساباً؛ المجاني محدود الرصيد."),
        new Tool("lovable", "Lovable", "بناء تطبيقات بالذكاء الاصطناعي",
            "بناء مواقع وتطبيقات ويب بالذكاء الاصطناعي من وصف، مع معاينة ونشر.",
            "https://lovable.dev", "dev.lovable.build", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "له تطبيق أندرويد رسمي والموقع يعمل بالمتصفح، ويدعم تعبئة البرومبت من الرابط رسمياً. يحتاج حساباً؛ المجاني محدود يومياً."),
        new Tool("bolt", "Bolt", "بناء تطبيقات بالذكاء الاصطناعي",
            "بناء تطبيقات ويب كاملة بالذكاء الاصطناعي داخل المتصفح (من StackBlitz).",
            "https://bolt.new", null, null,
            PLATFORM_CLOUD, 0, null, 0,
            "سحابي فقط بالمتصفح. يحتاج حساباً للاستمرار؛ المجاني محدود الرصيد."),
        new Tool("v0", "v0 by Vercel", "بناء تطبيقات بالذكاء الاصطناعي",
            "توليد واجهات وتطبيقات ويب (Next.js/React) من وصف نصي مع معاينة ونشر على Vercel.",
            "https://v0.app", null, null,
            PLATFORM_CLOUD, 0, null, 0,
            "سحابي فقط بالمتصفح (الرابط الرسمي الحالي v0.app). يحتاج حساب Vercel؛ المجاني محدود."),
        new Tool("flutterflow", "FlutterFlow", "بناء تطبيقات بالذكاء الاصطناعي",
            "بناء تطبيقات جوال Flutter بسحب وإفلات ومساعدة ذكاء اصطناعي، مع تصدير الكود.",
            "https://flutterflow.io", null, null,
            PLATFORM_CLOUD, 0, null, 0,
            "سحابي: يعمل بالمتصفح ويفضَّل شاشة كبيرة. بناء APK/AAB النهائي ضمن خطط مدفوعة عادة."),
        new Tool("roblox", "Roblox", "صناعة ألعاب",
            "لعب عوالم Roblox على الهاتف؛ صناعة العوالم تتم بـRoblox Studio على الكمبيوتر.",
            "https://www.roblox.com", "com.roblox.client", null,
            PLATFORM_ANDROID_CLOUD, 26, ABI_COMMON, 200,
            "تطبيق الهاتف للعب فقط؛ Studio للصناعة كمبيوتر فقط (Windows/Mac). أكواد Lua تُكتب في Replit/Acode ثم تُلصق في Studio على الكمبيوتر."),
        new Tool("minecraft", "Minecraft", "صناعة ألعاب",
            "لعبة البناء والبقاء؛ نسخة الهاتف هي Bedrock الرسمية من Mojang.",
            "https://www.minecraft.net", "com.mojang.minecraftpe", null,
            PLATFORM_ANDROID, 26, ABI_COMMON, 900,
            "نسخة الهاتف (Bedrock) مدفوعة على Google Play وحجمها كبير. نسخة Java للكمبيوتر فقط ولا تعمل على الهاتف."),
        new Tool("capcut", "CapCut", "مونتاج فيديو",
            "مونتاج فيديو احترافي على الهاتف والمتصفح: قص وانتقالات وفلاتر ونصوص وموسيقى وتصدير.",
            "https://www.capcut.com", "com.lemon.lvoverseas", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "مجاني مع مزايا Pro مدفوعة؛ بعض المزايا تحتاج حساباً. المونتاج يتم داخل CapCut نفسه."),
        new Tool("vn", "VN Video Editor", "مونتاج فيديو",
            "محرر فيديو على الهاتف بخط زمني متعدد الطبقات وتصدير عالي الجودة.",
            "https://vlognow.me", "com.frontrow.vlog", null,
            PLATFORM_ANDROID, 26, null, 0,
            "مجاني مع Pro مدفوع؛ يعمل أساساً دون حساب."),
        new Tool("youcut", "YouCut", "مونتاج فيديو",
            "محرر فيديو بسيط وسريع على الهاتف للقص والدمج والموسيقى.",
            "https://www.inshot.com", "com.camerasideas.trimmer", null,
            PLATFORM_ANDROID, 26, null, 0,
            "مجاني بإعلانات مع نسخة مدفوعة؛ دون حساب."),
        new Tool("canva", "Canva", "تصميم وصور",
            "تصميم شعارات ومنشورات وبوسترات وفيديوهات قصيرة بقوالب جاهزة، تطبيقاً ومتصفحاً.",
            "https://www.canva.com", "com.canva.editor", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "يحتاج حساباً؛ مجاني مع Pro مدفوع لبعض القوالب والمزايا."),
        new Tool("leonardo", "Leonardo AI", "تصميم وصور",
            "توليد صور بالذكاء الاصطناعي من وصف نصي مع أنماط متعددة.",
            "https://leonardo.ai", "ai.leonardo.leonardo", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "يحتاج حساباً؛ رصيد مجاني يومي محدود وخطط مدفوعة."),
        new Tool("ibispaint", "ibis Paint X", "رسم",
            "تطبيق رسم احترافي على الهاتف: فرش وطبقات وألوان وتسجيل ضربات.",
            "https://ibispaint.com", "jp.ne.ibis.ibispaintx.app", null,
            PLATFORM_ANDROID, 26, null, 0,
            "مجاني بإعلانات مع مزايا مدفوعة؛ يعمل دون حساب."),
        new Tool("krita", "Krita", "رسم",
            "برنامج رسم رقمي مفتوح المصدر بفرش وطبقات احترافية.",
            "https://krita.org", "org.krita", null,
            PLATFORM_ANDROID, 26, null, 0,
            "مجاني ومفتوح المصدر؛ واجهته أقرب للكمبيوتر."),
        new Tool("sketchbook", "SketchBook", "رسم",
            "دفتر رسم رقمي بفرش طبيعية وطبقات من Autodesk.",
            "https://www.sketchbook.com", "com.adsk.sketchbook", null,
            PLATFORM_ANDROID, 26, null, 0,
            "مجاني أساساً مع مزايا مدفوعة."),
        new Tool("medibang", "MediBang Paint", "رسم",
            "رسم ومانغا بفرش وطبقات ومواد جاهزة على الهاتف.",
            "https://medibangpaint.com",
            "com.medibang.android.paint.tablet",
            new String[]{"com.medibang.android.paint"},
            PLATFORM_ANDROID, 26, null, 0,
            "مجاني بإعلانات؛ بعض المواد بحساب."),
        new Tool("infinitepainter", "Infinite Painter", "رسم",
            "رسم واقعي بفرش زيتية ومائية وطبقات على الهاتف.",
            "https://www.infinitestudio.art",
            "com.brakefield.painter", null,
            PLATFORM_ANDROID, 26, null, 0,
            "مجاني أساساً مع أدوات مدفوعة."),
        new Tool("spline", "Spline", "ثلاثي الأبعاد وتصميم",
            "تصميم مشاهد وشخصيات 3D تفاعلية للويب من المتصفح مع تصدير.",
            "https://spline.design", null, null,
            PLATFORM_CLOUD, 0, null, 0,
            "محرر متصفح فقط، لا تطبيق أندرويد للمحرر. يحتاج حساباً؛ مجاني محدود وبعض التصدير مدفوع."),
        new Tool("tinkercad", "Tinkercad", "ثلاثي الأبعاد وتصميم",
            "نمذجة 3D بسيطة للمبتدئين والطباعة ثلاثية الأبعاد من المتصفح.",
            "https://www.tinkercad.com", "com.tinkercad.www.twa", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "مجاني بالكامل بحساب Autodesk؛ تطبيق الهاتف غلاف ويب لا محرر أصلي كامل."),
        new Tool("meshy", "Meshy", "ثلاثي الأبعاد وتصميم",
            "توليد مجسمات وشخصيات 3D من وصف نصي أو صورة مع تصدير GLB/OBJ.",
            "https://www.meshy.ai", "ai.meshy.app", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "يحتاج حساباً؛ رصيد مجاني عند التسجيل وخطط Pro مدفوعة."),
        new Tool("suno", "Suno", "موسيقى",
            "إنشاء أغانٍ وموسيقى بالذكاء الاصطناعي من وصف، مع كلمات وغناء.",
            "https://suno.com", "com.suno.android", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "يحتاج حساباً؛ رصيد مجاني يومي، والحقوق التجارية للخطط المدفوعة."),
        new Tool("gdocs", "Google Docs", "مستندات وعروض",
            "كتابة وتحرير المستندات والمقالات والسير الذاتية مع حفظ سحابي.",
            "https://workspace.google.com/products/docs/",
            "com.google.android.apps.docs.editors.docs", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "مجاني بحساب Google الشخصي."),
        new Tool("gslides", "Google Slides", "مستندات وعروض",
            "إنشاء عروض تقديمية وشرائح مع قوالب وحفظ سحابي.",
            "https://workspace.google.com/products/slides/",
            "com.google.android.apps.docs.editors.slides", null,
            PLATFORM_ANDROID_CLOUD, 26, null, 0,
            "مجاني بحساب Google الشخصي."),
        new Tool("shizuku", "Shizuku", "أدوات نظام",
            "يمنح التطبيقات المصرّح لها صلاحيات ADB (shell) دون روت، لمهام نظام متقدمة.",
            "https://shizuku.rikka.app", "moe.shizuku.privileged.api", null,
            PLATFORM_ANDROID, 24, null, 5,
            "يحتاج تفعيلاً بعد كل إعادة تشغيل: تصحيح لاسلكي (أندرويد 11+) أو كمبيوتر ADB أو روت. التثبيت وحده لا يمنح أي صلاحية.")
    ));

    static Tool byId(String id) {
        if (id == null) return null;
        for (Tool t : ALL) if (t.id.equals(id)) return t;
        return null;
    }

    static List<String> categories() {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (Tool t : ALL) out.add(t.category);
        return new ArrayList<>(out);
    }

    static List<Tool> byCategory(String category) {
        List<Tool> out = new ArrayList<>();
        for (Tool t : ALL) if (t.category.equals(category)) out.add(t);
        return out;
    }

    /** Keyword search over id/name/category/description (Arabic or English). */
    static List<Tool> search(String query) {
        List<Tool> out = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return out;
        String q = query.trim().toLowerCase();
        for (Tool t : ALL) {
            String hay = (t.id + " " + t.name + " " + t.category + " "
                    + t.whatItDoes).toLowerCase();
            if (hay.contains(q)) out.add(t);
        }
        return out;
    }

    // ---- Installed status ------------------------------------------------

    /** True if the tool's official package (or an official variant) is in the set. */
    static boolean isInstalled(Tool tool, Set<String> installedPackages) {
        if (tool == null || installedPackages == null) return false;
        if (tool.androidPackage != null
                && installedPackages.contains(tool.androidPackage)) return true;
        for (String alt : tool.altPackages) {
            if (installedPackages.contains(alt)) return true;
        }
        return false;
    }

    /** Short Arabic status line for the UI. */
    static String statusArabic(Tool tool, Set<String> installedPackages) {
        if (tool == null) return "";
        if (isInstalled(tool, installedPackages)) return "مثبت على هاتفك ✓";
        switch (tool.platform) {
            case PLATFORM_CLOUD:
                return "سحابي — يفتح بالمتصفح، لا يحتاج تثبيتاً";
            case PLATFORM_DESKTOP:
                return "كمبيوتر فقط — لا نسخة هاتف رسمية";
            default:
                return "غير مثبت — يمكن تثبيته من المصدر الرسمي";
        }
    }

    // ---- Compatibility ---------------------------------------------------

    static final class CompatResult {
        final boolean ok;        // no hard blocker found
        final String arabic;     // human-readable verdict + reasons
        CompatResult(boolean ok, String arabic) {
            this.ok = ok;
            this.arabic = arabic;
        }
    }

    /**
     * Generic compatibility check (pure, unit-tested).
     *
     * @param deviceSdk      device API level (Build.VERSION.SDK_INT)
     * @param deviceAbis     device ABIs (Build.SUPPORTED_ABIS), may be null
     * @param freeBytes      free storage bytes; negative = unknown
     * @param requiredMinSdk tool minimum API level; 0 = unknown / n/a
     * @param requiredAbis   ABIs the tool ships; null/empty = any
     * @param requiredBytes  storage needed (download + install); 0 = unknown
     */
    static CompatResult checkCompat(int deviceSdk, String[] deviceAbis,
                                    long freeBytes, int requiredMinSdk,
                                    String[] requiredAbis, long requiredBytes) {
        List<String> blockers = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        if (requiredMinSdk > 0) {
            if (deviceSdk < requiredMinSdk) {
                blockers.add("يحتاج أندرويد API " + requiredMinSdk
                        + " أو أحدث، وهاتفك API " + deviceSdk);
            }
        } else {
            notes.add("الحد الأدنى لإصدار أندرويد غير مؤكد");
        }

        if (requiredAbis != null && requiredAbis.length > 0) {
            if (deviceAbis == null || deviceAbis.length == 0) {
                notes.add("معمارية المعالج غير معروفة");
            } else if (!abiMatches(deviceAbis, requiredAbis)) {
                blockers.add("لا يدعم معمارية معالج هاتفك ("
                        + deviceAbis[0] + ")");
            }
        }

        if (requiredBytes > 0) {
            if (freeBytes < 0) {
                notes.add("المساحة الحرة غير معروفة");
            } else if (freeBytes < requiredBytes) {
                blockers.add("المساحة الحرة لا تكفي: يحتاج تقريباً "
                        + formatMb(requiredBytes) + " والمتاح "
                        + formatMb(freeBytes));
            }
        }

        StringBuilder sb = new StringBuilder();
        if (blockers.isEmpty()) {
            sb.append("متوافق مع هاتفك على الأرجح");
        } else {
            sb.append("غير متوافق: ");
            sb.append(joinArabic(blockers));
        }
        if (!notes.isEmpty()) {
            sb.append(" (ملاحظة: ").append(joinArabic(notes)).append(')');
        }
        return new CompatResult(blockers.isEmpty(), sb.toString());
    }

    /**
     * Compatibility of a catalog tool with this device. Cloud/desktop
     * tools are not "incompatible" — they just don't install here, and
     * the verdict says so plainly. Install footprint is estimated at
     * twice the download size (download + unpacked app + data headroom).
     */
    static CompatResult compatForTool(Tool tool, int deviceSdk,
                                      String[] deviceAbis, long freeBytes) {
        if (tool == null) return new CompatResult(false, "أداة غير معروفة");
        if (tool.platform == PLATFORM_CLOUD) {
            return new CompatResult(true,
                    "سحابية: تعمل من متصفح هاتفك، لا تحتاج تثبيتاً ولا مساحة. "
                    + tool.compatNote);
        }
        if (tool.platform == PLATFORM_DESKTOP) {
            return new CompatResult(false,
                    "لا تعمل على الهاتف. " + tool.compatNote);
        }
        long required = tool.approxSizeMb > 0
                ? tool.approxSizeMb * 2L * 1024L * 1024L : 0L;
        CompatResult base = checkCompat(deviceSdk, deviceAbis, freeBytes,
                tool.minSdk, tool.abis, required);
        return new CompatResult(base.ok,
                base.arabic + ". " + tool.compatNote);
    }

    /** ABI intersection; a 64-bit device also runs 32-bit builds. */
    static boolean abiMatches(String[] deviceAbis, String[] requiredAbis) {
        if (deviceAbis == null || requiredAbis == null) return false;
        Set<String> have = new LinkedHashSet<>(Arrays.asList(deviceAbis));
        // Normalise: arm64 devices list armeabi-v7a too, but be safe.
        if (have.contains("arm64-v8a")) have.add("armeabi-v7a");
        if (have.contains("x86_64")) have.add("x86");
        for (String req : requiredAbis) {
            if (have.contains(req)) return true;
        }
        return false;
    }

    private static String formatMb(long bytes) {
        long mb = bytes / (1024L * 1024L);
        if (mb >= 1024) {
            return String.format(java.util.Locale.US, "%.1fGB", mb / 1024.0);
        }
        return mb + "MB";
    }

    private static String joinArabic(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append("؛ ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }
}

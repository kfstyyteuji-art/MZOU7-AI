package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * v22 create-button finder (pure logic).
 *
 * The user's real failure: «اصنع لي لعبة» — every app's create
 * button differs in size, shape and name, so the agent tapped at
 * random. This finder never guesses randomly: it scores every
 * visible element semantically (Arabic/English synonyms for
 * create/new/project/game/design/video…), visually (icon-only
 * round FAB, «+» glyph, plausible button size) and positionally
 * (bottom FAB corner, top toolbar corners, centre call-to-action),
 * penalises look-alikes (open/import/templates/settings/delete/
 * share/search/profile), and returns a ranked attempt list. The
 * caller taps candidates in score order, verifies a creation
 * screen really opened after each tap, and learns the winner per
 * package. Below the threshold it taps nothing and says so.
 */
final class CreateButtonFinder {

    private CreateButtonFinder() {}

    static final int MIN_SCORE = 40;

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s).trim();
    }

    private static boolean containsAny(String both,
                                       String[] needles) {
        for (String n : needles) {
            if (both.contains(norm(n))) return true;
        }
        return false;
    }

    // Strong creation phrases (project/game/design/video/file…).
    private static final String[] STRONG = {
            "مشروع جديد", "انشاء مشروع", "إنشاء مشروع",
            "new project", "create project", "create a project",
            "لعبه جديده", "لعبة جديدة", "انشاء لعبه",
            "إنشاء لعبة", "اصنع لعبه", "اصنع لعبة", "new game",
            "create game", "create a game", "make a game",
            "تصميم جديد", "انشاء تصميم", "new design",
            "create design", "فيديو جديد", "new video",
            "create video", "ملف جديد", "new file",
            "مستند جديد", "new document", "منشور جديد",
            "new post", "create post", "عرض جديد",
            "new presentation", "موقع جديد", "new website",
            "تطبيق جديد", "new app", "create app",
            "انشاء جديد", "إنشاء جديد", "create new",
            "ابدأ مشروع", "ابدا مشروع", "start project",
            "ابدأ من الصفر", "ابدا من الصفر", "start from scratch",
            "قالب فارغ", "blank project", "blank canvas",
            "لوحه جديده", "لوحة جديدة", "new canvas",
            "رسمه جديده", "رسمة جديدة", "new drawing",
            "اغنيه جديده", "أغنية جديدة", "new song",
            "قصه جديده", "قصة جديدة", "new story"};

    // Medium creation words (need clickability/position support).
    private static final String[] MEDIUM = {
            "انشاء", "إنشاء", "create", "اصنع", "صنع", "make",
            "new", "جديد", "جديده", "جديدة", "add", "اضافه",
            "إضافة", "ابدأ", "ابدا", "start", "بدء", "بلش",
            "مشروع", "project", "لعبه", "لعبة", "game"};

    // Look-alikes that are NOT creation.
    private static final String[] NEGATIVE = {
            "فتح مشروع", "open project", "مشاريعي", "my projects",
            "استيراد", "import", "قوالب", "templates",
            "الاعدادات", "الإعدادات", "settings", "حذف",
            "delete", "مشاركه", "مشاركة", "share", "بحث",
            "search", "الملف الشخصي", "profile", "حسابي",
            "تسجيل", "login", "sign in", "ترقيه", "ترقية",
            "upgrade", "premium", "اشتراك", "subscribe",
            "العب", "play now", "العب الان", "العب الآن",
            "متابعه", "متابعة", "follow", "اعجاب", "إعجاب",
            "like", "تعليق", "comment", "رجوع", "back",
            "اغلاق", "إغلاق", "close", "الغاء", "إلغاء",
            "cancel", "حفظ", "save", "تصدير", "export"};

    /**
     * Score one element as the create button. screenW/H give
     * positional priors; learnedCx/Cy (or -1) boost the spot this
     * app used last time.
     */
    static int score(AppUnderstanding.El e, int screenW,
                     int screenH, int learnedCx, int learnedCy) {
        if (e == null) return 0;
        String t = norm(e.text);
        String d = norm(e.desc);
        String both = t + " " + d;
        int score = 0;

        if (containsAny(both, STRONG)) score = 100;
        else if (containsAny(both, MEDIUM)) score = 48;

        String rawText = e.text.trim();
        String rawDesc = e.desc.trim();
        boolean plusGlyph = rawText.equals("+")
                || rawDesc.equals("+") || rawText.equals("＋")
                || rawDesc.equals("＋") || rawText.equals("✚")
                || rawText.equals("⊕");
        if (plusGlyph && e.clickable) score = Math.max(score, 68);

        // Icon-only clickable of FAB-like size: many editors use a
        // bare round «+»/pencil icon with no text at all. Only a
        // candidate when it sits in a classic create position.
        boolean iconOnly = t.isEmpty() && d.isEmpty()
                && e.clickable;
        if (iconOnly && e.w >= 90 && e.w <= 260
                && e.h >= 90 && e.h <= 260
                && Math.abs(e.w - e.h) <= 60) {
            score = Math.max(score, 42);
        }

        if (score == 0) return 0;
        if (e.clickable) score += 14;
        else score -= 18;

        // Plausible button size; tiny decorations / full-screen
        // containers are not the button.
        if (e.w > 0 && e.h > 0) {
            if (e.w < 36 || e.h < 36) score -= 30;
            if (screenW > 0 && e.w > screenW * 0.92
                    && e.h > screenH * 0.5) score -= 40;
        }

        // Positional priors.
        if (screenW > 0 && screenH > 0) {
            double fx = (double) e.cx / screenW;
            double fy = (double) e.cy / screenH;
            boolean bottomCorner = fy > 0.78
                    && (fx > 0.72 || fx < 0.28);
            boolean topCorner = fy < 0.16
                    && (fx > 0.72 || fx < 0.28);
            boolean centreCta = fy > 0.35 && fy < 0.8
                    && fx > 0.25 && fx < 0.75;
            if (bottomCorner) score += 16;       // FAB
            else if (topCorner) score += 10;     // toolbar +
            else if (centreCta) score += 6;      // empty-state CTA
            // Bottom nav bar middle is also a classic create tab.
            if (fy > 0.9 && fx > 0.38 && fx < 0.62) score += 14;
        }

        // Learned spot for this exact app.
        if (learnedCx >= 0 && learnedCy >= 0
                && Math.abs(e.cx - learnedCx) <= 70
                && Math.abs(e.cy - learnedCy) <= 70) {
            score += 35;
        }

        if (containsAny(both, NEGATIVE)) score -= 65;
        return Math.max(0, score);
    }

    /** Ranked candidates, best first, all at/above MIN_SCORE. */
    static List<AppUnderstanding.El> ranked(
            List<AppUnderstanding.El> els, int screenW,
            int screenH, int learnedCx, int learnedCy) {
        List<AppUnderstanding.El> out =
                new ArrayList<AppUnderstanding.El>();
        if (els == null) return out;
        final java.util.Map<AppUnderstanding.El, Integer> scores =
                new java.util.IdentityHashMap<
                        AppUnderstanding.El, Integer>();
        for (AppUnderstanding.El e : els) {
            int s = score(e, screenW, screenH,
                    learnedCx, learnedCy);
            if (s >= MIN_SCORE) {
                scores.put(e, s);
                out.add(e);
            }
        }
        Collections.sort(out,
                new Comparator<AppUnderstanding.El>() {
                    @Override public int compare(
                            AppUnderstanding.El a,
                            AppUnderstanding.El b) {
                        return scores.get(b) - scores.get(a);
                    }
                });
        // De-duplicate near-identical positions (parent+child).
        List<AppUnderstanding.El> dedup =
                new ArrayList<AppUnderstanding.El>();
        for (AppUnderstanding.El e : out) {
            boolean dup = false;
            for (AppUnderstanding.El kept : dedup) {
                if (Math.abs(e.cx - kept.cx) <= 24
                        && Math.abs(e.cy - kept.cy) <= 24) {
                    dup = true;
                    break;
                }
            }
            if (!dup) dedup.add(e);
        }
        return dedup;
    }

    /**
     * Did a creation screen really open after the tap? Editor cues,
     * creation-dialog cues (name/type/template/size pickers), or
     * the create button vanished while the screen changed.
     */
    static boolean creationScreenOpened(
            List<AppUnderstanding.El> before,
            List<AppUnderstanding.El> after,
            int screenW, int screenH) {
        if (after == null || after.isEmpty()) return false;
        String[] cues = {"حفظ", "save", "تصدير", "export",
                "ادوات", "أدوات", "tools", "عناصر", "elements",
                "طبقات", "layers", "timeline", "قص", "trim",
                "فلاتر", "filters", "معاينه", "معاينة",
                "preview", "نشر", "publish", "تراجع", "undo",
                "عنوان المشروع", "project name", "اسم المشروع",
                "اسم اللعبه", "اسم اللعبة", "game name",
                "اختر قالب", "choose a template", "قالب فارغ",
                "blank", "فارغ", "اختر نوع", "choose type",
                "الابعاد", "الأبعاد", "dimensions", "الحجم",
                "size", "ابدأ", "ابدا", "start", "انشاء",
                "إنشاء", "create", "التالي", "next", "تم",
                "done", "لوحه", "لوحة", "canvas", "فرشاه",
                "فرشاة", "brush", "الوان", "ألوان", "colors",
                "شخصيه", "شخصية", "character", "مستوى",
                "level", "تشغيل", "run", "play"};
        int hits = 0;
        for (AppUnderstanding.El e : after) {
            String both = norm(e.text) + " " + norm(e.desc);
            if (containsAny(both, cues)) hits++;
        }
        if (hits >= 2) return true;
        boolean hadCreate = !ranked(before, screenW, screenH,
                -1, -1).isEmpty();
        boolean hasCreate = !ranked(after, screenW, screenH,
                -1, -1).isEmpty();
        // Screen materially changed?
        int changed = 0;
        java.util.Set<String> beforeTexts =
                new java.util.HashSet<String>();
        if (before != null) {
            for (AppUnderstanding.El e : before) {
                beforeTexts.add(norm(e.text));
            }
        }
        for (AppUnderstanding.El e : after) {
            if (!norm(e.text).isEmpty()
                    && !beforeTexts.contains(norm(e.text))) {
                changed++;
            }
        }
        return hadCreate && !hasCreate && (hits >= 1 || changed >= 3);
    }

    /** Is this a «make me a game/app/project…» creation ask? */
    static boolean isCreationCommand(String raw) {
        if (raw == null) return false;
        String t = norm(raw);
        String[] verbs = {"اصنع", "اعمل", "سوي", "سوّي", "انشئ",
                "أنشئ", "انشاء", "إنشاء", "ابني", "صمم", "برمج",
                "create", "make", "build", "design"};
        String[] things = {"لعبه", "لعبة", "تطبيق", "مشروع",
                "موقع", "فيديو", "تصميم", "game", "app",
                "project", "website", "video", "design"};
        return containsAny(t, verbs) && containsAny(t, things);
    }
}

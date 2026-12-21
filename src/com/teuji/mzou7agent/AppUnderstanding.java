package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * v18 app understanding: telling apps apart and finding their
 * «new project» button. Pure scoring over the visible screen
 * elements (text / content-description / clickable / bounds) so it
 * is unit-testable; the accessibility service feeds real nodes in
 * and taps the winner, then verifies a project screen really
 * opened. Learned button positions are kept per package so each
 * app is remembered separately.
 */
final class AppUnderstanding {

    /** One visible element, flattened from an accessibility node. */
    static final class El {
        final String text;
        final String desc;
        final boolean clickable;
        final int cx;
        final int cy;
        final int w;
        final int h;

        El(String text, String desc, boolean clickable,
           int cx, int cy, int w, int h) {
            this.text = text == null ? "" : text;
            this.desc = desc == null ? "" : desc;
            this.clickable = clickable;
            this.cx = cx;
            this.cy = cy;
            this.w = w;
            this.h = h;
        }
    }

    private AppUnderstanding() {}

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s).trim();
    }

    /**
     * Score how likely an element is the create/new-project button.
     * 0 = not it. Arabic + English labels, descriptions, and the
     * bare «+» FAB (only when clickable and reasonably sized).
     */
    static int newProjectScore(El e) {
        if (e == null) return 0;
        String t = norm(e.text);
        String d = norm(e.desc);
        String both = t + " " + d;
        int score = 0;
        String[] strong = {
                "مشروع جديد", "انشاء مشروع", "إنشاء مشروع",
                "new project", "create project", "create a project",
                "مشروع", "new design", "تصميم جديد", "انشاء تصميم",
                "new file", "ملف جديد", "new document", "مستند جديد",
                "new video", "فيديو جديد", "new post", "منشور جديد",
                "ابدأ مشروع", "ابدا مشروع", "start project",
                "create new", "انشاء جديد", "إنشاء جديد"};
        for (String s : strong) {
            if (both.contains(norm(s))) {
                score = Math.max(score, s.contains("مشروع")
                        || s.contains("project") ? 100 : 80);
            }
        }
        if (score == 0) {
            String[] medium = {"انشاء", "إنشاء", "create", "new",
                    "جديد", "add", "اضافه", "إضافة", "ابدأ", "ابدا",
                    "start", "بدء"};
            for (String m : medium) {
                if (both.contains(norm(m))) score = Math.max(score, 45);
            }
        }
        // Bare plus: a FAB-style create button.
        if ((e.text.trim().equals("+") || e.desc.trim().equals("+")
                || e.text.trim().equals("＋")) && e.clickable) {
            score = Math.max(score, 60);
        }
        if (score == 0) return 0;
        if (e.clickable) score += 15;
        // Tiny decorative elements are unlikely to be the button.
        if (e.w > 0 && e.h > 0 && (e.w < 24 || e.h < 24)) score -= 25;
        // Negative cues: open/import existing, templates, settings.
        String[] negative = {"فتح مشروع", "open project", "استيراد",
                "import", "قوالب", "templates", "الاعدادات",
                "settings", "حذف", "delete", "مشاركه", "share"};
        for (String n : negative) {
            if (both.contains(norm(n))) score -= 60;
        }
        return Math.max(0, score);
    }

    /** Best new-project element, or null when nothing qualifies. */
    static El findNewProject(List<El> els) {
        El best = null;
        int bestScore = 39; // threshold: medium+clickable or strong
        if (els == null) return null;
        for (El e : els) {
            int s = newProjectScore(e);
            if (s > bestScore) {
                bestScore = s;
                best = e;
            }
        }
        return best;
    }

    /**
     * After tapping, did a project/editor screen really open?
     * True when create cues disappeared or editor cues appeared
     * (timeline, tools, save/export, canvas…), or the package's
     * screen signature changed materially.
     */
    static boolean projectScreenOpened(List<El> before,
                                       List<El> after) {
        if (after == null || after.isEmpty()) return false;
        String[] editorCues = {"حفظ", "save", "تصدير", "export",
                "مشاركه", "share", "ادوات", "tools", "نص", "text",
                "عناصر", "elements", "طبقات", "layers", "تايم لاين",
                "timeline", "قص", "trim", "فلاتر", "filters",
                "معاينه", "preview", "نشر", "publish", "تشغيل",
                "play", "تراجع", "undo", "الغاء", "cancel",
                "عنوان المشروع", "project name", "اسم المشروع",
                "اختر قالب", "choose a template", "ابدا من الصفر",
                "blank", "فارغ"};
        int cues = 0;
        for (El e : after) {
            String both = norm(e.text) + " " + norm(e.desc);
            for (String c : editorCues) {
                if (both.contains(norm(c))) { cues++; break; }
            }
        }
        if (cues >= 2) return true;
        // Create button gone + screen changed = likely opened.
        boolean hadCreate = findNewProject(before) != null;
        boolean hasCreate = findNewProject(after) != null;
        return hadCreate && !hasCreate && cues >= 1;
    }

    /** Is the user asking to create/open a new project? */
    static boolean isNewProjectCommand(String raw) {
        if (raw == null) return false;
        String t = norm(raw);
        String[] phrases = {"انشاء مشروع جديد", "إنشاء مشروع جديد",
                "مشروع جديد", "اعمل مشروع", "سوي مشروع",
                "افتح مشروع جديد", "ابدا مشروع", "ابدأ مشروع",
                "new project", "create project", "create a project"};
        for (String p : phrases) {
            if (t.contains(norm(p))) return true;
        }
        return false;
    }

    // ------------------------------------------------ learned memory

    private static final String PREFS = "mzou7_app_buttons";

    /** Remember where this app's new-project button was. */
    static void learnNewProject(Context ctx, String pkg, El e) {
        if (ctx == null || pkg == null || e == null) return;
        prefs(ctx).edit()
                .putString(pkg + "|new_project",
                        e.cx + "," + e.cy + "," + e.text)
                .apply();
    }

    /** Learned position {cx, cy} for this package, or null. */
    static int[] learnedNewProject(Context ctx, String pkg) {
        if (ctx == null || pkg == null) return null;
        String v = prefs(ctx).getString(pkg + "|new_project", "");
        if (v == null || v.isEmpty()) return null;
        String[] parts = v.split(",", 3);
        if (parts.length < 2) return null;
        try {
            return new int[]{Integer.parseInt(parts[0]),
                    Integer.parseInt(parts[1])};
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    static List<El> copyOf(List<El> els) {
        return els == null ? new ArrayList<El>()
                : new ArrayList<El>(els);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

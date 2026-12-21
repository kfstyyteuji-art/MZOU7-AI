package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v27 calm UI analysis (pure logic, JVM-tested): before any
 * tap inside an app the agent analyses the whole interface —
 * elements, buttons, tabs, fields, zones — builds a clear
 * step plan, executes quietly step by step with verification
 * after each step, and re-analyses whenever the screen
 * changes. No clutter, no mess, no random tapping: a tap
 * target must be a labelled element found in the analysis,
 * or the plan stops and re-analyses instead of guessing.
 */
final class UiAnalysis {

    private UiAnalysis() {}

    static final class Analysis {
        String pkg = "";
        int buttons = 0;
        int fields = 0;
        int scrollables = 0;
        int icons = 0;
        final List<String> topBar = new ArrayList<String>();
        final List<String> bottomTabs = new ArrayList<String>();
        final List<String> mainActions = new ArrayList<String>();
        final List<String> fieldLabels = new ArrayList<String>();
        boolean hasSearch = false;
        boolean hasCreate = false;
        String fingerprint = "";

        String summaryAr() {
            StringBuilder sb = new StringBuilder();
            sb.append("حلّلت الواجهة: ").append(buttons)
                    .append(" زر/عنصر قابل للضغط");
            if (fields > 0) {
                sb.append("، ").append(fields).append(" حقل");
            }
            if (!bottomTabs.isEmpty()) {
                sb.append("، تبويبات تحت: ")
                        .append(join(bottomTabs, 6));
            }
            if (!topBar.isEmpty()) {
                sb.append("، فوق: ").append(join(topBar, 5));
            }
            if (hasSearch) sb.append("، في بحث");
            if (hasCreate) sb.append("، في زر إنشاء/إضافة");
            sb.append('.');
            return sb.toString();
        }

        /** Compact block injected into the planner prompt. */
        String promptBlock() {
            StringBuilder sb = new StringBuilder();
            sb.append("تحليل الواجهة قبل أي ضغطة: ")
                    .append(summaryAr()).append('\n');
            if (!mainActions.isEmpty()) {
                sb.append("أهم الأزرار: ")
                        .append(join(mainActions, 10)).append('\n');
            }
            if (!fieldLabels.isEmpty()) {
                sb.append("الحقول: ")
                        .append(join(fieldLabels, 6)).append('\n');
            }
            sb.append("قواعد التنفيذ الهادئ: خطط خطوات واضحة "
                    + "قبل أول ضغطة، نفّذ خطوة خطوة، تحقق بعد "
                    + "كل خطوة من الشاشة الجديدة، وإذا تغيّرت "
                    + "الشاشة أعد التحليل قبل أي ضغطة جديدة. "
                    + "ممنوع الضغط العشوائي أو على أيقونة بلا "
                    + "اسم إلا إذا كانت بالتحليل ومقصودة "
                    + "بالمهمة؛ إذا الهدف مو ظاهر اسأل أو "
                    + "مرّر، لا تخمّن.\n");
            return sb.toString();
        }
    }

    private static String join(List<String> items, int max) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size() && i < max; i++) {
            if (i > 0) sb.append("، ");
            sb.append('«').append(items.get(i)).append('»');
        }
        return sb.toString();
    }

    private static String label(ScreenDigest.Element e) {
        String t = e.text == null ? "" : e.text.trim();
        if (!t.isEmpty()) return t;
        return e.desc == null ? "" : e.desc.trim();
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    static Analysis analyze(String pkg,
                            List<ScreenDigest.Element> elements,
                            int screenW, int screenH) {
        Analysis a = new Analysis();
        a.pkg = pkg == null ? "" : pkg;
        a.fingerprint = ScreenDigest.fingerprint(pkg, elements);
        if (elements == null) return a;
        for (ScreenDigest.Element e : elements) {
            if (e.password) continue;
            String label = label(e);
            String t = CommandParser.normalize(label);
            if (e.scrollable) a.scrollables++;
            if (e.editable) {
                a.fields++;
                if (!label.isEmpty()
                        && !a.fieldLabels.contains(label)) {
                    a.fieldLabels.add(label);
                }
                if (has(t, "بحث", "search")) a.hasSearch = true;
                continue;
            }
            if (!e.clickable) continue;
            a.buttons++;
            if (label.isEmpty()) {
                a.icons++;
                continue;
            }
            if (has(t, "بحث", "search")) a.hasSearch = true;
            if (has(t, "انشاء", "إنشاء", "جديد", "اضافه", "إضافة",
                    "create", "new", "+")) {
                a.hasCreate = true;
            }
            int yPct = screenH > 0
                    ? Math.round(100f * e.centerY / screenH) : 50;
            if (yPct >= 86) {
                if (!a.bottomTabs.contains(label)) {
                    a.bottomTabs.add(label);
                }
            } else if (yPct <= 14) {
                if (!a.topBar.contains(label)) {
                    a.topBar.add(label);
                }
            } else if (!a.mainActions.contains(label)
                    && a.mainActions.size() < 14) {
                a.mainActions.add(label);
            }
        }
        return a;
    }

    /** Screen changed enough to require re-analysis. */
    static boolean screenChanged(String beforePkg, String beforeFp,
                                 String afterPkg, String afterFp) {
        if (beforePkg == null) beforePkg = "";
        if (afterPkg == null) afterPkg = "";
        if (!beforePkg.equals(afterPkg)) return true;
        if (beforeFp == null) beforeFp = "";
        if (afterFp == null) afterFp = "";
        return !beforeFp.equals(afterFp);
    }

    /** Entering a different app always re-analyses first. */
    static boolean enteredNewApp(String beforePkg, String afterPkg) {
        if (beforePkg == null || afterPkg == null) return false;
        return !beforePkg.isEmpty() && !afterPkg.isEmpty()
                && !beforePkg.equals(afterPkg);
    }

    /** Brief numbered plan shown to the user before executing. */
    static String planAr(String thought, List<String> stepLabels) {
        StringBuilder sb = new StringBuilder("خطتي: ");
        if (thought != null && !thought.trim().isEmpty()) {
            sb.append(thought.trim());
            if (stepLabels != null && !stepLabels.isEmpty()) {
                sb.append(" — ");
            }
        }
        if (stepLabels != null) {
            for (int i = 0; i < stepLabels.size(); i++) {
                if (i > 0) sb.append(" ← ");
                sb.append(i + 1).append(". ")
                        .append(stepLabels.get(i));
            }
        }
        return sb.toString().trim();
    }

    static String stepNowAr(int index, int total, String label) {
        return "خطوة " + index + " من " + total + ": " + label;
    }
}

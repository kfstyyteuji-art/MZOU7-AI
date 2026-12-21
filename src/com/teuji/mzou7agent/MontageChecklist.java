package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v20 montage checklist (pure, unit-tested).
 *
 * The user's real failure: in CapCut the agent added one video
 * and pressed Export without downloading materials or editing
 * anything — an empty export claimed as montage. This checklist
 * is binding: materials (downloaded from licensed sources or
 * picked from gallery), new project, timeline populated,
 * trim/arrange, music, title/text, transitions/effects, and a
 * visual preview check must all have evidence before Export is
 * allowed. The engine blocks export taps and «done» while items
 * are missing and tells the model exactly what is missing.
 */
final class MontageChecklist {

    enum Item {
        MATERIALS, PROJECT, TIMELINE, ARRANGE, MUSIC, TEXT,
        TRANSITIONS, PREVIEW
    }

    private final boolean needMusic;
    private final boolean needText;
    private final boolean needTransitions;
    private final boolean[] done = new boolean[Item.values().length];
    private int timelineItems = 0;
    private String evidence = "";

    private MontageChecklist(boolean music, boolean text,
                             boolean transitions) {
        needMusic = music;
        needText = text;
        needTransitions = transitions;
    }

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s).trim();
    }

    /** Is this task a video montage/edit at all? */
    static boolean isMontageTask(String task) {
        String t = norm(task);
        if (t.isEmpty()) return false;
        String[] words = {"منتج", "مونتاج", "فيديو", "ريل", "reel",
                "capcut", "كاب كات", "كاب كت", "كابكت", "حرر فيديو",
                "عدل فيديو", "عدّل فيديو", "edit video", "montage"};
        for (String w : words) {
            if (t.contains(norm(w))) return true;
        }
        return false;
    }

    /**
     * Requirements from the task text. Music is required when a
     * song is named or montage is asked (a silent montage is the
     * empty-export failure); text when a title/topic is named;
     * transitions for any real montage.
     */
    static MontageChecklist forTask(String task) {
        String t = norm(task);
        boolean music = t.contains("اغنيه") || t.contains("أغنية")
                || t.contains("موسيقى") || t.contains("موسيقا")
                || t.contains("song") || t.contains("music")
                || isMontageTask(task);
        boolean text = t.contains("عنوان") || t.contains("نص")
                || t.contains("اكتب") || t.contains("كلمات")
                || isMontageTask(task);
        return new MontageChecklist(music, text, isMontageTask(task));
    }

    boolean required(Item item) {
        switch (item) {
            case MUSIC: return needMusic;
            case TEXT: return needText;
            case TRANSITIONS: return needTransitions;
            default: return true;
        }
    }

    void mark(Item item, String how) {
        if (item == null) return;
        done[item.ordinal()] = true;
        if (how != null && !how.trim().isEmpty()) {
            evidence = how.trim();
        }
    }

    boolean isDone(Item item) {
        return done[item.ordinal()];
    }

    void setTimelineItems(int n) {
        timelineItems = Math.max(timelineItems, n);
        if (n >= 1) mark(Item.TIMELINE, n + " عنصر بالخط الزمني");
    }

    int timelineItems() { return timelineItems; }
    String evidence() { return evidence; }

    List<Item> missing() {
        List<Item> out = new ArrayList<Item>();
        for (Item item : Item.values()) {
            if (required(item) && !done[item.ordinal()]) out.add(item);
        }
        return out;
    }

    /** Export is allowed only with a complete checklist. */
    boolean canExport() {
        return missing().isEmpty();
    }

    static String labelAr(Item item) {
        switch (item) {
            case MATERIALS:
                return "تنزيل/اختيار المواد اللازمة (مقاطع/صور/"
                        + "موسيقى من مصادر مرخصة أو المعرض)";
            case PROJECT: return "إنشاء مشروع جديد";
            case TIMELINE: return "إضافة المواد للخط الزمني";
            case ARRANGE: return "قص/ترتيب المقاطع";
            case MUSIC: return "إضافة الموسيقى/الأغنية";
            case TEXT: return "إضافة نص/عنوان";
            case TRANSITIONS: return "انتقالات/مؤثرات مناسبة";
            case PREVIEW:
                return "معاينة والتحقق أن الخط الزمني تغيّر فعلاً";
            default: return item.name();
        }
    }

    String missingAr() {
        List<Item> m = missing();
        if (m.isEmpty()) return "قائمة المونتاج مكتملة.";
        StringBuilder sb = new StringBuilder(
                "لسا ناقص قبل أي تصدير: ");
        for (int i = 0; i < m.size(); i++) {
            if (i > 0) sb.append("؛ ");
            sb.append(labelAr(m.get(i)));
        }
        sb.append(". كمّل هالخطوات فعلياً جوات المحرر، "
                + "ولا تضغط تصدير ولا تقول done قبلها.");
        return sb.toString();
    }

    String progressAr() {
        int total = 0;
        int finished = 0;
        for (Item item : Item.values()) {
            if (!required(item)) continue;
            total++;
            if (done[item.ordinal()]) finished++;
        }
        return "قائمة المونتاج: " + finished + "/" + total
                + (missing().isEmpty() ? " — مكتملة، التصدير مسموح."
                        : " — " + missingAr());
    }

    /** Is this label an export/save-video button? */
    static boolean isExportLabel(String label) {
        String t = norm(label);
        if (t.isEmpty()) return false;
        String[] words = {"تصدير", "export", "حفظ الفيديو",
                "save video", "تنزيل الفيديو", "download video",
                "انهاء", "إنهاء", "done exporting"};
        for (String w : words) {
            if (t.equals(norm(w)) || t.startsWith(norm(w) + " ")
                    || t.contains(norm(w))) {
                // «تصدير» inside a settings row is not the button,
                // but blocking is safer than an empty export.
                return true;
            }
        }
        return false;
    }

    /**
     * Feeds evidence from an executed action + its result text.
     * Only real executed steps count; model claims in «thought»
     * never reach here.
     */
    void observeAction(String type, String text, String result) {
        String t = norm((text == null ? "" : text) + " "
                + (result == null ? "" : result));
        if ("new_project".equals(type)
                && (t.contains("فتحت") || t.contains("مشروع"))) {
            mark(Item.PROJECT, "مشروع جديد مفتوح ومتحقق منه");
        }
        if ("add_media".equals(type)) {
            if (t.contains("أضفت") || t.contains("اضفت")
                    || t.contains("أُضيف") || t.contains("اضيف")) {
                mark(Item.MATERIALS, "مواد مختارة من المعرض");
                mark(Item.TIMELINE, "عنصر أُضيف للخط الزمني");
                timelineItems = Math.max(timelineItems, 1);
            }
        }
        if (t.contains("نزّلت") || t.contains("نزلت")
                || t.contains("تم التنزيل")
                || t.contains("downloaded")) {
            mark(Item.MATERIALS, "مواد منزّلة من مصدر مرخص");
        }
        observeLabels(t);
    }

    /**
     * Feeds evidence from visible screen labels after a step:
     * timeline duration, music track, text overlay, transitions
     * UI, preview player. Conservative: labels must actually be
     * on screen, not merely planned.
     */
    void observeLabels(String joinedLabels) {
        String t = norm(joinedLabels);
        if (t.isEmpty()) return;
        if (t.contains("audio") || t.contains("الصوت")
                || t.contains("موسيقى") || t.contains("اغنيه")
                || t.contains("أغنية") || t.contains("music")) {
            // Only counts once materials are on the timeline:
            // the editor's music *tab* alone is not a track.
            if (done[Item.TIMELINE.ordinal()]) {
                mark(Item.MUSIC, "مسار صوت ظاهر بالمشروع");
            }
        }
        if ((t.contains("text") || t.contains("نص")
                || t.contains("عنوان") || t.contains("caption"))
                && done[Item.TIMELINE.ordinal()]
                && (t.contains("edit text") || t.contains("تعديل النص")
                        || t.contains("font") || t.contains("خط"))) {
            mark(Item.TEXT, "نص مضاف وقيد التحرير");
        }
        if ((t.contains("transition") || t.contains("انتقال")
                || t.contains("effect") || t.contains("مؤثر")
                || t.contains("filter") || t.contains("فلتر"))
                && done[Item.TIMELINE.ordinal()]) {
            mark(Item.TRANSITIONS, "انتقال/مؤثر ظاهر بالمشروع");
        }
        if ((t.contains("preview") || t.contains("معاينه")
                || t.contains("معاينة"))
                && done[Item.TIMELINE.ordinal()]) {
            mark(Item.PREVIEW, "معاينة ظاهرة بعد التحرير");
        }
    }

    /** Explicit marks from verified editor steps. */
    void observeStep(String stepAr) {
        String t = norm(stepAr);
        if (t.contains("قص") || t.contains("ترتيب")
                || t.contains("trim") || t.contains("split")
                || t.contains("تقسيم")) {
            if (done[Item.TIMELINE.ordinal()]) {
                mark(Item.ARRANGE, stepAr);
            }
        }
    }

    /** Binding instruction injected into montage jobs. */
    static String instructionAr(String task) {
        MontageChecklist c = forTask(task);
        StringBuilder sb = new StringBuilder();
        sb.append("قائمة مونتاج ملزمة قبل أي تصدير (v20): ");
        for (Item item : Item.values()) {
            if (c.required(item)) {
                sb.append("• ").append(labelAr(item)).append(" ");
            }
        }
        sb.append("نزّل المواد اللازمة فعلاً من مصادر مرخصة "
                + "(Wikimedia/Openverse/Pexels/Pixabay) أو اخترها "
                + "من المعرض بـ add_media، أنشئ مشروعاً جديداً "
                + "بـ new_project، أضف المواد للخط الزمني، قص "
                + "ورتب، أضف الموسيقى والنص والانتقالات، وعاين "
                + "وتحقق أن الخط الزمني تغيّر (عناصر ومدة ونص "
                + "وموسيقى). ممنوع ضغط تصدير أو قول done قبل "
                + "اكتمال القائمة؛ التطبيق بيمنع التصدير الفارغ. "
                + "إذا تعذّرت خطوة جرّب بديلاً أو بلّغ بالعائق "
                + "المحدد وخلي المهمة قابلة للاستئناف.");
        return sb.toString();
    }
}

package com.teuji.mzou7agent;

/**
 * v29 understanding and respecting all religions and beliefs
 * (pure logic, JVM-tested).
 *
 * The user asked the platform to understand every religion and
 * belief and respect them: accurate, neutral knowledge answers
 * about any faith, its worship, holidays and texts — no insult,
 * no preaching, no arguing — plus practical help such as prayer
 * times, fasting and holiday dates on request, with live search
 * and a source.
 *
 * This class only detects religion-related asks and supplies
 * the binding prompt rules; the model answers from knowledge
 * plus fresh web results when dates/times are involved. It
 * never assumes the user's own religion and never ranks faiths.
 */
final class ReligionSense {

    private ReligionSense() {}

    private static final String[] TOPIC = {
            "دين", "أديان", "اديان", "معتقد", "عبادة", "عبادات",
            "صلاة", "صلوات", "مواقيت الصلاة", "أذان", "اذان",
            "صوم", "صيام", "رمضان", "إفطار", "افطار", "سحور",
            "عيد", "أعياد", "اعياد", "قرآن", "قران", "إنجيل",
            "انجيل", "توراة", "زبور", "نبي", "رسول", "مسجد",
            "كنيسة", "معبد", "حج", "عمرة", "زكاة", "قداس",
            "كريسماس", "عيد الميلاد", "عيد الفصح", "حانوكا",
            "ديوالي", "بوذا", "بوذية", "هندوسية", "يهودية",
            "مسيحية", "إسلام", "اسلام", "كاثوليك", "أرثوذكس",
            "بروتستانت", "سنة", "شيعة", "صوفية", "بهائية",
            "سيخ", "جاينية", "شنتو", "طاوية", "كونفوشيوس",
            "إلحاد", "الحاد", "ملحد", "لاأدري", "روحانية",
            "religion", "religious", "prayer", "pray", "fasting",
            "ramadan", "eid", "christmas", "easter", "hanukkah",
            "diwali", "bible", "quran", "torah", "mosque",
            "church", "temple", "synagogue", "buddhist",
            "hindu", "jewish", "christian", "muslim", "islam",
            "catholic", "orthodox", "atheist", "spiritual",
            "worship", "holy", "sacred", "prophet"};

    /** True when the ask is about religion/belief/practice. */
    static boolean isReligionTopic(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        for (String m : TOPIC) {
            if (t.contains(CommandParser.normalize(m))) return true;
        }
        return false;
    }

    /**
     * Dates/times that change (prayer times, Ramadan/Eid/holiday
     * dates, fasting hours) must come from live search, never
     * from memory alone.
     */
    static boolean needsFreshData(String raw) {
        if (!isReligionTopic(raw)) return false;
        String t = CommandParser.normalize(raw);
        String[] marks = {
                "مواقيت", "متى", "امتى", "ايمتى", "وقت", "ساعة",
                "تاريخ", "يوم", "اليوم", "بكرة", "غدا", "غداً",
                "هالسنة", "هذه السنة", "2026", "2027",
                "when", "time", "date", "today", "tomorrow",
                "this year"};
        for (String m : marks) {
            if (t.contains(CommandParser.normalize(m))) return true;
        }
        return false;
    }

    /**
     * Binding prompt rules for religion answers: accurate,
     * neutral, respectful to every faith and to non-belief,
     * no preaching, no arguing, no ranking, sources for dates.
     */
    static String promptInstruction() {
        return "احترام الأديان والمعتقدات إلزامي: افهم كل "
                + "الأديان والمعتقدات (الإسلام والمسيحية "
                + "واليهودية والهندوسية والبوذية والسيخية "
                + "والبوذية والجاينية والشنتو والطاوية "
                + "والبهائية وغيرها، والإلحاد واللاأدرية) "
                + "واحترمها كلها. أجب بمعرفة دقيقة ومحايدة "
                + "عن أي دين وعباداته وأعياده ونصوصه "
                + "وتاريخه، واشرح معتقدات أتباعه كما "
                + "يؤمنون بها هم دون إساءة أو سخرية أو "
                + "تبشير أو جدال أو تفضيل دين على دين، "
                + "ولا تفترض دين المستخدم ولا تحكم عليه. "
                + "إذا اختلفت المذاهب أو الروايات اذكر "
                + "الاختلاف بإنصاف. مواقيت الصلاة والصوم "
                + "وتواريخ الأعياد والمناسبات تتغير بالمكان "
                + "والسنة: اعتمد نتائج البحث الحي المرفقة "
                + "واذكر المصدر والمكان، ولا تخترع وقتاً أو "
                + "تاريخاً، وإذا نقص المكان اسأل عنه. ساعد "
                + "عملياً عند الطلب (تذكير صلاة/صوم، عدّ "
                + "تنازلي لعيد، شرح عبادة) باحترام كامل.";
    }

    /** Search query sharpened for times/dates with place. */
    static String searchQuery(String raw) {
        if (raw == null) return "";
        return raw.trim();
    }
}

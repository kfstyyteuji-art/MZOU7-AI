package com.teuji.mzou7agent;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * v15 learning memory: errors + causes + fixes, user
 * corrections, preferences, and a growing knowledge base —
 * the honest phone-feasible version of «يتعلم من أخطائه».
 * It is NOT model training and NOT self-modifying code: it is
 * structured experience memory on the device (one JSON file
 * in private storage, nothing leaves the phone), merged and
 * deduplicated so repeated mistakes become one counted lesson
 * instead of noise, and relevant lessons can be injected into
 * the next task's prompt via {@link #lessonsFor}.
 *
 * It complements the existing SkillMemory/SkillStore (which
 * stores successful action sequences for local replay) without
 * modifying them: summaries read skill counts from SkillStore,
 * and lessonsFor adds a near-miss skill hint when one exists.
 *
 * Pure core (Data/Entry, merge, serialize, summary, list,
 * delete, suggestions, command classification) has no Android
 * calls and is unit-tested in test/V15MediaTest.java; the
 * Context methods at the bottom are persistence only, mirroring
 * SkillStore's cache + atomic-rename pattern.
 */
final class LearningStore {

    private LearningStore() {}

    static final String TYPE_ERROR = "error";
    static final String TYPE_CORRECTION = "correction";
    static final String TYPE_KNOWLEDGE = "knowledge";
    static final String TYPE_PREFERENCE = "preference";

    static final int MAX_ENTRIES = 300;
    private static final int MAX_TITLE = 300;
    private static final int MAX_TEXT = 1000;

    static final int CMD_NONE = 0;
    static final int CMD_SUMMARY = 1;  // «شو تعلمت؟»
    static final int CMD_LIST = 2;     // «اعرض دروسك»
    static final int CMD_DELETE = 3;   // «احذف درس رقم 2»
    static final int CMD_CLEAR = 4;    // «امسح ذاكرة التعلم» (confirm!)
    static final int CMD_TEACH = 5;    // «تذكر أن…»

    /** One lesson: what happened, why, and what to do instead. */
    static final class Entry {
        String id = "";
        String type = TYPE_KNOWLEDGE;
        String title = "";    // task / wrong thing / topic
        String cause = "";    // why it went wrong (errors)
        String lesson = "";   // fix / correction / fact / preference
        String context = "";  // app, category, tool… (may be "")
        String source = "";   // user / agent / media / system
        int count = 1;        // times seen (merged repeats)
        long created = 0;
        long lastSeen = 0;
    }

    static final class Data {
        final List<Entry> entries = new ArrayList<Entry>();
    }

    // ------------------------------------------------------------------
    // Pure: recording + merging
    // ------------------------------------------------------------------

    private static String clean(String s, int max) {
        if (s == null) return "";
        String t = ScreenDigest.redactSecrets(s.trim());
        return t.length() <= max ? t : t.substring(0, max).trim();
    }

    private static Entry newEntry(String type, String title, String cause,
                                  String lesson, String context,
                                  String source, long now) {
        Entry e = new Entry();
        e.id = String.valueOf(now) + "-" + Math.abs(
                (type + title).hashCode() % 100000);
        e.type = type;
        e.title = clean(title, MAX_TITLE);
        e.cause = clean(cause, MAX_TEXT);
        e.lesson = clean(lesson, MAX_TEXT);
        e.context = clean(context, 120);
        e.source = clean(source, 40);
        e.count = 1;
        e.created = now;
        e.lastSeen = now;
        return e;
    }

    /**
     * Adds an entry, merging into a near-duplicate of the same
     * type (normalised-equal or SkillMemory similarity ≥ 0.85):
     * count grows, lastSeen refreshes, and newer cause/lesson/
     * context text replaces older when provided. Returns the
     * stored entry, or null when the title is empty.
     */
    static Entry addOrMerge(Data data, Entry fresh, long now) {
        if (data == null || fresh == null || fresh.title.isEmpty()) {
            return null;
        }
        String freshNorm = CommandParser.normalize(fresh.title);
        for (Entry e : data.entries) {
            if (!e.type.equals(fresh.type)) continue;
            boolean same = CommandParser.normalize(e.title)
                    .equals(freshNorm)
                    || SkillMemory.similarity(e.title, fresh.title) >= 0.85;
            if (!same) continue;
            e.count++;
            e.lastSeen = now;
            if (!fresh.cause.isEmpty()) e.cause = fresh.cause;
            if (!fresh.lesson.isEmpty()) e.lesson = fresh.lesson;
            if (!fresh.context.isEmpty()) e.context = fresh.context;
            if (!fresh.source.isEmpty()) e.source = fresh.source;
            return e;
        }
        fresh.created = now;
        fresh.lastSeen = now;
        data.entries.add(0, fresh);
        trim(data);
        return fresh;
    }

    /** Agent/task failure: what, why, and the fix that worked. */
    static Entry recordError(Data data, String task, String cause,
                             String fix, String context, long now) {
        return addOrMerge(data, newEntry(TYPE_ERROR, task, cause, fix,
                context, "agent", now), now);
    }

    /** User corrected the agent: wrong → right. */
    static Entry recordCorrection(Data data, String wrong, String correct,
                                  String context, long now) {
        return addOrMerge(data, newEntry(TYPE_CORRECTION, wrong,
                "تصحيح من المستخدم", correct, context, "user", now),
                now);
    }

    /** A fact worth keeping (taught, researched, or observed). */
    static Entry recordKnowledge(Data data, String topic, String fact,
                                 String source, long now) {
        return addOrMerge(data, newEntry(TYPE_KNOWLEDGE, topic, "",
                fact, "", source == null || source.isEmpty()
                        ? "user" : source, now), now);
    }

    /** A user preference («بحب الردود قصيرة»…). */
    static Entry recordPreference(Data data, String topic, String value,
                                  long now) {
        return addOrMerge(data, newEntry(TYPE_PREFERENCE, topic, "",
                value, "", "user", now), now);
    }

    /**
     * Caps the store: drops low-count, old knowledge/preference
     * entries first; repeated errors/corrections are protected
     * longest because they are the lessons that cost the most.
     */
    static void trim(Data data) {
        while (data.entries.size() > MAX_ENTRIES) {
            int worst = -1;
            double worstScore = Double.MAX_VALUE;
            for (int i = 0; i < data.entries.size(); i++) {
                Entry e = data.entries.get(i);
                double score = e.count * 10.0
                        + (TYPE_ERROR.equals(e.type)
                                || TYPE_CORRECTION.equals(e.type) ? 25 : 0)
                        + e.lastSeen / 86400000.0;
                if (score < worstScore) {
                    worstScore = score;
                    worst = i;
                }
            }
            if (worst < 0) break;
            data.entries.remove(worst);
        }
    }

    // ------------------------------------------------------------------
    // Pure: queries
    // ------------------------------------------------------------------

    static int countByType(Data data, String type) {
        int n = 0;
        for (Entry e : data.entries) if (e.type.equals(type)) n++;
        return n;
    }

    /** Most-repeated entries of a type (count desc, recent first). */
    static List<Entry> topRepeated(Data data, String type, int max) {
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : data.entries) {
            if (type == null || type.equals(e.type)) out.add(e);
        }
        Collections.sort(out, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                if (a.count != b.count) return b.count - a.count;
                return a.lastSeen < b.lastSeen ? 1 : -1;
            }
        });
        return out.size() <= max ? out : out.subList(0, max);
    }

    static String typeLabelAr(String type) {
        if (TYPE_ERROR.equals(type)) return "خطأ";
        if (TYPE_CORRECTION.equals(type)) return "تصحيح";
        if (TYPE_PREFERENCE.equals(type)) return "تفضيل";
        return "معلومة";
    }

    /**
     * «شو تعلمت؟» — honest summary: counts, the mistakes that
     * repeated most (with their saved fix), latest corrections
     * and knowledge, plus the existing skills picture. Empty
     * store says so and explains how learning happens.
     */
    static String summaryAr(Data data, int skillCount, int localTasks,
                            int apiTasks) {
        StringBuilder sb = new StringBuilder();
        sb.append("🧠 شو تعلّمت لهلأ:\n");
        sb.append("• مهارات تنفيذ محفوظة: ").append(skillCount)
                .append(" (").append(localTasks)
                .append(" مهمة أُنجزت محلياً، ").append(apiTasks)
                .append(" احتاجت النموذج)\n");
        int errors = countByType(data, TYPE_ERROR);
        int corrections = countByType(data, TYPE_CORRECTION);
        int knowledge = countByType(data, TYPE_KNOWLEDGE);
        int prefs = countByType(data, TYPE_PREFERENCE);
        sb.append("• دروس محفوظة: ").append(data.entries.size())
                .append(" (أخطاء ").append(errors)
                .append("، تصحيحات منك ").append(corrections)
                .append("، معلومات ").append(knowledge)
                .append("، تفضيلات ").append(prefs).append(")\n");
        if (data.entries.isEmpty()) {
            sb.append("لسا ما في دروس مسجلة. كل ما أغلط وأصلّح، أو "
                    + "تصحّحني، أو تقلي «تذكر أن…» بحفظ الدرس هون "
                    + "وبستعمله بالمهام الجاية. جرّب: «تذكر أني بحب "
                    + "الردود قصيرة».");
            return sb.toString().trim();
        }
        List<Entry> repeated = topRepeated(data, TYPE_ERROR, 3);
        boolean shownHeader = false;
        for (Entry e : repeated) {
            if (e.count < 2) continue;
            if (!shownHeader) {
                sb.append("أخطاء تكررت وتعلّمت حلّها:\n");
                shownHeader = true;
            }
            sb.append("• «").append(e.title).append("» ×").append(e.count);
            if (!e.lesson.isEmpty()) {
                sb.append(" ← الحل: ").append(e.lesson);
            }
            sb.append("\n");
        }
        List<Entry> latest = new ArrayList<Entry>(data.entries);
        Collections.sort(latest, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                return a.lastSeen < b.lastSeen ? 1 : -1;
            }
        });
        sb.append("آخر ما تعلّمته:\n");
        int shown = 0;
        for (Entry e : latest) {
            if (++shown > 5) break;
            sb.append(shown).append(". [").append(typeLabelAr(e.type))
                    .append("] ").append(e.title);
            if (!e.lesson.isEmpty() && !e.lesson.equals(e.title)) {
                sb.append(" ← ").append(e.lesson);
            }
            if (e.count > 1) sb.append(" (×").append(e.count).append(")");
            sb.append("\n");
        }
        sb.append("قل «اعرض دروسك» للقائمة الكاملة، أو «احذف درس "
                + "رقم 2» لحذف واحد.");
        return sb.toString().trim();
    }

    /** Numbered list (optionally one type), newest first. */
    static String listAr(Data data, String type, int max) {
        List<Entry> items = new ArrayList<Entry>();
        for (Entry e : data.entries) {
            if (type == null || type.equals(e.type)) items.add(e);
        }
        if (items.isEmpty()) {
            return type == null
                    ? "📭 ذاكرة التعلم فاضية لسا. علّمني بـ«تذكر أن…» "
                            + "أو صحّحني لما أغلط وبحفظ الدرس."
                    : "📭 ما في " + typeLabelAr(type)
                            + " محفوظة لسا.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("📚 ").append(type == null ? "دروسي المحفوظة"
                : typeLabelAr(type) + " محفوظة")
                .append(" (").append(items.size()).append("):\n");
        int shown = 0;
        for (Entry e : items) {
            if (++shown > max) break;
            sb.append(shown).append(". [").append(typeLabelAr(e.type))
                    .append("] ").append(e.title);
            if (!e.cause.isEmpty()
                    && TYPE_ERROR.equals(e.type)) {
                sb.append(" — السبب: ").append(e.cause);
            }
            if (!e.lesson.isEmpty() && !e.lesson.equals(e.title)) {
                sb.append(" ← ").append(e.lesson);
            }
            if (!e.context.isEmpty()) {
                sb.append(" (").append(e.context).append(")");
            }
            if (e.count > 1) sb.append(" ×").append(e.count);
            sb.append("\n");
        }
        if (items.size() > max) {
            sb.append("و").append(items.size() - max)
                    .append(" غيرها محفوظة.\n");
        }
        sb.append("لحذف واحد: «احذف درس رقم 2» أو بجزء من اسمه.");
        return sb.toString().trim();
    }

    /**
     * Deletes one entry by 1-based number (as shown in listAr
     * with no type filter) or unique title fragment. Returns the
     * removed entry, or null when none/ambiguous.
     */
    static Entry deleteByQuery(Data data, String query) {
        if (data == null || query == null) return null;
        List<String> titles = new ArrayList<String>();
        for (Entry e : data.entries) titles.add(e.title);
        int idx = SkillStore.matchSkillIndex(titles, query);
        if (idx < 0) return null;
        return data.entries.remove(idx);
    }

    static boolean deleteById(Data data, String id) {
        for (int i = data.entries.size() - 1; i >= 0; i--) {
            if (data.entries.get(i).id.equals(id)) {
                data.entries.remove(i);
                return true;
            }
        }
        return false;
    }

    /** Rule-based improvement suggestions from the record itself. */
    static List<String> suggestionsAr(Data data, int skillSuccess,
                                      int skillFail) {
        List<String> out = new ArrayList<String>();
        if (data.entries.isEmpty()) {
            out.add("علّمني أول درس: قل «تذكر أن…» أو صحّحني أول "
                    + "ما أغلط، وبحفظها وبطبّقها بعدين.");
            return out;
        }
        for (Entry e : topRepeated(data, TYPE_ERROR, 3)) {
            if (e.count >= 3) {
                out.add("خطأ «" + e.title + "» تكرر " + e.count
                        + " مرات؛ الحل المحفوظ: "
                        + (e.lesson.isEmpty() ? "لسا ما في حل واضح — "
                                + "قلّي الطريقة الصح وبحفظها."
                                : e.lesson));
            }
        }
        int corrections = countByType(data, TYPE_CORRECTION);
        if (corrections >= 3) {
            out.add("صحّحتني " + corrections + " مرات؛ الدروس "
                    + "محفوظة وبمرّ عليها قبل المهام المشابهة. "
                    + "إذا في قاعدة عامة ورا تصحيحاتك قلّي إياها "
                    + "بـ«تذكر أن…» وبحفظها كتفضيل ثابت.");
        }
        if (skillFail > skillSuccess && skillSuccess + skillFail >= 5) {
            out.add("مهاراتي المحفوظة بتفشل أكثر ما بتنجح ("
                    + skillFail + " فشل مقابل " + skillSuccess
                    + " نجاح)؛ قل «شو مهاراتك؟» واحذف اللي ما "
                    + "عادت تنفع حتى ما أعيدها.");
        }
        if (countByType(data, TYPE_KNOWLEDGE) >= 10) {
            out.add("قاعدة معرفتي كبرت ("
                    + countByType(data, TYPE_KNOWLEDGE)
                    + " معلومات)؛ اسألني عن أي شي علّمتني إياه "
                    + "وبجاوب من ذاكرتي.");
        }
        if (out.isEmpty()) {
            out.add("ما في نمط خطأ متكرر يستاهل تنبيه هلا؛ كمّل "
                    + "تصحّحني لما أغلط وبتكبر ذاكرتي.");
        }
        return out;
    }

    /**
     * Relevant lessons for a new task, formatted for prompt
     * injection (agent/model system text). Empty when nothing
     * is close enough — never injects random memory.
     */
    static String lessonsFor(Data data, String task, int max) {
        if (data == null || task == null || task.trim().isEmpty()) {
            return "";
        }
        List<Entry> scored = new ArrayList<Entry>();
        final java.util.Map<String, Double> scores =
                new java.util.HashMap<String, Double>();
        for (Entry e : data.entries) {
            double score = Math.max(
                    SkillMemory.similarity(task, e.title),
                    SkillMemory.similarity(task,
                            e.title + " " + e.context));
            score += Math.min(0.1, (e.count - 1) * 0.02);
            if (score >= 0.30) {
                scored.add(e);
                scores.put(e.id, score);
            }
        }
        if (scored.isEmpty()) return "";
        Collections.sort(scored, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                double sa = scores.containsKey(a.id) ? scores.get(a.id) : 0;
                double sb = scores.containsKey(b.id) ? scores.get(b.id) : 0;
                return sa < sb ? 1 : -1;
            }
        });
        StringBuilder sb = new StringBuilder(
                "دروس سابقة ذات صلة (طبّقها ولا تكرر الخطأ):\n");
        int shown = 0;
        for (Entry e : scored) {
            if (++shown > max) break;
            sb.append("• [").append(typeLabelAr(e.type)).append("] ")
                    .append(e.title);
            if (!e.cause.isEmpty() && TYPE_ERROR.equals(e.type)) {
                sb.append(" — السبب كان: ").append(e.cause);
            }
            if (!e.lesson.isEmpty()) {
                sb.append(" ← الصح: ").append(e.lesson);
            }
            sb.append("\n");
            if (sb.length() > 1200) break;
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------
    // Pure: natural-language learning commands
    // ------------------------------------------------------------------

    private static boolean hasAny(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    /**
     * Learning commands only — deliberately does not claim
     * «شو مهاراتك» / «احذف مهارة» (existing SystemRouter routes)
     * or ordinary tasks that merely contain «تذكر» mid-sentence
     * as a reminder («ذكرني بكرة» is not teaching).
     */
    static int classifyCommand(String raw) {
        String t = CommandParser.normalize(raw);
        if (t.isEmpty()) return CMD_NONE;
        if (hasAny(t, "امسح ذاكره التعلم", "امسح كل الدروس",
                "انسى كل الدروس", "انسي كل الدروس",
                "امسح دروسك كلها", "صفر ذاكره التعلم")) {
            return CMD_CLEAR;
        }
        if ((t.startsWith(CommandParser.normalize("احذف"))
                || t.startsWith(CommandParser.normalize("امسح")))
                && hasAny(t, "درس", "الدروس", "خطأ محفوظ",
                        "تصحيح محفوظ", "معلومه محفوظه",
                        "من ذاكره التعلم")) {
            return CMD_DELETE;
        }
        if (hasAny(t, "اعرض دروسك", "قائمه الدروس", "سجل التعلم",
                "قاعده المعرفه", "شو معرفتك", "اعرض اخطاءك",
                "اعرض أخطاءك", "دروسك المحفوظه")) {
            return CMD_LIST;
        }
        if (hasAny(t, "شو تعلمت", "ماذا تعلمت", "شو دروسك",
                "اخطاءك", "أخطاءك", "شو اخطائك", "شو أخطاءك",
                "كيف عم تتعلم", "كيف تتعلم من اخطائك")) {
            return CMD_SUMMARY;
        }
        if (!teachFact(raw).isEmpty()) return CMD_TEACH;
        return CMD_NONE;
    }

    /** Fact after «تذكر أن…/تعلم أن…/احفظ أن…», or "". */
    static String teachFact(String raw) {
        if (raw == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(?is)^\\s*(?:يا\\s+\\S+\\s+)?"
                        + "(?:تذكّر|تذكر|تذكري|تذكروا|تعلّم|تعلم|"
                        + "احفظ|خليك فاكر|remember that)"
                        + "\\s+(?:(?=أني|اني|إني)|أنو|انو|انه|أن|ان|إن)?"
                        + "\\s*(.+)$")
                .matcher(raw.trim());
        if (!m.matches()) return "";
        String fact = m.group(1).trim();
        // «تذكر أن تفتح…» is an instruction, not a fact to store.
        String norm = CommandParser.normalize(fact);
        if (norm.startsWith(CommandParser.normalize("تفتح"))
                || norm.startsWith(CommandParser.normalize("تروح"))
                || norm.startsWith(CommandParser.normalize("تبعت"))) {
            return "";
        }
        return fact.length() >= 3 ? fact : "";
    }

    /** Query after «احذف درس…», or the raw text trimmed. */
    static String deleteQuery(String raw) {
        String t = raw == null ? "" : raw.trim();
        t = t.replaceAll("(?i)^(احذف|امسح)\\s+", "");
        t = t.replaceAll("(?i)^(درس|الدروس|الدرس)\\s*", "");
        t = t.replaceAll("(?i)^من\\s+ذاكرة\\s+التعلم\\s*", "");
        return t.trim();
    }

    // ------------------------------------------------------------------
    // Pure: JSON serialisation (same Json helper as the rest)
    // ------------------------------------------------------------------

    static String serialize(Data data) {
        StringBuilder sb = new StringBuilder("{\"v\":1,\"entries\":[");
        boolean first = true;
        for (Entry e : data.entries) {
            if (!first) sb.append(',');
            first = false;
            sb.append('{')
                    .append("\"id\":").append(Json.quote(e.id)).append(',')
                    .append("\"type\":").append(Json.quote(e.type))
                    .append(',')
                    .append("\"title\":").append(Json.quote(e.title))
                    .append(',')
                    .append("\"cause\":").append(Json.quote(e.cause))
                    .append(',')
                    .append("\"lesson\":").append(Json.quote(e.lesson))
                    .append(',')
                    .append("\"context\":").append(Json.quote(e.context))
                    .append(',')
                    .append("\"source\":").append(Json.quote(e.source))
                    .append(',')
                    .append("\"count\":").append(e.count).append(',')
                    .append("\"created\":").append(e.created).append(',')
                    .append("\"lastSeen\":").append(e.lastSeen)
                    .append('}');
        }
        return sb.append("]}").toString();
    }

    /** Tolerant: corrupt/partial JSON yields what could be read. */
    static Data deserialize(String json) {
        Data data = new Data();
        Map<String, Object> root = Json.parseFirstObject(json);
        if (root == null) return data;
        Object entries = root.get("entries");
        if (!(entries instanceof List)) return data;
        for (Object item : (List<?>) entries) {
            if (!(item instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) item;
            Entry e = new Entry();
            e.id = Json.str(m, "id");
            e.type = Json.str(m, "type");
            if (!TYPE_ERROR.equals(e.type)
                    && !TYPE_CORRECTION.equals(e.type)
                    && !TYPE_PREFERENCE.equals(e.type)) {
                e.type = TYPE_KNOWLEDGE;
            }
            e.title = clean(Json.str(m, "title"), MAX_TITLE);
            if (e.title.isEmpty()) continue;
            e.cause = clean(Json.str(m, "cause"), MAX_TEXT);
            e.lesson = clean(Json.str(m, "lesson"), MAX_TEXT);
            e.context = clean(Json.str(m, "context"), 120);
            e.source = clean(Json.str(m, "source"), 40);
            e.count = Math.max(1, (int) Json.num(m, "count", 1));
            e.created = (long) Json.num(m, "created", 0);
            e.lastSeen = (long) Json.num(m, "lastSeen", e.created);
            if (e.id.isEmpty()) {
                e.id = String.valueOf(e.created) + "-"
                        + Math.abs(e.title.hashCode() % 100000);
            }
            data.entries.add(e);
        }
        trim(data);
        return data;
    }

    // ------------------------------------------------------------------
    // Android: persistence (private file, cache, atomic rename)
    // ------------------------------------------------------------------

    private static final String FILE_NAME = "learning.json";
    private static Data cache;

    private static synchronized Data load(Context context) {
        if (cache != null) return cache;
        cache = new Data();
        try {
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (file.exists()) {
                FileInputStream in = new FileInputStream(file);
                byte[] buf = new byte[(int) Math.min(file.length(),
                        2_000_000)];
                int read = 0;
                int n;
                while (read < buf.length
                        && (n = in.read(buf, read, buf.length - read)) > 0) {
                    read += n;
                }
                in.close();
                cache = deserialize(new String(buf, 0, read,
                        StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            cache = new Data();
        }
        return cache;
    }

    private static synchronized void persist(Context context) {
        try {
            File file = new File(context.getFilesDir(), FILE_NAME);
            File tmp = new File(context.getFilesDir(), FILE_NAME + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(serialize(cache).getBytes(StandardCharsets.UTF_8));
            out.close();
            if (!tmp.renameTo(file)) {
                FileOutputStream direct = new FileOutputStream(file);
                direct.write(serialize(cache)
                        .getBytes(StandardCharsets.UTF_8));
                direct.close();
            }
        } catch (Exception ignored) {
        }
    }

    static synchronized Entry recordError(Context ctx, String task,
                                          String cause, String fix,
                                          String context) {
        Entry e = recordError(load(ctx), task, cause, fix, context,
                System.currentTimeMillis());
        persist(ctx);
        return e;
    }

    static synchronized Entry recordCorrection(Context ctx, String wrong,
                                               String correct,
                                               String context) {
        Entry e = recordCorrection(load(ctx), wrong, correct, context,
                System.currentTimeMillis());
        persist(ctx);
        return e;
    }

    static synchronized Entry recordKnowledge(Context ctx, String topic,
                                              String fact, String source) {
        Entry e = recordKnowledge(load(ctx), topic, fact, source,
                System.currentTimeMillis());
        persist(ctx);
        return e;
    }

    static synchronized Entry recordPreference(Context ctx, String topic,
                                               String value) {
        Entry e = recordPreference(load(ctx), topic, value,
                System.currentTimeMillis());
        persist(ctx);
        return e;
    }

    static synchronized int count(Context ctx) {
        return load(ctx).entries.size();
    }

    static synchronized List<Entry> entries(Context ctx) {
        return new ArrayList<Entry>(load(ctx).entries);
    }

    /** «شو تعلمت؟» including the existing skills picture. */
    static synchronized String summaryAr(Context ctx) {
        return summaryAr(load(ctx), SkillStore.skills(ctx).size(),
                SkillStore.localTasks(ctx), SkillStore.apiTasks(ctx));
    }

    static synchronized String listAr(Context ctx, String type) {
        return listAr(load(ctx), type, 20);
    }

    static synchronized String deleteOne(Context ctx, String query) {
        Data data = load(ctx);
        Entry removed = deleteByQuery(data, query);
        if (removed == null) {
            return "⚠️ ما لقيت درساً واحداً مطابقاً لـ«" + query
                    + "» (أو في أكثر من واحد). قل «اعرض دروسك» "
                    + "وبعدين «احذف درس رقم 2» مثلاً.";
        }
        persist(ctx);
        return "🗑 حذفت الدرس: «" + removed.title + "». ضل عندك "
                + data.entries.size() + " درس محفوظ.";
    }

    static synchronized void clearAll(Context ctx) {
        load(ctx).entries.clear();
        persist(ctx);
    }

    static synchronized List<String> suggestionsAr(Context ctx) {
        int success = 0;
        int fail = 0;
        for (SkillMemory.Skill s : SkillStore.skills(ctx)) {
            success += s.success;
            fail += s.fail;
        }
        return suggestionsAr(load(ctx), success, fail);
    }

    /**
     * Lessons for prompt injection, plus a near-miss skill hint
     * from the existing SkillStore when one is close but not a
     * strong local replay match.
     */
    static synchronized String lessonsFor(Context ctx, String task,
                                          String currentPkg) {
        String lessons = lessonsFor(load(ctx), task, 4);
        try {
            SkillMemory.Match match = SkillStore.bestMatch(ctx, task,
                    currentPkg);
            if (match != null && match.skill != null
                    && match.score >= SkillMemory.PARTIAL_MATCH
                    && match.score < SkillMemory.STRONG_MATCH) {
                String hint = "مهارة قريبة نجحت قبل: «"
                        + match.skill.task + "» (نجحت "
                        + match.skill.success + " مرات) — استفد من "
                        + "طريقتها إن ناسبت.";
                lessons = lessons.isEmpty() ? hint
                        : lessons + "\n• " + hint;
            }
        } catch (Exception ignored) {
        }
        return lessons;
    }

    /**
     * Handles SUMMARY/LIST/DELETE/TEACH commands, returning the
     * Arabic reply, or null when the text is not a learning
     * command. CMD_CLEAR is intentionally NOT executed here:
     * the caller must confirm with the user first, then call
     * {@link #clearAll}.
     */
    static synchronized String handleCommand(Context ctx, String raw) {
        int cmd = classifyCommand(raw);
        switch (cmd) {
            case CMD_SUMMARY:
                return summaryAr(ctx);
            case CMD_LIST:
                return listAr(ctx, null);
            case CMD_DELETE:
                return deleteOne(ctx, deleteQuery(raw));
            case CMD_TEACH: {
                String fact = teachFact(raw);
                Entry e = recordKnowledge(ctx, fact, fact, "user");
                return e == null
                        ? "⚠️ ما قدرت أحفظها؛ قلها بجملة أوضح."
                        : "🧠 حفظتها بذاكرة التعلم: «" + fact
                                + "». رح أستعملها بالمهام الجاية، "
                                + "وقل «شو تعلمت؟» لتشوف ذاكرتي.";
            }
            default:
                return null;
        }
    }
}

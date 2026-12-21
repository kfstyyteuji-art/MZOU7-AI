package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java learned-skills memory (v4): the honest, phone-feasible
 * version of "a model that grows by itself". It is NOT training an LLM
 * from scratch and NOT self-modifying code — it is experience memory:
 * every successful task is stored as a reusable skill (normalised task
 * text + semantic action sequence), so repeating a similar task runs
 * locally in seconds without consuming Gemini free-tier quota, and
 * the system genuinely gets faster and more capable with use.
 *
 * No Android dependencies: serialisation is plain JSON via Json, so it
 * is unit-tested on a desktop JVM. SkillStore persists it on-device.
 */
final class SkillMemory {

    private SkillMemory() {}

    static final double STRONG_MATCH = 0.80;
    static final double PARTIAL_MATCH = 0.45;
    static final String TEXT_PLACEHOLDER = "{نص}";

    /** One learned skill: a task and the actions that completed it. */
    static final class Skill {
        String id = "";
        String task = "";
        String normalized = "";
        String pkg = "";        // main app the task ran in (may be "")
        String appLabel = "";
        final List<AgentProtocol.Action> actions =
                new ArrayList<AgentProtocol.Action>();
        int success = 0;
        int fail = 0;
        long created = 0;
        long lastUsed = 0;
    }

    static final class Match {
        Skill skill;
        double score;
    }

    /** Whole store content (skills + learned app aliases + counters). */
    static final class Data {
        final List<Skill> skills = new ArrayList<Skill>();
        final Map<String, String> aliases =
                new LinkedHashMap<String, String>(); // normalised name -> pkg
        int localTasks = 0;   // finished without any API call
        int apiTasks = 0;     // needed the model
    }

    // ------------------------------------------------------------------
    // Similarity / matching
    // ------------------------------------------------------------------

    /**
     * Similarity 0..1 between two task texts: token Dice + character
     * bigram Dice on Arabic-normalised forms. Exact (normalised) = 1.
     */
    static double similarity(String a, String b) {
        String na = CommandParser.normalize(a);
        String nb = CommandParser.normalize(b);
        if (na.isEmpty() || nb.isEmpty()) return 0;
        if (na.equals(nb)) return 1.0;
        // v10 dialect canonicalisation: «افتحلي الواتساب وابعت» and
        // «افتح الواتس وابعث» are the same task; filler is dropped.
        java.util.List<String> ca = canonicalTokens(a);
        java.util.List<String> cb = canonicalTokens(b);
        if (!ca.isEmpty() && ca.equals(cb)) return 1.0;
        double tokens = dice(tokenSet(na), tokenSet(nb));
        double bigrams = dice(bigramSet(na), bigramSet(nb));
        double score = 0.65 * tokens + 0.35 * bigrams;
        if (na.contains(nb) || nb.contains(na)) {
            score = Math.max(score, 0.85);
        }
        // Safety cap: if any content token differs (a name, a number,
        // the message wording), this must never reach STRONG_MATCH —
        // «ابعت لأحمد إني جاي» vs «ابعت لمحمد إني جاي» scored ~0.82
        // before and would replay a message to the wrong person.
        // It can still be a partial hint for the model.
        if (!ca.equals(cb)) score = Math.min(score, STRONG_MATCH - 0.01);
        return Math.min(1.0, score);
    }

    /** True when two tasks are the same after dialect canonicalising. */
    static boolean canonicalEqual(String a, String b) {
        java.util.List<String> ca = canonicalTokens(a);
        return !ca.isEmpty() && ca.equals(canonicalTokens(b));
    }

    private static final java.util.Map<String, String> SYNONYMS =
            new HashMap<String, String>();
    private static final java.util.Set<String> FILLER_TOKENS =
            new HashSet<String>();
    static {
        String[][] syn = {
                {"واتساب", "واتس"}, {"الواتساب", "واتس"}, {"الواتس", "واتس"},
                {"انستا", "انستغرام"}, {"انستجرام", "انستغرام"},
                {"انستقرام", "انستغرام"}, {"الانستا", "انستغرام"},
                {"افتحلي", "افتح"}, {"افتحي", "افتح"}, {"شغلي", "شغل"},
                {"ابعث", "ابعت"}, {"ارسل", "ابعت"}, {"ابعتها", "ابعت"},
                {"ابعثها", "ابعت"}, {"ارسلها", "ابعت"},
                {"دور", "ابحث"}, {"فتش", "ابحث"}, {"دورلي", "ابحث"},
                {"اكبس", "اضغط"}, {"دوس", "اضغط"}, {"انقر", "اضغط"},
                {"اضغطلي", "اضغط"}, {"اكبسلي", "اضغط"},
                {"لتحت", "تحت"}, {"اسفل", "تحت"}, {"لفوق", "فوق"},
                {"اعلى", "فوق"}, {"نزل", "مرر"}, {"انزل", "مرر"},
        };
        for (String[] pair : syn) {
            SYNONYMS.put(CommandParser.normalize(pair[0]),
                    CommandParser.normalize(pair[1]));
        }
        for (String f : new String[]{"لو", "سمحت", "يعني", "هلا", "هسه",
                "هسا", "ممكن", "بدي", "عايز", "عاوز", "يلا", "طيب",
                "شوي", "كمان", "بسرعه", "please", "من", "فضلك"}) {
            FILLER_TOKENS.add(CommandParser.normalize(f));
        }
    }

    static java.util.List<String> canonicalTokens(String task) {
        java.util.List<String> out = new ArrayList<String>();
        String n = CommandParser.normalize(task);
        if (n.isEmpty()) return out;
        for (String token : n.split(" ")) {
            if (token.isEmpty() || FILLER_TOKENS.contains(token)) continue;
            String mapped = SYNONYMS.get(token);
            if (mapped == null && token.length() > 2
                    && token.charAt(0) == 'و') {
                // Attached conjunction: «وابعث» == «وابعت».
                String rest = SYNONYMS.get(token.substring(1));
                if (rest != null) mapped = "و" + rest;
            }
            out.add(mapped != null ? mapped : token);
        }
        return out;
    }

    private static Set<String> tokenSet(String normalized) {
        Set<String> out = new HashSet<String>();
        for (String t : normalized.split(" ")) {
            if (!t.isEmpty()) out.add(CommandParser.stripAl(t));
        }
        return out;
    }

    private static Set<String> bigramSet(String s) {
        Set<String> out = new HashSet<String>();
        String compact = s.replace(" ", "");
        for (int i = 0; i + 1 < compact.length(); i++) {
            out.add(compact.substring(i, i + 2));
        }
        if (out.isEmpty() && !compact.isEmpty()) out.add(compact);
        return out;
    }

    private static double dice(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        int common = 0;
        for (String s : a) if (b.contains(s)) common++;
        return 2.0 * common / (a.size() + b.size());
    }

    /** Best matching skill for a task, or null if below partial level. */
    static Match bestMatch(Data data, String task, String currentPkg) {
        Match best = null;
        for (Skill skill : data.skills) {
            if (skill.actions.isEmpty()) continue;
            double score = similarity(task, skill.task);
            if (currentPkg != null && !currentPkg.isEmpty()
                    && currentPkg.equals(skill.pkg)) {
                score = Math.min(1.0, score + 0.05);
            }
            // The same-app bonus must not push a differing-content
            // task over the strong line (see similarity cap).
            if (!canonicalEqual(task, skill.task)) {
                score = Math.min(score, STRONG_MATCH - 0.01);
            }
            // A skill that keeps failing is demoted to a model hint
            // instead of being replayed blindly every time; a later
            // agent success refreshes it via SkillStore.learn.
            if (skill.fail >= 2 && skill.fail > skill.success) {
                score = Math.min(score, STRONG_MATCH - 0.01);
            }
            if (best == null || score > best.score) {
                best = new Match();
                best.skill = skill;
                best.score = score;
            }
        }
        if (best == null || best.score < PARTIAL_MATCH) return null;
        return best;
    }

    // ------------------------------------------------------------------
    // Sanitising actions for storage
    // ------------------------------------------------------------------

    /**
     * Copies actions into a storable skill form: semantic actions only
     * (no wait/ask/done), no thoughts, and typed text kept only when it
     * came from the user's own task wording — otherwise replaced by a
     * placeholder the replay will ask about. Passwords are never here
     * (the agent never types them), and nothing sensitive is invented.
     */
    static List<AgentProtocol.Action> sanitize(
            String task, List<AgentProtocol.Action> actions) {
        List<AgentProtocol.Action> out = new ArrayList<AgentProtocol.Action>();
        String normTask = CommandParser.normalize(task);
        for (AgentProtocol.Action a : actions) {
            if (a == null || !a.isValid()) continue;
            if ("wait".equals(a.type) || "ask_user".equals(a.type)
                    || "done".equals(a.type)) {
                continue;
            }
            // Coordinate taps/swipes are not learned (v10): replaying
            // fixed x/y on a changed screen can hit anything (a pay
            // button included). Semantic tap_text replays safely and
            // is verified before execution; a skill missing a coord
            // step fails verification and the agent takes over.
            if ("tap_xy".equals(a.type) || "long_press_xy".equals(a.type)
                    || "swipe".equals(a.type)) {
                continue;
            }
            AgentProtocol.Action copy = new AgentProtocol.Action();
            copy.type = a.type;
            copy.text = a.text;
            copy.appName = a.appName;
            copy.pkg = a.pkg;
            copy.direction = a.direction;
            copy.x = a.x;
            copy.y = a.y;
            copy.x2 = a.x2;
            copy.y2 = a.y2;
            copy.needsConfirmation = a.needsConfirmation;
            if ("type_text".equals(copy.type)
                    && !textCameFromTask(normTask, copy.text)) {
                copy.text = TEXT_PLACEHOLDER;
            }
            // Never store a typed code/card as skill text, even if
            // the user said it in the task: replay asks instead.
            if (("type_text".equals(copy.type)
                    || "search".equals(copy.type))
                    && !ScreenDigest.redactTyped(copy.text)
                            .equals(copy.text)
                    && copy.text.replaceAll("[^0-9]", "").length() >= 6) {
                copy.text = TEXT_PLACEHOLDER;
            }
            out.add(copy);
            if (out.size() >= 20) break;
        }
        return out;
    }

    /** True when most typed words appear in the user's own task text. */
    static boolean textCameFromTask(String normalizedTask, String typed) {
        String normTyped = CommandParser.normalize(typed);
        if (normTyped.isEmpty()) return false;
        if (normalizedTask.contains(normTyped)) return true;
        String[] words = normTyped.split(" ");
        int present = 0;
        for (String w : words) {
            if (w.length() >= 2 && normalizedTask.contains(w)) present++;
        }
        return words.length > 0 && present * 2 >= words.length;
    }

    /** True for trivial one-step navigation not worth learning. */
    static boolean isTrivial(List<AgentProtocol.Action> actions) {
        if (actions.size() != 1) return actions.isEmpty();
        String t = actions.get(0).type;
        return "scroll".equals(t) || "back".equals(t)
                || "home".equals(t) || "recents".equals(t)
                || "swipe".equals(t);
    }

    // ------------------------------------------------------------------
    // Serialisation (single JSON document stored on-device only)
    // ------------------------------------------------------------------

    static String serialize(Data data) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"localTasks\":").append(data.localTasks)
                .append(",\"apiTasks\":").append(data.apiTasks)
                .append(",\"aliases\":{");
        boolean first = true;
        for (Map.Entry<String, String> e : data.aliases.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(Json.quote(e.getKey())).append(':')
                    .append(Json.quote(e.getValue()));
        }
        sb.append("},\"skills\":[");
        for (int i = 0; i < data.skills.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(skillToJson(data.skills.get(i)));
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String skillToJson(Skill s) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"id\":").append(Json.quote(s.id))
                .append(",\"task\":")
                .append(Json.quote(ScreenDigest.redactSecrets(s.task)))
                .append(",\"pkg\":").append(Json.quote(s.pkg))
                .append(",\"appLabel\":").append(Json.quote(s.appLabel))
                .append(",\"success\":").append(s.success)
                .append(",\"fail\":").append(s.fail)
                .append(",\"created\":").append(s.created)
                .append(",\"lastUsed\":").append(s.lastUsed)
                .append(",\"actions\":[");
        for (int i = 0; i < s.actions.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(actionToJson(s.actions.get(i)));
        }
        sb.append("]}");
        return sb.toString();
    }

    static String actionToJson(AgentProtocol.Action a) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"action\":").append(Json.quote(a.type));
        if (!a.text.isEmpty()) {
            sb.append(",\"text\":").append(Json.quote(a.text));
        }
        if (!a.appName.isEmpty()) {
            sb.append(",\"app_name\":").append(Json.quote(a.appName));
        }
        if (!a.pkg.isEmpty()) {
            sb.append(",\"package\":").append(Json.quote(a.pkg));
        }
        if (!a.direction.isEmpty()) {
            sb.append(",\"direction\":").append(Json.quote(a.direction));
        }
        if (a.x >= 0) sb.append(",\"x\":").append(trimNum(a.x));
        if (a.y >= 0) sb.append(",\"y\":").append(trimNum(a.y));
        if (a.x2 >= 0) sb.append(",\"x2\":").append(trimNum(a.x2));
        if (a.y2 >= 0) sb.append(",\"y2\":").append(trimNum(a.y2));
        if (a.needsConfirmation) sb.append(",\"needs_confirmation\":true");
        sb.append('}');
        return sb.toString();
    }

    private static String trimNum(double v) {
        if (v == Math.floor(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    /** Compact one-line description of a skill's actions (model context). */
    static String describeActions(Skill skill) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < skill.actions.size(); i++) {
            if (i > 0) sb.append(" ← ");
            // describe() already redacts typed codes (v10).
            sb.append(skill.actions.get(i).describe());
        }
        return sb.toString();
    }

    static Data deserialize(String json) {
        Data data = new Data();
        if (json == null || json.trim().isEmpty()) return data;
        Map<String, Object> root = Json.parseFirstObject(json);
        if (root == null) return data;
        data.localTasks = (int) Json.num(root, "localTasks", 0);
        data.apiTasks = (int) Json.num(root, "apiTasks", 0);
        Object aliases = root.get("aliases");
        if (aliases instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) aliases;
            for (Map.Entry<String, Object> e : map.entrySet()) {
                if (e.getValue() instanceof String) {
                    data.aliases.put(e.getKey(), (String) e.getValue());
                }
            }
        }
        Object skills = root.get("skills");
        if (skills instanceof List) {
            for (Object item : (List<?>) skills) {
                if (!(item instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) item;
                Skill s = new Skill();
                s.id = Json.str(m, "id");
                s.task = Json.str(m, "task");
                s.normalized = CommandParser.normalize(s.task);
                s.pkg = Json.str(m, "pkg");
                s.appLabel = Json.str(m, "appLabel");
                s.success = (int) Json.num(m, "success", 0);
                s.fail = (int) Json.num(m, "fail", 0);
                s.created = (long) Json.num(m, "created", 0);
                s.lastUsed = (long) Json.num(m, "lastUsed", 0);
                Object actions = m.get("actions");
                if (actions instanceof List) {
                    for (Object ai : (List<?>) actions) {
                        if (!(ai instanceof Map)) continue;
                        @SuppressWarnings("unchecked")
                        AgentProtocol.Action a = AgentProtocol.actionFromMap(
                                (Map<String, Object>) ai);
                        if (a.isValid()) s.actions.add(a);
                    }
                }
                if (!s.task.isEmpty() && !s.actions.isEmpty()) {
                    data.skills.add(s);
                }
            }
        }
        return data;
    }

    /** In-memory alias lookup helper (normalised, with/without ال). */
    static String aliasPackage(Data data, String spokenName) {
        String n = CommandParser.normalize(spokenName);
        String pkg = data.aliases.get(n);
        if (pkg == null) pkg = data.aliases.get(CommandParser.stripAl(n));
        if (pkg == null) pkg = data.aliases.get("ال" + CommandParser.stripAl(n));
        return pkg;
    }

    static Map<String, String> copyAliases(Data data) {
        return new HashMap<String, String>(data.aliases);
    }
}

package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * v25 real long-term memory, stored locally only: facts,
 * preferences, feelings and projects extracted from all his
 * conversations, retrieved when needed. "أنا مين" is answered
 * only from what is actually saved here — never invented.
 * Short-term memory is the current conversation context
 * (AssistantPersona.recentContext). No self-modifying code:
 * learning = saved memories, skills and corrections.
 */
final class LongMemory {

    private LongMemory() {}

    private static final String PREFS = "mzou7_long_memory";
    private static final String KEY = "memories_v25";
    private static final int MAX = 200;

    static final class Memory {
        String kind = "";   // fact/preference/feeling/project
        String text = "";
        long at = 0;
    }

    // ---- pure extraction (JVM-testable) ----

    /** Extract a memory from a user sentence, or null. */
    static Memory extract(String raw, long now) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.length() < 4 || t.length() > 160) return null;
        String n = CommandParser.normalize(t);
        String[][] rules = {
            {"fact", "اسمي"},
            {"fact", "انا من"},
            {"fact", "أنا من"},
            {"fact", "عمري"},
            {"fact", "بشتغل"},
            {"fact", "بدرس"},
            {"preference", "بحب"},
            {"preference", "ما بحب"},
            {"preference", "بفضل"},
            {"preference", "بفضّل"},
            {"preference", "بيريحني"},
            {"feeling", "زعلان"},
            {"feeling", "فرحان"},
            {"feeling", "تعبان"},
            {"feeling", "متوتر"},
            {"feeling", "زهقان"},
            {"project", "مشروعي"},
            {"project", "ببني"},
            {"project", "عم ابني"},
            {"project", "عم أبني"},
            {"project", "تطبيقي"},
            {"project", "لعبتى"},
            {"project", "لعبتي"},
        };
        for (String[] r : rules) {
            if (n.contains(CommandParser.normalize(r[1]))) {
                Memory m = new Memory();
                m.kind = r[0];
                m.text = t;
                m.at = now;
                return m;
            }
        }
        return null;
    }

    static boolean isWhoAmI(String raw) {
        if (raw == null) return false;
        String n = CommandParser.normalize(raw);
        return n.contains("انا مين") || n.contains("أنا مين")
                || n.contains("مين انا") || n.contains("مين أنا")
                || n.contains("شو بتعرف عني")
                || n.contains("شو بتعرفي عني")
                || n.contains("بتتذكرني")
                || n.contains("تتذكرني");
    }

    /** Honest answer from saved memories only. */
    static String whoAmIAr(List<Memory> memories) {
        if (memories == null || memories.isEmpty()) {
            return "لسا ما حفظت عنك شي بمحادثاتنا، فما بدي "
                    + "أخترع. احكيلي عنك وببلش أتذكرك: اسمك، "
                    + "شو بتحب، ومشاريعك.";
        }
        StringBuilder sb = new StringBuilder(
                "من محادثاتنا السابقة، هاد اللي بتذكره عنك:\n");
        int shown = 0;
        for (Memory m : memories) {
            if (shown++ >= 12) break;
            sb.append("• ").append(m.text).append("\n");
        }
        sb.append("إذا شي غلط، صحّحلي وبصلّح ذاكرتي، "
                + "وبتقدر تحذف أي ذكرى من شاشة الذاكرة.");
        return sb.toString().trim();
    }

    static String kindAr(String kind) {
        if ("fact".equals(kind)) return "حقيقة";
        if ("preference".equals(kind)) return "تفضيل";
        if ("feeling".equals(kind)) return "شعور";
        if ("project".equals(kind)) return "مشروع";
        return "ذكرى";
    }

    // ---- storage ----

    static synchronized List<Memory> load(Context ctx) {
        List<Memory> out = new ArrayList<Memory>();
        if (ctx == null) return out;
        String raw = ctx.getSharedPreferences(PREFS,
                Context.MODE_PRIVATE).getString(KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", 3);
            if (p.length < 3) continue;
            Memory m = new Memory();
            m.kind = p[0];
            try { m.at = Long.parseLong(p[1]); }
            catch (Exception ignored) {}
            m.text = p[2];
            out.add(m);
        }
        return out;
    }

    private static synchronized void save(Context ctx,
                                          List<Memory> list) {
        StringBuilder sb = new StringBuilder();
        for (Memory m : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(m.kind).append('\t').append(m.at)
                    .append('\t')
                    .append(m.text.replace('\n', ' ')
                            .replace('\t', ' '));
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY, sb.toString()).apply();
    }

    /** Learn from a user message; dedupes exact text. */
    static synchronized void learn(Context ctx, String raw) {
        if (ctx == null) return;
        Memory m = extract(raw, System.currentTimeMillis());
        if (m == null) return;
        List<Memory> list = load(ctx);
        for (Memory old : list) {
            if (old.text.equals(m.text)) return;
        }
        list.add(0, m);
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(ctx, list);
    }

    static synchronized boolean deleteAt(Context ctx, int index) {
        List<Memory> list = load(ctx);
        if (index < 0 || index >= list.size()) return false;
        list.remove(index);
        save(ctx, list);
        return true;
    }

    /** Compact block for the model prompt, or "". */
    static String promptBlock(Context ctx) {
        List<Memory> list = load(ctx);
        if (list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(
                "ذاكرة بعيدة المدى عن المستخدم (من محادثاته "
                        + "السابقة، اعتمدها ولا تخترع غيرها):\n");
        int shown = 0;
        for (Memory m : list) {
            if (shown++ >= 20) break;
            sb.append("- [").append(kindAr(m.kind)).append("] ")
                    .append(m.text).append("\n");
        }
        return sb.toString();
    }
}

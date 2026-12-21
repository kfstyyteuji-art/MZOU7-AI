package com.teuji.mzou7agent;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * On-device persistence for learned skills (v4): one JSON file in the
 * app's private storage. Nothing leaves the phone. Thread-safe enough
 * for the agent thread + UI thread via synchronized access and a
 * process-wide cached copy.
 */
final class SkillStore {

    private static final String FILE_NAME = "skills.json";
    private static final int MAX_SKILLS = 200;

    private static SkillMemory.Data cache;

    private SkillStore() {}

    private static synchronized SkillMemory.Data load(Context context) {
        if (cache != null) return cache;
        cache = new SkillMemory.Data();
        try {
            File file = new File(context.getFilesDir(), FILE_NAME);
            if (file.exists()) {
                FileInputStream in = new FileInputStream(file);
                byte[] buf = new byte[(int) Math.min(file.length(), 2_000_000)];
                int read = 0;
                int n;
                while (read < buf.length
                        && (n = in.read(buf, read, buf.length - read)) > 0) {
                    read += n;
                }
                in.close();
                cache = SkillMemory.deserialize(
                        new String(buf, 0, read, StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            cache = new SkillMemory.Data();
        }
        return cache;
    }

    private static synchronized void persist(Context context) {
        try {
            File file = new File(context.getFilesDir(), FILE_NAME);
            File tmp = new File(context.getFilesDir(), FILE_NAME + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(SkillMemory.serialize(cache)
                    .getBytes(StandardCharsets.UTF_8));
            out.close();
            if (!tmp.renameTo(file)) {
                FileOutputStream direct = new FileOutputStream(file);
                direct.write(SkillMemory.serialize(cache)
                        .getBytes(StandardCharsets.UTF_8));
                direct.close();
            }
        } catch (Exception ignored) {
        }
    }

    static synchronized List<SkillMemory.Skill> skills(Context context) {
        return new ArrayList<SkillMemory.Skill>(load(context).skills);
    }

    static synchronized SkillMemory.Match bestMatch(
            Context context, String task, String currentPkg) {
        return SkillMemory.bestMatch(load(context), task, currentPkg);
    }

    static synchronized int localTasks(Context context) {
        return load(context).localTasks;
    }

    static synchronized int apiTasks(Context context) {
        return load(context).apiTasks;
    }

    static synchronized void countLocal(Context context) {
        load(context).localTasks++;
        persist(context);
    }

    static synchronized void countApi(Context context) {
        load(context).apiTasks++;
        persist(context);
    }

    /**
     * Saves (or refreshes) a skill after a successful task. A near-
     * identical existing skill is updated with the newest action
     * sequence instead of duplicated.
     */
    static synchronized void learn(Context context, String task, String pkg,
                                   String appLabel,
                                   List<AgentProtocol.Action> rawActions) {
        List<AgentProtocol.Action> actions =
                SkillMemory.sanitize(task, rawActions);
        if (actions.isEmpty() || SkillMemory.isTrivial(actions)) return;
        SkillMemory.Data data = load(context);
        long now = System.currentTimeMillis();
        SkillMemory.Match match = SkillMemory.bestMatch(data, task, pkg);
        if (match != null && match.score >= 0.90) {
            SkillMemory.Skill s = match.skill;
            s.task = task;
            s.normalized = CommandParser.normalize(task);
            if (pkg != null && !pkg.isEmpty()) s.pkg = pkg;
            if (appLabel != null && !appLabel.isEmpty()) s.appLabel = appLabel;
            s.actions.clear();
            s.actions.addAll(actions);
            s.success++;
            s.lastUsed = now;
        } else {
            SkillMemory.Skill s = new SkillMemory.Skill();
            s.id = String.valueOf(now);
            s.task = task;
            s.normalized = CommandParser.normalize(task);
            s.pkg = pkg == null ? "" : pkg;
            s.appLabel = appLabel == null ? "" : appLabel;
            s.actions.addAll(actions);
            s.success = 1;
            s.created = now;
            s.lastUsed = now;
            data.skills.add(0, s);
            while (data.skills.size() > MAX_SKILLS) {
                data.skills.remove(data.skills.size() - 1);
            }
        }
        persist(context);
    }

    static synchronized void recordResult(Context context, String skillId,
                                          boolean success) {
        SkillMemory.Data data = load(context);
        for (SkillMemory.Skill s : data.skills) {
            if (s.id.equals(skillId)) {
                if (success) s.success++; else s.fail++;
                s.lastUsed = System.currentTimeMillis();
                break;
            }
        }
        persist(context);
    }

    static synchronized void delete(Context context, String skillId) {
        SkillMemory.Data data = load(context);
        for (int i = data.skills.size() - 1; i >= 0; i--) {
            if (data.skills.get(i).id.equals(skillId)) {
                data.skills.remove(i);
            }
        }
        persist(context);
    }

    /**
     * Pure matcher: query is a 1-based number ("2", "رقم 2") or part
     * of the skill task name. Returns index or -1 (ambiguous/none).
     */
    static int matchSkillIndex(List<String> tasks, String query) {
        if (tasks == null || query == null) return -1;
        String q = CommandParser.normalize(query)
                .replace("رقم", "").trim();
        if (q.matches("[0-9]+")) {
            int n = Integer.parseInt(q);
            return n >= 1 && n <= tasks.size() ? n - 1 : -1;
        }
        if (q.isEmpty()) return -1;
        int found = -1;
        for (int i = 0; i < tasks.size(); i++) {
            String task = CommandParser.normalize(tasks.get(i));
            if (task.equals(q)) return i;
            if (task.contains(q)) {
                if (found >= 0) return -1; // ambiguous
                found = i;
            }
        }
        return found;
    }

    /** Deletes one skill by name/number; Arabic result message. */
    static synchronized String deleteOne(Context context,
                                         String query) {
        SkillMemory.Data data = load(context);
        List<String> tasks = new ArrayList<String>();
        for (SkillMemory.Skill sk : data.skills) tasks.add(sk.task);
        int idx = matchSkillIndex(tasks, query);
        if (idx < 0) {
            return "⚠️ ما لقيت مهارة وحدة مطابقة لـ«" + query
                    + "» (أو في أكثر من وحدة). قل «شو مهاراتك؟» "
                    + "وبعدين «احذف مهارة رقم 2» مثلاً.";
        }
        String removed = data.skills.remove(idx).task;
        persist(context);
        return "🗑 حذفت المهارة: «" + removed + "». ضل عندك "
                + data.skills.size() + " مهارة.";
    }

    static synchronized void clearAll(Context context) {
        SkillMemory.Data data = load(context);
        data.skills.clear();
        data.aliases.clear();
        persist(context);
    }

    /** Learned spoken-name → package (e.g. «الواتس» → com.whatsapp). */
    static synchronized String aliasPackage(Context context, String spoken) {
        return SkillMemory.aliasPackage(load(context), spoken);
    }

    static synchronized void learnAlias(Context context, String spoken,
                                        String pkg) {
        if (spoken == null || pkg == null || pkg.isEmpty()) return;
        String n = CommandParser.normalize(spoken);
        if (n.isEmpty() || n.length() > 40) return;
        SkillMemory.Data data = load(context);
        if (!pkg.equals(data.aliases.get(n))) {
            data.aliases.put(n, pkg);
            persist(context);
        }
    }
}

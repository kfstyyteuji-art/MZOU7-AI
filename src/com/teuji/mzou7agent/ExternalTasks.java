package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * External work records: creation happens in the external tool the
 * engine chose (or the user named), so what is saved here is the
 * task, its tool, its official link and its state — never an
 * internal project. The durable job queue itself lives in
 * WorkStore/WorkEngine (v14); there is no waiting-for-destination
 * state anymore. Legacy keys below exist only so WorkStore can
 * migrate a pre-v14 saved request into a queued job once.
 */
final class ExternalTasks {

    static final class Record {
        String task = "";
        String toolName = "";
        String url = "";
        String state = "";
        long when = 0;
    }

    private static final String PREFS = "external_tasks";
    private static final String KEY_LIST = "records_json";
    private static final String KEY_PENDING_TASK = "pending_task";
    private static final String KEY_PENDING_CAT = "pending_category";
    private static final int MAX = 30;

    private ExternalTasks() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---- Legacy migration accessors (pre-v14 saved request) ---------

    static String pendingTask(Context ctx) {
        String t = prefs(ctx).getString(KEY_PENDING_TASK, "");
        return t == null ? "" : t;
    }

    static String pendingCategory(Context ctx) {
        String c = prefs(ctx).getString(KEY_PENDING_CAT, "");
        return c == null ? "" : c;
    }

    static void clearPending(Context ctx) {
        prefs(ctx).edit().remove(KEY_PENDING_TASK)
                .remove(KEY_PENDING_CAT)
                .remove("pending_saved_at")
                .remove("pending_expired_task")
                .remove("pending_reminded_at")
                .apply();
    }

    // ---- Completed/opened external tasks -----------------------------

    static synchronized void add(Context ctx, String task,
                                 ToolCatalog.Tool tool, String state) {
        List<Record> all = list(ctx);
        Record r = new Record();
        r.task = task == null ? "" : task;
        r.toolName = tool == null ? "" : tool.name;
        r.url = tool == null ? "" : tool.officialUrl;
        r.state = state == null ? "" : state;
        r.when = System.currentTimeMillis();
        all.add(0, r);
        while (all.size() > MAX) all.remove(all.size() - 1);
        persist(ctx, all);
    }

    /** Records a non-catalog destination (installed app / URL). */
    static synchronized void addCustom(Context ctx, String task,
                                       String label, String url,
                                       String state) {
        List<Record> all = list(ctx);
        Record r = new Record();
        r.task = task == null ? "" : task;
        r.toolName = label == null ? "" : label;
        r.url = url == null ? "" : url;
        r.state = state == null ? "" : state;
        r.when = System.currentTimeMillis();
        all.add(0, r);
        while (all.size() > MAX) all.remove(all.size() - 1);
        persist(ctx, all);
    }

    private static void persist(Context ctx, List<Record> all) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < all.size(); i++) {
            Record x = all.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"task\":").append(Json.quote(x.task))
                    .append(",\"tool\":").append(Json.quote(x.toolName))
                    .append(",\"url\":").append(Json.quote(x.url))
                    .append(",\"state\":").append(Json.quote(x.state))
                    .append(",\"when\":").append(x.when).append('}');
        }
        sb.append(']');
        prefs(ctx).edit().putString(KEY_LIST, sb.toString()).apply();
    }

    /**
     * Updates the newest record for this task/tool with the real
     * follow-up outcome. Returns false when no record matched.
     */
    static synchronized boolean updateState(Context ctx, String task,
                                            String toolName,
                                            String state) {
        List<Record> all = list(ctx);
        for (Record r : all) {
            if (r.task.equals(task == null ? "" : task)
                    && (toolName == null || toolName.isEmpty()
                        || r.toolName.equals(toolName))) {
                r.state = state == null ? "" : state;
                r.when = System.currentTimeMillis();
                persist(ctx, all);
                return true;
            }
        }
        return false;
    }

    /** Pure: follow-up outcome label from the agent summary. */
    static String followStateAr(String summary) {
        String s = summary == null ? "" : summary;
        String t = CommandParser.normalize(s);
        if (t.contains("تسجيل دخول") || t.contains("كابتشا")
                || t.contains("كلمه مرور") || t.contains("تدخل")
                || t.contains("دفع") || t.contains("نشر")
                || t.contains("تحقق امني")) {
            return "توقفت المتابعة لتدخّل المستخدم: " + s;
        }
        if (t.contains("خطا") || t.contains("وقفت")
                || t.contains("فشل") || t.contains("ما قدرت")
                || t.contains("علقت") || t.contains("حد الخطوات")) {
            return "فشلت/توقفت المتابعة: " + s;
        }
        if (s.trim().isEmpty()) {
            return "انتهت المتابعة دون نتيجة مؤكدة";
        }
        return "اكتملت المتابعة حسب الوكيل: " + s;
    }

    static synchronized List<Record> list(Context ctx) {
        List<Record> out = new ArrayList<Record>();
        try {
            String raw = prefs(ctx).getString(KEY_LIST, "[]");
            Object parsed = Json.parse(raw == null ? "[]" : raw);
            if (parsed instanceof List) {
                for (Object o : (List<?>) parsed) {
                    if (!(o instanceof Map)) continue;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) o;
                    Record r = new Record();
                    r.task = Json.str(m, "task");
                    r.toolName = Json.str(m, "tool");
                    r.url = Json.str(m, "url");
                    r.state = Json.str(m, "state");
                    r.when = (long) Json.num(m, "when", 0);
                    out.add(r);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String textAr(Context ctx) {
        String queue = WorkStore.queueTextAr(ctx);
        List<Record> all = list(ctx);
        if (all.isEmpty()) return queue;
        StringBuilder sb = new StringBuilder(queue);
        sb.append("\n\n🗂 سجل الأدوات الخارجية (")
                .append(all.size()).append("):\n");
        int shown = 0;
        for (Record r : all) {
            if (++shown > 12) break;
            sb.append("• ").append(r.task)
                    .append("\n  ").append(r.toolName)
                    .append(" — ").append(r.state)
                    .append(r.url.isEmpty() ? "" : "\n  " + r.url)
                    .append("\n");
        }
        return sb.toString().trim();
    }
}

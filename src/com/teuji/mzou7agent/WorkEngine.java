package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * v14 durable work queue (pure Java, JVM-tested).
 *
 * The user cancelled the "pending task waiting for a destination"
 * idea entirely: every creation request starts at once, the engine
 * picks the tool itself, and the work is a durable Job with stages,
 * a current step, the chosen tool and a log. If the work stops
 * anywhere (tool error, model limit, unexpected screen, process
 * death) saying "ارجعي كملي الشغل" resumes the same job from the
 * same step, trying an alternative tool/model before declaring a
 * stop. Jobs run one after another from a queue; nothing is cut
 * off by an arbitrary step/time limit — only the user's own stop,
 * battery/heat, or a sensitive step that needs his tap.
 */
final class WorkEngine {

    enum Status {
        QUEUED, RUNNING, WAITING_USER, PAUSED, FAILED, DONE, CANCELLED
    }

    static final class Job {
        String id = "";
        String task = "";
        String category = "";
        String toolId = "";
        String toolName = "";
        String toolUrl = "";
        String toolPackage = "";
        /** Stage label: اختيار الأداة / فتح الأداة / الشغل داخل الأداة / تحقق */
        String stage = "";
        /** Current step detail, e.g. last agent action/summary. */
        String step = "";
        Status status = Status.QUEUED;
        int attempts = 0;
        /** Index into the category's candidate tools already tried. */
        int toolIndex = 0;
        String lastError = "";
        String result = "";
        long createdAt = 0;
        long updatedAt = 0;
        long nextRetryAt = 0;
        final List<String> log = new ArrayList<String>();

        boolean isActive() {
            return status == Status.QUEUED || status == Status.RUNNING
                    || status == Status.WAITING_USER
                    || status == Status.PAUSED || status == Status.FAILED;
        }

        boolean isResumable() {
            return status == Status.QUEUED || status == Status.RUNNING
                    || status == Status.WAITING_USER
                    || status == Status.PAUSED || status == Status.FAILED;
        }

        void addLog(String line, long now) {
            if (line == null || line.trim().isEmpty()) return;
            log.add(line.trim());
            while (log.size() > 40) log.remove(0);
            updatedAt = now;
        }

        String statusAr() {
            switch (status) {
                case QUEUED: return "بالطابور";
                case RUNNING: return "شغال";
                case WAITING_USER: return "بينتظر ضغطتك";
                case PAUSED: return "موقوف مؤقتاً";
                case FAILED: return "وقف وبيقدر يكمل";
                case DONE: return "خلص";
                default: return "ملغي";
            }
        }

        String describeAr() {
            StringBuilder sb = new StringBuilder();
            sb.append("«").append(task).append("» — ").append(statusAr());
            if (!toolName.isEmpty()) {
                sb.append(" على ").append(toolName);
            }
            if (!stage.isEmpty()) sb.append("، مرحلة: ").append(stage);
            if (!step.isEmpty()) sb.append("، خطوة: ").append(step);
            if (attempts > 0) {
                sb.append(" (محاولات: ").append(attempts).append(")");
            }
            return sb.toString();
        }
    }

    private WorkEngine() {}

    // ------------------------------------------------------------------
    // Queue logic
    // ------------------------------------------------------------------

    static Job newJob(String task, String category, long now) {
        Job j = new Job();
        j.id = "job-" + now + "-" + Math.abs(
                (task == null ? "" : task).hashCode() % 100000);
        j.task = task == null ? "" : task.trim();
        j.category = category == null ? "" : category;
        j.stage = "اختيار الأداة";
        j.status = Status.QUEUED;
        j.createdAt = now;
        j.updatedAt = now;
        j.addLog("استلمت الشغل وببدأ فوراً.", now);
        return j;
    }

    /** Oldest queued job (FIFO), or null. */
    static Job nextQueued(List<Job> jobs) {
        Job best = null;
        for (Job j : jobs) {
            if (j.status != Status.QUEUED) continue;
            if (best == null || j.createdAt < best.createdAt) best = j;
        }
        return best;
    }

    /** v25: active jobs in queue order (oldest first). */
    static java.util.List<Job> activeInOrder(List<Job> jobs) {
        java.util.List<Job> out = new java.util.ArrayList<Job>();
        for (Job j : jobs) if (j.isActive()) out.add(j);
        java.util.Collections.sort(out,
                new java.util.Comparator<Job>() {
            @Override public int compare(Job a, Job b) {
                return Long.compare(a.createdAt, b.createdAt);
            }
        });
        return out;
    }

    /** v25: pending = queued/waiting/paused (not running). */
    static int pendingCount(List<Job> jobs) {
        int n = 0;
        for (Job j : jobs) {
            if (j.isActive()
                    && j.status != Status.RUNNING) n++;
        }
        return n;
    }

    static boolean anyRunning(List<Job> jobs) {
        for (Job j : jobs) {
            if (j.status == Status.RUNNING) return true;
        }
        return false;
    }

    /**
     * The job "ارجعي كملي الشغل" resumes: the most recently updated
     * resumable job that is not already running. A job left RUNNING
     * by a dead process is resumable too (its step is saved).
     */
    static Job resumeCandidate(List<Job> jobs) {
        Job best = null;
        for (Job j : jobs) {
            if (!j.isResumable()) continue;
            if (best == null || j.updatedAt > best.updatedAt) best = j;
        }
        return best;
    }

    /** Trim finished history, never drop active work. */
    static void trim(List<Job> jobs, int maxFinished) {
        int finished = 0;
        for (int i = jobs.size() - 1; i >= 0; i--) {
            Job j = jobs.get(i);
            if (j.status == Status.DONE || j.status == Status.CANCELLED) {
                finished++;
                if (finished > maxFinished) jobs.remove(i);
            }
        }
    }

    // ------------------------------------------------------------------
    // Outcome classification + retry policy
    // ------------------------------------------------------------------

    static final int OUTCOME_DONE = 0;
    static final int OUTCOME_WAITING_USER = 1;
    static final int OUTCOME_RETRYABLE = 2;
    static final int OUTCOME_STOPPED = 3;

    /**
     * Classifies an agent follow-up summary. Sensitive/user steps
     * wait for his tap then continue; model/tool failures are
     * retryable with another tool/model; only a verified-looking
     * completion is DONE.
     */
    static int classifyOutcome(String summary) {
        String s = summary == null ? "" : summary.trim();
        if (s.isEmpty()) return OUTCOME_RETRYABLE;
        String t = CommandParser.normalize(s);
        if (t.contains("اوقفت المهمه") || t.contains("تم الايقاف")
                || t.contains("اوقفت التوليد")
                || t.contains("الغيت الخطوه الحساسه")) {
            return OUTCOME_STOPPED;
        }
        boolean completion = t.startsWith("خلصت")
                || t.contains("اكتملت") || t.contains("تم بنجاح")
                || t.contains("انجزت") || t.contains("خلص الشغل")
                || t.contains("تم الانشاء") || t.contains("تم التصدير")
                || t.contains("صار جاهز");
        boolean failure = t.contains("ما قدرت") || t.contains("فشل")
                || t.contains("خطا") || t.contains("وقفت")
                || t.contains("علقت") || t.contains("غير مفهومه");
        // Sensitive step waiting for his tap. A completed publish/
        // payment is DONE, not waiting, so completion wins unless
        // the text explicitly asks for intervention.
        boolean needsUser = t.contains("تدخل")
                || t.contains("بينتظر ضغطتك")
                || t.contains("يحتاج ضغطتك")
                || t.contains("بدها ضغطتك")
                || t.contains("بدو ضغطتك")
                || t.contains("كملها بنفسك")
                || t.contains("شاشه حساسه")
                || t.contains("خطوه حساسه")
                || ((t.contains("تسجيل دخول")
                        || t.contains("تسجيل الدخول")
                        || t.contains("كابتشا")
                        || t.contains("كلمه مرور")
                        || t.contains("رمز تحقق")
                        || t.contains("امكانيه الوصول"))
                    && (failure || t.contains("وقف")
                        || t.contains("فعّل") || t.contains("فعل ")
                        || t.contains("اطلب") || t.contains("طلبت")));
        if (needsUser && !(completion && !failure
                && !t.contains("تدخل"))) {
            return OUTCOME_WAITING_USER;
        }
        if (completion && !failure) return OUTCOME_DONE;
        return OUTCOME_RETRYABLE;
    }

    /** Exponential backoff between automatic retries, capped. */
    static long backoffMs(int attempt) {
        if (attempt <= 1) return 5000L;
        long ms = 5000L << Math.min(attempt - 1, 6);
        return Math.min(ms, 300000L); // cap 5 minutes
    }

    /** Automatic retries before waiting for the user to say continue. */
    static final int MAX_AUTO_ATTEMPTS = 6;

    static boolean shouldAutoRetry(Job job) {
        return job != null && job.status == Status.FAILED
                && job.attempts < MAX_AUTO_ATTEMPTS;
    }

    // ------------------------------------------------------------------
    // Serialization (JSON, no Android)
    // ------------------------------------------------------------------

    static String serialize(List<Job> jobs) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < jobs.size(); i++) {
            Job j = jobs.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(Json.quote(j.id))
                    .append(",\"task\":").append(Json.quote(j.task))
                    .append(",\"category\":").append(Json.quote(j.category))
                    .append(",\"toolId\":").append(Json.quote(j.toolId))
                    .append(",\"toolName\":").append(Json.quote(j.toolName))
                    .append(",\"toolUrl\":").append(Json.quote(j.toolUrl))
                    .append(",\"toolPackage\":")
                    .append(Json.quote(j.toolPackage))
                    .append(",\"stage\":").append(Json.quote(j.stage))
                    .append(",\"step\":").append(Json.quote(j.step))
                    .append(",\"status\":")
                    .append(Json.quote(j.status.name()))
                    .append(",\"attempts\":").append(j.attempts)
                    .append(",\"toolIndex\":").append(j.toolIndex)
                    .append(",\"lastError\":")
                    .append(Json.quote(j.lastError))
                    .append(",\"result\":").append(Json.quote(j.result))
                    .append(",\"createdAt\":").append(j.createdAt)
                    .append(",\"updatedAt\":").append(j.updatedAt)
                    .append(",\"nextRetryAt\":").append(j.nextRetryAt)
                    .append(",\"log\":[");
            for (int k = 0; k < j.log.size(); k++) {
                if (k > 0) sb.append(',');
                sb.append(Json.quote(j.log.get(k)));
            }
            sb.append("]}");
        }
        sb.append(']');
        return sb.toString();
    }

    static List<Job> deserialize(String raw) {
        List<Job> out = new ArrayList<Job>();
        if (raw == null || raw.trim().isEmpty()) return out;
        try {
            Object parsed = Json.parse(raw);
            if (!(parsed instanceof List)) return out;
            for (Object o : (List<?>) parsed) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                Job j = new Job();
                j.id = Json.str(m, "id");
                j.task = Json.str(m, "task");
                j.category = Json.str(m, "category");
                j.toolId = Json.str(m, "toolId");
                j.toolName = Json.str(m, "toolName");
                j.toolUrl = Json.str(m, "toolUrl");
                j.toolPackage = Json.str(m, "toolPackage");
                j.stage = Json.str(m, "stage");
                j.step = Json.str(m, "step");
                try {
                    j.status = Status.valueOf(Json.str(m, "status"));
                } catch (Exception e) {
                    j.status = Status.QUEUED;
                }
                // A job left RUNNING by a dead process comes back
                // resumable, never silently lost or auto-claimed.
                if (j.status == Status.RUNNING) j.status = Status.PAUSED;
                j.attempts = (int) Json.num(m, "attempts", 0);
                j.toolIndex = (int) Json.num(m, "toolIndex", 0);
                j.lastError = Json.str(m, "lastError");
                j.result = Json.str(m, "result");
                j.createdAt = (long) Json.num(m, "createdAt", 0);
                j.updatedAt = (long) Json.num(m, "updatedAt", 0);
                j.nextRetryAt = (long) Json.num(m, "nextRetryAt", 0);
                Object log = m.get("log");
                if (log instanceof List) {
                    for (Object line : (List<?>) log) {
                        if (line instanceof String) {
                            j.log.add((String) line);
                        }
                    }
                }
                if (!j.task.trim().isEmpty()) out.add(j);
            }
        } catch (Exception ignored) {
            // Corrupt store: start clean rather than crash.
            return new ArrayList<Job>();
        }
        return out;
    }

    /** Queue summary for «شو الشغل؟» / projects answer. */
    static String queueTextAr(List<Job> jobs) {
        if (jobs == null || jobs.isEmpty()) {
            return "🗂 ما في شغل محفوظ هلا. قل مثلاً «منتج فيديو "
                    + "عن قطط» وببدأ فوراً: بختار الأداة المناسبة "
                    + "وبفتحها وبشتغل جواتها.";
        }
        StringBuilder sb = new StringBuilder("🗂 شغلك (")
                .append(jobs.size()).append("):\n");
        int shown = 0;
        for (Job j : jobs) {
            if (++shown > 12) break;
            sb.append("• ").append(j.describeAr()).append("\n");
            if (!j.result.isEmpty() && j.status == Status.DONE) {
                sb.append("  النتيجة: ").append(j.result).append("\n");
            } else if (!j.lastError.isEmpty()
                    && j.status != Status.DONE) {
                sb.append("  آخر توقف: ").append(j.lastError)
                        .append("\n  قل «ارجعي كملي الشغل» وبكمل "
                                + "من نفس النقطة.\n");
            }
        }
        return sb.toString().trim();
    }
}

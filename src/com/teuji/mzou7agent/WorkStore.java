package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * v14 durable work queue storage. Jobs survive process death and
 * reboot (SharedPreferences, synchronous commit on every change so
 * a kill mid-step never loses the step). Legacy v13 "pending task
 * waiting for a destination" is migrated once into a queued job —
 * the pending concept itself is gone.
 */
final class WorkStore {

    private static final String PREFS = "work_queue_v14";
    private static final String KEY_JOBS = "jobs_json";
    private static final String KEY_MIGRATED = "legacy_pending_migrated";

    private WorkStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized List<WorkEngine.Job> load(Context ctx) {
        migrateLegacyPending(ctx);
        String raw = prefs(ctx).getString(KEY_JOBS, "[]");
        return WorkEngine.deserialize(raw == null ? "[]" : raw);
    }

    static synchronized void save(Context ctx, List<WorkEngine.Job> jobs) {
        WorkEngine.trim(jobs, 30);
        prefs(ctx).edit()
                .putString(KEY_JOBS, WorkEngine.serialize(jobs))
                .commit();
    }

    static synchronized WorkEngine.Job enqueue(Context ctx, String task,
                                               String category) {
        List<WorkEngine.Job> jobs = load(ctx);
        WorkEngine.Job job = WorkEngine.newJob(task, category,
                System.currentTimeMillis());
        jobs.add(job);
        save(ctx, jobs);
        return job;
    }

    static synchronized void update(Context ctx, WorkEngine.Job job) {
        if (job == null) return;
        List<WorkEngine.Job> jobs = load(ctx);
        boolean found = false;
        for (int i = 0; i < jobs.size(); i++) {
            if (jobs.get(i).id.equals(job.id)) {
                jobs.set(i, job);
                found = true;
                break;
            }
        }
        if (!found) jobs.add(job);
        save(ctx, jobs);
    }

    static synchronized WorkEngine.Job byId(Context ctx, String id) {
        if (id == null) return null;
        for (WorkEngine.Job j : load(ctx)) {
            if (id.equals(j.id)) return j;
        }
        return null;
    }

    static synchronized WorkEngine.Job resumeCandidate(Context ctx) {
        return WorkEngine.resumeCandidate(load(ctx));
    }

    static synchronized boolean hasActiveWork(Context ctx) {
        for (WorkEngine.Job j : load(ctx)) {
            if (j.isActive()) return true;
        }
        return false;
    }

    static synchronized java.util.List<WorkEngine.Job>
            activeJobs(Context ctx) {
        return WorkEngine.activeInOrder(load(ctx));
    }

    static synchronized int pendingCount(Context ctx) {
        return WorkEngine.pendingCount(load(ctx));
    }

    /** Cancel one queued/active job permanently. */
    static synchronized boolean cancelJob(Context ctx,
                                          String id) {
        if (id == null) return false;
        java.util.List<WorkEngine.Job> jobs = load(ctx);
        boolean done = false;
        for (WorkEngine.Job j : jobs) {
            if (id.equals(j.id) && j.isActive()) {
                j.status = WorkEngine.Status.CANCELLED;
                j.addLog("ألغيت المهمة بطلبك.",
                        System.currentTimeMillis());
                done = true;
            }
        }
        if (done) save(ctx, jobs);
        return done;
    }

    /** Cancel every active job permanently; returns count. */
    static synchronized int cancelAllActive(Context ctx) {
        java.util.List<WorkEngine.Job> jobs = load(ctx);
        int n = 0;
        for (WorkEngine.Job j : jobs) {
            if (j.isActive()) {
                j.status = WorkEngine.Status.CANCELLED;
                j.addLog("ألغيت المهمة بطلبك.",
                        System.currentTimeMillis());
                n++;
            }
        }
        if (n > 0) save(ctx, jobs);
        return n;
    }

    static synchronized String queueTextAr(Context ctx) {
        return WorkEngine.queueTextAr(load(ctx));
    }

    /** One-time: old pending task becomes a queued job, then cleared. */
    private static void migrateLegacyPending(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p.getBoolean(KEY_MIGRATED, false)) return;
        p.edit().putBoolean(KEY_MIGRATED, true).commit();
        try {
            String pending = ExternalTasks.pendingTask(ctx);
            if (pending != null && !pending.trim().isEmpty()) {
                String cat = ExternalTasks.pendingCategory(ctx);
                if (cat == null || cat.isEmpty()) {
                    cat = ExternalTools.creationCategory(pending);
                }
                List<WorkEngine.Job> jobs = WorkEngine.deserialize(
                        p.getString(KEY_JOBS, "[]"));
                WorkEngine.Job job = WorkEngine.newJob(pending, cat,
                        System.currentTimeMillis());
                job.addLog("حوّلت طلبك السابق لشغل بيبدأ لحاله "
                        + "بدون انتظار وجهة.", System.currentTimeMillis());
                jobs.add(job);
                p.edit().putString(KEY_JOBS,
                        WorkEngine.serialize(jobs)).commit();
            }
            ExternalTasks.clearPending(ctx);
        } catch (Exception ignored) {
            // Migration must never block startup.
        }
    }

    static synchronized void clearFinished(Context ctx) {
        List<WorkEngine.Job> jobs = load(ctx);
        List<WorkEngine.Job> keep = new ArrayList<WorkEngine.Job>();
        for (WorkEngine.Job j : jobs) {
            if (j.isActive()) keep.add(j);
        }
        save(ctx, keep);
    }
}

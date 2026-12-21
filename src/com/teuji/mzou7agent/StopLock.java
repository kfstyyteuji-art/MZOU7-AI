package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * v18 final stop lock. When the user presses stop or says
 * «وقف/إيقاف», work stops immediately and NEVER resumes by itself:
 * no auto-resume on service restart, no retry timer, no queue
 * continuation, no background completion. The lock is durable
 * (survives process death/reboot) and is released only by the
 * user's explicit «ارجعي كملي الشغل» / «كمل» (Route.RESUME) or by
 * a brand-new explicit task the user gives afterwards (the stopped
 * job itself still stays paused until the resume phrase).
 */
final class StopLock {
    private static final String PREFS = "mzou7_stop_lock";
    private static final String KEY_LOCKED = "locked";
    private static final String KEY_AT = "locked_at";
    private static final String KEY_JOB = "locked_job";

    private StopLock() {}

    static void engage(Context ctx, String jobId) {
        if (ctx == null) return;
        prefs(ctx).edit()
                .putBoolean(KEY_LOCKED, true)
                .putLong(KEY_AT, System.currentTimeMillis())
                .putString(KEY_JOB, jobId == null ? "" : jobId)
                .apply();
    }

    static boolean isLocked(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_LOCKED, false);
    }

    static String lockedJob(Context ctx) {
        return ctx == null ? "" : prefs(ctx).getString(KEY_JOB, "");
    }

    /** Only the explicit resume phrase releases the lock. */
    static void release(Context ctx) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_LOCKED, false)
                .putString(KEY_JOB, "").apply();
    }

    /**
     * Pure decision used by every auto path (sticky restart, retry
     * timer, queue continuation, boot, scheduler): locked means do
     * not start anything by yourself.
     */
    static boolean mayAutoStart(boolean locked) {
        return !locked;
    }

    /** Is this utterance an explicit stop (not pause)? */
    static boolean isStopCommand(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw).trim();
        if (t.isEmpty()) return false;
        // Pause phrases are handled separately and also engage the
        // lock in the service; here: hard stop phrasings.
        String[] exact = {"وقف", "اوقف", "ايقاف", "إيقاف", "stop",
                "وقف الشغل", "اوقف الشغل", "ايقاف الشغل",
                "وقف المهمه", "اوقف المهمه", "وقف كل شي",
                "وقف كلشي", "خلص وقف", "بس وقف"};
        for (String e : exact) {
            if (t.equals(CommandParser.normalize(e))) return true;
        }
        return t.startsWith("وقف الشغل") || t.startsWith("اوقف الشغل")
                || t.startsWith("ايقاف الشغل");
    }

    /** Explicit resume phrases that release the lock. */
    static boolean isResumeCommand(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw).trim();
        String[] phrases = {"ارجعي كملي الشغل", "ارجع كمل الشغل",
                "ارجعي كمل الشغل", "كملي الشغل", "كمل الشغل",
                "كمل المهمه", "كملي المهمه", "استأنف المهمه",
                "استئناف المهمه", "كمل من وين وقفت", "resume"};
        for (String p : phrases) {
            if (t.contains(CommandParser.normalize(p))) return true;
        }
        return t.equals("كمل") || t.equals("كملي");
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

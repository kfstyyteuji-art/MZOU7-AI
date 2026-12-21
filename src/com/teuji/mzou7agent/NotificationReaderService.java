package com.teuji.mzou7agent;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.ArrayList;
import java.util.List;

/**
 * v7 optional notification reader.
 *
 * Opt-in by design: this service does nothing until the USER grants
 * notification access in system settings (Settings → Notification
 * access). It only stores a small local history (last {@link #MAX_ENTRIES}
 * notifications: app label, package, title, text, time) in this app's
 * private SharedPreferences so the agent can answer "what notifications
 * did I get?". Nothing is sent to any server from here; if the agent
 * later quotes a notification to an AI provider, that is the caller's
 * decision and must be covered by the app's privacy consent.
 *
 * Own notifications and group-summary notifications are ignored.
 * Title/text are sanitised (control chars stripped, whitespace
 * collapsed, length capped) before storage.
 *
 * Manifest wiring (coordinator): service exported=true,
 * permission=android.permission.BIND_NOTIFICATION_LISTENER_SERVICE,
 * intent-filter action
 * android.service.notification.NotificationListenerService.
 *
 * Pure helpers (sanitize, encode/decode, trim, dedup, prune) are
 * unit-tested in test/V7PhoneTest.java.
 */
public class NotificationReaderService extends NotificationListenerService {

    static final int MAX_ENTRIES = 50;
    static final int MAX_TITLE_CHARS = 120;
    static final int MAX_TEXT_CHARS = 500;
    static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000; // 7 days
    static final long DEDUP_WINDOW_MS = 60_000;

    private static final String PREFS = "notif_store";
    private static final String KEY_ENTRIES = "entries_v1";

    static final String PRIVACY_TEXT_ARABIC =
            "قراءة الإشعارات اختيارية تماماً وتعمل فقط إذا فعّلتها بنفسك "
            + "من إعدادات النظام (الوصول إلى الإشعارات). عند التفعيل "
            + "يحفظ التطبيق آخر " + MAX_ENTRIES + " إشعاراً (اسم التطبيق "
            + "والعنوان والنص والوقت) على هاتفك فقط، ولا يرسلها لأي "
            + "خادم. يمكنك مسح السجل أو إيقاف الإذن في أي وقت، وعندها "
            + "يتوقف الحفظ فوراً. تنبيه: الإشعارات قد تحتوي رموز تحقق "
            + "ومعلومات حساسة، فلا تشارك السجل مع أحد.";

    /** One stored notification. Pure data; safe on a desktop JVM. */
    static final class Entry {
        final String pkg;
        final String appLabel;
        final String title;
        final String text;
        final long timeMs;

        Entry(String pkg, String appLabel, String title, String text,
              long timeMs) {
            this.pkg = pkg == null ? "" : pkg;
            this.appLabel = appLabel == null ? "" : appLabel;
            this.title = title == null ? "" : title;
            this.text = text == null ? "" : text;
            this.timeMs = timeMs;
        }

        String summaryArabic() {
            StringBuilder sb = new StringBuilder();
            sb.append(appLabel.isEmpty() ? pkg : appLabel);
            if (!title.isEmpty()) sb.append(" — ").append(title);
            if (!text.isEmpty()) sb.append(": ").append(text);
            return sb.toString();
        }
    }

    // =====================================================================
    // Service callbacks
    // =====================================================================

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        Entry e = entryFrom(sbn);
        if (e != null) append(this, e);
    }

    @Override
    public void onListenerConnected() {
        // Seed with currently-visible notifications so "what did I
        // miss?" works right after granting access. Dedup prevents
        // double-storing ones already recorded.
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null) return;
            for (StatusBarNotification sbn : active) {
                Entry e = entryFrom(sbn);
                if (e != null) append(this, e);
            }
        } catch (Exception ignored) {
            // Listener may disconnect mid-call; history stays as-is.
        }
    }

    private Entry entryFrom(StatusBarNotification sbn) {
        if (sbn == null) return null;
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.equals(getPackageName())) return null;
        Notification n = sbn.getNotification();
        if (n == null) return null;
        // Skip group summaries: the individual children carry the text.
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return null;
        Bundle extras = n.extras;
        if (extras == null) return null;
        String title = sanitize(charSeq(extras, Notification.EXTRA_TITLE),
                MAX_TITLE_CHARS);
        String text = sanitize(charSeq(extras, Notification.EXTRA_BIG_TEXT),
                MAX_TEXT_CHARS);
        if (text.isEmpty()) {
            text = sanitize(charSeq(extras, Notification.EXTRA_TEXT),
                    MAX_TEXT_CHARS);
        }
        if (title.isEmpty() && text.isEmpty()) return null;
        return new Entry(pkg, appLabel(pkg), title, text, sbn.getPostTime());
    }

    private static String charSeq(Bundle extras, String key) {
        CharSequence cs = extras.getCharSequence(key);
        return cs == null ? "" : cs.toString();
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(
                    pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return pkg;
        }
    }

    // =====================================================================
    // Public API for the coordinator / UI
    // =====================================================================

    /** True if the user granted notification access to this app. */
    static boolean isEnabled(Context ctx) {
        try {
            String flat = Settings.Secure.getString(
                    ctx.getContentResolver(), "enabled_notification_listeners");
            if (flat == null) return false;
            ComponentName me = new ComponentName(ctx,
                    NotificationReaderService.class);
            for (String part : flat.split(":")) {
                ComponentName cn = ComponentName.unflattenFromString(part);
                if (me.equals(cn)) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    /** Newest first. Prunes entries older than {@link #MAX_AGE_MS}. */
    static List<Entry> recent(Context ctx) {
        List<Entry> all = load(ctx);
        List<Entry> fresh = pruneOld(all, System.currentTimeMillis());
        if (fresh.size() != all.size()) save(ctx, fresh);
        List<Entry> out = new ArrayList<>();
        for (int i = fresh.size() - 1; i >= 0; i--) out.add(fresh.get(i));
        return out;
    }

    static void clear(Context ctx) {
        prefs(ctx).edit().remove(KEY_ENTRIES).apply();
    }

    static int count(Context ctx) {
        return load(ctx).size();
    }

    // =====================================================================
    // Storage (private SharedPreferences, encoded lines)
    // =====================================================================

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static synchronized void append(Context ctx, Entry e) {
        List<Entry> all = load(ctx);
        if (isDuplicate(all, e)) return;
        all.add(e);
        save(ctx, trimToCap(pruneOld(all, System.currentTimeMillis())));
    }

    private static List<Entry> load(Context ctx) {
        return decode(prefs(ctx).getString(KEY_ENTRIES, ""));
    }

    private static void save(Context ctx, List<Entry> entries) {
        prefs(ctx).edit().putString(KEY_ENTRIES, encode(entries)).apply();
    }

    // =====================================================================
    // Pure helpers (unit-tested)
    // =====================================================================

    /**
     * Strip control characters (incl. tabs/newlines that would break
     * storage), collapse runs of whitespace, trim, and cap length.
     */
    static String sanitize(String raw, int maxChars) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        boolean lastWasSpace = true; // also trims leading whitespace
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7F) c = ' ';
            if (Character.isWhitespace(c)) {
                if (!lastWasSpace) sb.append(' ');
                lastWasSpace = true;
            } else {
                sb.append(c);
                lastWasSpace = false;
            }
            if (sb.length() >= maxChars) break;
        }
        String out = sb.toString().trim();
        if (out.length() > maxChars) out = out.substring(0, maxChars).trim();
        return out;
    }

    /** Same app + title + text within the dedup window = duplicate. */
    static boolean isDuplicate(List<Entry> existing, Entry candidate) {
        if (existing == null || candidate == null) return false;
        for (Entry e : existing) {
            if (e.pkg.equals(candidate.pkg)
                    && e.title.equals(candidate.title)
                    && e.text.equals(candidate.text)
                    && Math.abs(e.timeMs - candidate.timeMs)
                            <= DEDUP_WINDOW_MS) {
                return true;
            }
        }
        return false;
    }

    /** Keep only the newest {@link #MAX_ENTRIES} (list is oldest-first). */
    static List<Entry> trimToCap(List<Entry> entries) {
        if (entries == null) return new ArrayList<>();
        if (entries.size() <= MAX_ENTRIES) return new ArrayList<>(entries);
        return new ArrayList<>(
                entries.subList(entries.size() - MAX_ENTRIES, entries.size()));
    }

    /** Drop entries older than {@link #MAX_AGE_MS} relative to nowMs. */
    static List<Entry> pruneOld(List<Entry> entries, long nowMs) {
        List<Entry> out = new ArrayList<>();
        if (entries == null) return out;
        for (Entry e : entries) {
            if (nowMs - e.timeMs <= MAX_AGE_MS) out.add(e);
        }
        return out;
    }

    // Encoding: one entry per line, tab-separated fields
    // timeMs \t pkg \t appLabel \t title \t text
    // Fields are sanitised before storage, so tabs/newlines cannot
    // appear; encode() still strips them defensively.

    static String encode(List<Entry> entries) {
        StringBuilder sb = new StringBuilder();
        if (entries != null) {
            for (Entry e : entries) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(e.timeMs).append('\t')
                        .append(field(e.pkg)).append('\t')
                        .append(field(e.appLabel)).append('\t')
                        .append(field(e.title)).append('\t')
                        .append(field(e.text));
            }
        }
        return sb.toString();
    }

    static List<Entry> decode(String stored) {
        List<Entry> out = new ArrayList<>();
        if (stored == null || stored.isEmpty()) return out;
        for (String line : stored.split("\n", -1)) {
            if (line.isEmpty()) continue;
            String[] f = line.split("\t", -1);
            if (f.length < 5) continue; // corrupt line: skip, never crash
            long time;
            try {
                time = Long.parseLong(f[0]);
            } catch (NumberFormatException e) {
                continue;
            }
            out.add(new Entry(f[1], f[2], f[3], f[4], time));
        }
        return out;
    }

    private static String field(String s) {
        if (s == null) return "";
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }
}

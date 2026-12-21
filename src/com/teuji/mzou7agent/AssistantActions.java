package com.teuji.mzou7agent;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.ContactsContract;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v14 everyday assistant actions said by name: set an alarm,
 * set a reminder, call a contact. Official Android intents/APIs
 * only; contacts/calling use runtime permissions, a call is
 * confirmed first unless the user explicitly said "مباشرة", and
 * results distinguish "started/verified" from "requested".
 */
final class AssistantActions {

    private AssistantActions() {}

    static final class Parsed {
        String kind = ""; // alarm / reminder / call
        int hour = -1;
        int minute = 0;
        boolean hasTime = false;
        long triggerAt = 0; // relative reminder/alarm
        String label = "";
        String contactName = "";
        String number = "";
        boolean explicitCall = false;
    }

    static final class Contact {
        String name = "";
        String number = "";
    }

    static final class Result {
        final boolean ok;
        final boolean needsPermission;
        final String arabic;
        Result(boolean ok, String arabic) {
            this(ok, false, arabic);
        }
        Result(boolean ok, boolean needsPermission, String arabic) {
            this.ok = ok;
            this.needsPermission = needsPermission;
            this.arabic = arabic;
        }
    }

    // ------------------------------------------------------------------
    // Parsing (pure)
    // ------------------------------------------------------------------

    static Parsed parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) return null;
        String s = raw.trim();
        String t = CommandParser.normalize(s);
        if (t.contains("احكي بالمكالمه") || t.contains("رد على المكالمه")
                || t.contains("انهي المكالمه")
                || t.contains("سكر المكالمه")) {
            return null;
        }
        Parsed call = parseCall(s, t);
        if (call != null) return call;
        boolean reminder = has(t, "ذكرني", "تذكير", "فكرني");
        boolean alarm = has(t, "منبه", "صحيني", "فيقني", "صحي علي");
        if (!reminder && !alarm) return null;
        Parsed p = new Parsed();
        p.kind = reminder ? "reminder" : "alarm";
        p.label = labelAfter(s);
        long relative = relativeMs(t);
        if (relative > 0) {
            p.triggerAt = System.currentTimeMillis() + relative;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(p.triggerAt);
            p.hour = c.get(Calendar.HOUR_OF_DAY);
            p.minute = c.get(Calendar.MINUTE);
            p.hasTime = true;
            return p;
        }
        int[] hm = parseTime(t);
        if (hm != null) {
            p.hour = hm[0];
            p.minute = hm[1];
            p.hasTime = true;
        }
        return p;
    }

    private static Parsed parseCall(String raw, String t) {
        String[] markers = {
                "اجري مكالمه مع", "أجري مكالمة مع", "اعمل مكالمه مع",
                "اعملي مكالمه مع", "مكالمه مع", "اتصل ب", "اتصل على",
                "اتصلي ب", "اتصلي على", "دق على", "دقي على",
                "كلم", "كلمي", "احكي مع", "احكي ل",
        };
        for (String marker : markers) {
            String normMarker = CommandParser.normalize(marker);
            int i = t.indexOf(normMarker);
            if (i < 0) continue;
            // Avoid "كلم" inside unrelated words / "احكي معي صوت".
            String restNorm = t.substring(i + normMarker.length()).trim();
            if (restNorm.isEmpty() || restNorm.startsWith("ي صوت")
                    || restNorm.equals("ي") || restNorm.startsWith("ني")) {
                continue;
            }
            Parsed p = new Parsed();
            p.kind = "call";
            p.explicitCall = has(t, "مباشره", "مباشرة", "فورا", "فوراً",
                    "هلا اتصل", "بدون ما تسال", "بدون تأكيد",
                    "بدون تاكيد");
            String number = extractNumber(raw);
            if (!number.isEmpty()) {
                p.number = number;
                return p;
            }
            p.contactName = cleanContactName(restNorm);
            if (!p.contactName.isEmpty()) return p;
        }
        return null;
    }

    private static String cleanContactName(String s) {
        String n = s.replaceAll("^(?:ال)?(?:شخص|واحد|حدا)\\s+", "")
                .replaceAll("\\s+(?:هلا|فورا|مباشره|مباشرة|لو سمحت|"
                        + "بسرعه|بسرعة).*$", "")
                .replaceAll("[؟?،,؛:]+", " ")
                .replaceAll("\\s+", " ").trim();
        if (n.isEmpty() || n.length() > 48) return "";
        String[] words = n.split(" ");
        if (words.length > 4) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(words[i]);
            }
            n = sb.toString();
        }
        return n;
    }

    private static String labelAfter(String raw) {
        String[] markers = {"بعنوان", "عشان", "لأجل", "لاجل", "اسمه",
                "اسمها", "اكتب", "قولّي", "قولي"};
        String lower = raw.toLowerCase(Locale.US);
        for (String m : markers) {
            int i = lower.indexOf(m.toLowerCase(Locale.US));
            if (i >= 0) {
                String label = raw.substring(i + m.length()).trim()
                        .replaceFirst("^[:：\\s]+", "");
                if (!label.isEmpty() && label.length() <= 80) {
                    return label;
                }
            }
        }
        return "";
    }

    private static long relativeMs(String t) {
        String s = arabicDigits(t);
        if (has(s, "بعد نص ساعه", "بعد نصف ساعه")) return 30L * 60000L;
        if (has(s, "بعد ساعه", "بعد ساعة")) return 60L * 60000L;
        Matcher m = Pattern.compile(
                "بعد\\s+(\\d+)\\s*(دقيقه|دقايق|دقائق|ساعه|ساعات)")
                .matcher(s);
        if (m.find()) {
            int n = Integer.parseInt(m.group(1));
            return m.group(2).startsWith("ساع")
                    ? n * 3600000L : n * 60000L;
        }
        String[] words = {"خمس", "عشر", "ربع", "تلت", "ثلث"};
        int[] mins = {5, 10, 15, 20, 20};
        for (int i = 0; i < words.length; i++) {
            if (s.contains("بعد " + words[i])) return mins[i] * 60000L;
        }
        return 0;
    }

    /** Returns {hour24, minute} or null. */
    static int[] parseTime(String normalized) {
        String s = arabicDigits(normalized);
        int hour = -1;
        int minute = 0;
        Matcher hm = Pattern.compile(
                "(\\d{1,2})\\s*[:.]\\s*(\\d{1,2})").matcher(s);
        if (hm.find()) {
            hour = Integer.parseInt(hm.group(1));
            minute = Integer.parseInt(hm.group(2));
        } else {
            // Word hour: "الساعه سبعه", "سبعه الصبح", "7 ونص".
            String[] names = {"تناش", "اثنا عشر", "حداش", "احد عشر",
                    "عشره", "عشر", "تسعه", "تسع", "تمانيه", "ثمانيه",
                    "ثمان", "سبعه", "سبع", "سته", "ست", "خمسه", "خمس",
                    "اربعه", "اربع", "تلاته", "ثلاثه", "تلات", "ثلاث",
                    "تنتين", "ثنتين", "وحده", "واحده", "واحد"};
            int[] values = {12, 12, 11, 11, 10, 10, 9, 9, 8, 8, 8,
                    7, 7, 6, 6, 5, 5, 4, 4, 3, 3, 3, 3, 2, 2, 1, 1, 1};
            for (int i = 0; i < names.length; i++) {
                if (Pattern.compile("(?:^|\\s)" + Pattern.quote(names[i])
                        + "(?:\\s|$)").matcher(s).find()) {
                    hour = values[i];
                    break;
                }
            }
            if (hour < 0) {
                Matcher digit = Pattern.compile(
                        "(?:الساعه|ساعه)\\s*(\\d{1,2})").matcher(s);
                if (digit.find()) {
                    hour = Integer.parseInt(digit.group(1));
                } else {
                    Matcher bare = Pattern.compile(
                            "(?:^|\\s)(\\d{1,2})\\s+"
                                    + "(?:الصبح|صباحا|الظهر|العصر|"
                                    + "المغرب|المسا|المساء|بالليل|"
                                    + "ونص|وربع|الا)")
                            .matcher(s);
                    if (bare.find()) {
                        hour = Integer.parseInt(bare.group(1));
                    }
                }
            }
            if (hour >= 0) {
                if (has(s, "ونص", "ونصف")) minute = 30;
                else if (has(s, "وربع")) minute = 15;
                else if (has(s, "وتلت", "وثلث")) minute = 20;
                else if (has(s, "الا ربع")) {
                    hour = hour - 1;
                    minute = 45;
                } else if (has(s, "الا خمسه", "الا خمس")) {
                    hour = hour - 1;
                    minute = 55;
                } else if (has(s, "الا عشره", "الا عشر")) {
                    hour = hour - 1;
                    minute = 50;
                }
            }
        }
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) {
            return null;
        }
        boolean am = has(s, "الصبح", "صباحا", "صباحاً", "الفجر");
        boolean pm = has(s, "الظهر", "العصر", "المغرب", "المسا",
                "المساء", "بالليل", "ليلا", "ليلاً");
        if (hour <= 12) {
            if (pm && hour < 12) hour += 12;
            else if (am && hour == 12) hour = 0;
            else if (has(s, "بالليل") && hour == 12) hour = 0;
            if (hour < 0) hour += 12;
        }
        return new int[]{hour, minute};
    }

    static String timeAr(int hour, int minute) {
        int h12 = hour % 12;
        if (h12 == 0) h12 = 12;
        String period = hour < 5 ? "بالليل"
                : hour < 12 ? "الصبح"
                : hour < 15 ? "الظهر"
                : hour < 18 ? "العصر"
                : hour < 20 ? "المغرب" : "المسا";
        return String.format(Locale.US, "%d:%02d %s",
                h12, minute, period);
    }

    private static String arabicDigits(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '٠' && c <= '٩') out.append((char) ('0' + c - '٠'));
            else out.append(c);
        }
        return out.toString();
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    private static String extractNumber(String raw) {
        Matcher m = Pattern.compile("\\+?[0-9][0-9\\s-]{5,}[0-9]")
                .matcher(arabicDigits(raw));
        return m.find() ? PhoneTools.sanitizePhoneNumber(m.group()) : "";
    }

    // ------------------------------------------------------------------
    // Alarm (system clock app) + verification
    // ------------------------------------------------------------------

    static Result setAlarm(Context ctx, Parsed p) {
        if (p == null || !p.hasTime) {
            return new Result(false,
                    "أي ساعة بدك المنبه؟ قولّي مثلاً: ضبطي منبه 7 الصبح.");
        }
        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
        i.putExtra(AlarmClock.EXTRA_HOUR, p.hour);
        i.putExtra(AlarmClock.EXTRA_MINUTES, p.minute);
        i.putExtra(AlarmClock.EXTRA_MESSAGE,
                p.label.isEmpty() ? "منبه MZOU/7" : p.label);
        i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        if (i.resolveActivity(ctx.getPackageManager()) == null) {
            return new Result(false,
                    "ما لقيت تطبيق ساعة على هاتفك يضبط المنبه. "
                            + "افتح الساعة واضبطه يدوياً، أو قولّي "
                            + "«ذكريني» وبعملك تذكير من عندي.");
        }
        try {
            if (!(ctx instanceof android.app.Activity)) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            ctx.startActivity(i);
            return new Result(true,
                    "عم بضبط المنبه على " + timeAr(p.hour, p.minute)
                            + " وبتأكد منه.");
        } catch (Exception e) {
            return new Result(false,
                    "ما قدرت أضبط المنبه: " + e.getMessage()
                            + ". جرّب «ذكريني» كبديل.");
        }
    }

    /** True if the next system alarm matches this time (approx). */
    static boolean verifyNextAlarm(Context ctx, int hour, int minute) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(
                    Context.ALARM_SERVICE);
            if (am == null) return false;
            AlarmManager.AlarmClockInfo info = am.getNextAlarmClock();
            if (info == null) return false;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(info.getTriggerTime());
            return c.get(Calendar.HOUR_OF_DAY) == hour
                    && Math.abs(c.get(Calendar.MINUTE) - minute) <= 1;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Reminder (own AlarmManager + stored for reboot)
    // ------------------------------------------------------------------

    private static final String REM_PREFS = "mzou7_reminders";
    private static final String REM_KEY = "reminders_v14";

    static Result setReminder(Context ctx, Parsed p) {
        if (p == null || !p.hasTime) {
            return new Result(false,
                    "أيمتى أذكّرك؟ قولّي مثلاً: ذكريني بعد ساعة، "
                            + "أو ذكريني 7 المسا.");
        }
        long trigger = p.triggerAt > 0 ? p.triggerAt
                : nextOccurrence(p.hour, p.minute);
        String text = p.label.isEmpty() ? "تذكيرك وصل" : p.label;
        int id = (int) (trigger / 1000L) & 0x3fffffff;
        if (id == 0) id = 1409;
        boolean exact = scheduleReminder(ctx, id, trigger, text);
        storeReminder(ctx, id, trigger, text);
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(trigger);
        return new Result(true,
                "ضبطت التذكير على "
                        + timeAr(c.get(Calendar.HOUR_OF_DAY),
                                c.get(Calendar.MINUTE))
                        + (exact ? " بالضبط." : " تقريباً، لأن "
                                + "أندرويد ما سمح بالتنبيه الدقيق "
                                + "دون إذن خاص."));
    }

    private static long nextOccurrence(int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis()) {
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        return c.getTimeInMillis();
    }

    static boolean scheduleReminder(Context ctx, int id, long trigger,
                                    String text) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(
                    Context.ALARM_SERVICE);
            if (am == null) return false;
            Intent i = new Intent(ctx, ReminderReceiver.class);
            i.putExtra("reminder_id", id);
            i.putExtra("reminder_text", text);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, id, i,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            boolean canExact = Build.VERSION.SDK_INT < 31
                    || am.canScheduleExactAlarms();
            if (canExact) {
                am.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, trigger, pi);
                return true;
            }
            am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, trigger, pi);
            return false;
        } catch (SecurityException e) {
            try {
                AlarmManager am = (AlarmManager) ctx.getSystemService(
                        Context.ALARM_SERVICE);
                Intent i = new Intent(ctx, ReminderReceiver.class);
                i.putExtra("reminder_id", id);
                i.putExtra("reminder_text", text);
                PendingIntent pi = PendingIntent.getBroadcast(
                        ctx, id, i, PendingIntent.FLAG_UPDATE_CURRENT
                                | PendingIntent.FLAG_IMMUTABLE);
                if (am != null) {
                    am.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, trigger, pi);
                }
            } catch (Exception ignored) {
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static void storeReminder(Context ctx, int id, long trigger,
                                      String text) {
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(
                    REM_PREFS, Context.MODE_PRIVATE);
            String old = prefs.getString(REM_KEY, "");
            StringBuilder sb = new StringBuilder(
                    old == null ? "" : old);
            if (sb.length() > 0) sb.append('\n');
            sb.append(id).append('|').append(trigger).append('|')
                    .append(text.replace('\n', ' ').replace('|', ' '));
            prefs.edit().putString(REM_KEY, sb.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    static void removeStoredReminder(Context ctx, int id) {
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(
                    REM_PREFS, Context.MODE_PRIVATE);
            String old = prefs.getString(REM_KEY, "");
            StringBuilder sb = new StringBuilder();
            if (old != null) {
                for (String line : old.split("\n")) {
                    if (line.startsWith(id + "|")) continue;
                    if (line.trim().isEmpty()) continue;
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(line);
                }
            }
            prefs.edit().putString(REM_KEY, sb.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** After reboot: re-schedule future reminders, drop past ones. */
    static void rescheduleStored(Context ctx) {
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(
                    REM_PREFS, Context.MODE_PRIVATE);
            String old = prefs.getString(REM_KEY, "");
            if (old == null || old.trim().isEmpty()) return;
            StringBuilder keep = new StringBuilder();
            long now = System.currentTimeMillis();
            for (String line : old.split("\n")) {
                String[] parts = line.split("\\|", 3);
                if (parts.length < 3) continue;
                try {
                    int id = Integer.parseInt(parts[0]);
                    long trigger = Long.parseLong(parts[1]);
                    if (trigger > now) {
                        scheduleReminder(ctx, id, trigger, parts[2]);
                        if (keep.length() > 0) keep.append('\n');
                        keep.append(line);
                    }
                } catch (Exception ignored) {
                }
            }
            prefs.edit().putString(REM_KEY, keep.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Contacts + calling
    // ------------------------------------------------------------------

    static boolean hasContactsPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasCallPermission(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.CALL_PHONE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Best contact matches by normalized name; empty if none. */
    static List<Contact> findContacts(Context ctx, String spoken) {
        List<Contact> out = new ArrayList<Contact>();
        if (spoken == null || spoken.trim().isEmpty()
                || !hasContactsPermission(ctx)) {
            return out;
        }
        String wanted = CommandParser.normalize(spoken);
        Cursor cursor = null;
        try {
            cursor = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{
                            ContactsContract.CommonDataKinds.Phone
                                    .DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone
                                    .NUMBER},
                    null, null, null);
            if (cursor == null) return out;
            int nameIdx = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
            int numIdx = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NUMBER);
            List<Contact> exact = new ArrayList<Contact>();
            List<Contact> partial = new ArrayList<Contact>();
            java.util.Set<String> seen =
                    new java.util.HashSet<String>();
            while (cursor.moveToNext()) {
                String name = nameIdx >= 0
                        ? cursor.getString(nameIdx) : "";
                String number = numIdx >= 0
                        ? cursor.getString(numIdx) : "";
                if (name == null || number == null
                        || number.trim().isEmpty()) continue;
                String norm = CommandParser.normalize(name);
                boolean isExact = norm.equals(wanted);
                boolean isPartial = norm.contains(wanted)
                        || wanted.contains(norm);
                if (!isExact && !isPartial) continue;
                String key = norm + "|" + PhoneTools
                        .sanitizePhoneNumber(number);
                if (!seen.add(key)) continue;
                Contact c = new Contact();
                c.name = name.trim();
                c.number = number.trim();
                (isExact ? exact : partial).add(c);
                if (exact.size() + partial.size() >= 8) break;
            }
            out.addAll(exact);
            out.addAll(partial);
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        return out;
    }

    /**
     * Places the call directly when CALL_PHONE is granted;
     * otherwise opens the dialer filled in (user presses call)
     * and says so honestly.
     */
    static Result placeCall(Context ctx, String name, String number) {
        String n = PhoneTools.sanitizePhoneNumber(number);
        if (n.length() < 3) {
            return new Result(false,
                    "رقم " + name + " مش واضح عندي، فما اتصلت.");
        }
        if (hasCallPermission(ctx)) {
            try {
                Intent i = new Intent(Intent.ACTION_CALL,
                        Uri.parse("tel:" + n));
                if (!(ctx instanceof android.app.Activity)) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                ctx.startActivity(i);
                return new Result(true,
                        "بلّشت الاتصال بـ" + name + ".");
            } catch (Exception e) {
                return new Result(false,
                        "ما قدرت أبدأ الاتصال بـ" + name + ": "
                                + e.getMessage());
            }
        }
        PhoneTools.ActionResult draft =
                PhoneTools.openDialDraft(ctx, n);
        return new Result(draft.ok, true,
                "جهّزت رقم " + name + " بشاشة الاتصال. إذن الاتصال "
                        + "المباشر مش مفعّل، فاضغط زر الاتصال بنفسك "
                        + "هالمرة، وفعّل الإذن من التطبيق إذا بدك "
                        + "أتصل مباشرة بعدين.");
    }
}

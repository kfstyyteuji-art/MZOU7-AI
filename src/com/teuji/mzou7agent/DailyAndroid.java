package com.teuji.mzou7agent;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * v22 daily execution on the phone: clock/date from the device,
 * GPS location with permission, live weather/prices from free
 * no-key sources (always with source + time, honest on failure),
 * battery/storage/network, torch/camera/wifi/bluetooth/DND
 * within what Android allows, alarm/timer/reminder, notes/todos,
 * watchlist/price alerts/paper portfolio stored locally, and a
 * local backup export. Nothing is faked: a failed fetch says so.
 */
final class DailyAndroid {

    private DailyAndroid() {}

    interface Callback {
        void onReply(String text, boolean error);
    }

    private static final String PREFS = "mzou7_daily";
    static final int REQ_LOCATION = 4201;
    private static Callback pendingLocation;
    private static boolean torchOn = false;

    /** Returns true when the ask was a daily command. */
    static boolean handle(final Context ctx, final Activity act,
                          String raw, final Callback inCb) {
        final DailyAssistant.Parsed p = DailyAssistant.parse(raw);
        // v28: gentle correction prefix («قصدك الساعة؟ …»),
        // answered from the phone itself, no app opened.
        final Callback cb = new Callback() {
            @Override public void onReply(String text,
                                          boolean error) {
                inCb.onReply(error || p.note.isEmpty()
                        ? text : p.note + text, error);
            }
        };
        if (p.kind == DailyAssistant.Kind.NONE) return false;
        switch (p.kind) {
            case TIME:
                cb.onReply(DailyAssistant.timeAr(
                        Calendar.getInstance()), false);
                return true;
            case DATE:
                cb.onReply(DailyAssistant.dateAr(
                        Calendar.getInstance()), false);
                return true;
            case CAPABILITIES:
                cb.onReply(DailyAssistant.capabilitiesAr(), false);
                return true;
            case BATTERY:
                cb.onReply(batteryAr(ctx), false);
                return true;
            case STORAGE:
                cb.onReply(storageAr(), false);
                return true;
            case NETWORK:
                cb.onReply(networkAr(ctx), false);
                return true;
            case CALCULATOR:
                try {
                    double v = DailyAssistant.evalMath(p.arg);
                    cb.onReply(p.arg + " = "
                            + DailyAssistant.fmtNum(v), false);
                } catch (Exception e) {
                    cb.onReply("ما قدرت أحسب «" + p.arg
                            + "». اكتبها مثل: احسب 15*4+3", true);
                }
                return true;
            case UNIT_CONVERT: {
                double v = DailyAssistant.convertUnit(
                        p.amount, p.from, p.to);
                if (Double.isNaN(v)) {
                    cb.onReply("هالتحويل ما بدعمه لسا ("
                            + p.from + " ← " + p.to + ").", true);
                } else {
                    cb.onReply(DailyAssistant.fmtNum(p.amount)
                            + " " + DailyAssistant.unitNameAr(p.from)
                            + " = " + DailyAssistant.fmtNum(v)
                            + " " + DailyAssistant.unitNameAr(p.to)
                            + ".", false);
                }
                return true;
            }
            case FLASHLIGHT:
                cb.onReply(torch(ctx, "on".equals(p.arg)), false);
                return true;
            case CAMERA:
                cb.onReply(openIntent(ctx, act,
                        new Intent(MediaStore.ACTION_IMAGE_CAPTURE),
                        "فتحت الكاميرا."), false);
                return true;
            case WIFI:
                cb.onReply(openIntent(ctx, act,
                        new Intent(Settings.ACTION_WIFI_SETTINGS),
                        "فتحت إعدادات الواي فاي؛ أندرويد بيخلي "
                                + "التشغيل/الإطفاء بضغطتك هناك."),
                        false);
                return true;
            case BLUETOOTH:
                cb.onReply(openIntent(ctx, act,
                        new Intent(
                                Settings.ACTION_BLUETOOTH_SETTINGS),
                        "فتحت إعدادات البلوتوث؛ التشغيل/الإطفاء "
                                + "بضغطتك هناك."), false);
                return true;
            case DND: {
                NotificationManager nm = (NotificationManager)
                        ctx.getSystemService(
                                Context.NOTIFICATION_SERVICE);
                if (nm != null
                        && nm.isNotificationPolicyAccessGranted()) {
                    nm.setInterruptionFilter(NotificationManager
                            .INTERRUPTION_FILTER_PRIORITY);
                    cb.onReply("فعّلت عدم الإزعاج (أولويات بس). "
                            + "قولّي «طفي عدم الإزعاج» أو من "
                            + "إعدادات الهاتف لإيقافه.", false);
                } else {
                    cb.onReply(openIntent(ctx, act, new Intent(
                            Settings
                            .ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                            "عدم الإزعاج بيحتاج إذن خاص مرة "
                                    + "وحدة: فعّل MZOU/7 AI من "
                                    + "الشاشة اللي فتحتها، وبعدها "
                                    + "بشغّله بأمرك."), false);
                }
                return true;
            }
            case ALARM: {
                if (p.hour < 0) {
                    cb.onReply("أي ساعة أضبط المنبه؟ قول مثلاً: "
                            + "«منبه الساعة 7 ونص».", false);
                    return true;
                }
                Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
                i.putExtra(AlarmClock.EXTRA_HOUR, p.hour);
                i.putExtra(AlarmClock.EXTRA_MINUTES, p.minute);
                i.putExtra(AlarmClock.EXTRA_MESSAGE, "MZOU/7 AI");
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                cb.onReply(openIntent(ctx, act, i,
                        "طلبت من تطبيق الساعة منبه "
                                + p.hour + ":"
                                + String.format(Locale.US, "%02d",
                                        p.minute)
                                + "؛ أكّده بضغطة إذا ظهرت شاشته."),
                        false);
                return true;
            }
            case TIMER: {
                if (p.minutes <= 0) {
                    cb.onReply("كم دقيقة المؤقت؟ قول مثلاً: "
                            + "«مؤقت 10 دقائق».", false);
                    return true;
                }
                Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
                i.putExtra(AlarmClock.EXTRA_LENGTH,
                        p.minutes * 60);
                i.putExtra(AlarmClock.EXTRA_MESSAGE, "MZOU/7 AI");
                i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
                cb.onReply(openIntent(ctx, act, i,
                        "طلبت مؤقت " + p.minutes
                                + " دقيقة من تطبيق الساعة."),
                        false);
                return true;
            }
            case REMINDER:
                cb.onReply(reminder(ctx, p), false);
                return true;
            case NOTE_ADD:
                cb.onReply(addLine(ctx, "notes", p.arg,
                        "سجّلت الملاحظة"), false);
                return true;
            case NOTE_LIST:
                cb.onReply(listLines(ctx, "notes",
                        "ملاحظاتك", "ما عندك ملاحظات لسا. "
                                + "قول: «سجل ملاحظة …»"), false);
                return true;
            case TODO_ADD:
                cb.onReply(addLine(ctx, "todos", p.arg,
                        "ضفت المهمة"), false);
                return true;
            case TODO_LIST:
                cb.onReply(listLines(ctx, "todos",
                        "مهامك", "قائمة مهامك فاضية. قول: "
                                + "«ضيف مهمة …»"), false);
                return true;
            case TODO_DONE:
                cb.onReply(doneTodo(ctx, p.arg), false);
                return true;
            case WATCH_ADD:
                cb.onReply(addLine(ctx, "watch", p.arg,
                        "ضفتها لقائمة المراقبة"), false);
                return true;
            case WATCH_LIST:
                cb.onReply(listLines(ctx, "watch",
                        "قائمة مراقبتك", "قائمة المراقبة فاضية. "
                                + "قول: «راقب سهم …»")
                        + "\nقول «أسعار السوق» لأسعار حية.",
                        false);
                return true;
            case ALERT_ADD:
                cb.onReply(addLine(ctx, "alerts", p.arg,
                        "سجّلت تنبيه السعر؛ بفحصه مع كل طلب "
                                + "أسعار وبنبهك إذا وصل"), false);
                return true;
            case PAPER_BUY:
            case PAPER_SELL:
                cb.onReply(addLine(ctx, "paper",
                        (p.kind == DailyAssistant.Kind.PAPER_BUY
                                ? "شراء وهمي: " : "بيع وهمي: ")
                                + p.arg,
                        "سجّلت الصفقة الوهمية (بلا مال حقيقي)"),
                        false);
                return true;
            case PAPER_LIST:
                cb.onReply(listLines(ctx, "paper",
                        "محفظتك الوهمية", "ما عندك صفقات وهمية "
                                + "لسا. قول: «اشتري وهمي سهم …»")
                        + "\n" + DailyAssistant.riskAr(), false);
                return true;
            case BACKUP_EXPORT:
                cb.onReply(exportBackup(ctx, act), false);
                return true;
            case LOCATION:
                location(ctx, act, cb);
                return true;
            case WEATHER:
            case PRICES:
            case CRYPTO:
            case GOLD:
            case STOCK:
            case CURRENCY_CONVERT:
            case TRADE_ANALYSIS:
                new Thread(new Runnable() {
                    @Override public void run() {
                        String out;
                        boolean err = false;
                        try {
                            out = liveAnswer(ctx, p);
                        } catch (Exception e) {
                            out = "ما قدرت أوصل لمصدر الأسعار/"
                                    + "الطقس هلا (إنترنت أو مصدر "
                                    + "واقف). جرّب بعد شوي؛ ما رح "
                                    + "أخترع رقم.";
                            err = true;
                        }
                        final String text = out;
                        final boolean isErr = err;
                        if (act != null) {
                            act.runOnUiThread(new Runnable() {
                                @Override public void run() {
                                    cb.onReply(text, isErr);
                                }
                            });
                        } else {
                            cb.onReply(text, isErr);
                        }
                    }
                }, "mzou7-daily-live").start();
                return true;
            default:
                return false;
        }
    }

    // ------------------------------------------------ device facts

    private static String batteryAr(Context ctx) {
        Intent i = ctx.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return "ما قدرت أقرأ البطارية هلا.";
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int pct = scale > 0 ? Math.round(level * 100f / scale) : -1;
        boolean charging = status
                == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        return "بطارية هاتفك " + pct + "%"
                + (charging ? " وعم تشحن هلا." : " ومو عم تشحن.");
    }

    private static String storageAr() {
        try {
            StatFs fs = new StatFs(Environment
                    .getDataDirectory().getPath());
            long free = fs.getAvailableBytes();
            long total = fs.getTotalBytes();
            return "مساحة هاتفك: فاضي "
                    + PhoneTools.formatBytes(free) + " من أصل "
                    + PhoneTools.formatBytes(total) + ".";
        } catch (Exception e) {
            return "ما قدرت أقرأ المساحة هلا.";
        }
    }

    private static String networkAr(Context ctx) {
        ConnectivityManager cm = (ConnectivityManager)
                ctx.getSystemService(
                        Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm == null ? null
                : cm.getActiveNetworkInfo();
        if (ni == null || !ni.isConnected()) {
            return "الشبكة: ما في اتصال إنترنت شغال هلا.";
        }
        return "الشبكة شغالة: " + ni.getTypeName()
                + (ni.getSubtypeName() == null
                        || ni.getSubtypeName().isEmpty() ? ""
                        : " (" + ni.getSubtypeName() + ")")
                + ".";
    }

    private static String torch(Context ctx, boolean on) {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(
                    Context.CAMERA_SERVICE);
            String id = null;
            for (String cid : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(cid)
                        .get(android.hardware.camera2
                                .CameraCharacteristics
                                .FLASH_INFO_AVAILABLE);
                if (flash != null && flash) { id = cid; break; }
            }
            if (id == null) return "هاتفك ما فيه فلاش متاح.";
            cm.setTorchMode(id, on);
            torchOn = on;
            return on ? "شغّلت المصباح. قول «طفي المصباح» "
                    + "لإطفائه." : "طفيت المصباح.";
        } catch (Exception e) {
            return "ما قدرت أتحكم بالمصباح: " + e.getMessage();
        }
    }

    private static String openIntent(Context ctx, Activity act,
                                     Intent i, String okAr) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (act != null) act.startActivity(i);
            else ctx.startActivity(i);
            return okAr;
        } catch (Exception e) {
            return "ما قدرت أفتحها على هالهاتف: "
                    + e.getMessage();
        }
    }

    private static String reminder(Context ctx,
                                   DailyAssistant.Parsed p) {
        long when = -1;
        Calendar cal = Calendar.getInstance();
        if (p.minutes > 0) {
            when = System.currentTimeMillis()
                    + p.minutes * 60000L;
        } else if (p.hour >= 0) {
            cal.set(Calendar.HOUR_OF_DAY, p.hour);
            cal.set(Calendar.MINUTE, p.minute);
            cal.set(Calendar.SECOND, 0);
            if (cal.getTimeInMillis()
                    <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
            when = cal.getTimeInMillis();
        }
        if (when < 0) {
            return "إيمتى أذكّرك؟ قول مثلاً: «ذكرني بعد 20 "
                    + "دقيقة أشرب مي» أو «ذكرني الساعة 7».";
        }
        int id = (int) (when / 1000 % 100000);
        Intent i = new Intent(ctx, ReminderReceiver.class);
        i.putExtra("reminder_id", id);
        i.putExtra("reminder_text", p.arg);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, id, i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        AlarmManager am = (AlarmManager) ctx.getSystemService(
                Context.ALARM_SERVICE);
        try {
            if (am != null) {
                am.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, when, pi);
            }
        } catch (Exception e) {
            return "ما قدرت أضبط التذكير: " + e.getMessage();
        }
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(when);
        return "تمام، رح أذكّرك: «" + p.arg + "» — "
                + DailyAssistant.timeAr(at);
    }

    // ------------------------------------------------ local lists

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS,
                Context.MODE_PRIVATE);
    }

    private static List<String> lines(Context ctx, String key) {
        String raw = prefs(ctx).getString(key, "");
        List<String> out = new ArrayList<String>();
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split("\n")) {
                if (!s.trim().isEmpty()) out.add(s);
            }
        }
        return out;
    }

    private static void saveLines(Context ctx, String key,
                                  List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(s.replace('\n', ' '));
        }
        prefs(ctx).edit().putString(key, sb.toString()).apply();
    }

    private static String addLine(Context ctx, String key,
                                  String text, String okPrefix) {
        if (text == null || text.trim().isEmpty()) {
            return "شو أكتب بالضبط؟ قولها بعد الأمر.";
        }
        List<String> list = lines(ctx, key);
        list.add(0, text.trim());
        while (list.size() > 100) list.remove(list.size() - 1);
        saveLines(ctx, key, list);
        return okPrefix + ": «" + text.trim() + "».";
    }

    private static String listLines(Context ctx, String key,
                                    String title, String emptyAr) {
        List<String> list = lines(ctx, key);
        if (list.isEmpty()) return emptyAr;
        StringBuilder sb = new StringBuilder(title + ":\n");
        for (int i = 0; i < list.size(); i++) {
            sb.append(i + 1).append(". ")
                    .append(list.get(i)).append('\n');
        }
        return sb.toString().trim();
    }

    private static String doneTodo(Context ctx, String arg) {
        List<String> list = lines(ctx, "todos");
        if (list.isEmpty()) return "قائمة مهامك فاضية أصلاً.";
        double n = DailyAssistant.firstNumber(arg);
        int idx = Double.isNaN(n) ? 0 : (int) n - 1;
        if (idx < 0 || idx >= list.size()) idx = 0;
        String done = list.remove(idx);
        saveLines(ctx, "todos", list);
        return "برافو، علّمتها منجزة وشلتها: «" + done + "».";
    }

    private static String exportBackup(Context ctx, Activity act) {
        StringBuilder sb = new StringBuilder(
                "نسخة MZOU/7 AI الاحتياطية — "
                        + DailyAssistant.dateAr(
                                Calendar.getInstance()) + "\n\n");
        SharedPreferences chat = ctx.getSharedPreferences(
                "mzou7_chat", Context.MODE_PRIVATE);
        ChatHistoryLogic.Conversation cur = ChatHistoryLogic
                .decode(chat.getString("current", ""));
        List<ChatHistoryLogic.Conversation> arch =
                ChatHistoryLogic.decodeArchive(
                        chat.getString("archive", ""));
        sb.append("المحادثة الحالية (").append(cur.texts.size())
                .append(" رسالة):\n");
        for (String t : cur.texts) sb.append(t).append('\n');
        sb.append("\nمحادثات محفوظة: ").append(arch.size())
                .append('\n');
        for (ChatHistoryLogic.Conversation c : arch) {
            sb.append("— ").append(c.titleAr()).append('\n');
            for (String t : c.texts) sb.append(t).append('\n');
        }
        sb.append('\n').append(listLines(ctx, "notes",
                "ملاحظاتي", "لا ملاحظات"));
        sb.append('\n').append(listLines(ctx, "todos",
                "مهامي", "لا مهام"));
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_SUBJECT,
                "MZOU/7 AI backup");
        share.putExtra(Intent.EXTRA_TEXT, sb.toString());
        try {
            Intent chooser = Intent.createChooser(share,
                    "احفظ/شارك النسخة الاحتياطية");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (act != null) act.startActivity(chooser);
            else ctx.startActivity(chooser);
            return "جهّزت نسخة احتياطية من محادثاتك وملاحظاتك "
                    + "ومهامك وفتحت المشاركة؛ اختر وين تحفظها "
                    + "(ملفات/درايف/واتساب…).";
        } catch (Exception e) {
            return "جهّزت النسخة بس ما قدرت أفتح المشاركة: "
                    + e.getMessage();
        }
    }

    // ------------------------------------------------ location

    private static void location(final Context ctx,
                                 final Activity act,
                                 final Callback cb) {
        boolean granted = ctx.checkSelfPermission(
                Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || ctx.checkSelfPermission(
                        Manifest.permission.ACCESS_COARSE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            if (act != null) {
                pendingLocation = cb;
                act.requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION},
                        REQ_LOCATION);
                cb.onReply("بدي إذن الموقع مرة وحدة عشان أعرف "
                        + "وينك؛ وافق على الطلب وبعدها قول "
                        + "«وين موقعي» مرة ثانية.", false);
            } else {
                cb.onReply("إذن الموقع مو مفعّل. فعّله من "
                        + "إعدادات التطبيق ← الأذونات ← الموقع، "
                        + "وبعدها اسألني وين موقعك.", false);
            }
            return;
        }
        final LocationManager lm = (LocationManager)
                ctx.getSystemService(Context.LOCATION_SERVICE);
        Location best = null;
        try {
            for (String provider : lm.getProviders(true)) {
                Location l = lm.getLastKnownLocation(provider);
                if (l != null && (best == null
                        || l.getTime() > best.getTime())) {
                    best = l;
                }
            }
        } catch (Exception ignored) {}
        if (best != null && System.currentTimeMillis()
                - best.getTime() < 10 * 60000L) {
            cb.onReply(describeLocation(ctx, best), false);
            return;
        }
        cb.onReply("عم حدد موقعك من GPS… لحظة.", false);
        try {
            lm.requestSingleUpdate(
                    LocationManager.GPS_PROVIDER,
                    new LocationListener() {
                        @Override public void onLocationChanged(
                                Location l) {
                            cb.onReply(describeLocation(ctx, l),
                                    false);
                        }
                        @Override public void onStatusChanged(
                                String p, int s, Bundle e) {}
                        @Override public void onProviderEnabled(
                                String p) {}
                        @Override public void onProviderDisabled(
                                String p) {
                            cb.onReply("GPS مطفي. شغّل الموقع "
                                    + "من إعدادات الهاتف "
                                    + "واسألني مرة ثانية.", true);
                        }
                    }, null);
        } catch (Exception e) {
            if (best != null) {
                cb.onReply(describeLocation(ctx, best)
                        + " (آخر موقع معروف).", false);
            } else {
                cb.onReply("ما قدرت أحدد موقعك: "
                        + e.getMessage(), true);
            }
        }
    }

    private static String describeLocation(Context ctx,
                                           Location l) {
        String place = "";
        try {
            Geocoder g = new Geocoder(ctx, new Locale("ar"));
            List<Address> list = g.getFromLocation(
                    l.getLatitude(), l.getLongitude(), 1);
            if (list != null && !list.isEmpty()) {
                Address a = list.get(0);
                StringBuilder sb = new StringBuilder();
                if (a.getLocality() != null) {
                    sb.append(a.getLocality());
                }
                if (a.getSubAdminArea() != null
                        && !a.getSubAdminArea()
                                .equals(a.getLocality())) {
                    if (sb.length() > 0) sb.append("، ");
                    sb.append(a.getSubAdminArea());
                }
                if (a.getCountryName() != null) {
                    if (sb.length() > 0) sb.append("، ");
                    sb.append(a.getCountryName());
                }
                place = sb.toString();
            }
        } catch (Exception ignored) {}
        return "موقعك هلا: "
                + (place.isEmpty() ? "" : place + " — ")
                + String.format(Locale.US, "%.5f, %.5f",
                        l.getLatitude(), l.getLongitude())
                + " (دقة ±" + Math.round(l.getAccuracy())
                + "م).";
    }

    // ------------------------------------------------ live data

    private static String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection)
                new URL(url).openConnection();
        c.setConnectTimeout(9000);
        c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent", "MZOU7-AI/22");
        BufferedReader r = new BufferedReader(
                new InputStreamReader(c.getInputStream(),
                        "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    private static double jsonNum(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + key
                        + "\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)")
                .matcher(json);
        return m.find() ? Double.parseDouble(m.group(1))
                : Double.NaN;
    }

    private static String stampAr() {
        Calendar cal = Calendar.getInstance();
        return DailyAssistant.timeAr(cal);
    }

    /** v24: fire a real notification when a stored price
     *  alert is hit during a live price check. */
    private static void checkPriceAlerts(Context ctx,
            String keyword, double price) {
        if (ctx == null || Double.isNaN(price)) return;
        for (String line : lines(ctx, "alerts")) {
            String low = line.toLowerCase(Locale.US);
            if (!low.contains(keyword.toLowerCase(Locale.US))
                    && !line.contains(keyword)) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("[0-9]+(?:\\.[0-9]+)?")
                    .matcher(line.replace(",", ""));
            double target = Double.NaN;
            while (m.find()) {
                target = Double.parseDouble(m.group());
            }
            boolean above = !(line.contains("تحت")
                    || line.contains("ينزل")
                    || low.contains("below"));
            if (DailyAssistant.alertHit(price, target, above)) {
                AppNotify.notify(ctx, AppNotify.PRICE,
                        "تنبيه سعر: " + keyword,
                        line + " — السعر هلا "
                                + DailyAssistant.fmtNum(price),
                        "chat");
            }
        }
    }

    private static String liveAnswer(Context ctx,
                                     DailyAssistant.Parsed p)
            throws Exception {
        switch (p.kind) {
            case WEATHER: return weather(p.arg);
            case CURRENCY_CONVERT: {
                String json = httpGet(
                        "https://open.er-api.com/v6/latest/"
                                + p.from);
                double rate = jsonNum(json, p.to);
                if (Double.isNaN(rate)) {
                    return "ما لقيت سعر صرف " + p.from
                            + "←" + p.to + " هلا.";
                }
                return DailyAssistant.fmtNum(p.amount) + " "
                        + p.from + " = "
                        + DailyAssistant.fmtNum(p.amount * rate)
                        + " " + p.to + " (سعر الصرف "
                        + DailyAssistant.fmtNum(rate)
                        + "). المصدر: أسعار صرف مفتوحة، "
                        + stampAr();
            }
            case PRICES: {
                String json = httpGet(
                        "https://open.er-api.com/v6/latest/USD");
                return "أسعار العملات مقابل الدولار هلا:\n"
                        + "• دينار أردني: "
                        + DailyAssistant.fmtNum(jsonNum(json, "JOD"))
                        + "\n• يورو: "
                        + DailyAssistant.fmtNum(jsonNum(json, "EUR"))
                        + "\n• ريال سعودي: "
                        + DailyAssistant.fmtNum(jsonNum(json, "SAR"))
                        + "\n• درهم إماراتي: "
                        + DailyAssistant.fmtNum(jsonNum(json, "AED"))
                        + "\n• جنيه مصري: "
                        + DailyAssistant.fmtNum(jsonNum(json, "EGP"))
                        + "\nالمصدر: أسعار صرف مفتوحة، "
                        + stampAr();
            }
            case CRYPTO: {
                String json = httpGet("https://api.coingecko.com"
                        + "/api/v3/simple/price?ids=bitcoin,"
                        + "ethereum,solana&vs_currencies=usd"
                        + "&include_24hr_change=true");
                return "أسعار الكريبتو هلا:\n"
                        + "• بيتكوين: $"
                        + DailyAssistant.fmtNum(
                                jsonNum(json, "usd"))
                        + "\nالمصدر: CoinGecko، " + stampAr()
                        + "\n" + DailyAssistant.riskAr();
            }
            case GOLD: {
                String csv = httpGet("https://stooq.com/q/l/?s="
                        + "xauusd&f=sd2t2ohlcv&h&e=csv");
                double ounce = stooqClose(csv);
                if (Double.isNaN(ounce)) {
                    return "ما قدرت أجيب سعر الذهب هلا.";
                }
                double gram24 = ounce / 31.1034768;
                checkPriceAlerts(ctx, "ذهب", ounce);
                checkPriceAlerts(ctx, "gold", ounce);
                return "سعر الذهب هلا: الأونصة $"
                        + DailyAssistant.fmtNum(ounce)
                        + "، وغرام عيار 24 تقريباً $"
                        + DailyAssistant.fmtNum(gram24)
                        + " (قبل مصنعية المحلات). المصدر: "
                        + "Stooq، " + stampAr();
            }
            case STOCK:
            case TRADE_ANALYSIS: {
                String symbol = tickerOf(p.arg);
                String csv = httpGet("https://stooq.com/q/l/?s="
                        + symbol + "&f=sd2t2ohlcv&h&e=csv");
                double close = stooqClose(csv);
                String head = symbol.equals("^spx")
                        ? "مؤشر S&P 500" : symbol.toUpperCase(
                                Locale.US);
                if (Double.isNaN(close)) {
                    return "ما لقيت سعر «" + head
                            + "» هلا. جرّب رمز السهم بالإنجليزي "
                            + "مثل: سعر سهم AAPL.";
                }
                checkPriceAlerts(ctx, head, close);
                checkPriceAlerts(ctx, symbol, close);
                String out = head + " هلا: "
                        + DailyAssistant.fmtNum(close)
                        + ". المصدر: Stooq، " + stampAr();
                if (p.kind
                        == DailyAssistant.Kind.TRADE_ANALYSIS) {
                    out += "\nتحليل سريع: السعر لحاله ما بيكفي "
                            + "لقرار؛ شوف اتجاه آخر أسابيع، "
                            + "أخبار الشركة/السوق، وحجم "
                            + "التداول، وحدد وقف خسارة قبل أي "
                            + "دخول. إذا بدك تحليل أعمق قولّي "
                            + "الرمز والمدة (يومي/أسبوعي).\n"
                            + DailyAssistant.riskAr();
                }
                return out;
            }
            default:
                return "ما عندي جواب حي لهالطلب هلا.";
        }
    }

    private static String tickerOf(String arg) {
        if (arg != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\\b[A-Za-z]{1,5}(?:\\.[A-Za-z]{1,3})?\\b")
                    .matcher(arg);
            while (m.find()) {
                String s = m.group().toLowerCase(Locale.US);
                if (!s.equals("usd") && s.length() >= 2) {
                    return s.contains(".") ? s : s + ".us";
                }
            }
        }
        return "^spx";
    }

    private static double stooqClose(String csv) {
        if (csv == null) return Double.NaN;
        String[] lines = csv.trim().split("\n");
        if (lines.length < 2) return Double.NaN;
        String[] cols = lines[1].split(",");
        // Symbol,Date,Time,Open,High,Low,Close,Volume
        if (cols.length < 7) return Double.NaN;
        try {
            return Double.parseDouble(cols[6]);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private static String weather(String place) throws Exception {
        double lat = 31.95, lon = 35.93; // Amman default
        String name = "عمّان";
        if (place != null && !place.trim().isEmpty()) {
            String q = URLEncoder.encode(place.trim(), "UTF-8");
            String geo = httpGet("https://geocoding-api."
                    + "open-meteo.com/v1/search?name=" + q
                    + "&count=1&language=ar");
            double la = jsonNum(geo, "latitude");
            double lo = jsonNum(geo, "longitude");
            if (!Double.isNaN(la) && !Double.isNaN(lo)) {
                lat = la;
                lon = lo;
                name = place.trim();
            }
        }
        String json = httpGet("https://api.open-meteo.com/v1/"
                + "forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,relative_humidity_2m,"
                + "weather_code,wind_speed_10m"
                + "&daily=temperature_2m_max,temperature_2m_min"
                + "&timezone=auto&forecast_days=1");
        double temp = jsonNum(json, "temperature_2m");
        double hum = jsonNum(json, "relative_humidity_2m");
        double wind = jsonNum(json, "wind_speed_10m");
        return "طقس " + name + " هلا: "
                + DailyAssistant.fmtNum(temp)
                + "°، رطوبة " + DailyAssistant.fmtNum(hum)
                + "%، رياح " + DailyAssistant.fmtNum(wind)
                + " كم/س. المصدر: Open-Meteo، " + stampAr();
    }
}

package com.teuji.mzou7agent;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import java.io.File;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * v27 content execution on the phone: live algorithm advice
 * (seed knowledge + web refresh saved to learning memory),
 * content ideas, daily routine with reminders, content
 * calendar, and scheduled fetch+publish — licensed or own
 * content only, prepared for the target platform's
 * dimensions, confirmed before the first publish, then
 * handed to the linked app at the chosen time with an
 * honest success/failure report. Other people's protected
 * posts are never re-uploaded.
 */
final class ContentAndroid {

    private ContentAndroid() {}

    interface Callback {
        void onReply(String text, boolean error);
    }

    private static final String PREFS = "mzou7_content";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Returns true when the ask was a content command. */
    static boolean handle(final Context ctx, Activity act,
                          final String raw, final Callback cb) {
        if (raw == null) return false;

        // Confirm a pending first publish.
        if (ContentBrain.isConfirmPublish(raw)
                && prefs(ctx).contains("pending_plan")) {
            confirmPending(ctx, cb);
            return true;
        }

        if (ContentBrain.isPublishCommand(raw)) {
            ContentBrain.Plan plan = ContentBrain.parsePublish(raw);
            if (plan != null) {
                startPublishPlan(ctx, plan, cb);
                return true;
            }
        }

        if (ContentBrain.isAlgoQuery(raw)) {
            algoAdvice(ctx, raw, cb);
            return true;
        }

        if (ContentBrain.isCalendarQuery(raw)) {
            cb.onReply(calendarAr(ctx), false);
            return true;
        }

        if (ContentBrain.isRoutineQuery(raw)) {
            String platform = ContentBrain.detectPlatform(raw);
            if (platform.isEmpty()) {
                platform = ContentBrain.INSTAGRAM;
            }
            int perDay = raw.contains("3") || raw.contains("ثلاث")
                    ? 3 : raw.contains("2")
                    || raw.contains("مرتين") ? 2 : 1;
            saveRoutine(ctx, platform, perDay);
            cb.onReply(ContentBrain.routineAr(platform, perDay),
                    false);
            return true;
        }

        if (ContentBrain.isIdeasQuery(raw)) {
            String platform = ContentBrain.detectPlatform(raw);
            String niche = nicheOf(raw);
            int seed = Calendar.getInstance()
                    .get(Calendar.DAY_OF_YEAR);
            String learned = "";
            try {
                learned = LearningStore.lessonsFor(ctx,
                        "محتوى " + niche, "");
            } catch (Exception ignored) {
            }
            String ideas = ContentBrain.ideasAr(niche, platform,
                    seed);
            if (!learned.isEmpty()) {
                ideas += "\nومن ذاكرة تعلّمي:\n" + learned;
            }
            cb.onReply(ideas, false);
            return true;
        }
        return false;
    }

    private static String nicheOf(String raw) {
        String t = CommandParser.normalize(raw);
        String[] marks = {"عن ", "بمجال ", "لمحتوى "};
        for (String mark : marks) {
            int i = t.indexOf(CommandParser.normalize(mark));
            if (i >= 0) {
                String rest = raw.substring(
                        Math.min(raw.length(), i + mark.length()))
                        .trim();
                if (!rest.isEmpty() && rest.length() <= 40) {
                    return rest;
                }
            }
        }
        return "";
    }

    // ------------------------------------------------ algo advice

    private static void algoAdvice(final Context ctx,
                                   final String raw,
                                   final Callback cb) {
        String platform = ContentBrain.detectPlatform(raw);
        if (platform.isEmpty()) platform = ContentBrain.INSTAGRAM;
        final String p = platform;
        final String seed = ContentBrain.algoAdviceAr(p,
                nicheOf(raw));
        new Thread(new Runnable() {
            @Override public void run() {
                String live = "";
                try {
                    List<WebTools.Result> results = WebTools.search(
                            ContentBrain.algoSearchQuery(p), 4);
                    if (!results.isEmpty()) {
                        StringBuilder src = new StringBuilder();
                        for (WebTools.Result r : results) {
                            src.append("- ").append(r.title)
                                    .append(": ").append(r.snippet)
                                    .append(" [").append(r.url)
                                    .append("]\n");
                        }
                        ModelAi.Result r = ModelAi.generate(ctx,
                                "لخّص آخر تحديثات خوارزمية "
                                        + ContentBrain
                                                .platformNameAr(p)
                                        + " من نتائج البحث بنقاط "
                                        + "عملية قصيرة لصانع محتوى "
                                        + "عربي، بلا اختراع وبلا "
                                        + "أسماء نماذج.",
                                src.toString(), null);
                        if (r.text != null
                                && !r.text.trim().isEmpty()) {
                            live = r.text.trim();
                            LearningStore.recordKnowledge(ctx,
                                    "خوارزمية "
                                            + ContentBrain
                                                    .platformNameAr(p),
                                    live, "content_algo_live");
                        }
                    }
                } catch (Exception ignored) {
                }
                String answer = seed + (live.isEmpty()
                        ? "\n(ما قدرت أحدّثها من الإنترنت هلا، "
                                + "هاي معرفتي المحفوظة.)"
                        : "\n\nآخر تحديث من الإنترنت (حفظته "
                                + "بذاكرتي):\n" + live);
                cb.onReply(answer, false);
            }
        }, "mzou7-algo").start();
    }

    // ------------------------------------------------ routine/calendar

    private static void saveRoutine(Context ctx, String platform,
                                    int perDay) {
        prefs(ctx).edit()
                .putString("routine_platform", platform)
                .putInt("routine_per_day", perDay)
                .apply();
        int[][] times = ContentBrain.routineTimes(perDay);
        for (int i = 0; i < times.length; i++) {
            Calendar cal = Calendar.getInstance();
            cal.set(Calendar.HOUR_OF_DAY, times[i][0]);
            cal.set(Calendar.MINUTE, times[i][1]);
            cal.set(Calendar.SECOND, 0);
            if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
            int id = 7100 + i;
            Intent intent = new Intent(ctx, ReminderReceiver.class);
            intent.putExtra("reminder_id", id);
            intent.putExtra("reminder_text",
                    "وقت نشر المحتوى على "
                            + ContentBrain.platformNameAr(platform)
                            + " — هوك قوي بأول ثانيتين، وبعد "
                            + "النشر رد على التعليقات أول ساعة.");
            PendingIntent pi = PendingIntent.getBroadcast(ctx, id,
                    intent, PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            AlarmManager am = (AlarmManager) ctx.getSystemService(
                    Context.ALARM_SERVICE);
            try {
                if (am != null) {
                    am.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            cal.getTimeInMillis(), pi);
                }
            } catch (Exception ignored) {
            }
        }
        addCalendar(ctx, "روتين يومي "
                + ContentBrain.platformNameAr(platform) + " ×"
                + perDay);
    }

    private static void addCalendar(Context ctx, String entry) {
        SharedPreferences p = prefs(ctx);
        String old = p.getString("calendar", "");
        String day = String.format(Locale.US, "%tF",
                Calendar.getInstance());
        String all = day + " — " + entry
                + (old.isEmpty() ? "" : "\n" + old);
        if (all.length() > 6000) all = all.substring(0, 6000);
        p.edit().putString("calendar", all).apply();
    }

    static String calendarAr(Context ctx) {
        String cal = prefs(ctx).getString("calendar", "");
        String routine = prefs(ctx).getString(
                "routine_platform", "");
        StringBuilder sb = new StringBuilder();
        if (!routine.isEmpty()) {
            sb.append(ContentBrain.routineAr(routine,
                    prefs(ctx).getInt("routine_per_day", 1)))
                    .append("\n\n");
        }
        if (cal.isEmpty()) {
            sb.append("تقويم المحتوى فاضي لسا. قول «اعملي "
                    + "روتين محتوى يومي» أو «جيبي فيديوهات "
                    + "مضحكة وانشريها على إنستغرام الساعة 8» "
                    + "وببلش أجدولك.");
        } else {
            sb.append("تقويم محتواك:\n").append(cal);
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------ publish flow

    private static String encodePlan(ContentBrain.Plan plan) {
        return plan.topic.replace("\n", " ") + "\n"
                + plan.sourcePlatform + "\n"
                + plan.targetPlatform + "\n"
                + plan.hour + "\n" + plan.minute + "\n"
                + plan.width + "\n" + plan.height + "\n"
                + plan.sourceKind;
    }

    private static ContentBrain.Plan decodePlan(String raw) {
        if (raw == null) return null;
        String[] parts = raw.split("\n", -1);
        if (parts.length < 8) return null;
        ContentBrain.Plan plan = new ContentBrain.Plan();
        try {
            plan.topic = parts[0];
            plan.sourcePlatform = parts[1];
            plan.targetPlatform = parts[2];
            plan.hour = Integer.parseInt(parts[3]);
            plan.minute = Integer.parseInt(parts[4]);
            plan.width = Integer.parseInt(parts[5]);
            plan.height = Integer.parseInt(parts[6]);
            plan.sourceKind = Integer.parseInt(parts[7]);
        } catch (Exception e) {
            return null;
        }
        return plan;
    }

    private static void startPublishPlan(final Context ctx,
                                         ContentBrain.Plan plan,
                                         final Callback cb) {
        if (plan.targetPlatform.isEmpty()) {
            plan.targetPlatform = ContentBrain.INSTAGRAM;
            int[] d = ContentBrain.dimensionsFor(
                    plan.targetPlatform);
            if (plan.width <= 0) {
                plan.width = d[0];
                plan.height = d[1];
            }
        }
        boolean firstPublish = !prefs(ctx).getBoolean(
                "publish_confirmed_once", false);
        if (firstPublish) {
            prefs(ctx).edit()
                    .putString("pending_plan", encodePlan(plan))
                    .apply();
            cb.onReply(ContentBrain.planSummaryAr(plan)
                    + "\n\nهاي أول مرة بنشر عنك، فبدي تأكيدك: "
                    + "قول «أكد النشر» وبجهّز المحتوى وبجدوله، "
                    + "أو عدّل المنصة/الوقت بكلامك.", false);
            return;
        }
        prepareAndSchedule(ctx, plan, cb);
    }

    private static void confirmPending(Context ctx, Callback cb) {
        ContentBrain.Plan plan = decodePlan(
                prefs(ctx).getString("pending_plan", ""));
        prefs(ctx).edit().remove("pending_plan")
                .putBoolean("publish_confirmed_once", true).apply();
        if (plan == null) {
            cb.onReply("ما لقيت خطة نشر معلقة. قول طلب النشر "
                    + "من جديد.", true);
            return;
        }
        prepareAndSchedule(ctx, plan, cb);
    }

    /** Fetch licensed media, save it, schedule the publish. */
    private static void prepareAndSchedule(final Context ctx,
            final ContentBrain.Plan plan, final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String query = ContentBrain.licensedQuery(
                            plan.topic);
                    List<WebTools.Media> media =
                            WebTools.searchMedia(query, 8);
                    WebTools.Media chosen = null;
                    for (WebTools.Media m : media) {
                        if ("video".equals(m.kind)
                                && AssetSources.isLicensedHost(
                                        m.fileUrl)) {
                            chosen = m;
                            break;
                        }
                    }
                    if (chosen == null) {
                        for (WebTools.Media m : media) {
                            if (AssetSources.isLicensedHost(
                                    m.fileUrl)) {
                                chosen = m;
                                break;
                            }
                        }
                    }
                    if (chosen == null) {
                        cb.onReply("دوّرت بمكتبات مرخّصة عن «"
                                + plan.topic + "» وما لقيت ملفاً "
                                + "مناسباً للنشر هلا، فما جدولت "
                                + "شي وهمي. جرّب موضوعاً ثانياً "
                                + "أو انشر من محتواك.", true);
                        return;
                    }
                    String ext = chosen.fileUrl.toLowerCase()
                            .contains(".webm") ? ".webm"
                            : "image".equals(chosen.kind)
                                    ? ".jpg" : ".mp4";
                    int id = (int) (System.currentTimeMillis()
                            / 1000 % 100000);
                    File dest = new File(
                            ShareFileProvider.publishDir(ctx),
                            "publish_" + id + ext);
                    WebTools.Download d = WebTools.download(
                            chosen.fileUrl, dest.getAbsolutePath(),
                            80L * 1024 * 1024,
                            "image".equals(chosen.kind)
                                    ? "image/" : "video/");
                    String caption = ContentBrain.captionAr(
                            plan.topic, plan.targetPlatform)
                            + "\nالمصدر: " + chosen.source
                            + (chosen.license.isEmpty() ? ""
                                    : " (" + chosen.license + ")")
                            + (chosen.attribution.isEmpty() ? ""
                                    : " — " + chosen.attribution);
                    SharedPreferences p = prefs(ctx);
                    p.edit()
                            .putString("pub_" + id + "_file",
                                    dest.getName())
                            .putString("pub_" + id + "_target",
                                    plan.targetPlatform)
                            .putString("pub_" + id + "_caption",
                                    caption)
                            .putString("pub_" + id + "_kind",
                                    chosen.kind)
                            .apply();
                    long when = scheduleTime(plan);
                    if (when <= System.currentTimeMillis() + 5000) {
                        String result = publishNow(ctx, id);
                        addCalendar(ctx, "نشر «" + plan.topic
                                + "» على " + ContentBrain
                                        .platformNameAr(
                                                plan.targetPlatform)
                                + " فوراً");
                        cb.onReply("جهّزت المحتوى المرخّص ("
                                + chosen.title + "، "
                                + (d.sizeBytes / 1024) + "KB، "
                                + "أبعاد الهدف " + plan.width
                                + "×" + plan.height + ").\n"
                                + result, false);
                        return;
                    }
                    Intent intent = new Intent(ctx,
                            PublishReceiver.class);
                    intent.putExtra("publish_id", id);
                    PendingIntent pi = PendingIntent.getBroadcast(
                            ctx, 7200 + id % 1000, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT
                                    | PendingIntent.FLAG_IMMUTABLE);
                    AlarmManager am = (AlarmManager) ctx
                            .getSystemService(
                                    Context.ALARM_SERVICE);
                    if (am != null) {
                        am.setAndAllowWhileIdle(
                                AlarmManager.RTC_WAKEUP, when, pi);
                    }
                    Calendar at = Calendar.getInstance();
                    at.setTimeInMillis(when);
                    addCalendar(ctx, "نشر «" + plan.topic
                            + "» على " + ContentBrain
                                    .platformNameAr(
                                            plan.targetPlatform)
                            + " الساعة " + plan.hour + ":"
                            + (plan.minute < 10 ? "0" : "")
                            + plan.minute);
                    cb.onReply("جهّزت وجدولت النشر فعلياً:\n"
                            + ContentBrain.planSummaryAr(plan)
                            + "\nالمحتوى: " + chosen.title
                            + " من " + chosen.source
                            + " (" + chosen.license + ")، نزل "
                            + (d.sizeBytes / 1024) + "KB.\n"
                            + "بوقت النشر بفتح "
                            + ContentBrain.platformNameAr(
                                    plan.targetPlatform)
                            + " بالملف والكابشن جاهزين، وبخبرك "
                            + "بالنتيجة. إذا التطبيق طلب كبسة "
                            + "نشر أخيرة بتكون منك.", false);
                } catch (Exception e) {
                    cb.onReply("ما قدرت أجهّز النشر: "
                            + e.getMessage()
                            + " — ما جدولت شي وهمي.", true);
                }
            }
        }, "mzou7-publish").start();
    }

    private static long scheduleTime(ContentBrain.Plan plan) {
        if (plan.hour < 0) return System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, plan.hour);
        cal.set(Calendar.MINUTE, plan.minute);
        cal.set(Calendar.SECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    /** Hand the prepared file to the linked target app. */
    static String publishNow(Context ctx, int id) {
        SharedPreferences p = prefs(ctx);
        String fileName = p.getString("pub_" + id + "_file", "");
        String target = p.getString("pub_" + id + "_target", "");
        String caption = p.getString("pub_" + id + "_caption", "");
        String kind = p.getString("pub_" + id + "_kind", "video");
        File file = new File(ShareFileProvider.publishDir(ctx),
                fileName);
        if (fileName.isEmpty() || !file.exists()) {
            return "النشر المجدول فشل: الملف المجهّز مو موجود، "
                    + "فما اننشر شي.";
        }
        String pkg = ContentBrain.packageFor(target);
        Uri uri = ShareFileProvider.uriFor(file);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("image".equals(kind) ? "image/*" : "video/*");
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_TEXT, caption);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!pkg.isEmpty()) send.setPackage(pkg);
        try {
            ctx.grantUriPermission(pkg, uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ctx.startActivity(send);
            return "فتحت " + ContentBrain.platformNameAr(target)
                    + " بالملف والكابشن جاهزين للنشر. كبسة "
                    + "النشر الأخيرة داخل التطبيق منك إذا "
                    + "طلبها، وبعدها بيكون اننشر فعلياً.";
        } catch (Exception e) {
            try {
                Intent chooser = Intent.createChooser(send,
                        "انشر على…");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(chooser);
                return "ما قدرت أفتح "
                        + ContentBrain.platformNameAr(target)
                        + " مباشرة (يمكن مو مثبّت أو مو مرتبط)، "
                        + "ففتحت قائمة المشاركة بالملف جاهزاً "
                        + "تختار المنصة بنفسك.";
            } catch (Exception e2) {
                return "النشر فشل: " + e2.getMessage()
                        + " — الملف محفوظ عندي وبيقدر يننشر "
                        + "يدوياً.";
            }
        }
    }
}

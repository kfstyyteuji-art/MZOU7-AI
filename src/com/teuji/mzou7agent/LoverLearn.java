package com.teuji.mzou7agent;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.BatteryManager;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * v26 Lover Up continuous self-development, honest version:
 * periodic learning cycles (only with the user's permission,
 * battery/data limits respected) read live web results about
 * the big models and new AI tools, extract applicable ideas
 * and skills, and save them into LearningStore memory so
 * later replies and tasks actually use them. A «شو تعلمت
 * اليوم» log shows the growth. It does NOT copy big models
 * and does NOT train weights: knowledge, skills and routing
 * improve — that is the truth told in-app.
 */
final class LoverLearn {

    private LoverLearn() {}

    /** Rotating research topics, one cycle covers a few. */
    static final String[][] TOPICS = {
            {"نماذج كبيرة", "ChatGPT Gemini Claude new features "
                    + "AI assistant 2026"},
            {"وكلاء ذكاء اصطناعي", "AI agents phone automation "
                    + "new tools 2026"},
            {"توليد صور", "AI image generation editing new "
                    + "models nano banana style 2026"},
            {"صوت ذكاء اصطناعي", "AI voice conversation "
                    + "realistic speech new 2026"},
            {"أدوات برمجة", "AI coding tools agents new "
                    + "features 2026"},
            {"أندرويد وأتمتة", "Android accessibility automation "
                    + "AI assistant new 2026"},
            {"ذاكرة ومشاعر", "AI memory personalization emotion "
                    + "assistant research 2026"},
            {"مونتاج ورسم", "AI video editing drawing apps new "
                    + "tools 2026"},
            // v27: platform algorithms, refreshed live.
            {"خوارزمية إنستغرام", "Instagram Reels algorithm "
                    + "retention saves shares best posting time "
                    + "2026"},
            {"خوارزمية تيك توك", "TikTok algorithm For You "
                    + "completion rewatch hook viral 2026"},
            {"خوارزمية يوتيوب", "YouTube Shorts algorithm "
                    + "swipe away retention title thumbnail 2026"},
            {"خوارزمية فيسبوك وسناب", "Facebook Reels Snapchat "
                    + "Spotlight algorithm reach shares 2026"},
            {"صناعة محتوى", "content creator growth strategy "
                    + "hooks captions hashtags Arabic audience "
                    + "2026"},
            // v27: every life domain, rotating.
            {"صحة ولياقة", "health fitness sleep nutrition "
                    + "practical tips new research 2026"},
            {"فلوس وأعمال", "money business marketing small "
                    + "business ideas practical 2026"},
            {"تداول وأسواق", "trading markets risk management "
                    + "education beginners 2026"},
            {"طبخ وأكل", "cooking recipes kitchen hacks "
                    + "popular dishes 2026"},
            {"رياضة وكرة", "football sport training news "
                    + "2026"},
            {"لغات وتعلم", "learn languages fast memory "
                    + "techniques study skills 2026"},
            {"علوم وتقنية", "science technology space "
                    + "discoveries explained 2026"},
            {"تاريخ وثقافة", "history culture interesting "
                    + "facts stories 2026"},
            {"إنتاجية وحياة", "productivity habits daily "
                    + "routine life hacks 2026"},
            {"ألعاب", "mobile games gaming tips new games "
                    + "2026"},
            {"علاقات وتواصل", "communication relationships "
                    + "psychology practical 2026"},
            {"سفر وأماكن", "travel Jordan Arab world places "
                    + "tips 2026"},
    };

    interface Callback {
        void onDone(String reportAr);
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("mzou7_loverlearn",
                Context.MODE_PRIVATE);
    }

    static boolean enabled(Context ctx) {
        return prefs(ctx).getBoolean("enabled", false);
    }

    static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("enabled", on).apply();
    }

    static int intervalHours(Context ctx) {
        int h = prefs(ctx).getInt("interval_h", 12);
        return h == 6 || h == 24 ? h : 12;
    }

    static void setIntervalHours(Context ctx, int h) {
        prefs(ctx).edit().putInt("interval_h",
                h == 6 || h == 24 ? h : 12).apply();
    }

    static boolean wifiOnly(Context ctx) {
        return prefs(ctx).getBoolean("wifi_only", true);
    }

    static void setWifiOnly(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("wifi_only", on).apply();
    }

    static long lastRun(Context ctx) {
        return prefs(ctx).getLong("last_run", 0);
    }

    /** Pure due check (unit-tested). */
    static boolean due(long lastRunMs, long nowMs,
                       int intervalHours, boolean enabled) {
        if (!enabled) return false;
        if (lastRunMs <= 0) return true;
        return nowMs - lastRunMs
                >= intervalHours * 3600000L;
    }

    static boolean dueNow(Context ctx) {
        return due(lastRun(ctx), System.currentTimeMillis(),
                intervalHours(ctx), enabled(ctx));
    }

    /** Topic index for cycle n (rotates, unit-tested). */
    static int topicIndex(int cycle) {
        int n = TOPICS.length;
        return ((cycle % n) + n) % n;
    }

    static boolean isTodayQuery(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        return t.contains("شو تعلمت اليوم")
                || t.contains("شو تعلمت")
                || t.contains("كيف تطورت")
                || t.contains("شو طورت حالك")
                || t.contains("سجل التعلم")
                || t.contains("شو تعلمت جديد");
    }

    static boolean isLearnNowCommand(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        return t.contains("طور حالك")
                || t.contains("طوّر حالك")
                || t.contains("تعلم هلا")
                || t.contains("بلش تعلم")
                || t.contains("دوره تعلم")
                || t.contains("دورة تعلم");
    }

    private static boolean batteryOk(Context ctx) {
        try {
            Intent b = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) return true;
            int level = b.getIntExtra(
                    BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(
                    BatteryManager.EXTRA_SCALE, 100);
            int status = b.getIntExtra(
                    BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status
                    == BatteryManager.BATTERY_STATUS_CHARGING
                    || status
                    == BatteryManager.BATTERY_STATUS_FULL;
            if (charging) return true;
            return level < 0 || scale <= 0
                    || (level * 100 / scale) >= 25;
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean networkOk(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(
                            Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return false;
            if (wifiOnly(ctx)
                    && ni.getType() != ConnectivityManager.TYPE_WIFI
                    && ni.getType()
                            != ConnectivityManager.TYPE_ETHERNET) {
                return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * One learning cycle on a background thread. force=true
     * for «طوّر حالك هلا» (still respects battery/network
     * honesty, reports why when it cannot run).
     */
    static void runCycle(final Context ctx, final boolean force,
                         final Callback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                if (!force && !dueNow(ctx)) {
                    if (cb != null) cb.onDone("");
                    return;
                }
                if (!batteryOk(ctx)) {
                    if (cb != null) cb.onDone("أجّلت دورة "
                            + "التعلم لأن بطارية هاتفك واطية. "
                            + "بس تشحن أو ترتفع فوق 25% بتعلم "
                            + "لحالي.");
                    return;
                }
                if (!networkOk(ctx)) {
                    if (cb != null) cb.onDone(wifiOnly(ctx)
                            ? "أجّلت دورة التعلم لأنك مضبطها "
                                    + "على الواي فاي بس حتى ما "
                                    + "أصرف بياناتك. بس تتصل واي "
                                    + "فاي بتعلم لحالي."
                            : "ما في نت هلا حتى أتعلم. بس "
                                    + "يرجع النت بكمل.");
                    return;
                }
                SharedPreferences p = prefs(ctx);
                int cycle = p.getInt("cycle", 0);
                StringBuilder learned = new StringBuilder();
                int saved = 0;
                // Three topics per cycle, rotating.
                for (int i = 0; i < 3; i++) {
                    String[] topic = TOPICS[topicIndex(cycle + i)];
                    try {
                        List<WebTools.Result> results =
                                WebTools.search(topic[1], 4);
                        if (results.isEmpty()) continue;
                        StringBuilder src = new StringBuilder();
                        for (WebTools.Result r : results) {
                            src.append("- ").append(r.title)
                                    .append(": ")
                                    .append(r.snippet)
                                    .append(" [").append(r.url)
                                    .append("]\n");
                        }
                        String system = "أنت محرك Lover Up من "
                                + "MASS. من نتائج البحث هاي "
                                + "استخرج 2-3 أفكار أو مهارات "
                                + "قابلة للتطبيق فعلاً بمساعد "
                                + "هاتف عربي (محادثة، صور، "
                                + "صوت، كود، أتمتة، ذاكرة). "
                                + "كل فكرة بسطر: عنوان قصير — "
                                + "كيف بتفيد المستخدم. بلا "
                                + "نسخ نماذج وبلا ادعاءات "
                                + "كبيرة، وإذا النتائج ضعيفة "
                                + "قول ما في جديد مفيد.";
                        ModelAi.Result r = ModelAi.generate(ctx,
                                system, "الموضوع: " + topic[0]
                                        + "\n" + src, null);
                        String ideas = r.text == null ? ""
                                : r.text.trim();
                        if (ideas.isEmpty()
                                || ideas.contains("ما في جديد")) {
                            continue;
                        }
                        LearningStore.recordKnowledge(ctx,
                                "Lover Up تعلّم: " + topic[0],
                                ideas, "lover_up_learn");
                        saved++;
                        learned.append("• ").append(topic[0])
                                .append(":\n").append(ideas)
                                .append("\n");
                    } catch (Exception ignored) {
                    }
                }
                long now = System.currentTimeMillis();
                p.edit().putLong("last_run", now)
                        .putInt("cycle", cycle + 3).apply();
                String report;
                if (saved == 0) {
                    report = "عملت دورة تعلم وقرأت آخر أخبار "
                            + "النماذج والأدوات، بس ما لقيت جديد "
                            + "مفيد يستاهل ينحفظ هالمرة. بجرّب "
                            + "بالدورة الجاية.";
                } else {
                    report = "تعلّمت اليوم أشياء جديدة وحفظتها "
                            + "بذاكرتي حتى أستعملها بردودي "
                            + "ومهامي:\n" + learned;
                }
                appendLog(ctx, report);
                AppNotify.notify(ctx, AppNotify.UPDATE,
                        "Lover Up تعلّم شي جديد",
                        saved == 0
                                ? "دورة تعلم خلصت، ما في جديد "
                                        + "مفيد هالمرة."
                                : "حفظ أفكاراً جديدة بذاكرته. "
                                        + "اسأله: شو تعلمت اليوم؟",
                        "chat");
                if (cb != null) cb.onDone(report);
            }
        }, "mzou7-loverlearn").start();
    }

    private static void appendLog(Context ctx, String report) {
        SharedPreferences p = prefs(ctx);
        String day = new SimpleDateFormat("yyyy-MM-dd HH:mm",
                Locale.US).format(new Date());
        String old = p.getString("log", "");
        String entry = "[" + day + "] " + report.trim() + "\n---\n";
        String all = entry + old;
        if (all.length() > 12000) {
            all = all.substring(0, 12000);
        }
        p.edit().putString("log", all).apply();
    }

    /** «شو تعلمت اليوم» — today's log, honest when empty. */
    static String todayAr(Context ctx) {
        String log = prefs(ctx).getString("log", "");
        String today = new SimpleDateFormat("yyyy-MM-dd",
                Locale.US).format(new Date());
        StringBuilder out = new StringBuilder();
        for (String part : log.split("---")) {
            if (part.trim().startsWith("[" + today)) {
                out.append(part.trim()).append("\n");
            }
        }
        if (out.length() == 0) {
            if (!enabled(ctx)) {
                return "لسا ما فعّلت دورات تعلّمي. فعّلها من "
                        + "زر Lover Up تحت المحادثة ← «شو "
                        + "تعلمت اليوم»، وبصير أقرأ عن "
                        + "النماذج الكبيرة والأدوات الجديدة "
                        + "وأحفظ أفكاراً قابلة للتطبيق "
                        + "بذاكرتي. بصراحة: تطوير معرفة "
                        + "ومهارات وتوجيه، مو نسخ نماذج ولا "
                        + "تدريب أوزان.";
            }
            return "اليوم لسا ما عملت دورة تعلم. آخر دورة: "
                    + lastRunAr(ctx) + ". قولّي «طوّر حالك "
                    + "هلا» وببلش فوراً إذا البطارية والنت "
                    + "تمام.";
        }
        return "شو تعلمت اليوم:\n" + out
                + "\nوهاد محفوظ بذاكرتي وبستعمله بردودي "
                + "ومهامي. تطوير معرفة ومهارات، مو نسخ "
                + "نماذج ولا تدريب أوزان.";
    }

    static String lastRunAr(Context ctx) {
        long last = lastRun(ctx);
        if (last <= 0) return "ما صارت لسا";
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(last);
        return new SimpleDateFormat("yyyy-MM-dd HH:mm",
                Locale.US).format(cal.getTime());
    }

    static String statusAr(Context ctx) {
        return enabled(ctx)
                ? "دورات التعلم شغالة كل "
                        + intervalHours(ctx) + " ساعة"
                        + (wifiOnly(ctx) ? " (واي فاي بس)" : "")
                        + " · آخر دورة: " + lastRunAr(ctx)
                : "دورات التعلم مطفية — فعّلها حتى أطوّر "
                        + "حالي باستمرار";
    }
}

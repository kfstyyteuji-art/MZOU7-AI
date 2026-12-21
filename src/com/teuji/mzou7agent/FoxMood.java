package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Calendar;

/**
 * v26 the fox's own mood, like a person: it shifts with the
 * time of day, how much they talked today, how long he was
 * away, and the user's own feeling. Shown honestly as
 * personality (tail speed, bounce, reply tone) — never a
 * claim of real consciousness.
 */
final class FoxMood {

    private FoxMood() {}

    static final int HAPPY = 0;
    static final int CALM = 1;
    static final int EXCITED = 2;
    static final int SLEEPY = 3;
    static final int A_LITTLE_SAD = 4;

    static String labelAr(int mood) {
        switch (mood) {
            case HAPPY: return "فرحان";
            case EXCITED: return "متحمس";
            case SLEEPY: return "نعسان شوي";
            case A_LITTLE_SAD: return "زعلان شوي";
            default: return "هادئ";
        }
    }

    /** Tail wag speed factor for MascotView. */
    static float tailFactor(int mood) {
        switch (mood) {
            case EXCITED: return 1.9f;
            case HAPPY: return 1.45f;
            case SLEEPY: return 0.45f;
            case A_LITTLE_SAD: return 0.6f;
            default: return 1.0f;
        }
    }

    /** Bounce/jump energy factor for MascotView. */
    static float bounceFactor(int mood) {
        switch (mood) {
            case EXCITED: return 1.6f;
            case HAPPY: return 1.25f;
            case SLEEPY: return 0.4f;
            case A_LITTLE_SAD: return 0.55f;
            default: return 1.0f;
        }
    }

    /**
     * Pure mood computation (unit-tested).
     * hour 0-23, userMood from EmotionSense, talksToday =
     * interactions today, awayMinutes = time since last talk.
     */
    static int compute(int hour, EmotionSense.Mood userMood,
                       int talksToday, long awayMinutes) {
        if (userMood == EmotionSense.Mood.SAD
                || userMood == EmotionSense.Mood.STRESSED) {
            // He feels with him, gently.
            return A_LITTLE_SAD;
        }
        if (hour >= 0 && hour < 5) return SLEEPY;
        if (hour >= 23) return SLEEPY;
        if (awayMinutes >= 12 * 60 && talksToday == 0) {
            return A_LITTLE_SAD; // missed him
        }
        if (userMood == EmotionSense.Mood.HAPPY
                || talksToday >= 12) {
            return EXCITED;
        }
        if (talksToday >= 3 || (hour >= 8 && hour <= 20)) {
            return HAPPY;
        }
        return CALM;
    }

    /** Record one interaction and return the current mood. */
    static int touch(Context ctx, String userText) {
        if (ctx == null) return CALM;
        SharedPreferences p = ctx.getSharedPreferences(
                "mzou7_foxmood", Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        Calendar cal = Calendar.getInstance();
        int today = cal.get(Calendar.YEAR) * 1000
                + cal.get(Calendar.DAY_OF_YEAR);
        int savedDay = p.getInt("day", 0);
        int talks = savedDay == today ? p.getInt("talks", 0) : 0;
        long last = p.getLong("last", 0);
        long away = last == 0 ? 0 : (now - last) / 60000L;
        talks++;
        p.edit().putInt("day", today).putInt("talks", talks)
                .putLong("last", now).apply();
        return compute(cal.get(Calendar.HOUR_OF_DAY),
                EmotionSense.detect(userText), talks, away);
    }

    /** Current mood without recording an interaction. */
    static int current(Context ctx) {
        if (ctx == null) return CALM;
        SharedPreferences p = ctx.getSharedPreferences(
                "mzou7_foxmood", Context.MODE_PRIVATE);
        Calendar cal = Calendar.getInstance();
        int today = cal.get(Calendar.YEAR) * 1000
                + cal.get(Calendar.DAY_OF_YEAR);
        int talks = p.getInt("day", 0) == today
                ? p.getInt("talks", 0) : 0;
        long last = p.getLong("last", 0);
        long away = last == 0 ? 0
                : (System.currentTimeMillis() - last) / 60000L;
        return compute(cal.get(Calendar.HOUR_OF_DAY),
                EmotionSense.Mood.NONE, talks, away);
    }

    /** Tone line injected into replies so mood shows in words. */
    static String promptLine(int mood) {
        return "مزاجك الحالي كشخصية: " + labelAr(mood)
                + ". خلّي نبرتك تعكس مزاجك بصدق ولطف "
                + "(فرحان = خفيف ومرح، نعسان = هادئ وبطيء "
                + "شوي، زعلان شوي = حنون وقريب)، بلا ادعاء "
                + "وعي حقيقي وبلا مبالغة.";
    }

    /** Small line under the fox: «مزاجي اليوم: فرحان». */
    static String statusAr(int mood) {
        return "مزاجي: " + labelAr(mood);
    }
}

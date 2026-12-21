package com.teuji.mzou7agent;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * v15 platform settings store: one clean get/set surface for every
 * platform-level preference (language, names, custom prompt, Google
 * account label, bubble gestures, mascot motion, launch methods,
 * performance/battery, privacy/learning, preferred provider).
 *
 * Storage: the SAME SharedPreferences file the rest of the app
 * already uses ("mzou7_float"), so nothing migrates and nothing
 * breaks. Where a setting already exists elsewhere it is DELEGATED,
 * never duplicated:
 *   - assistant name        -> AssistantPersona ("assistant_name")
 *   - voice settings JSON   -> "voice_settings" (VoiceEngine.Settings)
 *   - voice cloud consent   -> "voice_cloud_consent" (existing key)
 *   - panel width           -> "panel_w_pct" (read by FloatingService)
 *   - provider mode         -> SecureKeyStore ("mzou7_ai")
 *   - free-provider shots   -> SecureKeyStore ("mzou7_ai")
 *   - wake-by-name          -> WakeWordEngine ("wake_enabled" ...)
 *
 * All decision logic (normalisation, gesture defaults/validity,
 * clamps, labels, system-prompt assembly) lives in {@link Pure}:
 * plain strings/numbers in, plain values out, zero Android calls,
 * so test/V15SettingsTest.java runs it on a desktop JVM. The outer
 * class only reads/writes SharedPreferences and delegates.
 *
 * Google account: only an email + display name label is stored.
 * No password, no token, no sync claim — full OAuth needs a
 * developer Client ID (see SettingsActivity account section).
 */
final class PlatformSettings {

    static final String PREFS = "mzou7_float";

    // New v15 keys (all inside PREFS unless delegated above).
    static final String KEY_LANGUAGE = "platform_language";
    static final String KEY_USER_CALL_NAME = "user_call_name";
    static final String KEY_CUSTOM_PROMPT = "custom_prompt";
    static final String KEY_GOOGLE_EMAIL = "google_account_email";
    static final String KEY_GOOGLE_NAME = "google_account_name";
    static final String KEY_GESTURE_PREFIX = "gesture_";
    static final String KEY_MASCOT_SPEED = "mascot_speed";
    static final String KEY_MASCOT_REACTIVITY = "mascot_reactivity";
    static final String KEY_BUBBLE_IDLE_FADE = "bubble_idle_fade";
    static final String KEY_BUBBLE_HAPTICS = "bubble_haptics";
    static final String KEY_LAUNCH_PREFIX = "launch_";
    static final String KEY_PERF_MODE = "perf_mode";
    static final String KEY_REDUCE_ANIMATIONS = "perf_reduce_animations";
    static final String KEY_BACKGROUND_WORK = "perf_background_work";
    static final String KEY_LEARNING = "learn_enabled";
    static final String KEY_CONVERSATION_MEMORY = "conversation_memory";
    static final String KEY_THEME = "platform_theme"; // light|dark

    // Existing keys reused as-is (do not rename: other code reads them).
    private static final String KEY_VOICE_SETTINGS = "voice_settings";
    private static final String KEY_VOICE_CONSENT = "voice_cloud_consent";
    private static final String KEY_PANEL_WIDTH_PCT = "panel_w_pct";
    private static final String KEY_ASSISTANT_CONTEXT =
            "assistant_context_v14";

    private PlatformSettings() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------
    // Language (platform UI + reply language)
    // ------------------------------------------------------------------

    static String language(Context ctx) {
        if (ctx == null) return Pure.LANG_AR;
        return Pure.normalizeLanguage(
                prefs(ctx).getString(KEY_LANGUAGE, Pure.LANG_AR));
    }

    /** Returns the stored (normalised) language: "ar" or "en". */
    static String setLanguage(Context ctx, String lang) {
        String clean = Pure.normalizeLanguage(lang);
        if (ctx != null) {
            prefs(ctx).edit().putString(KEY_LANGUAGE, clean).apply();
        }
        return clean;
    }

    static boolean isArabic(Context ctx) {
        return Pure.LANG_AR.equals(language(ctx));
    }

    // v29 reply language: "auto" (same language/dialect as the
    // user, switching instantly) or a fixed code from
    // LanguageSense.FIXED_CODES.
    private static final String KEY_REPLY_LANG = "reply_language";
    private static final String KEY_DETECTED_LANG = "detected_lang";

    static String replyLanguageMode(Context ctx) {
        if (ctx == null) return "auto";
        String v = prefs(ctx).getString(KEY_REPLY_LANG, "auto");
        return v == null || v.isEmpty() ? "auto" : v;
    }

    static void setReplyLanguageMode(Context ctx, String mode) {
        if (ctx == null) return;
        prefs(ctx).edit().putString(KEY_REPLY_LANG,
                mode == null || mode.isEmpty() ? "auto" : mode)
                .apply();
    }

    /**
     * Effective reply language for this user message: fixed mode
     * wins; auto detects from the message itself and remembers
     * it so voice/dictation follow the same language.
     */
    static LanguageSense.Lang replyLanguageFor(Context ctx,
                                               String userText) {
        LanguageSense.Lang fixed = LanguageSense.forFixedCode(
                replyLanguageMode(ctx));
        if (fixed != null) return fixed;
        LanguageSense.Lang detected =
                LanguageSense.detect(userText);
        if (ctx != null && userText != null
                && userText.trim().length() >= 2) {
            prefs(ctx).edit().putString(KEY_DETECTED_LANG,
                    detected.code + "|" + detected.dialect)
                    .apply();
        }
        return detected;
    }

    /** Last detected user language (voice greeting/sample). */
    static LanguageSense.Lang lastDetectedLanguage(Context ctx) {
        if (ctx == null) return LanguageSense.AR_JO;
        LanguageSense.Lang fixed = LanguageSense.forFixedCode(
                replyLanguageMode(ctx));
        if (fixed != null) return fixed;
        String v = prefs(ctx).getString(KEY_DETECTED_LANG, "");
        if (v != null && v.contains("|")) {
            String[] parts = v.split("\\|", 2);
            if ("ar".equals(parts[0])) {
                return LanguageSense.arabicDialect(
                        "jordanian".equals(parts[1]) ? "شو هيك"
                        : "tunisian".equals(parts[1]) ? "برشا شنوة"
                        : "moroccan".equals(parts[1]) ? "بزاف دابا"
                        : "egyptian".equals(parts[1]) ? "ازيك عايز"
                        : "gulf".equals(parts[1]) ? "شلونك وايد"
                        : "مرحبا");
            }
            return new LanguageSense.Lang(parts[0], "", parts[0]);
        }
        return LanguageSense.AR_JO;
    }

    // ------------------------------------------------------------------
    // Theme (v16): white screen / black screen, saved.
    // ------------------------------------------------------------------

    static boolean darkTheme(Context ctx) {
        if (ctx == null) return false;
        return "dark".equals(prefs(ctx).getString(KEY_THEME, "light"));
    }

    static void setDarkTheme(Context ctx, boolean dark) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putString(KEY_THEME, dark ? "dark" : "light")
                    .apply();
        }
        Ui.applyTheme(dark);
    }

    // ------------------------------------------------------------------
    // Names: what the assistant calls the user + the assistant's name
    // ------------------------------------------------------------------

    /** Name the assistant uses for the user; "" when unset. */
    static String userCallName(Context ctx) {
        if (ctx == null) return "";
        return Pure.sanitizeUserCallName(
                prefs(ctx).getString(KEY_USER_CALL_NAME, ""));
    }

    /** Returns the stored name ("" clears it). */
    static String setUserCallName(Context ctx, String raw) {
        String clean = Pure.sanitizeUserCallName(raw);
        if (ctx != null) {
            prefs(ctx).edit()
                    .putString(KEY_USER_CALL_NAME, clean).apply();
        }
        return clean;
    }

    /** Assistant/model name — delegated to AssistantPersona. */
    static String assistantName(Context ctx) {
        return AssistantPersona.name(ctx);
    }

    /**
     * Renames the assistant through AssistantPersona (same
     * "assistant_name" key the persona/wake listener already use).
     * Returns the saved name, or "" when the name was rejected.
     */
    static String setAssistantName(Context ctx, String raw) {
        return AssistantPersona.saveName(ctx, raw);
    }

    // ------------------------------------------------------------------
    // Custom prompt
    // ------------------------------------------------------------------

    static String customPrompt(Context ctx) {
        if (ctx == null) return "";
        String s = prefs(ctx).getString(KEY_CUSTOM_PROMPT, "");
        return Pure.sanitizeCustomPrompt(s);
    }

    /** Returns the stored prompt (trimmed, length-capped). */
    static String setCustomPrompt(Context ctx, String raw) {
        String clean = Pure.sanitizeCustomPrompt(raw);
        if (ctx != null) {
            prefs(ctx).edit()
                    .putString(KEY_CUSTOM_PROMPT, clean).apply();
        }
        return clean;
    }

    /**
     * The full system prompt for model calls: persona + language +
     * user call-name + custom prompt, assembled by Pure so the exact
     * text is unit-testable. Engine integration: pass this wherever
     * AssistantPersona.systemPersona(...) is used today.
     */
    static String systemPrompt(Context ctx) {
        return Pure.buildSystemPrompt(
                AssistantPersona.systemPersona(assistantName(ctx)),
                assistantName(ctx),
                userCallName(ctx),
                customPrompt(ctx),
                language(ctx));
    }

    // ------------------------------------------------------------------
    // Google account label (email + display name only, no secrets)
    // ------------------------------------------------------------------

    static String googleAccountEmail(Context ctx) {
        if (ctx == null) return "";
        return Pure.sanitizeEmail(
                prefs(ctx).getString(KEY_GOOGLE_EMAIL, ""));
    }

    static String googleAccountName(Context ctx) {
        if (ctx == null) return "";
        String s = prefs(ctx).getString(KEY_GOOGLE_NAME, "");
        return s == null ? "" : s.trim();
    }

    static boolean hasGoogleAccount(Context ctx) {
        return !googleAccountEmail(ctx).isEmpty();
    }

    /**
     * Stores the chosen account label. Returns false (and stores
     * nothing) when the email is not plausible. Never stores a
     * password or token; this is a display/identity label only.
     */
    static boolean setGoogleAccount(Context ctx, String email,
                                    String displayName) {
        String cleanEmail = Pure.sanitizeEmail(email);
        if (cleanEmail.isEmpty()) return false;
        if (ctx != null) {
            prefs(ctx).edit()
                    .putString(KEY_GOOGLE_EMAIL, cleanEmail)
                    .putString(KEY_GOOGLE_NAME,
                            displayName == null
                                    ? "" : displayName.trim())
                    .apply();
        }
        return true;
    }

    static void clearGoogleAccount(Context ctx) {
        if (ctx == null) return;
        prefs(ctx).edit()
                .remove(KEY_GOOGLE_EMAIL)
                .remove(KEY_GOOGLE_NAME)
                .apply();
    }

    // ------------------------------------------------------------------
    // Bubble gestures: tap / double-tap / long-press / drag / fling
    // ------------------------------------------------------------------

    /** Action id bound to a gesture (always a valid one). */
    static String gestureAction(Context ctx, String gesture) {
        String g = Pure.normalizeGesture(gesture);
        if (ctx == null) return Pure.defaultGestureAction(g);
        String stored = prefs(ctx).getString(
                KEY_GESTURE_PREFIX + g, null);
        return Pure.validGestureAction(g, stored)
                ? stored : Pure.defaultGestureAction(g);
    }

    /**
     * Binds an action to a gesture. Invalid pairs are rejected and
     * the current/default action is returned unchanged.
     */
    static String setGestureAction(Context ctx, String gesture,
                                   String action) {
        String g = Pure.normalizeGesture(gesture);
        if (!Pure.validGestureAction(g, action)) {
            return gestureAction(ctx, g);
        }
        if (ctx != null) {
            prefs(ctx).edit()
                    .putString(KEY_GESTURE_PREFIX + g, action).apply();
        }
        return action;
    }

    /** v19: action bound to a fox-in-chat gesture. */
    static String foxGestureAction(Context ctx, String gesture) {
        String g = Pure.normalizeGesture(gesture);
        if (ctx == null) return Pure.defaultFoxAction(g);
        String stored = prefs(ctx).getString(
                "fox_gesture_" + g, null);
        return Pure.validFoxAction(stored)
                ? stored : Pure.defaultFoxAction(g);
    }

    static String setFoxGestureAction(Context ctx, String gesture,
                                      String action) {
        String g = Pure.normalizeGesture(gesture);
        if (!Pure.validFoxAction(action)) {
            return foxGestureAction(ctx, g);
        }
        if (ctx != null) {
            prefs(ctx).edit()
                    .putString("fox_gesture_" + g, action).apply();
        }
        return action;
    }

    static void resetGestures(Context ctx) {
        if (ctx == null) return;
        SharedPreferences.Editor e = prefs(ctx).edit();
        for (String g : Pure.GESTURES) {
            e.remove(KEY_GESTURE_PREFIX + g);
        }
        e.apply();
    }

    // ------------------------------------------------------------------
    // Mascot motion + bubble behaviour
    // ------------------------------------------------------------------

    /** Mascot animation speed multiplier, 0.5..2.0 (default 1.0). */
    static float mascotSpeed(Context ctx) {
        if (ctx == null) return 1.0f;
        return Pure.clampMascotSpeed(
                prefs(ctx).getFloat(KEY_MASCOT_SPEED, 1.0f));
    }

    static float setMascotSpeed(Context ctx, float speed) {
        float clean = Pure.clampMascotSpeed(speed);
        if (ctx != null) {
            prefs(ctx).edit()
                    .putFloat(KEY_MASCOT_SPEED, clean).apply();
        }
        return clean;
    }

    /** 0 = calm, 1 = natural (default), 2 = playful. */
    static int mascotReactivity(Context ctx) {
        if (ctx == null) return Pure.REACT_NATURAL;
        return Pure.normalizeReactivity(
                prefs(ctx).getInt(KEY_MASCOT_REACTIVITY,
                        Pure.REACT_NATURAL));
    }

    static int setMascotReactivity(Context ctx, int level) {
        int clean = Pure.normalizeReactivity(level);
        if (ctx != null) {
            prefs(ctx).edit()
                    .putInt(KEY_MASCOT_REACTIVITY, clean).apply();
        }
        return clean;
    }

    /** Bubble fades when idle (FloatingService scheduleIdleFade). */
    static boolean bubbleIdleFade(Context ctx) {
        return ctx == null
                || prefs(ctx).getBoolean(KEY_BUBBLE_IDLE_FADE, true);
    }

    static void setBubbleIdleFade(Context ctx, boolean on) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putBoolean(KEY_BUBBLE_IDLE_FADE, on).apply();
        }
    }

    /** Haptic tick on bubble touch (existing behaviour, now optional). */
    static boolean bubbleHaptics(Context ctx) {
        return ctx == null
                || prefs(ctx).getBoolean(KEY_BUBBLE_HAPTICS, true);
    }

    static void setBubbleHaptics(Context ctx, boolean on) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putBoolean(KEY_BUBBLE_HAPTICS, on).apply();
        }
    }

    /**
     * Floating panel width percent. Existing key: FloatingService
     * already reads "panel_w_pct" (Ui.panelWidthPx clamps 60..78),
     * so changing this takes effect without new wiring.
     */
    static int panelWidthPct(Context ctx) {
        if (ctx == null) return 78;
        return Pure.clampPanelWidthPct(
                prefs(ctx).getInt(KEY_PANEL_WIDTH_PCT, 78));
    }

    static int setPanelWidthPct(Context ctx, int pct) {
        int clean = Pure.clampPanelWidthPct(pct);
        if (ctx != null) {
            prefs(ctx).edit()
                    .putInt(KEY_PANEL_WIDTH_PCT, clean).apply();
        }
        return clean;
    }

    // ------------------------------------------------------------------
    // Launch methods (tile / bubble double-tap / long-press back /
    // volume keys). Wake-by-name delegates to WakeWordEngine.
    // NOTE: double-press power is reserved by Android and is NOT
    // offered; see SettingsActivity launch section for alternatives.
    // ------------------------------------------------------------------

    static boolean launchEnabled(Context ctx, String method) {
        String m = Pure.normalizeLaunchMethod(method);
        if (Pure.LAUNCH_WAKE_NAME.equals(m)) {
            return ctx != null && WakeWordEngine.enabled(ctx);
        }
        if (ctx == null) return Pure.defaultLaunchEnabled(m);
        return prefs(ctx).getBoolean(KEY_LAUNCH_PREFIX + m,
                Pure.defaultLaunchEnabled(m));
    }

    static void setLaunchEnabled(Context ctx, String method,
                                 boolean on) {
        if (ctx == null) return;
        String m = Pure.normalizeLaunchMethod(method);
        if (Pure.LAUNCH_WAKE_NAME.equals(m)) {
            WakeWordEngine.setEnabled(ctx, on);
            return;
        }
        prefs(ctx).edit()
                .putBoolean(KEY_LAUNCH_PREFIX + m, on).apply();
    }

    // ------------------------------------------------------------------
    // Performance / battery
    // ------------------------------------------------------------------

    /** balanced (default) / fast / battery_saver. */
    static String performanceMode(Context ctx) {
        if (ctx == null) return Pure.PERF_BALANCED;
        return Pure.normalizePerformanceMode(
                prefs(ctx).getString(KEY_PERF_MODE, Pure.PERF_BALANCED));
    }

    static String setPerformanceMode(Context ctx, String mode) {
        String clean = Pure.normalizePerformanceMode(mode);
        if (ctx != null) {
            prefs(ctx).edit().putString(KEY_PERF_MODE, clean).apply();
        }
        return clean;
    }

    static boolean reduceAnimations(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(
                KEY_REDUCE_ANIMATIONS,
                Pure.PERF_BATTERY_SAVER.equals(performanceMode(ctx)));
    }

    static void setReduceAnimations(Context ctx, boolean on) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putBoolean(KEY_REDUCE_ANIMATIONS, on).apply();
        }
    }

    /** May queued work keep running in the background (default yes). */
    static boolean backgroundWorkAllowed(Context ctx) {
        return ctx == null || prefs(ctx).getBoolean(
                KEY_BACKGROUND_WORK, true);
    }

    static void setBackgroundWorkAllowed(Context ctx, boolean on) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putBoolean(KEY_BACKGROUND_WORK, on).apply();
        }
    }

    // ------------------------------------------------------------------
    // Privacy / learning / memory
    // ------------------------------------------------------------------

    /**
     * May screenshots go to free providers? Delegated to
     * SecureKeyStore — the exact flag the engine already checks.
     */
    static boolean screenshotsToFreeProviders(Context ctx) {
        return ctx == null
                || SecureKeyStore.freeScreenshotsAllowed(ctx);
    }

    static void setScreenshotsToFreeProviders(Context ctx,
                                             boolean allowed) {
        if (ctx != null) {
            SecureKeyStore.saveFreeScreenshotsAllowed(ctx, allowed);
        }
    }

    /** Independent (cloud) voice consent — existing key. */
    static boolean voiceCloudConsent(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(
                KEY_VOICE_CONSENT, false);
    }

    static void setVoiceCloudConsent(Context ctx, boolean on) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putBoolean(KEY_VOICE_CONSENT, on).apply();
        }
    }

    /** Learn reusable skills from finished tasks (default on). */
    static boolean learningEnabled(Context ctx) {
        return ctx == null
                || prefs(ctx).getBoolean(KEY_LEARNING, true);
    }

    static void setLearningEnabled(Context ctx, boolean on) {
        if (ctx != null) {
            prefs(ctx).edit().putBoolean(KEY_LEARNING, on).apply();
        }
    }

    /** Keep the short local conversation context (default on). */
    static boolean conversationMemoryEnabled(Context ctx) {
        return ctx == null || prefs(ctx).getBoolean(
                KEY_CONVERSATION_MEMORY, true);
    }

    static void setConversationMemoryEnabled(Context ctx,
                                             boolean on) {
        if (ctx != null) {
            prefs(ctx).edit()
                    .putBoolean(KEY_CONVERSATION_MEMORY, on).apply();
            if (!on) clearConversationMemory(ctx);
        }
    }

    /** Drops the stored short conversation context immediately. */
    static void clearConversationMemory(Context ctx) {
        if (ctx == null) return;
        prefs(ctx).edit().remove(KEY_ASSISTANT_CONTEXT).apply();
    }

    // ------------------------------------------------------------------
    // Preferred provider + voice settings (delegated, already live)
    // ------------------------------------------------------------------

    /**
     * Preferred provider mode: auto/kilo/ovh/gemini. Delegated to
     * SecureKeyStore.providerMode — the value ProviderRouter runs on.
     */
    static String preferredProvider(Context ctx) {
        if (ctx == null) return Pure.PROVIDER_AUTO;
        return Pure.normalizeProvider(SecureKeyStore.providerMode(ctx));
    }

    static String setPreferredProvider(Context ctx, String mode) {
        String clean = Pure.normalizeProvider(mode);
        if (ctx != null) {
            SecureKeyStore.saveProviderMode(ctx, clean);
        }
        return clean;
    }

    /** Voice settings — same JSON key MainActivity/FloatingService use. */
    static VoiceEngine.Settings voiceSettings(Context ctx) {
        if (ctx == null) return new VoiceEngine.Settings();
        String json = prefs(ctx).getString(KEY_VOICE_SETTINGS, "");
        return VoiceEngine.Settings.fromJson(json == null ? "" : json);
    }

    static void saveVoiceSettings(Context ctx,
                                  VoiceEngine.Settings settings) {
        if (ctx == null || settings == null) return;
        prefs(ctx).edit()
                .putString(KEY_VOICE_SETTINGS, settings.toJson())
                .apply();
    }

    // ==================================================================
    // Pure logic — no Android, JVM-testable (V15SettingsTest)
    // ==================================================================

    static final class Pure {
        private Pure() {}

        static final String LANG_AR = "ar";
        static final String LANG_EN = "en";

        static final String GESTURE_TAP = "tap";
        static final String GESTURE_DOUBLE_TAP = "double_tap";
        static final String GESTURE_LONG_PRESS = "long_press";
        static final String GESTURE_DRAG = "drag";
        static final String GESTURE_FLING = "fling";
        static final String[] GESTURES = {
                GESTURE_TAP, GESTURE_DOUBLE_TAP, GESTURE_LONG_PRESS,
                GESTURE_DRAG, GESTURE_FLING};

        static final String ACTION_NONE = "none";
        static final String ACTION_PANEL = "panel";
        static final String ACTION_VOICE = "voice";
        static final String ACTION_QUICK_MENU = "quick_menu";
        static final String ACTION_OPEN_APP = "open_app";
        static final String ACTION_HIDE_BUBBLE = "hide_bubble";
        static final String ACTION_STOP_TASK = "stop_task";
        static final String ACTION_MOVE = "move";
        static final String ACTION_SNAP_EDGE = "snap_edge";
        // v19 fox-in-chat gestures.
        static final String ACTION_PLAY = "play";
        static final String ACTION_CELEBRATE = "celebrate";
        static final String[] FOX_GESTURES = {
                GESTURE_TAP, GESTURE_DOUBLE_TAP,
                GESTURE_LONG_PRESS};
        static final String[] FOX_ACTIONS = {
                ACTION_PLAY, ACTION_CELEBRATE, ACTION_VOICE,
                ACTION_STOP_TASK, ACTION_NONE};

        static String defaultFoxAction(String gesture) {
            String g = normalizeGesture(gesture);
            if (GESTURE_DOUBLE_TAP.equals(g)) {
                return ACTION_CELEBRATE;
            }
            if (GESTURE_LONG_PRESS.equals(g)) return ACTION_VOICE;
            return ACTION_PLAY;
        }

        static boolean validFoxAction(String action) {
            if (action == null) return false;
            for (String a : FOX_ACTIONS) {
                if (a.equals(action)) return true;
            }
            return false;
        }

        static final String LAUNCH_TILE = "tile";
        static final String LAUNCH_BUBBLE_DOUBLE_TAP =
                "bubble_double_tap";
        static final String LAUNCH_LONG_PRESS_BACK = "long_press_back";
        static final String LAUNCH_VOLUME_KEYS = "volume_keys";
        static final String LAUNCH_WAKE_NAME = "wake_name";
        static final String[] LAUNCH_METHODS = {
                LAUNCH_TILE, LAUNCH_BUBBLE_DOUBLE_TAP,
                LAUNCH_LONG_PRESS_BACK, LAUNCH_VOLUME_KEYS,
                LAUNCH_WAKE_NAME};

        static final String PERF_BALANCED = "balanced";
        static final String PERF_FAST = "fast";
        static final String PERF_BATTERY_SAVER = "battery_saver";

        // Mirror ProviderRouter.MODE_* values (kept literal so Pure
        // stays dependency-free; a test pins them to ProviderRouter).
        static final String PROVIDER_AUTO = "auto";
        static final String PROVIDER_KILO = "kilo";
        static final String PROVIDER_OVH = "ovh";
        static final String PROVIDER_GEMINI = "gemini";

        static final int REACT_CALM = 0;
        static final int REACT_NATURAL = 1;
        static final int REACT_PLAYFUL = 2;

        static final int MAX_CUSTOM_PROMPT_CHARS = 2000;
        static final int MAX_USER_CALL_NAME_CHARS = 40;

        // ---------------- language ----------------

        /** Only ar/en exist; anything else (incl. null) -> ar. */
        static String normalizeLanguage(String raw) {
            if (raw == null) return LANG_AR;
            String s = raw.trim().toLowerCase(Locale.US);
            if (s.startsWith("en")) return LANG_EN;
            return LANG_AR;
        }

        static boolean isRtl(String language) {
            return LANG_AR.equals(normalizeLanguage(language));
        }

        // ---------------- names / prompt / email ----------------

        /**
         * What the assistant calls the user: free text, single line,
         * capped. Empty means "no special name".
         */
        static String sanitizeUserCallName(String raw) {
            if (raw == null) return "";
            String s = raw.replaceAll("\\s+", " ").trim();
            if (s.length() > MAX_USER_CALL_NAME_CHARS) {
                s = s.substring(0, MAX_USER_CALL_NAME_CHARS).trim();
            }
            return s;
        }

        /** Custom prompt: trimmed, capped, otherwise verbatim. */
        static String sanitizeCustomPrompt(String raw) {
            if (raw == null) return "";
            String s = raw.trim();
            if (s.length() > MAX_CUSTOM_PROMPT_CHARS) {
                s = s.substring(0, MAX_CUSTOM_PROMPT_CHARS).trim();
            }
            return s;
        }

        /**
         * Plausible email or "". This only guards the stored label;
         * it is not an identity proof (no OAuth happens here).
         */
        static String sanitizeEmail(String raw) {
            if (raw == null) return "";
            String s = raw.trim().toLowerCase(Locale.US);
            if (s.length() < 5 || s.length() > 254) return "";
            int at = s.indexOf('@');
            if (at <= 0 || at != s.lastIndexOf('@')) return "";
            String domain = s.substring(at + 1);
            if (!domain.contains(".")
                    || domain.startsWith(".")
                    || domain.endsWith(".")) {
                return "";
            }
            if (s.contains(" ") || s.contains("..")) return "";
            return s;
        }

        /**
         * Assembles the model system prompt from persona + language
         * + user call-name + custom prompt. The custom prompt is
         * fenced as user instructions that never override honesty/
         * safety/approval rules, so a pasted prompt cannot silently
         * turn the agent into something else.
         */
        static String buildSystemPrompt(String persona,
                                        String assistantName,
                                        String userCallName,
                                        String customPrompt,
                                        String language) {
            String lang = normalizeLanguage(language);
            String name = assistantName == null
                    ? "" : assistantName.trim();
            StringBuilder sb = new StringBuilder();
            String p = persona == null ? "" : persona.trim();
            if (!p.isEmpty()) {
                sb.append(p);
            } else if (!name.isEmpty()) {
                sb.append("شخصيتك اسمها «").append(name).append("».");
            }
            if (LANG_EN.equals(lang)) {
                appendLine(sb, "Reply in English unless the user "
                        + "writes in Arabic; keep replies short and "
                        + "natural, and never claim a result before "
                        + "verifying it.");
            } else {
                appendLine(sb, "ردّ بالعربية بلهجة شامية/أردنية "
                        + "طبيعية ما لم يكتب المستخدم بالإنجليزية؛ "
                        + "جمل قصيرة، ولا تدّعِ نتيجة قبل التحقق "
                        + "منها فعلياً.");
            }
            // v29: same language/dialect as the user, and
            // respect for every religion and belief.
            appendLine(sb, "رد دائماً بنفس لغة ولهجة "
                    + "المستخدم تلقائياً وبدّل فوراً إذا بدّلها. "
                    + "احترم كل الأديان والمعتقدات واحترام "
                    + "عدم التدين: معرفة دقيقة ومحايدة دون "
                    + "إساءة أو تبشير أو جدال أو تفضيل دين "
                    + "على دين، ومواقيت الصلاة والصوم وتواريخ "
                    + "الأعياد من بحث حي بمصدر لا من الذاكرة.");
            String call = sanitizeUserCallName(userCallName);
            if (!call.isEmpty()) {
                appendLine(sb, "نادِ المستخدم بـ«" + call
                        + "» عند الحاجة، دون إفراط في تكرار الاسم.");
            }
            String custom = sanitizeCustomPrompt(customPrompt);
            if (!custom.isEmpty()) {
                appendLine(sb, "تعليمات المستخدم المخصصة (اتبعها "
                        + "ما لم تتعارض مع الصدق والسلامة وطلب "
                        + "الموافقة قبل الأفعال الحساسة):\n" + custom);
            }
            return sb.toString().trim();
        }

        private static void appendLine(StringBuilder sb, String line) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }

        // ---------------- gestures ----------------

        static String normalizeGesture(String raw) {
            if (raw != null) {
                String s = raw.trim().toLowerCase(Locale.US);
                for (String g : GESTURES) {
                    if (g.equals(s)) return g;
                }
            }
            return GESTURE_TAP;
        }

        /**
         * Defaults match the bubble's current hard-coded behaviour
         * (tap=panel, double-tap=voice, long-press=quick menu,
         * drag=move, fling=snap to edge), so wiring these prefs in
         * changes nothing until the user customises them.
         */
        static String defaultGestureAction(String gesture) {
            String g = normalizeGesture(gesture);
            if (GESTURE_DOUBLE_TAP.equals(g)) return ACTION_VOICE;
            if (GESTURE_LONG_PRESS.equals(g)) return ACTION_QUICK_MENU;
            if (GESTURE_DRAG.equals(g)) return ACTION_MOVE;
            if (GESTURE_FLING.equals(g)) return ACTION_SNAP_EDGE;
            return ACTION_PANEL;
        }

        /** Actions a gesture may be bound to (drag/fling are physical). */
        static String[] allowedGestureActions(String gesture) {
            String g = normalizeGesture(gesture);
            if (GESTURE_DRAG.equals(g)) {
                return new String[]{ACTION_MOVE, ACTION_NONE};
            }
            if (GESTURE_FLING.equals(g)) {
                return new String[]{ACTION_SNAP_EDGE,
                        ACTION_HIDE_BUBBLE, ACTION_NONE};
            }
            return new String[]{ACTION_PANEL, ACTION_VOICE,
                    ACTION_QUICK_MENU, ACTION_OPEN_APP,
                    ACTION_HIDE_BUBBLE, ACTION_STOP_TASK, ACTION_NONE};
        }

        static boolean validGestureAction(String gesture,
                                          String action) {
            if (action == null) return false;
            for (String a : allowedGestureActions(gesture)) {
                if (a.equals(action)) return true;
            }
            return false;
        }

        static String gestureLabel(String gesture, String language) {
            boolean en = LANG_EN.equals(normalizeLanguage(language));
            String g = normalizeGesture(gesture);
            if (GESTURE_DOUBLE_TAP.equals(g)) {
                return en ? "Double tap" : "نقرة مزدوجة";
            }
            if (GESTURE_LONG_PRESS.equals(g)) {
                return en ? "Long press" : "ضغطة مطوّلة";
            }
            if (GESTURE_DRAG.equals(g)) return en ? "Drag" : "سحب";
            if (GESTURE_FLING.equals(g)) {
                return en ? "Fling" : "قذف (رمي سريع)";
            }
            return en ? "Tap" : "نقرة";
        }

        static String actionLabel(String action, String language) {
            boolean en = LANG_EN.equals(normalizeLanguage(language));
            if (action == null) return en ? "Nothing" : "لا شيء";
            switch (action) {
                case ACTION_PANEL:
                    return en ? "Open panel" : "فتح اللوحة";
                case ACTION_VOICE:
                    return en ? "Voice conversation"
                            : "محادثة صوتية";
                case ACTION_QUICK_MENU:
                    return en ? "Quick menu" : "قائمة سريعة";
                case ACTION_OPEN_APP:
                    return en ? "Open the app" : "فتح التطبيق";
                case ACTION_HIDE_BUBBLE:
                    return en ? "Hide bubble" : "إخفاء الفقاعة";
                case ACTION_STOP_TASK:
                    return en ? "Stop current task"
                            : "إيقاف المهمة الحالية";
                case ACTION_MOVE:
                    return en ? "Move bubble" : "تحريك الفقاعة";
                case ACTION_PLAY:
                    return en ? "Play with the fox"
                            : "العب مع الثعلب";
                case ACTION_CELEBRATE:
                    return en ? "Celebration move"
                            : "حركة احتفال";
                case ACTION_SNAP_EDGE:
                    return en ? "Snap to edge"
                            : "الالتصاق بطرف الشاشة";
                default:
                    return en ? "Nothing" : "لا شيء";
            }
        }

        // ---------------- launch methods ----------------

        static String normalizeLaunchMethod(String raw) {
            if (raw != null) {
                String s = raw.trim().toLowerCase(Locale.US);
                for (String m : LAUNCH_METHODS) {
                    if (m.equals(s)) return m;
                }
            }
            return LAUNCH_TILE;
        }

        /**
         * Tile + bubble double-tap are safe defaults. Long-press
         * back and volume keys need accessibility key handling and
         * can fight other apps, so they start off. Wake-by-name is
         * opt-in through its own enrollment (delegated).
         */
        static boolean defaultLaunchEnabled(String method) {
            String m = normalizeLaunchMethod(method);
            return LAUNCH_TILE.equals(m)
                    || LAUNCH_BUBBLE_DOUBLE_TAP.equals(m);
        }

        static String launchLabel(String method, String language) {
            boolean en = LANG_EN.equals(normalizeLanguage(language));
            String m = normalizeLaunchMethod(method);
            if (LAUNCH_BUBBLE_DOUBLE_TAP.equals(m)) {
                return en ? "Double-tap the bubble"
                        : "نقرة مزدوجة على الفقاعة";
            }
            if (LAUNCH_LONG_PRESS_BACK.equals(m)) {
                return en ? "Long-press Back"
                        : "ضغطة مطوّلة على زر الرجوع";
            }
            if (LAUNCH_VOLUME_KEYS.equals(m)) {
                return en ? "Volume keys together"
                        : "زرا الصوت معاً";
            }
            if (LAUNCH_WAKE_NAME.equals(m)) {
                return en ? "Call the assistant by name"
                        : "نداء الاسم بالصوت";
            }
            return en ? "Quick-settings tile"
                    : "بلاطة الإعدادات السريعة";
        }

        // ---------------- performance / mascot / provider ----------------

        static String normalizePerformanceMode(String raw) {
            if (raw != null) {
                String s = raw.trim().toLowerCase(Locale.US);
                if (PERF_FAST.equals(s)) return PERF_FAST;
                if (PERF_BATTERY_SAVER.equals(s)) {
                    return PERF_BATTERY_SAVER;
                }
            }
            return PERF_BALANCED;
        }

        static String performanceLabel(String mode, String language) {
            boolean en = LANG_EN.equals(normalizeLanguage(language));
            String m = normalizePerformanceMode(mode);
            if (PERF_FAST.equals(m)) {
                return en ? "Fast (more battery)"
                        : "سريع (بطارية أكثر)";
            }
            if (PERF_BATTERY_SAVER.equals(m)) {
                return en ? "Battery saver" : "توفير البطارية";
            }
            return en ? "Balanced" : "متوازن";
        }

        static float clampMascotSpeed(float speed) {
            if (Float.isNaN(speed) || Float.isInfinite(speed)) {
                return 1.0f;
            }
            return Math.max(0.5f, Math.min(2.0f, speed));
        }

        static int normalizeReactivity(int level) {
            return Math.max(REACT_CALM,
                    Math.min(REACT_PLAYFUL, level));
        }

        static String reactivityLabel(int level, String language) {
            boolean en = LANG_EN.equals(normalizeLanguage(language));
            switch (normalizeReactivity(level)) {
                case REACT_CALM:
                    return en ? "Calm" : "هادئة";
                case REACT_PLAYFUL:
                    return en ? "Playful" : "مرحة";
                default:
                    return en ? "Natural" : "طبيعية";
            }
        }

        /** Same clamp FloatingService/Ui apply to the panel width. */
        static int clampPanelWidthPct(int pct) {
            return Math.max(60, Math.min(78, pct));
        }

        static String normalizeProvider(String raw) {
            if (raw != null) {
                String s = raw.trim().toLowerCase(Locale.US);
                if (PROVIDER_KILO.equals(s)) return PROVIDER_KILO;
                if (PROVIDER_OVH.equals(s)) return PROVIDER_OVH;
                if (PROVIDER_GEMINI.equals(s)) return PROVIDER_GEMINI;
            }
            return PROVIDER_AUTO;
        }
    }
}

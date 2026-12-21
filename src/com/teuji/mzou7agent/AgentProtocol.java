package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java protocol between the phone agent loop and the model:
 * one JSON action per step, model auto-selection, sensitive-action
 * detection, and stuck-loop detection. No Android dependencies, so it
 * is unit-tested on a plain JVM (test/AgentTest.java).
 */
final class AgentProtocol {

    private AgentProtocol() {}

    /** One action chosen by the model for a single step. */
    static final class Action {
        String thought = "";
        String type = "";          // open_app, tap_text, tap_xy, ...
        String text = "";          // tap_text target / type_text content
        String appName = "";
        String pkg = "";
        String direction = "";     // scroll: up/down/left/right
        String question = "";      // ask_user
        String summary = "";       // done
        double x = -1, y = -1;     // percent of screen (0-100)
        double x2 = -1, y2 = -1;   // swipe end, percent
        long durationMs = 0;       // wait
        boolean needsConfirmation = false;
        /** Label of the element under tap_xy, resolved locally (v10
         *  safety guard: coordinate taps on sensitive buttons must
         *  confirm exactly like tap_text does). Not from the model. */
        String targetLabel = "";

        boolean isValid() {
            if (type.isEmpty()) return false;
            if ("tap_text".equals(type)) return !text.trim().isEmpty();
            if ("tap_xy".equals(type) || "long_press_xy".equals(type)) {
                return inPercent(x) && inPercent(y);
            }
            if ("swipe".equals(type)) {
                return inPercent(x) && inPercent(y)
                        && inPercent(x2) && inPercent(y2);
            }
            if ("type_text".equals(type) || "search".equals(type)) {
                return !text.trim().isEmpty();
            }
            if ("open_app".equals(type)) {
                return !pkg.trim().isEmpty() || !appName.trim().isEmpty();
            }
            if ("ask_user".equals(type)) return !question.trim().isEmpty();
            if ("scroll".equals(type)) {
                return direction.isEmpty() || "down".equals(direction)
                        || "up".equals(direction) || "left".equals(direction)
                        || "right".equals(direction);
            }
            if ("wait".equals(type)) return durationMs >= 0;
            return true;
        }

        private static boolean inPercent(double v) {
            return v >= 0 && v <= 100;
        }

        /** Short Arabic description for the step log / confirmation dialog. */
        String describe() {
            if ("open_app".equals(type)) {
                return "فتح تطبيق " + (!appName.isEmpty() ? appName : pkg);
            }
            if ("tap_text".equals(type)) return "الضغط على «" + text + "»";
            if ("tap_xy".equals(type)) {
                return targetLabel.isEmpty()
                        ? "الضغط عند " + Math.round(x) + "٪، "
                                + Math.round(y) + "٪"
                        : "الضغط على «" + targetLabel + "»";
            }
            if ("long_press_xy".equals(type)) {
                return targetLabel.isEmpty() ? "ضغطة طويلة على الشاشة"
                        : "ضغطة طويلة على «" + targetLabel + "»";
            }
            if ("type_text".equals(type)) {
                return "كتابة «" + ScreenDigest.redactTyped(text) + "»";
            }
            if ("paste".equals(type)) return "لصق وصف المهمة";
            if ("search".equals(type)) return "البحث عن «" + text + "»";
            if ("scroll".equals(type)) return "التمرير " + direction;
            if ("swipe".equals(type)) return "السحب على الشاشة";
            if ("back".equals(type)) return "الرجوع";
            if ("home".equals(type)) return "الشاشة الرئيسية";
            if ("recents".equals(type)) return "التطبيقات الحديثة";
            if ("wait".equals(type)) return "الانتظار";
            if ("ask_user".equals(type)) return "سؤالك: " + question;
            if ("done".equals(type)) return "إنهاء المهمة";
            return type;
        }

        String signature() {
            return type + "|" + text + "|" + pkg + "|" + appName + "|"
                    + Math.round(x) + "," + Math.round(y) + "|"
                    + Math.round(x2) + "," + Math.round(y2) + "|" + direction;
        }
    }

    /** A multi-step plan: one API call, up to ~5 expected actions (v4). */
    static final class Plan {
        String thought = "";
        final List<Action> actions = new ArrayList<Action>();
    }

    /**
     * Parses a plan reply {"thought":..,"actions":[{...},...]} and also
     * accepts the v3 single-action shape {"action":..} for robustness.
     * Invalid actions inside a plan are dropped; null if none remain.
     */
    static Plan parsePlan(String modelReply) {
        Map<String, Object> m = Json.parseFirstObject(modelReply);
        if (m == null) return null;
        Plan plan = new Plan();
        plan.thought = Json.str(m, "thought").trim();
        Object actionsObj = m.get("actions");
        if (actionsObj instanceof List) {
            for (Object item : (List<?>) actionsObj) {
                if (!(item instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Action a = actionFromMap((Map<String, Object>) item);
                if (a.isValid() && plan.actions.size() < 5) {
                    if (a.thought.isEmpty()) a.thought = plan.thought;
                    plan.actions.add(a);
                }
            }
        }
        if (plan.actions.isEmpty()) {
            Action single = actionFromMap(m);
            if (single.isValid()) {
                if (plan.thought.isEmpty()) plan.thought = single.thought;
                plan.actions.add(single);
            }
        }
        return plan.actions.isEmpty() ? null : plan;
    }

    /** Parses the model's reply robustly (clean JSON or JSON inside prose). */
    static Action parseAction(String modelReply) {
        Map<String, Object> m = Json.parseFirstObject(modelReply);
        if (m == null) return null;
        return actionFromMap(m);
    }

    private static final String[] KNOWN_ACTIONS = {
            "open_app", "tap_text", "tap_xy", "long_press_xy", "type_text", "paste",
            "search", "scroll", "swipe", "back", "home", "recents",
            "wait", "ask_user", "done",
    };

    static Action actionFromMap(Map<String, Object> m) {
        Action a = new Action();
        a.thought = Json.str(m, "thought").trim();
        a.type = Json.str(m, "action").trim().toLowerCase();
        if (a.type.isEmpty()) a.type = Json.str(m, "type").trim().toLowerCase();
        if (a.type.isEmpty()) {
            // Nested shape some free models emit (seen live from Kilo's
            // solar-mini): {"open_app":{"package":"..."}},
            // {"search":"rose.0nl"}, {"wait":1000}.
            for (String known : KNOWN_ACTIONS) {
                Object v = m.get(known);
                if (v == null) continue;
                a.type = known;
                if (v instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> inner = (Map<String, Object>) v;
                    Action nested = actionFromMap(inner);
                    nested.type = known;
                    if (nested.thought.isEmpty()) nested.thought = a.thought;
                    return nested;
                }
                if (v instanceof String) {
                    a.text = (String) v;
                    a.question = (String) v;
                    a.summary = (String) v;
                    a.appName = (String) v;
                } else if (v instanceof Number) {
                    a.durationMs = ((Number) v).longValue();
                }
                break;
            }
        }
        // Flat fields win when present; nested-string values survive.
        String flatText = Json.str(m, "text");
        if (!flatText.isEmpty()) a.text = flatText;
        String flatApp = Json.str(m, "app_name");
        if (flatApp.isEmpty()) flatApp = Json.str(m, "appName");
        if (!flatApp.isEmpty()) a.appName = flatApp;
        a.pkg = Json.str(m, "package");
        if (a.pkg.isEmpty()) a.pkg = Json.str(m, "package_name");
        a.direction = Json.str(m, "direction").trim().toLowerCase();
        String flatQuestion = Json.str(m, "question").trim();
        if (!flatQuestion.isEmpty()) a.question = flatQuestion;
        String flatSummary = Json.str(m, "summary").trim();
        if (!flatSummary.isEmpty()) a.summary = flatSummary;
        a.x = Json.num(m, "x", -1);
        a.y = Json.num(m, "y", -1);
        a.x2 = Json.num(m, "x2", -1);
        a.y2 = Json.num(m, "y2", -1);
        long flatDuration = (long) Json.num(m, "duration_ms", 0);
        if (flatDuration > 0) a.durationMs = flatDuration;
        a.needsConfirmation = Json.bool(m, "needs_confirmation")
                || Json.bool(m, "needsConfirmation");
        // Models sometimes answer coordinates as 0-1 fractions.
        if (a.x >= 0 && a.x <= 1 && a.y >= 0 && a.y <= 1
                && (a.x > 0 || a.y > 0)) {
            a.x *= 100;
            a.y *= 100;
            if (a.x2 >= 0 && a.x2 <= 1) a.x2 *= 100;
            if (a.y2 >= 0 && a.y2 <= 1) a.y2 *= 100;
        }
        return a;
    }

    // ------------------------------------------------------------------
    // Sensitive actions: always confirm locally, even if the model
    // forgot to flag them. Sending / paying / deleting / calling.
    // ------------------------------------------------------------------

    /**
     * Single tokens (after Arabic normalisation) that make a tap
     * sensitive. Token matching, not substring: «المنشورات» (posts tab)
     * and "recall" must not trigger, while «حذف الحساب» and
     * "Delete account" must. Covers send / publish / buy / pay /
     * delete / call / download / install / uninstall / subscribe /
     * transfer / logout (v10: download+uninstall were missing, so a
     * model tap on «تنزيل»/«إلغاء التثبيت» needed no confirmation).
     */
    private static final String[] SENSITIVE_TOKENS = {
            "إرسال", "ارسال", "أرسل", "ابعث", "ابعت", "ابعثها", "ابعتها",
            "أرسلها", "نشر", "انشر", "مشاركة", "شارك",
            "شراء", "اشتري", "اشترِ", "ادفع", "دفع", "الدفع",
            "حذف", "احذف", "احذفها", "حذفها", "مسح",
            "اتصال", "اتصل", "مكالمة", "تنزيل", "نزّل", "تحميل", "حمّل",
            "تثبيت", "ثبّت", "اشترك", "اشتراك", "تحويل", "حوّل", "سحب",
            "send", "post", "publish", "share", "buy", "pay", "payment",
            "checkout", "delete", "remove", "call", "download",
            "install", "uninstall", "subscribe", "transfer", "withdraw",
    };

    /** Multi-word / unambiguous phrases, matched as substrings. */
    private static final String[] SENSITIVE_PHRASES = {
            "تأكيد الطلب", "اطلب الآن", "ادفع الآن", "شراء الآن",
            "إلغاء التثبيت", "حذف الحساب", "تسجيل الخروج",
            "place order", "pay now", "buy now", "log out", "logout",
            "confirm order", "delete account",
    };

    /** True when a visible label names a sensitive action. */
    static boolean isSensitiveText(String label) {
        if (label == null) return false;
        String t = CommandParser.normalize(label);
        if (t.isEmpty()) return false;
        // «مسح ضوئي» / QR scan is not deletion.
        // (t is normalised: ئ->ي, so «ضوئي» arrives as «ضويي».)
        boolean scan = t.contains("ضويي") || t.contains("qr")
                || t.contains("scan");
        for (String phrase : SENSITIVE_PHRASES) {
            if (t.contains(CommandParser.normalize(phrase))) return true;
        }
        for (String token : t.split(" ")) {
            for (String w : SENSITIVE_TOKENS) {
                if (scan && "مسح".equals(w)) continue;
                if (token.equals(CommandParser.normalize(w))) return true;
            }
        }
        return false;
    }

    static boolean isSensitive(Action a) {
        if (a == null) return false;
        if (a.needsConfirmation) return true;
        if ("tap_text".equals(a.type)) return isSensitiveText(a.text);
        // Coordinate taps: the engine resolves the element under the
        // point into targetLabel before this check (v10 guard), so a
        // model cannot bypass confirmation by tapping «ادفع» by x/y.
        if ("tap_xy".equals(a.type) || "long_press_xy".equals(a.type)) {
            return isSensitiveText(a.targetLabel);
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Model auto-selection from GET /v1beta/models: fastest Flash that
    // supports generateContent. v4 prefers Flash-Lite (much lower latency
    // for routine agent steps) when its version is comparable, and avoids
    // image/tts/preview variants.
    // ------------------------------------------------------------------

    static String pickFastModel(List<String> modelNames,
                                 List<List<String>> supportedMethods) {
        String best = null;
        double bestScore = -1;
        for (int i = 0; i < modelNames.size(); i++) {
            String name = modelNames.get(i);
            if (name == null) continue;
            String id = name.startsWith("models/")
                    ? name.substring("models/".length()) : name;
            String low = id.toLowerCase();
            if (!low.contains("gemini") || !low.contains("flash")) continue;
            if (low.contains("image") || low.contains("tts")
                    || low.contains("embedding") || low.contains("live")
                    || low.contains("audio") || low.contains("video")) {
                continue;
            }
            List<String> methods = supportedMethods != null
                    && i < supportedMethods.size() ? supportedMethods.get(i) : null;
            if (methods != null && !methods.isEmpty()
                    && !methods.contains("generateContent")) {
                continue;
            }
            double score = versionOf(low);
            if (low.contains("lite")) score += 0.35; // fastest tier
            if (low.contains("preview") || low.contains("exp")) score -= 0.25;
            if (score > bestScore) {
                bestScore = score;
                best = id;
            }
        }
        return best;
    }

    /** Back-compat alias (v3 name). */
    static String pickFlashModel(List<String> modelNames,
                                 List<List<String>> supportedMethods) {
        return pickFastModel(modelNames, supportedMethods);
    }

    /** Extracts the first version number, e.g. gemini-3.8-flash -> 3.8. */
    private static double versionOf(String id) {
        int i = 0;
        while (i < id.length() && !Character.isDigit(id.charAt(i))) i++;
        int start = i;
        boolean dot = false;
        while (i < id.length()) {
            char c = id.charAt(i);
            if (Character.isDigit(c)) i++;
            else if (c == '.' && !dot) { dot = true; i++; }
            else break;
        }
        if (start == i) return 0;
        try {
            return Double.parseDouble(id.substring(start, i));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------
    // Stuck-loop detection: same action on an unchanged screen.
    // ------------------------------------------------------------------

    static final class LoopGuard {
        /** Recent step+screen signatures, oldest first. */
        private final java.util.List<String> window =
                new java.util.ArrayList<String>();
        private static final int WINDOW = 12;

        /**
         * How many times this exact step ran on this exact screen
         * recently. v10: window counting, not only consecutive — an
         * A-B-A-B oscillation on an unchanged screen is just as stuck
         * as A-A-A, and the old guard never fired for it.
         */
        int record(String actionSignature, String screenFingerprint) {
            String sig = actionSignature + "@" + screenFingerprint;
            window.add(sig);
            while (window.size() > WINDOW) window.remove(0);
            int count = 0;
            for (String w : window) if (w.equals(sig)) count++;
            return count;
        }

        void reset() {
            window.clear();
        }
    }
}

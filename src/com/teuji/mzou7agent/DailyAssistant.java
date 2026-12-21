package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * v22 daily assistant (pure logic): the simple everyday asks the
 * user actually says — «كم الساعة», «وين موقعي», weather, market
 * prices, conversions, calculator, notes, watchlist, paper
 * trading — classified deterministically so they answer instantly
 * instead of falling into the task engine or a dead chat reply.
 * Android execution (clock/GPS/network/torch…) lives in
 * DailyAndroid; everything here is unit-testable.
 */
final class DailyAssistant {

    private DailyAssistant() {}

    enum Kind {
        NONE, TIME, DATE, LOCATION, WEATHER, BATTERY, STORAGE,
        NETWORK, PRICES, CRYPTO, GOLD, STOCK, CURRENCY_CONVERT,
        UNIT_CONVERT, CALCULATOR, ALARM, TIMER, REMINDER,
        FLASHLIGHT, CAMERA, WIFI, BLUETOOTH, DND, CAPABILITIES,
        NOTE_ADD, NOTE_LIST, TODO_ADD, TODO_LIST, TODO_DONE,
        WATCH_ADD, WATCH_LIST, ALERT_ADD, PAPER_BUY, PAPER_SELL,
        PAPER_LIST, TRADE_ANALYSIS, BACKUP_EXPORT, SCREEN_EXPLAIN,
        TRANSLATE, SUMMARIZE
    }

    static final class Parsed {
        Kind kind = Kind.NONE;
        String arg = "";
        double amount = Double.NaN;
        String from = "";
        String to = "";
        int hour = -1;
        int minute = 0;
        int minutes = -1;
        String note = ""; // gentle typo correction
    }

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s).trim();
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(norm(n))) return true;
        }
        return false;
    }

    /** Classify a daily ask; NONE = not a daily command. */
    static Parsed parse(String raw) {
        Parsed p = new Parsed();
        if (raw == null) return p;
        // v28: analyse every word, correct dialect typos
        // («كم الشاعة» -> «كم الساعة») and answer the intent.
        TypoFix.Result fix = TypoFix.correct(raw);
        if (fix.changed()) {
            raw = fix.corrected;
            p.note = fix.noteAr();
        }
        String t = norm(raw);
        if (t.isEmpty()) return p;

        // Capabilities first («شو بتقدر تعمل»).
        if (has(t, "شو بتقدر تعمل", "شو تقدر تعمل", "شو بتعرف تعمل",
                "شو مزاياك", "شو قدراتك", "قدراتك", "مزاياك",
                "what can you do")) {
            p.kind = Kind.CAPABILITIES;
            return p;
        }
        // Time / date — the exact asks that failed before.
        if (has(t, "كم الساعه", "كم الساعة", "شو الساعه",
                "شو الساعة", "قديش الساعه", "الوقت هلا",
                "شو الوقت", "كم الوقت", "what time")) {
            p.kind = Kind.TIME;
            return p;
        }
        if (has(t, "شو تاريخ اليوم", "كم تاريخ اليوم",
                "شو اليوم", "اي يوم اليوم", "أي يوم اليوم",
                "تاريخ اليوم", "شو التاريخ")) {
            p.kind = Kind.DATE;
            return p;
        }
        if (has(t, "وين موقعي", "وين انا", "وين أنا",
                "موقعي الحالي", "وين موجود", "اين انا",
                "أين أنا", "مكاني الحالي")) {
            p.kind = Kind.LOCATION;
            return p;
        }
        if (has(t, "الطقس", "الجو اليوم", "كيف الجو",
                "درجه الحراره", "درجة الحرارة", "weather")) {
            p.kind = Kind.WEATHER;
            p.arg = afterAny(t, "طقس", "الجو في", "الجو بـ", "في");
            return p;
        }
        if (has(t, "البطاريه", "البطارية", "شحن الهاتف",
                "قديش الشحن", "كم الشحن", "نسبه الشحن")) {
            p.kind = Kind.BATTERY;
            return p;
        }
        if (has(t, "مساحه الهاتف", "مساحة الهاتف",
                "المساحه الفاضيه", "المساحة الفاضية",
                "قديش ضايل مساحه", "التخزين")) {
            p.kind = Kind.STORAGE;
            return p;
        }
        if (has(t, "حاله الشبكه", "حالة الشبكة", "الانترنت شغال",
                "الإنترنت شغال", "قوه الاشاره", "قوة الإشارة")) {
            p.kind = Kind.NETWORK;
            return p;
        }
        // Trading / market.
        if (has(t, "حلل سهم", "حلل عمله", "حلل عملة",
                "تحليل سهم", "تحليل البيتكوين", "تحليل بيتكوين",
                "رايك بسهم", "رأيك بسهم", "اشتري سهم",
                "ابيع سهم", "التداول", "تداول")) {
            p.kind = Kind.TRADE_ANALYSIS;
            p.arg = raw.trim();
            return p;
        }
        if (has(t, "محفظتي الوهميه", "محفظتي الوهمية",
                "محفظه وهميه", "محفظة وهمية", "صفقاتي الوهميه")) {
            p.kind = Kind.PAPER_LIST;
            return p;
        }
        if (has(t, "اشتري وهمي", "شراء وهمي", "بيع وهمي")) {
            p.kind = has(t, "بيع") ? Kind.PAPER_SELL : Kind.PAPER_BUY;
            p.arg = raw.trim();
            p.amount = firstNumber(t);
            return p;
        }
        if (has(t, "نبهني اذا وصل", "نبهني إذا وصل",
                "تنبيه سعر", "حط تنبيه على سعر")) {
            p.kind = Kind.ALERT_ADD;
            p.arg = raw.trim();
            p.amount = lastNumber(t);
            return p;
        }
        if (has(t, "قائمه مراقبه", "قائمة مراقبة",
                "قائمه المراقبه", "اسهمي المراقبه")) {
            p.kind = Kind.WATCH_LIST;
            return p;
        }
        if (has(t, "راقب سهم", "راقب عمله", "راقب عملة",
                "ضيف للمراقبه", "ضيف للمراقبة")) {
            p.kind = Kind.WATCH_ADD;
            p.arg = raw.trim();
            return p;
        }
        if (has(t, "سعر الذهب", "اسعار الذهب", "أسعار الذهب",
                "غرام الذهب", "اونصه الذهب", "أونصة الذهب")) {
            p.kind = Kind.GOLD;
            return p;
        }
        if (has(t, "بيتكوين", "bitcoin", "btc", "اثيريوم",
                "ethereum", "كريبتو", "عملات رقميه",
                "عملات رقمية", "سعر العملات الرقميه")) {
            // «سعر البيتكوين» etc. (but not a conversion).
            if (!has(t, "حول", "حوّل", "يساوي كم")) {
                p.kind = Kind.CRYPTO;
                p.arg = raw.trim();
                return p;
            }
        }
        if (has(t, "سعر سهم", "اسعار الاسهم", "أسعار الأسهم",
                "البورصه", "البورصة", "اسعار السوق",
                "أسعار السوق", "السوق اليوم")) {
            p.kind = Kind.STOCK;
            p.arg = raw.trim();
            return p;
        }
        if (has(t, "سعر الدولار", "سعر اليورو", "سعر الدينار",
                "سعر الريال", "سعر الجنيه", "اسعار العملات",
                "أسعار العملات", "صرف العملات")) {
            p.kind = Kind.PRICES;
            p.arg = raw.trim();
            return p;
        }
        // Conversions: «حول 100 دولار لدينار», «كم 5 كيلو بالباوند».
        Parsed conv = parseConversion(t, raw);
        if (conv != null) return conv;
        // Calculator: «احسب 15*4+3», «كم يساوي 200/8».
        if (has(t, "احسب", "حساب", "كم يساوي", "قديش يساوي")
                || looksLikeMath(t)) {
            String expr = extractMath(raw);
            if (!expr.isEmpty()) {
                p.kind = Kind.CALCULATOR;
                p.arg = expr;
                return p;
            }
        }
        // Alarm / timer / reminder.
        if (has(t, "منبه", "صحيني", "صحني", "فيقني")) {
            p.kind = Kind.ALARM;
            int[] hm = parseClockTime(t);
            if (hm != null) { p.hour = hm[0]; p.minute = hm[1]; }
            p.arg = raw.trim();
            return p;
        }
        if (has(t, "مؤقت", "تايمر", "timer")) {
            p.kind = Kind.TIMER;
            p.minutes = parseDurationMinutes(t);
            p.arg = raw.trim();
            return p;
        }
        if (has(t, "ذكرني", "ذكّرني", "تذكير")) {
            p.kind = Kind.REMINDER;
            p.minutes = parseDurationMinutes(t);
            int[] hm = parseClockTime(t);
            if (hm != null) { p.hour = hm[0]; p.minute = hm[1]; }
            p.arg = raw.trim();
            return p;
        }
        // Phone toggles.
        if (has(t, "المصباح", "الفلاش", "الكشاف", "flashlight")) {
            p.kind = Kind.FLASHLIGHT;
            p.arg = has(t, "اطفي", "أطفي", "طفي", "سكر", "سكّر",
                    "off") ? "off" : "on";
            return p;
        }
        if (has(t, "افتح الكاميرا", "شغل الكاميرا", "صور صوره",
                "صوّر صورة")) {
            p.kind = Kind.CAMERA;
            return p;
        }
        if (has(t, "الواي فاي", "الوايفاي", "wifi", "wi-fi")) {
            p.kind = Kind.WIFI;
            return p;
        }
        if (has(t, "البلوتوث", "bluetooth")) {
            p.kind = Kind.BLUETOOTH;
            return p;
        }
        if (has(t, "عدم الازعاج", "عدم الإزعاج",
                "وضع الصامت", "اسكت الهاتف")) {
            p.kind = Kind.DND;
            return p;
        }
        // Notes / todos.
        if (has(t, "ملاحظاتي", "شو ملاحظاتي", "اعرض الملاحظات")) {
            p.kind = Kind.NOTE_LIST;
            return p;
        }
        if (has(t, "سجل ملاحظه", "سجّل ملاحظة", "اكتب ملاحظه",
                "ضيف ملاحظه", "ضيف ملاحظة", "دوّن", "دون عندك")) {
            p.kind = Kind.NOTE_ADD;
            p.arg = stripPrefixes(raw,
                    "سجل ملاحظة", "سجّل ملاحظة", "اكتب ملاحظة",
                    "ضيف ملاحظة", "دوّن", "دون عندك", "ملاحظة:");
            return p;
        }
        if (has(t, "مهامي", "قائمه مهامي", "قائمة مهامي",
                "شو عندي مهام", "قائمه المهام")) {
            p.kind = Kind.TODO_LIST;
            return p;
        }
        if (has(t, "خلصت مهمه", "أنجزت مهمة", "انجزت مهمه",
                "علّم مهمه", "علم مهمة")) {
            p.kind = Kind.TODO_DONE;
            p.arg = raw.trim();
            return p;
        }
        if (has(t, "ضيف مهمه", "ضيف مهمة", "مهمه جديده",
                "مهمة جديدة", "حط بقائمه المهام")) {
            p.kind = Kind.TODO_ADD;
            p.arg = stripPrefixes(raw, "ضيف مهمة", "مهمة جديدة",
                    "حط بقائمة المهام", "مهمة:");
            return p;
        }
        if (has(t, "نسخه احتياطيه", "نسخة احتياطية",
                "صدّر محادثاتي", "صدر محادثاتي",
                "احفظ نسخه من المحادثات")) {
            p.kind = Kind.BACKUP_EXPORT;
            return p;
        }
        if (has(t, "اشرح الشاشه", "اشرح الشاشة",
                "شو على الشاشه", "شو على الشاشة",
                "اقرا الشاشه", "اقرأ الشاشة")) {
            p.kind = Kind.SCREEN_EXPLAIN;
            return p;
        }
        if (has(t, "ترجم", "ترجمة", "translate")) {
            p.kind = Kind.TRANSLATE;
            p.arg = raw.trim();
            return p;
        }
        if (has(t, "لخص", "لخّص", "تلخيص", "summarize")) {
            p.kind = Kind.SUMMARIZE;
            p.arg = raw.trim();
            return p;
        }
        return p;
    }

    private static String afterAny(String t, String... marks) {
        for (String m : marks) {
            int i = t.indexOf(norm(m));
            if (i >= 0) {
                String rest = t.substring(i + norm(m).length())
                        .trim();
                if (!rest.isEmpty() && rest.length() <= 40) {
                    return rest;
                }
            }
        }
        return "";
    }

    private static String stripPrefixes(String raw,
                                        String... prefixes) {
        String out = raw == null ? "" : raw.trim();
        for (String pre : prefixes) {
            if (norm(out).startsWith(norm(pre))) {
                out = out.substring(Math.min(out.length(),
                        pre.length())).trim();
                break;
            }
        }
        if (out.startsWith(":") || out.startsWith("：")) {
            out = out.substring(1).trim();
        }
        return out;
    }

    static double firstNumber(String t) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("[0-9]+(?:[.,][0-9]+)?").matcher(t);
        if (m.find()) {
            try {
                return Double.parseDouble(
                        m.group().replace(',', '.'));
            } catch (Exception ignored) {}
        }
        return Double.NaN;
    }

    static double lastNumber(String t) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("[0-9]+(?:[.,][0-9]+)?").matcher(t);
        double v = Double.NaN;
        while (m.find()) {
            try {
                v = Double.parseDouble(m.group().replace(',', '.'));
            } catch (Exception ignored) {}
        }
        return v;
    }

    /** «الساعة 7 ونص», «7:30», «بعد ساعة», «بعد 20 دقيقة». */
    static int[] parseClockTime(String t) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("([0-9]{1,2})[:٫]([0-9]{2})").matcher(t);
        if (m.find()) {
            int h = Integer.parseInt(m.group(1));
            int min = Integer.parseInt(m.group(2));
            if (has(t, "مساء", "المسا", "بالليل") && h < 12) h += 12;
            return new int[]{h % 24, min};
        }
        m = java.util.regex.Pattern
                .compile("الساعه\\s*([0-9]{1,2})").matcher(t);
        if (m.find()) {
            int h = Integer.parseInt(m.group(1));
            int min = has(t, "ونص", "ونصف") ? 30
                    : has(t, "وربع") ? 15 : 0;
            if (has(t, "مساء", "المسا", "بالليل") && h < 12) h += 12;
            return new int[]{h % 24, min};
        }
        return null;
    }

    static int parseDurationMinutes(String t) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("([0-9]+)\\s*(دقيقه|دقيقة|دقائق|دقايق|min)")
                .matcher(t);
        if (m.find()) return Integer.parseInt(m.group(1));
        m = java.util.regex.Pattern
                .compile("([0-9]+)\\s*(ساعه|ساعة|ساعات|hour)")
                .matcher(t);
        if (m.find()) return Integer.parseInt(m.group(1)) * 60;
        if (has(t, "بعد ساعه", "بعد ساعة")) return 60;
        if (has(t, "بعد نص ساعه", "بعد نصف ساعة")) return 30;
        if (has(t, "بعد ربع ساعه", "بعد ربع ساعة")) return 15;
        return -1;
    }

    // ------------------------------------------------ conversions

    private static final String[][] CURRENCIES = {
            {"دولار", "USD"}, {"يورو", "EUR"}, {"دينار", "JOD"},
            {"ريال", "SAR"}, {"جنيه", "EGP"}, {"درهم", "AED"},
            {"ليره", "TRY"}, {"ليرة", "TRY"}, {"شيكل", "ILS"},
            {"usd", "USD"}, {"eur", "EUR"}, {"jod", "JOD"},
            {"sar", "SAR"}, {"aed", "AED"}, {"egp", "EGP"}};

    private static Parsed parseConversion(String t, String raw) {
        boolean convertWord = has(t, "حول", "حوّل", "يساوي كم",
                "كم يساوي", "بكم", "قديش بال");
        double amount = firstNumber(t);
        // Currency pair.
        List<String> found = new ArrayList<String>();
        for (String[] c : CURRENCIES) {
            if (t.contains(norm(c[0])) && !found.contains(c[1])) {
                found.add(c[1]);
            }
        }
        if (found.size() >= 2 && !Double.isNaN(amount)
                && (convertWord || has(t, "لدينار", "لدولار",
                        "ليورو", "لريال", "لدرهم", "لجنيه"))) {
            Parsed p = new Parsed();
            p.kind = Kind.CURRENCY_CONVERT;
            p.amount = amount;
            p.from = found.get(0);
            p.to = found.get(1);
            p.arg = raw.trim();
            return p;
        }
        if (found.size() == 1 && !Double.isNaN(amount)
                && has(t, "سعر", "بكم")) {
            return null; // plain price ask, handled above
        }
        // Units (offline, exact).
        String[][] units = {
                {"كيلو", "kg"}, {"كيلومتر", "km"}, {"ميل", "mi"},
                {"متر", "m"}, {"قدم", "ft"}, {"بوصه", "in"},
                {"بوصة", "in"}, {"باوند", "lb"}, {"غرام", "g"},
                {"لتر", "l"}, {"غالون", "gal"}, {"سم", "cm"},
                {"سنتيمتر", "cm"}, {"فهرنهايت", "f"},
                {"مئويه", "c"}, {"مئوية", "c"}};
        List<String> uf = new ArrayList<String>();
        for (String[] u : units) {
            if (t.contains(norm(u[0])) && !uf.contains(u[1])) {
                uf.add(u[1]);
            }
        }
        if (uf.size() >= 2 && !Double.isNaN(amount)
                && (convertWord || has(t, "بال", "لـ", "الى",
                        "إلى"))) {
            Parsed p = new Parsed();
            p.kind = Kind.UNIT_CONVERT;
            p.amount = amount;
            p.from = uf.get(0);
            p.to = uf.get(1);
            p.arg = raw.trim();
            return p;
        }
        return null;
    }

    /** Exact offline unit conversion; NaN when unsupported pair. */
    static double convertUnit(double v, String from, String to) {
        if (from.equals(to)) return v;
        // length -> meters
        double[] len = {Double.NaN, Double.NaN};
        String[] lenU = {"m", "km", "mi", "ft", "in", "cm"};
        double[] lenF = {1, 1000, 1609.344, 0.3048, 0.0254, 0.01};
        for (int i = 0; i < lenU.length; i++) {
            if (from.equals(lenU[i])) len[0] = lenF[i];
            if (to.equals(lenU[i])) len[1] = lenF[i];
        }
        if (!Double.isNaN(len[0]) && !Double.isNaN(len[1])) {
            return v * len[0] / len[1];
        }
        // mass -> kg
        String[] massU = {"kg", "g", "lb"};
        double[] massF = {1, 0.001, 0.45359237};
        double mf = Double.NaN, mt = Double.NaN;
        for (int i = 0; i < massU.length; i++) {
            if (from.equals(massU[i])) mf = massF[i];
            if (to.equals(massU[i])) mt = massF[i];
        }
        if (!Double.isNaN(mf) && !Double.isNaN(mt)) {
            return v * mf / mt;
        }
        // volume -> liter
        if (from.equals("l") && to.equals("gal")) return v / 3.785411784;
        if (from.equals("gal") && to.equals("l")) return v * 3.785411784;
        // temperature
        if (from.equals("c") && to.equals("f")) return v * 9 / 5 + 32;
        if (from.equals("f") && to.equals("c")) return (v - 32) * 5 / 9;
        return Double.NaN;
    }

    static String unitNameAr(String u) {
        switch (u) {
            case "kg": return "كيلو";
            case "g": return "غرام";
            case "lb": return "باوند";
            case "km": return "كيلومتر";
            case "mi": return "ميل";
            case "m": return "متر";
            case "ft": return "قدم";
            case "in": return "بوصة";
            case "cm": return "سنتيمتر";
            case "l": return "لتر";
            case "gal": return "غالون";
            case "c": return "درجة مئوية";
            case "f": return "فهرنهايت";
            default: return u;
        }
    }

    // ------------------------------------------------ calculator

    static boolean looksLikeMath(String t) {
        return t.matches(".*[0-9]+\\s*[+\\-*/x×÷]\\s*[0-9]+.*");
    }

    static String extractMath(String raw) {
        if (raw == null) return "";
        String s = raw.replace('×', '*').replace('÷', '/')
                .replace('−', '-');
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("[0-9+\\-*/().% ]*[0-9][0-9+\\-*/().% ]*")
                .matcher(s);
        String best = "";
        while (m.find()) {
            String g = m.group().trim();
            if (g.length() > best.length()
                    && g.matches(".*[+\\-*/%].*")) best = g;
        }
        return best;
    }

    /** Safe arithmetic evaluator (+ - * / % parentheses). */
    static double evalMath(String expr) {
        final String s = expr == null ? "" : expr.replace(" ", "");
        final int[] pos = {0};
        double v = parseExpr(s, pos);
        if (pos[0] < s.length()) throw new IllegalArgumentException(
                "bad expr");
        return v;
    }

    private static double parseExpr(String s, int[] pos) {
        double v = parseTerm(s, pos);
        while (pos[0] < s.length()) {
            char c = s.charAt(pos[0]);
            if (c == '+') { pos[0]++; v += parseTerm(s, pos); }
            else if (c == '-') { pos[0]++; v -= parseTerm(s, pos); }
            else break;
        }
        return v;
    }

    private static double parseTerm(String s, int[] pos) {
        double v = parseFactor(s, pos);
        while (pos[0] < s.length()) {
            char c = s.charAt(pos[0]);
            if (c == '*') { pos[0]++; v *= parseFactor(s, pos); }
            else if (c == '/') { pos[0]++; v /= parseFactor(s, pos); }
            else if (c == '%') { pos[0]++; v %= parseFactor(s, pos); }
            else break;
        }
        return v;
    }

    private static double parseFactor(String s, int[] pos) {
        if (pos[0] >= s.length()) throw new IllegalArgumentException(
                "eof");
        char c = s.charAt(pos[0]);
        if (c == '(') {
            pos[0]++;
            double v = parseExpr(s, pos);
            if (pos[0] < s.length() && s.charAt(pos[0]) == ')') {
                pos[0]++;
            }
            return v;
        }
        if (c == '-') { pos[0]++; return -parseFactor(s, pos); }
        if (c == '+') { pos[0]++; return parseFactor(s, pos); }
        int start = pos[0];
        while (pos[0] < s.length()
                && (Character.isDigit(s.charAt(pos[0]))
                        || s.charAt(pos[0]) == '.')) {
            pos[0]++;
        }
        if (start == pos[0]) throw new IllegalArgumentException(
                "num");
        return Double.parseDouble(s.substring(start, pos[0]));
    }

    static String fmtNum(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "—";
        if (v == Math.floor(v) && Math.abs(v) < 1e15) {
            return String.format(Locale.US, "%,.0f", v);
        }
        String s = String.format(Locale.US, "%,.4f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ------------------------------------------------ clock text

    private static final String[] DAYS = {"الأحد", "الاثنين",
            "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت"};
    private static final String[] MONTHS = {"كانون الثاني",
            "شباط", "آذار", "نيسان", "أيار", "حزيران", "تموز",
            "آب", "أيلول", "تشرين الأول", "تشرين الثاني",
            "كانون الأول"};

    static String timeAr(Calendar cal) {
        int h = cal.get(Calendar.HOUR_OF_DAY);
        int m = cal.get(Calendar.MINUTE);
        String period = h < 5 ? "الفجر" : h < 12 ? "الصباح"
                : h < 17 ? "الظهر/العصر" : h < 20 ? "المسا"
                : "الليل";
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return "الساعة هلا " + h12 + ":"
                + String.format(Locale.US, "%02d", m)
                + " " + period + " (بتوقيت هاتفك).";
    }

    static String dateAr(Calendar cal) {
        return "اليوم " + DAYS[cal.get(Calendar.DAY_OF_WEEK) - 1]
                + "، " + cal.get(Calendar.DAY_OF_MONTH) + " "
                + MONTHS[cal.get(Calendar.MONTH)] + " "
                + cal.get(Calendar.YEAR) + ".";
    }

    // ------------------------------------------------ trading

    static String riskAr() {
        return "تنبيه: هاد تحليل ومعلومات بس، مو نصيحة مالية "
                + "ولا وعد ربح. السوق بيتحرك بسرعة وممكن تخسر، "
                + "فلا تحط مال ما بتتحمل خسارته، وأي صفقة بمال "
                + "حقيقي ما بتنفذ إلا بتأكيدك الصريح لكل صفقة.";
    }

    /** Paper position P/L percent; NaN on bad input. */
    static double paperPnlPercent(double entry, double now,
                                  boolean isBuy) {
        if (entry <= 0 || now <= 0) return Double.NaN;
        double pct = (now - entry) / entry * 100.0;
        return isBuy ? pct : -pct;
    }

    static boolean alertHit(double price, double target,
                            boolean above) {
        if (Double.isNaN(price) || Double.isNaN(target)) {
            return false;
        }
        return above ? price >= target : price <= target;
    }

    // ------------------------------------------------ capabilities

    static String capabilitiesAr() {
        return "أنا وكيلك العام، احكيلي بصياغتك الطبيعية وبنفّذ:\n"
                + "• مهام داخل التطبيقات: فتح، بحث، كتابة كبسة "
                + "كبسة، مونتاج، رسم، برمجة يدوية، لعب، تنزيل "
                + "التطبيق الصحيح، دخول Google للمنصات.\n"
                + "• يومي سريع: «كم الساعة»، «وين موقعي»، "
                + "الطقس، البطارية والمساحة، منبه ومؤقت وتذكير، "
                + "مصباح وكاميرا وواي فاي وبلوتوث.\n"
                + "• مال وسوق: أسعار عملات وذهب وكريبتو وأسهم "
                + "حية بمصدرها ووقتها، تحويل عملات ووحدات، "
                + "حاسبة، قائمة مراقبة وتنبيهات أسعار ومحفظة "
                + "وهمية وتحليل مع المخاطر — بلا وعود ربح.\n"
                + "• عقل ومحادثة: أسئلة عامة، تلخيص، ترجمة، "
                + "كتابة رسائل وإيميلات، شرح كود وكتابته، بحث "
                + "ويب للمعلومات الحديثة، تحليل صورة وفيديو "
                + "وشاشة.\n"
                + "• تنظيم: ملاحظات وقوائم مهام وتذكيرات، "
                + "محادثات محفوظة بالشريط الجانبي، نسخة "
                + "احتياطية وتصدير.\n"
                + "• صوت: محادثة صوتية خاصة بالتطبيق ونداء "
                + "بالاسم.\n"
                + "جرّب تقول أي وحدة منهن بصوتك أو كتابة.";
    }
}

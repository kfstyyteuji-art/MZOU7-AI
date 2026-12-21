package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * v30 data analysis + defensive security brain, by natural
 * speech only. Defensive only: link/file suspicion checks,
 * data statistics and charts, security posture. No hacking,
 * no offensive tooling, ever. Pure Java, unit-tested.
 */
final class ShieldLogic {

    private ShieldLogic() {}

    enum Action { NONE, DATA, LINK, FILE, STATUS, BACKUP,
            RESTORE }

    private static boolean any(String t, String... keys) {
        for (String k : keys) if (t.contains(k)) return true;
        return false;
    }

    static Action detect(String raw) {
        String t = " " + CommandParser.normalize(raw) + " ";
        if (any(t, "احتياطي", "باك اب", "backup")) {
            if (any(t, "استعيد", "استعاده", "رجع", "استرجع",
                    "restore")) return Action.RESTORE;
            return Action.BACKUP;
        }
        if (any(t, "حلل البيانات", "تحليل البيانات",
                "حلل الجدول", "حلل الارقام", "احصائيات",
                "رسم بياني", "استنتاجات", "حلل هالبيانات",
                "حلل لي البيانات")) {
            return Action.DATA;
        }
        boolean hasUrl = raw != null
                && (raw.contains("http://")
                        || raw.contains("https://")
                        || raw.contains("www."));
        if (hasUrl && any(t, "افحص", "امن", "امان", "مشبوه",
                "رابط", "تحقق", "شوف")) {
            return Action.LINK;
        }
        if (any(t, "افحص الملف", "الملف امن", "ملف مشبوه")) {
            return Action.FILE;
        }
        if (any(t, "حمايه المنصه", "امان المنصه",
                "وضع الحمايه", "حاله الحمايه", "نظام الحمايه",
                "طور الحمايه", "قوي الحمايه")) {
            return Action.STATUS;
        }
        return Action.NONE;
    }

    static String extractUrl(String raw) {
        if (raw == null) return "";
        for (String w : raw.split("\\s+")) {
            String s = w.trim();
            if (s.startsWith("http://")
                    || s.startsWith("https://")
                    || s.startsWith("www.")) {
                return s.replaceAll("[،؛؟.!]+$", "");
            }
        }
        return "";
    }

    // ---- defensive link check -------------------------------

    static final class Verdict {
        int score; // 0 safe .. 100 very suspicious
        final List<String> reasons = new ArrayList<String>();
        String levelAr() {
            if (score >= 60) return "مشبوه جداً، لا تفتحه";
            if (score >= 35) return "مشبوه، انتبه";
            if (score >= 15) return "فيه علامات تستحق الحذر";
            return "ما بيّن عليه علامات خطر واضحة";
        }
    }

    static Verdict checkUrl(String url) {
        Verdict v = new Verdict();
        String u = url == null ? "" : url.trim();
        String low = u.toLowerCase(Locale.ROOT);
        String host = low.replaceFirst("^https?://", "")
                .replaceFirst("^www\\.", "");
        int slash = host.indexOf('/');
        if (slash >= 0) host = host.substring(0, slash);
        int at = host.lastIndexOf('@');
        if (at >= 0) {
            v.score += 45;
            v.reasons.add("فيه @ قبل اسم الموقع، خدعة "
                    + "معروفة لإخفاء الوجهة الحقيقية");
            host = host.substring(at + 1);
        }
        if (low.startsWith("http://")) {
            v.score += 20;
            v.reasons.add("اتصال غير مشفّر http مش https");
        }
        if (host.matches("\\d+\\.\\d+\\.\\d+\\.\\d+.*")) {
            v.score += 35;
            v.reasons.add("الوجهة رقم IP مباشر مش اسم موقع");
        }
        if (host.contains("xn--")) {
            v.score += 30;
            v.reasons.add("اسم موقع مرمّز punycode، ممكن "
                    + "يقلّد موقعاً معروفاً بحروف شبيهة");
        }
        String[] parts = host.split("\\.");
        if (parts.length >= 5) {
            v.score += 15;
            v.reasons.add("نطاقات فرعية كثيرة (" + parts.length
                    + ") لإخفاء الموقع الحقيقي");
        }
        String[] brands = {"paypa1", "g00gle", "goog1e",
                "instagran", "faceb00k", "whatsap1", "arnazon",
                "micros0ft", "app1e", "netf1ix", "binanse",
                "te1egram"};
        for (String b : brands) {
            if (host.contains(b)) {
                v.score += 50;
                v.reasons.add("الاسم يقلّد علامة معروفة: "
                        + b);
            }
        }
        String[] shorteners = {"bit.ly", "tinyurl.com", "t.co",
                "goo.gl", "rb.gy", "cutt.ly", "shorturl"};
        for (String s : shorteners) {
            if (host.equals(s) || host.endsWith("." + s)) {
                v.score += 15;
                v.reasons.add("رابط مختصر بيخفي الوجهة "
                        + "النهائية");
            }
        }
        String[] badTld = {".zip", ".mov", ".top", ".xyz",
                ".click", ".loan", ".work", ".gq", ".tk",
                ".ml", ".cf"};
        for (String s : badTld) {
            if (host.endsWith(s)) {
                v.score += 15;
                v.reasons.add("امتداد موقع يكثر بعمليات "
                        + "الاحتيال: " + s);
            }
        }
        if (u.length() > 120) {
            v.score += 10;
            v.reasons.add("رابط طويل جداً (" + u.length()
                    + " حرف)");
        }
        if (low.contains("%25") || low.contains("..%2f")
                || low.contains("login") && v.score > 0) {
            v.score += 10;
            v.reasons.add("فيه ترميز/كلمات دخول مريبة "
                    + "بالرابط");
        }
        if (v.score > 100) v.score = 100;
        if (v.reasons.isEmpty()) {
            v.reasons.add("https واسم موقع عادي بلا علامات "
                    + "تقليد أو إخفاء. هاد فحص علامات، مش "
                    + "ضمان كامل؛ لا تدخل كلمة سرك إلا "
                    + "بالموقع الرسمي اللي كاتبه بنفسك");
        }
        return v;
    }

    static Verdict checkFileName(String name) {
        Verdict v = new Verdict();
        String n = name == null ? ""
                : name.toLowerCase(Locale.ROOT);
        if (n.matches(".*\\.(pdf|jpg|png|docx?|xlsx?)"
                + "\\.(exe|apk|bat|scr|js|vbs|jar|msi)$")) {
            v.score += 60;
            v.reasons.add("امتداد مزدوج متنكّر بشكل مستند/"
                    + "صورة وهو ملف تنفيذي");
        } else if (n.matches(".*\\.(exe|bat|scr|vbs|msi"
                + "|ps1|com|pif)$")) {
            v.score += 40;
            v.reasons.add("ملف تنفيذي ويندوز، لا تشغّله "
                    + "إلا من مصدر رسمي متأكد منه");
        } else if (n.endsWith(".apk")) {
            v.score += 20;
            v.reasons.add("ملف تثبيت أندرويد: ثبّت فقط إذا "
                    + "من مصدر تعرفه وتثق فيه");
        }
        if (v.reasons.isEmpty()) {
            v.reasons.add("اسم الملف وامتداده عاديين ظاهرياً");
        }
        return v;
    }

    // ---- data analysis --------------------------------------

    static final class Column {
        String name;
        final List<Double> nums = new ArrayList<Double>();
        final Map<String, Integer> cats =
                new HashMap<String, Integer>();
    }

    static final class Analysis {
        int rows;
        final List<Column> columns = new ArrayList<Column>();
        String reportAr = "";
        String chartHtml = "";
    }

    /** Extract a CSV-ish block (comma/semicolon/tab rows). */
    static String extractData(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        for (String line : raw.split("\n")) {
            String s = line.trim();
            if ((s.contains(",") || s.contains(";")
                    || s.contains("\t"))
                    && s.matches(".*\\d.*")) {
                out.append(s).append("\n");
            }
        }
        return out.toString().trim();
    }

    static Analysis analyze(String data) {
        Analysis a = new Analysis();
        String[] lines = data.trim().split("\n");
        if (lines.length < 2) return a;
        String sep = lines[0].contains("\t") ? "\t"
                : lines[0].contains(";") ? ";" : ",";
        String[] head = lines[0].split(
                java.util.regex.Pattern.quote(sep), -1);
        boolean header = false;
        for (String h : head) {
            if (!isNumber(h.trim())) header = true;
        }
        int cols = head.length;
        for (int i = 0; i < cols; i++) {
            Column c = new Column();
            c.name = header ? head[i].trim()
                    : "عمود " + (i + 1);
            a.columns.add(c);
        }
        for (int r = header ? 1 : 0; r < lines.length; r++) {
            String[] cells = lines[r].split(
                    java.util.regex.Pattern.quote(sep), -1);
            if (cells.length < 1) continue;
            a.rows++;
            for (int i = 0; i < cols && i < cells.length; i++) {
                String cell = cells[i].trim();
                Column c = a.columns.get(i);
                if (isNumber(cell)) {
                    c.nums.add(Double.parseDouble(
                            cell.replace(",", "")));
                } else if (!cell.isEmpty()) {
                    Integer n = c.cats.get(cell);
                    c.cats.put(cell, n == null ? 1 : n + 1);
                }
            }
        }
        StringBuilder rep = new StringBuilder();
        rep.append("حللت ").append(a.rows).append(" صف و")
                .append(cols).append(" عمود.\n");
        Column chartCol = null;
        for (Column c : a.columns) {
            if (c.nums.size() >= 2) {
                if (chartCol == null) chartCol = c;
                List<Double> sorted =
                        new ArrayList<Double>(c.nums);
                Collections.sort(sorted);
                double sum = 0;
                for (double d : c.nums) sum += d;
                double avg = sum / c.nums.size();
                double median = sorted.get(sorted.size() / 2);
                int half = c.nums.size() / 2;
                double first = 0, second = 0;
                for (int i = 0; i < half; i++) {
                    first += c.nums.get(i);
                }
                for (int i = half; i < c.nums.size(); i++) {
                    second += c.nums.get(i);
                }
                double fAvg = half == 0 ? avg : first / half;
                double sAvg = (c.nums.size() - half) == 0
                        ? avg : second / (c.nums.size() - half);
                String trend = sAvg > fAvg * 1.05 ? "صاعد"
                        : sAvg < fAvg * 0.95 ? "نازل" : "مستقر";
                rep.append("- ").append(c.name)
                        .append(": مجموع ").append(fmt(sum))
                        .append("، متوسط ").append(fmt(avg))
                        .append("، وسيط ").append(fmt(median))
                        .append("، أقل ").append(fmt(sorted.get(0)))
                        .append("، أعلى ")
                        .append(fmt(sorted.get(
                                sorted.size() - 1)))
                        .append("، الاتجاه ").append(trend)
                        .append(".\n");
            } else if (!c.cats.isEmpty()) {
                String top = "";
                int topN = 0;
                for (Map.Entry<String, Integer> e
                        : c.cats.entrySet()) {
                    if (e.getValue() > topN) {
                        topN = e.getValue();
                        top = e.getKey();
                    }
                }
                rep.append("- ").append(c.name)
                        .append(": ").append(c.cats.size())
                        .append(" قيمة مختلفة، الأكثر تكراراً «")
                        .append(top).append("» (")
                        .append(topN).append(" مرة).\n");
            }
        }
        rep.append("استنتاج: الأرقام فوق من بياناتك نفسها، "
                + "والاتجاه مقارنة النصف الأول بالثاني. "
                + "الرسم البياني جاهز للمعاينة.");
        a.reportAr = rep.toString();
        if (chartCol != null) {
            a.chartHtml = chartHtml(chartCol);
        }
        return a;
    }

    private static boolean isNumber(String s) {
        if (s == null || s.isEmpty()) return false;
        try {
            Double.parseDouble(s.replace(",", ""));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String fmt(double d) {
        if (d == Math.floor(d) && Math.abs(d) < 1e15) {
            return String.valueOf((long) d);
        }
        return String.format(Locale.ROOT, "%.2f", d);
    }

    /** Self-contained bar chart, no external libraries. */
    static String chartHtml(Column c) {
        double max = 0;
        for (double d : c.nums) max = Math.max(max, d);
        if (max <= 0) max = 1;
        StringBuilder bars = new StringBuilder();
        int i = 0;
        for (double d : c.nums) {
            int h = (int) Math.round(d / max * 100);
            bars.append("<div class=b title=\"").append(fmt(d))
                    .append("\"><i style=\"height:")
                    .append(Math.max(h, 1)).append("%\"></i>")
                    .append("<span>").append(++i)
                    .append("</span></div>");
        }
        return "<!DOCTYPE html><html lang=\"ar\" dir=\"rtl\">"
                + "<head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width="
                + "device-width,initial-scale=1\"><title>"
                + "تحليل بيانات MZOU/7</title><style>"
                + "body{font-family:system-ui;background:#fff;"
                + "color:#111;margin:20px}"
                + "@media(prefers-color-scheme:dark){body{"
                + "background:#000;color:#f5f5f5}}"
                + ".chart{display:flex;align-items:flex-end;"
                + "gap:6px;height:320px;border-bottom:2px solid "
                + "#888}.b{flex:1;display:flex;flex-direction:"
                + "column;justify-content:flex-end;height:100%;"
                + "text-align:center}.b i{display:block;"
                + "background:#111;border-radius:6px 6px 0 0}"
                + "@media(prefers-color-scheme:dark){.b i{"
                + "background:#f5f5f5}}span{font-size:12px;"
                + "padding:4px}</style></head><body><h2>"
                + escape(c.name) + "</h2><div class=chart>"
                + bars + "</div><p>كل عمود قيمة من بياناتك، "
                + "والارتفاع نسبة لأعلى قيمة ("
                + fmt(max) + ").</p></body></html>";
    }

    static String escape(String s) {
        return s == null ? "" : s.replace("&", "&amp;")
                .replace("<", "&lt;").replace(">", "&gt;");
    }
}

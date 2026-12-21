package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * v20 installed-first rule (pure logic). The user said «افتح
 * لعبة شاحنات والعبها وخلص أول مهمة» with a truck game already
 * installed, and the agent opened Google Play and searched.
 * Any «افتح X» searches installed apps first — by name,
 * category and synonyms (شاحنات = truck) — opens the closest
 * match and plays/executes. The store is only for when nothing
 * matching is installed, or he explicitly asks to download.
 */
final class InstalledFirst {

    private InstalledFirst() {}

    // Arabic category -> English label/package tokens.
    private static final String[][] SYNONYMS = {
        {"شاحنات", "truck trucks lorry simulator driving"},
        {"شاحنه", "truck lorry"},
        {"سيارات", "car cars racing drive driving"},
        {"سباق", "racing race car drift"},
        {"كره قدم", "football soccer fifa"},
        {"كرة قدم", "football soccer fifa"},
        {"طيارات", "flight plane airplane pilot"},
        {"طائرات", "flight plane airplane pilot"},
        {"قطارات", "train railway"},
        {"دراجات", "moto motorcycle bike racing"},
        {"موتورات", "moto motorcycle"},
        {"قنص", "sniper shooting"},
        {"حرب", "war battle shooting fps"},
        {"زومبي", "zombie"},
        {"مزرعه", "farm farming"},
        {"طبخ", "cooking kitchen chef"},
        {"رسم", "draw drawing paint sketch"},
        {"مونتاج", "video editor capcut"},
        {"موسيقى", "music player"},
        {"صور", "photo gallery camera"},
        {"العاب", "game games"},
        {"لعبه", "game"},
    };

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s);
    }

    /** Explicit download request: only then the store is right. */
    static boolean wantsDownload(String raw) {
        String t = " " + norm(raw) + " ";
        return t.contains(" نزل ") || t.contains(" نزلي ")
                || t.contains(" تنزيل ") || t.contains(" ثبت ")
                || t.contains(" تثبيت ") || t.contains(" حمل ")
                || t.contains(" تحميل ") || t.contains(" download ")
                || t.contains(" install ")
                || t.contains(" من المتجر ")
                || t.contains(" جوجل بلاي ")
                || t.contains(" google play ");
    }

    /** Target phrase of «افتح لعبة شاحنات والعبها…» -> «لعبة شاحنات». */
    static String parseTarget(String raw) {
        String t = norm(raw);
        t = t.replaceAll("^(افتحلي|افتحي|افتح|شغللي|شغلي|شغل|العب) ",
                "");
        // Cut trailing play/finish clauses.
        String[] cuts = {" والعبها", " والعب", " العبها",
                " وخلص", " واكمل", " وكمل", " وانهي",
                " اول مهمه", " أول مهمة"};
        for (String cut : cuts) {
            int i = t.indexOf(norm(cut));
            if (i > 0) t = t.substring(0, i);
        }
        return t.trim();
    }

    static List<String> queryTokens(String target) {
        List<String> out = new ArrayList<String>();
        String t = norm(target);
        for (String token : t.split(" ")) {
            String clean = CommandParser.stripAl(token);
            if (clean.length() >= 2 && !out.contains(clean)) {
                out.add(clean);
            }
        }
        for (String[] pair : SYNONYMS) {
            if (t.contains(norm(pair[0]))) {
                for (String en : pair[1].split(" ")) {
                    if (!out.contains(en)) out.add(en);
                }
            }
        }
        return out;
    }

    /** Score an installed app against the target; 0 = no match. */
    static int score(String label, String pkg, String target) {
        String labelN = norm(label);
        String labelNoAl = CommandParser.stripAl(labelN);
        String pkgN = pkg == null ? "" : pkg.toLowerCase();
        String t = CommandParser.stripAl(norm(target));
        if (t.isEmpty()) return 0;
        if (labelN.equals(t) || labelNoAl.equals(t)) return 100;
        int best = 0;
        if (labelNoAl.contains(t) || t.contains(labelNoAl)
                && labelNoAl.length() >= 3) {
            best = Math.max(best, 80);
        }
        for (String token : queryTokens(target)) {
            if (token.length() < 3) continue;
            if (labelNoAl.contains(token)) {
                best = Math.max(best, token.equals("game")
                        || token.equals("games") ? 20 : 65);
            } else if (pkgN.contains(token)) {
                best = Math.max(best, token.equals("game")
                        || token.equals("games") ? 15 : 55);
            }
        }
        return best;
    }

    static final class Match {
        String label;
        String pkg;
        int score;
    }

    /** Ranked installed matches, best first (score >= 50). */
    static List<Match> rank(List<String[]> labelPkg, String target) {
        List<Match> out = new ArrayList<Match>();
        if (labelPkg == null) return out;
        for (String[] pair : labelPkg) {
            int s = score(pair[0], pair[1], target);
            if (s >= 50) {
                Match m = new Match();
                m.label = pair[0];
                m.pkg = pair[1];
                m.score = s;
                out.add(m);
            }
        }
        Collections.sort(out, new Comparator<Match>() {
            @Override public int compare(Match a, Match b) {
                return b.score - a.score;
            }
        });
        return out;
    }

    static String announceAr(List<Match> matches, String target) {
        if (matches == null || matches.isEmpty()) {
            return "ما لقيت «" + target + "» مثبت عندك، فما "
                    + "رحت للمتجر لحالي. إذا بدك أنزّلها قل "
                    + "«نزّلها» وبفتح المتجر.";
        }
        StringBuilder sb = new StringBuilder("لقيتها مثبتة: «")
                .append(matches.get(0).label)
                .append("»، بفتحها وبكمل.");
        if (matches.size() > 1) {
            sb.append(" وفي كمان: ");
            for (int i = 1; i < Math.min(4, matches.size()); i++) {
                if (i > 1) sb.append("، ");
                sb.append(matches.get(i).label);
            }
            sb.append(" — اخترت الأقرب، قل اسم ثانية إذا بدك غيرها.");
        }
        return sb.toString();
    }

    static String instructionAr() {
        return "قاعدة المثبت أولاً: أي «افتح X» ابحث أولاً في "
                + "التطبيقات المثبتة بالاسم والفئة والمرادفات "
                + "(شاحنات=truck) وافتح المطابق ونفّذ/العب. "
                + "ممنوع فتح Google Play أو البحث بالمتجر إذا "
                + "في مثبت مطابق؛ المتجر فقط إذا لا مثبت فعلاً "
                + "أو طلب تنزيلاً صراحة. إذا تعددت المطابقات "
                + "اختر الأقرب واذكر اسمها.";
    }
}

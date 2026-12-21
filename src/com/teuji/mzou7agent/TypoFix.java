package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v28 dialect typo understanding: every word is analysed and
 * mentally corrected before answering, so «كم الشاعة» is
 * understood as «كم الساعة» and answered on the intent, with
 * the correction shown gently only when a word really changed.
 * Pure logic, unit-tested. Names/usernames (rose.0nl, @x) and
 * numbers are never touched, and a word is only corrected when
 * it is a known dialect typo or one edit away from a common
 * command word — never a wild guess.
 */
final class TypoFix {

    private TypoFix() {}

    static final class Result {
        String corrected = "";
        final List<String[]> changes = new ArrayList<String[]>();
        boolean changed() { return !changes.isEmpty(); }
        /** «قصدك الساعة؟» — gentle, only when needed. */
        String noteAr() {
            if (changes.isEmpty()) return "";
            StringBuilder sb = new StringBuilder("قصدك ");
            for (int i = 0; i < changes.size(); i++) {
                if (i > 0) sb.append(" و");
                sb.append(changes.get(i)[1]);
            }
            return sb.append("؟ ").toString();
        }
    }

    // Known dialect/typo spellings -> intended word.
    private static final String[][] KNOWN = {
            {"الشاعه", "الساعة"}, {"شاعه", "ساعة"},
            
            {"انستغرام", "إنستغرام"}, {"انستقرام", "إنستغرام"},
            {"انستا", "إنستغرام"}, {"يوتيب", "يوتيوب"},
            {"وتساب", "واتساب"},
            {"واتس", "واتساب"}, {"تلغرام", "تيليغرام"},
            {"تليغرام", "تيليغرام"}, {"فيس بوك", "فيسبوك"},
            {"كاب كات", "CapCut"}, {"كابكت", "CapCut"},
            {"ريبلات", "Replit"}, {"ريبلت", "Replit"},
            {"منهاج", "مونتاج"},
            {"تنمتجلي", "منتج لي"}, {"منتجلي", "منتج لي"},
            {"برمجلي", "برمج لي"}, {"ارسملي", "ارسم لي"},
            {"افتحلي", "افتح لي"}, {"ابحثلي", "ابحث لي"},
            {"العبلي", "العب لي"}, {"شغللي", "شغّل لي"},
            {"طقش", "طقس"}, {"الطقش", "الطقس"},
            
            
            {"تاريح", "تاريخ"},
            {"منبة", "منبه"},
            {"شاحناط", "شاحنات"},
            {"محادته", "محادثة"},
            
            {"تطيبق", "تطبيق"},
            
            {"فديو", "فيديو"}, 
            {"دهب", "ذهب"}, {"الدهب", "الذهب"},
            {"ظولار", "دولار"},
    };

    // Common command vocabulary for one-edit fuzzy correction.
    private static final String[] VOCAB = {
            "تاريخ", "اليوم", "طقس", "الطقس",
            "بطارية", "البطارية", "موقعي", "وين", "كم", "قديش",
            "افتح", "ابحث", "ارسم", "برمج", "منتج", "العب",
            "شغّل", "سكر", "نزّل", "ابعت", "اتصل", "ذكّرني",
            "منبه", "مؤقت", "تذكير", "إنستغرام", "يوتيوب",
            "واتساب", "تيليغرام", "تيك", "توك", "فيسبوك",
            "لعبة", "ألعاب", "شاحنات", "سيارات", "كرة", "قدم",
            "فيديو", "فيديوهات", "صورة", "صور", "أغنية",
            "سعر", "ذهب", "دولار", "يورو", "دينار", "بيتكوين",
            "محادثة", "صوتية", "تطبيق", "تطبيقات", "مشروع",
            "جديد", "رسم", "برمجة", "مونتاج", "كود", "لعبة",
            "حساب", "متابعين", "رونالدو", "كريستيانو",
            "مرحبا", "كيفك", "شكرا", "بحبك", "زهقان", "تعبان",
            "افصل", "اطفي", "شغل", "الستارة", "السماعة",
            "السريعة", "الشبكة", "الإعدادات", "بلوتوث",
            "البلوتوث", "الطيران", "المصباح", "السطوع",
            "الإشعارات", "الخيارات", "البلاطات", "الجهاز",
    };

    private static final String[] EXACT = {
            "ساعة", "الساعة", "الستارة", "السماعة", "السريعة",
            "الشبكة", "الإعدادات", "الإشعارات", "افصل",
            "اطفي", "البلوتوث", "الطيران", "المصباح",
            "السطوع", "الخيارات", "البلاطات",
    };

    static Result correct(String raw) {
        Result r = new Result();
        if (raw == null) return r;
        String[] words = raw.trim().split("\\s+");
        StringBuilder out = new StringBuilder();
        for (String w : words) {
            if (w.isEmpty()) continue;
            String fixed = fixWord(w);
            if (!fixed.equals(w)) {
                r.changes.add(new String[]{w, fixed});
            }
            if (out.length() > 0) out.append(' ');
            out.append(fixed);
        }
        r.corrected = out.toString();
        return r;
    }

    private static String fixWord(String w) {
        // Never touch usernames, numbers, latin names.
        if (w.contains("@") || w.contains(".")
                || w.contains("_") || hasDigit(w)
                || isLatin(w)) {
            return w;
        }
        String n = CommandParser.normalize(w);
        for (String[] pair : KNOWN) {
            String pn = CommandParser.normalize(pair[0]);
            if ((n.equals(pn) || n.equals("ال" + pn))
                    && !w.equals(pair[1])) {
                if (n.startsWith("ال")
                        && !CommandParser.normalize(pair[1])
                                .startsWith("ال")) {
                    return "ال" + pair[1];
                }
                return pair[1];
            }
        }
        // Already a correct word -> keep as written. These
        // are never fuzzy targets (الستارة must not become
        // الساعة), only exact-match protection.
        for (String v : EXACT) {
            if (n.equals(CommandParser.normalize(v))) return w;
        }
        for (String v : VOCAB) {
            if (n.equals(CommandParser.normalize(v))) return w;
        }
        if (n.length() < 4) return w;
        String best = null;
        int bestDist = Integer.MAX_VALUE;
        for (String v : VOCAB) {
            String vn = CommandParser.normalize(v);
            if (Math.abs(vn.length() - n.length()) > 1) continue;
            int d = editDistance(n, vn);
            if (d < bestDist) {
                bestDist = d;
                best = v;
            }
        }
        int allowed = n.length() >= 7 ? 2 : 1;
        if (best != null && bestDist <= allowed
                && bestDist > 0) {
            // Keep a leading «ال» the user wrote if the vocab
            // word lacks it, and vice versa is already exact.
            if (n.startsWith("ال")
                    && !CommandParser.normalize(best)
                            .startsWith("ال")) {
                return "ال" + best;
            }
            return best;
        }
        return w;
    }

    private static boolean hasDigit(String w) {
        for (int i = 0; i < w.length(); i++) {
            if (Character.isDigit(w.charAt(i))) return true;
        }
        return false;
    }

    private static boolean isLatin(String w) {
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                return true;
            }
        }
        return false;
    }

    static int editDistance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1)
                        ? 0 : 1;
                d[i][j] = Math.min(
                        Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1),
                        d[i - 1][j - 1] + cost);
            }
        }
        return d[a.length()][b.length()];
    }
}

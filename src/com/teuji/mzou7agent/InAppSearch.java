package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v20 in-app search (pure, unit-tested).
 *
 * The user's real failure: «ابحث بالانستغرام عن حساب كريستيانو
 * رونالدو» fell through to the free-planning model, which opened
 * HIS profile, then HIS followers, and searched there. "ابحث في
 * X عن Y" means X's own search tab — never the user's profile,
 * followers or settings unless he explicitly asked for them.
 * This class parses the request deterministically, scores search
 * results (exact handle + verified + followers), and classifies
 * screens so the runner can verify each step and self-correct.
 */
final class InAppSearch {

    static final class Request {
        String appName = "";      // spoken app name
        String pkg = "";          // known package, may be empty
        String query = "";        // what to search for
        String handle = "";       // known exact handle, may be empty
        boolean wantsAccount = false;
        boolean ownProfile = false; // explicitly asked for own stuff
    }

    private InAppSearch() {}

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s).trim();
    }

    /** Known social apps: spoken names -> package. */
    private static final String[][] APPS = {
            {"انستغرام", "com.instagram.android"},
            {"انستقرام", "com.instagram.android"},
            {"انستا", "com.instagram.android"},
            {"instagram", "com.instagram.android"},
            {"تيك توك", "com.zhiliaoapp.musically"},
            {"تيكتوك", "com.zhiliaoapp.musically"},
            {"tiktok", "com.zhiliaoapp.musically"},
            {"يوتيوب", "com.google.android.youtube"},
            {"youtube", "com.google.android.youtube"},
            {"واتساب", "com.whatsapp"},
            {"واتس", "com.whatsapp"},
            {"whatsapp", "com.whatsapp"},
            {"فيسبوك", "com.facebook.katana"},
            {"facebook", "com.facebook.katana"},
            {"تويتر", "com.twitter.android"},
            {"اكس", "com.twitter.android"},
            {"سناب شات", "com.snapchat.android"},
            {"سناب", "com.snapchat.android"},
            {"تلغرام", "org.telegram.messenger"},
            {"تيليغرام", "org.telegram.messenger"},
            {"telegram", "org.telegram.messenger"},
    };

    /** Famous accounts the user is likely to name in Arabic. */
    private static final String[][] HANDLES = {
            {"كريستيانو رونالدو", "cristiano"},
            {"كريستيانو", "cristiano"},
            {"رونالدو", "cristiano"},
            {"cristiano ronaldo", "cristiano"},
            {"ليونيل ميسي", "leomessi"},
            {"ميسي", "leomessi"},
            {"نيمار", "neymarjr"},
            {"محمد صلاح", "mosalah"},
    };

    /**
     * Parses «ابحث بالانستغرام عن حساب كريستيانو رونالدو» and
     * variants. Returns null when this is not an in-app search
     * (web search, searching the internet, no app named…).
     */
    static Request parse(String raw) {
        if (raw == null) return null;
        String t = norm(raw);
        boolean searchVerb = t.contains("ابحث") || t.contains("ابحثلي")
                || t.contains("دور") || t.contains("دوّر")
                || t.contains("فتش") || t.contains("search");
        if (!searchVerb) return null;
        // Web search is not in-app search.
        if (t.contains("الانترنت") || t.contains("الإنترنت")
                || t.contains("جوجل") || t.contains("google")
                || t.contains("الويب") || t.contains("المتصفح")) {
            return null;
        }
        String appName = "";
        String pkg = "";
        int appAt = -1;
        for (String[] a : APPS) {
            int at = t.indexOf(norm(a[0]));
            if (at >= 0 && (appAt < 0 || at < appAt)) {
                appAt = at;
                appName = a[0];
                pkg = a[1];
            }
        }
        if (pkg.isEmpty()) return null;
        // Query = text after «عن» (or after the app name).
        String query = "";
        int an = t.lastIndexOf(" عن ");
        if (an >= 0) query = t.substring(an + 4).trim();
        if (query.isEmpty() && appAt >= 0) {
            String rest = t.substring(appAt + norm(appName).length())
                    .trim();
            rest = rest.replaceFirst("^عن\\s+", "").trim();
            query = rest;
        }
        query = query.replaceAll("[؟?!.،,]+$", "").trim();
        if (query.isEmpty()) return null;
        Request r = new Request();
        r.appName = appName;
        r.pkg = pkg;
        r.query = query;
        r.wantsAccount = query.contains("حساب")
                || query.contains("صفحه") || query.contains("صفحة")
                || t.contains("حساب");
        // Strip «حساب/صفحة» from the typed query, keep the name.
        String typed = query
                .replaceFirst("^(حساب|صفحة|صفحه|قناة|قناه)\\s+", "")
                .trim();
        if (!typed.isEmpty()) r.query = typed;
        for (String[] h : HANDLES) {
            if (norm(r.query).contains(norm(h[0]))) {
                r.handle = h[1];
                break;
            }
        }
        r.ownProfile = t.contains("حسابي") || t.contains("متابعيني")
                || t.contains("متابعين حسابي")
                || t.contains("صفحتي") || t.contains("ملفي الشخصي");
        return r;
    }

    static boolean isInAppSearch(String raw) {
        return parse(raw) != null;
    }

    /** What to type into the app's search field. */
    static String typedQuery(Request r) {
        if (r == null) return "";
        // Exact handle finds the official account fastest.
        return r.handle.isEmpty() ? r.query : r.handle;
    }

    // ---------------------------------------------------------------
    // Screen classification + forbidden targets
    // ---------------------------------------------------------------

    enum Screen { SEARCH_TAB, SEARCH_FIELD, RESULTS, PROFILE,
            FOLLOWERS, SETTINGS, ACCOUNT, OTHER }

    /**
     * Classifies the current screen from visible labels. The
     * runner uses this to verify each step: after opening the app
     * it must reach SEARCH_FIELD via the magnifier tab; landing on
     * PROFILE/FOLLOWERS is a deviation to back out of.
     */
    static Screen classify(List<String> labels, Request r) {
        StringBuilder sb = new StringBuilder();
        if (labels != null) {
            for (String l : labels) sb.append(norm(l)).append('\n');
        }
        String all = sb.toString();
        boolean followers = all.contains("followers")
                || all.contains("المتابعون") || all.contains("متابعون")
                || all.contains("following") || all.contains("يتابع");
        boolean editProfile = all.contains("edit profile")
                || all.contains("تعديل الملف")
                || all.contains("تعديل الحساب");
        boolean searchField = all.contains("search")
                || all.contains("بحث") || all.contains("ابحث");
        if (followers && editProfile) return Screen.PROFILE;
        if (followers && !searchField) return Screen.FOLLOWERS;
        if (editProfile) return Screen.PROFILE;
        if (all.contains("settings") && all.contains("privacy")) {
            return Screen.SETTINGS;
        }
        if (r != null && !r.handle.isEmpty()
                && all.contains(norm(r.handle))
                && (all.contains("posts") || all.contains("منشورات")
                        || all.contains("follow")
                        || all.contains("متابعه")
                        || all.contains("متابعة"))) {
            return Screen.ACCOUNT;
        }
        if (searchField) return Screen.SEARCH_FIELD;
        return Screen.OTHER;
    }

    /**
     * Labels that must never be tapped during an in-app search
     * unless the user explicitly asked for his own profile:
     * his avatar/profile tab, followers/following, settings.
     */
    static boolean isForbiddenTarget(String label, Request r) {
        if (r != null && r.ownProfile) return false;
        String t = norm(label);
        if (t.isEmpty()) return false;
        String[] bad = {"profile", "الملف الشخصي", "حسابي",
                "followers", "المتابعون", "متابعون", "following",
                "يتابع", "settings", "الاعدادات", "الإعدادات",
                "edit profile", "تعديل الملف"};
        for (String b : bad) {
            if (t.equals(norm(b)) || t.startsWith(norm(b) + " ")) {
                return true;
            }
        }
        return false;
    }

    /** Is this element the app's search (magnifier) tab/button? */
    static int searchTabScore(String text, String desc,
                              int cy, int screenH) {
        String t = norm(text);
        String d = norm(desc);
        String both = t + " " + d;
        int score = 0;
        if (d.equals("search") || t.equals("search")
                || d.contains("search and explore")
                || d.contains("explore")) score = 100;
        else if (t.equals("بحث") || d.equals("بحث")
                || d.contains("استكشاف") || t.contains("استكشاف")) {
            score = 95;
        } else if (both.contains("search") || both.contains("بحث")) {
            score = 60;
        }
        if (score == 0) return 0;
        // Bottom navigation bar bonus (Instagram/TikTok tabs).
        if (screenH > 0 && cy > screenH * 0.82) score += 20;
        // A search *field* hint is not the tab.
        if (both.contains("search for") || both.contains("ابحث عن")) {
            score -= 40;
        }
        return Math.max(0, score);
    }

    // ---------------------------------------------------------------
    // Result scoring: official verified account wins
    // ---------------------------------------------------------------

    /**
     * Scores one search-result row. Exact handle >> verified >>
     * follower count >> name similarity. Fan/parody accounts are
     * penalized so «cristiano» beats «cristiano.fanpage».
     */
    static int resultScore(String rowText, Request r) {
        if (r == null || rowText == null) return 0;
        String t = norm(rowText).toLowerCase();
        int score = 0;
        if (!r.handle.isEmpty()) {
            if (t.contains(r.handle.toLowerCase())) {
                score += 100;
                // Exact handle token, not a longer fan handle.
                for (String tok : t.split("[^a-z0-9_.]+")) {
                    if (tok.equals(r.handle.toLowerCase())) {
                        score += 60;
                        break;
                    }
                }
            }
        }
        if (t.contains("verified") || t.contains("موثق")
                || t.contains("موثّق") || rowText.contains("✔")
                || rowText.contains("✓")) {
            score += 50;
        }
        long followers = parseFollowers(rowText);
        if (followers >= 100_000_000L) score += 40;
        else if (followers >= 10_000_000L) score += 30;
        else if (followers >= 1_000_000L) score += 20;
        else if (followers >= 100_000L) score += 10;
        String q = norm(r.query).toLowerCase();
        for (String word : q.split("\\s+")) {
            if (word.length() >= 3 && t.contains(word)) score += 8;
        }
        String[] fan = {"fan", "fanpage", "fans", "parody",
                "معجبين", "فانز", "رسمي؟"};
        for (String f : fan) {
            if (t.contains(f)) score -= 45;
        }
        return score;
    }

    /** «660M followers» / «٦٦٠ مليون متابع» -> number, else 0. */
    static long parseFollowers(String s) {
        if (s == null) return 0;
        String t = s.replace('٠', '0').replace('١', '1')
                .replace('٢', '2').replace('٣', '3').replace('٤', '4')
                .replace('٥', '5').replace('٦', '6').replace('٧', '7')
                .replace('٨', '8').replace('٩', '9')
                .replace(",", "").replace("٬", "");
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("([0-9]+(?:\\.[0-9]+)?)\\s*([kKmMbB]|مليون|الف|ألف)?")
                .matcher(t);
        long best = 0;
        while (m.find()) {
            try {
                double v = Double.parseDouble(m.group(1));
                String unit = m.group(2);
                long mult = 1;
                if (unit != null) {
                    String u = unit.toLowerCase();
                    if (u.equals("k") || u.contains("الف")
                            || u.contains("ألف")) mult = 1_000L;
                    else if (u.equals("m") || u.contains("مليون")) {
                        mult = 1_000_000L;
                    } else if (u.equals("b")) mult = 1_000_000_000L;
                }
                long n = (long) (v * mult);
                if (n > best) best = n;
            } catch (Exception ignored) {
            }
        }
        return best;
    }

    /** Best result index by score, or -1 when nothing is credible. */
    static int bestResult(List<String> rows, Request r) {
        int best = -1;
        int bestScore = 24; // credibility floor
        if (rows == null) return -1;
        for (int i = 0; i < rows.size(); i++) {
            int s = resultScore(rows.get(i), r);
            if (s > bestScore) {
                bestScore = s;
                best = i;
            }
        }
        return best;
    }

    /** Honest one-line plan the user sees before it starts. */
    static String planAr(Request r) {
        if (r == null) return "";
        return "بفتح " + r.appName + " وبضغط عدسة البحث وبكتب «"
                + typedQuery(r) + "» وبختار الحساب الرسمي الموثّق"
                + (r.handle.isEmpty() ? "" : " (@" + r.handle + ")")
                + " — ما بدخل حسابك ولا متابعينك.";
    }

    static List<String> labelsOf(List<AppUnderstanding.El> els) {
        List<String> out = new ArrayList<String>();
        if (els != null) {
            for (AppUnderstanding.El e : els) {
                if (!e.text.trim().isEmpty()) out.add(e.text);
                if (!e.desc.trim().isEmpty()) out.add(e.desc);
            }
        }
        return out;
    }
}

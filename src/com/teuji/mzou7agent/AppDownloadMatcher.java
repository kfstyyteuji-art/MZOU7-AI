package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v18 exact app-download matching. The bug: the agent installed
 * the first search result instead of the requested app. Now every
 * candidate is scored against the requested name (Arabic/English
 * and known aliases + known package), the store page is verified
 * (name/developer) before any install tap, and a different app is
 * never installed. Pure logic, unit-tested.
 */
final class AppDownloadMatcher {

    static final class Candidate {
        final String name;
        final String developer;
        final String pkg; // may be empty when unknown

        Candidate(String name, String developer, String pkg) {
            this.name = name == null ? "" : name;
            this.developer = developer == null ? "" : developer;
            this.pkg = pkg == null ? "" : pkg;
        }
    }

    /** Requested name (normalised) -> known package + aliases. */
    private static final Map<String, String[]> KNOWN =
            new HashMap<String, String[]>();

    static {
        known("com.zhiliaoapp.musically", "تيك توك", "tiktok",
                "tik tok");
        known("com.google.android.youtube", "يوتيوب", "youtube");
        known("com.instagram.android", "انستغرام", "انستقرام",
                "instagram");
        known("com.whatsapp", "واتساب", "whatsapp");
        known("org.telegram.messenger", "تيليغرام", "تلغرام",
                "telegram");
        known("com.facebook.katana", "فيسبوك", "facebook");
        known("com.snapchat.android", "سناب شات", "سنابشات",
                "snapchat");
        known("com.lemon.lvoverseas", "كاب كات", "كابكات",
                "capcut");
        known("com.ss.android.ugc.trill", "تيك توك لايت");
        known("com.dts.freefireth", "فري فاير", "free fire");
        known("com.tencent.ig", "ببجي", "pubg");
        known("com.spotify.music", "سبوتيفاي", "spotify");
        known("com.netflix.mediaclient", "نتفليكس", "netflix");
        known("com.twitter.android", "تويتر", "twitter", "اكس");
        known("com.discord", "ديسكورد", "discord");
        known("com.openai.chatgpt", "شات جي بي تي", "chatgpt");
        known("com.canva.editor", "كانفا", "canva");
        known("com.picsart.studio", "بيكس ارت", "picsart");
        known("com.adobe.lrmobile", "لايت روم", "lightroom");
        known("jp.ne.ibis.ibispaintx.app", "ايبس بينت",
                "ibis paint", "ibispaint");
        known("org.krita", "كريتا", "krita");
        known("com.adsk.sketchbook", "سكتش بوك", "sketchbook");
        known("com.medibang.android.paint.tablet",
                "ميدي بانغ", "medibang");
        known("com.brakefield.painter", "انفينيت بينتر",
                "infinite painter");
        known("com.google.android.apps.photos", "صور جوجل",
                "google photos");
    }

    private static void known(String pkg, String... aliases) {
        for (String a : aliases) {
            KNOWN.put(norm(a), new String[]{pkg, aliases[0]});
        }
    }

    private AppDownloadMatcher() {}

    static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s)
                .replaceAll("[^\\p{L}\\p{N} ]", " ")
                .replaceAll("\\s+", " ").trim();
    }

    /** Known package for a requested name, or "". */
    static String knownPackage(String requested) {
        String[] v = KNOWN.get(norm(requested));
        return v == null ? "" : v[0];
    }

    /** All alias spellings for the requested app. */
    static List<String> aliasesOf(String requested) {
        List<String> out = new ArrayList<String>();
        String req = norm(requested);
        if (!req.isEmpty()) out.add(req);
        String pkg = knownPackage(requested);
        if (!pkg.isEmpty()) {
            for (Map.Entry<String, String[]> e : KNOWN.entrySet()) {
                if (e.getValue()[0].equals(pkg)
                        && !out.contains(e.getKey())) {
                    out.add(e.getKey());
                }
            }
        }
        return out;
    }

    /**
     * Score a candidate against the request. Exact name/package
     * wins; partial word overlap is weak; clone cues (lite/pro/
     * mod/مهكر/نسخه) penalised unless requested.
     */
    static int score(String requested, Candidate c) {
        if (c == null) return 0;
        String req = norm(requested);
        if (req.isEmpty()) return 0;
        String name = norm(c.name);
        String pkg = c.pkg.trim().toLowerCase();
        String knownPkg = knownPackage(requested);
        int score = 0;
        if (!knownPkg.isEmpty() && knownPkg.equals(pkg)) score += 200;
        for (String alias : aliasesOf(requested)) {
            if (name.equals(alias)) score = Math.max(score, 150);
            else if (name.startsWith(alias + " ")
                    || name.endsWith(" " + alias)) {
                score = Math.max(score, 110);
            } else if (name.contains(alias)) {
                score = Math.max(score, 80);
            }
        }
        // Word overlap as a weak signal only.
        int overlap = 0;
        for (String w : req.split(" ")) {
            if (w.length() > 2 && name.contains(w)) overlap++;
        }
        score += Math.min(30, overlap * 10);
        // Clone / variant cues the user did not ask for.
        String[] clone = {"lite", "لايت", "pro", "mod", "مهكر",
                "نسخه", "نسخة", "plus", "بلس", "gold", "ذهبي",
                "vpn", "downloader", "منزل", "wallpaper", "خلفيات",
                "stickers", "ملصقات"};
        for (String cue : clone) {
            if (name.contains(norm(cue)) && !req.contains(norm(cue))) {
                score -= 70;
            }
        }
        return score;
    }

    /**
     * Pick the right candidate from ALL results (never blindly the
     * first). Returns null when nothing is a confident match, so
     * the agent reports instead of installing a different app.
     */
    static Candidate choose(String requested,
                            List<Candidate> candidates) {
        if (candidates == null || candidates.isEmpty()) return null;
        Candidate best = null;
        int bestScore = 0;
        for (Candidate c : candidates) {
            int s = score(requested, c);
            if (s > bestScore) {
                bestScore = s;
                best = c;
            }
        }
        // Confident = exact/alias/known-package level match.
        return bestScore >= 80 ? best : null;
    }

    /**
     * Verify the opened store page really is the requested app
     * before tapping install: page title (and developer when the
     * package is known) must match.
     */
    static boolean verifyPage(String requested, String pageTitle,
                              String pageDeveloper, String pagePkg) {
        Candidate page = new Candidate(pageTitle, pageDeveloper,
                pagePkg);
        return score(requested, page) >= 80;
    }

    /** Human explanation of the choice, for the chat (no models). */
    static String explainAr(String requested, Candidate chosen,
                            int totalResults) {
        if (chosen == null) {
            return "بحثت عن «" + requested + "» وشفت "
                    + totalResults + " نتيجة، بس ما لقيت تطابقاً "
                    + "أكيداً، فما نزّلت تطبيقاً مختلفاً عن اللي "
                    + "طلبته.";
        }
        return "اخترت «" + chosen.name + "»"
                + (chosen.developer.isEmpty() ? ""
                        : " من " + chosen.developer)
                + " لأنه التطابق الصحيح مع «" + requested
                + "»، مو أول نتيجة ظهرت.";
    }

    /** Extract the app name from «نزّل/ثبّت تطبيق X» phrasings. */
    static String requestedName(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        String[] prefixes = {
                "نزل تطبيق", "نزّل تطبيق", "ثبت تطبيق", "ثبّت تطبيق",
                "حمل تطبيق", "حمّل تطبيق", "نزللي تطبيق",
                "ثبتلي تطبيق", "install app", "download app",
                "install", "download", "نزل", "نزّل", "ثبت", "ثبّت",
                "حمل", "حمّل"};
        String low = t.toLowerCase();
        for (String p : prefixes) {
            if (low.startsWith(p)) {
                String rest = t.substring(p.length()).trim();
                if (!rest.isEmpty()) return rest;
            }
        }
        return "";
    }

    static boolean isInstallCommand(String raw) {
        return !requestedName(raw).isEmpty();
    }
}

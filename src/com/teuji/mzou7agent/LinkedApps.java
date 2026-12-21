package com.teuji.mzou7agent;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/**
 * v22 linked apps: the phone apps/platforms the agent can work
 * on directly (Instagram, YouTube, WhatsApp, Telegram, TikTok,
 * GitHub, Acode, Replit, CapCut, ibis Paint…), each with an
 * honest state: linked / not linked / not installed.
 *
 * Honesty rule, stated in the UI: official OAuth linking needs
 * developer settings per service, which this app does not have.
 * Where that is unavailable, «linking» means the installed app's
 * own signed-in session on the user's phone, with his permission:
 * the connect button opens the app itself (or its official page)
 * for him to sign in, he confirms, and only then is it marked
 * linked — never a fake linked state. Unlink is always available.
 * After linking, the agent works on it directly by his commands
 * through the normal engine (open/search/type inside the app).
 */
final class LinkedApps {

    private LinkedApps() {}

    static final class App {
        final String id;
        final String nameAr;
        final String pkg;
        final String officialUrl;
        final String whatAr;

        App(String id, String nameAr, String pkg, String url,
            String whatAr) {
            this.id = id;
            this.nameAr = nameAr;
            this.pkg = pkg;
            this.officialUrl = url;
            this.whatAr = whatAr;
        }
    }

    static final App[] APPS = {
            new App("instagram", "إنستغرام",
                    "com.instagram.android",
                    "https://www.instagram.com/",
                    "بحث حسابات، ريلزات، رسائل بإذنك"),
            new App("youtube", "يوتيوب",
                    "com.google.android.youtube",
                    "https://www.youtube.com/",
                    "بحث وتشغيل فيديوهات"),
            new App("whatsapp", "واتساب", "com.whatsapp",
                    "https://www.whatsapp.com/",
                    "فتح محادثات وكتابة بإذنك"),
            new App("telegram", "تيليغرام",
                    "org.telegram.messenger",
                    "https://telegram.org/",
                    "قنوات ومحادثات بإذنك"),
            new App("tiktok", "تيك توك",
                    "com.zhiliaoapp.musically",
                    "https://www.tiktok.com/",
                    "بحث وفيديوهات"),
            new App("github", "GitHub", "com.github.android",
                    "https://github.com/",
                    "مستودعات وكود"),
            new App("acode", "Acode (محرر أكواد)",
                    "com.foxdebug.acodefree",
                    "https://acode.app/",
                    "برمجة يدوية بملفات حقيقية"),
            new App("replit", "Replit", "com.replit.app",
                    "https://replit.com/",
                    "مشاريع برمجة سحابية"),
            new App("capcut", "CapCut",
                    "com.lemon.lvoverseas",
                    "https://www.capcut.com/",
                    "مونتاج فيديو"),
            new App("ibis", "ibis Paint X",
                    "jp.ne.ibis.ibispaintx.app",
                    "https://ibispaint.com/",
                    "رسم احترافي"),
            new App("gmail", "Gmail",
                    "com.google.android.gm",
                    "https://mail.google.com/",
                    "بريدك بإذنك"),
            new App("drive", "Google Drive",
                    "com.google.android.apps.docs",
                    "https://drive.google.com/",
                    "ملفاتك بإذنك"),
    };

    private static final String PREFS = "mzou7_linked_apps";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS,
                Context.MODE_PRIVATE);
    }

    static boolean isInstalled(Context ctx, App app) {
        try {
            ctx.getPackageManager().getPackageInfo(app.pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static boolean isLinked(Context ctx, App app) {
        return prefs(ctx).getBoolean(app.id, false);
    }

    static void setLinked(Context ctx, App app, boolean linked) {
        prefs(ctx).edit().putBoolean(app.id, linked).apply();
    }

    /** Arabic state line, honest about what linking means. */
    static String stateAr(Context ctx, App app) {
        if (!isInstalled(ctx, app)) {
            return "غير مثبّت على هاتفك";
        }
        return isLinked(ctx, app)
                ? "مرتبط (جلسة التطبيق على هاتفك)"
                : "غير مرتبط";
    }

    static String honestyAr() {
        return "الربط الرسمي OAuth بيحتاج إعدادات مطوّر لكل "
                + "خدمة، ومو متوفرة هون. الربط هون يعني جلسة "
                + "التطبيق المثبّت على هاتفك وبإذنك: زر الربط "
                + "بيفتح التطبيق نفسه لتسجّل دخولك فيه، وبعد "
                + "تأكيدك بيصير مرتبطاً وبشتغل عليه بأوامرك. "
                + "ما في ربط وهمي، وفك الربط متاح دائماً.";
    }

    /**
     * Connect: open the installed app itself (its own sign-in),
     * or its official page when not installed. Returns Arabic
     * status; the caller asks the user to confirm sign-in before
     * marking linked (verification = his confirmation + the app
     * being installed; no fake OAuth claim).
     */
    static String openForConnect(Context ctx, App app) {
        Intent launch = ctx.getPackageManager()
                .getLaunchIntentForPackage(app.pkg);
        try {
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(launch);
                return "فتحت " + app.nameAr
                        + " نفسه. سجّل دخولك فيه إذا طلب، "
                        + "وبعدين ارجع وأكّد الربط.";
            }
            Intent web = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(app.officialUrl));
            web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(web);
            return app.nameAr + " مو مثبّت، ففتحت صفحته "
                    + "الرسمية. نزّله وسجّل دخولك، وبعدين "
                    + "اربطه من هون.";
        } catch (Exception e) {
            return "ما قدرت أفتح " + app.nameAr + ": "
                    + e.getMessage();
        }
    }

    /**
     * v25: his installed games (online and offline) for the
     * linked-apps list. Detected by Android game category /
     * FLAG_IS_GAME with a launch intent. Linking a game means
     * the agent may open it and help/play single-player,
     * training or casual modes under his supervision — never
     * competitive online auto-play, wallhack or aimbot.
     */
    static List<App> installedGames(Context ctx) {
        List<App> out = new ArrayList<App>();
        try {
            PackageManager pm = ctx.getPackageManager();
            java.util.List<android.content.pm.ApplicationInfo>
                    apps = pm.getInstalledApplications(0);
            for (android.content.pm.ApplicationInfo ai : apps) {
                boolean game = ai.category
                        == android.content.pm.ApplicationInfo
                                .CATEGORY_GAME
                        || (ai.flags
                                & android.content.pm
                                        .ApplicationInfo
                                        .FLAG_IS_GAME) != 0;
                if (!game) continue;
                if (pm.getLaunchIntentForPackage(
                        ai.packageName) == null) continue;
                String label = String.valueOf(
                        pm.getApplicationLabel(ai));
                boolean online = isKnownOnlineGame(ai.packageName);
                out.add(new App("game:" + ai.packageName,
                        "🎮 " + label, ai.packageName, "",
                        (online ? "لعبة أونلاين" : "لعبة مثبتة")
                                + " — فتح ومساعدة ولعب "
                                + "كاجوال/عادي أونلاين وأوفلاين "
                                + "بإشرافك، بلا هاك"));
            }
        } catch (Exception ignored) {}
        java.util.Collections.sort(out,
                new java.util.Comparator<App>() {
            @Override public int compare(App a, App b) {
                return a.nameAr.compareTo(b.nameAr);
            }
        });
        return out;
    }

    static boolean isKnownOnlineGame(String pkg) {
        if (pkg == null) return false;
        String[] online = {
            "com.dts.freefireth", "com.dts.freefiremax",
            "com.tencent.ig", "com.pubg.krmobile",
            "com.mobile.legends", "com.supercell.clashofclans",
            "com.supercell.clashroyale", "com.roblox.client",
            "com.mojang.minecraftpe", "com.activision.callofduty.shooter"
        };
        for (String o : online) if (o.equals(pkg)) return true;
        return false;
    }

    static List<App> linkedList(Context ctx) {
        List<App> out = new ArrayList<App>();
        for (App a : APPS) {
            if (isLinked(ctx, a)) out.add(a);
        }
        return out;
    }
}

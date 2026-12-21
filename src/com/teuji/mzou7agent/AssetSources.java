package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v18 montage/task assets from licensed/free official sources
 * only: clips, images, effects, fonts, stickers, music. Search
 * goes through the existing licensed-media route
 * (Wikimedia Commons / Openverse in WebTools) and these official
 * free libraries; downloads use the usual approval + file check,
 * the source is always named, and piracy/shady sources are never
 * used.
 */
final class AssetSources {

    static final class Source {
        final String name;
        final String kind; // video/image/music/font/sticker/effect
        final String url;
        final String licenseAr;

        Source(String name, String kind, String url,
               String licenseAr) {
            this.name = name;
            this.kind = kind;
            this.url = url;
            this.licenseAr = licenseAr;
        }
    }

    private static final List<Source> SOURCES =
            new ArrayList<Source>();

    static {
        SOURCES.add(new Source("Wikimedia Commons", "video",
                "https://commons.wikimedia.org",
                "وسائط حرة الترخيص مع ذكر المصدر"));
        SOURCES.add(new Source("Wikimedia Commons", "image",
                "https://commons.wikimedia.org",
                "صور حرة الترخيص مع ذكر المصدر"));
        SOURCES.add(new Source("Openverse", "image",
                "https://openverse.org",
                "صور Creative Commons مع الإسناد"));
        SOURCES.add(new Source("Openverse", "music",
                "https://openverse.org",
                "صوت Creative Commons مع الإسناد"));
        SOURCES.add(new Source("Pexels", "video",
                "https://www.pexels.com/videos/",
                "فيديو مجاني بترخيص Pexels"));
        SOURCES.add(new Source("Pexels", "image",
                "https://www.pexels.com",
                "صور مجانية بترخيص Pexels"));
        SOURCES.add(new Source("Pixabay", "video",
                "https://pixabay.com/videos/",
                "فيديو مجاني بترخيص Pixabay"));
        SOURCES.add(new Source("Pixabay", "music",
                "https://pixabay.com/music/",
                "موسيقى مجانية بترخيص Pixabay"));
        SOURCES.add(new Source("Google Fonts", "font",
                "https://fonts.google.com",
                "خطوط مفتوحة الترخيص"));
        SOURCES.add(new Source("Openverse", "sticker",
                "https://openverse.org",
                "رسوم Creative Commons مع الإسناد"));
        SOURCES.add(new Source("Pixabay", "effect",
                "https://pixabay.com/sound-effects/",
                "مؤثرات صوتية مجانية بترخيص Pixabay"));
    }

    private AssetSources() {}

    /** What kind of asset does the task need? */
    static String kindOf(String task) {
        String t = CommandParser.normalize(task == null ? "" : task);
        if (has(t, "خط", "خطوط", "font")) return "font";
        if (has(t, "ملصق", "ملصقات", "sticker")) return "sticker";
        if (has(t, "موسيقى", "اغنيه", "أغنية", "music", "song")) {
            return "music";
        }
        if (has(t, "مؤثر", "مؤثرات", "effect", "sfx")) {
            return "effect";
        }
        if (has(t, "صوره", "صورة", "صور", "image", "photo")) {
            return "image";
        }
        return "video";
    }

    static List<Source> sourcesFor(String kind) {
        List<Source> out = new ArrayList<Source>();
        for (Source s : SOURCES) {
            if (s.kind.equals(kind)) out.add(s);
        }
        return out;
    }

    /** Only official licensed/free hosts may be downloaded from. */
    static boolean isLicensedHost(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        String[] hosts = {"commons.wikimedia.org", "upload.wikimedia.org",
                "openverse.org", "pexels.com", "pixabay.com",
                "fonts.google.com", "fonts.gstatic.com",
                "live.staticflickr.com"};
        for (String h : hosts) {
            if (u.contains(h)) return true;
        }
        return false;
    }

    static String explainAr(String kind, String query) {
        List<Source> src = sourcesFor(kind);
        StringBuilder sb = new StringBuilder();
        sb.append("بدوّر على عناصر مرخصة/مجانية رسمية");
        if (query != null && !query.isEmpty()) {
            sb.append(" عن «").append(query).append("»");
        }
        sb.append(" من: ");
        for (int i = 0; i < src.size(); i++) {
            if (i > 0) sb.append("، ");
            sb.append(src.get(i).name);
        }
        sb.append(". التنزيل بموافقتك وفحص الملف، وبذكر المصدر، "
                + "وما بنزّل من مصادر مقرصنة أو مشبوهة.");
        return sb.toString();
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }
}

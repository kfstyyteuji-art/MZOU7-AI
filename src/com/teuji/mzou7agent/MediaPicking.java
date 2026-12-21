package com.teuji.mzou7agent;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v18 adding things inside apps: in an editor tap
 * «المعرض/إضافة وسائط», then pick the image/video that fits the
 * task from the grid (text/visual cues, video duration and type),
 * add it to the timeline and verify it was added. Generalised to
 * add file/image/audio/element in any app. Pure scoring.
 */
final class MediaPicking {

    private MediaPicking() {}

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s);
    }

    /** Score for the add-media / gallery entry button. */
    static int addMediaScore(AppUnderstanding.El e) {
        if (e == null) return 0;
        String both = norm(e.text) + " " + norm(e.desc);
        String[] strong = {"اضافه وسائط", "إضافة وسائط",
                "add media", "المعرض", "gallery", "اضافه فيديو",
                "add video", "اضافه صوره", "add photo",
                "اضافه صوت", "add audio", "اضافه ملف", "add file",
                "استيراد", "import", "اضافه عنصر", "add element",
                "وسائط", "media"};
        int score = 0;
        for (String s : strong) {
            if (both.contains(norm(s))) {
                score = Math.max(score, 90);
            }
        }
        if (score == 0 && (e.text.trim().equals("+")
                || e.desc.trim().equals("+")) && e.clickable) {
            score = 55;
        }
        if (score > 0 && e.clickable) score += 15;
        return score;
    }

    static AppUnderstanding.El findAddMedia(
            List<AppUnderstanding.El> els) {
        AppUnderstanding.El best = null;
        int bestScore = 39;
        if (els == null) return null;
        for (AppUnderstanding.El e : els) {
            int s = addMediaScore(e);
            if (s > bestScore) {
                bestScore = s;
                best = e;
            }
        }
        return best;
    }

    /** Parse a duration label like 0:15 / 1:02:30 into seconds. */
    static int durationSeconds(String label) {
        if (label == null) return -1;
        Matcher m = Pattern.compile("(\\d{1,2}):(\\d{2})"
                + "(?::(\\d{2}))?").matcher(label);
        if (!m.find()) return -1;
        int a = Integer.parseInt(m.group(1));
        int b = Integer.parseInt(m.group(2));
        if (m.group(3) != null) {
            return a * 3600 + b * 60
                    + Integer.parseInt(m.group(3));
        }
        return a * 60 + b;
    }

    static boolean looksLikeVideo(AppUnderstanding.El e) {
        String both = norm(e.text) + " " + norm(e.desc);
        return durationSeconds(e.text + " " + e.desc) >= 0
                || both.contains("فيديو") || both.contains("video")
                || both.contains(".mp4") || both.contains(".mov");
    }

    /**
     * Pick the grid item that fits the task query: name/description
     * relevance first, requested type (video/image/audio), and a
     * sane duration for clips (prefer 3s–3min for montage).
     */
    static AppUnderstanding.El chooseMedia(String query,
            List<AppUnderstanding.El> els) {
        if (els == null || els.isEmpty()) return null;
        String q = norm(query);
        boolean wantVideo = q.contains("فيديو")
                || q.contains("video") || q.contains("مقطع");
        boolean wantImage = q.contains("صوره") || q.contains("صورة")
                || q.contains("image") || q.contains("photo");
        AppUnderstanding.El best = null;
        int bestScore = 0;
        for (AppUnderstanding.El e : els) {
            if (!e.clickable) continue;
            String both = norm(e.text) + " " + norm(e.desc);
            int score = 0;
            for (String w : q.split(" ")) {
                if (w.length() > 2 && both.contains(w)) score += 25;
            }
            boolean video = looksLikeVideo(e);
            if (wantVideo && video) score += 40;
            if (wantImage && !video) score += 40;
            int dur = durationSeconds(e.text + " " + e.desc);
            if (video && dur >= 3 && dur <= 180) score += 15;
            if (video && dur > 600) score -= 20;
            // Grid thumbnails are sizeable; tiny icons are not media.
            if (e.w >= 80 && e.h >= 80) score += 10;
            if (score > bestScore) {
                bestScore = score;
                best = e;
            }
        }
        return bestScore >= 25 ? best : null;
    }

    /** After adding, timeline/editor cues confirm it landed. */
    static boolean addedToTimeline(List<AppUnderstanding.El> before,
                                   List<AppUnderstanding.El> after) {
        return AppUnderstanding.projectScreenOpened(before, after);
    }
}

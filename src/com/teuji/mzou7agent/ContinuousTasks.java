package com.teuji.mzou7agent;

/**
 * v18 continuous/looping tasks: «ضلك اقلب ريلزات» keeps flipping,
 * each finished video advances to the next, «غيّر الفيديو» flips
 * immediately. Generalised to any keep-doing loop (flip/scroll/
 * repeat) that runs until the user says stop — then the final
 * stop lock applies and it never restarts by itself. No repeated
 * progress reports to annoy the user.
 */
final class ContinuousTasks {

    enum Kind { NONE, FLIP_VIDEOS, SCROLL, REPEAT }

    private ContinuousTasks() {}

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s).trim();
    }

    static Kind parse(String raw) {
        String t = norm(raw);
        if (t.isEmpty()) return Kind.NONE;
        boolean keep = has(t, "ضلك", "ضل", "خليك", "استمر", "كمل",
                "keep", "continue");
        boolean videos = has(t, "ريلز", "ريلزات", "فيديو",
                "فيديوهات", "reels", "videos", "تيك توك", "tiktok");
        boolean flip = has(t, "اقلب", "قلب", "غير", "غيّر", "بدل",
                "flip", "next", "التالي");
        if (videos && flip && (keep || has(t, "اقلب ريلز",
                "قلب ريلز", "اقلب فيديو", "قلب فيديوهات"))) {
            return Kind.FLIP_VIDEOS;
        }
        if (keep && has(t, "مرر", "تمرير", "انزل", "scroll")) {
            return Kind.SCROLL;
        }
        if (keep && has(t, "كرر", "عيد", "repeat")) {
            return Kind.REPEAT;
        }
        return Kind.NONE;
    }

    static boolean isLoopCommand(String raw) {
        return parse(raw) != Kind.NONE;
    }

    /** «غيّر الفيديو» — flip right now. */
    static boolean isFlipNowCommand(String raw) {
        String t = norm(raw);
        return has(t, "غير الفيديو", "غيّر الفيديو", "غير الريلز",
                "الفيديو اللي بعده", "اللي بعده", "next video",
                "اقلب هلا", "قلب هلا")
                || t.equals("غير") || t.equals("غيّر");
    }

    /**
     * Smart advance timing for flipping videos: advance when the
     * screen signature stops changing (video ended/looping, same
     * caption/progress) after a minimum watch time, or at a hard
     * maximum so a long video never stalls the loop forever.
     */
    static boolean shouldAdvance(long watchedMs, int sameSignatureChecks,
                                 boolean signatureChangedRecently) {
        if (watchedMs >= 45000) return true;      // hard cap
        if (watchedMs < 6000) return false;       // let it play
        // ~3 unchanged checks (2s apart) after 8s = ended/looping.
        return watchedMs >= 8000 && sameSignatureChecks >= 3
                && !signatureChangedRecently;
    }

    static String startMessageAr(Kind kind) {
        switch (kind) {
            case FLIP_VIDEOS:
                return "تمام، بضل أقلّب الفيديوهات: كل ما يخلص "
                        + "فيديو بغيره للي بعده، و«غيّر الفيديو» "
                        + "بيغير فوراً. قل «وقف» وبوقف نهائياً.";
            case SCROLL:
                return "تمام، بضل أمرّر حتى تقول «وقف».";
            case REPEAT:
                return "تمام، بضل أكرر حتى تقول «وقف».";
            default:
                return "";
        }
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(norm(n))) return true;
        }
        return false;
    }
}

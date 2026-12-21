package com.teuji.mzou7agent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * v12 fast voice conversation: pure logic, no Android imports.
 *
 * Goals: quick silence detection, sentence-by-sentence speech that
 * starts with the first sentence, instant barge-in when the user
 * starts talking, fast microphone reopen, cached common phrases,
 * and honest per-stage timing for the log (measured values only,
 * never promised numbers).
 */
final class VoiceSpeed {

    /** Silence after the user's speech before we treat it as finished. */
    static final int SILENCE_MS = 650;

    /** Delay before reopening the microphone after speech ends. */
    static final int REOPEN_DELAY_MS = 120;

    /** Upper bound for the first spoken chunk, so speech starts fast. */
    static final int FIRST_SENTENCE_MAX_CHARS = 140;

    /** Short Arabic phrases worth pre-synthesizing and caching. */
    static final String[] COMMON_PHRASES = {
            "تمام",
            "حاضر",
            "لحظة",
            "لحظة وحدة",
            "خلصت",
            "تمام، خلصت",
            "شو المهمة اللي بعدها؟",
            "سمعتك",
            "عم بسمعك",
            "عم اشتغل عليها",
            "طيب",
            "ماشي",
            "أكيد",
            "جاهز",
            "قولّي شو بدك",
            "ما فهمت، عيدها؟",
            "شكراً",
            "عفواً",
    };

    private VoiceSpeed() {
    }

    /**
     * Splits text into speakable chunks: first on sentence endings
     * (. ؟ ! … ? and newlines), then merges very short pieces with
     * the next one, then cuts any piece longer than maxChars at a
     * word boundary (hard cut only for a single over-long word).
     * No empty chunks; every chunk is at most maxChars long.
     */
    static List<String> splitSentences(String text, int maxChars) {
        List<String> out = new ArrayList<String>();
        if (text == null || text.trim().isEmpty()) {
            return out;
        }
        int max = maxChars > 0 ? maxChars : FIRST_SENTENCE_MAX_CHARS;

        // 1) Raw sentences, terminator kept for natural prosody.
        List<String> raw = rawSentences(text);

        // 2) Merge short pieces forward while they fit.
        int shortThreshold = Math.max(20, max / 3);
        List<String> merged = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (String piece : raw) {
            if (cur.length() == 0) {
                cur.append(piece);
            } else if (cur.length() < shortThreshold
                    && cur.length() + 1 + piece.length() <= max) {
                cur.append(' ').append(piece);
            } else {
                merged.add(cur.toString());
                cur.setLength(0);
                cur.append(piece);
            }
        }
        if (cur.length() > 0) {
            merged.add(cur.toString());
        }

        // 3) Cut over-long pieces at word boundaries.
        for (String piece : merged) {
            String rest = piece.trim();
            while (rest.length() > max) {
                int cut = wordBoundaryBefore(rest, max);
                String chunk = rest.substring(0, cut).trim();
                if (!chunk.isEmpty()) {
                    out.add(chunk);
                }
                rest = rest.substring(cut).trim();
            }
            if (!rest.isEmpty()) {
                out.add(rest);
            }
        }
        return out;
    }

    /** First sentence of the text (with its terminator), or "". */
    static String firstSentence(String text) {
        if (text == null || text.trim().isEmpty()) {
            return "";
        }
        List<String> raw = rawSentences(text);
        return raw.isEmpty() ? "" : raw.get(0);
    }

    /**
     * The first sentence, truncated to FIRST_SENTENCE_MAX_CHARS at a
     * word boundary with a trailing … when truncated, so speech can
     * start immediately while the rest is still being prepared.
     */
    static String shortFirstReply(String text) {
        String first = firstSentence(text);
        if (first.length() <= FIRST_SENTENCE_MAX_CHARS) {
            return first;
        }
        int limit = FIRST_SENTENCE_MAX_CHARS - 1; // room for …
        int cut = wordBoundaryBefore(first, limit);
        return first.substring(0, cut).trim() + "…";
    }

    /**
     * One Arabic log line with the measured time of each stage and
     * the total. A negative value means "not measured" and shows
     * as «—»; the total then covers measured stages only and says
     * so. Nothing here is an estimate or a promise.
     */
    static String timingLineAr(long listenMs, long sttMs,
                               long modelMs, long ttsMs) {
        long[] stages = {listenMs, sttMs, modelMs, ttsMs};
        long total = 0;
        boolean anyMeasured = false;
        boolean anyMissing = false;
        for (long v : stages) {
            if (v >= 0) {
                total += v;
                anyMeasured = true;
            } else {
                anyMissing = true;
            }
        }
        String totalPart;
        if (!anyMeasured) {
            totalPart = "المجموع: —";
        } else if (anyMissing) {
            totalPart = "المجموع (للمقاس فقط): " + total + "ms";
        } else {
            totalPart = "المجموع: " + total + "ms";
        }
        return "توقيت الصوت | استماع: " + stage(listenMs)
                + " | فهم الصوت: " + stage(sttMs)
                + " | النموذج: " + stage(modelMs)
                + " | النطق: " + stage(ttsMs)
                + " | " + totalPart;
    }

    private static String stage(long ms) {
        return ms >= 0 ? ms + "ms" : "—";
    }

    /** Barge-in: stop speaking the moment the user starts talking. */
    static boolean shouldBargeIn(boolean speaking,
                                 boolean userStartedSpeaking) {
        return speaking && userStartedSpeaking;
    }

    /**
     * True when the text is one of COMMON_PHRASES, matched after a
     * light normalization (trim, collapsed spaces, punctuation
     * removed, Latin lower-cased).
     */
    static boolean isCommonPhrase(String text) {
        String n = normalize(text);
        if (n.isEmpty()) {
            return false;
        }
        for (String phrase : COMMON_PHRASES) {
            if (n.equals(normalize(phrase))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Stable, filename-safe cache key (hex hash) for synthesized
     * audio; differs when text, voice or speed differs. Speed is
     * rounded to two decimals so tiny float jitter reuses the cache.
     */
    static String cacheKey(String text, String voiceId, double speed) {
        String material = (text == null ? "" : text.trim())
                + "\u0000" + (voiceId == null ? "" : voiceId.trim())
                + "\u0000" + Math.round(speed * 100.0);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(
                    material.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder("tts-");
            for (int i = 0; i < 20 && i < digest.length; i++) {
                hex.append(Character.forDigit(
                        (digest[i] >> 4) & 0xF, 16));
                hex.append(Character.forDigit(digest[i] & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            // SHA-256 is guaranteed on Java/Android; last-resort key.
            return "tts-" + Integer.toHexString(material.hashCode());
        }
    }

    /**
     * Rough estimate of spoken duration, for scheduling only
     * (e.g. when to reopen the mic). This is an approximation
     * based on ~13 non-space characters per second at speed 1.0
     * plus a short pause per sentence ending — real TTS timing
     * varies and this must never be shown as a measured value.
     */
    static long estimateSpeechMs(String text, double speed) {
        if (text == null || text.trim().isEmpty()) {
            return 0;
        }
        double s = speed > 0 ? speed : 1.0;
        int chars = 0;
        int pauses = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c)) {
                chars++;
            }
            if (isTerminator(c)) {
                pauses++;
            }
        }
        long ms = Math.round(chars * 75.0 / s) + pauses * 250L;
        return Math.max(300L, ms);
    }

    // ---- helpers -------------------------------------------------

    private static boolean isTerminator(char c) {
        return c == '.' || c == '؟' || c == '!' || c == '…'
                || c == '?';
    }

    /** Raw sentences with terminators kept; empties dropped. */
    private static List<String> rawSentences(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                addPiece(out, cur);
                continue;
            }
            cur.append(c);
            if (isTerminator(c)) {
                // Swallow runs like "..." or "?!" into one ending,
                // but a '.' between digits (3.5) is not an ending.
                if (c == '.' && i > 0 && i + 1 < n
                        && Character.isDigit(text.charAt(i - 1))
                        && Character.isDigit(text.charAt(i + 1))) {
                    continue;
                }
                while (i + 1 < n && isTerminator(text.charAt(i + 1))) {
                    cur.append(text.charAt(++i));
                }
                addPiece(out, cur);
            }
        }
        addPiece(out, cur);
        return out;
    }

    private static void addPiece(List<String> out, StringBuilder cur) {
        String piece = cur.toString().trim();
        cur.setLength(0);
        // Drop pieces that are only punctuation/spaces.
        boolean hasWord = false;
        for (int i = 0; i < piece.length(); i++) {
            if (Character.isLetterOrDigit(piece.charAt(i))) {
                hasWord = true;
                break;
            }
        }
        if (hasWord) {
            out.add(piece);
        }
    }

    /**
     * Index to cut at so the head is at most limit chars and ends
     * at a word boundary; hard cut at limit if there is no space
     * in a reasonable range (single very long word).
     */
    private static int wordBoundaryBefore(String s, int limit) {
        if (s.length() <= limit) {
            return s.length();
        }
        int space = s.lastIndexOf(' ', limit);
        // Prefer a comma-style pause when it is not too early.
        int comma = Math.max(s.lastIndexOf('،', limit),
                s.lastIndexOf(',', limit));
        if (comma > limit / 2 && comma + 1 > space) {
            return comma + 1;
        }
        if (space > 0) {
            return space;
        }
        return limit;
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        boolean lastWasSpace = true; // also trims leading space
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!lastWasSpace) {
                    sb.append(' ');
                    lastWasSpace = true;
                }
            } else if (isPunctuation(c)) {
                // dropped entirely
            } else {
                sb.append(Character.toLowerCase(c));
                lastWasSpace = false;
            }
        }
        return sb.toString().trim();
    }

    private static boolean isPunctuation(char c) {
        return ".؟!…?،,؛;:«»\"'()[]{}-–—/\\|".indexOf(c) >= 0;
    }
}

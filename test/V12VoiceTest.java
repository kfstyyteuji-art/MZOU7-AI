package com.teuji.mzou7agent;

import java.util.List;

/**
 * Desktop-JVM tests for v12 fast voice: Arabic sentence splitting,
 * long-text chunking, first sentence / short first reply, honest
 * timing line (full and partial), barge-in, common phrases and
 * stable cache keys.
 */
public class V12VoiceTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static boolean allWithin(List<String> chunks, int max) {
        for (String c : chunks) {
            if (c == null || c.trim().isEmpty() || c.length() > max) {
                return false;
            }
        }
        return true;
    }

    public static void main(String[] args) {
        // Constants.
        check("SILENCE_MS is 650", VoiceSpeed.SILENCE_MS == 650);
        check("REOPEN_DELAY_MS is 120",
                VoiceSpeed.REOPEN_DELAY_MS == 120);
        check("FIRST_SENTENCE_MAX_CHARS is 140",
                VoiceSpeed.FIRST_SENTENCE_MAX_CHARS == 140);
        check("common phrases present",
                VoiceSpeed.COMMON_PHRASES.length >= 8);

        // Arabic multi-sentence split (. ؟ ! … and newline).
        String multi = "فتحت لك يوتيوب وحطيت أول فيديو بيطلع قدامك "
                + "على الشاشة هلا. بدك أكمل وأشغل الفيديو ولا "
                + "أدور على شي تاني؟ تمام! رح أكمل لحالي…\n"
                + "وبعدين بنرجع نحكي عن المهمة اللي بعدها سوا";
        List<String> chunks = VoiceSpeed.splitSentences(multi, 140);
        check("multi-sentence splits into several chunks",
                chunks.size() >= 3);
        check("multi-sentence chunks within 140, none empty",
                allWithin(chunks, 140));
        check("first chunk starts with first sentence",
                chunks.get(0).startsWith("فتحت لك يوتيوب"));
        String joined = String.join(" ", chunks);
        check("split keeps all content",
                joined.contains("أدور على شي تاني")
                        && joined.contains("المهمة اللي بعدها"));

        // Short pieces merge instead of tiny utterances.
        List<String> shorts = VoiceSpeed.splitSentences(
                "تمام. حاضر. خلصت.", 140);
        check("short sentences merge into one chunk",
                shorts.size() == 1
                        && shorts.get(0).contains("تمام")
                        && shorts.get(0).contains("خلصت"));

        // Empty / null / punctuation-only input.
        check("null text -> no chunks",
                VoiceSpeed.splitSentences(null, 140).isEmpty());
        check("blank text -> no chunks",
                VoiceSpeed.splitSentences("   \n ", 140).isEmpty());
        check("punctuation only -> no chunks",
                VoiceSpeed.splitSentences("...؟!", 140).isEmpty());

        // Long text without punctuation: cut at word boundaries.
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            longText.append("كلمة ");
        }
        List<String> longChunks = VoiceSpeed.splitSentences(
                longText.toString().trim(), 100);
        check("long text chunked, each <= 100, none empty",
                longChunks.size() >= 8 && allWithin(longChunks, 100));
        int words = 0;
        for (String c : longChunks) {
            words += c.split(" ").length;
        }
        check("long text keeps all 200 words", words == 200);

        // Single over-long word: hard cut still respects the cap.
        StringBuilder oneWord = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            oneWord.append('ا');
        }
        List<String> hard = VoiceSpeed.splitSentences(
                oneWord.toString(), 100);
        check("over-long word hard-cut within cap",
                hard.size() == 3 && allWithin(hard, 100));

        // Decimal point is not a sentence ending.
        check("decimal kept inside sentence",
                VoiceSpeed.firstSentence("السعر 3.5 دينار بس. تمام؟")
                        .contains("3.5"));

        // First sentence.
        check("firstSentence with ؟",
                "شو بدك أعمل هلا؟".equals(VoiceSpeed.firstSentence(
                        "شو بدك أعمل هلا؟ أنا جاهز على طول.")));
        check("firstSentence with newline",
                "تمام خلصت".equals(VoiceSpeed.firstSentence(
                        "تمام خلصت\nشو اللي بعدها؟")));
        check("firstSentence without terminator is whole text",
                "حاضر".equals(VoiceSpeed.firstSentence("حاضر")));
        check("firstSentence null/empty is empty",
                VoiceSpeed.firstSentence(null).isEmpty()
                        && VoiceSpeed.firstSentence("  ").isEmpty());

        // Short first reply.
        check("shortFirstReply leaves short reply unchanged",
                "تمام، خلصت.".equals(VoiceSpeed.shortFirstReply(
                        "تمام، خلصت. شو المهمة اللي بعدها؟")));
        StringBuilder longFirst = new StringBuilder("رح أشرح لك ");
        for (int i = 0; i < 40; i++) {
            longFirst.append("بالتفصيل ");
        }
        longFirst.append("وبعدين بنكمل. جملة تانية ما بتنحكى هلا.");
        String reply = VoiceSpeed.shortFirstReply(longFirst.toString());
        check("shortFirstReply capped at 140 with ellipsis",
                reply.length() <= 140 && reply.endsWith("…"));
        String head = reply.substring(0, reply.length() - 1).trim();
        check("shortFirstReply cuts at a word boundary",
                longFirst.toString().startsWith(head)
                        && longFirst.charAt(head.length()) == ' ');
        check("shortFirstReply empty input",
                VoiceSpeed.shortFirstReply(null).isEmpty());

        // Timing line: full, partial, nothing measured.
        String full = VoiceSpeed.timingLineAr(850, 300, 900, 400);
        check("timing full shows stages and total 2450",
                full.contains("850ms") && full.contains("300ms")
                        && full.contains("900ms")
                        && full.contains("400ms")
                        && full.contains("المجموع: 2450ms")
                        && !full.contains("—"));
        String partial = VoiceSpeed.timingLineAr(850, -1, 900, -1);
        check("timing partial shows — and measured-only total",
                partial.contains("—")
                        && partial.contains("850ms")
                        && partial.contains("900ms")
                        && partial.contains("1750ms")
                        && partial.contains("للمقاس فقط"));
        String none = VoiceSpeed.timingLineAr(-1, -1, -1, -1);
        check("timing unmeasured shows — total, no fake numbers",
                none.contains("المجموع: —") && !none.contains("ms"));

        // Barge-in: only when speaking and user starts talking.
        check("barge-in while speaking + user talks",
                VoiceSpeed.shouldBargeIn(true, true));
        check("no barge-in when user silent",
                !VoiceSpeed.shouldBargeIn(true, false));
        check("no barge-in when not speaking",
                !VoiceSpeed.shouldBargeIn(false, true));
        check("no barge-in when both idle",
                !VoiceSpeed.shouldBargeIn(false, false));

        // Common phrases with normalization.
        check("common: exact", VoiceSpeed.isCommonPhrase("تمام"));
        check("common: punctuation and spaces ignored",
                VoiceSpeed.isCommonPhrase("  تمام!  "));
        check("common: question mark optional",
                VoiceSpeed.isCommonPhrase("شو المهمة اللي بعدها"));
        check("common: extra spaces collapsed",
                VoiceSpeed.isCommonPhrase("شو   المهمة   اللي بعدها؟"));
        check("not common: ordinary command",
                !VoiceSpeed.isCommonPhrase("افتح يوتيوب"));
        check("not common: null/empty",
                !VoiceSpeed.isCommonPhrase(null)
                        && !VoiceSpeed.isCommonPhrase(""));

        // Cache keys: stable, distinct, filename-safe.
        String k1 = VoiceSpeed.cacheKey("تمام", "voice-a", 1.0);
        String k2 = VoiceSpeed.cacheKey("تمام", "voice-a", 1.0);
        check("cache key stable for same inputs", k1.equals(k2));
        check("cache key differs by text",
                !k1.equals(VoiceSpeed.cacheKey("حاضر", "voice-a", 1.0)));
        check("cache key differs by voice",
                !k1.equals(VoiceSpeed.cacheKey("تمام", "voice-b", 1.0)));
        check("cache key differs by speed",
                !k1.equals(VoiceSpeed.cacheKey("تمام", "voice-a", 1.25)));
        check("cache key filename-safe hex",
                k1.matches("tts-[0-9a-f]+"));
        check("cache key tolerates nulls",
                VoiceSpeed.cacheKey(null, null, 1.0)
                        .matches("tts-[0-9a-f]+"));

        // Speech estimate: rough, monotonic in length and speed.
        check("estimate empty is 0",
                VoiceSpeed.estimateSpeechMs("", 1.0) == 0
                        && VoiceSpeed.estimateSpeechMs(null, 1.0) == 0);
        long shortEst = VoiceSpeed.estimateSpeechMs("تمام", 1.0);
        long longEst = VoiceSpeed.estimateSpeechMs(
                "تمام، خلصت المهمة كلها وفتحت التطبيق اللي طلبته مني",
                1.0);
        check("estimate grows with length", longEst > shortEst);
        check("estimate shrinks with faster speed",
                VoiceSpeed.estimateSpeechMs("تمام، خلصت المهمة", 2.0)
                        < VoiceSpeed.estimateSpeechMs(
                                "تمام، خلصت المهمة", 1.0));

        System.out.println("V12VoiceTest: " + pass + " passed, "
                + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}

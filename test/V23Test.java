package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * v23 tests: video frames, media preview persistence,
 * attachment staging (no auto-send), wake phrase matching.
 */
public class V23Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static short[] tone(double freq, double sec,
                                double amp, double wobble) {
        int n = (int) (WakeWordEngine.SAMPLE_RATE * sec);
        short[] out = new short[n + WakeWordEngine.SAMPLE_RATE / 2];
        for (int i = 0; i < n; i++) {
            double t = i / (double) WakeWordEngine.SAMPLE_RATE;
            double f = freq * (1 + wobble * Math.sin(2 * Math.PI * 3 * t));
            double env = Math.min(1, Math.min(i, n - i) / 400.0);
            out[i + 800] = (short) (32767 * amp * env
                    * (0.7 * Math.sin(2 * Math.PI * f * t)
                    + 0.3 * Math.sin(4 * Math.PI * f * t)));
        }
        return out;
    }

    public static void main(String[] args) {
        // 1) video: representative frames across the clip
        long[] times = MediaAnalyzer.frameTimesMs(60000, 8);
        check("video 60s -> 8 frames", times.length == 8);
        check("video frames spread", times[0] < 6000
                && times[7] > 50000);
        check("video short fewer frames",
                MediaAnalyzer.frameTimesMs(1500, 8).length == 3);
        String vp = MediaAnalyzer.videoPrompt(
                "شو صار بالفيديو؟", "المدة دقيقة",
                times, "مرحبا بالجميع");
        check("video prompt timeline", vp.contains("زمنياً")
                && vp.contains("0:03") || vp.contains("توقيت"));
        check("video prompt transcript", vp.contains("مرحبا بالجميع"));
        check("اعمل مثل اللي بالفيديو do-like",
                MediaAnalyzer.classifyRequest(
                        "اعمل مثل اللي بالفيديو")
                        == MediaAnalyzer.REQ_DO_LIKE);
        check("شو بالفيديو analyze",
                MediaAnalyzer.classifyRequest("شو صار بالفيديو؟")
                        == MediaAnalyzer.REQ_ANALYZE);

        // 2) media persists in chat history (image + video)
        ChatHistoryLogic.Conversation c =
                new ChatHistoryLogic.Conversation();
        c.startedAt = 123L;
        c.add("🧑 أنت: شو هاي الصورة؟", 0,
                "image|file:///data/chat_media/a.jpg");
        c.add("هاي سيارة", 1, "");
        c.add("", 0, "video|content://media/external/video/9");
        ChatHistoryLogic.Conversation back =
                ChatHistoryLogic.decode(ChatHistoryLogic.encode(c));
        check("history keeps image media",
                "image|file:///data/chat_media/a.jpg"
                        .equals(back.mediaAt(0)));
        check("history keeps video media",
                back.mediaAt(2).startsWith("video|"));
        check("history text intact",
                back.texts.get(1).equals("هاي سيارة"));
        // old v22 encoding still decodes
        String old = "99\n0:5:hello1:2:hi";
        ChatHistoryLogic.Conversation oldC =
                ChatHistoryLogic.decode(old);
        check("old history decodes", oldC.texts.size() == 2
                && oldC.mediaAt(0).isEmpty());
        List<ChatHistoryLogic.Conversation> arch =
                new ArrayList<ChatHistoryLogic.Conversation>();
        arch.add(c);
        List<ChatHistoryLogic.Conversation> archBack =
                ChatHistoryLogic.decodeArchive(
                        ChatHistoryLogic.encodeArchive(arch));
        check("archive keeps media",
                archBack.get(0).mediaAt(2).startsWith("video|"));

        // 3) staging: pick != send, no analysis before press
        AttachmentLogic.Staging st = new AttachmentLogic.Staging();
        st.stage("file:///a.jpg", "image");
        st.stage("file:///b.mp4", "video");
        st.stage("file:///a.jpg", "image"); // duplicate ignored
        check("staged 2 previews", st.size() == 2);
        check("no analyze before send", !st.mayAnalyze());
        st.removeAt(0);
        check("delete staged", st.size() == 1
                && st.items.get(0).kind.equals("video"));
        st.stage("file:///c.jpg", "image");
        List<AttachmentLogic.Pending> sent = st.pressSend();
        check("send snapshots + clears", sent.size() == 2
                && st.isEmpty());
        check("media string roundtrip",
                "image".equals(AttachmentLogic.kindOfMediaString(
                        sent.get(1).mediaString()))
                && "file:///c.jpg".equals(
                        AttachmentLogic.uriOfMediaString(
                                sent.get(1).mediaString())));
        check("kind from mime",
                "video".equals(AttachmentLogic.kindForMime(
                        "video/mp4", "x"))
                && "image".equals(AttachmentLogic.kindForMime(
                        null, "photo.png")));

        // 4) wake: exact phrase, consistency, realistic match
        check("wake phrase يا + name",
                "يا سبعة".equals(
                        WakeWordEngine.wakePhraseAr("سبعة")));
        List<float[][]> templates = new ArrayList<float[][]>();
        for (int i = 0; i < 3; i++) {
            float[][] f = WakeWordEngine.features(
                    tone(180 + i * 6, 0.85, 0.5, 0.03));
            check("enroll sample " + (i + 1) + " features",
                    f != null);
            check("enroll sample " + (i + 1) + " consistent",
                    WakeWordEngine.sampleConsistent(f, templates));
            templates.add(f);
        }
        short[] call = tone(186, 0.9, 0.45, 0.04);
        double[] score = WakeWordEngine.matchScore(
                call, templates, 0.85);
        check("same voice call matches", score[0] >= 0
                && score[0] <= score[1]);
        check("isWake same voice",
                WakeWordEngine.isWake(call, templates, 0.85));
        float[][] alien = WakeWordEngine.features(
                tone(520, 0.4, 0.5, 0.25));
        check("alien sample inconsistent or far",
                alien == null || !WakeWordEngine
                        .sampleConsistent(alien, templates)
                        || WakeWordEngine.bestDistance(
                                alien, templates) > score[0]);
        check("silence never wakes",
                !WakeWordEngine.isWake(
                        new short[8000], templates, 1.0));

        // 5) design: true white / true black themes
        Ui.applyTheme(false);
        check("light bg white", Ui.BG == 0xFFFFFFFF && !Ui.dark);
        Ui.applyTheme(true);
        check("dark bg black", Ui.BG == 0xFF000000 && Ui.dark);
        Ui.applyTheme(false);

        System.out.println("V23Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

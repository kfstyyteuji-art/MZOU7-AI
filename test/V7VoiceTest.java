package com.teuji.mzou7agent;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Desktop-JVM tests for the v7 voice engine's isolatable parts: WAV
 * header construction, provider response parsing (fake bodies shaped
 * like the live ones captured 2026-12-20), overlap gate, settings
 * round-trip/clamping, chunking, level math and Arabic error mapping.
 * Android-only paths (AudioRecord/MediaPlayer) are compile-checked
 * against android.jar, not run here.
 *
 * Run:  javac -encoding UTF-8 -d /tmp/at \
 *         src/com/teuji/mzou7agent/Json.java \
 *         src/com/teuji/mzou7agent/VoiceEngine.java \
 *         test/V7VoiceTest.java        (needs android.jar on -cp)
 *       java -cp /tmp/at com.teuji.mzou7agent.V7VoiceTest
 */
public class V7VoiceTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static int le32(byte[] b, int off) {
        return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8)
                | ((b[off + 2] & 0xff) << 16) | ((b[off + 3] & 0xff) << 24);
    }

    public static void main(String[] args) {
        // --- WAV header ---
        byte[] pcm = new byte[32000]; // 1s of 16kHz mono PCM16
        pcm[0] = 0x34;
        pcm[1] = 0x12;
        byte[] wav = VoiceEngine.wrapPcm16AsWav(pcm, 16000);
        check("wav total size", wav.length == 44 + 32000);
        check("wav RIFF magic", wav[0] == 'R' && wav[1] == 'I'
                && wav[2] == 'F' && wav[3] == 'F');
        check("wav riff size", le32(wav, 4) == 36 + 32000);
        check("wav WAVE/fmt/data", wav[8] == 'W' && wav[12] == 'f'
                && wav[36] == 'd');
        check("wav sample rate", le32(wav, 24) == 16000);
        check("wav byte rate", le32(wav, 28) == 32000);
        check("wav data size", le32(wav, 40) == 32000);
        check("wav pcm preserved", wav[44] == 0x34 && wav[45] == 0x12);
        check("wav empty pcm", VoiceEngine.wrapPcm16AsWav(
                new byte[0], 16000).length == 44);

        // --- Level math ---
        check("level silence", VoiceEngine.rmsLevel(
                new short[1600], 1600) == 0f);
        short[] loud = new short[1600];
        for (int i = 0; i < loud.length; i++) loud[i] = 16384;
        float lv = VoiceEngine.rmsLevel(loud, loud.length);
        check("level half-scale ~0.5", lv > 0.49f && lv < 0.51f);
        check("level null safe", VoiceEngine.rmsLevel(null, 10) == 0f);

        // --- Audio format sniffing (TTS.ai sent WAV named .mp3 live) ---
        check("sniff wav", "wav".equals(
                VoiceEngine.sniffAudioFormat(wav)));
        check("sniff mp3 id3", "mp3".equals(VoiceEngine.sniffAudioFormat(
                new byte[]{'I', 'D', '3', 4, 0})));
        check("sniff mp3 frame", "mp3".equals(
                VoiceEngine.sniffAudioFormat(
                        new byte[]{(byte) 0xff, (byte) 0xfb, 0, 0})));
        check("sniff ogg", "ogg".equals(VoiceEngine.sniffAudioFormat(
                new byte[]{'O', 'g', 'g', 'S', 0})));
        check("sniff garbage", "".equals(VoiceEngine.sniffAudioFormat(
                "{\"error\":1}".getBytes(StandardCharsets.UTF_8))));

        // --- Kilo STT parsing (shape captured live) ---
        String kiloBody = "{\"choices\":[{\"finish_reason\":\"stop\","
                + "\"message\":{\"role\":\"assistant\","
                + "\"content\":\"افتح الواتساب وابعت رسالة لأحمد\","
                + "\"reasoning\":\"thinking...\"}}]}";
        check("kilo transcript", "افتح الواتساب وابعت رسالة لأحمد"
                .equals(VoiceEngine.parseKiloTranscript(kiloBody)));
        check("kilo empty content", "".equals(
                VoiceEngine.parseKiloTranscript(
                        "{\"choices\":[{\"message\":{\"content\":\"\"}}]}")));
        check("kilo garbage", "".equals(
                VoiceEngine.parseKiloTranscript("not json")));
        check("kilo null", "".equals(VoiceEngine.parseKiloTranscript(null)));
        String payload = VoiceEngine.kiloPayload(wav);
        check("kilo payload model", payload.contains(
                "nemotron-3-nano-omni"));
        check("kilo payload audio part", payload.contains("input_audio")
                && payload.contains("\"format\":\"wav\""));

        // --- OVH whisper parsing + multipart ---
        check("ovh transcript", "مرحبا بالعالم".equals(
                VoiceEngine.parseOvhTranscript(
                        "{\"text\":\" مرحبا بالعالم \"}")));
        check("ovh empty", "".equals(
                VoiceEngine.parseOvhTranscript("{\"text\":\"\"}")));
        byte[] mp = VoiceEngine.buildMultipart("BOUND",
                "whisper-large-v3-turbo", "ar", wav);
        String mpHead = new String(mp, 0, Math.min(mp.length, 400),
                StandardCharsets.UTF_8);
        check("multipart model field", mpHead.contains("whisper-large-v3"));
        check("multipart language field", mpHead.contains("name=\"language\""));
        check("multipart file field", mpHead.contains("filename=\"voice.wav\""));
        check("multipart closing boundary", new String(mp,
                StandardCharsets.ISO_8859_1).endsWith("--BOUND--\r\n"));

        // --- TTS.ai submit/poll parsing (shapes captured live) ---
        check("tts submit uuid", "4ecacca9b6cc4857a81d12a1aa649a6e"
                .equals(VoiceEngine.parseTtsSubmitUuid(
                        "{\"uuid\":\"4ecacca9b6cc4857a81d12a1aa649a6e\","
                        + "\"status\":\"queued\",\"credits_used\":0}")));
        String[] done = VoiceEngine.parseTtsPoll(
                "{\"status\":\"completed\",\"result_url\":"
                + "\"https://cdn.tts.ai/x/tts_output.mp3\"}");
        check("tts poll completed", "completed".equals(done[0])
                && done[1].startsWith("https://cdn.tts.ai/"));
        String[] proc = VoiceEngine.parseTtsPoll(
                "{\"status\":\"processing\"}");
        check("tts poll processing", "processing".equals(proc[0])
                && proc[1].isEmpty());
        check("tts poll garbage", "".equals(
                VoiceEngine.parseTtsPoll("oops")[0]));
        VoiceEngine.Settings def = new VoiceEngine.Settings();
        String ttsPayload = VoiceEngine.ttsAiPayload("مرحبا", def);
        check("tts payload kareem", ttsPayload.contains("ar_JO-kareem-medium"));
        check("tts payload piper+ar", ttsPayload.contains("\"piper\"")
                && ttsPayload.contains("\"language\":\"ar\""));

        // --- Transcript cleaning ---
        check("clean quotes", "مرحبا".equals(
                VoiceEngine.cleanTranscript("\"مرحبا\"")));
        check("clean fence", "مرحبا".equals(
                VoiceEngine.cleanTranscript("```\nمرحبا\n```")));
        check("clean plain", "مرحبا".equals(
                VoiceEngine.cleanTranscript("  مرحبا  ")));

        // --- Overlap gate ---
        VoiceEngine.Gate gate = new VoiceEngine.Gate();
        check("gate idle can listen+speak",
                gate.canListen() && gate.canSpeak());
        check("gate enter recording",
                gate.tryEnter(VoiceEngine.State.RECORDING));
        check("gate no listen while recording", !gate.canListen());
        check("gate no speak while recording", !gate.canSpeak());
        check("gate second enter refused",
                !gate.tryEnter(VoiceEngine.State.SYNTHESIZING));
        gate.force(VoiceEngine.State.TRANSCRIBING);
        check("gate no speak while transcribing", !gate.canSpeak());
        gate.toIdle();
        check("gate enter synthesizing",
                gate.tryEnter(VoiceEngine.State.SYNTHESIZING));
        check("gate no listen while synthesizing", !gate.canListen());
        gate.force(VoiceEngine.State.SPEAKING);
        check("gate no listen while speaking", !gate.canListen());
        check("gate flush speak allowed while speaking", gate.canSpeak());
        gate.toIdle();
        check("gate back to idle", gate.canListen()
                && gate.state() == VoiceEngine.State.IDLE);

        // --- Settings clamp + JSON round-trip ---
        VoiceEngine.Settings s = new VoiceEngine.Settings();
        s.speed = 9.0;
        s.pitch = 0.01;
        s.volume = 2.0;
        s.maxRecordSec = 600;
        s.clamped();
        check("settings speed clamped", s.speed == 2.0);
        check("settings pitch clamped", s.pitch == 0.5);
        check("settings volume clamped", s.volume == 1.0);
        check("settings record cap 45s (OVH 2MB)", s.maxRecordSec == 45);
        VoiceEngine.Settings s2 = new VoiceEngine.Settings();
        s2.voiceId = "en_US-amy-medium";
        s2.speed = 1.25;
        s2.pitch = 0.8;
        s2.volume = 0.6;
        s2.sttOrder = "ovh,kilo";
        VoiceEngine.Settings back =
                VoiceEngine.Settings.fromJson(s2.toJson());
        check("settings roundtrip voice",
                "en_US-amy-medium".equals(back.voiceId));
        check("settings roundtrip numbers", back.speed == 1.25
                && back.pitch == 0.8 && back.volume == 0.6);
        check("settings roundtrip order", "ovh,kilo".equals(back.sttOrder));
        check("settings language from voice", "en".equals(back.language()));
        check("settings garbage json defaults",
                VoiceEngine.Settings.fromJson("oops").speed == 1.05);
        check("settings default voice kareem",
                "ar_JO-kareem-medium".equals(def.voiceId)
                        && "ar".equals(def.language()));

        // --- STT order parsing ---
        check("order default", VoiceEngine.parseOrder(null)
                .toString().equals("[kilo, ovh]"));
        check("order custom", VoiceEngine.parseOrder("ovh, kilo, ovh")
                .toString().equals("[ovh, kilo]"));
        check("order system only", VoiceEngine.parseOrder("system")
                .toString().equals("[system]"));
        check("order junk falls back", VoiceEngine.parseOrder("x,y")
                .toString().equals("[kilo, ovh]"));

        // --- Chunking under the 500-char anonymous cap ---
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            longText.append("هذه جملة عربية للاختبار رقم ").append(i)
                    .append(". ");
        }
        List<String> chunks = VoiceEngine.chunkText(
                longText.toString(), VoiceEngine.TTS_CHUNK_CHARS);
        boolean allUnder = chunks.size() > 1;
        for (String c : chunks) {
            if (c.length() > VoiceEngine.TTS_CHUNK_CHARS || c.isEmpty()) {
                allUnder = false;
            }
        }
        check("chunking splits under cap", allUnder);
        check("chunking short text single",
                VoiceEngine.chunkText("مرحبا", 450).size() == 1);
        check("chunking empty", VoiceEngine.chunkText("", 450).isEmpty());
        StringBuilder noSpaces = new StringBuilder();
        for (int i = 0; i < 1000; i++) noSpaces.append('a');
        List<String> hard = VoiceEngine.chunkText(noSpaces.toString(), 450);
        check("chunking hard cut", hard.size() == 3
                && hard.get(0).length() == 450);

        // --- Arabic error mapping is distinct per kind ---
        String e429 = VoiceEngine.errorForHttp("kilo", 429, "");
        String e401 = VoiceEngine.errorForHttp("ttsai", 401, "");
        String e500 = VoiceEngine.errorForHttp("ovh", 503, "");
        String e413 = VoiceEngine.errorForHttp("ovh", 413, "");
        check("error 429 mentions limit", e429.contains("429")
                && e429.contains("حدّه"));
        check("error 401 mentions key", e401.contains("401")
                && e401.contains("مفتاح"));
        check("error 500 mentions server", e500.contains("503"));
        check("error 413 mentions shorter", e413.contains("أقصر"));
        check("errors distinct", !e429.equals(e401)
                && !e401.equals(e500) && !e500.equals(e413));

        System.out.println("RESULT pass=" + pass + " fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}

package com.teuji.mzou7agent;

/** v29: male/female voice + automatic language/dialect. */
public class V29Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // Language detection by script.
        check("japanese", "ja".equals(LanguageSense
                .detect("こんにちは、元気ですか").code));
        check("korean", "ko".equals(LanguageSense
                .detect("안녕하세요 오늘 어때요").code));
        check("chinese", "zh".equals(LanguageSense
                .detect("你好，今天怎么样").code));
        check("russian", "ru".equals(LanguageSense
                .detect("Привет, как дела").code));
        check("hindi", "hi".equals(LanguageSense
                .detect("नमस्ते, तुम कैसे हो").code));

        // Latin-script languages by stopwords.
        check("english", "en".equals(LanguageSense
                .detect("Hello, how are you today? "
                        + "Please make me a game").code));
        check("french", "fr".equals(LanguageSense
                .detect("Bonjour, comment ça va ? "
                        + "Merci pour ton aide").code));
        check("spanish", "es".equals(LanguageSense
                .detect("Hola, como estas? "
                        + "Quiero una foto por favor").code));
        check("german", "de".equals(LanguageSense
                .detect("Hallo, wie geht es dir? "
                        + "Ich danke dir bitte").code));

        // Arabic dialects.
        check("jordanian", "jordanian".equals(LanguageSense
                .detect("هلا أخوي شو أخبارك هيك بدي احكي معك")
                .dialect));
        check("tunisian", "tunisian".equals(LanguageSense
                .detect("عسلامة شنوة أخبارك برشا نحب نحكي معاك توة")
                .dialect));
        check("moroccan", "moroccan".equals(LanguageSense
                .detect("لاباس شنو خبارك بغيت نهضر معاك دابا بزاف")
                .dialect));
        check("egyptian", "egyptian".equals(LanguageSense
                .detect("ازيك عامل ايه عايز اكلمك دلوقتي كده")
                .dialect));
        check("gulf", "gulf".equals(LanguageSense
                .detect("هلا والله شلونك وايد مشتاق لك الحين")
                .dialect));
        check("msa fallback", "msa".equals(LanguageSense
                .detect("أريد أن أتعلم البرمجة من الأساسيات")
                .dialect));
        check("franco arabic", "ar".equals(LanguageSense
                .detect("kifak shu akhbarak ana baddi ahki maak")
                .code));
        check("empty default jordanian",
                "jordanian".equals(
                        LanguageSense.detect("").dialect));

        // Prompt instruction forces the reply language.
        check("en instruction", LanguageSense.promptInstruction(
                LanguageSense.detect("Hello how are you"))
                .contains("ONLY in English"));
        check("ja instruction", LanguageSense.promptInstruction(
                LanguageSense.detect("こんにちは"))
                .contains("Japanese"));
        check("tn instruction", LanguageSense.promptInstruction(
                LanguageSense.detect("شنوة برشا توة"))
                .contains("تونسية"));

        // Instant greetings in the user's language.
        check("en greeting", LanguageSense.localGreeting(
                LanguageSense.detect("hello"), "hello")
                .startsWith("Hey"));
        check("ja greeting", LanguageSense.localGreeting(
                LanguageSense.detect("こんにちは"), "こんにちは")
                .contains("やあ"));
        check("no greeting for question",
                LanguageSense.localGreeting(
                        LanguageSense.detect("what is gravity"),
                        "what is gravity").isEmpty());

        // Male/female voice per language.
        check("ar male kareem", "ar_JO-kareem-medium".equals(
                VoiceEngine.providerVoiceId(
                        VoiceEngine.voiceFor("ar", "male"))));
        VoiceEngine.Voice arF =
                VoiceEngine.voiceFor("ar", "female");
        check("ar female pitch voice",
                "female".equals(arF.gender)
                        && arF.pitchAdj > 1.2);
        check("en female real", "female".equals(
                VoiceEngine.voiceFor("en", "female").gender)
                && "kokoro".equals(
                        VoiceEngine.voiceFor("en", "female").model));
        check("en male real", "male".equals(
                VoiceEngine.voiceFor("en", "male").gender));
        check("ja female real", "jf_alpha".equals(
                VoiceEngine.voiceFor("ja", "female").id));
        check("es both", "male".equals(
                VoiceEngine.voiceFor("es", "male").gender)
                && "female".equals(
                        VoiceEngine.voiceFor("es", "female")
                                .gender));
        check("unknown lang fallback",
                VoiceEngine.voiceFor("xx", "female") != null);

        // Gender persists in settings JSON.
        VoiceEngine.Settings vs = new VoiceEngine.Settings();
        vs.gender = "female";
        VoiceEngine.Settings back =
                VoiceEngine.Settings.fromJson(vs.toJson());
        check("gender round trip", "female".equals(back.gender));
        VoiceEngine.Settings bad = new VoiceEngine.Settings();
        bad.gender = "robot";
        check("gender clamped",
                "male".equals(bad.clamped().gender));

        // Payload carries the voice's own model.
        VoiceEngine.Settings en = new VoiceEngine.Settings();
        en.gender = "female";
        en.voiceId = "af_heart";
        String payload = VoiceEngine.ttsAiPayload("Hello", en);
        check("kokoro payload", payload.contains(
                "\"model\":\"kokoro\"")
                && payload.contains("af_heart")
                && payload.contains("\"language\":\"en\""));

        // STT multipart: empty language = auto-detect.
        String mp = new String(VoiceEngine.buildMultipart(
                "bnd", "whisper-large-v3-turbo", "",
                new byte[]{1, 2, 3}),
                java.nio.charset.StandardCharsets.UTF_8);
        check("stt auto language", !mp.contains("name=\"language\""));
        String mpAr = new String(VoiceEngine.buildMultipart(
                "bnd", "m", "ar", new byte[]{1}),
                java.nio.charset.StandardCharsets.UTF_8);
        check("stt forced language kept",
                mpAr.contains("name=\"language\""));

        // Fixed language choices.
        check("auto is null fixed",
                LanguageSense.forFixedCode("auto") == null);
        check("fixed ja", "ja".equals(
                LanguageSense.forFixedCode("ja").code));
        check("sample lines", LanguageSense.sampleLine("ja")
                .contains("声")
                && LanguageSense.sampleLine("ar")
                        .contains("صوتي"));

        // Religion understanding + respect.
        check("religion topic prayer",
                ReligionSense.isReligionTopic(
                        "شو مواقيت الصلاة اليوم بعمان"));
        check("religion topic christmas",
                ReligionSense.isReligionTopic(
                        "متى عيد الميلاد عند الكاثوليك"));
        check("religion topic buddhist",
                ReligionSense.isReligionTopic(
                        "اشرحلي عن البوذية وعباداتها"));
        check("religion topic english",
                ReligionSense.isReligionTopic(
                        "when is Diwali this year"));
        check("not religion topic",
                !ReligionSense.isReligionTopic(
                        "افتح يوتيوب وشغل فيديو سيارات"));
        check("prayer times need fresh",
                ReligionSense.needsFreshData(
                        "شو مواقيت الصلاة اليوم"));
        check("eid date needs fresh",
                ReligionSense.needsFreshData(
                        "متى عيد الفطر هالسنة"));
        check("belief question no fresh needed",
                !ReligionSense.needsFreshData(
                        "شو معتقدات البهائية"));
        String ri = ReligionSense.promptInstruction();
        check("respect instruction", ri.contains("احترم")
                && ri.contains("دون إساءة")
                && ri.contains("تبشير")
                && ri.contains("البحث الحي"));

        System.out.println("V29Test: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

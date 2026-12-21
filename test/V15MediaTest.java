package com.teuji.mzou7agent;

import java.util.List;

/**
 * v15: media analysis pure logic (request classification,
 * frame sampling, vision chain, reply parsing, «اعمل مثل…»
 * task building) and the learning store (merge/dedupe,
 * summary/list/delete, suggestions, lessons, commands,
 * JSON round-trip). Android decode/network paths are not
 * exercised here; compile against android.jar, run on JVM.
 */
public class V15MediaTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // ---- 1) classifyRequest: analyze vs do-like vs edit ----
        check("classify: question about image",
                MediaAnalyzer.classifyRequest("شو هاي الصورة؟")
                        == MediaAnalyzer.REQ_ANALYZE);
        check("classify: analyze video",
                MediaAnalyzer.classifyRequest("حلل الفيديو وقلي شو فيه")
                        == MediaAnalyzer.REQ_ANALYZE);
        check("classify: do like image",
                MediaAnalyzer.classifyRequest("اعمل مثل اللي بالصورة")
                        == MediaAnalyzer.REQ_DO_LIKE);
        check("classify: do like video with twist",
                MediaAnalyzer.classifyRequest(
                        "اعملي نفس اللي بالفيديو بس لعيد ميلاد أختي")
                        == MediaAnalyzer.REQ_DO_LIKE);
        check("classify: design like this",
                MediaAnalyzer.classifyRequest("صمم مثل هاي")
                        == MediaAnalyzer.REQ_DO_LIKE);
        check("classify: want same as picture",
                MediaAnalyzer.classifyRequest("بدي نفس اللي بالصورة")
                        == MediaAnalyzer.REQ_DO_LIKE);
        check("classify: bare same-as reference",
                MediaAnalyzer.classifyRequest("نفس اللي بالفيديو")
                        == MediaAnalyzer.REQ_DO_LIKE);
        check("classify: what is like this stays question",
                MediaAnalyzer.classifyRequest("شو مثل هاي الصورة؟")
                        == MediaAnalyzer.REQ_ANALYZE);
        check("classify: negated imitation",
                MediaAnalyzer.classifyRequest(
                        "لا تعمل مثل هاد، بس حلل")
                        == MediaAnalyzer.REQ_ANALYZE);
        check("classify: edit attached image",
                MediaAnalyzer.classifyRequest(
                        "عدل على الصورة وشيل الخلفية")
                        == MediaAnalyzer.REQ_EDIT);
        check("classify: edit attached video",
                MediaAnalyzer.classifyRequest("منتج هاد الفيديو وقصه")
                        == MediaAnalyzer.REQ_EDIT);
        check("classify: make video like this is do-like",
                MediaAnalyzer.classifyRequest("منتج فيديو مثل هاد")
                        == MediaAnalyzer.REQ_DO_LIKE);
        check("classify: empty is analyze",
                MediaAnalyzer.classifyRequest("")
                        == MediaAnalyzer.REQ_ANALYZE);
        check("classify: english do like",
                MediaAnalyzer.classifyRequest("make one like this")
                        == MediaAnalyzer.REQ_DO_LIKE);

        // ---- 2) kind / sizing / frame times / formatting ----
        check("kind: image mime",
                MediaAnalyzer.kindForMime("image/png", "x")
                        == MediaAnalyzer.KIND_IMAGE);
        check("kind: video mime",
                MediaAnalyzer.kindForMime("video/mp4", "x")
                        == MediaAnalyzer.KIND_VIDEO);
        check("kind: extension fallback",
                MediaAnalyzer.kindForMime(null, "clip.MOV")
                        == MediaAnalyzer.KIND_VIDEO);
        check("kind: heic by name",
                MediaAnalyzer.kindForMime("", "photo.heic")
                        == MediaAnalyzer.KIND_IMAGE);
        check("kind: pdf unsupported",
                MediaAnalyzer.kindForMime("application/pdf", "x.pdf")
                        == MediaAnalyzer.KIND_NONE);
        int[] dims = MediaAnalyzer.scaledDims(4000, 2000, 1024);
        check("scaledDims: long side capped",
                dims[0] == 1024 && dims[1] == 512);
        dims = MediaAnalyzer.scaledDims(800, 600, 1024);
        check("scaledDims: no upscale", dims[0] == 800 && dims[1] == 600);
        check("inSampleSize: 4096 -> 4",
                MediaAnalyzer.calculateInSampleSize(4096, 4096, 1024) == 4);
        long[] times = MediaAnalyzer.frameTimesMs(60000, 6);
        check("frames: 6 spread avoiding ends",
                times.length == 6 && times[0] == 3000
                        && times[5] == 57000 && times[2] < times[3]);
        check("frames: short clip fewer",
                MediaAnalyzer.frameTimesMs(1000, 6).length == 3);
        check("frames: unknown duration one at 0",
                MediaAnalyzer.frameTimesMs(0, 6).length == 1
                        && MediaAnalyzer.frameTimesMs(0, 6)[0] == 0);
        check("timestamp format",
                "1:05".equals(MediaAnalyzer.formatTimestamp(65000)));
        check("duration ar seconds",
                MediaAnalyzer.formatDurationAr(45000).contains("45"));
        check("duration ar minutes",
                MediaAnalyzer.formatDurationAr(125000).contains("دقيقة"));

        // ---- 3) vision chain (real ranked models, no text fakes) ----
        List<String[]> auto = MediaAnalyzer.visionChain(
                ProviderRouter.MODE_AUTO, false);
        check("chain auto: 10 free vision attempts", auto.size() == 10);
        check("chain auto: OVH vision first",
                ProviderRouter.OVH.equals(auto.get(0)[0])
                        && "qwen3-vl-30b-a3b".equals(auto.get(0)[1]));
        boolean hasLlm7 = false;
        boolean hasPollinations = false;
        boolean hasGemini = false;
        for (String[] a : auto) {
            if (ProviderRouter.LLM7.equals(a[0])
                    && "gemma4:31b".equals(a[1])) hasLlm7 = true;
            if (ProviderRouter.POLLINATIONS.equals(a[0])) {
                hasPollinations = true;
            }
            if (ProviderRouter.GEMINI.equals(a[0])) hasGemini = true;
        }
        check("chain auto: LLM7 vision present", hasLlm7);
        check("chain auto: no Pollinations (no vision model)",
                !hasPollinations);
        check("chain auto: no Gemini without key", !hasGemini);
        List<String[]> autoKey = MediaAnalyzer.visionChain(
                ProviderRouter.MODE_AUTO, true);
        check("chain auto+key: Gemini last",
                autoKey.size() == 11 && ProviderRouter.GEMINI.equals(
                        autoKey.get(autoKey.size() - 1)[0]));
        List<String[]> kilo = MediaAnalyzer.visionChain(
                ProviderRouter.MODE_KILO, true);
        check("chain kilo mode: only Kilo vision",
                kilo.size() == 3
                        && ProviderRouter.KILO.equals(kilo.get(0)[0]));
        List<String[]> ovh = MediaAnalyzer.visionChain(
                ProviderRouter.MODE_OVH, false);
        check("chain ovh mode: only OVH vision", ovh.size() == 3);
        List<String[]> gem = MediaAnalyzer.visionChain(
                ProviderRouter.MODE_GEMINI, true);
        check("chain gemini mode: Gemini only",
                gem.size() == 1
                        && ProviderRouter.GEMINI.equals(gem.get(0)[0]));

        // ---- 4) prompts + reply parsing ----
        String vp = MediaAnalyzer.videoPrompt("اعمل مثل هاد",
                "المدة دقيقة", new long[]{3000, 30000}, "أهلا بالعالم");
        check("video prompt: timestamps + transcript + honesty",
                vp.contains("0:03") && vp.contains("0:30")
                        && vp.contains("أهلا بالعالم")
                        && vp.contains("ما شفت الفيديو كاملاً"));
        String ip = MediaAnalyzer.imagePrompt("شو هاي؟", "800×600");
        check("image prompt: request + meta",
                ip.contains("شو هاي؟") && ip.contains("800×600"));
        MediaAnalyzer.Parsed p = MediaAnalyzer.parseAnalysis(
                "{\"summary\":\"قطة ترقص في غرفة\","
                        + "\"details\":\"إضاءة دافئة وحركة سريعة\","
                        + "\"visibleText\":\"MZOU/7\","
                        + "\"style\":\"مونتاج سريع\","
                        + "\"colors\":\"أحمر وأسود\","
                        + "\"category\":\"video\","
                        + "\"suggestedTask\":\"منتج فيديو قطة ترقص\","
                        + "\"steps\":[\"صوّر القطة\",\"قص على الإيقاع\"],"
                        + "\"limits\":\"إطارات متقطعة\"}");
        check("parse: structured fields",
                p.structured && p.summary.contains("قطة")
                        && "video".equals(p.category)
                        && p.steps.size() == 2
                        && "MZOU/7".equals(p.visibleText));
        MediaAnalyzer.Parsed fenced = MediaAnalyzer.parseAnalysis(
                "```json\n{\"summary\":\"منظر جبلي\","
                        + "\"category\":\"image\"}\n```");
        check("parse: fenced json", fenced.structured
                && fenced.summary.contains("جبلي"));
        MediaAnalyzer.Parsed plain = MediaAnalyzer.parseAnalysis(
                "هذه صورة بحر وقت الغروب");
        check("parse: plain text fallback",
                !plain.structured && plain.summary.contains("بحر"));
        MediaAnalyzer.Parsed truncated = MediaAnalyzer.parseAnalysis(
                "{\"summary\":\"قطة ترقص\",\"details\":\"في غرفة "
                        + "واسعة والإضاءة");
        check("parse: truncated json salvaged",
                truncated.structured
                        && "قطة ترقص".equals(truncated.summary)
                        && truncated.details.contains("غرفة"));
        check("display: summary + steps",
                MediaAnalyzer.displayText(p).contains("قطة ترقص")
                        && MediaAnalyzer.displayText(p)
                                .contains("خطوات إعادة الصنع"));

        // ---- 5) category + task building ----
        check("category: user game beats video reference",
                ExternalTools.CAT_GAME.equals(MediaAnalyzer.categoryFor(
                        "اعمل لعبة مثل اللي بالفيديو", "video",
                        MediaAnalyzer.KIND_VIDEO,
                        MediaAnalyzer.REQ_DO_LIKE)));
        check("category: design like video is design",
                ExternalTools.CAT_DESIGN.equals(MediaAnalyzer.categoryFor(
                        "صمم مثل اللي بالفيديو", "design",
                        MediaAnalyzer.KIND_VIDEO,
                        MediaAnalyzer.REQ_DO_LIKE)));
        check("category: website like screenshot",
                ExternalTools.CAT_WEB_APP.equals(MediaAnalyzer.categoryFor(
                        "اعمل موقع مثل الصورة", "image",
                        MediaAnalyzer.KIND_IMAGE,
                        MediaAnalyzer.REQ_DO_LIKE)));
        check("category: general stays general (empty)",
                "".equals(MediaAnalyzer.categoryFor(
                        "اعمل مثل اللي بالصورة", "general",
                        MediaAnalyzer.KIND_IMAGE,
                        MediaAnalyzer.REQ_DO_LIKE)));
        check("category: unknown falls back to kind",
                ExternalTools.CAT_VIDEO.equals(MediaAnalyzer.categoryFor(
                        "اعمل مثل هاد", "", MediaAnalyzer.KIND_VIDEO,
                        MediaAnalyzer.REQ_DO_LIKE)));
        check("category: edit image",
                ExternalTools.CAT_IMAGE.equals(MediaAnalyzer.categoryFor(
                        "عدل على الصورة", "design",
                        MediaAnalyzer.KIND_IMAGE,
                        MediaAnalyzer.REQ_EDIT)));
        check("category normalize aliases",
                ExternalTools.CAT_WEB_APP.equals(
                        MediaAnalyzer.normalizeCategory("website"))
                        && ExternalTools.CAT_IMAGE.equals(
                                MediaAnalyzer.normalizeCategory("photo"))
                        && "".equals(MediaAnalyzer
                                .normalizeCategory("bogus")));
        check("strip reference words",
                "اعمل لعبه".equals(MediaAnalyzer.stripReferenceWords(
                        "اعمل لعبة مثل اللي بالفيديو")));

        String designTask = MediaAnalyzer.buildTaskText(
                "اعمل مثل اللي بالفيديو", p, MediaAnalyzer.KIND_VIDEO,
                MediaAnalyzer.REQ_DO_LIKE, "أهلا بالعالم",
                ExternalTools.CAT_DESIGN);
        check("task: design headline + analysis + no-copy rule",
                designTask.contains("صمم تصميماً")
                        && designTask.contains("قطة ترقص")
                        && designTask.contains("لا نسخاً حرفياً")
                        && designTask.contains("أهلا بالعالم"));
        // Documents the integration rule: re-deriving the category
        // from this long text misreads it as video, so the caller
        // must enqueue with suggestedCategory explicitly.
        check("task: jobCategory(text) hijack documented",
                ExternalTools.CAT_VIDEO.equals(
                        ExternalTools.jobCategory(designTask)));
        String videoTask = MediaAnalyzer.buildTaskText(
                "منتج مثل هاد", p, MediaAnalyzer.KIND_VIDEO,
                MediaAnalyzer.REQ_DO_LIKE, "",
                ExternalTools.CAT_VIDEO);
        check("task: video headline classifies as video",
                ExternalTools.CAT_VIDEO.equals(
                        ExternalTools.jobCategory(videoTask)));
        MediaAnalyzer.Parsed img = new MediaAnalyzer.Parsed();
        img.summary = "منظر جبلي عند الغروب";
        img.style = "ألوان دافئة هادئة";
        String imageTask = MediaAnalyzer.buildTaskText(
                "صمم مثل هاي", img, MediaAnalyzer.KIND_IMAGE,
                MediaAnalyzer.REQ_DO_LIKE, "",
                ExternalTools.CAT_IMAGE);
        check("task: image headline classifies as image",
                ExternalTools.CAT_IMAGE.equals(
                        ExternalTools.jobCategory(imageTask)));
        String editTask = MediaAnalyzer.buildTaskText(
                "منتج هاد الفيديو وقصه", p, MediaAnalyzer.KIND_VIDEO,
                MediaAnalyzer.REQ_EDIT, "",
                ExternalTools.CAT_VIDEO);
        check("task: edit says user must pick the file in the tool",
                editTask.contains("اطلب مني أختار نفس الفيديو"));

        // ---- 6) audio helpers ----
        short[] in48 = new short[4800];
        for (int i = 0; i < in48.length; i++) in48[i] = (short) i;
        check("resample 48k->16k length",
                MediaAnalyzer.resampleMono(in48, 48000, 16000).length
                        == 1600);
        check("resample identity",
                MediaAnalyzer.resampleMono(in48, 16000, 16000).length
                        == 4800);
        byte[] wav = MediaAnalyzer.wavBytes(new short[100]);
        check("wav header + size",
                wav.length == 244
                        && wav[0] == 'R' && wav[8] == 'W'
                        && (wav[24] & 0xff) == 0x80
                        && (wav[25] & 0xff) == 0x3e);

        // ---- 7) Result summary ----
        MediaAnalyzer.Result r = new MediaAnalyzer.Result();
        r.ok = true;
        r.kind = MediaAnalyzer.KIND_VIDEO;
        r.durationMs = 65000;
        r.width = 1080;
        r.height = 1920;
        r.frameCount = 6;
        r.analysis = "قطة ترقص";
        r.transcript = "أهلا";
        r.providerLabel = "OVH المجاني";
        r.model = "qwen3-vl-30b-a3b";
        r.taskText = "مهمة";
        String summary = r.summaryAr();
        check("result summary: meta, no provider name, task note",
                summary.contains("حلّلت الفيديو")
                        && summary.contains("6 إطارات")
                        && !summary.contains("qwen3-vl-30b-a3b")
                        && !summary.contains("OVH")
                        && summary.contains("جهّزت مهمة التنفيذ"));

        // ---- 8) LearningStore: record / merge / counts ----
        LearningStore.Data data = new LearningStore.Data();
        LearningStore.recordError(data, "فتح الواتساب فشل",
                "الزر تغيّر مكانه", "ابحث عن الزر الأخضر",
                "whatsapp", 1000L);
        LearningStore.Entry merged = LearningStore.recordError(data,
                "فتح الواتساب فشل!", "سبب أحدث", "حل أحدث",
                "whatsapp", 2000L);
        check("learning: repeat error merged with count",
                data.entries.size() == 1 && merged.count == 2
                        && "حل أحدث".equals(merged.lesson));
        LearningStore.recordCorrection(data, "فتح الواتساب فشل",
                "الصح: الواتساب بيفتح من الأيقونة", "", 3000L);
        check("learning: same title different type not merged",
                data.entries.size() == 2);
        LearningStore.recordKnowledge(data, "لون المحل",
                "أحمر وأسود", "user", 4000L);
        LearningStore.recordPreference(data, "الردود", "قصيرة", 5000L);
        check("learning: counts by type",
                LearningStore.countByType(data,
                        LearningStore.TYPE_ERROR) == 1
                        && LearningStore.countByType(data,
                                LearningStore.TYPE_CORRECTION) == 1
                        && LearningStore.countByType(data,
                                LearningStore.TYPE_KNOWLEDGE) == 1
                        && LearningStore.countByType(data,
                                LearningStore.TYPE_PREFERENCE) == 1);
        LearningStore.Entry secret = LearningStore.recordKnowledge(
                data, "رقم بطاقتي 1234567890123456", "سري", "user",
                6000L);
        check("learning: secrets redacted on store",
                secret != null
                        && !secret.title.contains("1234567890123456"));

        // ---- 9) LearningStore: summary / list / delete ----
        String emptySummary = LearningStore.summaryAr(
                new LearningStore.Data(), 0, 0, 0);
        check("learning summary: honest empty state",
                emptySummary.contains("لسا ما في دروس"));
        LearningStore.recordError(data, "فتح الواتساب فشل", "", "",
                "", 7000L);
        String fullSummary = LearningStore.summaryAr(data, 4, 3, 2);
        check("learning summary: skills + repeated error",
                fullSummary.contains("مهارات تنفيذ محفوظة: 4")
                        && fullSummary.contains("×3")
                        && fullSummary.contains("حل أحدث"));
        String list = LearningStore.listAr(data, null, 20);
        check("learning list: numbered with types",
                list.contains("1. [") && list.contains("دروسي المحفوظة"));
        String errorsOnly = LearningStore.listAr(data,
                LearningStore.TYPE_ERROR, 20);
        check("learning list: type filter",
                errorsOnly.contains("فتح الواتساب فشل")
                        && !errorsOnly.contains("لون المحل"));

        LearningStore.Data del = new LearningStore.Data();
        LearningStore.recordKnowledge(del, "درس القهوة الأول", "أ",
                "user", 1000L);
        LearningStore.recordKnowledge(del, "درس القهوة الثاني", "ب",
                "user", 2000L);
        LearningStore.recordKnowledge(del, "درس الشاي", "ج",
                "user", 3000L);
        check("learning delete: ambiguous fragment refused",
                LearningStore.deleteByQuery(del, "القهوة") == null
                        && del.entries.size() == 3);
        LearningStore.Entry removed =
                LearningStore.deleteByQuery(del, "رقم 1");
        check("learning delete: by number (newest first)",
                removed != null && "درس الشاي".equals(removed.title)
                        && del.entries.size() == 2);
        check("learning delete: by unique fragment",
                LearningStore.deleteByQuery(del, "الشاي") == null
                        && LearningStore.deleteByQuery(del, "الأول")
                                != null);

        // ---- 10) suggestions + lessons ----
        LearningStore.Data sug = new LearningStore.Data();
        check("suggestions: empty invites teaching",
                LearningStore.suggestionsAr(sug, 0, 0).get(0)
                        .contains("علّمني"));
        for (int i = 0; i < 3; i++) {
            LearningStore.recordError(sug, "زر الإرسال ما انضغط",
                    "الزر صغير", "كبّر منطقة الضغط", "", 1000L + i);
        }
        boolean repeatedSuggestion = false;
        for (String s : LearningStore.suggestionsAr(sug, 5, 1)) {
            if (s.contains("تكرر 3 مرات")) repeatedSuggestion = true;
        }
        check("suggestions: repeated error surfaced",
                repeatedSuggestion);
        LearningStore.Data lessons = new LearningStore.Data();
        LearningStore.recordError(lessons,
                "فتح الواتساب وابعت رسالة", "زر الإرسال تغيّر",
                "استخدم الزر الأخضر تحت", "whatsapp", 1000L);
        String injected = LearningStore.lessonsFor(lessons,
                "افتح الواتساب وابعت رسالة لأحمد", 4);
        check("lessons: relevant lesson injected",
                injected.contains("الزر الأخضر"));
        check("lessons: unrelated task gets nothing",
                LearningStore.lessonsFor(lessons, "احسب جذر 144", 4)
                        .isEmpty());

        // ---- 11) commands + teach extraction ----
        check("cmd: شو تعلمت",
                LearningStore.classifyCommand("شو تعلمت؟")
                        == LearningStore.CMD_SUMMARY);
        check("cmd: اعرض دروسك",
                LearningStore.classifyCommand("اعرض دروسك")
                        == LearningStore.CMD_LIST);
        check("cmd: احذف درس",
                LearningStore.classifyCommand("احذف درس رقم 2")
                        == LearningStore.CMD_DELETE);
        check("cmd: امسح ذاكرة التعلم",
                LearningStore.classifyCommand("امسح ذاكرة التعلم")
                        == LearningStore.CMD_CLEAR);
        check("cmd: تذكر أني…",
                LearningStore.classifyCommand(
                        "تذكر أني بحب الردود قصيرة")
                        == LearningStore.CMD_TEACH);
        check("teach fact keeps أني",
                LearningStore.teachFact("تذكر أني بحب الردود قصيرة")
                        .contains("بحب الردود قصيرة"));
        check("cmd: skills route not claimed",
                LearningStore.classifyCommand("شو مهاراتك؟")
                        == LearningStore.CMD_NONE);
        check("cmd: skill delete not claimed",
                LearningStore.classifyCommand("احذف مهارة رقم 2")
                        == LearningStore.CMD_NONE);
        check("cmd: reminder is not teaching",
                LearningStore.classifyCommand("ذكرني بكرة الساعة 5")
                        == LearningStore.CMD_NONE);
        check("cmd: instruction is not a fact",
                LearningStore.classifyCommand(
                        "تذكر أن تفتح الواتساب")
                        == LearningStore.CMD_NONE);
        check("delete query extraction",
                "رقم 2".equals(LearningStore.deleteQuery(
                        "احذف درس رقم 2")));

        // ---- 12) serialisation + trim ----
        String json = LearningStore.serialize(data);
        LearningStore.Data back = LearningStore.deserialize(json);
        check("json round-trip",
                back.entries.size() == data.entries.size()
                        && LearningStore.countByType(back,
                                LearningStore.TYPE_ERROR) == 1);
        boolean lessonKept = false;
        for (LearningStore.Entry e : back.entries) {
            if ("حل أحدث".equals(e.lesson) && e.count == 3) {
                lessonKept = true;
            }
        }
        check("json round-trip: lesson + count kept", lessonKept);
        check("json corrupt -> empty",
                LearningStore.deserialize("مش json").entries.isEmpty());
        LearningStore.Data unknown = LearningStore.deserialize(
                "{\"entries\":[{\"type\":\"weird\","
                        + "\"title\":\"شي\",\"lesson\":\"درس\"}]}");
        check("json unknown type -> knowledge",
                unknown.entries.size() == 1
                        && LearningStore.TYPE_KNOWLEDGE.equals(
                                unknown.entries.get(0).type));
        LearningStore.Data big = new LearningStore.Data();
        for (int i = 0; i < 305; i++) {
            LearningStore.recordKnowledge(big,
                    "معلومة رقم " + i + " عن موضوع مختلف تماماً " + i,
                    "قيمة " + i, "user", 1000L + i);
        }
        check("trim: capped at MAX_ENTRIES",
                big.entries.size() == LearningStore.MAX_ENTRIES);

        System.out.println("V15MediaTest: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

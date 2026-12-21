package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * v14: start at once (no waiting-for-destination state), durable
 * resumable work queue, multi-provider free fallback, silver/
 * white/black/brown identity, named persona «سبعة», alarm/
 * reminder/call parsing, and the local wake-name spotter.
 */
public class V14Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static void route(String cmd, SystemRouter.Route want) {
        SystemRouter.Route got = SystemRouter.route(cmd);
        check("route «" + cmd + "» -> " + got, got == want);
    }

    public static void main(String[] args) {
        // 1) Creation starts immediately; engine chooses the tool.
        route("منتج فيديو عن قطط", SystemRouter.Route.CREATION_AUTO);
        route("افتح تطبيق مونتاج ومنتج فيديو",
                SystemRouter.Route.CREATION_AUTO);
        route("اعملي لعبة", SystemRouter.Route.CREATION_AUTO);
        route("صمم صورة", SystemRouter.Route.CREATION_AUTO);
        route("برمج موقع", SystemRouter.Route.CREATION_AUTO);
        route("افتح تطبيق مونتاج",
                SystemRouter.Route.CATEGORY_OPEN);
        route("افتح يوتيوب", SystemRouter.Route.GENERAL);
        route("ارجعي كملي الشغل", SystemRouter.Route.RESUME);
        route("كمل الشغل", SystemRouter.Route.RESUME);
        route("كمّل", SystemRouter.Route.RESUME);
        String help = SystemRouter.helpText();
        check("help: no waiting state / destination question",
                !help.contains("مهمة معلقة")
                        && !help.contains("وين بدك أشتغل")
                        && help.contains("ارجعي كملي الشغل")
                        && help.contains("سبعة"));

        Set<String> none = new HashSet<String>();
        Set<String> withVn = new HashSet<String>(
                Arrays.asList("com.frontrow.vlog"));
        check("auto video prefers installed VN",
                "vn".equals(ExternalTools.autoChoice(
                        "منتج فيديو عن قطط", withVn).id));
        check("auto video fallback exists",
                ExternalTools.autoChoice("منتج فيديو عن قطط",
                        none) != null);
        check("named tool respected",
                "capcut".equals(ExternalTools.autoChoice(
                        "منتج فيديو على CapCut", withVn).id));
        check("candidates ordered installed-first, alternatives exist",
                ExternalTools.candidatesForCategory(
                        ExternalTools.CAT_VIDEO,
                        "منتج فيديو", withVn).size() >= 3
                        && "vn".equals(ExternalTools
                                .candidatesForCategory(
                                        ExternalTools.CAT_VIDEO,
                                        "منتج فيديو", withVn)
                                .get(0).id));

        // 2) Durable queue: FIFO, resume same step, classify, retry.
        WorkEngine.Job a = WorkEngine.newJob(
                "منتج فيديو", "video", 1000L);
        WorkEngine.Job b = WorkEngine.newJob(
                "اعملي لعبة", "game", 2000L);
        List<WorkEngine.Job> jobs = new ArrayList<WorkEngine.Job>(
                Arrays.asList(b, a));
        check("queue FIFO oldest first",
                WorkEngine.nextQueued(jobs) == a);
        a.status = WorkEngine.Status.PAUSED;
        a.step = "أضيف الموسيقى";
        a.toolName = "VN";
        a.updatedAt = 5000L;
        check("resume candidate is latest resumable",
                WorkEngine.resumeCandidate(jobs) == a);
        List<WorkEngine.Job> restored = WorkEngine.deserialize(
                WorkEngine.serialize(jobs));
        check("job step/tool survive serialization",
                restored.size() == 2
                        && "أضيف الموسيقى".equals(
                                WorkEngine.resumeCandidate(restored)
                                        .step));
        a.status = WorkEngine.Status.RUNNING;
        List<WorkEngine.Job> afterDeath = WorkEngine.deserialize(
                WorkEngine.serialize(jobs));
        boolean paused = false;
        for (WorkEngine.Job j : afterDeath) {
            if ("منتج فيديو".equals(j.task)) {
                paused = j.status == WorkEngine.Status.PAUSED;
            }
        }
        check("running job reloads paused after process death",
                paused);
        check("classify done",
                WorkEngine.classifyOutcome("خلصت، الفيديو جاهز")
                        == WorkEngine.OUTCOME_DONE);
        check("classify waiting for sensitive tap",
                WorkEngine.classifyOutcome(
                        "وقفت عند تسجيل الدخول، بدها ضغطتك")
                        == WorkEngine.OUTCOME_WAITING_USER);
        check("classify retryable failure",
                WorkEngine.classifyOutcome("ما قدرت أكمل، خطأ بالأداة")
                        == WorkEngine.OUTCOME_RETRYABLE);
        check("backoff grows and caps",
                WorkEngine.backoffMs(1) == 5000L
                        && WorkEngine.backoffMs(3) > 5000L
                        && WorkEngine.backoffMs(99) == 300000L);

        // 3) Free multi-model fallback chains.
        List<ProviderRouter.Attempt> text = ProviderRouter.attempts(
                ProviderRouter.MODE_AUTO, false, false);
        Set<String> providers = new HashSet<String>();
        boolean toolcall = false;
        for (ProviderRouter.Attempt attempt : text) {
            providers.add(attempt.provider);
            if (attempt.model.contains("toolcall")) toolcall = true;
        }
        check("text chain spans Kilo+OVH+LLM7+Pollinations",
                providers.contains(ProviderRouter.KILO)
                        && providers.contains(ProviderRouter.OVH)
                        && providers.contains(ProviderRouter.LLM7)
                        && providers.contains(
                                ProviderRouter.POLLINATIONS)
                        && text.size() >= 7);
        check("no toolcall-only model in chain", !toolcall);
        check("Gemini only when key exists",
                !providers.contains(ProviderRouter.GEMINI)
                        && ProviderRouter.attempts(
                                ProviderRouter.MODE_AUTO, false, true)
                                .size() == text.size() + 1);
        List<ProviderRouter.Attempt> vision = ProviderRouter.attempts(
                ProviderRouter.MODE_AUTO, true, false);
        boolean pollVision = false;
        boolean llm7Vision = false;
        for (ProviderRouter.Attempt attempt : vision) {
            if (ProviderRouter.POLLINATIONS.equals(attempt.provider)) {
                pollVision = true;
            }
            if (ProviderRouter.LLM7.equals(attempt.provider)
                    && "gemma4:31b".equals(attempt.model)) {
                llm7Vision = true;
            }
        }
        check("vision chain: LLM7 gemma, no Pollinations",
                llm7Vision && !pollVision && vision.size() >= 5);
        check("ranked models exist per provider",
                ProviderRouter.rankedModels(ProviderRouter.KILO,
                        false).length >= 3
                        && ProviderRouter.rankedModels(
                                ProviderRouter.OVH, false).length >= 4
                        && ProviderRouter.rankedModels(
                                ProviderRouter.LLM7, false).length == 2);

        // 4) Identity palette + mascot modes.
        // v19 premium ivory/caramel/silver palette.
        check("palette silver/white/black/brown",
                Ui.BG == 0xFFFFFFFF && Ui.CARD == 0xFFFFFFFF
                        && Ui.TEXT == 0xFF1D1712
                        && Ui.ACCENT == 0xFFA96A38
                        && Ui.STROKE == 0xFFE4D3BC);
        check("mascot has interactive modes",
                MascotView.Mode.values().length >= 7);

        // 5) Named persona: default, rename, invocation, human speech.
        check("default name سبعة",
                "سبعة".equals(AssistantPersona.DEFAULT_NAME));
        check("rename صيغة سمّي حالك",
                "نور".equals(AssistantPersona.parseRename(
                        "سمّي حالك نور")));
        check("rename صيغة بدي أناديك",
                "مزّو".equals(AssistantPersona.parseRename(
                        "بدي أناديك مزّو")));
        check("name question is not rename",
                AssistantPersona.isNameQuestion("شو اسمك؟")
                        && AssistantPersona.parseRename(
                                "شو اسمك؟").isEmpty());
        AssistantPersona.Invocation inv =
                AssistantPersona.stripInvocation(
                        "يا سبعة، اضبطي منبه 7 الصبح", "سبعة");
        check("invocation strips name, keeps command",
                inv.invoked
                        && inv.command.contains("منبه"));
        AssistantPersona.Invocation bare =
                AssistantPersona.stripInvocation("يا سبعة", "سبعة");
        check("bare invocation -> greeting path",
                bare.invoked && bare.command.isEmpty());
        String spoken = AssistantPersona.humanizeSpoken(
                "✅ تم بنجاح ضبط المنبه الآن https://example.com "
                        + "يرجى الانتظار. سوف نكمل لاحقاً.");
        check("humanized speech: no link/emoji/robot phrases",
                !spoken.contains("http") && !spoken.contains("✅")
                        && !spoken.contains("تم بنجاح")
                        && spoken.contains("خلصت"));
        check("completion starts naturally",
                AssistantPersona.completionSpoken(
                        "ضبطت المنبه 7 الصبح").startsWith("خلصت"));

        // 6) Alarm / reminder / call parsing.
        AssistantActions.Parsed alarm =
                AssistantActions.parse("يا سبعة اضبطي منبه 7 الصبح");
        check("alarm 7 morning parsed",
                alarm != null && "alarm".equals(alarm.kind)
                        && alarm.hour == 7 && alarm.minute == 0);
        AssistantActions.Parsed alarmWords =
                AssistantActions.parse("صحيني الساعة سبعة ونص الصبح");
        check("alarm words + half parsed",
                alarmWords != null && alarmWords.hour == 7
                        && alarmWords.minute == 30);
        AssistantActions.Parsed reminder =
                AssistantActions.parse("ذكرني بعد نص ساعة أشرب مي");
        check("relative reminder parsed",
                reminder != null && "reminder".equals(reminder.kind)
                        && reminder.triggerAt
                                > System.currentTimeMillis());
        AssistantActions.Parsed call =
                AssistantActions.parse("اجري مكالمة مع أحمد");
        check("call contact parsed, confirmation needed",
                call != null && "call".equals(call.kind)
                        && call.contactName.contains("احمد")
                        && !call.explicitCall);
        AssistantActions.Parsed callNow =
                AssistantActions.parse("اتصل بأحمد مباشرة");
        check("explicit call parsed",
                callNow != null && callNow.explicitCall);
        check("ongoing-call commands not hijacked",
                AssistantActions.parse("احكي بالمكالمة") == null
                        && AssistantActions.parse(
                                "انهي المكالمة") == null);
        route("اضبط منبه 7 الصبح", SystemRouter.Route.PHONE_TASK);
        route("ذكرني بعد ساعة", SystemRouter.Route.PHONE_TASK);
        route("اتصل بأحمد", SystemRouter.Route.PHONE_TASK);
        route("احكي بالمكالمة", SystemRouter.Route.CALL_TALK);

        // 7) Wake-name spotter: enrolled pattern matches itself,
        // a different pattern is farther (local, no audio stored).
        List<float[][]> templates = new ArrayList<float[][]>();
        templates.add(WakeWordEngine.features(
                synthName(1.0, 1.0)));
        templates.add(WakeWordEngine.features(
                synthName(1.06, 0.94)));
        templates.add(WakeWordEngine.features(
                synthName(0.95, 1.05)));
        check("wake templates extracted",
                templates.get(0) != null
                        && templates.get(1) != null
                        && templates.get(2) != null);
        short[] same = synthName(1.03, 0.98);
        short[] different = synthDifferent();
        double sameDistance = WakeWordEngine.bestDistance(
                WakeWordEngine.features(same), templates);
        double diffDistance = WakeWordEngine.bestDistance(
                WakeWordEngine.features(different), templates);
        check("wake: same name closer than different sound ("
                + sameDistance + " < " + diffDistance + ")",
                sameDistance < diffDistance);
        check("wake: enrolled name detected",
                WakeWordEngine.isWake(same, templates, 0.85));
        check("wake commands parsed",
                WakeListenerService.isEnableCommand(
                        "فعّل النداء بالاسم")
                        && WakeListenerService.isDisableCommand(
                                "وقف النداء"));
        check("wake explanation honest about force-stop",
                WakeListenerService.honestExplanationAr("سبعة")
                        .contains("قسرياً"));

        System.out.println("----");
        System.out.println(pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }

    /** Synthetic two-syllable voiced pattern (formant-ish sweep). */
    private static short[] synthName(double rate, double pitch) {
        return synth(new double[][]{
                {320, 560}, {520, 520}, {760, 430}}, rate, pitch);
    }

    private static short[] synthDifferent() {
        return synth(new double[][]{
                {900, 900}, {240, 240}, {240, 980}}, 1.0, 1.0);
    }

    private static short[] synth(double[][] segments, double rate,
                                 double pitch) {
        int sr = WakeWordEngine.SAMPLE_RATE;
        int segLen = (int) (sr * 0.22 / rate);
        int gap = (int) (sr * 0.05);
        int total = gap * 2 + segLen * segments.length;
        short[] pcm = new short[total];
        int pos = gap;
        for (double[] segment : segments) {
            for (int i = 0; i < segLen; i++) {
                double f = (segment[0] + (segment[1] - segment[0])
                        * i / (double) segLen) * pitch;
                double t = (pos + i) / (double) sr;
                double env = Math.sin(Math.PI * i / segLen);
                double v = env * (0.55 * Math.sin(2 * Math.PI * f * t)
                        + 0.30 * Math.sin(4 * Math.PI * f * t)
                        + 0.15 * Math.sin(6 * Math.PI * f * t));
                pcm[pos + i] = (short) (v * 18000);
            }
            pos += segLen;
        }
        return pcm;
    }
}

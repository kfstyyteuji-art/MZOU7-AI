package com.teuji.mzou7agent;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** v31: keyed free providers + platform brain over every model. */
public class V31Test {
    private static int pass = 0, fail = 0;
    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    public static void main(String[] args) {
        // Brain classification.
        check("chat kind", PlatformBrain.taskKind("مرحبا كيفك", false)
                == PlatformBrain.TASK_CHAT);
        check("code kind", PlatformBrain.taskKind("اكتب كود", false)
                == PlatformBrain.TASK_CODE);
        check("vision kind", PlatformBrain.taskKind("شو بالصورة", true)
                == PlatformBrain.TASK_VISION);
        check("plan kind", PlatformBrain.taskKind("افتح يوتيوب", false)
                == PlatformBrain.TASK_PLAN);

        // Brain wrap keeps MASS rules + caller instructions.
        String wrapped = PlatformBrain.wrapSystem("شخصية ودية", "هلا");
        check("wrap mass", wrapped.contains("MASS"));
        check("wrap honesty", wrapped.contains("نجاحاً وهمياً"));
        check("wrap caller kept", wrapped.contains("شخصية ودية"));
        check("wrap no model names rule",
                wrapped.contains("لا تذكر أبداً اسم أي نموذج"));

        // Quality gate.
        check("normal reply passes", PlatformBrain.replyProblem(
                "هلا أخوي، أنا تمام. أنت كيفك؟", "مرحبا كيفك").isEmpty());
        check("model leak fails", !PlatformBrain.replyProblem(
                "As an AI language model I cannot", "مرحبا").isEmpty());
        check("fake success fails", !PlatformBrain.replyProblem(
                "تم التنزيل بنجاح", "نزّل تطبيق مونتاج").isEmpty());
        check("empty fails", !PlatformBrain.replyProblem("", "هلا").isEmpty());

        // Cache key only for repeated chat asks.
        check("cache chat", !PlatformBrain.cacheKey(
                "شو هي عاصمة الأردن؟").isEmpty());
        check("cache not plan", PlatformBrain.cacheKey(
                "افتح يوتيوب وشغل أغنية").isEmpty());
        check("cache stable", PlatformBrain.cacheKey("شو هي عاصمة الأردن؟")
                .equals(PlatformBrain.cacheKey("شو هي عاصمة الأردن؟")));

        // Keyed providers exist with models per task.
        check("8 keyed providers",
                ProviderRouter.KEYED_PROVIDERS.length == 8);
        for (String p : ProviderRouter.KEYED_PROVIDERS) {
            check("models " + p, ProviderRouter.keyedModels(
                    p, PlatformBrain.TASK_CHAT, false).length > 0);
            check("url " + p, OpenAiClient.chatUrl(p, "acc|tok")
                    .startsWith("https://"));
        }
        check("cloudflare account url", OpenAiClient.chatUrl(
                ProviderRouter.CLOUDFLARE, "acc123|tok")
                .contains("/accounts/acc123/"));
        check("code models groq", ProviderRouter.keyedModels(
                ProviderRouter.GROQ, PlatformBrain.TASK_CODE, false)[0]
                .contains("gpt-oss"));

        // Chain: keyless first, keyed after, gemini last, cooldown skip.
        Set<String> keyed = new HashSet<String>();
        keyed.add(ProviderRouter.GROQ);
        keyed.add(ProviderRouter.OPENROUTER);
        Set<String> cooldown = new HashSet<String>();
        cooldown.add(ProviderRouter.OPENROUTER);
        List<ProviderRouter.Attempt> chain = ProviderRouter.attempts(
                ProviderRouter.MODE_AUTO, false, true, keyed, cooldown,
                PlatformBrain.TASK_CHAT);
        check("keyless first", ProviderRouter.KILO.equals(
                chain.get(0).provider));
        check("gemini last", ProviderRouter.GEMINI.equals(
                chain.get(chain.size() - 1).provider));
        boolean hasGroq = false, hasOpenRouter = false;
        int groqAt = -1, kiloAt = -1;
        for (int i = 0; i < chain.size(); i++) {
            if (ProviderRouter.GROQ.equals(chain.get(i).provider)) {
                hasGroq = true; groqAt = i;
            }
            if (ProviderRouter.KILO.equals(chain.get(i).provider)
                    && kiloAt < 0) kiloAt = i;
            if (ProviderRouter.OPENROUTER.equals(chain.get(i).provider)) {
                hasOpenRouter = true;
            }
        }
        check("groq in chain after keyless", hasGroq && groqAt > kiloAt);
        check("cooldown skipped", !hasOpenRouter);
        check("no keys no keyed", ProviderRouter.attempts(
                ProviderRouter.MODE_AUTO, false, false,
                new HashSet<String>(), null, PlatformBrain.TASK_CHAT)
                .stream().noneMatch(a -> ProviderRouter.isKeyed(a.provider)));

        System.out.println("V31: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

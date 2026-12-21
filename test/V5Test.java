package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Desktop-JVM tests for v5: OpenAI-compatible response parsing,
 * provider fall-through order, free/vision model picking from fake
 * public lists, nested action shapes seen live from Kilo's free
 * solar-mini, and Retry-After handling.
 *
 * Run:  javac -encoding UTF-8 -d /tmp/at \
 *         src/com/teuji/mzou7agent/Json.java \
 *         src/com/teuji/mzou7agent/CommandParser.java \
 *         src/com/teuji/mzou7agent/AgentProtocol.java \
 *         src/com/teuji/mzou7agent/ProviderRouter.java \
 *         src/com/teuji/mzou7agent/OpenAiClient.java \
 *         test/V5Test.java
 *       java -cp /tmp/at com.teuji.mzou7agent.V5Test
 */
public class V5Test {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) pass++; else fail++;
        System.out.println((ok ? "PASS " : "FAIL ") + name);
    }

    private static ProviderRouter.ModelInfo mi(String id, String... modalities) {
        return new ProviderRouter.ModelInfo(id, Arrays.asList(modalities));
    }

    private static String order(List<ProviderRouter.Attempt> attempts) {
        StringBuilder sb = new StringBuilder();
        for (ProviderRouter.Attempt a : attempts) {
            if (sb.length() > 0) sb.append('>');
            sb.append(a.provider).append(a.withScreenshot ? "+img" : "");
        }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        // --- OpenAI-compatible response parsing ---
        String content = OpenAiClient.extractContent(
                "{\"choices\":[{\"message\":{\"role\":\"assistant\","
                        + "\"content\":\"{\\\"thought\\\":\\\"جاهز\\\","
                        + "\\\"actions\\\":[{\\\"action\\\":\\\"done\\\","
                        + "\\\"summary\\\":\\\"ok\\\"}]}\"},"
                        + "\"finish_reason\":\"stop\"}]}",
                ProviderRouter.KILO);
        check("openai content extracted", content.contains("done"));

        boolean emptyThrew = false;
        try {
            OpenAiClient.extractContent(
                    "{\"choices\":[{\"message\":{\"content\":\"\"},"
                            + "\"finish_reason\":\"length\"}]}",
                    ProviderRouter.KILO);
        } catch (OpenAiClient.AiException e) {
            emptyThrew = e.emptyReply && e.fallThrough();
        }
        check("empty content falls through", emptyThrew);

        boolean nullThrew = false;
        try {
            OpenAiClient.extractContent(
                    "{\"choices\":[{\"message\":{\"content\":null,"
                            + "\"reasoning\":\"thinking...\"}}]}",
                    ProviderRouter.OVH);
        } catch (OpenAiClient.AiException e) {
            nullThrew = e.emptyReply;
        }
        check("null content (reasoning-only) rejected", nullThrew);

        // --- Payload shape: image only when provided, no key anywhere ---
        String withImg = OpenAiClient.payload("m", "sys", "user", "QUJD", true);
        check("payload has image data uri",
                withImg.contains("data:image/jpeg;base64,QUJD")
                        && withImg.contains("json_object"));
        String noImg = OpenAiClient.payload("m", "sys", "user", null, false);
        check("payload text-only, no image",
                !noImg.contains("image_url") && !noImg.contains("response_format"));

        // --- Provider fall-through order ---
        // v14 multi-model/provider fallback.
        check("auto text: kilo x3>ovh>llm7 x2>pollinations",
                order(ProviderRouter.attempts("auto", false, false))
                        .equals("kilo>kilo>kilo>ovh>llm7>llm7"
                                + ">pollinations"));
        check("auto text + key appends gemini",
                order(ProviderRouter.attempts("auto", false, true))
                        .endsWith(">gemini"));
        check("auto screenshot chain",
                order(ProviderRouter.attempts("auto", true, true))
                        .equals("ovh+img>kilo>kilo+img>kilo+img"
                                + ">llm7+img>gemini+img"));
        check("kilo only screenshot: vision x2 then text x3",
                order(ProviderRouter.attempts("kilo", true, true))
                        .equals("kilo+img>kilo+img>kilo>kilo>kilo"));
        check("ovh only text",
                order(ProviderRouter.attempts("ovh", false, true))
                        .equals("ovh"));
        check("gemini only",
                order(ProviderRouter.attempts("gemini", true, false))
                        .equals("gemini+img"));

        // --- Kilo model picking from a fake public list ---
        List<ProviderRouter.ModelInfo> kilo = new ArrayList<ProviderRouter.ModelInfo>();
        kilo.add(mi("openai/gpt-5", "text", "image"));                 // paid
        kilo.add(mi("nvidia/nemotron-3.5-lightning:free", "text"));     // reasoning
        kilo.add(mi("recursive/flint-v1.1:free", "text"));              // reasoning
        kilo.add(mi("upstage/solar-mini-4-5-free", "text"));            // live winner
        kilo.add(mi("liquid/lfm-3-1.7b:free", "text"));                 // tiny
        kilo.add(mi("nvidia/nemotron-3.5-super-vl:free", "text", "image"));
        kilo.add(mi("nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
                "text", "image"));
        kilo.add(mi("openrouter/free", "text", "image"));
        check("kilo text picks solar-mini",
                ProviderRouter.pickKiloModel(kilo, false)
                        .equals("upstage/solar-mini-4-5-free"));
        check("kilo vision picks super-vl",
                ProviderRouter.pickKiloModel(kilo, true)
                        .equals("nvidia/nemotron-3.5-super-vl:free"));
        check("kilo empty list falls back",
                ProviderRouter.pickKiloModel(
                        new ArrayList<ProviderRouter.ModelInfo>(), false)
                        .equals(ProviderRouter.KILO_TEXT_FALLBACK));
        check("kilo free detection",
                ProviderRouter.isKiloFree("x/y:free")
                        && ProviderRouter.isKiloFree("upstage/solar-mini-4-5-free")
                        && !ProviderRouter.isKiloFree("openai/gpt-5"));

        // --- OVH model picking ---
        List<ProviderRouter.ModelInfo> ovh = new ArrayList<ProviderRouter.ModelInfo>();
        ovh.add(mi("whisper-large-v3"));
        ovh.add(mi("bge-m3"));
        ovh.add(mi("Qwen2.5-VL-72B-Instruct"));
        ovh.add(mi("qwen3-vl-30b-a3b"));
        ovh.add(mi("nemotron3-omni-30b"));
        ovh.add(mi("DeepSeek-V4.1-Flash-1017"));
        ovh.add(mi("Qwen3.5-9B"));
        ovh.add(mi("gpt-oss-120b"));
        check("ovh text picks deepseek flash",
                ProviderRouter.pickOvhModel(ovh, false)
                        .equals("DeepSeek-V4.1-Flash-1017"));
        check("ovh vision picks qwen3-vl",
                ProviderRouter.pickOvhModel(ovh, true)
                        .equals("qwen3-vl-30b-a3b"));
        check("ovh empty list falls back",
                ProviderRouter.pickOvhModel(
                        new ArrayList<ProviderRouter.ModelInfo>(), true)
                        .equals(ProviderRouter.OVH_VISION_FALLBACK));

        // --- Model list parsing (Kilo shape with modalities) ---
        List<ProviderRouter.ModelInfo> parsed = OpenAiClient.parseModelList(
                "{\"data\":[{\"id\":\"a/b:free\",\"architecture\":"
                        + "{\"input_modalities\":[\"text\",\"image\"]}},"
                        + "{\"id\":\"c/d\"}]}");
        check("model list parsed with modalities",
                parsed.size() == 2 && parsed.get(0).vision()
                        && !parsed.get(1).vision());

        // --- Nested action shapes (seen live from solar-mini) ---
        AgentProtocol.Plan nested = AgentProtocol.parsePlan(
                "{\"thought\":\"أفتح إنستغرام وأدوّر\","
                        + "\"actions\":[{\"open_app\":{\"app_name\":\"Instagram\","
                        + "\"package\":\"com.instagram.android\"}},"
                        + "{\"wait\":1000},{\"search\":\"rose.0nl\"}]}");
        check("nested actions parsed", nested != null
                && nested.actions.size() == 3
                && "open_app".equals(nested.actions.get(0).type)
                && "com.instagram.android".equals(nested.actions.get(0).pkg)
                && nested.actions.get(1).durationMs == 1000
                && "search".equals(nested.actions.get(2).type)
                && "rose.0nl".equals(nested.actions.get(2).text));

        // --- Retry-After ---
        check("retry-after seconds", ProviderRouter.parseRetryAfter("45") == 45);
        check("retry-after garbage", ProviderRouter.parseRetryAfter("soon") == -1);
        check("wait text minutes",
                ProviderRouter.waitText(300).contains("5"));
        check("wait text huge is honest",
                ProviderRouter.waitText(1038317).contains("لاحقاً"));

        System.out.println("V5Test: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}

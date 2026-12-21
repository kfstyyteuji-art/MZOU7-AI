package com.teuji.mzou7agent;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java routing between free AI providers (v5) and model picking
 * from their public model lists. No Android dependencies; unit-tested
 * on a plain JVM (test/V5Test.java).
 *
 * v14 free-model fallback chain (live-checked 2026-12-21):
 *  - Kilo Gateway anonymous (~200 req/hour/IP): solar-mini proved
 *    clean/fast; other free models rotate only on 5xx/empty/404,
 *    never to dodge a 429. Kilo vision was 503 at check time.
 *  - OVHcloud anonymous (~2 req/min/IP/model): one attempt per
 *    round; build-IP quota was exhausted so not proven live here.
 *  - LLM7 turbo tier only, documented dummy bearer "unused";
 *    build-IP quota was exhausted (429), not proven live here.
 *  - Pollinations Classic openai-fast last, POST only, client
 *    spacing >=45s; it returned an internal 400 at check time, so
 *    it is a last resort that may recover, never the only path.
 *  - Gemini with the user's own optional key last in auto mode.
 * AI Horde was rejected: volunteer workers + weak/slow output.
 */
final class ProviderRouter {

    private ProviderRouter() {}

    static final String MODE_AUTO = "auto";
    static final String MODE_KILO = "kilo";
    static final String MODE_OVH = "ovh";
    static final String MODE_GEMINI = "gemini";

    static final String KILO = "kilo";
    static final String OVH = "ovh";
    static final String LLM7 = "llm7";
    static final String POLLINATIONS = "pollinations";
    static final String GEMINI = "gemini";
    // v31 keyed free tiers (user's own optional keys, on-device only).
    static final String GROQ = "groq";
    static final String OPENROUTER = "openrouter";
    static final String CLOUDFLARE = "cloudflare";
    static final String NVIDIA = "nvidia";
    static final String CEREBRAS = "cerebras";
    static final String SILICONFLOW = "siliconflow";
    static final String MISTRAL = "mistral";
    static final String COHERE = "cohere";
    static final String[] KEYED_PROVIDERS = {GROQ, CEREBRAS,
            OPENROUTER, NVIDIA, SILICONFLOW, CLOUDFLARE, MISTRAL,
            COHERE};
    static boolean isKeyed(String p) {
        for (String k : KEYED_PROVIDERS) if (k.equals(p)) return true;
        return false;
    }
    static String keyedLabel(String p) {
        if (GROQ.equals(p)) return "Groq المجاني";
        if (CEREBRAS.equals(p)) return "Cerebras المجاني";
        if (OPENROUTER.equals(p)) return "OpenRouter المجاني";
        if (NVIDIA.equals(p)) return "NVIDIA المجاني";
        if (SILICONFLOW.equals(p)) return "SiliconFlow المجاني";
        if (CLOUDFLARE.equals(p)) return "Cloudflare المجاني";
        if (MISTRAL.equals(p)) return "Mistral";
        if (COHERE.equals(p)) return "Cohere التجريبي";
        return p;
    }
    /** Ranked models per keyed provider and task kind. */
    static String[] keyedModels(String p, int taskKind, boolean vision) {
        boolean code = taskKind == PlatformBrain.TASK_CODE;
        if (GROQ.equals(p)) return vision
            ? new String[]{"meta-llama/llama-4-scout-17b-16e-instruct"}
            : code ? new String[]{"openai/gpt-oss-120b",
                    "llama-3.3-70b-versatile"}
            : new String[]{"llama-3.3-70b-versatile",
                    "openai/gpt-oss-120b"};
        if (CEREBRAS.equals(p)) return vision ? new String[0]
            : new String[]{"gpt-oss-120b", "llama-3.3-70b"};
        if (OPENROUTER.equals(p)) return vision
            ? new String[]{"google/gemma-4-31b-it:free",
                    "openrouter/free"}
            : new String[]{"openrouter/free"};
        if (NVIDIA.equals(p)) return vision
            ? new String[]{"meta/llama-3.2-90b-vision-instruct"}
            : new String[]{"meta/llama-3.3-70b-instruct",
                    "nvidia/nemotron-3-ultra-550b-a55b"};
        if (SILICONFLOW.equals(p)) return vision ? new String[0]
            : new String[]{"Qwen/Qwen2.5-7B-Instruct",
                    "deepseek-ai/DeepSeek-V3"};
        if (CLOUDFLARE.equals(p)) return vision
            ? new String[]{"@cf/meta/llama-3.2-11b-vision-instruct"}
            : new String[]{"@cf/meta/llama-3.3-70b-instruct-fp8-fast",
                    "@cf/meta/llama-3.1-8b-instruct"};
        if (MISTRAL.equals(p)) return vision
            ? new String[]{"pixtral-12b-2409"}
            : code ? new String[]{"codestral-latest",
                    "mistral-small-latest"}
            : new String[]{"mistral-small-latest"};
        if (COHERE.equals(p)) return vision ? new String[0]
            : new String[]{"command-a-03-2025"};
        return new String[0];
    }

    // Ranked known free models (discovery can refresh Kilo/OVH).
    static final String[] KILO_TEXT_MODELS = {
            "upstage/solar-mini-4-5-free",
            "nvidia/nemotron-3.5-lightning:free",
            "liquid/lfm-3-1.7b:free",
            "prime-intellect/intellect-4:free",
    };
    static final String[] KILO_VISION_MODELS = {
            "nvidia/nemotron-3.5-super-vl:free",
            "openrouter/free",
            "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
    };
    static final String[] OVH_TEXT_MODELS = {
            "DeepSeek-V4.1-Flash-1017", "Qwen3.5-9B",
            "Mistral-Small-3.2-24B-Instruct-2506", "gpt-oss-20b",
            "Meta-Llama-3_3-70B-Instruct", "Qwen3.6-35b-a3b",
    };
    static final String[] OVH_VISION_MODELS = {
            "qwen3-vl-30b-a3b", "Qwen2.5-VL-72B-Instruct",
            "nemotron3-omni-30b",
    };
    static final String[] LLM7_TEXT_MODELS = {
            "mistral-Nemo-Instruct-2407", "gpt-oss:20b",
    };
    static final String LLM7_VISION_MODEL = "gemma4:31b";
    static final String POLLINATIONS_MODEL = "openai-fast";

    /** Known-good fallbacks if model discovery fails (not sole truths). */
    static final String KILO_TEXT_FALLBACK = "upstage/solar-mini-4-5-free";
    static final String KILO_VISION_FALLBACK =
            "nvidia/nemotron-3.5-super-vl:free";
    static final String OVH_TEXT_FALLBACK = "DeepSeek-V4.1-Flash-1017";
    static final String OVH_VISION_FALLBACK = "qwen3-vl-30b-a3b";

    /** One provider attempt: which provider, and whether to attach the shot. */
    static final class Attempt {
        final String provider;
        final boolean withScreenshot;
        final String model; // "" = resolve dynamically
        Attempt(String provider, boolean withScreenshot) {
            this(provider, withScreenshot, "");
        }
        Attempt(String provider, boolean withScreenshot, String model) {
            this.provider = provider;
            this.withScreenshot = withScreenshot;
            this.model = model == null ? "" : model;
        }
        String label() {
            if (KILO.equals(provider)) return "Kilo المجاني";
            if (OVH.equals(provider)) return "OVH المجاني";
            if (LLM7.equals(provider)) return "LLM7 المجاني";
            if (POLLINATIONS.equals(provider)) {
                return "Pollinations المجاني";
            }
            if (isKeyed(provider)) return keyedLabel(provider);
            return "Gemini (مفتاحك)";
        }
    }

    private static void addModels(List<Attempt> out, String provider,
                                  boolean shot, String[] models,
                                  int max) {
        for (int i = 0; i < models.length && i < max; i++) {
            out.add(new Attempt(provider, shot, models[i]));
        }
    }

    /**
     * Ordered attempts for one planning round. Free first, Gemini only
     * when the user saved a key. With a screenshot, OVH vision goes
     * first (Kilo's free vision routes were 503 at test time), then
     * Kilo text on the element tree alone, then Kilo vision, then
     * Gemini. Without a screenshot Kilo text leads (fastest live).
     */
    static List<Attempt> attempts(String mode, boolean hasScreenshot,
                                  boolean hasGeminiKey) {
        List<Attempt> out = new ArrayList<Attempt>();
        if (MODE_GEMINI.equals(mode)) {
            out.add(new Attempt(GEMINI, hasScreenshot));
            return out;
        }
        if (MODE_KILO.equals(mode)) {
            if (hasScreenshot) {
                addModels(out, KILO, true, KILO_VISION_MODELS, 2);
            }
            addModels(out, KILO, false, KILO_TEXT_MODELS, 3);
            return out;
        }
        if (MODE_OVH.equals(mode)) {
            out.add(new Attempt(OVH, hasScreenshot,
                    hasScreenshot ? OVH_VISION_MODELS[0]
                            : OVH_TEXT_MODELS[0]));
            if (hasScreenshot) {
                out.add(new Attempt(OVH, false, OVH_TEXT_MODELS[0]));
            }
            return out;
        }
        // Auto: model -> provider -> provider, Gemini optional last.
        if (hasScreenshot) {
            out.add(new Attempt(OVH, true, OVH_VISION_MODELS[0]));
            out.add(new Attempt(KILO, false, KILO_TEXT_MODELS[0]));
            addModels(out, KILO, true, KILO_VISION_MODELS, 2);
            out.add(new Attempt(LLM7, true, LLM7_VISION_MODEL));
        } else {
            addModels(out, KILO, false, KILO_TEXT_MODELS, 3);
            out.add(new Attempt(OVH, false, OVH_TEXT_MODELS[0]));
            addModels(out, LLM7, false, LLM7_TEXT_MODELS, 2);
            out.add(new Attempt(POLLINATIONS, false,
                    POLLINATIONS_MODEL));
        }
        if (hasGeminiKey) out.add(new Attempt(GEMINI, hasScreenshot));
        return out;
    }

    /**
     * v31 full chain: keyless free first (unchanged), then every
     * keyed free tier the user saved a key for, Gemini last.
     * Providers in cooldown (recent 429/backoff) are skipped.
     */
    static List<Attempt> attempts(String mode, boolean hasScreenshot,
                                  boolean hasGeminiKey,
                                  java.util.Set<String> keyedAvailable,
                                  java.util.Set<String> cooldown,
                                  int taskKind) {
        List<Attempt> out = attempts(mode, hasScreenshot, false);
        if (!MODE_AUTO.equals(mode)) {
            if (hasGeminiKey && MODE_GEMINI.equals(mode)) return out;
            return out;
        }
        // Insert keyed attempts before the final Gemini slot.
        List<Attempt> keyed = new ArrayList<Attempt>();
        if (keyedAvailable != null) {
            for (String p : KEYED_PROVIDERS) {
                if (!keyedAvailable.contains(p)) continue;
                if (cooldown != null && cooldown.contains(p)) continue;
                String[] models = keyedModels(p, taskKind, hasScreenshot);
                for (int i = 0; i < models.length && i < 2; i++) {
                    keyed.add(new Attempt(p, hasScreenshot, models[i]));
                }
            }
        }
        out.addAll(keyed);
        if (hasGeminiKey) out.add(new Attempt(GEMINI, hasScreenshot));
        return out;
    }

    static boolean usesFreeProvider(String mode) {
        return !MODE_GEMINI.equals(mode);
    }

    static String modeLabel(String mode) {
        if (MODE_KILO.equals(mode)) return "Kilo المجاني (بدون مفتاح)";
        if (MODE_OVH.equals(mode)) return "OVH المجاني (بدون مفتاح)";
        if (MODE_GEMINI.equals(mode)) return "Gemini بمفتاحي";
        return "مجاني تلقائي متعدد النماذج (بدون مفتاح)";
    }

    // ------------------------------------------------------------------
    // Model picking from public lists
    // ------------------------------------------------------------------

    static final class ModelInfo {
        final String id;
        final List<String> inputModalities;
        ModelInfo(String id, List<String> inputModalities) {
            this.id = id == null ? "" : id;
            this.inputModalities = inputModalities == null
                    ? new ArrayList<String>() : inputModalities;
        }
        boolean vision() {
            return inputModalities.contains("image");
        }
    }

    static boolean isKiloFree(String id) {
        String low = id.toLowerCase();
        return low.contains(":free") || low.endsWith("-free")
                || low.equals("kilo-auto/free") || low.equals("openrouter/free");
    }

    /**
     * Picks a Kilo free model. Text: prefers fast non-reasoning instruct
     * models (live test: solar-mini answered in 1.4s; nemotron/flint
     * reasoning models burned the whole token budget thinking and
     * returned empty content). Vision: free image-capable model.
     */
    static String pickKiloModel(List<ModelInfo> models, boolean vision) {
        String best = null;
        double bestScore = -1e9;
        for (ModelInfo m : models) {
            if (!isKiloFree(m.id)) continue;
            String low = m.id.toLowerCase();
            if (low.contains("toolcall")) continue; // tool-only
            if (vision && !m.vision()) continue;
            double score = 0;
            if (vision) {
                if (low.contains("vl")) score += 50;
                if (low.contains("omni")) score += 40;
                if (low.contains("openrouter")) score -= 10; // router, flaky
                // Reasoning/omni-STT models burn the budget thinking
                // (seen live) — never prefer them for screen vision.
                if (low.contains("reasoning")) score -= 45;
                if (low.contains("nano-omni")) score -= 45;
            } else {
                if (low.contains("solar")) score += 60;
                if (low.contains("mini")) score += 10;
                if (low.contains("instruct") || low.contains("chat")) score += 8;
                if (low.contains("nemotron")) score -= 40; // reasoning, empty
                if (low.contains("flint") || low.contains("intellect")) score -= 35;
                if (low.contains("reasoning") || low.contains("thinking")) score -= 40;
                if (low.contains("ultra") || low.contains("550b")) score -= 30;
                if (low.contains("1.7b") || low.contains("nano")) score -= 12;
                if (low.equals("kilo-auto/free")) score -= 20; // may route anywhere
                if (m.vision()) score -= 5; // keep text slot text-focused
            }
            if (score > bestScore) {
                bestScore = score;
                best = m.id;
            }
        }
        if (best != null) return best;
        return vision ? KILO_VISION_FALLBACK : KILO_TEXT_FALLBACK;
    }

    private static final String[] OVH_NON_CHAT = {
            "tts", "embedding", "bge", "whisper", "stable-diffusion",
            "guard", "translate", "summarise", "summarize", "clef",
    };

    /** Picks an OVH chat/vision model by name patterns (list has no modalities). */
    static String pickOvhModel(List<ModelInfo> models, boolean vision) {
        String best = null;
        double bestScore = -1e9;
        for (ModelInfo m : models) {
            String low = m.id.toLowerCase();
            boolean bad = false;
            for (String w : OVH_NON_CHAT) {
                if (low.contains(w)) { bad = true; break; }
            }
            if (bad) continue;
            boolean looksVision = low.contains("-vl") || low.contains("vl-")
                    || low.contains("omni") || low.contains("vision");
            if (vision && !looksVision) continue;
            double score = 0;
            if (vision) {
                if (low.contains("qwen3-vl")) score += 60;
                else if (low.contains("nemotron3-omni")) score += 45;
                else if (low.contains("qwen2.5-vl")) score += 50;
                else if (low.contains("omni")) score += 40;
                if (low.contains("72b")) score -= 8; // slower
            } else {
                if (looksVision) score -= 20;
                if (low.contains("deepseek") && low.contains("flash")) score += 60;
                else if (low.contains("qwen3.5-9b")) score += 50;
                else if (low.contains("mistral-small")) score += 45;
                else if (low.contains("gpt-oss-20b")) score += 40;
                else if (low.contains("llama-3_3")) score += 38;
                else if (low.contains("qwen3.8")) score += 34;
                else if (low.contains("gemma-4")) score += 30;
                else if (low.contains("laguna")) score += 28;
                else if (low.contains("qwen")) score += 25;
                if (low.contains("397b") || low.contains("120b")) score -= 25;
            }
            if (score > bestScore) {
                bestScore = score;
                best = m.id;
            }
        }
        if (best != null) return best;
        return vision ? OVH_VISION_FALLBACK : OVH_TEXT_FALLBACK;
    }

    /** Ranked free models for a provider (known list, testable). */
    static String[] rankedModels(String provider, boolean vision) {
        if (KILO.equals(provider)) {
            return vision ? KILO_VISION_MODELS : KILO_TEXT_MODELS;
        }
        if (OVH.equals(provider)) {
            return vision ? OVH_VISION_MODELS : OVH_TEXT_MODELS;
        }
        if (LLM7.equals(provider)) {
            return vision ? new String[]{LLM7_VISION_MODEL}
                    : LLM7_TEXT_MODELS;
        }
        if (POLLINATIONS.equals(provider) && !vision) {
            return new String[]{POLLINATIONS_MODEL};
        }
        if (isKeyed(provider)) {
            return keyedModels(provider, PlatformBrain.TASK_CHAT, vision);
        }
        return new String[0];
    }

    static String fallbackModel(String provider, boolean vision) {
        String[] ranked = rankedModels(provider, vision);
        return ranked.length == 0 ? "" : ranked[0];
    }

    /** Parses a Retry-After header value (seconds), capped for display. */
    static long parseRetryAfter(String header) {
        if (header == null) return -1;
        try {
            long v = Long.parseLong(header.trim());
            return v < 0 ? -1 : v;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Human Arabic wait text; huge values become "لاحقاً" not nonsense. */
    static String waitText(long retryAfterSec) {
        if (retryAfterSec < 0) return "";
        if (retryAfterSec <= 5) return "جرّب هلق مرة ثانية.";
        if (retryAfterSec <= 90) return "جرّب بعد حوالي " + retryAfterSec + " ثانية.";
        if (retryAfterSec <= 3600) {
            return "جرّب بعد حوالي " + Math.round(retryAfterSec / 60.0) + " دقيقة.";
        }
        return "الحد المجاني لهالمزود مستنفد حالياً، جرّب لاحقاً.";
    }
}

package com.teuji.mzou7agent;

import android.content.Context;

import java.util.List;

/**
 * v9 model access: same free-first provider router as the
 * agent (Kilo → OVH → LLM7 → Pollinations → optional Gemini),
 * output with streaming so code/text appears as it is written.
 * Every attempt is time-boxed by the clients' socket timeouts and
 * the caller keeps the user's request for one-tap retry.
 */
final class ModelAi {

    static final class Result {
        String text = "";
        String providerLabel = "";
        String model = "";
        double seconds = 0;
        boolean streamed = false;
        String error = "";
    }

    interface Listener {
        void onChunk(String chunk);
        void onStage(String stage);
        boolean cancelled();
    }

    private ModelAi() {}

    private static volatile String lastGeminiResolveError = "";

    static Result generate(Context context, String system, String user,
                           final Listener listener) {
        Result out = new Result();
        String mode = SecureKeyStore.providerMode(context);
        String apiKey = SecureKeyStore.loadKey(context);
        boolean hasKey = apiKey != null && !apiKey.isEmpty();
        if (ProviderRouter.MODE_GEMINI.equals(mode) && !hasKey) {
            out.error = SecureKeyStore.keyUnreadable(context)
                    ? "مفتاح Gemini المحفوظ ما عاد ينفك تشفيره على "
                            + "هالهاتف. أعد إدخاله من الشاشة الرئيسية."
                    : "اخترت وضع Gemini بمفتاحك ولسا ما في مفتاح محفوظ. "
                            + "بدّل الوضع إلى «مجاني تلقائي» من الشاشة "
                            + "الرئيسية وبيشتغل فوراً بدون مفتاح.";
            return out;
        }
        // v10 privacy guard: free providers receive the user's text
        // only after the explicit free-provider consent (the agent
        // dialog / settings toggle saves it). Previously this path
        // sent text with no consent check at all.
        if (ProviderRouter.usesFreeProvider(mode)
                && !SecureKeyStore.freeConsentGiven(context)) {
            out.error = "لسا ما وافقت على استخدام المزودين المجانيين "
                    + "(نص طلبك بيروح إلهم، ومساراتهم المجانية قد "
                    + "تُسجَّل وتُستخدم للتدريب). فعّل «المجاني» من "
                    + "الشاشة الرئيسية ووافق، أو اختر Gemini بمفتاحك.";
            return out;
        }
        // v31 platform brain: one strict MASS layer over every
        // model, plus a 24h cache for repeated identical chat asks.
        system = PlatformBrain.wrapSystem(system, user);
        String cacheKey = PlatformBrain.cacheKey(user);
        String cached = SecureKeyStore.cachedReply(context, cacheKey);
        if (!cached.isEmpty()) {
            out.text = cached;
            out.streamed = false;
            if (listener != null) listener.onChunk(cached);
            return out;
        }
        int taskKind = PlatformBrain.taskKind(user, false);
        java.util.Set<String> keyed =
                SecureKeyStore.keyedProviders(context);
        // v28 Lover Up always on, picks the path itself
        // from the task and works with the free providers.
        List<ProviderRouter.Attempt> attempts =
                LoverUp.orderAttempts(
                        ProviderRouter.attempts(mode, false,
                                hasKey, keyed,
                                SecureKeyStore.cooldownProviders(context),
                                taskKind),
                        LoverUp.autoMode(user));
        String lastError = "";
        java.util.Set<String> rateLimited =
                new java.util.HashSet<String>();
        for (ProviderRouter.Attempt attempt : attempts) {
            if (rateLimited.contains(attempt.provider)) continue;
            if (listener != null && listener.cancelled()) {
                out.error = "أوقفت التوليد.";
                return out;
            }
            long started = System.currentTimeMillis();
            final boolean[] gotChunk = {false};
            OpenAiClient.ChunkListener chunks =
                    new OpenAiClient.ChunkListener() {
                        @Override public void onChunk(String chunk) {
                            gotChunk[0] = true;
                            if (listener != null) listener.onChunk(chunk);
                        }
                        @Override public boolean cancelled() {
                            return listener != null && listener.cancelled();
                        }
                    };
            try {
                String model;
                String reply;
                boolean streamed = true;
                if (listener != null) {
                    listener.onStage("بفكر وبجهّز الرد…");
                }
                if (ProviderRouter.GEMINI.equals(attempt.provider)) {
                    GeminiClient client = new GeminiClient(apiKey);
                    model = resolveGeminiModel(context, client);
                    if (model == null || model.isEmpty()) {
                        throw new OpenAiClient.AiException(
                                "ما قدرت أوصل لنموذج Gemini بمفتاحك."
                                        + (lastGeminiResolveError.isEmpty()
                                                ? ""
                                                : " " + lastGeminiResolveError),
                                0);
                    }
                    try {
                        reply = client.generateStream(model, system, user,
                                6000, chunks);
                    } catch (GeminiClient.GeminiException e) {
                        if (gotChunk[0] || (listener != null
                                && listener.cancelled())) throw e;
                        streamed = false;
                        if (listener != null) {
                            listener.onStage("البث ما اشتغل، بجرّب رداً كاملاً…");
                        }
                        reply = client.generateText(model, system, user, 6000);
                    }
                } else {
                    model = attempt.model.isEmpty()
                            ? resolveFreeModel(context, attempt.provider,
                                    listener)
                            : attempt.model;
                    if (listener != null) {
                        listener.onStage("بكتب الرد هلا…");
                    }
                    String providerKey = ProviderRouter.isKeyed(
                            attempt.provider)
                            ? SecureKeyStore.loadProviderKey(context,
                                    attempt.provider) : "";
                    try {
                        if (ProviderRouter.POLLINATIONS.equals(
                                attempt.provider)) {
                            streamed = false;
                            reply = OpenAiClient.generate(
                                    attempt.provider, model, system,
                                    user, null, 1500, 0.4, false);
                        } else {
                        reply = OpenAiClient.generateStream(attempt.provider,
                                model, system, user, 6000, 0.4, chunks,
                                providerKey);
                        }
                    } catch (OpenAiClient.AiException e) {
                        // 429/5xx: go straight to the next provider;
                        // retrying the same one non-streamed just
                        // burns the free limit again (v10).
                        if (gotChunk[0] || !e.fallThrough()
                                || e.httpCode == 429 || e.httpCode >= 500
                                || (listener != null && listener.cancelled())) {
                            throw e;
                        }
                        streamed = false;
                        if (listener != null) {
                            listener.onStage("بجرّب طريقاً ثانياً…");
                        }
                        reply = OpenAiClient.generate(attempt.provider, model,
                                system, user, null, 6000, 0.4, false,
                                45000, providerKey);
                    }
                }
                if (reply == null || reply.trim().isEmpty()) {
                    throw new OpenAiClient.AiException(
                            attempt.label() + " رد فاضياً.", 0, -1, true);
                }
                // v31 quality gate: a reply that leaks a model name
                // or claims fake success is retried on the next
                // provider instead of being shown as-is.
                String problem = PlatformBrain.replyProblem(reply, user);
                if (!problem.isEmpty() && !gotChunk[0]) {
                    throw new OpenAiClient.AiException(
                            "رد مخالف (" + problem + ")، بجرّب غيره.",
                            0, -1, true);
                }
                SecureKeyStore.recordProviderResult(context,
                        attempt.provider, true,
                        System.currentTimeMillis() - started, false);
                SecureKeyStore.saveCachedReply(context, cacheKey, reply);
                out.text = reply;
                out.providerLabel = attempt.label();
                out.model = model;
                out.seconds = (System.currentTimeMillis() - started) / 1000.0;
                out.streamed = streamed;
                return out;
            } catch (OpenAiClient.AiException e) {
                SecureKeyStore.recordProviderResult(context,
                        attempt.provider, false,
                        System.currentTimeMillis() - started,
                        e.httpCode == 429 || e.httpCode == 402);
                if (e.httpCode == 429 || e.httpCode == 402) {
                    rateLimited.add(attempt.provider);
                }
                if (e.httpCode == 404) {
                    SecureKeyStore.clearCachedFreeModel(context,
                            attempt.provider, false);
                }
                lastError = e.getMessage();
                if (listener != null && !listener.cancelled()) {
                    listener.onStage("طريق وقف، بجرّب اللي بعده…");
                }
            } catch (GeminiClient.GeminiException e) {
                lastError = "Gemini: " + e.getMessage();
                if (listener != null && !listener.cancelled()) {
                    listener.onStage("طريق وقف، بجرّب اللي بعده…");
                }
            }
        }
        out.error = attempts.size() > 1
                ? "كل المزودين فشلوا هالمرة. آخر خطأ: " + lastError
                : lastError;
        return out;
    }

    private static String resolveFreeModel(Context context, String provider,
                                           Listener listener) {
        String cached = SecureKeyStore.cachedFreeModel(context, provider, false);
        if (!cached.isEmpty()) return cached;
        try {
            List<ProviderRouter.ModelInfo> models =
                    OpenAiClient.discoverModels(provider);
            String picked = ProviderRouter.KILO.equals(provider)
                    ? ProviderRouter.pickKiloModel(models, false)
                    : ProviderRouter.pickOvhModel(models, false);
            if (picked != null && !picked.isEmpty()) {
                SecureKeyStore.saveCachedFreeModel(context, provider, false,
                        picked);
                return picked;
            }
        } catch (OpenAiClient.AiException e) {
            if (listener != null) {
                listener.onStage("بجهّز طريقاً احتياطياً…");
            }
        }
        String fb = ProviderRouter.fallbackModel(provider, false);
        return fb.isEmpty() ? ProviderRouter.OVH_TEXT_FALLBACK : fb;
    }

    private static String resolveGeminiModel(Context context,
                                             GeminiClient client) {
        String override = SecureKeyStore.modelOverride(context);
        if (!override.isEmpty()) return override;
        String chosen = SecureKeyStore.chosenModel(context);
        if (!chosen.isEmpty()) return chosen;
        try {
            String model = client.discoverFastModel();
            if (model != null && !model.isEmpty()) {
                SecureKeyStore.saveChosenModel(context, model);
            }
            return model;
        } catch (GeminiClient.GeminiException e) {
            // Surfaced by the caller as a stage/error, not swallowed:
            // keep the reason in the exception chain via a marker
            // model name is wrong — return null and let generate()
            // report; the detail is logged through onStage there.
            lastGeminiResolveError = e.getMessage();
            return null;
        }
    }
}

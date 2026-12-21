package com.teuji.mzou7agent;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * OpenAI-compatible chat client for the free, keyless providers (v5):
 * Kilo AI Gateway and OVHcloud AI Endpoints. No API key is sent and
 * none is embedded anywhere — both were verified anonymous from the
 * build environment (Kilo fully live; OVH's model list live, chat
 * already 429 from the shared build IP). Pure Java, JVM-testable.
 */
final class OpenAiClient {

    static final String KILO_CHAT =
            "https://ai-gateway.kilo.ai/api/v1/chat/completions";
    static final String KILO_MODELS = "https://api.kilo.ai/api/gateway/models";
    static final String OVH_CHAT =
            "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions";
    static final String OVH_MODELS =
            "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/models";
    static final String LLM7_CHAT =
            "https://api.llm7.io/v1/chat/completions";
    static final String LLM7_MODELS = "https://api.llm7.io/v1/models";
    static final String POLLINATIONS_CHAT =
            "https://text.pollinations.ai/openai";
    // v31 keyed free tiers, all OpenAI-compatible chat endpoints.
    static final String GROQ_CHAT =
            "https://api.groq.com/openai/v1/chat/completions";
    static final String OPENROUTER_CHAT =
            "https://openrouter.ai/api/v1/chat/completions";
    static final String NVIDIA_CHAT =
            "https://integrate.api.nvidia.com/v1/chat/completions";
    static final String CEREBRAS_CHAT =
            "https://api.cerebras.ai/v1/chat/completions";
    static final String SILICONFLOW_CHAT =
            "https://api.siliconflow.com/v1/chat/completions";
    static final String MISTRAL_CHAT =
            "https://api.mistral.ai/v1/chat/completions";
    static final String COHERE_CHAT =
            "https://api.cohere.ai/compatibility/v1/chat/completions";
    // Cloudflare needs the account id: key stored as accountId|token.
    static String cloudflareChat(String accountId) {
        return "https://api.cloudflare.com/client/v4/accounts/"
                + accountId + "/ai/v1/chat/completions";
    }
    private static volatile long lastPollinationsAt = 0;

    static final class AiException extends Exception {
        final int httpCode;        // 0 = network / empty / unparsable
        final long retryAfterSec;  // -1 unknown
        final boolean emptyReply;  // model returned no usable content
        AiException(String message, int httpCode) {
            this(message, httpCode, -1, false);
        }
        AiException(String message, int httpCode, long retryAfterSec,
                    boolean emptyReply) {
            super(message);
            this.httpCode = httpCode;
            this.retryAfterSec = retryAfterSec;
            this.emptyReply = emptyReply;
        }
        /** Worth falling through to the next provider? */
        boolean fallThrough() {
            return emptyReply || httpCode == 0 || httpCode == 400
                    || httpCode == 402 || httpCode == 404
                    || httpCode == 408 || httpCode == 429 || httpCode >= 500;
        }
    }

    private OpenAiClient() {}

    static String chatUrl(String provider) {
        return chatUrl(provider, "");
    }

    static String chatUrl(String provider, String apiKey) {
        if (ProviderRouter.GROQ.equals(provider)) return GROQ_CHAT;
        if (ProviderRouter.OPENROUTER.equals(provider)) {
            return OPENROUTER_CHAT;
        }
        if (ProviderRouter.NVIDIA.equals(provider)) return NVIDIA_CHAT;
        if (ProviderRouter.CEREBRAS.equals(provider)) {
            return CEREBRAS_CHAT;
        }
        if (ProviderRouter.SILICONFLOW.equals(provider)) {
            return SILICONFLOW_CHAT;
        }
        if (ProviderRouter.MISTRAL.equals(provider)) return MISTRAL_CHAT;
        if (ProviderRouter.COHERE.equals(provider)) return COHERE_CHAT;
        if (ProviderRouter.CLOUDFLARE.equals(provider)) {
            String account = "";
            if (apiKey != null && apiKey.contains("|")) {
                account = apiKey.substring(0, apiKey.indexOf('|')).trim();
            }
            return cloudflareChat(account);
        }
        if (ProviderRouter.KILO.equals(provider)) return KILO_CHAT;
        if (ProviderRouter.LLM7.equals(provider)) return LLM7_CHAT;
        if (ProviderRouter.POLLINATIONS.equals(provider)) {
            return POLLINATIONS_CHAT;
        }
        return OVH_CHAT;
    }

    /** Pollinations Classic: at most one request per 45s per IP. */
    private static void respectPollinationsSpacing(String provider)
            throws AiException {
        if (!ProviderRouter.POLLINATIONS.equals(provider)) return;
        long now = System.currentTimeMillis();
        long wait = 45000 - (now - lastPollinationsAt);
        if (lastPollinationsAt > 0 && wait > 0) {
            throw new AiException("Pollinations المجاني بيحتاج "
                    + "تباعد 45 ثانية بين الطلبات؛ تخطيته هالمرة "
                    + "حتى ما أتجاوز حدّه.", 429,
                    Math.max(1, wait / 1000), false);
        }
        lastPollinationsAt = now;
    }

    // v10 immediate stop: every live connection is registered so
    // AgentEngine.stop() can disconnect in-flight requests instead
    // of only setting a flag the socket read ignores for up to 45s.
    private static final java.util.Set<HttpURLConnection> ACTIVE =
            java.util.Collections.synchronizedSet(
                    new java.util.HashSet<HttpURLConnection>());
    private static volatile boolean cancelRequested = false;

    static void cancelActive() {
        cancelRequested = true;
        synchronized (ACTIVE) {
            for (HttpURLConnection c : ACTIVE) {
                try { c.disconnect(); } catch (Exception ignored) { }
            }
        }
    }

    private static void checkCancelled() throws AiException {
        if (cancelRequested) {
            throw new AiException("أوقفت الطلب.", 0);
        }
    }

    // ------------------------------------------------------------------
    // Model discovery (public lists, no auth)
    // ------------------------------------------------------------------

    static List<ProviderRouter.ModelInfo> discoverModels(String provider)
            throws AiException {
        cancelRequested = false;
        String url = ProviderRouter.KILO.equals(provider) ? KILO_MODELS
                : ProviderRouter.LLM7.equals(provider) ? LLM7_MODELS
                : OVH_MODELS;
        String body = http("GET", url, null, provider, 12000);
        return parseModelList(body);
    }

    /** Parses {"data":[{"id":..,"architecture":{"input_modalities":[..]}}]}. */
    static List<ProviderRouter.ModelInfo> parseModelList(String body) {
        List<ProviderRouter.ModelInfo> out =
                new ArrayList<ProviderRouter.ModelInfo>();
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root == null) return out;
        Object data = root.get("data");
        if (!(data instanceof List)) return out;
        for (Object item : (List<?>) data) {
            if (!(item instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) item;
            List<String> modalities = new ArrayList<String>();
            Object arch = m.get("architecture");
            if (arch instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> a = (Map<String, Object>) arch;
                Object im = a.get("input_modalities");
                if (im instanceof List) {
                    for (Object s : (List<?>) im) {
                        if (s instanceof String) modalities.add((String) s);
                    }
                }
            }
            out.add(new ProviderRouter.ModelInfo(Json.str(m, "id"), modalities));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // chat/completions
    // ------------------------------------------------------------------

    /**
     * One planning call. jpegBase64 may be null (tree-only). Returns the
     * assistant text. Throws AiException with Arabic message on failure.
     */
    static String generate(String provider, String model,
                           String systemInstruction, String userText,
                           String jpegBase64) throws AiException {
        return generate(provider, model, systemInstruction, userText,
                jpegBase64, 700, 0.1, true);
    }

    /** v6 studio variant: larger output, free-form (not forced JSON). */
    static String generate(String provider, String model,
                           String systemInstruction, String userText,
                           String jpegBase64, int maxTokens,
                           double temperature, boolean jsonFormat)
            throws AiException {
        return generate(provider, model, systemInstruction, userText,
                jpegBase64, maxTokens, temperature, jsonFormat, 45000);
    }

    /** Agent planning variant: tighter read timeout (v10 speed). */
    static String generate(String provider, String model,
                           String systemInstruction, String userText,
                           String jpegBase64, int maxTokens,
                           double temperature, boolean jsonFormat,
                           int readTimeoutMs) throws AiException {
        return generate(provider, model, systemInstruction, userText,
                jpegBase64, maxTokens, temperature, jsonFormat,
                readTimeoutMs, "");
    }

    static String generate(String provider, String model,
                           String systemInstruction, String userText,
                           String jpegBase64, int maxTokens,
                           double temperature, boolean jsonFormat,
                           int readTimeoutMs, String apiKey)
            throws AiException {
        cancelRequested = false;
        respectPollinationsSpacing(provider);
        String url = chatUrl(provider, apiKey);
        try {
            return extractContent(http("POST", url,
                    payload(model, systemInstruction, userText, jpegBase64,
                            jsonFormat, maxTokens, temperature, false),
                    provider, readTimeoutMs, apiKey), provider);
        } catch (AiException e) {
            // Some free routes reject response_format; retry once without.
            // Never retry after a user stop.
            checkCancelled();
            if (e.httpCode == 400 && jsonFormat
                    && !ProviderRouter.POLLINATIONS.equals(provider)) {
                return extractContent(http("POST", url,
                        payload(model, systemInstruction, userText,
                                jpegBase64, false, maxTokens, temperature,
                                false),
                        provider, readTimeoutMs, apiKey), provider);
            }
            throw e;
        }
    }

    interface ChunkListener {
        void onChunk(String chunk);
        boolean cancelled();
    }

    /**
     * Streaming chat (SSE) so studio code appears as it is written.
     * Returns the full text; throws AiException when the route does
     * not stream or errors, so the caller can fall back cleanly.
     */
    static String generateStream(String provider, String model,
                                 String systemInstruction, String userText,
                                 int maxTokens, double temperature,
                                 ChunkListener listener) throws AiException {
        return generateStream(provider, model, systemInstruction,
                userText, maxTokens, temperature, listener, "");
    }

    static String generateStream(String provider, String model,
                                 String systemInstruction, String userText,
                                 int maxTokens, double temperature,
                                 ChunkListener listener, String apiKey)
            throws AiException {
        cancelRequested = false;
        respectPollinationsSpacing(provider);
        String url = chatUrl(provider, apiKey);
        HttpURLConnection conn = null;
        long deadline = System.currentTimeMillis() + 240000;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            ACTIVE.add(conn);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(90000);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setRequestProperty("X-Title", "MZOU7 AI");
            if (ProviderRouter.LLM7.equals(provider)) {
                // Documented dummy token for LLM7's free turbo tier.
                conn.setRequestProperty("Authorization", "Bearer unused");
            } else if (apiKey != null && !apiKey.trim().isEmpty()) {
                String token = apiKey.trim();
                if (ProviderRouter.CLOUDFLARE.equals(provider)
                        && token.contains("|")) {
                    token = token.substring(token.indexOf('|') + 1).trim();
                }
                conn.setRequestProperty("Authorization",
                        "Bearer " + token);
            }
            conn.setDoOutput(true);
            OutputStream out = conn.getOutputStream();
            out.write(payload(model, systemInstruction, userText, null,
                    false, maxTokens, temperature, true)
                    .getBytes(StandardCharsets.UTF_8));
            out.close();
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                long retry = ProviderRouter.parseRetryAfter(
                        conn.getHeaderField("Retry-After"));
                String errBody = readAll(conn.getErrorStream());
                throw new AiException(
                        arabicError(provider, code, retry)
                                + errorDetailSuffix(errBody),
                        code, retry, false);
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder full = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (System.currentTimeMillis() > deadline) {
                    reader.close();
                    throw new AiException("طال بث " + providerLabel(provider)
                            + " أكثر من 4 دقائق ووقّفته. جرّب طلباً أقصر.", 0);
                }
                if (cancelRequested
                        || (listener != null && listener.cancelled())) {
                    reader.close();
                    throw new AiException("أوقفت التوليد.", 0);
                }
                String chunk = parseStreamLine(line);
                if (chunk != null && !chunk.isEmpty()) {
                    full.append(chunk);
                    if (listener != null) listener.onChunk(chunk);
                }
            }
            reader.close();
            if (full.length() == 0) {
                throw new AiException(providerLabel(provider)
                        + " ما بثّ أي محتوى.", 0, -1, true);
            }
            return full.toString();
        } catch (AiException e) {
            throw e;
        } catch (Exception e) {
            throw new AiException("انقطع بث " + providerLabel(provider)
                    + ". تأكد من الإنترنت.", 0);
        } finally {
            if (conn != null) {
                ACTIVE.remove(conn);
                conn.disconnect();
            }
        }
    }

    /** One SSE line -> delta text, or null for keep-alives/[DONE]. */
    static String parseStreamLine(String line) {
        if (line == null) return null;
        String l = line.trim();
        if (!l.startsWith("data:")) return null;
        String data = l.substring(5).trim();
        if (data.isEmpty() || "[DONE]".equals(data)) return null;
        Map<String, Object> root = Json.parseFirstObject(data);
        if (root == null) return null;
        Object choices = root.get("choices");
        if (!(choices instanceof List) || ((List<?>) choices).isEmpty()) {
            return null;
        }
        Object first = ((List<?>) choices).get(0);
        if (!(first instanceof Map)) return null;
        @SuppressWarnings("unchecked")
        Map<String, Object> choice = (Map<String, Object>) first;
        Object delta = choice.get("delta");
        if (delta instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> d = (Map<String, Object>) delta;
            Object content = d.get("content");
            if (content instanceof String) return (String) content;
        }
        Object message = choice.get("message");
        if (message instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) message;
            Object content = m.get("content");
            if (content instanceof String) return (String) content;
        }
        return null;
    }

    static String payload(String model, String systemInstruction,
                          String userText, String jpegBase64,
                          boolean jsonFormat) {
        return payload(model, systemInstruction, userText, jpegBase64,
                jsonFormat, 700, 0.1, false);
    }

    static String payload(String model, String systemInstruction,
                          String userText, String jpegBase64,
                          boolean jsonFormat, int maxTokens,
                          double temperature, boolean stream) {
        StringBuilder user = new StringBuilder();
        if (jpegBase64 != null && !jpegBase64.isEmpty()) {
            user.append("[{\"type\":\"text\",\"text\":")
                    .append(Json.quote(userText))
                    .append("},{\"type\":\"image_url\",\"image_url\":{\"url\":")
                    .append(Json.quote("data:image/jpeg;base64," + jpegBase64))
                    .append("}}]");
        } else {
            user.append(Json.quote(userText));
        }
        return "{"
                + "\"model\":" + Json.quote(model) + ","
                + "\"messages\":["
                + "{\"role\":\"system\",\"content\":"
                + Json.quote(systemInstruction) + "},"
                + "{\"role\":\"user\",\"content\":" + user + "}],"
                + "\"temperature\":" + temperature
                + ",\"max_tokens\":" + maxTokens
                + (stream ? ",\"stream\":true" : "")
                + (jsonFormat
                        ? ",\"response_format\":{\"type\":\"json_object\"}" : "")
                + "}";
    }

    /** Extracts choices[0].message.content; empty content is an error. */
    static String extractContent(String body, String provider)
            throws AiException {
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root != null) {
            Object choices = root.get("choices");
            if (choices instanceof List && !((List<?>) choices).isEmpty()) {
                Object first = ((List<?>) choices).get(0);
                if (first instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> choice = (Map<String, Object>) first;
                    Object message = choice.get("message");
                    if (message instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> msg = (Map<String, Object>) message;
                        Object content = msg.get("content");
                        if (content instanceof String
                                && !((String) content).trim().isEmpty()) {
                            return (String) content;
                        }
                        // Some routes return content as a parts list.
                        if (content instanceof List) {
                            StringBuilder sb = new StringBuilder();
                            for (Object part : (List<?>) content) {
                                if (part instanceof Map) {
                                    @SuppressWarnings("unchecked")
                                    Map<String, Object> pm =
                                            (Map<String, Object>) part;
                                    sb.append(Json.str(pm, "text"));
                                }
                            }
                            if (sb.toString().trim().length() > 0) {
                                return sb.toString();
                            }
                        }
                    }
                    String finish = Json.str(choice, "finish_reason");
                    throw new AiException(
                            providerLabel(provider)
                                    + " رد بدون محتوى مفيد"
                                    + (finish.isEmpty() ? "" : " (" + finish + ")")
                                    + " — بجرّب مزوداً تانياً.",
                            0, -1, true);
                }
            }
        }
        throw new AiException(
                providerLabel(provider) + " رد بصيغة غير مفهومة.", 0, -1, true);
    }

    static String providerLabel(String provider) {
        if (ProviderRouter.isKeyed(provider)) {
            return ProviderRouter.keyedLabel(provider);
        }
        if (ProviderRouter.KILO.equals(provider)) return "Kilo المجاني";
        if (ProviderRouter.LLM7.equals(provider)) return "LLM7 المجاني";
        if (ProviderRouter.POLLINATIONS.equals(provider)) {
            return "Pollinations المجاني";
        }
        return "OVH المجاني";
    }

    // ------------------------------------------------------------------
    // HTTP plumbing (anonymous: no Authorization header at all)
    // ------------------------------------------------------------------

    private static String http(String method, String url, String payload,
                               String provider, int readTimeoutMs)
            throws AiException {
        return http(method, url, payload, provider, readTimeoutMs, "");
    }

    private static String http(String method, String url, String payload,
                               String provider, int readTimeoutMs,
                               String apiKey)
            throws AiException {
        checkCancelled();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            ACTIVE.add(conn);
            conn.setRequestMethod(method);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(readTimeoutMs);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("X-Title", "MZOU7 AI");
            if (ProviderRouter.LLM7.equals(provider)) {
                conn.setRequestProperty("Authorization", "Bearer unused");
            } else if (apiKey != null && !apiKey.trim().isEmpty()) {
                String token = apiKey.trim();
                if (ProviderRouter.CLOUDFLARE.equals(provider)
                        && token.contains("|")) {
                    token = token.substring(token.indexOf('|') + 1).trim();
                }
                conn.setRequestProperty("Authorization",
                        "Bearer " + token);
            }
            if (payload != null) {
                conn.setDoOutput(true);
                OutputStream out = conn.getOutputStream();
                out.write(payload.getBytes(StandardCharsets.UTF_8));
                out.close();
            }
            int code = conn.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(stream);
            if (code < 200 || code >= 300) {
                long retry = ProviderRouter.parseRetryAfter(
                        conn.getHeaderField("Retry-After"));
                throw new AiException(
                        arabicError(provider, code, retry)
                                + errorDetailSuffix(body),
                        code, retry, false);
            }
            return body;
        } catch (AiException e) {
            throw e;
        } catch (java.net.SocketTimeoutException e) {
            throw new AiException(providerLabel(provider)
                    + " تأخر بالرد وانتهت المهلة ("
                    + (readTimeoutMs / 1000) + " ثانية).", 0);
        } catch (Exception e) {
            checkCancelled();
            throw new AiException(
                    "ما قدرت أوصل لـ" + providerLabel(provider)
                            + ". تأكد من الإنترنت.", 0);
        } finally {
            if (conn != null) {
                ACTIVE.remove(conn);
                conn.disconnect();
            }
        }
    }

    /**
     * Short provider detail for honest errors (e.g. Kilo's
     * PROMOTION_MODEL_LIMIT_REACHED on 429), sanitised and capped.
     * Package-private for JVM tests.
     */
    static String errorDetailSuffix(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        Map<String, Object> root = Json.parseFirstObject(body);
        String detail = "";
        if (root != null) {
            Object err = root.get("error");
            if (err instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> e = (Map<String, Object>) err;
                detail = Json.str(e, "code");
                String msg = Json.str(e, "message");
                if (!msg.isEmpty()) {
                    detail = detail.isEmpty() ? msg : detail + ": " + msg;
                }
            }
            if (detail.isEmpty()) detail = Json.str(root, "message");
        }
        detail = detail.replaceAll("[\r\n]+", " ").trim();
        if (detail.isEmpty()) return "";
        if (detail.length() > 120) detail = detail.substring(0, 120) + "…";
        return " (تفصيل المزود: " + detail + ")";
    }

    private static String arabicError(String provider, int code, long retry) {
        String label = providerLabel(provider);
        if (code == 402) {
            String wait = ProviderRouter.waitText(retry);
            return label + " وصل حدّه المجاني مؤقتاً (402)."
                    + (wait.isEmpty() ? "" : " " + wait);
        }
        if (code == 429) {
            String wait = ProviderRouter.waitText(retry);
            return label + " وصل حدّه المجاني مؤقتاً."
                    + (wait.isEmpty() ? "" : " " + wait);
        }
        if (code == 404) {
            return "النموذج المختار عند " + label + " ما عاد متاحاً.";
        }
        if (code >= 500) {
            return label + " عنده عطل مؤقت عند مزوده (" + code + ").";
        }
        if (code == 401 || code == 403) {
            return label + " رفض الطلب (" + code
                    + ") — يمكن صار يحتاج حساباً.";
        }
        return label + " أعطى خطأ (رمز " + code + ").";
    }

    private static String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = reader.read(buf)) > 0) {
            sb.append(buf, 0, n);
            if (sb.length() > 2_000_000) break; // cap: lists/replies
        }
        reader.close();
        return sb.toString();
    }
}

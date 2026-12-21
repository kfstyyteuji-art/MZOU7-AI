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
 * Google Gemini API over REST (generateContent), no libraries.
 * The model is auto-selected from GET /v1beta/models (newest Flash
 * supporting generateContent) unless the user overrode it in settings,
 * so the app does not depend on one hard-coded model name.
 * The API key travels only in the x-goog-api-key header to Google.
 */
final class GeminiClient {

    private static final String BASE =
            "https://generativelanguage.googleapis.com/v1beta";

    static final class GeminiException extends Exception {
        final int httpCode;
        /** Raw provider detail (status + message), for retry decisions. */
        final String detail;
        final long retryAfterSec;
        GeminiException(String message, int httpCode) {
            this(message, httpCode, "");
        }
        GeminiException(String message, int httpCode, String detail) {
            this(message, httpCode, detail, -1);
        }
        GeminiException(String message, int httpCode, String detail,
                        long retryAfterSec) {
            super(message);
            this.httpCode = httpCode;
            this.detail = detail == null ? "" : detail;
            this.retryAfterSec = retryAfterSec;
        }
    }

    // v10 immediate stop, same registry idea as OpenAiClient.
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

    /** Model ids go into the URL path: reject anything path-unsafe. */
    static boolean isValidModelId(String model) {
        return model != null && model.matches("[A-Za-z0-9._-]{1,80}");
    }

    private final String apiKey;

    GeminiClient(String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    // ------------------------------------------------------------------
    // Model discovery
    // ------------------------------------------------------------------

    /** Lists models and picks the fastest Flash; returns its id or null. */
    String discoverFastModel() throws GeminiException {
        cancelRequested = false;
        String body = http("GET", BASE + "/models?pageSize=200", null, 15000);
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root == null) return null;
        Object modelsObj = root.get("models");
        if (!(modelsObj instanceof List)) return null;
        List<String> names = new ArrayList<String>();
        List<List<String>> methods = new ArrayList<List<String>>();
        for (Object item : (List<?>) modelsObj) {
            if (!(item instanceof Map)) continue;
            @SuppressWarnings("unchecked")
            Map<String, Object> m = (Map<String, Object>) item;
            names.add(Json.str(m, "name"));
            List<String> supported = new ArrayList<String>();
            Object sm = m.get("supportedGenerationMethods");
            if (sm instanceof List) {
                for (Object s : (List<?>) sm) {
                    if (s instanceof String) supported.add((String) s);
                }
            }
            methods.add(supported);
        }
        return AgentProtocol.pickFastModel(names, methods);
    }

    /** Back-compat name (v3). */
    String discoverFlashModel() throws GeminiException {
        return discoverFastModel();
    }

    // ------------------------------------------------------------------
    // generateContent
    // ------------------------------------------------------------------

    /**
     * One agent step: system instruction + user text + optional JPEG
     * screenshot (base64). Returns the model's text reply.
     * Retries once on transient network/5xx failure.
     */
    String generate(String model, String systemInstruction, String userText,
                    String jpegBase64) throws GeminiException {
        return generate(model, systemInstruction, userText, jpegBase64,
                35000);
    }

    String generate(String model, String systemInstruction, String userText,
                    String jpegBase64, int readTimeoutMs)
            throws GeminiException {
        cancelRequested = false;
        if (!isValidModelId(model)) {
            throw new GeminiException(
                    "اسم نموذج Gemini غير صالح («" + model
                            + "»). صحّحه من الإعدادات أو اتركه فارغاً "
                            + "ليُختار تلقائياً.", 0);
        }
        StringBuilder parts = new StringBuilder();
        parts.append("{\"text\":").append(Json.quote(userText)).append('}');
        if (jpegBase64 != null && !jpegBase64.isEmpty()) {
            parts.append(",{\"inlineData\":{\"mimeType\":\"image/jpeg\",\"data\":")
                    .append(Json.quote(jpegBase64)).append("}}");
        }
        String url = BASE + "/models/" + model + ":generateContent";
        try {
            return extractText(httpWithRetry(url,
                    payload(systemInstruction, parts.toString(), true),
                    readTimeoutMs));
        } catch (GeminiException e) {
            // Some model families reject thinkingConfig. If that is the
            // complaint, retry once without it instead of failing the task.
            String detail = e.detail.toLowerCase();
            if (!cancelRequested && e.httpCode == 400
                    && (detail.contains("thinking")
                    || detail.contains("unknown field")
                    || detail.contains("unknown name"))) {
                return extractText(httpWithRetry(url,
                        payload(systemInstruction, parts.toString(), false),
                        readTimeoutMs));
            }
            throw e;
        }
    }

    private String payload(String systemInstruction, String parts,
                           boolean thinkingOff) {
        return payload(systemInstruction, parts, thinkingOff, 768, 0.1, true);
    }

    private String payload(String systemInstruction, String parts,
                           boolean thinkingOff, int maxTokens,
                           double temperature, boolean jsonMime) {
        // v4 speed: low temperature, small output cap, and internal
        // "thinking" disabled where supported — agent steps are routine
        // decisions and thinking tokens were a large share of latency.
        // v6 studio passes a larger cap and free-form text.
        return "{"
                + "\"systemInstruction\":{\"parts\":[{\"text\":"
                + Json.quote(systemInstruction) + "}]},"
                + "\"contents\":[{\"role\":\"user\",\"parts\":[" + parts + "]}],"
                + "\"generationConfig\":{"
                + (jsonMime
                        ? "\"responseMimeType\":\"application/json\"," : "")
                + "\"temperature\":" + temperature
                + ",\"maxOutputTokens\":" + maxTokens
                + (thinkingOff
                        ? ",\"thinkingConfig\":{\"thinkingBudget\":0}" : "")
                + "}}";
    }

    /** v6 studio: free-form text generation, larger output. */
    String generateText(String model, String systemInstruction,
                        String userText, int maxTokens)
            throws GeminiException {
        cancelRequested = false;
        if (!isValidModelId(model)) {
            throw new GeminiException(
                    "اسم نموذج Gemini غير صالح. صحّحه من الإعدادات.", 0);
        }
        String parts = "{\"text\":" + Json.quote(userText) + "}";
        String url = BASE + "/models/" + model + ":generateContent";
        try {
            return extractText(httpWithRetry(url,
                    payload(systemInstruction, parts, true, maxTokens, 0.4,
                            false)));
        } catch (GeminiException e) {
            String detail = e.detail.toLowerCase();
            if (e.httpCode == 400 && (detail.contains("thinking")
                    || detail.contains("unknown field")
                    || detail.contains("unknown name"))) {
                return extractText(httpWithRetry(url,
                        payload(systemInstruction, parts, false, maxTokens,
                                0.4, false)));
            }
            throw e;
        }
    }

    /** v6 studio streaming (SSE) so code appears as it is written. */
    String generateStream(String model, String systemInstruction,
                          String userText, int maxTokens,
                          OpenAiClient.ChunkListener listener)
            throws GeminiException {
        cancelRequested = false;
        if (!isValidModelId(model)) {
            throw new GeminiException(
                    "اسم نموذج Gemini غير صالح. صحّحه من الإعدادات.", 0);
        }
        long deadline = System.currentTimeMillis() + 240000;
        String parts = "{\"text\":" + Json.quote(userText) + "}";
        String url = BASE + "/models/" + model
                + ":streamGenerateContent?alt=sse";
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            ACTIVE.add(conn);
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(90000);
            conn.setRequestProperty("x-goog-api-key", apiKey);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "text/event-stream");
            conn.setDoOutput(true);
            OutputStream out = conn.getOutputStream();
            out.write(payload(systemInstruction, parts, true, maxTokens,
                    0.4, false).getBytes(StandardCharsets.UTF_8));
            out.close();
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String body = readAll(conn.getErrorStream());
                throw new GeminiException(arabicError(code, body), code,
                        errorDetail(body));
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                    conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder full = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (System.currentTimeMillis() > deadline) {
                    reader.close();
                    throw new GeminiException(
                            "طال بث Gemini أكثر من 4 دقائق ووقّفته.", 0);
                }
                if (cancelRequested
                        || (listener != null && listener.cancelled())) {
                    reader.close();
                    throw new GeminiException("أوقفت التوليد.", 0);
                }
                String chunk = parseStreamLine(line);
                if (chunk != null && !chunk.isEmpty()) {
                    full.append(chunk);
                    if (listener != null) listener.onChunk(chunk);
                }
            }
            reader.close();
            if (full.length() == 0) {
                throw new GeminiException("رد فاضي من النموذج. جرّب تاني.", 0);
            }
            return full.toString();
        } catch (GeminiException e) {
            throw e;
        } catch (Exception e) {
            throw new GeminiException(
                    "انقطع بث Gemini. تأكد من الإنترنت وجرّب تاني.", 0);
        } finally {
            if (conn != null) {
                ACTIVE.remove(conn);
                conn.disconnect();
            }
        }
    }

    /** One Gemini SSE line -> text chunk, or null. */
    static String parseStreamLine(String line) {
        if (line == null) return null;
        String l = line.trim();
        if (!l.startsWith("data:")) return null;
        String data = l.substring(5).trim();
        if (data.isEmpty()) return null;
        Map<String, Object> root = Json.parseFirstObject(data);
        if (root == null) return null;
        Object candidates = root.get("candidates");
        if (!(candidates instanceof List) || ((List<?>) candidates).isEmpty()) {
            return null;
        }
        Object first = ((List<?>) candidates).get(0);
        if (!(first instanceof Map)) return null;
        @SuppressWarnings("unchecked")
        Map<String, Object> cand = (Map<String, Object>) first;
        Object content = cand.get("content");
        if (!(content instanceof Map)) return null;
        @SuppressWarnings("unchecked")
        Map<String, Object> contentMap = (Map<String, Object>) content;
        Object parts = contentMap.get("parts");
        if (!(parts instanceof List)) return null;
        StringBuilder sb = new StringBuilder();
        for (Object partObj : (List<?>) parts) {
            if (partObj instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> part = (Map<String, Object>) partObj;
                if (Json.bool(part, "thought")) continue;
                sb.append(Json.str(part, "text"));
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private String httpWithRetry(String url, String payload)
            throws GeminiException {
        return httpWithRetry(url, payload, 35000);
    }

    private String httpWithRetry(String url, String payload,
                                 int readTimeoutMs) throws GeminiException {
        try {
            return http("POST", url, payload, readTimeoutMs);
        } catch (GeminiException e) {
            // One quick retry on transient failure — never after the
            // user pressed stop (v10: stop must stop the requests).
            if (!cancelRequested
                    && (e.httpCode == 0 || e.httpCode >= 500)) {
                sleepQuietly(400);
                if (cancelRequested) {
                    throw new GeminiException("أوقفت الطلب.", 0);
                }
                return http("POST", url, payload, readTimeoutMs);
            }
            throw e;
        }
    }

    private String extractText(String body) throws GeminiException {
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root == null) {
            throw new GeminiException("رد غير مفهوم من النموذج.", 0);
        }
        Object candidates = root.get("candidates");
        if (candidates instanceof List && !((List<?>) candidates).isEmpty()) {
            Object first = ((List<?>) candidates).get(0);
            if (first instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> cand = (Map<String, Object>) first;
                Object content = cand.get("content");
                if (content instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> contentMap = (Map<String, Object>) content;
                    Object parts = contentMap.get("parts");
                    if (parts instanceof List) {
                        StringBuilder sb = new StringBuilder();
                        for (Object p : (List<?>) parts) {
                            if (p instanceof Map) {
                                @SuppressWarnings("unchecked")
                                Map<String, Object> part = (Map<String, Object>) p;
                                // Skip internal "thought" parts if present.
                                if (Json.bool(part, "thought")) continue;
                                sb.append(Json.str(part, "text"));
                            }
                        }
                        if (sb.length() > 0) return sb.toString();
                    }
                }
                String finish = Json.str(cand, "finishReason");
                if (!finish.isEmpty() && !"STOP".equals(finish)) {
                    throw new GeminiException(
                            "النموذج وقف قبل ما يكمل (" + finish + "). جرّب تاني.", 0);
                }
            }
        }
        Object feedback = root.get("promptFeedback");
        if (feedback instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> fb = (Map<String, Object>) feedback;
            String reason = Json.str(fb, "blockReason");
            if (!reason.isEmpty()) {
                throw new GeminiException(
                        "النموذج رفض هالطلب (" + reason + ").", 0);
            }
        }
        throw new GeminiException("رد فاضي من النموذج. جرّب تاني.", 0);
    }

    // ------------------------------------------------------------------
    // HTTP plumbing with Arabic error mapping
    // ------------------------------------------------------------------

    private String http(String method, String url, String payload)
            throws GeminiException {
        return http(method, url, payload, 35000);
    }

    private String http(String method, String url, String payload,
                        int readTimeoutMs) throws GeminiException {
        if (cancelRequested) {
            throw new GeminiException("أوقفت الطلب.", 0);
        }
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            ACTIVE.add(conn);
            conn.setRequestMethod(method);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(readTimeoutMs);
            conn.setRequestProperty("x-goog-api-key", apiKey);
            conn.setRequestProperty("Content-Type", "application/json");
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
                String msg = arabicError(code, body);
                if (code == 429) {
                    String wait = ProviderRouter.waitText(retry);
                    if (!wait.isEmpty()) msg += " " + wait;
                }
                throw new GeminiException(msg, code, errorDetail(body),
                        retry);
            }
            return body;
        } catch (GeminiException e) {
            throw e;
        } catch (java.net.SocketTimeoutException e) {
            throw new GeminiException(
                    "Gemini تأخر بالرد وانتهت المهلة. جرّب تاني.", 0);
        } catch (Exception e) {
            if (cancelRequested) {
                throw new GeminiException("أوقفت الطلب.", 0);
            }
            throw new GeminiException(
                    "ما قدرت أوصل لخدمة الذكاء الاصطناعي. تأكد من الإنترنت "
                            + "وجرّب تاني.", 0);
        } finally {
            if (conn != null) {
                ACTIVE.remove(conn);
                conn.disconnect();
            }
        }
    }

    private String errorDetail(String body) {
        Map<String, Object> root = Json.parseFirstObject(body);
        if (root != null && root.get("error") instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> err = (Map<String, Object>) root.get("error");
            return Json.str(err, "status") + " " + Json.str(err, "message");
        }
        return body == null ? "" : body;
    }

    private String arabicError(int code, String body) {
        String detail = errorDetail(body);
        String low = detail.toLowerCase();
        if (code == 400 && (low.contains("api key") || low.contains("api_key"))) {
            return "مفتاح Gemini غير صحيح. انسخه من جديد من AI Studio والصقه "
                    + "في إعدادات التطبيق.";
        }
        if (code == 401 || code == 403) {
            return "المفتاح مرفوض من جوجل (صلاحية/تفعيل). تأكد إن المفتاح من "
                    + "AI Studio وفعّال، أو اعمل مفتاح جديد مجاني.";
        }
        if (code == 404) {
            return "النموذج المختار غير متاح لهالمفتاح. اضغط «اختبار الاتصال» "
                    + "في التطبيق ليختار نموذجاً متاحاً تلقائياً.";
        }
        if (code == 429) {
            return "وصلت حد الاستخدام المجاني مؤقتاً. استنى شوي وجرّب تاني، "
                    + "أو راجع حصتك في AI Studio.";
        }
        if (code >= 500) {
            return "خدمة جوجل عندها عطل مؤقت. جرّب بعد شوي.";
        }
        return "خطأ من خدمة الذكاء الاصطناعي (رمز " + code + ").";
    }

    private String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = reader.read(buf)) > 0) {
            sb.append(buf, 0, n);
            if (sb.length() > 2_000_000) break;
        }
        reader.close();
        return sb.toString();
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}

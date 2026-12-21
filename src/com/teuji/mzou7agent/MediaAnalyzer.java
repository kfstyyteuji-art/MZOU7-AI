package com.teuji.mzou7agent;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.ExifInterface;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * v15: analyse an image/video the user sends, and turn
 * «اعمل مثل اللي بالصورة/الفيديو» into a ready task for the
 * existing autonomy path (WorkStore queue + ExternalTools).
 *
 * Vision reality in this app (checked in ProviderRouter /
 * OpenAiClient / GeminiClient): every provider accepts exactly
 * ONE JPEG as base64 — OpenAI-compatible routes as an
 * image_url data URI, Gemini as inlineData. There is no
 * multi-image or native-video call anywhere, so:
 *  - image: downscale/compress to one JPEG, one vision call;
 *  - video: up to 6 frames via MediaMetadataRetriever stitched
 *    into ONE labelled contact-sheet JPEG (timestamps drawn on
 *    each cell), plus duration/dimensions, plus a transcript of
 *    the first {@link #MAX_AUDIO_SEC}s of audio through the
 *    existing VoiceEngine STT chain (Kilo omni → OVH whisper)
 *    when the provider mode allows free providers. The model
 *    is told honestly that it sees sampled frames, not the
 *    whole video, so motion between frames is inferred.
 *
 * Free vision chain (ranked lists already in ProviderRouter):
 * OVH qwen3-vl-30b-a3b → Kilo nvidia/nemotron-3.5-super-vl:free
 * → LLM7 gemma4:31b → more ranked Kilo/OVH vision models on
 * 404/5xx/empty only (never rotating to dodge a 429 — a
 * rate-limited provider is skipped for the rest of the call,
 * same rule as AgentEngine) → Gemini with the user's optional
 * key last in auto mode. Pollinations has no vision model in
 * the router, so it is never sent media. If every vision route
 * fails the result says so plainly; a transcript alone is
 * returned as partial, never dressed up as visual analysis.
 *
 * Privacy: same gates as ModelAi — Gemini mode needs the key,
 * free modes need the saved free-provider consent. Attaching
 * media is itself an explicit send action, so the screenshot
 * toggle (which governs agent screen captures) is not reused
 * here; the stage text names the provider receiving the file.
 *
 * Threading: {@link #analyze} blocks (network + decode); call
 * off the main thread, or use {@link #analyzeAsync}.
 * Pure helpers (classification, frame times, task building,
 * JSON parsing, WAV/resample) have no Android calls and are
 * unit-tested in test/V15MediaTest.java.
 */
final class MediaAnalyzer {

    private MediaAnalyzer() {}

    static final int KIND_NONE = 0;
    static final int KIND_IMAGE = 1;
    static final int KIND_VIDEO = 2;

    static final int REQ_ANALYZE = 0;
    static final int REQ_DO_LIKE = 1;
    static final int REQ_EDIT = 2;

    static final int MAX_FRAMES = 8;
    /** Matches VoiceEngine's proven STT size (45s WAV ≈ 1.44MB). */
    static final int MAX_AUDIO_SEC = 45;
    private static final int MAX_IMAGE_DIM = 896;
    private static final int MAX_IMAGE_BYTES = 450 * 1024;
    private static final int MAX_SHEET_BYTES = 900 * 1024;
    private static final int CELL_W = 512;
    private static final long MAX_IMAGE_FILE = 50L * 1024 * 1024;

    interface Listener {
        void onStage(String stageAr);
        boolean cancelled();
    }

    interface Callback {
        void onResult(Result result);
    }

    /** Structured vision reply (parsed tolerantly; raw kept). */
    static final class Parsed {
        String summary = "";
        String details = "";
        String visibleText = "";
        String style = "";
        String colors = "";
        /** ExternalTools CAT_* value, "general", or "" unknown. */
        String category = "";
        String suggestedTask = "";
        String limits = "";
        final List<String> steps = new ArrayList<String>();
        String raw = "";
        boolean structured = false;
    }

    static final class Result {
        boolean ok = false;          // visual analysis succeeded
        boolean partial = false;     // e.g. transcript only
        int kind = KIND_NONE;
        int requestType = REQ_ANALYZE;
        String userRequest = "";
        String displayName = "";
        String mime = "";
        long sizeBytes = -1;
        int width = 0;
        int height = 0;
        long durationMs = 0;
        int frameCount = 0;
        boolean hasAudio = false;
        String transcript = "";
        String transcriptProvider = "";
        Parsed parsed = new Parsed();
        String analysis = "";        // Arabic display text
        String providerLabel = "";
        String model = "";
        double seconds = 0;
        String error = "";
        /** Honest limits actually hit (frames sampled, audio cut…). */
        final List<String> notes = new ArrayList<String>();
        /** Ready for WorkStore.enqueue when requestType != ANALYZE. */
        String taskText = "";
        /** ExternalTools CAT_* or "" = general agent task. */
        String suggestedCategory = "";

        /** Chat-bubble text: analysis + meta + honest notes. */
        String summaryAr() {
            StringBuilder sb = new StringBuilder();
            if (kind == KIND_VIDEO) {
                sb.append("🎬 حلّلت الفيديو");
                if (durationMs > 0) {
                    sb.append(" (").append(formatDurationAr(durationMs))
                            .append(")");
                }
                if (width > 0 && height > 0) {
                    sb.append(" ").append(width).append("×").append(height);
                }
                if (frameCount > 0) {
                    sb.append(" — أخدت ").append(frameCount)
                            .append(" إطارات موزعة عليه");
                }
                sb.append(".\n");
            } else if (kind == KIND_IMAGE) {
                sb.append("🖼 حلّلت الصورة");
                if (width > 0 && height > 0) {
                    sb.append(" (").append(width).append("×")
                            .append(height).append(")");
                }
                sb.append(".\n");
            }
            if (!analysis.isEmpty()) sb.append(analysis).append("\n");
            if (!transcript.isEmpty()) {
                sb.append("\n🎙 تفريغ الصوت");
                if (!transcriptProvider.isEmpty()) {
                    sb.append(" (").append(transcriptProvider).append(")");
                }
                sb.append(":\n«").append(cap(transcript, 1200))
                        .append("»\n");
            }
            if (!ok && !error.isEmpty()) {
                sb.append("⚠️ ").append(error).append("\n");
            }
            for (String note : notes) {
                sb.append("• ").append(note).append("\n");
            }
            if (ok && seconds > 0) {
                sb.append("خلّصت التحليل بـ")
                        .append(Math.round(seconds))
                        .append(" ثانية.\n");
            }
            if (!taskText.isEmpty()) {
                sb.append("🗂 جهّزت مهمة التنفيذ من التحليل؛ "
                        + "ببدأها بالأداة المناسبة وبكمل بالطابور.");
            }
            return sb.toString().trim();
        }
    }

    /** Stop in-flight provider calls (UI stop button). */
    static void cancelActive() {
        OpenAiClient.cancelActive();
        GeminiClient.cancelActive();
    }

    // ------------------------------------------------------------------
    // Pure: request classification («اعمل مثل…» vs «شو هاي؟»)
    // ------------------------------------------------------------------

    private static boolean hasAny(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) return true;
        }
        return false;
    }

    /**
     * What the user wants done with the attached media.
     * Questions stay ANALYZE even when they mention «مثل»;
     * a creation verb (or «بدي نفس اللي…») plus a reference to
     * the attachment is DO_LIKE; editing the file itself is EDIT.
     */
    static int classifyRequest(String userText) {
        String t = CommandParser.normalize(userText);
        if (t.isEmpty()) return REQ_ANALYZE;
        // Explicit refusal of imitation is not a do-like order.
        if (hasAny(t, "لا تعمل مثل", "ما تعمل مثل", "مش مثل",
                "لا تقلد", "ما تقلد", "بس حلل", "بس اشرح",
                "بس اوصف", "فقط حلل")) {
            return REQ_ANALYZE;
        }
        boolean question = hasAny(t, "شو هاي", "شو هاد", "شو هذا",
                "ما هذا", "ما هذه", "ايش هاي", "ايش هاد", "شو فيها",
                "شو فيه", "شو مكتوب", "اقرأ", "اقرا", "اوصف",
                "اشرح", "حلل", "لخص", "what is", "describe",
                "explain", "read this");
        boolean editVerb = hasAny(t, "عدل على", "عدل الصوره",
                "عدل الفيديو", "غير الخلفيه", "شيل الخلفيه",
                "احذف الخلفيه", "حرر الفيديو", "قص الفيديو",
                "منتج هاد", "منتج هذا", "منتج الفيديو المرفق",
                "لون الصوره", "كبر الصوره", "صغر الصوره",
                "حسن جوده", "edit this", "remove background");
        if (editVerb && !hasAny(t, "مثل", "نفس اللي", "زي اللي")) {
            return REQ_EDIT;
        }
        boolean createVerb = hasAny(t, "اعمل", "اعملي", "سوي",
                "سويلي", "اصنع", "انشئ", "صمم", "برمج", "ابني",
                "منتج", "نفذ", "طبق", "قلد", "ارسم", "اكتب",
                "جهز", "طور", "ركب", "make", "create", "build",
                "design", "recreate", "copy");
        boolean reference = hasAny(t, "مثل", "نفس", "زي", "هيك",
                "هاد", "هاي", "هذا", "هذه", "اللي", "المرفق",
                "like this", "same as", "this style");
        boolean want = hasAny(t, "بدي", "عايز", "عاوز", "اريد",
                "ابي", "ابغى", "محتاج");
        if (createVerb && reference) return REQ_DO_LIKE;
        if (want && hasAny(t, "نفس اللي", "مثل اللي", "زي اللي",
                "نفس هاد", "نفس هاي", "مثل هاد", "مثل هاي")) {
            return REQ_DO_LIKE;
        }
        if (!question && (t.startsWith(CommandParser.normalize("نفس اللي"))
                || t.startsWith(CommandParser.normalize("مثل اللي"))
                || t.startsWith(CommandParser.normalize("زي اللي")))) {
            return REQ_DO_LIKE;
        }
        return REQ_ANALYZE;
    }

    /** Media kind from mime type, falling back to the file name. */
    static int kindForMime(String mime, String displayName) {
        String m = mime == null ? "" : mime.toLowerCase().trim();
        if (m.startsWith("image/")) return KIND_IMAGE;
        if (m.startsWith("video/")) return KIND_VIDEO;
        String name = displayName == null ? ""
                : displayName.toLowerCase();
        if (name.matches(".*\\.(jpg|jpeg|png|webp|gif|bmp|heic|heif)$")) {
            return KIND_IMAGE;
        }
        if (name.matches(".*\\.(mp4|mov|mkv|webm|avi|3gp|m4v)$")) {
            return KIND_VIDEO;
        }
        return KIND_NONE;
    }

    // ------------------------------------------------------------------
    // Pure: sizing / frame times / formatting
    // ------------------------------------------------------------------

    static int calculateInSampleSize(int w, int h, int maxDim) {
        int sample = 1;
        while (w / (sample * 2) >= maxDim || h / (sample * 2) >= maxDim) {
            sample *= 2;
            if (sample > 64) break;
        }
        return sample;
    }

    /** {w,h} scaled so the long side is at most maxDim (no upscale). */
    static int[] scaledDims(int w, int h, int maxDim) {
        if (w <= 0 || h <= 0) return new int[]{Math.max(1, w),
                Math.max(1, h)};
        int longest = Math.max(w, h);
        if (longest <= maxDim) return new int[]{w, h};
        double f = (double) maxDim / longest;
        return new int[]{Math.max(1, (int) Math.round(w * f)),
                Math.max(1, (int) Math.round(h * f))};
    }

    /**
     * Evenly spread frame times avoiding the exact first/last
     * instant (usually black/fade). Short clips get fewer frames.
     */
    static long[] frameTimesMs(long durationMs, int maxFrames) {
        if (durationMs <= 0 || maxFrames <= 0) return new long[]{0};
        int n = maxFrames;
        if (durationMs < 2000) n = Math.min(n, 3);
        else if (durationMs < 6000) n = Math.min(n, 5);
        else if (durationMs < 20000) n = Math.min(n, 6);
        long[] out = new long[n];
        for (int i = 0; i < n; i++) {
            double frac = n == 1 ? 0.5 : 0.05 + 0.90 * i / (n - 1);
            out[i] = Math.min(durationMs - 1,
                    Math.max(0, Math.round(durationMs * frac)));
        }
        return out;
    }

    static String formatTimestamp(long ms) {
        long sec = Math.max(0, ms) / 1000;
        long m = sec / 60;
        long s = sec % 60;
        return m + ":" + (s < 10 ? "0" : "") + s;
    }

    static String formatDurationAr(long ms) {
        long sec = Math.round(ms / 1000.0);
        if (sec < 60) return sec + " ثانية";
        long m = sec / 60;
        long s = sec % 60;
        return m + " دقيقة" + (s > 0 ? " و" + s + " ثانية" : "");
    }

    static String cap(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max).trim() + "…";
    }

    // ------------------------------------------------------------------
    // Pure: vision chain + prompts + reply parsing
    // ------------------------------------------------------------------

    /**
     * Ordered {provider, model} vision attempts for a mode.
     * Text-only attempts from ProviderRouter.attempts() are
     * deliberately excluded: sending media analysis to a text
     * model would be a fake. Gemini model "" = resolve by key.
     */
    static List<String[]> visionChain(String mode, boolean hasGeminiKey) {
        List<String[]> out = new ArrayList<String[]>();
        if (ProviderRouter.MODE_GEMINI.equals(mode)) {
            out.add(new String[]{ProviderRouter.GEMINI, ""});
            return out;
        }
        if (ProviderRouter.MODE_KILO.equals(mode)) {
            for (String m : ProviderRouter.KILO_VISION_MODELS) {
                out.add(new String[]{ProviderRouter.KILO, m});
            }
            return out;
        }
        if (ProviderRouter.MODE_OVH.equals(mode)) {
            for (String m : ProviderRouter.OVH_VISION_MODELS) {
                out.add(new String[]{ProviderRouter.OVH, m});
            }
            return out;
        }
        // Auto: interleave providers so one rate limit does not
        // end the call; LLM7 before the second Kilo route because
        // Kilo free vision was 503 at the v14 live check.
        // v16 live-checked order: OVH limit is per-model, so its
        // vision models are separate chances; Kilo vision was
        // 503 upstream, so it sits after OVH/LLM7.
        out.add(new String[]{ProviderRouter.OVH,
                ProviderRouter.OVH_VISION_MODELS[0]});
        out.add(new String[]{ProviderRouter.LLM7,
                ProviderRouter.LLM7_VISION_MODEL});
        out.add(new String[]{ProviderRouter.OVH,
                ProviderRouter.OVH_VISION_MODELS[1]});
        out.add(new String[]{ProviderRouter.OVH,
                ProviderRouter.OVH_VISION_MODELS[2]});
        out.add(new String[]{ProviderRouter.KILO,
                ProviderRouter.KILO_VISION_MODELS[0]});
        out.add(new String[]{ProviderRouter.OVH,
                "gemma-4-26b-a4b"});
        out.add(new String[]{ProviderRouter.OVH,
                "Mistral-Small-3.2-24B-Instruct-2506"});
        out.add(new String[]{ProviderRouter.OVH, "Qwen3.5-9B"});
        out.add(new String[]{ProviderRouter.KILO,
                ProviderRouter.KILO_VISION_MODELS[1]});
        out.add(new String[]{ProviderRouter.KILO,
                ProviderRouter.KILO_VISION_MODELS[2]});
        if (hasGeminiKey) {
            out.add(new String[]{ProviderRouter.GEMINI, ""});
        }
        return out;
    }

    private static final String VISION_SYSTEM =
            "أنت محلل وسائط لمستخدم عربي (عامية أردنية). حلّل الصورة "
            + "أو إطارات الفيديو المرفقة بصدق: اوصف فقط ما يظهر "
            + "فعلاً، ولا تخترع تفاصيل أو نصوصاً غير واضحة، واذكر "
            + "حدودك (إطارات متقطعة، جودة، أجزاء محجوبة). إذا ظهر "
            + "نص اقرأه حرفياً قدر الإمكان. لا تحدد هوية أشخاص "
            + "حقيقيين ولا تخمّن أسماءهم. ردّ بـJSON فقط دون أي "
            + "نص خارجه، بالمفاتيح: summary (ملخص عربي واضح)، "
            + "details (تفاصيل: عناصر/أشخاص/حركة/تسلسل/إعدادات)، "
            + "visibleText (النص الظاهر حرفياً أو فارغ)، style "
            + "(الأسلوب البصري/المونتاج/الإضاءة)، colors (الألوان "
            + "الغالبة)، category (واحدة من: video, image, design, "
            + "web_app, code, game, 3d, music, doc, slides, general "
            + "— نوع الشغل الأنسب لإعادة صنع مثل هاد)، "
            + "suggestedTask (مهمة تنفيذ عربية بصيغة أمر تصف كيف "
            + "يُصنع عمل جديد بأسلوب المرجع دون نسخ حرفي)، steps "
            + "(مصفوفة خطوات تنفيذ مرتبة)، limits (ما لم تستطع "
            + "رؤيته أو الجزم به).";

    static String imagePrompt(String userText, String metaAr) {
        StringBuilder sb = new StringBuilder();
        sb.append("المستخدم بعت صورة");
        if (metaAr != null && !metaAr.isEmpty()) {
            sb.append(" (").append(metaAr).append(")");
        }
        sb.append(" وطلب: «")
                .append(userText == null || userText.trim().isEmpty()
                        ? "حلّل الصورة واوصفها" : userText.trim())
                .append("».\nحلّل الصورة المرفقة وردّ بالـJSON المطلوب.");
        return sb.toString();
    }

    static String videoPrompt(String userText, String metaAr,
                              long[] frameTimes, String transcript) {
        StringBuilder sb = new StringBuilder();
        sb.append("المستخدم بعت فيديو");
        if (metaAr != null && !metaAr.isEmpty()) {
            sb.append(" (").append(metaAr).append(")");
        }
        sb.append(" وطلب: «")
                .append(userText == null || userText.trim().isEmpty()
                        ? "حلّل الفيديو واوصف شو فيه" : userText.trim())
                .append("».\nالصورة المرفقة شبكة إطارات مأخوذة من "
                        + "الفيديو بالترتيب من اليسار لليمين ومن فوق "
                        + "لتحت، وكل إطار مكتوب عليه توقيته");
        if (frameTimes != null && frameTimes.length > 0) {
            sb.append(" (");
            for (int i = 0; i < frameTimes.length; i++) {
                if (i > 0) sb.append("، ");
                sb.append(formatTimestamp(frameTimes[i]));
            }
            sb.append(")");
        }
        sb.append(". أنت ما شفت الفيديو كاملاً؛ استنتج الحركة "
                + "والتسلسل من الإطارات وصرّح بذلك في limits. "
                + "في details رتّب الأحداث زمنياً حسب توقيت "
                + "الإطارات: ماذا يحدث أولاً ثم ماذا يتغير، "
                + "ومن/ما يظهر (أشخاص دون تحديد هوياتهم، "
                + "أشياء، مكان)، وأي نص ظاهر، واربط تفريغ "
                + "الصوت إن وجد بما يظهر. لا تخترع أحداثاً "
                + "بين الإطارات.");
        if (transcript != null && !transcript.trim().isEmpty()) {
            sb.append("\nتفريغ صوت الفيديو (قد يكون جزئياً): «")
                    .append(cap(transcript, 3000)).append("»");
        }
        sb.append("\nحلّل وردّ بالـJSON المطلوب.");
        return sb.toString();
    }

    /** Tolerant parse: JSON object, fenced JSON, or plain text. */
    static Parsed parseAnalysis(String reply) {
        Parsed p = new Parsed();
        p.raw = reply == null ? "" : reply.trim();
        if (p.raw.isEmpty()) return p;
        Map<String, Object> m = Json.parseFirstObject(p.raw);
        if (m == null) {
            // Truncated JSON (Gemini's image path caps output at
            // 768 tokens): salvage the fields that did arrive
            // instead of showing raw JSON to the user.
            p.summary = extractJsonStringField(p.raw, "summary");
            p.details = extractJsonStringField(p.raw, "details");
            p.visibleText = extractJsonStringField(p.raw, "visibleText");
            p.style = extractJsonStringField(p.raw, "style");
            p.category = extractJsonStringField(p.raw, "category")
                    .toLowerCase();
            p.suggestedTask = extractJsonStringField(p.raw,
                    "suggestedTask");
            p.structured = !p.summary.isEmpty() || !p.details.isEmpty();
            if (!p.structured) p.summary = cap(p.raw, 4000);
            return p;
        }
        p.summary = Json.str(m, "summary").trim();
        p.details = Json.str(m, "details").trim();
        p.visibleText = Json.str(m, "visibleText").trim();
        if (p.visibleText.isEmpty()) {
            p.visibleText = Json.str(m, "visible_text").trim();
        }
        p.style = Json.str(m, "style").trim();
        p.colors = Json.str(m, "colors").trim();
        p.category = Json.str(m, "category").trim().toLowerCase();
        p.suggestedTask = Json.str(m, "suggestedTask").trim();
        if (p.suggestedTask.isEmpty()) {
            p.suggestedTask = Json.str(m, "suggested_task").trim();
        }
        p.limits = Json.str(m, "limits").trim();
        Object steps = m.get("steps");
        if (steps instanceof List) {
            for (Object s : (List<?>) steps) {
                if (s instanceof String
                        && !((String) s).trim().isEmpty()) {
                    p.steps.add(((String) s).trim());
                }
            }
        } else if (steps instanceof String
                && !((String) steps).trim().isEmpty()) {
            p.steps.add(((String) steps).trim());
        }
        p.structured = !p.summary.isEmpty() || !p.details.isEmpty();
        if (!p.structured) p.summary = cap(p.raw, 4000);
        return p;
    }

    /** Best-effort "key":"value" extraction from broken JSON. */
    static String extractJsonStringField(String raw, String key) {
        if (raw == null || key == null) return "";
        int at = raw.indexOf("\"" + key + "\"");
        if (at < 0) return "";
        int colon = raw.indexOf(':', at + key.length() + 2);
        if (colon < 0) return "";
        int start = raw.indexOf('"', colon);
        if (start < 0) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = start + 1; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < raw.length()) {
                char n = raw.charAt(++i);
                if (n == 'n') sb.append('\n');
                else if (n == 't') sb.append('\t');
                else if (n == 'r') sb.append('\r');
                else sb.append(n);
            } else if (c == '"') {
                break;
            } else {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    /** Arabic display text from a parsed analysis. */
    static String displayText(Parsed p) {
        if (p == null) return "";
        StringBuilder sb = new StringBuilder();
        if (!p.summary.isEmpty()) sb.append(p.summary).append("\n");
        if (!p.details.isEmpty()) sb.append(p.details).append("\n");
        if (!p.visibleText.isEmpty()) {
            sb.append("📝 النص الظاهر: «").append(cap(p.visibleText, 800))
                    .append("»\n");
        }
        if (!p.style.isEmpty()) {
            sb.append("🎨 الأسلوب: ").append(p.style).append("\n");
        }
        if (!p.colors.isEmpty()) {
            sb.append("الألوان: ").append(p.colors).append("\n");
        }
        if (!p.steps.isEmpty()) {
            sb.append("خطوات إعادة الصنع:\n");
            for (int i = 0; i < p.steps.size() && i < 10; i++) {
                sb.append(i + 1).append(". ").append(p.steps.get(i))
                        .append("\n");
            }
        }
        if (!p.limits.isEmpty()) {
            sb.append("حدود التحليل: ").append(p.limits).append("\n");
        }
        return sb.toString().trim();
    }

    // ------------------------------------------------------------------
    // Pure: «اعمل مثل…» → task for the autonomy path
    // ------------------------------------------------------------------

    /** Validates/maps a model category to an ExternalTools CAT_*. */
    static String normalizeCategory(String category) {
        if (category == null) return "";
        String c = category.trim().toLowerCase();
        if (c.equals(ExternalTools.CAT_VIDEO)
                || c.equals(ExternalTools.CAT_IMAGE)
                || c.equals(ExternalTools.CAT_DESIGN)
                || c.equals(ExternalTools.CAT_WEB_APP)
                || c.equals(ExternalTools.CAT_CODE)
                || c.equals(ExternalTools.CAT_GAME)
                || c.equals(ExternalTools.CAT_3D)
                || c.equals(ExternalTools.CAT_MUSIC)
                || c.equals(ExternalTools.CAT_DOC)
                || c.equals(ExternalTools.CAT_SLIDES)) {
            return c;
        }
        if (c.equals("website") || c.equals("web") || c.equals("app")
                || c.equals("webapp") || c.equals("ui")) {
            return ExternalTools.CAT_WEB_APP;
        }
        if (c.equals("photo") || c.equals("picture")
                || c.equals("drawing") || c.equals("art")) {
            return ExternalTools.CAT_IMAGE;
        }
        if (c.equals("logo") || c.equals("poster")
                || c.equals("branding")) {
            return ExternalTools.CAT_DESIGN;
        }
        if (c.equals("song") || c.equals("audio")) {
            return ExternalTools.CAT_MUSIC;
        }
        if (c.equals("presentation")) return ExternalTools.CAT_SLIDES;
        if (c.equals("document") || c.equals("text")) {
            return ExternalTools.CAT_DOC;
        }
        if (c.equals("character") || c.equals("model")) {
            return ExternalTools.CAT_3D;
        }
        if (c.equals("general") || c.equals("other")) return "general";
        return "";
    }

    /**
     * Category for the replication job. The user's own explicit
     * type wins («اعمل لعبة مثل اللي بالفيديو» → game), but
     * reference words are stripped first so «صمم مثل اللي
     * بالفيديو» is not misread as a video-edit job by the
     * keyword classifier. Then the model's category, then the
     * media kind. Returns "" for a general (non-creation) task,
     * which the caller should dispatch as a normal agent task
     * instead of enqueueing a creation job.
     *
     * IMPORTANT for integration: enqueue with THIS category
     * (WorkStore.enqueue(ctx, taskText, suggestedCategory)).
     * Re-deriving it from the long task text with
     * ExternalTools.jobCategory() is unreliable — the analysis
     * body mentions other media words and hijacks the keyword
     * classifier (e.g. any «فيديو» + creation verb → video).
     */
    static String categoryFor(String userRequest, String analysisCategory,
                              int kind, int requestType) {
        if (requestType == REQ_EDIT) {
            String t = CommandParser.normalize(userRequest);
            if (hasAny(t, "شعار", "بوستر", "تصميم", "غلاف")) {
                return ExternalTools.CAT_DESIGN;
            }
            return kind == KIND_VIDEO ? ExternalTools.CAT_VIDEO
                    : ExternalTools.CAT_IMAGE;
        }
        String cleaned = stripReferenceWords(userRequest);
        String userCat = ExternalTools.creationCategory(cleaned);
        if (userCat != null) return userCat;
        String modelCat = normalizeCategory(analysisCategory);
        if ("general".equals(modelCat)) return "";
        if (!modelCat.isEmpty()) return modelCat;
        if (kind == KIND_VIDEO) return ExternalTools.CAT_VIDEO;
        if (kind == KIND_IMAGE) return ExternalTools.CAT_IMAGE;
        return "";
    }

    /** Removes «مثل اللي بالصورة/هاد…» so type words stand alone. */
    static String stripReferenceWords(String userRequest) {
        String t = " " + CommandParser.normalize(userRequest) + " ";
        String[] drop = {"مثل", "نفس", "زي", "هيك", "اللي", "بالصوره",
                "بالفيديو", "الصوره", "الفيديو", "هاد", "هاي", "هذا",
                "هذه", "المرفق", "المرفقه", "المرجع", "like", "this",
                "same", "as"};
        for (String d : drop) {
            t = t.replace(" " + CommandParser.normalize(d) + " ", " ");
        }
        return t.replaceAll("\\s+", " ").trim();
    }

    private static String headlineFor(String category, int kind,
                                      int requestType, Parsed p) {
        if (requestType == REQ_EDIT) {
            return kind == KIND_VIDEO
                    ? "حرّر ومنتج الفيديو المرفق نفسه حسب طلبي"
                    : "عدّل الصورة المرفقة نفسها حسب طلبي";
        }
        if (ExternalTools.CAT_VIDEO.equals(category)) {
            return "منتج فيديو جديد بأسلوب المرجع اللي بعته";
        }
        if (ExternalTools.CAT_IMAGE.equals(category)) {
            return "صمم صورة جديدة بأسلوب المرجع اللي بعته";
        }
        if (ExternalTools.CAT_DESIGN.equals(category)) {
            return "صمم تصميماً جديداً بأسلوب المرجع اللي بعته";
        }
        if (ExternalTools.CAT_WEB_APP.equals(category)) {
            return "ابني موقعاً مثل المرجع اللي بعته";
        }
        if (ExternalTools.CAT_CODE.equals(category)) {
            return "برمج كوداً مثل المرجع اللي بعته";
        }
        if (ExternalTools.CAT_GAME.equals(category)) {
            return "اعملي لعبة مثل المرجع اللي بعته";
        }
        if (ExternalTools.CAT_3D.equals(category)) {
            return "اعمل مجسماً ثلاثي الأبعاد مثل المرجع اللي بعته";
        }
        if (ExternalTools.CAT_MUSIC.equals(category)) {
            return "اعمل أغنية جديدة بأسلوب المرجع اللي بعته";
        }
        if (ExternalTools.CAT_DOC.equals(category)) {
            return "اكتب مستنداً مثل المرجع اللي بعته";
        }
        if (ExternalTools.CAT_SLIDES.equals(category)) {
            return "اعمل عرضاً تقديمياً مثل المرجع اللي بعته";
        }
        if (p != null && !p.suggestedTask.isEmpty()) {
            return cap(p.suggestedTask, 300);
        }
        return "نفّذ مثل المرجع اللي بعته";
    }

    /**
     * Builds the execution task/prompt from the analysis + the
     * user's request. Self-contained on purpose: the external
     * tool/agent that receives it never sees the original file,
     * so the reference description, style, visible text, steps
     * and transcript excerpt all travel inside the task. For
     * EDIT the task says plainly that the user must pick the
     * same file inside the tool (this app cannot inject a file
     * into another app).
     */
    static String buildTaskText(String userRequest, Parsed p, int kind,
                                int requestType, String transcript,
                                String category) {
        StringBuilder sb = new StringBuilder();
        sb.append(headlineFor(category, kind, requestType, p))
                .append(".\n");
        if (userRequest != null && !userRequest.trim().isEmpty()) {
            sb.append("طلبي الأصلي: «").append(cap(userRequest, 500))
                    .append("»\n");
        }
        if (p != null) {
            if (!p.summary.isEmpty()) {
                sb.append("وصف المرجع: ").append(cap(p.summary, 1200))
                        .append("\n");
            }
            if (!p.details.isEmpty()) {
                sb.append("تفاصيل المرجع: ").append(cap(p.details, 1600))
                        .append("\n");
            }
            if (!p.visibleText.isEmpty()) {
                sb.append("النص الظاهر بالمرجع: «")
                        .append(cap(p.visibleText, 600)).append("»\n");
            }
            if (!p.style.isEmpty()) {
                sb.append("الأسلوب: ").append(cap(p.style, 500))
                        .append("\n");
            }
            if (!p.colors.isEmpty()) {
                sb.append("الألوان: ").append(cap(p.colors, 300))
                        .append("\n");
            }
            if (!p.suggestedTask.isEmpty()
                    && requestType != REQ_EDIT) {
                sb.append("وصف التنفيذ المقترح: ")
                        .append(cap(p.suggestedTask, 800)).append("\n");
            }
            if (!p.steps.isEmpty()) {
                sb.append("خطوات التنفيذ:\n");
                for (int i = 0; i < p.steps.size() && i < 10; i++) {
                    sb.append(i + 1).append(". ")
                            .append(cap(p.steps.get(i), 300)).append("\n");
                }
            }
        }
        if (transcript != null && !transcript.trim().isEmpty()) {
            sb.append("تفريغ صوت المرجع (مقتطف): «")
                    .append(cap(transcript, 1000)).append("»\n");
        }
        if (requestType == REQ_EDIT) {
            sb.append("ملاحظة مهمة: الملف الأصلي عندي على الهاتف "
                    + "وما بيوصلك تلقائياً؛ اطلب مني أختار نفس "
                    + (kind == KIND_VIDEO ? "الفيديو" : "الصورة")
                    + " داخل الأداة قبل ما تبدأ التعديل، ولا تدّعِ "
                    + "أنك فتحته قبل ما أختاره فعلياً.\n");
        } else {
            sb.append("اعمل عملاً جديداً بأسلوب المرجع لا نسخاً "
                    + "حرفياً: لا تنسخ علامات تجارية أو نصوصاً "
                    + "محمية أو وجوه أشخاص حقيقيين، وغيّر العناصر "
                    + "بما يناسب طلبي. اشتغل من الوصف هاد لأن "
                    + "الملف الأصلي مش عندك.\n");
        }
        sb.append("كمّل الشغل للآخر بالأداة المناسبة، وإذا وقفت "
                + "عند تسجيل دخول أو دفع أو نشر وقّف واسألني.");
        return cap(sb.toString(), 4500);
    }

    // ------------------------------------------------------------------
    // Pure: audio resample + WAV (for the VoiceEngine STT chain)
    // ------------------------------------------------------------------

    /** Linear-interpolation resample of mono PCM16 samples. */
    static short[] resampleMono(short[] in, int fromRate, int toRate) {
        if (in == null || in.length == 0 || fromRate <= 0
                || toRate <= 0) {
            return new short[0];
        }
        if (fromRate == toRate) return in.clone();
        int outLen = (int) Math.max(1,
                (long) in.length * toRate / fromRate);
        short[] out = new short[outLen];
        double step = (double) fromRate / toRate;
        for (int i = 0; i < outLen; i++) {
            double pos = i * step;
            int idx = (int) pos;
            double frac = pos - idx;
            int a = in[Math.min(idx, in.length - 1)];
            int b = in[Math.min(idx + 1, in.length - 1)];
            out[i] = (short) Math.round(a + (b - a) * frac);
        }
        return out;
    }

    /** 16kHz mono PCM16 WAV bytes, the shape VoiceEngine sends. */
    static byte[] wavBytes(short[] samples16k) {
        int dataLen = samples16k == null ? 0 : samples16k.length * 2;
        ByteBuffer buf = ByteBuffer.allocate(44 + dataLen)
                .order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.putInt(36 + dataLen);
        buf.put("WAVE".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.put("fmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.putInt(16);          // PCM fmt chunk
        buf.putShort((short) 1); // PCM
        buf.putShort((short) 1); // mono
        buf.putInt(16000);
        buf.putInt(16000 * 2);   // byte rate
        buf.putShort((short) 2); // block align
        buf.putShort((short) 16);// bits
        buf.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.putInt(dataLen);
        if (samples16k != null) {
            for (short s : samples16k) buf.putShort(s);
        }
        return buf.array();
    }

    // ------------------------------------------------------------------
    // Android: entry points
    // ------------------------------------------------------------------

    private static final class Prepared {
        String jpegBase64 = "";
        String metaAr = "";
        long[] frameTimes = new long[0];
    }

    /** Async wrapper: stages + result delivered on the main thread. */
    static void analyzeAsync(final Context context, final Uri uri,
                             final String userText,
                             final Listener listener,
                             final Callback callback) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override public void run() {
                Listener marshalled = new Listener() {
                    @Override public void onStage(final String stage) {
                        if (listener == null) return;
                        main.post(new Runnable() {
                            @Override public void run() {
                                listener.onStage(stage);
                            }
                        });
                    }
                    @Override public boolean cancelled() {
                        return listener != null && listener.cancelled();
                    }
                };
                final Result result = analyze(context, uri, userText,
                        marshalled);
                if (callback != null) {
                    main.post(new Runnable() {
                        @Override public void run() {
                            callback.onResult(result);
                        }
                    });
                }
            }
        }, "mzou7-media").start();
    }

    /**
     * Blocking analysis. Never throws: every failure lands in
     * Result.error / Result.notes in Arabic, with partial data
     * (metadata, transcript) preserved when it exists.
     */
    static Result analyze(Context context, Uri uri, String userText,
                          Listener listener) {
        long started = System.currentTimeMillis();
        Result r = new Result();
        r.userRequest = userText == null ? "" : userText.trim();
        r.requestType = classifyRequest(r.userRequest);
        if (context == null || uri == null) {
            r.error = "ما وصلني ملف أفحصه.";
            return r;
        }
        Context ctx = context.getApplicationContext();
        queryMeta(ctx, uri, r);
        r.kind = kindForMime(r.mime, r.displayName);
        if (r.kind == KIND_NONE) {
            r.error = "هاد النوع مش صورة ولا فيديو"
                    + (r.mime.isEmpty() ? "" : " (" + r.mime + ")")
                    + "، فما بقدر أحلله بصرياً. ابعت صورة أو فيديو.";
            return r;
        }

        // Same provider gates as ModelAi (key / free consent).
        String mode = SecureKeyStore.providerMode(ctx);
        String apiKey = SecureKeyStore.loadKey(ctx);
        boolean hasKey = apiKey != null && !apiKey.isEmpty();
        if (ProviderRouter.MODE_GEMINI.equals(mode) && !hasKey) {
            r.error = SecureKeyStore.keyUnreadable(ctx)
                    ? "مفتاح Gemini المحفوظ ما عاد ينفك تشفيره على "
                            + "هالهاتف. أعد إدخاله من الشاشة الرئيسية، "
                            + "أو بدّل الوضع إلى «مجاني تلقائي»."
                    : "اخترت وضع Gemini بمفتاحك ولسا ما في مفتاح "
                            + "محفوظ. بدّل الوضع إلى «مجاني تلقائي» "
                            + "وبيحلّل الصور والفيديو بدون مفتاح.";
            return r;
        }
        if (ProviderRouter.usesFreeProvider(mode)
                && !SecureKeyStore.freeConsentGiven(ctx)) {
            r.error = "لسا ما وافقت على استخدام المزودين المجانيين "
                    + "(الصورة/إطارات الفيديو بتروح إلهم للتحليل، "
                    + "ومساراتهم المجانية قد تُسجَّل وتُستخدم "
                    + "للتدريب). فعّل «المجاني» من الشاشة الرئيسية "
                    + "ووافق، أو اختر Gemini بمفتاحك.";
            return r;
        }
        if (cancelled(listener)) {
            r.error = "أوقفت التحليل.";
            return r;
        }

        Prepared prep;
        String prompt;
        try {
            if (r.kind == KIND_IMAGE) {
                stage(listener, "🖼 بجهّز الصورة (تصغير وضغط)…");
                prep = prepareImage(ctx, uri, r);
                prompt = imagePrompt(r.userRequest, prep.metaAr);
            } else {
                stage(listener, "🎬 بفحص الفيديو وبستخرج إطاراته…");
                prep = prepareVideo(ctx, uri, r, listener, mode);
                prompt = videoPrompt(r.userRequest, prep.metaAr,
                        prep.frameTimes, r.transcript);
            }
        } catch (Exception e) {
            r.error = e.getMessage() == null || e.getMessage().isEmpty()
                    ? "ما قدرت أقرأ الملف على هالهاتف." : e.getMessage();
            r.seconds = (System.currentTimeMillis() - started) / 1000.0;
            return r;
        }
        if (cancelled(listener)) {
            r.error = "أوقفت التحليل.";
            return r;
        }

        callVisionChain(ctx, r, prep.jpegBase64, prompt, mode, apiKey,
                hasKey, listener);
        r.seconds = (System.currentTimeMillis() - started) / 1000.0;

        if (r.ok) {
            r.analysis = displayText(r.parsed);
            r.suggestedCategory = categoryFor(r.userRequest,
                    r.parsed.category, r.kind, r.requestType);
            if (r.requestType != REQ_ANALYZE) {
                r.taskText = buildTaskText(r.userRequest, r.parsed,
                        r.kind, r.requestType, r.transcript,
                        r.suggestedCategory);
            }
        } else if (!r.transcript.isEmpty()) {
            // Honest partial: audio understood, picture not.
            r.partial = true;
            r.analysis = "ما قدرت أحلّل الصورة/الإطارات بصرياً هالمرة، "
                    + "بس فرّغت الصوت تحت.";
            r.suggestedCategory = categoryFor(r.userRequest, "",
                    r.kind, r.requestType);
            if (r.requestType != REQ_ANALYZE) {
                r.taskText = buildTaskText(r.userRequest, r.parsed,
                        r.kind, r.requestType, r.transcript,
                        r.suggestedCategory);
                r.notes.add("مهمة التنفيذ مبنية على تفريغ الصوت "
                        + "فقط لأن التحليل البصري فشل.");
            }
        }
        return r;
    }

    private static boolean cancelled(Listener listener) {
        return listener != null && listener.cancelled();
    }

    private static void stage(Listener listener, String text) {
        if (listener != null) listener.onStage(text);
    }

    private static void queryMeta(Context ctx, Uri uri, Result r) {
        try {
            r.mime = ctx.getContentResolver().getType(uri);
            if (r.mime == null) r.mime = "";
        } catch (Exception ignored) {
            r.mime = "";
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(uri, null, null, null,
                    null);
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0 && !c.isNull(ni)) r.displayName = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) r.sizeBytes = c.getLong(si);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        if (r.displayName == null) r.displayName = "";
    }

    // ------------------------------------------------------------------
    // Android: image preparation (sample, EXIF-rotate, compress)
    // ------------------------------------------------------------------

    private static Prepared prepareImage(Context ctx, Uri uri, Result r)
            throws Exception {
        if (r.sizeBytes > MAX_IMAGE_FILE) {
            throw new Exception("الصورة أكبر من 50MB، ما بقدر أجهّزها "
                    + "للتحليل على الهاتف. صغّرها أو ابعت نسخة أخف.");
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("ما قدرت أفتح الصورة.");
        BitmapFactory.decodeStream(in, null, bounds);
        in.close();
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new Exception("ما قدرت أقرأ الصورة (صيغة غير مدعومة "
                    + "على هالهاتف أو ملف تالف). جرّب JPG/PNG.");
        }
        r.width = bounds.outWidth;
        r.height = bounds.outHeight;
        if ("image/gif".equals(r.mime)
                || r.displayName.toLowerCase().endsWith(".gif")) {
            r.notes.add("الصورة المتحركة (GIF) حلّلت أول إطار منها فقط.");
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth,
                bounds.outHeight, MAX_IMAGE_DIM);
        in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("ما قدرت أفتح الصورة.");
        Bitmap bitmap = BitmapFactory.decodeStream(in, null, opts);
        in.close();
        if (bitmap == null) {
            throw new Exception("فكّ ترميز الصورة فشل على هالهاتف "
                    + "(يمكن HEIC غير مدعومة هون). حوّلها JPG وابعثها.");
        }
        bitmap = applyExifRotation(ctx, uri, bitmap);
        if (bitmap.hasAlpha()) {
            Bitmap flat = Bitmap.createBitmap(bitmap.getWidth(),
                    bitmap.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(flat);
            canvas.drawColor(Color.WHITE);
            canvas.drawBitmap(bitmap, 0, 0, null);
            bitmap.recycle();
            bitmap = flat;
        }
        int[] dims = scaledDims(bitmap.getWidth(), bitmap.getHeight(),
                MAX_IMAGE_DIM);
        if (dims[0] != bitmap.getWidth() || dims[1] != bitmap.getHeight()) {
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, dims[0],
                    dims[1], true);
            bitmap.recycle();
            bitmap = scaled;
        }
        Prepared prep = new Prepared();
        prep.jpegBase64 = encodeJpegBase64(bitmap, MAX_IMAGE_BYTES);
        bitmap.recycle();
        prep.metaAr = r.width + "×" + r.height
                + (r.displayName.isEmpty() ? "" : "، " + r.displayName);
        return prep;
    }

    private static Bitmap applyExifRotation(Context ctx, Uri uri,
                                            Bitmap bitmap) {
        InputStream in = null;
        try {
            in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) return bitmap;
            ExifInterface exif = new ExifInterface(in);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90:
                    matrix.postRotate(90); break;
                case ExifInterface.ORIENTATION_ROTATE_180:
                    matrix.postRotate(180); break;
                case ExifInterface.ORIENTATION_ROTATE_270:
                    matrix.postRotate(270); break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                    matrix.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                    matrix.postScale(1, -1); break;
                default:
                    return bitmap;
            }
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0,
                    bitmap.getWidth(), bitmap.getHeight(), matrix, true);
            if (rotated != bitmap) bitmap.recycle();
            return rotated;
        } catch (Exception ignored) {
            return bitmap;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) {}
            }
        }
    }

    /** JPEG base64 under a byte budget: quality first, then size. */
    private static String encodeJpegBase64(Bitmap bitmap, int maxBytes) {
        Bitmap current = bitmap;
        boolean ownCurrent = false;
        int[] qualities = {82, 72, 62, 52, 42};
        try {
            for (int shrink = 0; shrink < 3; shrink++) {
                for (int q : qualities) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    current.compress(Bitmap.CompressFormat.JPEG, q, out);
                    if (out.size() <= maxBytes || q == qualities[
                            qualities.length - 1]) {
                        if (out.size() <= maxBytes || shrink == 2) {
                            return Base64.encodeToString(
                                    out.toByteArray(), Base64.NO_WRAP);
                        }
                    }
                }
                int w = Math.max(64, current.getWidth() * 3 / 4);
                int h = Math.max(64, current.getHeight() * 3 / 4);
                Bitmap smaller = Bitmap.createScaledBitmap(current, w, h,
                        true);
                if (ownCurrent) current.recycle();
                current = smaller;
                ownCurrent = true;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            current.compress(Bitmap.CompressFormat.JPEG, 42, out);
            return Base64.encodeToString(out.toByteArray(),
                    Base64.NO_WRAP);
        } finally {
            if (ownCurrent) current.recycle();
        }
    }

    // ------------------------------------------------------------------
    // Android: video preparation (frames → contact sheet, audio → STT)
    // ------------------------------------------------------------------

    private static Prepared prepareVideo(Context ctx, Uri uri, Result r,
                                         Listener listener, String mode)
            throws Exception {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        List<Bitmap> frames = new ArrayList<Bitmap>();
        List<Long> times = new ArrayList<Long>();
        try {
            retriever.setDataSource(ctx, uri);
            r.durationMs = parseLong(retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION));
            r.width = (int) parseLong(retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            r.height = (int) parseLong(retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            int rotation = (int) parseLong(retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            String hasAudio = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
            r.hasAudio = "yes".equals(hasAudio);
            if (r.width <= 0 || r.height <= 0) {
                // Some containers omit dimensions; a frame will tell.
                r.notes.add("أبعاد الفيديو مش مكتوبة ببياناته؛ "
                        + "اعتمدت على الإطارات المستخرجة.");
            }
            long[] wanted = frameTimesMs(r.durationMs, MAX_FRAMES);
            for (long t : wanted) {
                if (cancelled(listener)) {
                    throw new Exception("أوقفت التحليل.");
                }
                Bitmap frame = frameAt(retriever, t);
                if (frame == null && r.durationMs > 1000) {
                    frame = frameAt(retriever,
                            Math.min(r.durationMs - 1, t + 500));
                }
                if (frame == null && t > 500) {
                    frame = frameAt(retriever, t - 500);
                }
                if (frame != null) {
                    frames.add(maybeRotateFrame(frame, rotation, r));
                    times.add(t);
                }
            }
        } catch (Exception e) {
            for (Bitmap f : frames) f.recycle();
            if ("أوقفت التحليل.".equals(e.getMessage())) throw e;
            throw new Exception("ما قدرت أقرأ الفيديو على هالهاتف "
                    + "(صيغة/ترميز غير مدعوم أو ملف تالف). "
                    + "جرّب MP4 عادي.");
        } finally {
            try { retriever.release(); } catch (Exception ignored) {}
        }
        if (frames.isEmpty()) {
            throw new Exception("ما قدرت أستخرج أي إطار من الفيديو، "
                    + "فما في شي أحلله بصرياً.");
        }
        r.frameCount = frames.size();
        if (r.width <= 0) r.width = frames.get(0).getWidth();
        if (r.height <= 0) r.height = frames.get(0).getHeight();
        if (r.durationMs > 0) {
            r.notes.add("التحليل البصري من " + frames.size()
                    + " إطارات موزعة على الفيديو، مش مشاهدة كاملة؛ "
                    + "الحركة السريعة بين الإطارات ممكن تفوتني.");
        } else {
            r.notes.add("مدة الفيديو مش معروفة من بياناته؛ أخدت "
                    + "إطاراً واحداً من بدايته.");
        }

        long[] frameTimes = new long[times.size()];
        for (int i = 0; i < times.size(); i++) frameTimes[i] = times.get(i);
        Bitmap sheet = contactSheet(frames, frameTimes);
        for (Bitmap f : frames) f.recycle();
        Prepared prep = new Prepared();
        prep.frameTimes = frameTimes;
        prep.jpegBase64 = encodeJpegBase64(sheet, MAX_SHEET_BYTES);
        sheet.recycle();
        prep.metaAr = (r.durationMs > 0
                ? "المدة " + formatDurationAr(r.durationMs) + "، " : "")
                + r.width + "×" + r.height
                + (r.displayName.isEmpty() ? "" : "، " + r.displayName);

        // Audio transcript through the existing STT chain.
        if (cancelled(listener)) return prep;
        if (ProviderRouter.MODE_GEMINI.equals(mode)) {
            if (r.hasAudio) {
                r.notes.add("ما فرّغت صوت الفيديو لأن وضعك Gemini "
                        + "بمفتاحك والتفريغ الموجود بيشتغل بمزودين "
                        + "مجانيين؛ بدّل للمجاني التلقائي إذا بدك "
                        + "تفريغاً.");
            }
            return prep;
        }
        stage(listener, "🎙 بستخرج صوت الفيديو وبفرّغه…");
        StringBuilder audioNote = new StringBuilder();
        byte[] wav = extractAudioWav(ctx, uri, r, audioNote);
        if (wav == null) {
            if (audioNote.length() > 0) r.notes.add(audioNote.toString());
            return prep;
        }
        if (r.durationMs > MAX_AUDIO_SEC * 1000L) {
            r.notes.add("فرّغت أول " + MAX_AUDIO_SEC
                    + " ثانية من الصوت فقط (حد التفريغ المجاني).");
        }
        transcribe(ctx, wav, r, mode, listener);
        return prep;
    }

    private static long parseLong(String s) {
        if (s == null) return 0;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Bitmap frameAt(MediaMetadataRetriever retriever,
                                  long timeMs) {
        try {
            Bitmap f = retriever.getFrameAtTime(timeMs * 1000,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (f != null) return f;
            return retriever.getFrameAtTime(timeMs * 1000,
                    MediaMetadataRetriever.OPTION_CLOSEST);
        } catch (Exception e) {
            return null;
        }
    }

    /** Rotates only when the frame clearly came out sideways. */
    private static Bitmap maybeRotateFrame(Bitmap frame, int rotation,
                                           Result r) {
        if (rotation != 90 && rotation != 270) return frame;
        boolean frameLandscape = frame.getWidth() > frame.getHeight();
        boolean metaLandscape = r.width > r.height;
        if (r.width <= 0 || frameLandscape == metaLandscape) return frame;
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        try {
            Bitmap rotated = Bitmap.createBitmap(frame, 0, 0,
                    frame.getWidth(), frame.getHeight(), matrix, true);
            if (rotated != frame) frame.recycle();
            return rotated;
        } catch (Exception e) {
            return frame;
        }
    }

    /** Grid of frames with drawn timestamps; one JPEG for vision. */
    private static Bitmap contactSheet(List<Bitmap> frames, long[] times) {
        int n = frames.size();
        int cols = n == 1 ? 1 : (n <= 4 ? 2 : (n <= 6 ? 3 : 4));
        int rows = (n + cols - 1) / cols;
        int cellW = n == 1 ? 896 : CELL_W;
        Bitmap first = frames.get(0);
        int cellH = cellW * Math.max(1, first.getHeight())
                / Math.max(1, first.getWidth());
        cellH = Math.max(180, Math.min(640, cellH));
        Bitmap sheet = Bitmap.createBitmap(cols * cellW, rows * cellH,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(Color.BLACK);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        Paint labelBg = new Paint();
        labelBg.setColor(Color.argb(170, 0, 0, 0));
        Paint labelText = new Paint(Paint.ANTI_ALIAS_FLAG);
        labelText.setColor(Color.WHITE);
        labelText.setTextSize(30f);
        labelText.setFakeBoldText(true);
        for (int i = 0; i < n; i++) {
            Bitmap f = frames.get(i);
            int cx = (i % cols) * cellW;
            int cy = (i / cols) * cellH;
            // Fit inside the cell, letterboxed, never stretched.
            double scale = Math.min((double) cellW / f.getWidth(),
                    (double) cellH / f.getHeight());
            int dw = Math.max(1, (int) Math.round(f.getWidth() * scale));
            int dh = Math.max(1, (int) Math.round(f.getHeight() * scale));
            int dx = cx + (cellW - dw) / 2;
            int dy = cy + (cellH - dh) / 2;
            canvas.drawBitmap(f, null,
                    new Rect(dx, dy, dx + dw, dy + dh), paint);
            String label = formatTimestamp(times[i]);
            float tw = labelText.measureText(label);
            canvas.drawRect(cx + 6, cy + 6, cx + 18 + tw, cy + 48,
                    labelBg);
            canvas.drawText(label, cx + 12, cy + 38, labelText);
        }
        return sheet;
    }

    /**
     * Decodes the first {@link #MAX_AUDIO_SEC}s of the audio track
     * to 16kHz mono WAV with MediaExtractor+MediaCodec (no
     * libraries). Returns null + an honest note when there is no
     * audio track or the codec is unsupported on this phone.
     */
    private static byte[] extractAudioWav(Context ctx, Uri uri, Result r,
                                          StringBuilder note) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    track = i;
                    format = f;
                    break;
                }
            }
            if (track < 0 || format == null) {
                note.append("الفيديو بدون مسار صوت، فالتحليل بصري فقط.");
                return null;
            }
            r.hasAudio = true;
            extractor.selectTrack(track);
            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            String mime = format.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            long maxFrames = (long) sampleRate * MAX_AUDIO_SEC;
            java.util.ArrayList<Short> mono =
                    new java.util.ArrayList<Short>();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;
            long deadline = System.currentTimeMillis() + 45000;
            while (!outputDone
                    && System.currentTimeMillis() < deadline) {
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(10000);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                        long pts = extractor.getSampleTime();
                        int size = inBuf == null ? -1
                                : extractor.readSampleData(inBuf, 0);
                        if (size < 0 || pts > MAX_AUDIO_SEC * 1000000L) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, pts, 0);
                            extractor.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 10000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat out = codec.getOutputFormat();
                    if (out.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRate = out.getInteger(
                                MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (out.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channels = out.getInteger(
                                MediaFormat.KEY_CHANNEL_COUNT);
                    }
                    maxFrames = (long) sampleRate * MAX_AUDIO_SEC;
                } else if (outIdx >= 0) {
                    ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                    if (outBuf != null && info.size > 0
                            && mono.size() < maxFrames) {
                        outBuf.position(info.offset);
                        outBuf.limit(info.offset + info.size);
                        boolean pcmFloat = isPcmFloat(codec);
                        int ch = Math.max(1, channels);
                        if (pcmFloat) {
                            java.nio.FloatBuffer fb =
                                    outBuf.order(ByteOrder.nativeOrder())
                                            .asFloatBuffer();
                            while (fb.remaining() >= ch
                                    && mono.size() < maxFrames) {
                                float sum = 0;
                                for (int c = 0; c < ch; c++) sum += fb.get();
                                float v = Math.max(-1f,
                                        Math.min(1f, sum / ch));
                                mono.add((short) Math.round(v * 32767));
                            }
                        } else {
                            java.nio.ShortBuffer sb =
                                    outBuf.order(ByteOrder.nativeOrder())
                                            .asShortBuffer();
                            while (sb.remaining() >= ch
                                    && mono.size() < maxFrames) {
                                int sum = 0;
                                for (int c = 0; c < ch; c++) sum += sb.get();
                                mono.add((short) (sum / ch));
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags
                            & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                }
            }
            if (mono.size() < 1600) { // <0.1s at 16k: nothing usable
                note.append("ما قدرت أستخرج صوتاً قابلاً للتفريغ من "
                        + "الفيديو (ترميز صوت غير مدعوم يمكن)؛ "
                        + "التحليل بصري فقط.");
                return null;
            }
            short[] samples = new short[mono.size()];
            for (int i = 0; i < mono.size(); i++) samples[i] = mono.get(i);
            return wavBytes(resampleMono(samples, sampleRate, 16000));
        } catch (Exception e) {
            note.append("استخراج صوت الفيديو فشل على هالهاتف؛ "
                    + "التحليل بصري فقط.");
            return null;
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignored) {}
                try { codec.release(); } catch (Exception ignored) {}
            }
            try { extractor.release(); } catch (Exception ignored) {}
        }
    }

    private static boolean isPcmFloat(MediaCodec codec) {
        try {
            MediaFormat out = codec.getOutputFormat();
            return out.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    && out.getInteger(MediaFormat.KEY_PCM_ENCODING) == 4;
        } catch (Exception e) {
            return false;
        }
    }

    /** Existing VoiceEngine STT chain, respecting the provider mode. */
    private static void transcribe(Context ctx, byte[] wav, Result r,
                                   String mode, Listener listener) {
        VoiceEngine engine = new VoiceEngine(ctx, null);
        List<String> order = new ArrayList<String>();
        if (ProviderRouter.MODE_KILO.equals(mode)) {
            order.add(ProviderRouter.KILO);
        } else if (ProviderRouter.MODE_OVH.equals(mode)) {
            order.add(ProviderRouter.OVH);
        } else {
            order.add(ProviderRouter.KILO);
            order.add(ProviderRouter.OVH);
        }
        String lastError = "";
        for (String provider : order) {
            if (cancelled(listener)) return;
            try {
                stage(listener, "🎙 بفرّغ الصوت مع "
                        + OpenAiClient.providerLabel(provider) + "…");
                String text = ProviderRouter.KILO.equals(provider)
                        ? engine.transcribeKilo(wav)
                        : engine.transcribeOvh(wav);
                if (text != null && !text.trim().isEmpty()) {
                    r.transcript = text.trim();
                    r.transcriptProvider =
                            OpenAiClient.providerLabel(provider);
                    return;
                }
                lastError = "التفريغ رجع فاضياً";
            } catch (VoiceEngine.VoiceException e) {
                lastError = e.getMessage();
            } catch (Exception e) {
                lastError = "فشل التفريغ";
            }
        }
        r.notes.add("تفريغ الصوت ما اشتغل هالمرة"
                + (lastError.isEmpty() ? "" : " (" + lastError + ")")
                + "؛ التحليل بصري فقط.");
    }

    // ------------------------------------------------------------------
    // Android: vision provider chain (fallback, honest failure)
    // ------------------------------------------------------------------

    private static void callVisionChain(Context ctx, Result r,
                                        String jpegBase64, String prompt,
                                        String mode, String apiKey,
                                        boolean hasKey,
                                        Listener listener) {
        List<String[]> chain = visionChain(mode, hasKey);
        java.util.Set<String> rateLimited =
                new java.util.HashSet<String>();
        java.util.Set<String> rediscovered =
                new java.util.HashSet<String>();
        String lastError = "";
        for (String[] attempt : chain) {
            String provider = attempt[0];
            if (rateLimited.contains(provider)) continue;
            if (cancelled(listener)) {
                r.error = "أوقفت التحليل.";
                return;
            }
            String model = attempt[1];
            boolean retriedAfterRediscover = false;
            boolean retriedTransient = false;
            while (true) {
                long started = System.currentTimeMillis();
                try {
                    String label = ProviderRouter.GEMINI.equals(provider)
                            ? "Gemini (مفتاحك)"
                            : OpenAiClient.providerLabel(provider);
                    String reply;
                    if (ProviderRouter.GEMINI.equals(provider)) {
                        GeminiClient client = new GeminiClient(apiKey);
                        if (model.isEmpty()) {
                            model = resolveGeminiModel(ctx, client);
                        }
                        if (model == null || model.isEmpty()) {
                            throw new OpenAiClient.AiException(
                                    "ما قدرت أوصل لنموذج Gemini "
                                            + "بمفتاحك.", 0);
                        }
                        stage(listener, "بشوف "
                                + (r.kind == KIND_VIDEO
                                        ? "إطارات الفيديو" : "الصورة")
                                + " وبحلّلها…");
                        reply = client.generate(model, VISION_SYSTEM,
                                prompt, jpegBase64, 60000);
                    } else {
                        stage(listener, "بشوف "
                                + (r.kind == KIND_VIDEO
                                        ? "إطارات الفيديو" : "الصورة")
                                + " وبحلّلها…");
                        reply = OpenAiClient.generate(provider, model,
                                VISION_SYSTEM, prompt, jpegBase64,
                                1200, 0.2, false, 60000);
                    }
                    Parsed parsed = parseAnalysis(reply);
                    if (parsed.summary.isEmpty()
                            && parsed.details.isEmpty()) {
                        throw new OpenAiClient.AiException(
                                label + " رد بدون تحليل مفيد.",
                                0, -1, true);
                    }
                    r.ok = true;
                    r.parsed = parsed;
                    r.providerLabel = label;
                    r.model = model;
                    r.seconds = (System.currentTimeMillis() - started)
                            / 1000.0;
                    return;
                } catch (OpenAiClient.AiException e) {
                    if (cancelled(listener)) {
                        r.error = "أوقفت التحليل.";
                        return;
                    }
                    if ((e.httpCode == 503 || e.httpCode == 502
                            || e.httpCode == 504)
                            && !retriedTransient
                            && !cancelled(listener)) {
                        // Transient upstream outage (the v15 Kilo
                        // 503): one short-wait retry, then fall
                        // through the chain. Not a limit dodge.
                        retriedTransient = true;
                        stage(listener, "الخدمة مشغولة لحظة، "
                                + "بعيد المحاولة…");
                        try { Thread.sleep(2500); }
                        catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        }
                        continue;
                    }
                    if (e.httpCode == 429 || e.httpCode == 402) {
                        // OVH anonymous limit is per-model
                        // (documented), so other OVH vision
                        // models remain separate chances. Other
                        // providers: quota is account/IP-wide.
                        if (!ProviderRouter.OVH.equals(provider)) {
                            rateLimited.add(provider);
                        }
                    }
                    if (e.httpCode == 404) {
                        SecureKeyStore.clearCachedFreeModel(ctx,
                                provider, true);
                        if (!retriedAfterRediscover
                                && !rediscovered.contains(provider)
                                && !ProviderRouter.GEMINI.equals(provider)) {
                            rediscovered.add(provider);
                            String fresh = rediscoverFreeVisionModel(
                                    ctx, provider);
                            if (!fresh.isEmpty()
                                    && !fresh.equals(model)) {
                                model = fresh;
                                retriedAfterRediscover = true;
                                stage(listener,
                                        "بجرّب طريقاً ثانياً للتحليل…");
                                continue;
                            }
                        }
                    }
                    lastError = e.getMessage();
                    stage(listener,
                            "طريق التحليل وقف، بجرّب اللي بعده…");
                    break;
                } catch (GeminiClient.GeminiException e) {
                    if (cancelled(listener)) {
                        r.error = "أوقفت التحليل.";
                        return;
                    }
                    if (e.httpCode == 404 && !retriedAfterRediscover) {
                        // Stale cached model name: rediscover once.
                        retriedAfterRediscover = true;
                        try {
                            GeminiClient client =
                                    new GeminiClient(apiKey);
                            String fresh = client.discoverFastModel();
                            if (fresh != null && !fresh.isEmpty()
                                    && !fresh.equals(model)) {
                                SecureKeyStore.saveChosenModel(ctx, fresh);
                                model = fresh;
                                stage(listener,
                                        "بجرّب طريقاً ثانياً للتحليل…");
                                continue;
                            }
                        } catch (GeminiClient.GeminiException ignored) {
                        }
                    }
                    lastError = "Gemini: " + e.getMessage();
                    stage(listener, "طريق التحليل وقف، بجرّب اللي بعده…");
                    break;
                }
            }
        }
        // v16 last resort, live-proven: AI Horde caption
        // (anonymous, volunteer workers) + Arabic rewrite.
        // Honest partial only, never dressed as full analysis.
        if (!ProviderRouter.MODE_GEMINI.equals(mode)
                && !cancelled(listener)) {
            stage(listener, "بجرّب وصفاً تقريبياً أخيراً…");
            String caption = hordeCaption(jpegBase64, listener);
            if (!caption.isEmpty()) {
                String ar = arabizeCaption(caption);
                r.partial = true;
                r.analysis = "وصف تقريبي (مو تحليل كامل): "
                        + (ar.isEmpty() ? caption : ar)
                        + "\nهاد وصف سريع من خدمة مجانية أخيرة "
                        + "بعد ما وقفت طرق التحليل الكاملة؛ قد "
                        + "يغلط بالنصوص والتفاصيل. جرّب بعد شوي "
                        + "لتحليل كامل.";
                r.notes.add("وصف تقريبي فقط؛ لا تبنِ عليه مهمة "
                        + "«اعمل مثل» دون تنبيه.");
                return;
            }
        }
        r.error = "كل نماذج الرؤية المتاحة فشلت هالمرة، فما بقدر "
                + "أدّعي إني شفت الملف. آخر خطأ: " + lastError
                + " جرّب بعد شوي، أو بدّل وضع المزود من الإعدادات"
                + (hasKey ? "." : "، أو حط مفتاح Gemini كخيار إضافي.");
    }

    /** Cached daily discovery → known ranked name (vision=true). */
    private static String rediscoverFreeVisionModel(Context ctx,
                                                    String provider) {
        String cached = SecureKeyStore.cachedFreeModel(ctx, provider,
                true);
        if (!cached.isEmpty()) return cached;
        try {
            List<ProviderRouter.ModelInfo> models =
                    OpenAiClient.discoverModels(provider);
            String picked = ProviderRouter.KILO.equals(provider)
                    ? ProviderRouter.pickKiloModel(models, true)
                    : ProviderRouter.pickOvhModel(models, true);
            if (picked != null && !picked.isEmpty()) {
                SecureKeyStore.saveCachedFreeModel(ctx, provider, true,
                        picked);
                return picked;
            }
        } catch (OpenAiClient.AiException ignored) {
        }
        return "";
    }

    /** Override > cached choice > auto-discover (mirrors ModelAi). */
    private static String resolveGeminiModel(Context ctx,
                                             GeminiClient client) {
        String override = SecureKeyStore.modelOverride(ctx);
        if (!override.isEmpty()) return override;
        String chosen = SecureKeyStore.chosenModel(ctx);
        if (!chosen.isEmpty()) return chosen;
        try {
            String model = client.discoverFastModel();
            if (model != null && !model.isEmpty()) {
                SecureKeyStore.saveChosenModel(ctx, model);
            }
            return model;
        } catch (GeminiClient.GeminiException e) {
            return null;
        }
    }

    /** AI Horde anonymous caption; "" on any failure. */
    private static String hordeCaption(String jpegBase64,
                                       Listener listener) {
        try {
            String body = "{\"source_image\":\"" + jpegBase64
                    + "\",\"forms\":[{\"name\":\"caption\"}]}";
            String resp = hordeHttp("POST",
                    "https://stablehorde.net/api/v2/interrogate/async",
                    body);
            Map<String, Object> m = Json.parseFirstObject(resp);
            String id = m == null ? "" : Json.str(m, "id");
            if (id.isEmpty()) return "";
            long deadline = System.currentTimeMillis() + 120000;
            while (System.currentTimeMillis() < deadline
                    && !cancelled(listener)) {
                Thread.sleep(6000);
                String st = hordeHttp("GET",
                        "https://stablehorde.net/api/v2/interrogate/status/"
                                + id, null);
                Map<String, Object> sm = Json.parseFirstObject(st);
                if (sm == null) continue;
                if ("done".equals(Json.str(sm, "state"))) {
                    Object forms = sm.get("forms");
                    if (forms instanceof List
                            && !((List<?>) forms).isEmpty()
                            && ((List<?>) forms).get(0)
                                    instanceof Map) {
                        Object result = ((Map<?, ?>) ((List<?>)
                                forms).get(0)).get("result");
                        if (result instanceof Map) {
                            Object cap = ((Map<?, ?>) result)
                                    .get("caption");
                            return cap == null ? ""
                                    : String.valueOf(cap).trim();
                        }
                    }
                    return "";
                }
                if ("faulted".equals(Json.str(sm, "state"))) {
                    return "";
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private static String hordeHttp(String method, String url,
                                    String body) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                new java.net.URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setRequestProperty("apikey", "0000000000");
        c.setRequestProperty("Client-Agent", "MZOU7AI:1.0:android");
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] bytes = body.getBytes("UTF-8");
            c.getOutputStream().write(bytes);
        }
        InputStream in = c.getResponseCode() >= 400
                ? c.getErrorStream() : c.getInputStream();
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    /** Arabic rewrite of the English caption via free text model. */
    private static String arabizeCaption(String caption) {
        try {
            String reply = OpenAiClient.generate(
                    ProviderRouter.KILO,
                    ProviderRouter.KILO_TEXT_FALLBACK,
                    "عرّب وصف الصورة التالي بجملة عربية بسيطة "
                            + "واحدة، دون إضافة تفاصيل غير موجودة.",
                    caption, null, 200, 0.2, false, 30000);
            return reply == null ? "" : reply.trim();
        } catch (Exception e) {
            return "";
        }
    }
}

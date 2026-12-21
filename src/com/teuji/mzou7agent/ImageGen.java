package com.teuji.mzou7agent;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * v19 professional drawing: «ارسملي/صمملي صورة…» generates a
 * real image with a free no-key provider.
 *
 * Provider verified live from the build environment on
 * 2026-12-21: Pollinations image API returned HTTP 200 with a
 * real 768x768 JPEG for a fox prompt in ~5.5s (a small
 * pollinations.ai watermark may appear). No fake images: on
 * failure the caller announces it honestly and offers retry.
 * Styles: realistic / anime / cartoon / logo / wallpaper.
 * The Arabic request is kept and enriched with English style
 * and quality keywords (automatic prompt improvement).
 */
final class ImageGen {

    private ImageGen() {}

    enum Style { REALISTIC, ANIME, CARTOON, LOGO, WALLPAPER }

    private static boolean containsAny(String s, String... ns) {
        for (String n : ns) if (s.contains(n)) return true;
        return false;
    }

    /** Is this a draw/design-an-image command? */
    static boolean isImageCommand(String task) {
        if (task == null) return false;
        String t = task.trim();
        if (containsAny(t, "ارسملي", "ارسم لي", "ارسمي",
                "صمملي صورة", "صمم لي صورة", "صممي صورة",
                "اعملي صورة", "اعمل لي صورة", "سويلي صورة",
                "ولّد صورة", "ولد صورة", "انشئ صورة",
                "أنشئ صورة", "اصنع صورة", "رسم صورة",
                "draw me", "generate an image",
                "create an image", "make an image")) {
            return true;
        }
        // «ارسم/صمم + موضوع» without the word صورة.
        return (t.startsWith("ارسم ") || t.startsWith("صمم "))
                && t.length() > 8;
    }

    /** Edit-the-last-image command («عدّلها/غيّرها…»). */
    static boolean isImageEditCommand(String task,
                                      boolean hasLastImage) {
        if (!hasLastImage || task == null) return false;
        String t = task.trim();
        return containsAny(t, "عدّل الصورة", "عدل الصورة",
                "غيّر الصورة", "غير الصورة", "عدّلها",
                "عدلها", "غيّرها", "غيرها", "خليها",
                "ضيف عليها", "ضيف على الصورة",
                "edit the image", "change the image");
    }

    /**
     * User clarification: drawing happens inside a drawing app
     * on his phone (download one if none). Direct generation is
     * only when he asks for a ready/generated image explicitly.
     */
    static boolean wantsReadyImage(String task) {
        if (task == null) return false;
        return containsAny(task, "صورة جاهزة", "صوره جاهزه",
                "ولّد صورة", "ولد صورة", "توليد صورة",
                "بالذكاء الاصطناعي", "generate");
    }

    /** Drawing-app packages in preference order. */
    static final String[][] DRAWING_APPS = {
            {"jp.ne.ibis.ibispaintx.app", "ibis Paint X"},
            {"org.krita", "Krita"},
            {"com.adsk.sketchbook", "SketchBook"},
            {"com.medibang.android.paint.tablet",
                    "MediBang Paint"},
            {"com.medibang.android.paint", "MediBang Paint"},
            {"com.brakefield.painter", "Infinite Painter"},
    };

    /** Official free drawing app to download when none exists. */
    static final String DOWNLOAD_PACKAGE =
            "jp.ne.ibis.ibispaintx.app";
    static final String DOWNLOAD_NAME = "ibis Paint X";

    /** Enriched task the engine executes inside the drawing app. */
    static String drawingPlanTask(String subject, Style style,
                                  String appName) {
        return "افتح تطبيق الرسم " + appName
                + " وارسم فيه فعلياً: أنشئ لوحة/مشروعاً جديداً، "
                + "وخطط للرسمة («" + subject + "» بأسلوب "
                + styleLabelAr(style) + ") ثم نفّذها بضربات "
                + "وإيماءات على اللوحة: خطوط أولية، ألوان "
                + "مناسبة، طبقات عند الحاجة، تظليل وإبراز، "
                + "وتحقق بصرياً بعد كل مرحلة وصحّح. "
                + "بالنهاية احفظ/صدّر الرسمة وخبرني وين "
                + "انحفظت. لا تستبدل الرسم بصورة مولّدة.";
    }

    static Style detectStyle(String task) {
        String t = task == null ? "" : task;
        if (containsAny(t, "أنمي", "انمي", "anime")) {
            return Style.ANIME;
        }
        if (containsAny(t, "شعار", "لوغو", "logo")) {
            return Style.LOGO;
        }
        if (containsAny(t, "خلفية", "wallpaper")) {
            return Style.WALLPAPER;
        }
        if (containsAny(t, "كرتون", "cartoon", "كيوت")) {
            return Style.CARTOON;
        }
        return Style.REALISTIC;
    }

    static String styleLabelAr(Style s) {
        switch (s) {
            case ANIME: return "أنمي";
            case CARTOON: return "كرتوني";
            case LOGO: return "شعار";
            case WALLPAPER: return "خلفية";
            default: return "واقعي";
        }
    }

    /** Strip command words, keep the subject. */
    static String subjectOf(String task) {
        String t = task == null ? "" : task.trim();
        String[] prefixes = {
                "ارسملي", "ارسم لي", "ارسمي", "ارسم",
                "صمملي صورة", "صمم لي صورة", "صممي صورة",
                "صمملي", "صمم", "اعملي صورة", "اعمل لي صورة",
                "سويلي صورة", "ولّد صورة", "ولد صورة",
                "انشئ صورة", "أنشئ صورة", "اصنع صورة",
                "رسم صورة", "صورة", "draw me",
                "generate an image of", "create an image of",
                "make an image of"};
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String p : prefixes) {
                if (t.startsWith(p)) {
                    t = t.substring(p.length()).trim();
                    changed = true;
                }
            }
            if (t.startsWith("ل") && t.length() > 2
                    && t.charAt(1) == ' ') {
                t = t.substring(2).trim();
                changed = true;
            }
        }
        return t.isEmpty() ? "ثعلب كيوت بوشاح بني" : t;
    }

    /** Automatic prompt improvement per style. */
    static String enhancedPrompt(String subject, Style style) {
        String suffix;
        switch (style) {
            case ANIME:
                suffix = ", anime style, vibrant colors, "
                        + "detailed, studio quality";
                break;
            case CARTOON:
                suffix = ", cute cartoon style, soft colors, "
                        + "clean shapes, high quality illustration";
                break;
            case LOGO:
                suffix = ", minimalist logo design, vector style, "
                        + "clean background, professional branding";
                break;
            case WALLPAPER:
                suffix = ", phone wallpaper, vertical composition, "
                        + "stunning detail, rich colors";
                break;
            default:
                suffix = ", ultra detailed, realistic, "
                        + "professional photography lighting, "
                        + "sharp focus, high quality";
                break;
        }
        return subject + suffix;
    }

    static int[] sizeFor(Style style) {
        return style == Style.WALLPAPER
                ? new int[]{768, 1344}
                : new int[]{1024, 1024};
    }

    static String imageUrl(String prompt, Style style, long seed) {
        int[] size = sizeFor(style);
        try {
            return "https://image.pollinations.ai/prompt/"
                    + URLEncoder.encode(prompt, "UTF-8")
                            .replace("+", "%20")
                    + "?width=" + size[0]
                    + "&height=" + size[1]
                    + "&seed=" + seed
                    + "&nologo=true";
        } catch (Exception e) {
            return null;
        }
    }

    interface Callback {
        void onImage(File file, Uri galleryUri);
        void onError(String messageAr);
    }

    /**
     * Download a generated image (background thread), save it to
     * the app folder AND the phone gallery, then call back on a
     * background thread (caller hops to UI).
     */
    static void generate(final Context ctx, final String subject,
                         final Style style,
                         final Callback callback) {
        new Thread(new Runnable() {
            @Override public void run() {
                String prompt = enhancedPrompt(subject, style);
                Exception last = null;
                for (int attempt = 0; attempt < 2; attempt++) {
                    try {
                        String url = imageUrl(prompt, style,
                                System.currentTimeMillis()
                                        % 100000 + attempt);
                        byte[] bytes = download(url);
                        if (bytes == null || bytes.length < 8000
                                || !isJpegOrPng(bytes)) {
                            throw new Exception(
                                    "رد المزود مو صورة صالحة");
                        }
                        File dir = new File(ctx.getFilesDir(),
                                "generated");
                        if (!dir.exists()) dir.mkdirs();
                        File file = new File(dir, "mzou7-"
                                + System.currentTimeMillis()
                                + ".jpg");
                        FileOutputStream out =
                                new FileOutputStream(file);
                        out.write(bytes);
                        out.close();
                        Uri gallery = saveToGallery(ctx, bytes,
                                file.getName());
                        callback.onImage(file, gallery);
                        return;
                    } catch (Exception e) {
                        last = e;
                    }
                }
                callback.onError("ما قدرت أولّد الصورة هالمرة"
                        + (last != null && last.getMessage() != null
                                ? " (" + last.getMessage() + ")"
                                : "")
                        + ". جرّب كمان مرة بعد شوي، أو غيّر "
                        + "الوصف شوي.");
            }
        }, "mzou7-imagegen").start();
    }

    static boolean isJpegOrPng(byte[] b) {
        if (b == null || b.length < 4) return false;
        boolean jpeg = (b[0] & 0xFF) == 0xFF
                && (b[1] & 0xFF) == 0xD8;
        boolean png = (b[0] & 0xFF) == 0x89
                && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        return jpeg || png;
    }

    private static byte[] download(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(90000);
        conn.setRequestProperty("User-Agent",
                "MZOU7-AI/19 (Android)");
        int code = conn.getResponseCode();
        if (code != 200) {
            throw new Exception("المزود رد " + code);
        }
        InputStream in = conn.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
            if (buf.size() > 12 * 1024 * 1024) {
                throw new Exception("الصورة أكبر من اللازم");
            }
        }
        in.close();
        conn.disconnect();
        return buf.toByteArray();
    }

    private static Uri saveToGallery(Context ctx, byte[] bytes,
                                     String name) {
        try {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Images.Media.MIME_TYPE,
                    "image/jpeg");
            if (Build.VERSION.SDK_INT
                    >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/MZOU7 AI");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
            }
            Uri uri = ctx.getContentResolver().insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values);
            if (uri == null) return null;
            java.io.OutputStream out = ctx.getContentResolver()
                    .openOutputStream(uri);
            if (out == null) return uri;
            out.write(bytes);
            out.close();
            if (Build.VERSION.SDK_INT
                    >= Build.VERSION_CODES.Q) {
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                ctx.getContentResolver().update(uri, values,
                        null, null);
            }
            return uri;
        } catch (Exception e) {
            return null;
        }
    }
}

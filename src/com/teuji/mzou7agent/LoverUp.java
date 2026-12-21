package com.teuji.mzou7agent;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * v26 Lover Up — the visible engine identity of MZOU/7 AI by
 * MASS. Honest by design: it is not a model trained from
 * scratch on private servers and it does not claim to beat
 * ChatGPT/Claude/Gemini. It is MASS's own engine layer that
 * routes each capability (chat, image/video analysis, image
 * generation/editing, its own voice, code, web search, memory
 * and emotions) to the best free provider available for that
 * capability with multi-provider fallback, and it keeps
 * developing through long-term memory, learned skills and
 * error correction on the user's phone.
 *
 * The mode picker under the chat really switches routing:
 * FAST trims the attempt chain to the quickest providers,
 * DEEP prefers the larger reasoning models first, CODE
 * prefers code-strong models and a code-first prompt, IMAGE
 * and VOICE steer the prompt/capability path, and LOVER_UP
 * (default) balances everything.
 */
final class LoverUp {

    private LoverUp() {}

    static final String ENGINE_NAME = "Lover Up";
    static final String COMPANY = "MASS";

    static final String MODE_LOVER = "lover_up";
    static final String MODE_FAST = "fast";
    static final String MODE_DEEP = "deep";
    static final String MODE_IMAGE = "image";
    static final String MODE_VOICE = "voice";
    static final String MODE_CODE = "code";

    static final String[] MODES = {
            MODE_LOVER, MODE_FAST, MODE_DEEP,
            MODE_IMAGE, MODE_VOICE, MODE_CODE};

    static String labelAr(String mode) {
        if (MODE_FAST.equals(mode)) return "Lover Up سريع";
        if (MODE_DEEP.equals(mode)) return "Lover Up عميق";
        if (MODE_IMAGE.equals(mode)) return "Lover Up صور";
        if (MODE_VOICE.equals(mode)) return "Lover Up صوت";
        if (MODE_CODE.equals(mode)) return "Lover Up كود";
        return "Lover Up";
    }

    static String descAr(String mode) {
        if (MODE_FAST.equals(mode)) {
            return "أسرع رد ممكن، مختصر ومباشر";
        }
        if (MODE_DEEP.equals(mode)) {
            return "تفكير أعمق ونماذج أكبر للأسئلة الصعبة";
        }
        if (MODE_IMAGE.equals(mode)) {
            return "تحليل وتوليد وتعديل الصور والفيديو";
        }
        if (MODE_VOICE.equals(mode)) {
            return "محادثة صوتية خاصة بالتطبيق";
        }
        if (MODE_CODE.equals(mode)) {
            return "برمجة وكود وأخطاء، خطوة خطوة";
        }
        return "المحرك الأساسي المتوازن لكل شي";
    }

    static boolean isValid(String mode) {
        if (mode == null) return false;
        for (String m : MODES) if (m.equals(mode)) return true;
        return false;
    }

    /**
     * v28: Lover Up is always on and picks the path itself
     * from the task — the user never chooses a model/mode.
     * It works with the free providers and routes code to
     * code-strong models, images to the image path, voice
     * asks to short spoken style, hard questions deep, and
     * short everyday asks fast.
     */
    static String autoMode(String task) {
        if (task == null) return MODE_LOVER;
        String t = CommandParser.normalize(task);
        if (has(t, "كود", "برمج", "برمجه", "خطا برمجي",
                "code", "java", "python", "تطبيق", "موقع",
                "داله", "كلاس")) {
            return MODE_CODE;
        }
        if (has(t, "صوره", "صور", "ارسم", "رسم", "فيديو",
                "حلّل الصوره", "حلل الصوره", "شو بالصوره")) {
            return MODE_IMAGE;
        }
        if (has(t, "احكي معي", "محادثه صوتيه", "بصوتك",
                "اقرا بصوت", "سمعني")) {
            return MODE_VOICE;
        }
        if (has(t, "حلّل", "حلل", "اشرح بعمق", "قارن",
                "ليش", "لماذا", "كيف بتشتغل", "خطة", "خطه",
                "استراتيجيه", "بحث", "دراسه")
                || t.length() > 180) {
            return MODE_DEEP;
        }
        if (t.length() <= 40) return MODE_FAST;
        return MODE_LOVER;
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) {
                return true;
            }
        }
        return false;
    }

    static String current(Context ctx) {
        if (ctx == null) return MODE_LOVER;
        String m = ctx.getSharedPreferences("mzou7_loverup",
                Context.MODE_PRIVATE).getString("mode", MODE_LOVER);
        return isValid(m) ? m : MODE_LOVER;
    }

    static void setCurrent(Context ctx, String mode) {
        if (ctx == null || !isValid(mode)) return;
        ctx.getSharedPreferences("mzou7_loverup",
                Context.MODE_PRIVATE).edit()
                .putString("mode", mode).apply();
    }

    /** Prompt steering per mode; identity always MASS/Lover Up. */
    static String systemHint(String mode) {
        String base = "أنت محرك " + ENGINE_NAME + " من شركة "
                + COMPANY + " داخل تطبيق MZOU/7 AI. إذا سألك "
                + "المستخدم مين صنعك أو شو الشركة، جوابك: "
                + "شركة " + COMPANY + ". وإذا سألك عن نموذجك "
                + "أو محركك، جوابك: " + ENGINE_NAME
                + "، محرك " + COMPANY
                + " اللي بيجمع أقوى المسارات المتاحة "
                + "ويطوّر حاله بالذاكرة والمهارات. لا تدّعِ "
                + "إنك نموذج مدرّب من الصفر على سيرفرات "
                + "خاصة ولا إنك أقوى من النماذج العالمية، "
                + "ولا تذكر أسماء مزودين أو نماذج خارجية.";
        if (MODE_FAST.equals(mode)) {
            return base + " وضع سريع: رد قصير مباشر بلا "
                    + "مقدمات، أهم معلومة أولاً.";
        }
        if (MODE_DEEP.equals(mode)) {
            return base + " وضع عميق: فكّر بعمق، حلّل من "
                    + "أكثر من زاوية، ورتّب الرد بوضوح مع "
                    + "خلاصة عملية بآخره.";
        }
        if (MODE_IMAGE.equals(mode)) {
            return base + " وضع صور: ركّز على الوصف البصري "
                    + "الدقيق (ألوان، تكوين، إضاءة، نص ظاهر) "
                    + "واقترح تعديلات صورة عملية عند الطلب.";
        }
        if (MODE_VOICE.equals(mode)) {
            return base + " وضع صوت: جمل قصيرة طبيعية "
                    + "مناسبة للنطق، بلا قوائم طويلة ولا رموز.";
        }
        if (MODE_CODE.equals(mode)) {
            return base + " وضع كود: كود صحيح كامل قابل "
                    + "للتشغيل، شرح مختصر، وانتبه للأخطاء "
                    + "الشائعة واذكر كيف يجرّبه.";
        }
        return base;
    }

    /**
     * Real routing effect: reorder/trim the provider attempt
     * chain per mode. Pure and unit-tested.
     */
    static List<ProviderRouter.Attempt> orderAttempts(
            List<ProviderRouter.Attempt> in, String mode) {
        List<ProviderRouter.Attempt> out =
                new ArrayList<ProviderRouter.Attempt>();
        if (in == null) return out;
        if (MODE_FAST.equals(mode)) {
            // Quickest first (Kilo), short chain = fast failover.
            for (ProviderRouter.Attempt a : in) {
                if (ProviderRouter.KILO.equals(a.provider)) {
                    out.add(a);
                }
            }
            for (ProviderRouter.Attempt a : in) {
                if (!out.contains(a)) out.add(a);
            }
            while (out.size() > 3) out.remove(out.size() - 1);
            return out;
        }
        if (MODE_DEEP.equals(mode) || MODE_CODE.equals(mode)) {
            // Larger / code-strong models first.
            String[] keys = MODE_CODE.equals(mode)
                    ? new String[]{"qwen", "deepseek", "gpt-oss",
                            "nemotron", "mistral"}
                    : new String[]{"gpt-oss", "qwen3.6",
                            "nemotron-3.5-super", "deepseek",
                            "llama-3.3", "qwen"};
            for (String key : keys) {
                for (ProviderRouter.Attempt a : in) {
                    if (!out.contains(a) && a.model != null
                            && a.model.toLowerCase()
                                    .contains(key)) {
                        out.add(a);
                    }
                }
            }
            for (ProviderRouter.Attempt a : in) {
                if (!out.contains(a)) out.add(a);
            }
            return out;
        }
        out.addAll(in);
        return out;
    }

    /** Instant honest identity answer, else "". */
    static String identityReply(String raw) {
        if (raw == null) return "";
        String t = CommandParser.normalize(raw);
        boolean company = containsAny(t,
                "شركه اللي صنعتك", "الشركه اللي صنعتك",
                "مين صنعك", "من صنعك", "مين عملك",
                "مين طورك", "مين برمجك", "شركتك",
                "who made you", "who created you");
        if (company) {
            return "الشركة اللي صنعتني هي " + COMPANY
                    + "، شركتك أنت يا Teuji. أنا محرك "
                    + ENGINE_NAME + " من " + COMPANY
                    + " داخل تطبيق MZOU/7 AI.";
        }
        boolean engine = containsAny(t,
                "شو نموذجك", "ايش نموذجك", "شو محركك",
                "اسم نموذجك", "اسم المحرك", "lover up",
                "لوفر اب", "شو النموذج اللي", "اي نموذج");
        if (engine) {
            return "محركي اسمه " + ENGINE_NAME + " من شركة "
                    + COMPANY + ". هو محرك بيجمع أقوى "
                    + "المسارات المتاحة للمحادثة وتحليل "
                    + "الصور والفيديو وتوليد الصور والصوت "
                    + "والكود والبحث والذاكرة، وبيطوّر حاله "
                    + "من ذاكرته ومهاراته وتصحيح أخطائه. "
                    + "بصراحة: مو نموذج مدرّب من الصفر على "
                    + "سيرفرات خاصة، ولا بدّعي إنه أقوى من "
                    + "النماذج العالمية، بس هو محركك الخاص "
                    + "وبيتحسن معك كل يوم.";
        }
        return "";
    }

    private static boolean containsAny(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(CommandParser.normalize(n))) {
                return true;
            }
        }
        return false;
    }
}

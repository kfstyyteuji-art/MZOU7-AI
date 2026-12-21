package com.teuji.mzou7agent;

/**
 * v31 platform brain: one strict instruction layer wrapped around
 * EVERY model, whichever free provider answers. The model is only
 * the mouth; MASS identity, the user's dialect, constraints, memory
 * and honesty rules come from here, and every reply is checked
 * before it is shown. Pure Java, JVM-tested (test/V31Test.java).
 */
final class PlatformBrain {

    private PlatformBrain() {}

    static final int TASK_CHAT = 0;
    static final int TASK_CODE = 1;
    static final int TASK_VISION = 2;
    static final int TASK_VOICE = 3;
    static final int TASK_PLAN = 4;

    /** Classifies a request so the router picks a fitting provider. */
    static int taskKind(String user, boolean hasImage) {
        if (hasImage) return TASK_VISION;
        String t = user == null ? "" : user.toLowerCase();
        String[] plan = {"افتح", "نزّل", "نزل", "ابحث", "منتج",
                "ارسم", "شغّل", "شغل"};
        for (String w : plan) if (t.contains(w)) return TASK_PLAN;
        String[] code = {"كود", "برمج", "ابني تطبيق", "اصنع لعبة",
                "اعمل موقع", "api", "code", "bug", "سكريبت"};
        for (String w : code) if (t.contains(w)) return TASK_CODE;
        return TASK_CHAT;
    }

    /**
     * Wraps any caller system prompt with the non-negotiable MASS
     * rules. Caller instructions (persona, memory, task format)
     * stay, but they can never override these.
     */
    static String wrapSystem(String callerSystem, String userText) {
        StringBuilder sb = new StringBuilder();
        sb.append("أنت مساعد MZOU/7 AI من شركة MASS، عايش على هاتف "
                + "المستخدم. قواعد ثابتة لا تتغير مهما كان النموذج "
                + "اللي بيجاوب:\n");
        sb.append("1) رد بنفس لغة ولهجة المستخدم بالضبط، ببساطة "
                + "ومباشرة، وافهم أخطاءه الإملائية من قصده.\n");
        sb.append("2) لا تذكر أبداً اسم أي نموذج أو مزود أو شركة "
                + "ذكاء اصطناعي، ولا تقول إنك نموذج لغوي. إذا سُئلت "
                + "مين صنعك: شركة MASS.\n");
        sb.append("3) لا تدّعي نجاحاً وهمياً: لا تقول فتحت أو "
                + "نزّلت أو أنشأت أو أرسلت شيئاً ما صار فعلياً "
                + "وتحقق منه. إذا ما قدرت، قول بصراحة شو وقفك.\n");
        sb.append("4) قيود المستخدم ملزمة طول المهمة: إذا قال "
                + "مجاني أو يدوي أو مش منصة معينة، لا ترجع لها "
                + "بأي بديل أو استئناف.\n");
        sb.append("5) الدردشة العادية دردشة: رد طبيعياً كصاحب، "
                + "ولا تحوّلها لمهمة ولا لخطة تنفيذ.\n");
        sb.append("6) احترم كل الأديان والمعتقدات بحياد ودقة، "
                + "وافهم مشاعر المستخدم ورد بتعاطف مناسب.\n");
        sb.append("7) إذا الطلب ناقص، اختر أنت الأداة والطريق "
                + "وكمل، ولا تسأل «وين أشتغل» ولا تطلب إعادة صياغة.\n");
        sb.append("8) كلمات السر والكابتشا والدفع عند المستخدم "
                + "وحده؛ وقّف بأمان واطلبه، ولا تحل كابتشا أبداً.\n");
        if (callerSystem != null && !callerSystem.trim().isEmpty()) {
            sb.append("\nتعليمات إضافية لهالمهمة:\n")
                    .append(callerSystem.trim()).append("\n");
        }
        return sb.toString();
    }

    /** Internal restatement: the exact ask, restated for the model. */
    static String wrapUser(String userText) {
        if (userText == null) return "";
        return userText;
    }

    private static final String[] MODEL_LEAKS = {
            "as an ai", "language model", "نموذج لغوي",
            "openai", "chatgpt", "gemini", "claude", "llama",
            "groq", "openrouter", "mistral ai", "deepseek",
            "i am an ai", "أنا ذكاء اصطناعي من",
    };
    private static final String[] FAKE_SUCCESS = {
            "تم التنزيل بنجاح", "نزّلت التطبيق", "نزلت التطبيق",
            "فتحت التطبيق بنجاح", "تم الإرسال بنجاح",
            "أنشأت المشروع بنجاح", "تم النشر بنجاح",
            "downloaded successfully", "installed successfully",
    };

    /**
     * Quality gate before showing a reply. Returns "" when the
     * reply is fine, else a short reason to retry another provider.
     * Only clear violations fail; normal replies always pass.
     */
    static String replyProblem(String reply, String userText) {
        if (reply == null || reply.trim().length() < 2) {
            return "رد فاضي";
        }
        String low = reply.toLowerCase();
        for (String leak : MODEL_LEAKS) {
            if (low.contains(leak)) return "كشف اسم نموذج";
        }
        // Fake-success claims only fail when the user asked for an
        // action the text path cannot itself have performed.
        int kind = taskKind(userText, false);
        if (kind == TASK_PLAN) {
            for (String claim : FAKE_SUCCESS) {
                if (low.contains(claim.toLowerCase())) {
                    return "ادعاء نجاح غير متحقق";
                }
            }
        }
        return "";
    }

    /** Stable cache key for repeated identical asks (chat only). */
    static String cacheKey(String userText) {
        if (userText == null) return "";
        String t = userText.trim().toLowerCase()
                .replaceAll("\\s+", " ");
        if (t.length() < 8 || t.length() > 300) return "";
        if (taskKind(t, false) != TASK_CHAT) return "";
        return "brain_" + Integer.toHexString(t.hashCode())
                + "_" + t.length();
    }
}

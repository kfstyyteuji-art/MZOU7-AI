package com.teuji.mzou7agent;

import java.util.HashSet;
import java.util.Set;

/**
 * v20 destination constraints (pure logic). The user said
 * "برمجلي تطبيق" on a free platform, manual coding, not AI —
 * and the app reopened Replit. Constraints he states are binding
 * for the whole task and every fallback/resume:
 *  - manual / not AI / بدون ذكاء اصطناعي: real hand-written code
 *    editor only (Acode, VS Code for Web, CodeSandbox manual,
 *    JSFiddle, Termux) — AI builders (Replit Agent, Lovable,
 *    Base44, Bolt, v0, FlutterFlow AI…) are excluded.
 *  - free / مجانية: tools that require payment for the core job
 *    are excluded.
 *  - a platform excluded by name ("مش Replit", "بدون ريبليت")
 *    or by description is never returned to in this task, not
 *    even as fallback. Replit only when he names it positively
 *    or sets no constraint and it is the best fit.
 */
final class DestinationConstraints {

    private DestinationConstraints() {}

    /** AI-builder tools: excluded by manual / no-AI. */
    private static final Set<String> AI_BUILDERS = new HashSet<String>();
    /** Tools whose core job requires payment: excluded by free. */
    private static final Set<String> REQUIRES_PAYMENT =
            new HashSet<String>();
    static {
        String[] ai = {"replit", "lovable", "base44", "bolt", "v0",
                "flutterflow", "leonardo", "suno", "meshy"};
        for (String s : ai) AI_BUILDERS.add(s);
        REQUIRES_PAYMENT.add("flutterflow");
    }

    static final class Constraints {
        boolean manual;
        boolean noAi;
        boolean freeOnly;
        final Set<String> excludedIds = new HashSet<String>();

        boolean any() {
            return manual || noAi || freeOnly
                    || !excludedIds.isEmpty();
        }
    }

    private static String norm(String s) {
        return CommandParser.normalize(s == null ? "" : s);
    }

    static Constraints parse(String raw) {
        Constraints c = new Constraints();
        String t = " " + norm(raw) + " ";
        c.manual = containsAny(t, "يدوي", "يدويا", "بايدي", "بايده",
                "اكتب الكود بنفسك", "اكتب كود بنفسك",
                "كود يدوي", "برمجه يدويه", "محرر كود",
                "manual", "by hand");
        c.noAi = containsAny(t, "مش بالذكاء", "مش ذكاء اصطناعي",
                "بدون ذكاء اصطناعي", "بلا ذكاء اصطناعي",
                "مش ai", "مش بالai", "بدون ai", "بلا ai",
                "not ai", "no ai", "مش بالاي اي");
        if (c.noAi) c.manual = true;
        c.freeOnly = containsAny(t, "مجاني", "مجانا", "بلاش",
                "بدون دفع", "مش مدفوع", "free");
        // Excluded by name: negation right before a tool alias.
        for (String[] pair : ExternalTools.TOOL_ALIASES) {
            String id = pair[0];
            for (String alias : pair[1].split("\\|")) {
                String a = norm(alias);
                if (a.isEmpty()) continue;
                if (containsAny(t, "مش " + a, "مو " + a,
                        "بدون " + a, "بلا " + a, "غير " + a,
                        "لا تستخدم " + a, "لا تفتح " + a,
                        "ما بدي " + a, "not " + a, "no " + a)) {
                    c.excludedIds.add(id);
                }
            }
        }
        return c;
    }

    private static boolean containsAny(String t, String... needles) {
        for (String n : needles) {
            if (t.contains(norm(n))) return true;
        }
        return false;
    }

    /** Is this tool allowed under the constraints? */
    static boolean allowed(String toolId, Constraints c) {
        if (toolId == null) return false;
        if (c == null) return true;
        if (c.excludedIds.contains(toolId)) return false;
        if ((c.manual || c.noAi) && AI_BUILDERS.contains(toolId)) {
            return false;
        }
        if (c.freeOnly && REQUIRES_PAYMENT.contains(toolId)) {
            return false;
        }
        return true;
    }

    static boolean isAiBuilder(String toolId) {
        return AI_BUILDERS.contains(toolId);
    }

    /** Why this tool, honouring his constraints, said out loud. */
    static String reasonAr(ToolCatalog.Tool tool, Constraints c) {
        if (tool == null) return "";
        String base = ExternalTools.freeReasonAr(tool);
        if (c == null || !c.any()) return base;
        StringBuilder sb = new StringBuilder(base);
        if (c.manual || c.noAi) {
            sb.append(" والتزمت بشرطك: برمجة يدوية مش بالذكاء"
                    + " الاصطناعي، فالكود بينكتب ملف ملف بإيدي"
                    + " جوات المحرر.");
        }
        if (c.freeOnly) {
            sb.append(" وهي مجانية مثل ما طلبت.");
        }
        if (!c.excludedIds.isEmpty()) {
            sb.append(" وما رجعت للمنصة اللي استبعدتها.");
        }
        return sb.toString();
    }

    /** Binding instruction injected into the agent task. */
    static String instructionAr(Constraints c) {
        if (c == null || !c.any()) return "";
        StringBuilder sb = new StringBuilder(
                "قيود الوجهة الملزمة طول المهمة وكل استئناف:");
        if (c.manual || c.noAi) {
            sb.append(" برمجة يدوية مش بالذكاء الاصطناعي —"
                    + " اكتب الكود بنفسك ملفاً ملفاً في محرر"
                    + " كود يدوي، وممنوع منصات البناء بالذكاء"
                    + " الاصطناعي (Replit Agent/Lovable/Base44/"
                    + "Bolt/v0) وممنوع أي زر توليد AI جوات"
                    + " المحرر.");
        }
        if (c.freeOnly) {
            sb.append(" مجانية فقط — إذا طلب دفعاً للشغل"
                    + " الأساسي وقف وبلّغ، لا تدفع ولا تجرّب"
                    + " مدفوعاً.");
        }
        if (!c.excludedIds.isEmpty()) {
            sb.append(" منصات مستبعدة لا ترجع لها أبداً بهالمهمة"
                    + " ولا كبديل: ")
                    .append(c.excludedIds.toString()).append(".");
        }
        return sb.toString();
    }
}

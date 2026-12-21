package com.teuji.mzou7agent;

import android.content.Context;

import java.util.List;
import java.util.Set;

/**
 * v9: system information answered as conversation text. These are
 * the surfaces that used to be feature cards/buttons (skills,
 * projects, saved tasks, tool catalog, platforms, installed apps);
 * now the engine answers them when asked, in chat/log.
 */
final class SystemInfo {

    private SystemInfo() {}

    static String answer(Context ctx, SystemRouter.Route route) {
        return answer(ctx, route, "");
    }

    static String answer(Context ctx, SystemRouter.Route route,
                         String raw) {
        switch (route) {
            case HELP: return SystemRouter.helpText();
            case SKILLS: return skillsText(ctx);
            case PROJECTS: return projectsText(ctx);
            case TASKS: return tasksText(ctx);
            case TOOLS: return toolsText(ctx, raw);
            case PLATFORMS: return platformsText();
            case APPS: return appsText(ctx);
            case PROJECT_MEMORY: return CoreHub.projectMemoryText(ctx);
            default: return "";
        }
    }

    static String skillsText(Context ctx) {
        List<SkillMemory.Skill> skills = SkillStore.skills(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("🧠 مهاراتي المتعلمة: ").append(skills.size())
                .append(" مهارة، و").append(SkillStore.localTasks(ctx))
                .append(" مهمة أُنجزت محلياً بدون API مقابل ")
                .append(SkillStore.apiTasks(ctx))
                .append(" احتاجت النموذج.\n");
        if (skills.isEmpty()) {
            sb.append("لسا ما تعلّمت مهارات. كل مهمة بتنجح بحفظ "
                    + "طريقتها، وتكرارها بينفّذ محلياً فوراً.");
            return sb.toString();
        }
        int shown = 0;
        for (SkillMemory.Skill s : skills) {
            if (++shown > 12) break;
            sb.append(shown).append(". ").append(s.task)
                    .append(" — نجحت ").append(s.success)
                    .append("، فشلت ").append(s.fail).append("\n");
        }
        if (skills.size() > 12) {
            sb.append("و").append(skills.size() - 12)
                    .append(" مهارة أخرى محفوظة.\n");
        }
        sb.append("لحذف وحدة: «احذف مهارة رقم 2» أو باسمها.");
        return sb.toString().trim();
    }

    static String projectsText(Context ctx) {
        return ExternalTasks.textAr(ctx);
    }

    static String tasksText(Context ctx) {
        List<CoreEngine.Task> tasks = CoreHub.savedTasks(ctx);
        if (tasks.isEmpty()) {
            return "📋 ما في مهام أدوات محفوظة بعد. اطلب مهمة مثل "
                    + "«ابحث في الانترنت عن أفضل محرك ألعاب مجاني» "
                    + "وبتنحفظ بمراحلها وسجلها.";
        }
        StringBuilder sb = new StringBuilder("📋 مهامك المحفوظة:\n");
        int shown = 0;
        for (CoreEngine.Task t : tasks) {
            if (++shown > 8) break;
            sb.append("• ").append(t.originalRequest).append("\n  ")
                    .append(t.progressAr()).append(" — ")
                    .append(t.status).append("\n");
        }
        sb.append("قل «كمّل المهمة» لاستئناف الموقوفة، أو "
                + "«وقف المهمة مؤقتاً» / «الغي المهمة» / "
                + "«امسح سجل المهام».");
        return sb.toString().trim();
    }

    static String toolsText(Context ctx) {
        return toolsText(ctx, "");
    }

    /**
     * Short grouped catalog, never a full dump. A category/name in
     * the request ("شو أدوات المونتاج؟") filters to that slice with
     * links; otherwise names by category + how to ask for detail.
     */
    static String toolsText(Context ctx, String raw) {
        Set<String> installed = PhoneTools.installedPackages(ctx);
        String q = CommandParser.normalize(raw == null ? "" : raw);
        java.util.List<ToolCatalog.Tool> filtered =
                new java.util.ArrayList<ToolCatalog.Tool>();
        for (ToolCatalog.Tool t : ToolCatalog.ALL) {
            String cat = CommandParser.normalize(t.category);
            String name = CommandParser.normalize(t.name);
            if (!q.isEmpty() && (q.contains(cat) || q.contains(name)
                    || (q.contains("مونتاج")
                        && cat.contains("مونتاج"))
                    || (q.contains("تصميم")
                        && cat.contains("تصميم"))
                    || (q.contains("برمجه")
                        && cat.contains("برمجه"))
                    || (q.contains("العاب")
                        && cat.contains("العاب")))) {
                filtered.add(t);
            }
        }
        StringBuilder sb = new StringBuilder();
        if (!filtered.isEmpty()
                && filtered.size() < ToolCatalog.ALL.size()) {
            sb.append("🧰 أدوات مطابقة (").append(filtered.size())
                    .append("):\n");
            for (ToolCatalog.Tool t : filtered) {
                sb.append("• ").append(t.name).append(" — ")
                        .append(ToolCatalog.statusArabic(t, installed))
                        .append("\n  ").append(t.whatItDoes)
                        .append("\n  ").append(t.officialUrl)
                        .append("\n");
            }
            sb.append("سمّي وحدة وبفتحها، أو قل «نزّل ")
                    .append(filtered.get(0).name)
                    .append("» لصفحة تثبيتها الرسمية.");
            return sb.toString().trim();
        }
        sb.append("🧰 أعرف ").append(ToolCatalog.ALL.size())
                .append(" أداة رسمية المصدر، مجمعة هيك:\n");
        for (String category : ToolCatalog.categories()) {
            sb.append("• ").append(category).append(": ");
            boolean first = true;
            for (ToolCatalog.Tool t
                    : ToolCatalog.byCategory(category)) {
                if (!first) sb.append("، ");
                first = false;
                sb.append(t.name);
                if (t.androidPackage != null
                        && installed.contains(t.androidPackage)) {
                    sb.append(" ✓مثبتة");
                }
            }
            sb.append("\n");
        }
        sb.append("قل «شو أدوات المونتاج؟» أو «شو أدوات البرمجة؟» "
                + "للتفاصيل والروابط، أو سمّي أداة وبفتحها، أو قل "
                + "«افتح تطبيق مونتاج» ونحوه وبنفّذ فوراً وبقلك "
                + "شو فتحت وليش.");
        return sb.toString().trim();
    }

    static String platformsText() {
        StringBuilder sb = new StringBuilder(
                "🌐 مواقع وتطبيقات إنشاء بعرفها — قل طلبك وبختار "
                        + "الأنسب وبفتحه وبشتغل جواته فوراً:\n");
        for (String category : ToolCatalog.categories()) {
            if (category.contains("نظام")) continue;
            sb.append("• ").append(category).append(": ");
            boolean first = true;
            for (ToolCatalog.Tool t
                    : ToolCatalog.byCategory(category)) {
                if ("shizuku".equals(t.id)) continue;
                if (!first) sb.append("، ");
                first = false;
                sb.append(t.name);
            }
            sb.append("\n");
        }
        sb.append("إذا سمّيت أداة بحترمها، وإذا ما سمّيت بختار "
                + "أنا الأنسب المثبت المجاني أولاً. تسجيل الدخول "
                + "والدفع والنشر بإيدك دائماً.");
        return sb.toString().trim();
    }

    static String appsText(Context ctx) {
        CommandExecutor executor = new CommandExecutor(ctx,
                new CursorOverlay(ctx),
                new CommandExecutor.StatusListener() {
                    @Override public void onStatus(String message) {}
                });
        List<CommandExecutor.InstalledApp> apps =
                executor.listInstalledApps();
        if (apps.isEmpty()) {
            return "📱 ما قدرت أقرأ قائمة التطبيقات المثبتة. "
                    + "بس قل «افتح» واسم أي تطبيق وبحاول أفتحه.";
        }
        StringBuilder sb = new StringBuilder("📱 عندك ")
                .append(apps.size()).append(" تطبيق قابل للتشغيل:\n");
        int shown = 0;
        for (CommandExecutor.InstalledApp a : apps) {
            if (++shown > 40) break;
            sb.append("• ").append(a.label).append("\n");
        }
        if (apps.size() > 40) {
            sb.append("و").append(apps.size() - 40)
                    .append(" تطبيقاً آخر. قل «افتح» واسم أي واحد.");
        }
        return sb.toString().trim();
    }

}

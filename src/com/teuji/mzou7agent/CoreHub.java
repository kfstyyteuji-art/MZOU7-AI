package com.teuji.mzou7agent;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Integration hub: the single Core AI Engine with a real tool
 * registry. Natural requests that need tools (web search, licensed
 * media, downloads, phone settings/pickers/drafts, notifications,
 * tool catalog) are planned by the model into phases over registered
 * tools, executed with approval gates, persisted as durable tasks,
 * verified, and logged for real. Creation (code/video/design/3D)
 * never happens inside the app and no creation site is opened from
 * here — that needs a destination the user names or an explicit
 * free-editor request. Long tasks run on a background thread while
 * FloatingService (a foreground service, startForeground in its
 * onCreate) keeps the process alive; without it a warning is logged.
 * Nothing fakes a result.
 */
final class CoreHub {

    interface Listener {
        void onStatus(String message);
        void onLog(String line);
        boolean confirm(String title, String message);
        void onFinished(String summary);
    }

    private static CoreEngine core;
    private static CoreEngine.Task currentTask;
    private static volatile boolean running = false;
    private static volatile Thread workerThread;
    private static volatile Context appCtx;
    private static volatile Listener activeListener;

    private CoreHub() {}

    static boolean isRunning() { return running; }

    /**
     * Requests a cooperative pause. Returns false honestly when no
     * tool task is running (nothing was paused).
     */
    static boolean pauseCurrent() {
        CoreEngine.Task t = currentTask;
        if (!running || t == null) return false;
        t.pause();
        persistControlFlag(t.id, "pause");
        return true;
    }

    /**
     * Requests cancel and interrupts the worker so a long download
     * phase stops promptly. False when nothing is running.
     */
    static boolean cancelCurrent() {
        CoreEngine.Task t = currentTask;
        if (!running || t == null) return false;
        t.cancel();
        persistControlFlag(t.id, "cancel");
        Thread w = workerThread;
        if (w != null) w.interrupt();
        return true;
    }

    // Control flags survive process death in prefs; CoreEngine's
    // task file does not store them, so they live here and are
    // re-applied to saved tasks on read.
    private static void persistControlFlag(String taskId,
                                           String flag) {
        Context ctx = appCtx;
        if (ctx == null || taskId == null) return;
        try {
            ctx.getSharedPreferences("core_control",
                    Context.MODE_PRIVATE).edit()
                    .putString(taskId, flag).apply();
        } catch (Exception ignored) {}
    }

    private static void clearControlFlag(String taskId) {
        Context ctx = appCtx;
        if (ctx == null || taskId == null) return;
        try {
            ctx.getSharedPreferences("core_control",
                    Context.MODE_PRIVATE).edit()
                    .remove(taskId).apply();
        } catch (Exception ignored) {}
    }

    private static String controlFlag(Context ctx, String taskId) {
        try {
            return ctx.getSharedPreferences("core_control",
                    Context.MODE_PRIVATE).getString(taskId, "");
        } catch (Exception e) {
            return "";
        }
    }

    /** Resumes the most recent paused durable task, if any. */
    static boolean resumeSaved(final Context ctx, final Listener listener) {
        if (running) return false;
        CoreEngine.Task paused = null;
        for (CoreEngine.Task t : savedTasks(ctx)) {
            if (t.status == CoreEngine.TaskStatus.PAUSED) {
                paused = t;
                break;
            }
        }
        if (paused == null) return false;
        final CoreEngine.Task resume = paused;
        appCtx = ctx.getApplicationContext();
        running = true;
        workerThread = new Thread(new Runnable() {
            @Override public void run() {
                String summary;
                try {
                    summary = runBlocking(ctx, resume.originalRequest,
                            listener, resume);
                } catch (Exception e) {
                    summary = "خطأ باستئناف المهمة: "
                            + (e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage());
                }
                running = false;
                workerThread = null;
                activeListener = null;
                listener.onFinished(summary);
            }
        }, "mzou7-core-resume");
        workerThread.start();
        return true;
    }

    static List<CoreEngine.Task> savedTasks(Context ctx) {
        try {
            List<CoreEngine.Task> tasks =
                    new CoreEngine.TaskStore(tasksFile(ctx)).list();
            for (CoreEngine.Task t : tasks) {
                String flag = controlFlag(ctx, t.id);
                if ("cancel".equals(flag)
                        && t.status != CoreEngine.TaskStatus.COMPLETED) {
                    t.cancelRequested = true;
                    t.status = CoreEngine.TaskStatus.CANCELLED;
                } else if ("pause".equals(flag)
                        && t.status == CoreEngine.TaskStatus.RUNNING) {
                    t.pauseRequested = true;
                    t.status = CoreEngine.TaskStatus.PAUSED;
                }
            }
            return tasks;
        } catch (Exception e) {
            return new ArrayList<CoreEngine.Task>();
        }
    }

    /** Clears saved tool-task history. Refuses while one runs. */
    static String clearSavedTasks(Context ctx) {
        if (running) {
            return "⚠️ في مهمة أدوات شغالة هلا؛ ألغيها أو استناها "
                    + "تخلص قبل مسح السجل.";
        }
        try {
            File f = tasksFile(ctx);
            int count = savedTasks(ctx).size();
            if (f.exists() && !f.delete()) {
                return "⚠️ ما قدرت أمسح ملف سجل المهام.";
            }
            ctx.getSharedPreferences("core_control",
                    Context.MODE_PRIVATE).edit().clear().apply();
            return "🗑 مسحت سجل مهام الأدوات (" + count
                    + " مهمة). مهامك الخارجية وذاكرة المشاريع "
                    + "ما انلمست.";
        } catch (Exception e) {
            return "⚠️ ما قدرت أمسح سجل المهام: " + e.getMessage();
        }
    }

    static String projectMemoryText(Context ctx) {
        try {
            CoreEngine.ProjectMemoryStore mem =
                    new CoreEngine.ProjectMemoryStore(memoryFile(ctx));
            List<CoreEngine.ProjectContext> all = mem.list();
            if (all.isEmpty()) {
                return "🧠 ذاكرة المشاريع فاضية بعد. كل مهمة أدوات "
                        + "بتخلص بينحفظ سياقها هون (الطلب والحالة "
                        + "والأدوات)، دون كلمات مرور أو مفاتيح.";
            }
            StringBuilder sb = new StringBuilder(
                    "🧠 ذاكرة المشاريع (" + all.size() + "):\n");
            int shown = 0;
            for (int i = all.size() - 1; i >= 0; i--) {
                if (++shown > 10) break;
                CoreEngine.ProjectContext pc = all.get(i);
                sb.append("• ").append(pc.name).append("\n  ")
                        .append(pc.summary);
                if (!pc.toolsUsed.isEmpty()) {
                    sb.append("\n  أدوات: ").append(pc.toolsUsed);
                }
                if (!pc.lastPoint.isEmpty()) {
                    sb.append("\n  آخر نقطة: ").append(pc.lastPoint);
                }
                sb.append("\n");
            }
            sb.append("لمسحها كلها: «امسح ذاكرة المشاريع».");
            return sb.toString().trim();
        } catch (Exception e) {
            return "⚠️ ما قدرت أقرأ ذاكرة المشاريع: "
                    + e.getMessage();
        }
    }

    static String clearProjectMemory(Context ctx) {
        try {
            File f = memoryFile(ctx);
            if (f.exists() && !f.delete()) {
                return "⚠️ ما قدرت أمسح ملف ذاكرة المشاريع.";
            }
            return "🗑 مسحت ذاكرة المشاريع كلها.";
        } catch (Exception e) {
            return "⚠️ ما قدرت أمسح ذاكرة المشاريع: "
                    + e.getMessage();
        }
    }

    private static File tasksFile(Context ctx) {
        return new File(ctx.getFilesDir(), "core_tasks.json");
    }

    private static File memoryFile(Context ctx) {
        return new File(ctx.getFilesDir(), "project_memory.json");
    }

    // ------------------------------------------------------------------
    // Routing: which natural requests belong to the tool engine
    // ------------------------------------------------------------------

    static boolean looksLikeToolTask(String raw) {
        if (raw == null) return false;
        String t = CommandParser.normalize(raw);
        String[] strong = {
                "ابحث في الانترنت", "ابحث بالانترنت", "ابحث على الانترنت",
                "ابحث في الويب", "دور في الانترنت", "اخر الاخبار",
                "اخبار اليوم", "قارن بين", "لخص لي الصفحه", "لخص الصفحه",
                "نزل لي", "حمل لي", "تنزيل ملف", "نزل الملف",
                "اشعاراتي", "الاشعارات الاخيره", "شو الاشعارات",
                "كتالوج الادوات", "ادوات رسميه", "معلومات جهازي",
                "مواصفات هاتفي", "حاله شيزوكو", "shizuku",
                "صور مرخصه",
                "وسائط مرخصه", "افتح اعدادات الواي", "افتح اعدادات البلوتوث",
                "افتح اعدادات البطاريه", "مهامي المحفوظه", "ذاكره المشاريع",
                "ما هو", "من هو", "اشرح لي", "عرفني على"
        };
        for (String s : strong) {
            if (t.contains(CommandParser.normalize(s))) return true;
        }
        return false;
    }


    // ------------------------------------------------------------------
    // Tool registry (real executors)
    // ------------------------------------------------------------------

    private static synchronized CoreEngine core(final Context ctx) {
        appCtx = ctx.getApplicationContext();
        if (core != null) return core;
        core = new CoreEngine();
        CoreEngine.ToolRegistry r = core.registry();

        r.register(new CoreEngine.Tool("web_search", "بحث الويب",
                "يبحث في الإنترنت ويرجع نتائج بمصادرها وروابطها",
                Arrays.asList(CoreEngine.Field.req("query",
                        CoreEngine.FieldType.STRING)), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) throws Exception {
                        String q = str(in, "query");
                        List<WebTools.Result> rs = WebTools.search(q, 6);
                        if (rs.isEmpty()) {
                            return CoreEngine.ToolResult.fail(
                                    "ما لقيت نتائج بحث عن: " + q);
                        }
                        StringBuilder sb = new StringBuilder();
                        sb.append("نتائج البحث عن «").append(q).append("»:\n");
                        for (WebTools.Result x : rs) {
                            sb.append("• ").append(x.title)
                                    .append(" (").append(x.source).append(")\n")
                                    .append(x.snippet).append("\n")
                                    .append(x.url).append("\n");
                        }
                        return CoreEngine.ToolResult.ok(sb.toString().trim());
                    }
                }));

        r.register(new CoreEngine.Tool("fetch_page", "قراءة صفحة ويب",
                "يجلب صفحة ويستخرج نصها المقروء",
                Arrays.asList(CoreEngine.Field.req("url",
                        CoreEngine.FieldType.STRING)), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) throws Exception {
                        WebTools.Page p = WebTools.fetchPage(
                                str(in, "url"), 6000);
                        return CoreEngine.ToolResult.ok(
                                "📄 " + p.title + "\n" + p.url + "\n\n"
                                        + p.text);
                    }
                }));

        r.register(new CoreEngine.Tool("media_search", "وسائط مرخصة",
                "يبحث صوراً/فيديو مرخصة من Wikimedia/Openverse مع الترخيص والإسناد",
                Arrays.asList(CoreEngine.Field.req("query",
                        CoreEngine.FieldType.STRING)), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) throws Exception {
                        List<WebTools.Media> ms =
                                WebTools.searchMedia(str(in, "query"), 8);
                        if (ms.isEmpty()) {
                            return CoreEngine.ToolResult.fail(
                                    "ما لقيت وسائط مرخصة لهذا البحث.");
                        }
                        StringBuilder sb = new StringBuilder(
                                "وسائط مرخصة (استخدمها مع ذكر الإسناد):\n");
                        for (WebTools.Media m : ms) {
                            sb.append("• ").append(m.title)
                                    .append(" [").append(m.kind).append("] ")
                                    .append(m.license)
                                    .append(m.attribution.isEmpty() ? ""
                                            : " — " + m.attribution)
                                    .append("\n").append(m.fileUrl)
                                    .append("\n");
                        }
                        return CoreEngine.ToolResult.ok(sb.toString().trim());
                    }
                }));

        r.register(new CoreEngine.Tool("download_file", "تنزيل ملف",
                "ينزّل ملفاً من رابط رسمي بعد موافقة المستخدم ويفحص حجمه وبصمته",
                Arrays.asList(
                        CoreEngine.Field.req("url",
                                CoreEngine.FieldType.STRING),
                        CoreEngine.Field.opt("name",
                                CoreEngine.FieldType.STRING)), true,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) throws Exception {
                        String url = str(in, "url");
                        String name = str(in, "name");
                        String block = WebTools.downloadBlockReason(
                                url, name.isEmpty() ? url : name,
                                null);
                        if (block != null) {
                            return CoreEngine.ToolResult.fail(block);
                        }
                        if (name.isEmpty()) {
                            name = url.substring(url.lastIndexOf('/') + 1);
                            int q = name.indexOf('?');
                            if (q > 0) name = name.substring(0, q);
                            if (name.isEmpty()) name = "download.bin";
                        }
                        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
                        File dir = new File(ctx.getExternalFilesDir(
                                android.os.Environment.DIRECTORY_DOWNLOADS),
                                "MZOU7");
                        if (!dir.exists()) dir.mkdirs();
                        File dest = new File(dir, name);
                        String expected =
                                WebTools.expectedTypePrefixFor(name, url);
                        WebTools.Download d = WebTools.download(url,
                                dest.getAbsolutePath(),
                                200L * 1024 * 1024, expected);
                        CoreEngine.Verifier.Report rep =
                                new CoreEngine.Verifier.Report();
                        CoreEngine.Verifier.checkFileNonEmpty(rep,
                                "الملف المنزّل", dest, true);
                        CoreEngine.Verifier.checkFileSha256(rep,
                                "بصمة الملف", dest, d.sha256, true);
                        return CoreEngine.ToolResult.ok(
                                "⬇️ نزّلته: " + dest.getAbsolutePath()
                                        + "\nالحجم: " + d.sizeBytes
                                        + " بايت، النوع المعلن: "
                                        + (d.contentType.isEmpty()
                                                ? "غير معلن"
                                                : d.contentType)
                                        + "\nSHA-256: " + d.sha256
                                        + "\nفحوصات فعلية انعملت: "
                                        + rep.summaryAr());
                    }
                }));

        r.register(new CoreEngine.Tool("open_settings", "فتح إعدادات",
                "يفتح صفحة إعدادات أندرويد محددة",
                Arrays.asList(CoreEngine.Field.req("key",
                        CoreEngine.FieldType.STRING)), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a = PhoneTools.openSettings(
                                ctx, str(in, "key"));
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));

        r.register(new CoreEngine.Tool("notifications_read",
                "قراءة الإشعارات",
                "يقرأ آخر الإشعارات إن فعّل المستخدم إذن قراءة الإشعارات بنفسه",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        if (!NotificationReaderService.isEnabled(ctx)) {
                            return CoreEngine.ToolResult.fail(
                                    "قراءة الإشعارات غير مفعّلة. فعّلها "
                                            + "بنفسك من: الإعدادات ← "
                                            + "الإشعارات ← وصول الإشعارات "
                                            + "← MZOU/7 AI. "
                                            + NotificationReaderService
                                            .PRIVACY_TEXT_ARABIC);
                        }
                        List<NotificationReaderService.Entry> recent =
                                NotificationReaderService.recent(ctx);
                        if (recent.isEmpty()) {
                            return CoreEngine.ToolResult.ok(
                                    "ما في إشعارات محفوظة بعد.");
                        }
                        StringBuilder sb = new StringBuilder(
                                "آخر الإشعارات:\n");
                        for (NotificationReaderService.Entry s : recent) {
                            sb.append("• ").append(s.summaryArabic())
                                    .append("\n");
                        }
                        // Full text goes to the live chat only; the
                        // stored task result is redacted so raw
                        // notification text never lands in
                        // core_tasks.json.
                        Listener live = activeListener;
                        if (live != null) {
                            live.onLog(sb.toString().trim());
                        }
                        return CoreEngine.ToolResult.ok(
                                "قرأت " + recent.size()
                                        + " إشعاراً وعرضتها فوق "
                                        + "بالمحادثة. نص الإشعارات "
                                        + "محجوب من سجل المهام "
                                        + "المحفوظ للخصوصية.");
                    }
                }));

        r.register(new CoreEngine.Tool("tools_catalog", "كتالوج الأدوات",
                "يعرض أدوات رسمية المصدر وحالة تثبيتها وتوافقها مع الجهاز",
                Arrays.asList(CoreEngine.Field.opt("query",
                        CoreEngine.FieldType.STRING)), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        String q = str(in, "query");
                        List<ToolCatalog.Tool> tools = q.isEmpty()
                                ? ToolCatalog.ALL
                                : ToolCatalog.search(q);
                        java.util.Set<String> installed =
                                PhoneTools.installedPackages(ctx);
                        StringBuilder sb = new StringBuilder(
                                "أدوات رسمية المصدر:\n");
                        for (ToolCatalog.Tool t : tools) {
                            sb.append("• ").append(t.name).append(" — ")
                                    .append(ToolCatalog.statusArabic(
                                            t, installed))
                                    .append("\n").append(t.officialUrl)
                                    .append("\n");
                        }
                        return CoreEngine.ToolResult.ok(sb.toString().trim());
                    }
                }));

        r.register(new CoreEngine.Tool("device_info", "معلومات الجهاز",
                "يعرض مواصفات الهاتف الحقيقية وحالة Shizuku/ADB",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        return CoreEngine.ToolResult.ok(
                                PhoneTools.deviceInfo(ctx).summaryArabic()
                                        + "\n\n"
                                        + PhoneTools.shizukuStatus(ctx)
                                        .summaryArabic());
                    }
                }));

        r.register(new CoreEngine.Tool("uninstall_app", "إلغاء تثبيت تطبيق",
                "يطلب إلغاء تثبيت تطبيق بعد موافقة المستخدم وتأكيد النظام",
                Arrays.asList(CoreEngine.Field.req("package",
                        CoreEngine.FieldType.STRING)), true,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a =
                                PhoneTools.requestUninstall(ctx,
                                        str(in, "package"));
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));

        registerPhoneTools(r, ctx);
        return core;
    }

    /**
     * Phone tools wired for real: pickers and APK install need an
     * Activity, so they open MainActivity with a phone_command extra
     * and the result lands in chat there — the tool result says
     * exactly that instead of claiming completion.
     */
    private static void registerPhoneTools(CoreEngine.ToolRegistry r,
                                           final Context ctx) {
        String[][] pickers = {
                {"pick_file", "اختيار ملف", PhoneTools.CMD_PICK_FILE},
                {"pick_image", "اختيار صورة", PhoneTools.CMD_PICK_IMAGE},
                {"pick_video", "اختيار فيديو", PhoneTools.CMD_PICK_VIDEO},
                {"pick_folder", "اختيار مجلد", PhoneTools.CMD_PICK_FOLDER},
                {"install_apk", "تثبيت APK مفحوص",
                        PhoneTools.CMD_INSTALL_APK},
        };
        for (final String[] row : pickers) {
            r.register(new CoreEngine.Tool(row[0], row[1],
                    "يفتح منتقي النظام من التطبيق الرئيسي؛ المستخدم "
                            + "يختار بنفسه والنتيجة تظهر بالمحادثة. "
                            + "تثبيت APK يفحص الملف ويطلب موافقة "
                            + "صريحة قبل مثبّت النظام",
                    new ArrayList<CoreEngine.Field>(),
                    PhoneTools.CMD_INSTALL_APK.equals(row[2]),
                    new CoreEngine.ToolExecutor() {
                        @Override public CoreEngine.ToolResult execute(
                                Map<String, Object> in) {
                            return openMainForPhone(ctx, row[2]);
                        }
                    }));
        }

        r.register(new CoreEngine.Tool("app_info", "معلومات تطبيق",
                "يعرض معلومات تطبيق مثبت بالاسم ويطلب فتح صفحة "
                        + "معلوماته بالنظام",
                Arrays.asList(CoreEngine.Field.req("name",
                        CoreEngine.FieldType.STRING)), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a =
                                PhoneTools.appInfoByName(ctx,
                                        str(in, "name"));
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));

        r.register(new CoreEngine.Tool("force_stop_app",
                "إيقاف قسري (بصدق)",
                "يشرح أن الإيقاف القسري غير متاح دون صلاحية خاصة "
                        + "ويطلب فتح صفحة معلومات التطبيق حيث يضغط "
                        + "المستخدم زر الإيقاف القسري بنفسه",
                Arrays.asList(CoreEngine.Field.req("name",
                        CoreEngine.FieldType.STRING)), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a =
                                PhoneTools.forceStopByName(ctx,
                                        str(in, "name"));
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));

        r.register(new CoreEngine.Tool("shizuku_steps",
                "خطوات Shizuku",
                "يعرض حالة Shizuku الحقيقية وخطوات تفعيله الصادقة",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        return CoreEngine.ToolResult.ok(
                                PhoneTools.shizukuStatus(ctx)
                                        .summaryArabic() + "\n\n"
                                        + PhoneTools.SHIZUKU_STEPS_ARABIC);
                    }
                }));

        r.register(new CoreEngine.Tool("shizuku_open", "فتح Shizuku",
                "يطلب فتح تطبيق Shizuku إن كان مثبتاً",
                new ArrayList<CoreEngine.Field>(), false,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a =
                                PhoneTools.openShizukuApp(ctx);
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));

        r.register(new CoreEngine.Tool("share_text", "مشاركة نص",
                "يطلب فتح قائمة مشاركة النظام بنص؛ المستخدم يختار "
                        + "ويرسل بنفسه",
                Arrays.asList(CoreEngine.Field.req("text",
                        CoreEngine.FieldType.STRING)), true,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a =
                                PhoneTools.shareText(ctx, str(in, "text"));
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));

        r.register(new CoreEngine.Tool("sms_draft", "مسودة SMS",
                "يجهّز مسودة رسالة SMS لرقم؛ المستخدم يراجع ويرسل "
                        + "بنفسه، لا إرسال تلقائي",
                Arrays.asList(
                        CoreEngine.Field.req("number",
                                CoreEngine.FieldType.STRING),
                        CoreEngine.Field.opt("body",
                                CoreEngine.FieldType.STRING)), true,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a =
                                PhoneTools.openSmsDraft(ctx,
                                        str(in, "number"),
                                        str(in, "body"));
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));

        r.register(new CoreEngine.Tool("dial_draft", "مسودة اتصال",
                "يجهّز الرقم بشاشة الاتصال؛ المستخدم يضغط اتصال "
                        + "بنفسه",
                Arrays.asList(CoreEngine.Field.req("number",
                        CoreEngine.FieldType.STRING)), true,
                new CoreEngine.ToolExecutor() {
                    @Override public CoreEngine.ToolResult execute(
                            Map<String, Object> in) {
                        PhoneTools.ActionResult a =
                                PhoneTools.openDialDraft(ctx,
                                        str(in, "number"));
                        return a.ok ? CoreEngine.ToolResult.ok(a.arabic)
                                : CoreEngine.ToolResult.fail(a.arabic);
                    }
                }));
    }

    private static CoreEngine.ToolResult openMainForPhone(
            Context ctx, String command) {
        try {
            Intent i = new Intent(ctx, MainActivity.class);
            i.putExtra("phone_command", command);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return CoreEngine.ToolResult.ok(
                    "طلبت فتح التطبيق الرئيسي لتنفيذ «" + command
                            + "» من الشاشة: اختر بنفسك هناك، "
                            + "والنتيجة بتظهر بالمحادثة. هاي الخطوة "
                            + "ما اكتملت بعد بانتظار اختيارك.");
        } catch (Exception e) {
            return CoreEngine.ToolResult.fail(
                    "ما قدرت أطلب فتح التطبيق الرئيسي: "
                            + e.getMessage());
        }
    }

    private static String str(Map<String, Object> in, String key) {
        Object v = in == null ? null : in.get(key);
        return v == null ? "" : String.valueOf(v).trim();
    }

    // ------------------------------------------------------------------
    // Planning + execution
    // ------------------------------------------------------------------

    static void run(final Context ctx, final String task,
                    final Listener listener) {
        if (running) {
            listener.onFinished("في مهمة أدوات شغالة هلا. "
                    + "قل «وقف المهمة» أو استناها تخلص.");
            return;
        }
        appCtx = ctx.getApplicationContext();
        running = true;
        workerThread = new Thread(new Runnable() {
            @Override public void run() {
                String summary;
                try {
                    summary = runBlocking(ctx, task, listener, null);
                } catch (Exception e) {
                    summary = "خطأ بمحرك الأدوات: "
                            + (e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage())
                            + ". طلبك محفوظ، جرّب إعادة المحاولة.";
                }
                running = false;
                workerThread = null;
                activeListener = null;
                listener.onFinished(summary);
            }
        }, "mzou7-core");
        workerThread.start();
    }

    private static String runBlocking(Context ctx, String task,
                                      final Listener listener,
                                      CoreEngine.Task existing)
            throws Exception {
        appCtx = ctx.getApplicationContext();
        activeListener = listener;
        if (existing != null) clearControlFlag(existing.id);
        if (!FloatingService.isRunning()) {
            listener.onLog("⚠️ الفقاعة/الخدمة الأمامية مو شغالة؛ "
                    + "المهمة بتشتغل بخيط خلفي وقد يوقفها النظام "
                    + "إذا سكّرت التطبيق. شغّل الفقاعة لمهام طويلة.");
        }
        final CoreEngine engine = core(ctx);
        CoreEngine.Task t = existing;
        if (t == null) {
            listener.onStatus("🧠 بفكّر وبخطط: " + task);
            List<CoreEngine.Phase> phases = plan(ctx, engine, task, listener);
            if (phases.isEmpty()) {
                return "ما قدرت أحوّل الطلب لخطة أدوات. جرّب تصيغه أوضح، "
                        + "مثال: «ابحث في الانترنت عن أفضل محرك ألعاب مجاني "
                        + "وقارن بينهم».";
            }
            t = engine.taskEngine().createTask(task, phases);
        } else {
            t.pauseRequested = false;
            t.cancelRequested = false;
            listener.onStatus("▶️ بستأنف المهمة من آخر مرحلة: " + task);
        }
        currentTask = t;
        final CoreEngine.TaskStore store =
                new CoreEngine.TaskStore(tasksFile(ctx));
        store.upsert(t);
        listener.onLog("📋 خطة من " + t.phases.size() + " مرحلة:");
        for (CoreEngine.Phase p : t.phases) {
            listener.onLog("• " + p.description + " [" + p.toolId + "]");
        }
        CoreEngine.TaskStatus status = engine.runTask(t,
                new CoreEngine.ApprovalGate() {
                    @Override public boolean approve(CoreEngine.Tool tool,
                            Map<String, Object> input,
                            CoreEngine.Task task2,
                            CoreEngine.Phase phase) {
                        return listener.confirm("موافقة مطلوبة",
                                approvalMessage(tool, input,
                                        phase.description));
                    }
                },
                new CoreEngine.TaskListener() {
                    @Override public void onEngineState(
                            CoreEngine.EngineState s, CoreEngine.Task task2,
                            CoreEngine.Phase phase) {
                        listener.onStatus(s.labelAr
                                + (phase == null ? ""
                                : ": " + phase.description));
                    }
                    @Override public void onLog(CoreEngine.Task task2,
                                                String line) {
                        listener.onLog(line);
                        try { store.upsert(task2); } catch (Exception ignored) {}
                    }
                });
        store.upsert(t);
        // Project memory: context + outcome, no sensitive fields.
        try {
            CoreEngine.ProjectMemoryStore mem =
                    new CoreEngine.ProjectMemoryStore(memoryFile(ctx));
            CoreEngine.ProjectContext pc =
                    new CoreEngine.ProjectContext(task);
            pc.summary = "حالة المهمة: " + status
                    + "، مراحل: " + t.phases.size();
            pc.lastPoint = t.progressAr();
            for (CoreEngine.Phase p : t.phases) {
                if (!pc.toolsUsed.contains(p.toolId)) {
                    pc.toolsUsed.add(p.toolId);
                }
                if (p.error != null && !p.error.isEmpty()) {
                    pc.errors.add(new CoreEngine.ErrorFix(
                            p.error, p.usedFallback
                            ? "نجح البديل " + p.fallbackToolId
                            : "راجع السجل"));
                }
            }
            mem.save(pc, false);
        } catch (Exception ignored) {}

        StringBuilder sb = new StringBuilder();
        for (CoreEngine.Phase p : t.phases) {
            if (p.result != null && !p.result.trim().isEmpty()) {
                sb.append(p.result.trim()).append("\n\n");
            }
            if (p.error != null && !p.error.trim().isEmpty()
                    && !p.isComplete()) {
                sb.append("⚠️ ").append(p.description).append(": ")
                        .append(p.error.trim()).append("\n\n");
            }
        }
        clearControlFlag(t.id);
        activeListener = null;
        if (status == CoreEngine.TaskStatus.COMPLETED) {
            sb.append("✅ خلصت مراحل المهمة (")
                    .append(t.doneCount()).append("/")
                    .append(t.phases.size())
                    .append(") والمهمة محفوظة بسجل المهام. "
                            + "التحقق الفعلي لكل مرحلة مذكور "
                            + "بنتيجتها فوق، ما في تحقق إضافي "
                            + "ادّعيه.");
        } else if (status == CoreEngine.TaskStatus.PAUSED) {
            sb.append("⏸ المهمة موقوفة ومحفوظة؛ قل «كمّل المهمة» "
                    + "للاستئناف من آخر مرحلة.");
        } else if (status == CoreEngine.TaskStatus.CANCELLED) {
            sb.append("🛑 أُلغيت المهمة وحُفظ سجلها.");
        } else {
            sb.append("⚠️ ما اكتملت المهمة. السجل فوق يبين وين وقفت، "
                    + "وطلبك محفوظ لإعادة المحاولة.");
        }
        currentTask = null;
        return sb.toString().trim();
    }

    /**
     * Approval dialog body. Downloads show the full URL, domain and
     * expected size/type from a HEAD check when known; blocked
     * downloads (http/private/executable) say so before any fetch.
     */
    static String approvalMessage(CoreEngine.Tool tool,
                                  Map<String, Object> input,
                                  String description) {
        StringBuilder sb = new StringBuilder();
        sb.append("الأداة «").append(tool.nameAr)
                .append("» تحتاج موافقتك قبل التنفيذ.\n")
                .append(description == null ? "" : description);
        if ("download_file".equals(tool.id)) {
            String url = str(input, "url");
            String name = str(input, "name");
            sb.append("\n\nالرابط الكامل: ").append(url)
                    .append("\nالنطاق: ")
                    .append(WebTools.hostOf(url) == null
                            ? "غير معروف" : WebTools.hostOf(url));
            String block = WebTools.downloadBlockReason(url,
                    name.isEmpty() ? url : name, null);
            if (block != null) {
                sb.append("\n⛔ ").append(block);
                return sb.toString();
            }
            try {
                WebTools.HeadInfo h = WebTools.headInfo(url);
                sb.append("\nالحجم المتوقع: ")
                        .append(h.sizeBytes >= 0
                                ? PhoneTools.formatBytes(h.sizeBytes)
                                : "غير معروف من الخادم")
                        .append("\nالنوع المعلن: ")
                        .append(h.contentType.isEmpty()
                                ? "غير معلن" : h.contentType);
                if (!h.finalUrl.equals(url)) {
                    sb.append("\nالرابط النهائي بعد التحويل: ")
                            .append(h.finalUrl);
                }
            } catch (Exception e) {
                sb.append("\nالحجم المتوقع: غير معروف (فحص الرابط "
                        + "فشل: ").append(e.getMessage()).append(")");
            }
            sb.append("\nبينزّل فقط إذا وافقت، وبفحص النوع "
                    + "الفعلي والحجم والبصمة بعد التنزيل.");
        } else if ("uninstall_app".equals(tool.id)) {
            sb.append("\n\nالحزمة: ").append(str(input, "package"))
                    .append("\nالنظام بيطلب تأكيدك النهائي كمان.");
        } else if ("sms_draft".equals(tool.id)
                || "dial_draft".equals(tool.id)) {
            sb.append("\n\nالرقم: ").append(str(input, "number"));
            String body = str(input, "body");
            if (!body.isEmpty()) {
                sb.append("\nالنص: ").append(body);
            }
            sb.append("\nمسودة فقط؛ الإرسال/الاتصال بضغطتك أنت.");
        } else if ("share_text".equals(tool.id)) {
            sb.append("\n\nالنص: ").append(str(input, "text"));
        } else if ("install_apk".equals(tool.id)) {
            sb.append("\n\nبتختار ملف APK بنفسك، وبنفحص اسمه "
                    + "وحزمته وإصداره ونعرضهم عليك قبل مثبّت "
                    + "النظام. ثبّت فقط من مصدر تثق به.");
        }
        return sb.toString();
    }

    /** Model plans phases over registered tools; keyword fallback. */
    private static List<CoreEngine.Phase> plan(Context ctx,
            CoreEngine engine, String task, Listener listener) {
        List<CoreEngine.Phase> phases = new ArrayList<CoreEngine.Phase>();
        try {
            String system = PlatformSettings.systemPrompt(ctx)
                    + "\nأنت مخطط وكيل أندرويد. حوّل طلب المستخدم "
                    + "إلى خطة مراحل باستخدام الأدوات التالية فقط:\n"
                    + engine.describeToolsForModel()
                    + "\nأعد JSON فقط بهذا الشكل: "
                    + "{\"phases\":[{\"description\":\"...\","
                    + "\"tool\":\"id\",\"input\":{...}}]} "
                    + "بحد أقصى 4 مراحل. لا تخترع أدوات. "
                    + "للبحث web_search ثم fetch_page عند الحاجة، "
                    + "وللتنزيل download_file برابط https رسمي من "
                    + "نتائج البحث فقط (ممنوع APK/تنفيذي/http). "
                    + "الإنشاء الخارجي (برمجة/مونتاج/تصميم) خارج "
                    + "أدواتك هنا؛ المحرك بيختار الأداة الخارجية "
                    + "المناسبة وبيفتحها فوراً في مسار الشغل.";
            ModelAi.Result res = ModelAi.generate(ctx, system, task,
                    new ModelAi.Listener() {
                        @Override public void onChunk(String chunk) {}
                        @Override public void onStage(String stage) {}
                        @Override public boolean cancelled() {
                            return false;
                        }
                    });
            if (res != null && res.text != null
                    && !res.text.trim().isEmpty()) {
                Map<String, Object> obj =
                        Json.parseFirstObject(res.text);
                Object arr = obj == null ? null : obj.get("phases");
                if (arr instanceof List) {
                    for (Object o : (List<?>) arr) {
                        if (!(o instanceof Map)) continue;
                        @SuppressWarnings("unchecked")
                        Map<String, Object> m = (Map<String, Object>) o;
                        String tool = Json.str(m, "tool");
                        String desc = Json.str(m, "description");
                        Object input = m.get("input");
                        @SuppressWarnings("unchecked")
                        Map<String, Object> in = input instanceof Map
                                ? (Map<String, Object>) input
                                : new LinkedHashMap<String, Object>();
                        CoreEngine.ValidationResult v =
                                engine.registry().validate(tool, in);
                        if (v.ok) {
                            phases.add(new CoreEngine.Phase(
                                    desc.isEmpty() ? tool : desc, tool, in)
                                    .withMaxAttempts(2));
                        } else {
                            listener.onLog("تجاهلت مرحلة غير صالحة ("
                                    + tool + "): " + v.errorAr);
                        }
                        if (phases.size() >= 4) break;
                    }
                }
                if (!phases.isEmpty()) {
                    listener.onLog("🧠 خططت بـ" + res.providerLabel
                            + " (" + res.model + ") بـ"
                            + String.format("%.1f", res.seconds)
                            + " ثانية.");
                    return phases;
                }
            }
        } catch (Exception e) {
            listener.onLog("التخطيط بالنموذج تعذّر ("
                    + e.getMessage() + ")، بجرّب خطة محلية.");
        }
        return keywordPlan(task);
    }

    private static List<CoreEngine.Phase> keywordPlan(String task) {
        List<CoreEngine.Phase> phases = new ArrayList<CoreEngine.Phase>();
        String t = CommandParser.normalize(task);
        Map<String, Object> in = new LinkedHashMap<String, Object>();
        PhoneTools.PhoneCommand phone = PhoneTools.parseCommand(task);
        if (phone != null) {
            String toolId = phone.kind;
            if (PhoneTools.CMD_APP_INFO.equals(phone.kind)
                    || PhoneTools.CMD_FORCE_STOP.equals(phone.kind)) {
                in.put("name", phone.arg);
                toolId = PhoneTools.CMD_APP_INFO.equals(phone.kind)
                        ? "app_info" : "force_stop_app";
            } else if (PhoneTools.CMD_SHARE_TEXT.equals(phone.kind)) {
                in.put("text", phone.arg);
            } else if (PhoneTools.CMD_SMS_DRAFT.equals(phone.kind)) {
                in.put("number", phone.number);
                in.put("body", phone.arg);
            } else if (PhoneTools.CMD_DIAL_DRAFT.equals(phone.kind)) {
                in.put("number", phone.number);
            } else if (PhoneTools.CMD_SHIZUKU_STEPS.equals(phone.kind)) {
                toolId = "shizuku_steps";
            } else if (PhoneTools.CMD_SHIZUKU_OPEN.equals(phone.kind)) {
                toolId = "shizuku_open";
            }
            phases.add(new CoreEngine.Phase("أداة هاتف: " + toolId,
                    toolId, in));
        } else if (t.contains("اشعارات")) {
            phases.add(new CoreEngine.Phase("قراءة الإشعارات",
                    "notifications_read", in));
        } else if (t.contains("ادوات") || t.contains("كتالوج")) {
            in.put("query", "");
            phases.add(new CoreEngine.Phase("عرض كتالوج الأدوات",
                    "tools_catalog", in));
        } else if (t.contains("جهازي") || t.contains("مواصفات")
                || t.contains("شيزوكو")) {
            phases.add(new CoreEngine.Phase("فحص الجهاز وShizuku",
                    "device_info", in));
        } else if (t.contains("مرخصه")) {
            in.put("query", task);
            phases.add(new CoreEngine.Phase("بحث وسائط مرخصة",
                    "media_search", in));
        } else {
            in.put("query", task);
            phases.add(new CoreEngine.Phase("بحث الويب",
                    "web_search", in).withMaxAttempts(2));
        }
        return phases;
    }
}

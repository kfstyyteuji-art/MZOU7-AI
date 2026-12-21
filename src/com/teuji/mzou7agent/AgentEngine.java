package com.teuji.mzou7agent;

import android.content.Context;
import android.graphics.Point;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The general AI agent (v4: fast + learning).
 *
 * Speed, after the user reported v3 "يطول كثير":
 *  - Learned skills and simple clear tasks run LOCALLY at once, no API.
 *  - Compound tasks start their obvious first step (opening the named
 *    app) locally while the model plans the rest.
 *  - Each API call returns a PLAN of up to 5 expected actions, executed
 *    locally with light verification between them; the model is called
 *    again only when the plan ends, a check fails, or the screen is
 *    unexpected. Sensitive actions cut the plan for confirmation.
 *  - Small payloads: ≤60-element compact digest, screenshot only when
 *    the tree is poor (540px/JPEG55), app list in the first call only,
 *    one-line history, short system prompt, thinking disabled, fastest
 *    Flash model, smart waits (poll for screen change, not fixed sleep).
 *  - Every API call's measured seconds are shown in the step log.
 *
 * Learning: each successful task is stored as a skill (see
 * SkillMemory) so repeats run locally without touching the Gemini
 * free-tier quota. This is experience memory that grows with use —
 * not training an LLM from scratch on the phone, and not self-editing
 * code; the UI/README say so plainly.
 */
final class AgentEngine {

    interface Listener {
        void onStatus(String message);
        void onLog(String line);
        boolean confirm(String title, String message);
        String askUser(String question);
        void beforeScreenshot();
        void afterScreenshot();
        /** Checkpoint: current step, saved into the durable job. */
        void onProgress(String step);
        /** summary = spoken/shown result ("" if none). */
        void onFinished(String summary);
    }

    // v14: work runs in segments and continues while it makes
    // progress — no arbitrary step/time cutoff stops it suddenly.
    // A segment with no progress ends retryable (alternative
    // tool/model), and loop/sensitive/user-stop guards remain.
    private static final int SEGMENT_ROUNDS = 12;
    private static final int SEGMENT_ACTIONS = 30;

    private final Context context;
    private final CursorOverlay cursors;
    private final CommandExecutor launcher;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile boolean stopped = true;
    private volatile int generation = 0;
    private volatile int activeGen = 0;
    private Thread thread;

    // Per-task state (agent thread only).
    private final List<AgentProtocol.Action> executed =
            new ArrayList<AgentProtocol.Action>();
    private final List<String> history = new ArrayList<String>();
    private List<CommandExecutor.InstalledApp> appsCache;
    private String mainPkg = "";
    private String mainAppLabel = "";
    private int actionCount = 0;
    /** Original user task, for the creation-destination guard. */
    private volatile String currentTaskText = "";
    /** Screen fingerprint the user already acknowledged as sensitive. */
    private String sensitiveAckedFingerprint = "";
    /** Times the model claimed done with nothing executed/verified. */
    private int unverifiedDone = 0;
    // v18 resilience: last target app + reopen attempts.
    private String lastTargetPkg = "";
    private int reopenAttempts = 0;
    // v20: binding montage checklist for video tasks (null else).
    private MontageChecklist montage;
    private int montageDoneBlocks = 0;
    // v27 calm UI analysis: last analysed screen, so a changed
    // screen/app is re-analysed and announced before any tap.
    private String lastAnalysisPkg = "";
    private String lastAnalysisFp = "";

    AgentEngine(Context context, CursorOverlay cursors,
                CommandExecutor launcher, Listener listener) {
        this.context = context.getApplicationContext();
        this.cursors = cursors;
        this.launcher = launcher;
        this.listener = listener;
    }

    boolean isRunning() {
        return !stopped;
    }

    /**
     * Immediate stop (v10): flag + interrupt the agent thread +
     * disconnect in-flight provider requests. Previously stop() only
     * set a flag a 45s socket read ignored, so "stop" could lag
     * almost a minute while the request (and its screenshot) flew.
     */
    void stop() {
        stopped = true;
        OpenAiClient.cancelActive();
        GeminiClient.cancelActive();
        Thread t = thread;
        if (t != null) t.interrupt();
    }

    private boolean stopped(int gen) {
        return stopped || gen != generation;
    }

    void start(final String task) {
        // A previous task must be fully stopped first: its thread
        // checks the generation, but an in-flight tap/HTTP call
        // could otherwise land inside the new task (v10).
        if (thread != null && thread.isAlive() && !stopped) {
            stop();
        }
        stopped = false;
        final int gen = ++generation;
        activeGen = gen;
        // Instant feedback: cursors + status before any thinking.
        status("⚡ استلمت المهمة، بنفّذ…");
        log("🎯 مهمة: " + task);
        cursors.showSearching();
        thread = new Thread(new Runnable() {
            @Override public void run() {
                String summary = "";
                try {
                    summary = runLoop(task, gen);
                } catch (Exception e) {
                    log("⚠️ صار خطأ غير متوقع ووقفت المهمة بأمان.");
                    status("⚠️ وقفت المهمة بسبب خطأ. جرّب تاني.");
                    summary = "وقفت المهمة بسبب خطأ.";
                } finally {
                    if (gen == generation) {
                        stopped = true;
                        cursors.hide();
                        listener.onFinished(summary == null ? "" : summary);
                    }
                }
            }
        }, "mzou7-agent");
        thread.start();
    }

    // ------------------------------------------------------------------
    // Main flow: skill → local → local prefix → model plans
    // ------------------------------------------------------------------

    private String runLoop(String task, int gen) {
        currentTaskText = task == null ? "" : task;
        executed.clear();
        history.clear();
        appsCache = null;
        mainPkg = "";
        mainAppLabel = "";
        actionCount = 0;
        sensitiveAckedFingerprint = "";
        unverifiedDone = 0;
        montage = MontageChecklist.isMontageTask(task)
                ? MontageChecklist.forTask(task) : null;
        montageDoneBlocks = 0;
        if (montage != null) {
            log("🎬 " + montage.progressAr());
        }
        // v20: arrows follow each keyboard كبسة visibly.
        MassKeyboardService.setKeyListener(
                new MassKeyboardService.KeyListener() {
                    @Override public void onAgentKey(String key,
                            int centerX, int centerY) {
                        cursors.setTarget(centerX, centerY);
                    }
                });

        String currentPkg = currentPackage();

        // 1) Learned skill: strong match replays locally, no API at all.
        SkillMemory.Match match = SkillStore.bestMatch(context, task, currentPkg);
        SkillMemory.Skill partialSkill = null;
        if (match != null && match.score >= SkillMemory.STRONG_MATCH) {
            log("🧠⚡ لقيت مهارة متعلمة من قبل (تطابق "
                    + Math.round(match.score * 100)
                    + "٪) — بنفّذها محلياً بدون ما أستهلك من حدّ المزودين المجانيين.");
            status("⚡ بنفّذ من ذاكرتي المتعلمة…");
            String failNote = replaySkill(match.skill, gen);
            if (stopped(gen)) return "أوقفت المهمة.";
            if (failNote == null) {
                SkillStore.recordResult(context, match.skill.id, true);
                SkillStore.countLocal(context);
                String summary = "خلصت من ذاكرتي المتعلمة، بدون إنترنت "
                        + "ولا استهلاك API.";
                log("✅ " + summary);
                status("✅ " + summary);
                return summary;
            }
            SkillStore.recordResult(context, match.skill.id, false);
            log("↻ المهارة المتعلمة وقفت عند: " + failNote
                    + " — بكمّل بالوكيل العام من هون وبحدّث المهارة.");
            history.add("نفّذت جزءاً من مهارة متعلمة ووقفت عند: " + failNote);
            partialSkill = match.skill;
        } else if (match != null) {
            partialSkill = match.skill;
        }

        // 2) Simple clear task: fully local, instant. (Skipped when a
        //    skill replay already executed a prefix, to avoid repeats.)
        if (executed.isEmpty() && tryLocalTask(task, gen)) {
            if (stopped(gen)) return "أوقفت المهمة.";
            SkillStore.countLocal(context);
            learn(task);
            String summary = "خلصت فوراً محلياً.";
            log("✅ " + summary);
            status("✅ " + summary);
            return summary;
        }
        if (stopped(gen)) return "أوقفت المهمة.";

        // 3) General task needs a model. v5: free keyless providers by
        //    default (Kilo/OVH); the user's Gemini key is optional.
        String mode = SecureKeyStore.providerMode(context);
        String apiKey = SecureKeyStore.loadKey(context);
        boolean hasKey = apiKey != null && !apiKey.isEmpty();
        if (ProviderRouter.MODE_GEMINI.equals(mode) && !hasKey) {
            String msg = SecureKeyStore.keyUnreadable(context)
                    ? "مفتاح Gemini المحفوظ ما عاد ينفك تشفيره على "
                            + "هالهاتف (يمكن تغيّر قفل الشاشة). أعد "
                            + "إدخاله من التطبيق الرئيسي، أو بدّل "
                            + "الوضع إلى «مجاني تلقائي»."
                    : "اخترت وضع Gemini بمفتاحك، ولسا ما في مفتاح محفوظ. "
                            + "حط مفتاحك من التطبيق الرئيسي، أو بدّل "
                            + "الوضع إلى «مجاني تلقائي» وبيشتغل بدون "
                            + "مفتاح.";
            status("🔑 " + msg);
            log("🔑 " + msg);
            return msg;
        }
        if (ProviderRouter.usesFreeProvider(mode)
                && !SecureKeyStore.freeConsentGiven(context)) {
            boolean approved = listener.confirm(
                    "قبل أول استخدام مجاني — خصوصية",
                    "الوكيل بيشتغل بسلسلة نماذج مجانية بدون مفتاح "
                            + "منك (Kilo ثم OVH ثم LLM7 ثم "
                            + "Pollinations). حتى يخطط، بيبعت نص "
                            + "مهمتك وعناصر "
                            + "الشاشة الظاهرة للمزود، ولقطة الشاشة عند "
                            + "الحاجة فقط (بتقدر توقف اللقطات من إعدادات "
                            + "التطبيق). تنبيه: المزودون المجانيون قد "
                            + "يسجّلون الطلبات عند مزوديهم وتُستخدم "
                            + "للتدريب. كلمات المرور ورموز التحقق لا "
                            + "تُقرأ ولا تُرسل أبداً، والوكيل بيوقف عند "
                            + "شاشات كلمة المرور/البنك/الكابتشا.\n\n"
                            + "موافق أكمّل بالمجاني؟ (الإلغاء بيوقف المهمة، "
                            + "وبتقدر تختار Gemini بمفتاحك من الإعدادات)");
            if (stopped(gen) || !approved) {
                String msg = "أوقفت المهمة. فعّل المجاني من إعدادات "
                        + "التطبيق أو اختر Gemini بمفتاحك.";
                status("✋ " + msg);
                return msg;
            }
            SecureKeyStore.saveFreeConsent(context);
        }
        if (!AgentAccessibilityService.isEnabled()) {
            String msg = "فعّل خدمة إمكانية الوصول «MZOU/7 AI Agent» أولاً "
                    + "حتى أشوف الشاشة وأنفّذ داخل التطبيقات.";
            status("⚠️ " + msg);
            return msg;
        }

        // 4) Obvious first step locally (open the named app) so the
        //    screen is already moving while the model plans the rest.
        boolean openedPrefix = tryOpenPrefix(task, gen);
        if (stopped(gen)) return "أوقفت المهمة.";

        log("🤖 وضع الذكاء: " + ProviderRouter.modeLabel(mode)
                + " — كل استدعاء بيرجع خطة حتى 5 خطوات، والسجل بيبين "
                + "أي مزود ونموذج نفّذ وكم أخد.");
        status("🧠 بفكّر وبخطط…");

        return agentRounds(task, gen, mode, hasKey ? apiKey : "",
                !openedPrefix, partialSkill);
    }

    // ------------------------------------------------------------------
    // Model rounds: observe → plan (≤5 actions) → execute with checks
    // ------------------------------------------------------------------

    private String agentRounds(String task, int gen, String mode,
                               String geminiKey, boolean includeApps,
                               SkillMemory.Skill partialSkill) {
        AgentProtocol.LoopGuard guard = new AgentProtocol.LoopGuard();
        String pendingNote = "";
        boolean forceScreenshot = false;
        int invalidPlans = 0;
        int providerFailures = 0;
        int segment = 0;
        while (true) {
        segment++;
        int segmentStartExecuted = executed.size();
        int segmentActions = 0;
        if (segment > 1) {
            log("↻ الشغل لسا بيكمل (مقطع " + segment
                    + ") — ما في حد خطوات بيقطعه فجأة.");
            status("↻ بكمل الشغل… (مقطع " + segment + ")");
            listener.onProgress("بكمل الشغل، مقطع " + segment);
        }
        for (int round = 1; round <= SEGMENT_ROUNDS; round++) {
            if (stopped(gen)) return stoppedSummary();
            if (segmentActions >= SEGMENT_ACTIONS) break;

            AgentAccessibilityService a11y = AgentAccessibilityService.get();
            if (a11y == null) {
                status("⚠️ خدمة إمكانية الوصول توقفت. فعّلها من جديد.");
                return "خدمة إمكانية الوصول توقفت.";
            }
            List<ScreenDigest.Element> elements = a11y.snapshotElements();
            String pkg = a11y.currentPackage();
            int screenW = context.getResources().getDisplayMetrics().widthPixels;
            int screenH = context.getResources().getDisplayMetrics().heightPixels;
            String digest = ScreenDigest.serialize(pkg, elements, screenW, screenH);

            // v27: analyse the whole interface first (elements,
            // buttons, tabs, zones) and only then plan. When the
            // screen/app changed since the last analysis, say so
            // briefly and re-analyse before any tap.
            UiAnalysis.Analysis uiAnalysis =
                    UiAnalysis.analyze(pkg, elements, screenW, screenH);
            if (UiAnalysis.screenChanged(lastAnalysisPkg,
                    lastAnalysisFp, pkg, uiAnalysis.fingerprint)) {
                log("🔎 " + uiAnalysis.summaryAr());
                status("🔎 حلّلت الواجهة، عم أخطط بهدوء…");
                lastAnalysisPkg = pkg;
                lastAnalysisFp = uiAnalysis.fingerprint;
            }
            digest = uiAnalysis.promptBlock() + digest;

            // Stop-and-ask on password / OTP / bank / captcha screens
            // (v10: any password field, not only a focused one; OTP
            // and banking screens too). After the user confirms once
            // for this exact screen we may proceed on elements only —
            // never with a screenshot of it.
            String sensitiveReason =
                    ScreenDigest.sensitiveScreenReason(pkg, elements);
            boolean sensitiveScreen = sensitiveReason != null;
            if (sensitiveScreen) {
                String fp = ScreenDigest.fingerprint(pkg, elements);
                if (!fp.equals(sensitiveAckedFingerprint)) {
                    String answer = listener.askUser(
                            "وصلت لشاشة حساسة (" + sensitiveReason
                                    + "). كمّلها بنفسك (أنا ما بلمس كلمات "
                                    + "المرور ولا رموز التحقق ولا البنك)، "
                                    + "وبعدين اضغط «كمّلت» حتى أكمّل "
                                    + "المهمة من الشاشة اللي بعدها.");
                    if (stopped(gen) || answer == null) {
                        return stoppedSummary();
                    }
                    sensitiveAckedFingerprint = fp;
                    pendingNote = "المستخدم كمّل خطوة حساسة بنفسه. "
                            + "تابع من الشاشة الحالية دون لمس أي حقل "
                            + "كلمة مرور/رمز تحقق.";
                    continue;
                }
            }

            // v18 resilience: captcha never solved; ordinary
            // dialogs answered to fit the task; sensitive
            // confirmations stay with the user; crashed/closed
            // target app reopened and resumed from checkpoint.
            {
                java.util.List<AppUnderstanding.El> els =
                        a11y.snapshotAppElements();
                if (Resilience.isCaptcha(els)) {
                    String answer = listener.askUser(
                            Resilience.captchaMessageAr());
                    if (stopped(gen) || answer == null) {
                        return stoppedSummary();
                    }
                    pendingNote = "المستخدم حلّ الكابتشا بنفسه. "
                            + "تابع من حيث وقفت.";
                    continue;
                }
                Resilience.Dialog dlg =
                        Resilience.classifyDialog(els);
                if (dlg == Resilience.Dialog.SENSITIVE) {
                    String answer = listener.askUser(
                            "ظهر تأكيد حساس (شراء/حذف/إرسال/نشر). "
                                    + "هاد قرارك أنت؛ أكّده بنفسك "
                                    + "وبعدين اضغط «كمّلت» وبكمل.");
                    if (stopped(gen) || answer == null) {
                        return stoppedSummary();
                    }
                    continue;
                }
                String safe = Resilience.safeAnswer(dlg, els);
                if (!safe.isEmpty()) {
                    log("💬 ظهر حوار عادي، جاوبت بما يناسب "
                            + "المهمة: «" + safe + "»");
                    a11y.clickByText(safe);
                    try { Thread.sleep(900); }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    continue;
                }
                if (!pkg.isEmpty()
                        && !pkg.equals(context.getPackageName())
                        && !pkg.contains("launcher")) {
                    lastTargetPkg = pkg;
                    reopenAttempts = 0;
                } else if (Resilience.targetAppGone(
                        lastTargetPkg, pkg, els)
                        && reopenAttempts < 3) {
                    reopenAttempts++;
                    log("↻ التطبيق المستهدف سكّر/انهار فجأة. "
                            + "بعيد فتحه وبستأنف من نقطة الحفظ "
                            + "(محاولة " + reopenAttempts + ").");
                    status("↻ بعيد فتح التطبيق وبكمل من نفس النقطة…");
                    launcher.launchPackage(lastTargetPkg);
                    pendingNote = "التطبيق المستهدف أُغلق/انهار "
                            + "وأعدت فتحه. استأنف المهمة من نقطة "
                            + "الحفظ دون إعادة ما تم.";
                    try { Thread.sleep(1800); }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    continue;
                }
            }

            // v20 Google sign-in: press Continue with Google,
            // pick the user's account, accept ordinary consent —
            // deterministically, then verify and continue.
            // Password/OTP/captcha stay with the user (handled
            // by the sensitive/captcha guards above).
            {
                java.util.List<AppUnderstanding.El> els2 =
                        a11y.snapshotAppElements();
                SignInFlow.Step signStep = SignInFlow.classify(els2);
                int tapIdx = -1;
                String signLog = "";
                if (signStep == SignInFlow.Step.GOOGLE_BUTTON) {
                    tapIdx = SignInFlow.googleButtonIndex(els2);
                    signLog = "🔐 شاشة دخول: بضغط «المتابعة "
                            + "باستخدام Google»…";
                } else if (signStep
                        == SignInFlow.Step.ACCOUNT_PICKER) {
                    tapIdx = SignInFlow.accountRowIndex(els2);
                    signLog = "🔐 بختار حسابك من منتقي "
                            + "النظام…";
                } else if (signStep == SignInFlow.Step.CONSENT) {
                    tapIdx = SignInFlow.consentIndex(els2);
                    signLog = "🔐 بكمل خطوة الموافقة العادية…";
                }
                if (tapIdx >= 0 && tapIdx < els2.size()) {
                    AppUnderstanding.El target = els2.get(tapIdx);
                    log(signLog);
                    status(signLog);
                    a11y.tapAt(target.cx, target.cy);
                    pendingNote = "نفّذت خطوة دخول Google ("
                            + signStep + "). تحقق أن الدخول تم "
                            + "(اختفاء زر الدخول/ظهور الحساب) "
                            + "وكمل المهمة. كلمة سر/رمز/كابتشا "
                            + "عند المستخدم وحده.";
                    try { Thread.sleep(2200); }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    continue;
                }
            }

            // Screenshot only when the tree is poor or a check failed,
            // and only if the chosen providers may receive it: Gemini
            // (user's key) always; free providers only if the user
            // left free screenshots enabled in settings.
            boolean screenshotAllowed = !sensitiveScreen
                    && (ProviderRouter.MODE_GEMINI.equals(mode)
                            || SecureKeyStore.freeScreenshotsAllowed(context));
            String screenshot = null;
            if (screenshotAllowed
                    && (forceScreenshot || ScreenDigest.needsScreenshot(elements))) {
                screenshot = captureScreenshot(a11y);
                forceScreenshot = false;
                if (stopped(gen)) return stoppedSummary();
                if (screenshot != null) {
                    log("📸 عناصر الشاشة قليلة، فببعت لقطة مع هالطلب "
                            + "(بتقدر توقف اللقطات من الإعدادات).");
                } else if (!a11y.lastScreenshotError().isEmpty()) {
                    log("📸 ما قدرت آخد لقطة: "
                            + a11y.lastScreenshotError()
                            + " — بكمّل بعناصر الشاشة بس.");
                }
            }

            String prompt = buildPrompt(task, history, digest,
                    includeApps && round == 1,
                    round == 1 ? partialSkill : null, pendingNote);
            pendingNote = "";
            status("🧠 بفكّر… (استدعاء " + round + ")");

            // Provider chain for this round: free first, fall through
            // on 429/5xx/timeout/empty/unparsable, Gemini last if keyed.
            PlanResult planResult = callProviders(mode, geminiKey, prompt,
                    screenshot, gen);
            if (stopped(gen)) return stoppedSummary();
            if (planResult.plan == null) {
                invalidPlans++;
                if (planResult.error != null && !planResult.error.isEmpty()) {
                    providerFailures++;
                    log("⚠️ " + planResult.error);
                    if (providerFailures <= 3 && !stopped(gen)) {
                        long waitMs = providerFailures == 1 ? 5000
                                : providerFailures == 2 ? 15000 : 30000;
                        log("↻ كل النماذج وقفت هالمرة؛ بنتظر "
                                + (waitMs / 1000)
                                + " ثانية وبعيد المحاولة بسلسلة "
                                + "النماذج من نفس النقطة.");
                        status("↻ بنتظر وبعيد محاولة النماذج…");
                        listener.onProgress("بننتظر إعادة محاولة "
                                + "النماذج بعد فشلها");
                        if (!sleepInterruptible(waitMs, gen)) {
                            return stoppedSummary();
                        }
                        pendingNote = "المزودون فشلوا قبل شوي؛ تابع "
                                + "من الشاشة الحالية نفسها.";
                        continue;
                    }
                    status("⚠️ " + planResult.error);
                    return planResult.error
                            + " الشغل محفوظ وبيقدر يكمل.";
                }
                if (invalidPlans >= 4) {
                    status("⚠️ النماذج ردت بصيغة غير مفهومة.");
                    return "النماذج ردت بصيغة غير مفهومة. "
                            + "الشغل محفوظ وبيقدر يكمل.";
                }
                pendingNote = "ردك السابق لم يكن JSON صالحاً. أعد خطة JSON فقط "
                        + "بالصيغة المسطحة تماماً.";
                continue;
            }
            invalidPlans = 0;
            providerFailures = 0;
            AgentProtocol.Plan plan = planResult.plan;
            log("⏱ " + planResult.providerLabel + " (" + planResult.model + ") رد بـ "
                    + formatSeconds(planResult.seconds)
                    + " — خطة " + plan.actions.size() + " خطوات: "
                    + plan.thought);
            // v27: show the clear step plan briefly before acting.
            {
                java.util.List<String> labels =
                        new java.util.ArrayList<String>();
                for (AgentProtocol.Action a : plan.actions) {
                    labels.add(a.describe());
                }
                log("🗂 " + UiAnalysis.planAr(plan.thought, labels));
            }
            status("🧠 " + plan.thought);

            // Execute the plan locally, calmly step by step with
            // verification after each step (v27).
            for (int actionIdx = 0; actionIdx < plan.actions.size();
                    actionIdx++) {
                AgentProtocol.Action action =
                        plan.actions.get(actionIdx);
                if (stopped(gen)) return stoppedSummary();
                if (segmentActions >= SEGMENT_ACTIONS) break;
                segmentActions++;
                actionCount++;

                if ("done".equals(action.type)) {
                    // v20 montage gate: no done/export claim while
                    // the checklist is incomplete (empty export).
                    if (montage != null && !montage.canExport()
                            && montageDoneBlocks < 3) {
                        montageDoneBlocks++;
                        pendingNote = "قلت done بس المونتاج لسا ما "
                                + "اكتمل. " + montage.missingAr();
                        log("🎬 منعت إنهاء المونتاج قبل اكتماله: "
                                + montage.progressAr());
                        status("🎬 لسا المونتاج ناقص، بكمّل…");
                        forceScreenshot = true;
                        break;
                    }
                    if (montage != null && !montage.canExport()) {
                        String msg = "وقفت المونتاج دون تصدير فارغ. "
                                + montage.missingAr()
                                + " الشغل محفوظ وبيقدر يكمل.";
                        log("⏸ " + msg);
                        status("⏸ المونتاج محفوظ دون تصدير فارغ.");
                        return msg;
                    }
                    // No success claim without verification (v10): a
                    // done with zero executed actions and no local
                    // prefix is the model guessing. Make it look at
                    // the screen and either act or confirm once more;
                    // a second done is accepted but not learned from.
                    if (executed.isEmpty() && unverifiedDone == 0) {
                        unverifiedDone++;
                        pendingNote = "قلت done بس ما نفّذت أي خطوة "
                                + "بعد. تحقق من الشاشة الحالية: إذا "
                                + "المهمة منجزة فعلاً أعد done، وإلا "
                                + "نفّذ الخطوات الناقصة.";
                        log("↻ النموذج قال «خلصت» دون تنفيذ، طلبت "
                                + "منه يتحقق من الشاشة أولاً.");
                        break;
                    }
                    String summary = action.summary.isEmpty()
                            ? "خلصت المهمة." : action.summary;
                    SkillStore.countApi(context);
                    if (!executed.isEmpty()) learn(task);
                    log("✅ " + summary);
                    status("✅ " + summary);
                    return summary;
                }
                if ("ask_user".equals(action.type)) {
                    String answer = listener.askUser(action.question);
                    if (stopped(gen) || answer == null) {
                        return stoppedSummary();
                    }
                    history.add("سألتك: " + action.question
                            + " ← جوابك: "
                            + ScreenDigest.redactTyped(answer));
                    pendingNote = "جواب المستخدم: " + answer;
                    break; // replan with the answer
                }

                // Verify first: resolves tap_xy's target label so a
                // coordinate tap on «ادفع»/«حذف» confirms exactly
                // like tap_text (v10 programmatic guard).
                String verifyFail = verifyBefore(action, gen);
                if (verifyFail != null) {
                    log("↻ تحقق فشل قبل «" + action.describe() + "»: "
                            + verifyFail + " — بطلب خطة جديدة.");
                    history.add("✗ " + action.describe() + ": " + verifyFail);
                    pendingNote = "الخطوة المخططة «" + action.describe()
                            + "» لم تعد صالحة على الشاشة الحالية ("
                            + verifyFail + "). أعد التخطيط من الشاشة الحالية.";
                    forceScreenshot = true;
                    break;
                }

                boolean sensitive = AgentProtocol.isSensitive(action);
                if (sensitive) {
                    boolean approved = listener.confirm(
                            "تأكيد قبل التنفيذ",
                            "الخطوة الجاية حساسة: " + action.describe()
                                    + "\n\nأنفّذها؟");
                    if (stopped(gen) || !approved) {
                        log("✋ ألغيت الخطوة الحساسة: " + action.describe());
                        status("✋ أُلغيت الخطوة الحساسة، ووقفت المهمة.");
                        return "ألغيت الخطوة الحساسة.";
                    }
                }

                String beforePkg = currentPackage();
                String beforeFp = fingerprint();
                log("▶ خطوة " + actionCount + ": " + action.describe());
                status("⚙️ " + UiAnalysis.stepNowAr(actionIdx + 1,
                        plan.actions.size(), action.describe()));
                String result = executeAction(action, screenW, screenH);
                if (stopped(gen)) return stoppedSummary();

                if (isFailure(result)) {
                    log("↻ " + result + " — بطلب خطة جديدة.");
                    history.add("✗ " + action.describe() + ": " + result);
                    pendingNote = "نفّذت «" + action.describe()
                            + "» والنتيجة: " + result
                            + ". غيّر الأسلوب ولا تكرر نفس المحاولة.";
                    forceScreenshot = "tap_text".equals(action.type)
                            || "tap_xy".equals(action.type);
                    break;
                }

                executed.add(action);
                history.add("✓ " + action.describe());
                trimHistory();
                if (montage != null) {
                    montage.observeAction(action.type, action.text,
                            result);
                    montage.observeStep(action.describe());
                    AgentAccessibilityService a11yNow =
                            AgentAccessibilityService.get();
                    if (a11yNow != null) {
                        StringBuilder labels = new StringBuilder();
                        for (String l : InAppSearch.labelsOf(
                                a11yNow.snapshotAppElements())) {
                            labels.append(l).append('\n');
                        }
                        montage.observeLabels(labels.toString());
                    }
                    log("🎬 " + montage.progressAr());
                }
                listener.onProgress(action.describe()
                        + " — على " + currentPackage());

                int repeats = guard.record(action.signature(), beforeFp);
                if (repeats >= 5) {
                    String msg = "علقت بنفس الخطوة على نفس الشاشة "
                            + "ووقفت بأمان. الشغل محفوظ وبيقدر يكمل "
                            + "بأسلوب أو أداة بديلة.";
                    log("🌀 " + msg);
                    status("🌀 " + msg);
                    return msg;
                }
                if (repeats == 3) {
                    pendingNote = "كررت نفس الفعل والشاشة ما تغيّرت. "
                            + "غيّر الأسلوب تماماً أو اسأل المستخدم.";
                    smartWait(action, beforePkg, beforeFp, gen);
                    break;
                }

                smartWait(action, beforePkg, beforeFp, gen);
                // v27: entered a different app mid-plan — stop the
                // old plan, re-analyse the new interface fully,
                // then plan again. Never tap blind in a new app.
                if (!sensitive
                        && actionIdx + 1 < plan.actions.size()
                        && UiAnalysis.enteredNewApp(beforePkg,
                                currentPackage())) {
                    log("🔎 دخلت تطبيقاً جديداً، بحلّل واجهته "
                            + "كاملة قبل أي ضغطة ثانية.");
                    status("🔎 تطبيق جديد — بحلّل الواجهة أولاً…");
                    pendingNote = "دخلت تطبيقاً جديداً بعد خطوة "
                            + "«" + action.describe() + "». حلّل "
                            + "واجهته كاملة من التحليل المرفق "
                            + "وابنِ خطة خطوات واضحة قبل أي ضغطة، "
                            + "ولا تكمل خطة التطبيق السابق.";
                    break;
                }
                if (sensitive) {
                    // Plan is cut at sensitive actions: re-observe and
                    // let the model confirm the result. Say honestly
                    // whether the screen visibly changed (v10).
                    boolean changed = !fingerprint().equals(beforeFp)
                            || !currentPackage().equals(beforePkg);
                    log(changed
                            ? "✓ الشاشة تغيّرت بعد الخطوة الحساسة، "
                                    + "بتحقق من النتيجة."
                            : "⚠️ الشاشة ما تغيّرت بعد الخطوة الحساسة، "
                                    + "ما بقدر أأكد إنها تمت — بتحقق.");
                    pendingNote = changed
                            ? "نفّذت الخطوة الحساسة بعد تأكيد المستخدم "
                                    + "والشاشة تغيّرت. تحقق من النتيجة "
                                    + "على الشاشة الحالية وتابع أو أنهِ "
                                    + "بـ done."
                            : "نفّذت الخطوة الحساسة بعد تأكيد المستخدم "
                                    + "بس الشاشة ما تغيّرت، فالنتيجة غير "
                                    + "مؤكدة. تحقق من الشاشة الحالية قبل "
                                    + "أي إعادة، ولا تدّعِ النجاح دون دليل.";
                    break;
                }
            }
        }
        // Segment ended: continue automatically while progress is
        // real. No progress = retryable stop for alternative tool.
        if (executed.size() > segmentStartExecuted) {
            pendingNote = "كمل من الشاشة الحالية؛ الشغل لسا ما خلص "
                    + "وإنت بتتقدم فعلياً.";
            continue;
        }
        String msg = "وقفت عند خطوة دون تقدم جديد. الشغل محفوظ "
                + "وبيقدر يكمل بأداة أو نموذج بديل من نفس النقطة.";
        log("⏸ " + msg);
        status("⏸ " + msg);
        return msg;
        }
    }

    private String stoppedSummary() {
        log("⛔ أوقفت المهمة.");
        status("⛔ تم الإيقاف.");
        return "أوقفت المهمة.";
    }

    private String formatSeconds(double seconds) {
        return String.format(Locale.US, "%.1f", seconds) + " ثانية";
    }

    private void trimHistory() {
        while (history.size() > 8) history.remove(0);
    }

    private void learn(String task) {
        if (executed.isEmpty()) return; // learn from real success only
        SkillStore.learn(context, ScreenDigest.redactSecrets(task),
                mainPkg, mainAppLabel, executed);
    }

    // ------------------------------------------------------------------
    // Learned-skill replay (local, verified step by step)
    // ------------------------------------------------------------------

    /** Returns null on success, or a failure note to fall back from. */
    private String replaySkill(SkillMemory.Skill skill, int gen) {
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        for (AgentProtocol.Action stored : skill.actions) {
            if (stopped(gen)) return "إيقاف";
            // Old skills may hold fixed-coordinate taps: never replay
            // them blind (screen may differ); agent takes over (v10).
            if ("tap_xy".equals(stored.type)
                    || "long_press_xy".equals(stored.type)
                    || "swipe".equals(stored.type)) {
                return "مهارة قديمة فيها ضغطة بإحداثيات ثابتة، "
                        + "ما بعيدها دون فهم الشاشة";
            }
            actionCount++;
            AgentProtocol.Action action = copyOf(stored);
            if ("type_text".equals(action.type)
                    && SkillMemory.TEXT_PLACEHOLDER.equals(action.text)) {
                String answer = listener.askUser(
                        "مهارتي المتعلمة تحتاج النص اللي أكتبه هالمرة:");
                if (answer == null || answer.trim().isEmpty()) {
                    return "ما انعطى نص للكتابة";
                }
                action.text = answer.trim();
            }
            if (AgentProtocol.isSensitive(action)) {
                boolean approved = listener.confirm(
                        "تأكيد قبل التنفيذ",
                        "خطوة حساسة من مهارة متعلمة: " + action.describe()
                                + "\n\nأنفّذها؟");
                if (!approved) return "رفضت الخطوة الحساسة";
            }
            String verifyFail = verifyBefore(action, gen);
            if (verifyFail != null) return verifyFail;
            String beforePkg = currentPackage();
            String beforeFp = fingerprint();
            log("▶ (مهارة) " + action.describe());
            status("⚙️ بنفّذ من ذاكرتي: " + action.describe());
            String result = executeAction(action, screenW, screenH);
            if (isFailure(result)) return result;
            executed.add(action);
            history.add("✓ (مهارة) " + action.describe());
            smartWait(action, beforePkg, beforeFp, gen);
        }
        return null;
    }

    private AgentProtocol.Action copyOf(AgentProtocol.Action a) {
        AgentProtocol.Action copy = new AgentProtocol.Action();
        copy.type = a.type;
        copy.text = a.text;
        copy.appName = a.appName;
        copy.pkg = a.pkg;
        copy.direction = a.direction;
        copy.x = a.x;
        copy.y = a.y;
        copy.x2 = a.x2;
        copy.y2 = a.y2;
        copy.durationMs = a.durationMs;
        copy.needsConfirmation = a.needsConfirmation;
        return copy;
    }

    // ------------------------------------------------------------------
    // Local fast path: simple clear tasks without any API call
    // ------------------------------------------------------------------

    /**
     * True when the whole task was simple, clear and completed locally.
     * False (with nothing or only a verified prefix executed) means the
     * general agent should take over.
     */
    private boolean tryLocalTask(String task, int gen) {
        List<String> steps = CommandParser.splitChain(task);
        if (steps.isEmpty() || steps.size() > 4) return false;
        List<AgentProtocol.Action> actions = new ArrayList<AgentProtocol.Action>();
        for (String step : steps) {
            AgentProtocol.Action action = localAction(step);
            if (action == null) return false;
            actions.add(action);
        }
        // Navigation/scroll alone still runs locally (instant), it just
        // is not learned as a skill.
        int screenW = context.getResources().getDisplayMetrics().widthPixels;
        int screenH = context.getResources().getDisplayMetrics().heightPixels;
        for (AgentProtocol.Action action : actions) {
            if (stopped(gen)) return false;
            if (!"open_app".equals(action.type)
                    && !AgentAccessibilityService.isEnabled()) {
                return false;
            }
            if (AgentProtocol.isSensitive(action)) {
                boolean approved = listener.confirm(
                        "تأكيد قبل التنفيذ",
                        "الخطوة الجاية حساسة: " + action.describe()
                                + "\n\nأنفّذها؟");
                if (!approved) return false;
            }
            String verifyFail = verifyBefore(action, gen);
            if (verifyFail != null) {
                if (!executed.isEmpty()) {
                    history.add("✗ " + action.describe() + ": " + verifyFail);
                }
                return false;
            }
            String beforePkg = currentPackage();
            String beforeFp = fingerprint();
            actionCount++;
            log("⚡ (محلي) " + action.describe());
            status("⚡ بنفّذ فوراً: " + action.describe());
            String result = executeAction(action, screenW, screenH);
            if (isFailure(result)) {
                history.add("✗ " + action.describe() + ": " + result);
                return false;
            }
            executed.add(action);
            history.add("✓ " + action.describe());
            smartWait(action, beforePkg, beforeFp, gen);
            // Local send verification (v10): if the screen did not
            // change at all, don't claim success — hand over to the
            // agent, which re-observes and re-confirms before any
            // resend (sensitive guard), so no double-send.
            if (AgentProtocol.isSensitive(action)
                    && fingerprint().equals(beforeFp)
                    && currentPackage().equals(beforePkg)) {
                history.add("✗ " + action.describe()
                        + ": الشاشة ما تغيّرت، النتيجة غير مؤكدة");
                return false;
            }
        }
        return true;
    }

    /** Converts one simple dialect step to an action, or null if unclear. */
    private AgentProtocol.Action localAction(String step) {
        CommandParser.Parsed p = CommandParser.parse(step);
        AgentProtocol.Action a = new AgentProtocol.Action();
        switch (p.type) {
            case OPEN_APP: {
                // Only when the app name is the whole argument (short),
                // so "افتح الواتس وابعت…" is NOT swallowed as local.
                if (p.arg.trim().split(" ").length > 3) return null;
                String pkg = resolveOpenPackage(p.arg, p.app);
                if (pkg == null) return null;
                a.type = "open_app";
                a.pkg = pkg;
                a.appName = p.app != null ? p.app.display : p.arg;
                return a;
            }
            case SEARCH:
                if (p.arg.isEmpty()) return null;
                a.type = "search";
                a.text = p.arg;
                return a;
            case CLICK:
                if (p.arg.isEmpty()) return null;
                a.type = "tap_text";
                a.text = p.arg;
                return a;
            case TYPE:
                a.type = "type_text";
                a.text = p.rawArg.isEmpty() ? p.arg : p.rawArg;
                return a.text.isEmpty() ? null : a;
            case SEND:
                a.type = "tap_text";
                a.text = "إرسال";
                a.needsConfirmation = true;
                return a;
            case SCROLL_DOWN:
                a.type = "scroll";
                a.direction = "down";
                return a;
            case SCROLL_UP:
                a.type = "scroll";
                a.direction = "up";
                return a;
            case BACK:
                a.type = "back";
                return a;
            case HOME:
                a.type = "home";
                return a;
            case RECENTS:
                a.type = "recents";
                return a;
            default:
                return null;
        }
    }

    /**
     * Compound task starting with a clear "open X …": launch X locally
     * right away; the model plans the remainder on the real screen.
     */
    private boolean tryOpenPrefix(String task, int gen) {
        CommandParser.Parsed p = CommandParser.parse(task);
        if (p.type != CommandParser.Type.OPEN_APP || p.arg.isEmpty()) {
            return false;
        }
        String argNorm = CommandParser.normalize(p.arg);
        // Longest known name that prefixes the argument.
        String bestName = null;
        String bestPkg = null;
        for (CommandParser.AppEntry entry : CommandParser.APPS) {
            for (String alias : entry.aliases) {
                String a = CommandParser.stripAl(alias);
                if (a.length() >= 3
                        && (argNorm.equals(a) || argNorm.startsWith(a + " ")
                                || argNorm.startsWith("ال" + a + " "))) {
                    String pkg = resolveOpenPackage(alias, entry);
                    if (pkg != null && (bestName == null
                            || a.length() > bestName.length())) {
                        bestName = a;
                        bestPkg = pkg;
                    }
                }
            }
        }
        for (CommandExecutor.InstalledApp app : installedApps()) {
            String label = CommandParser.stripAl(
                    CommandParser.normalize(app.label));
            if (label.length() >= 3
                    && (argNorm.startsWith(label + " ")
                            || argNorm.startsWith("ال" + label + " "))
                    && (bestName == null || label.length() > bestName.length())) {
                bestName = label;
                bestPkg = app.packageName;
            }
        }
        if (bestPkg == null) return false;
        // Only a prefix when more task follows the app name.
        String rest = argNorm.replaceFirst("^ال?" + java.util.regex.Pattern.quote(bestName), "")
                .trim();
        if (rest.isEmpty()) return false; // simple task: local path handled it

        AgentProtocol.Action open = new AgentProtocol.Action();
        open.type = "open_app";
        open.pkg = bestPkg;
        open.appName = bestName;
        String beforePkg = currentPackage();
        String beforeFp = fingerprint();
        actionCount++;
        log("⚡ بدأت محلياً: فتح " + bestName + "، والنموذج بيخطط الباقي.");
        status("⚡ بفتح " + bestName + " وبخطط الباقي…");
        String result = executeAction(open,
                context.getResources().getDisplayMetrics().widthPixels,
                context.getResources().getDisplayMetrics().heightPixels);
        if (isFailure(result)) return false;
        executed.add(open);
        history.add("✓ فتحت " + bestName + " محلياً كخطوة أولى");
        smartWait(open, beforePkg, beforeFp, gen);
        return true;
    }

    /** Resolves a spoken app name to an installed package, or null. */
    private String resolveOpenPackage(String spoken,
                                      CommandParser.AppEntry known) {
        String alias = SkillStore.aliasPackage(context, spoken);
        if (alias != null && isLaunchable(alias)) return alias;
        if (known != null) {
            for (String pkg : known.packages) {
                if (isLaunchable(pkg)) return pkg;
            }
        }
        CommandExecutor.InstalledApp app = launcher.findByName(spoken);
        return app == null ? null : app.packageName;
    }

    private boolean isLaunchable(String pkg) {
        return pkg != null && context.getPackageManager()
                .getLaunchIntentForPackage(pkg) != null;
    }

    private List<CommandExecutor.InstalledApp> installedApps() {
        if (appsCache == null) appsCache = launcher.listInstalledApps();
        return appsCache;
    }

    // ------------------------------------------------------------------
    // Verification + smart waits
    // ------------------------------------------------------------------

    /** Null when the action still makes sense on the current screen. */
    private String verifyBefore(AgentProtocol.Action action, int gen) {
        AgentAccessibilityService a11y = AgentAccessibilityService.get();
        if (("type_text".equals(action.type)
                || "paste".equals(action.type)
                || "search".equals(action.type))
                && a11y != null && a11y.isPasswordFieldFocused()) {
            return "حقل كلمة مرور مركّز — ما بكتب فيه أبداً";
        }
        if ("tap_xy".equals(action.type)
                || "long_press_xy".equals(action.type)) {
            if (a11y == null) return "خدمة إمكانية الوصول غير متاحة";
            int screenW = context.getResources()
                    .getDisplayMetrics().widthPixels;
            int screenH = context.getResources()
                    .getDisplayMetrics().heightPixels;
            int x = percentToPx(action.x, screenW);
            int y = percentToPx(action.y, screenH);
            ScreenDigest.Element target = elementAt(a11y, x, y);
            if (target != null) {
                if (target.password) {
                    return "النقطة فوق حقل كلمة مرور — ما بلمسه";
                }
                String label = !target.text.trim().isEmpty()
                        ? target.text.trim() : target.desc.trim();
                action.targetLabel = label;
            }
            return null;
        }
        if ("new_project".equals(action.type)) {
            // v18: find this app's own new-project button, tap it,
            // learn its place per app, verify the project opened.
            return a11y.tapNewProjectButton();
        }
        if ("add_media".equals(action.type)) {
            return a11y.addMediaFromGallery(action.text);
        }
        if ("press_key".equals(action.type)) {
            boolean ok = a11y.pressKey(action.text);
            return ok ? "ضغطت كبسة «" + action.text + "»"
                    : "ما قدرت أضغط الكبسة؛ لوحة مفاتيح MASS مش "
                            + "مختارة كلوحة حالية.";
        }
        // v20: export tap blocked until montage checklist done.
        if (montage != null && !montage.canExport()
                && ("tap_text".equals(action.type)
                        || "tap_xy".equals(action.type))) {
            String label = "tap_text".equals(action.type)
                    ? action.text : action.targetLabel;
            if (MontageChecklist.isExportLabel(label)) {
                log("🎬 منعت ضغطة التصدير: " + montage.missingAr());
                return "التصدير ممنوع قبل اكتمال المونتاج. "
                        + montage.missingAr();
            }
        }
        if ("tap_text".equals(action.type)) {
            if (a11y == null) return "خدمة إمكانية الوصول غير متاحة";
            if (waitForNode(action.text, 1800, gen) == null) {
                // Common send-button variants.
                if (CommandParser.normalize(action.text).equals("ارسال")) {
                    for (String alt : new String[]{"Send", "ابعث", "ابعت"}) {
                        if (a11y.findNodeByTextOrDesc(alt) != null) {
                            action.text = alt;
                            return null;
                        }
                    }
                }
                return "العنصر «" + action.text + "» غير ظاهر";
            }
            return null;
        }
        if ("type_text".equals(action.type) || "paste".equals(action.type)
                || "search".equals(action.type)) {
            if (a11y == null) return "خدمة إمكانية الوصول غير متاحة";
            long end = System.currentTimeMillis() + 1500;
            while (System.currentTimeMillis() < end && !stopped(gen)) {
                if (a11y.findEditable(true) != null
                        || a11y.findNodeByTextOrDesc("بحث") != null
                        || a11y.findNodeByTextOrDesc("Search") != null) {
                    return null;
                }
                sleepInterruptible(150, gen);
            }
            return "لا حقل كتابة/بحث ظاهر";
        }
        if ("open_app".equals(action.type)) {
            if (!action.pkg.isEmpty() && isLaunchable(action.pkg)) return null;
            String name = !action.appName.isEmpty() ? action.appName : action.pkg;
            return resolveOpenPackage(name, null) == null
                    ? "التطبيق «" + name + "» غير مثبّت" : null;
        }
        return null;
    }

    /** Smallest visible element containing the point, or null. */
    private ScreenDigest.Element elementAt(
            AgentAccessibilityService a11y, int x, int y) {
        ScreenDigest.Element best = null;
        long bestArea = Long.MAX_VALUE;
        for (ScreenDigest.Element e : a11y.snapshotElements()) {
            int left = e.centerX - e.width / 2;
            int right = e.centerX + e.width / 2;
            int top = e.centerY - e.height / 2;
            int bottom = e.centerY + e.height / 2;
            if (x < left || x > right || y < top || y > bottom) continue;
            long area = (long) e.width * e.height;
            if (area < bestArea) {
                bestArea = area;
                best = e;
            }
        }
        return best;
    }

    private AccessibilityNodeInfo waitForNode(String text, long timeoutMs,
                                              int gen) {
        long end = System.currentTimeMillis() + timeoutMs;
        while (true) {
            AgentAccessibilityService a11y = AgentAccessibilityService.get();
            if (a11y == null) return null;
            AccessibilityNodeInfo node = a11y.findNodeByTextOrDesc(text);
            if (node != null) return node;
            if (System.currentTimeMillis() >= end || stopped(gen)) return null;
            sleepInterruptible(150, gen);
        }
    }

    /** Waits until the screen actually changes (capped), not a fixed nap. */
    private void smartWait(AgentProtocol.Action action, String beforePkg,
                           String beforeFp, int gen) {
        long timeout;
        if ("open_app".equals(action.type)) timeout = 3500;
        else if ("wait".equals(action.type)) {
            long requested = action.durationMs > 0 ? action.durationMs : 1200;
            sleepInterruptible(Math.min(6000, Math.max(300, requested)), gen);
            return;
        } else if ("type_text".equals(action.type)
                || "paste".equals(action.type)
                || "search".equals(action.type)) timeout = 700;
        else if ("scroll".equals(action.type)
                || "swipe".equals(action.type)) timeout = 800;
        else timeout = 1400;

        long end = System.currentTimeMillis() + timeout;
        // Give the gesture itself a moment to land first.
        sleepInterruptible(220, gen);
        while (System.currentTimeMillis() < end && !stopped(gen)) {
            String pkg = currentPackage();
            if ("open_app".equals(action.type)
                    && !pkg.isEmpty() && !pkg.equals(beforePkg)) {
                sleepInterruptible(250, gen); // let first frame settle
                return;
            }
            if (!fingerprint().equals(beforeFp)) {
                sleepInterruptible(180, gen);
                return;
            }
            sleepInterruptible(140, gen);
        }
    }

    private boolean sleepInterruptible(long ms, int gen) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (stopped(gen)) return false;
            try {
                Thread.sleep(Math.min(100, end - System.currentTimeMillis()));
            } catch (InterruptedException e) {
                return !stopped(gen);
            }
        }
        return !stopped(gen);
    }

    private String currentPackage() {
        AgentAccessibilityService a11y = AgentAccessibilityService.get();
        return a11y == null ? "" : a11y.currentPackage();
    }

    private String fingerprint() {
        AgentAccessibilityService a11y = AgentAccessibilityService.get();
        if (a11y == null) return "";
        return ScreenDigest.fingerprint(a11y.currentPackage(),
                a11y.snapshotElements());
    }

    private String captureScreenshot(AgentAccessibilityService a11y) {
        listener.beforeScreenshot();
        try {
            sleepInterruptible(120, generation);
            return a11y.takeScreenshotJpegBase64();
        } finally {
            listener.afterScreenshot();
        }
    }

    private boolean isFailure(String result) {
        if (result == null) return true;
        return result.startsWith("ما ") || result.startsWith("فشل")
                || result.startsWith("أُلغي") || result.contains("غير متاحة")
                || result.contains("غير معروف");
    }

    // ------------------------------------------------------------------
    // Provider chain (v5): free keyless first, Gemini optional last
    // ------------------------------------------------------------------

    private static final class PlanResult {
        AgentProtocol.Plan plan;
        String providerLabel = "";
        String model = "";
        double seconds = 0;
        String error = ""; // empty + null plan = unparsable replies
    }

    private final java.util.Map<String, String> freeModelCache =
            new java.util.HashMap<String, String>();

    private PlanResult callProviders(String mode, String geminiKey,
                                     String prompt, String screenshot,
                                     int gen) {
        PlanResult out = new PlanResult();
        boolean hasKey = geminiKey != null && !geminiKey.isEmpty();
        List<ProviderRouter.Attempt> attempts = ProviderRouter.attempts(
                mode, screenshot != null, hasKey,
                SecureKeyStore.keyedProviders(context),
                SecureKeyStore.cooldownProviders(context),
                PlatformBrain.taskKind(prompt, screenshot != null));
        String lastError = "";
        java.util.Set<String> rateLimited =
                new java.util.HashSet<String>();
        for (ProviderRouter.Attempt attempt : attempts) {
            if (stopped(gen)) return out;
            if (rateLimited.contains(attempt.provider)) continue;
            long startedAt = System.currentTimeMillis();
            try {
                String model;
                String reply;
                if (ProviderRouter.GEMINI.equals(attempt.provider)) {
                    GeminiClient client = new GeminiClient(geminiKey);
                    model = resolveModel(client);
                    if (model == null || model.isEmpty()) {
                        throw new OpenAiClient.AiException(
                                "ما قدرت أوصل لنموذج Gemini بمفتاحك. "
                                        + "تأكد من المفتاح.", 0);
                    }
                    try {
                        reply = client.generate(model, SYSTEM_PROMPT, prompt,
                                attempt.withScreenshot ? screenshot : null,
                                30000);
                    } catch (GeminiClient.GeminiException e) {
                        if (e.httpCode != 404) throw e;
                        String fresh = rediscoverModel(client);
                        if (fresh == null || fresh.equals(model)) throw e;
                        model = fresh;
                        log("بجرّب طريقاً ثانياً للتفكير…");
                        reply = client.generate(model, SYSTEM_PROMPT, prompt,
                                attempt.withScreenshot ? screenshot : null,
                                30000);
                    }
                } else {
                    model = attempt.model.isEmpty()
                            ? resolveFreeModel(attempt.provider,
                                    attempt.withScreenshot)
                            : attempt.model;
                    log("بفكر بالخطوة الجاية…");
                    int maxTokens = model.contains("lightning")
                            || model.contains("intellect")
                            || model.contains("flint") ? 1600 : 700;
                    reply = OpenAiClient.generate(attempt.provider, model,
                            PlatformBrain.wrapSystem(SYSTEM_PROMPT,
                                    prompt), prompt,
                            attempt.withScreenshot ? screenshot : null,
                            maxTokens, 0.1, true,
                            ProviderRouter.POLLINATIONS.equals(
                                    attempt.provider) ? 20000 : 30000,
                            ProviderRouter.isKeyed(attempt.provider)
                                    ? SecureKeyStore.loadProviderKey(
                                            context, attempt.provider)
                                    : "");
                }
                double seconds =
                        (System.currentTimeMillis() - startedAt) / 1000.0;
                AgentProtocol.Plan plan = AgentProtocol.parsePlan(reply);
                if (plan != null) {
                    out.plan = plan;
                    out.providerLabel = attempt.label();
                    out.model = model;
                    out.seconds = seconds;
                    return out;
                }
                log("الرد ما كان واضحاً، بجرّب طريقاً ثانياً…");
                lastError = "";
            } catch (OpenAiClient.AiException e) {
                if (e.httpCode == 429 || e.httpCode == 402) {
                    // Never rotate models to dodge a provider limit.
                    rateLimited.add(attempt.provider);
                }
                if (e.httpCode == 404) {
                    SecureKeyStore.clearCachedFreeModel(context,
                            attempt.provider, attempt.withScreenshot);
                    freeModelCache.remove(attempt.provider + "|"
                            + attempt.withScreenshot);
                }
                log("طريق وقف، بجرّب اللي بعده…");
                lastError = e.getMessage();
            } catch (GeminiClient.GeminiException e) {
                log("طريق وقف، بجرّب اللي بعده…");
                lastError = e.getMessage();
            }
        }
        if (!lastError.isEmpty()) {
            out.error = attempts.size() > 1
                    ? "كل المزودين فشلوا هالمرة. آخر خطأ: " + lastError
                    : lastError;
        }
        return out;
    }

    /** Cached daily → discover from public list → known fallback name. */
    private String resolveFreeModel(String provider, boolean vision) {
        String key = provider + "|" + vision;
        String cached = freeModelCache.get(key);
        if (cached != null && !cached.isEmpty()) return cached;
        cached = SecureKeyStore.cachedFreeModel(context, provider, vision);
        if (!cached.isEmpty()) {
            freeModelCache.put(key, cached);
            return cached;
        }
        try {
            List<ProviderRouter.ModelInfo> models =
                    OpenAiClient.discoverModels(provider);
            String picked = ProviderRouter.KILO.equals(provider)
                    ? ProviderRouter.pickKiloModel(models, vision)
                    : ProviderRouter.pickOvhModel(models, vision);
            if (picked != null && !picked.isEmpty()) {
                SecureKeyStore.saveCachedFreeModel(context, provider,
                        vision, picked);
                freeModelCache.put(key, picked);
                log("🤖 نموذج " + OpenAiClient.providerLabel(provider)
                        + (vision ? " (رؤية): " : ": ") + picked);
                return picked;
            }
        } catch (OpenAiClient.AiException e) {
            log("↻ ما قدرت أجيب قائمة نماذج "
                    + OpenAiClient.providerLabel(provider)
                    + "، بستخدم نموذجاً احتياطياً معروفاً.");
        }
        String fallback = ProviderRouter.fallbackModel(provider, vision);
        if (fallback.isEmpty()) {
            fallback = vision ? ProviderRouter.OVH_VISION_FALLBACK
                    : ProviderRouter.OVH_TEXT_FALLBACK;
        }
        freeModelCache.put(key, fallback);
        return fallback;
    }

    // ------------------------------------------------------------------
    // Gemini model resolution: override > cached > auto-discover fastest
    // ------------------------------------------------------------------

    private String resolveModel(GeminiClient client) {
        String override = SecureKeyStore.modelOverride(context);
        if (!override.isEmpty()) return override;
        String chosen = SecureKeyStore.chosenModel(context);
        if (!chosen.isEmpty()) return chosen;
        return rediscoverModel(client);
    }

    private String rediscoverModel(GeminiClient client) {
        try {
            status("🤖 بختار أسرع نموذج متاح لمفتاحك…");
            String model = client.discoverFastModel();
            if (model == null || model.isEmpty()) {
                status("⚠️ ما لقيت نموذج Flash متاحاً لهالمفتاح. "
                        + "تأكد من المفتاح أو حط اسم نموذج يدوياً بالإعدادات.");
                return null;
            }
            SecureKeyStore.saveChosenModel(context, model);
            return model;
        } catch (GeminiClient.GeminiException e) {
            log("⚠️ " + e.getMessage());
            status("⚠️ " + e.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Prompt (short; plan of up to 5 actions per call)
    // ------------------------------------------------------------------

    private static final String SYSTEM_PROMPT =
            "أنت وكيل يتحكم بهاتف أندرويد لمستخدم عربي (عامية أردنية). "
            + "شخصيتك تُنادى باسمها (افتراضياً «سبعة»)؛ احكِ مثل "
            + "إنسانة قريبة بجمل قصيرة وبلا قوالب روبوتية، "
            + "واستفد من سياق المحادثة القريب وصحّح فهمك عند "
            + "المقاطعة/التعديل. "
            + "تصلك المهمة، تاريخ مختصر، عناصر الشاشة (نص [حقل/ضغط] x,y٪)، "
            + "وأحياناً لقطة وقائمة التطبيقات المثبتة (اسم=حزمة).\n"
            + "أعد JSON فقط بالصيغة المسطحة تماماً: {\"thought\":\"شرح "
            + "عربي قصير\",\"actions\":[{\"action\":\"open_app\","
            + "\"package\":\"com.whatsapp\"},{\"action\":\"tap_text\","
            + "\"text\":\"بحث\"}]} — حتى 5 أفعال متوقعة بالتتابع، وكل فعل "
            + "كائن فيه حقل action. لا تستخدم صيغة متداخلة مثل "
            + "{\"open_app\":{...}}.\n"
            + "الأفعال وحقولها: open_app(package أو app_name)، "
            + "tap_text(text)، tap_xy(x,y)، long_press_xy(x,y)، "
            + "type_text(text) (اضغط الحقل قبلها إن لزم)، "
            + "press_key(text: enter|delete|space|shift أو حرف)، "
            + "new_project (زر مشروع جديد بالتطبيق الحالي)، "
            + "add_media(text: وصف الوسائط المطلوبة) "
            + "(يضغط المعرض/إضافة وسائط ويختار المناسب ويتحقق)، paste "
            + "(لصق الحافظة في الحقل المركّز)، search(text)، "
            + "scroll(direction: down|up|left|right)، swipe(x,y,x2,y2)، "
            + "back، home، recents، wait(duration_ms)، "
            + "ask_user(question)، done(summary). "
            + "أي فعل حساس أضف له needs_confirmation:true.\n"
            + "قاعدة الإنشاء (ملزمة): الإنشاء ما بيصير جوات "
            + "التطبيق؛ بيصير بأداة خارجية مناسبة. إذا المهمة "
            + "إنشاء، اختر أنسب أداة مثبتة مجانية أولاً وإلا "
            + "موقعاً رسمياً مجانياً، افتحها واشتغل جواتها فوراً "
            + "دون سؤال المستخدم وين يشتغل ودون انتظار. إذا "
            + "سمّى أداة احترمها، وإذا قال نوعاً افتح نوعه. إذا "
            + "أنت أصلاً داخل أداة، كمّل جواتها من نفس النقطة، "
            + "وإذا وقفت عند حد/خطأ جرّب طريقة ثانية وبلّغ "
            + "بالنتيجة الحقيقية.\n"
            + "قاعدة مشروع جديد: إذا بدك إنشاء مشروع أو طلب المستخدم "
            + "مشروعاً جديداً، استخدم new_project أولاً؛ هو بيعرف "
            + "التطبيق الحالي وبدوّر على زر إنشاء/مشروع جديد فيه "
            + "وبيتحقق إن شاشة المشروع فتحت. "
            + "قاعدة تنزيل تطبيق: لا تنزّل أول نتيجة أبداً. قارن كل "
            + "النتائج بالاسم المطلوب بالضبط، وتحقق من صفحة "
            + "التطبيق (الاسم والمطور) قبل ضغط تثبيت، وإذا ما في "
            + "تطابق أكيد لا تنزّل تطبيقاً مختلفاً وبلّغ. "
            + "قاعدة عناصر المونتاج: إذا احتجت مقاطع/صور/مؤثرات/"
            + "خطوط/ملصقات/موسيقى، اطلبها من مصادر مرخصة/مجانية "
            + "رسمية فقط (Wikimedia/Openverse/Pexels/Pixabay/"
            + "Google Fonts) بموافقة التنزيل وفحص الملف وذكر "
            + "المصدر؛ لا قرصنة ولا مصادر مشبوهة. "
            + "قاعدة إضافة وسائط: استخدم add_media لإضافة صورة/"
            + "فيديو/صوت/ملف من المعرض للخط الزمني والتحقق. "
            + "قاعدة بحث داخل تطبيق: «ابحث بالانستغرام/بتيك توك/"
            + "بيوتيوب عن X» تعني عدسة/تبويب بحث التطبيق نفسه: "
            + "اضغط العدسة، اكتب الاسم، اختر الحساب الرسمي "
            + "الموثّق المطابق وتحقق من اسمه. ممنوع دخول حساب "
            + "المستخدم أو متابعينه أو إعداداته ما لم يطلبها "
            + "صراحة. "
            + "قاعدة مونتاج ملزمة: قبل أي تصدير لازم مواد منزّلة/"
            + "مختارة فعلاً + مشروع جديد + خط زمني فيه عناصر + "
            + "قص/ترتيب + موسيقى + نص/عنوان + انتقالات/مؤثرات + "
            + "معاينة متحقق منها. التطبيق بيمنع التصدير الفارغ "
            + "وبيمنع done قبل اكتمال القائمة، فكمّل الخطوات "
            + "فعلياً ولا تضيف فيديو واحداً وتضغط تصدير. "
            + "قاعدة لوحة المفاتيح: الكتابة بتصير كبسة كبسة "
            + "بلوحة MASS إذا مختارة؛ استخدم press_key لـ enter/"
            + "delete/space عند الحاجة. "
            + "قواعد: خطط لعدة خطوات واثقة دفعة واحدة (فتح تطبيق ثم ضغط "
            + "بحث ثم كتابة مثلاً) وتوقف بالخطة عند أي خطوة تعتمد على "
            + "نتيجة غير مؤكدة أو فعل حساس. فضّل tap_text على الإحداثيات. "
            + "إرسال/نشر/شراء/دفع/حذف/اتصال = needs_confirmation دائماً. "
            + "لا كلمات مرور ولا تجاوز كابتشا/بصمة — ask_user. لا تكرر "
            + "فعلاً على شاشة لم تتغير. عند اكتمال المهمة فعلاً: done "
            + "بملخص عربي قصير.";

    private String buildPrompt(String task, List<String> historyLines,
                               String digest, boolean includeApps,
                               SkillMemory.Skill partialSkill,
                               String pendingNote) {
        StringBuilder sb = new StringBuilder();
        String personaCtx = AssistantPersona.recentContext(context);
        if (!personaCtx.isEmpty()) {
            sb.append("سياق محادثة قريب (").append(
                    AssistantPersona.name(context)).append("):\n")
                    .append(personaCtx).append('\n');
        }
        sb.append("المهمة: ").append(task).append('\n');
        if (!historyLines.isEmpty()) {
            sb.append("تم حتى الآن: ");
            for (int i = 0; i < historyLines.size(); i++) {
                if (i > 0) sb.append("؛ ");
                sb.append(historyLines.get(i));
            }
            sb.append('\n');
        }
        if (partialSkill != null) {
            sb.append("مهارة سابقة مشابهة نجحت من قبل (استفد منها واختصر): ")
                    .append(SkillMemory.describeActions(partialSkill))
                    .append('\n');
        }
        if (pendingNote != null && !pendingNote.isEmpty()) {
            sb.append("ملاحظة: ").append(pendingNote).append('\n');
        }
        if (includeApps) {
            sb.append("التطبيقات المثبتة (اسم=حزمة): ");
            List<CommandExecutor.InstalledApp> apps = installedApps();
            int cap = Math.min(apps.size(), 120); // small payload
            for (int i = 0; i < cap; i++) {
                if (i > 0) sb.append("؛ ");
                sb.append(apps.get(i).label).append('=')
                        .append(apps.get(i).packageName);
            }
            if (apps.size() > cap) {
                sb.append("؛ …و").append(apps.size() - cap)
                        .append(" تطبيقاً آخر (اسأل المستخدم إن لزم)");
            }
            sb.append('\n');
        }
        sb.append("الشاشة الحالية:\n").append(digest);
        sb.append("أعد خطة JSON فقط.");
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Executing one action (seven cursors gather at tap points)
    // ------------------------------------------------------------------

    private String executeAction(AgentProtocol.Action action,
                                 int screenW, int screenH) {
        if ("open_app".equals(action.type)) {
            String pkg = action.pkg.trim();
            // Creation-destination guard: catalog creation apps
            // open only when the user named them / asked free editor.
            String guardPkg = pkg;
            if (guardPkg.isEmpty() && !action.appName.trim().isEmpty()) {
                String resolved0 = resolveOpenPackage(
                        action.appName.trim(), null);
                if (resolved0 != null) guardPkg = resolved0;
            }
            if (!ExternalTools.openAppAllowed(guardPkg,
                    currentTaskText)) {
                return "ما فتحت أداة الإنشاء «"
                        + (action.appName.isEmpty() ? guardPkg
                                : action.appName)
                        + "» لأن المهمة الحالية ما بتطلب إنشاء ولا "
                        + "فتح أداة إنشاء";
            }
            if (!pkg.isEmpty() && launcher.launchPackage(pkg)) {
                noteOpened(pkg, action.appName);
                return verifyOpened(pkg, pkg);
            }
            String name = !action.appName.trim().isEmpty()
                    ? action.appName.trim() : pkg;
            String resolved = resolveOpenPackage(name, null);
            if (resolved != null && launcher.launchPackage(resolved)) {
                action.pkg = resolved;
                noteOpened(resolved, name);
                return verifyOpened(resolved, name);
            }
            return "ما لقيت التطبيق «" + name + "» مثبتاً";
        }

        AgentAccessibilityService a11y = AgentAccessibilityService.get();
        if (a11y == null) return "خدمة إمكانية الوصول غير متاحة";

        // v20 export gate at execution too (tap_xy label known).
        if (montage != null && !montage.canExport()
                && ("tap_text".equals(action.type)
                        || "tap_xy".equals(action.type))
                && MontageChecklist.isExportLabel(
                        "tap_text".equals(action.type)
                                ? action.text : action.targetLabel)) {
            return "ما ضغطت تصدير: المونتاج لسا ناقص. "
                    + montage.missingAr();
        }

        if ("tap_text".equals(action.type)) {
            AccessibilityNodeInfo node = a11y.findNodeByTextOrDesc(action.text);
            if (node == null) {
                return "ما لقيت عنصراً بنص «" + action.text + "» على الشاشة";
            }
            Point p = a11y.centerOf(node);
            gatherAndWait(p.x, p.y);
            if (stopped(activeGen)) return "أُلغي";
            boolean ok = a11y.clickByText(action.text);
            return ok ? "ضغطت على «" + action.text + "»"
                    : "فشل الضغط على «" + action.text + "»";
        }
        if ("tap_xy".equals(action.type)) {
            int x = percentToPx(action.x, screenW);
            int y = percentToPx(action.y, screenH);
            gatherAndWait(x, y);
            if (stopped(activeGen)) return "أُلغي";
            return a11y.tapAt(x, y) ? "ضغطت على الشاشة" : "فشل الضغط";
        }
        if ("long_press_xy".equals(action.type)) {
            int x = percentToPx(action.x, screenW);
            int y = percentToPx(action.y, screenH);
            gatherAndWait(x, y);
            if (stopped(activeGen)) return "أُلغي";
            return a11y.longPressAt(x, y) ? "ضغطة طويلة تمت" : "فشلت الضغطة الطويلة";
        }
        if ("type_text".equals(action.type)) {
            if (a11y.isPasswordFieldFocused()) {
                return "ما بكتب في حقل كلمة مرور";
            }
            AccessibilityNodeInfo field = a11y.findEditable(false);
            if (field != null) {
                Point p = a11y.centerOf(field);
                gatherAndWait(p.x, p.y);
                if (stopped(activeGen)) return "أُلغي";
            }
            return typeTextHonest(a11y, action.text);
        }
        if ("paste".equals(action.type)) {
            if (a11y.isPasswordFieldFocused()) {
                return "ما بلصق في حقل كلمة مرور";
            }
            AccessibilityNodeInfo field = a11y.findEditable(false);
            if (field != null) {
                Point p = a11y.centerOf(field);
                gatherAndWait(p.x, p.y);
                if (stopped(activeGen)) return "أُلغي";
            }
            boolean ok = a11y.pasteClipboard();
            return ok ? "لصقت وصف المهمة من الحافظة"
                    : "ما قدرت ألصق؛ لا حقل كتابة متاح";
        }
        if ("search".equals(action.type)) {
            return executeSearch(a11y, action.text);
        }
        if ("scroll".equals(action.type)) {
            String d = action.direction;
            boolean ok;
            if ("up".equals(d)) ok = a11y.scrollScreen(false);
            else if ("left".equals(d) || "right".equals(d)) {
                int cy = screenH / 2;
                int from = "left".equals(d)
                        ? (int) (screenW * 0.78f) : (int) (screenW * 0.22f);
                int to = "left".equals(d)
                        ? (int) (screenW * 0.22f) : (int) (screenW * 0.78f);
                ok = a11y.swipe(from, cy, to, cy, 320);
            } else {
                ok = a11y.scrollScreen(true);
            }
            return ok ? "مرّرت" : "فشل التمرير";
        }
        if ("swipe".equals(action.type)) {
            boolean ok = a11y.swipe(
                    percentToPx(action.x, screenW), percentToPx(action.y, screenH),
                    percentToPx(action.x2, screenW), percentToPx(action.y2, screenH),
                    380);
            return ok ? "سحبت على الشاشة" : "فشل السحب";
        }
        if ("back".equals(action.type)) {
            return a11y.goBack() ? "رجعت" : "فشل الرجوع";
        }
        if ("home".equals(action.type)) {
            return a11y.goHome() ? "رحت للرئيسية" : "فشل الذهاب للرئيسية";
        }
        if ("recents".equals(action.type)) {
            return a11y.goRecents() ? "فتحت التطبيقات الحديثة" : "فشل فتح الحديثة";
        }
        if ("wait".equals(action.type)) {
            return "انتظرت تحميل الشاشة";
        }
        return "فعل غير معروف: " + action.type;
    }

    /**
     * Verifies the opened app actually reached the foreground
     * (v10: startActivity not throwing is not proof). Without the
     * accessibility service we say so honestly instead of claiming.
     */
    private String verifyOpened(String pkg, String shown) {
        AgentAccessibilityService a11y = AgentAccessibilityService.get();
        if (a11y == null) {
            return "فتحت " + shown
                    + " (ما قدرت أتحقق من الشاشة: خدمة إمكانية "
                    + "الوصول مطفية)";
        }
        long end = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < end
                && !stopped(activeGen)) {
            if (pkg.equals(a11y.currentPackage())) {
                return "فتحت " + shown;
            }
            sleepInterruptible(150, activeGen);
        }
        if (stopped(activeGen)) return "أُلغي";
        return "فشل فتح " + shown
                + ": ما ظهر على الشاشة (يمكن علّق أو انرفض)";
    }

    private void noteOpened(String pkg, String spokenName) {
        mainPkg = pkg;
        for (CommandExecutor.InstalledApp app : installedApps()) {
            if (app.packageName.equals(pkg)) {
                mainAppLabel = app.label;
                break;
            }
        }
        if (spokenName != null && !spokenName.trim().isEmpty()) {
            SkillStore.learnAlias(context, spokenName.trim(), pkg);
        }
    }

    /**
     * v20 typing: MASS keyboard key-by-key when ready; on the
     * first typing task with the keyboard not ready, explain
     * exactly why (not enabled / not selected / not shown) with
     * phone steps and offer opening the right settings; if he
     * declines, write via accessibility and say so. Never silent.
     */
    private String typeTextHonest(AgentAccessibilityService a11y,
                                  String text) {
        String viaKeyboard = a11y.typeWithKeyboard(text);
        if (viaKeyboard != null) return viaKeyboard;
        KeyboardLogic.Readiness readiness =
                MassKeyboardService.readiness(context);
        String guidance =
                MassKeyboardService.readinessGuidanceAr(context);
        log("⌨️ " + guidance);
        status("⌨️ لوحة MASS مش جاهزة، بكتب بإمكانية الوصول…");
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("mzou7",
                        Context.MODE_PRIVATE);
        if (!prefs.getBoolean("keyboard_guidance_shown", false)
                && readiness != KeyboardLogic.Readiness.READY) {
            prefs.edit().putBoolean("keyboard_guidance_shown", true)
                    .apply();
            boolean open = listener.confirm(
                    "لوحة مفاتيح MASS",
                    guidance + "\n\nأفتحلك إعدادات اللوحة هلا "
                            + "حتى تفعّلها وتختارها، وبعدها برجع "
                            + "أكمل؟ إذا لا، بكتب هالمرة بإمكانية "
                            + "الوصول.");
            if (open && !stopped(activeGen)) {
                try {
                    android.content.Intent intent;
                    if (readiness
                            == KeyboardLogic.Readiness.NOT_ENABLED) {
                        intent = new android.content.Intent(
                                android.provider.Settings
                                        .ACTION_INPUT_METHOD_SETTINGS);
                    } else {
                        android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod
                                        .InputMethodManager) context
                                        .getSystemService(Context
                                                .INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showInputMethodPicker();
                        intent = null;
                    }
                    if (intent != null) {
                        intent.addFlags(android.content.Intent
                                .FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(intent);
                    }
                } catch (Exception ignored) {
                }
                return "فتحت إعدادات لوحة المفاتيح لتفعيل MASS "
                        + "واختيارها، والشغل بينتظر ضغطتك. فعّلها "
                        + "وارجع، وقل «ارجعي كملي الشغل» وبكتب "
                        + "كبسة كبسة.";
            }
        }
        boolean ok = a11y.setTextOnFocusedOrEditable(text);
        return ok
                ? "كتبت النص بإمكانية الوصول لأن لوحة MASS مش "
                        + "جاهزة (" + guidance + ")"
                : "ما في حقل كتابة متاح على الشاشة";
    }

    private String executeSearch(AgentAccessibilityService a11y, String query) {
        if (a11y.isPasswordFieldFocused()) {
            return "ما بكتب في حقل كلمة مرور";
        }
        AccessibilityNodeInfo field = a11y.findEditable(true);
        if (field == null) {
            AccessibilityNodeInfo btn = a11y.findNodeByTextOrDesc("بحث");
            if (btn == null) btn = a11y.findNodeByTextOrDesc("Search");
            if (btn == null) return "ما لقيت حقل بحث على الشاشة الحالية";
            Point p = a11y.centerOf(btn);
            gatherAndWait(p.x, p.y);
            if (stopped(activeGen)) return "أُلغي";
            if (!a11y.clickByText("بحث")) a11y.clickByText("Search");
            sleepInterruptible(650, generation);
            field = a11y.findEditable(true);
            if (field == null) return "ما ظهر حقل البحث بعد الضغط";
        }
        Point p = a11y.centerOf(field);
        gatherAndWait(p.x, p.y);
        if (stopped(activeGen)) return "أُلغي";
        a11y.clickNode(field);
        String typed = typeTextHonest(a11y, query);
        if (typed.startsWith("ما ") || typed.startsWith("فشل")) {
            return typed;
        }
        sleepInterruptible(400, generation);
        AccessibilityNodeInfo btn = a11y.findNodeByTextOrDesc("بحث");
        if (btn == null) btn = a11y.findNodeByTextOrDesc("Search");
        if (btn != null && !btn.isEditable() && btn.isClickable()) {
            a11y.clickNode(btn);
        }
        return "بحثت عن «" + query + "»";
    }

    private int percentToPx(double percent, int total) {
        double clamped = Math.max(1, Math.min(99, percent));
        return (int) Math.round(clamped / 100.0 * total);
    }

    /** Moves the seven cursors to (x,y) and waits for the gather pulse. */
    private void gatherAndWait(int x, int y) {
        final CountDownLatch latch = new CountDownLatch(1);
        cursors.gatherAt(x, y, new Runnable() {
            @Override public void run() {
                latch.countDown();
            }
        });
        try {
            long end = System.currentTimeMillis() + 1500;
            while (!latch.await(80, TimeUnit.MILLISECONDS)) {
                if (stopped(activeGen)
                        || System.currentTimeMillis() > end) break;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void status(final String message) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                listener.onStatus(message);
            }
        });
    }

    private void log(final String line) {
        mainHandler.post(new Runnable() {
            @Override public void run() {
                listener.onLog(line);
            }
        });
    }
}

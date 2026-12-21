package com.teuji.mzou7agent;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

/**
 * Foreground service hosting (v14 silver/white/black/brown,
 * chat-first, named persona «سبعة» by default):
 *  - a compact bubble (64x76dp): the original silver fox-robot
 *    mascot face, state ring and mini state label; drag + snap +
 *    remembered position, tap = compact panel, double-tap = voice
 *    conversation, long-press = system options only (hide / stop
 *    task / open app / stop service), idle translucency,
 *  - a compact glass command panel (~78% wide, scrollable log):
 *    state + command field + mic + send + stop-when-running + close.
 *    No feature buttons, chips or apps grid anywhere: every
 *    capability is reached by saying it,
 *  - a transient status pill so progress is visible even when the
 *    panel is closed, and the seven state-driven visual cursors.
 *    Creation (code/video/design/3D) is never internal: v14 the
 *    engine itself picks the best installed free tool (else the
 *    official free site), opens it at once and works inside it as
 *    a durable queued job — no waiting-for-destination state.
 *
 * Coordinator interface (new in v7 — the new engine should call these;
 * until it does, state is inferred from the current engine/executor
 * status and log lines, so every surface already shows real state):
 *   FloatingService.setEngineState(Ui.AgentState, String detail)
 *   FloatingService.setEngineTarget(int x, int y)   // cursor gather pt
 *   FloatingService.appendExternalLog(String line)  // chat + panel log
 *   FloatingService.submitCommand(String task)      // from main screen
 *   FloatingService.openPanel(boolean apps)         // shortcuts
 *   FloatingService.stopCurrentTask()
 *   FloatingService.state() / currentTask() / lastStatus() /
 *       logSnapshot() / logVersion() / isTaskRunning()  // main screen
 */
public class FloatingService extends Service {

    private static volatile FloatingService instance;

    public static boolean isRunning() {
        return instance != null;
    }

    // ---- Shared live state (v7): one truth for header/bubble/panel/
    // ---- cursors/main-screen chat. Static so MainActivity can read it
    // ---- even between service restarts; log is a bounded ring.
    private static volatile Ui.AgentState sharedState = Ui.AgentState.READY;
    private static volatile String sharedTask = "";
    private static volatile String sharedStatus = "";
    private static volatile long explicitStateAt = 0;
    private static final java.util.List<String> SHARED_LOG =
            java.util.Collections.synchronizedList(
                    new java.util.ArrayList<String>());
    private static volatile int sharedLogVersion = 0;

    public static Ui.AgentState state() { return sharedState; }
    public static String currentTask() { return sharedTask; }
    public static String lastStatus() { return sharedStatus; }
    public static int logVersion() { return sharedLogVersion; }

    public static java.util.List<String> logSnapshot() {
        synchronized (SHARED_LOG) {
            return new java.util.ArrayList<String>(SHARED_LOG);
        }
    }

    public static boolean isTaskRunning() {
        FloatingService f = instance;
        return CoreHub.isRunning()
                || (f != null && !f.currentJobId.isEmpty())
                || (f != null && f.engine != null && f.engine.isRunning());
    }

    /** Coordinator: drive every surface from the real engine state. */
    public static void setEngineState(Ui.AgentState state, String detail) {
        if (state == null) return;
        explicitStateAt = System.currentTimeMillis();
        FloatingService f = instance;
        if (f != null) {
            f.applyState(state, detail);
        } else {
            sharedState = state;
            if (detail != null && !detail.isEmpty()) sharedStatus = detail;
        }
    }

    /** Coordinator: real tap/element point for the seven arrows. */
    public static void setEngineTarget(int x, int y) {
        FloatingService f = instance;
        if (f != null && f.cursors != null) f.cursors.setTarget(x, y);
    }

    /** Coordinator: a real log/result line for chat + panel (kept). */
    public static void appendExternalLog(String line) {
        FloatingService f = instance;
        if (f != null) f.appendLog(line);
        else pushSharedLog(line);
    }

    /** Main screen: run a command through the live service. */
    public static boolean submitCommand(final String task) {
        final FloatingService f = instance;
        if (f == null || task == null || task.trim().isEmpty()) return false;
        f.handler.post(new Runnable() {
            @Override public void run() { f.runCommand(task); }
        });
        return true;
    }

    /** Opens the compact command panel. */
    public static boolean openPanel(final boolean apps) {
        final FloatingService f = instance;
        if (f == null) return false;
        f.handler.post(new Runnable() {
            @Override public void run() { f.showPanel(); }
        });
        return true;
    }

    public static boolean pauseCurrentTask() {
        FloatingService f = instance;
        if (f != null && f.pauseWork()) return true;
        return CoreHub.pauseCurrent();
    }

    public static boolean resumeCurrentTask() {
        FloatingService f = instance;
        return f != null && f.resumeWork();
    }

    public static boolean cancelCurrentTask() {
        FloatingService f = instance;
        if (f != null && f.cancelWork()) return true;
        return CoreHub.cancelCurrent();
    }

    public static void stopCurrentTask() {
        FloatingService f = instance;
        if (f != null) f.stopTaskNow();
    }

    private static void pushSharedLog(String line) {
        if (line == null || line.trim().isEmpty()) return;
        // v16: chat/panel show what it is doing, never model or
        // provider names (those live in Settings only).
        if (!line.startsWith("🧑")) line = ChatText.forChat(line);
        synchronized (SHARED_LOG) {
            SHARED_LOG.add(line);
            while (SHARED_LOG.size() > 80) SHARED_LOG.remove(0);
        }
        sharedLogVersion++;
    }

    private static final String PREFS = "mzou7_float";

    private WindowManager wm;
    private SharedPreferences prefs;
    private CursorOverlay cursors;
    private CommandExecutor executor;
    private AgentEngine engine;
    private String externalFollowTask = "";
    private String externalFollowTool = "";
    private String externalFollowJobId = "";
    private String currentJobId = "";
    private Runnable jobRetryRunnable;
    // Voice conversation mode (v4): listen -> execute -> speak -> listen.
    private boolean conversationMode = false;
    // v7 independent voice engine (cloud STT/TTS with consent,
    // system voice only as announced fallback).
    private VoiceEngine voiceEngine;
    private boolean voiceThenListen = false;
    // v12 lawful game session + call-talk mode.
    private GameSession gameSession;
    private boolean callTalkMode = false;
    // v18 continuous loop task (flip reels/scroll/repeat).
    private ContinuousTasks.Kind loopKind = ContinuousTasks.Kind.NONE;
    private Runnable loopRunnable;
    private long loopVideoStartedAt = 0;
    private String loopSignature = "";
    private int loopSameChecks = 0;

    private BubbleView bubble;
    private WindowManager.LayoutParams bubbleParams;
    private boolean bubbleAdded = false;

    private LinearLayout panel;
    private ScrollView panelRoot;
    private WindowManager.LayoutParams panelParams;
    private EditText input;
    private TextView statusView;
    private TextView panelStateView;
    private Button stopButton;
    private LinearLayout panelWorkBanner;
    private TextView panelWorkText;
    private MascotView panelMascot;
    private MascotView.Mode mascotOverrideMode = null;
    private long mascotOverrideUntil = 0;
    private boolean lastCommandFromVoice = false;
    private boolean lastInvokedByName = false;
    private boolean wakeSession = false;
    private Runnable wakeIdleRunnable;
    private TextView logView;
    private ScrollView logScroll;
    private LinearLayout dialogView;
    private boolean panelOpen = false;

    private LinearLayout quickMenu;
    private TextView statusPill;
    private WindowManager.LayoutParams pillParams;
    private boolean pillAdded = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile String lastLoggedLine = "";

    // Bubble drag state.
    private int dragStartX;
    private int dragStartY;
    private float dragTouchX;
    private float dragTouchY;
    private boolean dragMoved;
    private boolean longPressFired;
    private VelocityTracker velocityTracker;
    private long lastTapAt = 0;
    private final Runnable singleTapAction = new Runnable() {
        @Override public void run() { togglePanel(); }
    };

    private final Runnable idleFade = new Runnable() {
        @Override public void run() {
            // Idle translucency only — the bubble never disappears.
            if (bubble != null && bubbleAdded && !panelOpen
                    && sharedState == Ui.AgentState.READY) {
                bubble.animate().alpha(0.72f).setDuration(350).start();
            }
        }
    };

    // Bubble geometry (v8: clear but not huge orb + state label).
    static final int BUBBLE_W_DP = 64;
    static final int BUBBLE_H_DP = 76;

    private final Runnable longPressAction = new Runnable() {
        @Override public void run() {
            if (!dragMoved && bubbleAdded) {
                longPressFired = true;
                if (bubble != null) {
                    try {
                        bubble.performHapticFeedback(android.view
                                .HapticFeedbackConstants.LONG_PRESS);
                    } catch (Exception ignored) {
                    }
                }
                showQuickMenu();
            }
        }
    };

    private final Runnable hidePill = new Runnable() {
        @Override public void run() {
            if (pillAdded) {
                removeView(statusPill);
                pillAdded = false;
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        Ui.applyTheme(PlatformSettings.darkTheme(this));
        super.onCreate();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        cursors = new CursorOverlay(this);
        executor = new CommandExecutor(this, cursors,
                new CommandExecutor.StatusListener() {
                    @Override public void onStatus(String message) {
                        setStatus(message);
                    }
                });
        executor.setSuggestionListener(
                new CommandExecutor.SuggestionListener() {
                    @Override public void onSuggestions(List<String> s) {
                        showSuggestions(s);
                    }
                });
        engine = new AgentEngine(this, cursors, executor, agentListener);
        startForegroundWithNotification();
        showBubble();
        // v14: durable queue survives process death/reboot. On
        // service (re)start, queued/paused/retry-due work resumes
        // by itself; work waiting for the user's tap does not.
        WorkStore.load(this);
        WorkScheduler.schedule(this, 60000);
        handler.postDelayed(new Runnable() {
            @Override public void run() { processWorkQueue(true); }
        }, 1500);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if ("mzou7.HIDE_BUBBLE".equals(action)) {
                hideBubbleUntilShown();
                return START_STICKY;
            }
            if ("mzou7.SHOW_BUBBLE".equals(action)) {
                showBubble();
                return START_STICKY;
            }
            if ("mzou7.STOP_SERVICE".equals(action)) {
                stopSelf();
                return START_NOT_STICKY;
            }
            if ("mzou7.RESUME_WORK".equals(action)) {
                // Auto wake-ups (job/boot) must not break a final
                // stop; only an explicit user resume may.
                final boolean explicit = intent.getBooleanExtra(
                        "explicit_resume", false);
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (!explicit && StopLock.isLocked(
                                FloatingService.this)) return;
                        resumeWork();
                    }
                }, 600);
                return START_STICKY;
            }
            if ("mzou7.WAKE".equals(action)) {
                wakeSession = true;
                lastCommandFromVoice = true;
                lastInvokedByName = true;
                showBubble();
                appendLog("👂 سمعت نداءك. أنا "
                        + assistantName() + "، هون.");
                setStatus("👂 نعم؟ أنا هون.");
                setMascotMode(MascotView.Mode.LISTENING, 0);
                speak("نعم؟ أنا هون. قولّي شو بدك.", true);
                scheduleWakeSleep();
                return START_STICKY;
            }
            if ("mzou7.STOP_WORK".equals(action)) {
                stopTaskNow();
                return START_STICKY;
            }
            final String runTask = intent.getStringExtra("run_task");
            if (runTask != null && !runTask.trim().isEmpty()) {
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        runCommand(runTask);
                    }
                }, 500);
            }
        } else {
            // Sticky restart after the system killed us: resume the
            // durable queue from the saved step.
            handler.postDelayed(new Runnable() {
                @Override public void run() { processWorkQueue(true); }
            }, 1500);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        // Preserve the current step: a killed service leaves the
        // job PAUSED/resumable, never lost or claimed done.
        if (!currentJobId.isEmpty()) {
            WorkEngine.Job job = WorkStore.byId(this, currentJobId);
            if (job != null
                    && job.status == WorkEngine.Status.RUNNING) {
                job.status = WorkEngine.Status.PAUSED;
                job.addLog("توقفت الخدمة، وحفظت خطوتك للاستئناف.",
                        System.currentTimeMillis());
                WorkStore.update(this, job);
            }
            WorkScheduler.schedule(this, 30000);
        }
        if (instance == this) instance = null;
        sharedState = Ui.AgentState.READY;
        sharedTask = "";
        handler.removeCallbacks(singleTapAction);
        if (engine != null) engine.stop();
        if (gameSession != null) gameSession.destroy();
        if (executor != null) executor.cancel();
        // Synchronous: hide() posts to the handler we are about to
        // clear, which would leak all seven cursor windows.
        if (cursors != null) cursors.destroy();
        conversationMode = false;
        if (voiceEngine != null) {
            try {
                voiceEngine.stopSpeaking();
                voiceEngine.cancelListening();
            } catch (Exception ignored) {
            }
            voiceEngine = null;
        }
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        if (bubble != null) bubble.stopPulse();
        handler.removeCallbacksAndMessages(null);
        removeView(bubble);
        removeView(panelRoot);
        removeView(quickMenu);
        removeView(statusPill);
        removeView(dialogView);
        bubbleAdded = false;
        panelOpen = false;
        pillAdded = false;
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation/resize/font change: nothing may stay off-screen,
        // and chat/task state (static log + engine) is untouched.
        if (bubbleParams != null) {
            clampBubble();
            updateBubbleLayout();
        }
        if (panelOpen) {
            if (panelParams != null) {
                panelParams.width = panelWidth();
                clampPanel();
                updatePanelLayout();
            }
        }
        hideQuickMenu();
        if (statusPill != null) {
            statusPill.setMaxWidth(screenW() - Ui.dp(this, 32));
        }
        if (cursors != null) cursors.onScreenChanged();
    }

    private void removeView(View v) {
        if (v != null) {
            try {
                wm.removeView(v);
            } catch (Exception ignored) {
            }
        }
    }

    private int screenW() {
        return getResources().getDisplayMetrics().widthPixels;
    }

    private int screenH() {
        return getResources().getDisplayMetrics().heightPixels;
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    // ------------------------------------------------------------------
    // Notification (foreground service)
    // ------------------------------------------------------------------

    private void startForegroundWithNotification() {
        String channelId = "mzou7_agent";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    channelId, "MZOU/7 AI", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("الفقاعة العائمة للمساعد");
            NotificationManager nm =
                    (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, channelId)
                : new Notification.Builder(this);
        WorkEngine.Job work = WorkStore.resumeCandidate(this);
        builder.setContentTitle(AssistantPersona.name(this)
                        + " — MZOU/7 AI شغّال")
                .setContentText(work != null && work.isActive()
                        ? "الشغل: " + work.describeAr()
                        : "اضغط الفقاعة، اسحبها وين ما بدك، واطلب مهمة")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true);
        // System options from the notification: hide/show/stop.
        String[][] actions = {
                {"mzou7.RESUME_WORK", "كمّل الشغل"},
                {"mzou7.STOP_WORK", "وقف الشغل"},
                {"mzou7.HIDE_BUBBLE", "إخفاء الفقاعة"},
                {"mzou7.STOP_SERVICE", "إيقاف الخدمة"},
        };
        for (int i = 0; i < actions.length; i++) {
            Intent ai = new Intent(this, FloatingService.class);
            ai.setAction(actions[i][0]);
            if ("mzou7.RESUME_WORK".equals(actions[i][0])) {
                ai.putExtra("explicit_resume", true);
            }
            PendingIntent api = PendingIntent.getService(this, 10 + i,
                    ai, PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(
                    R.mipmap.ic_launcher, actions[i][1], api)
                    .build());
        }
        Notification notification = builder.build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(7, notification,
                    android.content.pm.ServiceInfo
                            .FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(7, notification);
        }
    }

    // ------------------------------------------------------------------
    // Bubble: draggable, snap-to-edge, remembered, idle fade, long-press
    // ------------------------------------------------------------------

    private void showBubble() {
        if (bubble == null) {
            bubble = new BubbleView(this);
            bubble.setElevation(Ui.dp(this, 10));
            bubble.setOnTouchListener(bubbleTouch);
        }
        int size = Ui.dp(this, BUBBLE_W_DP);
        if (bubbleParams == null) {
            bubbleParams = new WindowManager.LayoutParams(
                    size, Ui.dp(this, BUBBLE_H_DP), overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            // Absolute LEFT: Gravity.START mirrors x in RTL and made
            // dragging feel reversed in v1.
            bubbleParams.gravity = Gravity.TOP | Gravity.LEFT;
            bubbleParams.x = prefs.getInt("bubble_x", screenW() - size - Ui.dp(this, 8));
            bubbleParams.y = prefs.getInt("bubble_y", Ui.dp(this, 200));
        }
        clampBubble();
        if (!bubbleAdded) {
            try {
                wm.addView(bubble, bubbleParams);
                bubbleAdded = true;
            } catch (Exception e) {
                // Persistent in chat/log, not a vanishing pill only.
                appendLog("⚠️ ما قدرت أعرض الفقاعة. السبب غالباً إذن "
                        + "الظهور فوق التطبيقات موقوف. الخطوة التالية: "
                        + "افتح التطبيق ← ⚙️ ← فعّل «الظهور فوق "
                        + "التطبيقات»، وبعدين شغّل الفقاعة من جديد.");
                setStatus("⚠️ ما قدرت أعرض الفقاعة. فعّل إذن الظهور فوق التطبيقات.");
            }
        }
        bubble.setAlpha(1f);
        bubble.setState(sharedState);
        scheduleIdleFade();
    }

    private void clampBubble() {
        int w = Ui.dp(this, BUBBLE_W_DP);
        int h = Ui.dp(this, BUBBLE_H_DP);
        int peek = Ui.dp(this, 12); // part that may tuck off-edge
        bubbleParams.x = Ui.clampBubbleX(bubbleParams.x, screenW(),
                w, peek);
        bubbleParams.y = Ui.clampBubbleY(bubbleParams.y, screenH(),
                h, Ui.dp(this, 24));
    }

    /** Hide bubble+panel until shown again (menu/notification/app). */
    private void hideBubbleUntilShown() {
        hidePanel();
        hideQuickMenu();
        removeView(bubble);
        bubbleAdded = false;
        if (bubble != null) bubble.stopPulse();
        setStatus("🙈 الفقاعة مخفية. رجّعها من إشعار MZOU/7 AI "
                + "«إظهار الفقاعة» أو من التطبيق.");
        appendLog("🙈 خبّيت الفقاعة؛ إظهارها من الإشعار أو التطبيق.");
    }

    private void scheduleIdleFade() {
        handler.removeCallbacks(idleFade);
        handler.postDelayed(idleFade, 4000);
    }

    private final View.OnTouchListener bubbleTouch = new View.OnTouchListener() {
        @Override
        public boolean onTouch(View v, MotionEvent e) {
            if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
            velocityTracker.addMovement(e);
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartX = bubbleParams.x;
                    dragStartY = bubbleParams.y;
                    dragTouchX = e.getRawX();
                    dragTouchY = e.getRawY();
                    dragMoved = false;
                    longPressFired = false;
                    // Instant visible + haptic feedback on touch-down,
                    // so the short double-tap window never feels dead.
                    bubble.animate().alpha(1f).scaleX(0.93f).scaleY(0.93f)
                            .setDuration(70).start();
                    try {
                        v.performHapticFeedback(android.view
                                .HapticFeedbackConstants.VIRTUAL_KEY);
                    } catch (Exception ignored) {
                    }
                    handler.removeCallbacks(idleFade);
                    handler.postDelayed(longPressAction, 500);
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int dx = (int) (e.getRawX() - dragTouchX);
                    int dy = (int) (e.getRawY() - dragTouchY);
                    if (!dragMoved
                            && Math.hypot(dx, dy) > Ui.dp(FloatingService.this, 8)) {
                        dragMoved = true;
                        handler.removeCallbacks(longPressAction);
                        handler.removeCallbacks(singleTapAction);
                        hideQuickMenu();
                        bubble.animate().scaleX(1.04f).scaleY(1.04f)
                                .setDuration(110).start();
                    }
                    if (dragMoved) {
                        bubbleParams.x = dragStartX + dx;
                        bubbleParams.y = dragStartY + dy;
                        clampBubble();
                        updateBubbleLayout();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPressAction);
                    bubble.animate().scaleX(1f).scaleY(1f)
                            .setDuration(130).start();
                    float vx = 0f, vy = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        vx = velocityTracker.getXVelocity();
                        vy = velocityTracker.getYVelocity();
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    if (dragMoved) {
                        flingThenSnap(vx, vy);
                    } else if (!longPressFired
                            && e.getAction() == MotionEvent.ACTION_UP) {
                        long now = System.currentTimeMillis();
                        if (now - lastTapAt < 260) {
                            // Double-tap: voice conversation toggle.
                            lastTapAt = 0;
                            handler.removeCallbacks(singleTapAction);
                            hidePanel();
                            toggleConversation();
                        } else {
                            lastTapAt = now;
                            // Short window so a double-tap can win;
                            // touch-down feedback already fired.
                            handler.postDelayed(singleTapAction, 220);
                        }
                    }
                    scheduleIdleFade();
                    return true;
                default:
                    return false;
            }
        }
    };

    private void updateBubbleLayout() {
        if (!bubbleAdded) return;
        try {
            wm.updateViewLayout(bubble, bubbleParams);
        } catch (Exception ignored) {
        }
    }

    /** Light inertia from the real fling velocity, then snap + save. */
    private void flingThenSnap(float vx, float vy) {
        float speed = (float) Math.hypot(vx, vy);
        if (speed < 650f) {
            snapBubbleToEdge(240);
            return;
        }
        final int fromX = bubbleParams.x;
        final int fromY = bubbleParams.y;
        // ~180ms of travel, damped: a gentle throw, never a launch.
        final int throwX = Math.round(vx * 0.16f);
        final int throwY = Math.round(vy * 0.16f);
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(190);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float f = (Float) a.getAnimatedValue();
                bubbleParams.x = fromX + Math.round(throwX * f);
                bubbleParams.y = fromY + Math.round(throwY * f);
                clampBubble();
                updateBubbleLayout();
            }
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator a) {
                snapBubbleToEdge(220);
            }
        });
        anim.start();
    }

    private void snapBubbleToEdge(long duration) {
        int w = Ui.dp(this, BUBBLE_W_DP);
        int peek = Ui.dp(this, 10);
        final int targetX = Ui.snapBubbleX(bubbleParams.x, screenW(),
                w, peek);
        final int fromX = bubbleParams.x;
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(duration);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float f = (Float) a.getAnimatedValue();
                bubbleParams.x = Math.round(fromX + (targetX - fromX) * f);
                updateBubbleLayout();
            }
        });
        anim.start();
        prefs.edit()
                .putInt("bubble_x", targetX)
                .putInt("bubble_y", bubbleParams.y)
                .apply();
    }

    // ------------------------------------------------------------------
    // Long-press quick menu
    // ------------------------------------------------------------------

    private void showQuickMenu() {
        hideQuickMenu();
        quickMenu = new LinearLayout(this);
        quickMenu.setOrientation(LinearLayout.VERTICAL);
        quickMenu.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        quickMenu.setBackground(Ui.glassCard(20, this));
        quickMenu.setPadding(Ui.dp(this, 12), Ui.dp(this, 12),
                Ui.dp(this, 12), Ui.dp(this, 12));
        quickMenu.setElevation(Ui.dp(this, 14));

        quickMenu.addView(Ui.text(this, "خيارات سريعة", 15, Ui.TEXT, true),
                Ui.matchWrap(this, 0));
        Ui.animateIn(quickMenu);

        // System options only — no feature shortcuts here.
        if (isTaskRunning()) {
            Button stopTask = Ui.button(this,
                    "⏹  إيقاف المهمة الحالية", Ui.CARD2, Ui.AMBER);
            stopTask.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.feedback(v);
                    hideQuickMenu();
                    stopTaskNow();
                }
            });
            quickMenu.addView(stopTask, Ui.matchWrap(this, 10));
        }

        Button hide = Ui.button(this,
                "🙈  إخفاء الفقاعة (رجّعها من الإشعار)",
                Ui.CARD2, Ui.TEXT);
        hide.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                hideQuickMenu();
                hideBubbleUntilShown();
            }
        });
        quickMenu.addView(hide, Ui.matchWrap(this, 10));

        Button openApp = Ui.button(this, "🏠  فتح التطبيق الرئيسي", Ui.CARD2, Ui.TEXT);
        openApp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                hideQuickMenu();
                Intent i = new Intent(FloatingService.this, MainActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        });
        quickMenu.addView(openApp, Ui.matchWrap(this, 8));

        Button stop = Ui.button(this, "⛔  إيقاف الخدمة", Ui.RED, Color.WHITE);
        stop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                stopSelf();
            }
        });
        quickMenu.addView(stop, Ui.matchWrap(this, 8));

        Button cancel = Ui.button(this, "إلغاء", Ui.CARD2, Ui.MUTED);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                hideQuickMenu();
            }
        });
        quickMenu.addView(cancel, Ui.matchWrap(this, 8));

        int width = Math.min(Ui.dp(this, 250),
                (int) (screenW() * 0.78f));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        int size = Ui.dp(this, BUBBLE_W_DP);
        p.x = bubbleParams.x + size / 2 < screenW() / 2
                ? Math.max(Ui.dp(this, 10), bubbleParams.x)
                : Math.min(screenW() - width - Ui.dp(this, 10),
                        bubbleParams.x + size - width);
        int estH = Ui.dp(this, isTaskRunning() ? 340 : 290);
        p.y = Math.max(Ui.dp(this, 30),
                Math.min(bubbleParams.y,
                        Math.max(Ui.dp(this, 30), screenH() - estH)));
        try {
            wm.addView(quickMenu, p);
        } catch (Exception ignored) {
        }
    }

    private void hideQuickMenu() {
        removeView(quickMenu);
        quickMenu = null;
    }

    // ------------------------------------------------------------------
    // Command panel
    // ------------------------------------------------------------------

    private void togglePanel() {
        if (panelOpen) hidePanel();
        else showPanel();
    }

    private int panelWidth() {
        // ~78% of the screen at most, capped at 340dp.
        int pct = prefs.getInt("panel_w_pct", 78);
        return Ui.panelWidthPx(screenW(), pct, Ui.dp(this, 340));
    }

    private void showPanel() {
        if (panel == null) buildPanel();
        if (panelOpen) return;
        // Compact height: at most ~52% of screen, content scrolls.
        if (panelRoot instanceof MaxHeightScrollView) {
            ((MaxHeightScrollView) panelRoot).maxHeightPx =
                    (int) (screenH() * 0.52f);
        }
        int width = panelWidth();
        panelParams = new WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.LEFT;
        panelParams.softInputMode =
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        panelParams.x = prefs.getInt("panel_x", (screenW() - width) / 2);
        panelParams.y = prefs.getInt("panel_y", (int) (screenH() * 0.42f));
        clampPanel();
        removeView(panelRoot); // in case a close-fade is still attached
        try {
            wm.addView(panelRoot, panelParams);
            panelOpen = true;
            panelRoot.setAlpha(0f);
            panelRoot.setScaleX(0.96f);
            panelRoot.setScaleY(0.96f);
            panelRoot.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(170).start();
            refreshPanelState();
            bubble.animate().alpha(1f).setDuration(150).start();
            handler.removeCallbacks(idleFade);
            // After measuring, keep the whole panel on screen.
            panelRoot.post(new Runnable() {
                @Override public void run() {
                    clampPanel();
                    updatePanelLayout();
                }
            });
        } catch (Exception ignored) {
        }
    }

    private void clampPanel() {
        if (panelParams == null) return;
        int width = panelWidth();
        panelParams.x = Math.max(Ui.dp(this, 6),
                Math.min(panelParams.x, screenW() - width - Ui.dp(this, 6)));
        int height = panelRoot != null && panelRoot.getHeight() > 0
                ? panelRoot.getHeight() : Ui.dp(this, 260);
        panelParams.y = Math.max(Ui.dp(this, 24),
                Math.min(panelParams.y, Math.max(Ui.dp(this, 24),
                        screenH() - height - Ui.dp(this, 16))));
    }

    private void updatePanelLayout() {
        if (!panelOpen) return;
        try {
            wm.updateViewLayout(panelRoot, panelParams);
        } catch (Exception ignored) {
        }
    }

    private void hidePanel() {
        if (panelOpen) {
            panelOpen = false;
            final View closing = panelRoot;
            closing.animate().alpha(0f).scaleX(0.97f).scaleY(0.97f)
                    .setDuration(120)
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            removeView(closing);
                            closing.setAlpha(1f);
                            closing.setScaleX(1f);
                            closing.setScaleY(1f);
                        }
                    }).start();
        }
        scheduleIdleFade();
    }

    private void refreshPanelState() {
        applyMascotState(sharedState);
        if (panelStateView != null) {
            Ui.styleStatePill(panelStateView, sharedState, this);
        }
        if (statusView != null
                && sharedState == Ui.AgentState.WAITING_APPROVAL) {
            statusView.setText(Ui.waitingText(sharedStatus));
            statusView.setTextColor(Ui.AMBER);
        } else if (statusView != null) {
            statusView.setTextColor(Ui.MUTED);
        }
        if (stopButton != null) {
            stopButton.setVisibility(isTaskRunning()
                    ? View.VISIBLE : View.GONE);
        }
        refreshPanelWork();
    }

    /** Work banner in the small panel: current/queued job + cancel. */
    private void refreshPanelWork() {
        if (panelWorkBanner == null) return;
        WorkEngine.Job job = WorkStore.resumeCandidate(this);
        if (job == null || !job.isActive()) {
            panelWorkBanner.setVisibility(View.GONE);
            return;
        }
        panelWorkBanner.setVisibility(View.VISIBLE);
        if (panelWorkText != null) {
            String text = "▶ الشغل: " + job.describeAr()
                    + (job.status == WorkEngine.Status.RUNNING
                            ? ""
                            : " — قل «ارجعي كملي الشغل» وبكمل من نفس النقطة.");
            if (!text.equals(panelWorkText.getText().toString())) {
                panelWorkText.setText(text);
            }
        }
    }

    /**
     * Single funnel for the live state: header/bubble/panel/cursors all
     * read the same truth. Explicit coordinator state wins; inference
     * from status text only fills in between explicit updates.
     */
    void applyState(final Ui.AgentState newState, final String detail) {
        if (newState == null) return;
        handler.post(new Runnable() {
            @Override public void run() {
                sharedState = newState;
                if (detail != null && !detail.isEmpty()) {
                    sharedStatus = detail;
                    if (statusView != null) statusView.setText(detail);
                }
                if (bubble != null) bubble.setState(newState);
                applyMascotState(newState);
                refreshPanelState();
                if (cursors != null) {
                    if (newState == Ui.AgentState.READY) {
                        if (!isTaskRunning()) cursors.hide();
                    } else if (newState == Ui.AgentState.ERROR
                            || newState == Ui.AgentState.WAITING_APPROVAL
                            || isTaskRunning()
                            || newState.isBusy()) {
                        cursors.setState(newState);
                    }
                }
            }
        });
    }

    private String assistantName() {
        return AssistantPersona.name(this);
    }

    /** Mascot override for listening/speaking/celebrating. */
    private void setMascotMode(MascotView.Mode mode, long holdMs) {
        mascotOverrideMode = mode;
        mascotOverrideUntil = holdMs > 0
                ? System.currentTimeMillis() + holdMs : Long.MAX_VALUE;
        if (panelMascot != null) panelMascot.setMode(mode);
        if (bubble != null) bubble.setMascotMode(mode);
    }

    private void clearMascotOverride() {
        mascotOverrideMode = null;
        mascotOverrideUntil = 0;
        applyMascotState(sharedState);
    }

    private void applyMascotState(Ui.AgentState state) {
        if (mascotOverrideMode != null
                && System.currentTimeMillis() < mascotOverrideUntil) {
            if (panelMascot != null) {
                panelMascot.setMode(mascotOverrideMode);
            }
            if (bubble != null) bubble.setMascotMode(mascotOverrideMode);
            return;
        }
        mascotOverrideMode = null;
        if (panelMascot != null) panelMascot.setState(state);
        if (bubble != null) bubble.setMascotState(state);
    }

    private void celebrateMascot() {
        setMascotMode(MascotView.Mode.CELEBRATE, 2600);
        if (panelMascot != null) panelMascot.celebrate();
    }

    /** Text+notification twin of the spoken completion report. */
    private void announceDone(String summary, boolean success) {
        String spoken = success
                ? AssistantPersona.completionSpoken(summary)
                : AssistantPersona.failureSpoken(summary);
        AppNotify.notify(this, AppNotify.TASK,
                assistantName() + (success ? " — خلصت" : " — وقفت"),
                spoken, "chat");
        AssistantPersona.recordExchange(this, "", spoken);
        if (success) celebrateMascot();
    }

    /**
     * After a wake session goes idle, the full engine sleeps
     * (service stops, bubble goes) and only the tiny wake-name
     * listener remains. Never sleeps mid-work/conversation.
     */
    private void scheduleWakeSleep() {
        if (!wakeSession) return;
        if (wakeIdleRunnable != null) {
            handler.removeCallbacks(wakeIdleRunnable);
        }
        wakeIdleRunnable = new Runnable() {
            @Override public void run() {
                if (!wakeSession || conversationMode
                        || isTaskRunning()
                        || WorkStore.hasActiveWork(
                                FloatingService.this)) {
                    scheduleWakeSleep();
                    return;
                }
                appendLog("🌙 خلصنا، برجع نام. ناديني «يا "
                        + assistantName() + "» وبصحى.");
                wakeSession = false;
                stopSelf();
            }
        };
        handler.postDelayed(wakeIdleRunnable, 30000);
    }

    private void inferAndApply(String message) {
        // An explicit coordinator update in the last 1.5s wins.
        if (System.currentTimeMillis() - explicitStateAt < 1500) return;
        Ui.AgentState inferred = Ui.inferState(message, isTaskRunning());
        if (inferred != null && inferred != sharedState) {
            applyState(inferred, null);
        }
    }

    private void stopTaskNow() {
        // v18 final stop: durable lock, loop ends, nothing resumes
        // by itself until «ارجعي كملي الشغل».
        StopLock.engage(this, currentJobId);
        stopLoop(false);
        if (jobRetryRunnable != null) {
            handler.removeCallbacks(jobRetryRunnable);
            jobRetryRunnable = null;
        }
        if (gameSession != null && gameSession.isRunning()) {
            gameSession.stop("أوقفت اللعب فوراً.");
        }
        pauseWork();
        CoreHub.pauseCurrent();
        if (engine != null) engine.stop();
        executor.cancel();
        cursors.hide();
        sharedTask = "";
        applyState(Ui.AgentState.READY, "⛔ أوقفت الشغل وحفظت خطوته.");
        appendLog("⛔ ضغطت إيقاف. الشغل محفوظ؛ قل «ارجعي كملي "
                + "الشغل» وبكمل من نفس النقطة.");
        setStatus("⛔ أوقفت الشغل وحفظت خطوته. قل «ارجعي كملي الشغل».");
        refreshPanelWork();
    }

    /**
     * v8 compact panel: state + one command row + short log only.
     * No feature buttons, chips, apps grid or mode banners — every
     * capability is reached by saying it (SystemRouter).
     */
    private void buildPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panel.setBackground(Ui.panelGlass(this));
        panel.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 12));
        panel.setElevation(Ui.dp(this, 16));

        LinearLayout titleBar = new LinearLayout(this);
        titleBar.setOrientation(LinearLayout.HORIZONTAL);
        titleBar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        titleBar.setGravity(Gravity.CENTER_VERTICAL);
        panelMascot = new MascotView(this);
        panelMascot.setFreeFox(true);
        panelMascot.setState(sharedState);
        int orbSize = Ui.dp(this, 42);
        LinearLayout.LayoutParams orbParams =
                new LinearLayout.LayoutParams(orbSize, orbSize);
        orbParams.setMarginEnd(Ui.dp(this, 8));
        titleBar.addView(panelMascot, orbParams);
        TextView title = Ui.text(this,
                "⠿ " + assistantName() + " · MZOU/7", 16,
                Ui.TEXT, true);
        titleBar.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        panelStateView = Ui.statePill(this, sharedState);
        titleBar.addView(panelStateView);
        TextView closeBtn = Ui.text(this, "✕", 16, Ui.TEXT, true);
        closeBtn.setGravity(Gravity.CENTER);
        closeBtn.setBackground(Ui.circleGlow(false, this));
        closeBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 6),
                Ui.dp(this, 12), Ui.dp(this, 6));
        closeBtn.setClickable(true);
        closeBtn.setContentDescription("إغلاق اللوحة");
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        closeParams.setMarginStart(Ui.dp(this, 8));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                hidePanel();
            }
        });
        titleBar.addView(closeBtn, closeParams);
        titleBar.setOnTouchListener(panelDragTouch);
        panel.addView(titleBar, Ui.matchWrap(this, 0));

        statusView = Ui.text(this,
                sharedStatus.isEmpty()
                        ? "قل أي مهمة بعاميتك…"
                        : sharedStatus,
                12.5f, Ui.MUTED, false);
        statusView.setMaxLines(2);
        panel.addView(statusView, Ui.matchWrap(this, 6));

        panelWorkBanner = new LinearLayout(this);
        panelWorkBanner.setOrientation(LinearLayout.HORIZONTAL);
        panelWorkBanner.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panelWorkBanner.setGravity(Gravity.CENTER_VERTICAL);
        panelWorkBanner.setBackground(Ui.pendingGlass(this));
        panelWorkBanner.setPadding(Ui.dp(this, 10), Ui.dp(this, 8),
                Ui.dp(this, 10), Ui.dp(this, 8));
        panelWorkText = Ui.text(this, "", 12,
                Ui.ACCENT2, true);
        panelWorkText.setMaxLines(3);
        panelWorkBanner.addView(panelWorkText,
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView cancelWork = Ui.text(this, "إلغاء الشغل", 12.5f,
                Ui.AMBER, true);
        cancelWork.setGravity(Gravity.CENTER);
        cancelWork.setBackground(Ui.roundedStroke(Ui.CARD2,
                Color.argb(255, 176, 122, 79), 1, 999, this));
        cancelWork.setPadding(Ui.dp(this, 12), Ui.dp(this, 7),
                Ui.dp(this, 12), Ui.dp(this, 7));
        cancelWork.setClickable(true);
        cancelWork.setContentDescription("إلغاء الشغل الحالي");
        cancelWork.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                if (cancelWork()) {
                    appendLog("🗑 ألغيت الشغل الحالي.");
                    setStatus("🗑 ألغيت الشغل الحالي.");
                }
                refreshPanelWork();
            }
        });
        LinearLayout.LayoutParams cancelParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelParams.setMarginStart(Ui.dp(this, 8));
        panelWorkBanner.addView(cancelWork, cancelParams);
        panelWorkBanner.setVisibility(View.GONE);
        panel.addView(panelWorkBanner, Ui.matchWrap(this, 8));
        refreshPanelWork();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        input = new EditText(this);
        input.setHint("شو المهمة؟");
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(15);
        input.setMaxLines(2);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(Ui.roundedStroke(Ui.CARD,
                Ui.STROKE, 1, 24, this));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 9),
                Ui.dp(this, 12), Ui.dp(this, 9));
        input.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        input.setTextDirection(View.TEXT_DIRECTION_RTL);
        input.setOnEditorActionListener(
                new TextView.OnEditorActionListener() {
                    @Override public boolean onEditorAction(
                            TextView v, int actionId,
                            android.view.KeyEvent event) {
                        if (actionId == EditorInfo.IME_ACTION_SEND) {
                            runCommand(input.getText().toString());
                            return true;
                        }
                        return false;
                    }
                });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,
                    int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s,
                    int start, int before, int count) {
                if (panelMascot != null) {
                    float x = ((s.length() % 12) / 11f) * 1.4f - 0.7f;
                    panelMascot.lookAt(x, 0.65f);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inputParams.setMarginEnd(Ui.dp(this, 6));
        row.addView(input, inputParams);

        Button mic = Ui.button(this, "🎤", Ui.CARD2, Ui.ACCENT);
        mic.setBackground(Ui.circleGlow(false, this));
        mic.setContentDescription("ميكروفون");
        mic.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                startListening();
            }
        });
        LinearLayout.LayoutParams micParams = new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        micParams.setMarginEnd(Ui.dp(this, 6));
        row.addView(mic, micParams);

        Button send = Ui.button(this, "➤", Ui.ACCENT, Color.WHITE);
        send.setBackground(Ui.circleGlow(true, this));
        send.setContentDescription("إرسال");
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                runCommand(input.getText().toString());
            }
        });
        row.addView(send, new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        panel.addView(row, Ui.matchWrap(this, 8));

        stopButton = Ui.button(this, "⛔ إيقاف المهمة", Ui.RED, Color.WHITE);
        stopButton.setVisibility(isTaskRunning()
                ? View.VISIBLE : View.GONE);
        stopButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                stopTaskNow();
            }
        });
        panel.addView(stopButton, Ui.matchWrap(this, 8));

        java.util.List<String> history = logSnapshot();
        logView = Ui.text(this,
                history.isEmpty()
                        ? "هون بتظهر خطوات التنفيذ الحقيقية."
                        : joinLines(history),
                12, Ui.MUTED, false);
        logScroll = new ScrollView(this);
        logScroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        logScroll.setBackground(Ui.roundedStroke(
                Color.argb(255, 247, 245, 242),
                Ui.STROKE_SOFT, 1, 18, this));
        logScroll.setPadding(Ui.dp(this, 10), Ui.dp(this, 7),
                Ui.dp(this, 10), Ui.dp(this, 7));
        logScroll.addView(logView);
        logScroll.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (v.getParent() != null) {
                    v.getParent()
                            .requestDisallowInterceptTouchEvent(true);
                }
                return false;
            }
        });
        LinearLayout.LayoutParams logParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 76));
        logParams.topMargin = Ui.dp(this, 8);
        panel.addView(logScroll, logParams);

        panelRoot = new MaxHeightScrollView(this);
        panelRoot.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        panelRoot.setFillViewport(true);
        panelRoot.addView(panel);
    }

    /** ScrollView capped at maxHeightPx so the panel stays compact. */
    static class MaxHeightScrollView extends ScrollView {
        int maxHeightPx = 0;
        MaxHeightScrollView(Context c) { super(c); }
        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            if (maxHeightPx > 0) {
                int capped = MeasureSpec.makeMeasureSpec(maxHeightPx,
                        MeasureSpec.AT_MOST);
                super.onMeasure(widthSpec, capped);
                return;
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private static String joinLines(java.util.List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        return sb.toString();
    }

    /** Suggestions as plain text now — no chips in the panel. */
    private void showSuggestions(final List<String> suggestions) {
        if (suggestions == null || suggestions.isEmpty()) return;
        StringBuilder sb = new StringBuilder("قصدك: ");
        for (int i = 0; i < suggestions.size(); i++) {
            if (i > 0) sb.append("، ");
            sb.append("«").append(suggestions.get(i)).append("»");
        }
        sb.append("؟ اكتبها أو قلها.");
        appendLog(sb.toString());
        setStatus(sb.toString());
    }

    // Panel drag by title bar.
    private int panelDragStartX;
    private int panelDragStartY;
    private float panelTouchX;
    private float panelTouchY;

    private final View.OnTouchListener panelDragTouch =
            new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            if (v.getParent() != null) {
                                v.getParent()
                                        .requestDisallowInterceptTouchEvent(
                                                true);
                            }
                            panelDragStartX = panelParams.x;
                            panelDragStartY = panelParams.y;
                            panelTouchX = e.getRawX();
                            panelTouchY = e.getRawY();
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            panelParams.x = panelDragStartX
                                    + (int) (e.getRawX() - panelTouchX);
                            panelParams.y = panelDragStartY
                                    + (int) (e.getRawY() - panelTouchY);
                            clampPanel();
                            updatePanelLayout();
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            prefs.edit()
                                    .putInt("panel_x", panelParams.x)
                                    .putInt("panel_y", panelParams.y)
                                    .apply();
                            return true;
                        default:
                            return false;
                    }
                }
            };

    private void appendLog(final String line) {
        if (line != null) lastLoggedLine = line;
        pushSharedLog(line);
        // The user's own words must not drive the state machine.
        if (line == null || !line.startsWith("🧑")) inferAndApply(line);
        handler.post(new Runnable() {
            @Override public void run() {
                if (panel == null) buildPanel();
                if (logView == null) return;
                logView.setText(joinLines(logSnapshot()));
                if (logScroll != null) {
                    logScroll.post(new Runnable() {
                        @Override public void run() {
                            logScroll.fullScroll(View.FOCUS_DOWN);
                        }
                    });
                }
                refreshPanelState(); // stop button tracks real task
            }
        });
    }

    /** Core-engine listener shared by tool tasks and resume. */
    private CoreHub.Listener coreListener() {
        return new CoreHub.Listener() {
            @Override public void onStatus(final String message) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        setStatus(message);
                        inferAndApply(message);
                    }
                });
            }
            @Override public void onLog(final String line) {
                handler.post(new Runnable() {
                    @Override public void run() { appendLog(line); }
                });
            }
            @Override public boolean confirm(String title, String message) {
                return agentListener.confirm(title, message);
            }
            @Override public void onFinished(final String summary) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        boolean failed = summary != null
                                && summary.contains("⚠️");
                        if (summary != null && !summary.trim().isEmpty()) {
                            appendLog((failed ? "" : "✅ ") + summary);
                        }
                        sharedTask = "";
                        applyState(failed ? Ui.AgentState.ERROR
                                        : Ui.AgentState.READY,
                                summary == null || summary.isEmpty()
                                        ? "جاهز لمهمة جديدة." : summary);
                        setStatus(summary == null
                                ? "جاهز لمهمة جديدة." : summary);
                        announceDone(summary, !failed);
                        if (conversationMode || lastCommandFromVoice) {
                            speakThenListen(summary);
                        }
                        handler.postDelayed(new Runnable() {
                            @Override public void run() {
                                processWorkQueue(false);
                            }
                        }, 800);
                    }
                });
            }
        };
    }

    /** System answer in chat/log; status pill gets the first line. */
    private void answerSystem(String text) {
        if (text == null || text.trim().isEmpty()) return;
        AssistantPersona.recordExchange(this, "", text);
        appendLog(text);
        String first = text.split("\n")[0];
        setStatus(first.length() > 110
                ? first.substring(0, 110) + "…" : first);
        sharedTask = "";
        applyState(Ui.AgentState.READY, first);
        // v18 voice policy: written chat is not read aloud; during
        // a long/continuous task the speaker stays quiet except
        // new/important/finish events (handled by their callers).
        boolean longTask = loopKind != ContinuousTasks.Kind.NONE
                || isTaskRunning();
        VoicePolicy.Event ev = (conversationMode
                || lastCommandFromVoice)
                ? VoicePolicy.Event.VOICE_REPLY
                : VoicePolicy.Event.CHAT_TEXT;
        if (VoicePolicy.shouldSpeak(ev, longTask, false,
                conversationMode || lastCommandFromVoice)) {
            if (conversationMode) {
                speakThenListen(text);
            } else {
                speak(AssistantPersona.humanizeSpoken(text), false);
            }
        }
        scheduleWakeSleep();
    }

    // ------------------------------------------------------------------
    // v14 durable work queue: creation starts at once, engine picks
    // the tool, work resumes from the same step. No waiting state.
    // ------------------------------------------------------------------

    /** Enqueue a creation job and start it now (or queue behind work). */
    private void startCreationJob(final String task) {
        String category = ExternalTools.jobCategory(task);
        WorkEngine.Job job = WorkStore.enqueue(this, task, category);
        appendLog("🗂 " + AssistantPersona.ack(task)
                + " استلمت الشغل وببدأ فوراً: «" + task
                + "». بختار أنسب أداة مثبتة مجانية، وإلا موقعاً "
                + "رسمياً مجانياً، وبفتحها وبشتغل جواتها — دون ما "
                + "أسألك وين نشتغل.");
        setStatus("🗂 ببدأ الشغل فوراً…");
        WorkScheduler.schedule(this, 60000);
        refreshPanelWork();
        if (!processWorkQueue(false)) {
            appendLog("⏳ في شغل شغال هلا، فحطيت هاد بالطابور "
                    + "وبيبدأ لحاله بس يخلص اللي قبله.");
            setStatus("🗂 الشغل بالطابور وبيبدأ لحاله.");
        }
    }

    /**
     * Starts the next job if nothing is running. auto=true (service
     * start / sticky restart / retry timer): queued, paused and
     * retry-due failed jobs resume by themselves; a job waiting for
     * the user's tap never auto-starts. Returns true if started.
     */
    private boolean processWorkQueue(boolean auto) {
        // v18: after a final stop, no auto start/retry/continuation.
        if (auto && !StopLock.mayAutoStart(StopLock.isLocked(this))) {
            return false;
        }
        if (!currentJobId.isEmpty()) return false;
        if (engine != null && engine.isRunning()) return false;
        if (CoreHub.isRunning()) return false;
        if (gameSession != null && gameSession.isRunning()) return false;
        java.util.List<WorkEngine.Job> jobs = WorkStore.load(this);
        WorkEngine.Job next = WorkEngine.nextQueued(jobs);
        if (next == null && auto) {
            WorkEngine.Job cand = WorkEngine.resumeCandidate(jobs);
            if (cand != null
                    && (cand.status == WorkEngine.Status.PAUSED
                        || cand.status == WorkEngine.Status.RUNNING
                        || (cand.status == WorkEngine.Status.FAILED
                            && WorkEngine.shouldAutoRetry(cand)
                            && cand.nextRetryAt
                                    <= System.currentTimeMillis()))) {
                next = cand;
            }
        }
        if (next == null) return false;
        runJob(next, false);
        return true;
    }

    /** «ارجعي كملي الشغل»: resume the same job/tool/step. */
    private boolean resumeWork() {
        StopLock.release(this);
        if (!currentJobId.isEmpty()
                || (engine != null && engine.isRunning())) {
            appendLog("▶ الشغل شغال هلا أصلاً؛ بتابع من نفس النقطة.");
            setStatus("▶ الشغل شغال هلا.");
            return true;
        }
        WorkEngine.Job cand = WorkStore.resumeCandidate(this);
        if (cand != null && cand.isActive()) {
            appendLog("▶ برجع أكمل الشغل من نفس النقطة: "
                    + cand.describeAr());
            runJob(cand, true);
            return true;
        }
        if (CoreHub.resumeSaved(this, coreListener())) {
            applyState(Ui.AgentState.EXECUTING,
                    "▶️ بستأنف مهمة الأدوات المحفوظة…");
            setStatus("▶️ بستأنف مهمة الأدوات المحفوظة…");
            return true;
        }
        answerSystem("ما في شغل محفوظ أكمله هلا. قل مثلاً «منتج "
                + "فيديو عن قطط» وببدأ فوراً.");
        return false;
    }

    /** Pause the current job at its saved step (resumable). */
    private boolean pauseWork() {
        String id = !currentJobId.isEmpty() ? currentJobId
                : externalFollowJobId;
        if (id == null || id.isEmpty()) return false;
        WorkEngine.Job job = WorkStore.byId(this, id);
        // Clear follow ids first so the engine's finish callback
        // does not overwrite the paused state.
        externalFollowJobId = "";
        externalFollowTask = "";
        externalFollowTool = "";
        currentJobId = "";
        if (jobRetryRunnable != null) {
            handler.removeCallbacks(jobRetryRunnable);
            jobRetryRunnable = null;
        }
        if (job != null && job.isActive()) {
            job.status = WorkEngine.Status.PAUSED;
            job.addLog("أوقفت الشغل مؤقتاً وحفظت الخطوة.",
                    System.currentTimeMillis());
            WorkStore.update(this, job);
        }
        if (engine != null) engine.stop();
        refreshPanelWork();
        return job != null;
    }

    /** Cancel the current/most-recent active job for real. */
    private boolean cancelWork() {
        WorkEngine.Job job = !currentJobId.isEmpty()
                ? WorkStore.byId(this, currentJobId)
                : WorkStore.resumeCandidate(this);
        if (job == null || !job.isActive()) return false;
        boolean wasCurrent = job.id.equals(currentJobId);
        externalFollowJobId = "";
        externalFollowTask = "";
        externalFollowTool = "";
        currentJobId = "";
        if (jobRetryRunnable != null) {
            handler.removeCallbacks(jobRetryRunnable);
            jobRetryRunnable = null;
        }
        job.status = WorkEngine.Status.CANCELLED;
        job.addLog("ألغيت الشغل بطلبك.", System.currentTimeMillis());
        WorkStore.update(this, job);
        if (wasCurrent && engine != null) engine.stop();
        refreshPanelWork();
        handler.postDelayed(new Runnable() {
            @Override public void run() { processWorkQueue(false); }
        }, 800);
        return true;
    }

    /**
     * Runs one job: pick tool (named respected; resume keeps the
     * same tool; a failed job tries the next candidate), open it,
     * transfer the prompt, follow inside with the agent.
     */
    private void runJob(WorkEngine.Job job, boolean manualResume) {
        if (job == null) return;
        currentJobId = job.id;
        sharedTask = job.task;
        java.util.Set<String> installed =
                PhoneTools.installedPackages(this);
        ToolCatalog.Tool namedTool = ExternalTools.named(job.task);
        java.util.List<ToolCatalog.Tool> candidates = namedTool != null
                ? java.util.Collections.singletonList(namedTool)
                : ExternalTools.candidatesForCategory(
                        job.category, job.task, installed);
        if (candidates.isEmpty()) {
            ToolCatalog.Tool auto =
                    ExternalTools.autoChoice(job.task, installed);
            if (auto != null) candidates =
                    java.util.Collections.singletonList(auto);
        }
        if (candidates.isEmpty()) {
            job.status = WorkEngine.Status.FAILED;
            job.lastError = "ما لقيت أداة مناسبة لهالشغل.";
            job.addLog(job.lastError, System.currentTimeMillis());
            WorkStore.update(this, job);
            currentJobId = "";
            appendLog("⚠️ " + job.lastError
                    + " قل «ارجعي كملي الشغل» بعد ما تثبّت أداة.");
            refreshPanelWork();
            return;
        }
        // Tool selection: same tool on resume/pause/waiting; next
        // candidate after a failure; otherwise the best candidate.
        int index = Math.max(0, Math.min(job.toolIndex,
                candidates.size() - 1));
        if (job.status == WorkEngine.Status.FAILED
                && index + 1 < candidates.size()) {
            index++;
        }
        boolean keepSameTool = manualResume
                && (job.status == WorkEngine.Status.WAITING_USER
                    || job.status == WorkEngine.Status.PAUSED)
                && !job.toolId.isEmpty();
        ToolCatalog.Tool tool = null;
        if (keepSameTool) {
            tool = ToolCatalog.byId(job.toolId);
            if (tool != null) {
                for (int i = 0; i < candidates.size(); i++) {
                    if (candidates.get(i).id.equals(tool.id)) {
                        index = i;
                        break;
                    }
                }
            }
        }
        if (tool == null) tool = candidates.get(index);
        job.toolIndex = index;
        job.attempts++;
        job.status = WorkEngine.Status.RUNNING;
        job.stage = "فتح الأداة";
        job.step = "بفتح " + tool.name;
        job.toolId = tool.id;
        job.toolName = tool.name;
        job.toolUrl = tool.officialUrl;
        job.toolPackage = tool.androidPackage == null
                ? "" : tool.androidPackage;
        job.nextRetryAt = 0;
        job.addLog((manualResume ? "استأنفت" : "بدأت")
                + " الشغل على " + tool.name
                + " (محاولة " + job.attempts + ").",
                System.currentTimeMillis());
        WorkStore.update(this, job);
        refreshPanelWork();
        startForegroundWithNotification();

        // Open, trying the next candidate at once if opening fails.
        while (true) {
            applyState(Ui.AgentState.EXECUTING,
                    "🚀 بفتح " + tool.name + " وبنقل وصفك…");
            setStatus("🚀 بفتح " + tool.name + "…");
            cursors.setState(sharedState);
            String reason = namedTool != null
                    ? "احترمت الأداة اللي سمّيتها: " + tool.name + "."
                    : DestinationConstraints.reasonAr(tool, DestinationConstraints.parse(job.task));
            ExternalLauncher.Result res =
                    ExternalLauncher.launch(this, tool, job.task, reason);
            appendLog(res.messageAr);
            setStatus(res.messageAr.split("\n")[0]);
            if (res.opened) {
                job.stage = "الشغل داخل الأداة";
                job.step = "فتحت " + tool.name + " وبتابع جواتها";
                job.addLog("فتحت " + tool.name
                        + " وبدأت المتابعة جواتها.",
                        System.currentTimeMillis());
                WorkStore.update(this, job);
                refreshPanelWork();
                followExternal(res, tool.name, job);
                return;
            }
            job.lastError = res.messageAr;
            job.addLog("ما قدرت أفتح " + tool.name
                    + "، بجرّب بديلاً.", System.currentTimeMillis());
            if (index + 1 >= candidates.size()) break;
            index++;
            tool = candidates.get(index);
            job.toolIndex = index;
            job.toolId = tool.id;
            job.toolName = tool.name;
            job.toolUrl = tool.officialUrl;
            job.toolPackage = tool.androidPackage == null
                    ? "" : tool.androidPackage;
            job.step = "بجرّب أداة بديلة: " + tool.name;
            WorkStore.update(this, job);
            appendLog("↻ بجرّب أداة بديلة: " + tool.name);
        }
        // Every candidate failed to open: durable retry, not a loss.
        job.status = WorkEngine.Status.FAILED;
        job.stage = "فتح الأداة";
        job.step = "فشل فتح الأدوات المرشحة";
        job.nextRetryAt = System.currentTimeMillis()
                + WorkEngine.backoffMs(job.attempts);
        WorkStore.update(this, job);
        currentJobId = "";
        appendLog("⚠️ ما قدرت أفتح أي أداة مرشحة هلا. الشغل محفوظ "
                + "وبعيد المحاولة لحالي؛ أو قل «ارجعي كملي الشغل».");
        setStatus("⚠️ الشغل محفوظ وبعيد المحاولة لحالي.");
        applyState(Ui.AgentState.ERROR,
                "⚠️ الشغل محفوظ وبعيد المحاولة لحالي.");
        scheduleJobRetry(job);
        refreshPanelWork();
    }

    private void scheduleJobRetry(final WorkEngine.Job job) {
        WorkScheduler.schedule(this,
                Math.max(30000, job.nextRetryAt
                        - System.currentTimeMillis()));
        if (!WorkEngine.shouldAutoRetry(job)) return;
        if (jobRetryRunnable != null) {
            handler.removeCallbacks(jobRetryRunnable);
        }
        long delay = Math.max(1000,
                job.nextRetryAt - System.currentTimeMillis());
        jobRetryRunnable = new Runnable() {
            @Override public void run() {
                jobRetryRunnable = null;
                processWorkQueue(true);
            }
        };
        handler.postDelayed(jobRetryRunnable, delay);
        appendLog("↻ بعيد المحاولة لحالي بعد حوالي "
                + Math.max(1, delay / 1000)
                + " ثانية بأداة/نموذج بديل إن لزم.");
    }

    /** Agent follow-up finished: classify, persist, continue queue. */
    private void handleJobOutcome(String jobId, String summary) {
        WorkEngine.Job job = WorkStore.byId(this, jobId);
        currentJobId = "";
        if (job == null) {
            processWorkQueue(false);
            return;
        }
        int outcome = WorkEngine.classifyOutcome(summary);
        String clean = summary == null ? "" : summary.trim();
        if (outcome == WorkEngine.OUTCOME_DONE) {
            job.status = WorkEngine.Status.DONE;
            job.stage = "خلص";
            job.step = clean;
            job.result = clean;
            job.lastError = "";
            job.addLog("خلص الشغل: " + clean,
                    System.currentTimeMillis());
            WorkStore.update(this, job);
            appendLog("✅ خلص الشغل «" + job.task + "» على "
                    + job.toolName + ".");
            announceDone("خلصت الشغل على " + job.toolName
                    + ". " + clean, true);
            if (conversationMode || lastCommandFromVoice) {
                speakThenListen("خلصت الشغل على " + job.toolName
                        + ". " + clean);
            }
            startForegroundWithNotification();
            refreshPanelWork();
            handler.postDelayed(new Runnable() {
                @Override public void run() { processWorkQueue(false); }
            }, 800);
            return;
        }
        if (outcome == WorkEngine.OUTCOME_WAITING_USER) {
            job.status = WorkEngine.Status.WAITING_USER;
            job.stage = "بينتظر ضغطتك";
            job.step = clean;
            job.lastError = clean;
            job.addLog("وقف عند خطوة بتحتاجك: " + clean,
                    System.currentTimeMillis());
            WorkStore.update(this, job);
            appendLog("✋ الشغل وقف عند خطوة بتحتاج ضغطتك "
                    + "(دخول/كابتشا/دفع/نشر): " + clean
                    + "\nكمّلها بنفسك وبعدين قل «ارجعي كملي الشغل» "
                    + "وبرجع لنفس الأداة ونفس النقطة وبكمل.");
            setStatus("✋ الشغل بينتظر ضغطتك، وبعدها «ارجعي كملي الشغل».");
            applyState(Ui.AgentState.WAITING_APPROVAL,
                    "✋ الشغل بينتظر ضغطتك.");
            setMascotMode(MascotView.Mode.WAITING, 8000);
            WorkScheduler.notifyDone(this,
                    assistantName() + " — بينتظر ضغطتك",
                    AssistantPersona.humanizeSpoken(clean), false);
            if (conversationMode || lastCommandFromVoice) {
                speak("وقفت عند خطوة بتحتاج ضغطتك. "
                        + AssistantPersona.humanizeSpoken(clean)
                        + " كمّلها وقولّي ارجعي كملي الشغل.", false);
            }
            startForegroundWithNotification();
            refreshPanelWork();
            return;
        }
        if (outcome == WorkEngine.OUTCOME_STOPPED) {
            job.status = WorkEngine.Status.PAUSED;
            job.step = clean.isEmpty() ? job.step : clean;
            job.addLog("توقف الشغل وحفظت خطوته.",
                    System.currentTimeMillis());
            WorkStore.update(this, job);
            appendLog("⏸ الشغل محفوظ عند خطوته. قل «ارجعي كملي "
                    + "الشغل» وبكمل من نفس النقطة.");
            refreshPanelWork();
            return;
        }
        // Retryable: another tool/model/way before declaring a stop.
        job.status = WorkEngine.Status.FAILED;
        job.step = clean;
        job.lastError = clean;
        job.nextRetryAt = System.currentTimeMillis()
                + WorkEngine.backoffMs(job.attempts);
        job.addLog("وقف الشغل عند: " + clean,
                System.currentTimeMillis());
        WorkStore.update(this, job);
        if (WorkEngine.shouldAutoRetry(job)) {
            appendLog("↻ الشغل وقف عند خطوة، ما استسلمت: بعيد "
                    + "المحاولة لحالي بأداة/نموذج بديل من نفس "
                    + "النقطة. آخر توقف: " + clean);
            setStatus("↻ بعيد محاولة الشغل لحالي…");
            scheduleJobRetry(job);
        } else {
            appendLog("⏸ جرّبت بدائل كثيرة ولسا الشغل واقف عند: "
                    + clean + "\nالشغل محفوظ كاملاً؛ قل «ارجعي كملي "
                    + "الشغل» وبرجع أكمل من نفس النقطة.");
            setStatus("⏸ الشغل محفوظ. قل «ارجعي كملي الشغل».");
            announceDone(clean, false);
            if (conversationMode || lastCommandFromVoice) {
                speakThenListen(clean);
            }
            WorkScheduler.schedule(this, 300000);
        }
        startForegroundWithNotification();
        refreshPanelWork();
    }

    private void followExternal(final ExternalLauncher.Result res,
                                final String toolName,
                                final WorkEngine.Job job) {
        externalFollowTask = job.task;
        externalFollowTool = toolName;
        externalFollowJobId = job.id;
        appendLog("🤖 بتابع جوات " + toolName
                + ": بلصق الوصف وبنفّذ، وبوقف عند تسجيل "
                + "الدخول/الكابتشا/الدفع/النشر وبطلب ضغطتك، "
                + "وبعدين بكمل.");
        String instruction = ExternalTools.agentInstruction(
                toolName, job.task, res.prefilled, res.clipboardVerified);
        if (MontageChecklist.isMontageTask(job.task)) {
            instruction += "\n"
                    + MontageChecklist.instructionAr(job.task);
        }
        DestinationConstraints.Constraints cons =
                DestinationConstraints.parse(job.task);
        if (cons.any()) {
            instruction += "\n"
                    + DestinationConstraints.instructionAr(cons);
        }
        instruction += "\n" + SignInFlow.instructionAr();
        if (job.attempts > 1 || !job.step.isEmpty()) {
            StringBuilder ctx = new StringBuilder(instruction);
            ctx.append("\nاستئناف شغل محفوظ: آخر مرحلة «")
                    .append(job.stage).append("»، آخر خطوة «")
                    .append(job.step).append("». سجل الشغل:");
            int from = Math.max(0, job.log.size() - 6);
            for (int i = from; i < job.log.size(); i++) {
                ctx.append("\n• ").append(job.log.get(i));
            }
            ctx.append("\nكمّل من نفس النقطة على الشاشة الحالية، "
                    + "ولا تعيد من الصفر إلا إذا الشاشة بتطلب هيك "
                    + "فعلياً. إذا الأداة واقفة عند حد/خطأ، جرّب "
                    + "طريقة ثانية جواتها وبلّغ بالنتيجة الحقيقية.");
            instruction = ctx.toString();
        }
        final String finalInstruction = instruction;
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (!job.id.equals(externalFollowJobId)) return;
                engine.start(finalInstruction);
            }
        }, 2800);
    }

    /**
     * v20 deterministic in-app search: open the app, tap its
     * search (magnifier) tab — never the user's profile or
     * followers — type the query key-by-key, pick the official
     * verified account, verify the account page. Each step is
     * checked; landing on profile/followers backs out and
     * retries the search tab once (self-correction).
     */
    private void startInAppSearch(final String task) {
        final InAppSearch.Request req = InAppSearch.parse(task);
        if (req == null) {
            answerSystem("ما فهمت وين أبحث. قل مثلاً «ابحث "
                    + "بالانستغرام عن حساب كريستيانو رونالدو».");
            return;
        }
        if (!currentJobId.isEmpty()) {
            pauseWork();
            appendLog("⏸ أوقفت شغل الإنشاء مؤقتاً وحفظت خطوته "
                    + "حتى أنفّذ بحثك.");
        }
        cursors.setLeadForTask(task);
        applyState(Ui.AgentState.EXECUTING,
                "🔎 " + InAppSearch.planAr(req));
        setStatus("🔎 " + InAppSearch.planAr(req));
        appendLog("🔎 " + InAppSearch.planAr(req));
        hidePanel();
        new Thread(new Runnable() {
            @Override public void run() {
                final String result = runInAppSearch(req);
                handler.post(new Runnable() {
                    @Override public void run() {
                        answerSystem(result);
                        showPanel();
                    }
                });
            }
        }, "mzou7-in-app-search").start();
    }

    private String runInAppSearch(InAppSearch.Request req) {
        AgentAccessibilityService a11y =
                AgentAccessibilityService.get();
        if (a11y == null) {
            return "⚠️ خدمة إمكانية الوصول مطفية، فما قدرت أبحث "
                    + "داخل " + req.appName + ". فعّلها من "
                    + "الإعدادات وارجع اطلب البحث.";
        }
        if (!req.pkg.equals(a11y.currentPackage())) {
            if (!executor.launchPackage(req.pkg)) {
                return "⚠️ ما لقيت " + req.appName
                        + " مثبّتاً على هاتفك، فما بحثت. قل "
                        + "«نزّل " + req.appName + "» وبنزّله "
                        + "بالمطابقة الدقيقة.";
            }
            long end = System.currentTimeMillis() + 6000;
            while (System.currentTimeMillis() < end
                    && !req.pkg.equals(a11y.currentPackage())) {
                sleepQuiet(200);
            }
            if (!req.pkg.equals(a11y.currentPackage())) {
                return "⚠️ فتحت " + req.appName
                        + " بس ما ظهر على الشاشة، فما بحثت.";
            }
            sleepQuiet(1200);
        }
        int screenH = getResources().getDisplayMetrics()
                .heightPixels;
        // Reach the search field via the magnifier tab, verifying
        // each step; profile/followers = deviation, back out.
        for (int attempt = 0; attempt < 2; attempt++) {
            InAppSearch.Screen screen = InAppSearch.classify(
                    InAppSearch.labelsOf(
                            a11y.snapshotAppElements()), req);
            if (screen == InAppSearch.Screen.PROFILE
                    || screen == InAppSearch.Screen.FOLLOWERS
                    || screen == InAppSearch.Screen.SETTINGS) {
                appendLog("↻ وصلت لشاشة حسابك/متابعينك بالغلط، "
                        + "برجع وبروح لعدسة البحث مثل ما طلبت.");
                a11y.goBack();
                sleepQuiet(900);
                continue;
            }
            AppUnderstanding.El tab = null;
            int best = 0;
            for (AppUnderstanding.El e
                    : a11y.snapshotAppElements()) {
                if (!e.clickable) continue;
                if (InAppSearch.isForbiddenTarget(
                        e.text + " " + e.desc, req)) continue;
                int score = InAppSearch.searchTabScore(
                        e.text, e.desc, e.cy, screenH);
                if (score > best) {
                    best = score;
                    tab = e;
                }
            }
            if (tab != null && best >= 60) {
                cursors.setTarget(tab.cx, tab.cy);
                a11y.tapAt(tab.cx, tab.cy);
                sleepQuiet(1300);
            }
            if (a11y.findEditable(true) != null) break;
            if (attempt == 1) {
                return "⚠️ فتحت " + req.appName
                        + " بس ما لقيت عدسة/حقل البحث على "
                        + "الشاشة، فما دخلت حسابك ولا متابعينك. "
                        + "افتح تبويب البحث بنفسك وقل «ارجعي "
                        + "كملي الشغل».";
            }
        }
        // Type the query key-by-key on the MASS keyboard when
        // ready; announced accessibility fallback otherwise.
        String typed = a11y.typeWithKeyboard(
                InAppSearch.typedQuery(req));
        if (typed == null) {
            appendLog("⌨️ "
                    + MassKeyboardService.readinessGuidanceAr(this)
                    + " بكتب هالمرة بإمكانية الوصول.");
            if (!a11y.setTextOnFocusedOrEditable(
                    InAppSearch.typedQuery(req))) {
                return "⚠️ وصلت لحقل بحث " + req.appName
                        + " بس الكتابة ما وصلت، فما بحثت.";
            }
        } else {
            appendLog("⌨️ " + typed);
        }
        sleepQuiet(1800);
        // Pick the official verified account from the results.
        java.util.List<AppUnderstanding.El> els =
                a11y.snapshotAppElements();
        java.util.List<String> rows =
                new java.util.ArrayList<String>();
        java.util.List<AppUnderstanding.El> rowEls =
                new java.util.ArrayList<AppUnderstanding.El>();
        for (AppUnderstanding.El e : els) {
            String row = (e.text + " " + e.desc).trim();
            if (row.isEmpty()) continue;
            if (InAppSearch.isForbiddenTarget(row, req)) continue;
            rows.add(row);
            rowEls.add(e);
        }
        int pick = InAppSearch.bestResult(rows, req);
        if (pick < 0) {
            return "🔎 بحثت بـ" + req.appName + " عن «"
                    + InAppSearch.typedQuery(req)
                    + "» والنتائج ظاهرة قدامك، بس ما لقيت حساباً "
                    + "رسمياً موثّقاً مطابقاً بثقة، فما فتحت "
                    + "حساباً غلطاً. اختره من النتائج أو قولّي "
                    + "اسمه بالضبط.";
        }
        AppUnderstanding.El target = rowEls.get(pick);
        appendLog("🔎 اخترت النتيجة الرسمية: " + rows.get(pick));
        cursors.setTarget(target.cx, target.cy);
        a11y.tapAt(target.cx, target.cy);
        sleepQuiet(2000);
        InAppSearch.Screen after = InAppSearch.classify(
                InAppSearch.labelsOf(a11y.snapshotAppElements()),
                req);
        if (after == InAppSearch.Screen.ACCOUNT
                || (!req.handle.isEmpty() && InAppSearch.labelsOf(
                        a11y.snapshotAppElements()).toString()
                        .toLowerCase().contains(req.handle))) {
            return "✅ فتحت حساب «" + req.query + "» الرسمي"
                    + (req.handle.isEmpty() ? ""
                            : " (@" + req.handle + ")")
                    + " بـ" + req.appName
                    + " وتحقّقت إني على صفحته.";
        }
        return "🔎 فتحت أقرب نتيجة رسمية لـ«" + req.query
                + "» بـ" + req.appName
                + "، بس ما تأكدت تماماً إنها صفحة الحساب "
                + "المطلوب؛ شوف الشاشة وقولّي إذا صح.";
    }

    private void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Ordinary open of a tool (no creation work): obey at once. */
    private void openOrdinaryTool(ToolCatalog.Tool tool) {
        if (tool == null) {
            answerSystem("ما فهمت أي أداة قصدت. قل مثلاً «افتح "
                    + "تطبيق مونتاج» وبنفّذ فوراً.");
            return;
        }
        applyState(Ui.AgentState.EXECUTING,
                "🚀 بطلب فتح " + tool.name + "…");
        ExternalLauncher.Result res =
                ExternalLauncher.openOrdinary(this, tool);
        appendLog(res.messageAr + "\n"
                + ExternalTools.freeReasonAr(tool));
        setStatus(res.messageAr);
        sharedTask = "";
        applyState(res.opened ? Ui.AgentState.READY
                : Ui.AgentState.ERROR, res.messageAr);
        announceDone(res.messageAr, res.opened);
        if (conversationMode || lastCommandFromVoice) {
            speakThenListen(res.messageAr);
        }
    }

    private void openMainForPhone(String task, String why) {
        Intent main = new Intent(this, MainActivity.class);
        main.putExtra("phone_command_text", task);
        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(main);
            answerSystem(why);
        } catch (Exception e) {
            answerSystem("⚠️ ما قدرت أفتح التطبيق الرئيسي: "
                    + e.getMessage());
        }
    }

    private void handleAssistantAction(final String task,
                                       PhoneTools.PhoneCommand cmd) {
        AssistantActions.Parsed p = cmd.assistant;
        if (p == null) {
            answerSystem("⚠️ ما فهمت الطلب.");
            return;
        }
        if ("alarm".equals(p.kind)) {
            AssistantActions.Result r =
                    AssistantActions.setAlarm(this, p);
            answerSystem(r.arabic);
            if (r.ok) {
                final int hour = p.hour;
                final int minute = p.minute;
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        boolean verified = AssistantActions
                                .verifyNextAlarm(FloatingService.this,
                                        hour, minute);
                        String msg = verified
                                ? "خلصت، ضبطت المنبه على "
                                        + AssistantActions.timeAr(
                                                hour, minute) + "."
                                : "طلبت ضبط المنبه على "
                                        + AssistantActions.timeAr(
                                                hour, minute)
                                        + "، بس ما قدرت أتأكد من "
                                        + "تطبيق الساعة. إذا ظهرت "
                                        + "شاشته أكّد الحفظ، أو "
                                        + "قولّي ذكريني كبديل.";
                        appendLog((verified ? "✅ " : "⚠️ ") + msg);
                        setStatus(msg);
                        announceDone(msg, verified);
                        if (conversationMode
                                || lastCommandFromVoice) {
                            speak(msg, conversationMode);
                        }
                    }
                }, 1800);
            } else {
                announceDone(r.arabic, false);
            }
            return;
        }
        if ("reminder".equals(p.kind)) {
            AssistantActions.Result r =
                    AssistantActions.setReminder(this, p);
            answerSystem(r.arabic);
            announceDone(r.arabic, r.ok);
            return;
        }
        // Call a contact / number.
        if (!p.number.isEmpty()) {
            confirmAndCall(task, "الرقم", p.number, p.explicitCall);
            return;
        }
        if (!AssistantActions.hasContactsPermission(this)) {
            openMainForPhone(task,
                    "بدي إذن جهات الاتصال حتى أدوّر على "
                            + p.contactName
                            + ". فتحت التطبيق الرئيسي لتفعّله، "
                            + "وبعدها بكمل الاتصال.");
            return;
        }
        java.util.List<AssistantActions.Contact> found =
                AssistantActions.findContacts(this, p.contactName);
        if (found.isEmpty()) {
            String msg = "ما لقيت «" + p.contactName
                    + "» بجهات اتصالك، فما اتصلت. قولّي الاسم مثل "
                    + "ما هو محفوظ أو أعطيني الرقم.";
            answerSystem(msg);
            announceDone(msg, false);
            return;
        }
        if (found.size() > 1) {
            StringBuilder sb = new StringBuilder(
                    "لقيت أكثر من جهة قريبة من الاسم: ");
            for (int i = 0; i < Math.min(4, found.size()); i++) {
                if (i > 0) sb.append("، ");
                sb.append(found.get(i).name);
            }
            sb.append(". قولّي أي واحد بالضبط حتى ما أتصل "
                    + "بالشخص الغلط.");
            answerSystem(sb.toString());
            return;
        }
        AssistantActions.Contact c = found.get(0);
        confirmAndCall(task, c.name, c.number, p.explicitCall);
    }

    private void confirmAndCall(final String task, final String name,
                                final String number,
                                boolean explicit) {
        if (explicit) {
            AssistantActions.Result r =
                    AssistantActions.placeCall(this, name, number);
            answerSystem(r.arabic);
            announceDone(r.arabic, r.ok);
            return;
        }
        setMascotMode(MascotView.Mode.WAITING, 30000);
        showAgentDialog("أتصل بـ" + name + "؟",
                "لقيت " + name + ". أبدأ الاتصال هلا؟",
                null, new DialogAnswer() {
                    @Override public void onAnswer(String text) {
                        clearMascotOverride();
                        if (text == null) {
                            answerSystem("تمام، ما اتصلت.");
                            return;
                        }
                        AssistantActions.Result r = AssistantActions
                                .placeCall(FloatingService.this,
                                        name, number);
                        answerSystem(r.arabic);
                        announceDone(r.arabic, r.ok);
                    }
                });
    }

    /** Natural phone command: pickers/APK need MainActivity. */
    private void handlePhoneTask(final String task) {
        PhoneTools.PhoneCommand cmd = PhoneTools.parseCommand(task);
        if (cmd == null) {
            answerSystem("⚠️ ما فهمت أمر الهاتف. جرّب: «اختار "
                    + "ملف»، «ثبّت APK»، «معلومات تطبيق الواتس»، "
                    + "«خطوات Shizuku».");
            return;
        }
        switch (cmd.kind) {
            case PhoneTools.CMD_SET_ALARM:
            case PhoneTools.CMD_SET_REMINDER:
            case PhoneTools.CMD_CALL_CONTACT:
                handleAssistantAction(task, cmd);
                return;
            case PhoneTools.CMD_PICK_FILE:
            case PhoneTools.CMD_PICK_IMAGE:
            case PhoneTools.CMD_PICK_VIDEO:
            case PhoneTools.CMD_PICK_FOLDER:
            case PhoneTools.CMD_INSTALL_APK: {
                Intent main = new Intent(this, MainActivity.class);
                main.putExtra("phone_command", cmd.kind);
                main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(main);
                    answerSystem("📱 طلبت فتح التطبيق الرئيسي؛ "
                            + "اختر بنفسك من الشاشة والنتيجة "
                            + "بتظهر بالمحادثة هناك.");
                } catch (Exception e) {
                    answerSystem("⚠️ ما قدرت أطلب فتح التطبيق "
                            + "الرئيسي: " + e.getMessage());
                }
                return;
            }
            case PhoneTools.CMD_INSTALL_APP:
                answerSystem(PhoneTools.openExactAppStore(this,
                        cmd.arg).arabic);
                return;
            case PhoneTools.CMD_APP_INFO:
                answerSystem(PhoneTools.appInfoByName(this,
                        cmd.arg).arabic);
                return;
            case PhoneTools.CMD_FORCE_STOP:
                answerSystem(PhoneTools.forceStopByName(this,
                        cmd.arg).arabic);
                return;
            case PhoneTools.CMD_SHIZUKU_STEPS:
                answerSystem(PhoneTools.shizukuStatus(this)
                        .summaryArabic() + "\n\n"
                        + PhoneTools.SHIZUKU_STEPS_ARABIC);
                showPanel();
                return;
            case PhoneTools.CMD_SHIZUKU_OPEN:
                answerSystem(PhoneTools.openShizukuApp(this).arabic);
                return;
            case PhoneTools.CMD_SHARE_TEXT:
                answerSystem(PhoneTools.shareText(this,
                        cmd.arg).arabic);
                return;
            case PhoneTools.CMD_SMS_DRAFT:
                answerSystem(PhoneTools.openSmsDraft(this,
                        cmd.number, cmd.arg).arabic);
                return;
            case PhoneTools.CMD_DIAL_DRAFT:
                answerSystem(PhoneTools.openDialDraft(this,
                        cmd.number).arabic);
                return;
            default:
                answerSystem("⚠️ أمر هاتف غير معروف: " + cmd.kind);
        }
    }

    /** Independent-voice consent, requested by command not a button. */
    private void requestVoiceConsent() {
        if (prefs.getBoolean("voice_cloud_consent", false)) {
            answerSystem("🗣 الصوت المستقل مفعّل أصلاً. "
                    + "قل «احكي معي صوت» لبدء المحادثة.");
            return;
        }
        showAgentDialog("موافقة الصوت المستقل",
                "عند التفعيل: تسجيلك الصوتي يُرسل لخدمة تفريغ "
                        + "مجانية، ونص الرد يُرسل لخدمة نطق مجانية "
                        + "بصوت كريم الأردني، وكلاهما يحتاج إنترنت "
                        + "وقد يأخذ ثواني. المحادثة كلها داخل "
                        + "التطبيق بدون Google، وإذا استُنفدت "
                        + "الحدود المجانية بيقلك بوضوح وبتكتب "
                        + "كتابة بدل الصوت.",
                null, new DialogAnswer() {
                    @Override public void onAnswer(String text) {
                        if (text != null) {
                            prefs.edit().putBoolean(
                                    "voice_cloud_consent", true).apply();
                            answerSystem("🗣 فعّلت الصوت المستقل. "
                                    + "قل «احكي معي صوت» للبدء.");
                        } else {
                            answerSystem("ضل الصوت المستقل مطفياً "
                                    + "باختيارك.");
                        }
                    }
                });
    }

    // -------------------------------------- v18 continuous loop

    private void startLoop(ContinuousTasks.Kind kind) {
        stopLoop(false);
        StopLock.release(this); // explicit new loop order
        loopKind = kind;
        loopVideoStartedAt = System.currentTimeMillis();
        loopSignature = "";
        loopSameChecks = 0;
        answerSystem(ContinuousTasks.startMessageAr(kind));
        scheduleLoopCheck(2500);
    }

    private void stopLoop(boolean announce) {
        if (loopRunnable != null) {
            handler.removeCallbacks(loopRunnable);
            loopRunnable = null;
        }
        boolean was = loopKind != ContinuousTasks.Kind.NONE;
        loopKind = ContinuousTasks.Kind.NONE;
        if (announce && was) {
            answerSystem("وقفت التقليب. ما رح أكمل لحالي؛ "
                    + "قل «ضلك اقلب ريلزات» إذا بدك نرجع.");
        }
    }

    private void scheduleLoopCheck(long delayMs) {
        if (loopRunnable != null) {
            handler.removeCallbacks(loopRunnable);
        }
        loopRunnable = new Runnable() {
            @Override public void run() { loopCheck(); }
        };
        handler.postDelayed(loopRunnable, delayMs);
    }

    private String screenSignature() {
        AgentAccessibilityService a11y =
                AgentAccessibilityService.get();
        if (a11y == null) return "";
        StringBuilder sb = new StringBuilder();
        for (AppUnderstanding.El e : a11y.snapshotAppElements()) {
            if (!e.text.isEmpty()) sb.append(e.text).append('|');
            if (sb.length() > 600) break;
        }
        return sb.toString();
    }

    private void flipNow() {
        AgentAccessibilityService a11y =
                AgentAccessibilityService.get();
        if (a11y != null) a11y.scrollScreen(true);
        loopVideoStartedAt = System.currentTimeMillis();
        loopSameChecks = 0;
        loopSignature = "";
    }

    private void loopCheck() {
        if (loopKind == ContinuousTasks.Kind.NONE) return;
        if (StopLock.isLocked(this)) { stopLoop(false); return; }
        AgentAccessibilityService a11y =
                AgentAccessibilityService.get();
        if (a11y == null) {
            answerSystem("وقفت التقليب لأن إمكانية الوصول مش "
                    + "مفعّلة؛ فعّلها وقل «ضلك اقلب ريلزات».");
            stopLoop(false);
            return;
        }
        if (loopKind == ContinuousTasks.Kind.SCROLL
                || loopKind == ContinuousTasks.Kind.REPEAT) {
            a11y.scrollScreen(true);
            scheduleLoopCheck(3500);
            return;
        }
        // FLIP_VIDEOS: watch for end/loop via screen signature.
        String sig = screenSignature();
        boolean changed = !sig.equals(loopSignature);
        if (changed) {
            loopSignature = sig;
            loopSameChecks = 0;
        } else {
            loopSameChecks++;
        }
        long watched = System.currentTimeMillis()
                - loopVideoStartedAt;
        if (ContinuousTasks.shouldAdvance(watched, loopSameChecks,
                changed && loopSameChecks == 0)) {
            flipNow(); // no report each flip: don't annoy the user
        }
        scheduleLoopCheck(2000);
    }

    /** v25: companion opinion about what is on screen. */
    private void companionReply(final String ask) {
        final AgentAccessibilityService a11y =
                AgentAccessibilityService.get();
        if (a11y == null) {
            answerSystem("حتى أتفرج معك وأشوف الشاشة، فعّل "
                    + "إمكانية الوصول لـMZOU/7 AI من الإعدادات، "
                    + "وبعدها قولّي «شو رأيك بالفيديو».");
            return;
        }
        setStatus("🦊 عم بتفرج معك…");
        setMascotMode(MascotView.Mode.THINKING, 0);
        new Thread(new Runnable() {
            @Override public void run() {
                StringBuilder digest = new StringBuilder();
                try {
                    for (ScreenDigest.Element e
                            : a11y.snapshotElements()) {
                        if (e.password) continue;
                        String label = e.text == null
                                || e.text.isEmpty()
                                ? e.desc : e.text;
                        if (label != null
                                && !label.trim().isEmpty()) {
                            if (digest.length() > 0) {
                                digest.append(" | ");
                            }
                            digest.append(label.trim());
                            if (digest.length() > 1200) break;
                        }
                    }
                } catch (Exception ignored) {}
                ModelAi.Result r = ModelAi.generate(
                        FloatingService.this,
                        PlatformSettings.systemPrompt(
                                        FloatingService.this)
                                + "\n" + ScreenCompanion.systemAr()
                                + "\n" + LongMemory.promptBlock(
                                        FloatingService.this),
                        ScreenCompanion.userAr(ask,
                                a11y.currentPackage(),
                                digest.toString()),
                        null);
                final String reply = r.text == null
                        || r.text.trim().isEmpty()
                        ? "شايف الشاشة معك، بس ما قدرت أجهّز "
                                + "رأيي هلا. جرّب تسألني كمان مرة."
                        : ChatText.forChat(r.text.trim());
                handler.post(new Runnable() {
                    @Override public void run() {
                        appendLog(reply);
                        setStatus(reply);
                        speak(ScreenCompanion
                                .spokenWithLaugh(reply), true);
                    }
                });
            }
        }, "mzou7-companion").start();
    }

    private void runCommand(final String command) {
        runCommand(command, false);
    }

    private void runCommand(final String command,
                            boolean fromVoice) {
        if (command == null || command.trim().isEmpty()) {
            setStatus("اكتب أو قل مهمة أولاً. مثال: يا "
                    + assistantName() + "، اضبطي منبه 7 الصبح");
            return;
        }
        lastCommandFromVoice = fromVoice;
        scheduleWakeSleep();
        String rawTask = command.trim();
        AssistantPersona.Invocation invocation =
                AssistantPersona.stripInvocation(rawTask,
                        assistantName());
        lastInvokedByName = invocation.invoked;
        final String task = invocation.invoked
                ? invocation.command.trim() : rawTask;
        sharedTask = task;
        appendLog("🧑 أنت: " + rawTask);
        AssistantPersona.recordExchange(this, rawTask, "");
        // v25 screen companion: fox sees the screen (with his
        // accessibility permission) and chats about it aloud.
        if (ScreenCompanion.isCompanionAsk(task)) {
            companionReply(task);
            return;
        }
        if (AssistantPersona.isNameQuestion(task)) {
            answerSystem(AssistantPersona.nameReply(assistantName()));
            return;
        }
        // v28 shade/QS tiles before daily wifi/bluetooth.
        if (QuickSettingsAndroid.handle(this, null, task,
                new QuickSettingsAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        appendLog(text);
                        setStatus(text);
                        if (conversationMode
                                || lastCommandFromVoice) {
                            speak(VoiceLoopPolicy
                                    .ensureReply(text),
                                    conversationMode);
                        }
                    }
                });
            }
        })) {
            return;
        }
        // v22 daily asks answer instantly (time/location/prices…)
        // and, in voice conversation, are spoken back — never silence.
        if (DailyAndroid.handle(this, null, task,
                new DailyAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        appendLog(text);
                        setStatus(text);
                        if (conversationMode || lastCommandFromVoice) {
                            speak(VoiceLoopPolicy.ensureReply(text),
                                    conversationMode);
                        }
                    }
                });
            }
        })) {
            return;
        }
        String newName = AssistantPersona.parseRename(task);
        if (!newName.isEmpty()) {
            String saved = AssistantPersona.saveName(this, newName);
            WakeListenerService.onNameChanged(this, saved);
            if (panel != null) {
                removeView(panelRoot);
                panel = null;
                panelRoot = null;
                panelOpen = false;
            }
            startForegroundWithNotification();
            answerSystem(AssistantPersona.renameReply(saved)
                    + " إذا كان نداء الاسم مفعّلاً، علّمني الاسم "
                    + "الجديد من الإعدادات حتى يسمعه المستمع.");
            return;
        }
        if (task.isEmpty()) {
            answerSystem(AssistantPersona.greeting(assistantName()));
            showPanel();
            return;
        }
        if (WakeListenerService.isEnableCommand(task)) {
            openMainForPhone(task,
                    "فتحت الإعدادات لتفعيل نداء الاسم بموافقتك "
                            + "وتعليمي صوت الاسم مرة وحدة.");
            return;
        }
        if (WakeListenerService.isDisableCommand(task)) {
            WakeListenerService.stop(this);
            answerSystem("تمام، وقفت مستمع النداء. ما رح أرد "
                    + "على الاسم والتطبيق مسكّر حتى تفعّله من جديد.");
            return;
        }
        // v18 continuous loop + flip now + explicit read + new
        // project button, before the general router.
        if (ContinuousTasks.isFlipNowCommand(task)) {
            flipNow();
            if (loopKind == ContinuousTasks.Kind.NONE) {
                answerSystem("غيّرت الفيديو.");
            }
            return;
        }
        ContinuousTasks.Kind loop = ContinuousTasks.parse(task);
        if (loop != ContinuousTasks.Kind.NONE) {
            startLoop(loop);
            return;
        }
        if (VoicePolicy.isExplicitReadCommand(task)) {
            java.util.List<String> lines = logSnapshot();
            String last = lines.isEmpty() ? "ما في شي بالمحادثة."
                    : lines.get(lines.size() - 1);
            speak(AssistantPersona.humanizeSpoken(last), false);
            return;
        }
        if (AppUnderstanding.isNewProjectCommand(task)
                && AgentAccessibilityService.get() != null
                && !AgentAccessibilityService.get()
                        .currentPackage().equals(getPackageName())) {
            final AgentAccessibilityService a11y =
                    AgentAccessibilityService.get();
            new Thread(new Runnable() {
                @Override public void run() {
                    final String result =
                            a11y.tapNewProjectButton();
                    handler.post(new Runnable() {
                        @Override public void run() {
                            answerSystem(result);
                        }
                    });
                }
            }, "mzou7-new-project").start();
            return;
        }
        String learn = LearningStore.handleCommand(this, task);
        if (learn != null) {
            answerSystem(learn);
            showPanel();
            return;
        }
        // v27 content brain from the bubble too.
        if (ContentAndroid.handle(this, null, task,
                new ContentAndroid.Callback() {
            @Override public void onReply(final String text,
                                          final boolean error) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        answerSystem(text);
                        showPanel();
                    }
                });
            }
        })) {
            return;
        }
        hidePanel();
        hideQuickMenu();
        // v8: one system router. Every former feature button is now
        // reached by saying it; the engine routes internally.
        SystemRouter.Route route = SystemRouter.route(task);
        switch (route) {
            case PAUSE:
                StopLock.engage(this, currentJobId);
                stopLoop(false);
                if (pauseWork()) {
                    answerSystem("⏸ أوقفت الشغل مؤقتاً وحفظت خطوته. "
                            + "قل «ارجعي كملي الشغل» وبكمل من نفس "
                            + "النقطة.");
                } else if (CoreHub.pauseCurrent()) {
                    answerSystem("⏸ طلبت إيقاف مهمة الأدوات مؤقتاً؛ "
                            + "بتوقف بين المراحل وبتنحفظ. قل «ارجعي "
                            + "كملي الشغل» للاستئناف.");
                } else if (engine != null && engine.isRunning()) {
                    stopTaskNow();
                } else {
                    answerSystem("⚠️ ما في شغل شغال أوقفه مؤقتاً، "
                            + "فما عملت شي.");
                }
                return;
            case RESUME:
                resumeWork();
                return;
            case CANCEL: {
                boolean cancelledWork = cancelWork();
                boolean cancelledCore = CoreHub.cancelCurrent();
                if (cancelledWork || cancelledCore) {
                    answerSystem("🛑 ألغيت الشغل الحالي. سجل "
                            + "الأدوات بينحفظ.");
                } else {
                    answerSystem("⚠️ ما في شغل ألغيه، فما عملت شي.");
                }
                return;
            }
            case STOP:
                // Stop is resumable: the job step stays saved.
                stopTaskNow();
                return;
            case SKILLS_CLEAR:
                showAgentDialog("مسح المهارات المتعلمة؟",
                        "رح تنمسح كل المهارات اللي تعلّمها من مهامك "
                                + "السابقة نهائياً.",
                        null, new DialogAnswer() {
                            @Override public void onAnswer(String text) {
                                if (text != null) {
                                    SkillStore.clearAll(
                                            FloatingService.this);
                                    answerSystem("🗑 مسحت كل المهارات "
                                            + "المتعلمة.");
                                } else {
                                    answerSystem("ضلّت مهاراتي مثل ما هي.");
                                }
                            }
                        });
                return;
            case HELP:
            case SKILLS:
            case PROJECTS:
            case TASKS:
            case TOOLS:
            case PLATFORMS:
            case APPS:
            case PROJECT_MEMORY:
                answerSystem(SystemInfo.answer(this, route, task));
                showPanel(); // keep the answer visible in the log
                return;
            case NEGATED:
                answerSystem("تمام، ما فتحت شي مثل ما طلبت. "
                        + "بس تطلب شغل ببدأ فوراً.");
                return;
            case IN_APP_SEARCH:
                startInAppSearch(task);
                return;
            case NAMED_OPEN: {
                // Ordinary open of a named tool, obeyed at once.
                openOrdinaryTool(ExternalTools.named(task));
                return;
            }
            case PHONE_TASK:
                handlePhoneTask(task);
                return;
            case SKILL_DELETE: {
                String q = task.replaceAll(
                        "(?i)احذف مهارة|امسح مهارة|احذف المهارة|امسح المهارة",
                        "").trim();
                answerSystem(SkillStore.deleteOne(this, q));
                return;
            }
            case PROJECT_MEMORY_CLEAR:
                showAgentDialog("مسح ذاكرة المشاريع؟",
                        "رح تنمسح ذاكرة المشاريع كلها نهائياً.",
                        null, new DialogAnswer() {
                            @Override public void onAnswer(String text) {
                                answerSystem(text != null
                                        ? CoreHub.clearProjectMemory(
                                                FloatingService.this)
                                        : "ضلّت ذاكرة المشاريع مثل ما هي.");
                            }
                        });
                return;
            case TASKS_CLEAR:
                showAgentDialog("مسح سجل المهام؟",
                        "رح ينمسح سجل مهام الأدوات المحفوظ نهائياً.",
                        null, new DialogAnswer() {
                            @Override public void onAnswer(String text) {
                                answerSystem(text != null
                                        ? CoreHub.clearSavedTasks(
                                                FloatingService.this)
                                        : "ضل سجل المهام مثل ما هو.");
                            }
                        });
                return;
            case CREATION_AUTO:
            case EXTERNAL_NAMED:
                // v14: start now; engine picks/respects the tool.
                startCreationJob(task);
                return;
            case CATEGORY_OPEN: {
                ToolCatalog.Tool tool = ExternalTools.categoryChoice(
                        task, PhoneTools.installedPackages(this));
                if (tool == null) {
                    tool = ExternalTools.autoChoice(task,
                            PhoneTools.installedPackages(this));
                }
                openOrdinaryTool(tool);
                return;
            }
            case EXTERNAL_FREE: {
                if (ExternalTools.isCreationRequest(task)) {
                    startCreationJob(task);
                } else {
                    openOrdinaryTool(ExternalTools.autoChoice(task,
                            PhoneTools.installedPackages(this)));
                }
                return;
            }
            case INSTALL_TOOL:
                answerSystem(ExternalLauncher.openPlayListing(this,
                        ExternalTools.named(task)));
                return;
            case CHAT:
                // Ordinary talk: natural reply, never a task.
                // Uncertain intent: one short question, no engine.
                if (ChatIntent.classify(task)
                        == ChatIntent.Intent.UNCERTAIN) {
                    answerSystem(ChatIntent.clarifyAr(task));
                    return;
                }
                ChatReply.reply(this, task,
                        new ChatReply.Callback() {
                    @Override public void onReply(String text) {
                        answerSystem(text);
                    }
                });
                return;
            case CONVERSATION:
                if (!conversationMode) toggleConversation();
                else answerSystem("🗣 المحادثة الصوتية شغّالة أصلاً؛ "
                        + "احكي مهمتك.");
                return;
            case VOICE_ON:
                requestVoiceConsent();
                return;
            case VOICE_OFF:
                prefs.edit().putBoolean("voice_cloud_consent", false)
                        .apply();
                if (conversationMode) stopConversation();
                answerSystem("🔇 وقفت الصوت المستقل والمحادثة الصوتية. "
                        + "قل «احكي معي صوت» لتشغيلها من جديد.");
                return;
            case BUBBLE_SHOW:
                showBubble();
                answerSystem("🫧 الفقاعة ظاهرة؛ اضغطها وقل مهمتك.");
                return;
            case BUBBLE_HIDE:
                hidePanel();
                removeView(bubble);
                bubbleAdded = false;
                answerSystem("🙈 خبّيت الفقاعة. قل «شغّل الفقاعة» "
                        + "من التطبيق لإظهارها.");
                return;
            case SETTINGS: {
                Intent main = new Intent(this, MainActivity.class);
                main.putExtra("open_settings", true);
                main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(main);
                    answerSystem("⚙️ طلبت فتح الإعدادات: الأذونات "
                            + "والخصوصية والمزود والصوت.");
                } catch (Exception e) {
                    answerSystem("⚠️ ما قدرت أفتح الإعدادات.");
                }
                return;
            }
            case GAME_PLAY:
            case GAME_STOP:
            case GAME_RESUME:
            case GAME_INFO:
            case GAME_SAVE_SKILL:
            case GAME_SKILLS:
            case GAME_SKILL_DELETE:
            case GAME_CHEAT_REFUSE:
            case GAME_BACKGROUND:
            case WINDOWS:
            case CALL_TALK:
            case CALL_ANSWER:
            case CALL_END:
            case SPEAKER_ON:
            case SPEAKER_OFF:
                handleV12(task, route);
                return;
            case TOOL_TASK: {
                if (!currentJobId.isEmpty()) {
                    pauseWork();
                    appendLog("⏸ أوقفت شغل الإنشاء مؤقتاً وحفظت "
                            + "خطوته حتى أنفّذ طلبك؛ قل «ارجعي كملي "
                            + "الشغل» وبكمل.");
                }
                cursors.setLeadForTask(task);
                applyState(Ui.AgentState.PLANNING,
                        cursors.leadLabelAr() + " — بخطط: "
                                + task);
                setStatus(cursors.leadLabelAr() + " — بخطط: "
                        + task);
                cursors.setState(Ui.AgentState.SEARCHING);
                CoreHub.run(this, task, coreListener());
                return;
            }
            default:
                break;
        }
        // Ordinary command runs normally and is never hijacked.
        // If creation work was running, pause it at its saved step
        // first so this command gets the screen.
        if (!currentJobId.isEmpty()) {
            pauseWork();
            appendLog("⏸ أوقفت شغل الإنشاء مؤقتاً وحفظت خطوته حتى "
                    + "أنفّذ أمرك؛ قل «ارجعي كملي الشغل» وبكمل من "
                    + "نفس النقطة.");
        }
        // Instant feedback before anything else (v3 felt frozen here).
        cursors.setLeadForTask(task);
        applyState(Ui.AgentState.THINKING,
                cursors.leadLabelAr() + " — استلمت: " + task);
        setStatus(cursors.leadLabelAr() + " — استلمت: " + task);
        cursors.setState(Ui.AgentState.SEARCHING);
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                // Engine decides: learned skill / local fast path /
                // general model plans / no-key explanation.
                engine.start(task);
            }
        }, 220);
    }


    // ------------------------------------------------------------------
    // v12: lawful game play, windows, call speech (engine commands)
    // ------------------------------------------------------------------

    private GameSession ensureGameSession() {
        if (gameSession == null) {
            gameSession = new GameSession(this, cursors,
                    new GameSession.Listener() {
                        @Override public void onLog(String line) {
                            appendLog(line);
                            setStatus(line);
                        }
                        @Override public void onState(
                                GameEngine.SessionState state,
                                String detailAr) {
                            if (detailAr != null
                                    && !detailAr.isEmpty()) {
                                appendLog(detailAr);
                                setStatus(detailAr);
                            }
                            if (state == GameEngine.SessionState.PLAYING) {
                                applyState(Ui.AgentState.EXECUTING,
                                        detailAr);
                            }
                        }
                        @Override public void onFinished(String summaryAr) {
                            appendLog(summaryAr);
                            setStatus(summaryAr);
                            sharedTask = "";
                            applyState(Ui.AgentState.READY, summaryAr);
                            if (conversationMode) {
                                speakThenListen(summaryAr);
                            }
                        }
                    });
        }
        return gameSession;
    }

    /** Foreground package + label via accessibility, or empty. */
    private String[] foregroundApp() {
        AgentAccessibilityService svc = AgentAccessibilityService.get();
        if (svc == null) return new String[]{"", ""};
        String pkg = svc.currentPackage();
        if (pkg == null || pkg.isEmpty()
                || pkg.equals(getPackageName())) {
            return new String[]{"", ""};
        }
        for (String[] pair : PhoneTools.installedAppPairs(this)) {
            if (pair.length >= 2 && pkg.equals(pair[1])) {
                return new String[]{pkg, pair[0]};
            }
        }
        return new String[]{pkg, pkg};
    }

    private void handleV12(final String task,
                           SystemRouter.Route route) {
        switch (route) {
            case GAME_CHEAT_REFUSE:
                answerSystem(GameEngine.refusalTextAr());
                showPanel();
                return;
            case GAME_BACKGROUND:
                answerSystem(GameEngine.backgroundTextAr());
                showPanel();
                return;
            case GAME_SKILLS:
                answerSystem(GameStore.skillsTextAr(this));
                showPanel();
                return;
            case GAME_SKILL_DELETE: {
                String norm = CommandParser.normalize(task);
                if (norm.contains("مهارات الالعاب")
                        || norm.contains("كل مهارات")) {
                    int n = GameStore.clearAllSkills(this);
                    answerSystem("🗑 مسحت " + n
                            + " مهارة ألعاب محفوظة.");
                } else {
                    String[] fg = foregroundApp();
                    answerSystem(GameStore.deleteSkill(this,
                            fg[0].isEmpty() ? task : fg[0]));
                }
                return;
            }
            case GAME_STOP:
                if (gameSession != null && gameSession.isRunning()) {
                    gameSession.stop("أوقفت اللعب بأمرك.");
                    answerSystem("⏹ بوقف اللعب هلا وبحفظ المهارة.");
                } else {
                    answerSystem("🎮 ما في جلسة لعب شغالة أوقفها، "
                            + "فما عملت شي.");
                }
                return;
            case GAME_PLAY:
            case GAME_RESUME: {
                if (GameEngine.isRankedAsk(task)) {
                    answerSystem(GameEngine.rankedRefusalAr());
                    showPanel();
                    return;
                }
                // v20 installed-first: «افتح لعبة شاحنات والعبها»
                // opens the installed truck game, never Play.
                if (route == SystemRouter.Route.GAME_PLAY
                        && !InstalledFirst.wantsDownload(task)) {
                    String target = InstalledFirst.parseTarget(task);
                    java.util.List<String[]> installed =
                            new java.util.ArrayList<String[]>();
                    for (CommandExecutor.InstalledApp app
                            : executor.listInstalledApps()) {
                        installed.add(new String[]{app.label,
                                app.packageName});
                    }
                    java.util.List<InstalledFirst.Match> matches =
                            InstalledFirst.rank(installed, target);
                    if (!matches.isEmpty()) {
                        InstalledFirst.Match best = matches.get(0);
                        appendLog("🎮 "
                                + InstalledFirst.announceAr(
                                        matches, target));
                        answerSystem("🎮 "
                                + InstalledFirst.announceAr(
                                        matches, target));
                        executor.launchPackage(best.pkg);
                        final String gamePkg = best.pkg;
                        final String gameLabel = best.label;
                        handler.postDelayed(new Runnable() {
                            @Override public void run() {
                                String refusal = ensureGameSession()
                                        .start(gamePkg, gameLabel);
                                if (refusal != null) {
                                    answerSystem(refusal);
                                    showPanel();
                                } else {
                                    applyState(
                                            Ui.AgentState.EXECUTING,
                                            "🎮 بلعب «" + gameLabel
                                                    + "» وبخلص أول مهمة");
                                    hidePanel();
                                }
                            }
                        }, 3500);
                        return;
                    }
                    if (!target.isEmpty()
                            && !target.equals("اللعبه")
                            && !target.equals("لعبه")) {
                        answerSystem(InstalledFirst.announceAr(
                                matches, target));
                        showPanel();
                        return;
                    }
                }
                String[] fg = foregroundApp();
                String pkg = fg[0];
                String label = fg[1];
                if (pkg.isEmpty()
                        && route == SystemRouter.Route.GAME_RESUME) {
                    pkg = GameStore.lastPackage(this);
                    label = GameStore.lastLabel(this);
                    if (!pkg.isEmpty()) {
                        // Reopen the saved game, then play when it
                        // reaches the foreground (session waits).
                        try {
                            android.content.Intent launch =
                                    getPackageManager()
                                            .getLaunchIntentForPackage(pkg);
                            if (launch != null) {
                                launch.addFlags(android.content.Intent
                                        .FLAG_ACTIVITY_NEW_TASK);
                                startActivity(launch);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
                String refusal = ensureGameSession().start(pkg, label);
                if (refusal != null) {
                    answerSystem(refusal);
                    showPanel();
                } else {
                    applyState(Ui.AgentState.EXECUTING,
                            "🎮 بلعب «" + label + "» بمؤشرات بدل الأسهم");
                    setStatus("🎮 بلعب «" + label
                            + "» — قل «وقف اللعب» للإيقاف");
                    hidePanel();
                }
                return;
            }
            case GAME_INFO:
            case GAME_SAVE_SKILL: {
                final String[] fg = foregroundApp();
                if (fg[0].isEmpty()) {
                    answerSystem("🎮 افتح اللعبة أولاً وقل «شو هاي "
                            + "اللعبة وكيف بتنلعب» وأنت جواتها، "
                            + "حتى أعرف أي لعبة قصدك.");
                    showPanel();
                    return;
                }
                applyState(Ui.AgentState.SEARCHING,
                        "🔎 ببحث عن «" + fg[1] + "» وكيف بتنلعب…");
                setStatus("🔎 ببحث عن اللعبة وبحفظ مهارتها…");
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String text = ensureGameSession()
                                .researchOnly(fg[0], fg[1]);
                        handler.post(new Runnable() {
                            @Override public void run() {
                                answerSystem(text);
                                showPanel();
                            }
                        });
                    }
                }, "mzou7-game-research").start();
                return;
            }
            case WINDOWS:
                handleWindows(task);
                return;
            case CALL_TALK: {
                callTalkMode = true;
                WindowCallTools.Result sp =
                        WindowCallTools.setSpeaker(this, true);
                appendLog(sp.arabic);
                answerSystem(WindowCallTools.callTalkExplanationAr(
                        WindowCallTools.isInCall(this)));
                if (!conversationMode) toggleConversation();
                return;
            }
            case CALL_ANSWER:
                answerSystem(WindowCallTools.answerCall(this).arabic);
                return;
            case CALL_END:
                answerSystem(WindowCallTools.endCall(this).arabic);
                return;
            case SPEAKER_ON:
                answerSystem(WindowCallTools.setSpeaker(this, true).arabic);
                return;
            case SPEAKER_OFF:
                callTalkMode = false;
                answerSystem(WindowCallTools.setSpeaker(this, false).arabic);
                return;
            default:
                answerSystem("⚠️ أمر غير معروف.");
        }
    }

    private void handleWindows(String task) {
        String norm = CommandParser.normalize(task);
        if (norm.contains("صوره داخل صوره")
                || norm.contains("صورة داخل صورة")) {
            String[] fg = foregroundApp();
            answerSystem(WindowCallTools.pipExplanationAr(fg[1]));
            showPanel();
            return;
        }
        if (norm.contains("بدل النافذه") || norm.contains("النوافذ")) {
            answerSystem(WindowCallTools.openRecents(this).arabic);
            return;
        }
        // Find up to two named installed apps in the command.
        java.util.List<String[]> found =
                new java.util.ArrayList<String[]>();
        for (CommandParser.AppEntry e : CommandParser.APPS) {
            if (norm.contains(CommandParser.normalize(e.display))) {
                for (String pkg : e.packages) {
                    if (PhoneTools.isPackageInstalled(this, pkg)) {
                        found.add(new String[]{e.display, pkg});
                        break;
                    }
                }
            }
            if (found.size() >= 2) break;
        }
        if (found.size() < 2) {
            for (String[] pair : PhoneTools.installedAppPairs(this)) {
                if (pair.length >= 2 && pair[0].length() > 2
                        && norm.contains(
                                CommandParser.normalize(pair[0]))) {
                    boolean dup = false;
                    for (String[] f : found) {
                        if (f[1].equals(pair[1])) dup = true;
                    }
                    if (!dup) found.add(pair);
                }
                if (found.size() >= 2) break;
            }
        }
        if (found.size() >= 2) {
            answerSystem(WindowCallTools.openSplitScreen(this,
                    found.get(0)[1], found.get(0)[0],
                    found.get(1)[1], found.get(1)[0]).arabic);
        } else if (found.size() == 1) {
            answerSystem(WindowCallTools.openAdjacent(this,
                    found.get(0)[1], found.get(0)[0]).arabic);
        } else {
            String[] fg = foregroundApp();
            if (!fg[0].isEmpty()) {
                answerSystem("🪟 سمّي التطبيق الثاني مثل «افتح "
                        + "نافذتين: يوتيوب وواتساب»، أو قل «بدّل "
                        + "النافذة» لعرض النوافذ الأخيرة.");
            } else {
                answerSystem(WindowCallTools.openRecents(this).arabic);
            }
            showPanel();
        }
    }

    // ------------------------------------------------------------------
    // Agent listener: status/log + blocking confirm/ask dialogs
    // ------------------------------------------------------------------

    private final AgentEngine.Listener agentListener =
            new AgentEngine.Listener() {
                @Override public void onStatus(String message) {
                    setStatus(message);
                }

                @Override public void onLog(String line) {
                    appendLog(line);
                }
                @Override public void onProgress(String step) {
                    String id = externalFollowJobId;
                    if (id == null || id.isEmpty() || step == null
                            || step.trim().isEmpty()) return;
                    WorkEngine.Job job = WorkStore.byId(
                            FloatingService.this, id);
                    if (job == null || !job.isActive()) return;
                    job.stage = "الشغل داخل الأداة";
                    job.step = step.trim();
                    job.addLog(step.trim(),
                            System.currentTimeMillis());
                    WorkStore.update(FloatingService.this, job);
                    handler.post(new Runnable() {
                        @Override public void run() {
                            refreshPanelWork();
                        }
                    });
                }

                @Override public boolean confirm(String title, final String message) {
                    applyState(Ui.AgentState.WAITING_APPROVAL, message);
                    if (conversationMode) speak(message, false);
                    final boolean[] result = new boolean[1];
                    final boolean[] answered = new boolean[1];
                    handler.post(new Runnable() {
                        @Override public void run() {
                            showAgentDialog(title, message, null,
                                    new DialogAnswer() {
                                        @Override public void onAnswer(String text) {
                                            result[0] = text != null;
                                            answered[0] = true;
                                        }
                                    });
                        }
                    });
                    waitForAnswer(answered);
                    dismissAgentDialog();
                    return result[0];
                }

                @Override public String askUser(final String question) {
                    applyState(Ui.AgentState.WAITING_APPROVAL, question);
                    if (conversationMode) speak(question, false);
                    final String[] result = new String[1];
                    final boolean[] answered = new boolean[1];
                    handler.post(new Runnable() {
                        @Override public void run() {
                            showAgentDialog("🙋 سؤال من الوكيل", question,
                                    "اكتب جوابك هون (أو اتركه فاضي واضغط كمّلت)",
                                    new DialogAnswer() {
                                        @Override public void onAnswer(String text) {
                                            result[0] = text;
                                            answered[0] = true;
                                        }
                                    });
                        }
                    });
                    waitForAnswer(answered);
                    dismissAgentDialog();
                    return answered[0] ? result[0] : null;
                }

                @Override public void beforeScreenshot() {
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (bubble != null) bubble.setAlpha(0f);
                            if (panelRoot != null && panelOpen) {
                                panelRoot.setAlpha(0f);
                            }
                            removeView(statusPill);
                            pillAdded = false;
                            cursors.hide();
                        }
                    });
                }

                @Override public void afterScreenshot() {
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (bubble != null && bubbleAdded) {
                                bubble.setAlpha(1f);
                                scheduleIdleFade();
                            }
                            if (panelRoot != null && panelOpen) {
                                panelRoot.setAlpha(1f);
                            }
                            if (isTaskRunning()) {
                                cursors.setState(sharedState.isBusy()
                                        ? sharedState
                                        : Ui.AgentState.SEARCHING);
                            }
                        }
                    });
                }

                @Override public void onFinished(final String summary) {
                    final String finishedJobId = externalFollowJobId;
                    if (!externalFollowTask.isEmpty()) {
                        ExternalTasks.updateState(FloatingService.this,
                                externalFollowTask, externalFollowTool,
                                ExternalTasks.followStateAr(summary));
                        externalFollowTask = "";
                        externalFollowTool = "";
                        externalFollowJobId = "";
                    }
                    handler.post(new Runnable() {
                        @Override public void run() {
                            dismissAgentDialog();
                            boolean failed = summary != null
                                    && (summary.contains("خطأ")
                                    || summary.contains("وقفت"));
                            if (summary != null && !summary.trim().isEmpty()) {
                                appendLog((failed ? "⚠️ " : "✅ ") + summary);
                            }
                            sharedTask = "";
                            applyState(failed ? Ui.AgentState.ERROR
                                            : Ui.AgentState.READY,
                                    summary == null || summary.isEmpty()
                                            ? "جاهز لمهمة جديدة." : summary);
                            if (failed) {
                                // Error stays on screen a while, then ready.
                                handler.postDelayed(new Runnable() {
                                    @Override public void run() {
                                        if (!isTaskRunning()
                                                && sharedState == Ui.AgentState.ERROR) {
                                            applyState(Ui.AgentState.READY, null);
                                        }
                                    }
                                }, 6000);
                            }
                            if (finishedJobId == null
                                    || finishedJobId.isEmpty()) {
                                announceDone(summary, !failed);
                            }
                            if (conversationMode
                                    || lastCommandFromVoice) {
                                speakThenListen(summary);
                            }
                            if (finishedJobId != null
                                    && !finishedJobId.isEmpty()) {
                                handleJobOutcome(finishedJobId,
                                        summary);
                            } else {
                                handler.postDelayed(new Runnable() {
                                    @Override public void run() {
                                        processWorkQueue(false);
                                    }
                                }, 800);
                            }
                        }
                    });
                }
            };

    private interface DialogAnswer {
        /** text == null means cancelled; otherwise approved/answered. */
        void onAnswer(String text);
    }

    private void waitForAnswer(boolean[] answered) {
        while (!answered[0]) {
            if (engine != null && !engine.isRunning()) return;
            try {
                Thread.sleep(120);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void dismissAgentDialog() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            removeView(dialogView);
            dialogView = null;
        } else {
            handler.post(new Runnable() {
                @Override public void run() {
                    removeView(dialogView);
                    dialogView = null;
                }
            });
        }
    }

    /** Floating confirmation/question dialog (main thread only). */
    private void showAgentDialog(String title, String message,
                                 final String inputHint,
                                 final DialogAnswer answer) {
        dismissAgentDialog();
        dialogView = new LinearLayout(this);
        dialogView.setOrientation(LinearLayout.VERTICAL);
        dialogView.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        dialogView.setBackground(Ui.roundedStroke(Ui.GLASS, Ui.AMBER, 1, 26, this));
        Ui.animateIn(dialogView);
        dialogView.setPadding(Ui.dp(this, 18), Ui.dp(this, 16),
                Ui.dp(this, 18), Ui.dp(this, 18));
        dialogView.setElevation(Ui.dp(this, 20));

        dialogView.addView(Ui.text(this, title, 18, Ui.TEXT, true),
                Ui.matchWrap(this, 0));
        if (inputHint == null) {
            dialogView.addView(Ui.text(this,
                    Ui.waitingText(""), 14, Ui.AMBER, true),
                    Ui.matchWrap(this, 6));
        }
        // Full sensitive-action details, scrollable, selectable —
        // never truncated off-screen.
        TextView msgView = Ui.text(this, message, 15, Ui.TEXT, false);
        msgView.setTextIsSelectable(true);
        MaxHeightScrollView msgScroll = new MaxHeightScrollView(this);
        msgScroll.maxHeightPx = (int) (screenH() * 0.45f);
        msgScroll.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        msgScroll.addView(msgView);
        dialogView.addView(msgScroll, Ui.matchWrap(this, 8));

        final EditText answerInput;
        if (inputHint != null) {
            answerInput = new EditText(this);
            answerInput.setHint(inputHint);
            answerInput.setHintTextColor(Ui.MUTED);
            answerInput.setTextColor(Ui.TEXT);
            answerInput.setTextSize(15);
            answerInput.setBackground(
                    Ui.roundedStroke(Ui.CARD2, Ui.STROKE, 1, 16, this));
            answerInput.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                    Ui.dp(this, 14), Ui.dp(this, 12));
            answerInput.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            dialogView.addView(answerInput, Ui.matchWrap(this, 12));
        } else {
            answerInput = null;
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        Button yes = Ui.button(this,
                inputHint != null ? "✔ كمّلت / إرسال الجواب" : "✔ نفّذ",
                Ui.ACCENT, Ui.TEXT);
        yes.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                String text = answerInput != null
                        ? answerInput.getText().toString().trim() : "";
                dismissAgentDialog();
                answer.onAnswer(text);
            }
        });
        LinearLayout.LayoutParams yesParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f);
        yesParams.setMarginEnd(Ui.dp(this, 8));
        row.addView(yes, yesParams);

        Button no = Ui.button(this, "✕ إلغاء المهمة", Ui.RED, Color.WHITE);
        no.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.feedback(v);
                dismissAgentDialog();
                answer.onAnswer(null);
            }
        });
        row.addView(no, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        dialogView.addView(row, Ui.matchWrap(this, 14));

        int width = Math.min((int) (screenW() * 0.92f), Ui.dp(this, 430));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.CENTER;
        p.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        try {
            wm.addView(dialogView, p);
            if (bubble != null) bubble.setAlpha(1f);
        } catch (Exception ignored) {
            answer.onAnswer(null);
        }
    }

    public void setStatus(final String message) {
        sharedStatus = message;
        // Important errors persist in chat/log even if the caller
        // only set a transient status (deduplicated).
        if (Ui.isErrorLine(message)
                && !message.equals(lastLoggedLine)) {
            appendLog(message);
        }
        inferAndApply(message);
        handler.post(new Runnable() {
            @Override public void run() {
                if (statusView != null) statusView.setText(message);
                // Visible feedback even with the panel closed (v1 hid
                // these messages, so it looked like nothing happened).
                if (!panelOpen) showPill(message);
            }
        });
    }

    private void showPill(String message) {
        if (statusPill == null) {
            statusPill = new TextView(this);
            statusPill.setTextSize(14);
            statusPill.setTextColor(Ui.TEXT);
            statusPill.setTypeface(statusPill.getTypeface(), Typeface.BOLD);
            statusPill.setGravity(Gravity.CENTER);
            statusPill.setBackground(Ui.glassCard(999, this));
            statusPill.setPadding(Ui.dp(this, 18), Ui.dp(this, 10),
                    Ui.dp(this, 18), Ui.dp(this, 10));
            statusPill.setElevation(Ui.dp(this, 12));
            statusPill.setMaxWidth(screenW() - Ui.dp(this, 32));
        }
        statusPill.setText(message);
        if (!pillAdded) {
            pillParams = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            pillParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            pillParams.y = Ui.dp(this, 96);
            try {
                wm.addView(statusPill, pillParams);
                pillAdded = true;
            } catch (Exception ignored) {
            }
        }
        handler.removeCallbacks(hidePill);
        // Errors stay on screen much longer; normal progress is brief.
        boolean error = message.contains("⚠️") || message.contains("⛔")
                || message.contains("خطأ") || message.contains("ما قدرت");
        handler.postDelayed(hidePill, error ? 12000 : 4200);
    }

    // ------------------------------------------------------------------
    // Speech recognition (Arabic)
    // ------------------------------------------------------------------

    private boolean voiceCloudConsent() {
        return prefs != null
                && prefs.getBoolean("voice_cloud_consent", false);
    }

    private VoiceEngine.Settings voiceSettings() {
        String json = prefs == null ? ""
                : prefs.getString("voice_settings", "");
        VoiceEngine.Settings s = VoiceEngine.Settings.fromJson(
                json == null ? "" : json);
        // v12 fast conversation: cap end-of-speech silence so the
        // reply starts quickly (user can still disable with 0).
        if (s.autoStopSilenceMs > VoiceSpeed.SILENCE_MS) {
            s.autoStopSilenceMs = VoiceSpeed.SILENCE_MS;
        }
        return s;
    }

    private VoiceEngine ensureVoiceEngine() {
        if (voiceEngine != null) return voiceEngine;
        voiceEngine = new VoiceEngine(this, new VoiceEngine.Listener() {
            @Override public void onState(VoiceEngine.State state,
                                          String detail) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (state == VoiceEngine.State.RECORDING) {
                            setMascotMode(
                                    MascotView.Mode.LISTENING, 0);
                        } else if (state
                                == VoiceEngine.State.SPEAKING
                                || state == VoiceEngine.State
                                        .SYNTHESIZING) {
                            setMascotMode(
                                    MascotView.Mode.SPEAKING, 0);
                        }
                        setStatus("🎤 " + VoiceStatusLabels
                                .forState(state.name()));
                    }
                });
            }
            @Override public void onLevel(float level01) {}
            @Override public void onPartial(String text) {}
                    @Override public void onTranscript(final String text,
                                               String provider) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        // v25: no displayed transcript of his words.
                        if (conversationMode
                                && VoiceErrors.isStopWord(text)) {
                            stopConversation();
                            setStatus("🗣 وقفت المحادثة الصوتية.");
                            return;
                        }
                        clearMascotOverride();
                        appendLog("🎤 " + VoiceStatusLabels.understood());
                        if (voiceEngine != null) {
                            appendLog("⏱ " + voiceEngine.timingLineAr());
                        }
                        runCommand(text, true);
                    }
                });
            }
            @Override public void onError(final String message) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        appendLog(message);
                        setStatus(message);
                        if (conversationMode) {
                            handler.postDelayed(new Runnable() {
                                @Override public void run() {
                                    if (conversationMode) {
                                        startListening();
                                    }
                                }
                            }, 1500);
                        }
                    }
                });
            }
            @Override public void onSpeechDone(boolean completed) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        clearMascotOverride();
                    }
                });
                if (voiceThenListen
                        && (conversationMode || wakeSession)) {
                    voiceThenListen = false;
                    handler.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (conversationMode || wakeSession) {
                                startListening();
                            }
                        }
                    }, VoiceSpeed.REOPEN_DELAY_MS);
                }
            }
        });
        return voiceEngine;
    }

    /**
     * v21 listening: always inside the app. With consent the
     * engine records directly; without it the app's own voice
     * screen asks consent first. Never Google's recognizer.
     */
    private void startListening() {
        setMascotMode(MascotView.Mode.LISTENING, 0);
        // v12 barge-in: tapping mic / starting to talk interrupts
        // our own speech immediately.
        if (voiceEngine != null && voiceEngine.isSpeaking()) {
            voiceEngine.stopSpeaking();
            appendLog("🎤 قاطعت الحكي وعم بسمعك.");
        }
        if (voiceCloudConsent()) {
            applyState(Ui.AgentState.THINKING,
                    "🎤 بسمعك بمحادثة التطبيق الصوتية...");
            setStatus("🎤 بسمعك... قل المهمة بالعربي.");
            ensureVoiceEngine().startListening(true, voiceSettings());
            return;
        }
        startListeningInAppScreen();
    }

    /**
     * Voice input via the app's own VoiceActivity screen (fox
     * speaker, in-app recording; asks consent there if needed).
     */
    private void startListeningInAppScreen() {
        applyState(Ui.AgentState.THINKING, "🎤 بسمعك... قل المهمة بالعربي.");
        setStatus("🎤 بسمعك... قل المهمة بالعربي.");
        VoiceActivity.setCallback(new VoiceActivity.Callback() {
            @Override public void onText(final String text) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        // v25: no displayed transcript of his words.
                        if (conversationMode && VoiceErrors.isStopWord(text)) {
                            stopConversation();
                            setStatus("🗣 وقفت المحادثة الصوتية. الفقاعة جاهزة وقت ما بدك.");
                            appendLog("🗣 أنهيت المحادثة الصوتية بكلمة إيقاف.");
                            return;
                        }
                        clearMascotOverride();
                        appendLog("🎤 " + VoiceStatusLabels.understood());
                        runCommand(text, true);
                    }
                });
            }

            @Override public void onError(final String arabicMessage) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (!isTaskRunning() && !conversationMode) {
                            applyState(Ui.AgentState.READY, arabicMessage);
                        }
                        setStatus(arabicMessage);
                        appendLog(arabicMessage);
                        if (conversationMode) {
                            // Keep the conversation alive after a miss.
                            handler.postDelayed(new Runnable() {
                                @Override public void run() {
                                    if (conversationMode) startListening();
                                }
                            }, 1200);
                        }
                    }
                });
            }

            @Override public void onCancelled() {
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (conversationMode) {
                            stopConversation();
                            setStatus("🗣 وقفت المحادثة الصوتية.");
                        } else {
                            if (!isTaskRunning()) {
                                applyState(Ui.AgentState.READY, null);
                            }
                            setStatus("🎤 أُلغي الإدخال الصوتي.");
                        }
                    }
                });
            }
        });
        Intent intent = new Intent(this, VoiceActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (Exception e) {
            appendLog("⚠️ ما قدرت أفتح خدمة الصوت على هالهاتف. "
                    + "الخطوة التالية: اكتب المهمة، أو تأكد من إذن "
                    + "الميكروفون من ⚙️ الإعدادات.");
            setStatus("🎤 ما قدرت أفتح خدمة الصوت على هالهاتف. اكتب المهمة.");
            if (conversationMode) stopConversation();
        }
    }

    // ------------------------------------------------------------------
    // Voice conversation: listen -> execute -> speak summary -> listen
    // ------------------------------------------------------------------

    private void toggleConversation() {
        if (conversationMode) {
            stopConversation();
            setStatus("🗣 وقفت المحادثة الصوتية.");
            return;
        }
        conversationMode = true;
        updateConversationButton();
        appendLog("🗣 أنا " + assistantName()
                + "، عم بسمعك. احكي مهمة وبنفّذ وبخبرك بس "
                + "أخلّص. قل «وقف» للإنهاء.");
        hidePanel();
        startListening();
    }

    private void stopConversation() {
        conversationMode = false;
        voiceThenListen = false;
        if (voiceEngine != null) {
            voiceEngine.stopSpeaking();
            voiceEngine.cancelListening();
        }
        clearMascotOverride();
        updateConversationButton();
        scheduleWakeSleep();
    }

    private void updateConversationButton() {
    }

    private void speak(String text, boolean thenListen) {
        if (text == null || text.trim().isEmpty()) {
            if (thenListen && (conversationMode || wakeSession)) {
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (conversationMode) startListening();
                    }
                }, 500);
            }
            return;
        }
        setMascotMode(MascotView.Mode.SPEAKING, 0);
        // v18: what the speaker says is written in chat as text.
        if (VoicePolicy.transcribeSpokenToChat()) {
            appendLog("🗣 " + text);
        }
        if (voiceCloudConsent()) {
            appendLog("بنطق بصوت كريم الأردني، أقرب صوت عربي "
                    + "طبيعي متاح مجاناً (قد يأخذ ثواني أول مرة)...");
            voiceThenListen = thenListen;
            boolean started = ensureVoiceEngine().speak(
                    VoiceLoopPolicy.ensureReply(text),
                    voiceSettings(), true);
            if (!started) {
                // v22: a refused speak used to kill the loop in
                // silence. Retry once, then surface + keep listening.
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        boolean retry = ensureVoiceEngine().speak(
                                VoiceLoopPolicy.ensureReply(text),
                                voiceSettings(), true);
                        if (!retry) {
                            appendLog(VoiceLoopPolicy
                                    .errorWithNextStep(
                                            "ما قدرت أنطق الرد "
                                                    + "صوتياً هلا، "
                                                    + "بس الرد مكتوب "
                                                    + "قدامك."));
                            if (conversationMode) startListening();
                        }
                    }
                }, VoiceLoopPolicy.SPEAK_RETRY_DELAY_MS);
            }
            return;
        }
        // v21: no Google/system TTS. Without consent the reply
        // stays written, we say so, and listening (which asks
        // consent in the app's own screen) continues the loop.
        appendLog(VoicePathPolicy.noConsentSpeakAr());
        if (thenListen && (conversationMode || wakeSession)) {
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (conversationMode || wakeSession) {
                        startListening();
                    }
                }
            }, 700);
        }
    }

    private void speakThenListen(String summary) {
        boolean failed = summary != null
                && (summary.contains("⚠️") || summary.contains("خطأ")
                || summary.contains("ما قدرت"));
        String spoken = summary == null || summary.trim().isEmpty()
                ? "خلصت. شو كمان؟"
                : (failed
                        ? AssistantPersona.failureSpoken(summary)
                        : AssistantPersona.completionSpoken(summary))
                        + (conversationMode ? " شو كمان؟" : "");
        speak(spoken, conversationMode);
    }

    // ------------------------------------------------------------------
    // Bubble view (v7): gradient orb, state ring, mini state label
    // ------------------------------------------------------------------

    static class BubbleView extends View {
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gloss = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float pulse = 0f;
        private Ui.AgentState state = Ui.AgentState.READY;
        private MascotView.Mode mascotMode = MascotView.Mode.IDLE;
        private ValueAnimator pulseAnim;

        BubbleView(Context c) {
            super(c);
            ringPaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setColor(Color.argb(220, 255, 255, 255));
            textPaint.setColor(Color.WHITE);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            cursorPaint.setColor(Color.WHITE);
            cursorPaint.setStyle(Paint.Style.FILL);
            labelBg.setStyle(Paint.Style.FILL);
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTypeface(Typeface.DEFAULT_BOLD);
            gloss.setColor(Color.argb(70, 255, 255, 255));
            // No software layer, no idle pulse: A05 battery/GPU.
        }

        void setState(Ui.AgentState newState) {
            if (newState == null) return;
            if (newState == state) {
                // Re-shown mid-task: restart pulse if it was stopped.
                if (newState != Ui.AgentState.READY
                        && pulseAnim == null) {
                    startPulse(newState
                            == Ui.AgentState.WAITING_APPROVAL ? 650
                            : newState == Ui.AgentState.ERROR
                            ? 420 : 950);
                }
                invalidate();
                return;
            }
            state = newState;
            if (newState == Ui.AgentState.READY) {
                stopPulse(); // idle bubble is static + dimmed by fade
            } else {
                // Pulse speed follows the real state: urgent = faster.
                long duration = newState
                        == Ui.AgentState.WAITING_APPROVAL ? 650
                        : newState == Ui.AgentState.ERROR ? 420 : 950;
                startPulse(duration);
            }
            invalidate();
        }

        void setMascotMode(MascotView.Mode mode) {
            if (mode == null) return;
            mascotMode = mode;
            invalidate();
        }

        void setMascotState(Ui.AgentState newState) {
            if (newState == null) return;
            switch (newState) {
                case READY: mascotMode = MascotView.Mode.IDLE; break;
                case WAITING_APPROVAL:
                    mascotMode = MascotView.Mode.WAITING; break;
                case ERROR: mascotMode = MascotView.Mode.ERROR; break;
                default: mascotMode = MascotView.Mode.THINKING; break;
            }
            invalidate();
        }

        void stopPulse() {
            if (pulseAnim != null) {
                pulseAnim.cancel();
                pulseAnim = null;
            }
            pulse = 0f;
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            stopPulse();
            super.onDetachedFromWindow();
        }

        private void startPulse(long duration) {
            if (pulseAnim != null) pulseAnim.cancel();
            pulseAnim = ValueAnimator.ofFloat(0f, 1f);
            pulseAnim.setDuration(duration);
            pulseAnim.setRepeatCount(ValueAnimator.INFINITE);
            pulseAnim.setRepeatMode(ValueAnimator.REVERSE);
            pulseAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    pulse = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            pulseAnim.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float labelH = Ui.dp(getContext(), 20);
            float cy = (h - labelH) / 2f + Ui.dp(getContext(), 2);
            float radius = Math.min(w, h - labelH) / 2f - Ui.dp(getContext(), 6);

            // State-coloured pulsing ring.
            ringPaint.setColor(state.color);
            ringPaint.setStrokeWidth(Ui.dp(getContext(), 2));
            ringPaint.setAlpha((int) (80 + 140 * pulse));
            canvas.drawCircle(cx, cy, radius + Ui.dp(getContext(), 3)
                    + pulse * Ui.dp(getContext(), 2), ringPaint);

            // Orbit ring with the seven mini arrows (v11 identity).
            ringPaint.setColor(Color.argb(170, 176, 122, 79));
            ringPaint.setStrokeWidth(Math.max(1f, Ui.dp(getContext(), 1)));
            ringPaint.setAlpha(160);
            canvas.drawCircle(cx, cy, radius + Ui.dp(getContext(), 5),
                    ringPaint);
            int[] arrowColors = {0xFF171512, 0xFF7A4A2B, 0xFFC9CDD6,
                    0xFFB07A4F, 0xFF8E95A5, 0xFF4E2E1B, 0xFFFFFFFF};
            for (int i = 0; i < 7; i++) {
                double ang = Math.toRadians(pulse * 24 + i * 360.0 / 7);
                float ax = cx + (float) Math.cos(ang)
                        * (radius + Ui.dp(getContext(), 5));
                float ay = cy + (float) Math.sin(ang)
                        * (radius + Ui.dp(getContext(), 5));
                float as = Ui.dp(getContext(), 4);
                Path mini = new Path();
                mini.moveTo(ax, ay - as);
                mini.lineTo(ax + as * 0.75f, ay + as * 0.8f);
                mini.lineTo(ax, ay + as * 0.35f);
                mini.lineTo(ax - as * 0.75f, ay + as * 0.8f);
                mini.close();
                cursorPaint.setColor(arrowColors[i]);
                canvas.drawPath(mini, cursorPaint);
            }
            cursorPaint.setColor(Color.WHITE);

            // Mascot face on a clean silver/white disc.
            circlePaint.setShader(new LinearGradient(
                    cx - radius, cy - radius, cx + radius, cy + radius,
                    new int[]{Color.WHITE, 0xFFF0EEE9, 0xFFC9CDD6},
                    null, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, circlePaint);
            strokePaint.setColor(Ui.STROKE);
            strokePaint.setStrokeWidth(Ui.dp(getContext(), 1));
            canvas.drawCircle(cx, cy, radius, strokePaint);
            float inset = radius * 0.08f;
            RectF face = new RectF(cx - radius + inset,
                    cy - radius + inset, cx + radius - inset,
                    cy + radius - inset);
            long now = System.currentTimeMillis();
            MascotView.drawMascot(canvas, face, mascotMode,
                    (now % 4000) / 4000f, 0f, 0f, now);

            // Mini state label pill under the orb (always readable).
            String label = state.label;
            float labelSize = Ui.dp(getContext(), 11);
            labelPaint.setTextSize(labelSize);
            float textW = labelPaint.measureText(label);
            // Shrink to fit the 64dp pill instead of clipping Arabic.
            float maxTextW = w - Ui.dp(getContext(), 14);
            if (textW > maxTextW && textW > 0) {
                labelSize = labelSize * maxTextW / textW;
                labelPaint.setTextSize(labelSize);
                textW = labelPaint.measureText(label);
            }
            float pillW = Math.min(w - Ui.dp(getContext(), 4),
                    textW + Ui.dp(getContext(), 18));
            float pillTop = h - labelH;
            float pillLeft = cx - pillW / 2f;
            labelBg.setColor(Color.argb(235, 23, 21, 18));
            android.graphics.RectF pill = new android.graphics.RectF(
                    pillLeft, pillTop, pillLeft + pillW, h - Ui.dp(getContext(), 1));
            canvas.drawRoundRect(pill, labelH / 2f, labelH / 2f, labelBg);
            ringPaint.setAlpha(200);
            ringPaint.setStrokeWidth(Math.max(1f, Ui.dp(getContext(), 1)));
            canvas.drawRoundRect(pill, labelH / 2f, labelH / 2f, ringPaint);
            labelPaint.setColor(Color.WHITE);
            Paint.FontMetrics lfm = labelPaint.getFontMetrics();
            float lbase = pillTop + labelH / 2f
                    - (lfm.ascent + lfm.descent) / 2f;
            canvas.drawText(label, cx, lbase, labelPaint);
        }
    }
}

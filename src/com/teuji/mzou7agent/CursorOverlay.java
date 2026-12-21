package com.teuji.mzou7agent;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * The seven numbered, coloured mouse cursors.
 *
 * v19 smoothness engine: ONE Choreographer frame loop synced to
 * VSYNC drives all seven arrows (no per-arrow ValueAnimators, no
 * 900ms handler jumps). Movement follows quadratic-bezier curved
 * paths with natural ease-out; orbit/search drift is a continuous
 * spring toward a moving target, so motion never steps. The frame
 * loop allocates nothing per frame (preallocated arrays, reused
 * Paint/Path), only arrows whose pixel position changed get a
 * window-layout update, and the loop stops completely at idle
 * (READY/hidden/game mode) so it costs zero battery then.
 *
 * Honest note: Android does not allow seven real parallel taps
 * inside other apps. These cursors are a visual layer only — they
 * spread out while searching, gather around each tap point and
 * pulse, while the actual action is performed step by step by
 * the accessibility service.
 */
public class CursorOverlay {

    static final int COUNT = 7;
    static final int SIZE_DP = 30;
    /**
     * v19 specialized arrows: the same seven arrows, each with its
     * own capability, colour, badge icon and Arabic role name.
     * The specialist for the current task leads (bigger, glowing,
     * closest to the action point); the other six support dimmer.
     * No model/provider names ever appear — only the role.
     */
    enum Role {
        DRAW("الرسم", 0xFFC2185B),
        CODE("البرمجة", 0xFF1565C0),
        EDIT("المونتاج", 0xFF6A1B9A),
        GAME("اللعب", 0xFF2E7D32),
        WEB("البحث والويب", 0xFF00838F),
        VOICE("الصوت والمحادثة", 0xFFEF6C00),
        PHONE("التحكم بالهاتف", 0xFF6B3F22);

        final String labelAr;
        final int color;

        Role(String labelAr, int color) {
            this.labelAr = labelAr;
            this.color = color;
        }
    }

    private static final int[] COLORS = {
            Role.DRAW.color, Role.CODE.color, Role.EDIT.color,
            Role.GAME.color, Role.WEB.color, Role.VOICE.color,
            Role.PHONE.color,
    };

    static Role roleOfArrow(int i) {
        return Role.values()[Math.max(0, Math.min(COUNT - 1, i))];
    }

    /** Pure: which specialist leads a task, from its own words. */
    static Role roleForTask(String task) {
        if (task == null) return Role.PHONE;
        String t = task.toLowerCase();
        if (has(t, "ارسم", "رسم", "رسمة", "صمم صورة", "صورة",
                "شعار", "خلفية", "أنمي", "انمي", "draw", "paint",
                "sketch", "logo", "wallpaper")) return Role.DRAW;
        if (has(t, "مونتج", "مونتاج", "فيديو", "ريلز", "ريل",
                "قص الفيديو", "ترجمة الفيديو", "edit video",
                "montage")) return Role.EDIT;
        if (has(t, "برمج", "كود", "تطبيق", "موقع", "لعبة برمج",
                "ابني", "اصنع تطبيق", "code", "app", "website",
                "program")) return Role.CODE;
        if (has(t, "العب", "لعب", "لعبة", "جيم", "game", "play"))
            return Role.GAME;
        if (has(t, "ابحث", "بحث", "دوّر", "دور على", "جوجل",
                "يوتيوب", "ويب", "متصفح", "search", "google",
                "youtube", "browser")) return Role.WEB;
        if (has(t, "احكي", "تحدث", "كلم", "صوت", "مكالمة",
                "اتصل", "غني", "talk", "voice", "call"))
            return Role.VOICE;
        return Role.PHONE;
    }

    private static boolean has(String t, String... needles) {
        for (String n : needles) if (t.contains(n)) return true;
        return false;
    }

    /** Pure: specialist implied by an engine state alone. */
    static Role roleForState(Ui.AgentState s, Role current) {
        if (s == null) return current;
        switch (s) {
            case CODING: return Role.CODE;
            case DESIGNING: return Role.DRAW;
            case SEARCHING: return Role.WEB;
            default: return current;
        }
    }

    /** Pure: arrow alpha per real state (idle fades out). */
    static float alphaForState(Ui.AgentState s) {
        if (s == null) return 0f;
        switch (s) {
            case READY: return 0f;
            case WAITING_APPROVAL: return 0.95f;
            case ERROR: return 0.98f;
            default: return 0.92f;
        }
    }

    /** Pure: top-left of arrow i in a ring around (cx, cy). */
    static float[] ringPoint(int i, float cx, float cy, float radius,
                             float size, float tickAngle) {
        double angle = tickAngle + i * (Math.PI * 2 / COUNT)
                - Math.PI / 2;
        return new float[]{
                cx + (float) Math.cos(angle) * radius - size / 2f,
                cy + (float) Math.sin(angle) * radius - size / 2f};
    }

    static boolean isOrbitState(Ui.AgentState s) {
        return s == Ui.AgentState.THINKING
                || s == Ui.AgentState.PLANNING
                || s == Ui.AgentState.CODING
                || s == Ui.AgentState.DESIGNING
                || s == Ui.AgentState.TESTING;
    }

    // ---- Pure frame math (unit-tested, allocation-free) ----

    /** Natural ease-out: fast start, feather-soft landing. */
    static float easeOutCubic(float t) {
        float c = t < 0f ? 0f : t > 1f ? 1f : t;
        float u = 1f - c;
        return 1f - u * u * u;
    }

    /** Smootherstep for pulses/fades (zero slope at both ends). */
    static float smootherStep(float t) {
        float c = t < 0f ? 0f : t > 1f ? 1f : t;
        return c * c * c * (c * (c * 6f - 15f) + 10f);
    }

    /** Quadratic bezier point at eased t. */
    static float bezier(float start, float ctrl, float end,
                        float t) {
        float u = 1f - t;
        return u * u * start + 2f * u * t * ctrl + t * t * end;
    }

    /**
     * Frame-rate independent spring factor: the fraction of the
     * remaining distance covered in dtMs for a given stiffness
     * (per second). Same feel at 60Hz or 120Hz, no overshoot.
     */
    static float springFactor(float dtMs, float stiffnessPerSec) {
        if (dtMs <= 0f) return 0f;
        float dt = Math.min(dtMs, 50f) / 1000f;
        return 1f - (float) Math.exp(-stiffnessPerSec * dt);
    }

    /** Clamp a frame delta so a hitch never teleports arrows. */
    static float clampDeltaMs(long deltaNs) {
        float ms = deltaNs / 1000000f;
        if (ms < 0f) return 0f;
        return Math.min(ms, 50f);
    }

    private final Context context;
    private final WindowManager wm;
    private final Handler handler =
            new Handler(Looper.getMainLooper());
    private final ArrowView[] views = new ArrowView[COUNT];
    private final WindowManager.LayoutParams[] params =
            new WindowManager.LayoutParams[COUNT];

    // Per-arrow motion state (preallocated; frame loop is
    // allocation-free).
    private final float[] xs = new float[COUNT];
    private final float[] ys = new float[COUNT];
    private final float[] startX = new float[COUNT];
    private final float[] startY = new float[COUNT];
    private final float[] ctrlX = new float[COUNT];
    private final float[] ctrlY = new float[COUNT];
    private final float[] endX = new float[COUNT];
    private final float[] endY = new float[COUNT];
    private final long[] motionStartNs = new long[COUNT];
    private final long[] motionDurMs = new long[COUNT];
    private final boolean[] motionActive = new boolean[COUNT];
    private final int[] lastPx = new int[COUNT];
    private final int[] lastPy = new int[COUNT];

    private boolean showing = false;
    private boolean frameRunning = false;
    private long lastFrameNs = 0;
    private long stateSinceNs = 0;
    private float fadeAlpha = 0f;
    private boolean fadingOut = false;
    private volatile Ui.AgentState state = Ui.AgentState.READY;
    private volatile boolean gameMode = false;
    private volatile Role leadRole = Role.PHONE;
    private int targetX = -1;
    private int targetY = -1;

    private final Runnable errorHide = new Runnable() {
        @Override public void run() {
            if (state == Ui.AgentState.ERROR) hideNow();
        }
    };

    private final Choreographer.FrameCallback frameCallback =
            new Choreographer.FrameCallback() {
                @Override public void doFrame(long frameTimeNs) {
                    frameRunning = false;
                    if (!showing) return;
                    stepFrame(frameTimeNs);
                    if (needsFrames()) startFrames();
                }
            };

    public CursorOverlay(Context context) {
        this.context = context.getApplicationContext();
        this.wm = (WindowManager) this.context
                .getSystemService(Context.WINDOW_SERVICE);
    }

    private int sizePx() {
        return Ui.dp(context, SIZE_DP);
    }

    private int screenW() {
        return context.getResources().getDisplayMetrics()
                .widthPixels;
    }

    private int screenH() {
        return context.getResources().getDisplayMetrics()
                .heightPixels;
    }

    public Ui.AgentState getState() {
        return state;
    }

    public Role getLeadRole() {
        return leadRole;
    }

    /** Arabic status fragment, e.g. "سهم الرسم يقود المهمة". */
    public String leadLabelAr() {
        return "سهم " + leadRole.labelAr + " يقود المهمة";
    }

    /** Make one specialist lead; others support dimmer/smaller. */
    public void setLeadRole(final Role role) {
        if (role == null) return;
        handler.post(new Runnable() {
            @Override public void run() {
                leadRole = role;
                for (int i = 0; i < COUNT; i++) {
                    if (views[i] != null) {
                        views[i].setLead(i == role.ordinal());
                    }
                }
                if (showing) startFrames();
            }
        });
    }

    /** Pick the lead specialist from the task's own words. */
    public Role setLeadForTask(String task) {
        Role r = roleForTask(task);
        leadRole = r; // synchronous: status text reads it now
        setLeadRole(r);
        return r;
    }

    public boolean isGameMode() {
        return gameMode;
    }

    /** Game mode: suppress all seven arrows until turned off. */
    public void setGameMode(final boolean on) {
        gameMode = on;
        handler.post(new Runnable() {
            @Override public void run() {
                if (on) {
                    handler.removeCallbacks(errorHide);
                    hideNow();
                } else if (state != Ui.AgentState.READY) {
                    applyState(state);
                }
            }
        });
    }

    /** Real point (tap / element centre) arrows gather at. */
    public void setTarget(final int x, final int y) {
        handler.post(new Runnable() {
            @Override public void run() {
                targetX = x;
                targetY = y;
                if (showing
                        && state == Ui.AgentState.EXECUTING) {
                    gatherRing(x, y, 260);
                }
            }
        });
    }

    /** Drive the seven arrows from the real engine state. */
    public void setState(final Ui.AgentState newState) {
        if (newState == null) return;
        handler.post(new Runnable() {
            @Override public void run() {
                applyState(newState);
            }
        });
    }

    public void showSearching() {
        setState(Ui.AgentState.SEARCHING);
    }

    private void applyState(Ui.AgentState newState) {
        state = newState;
        leadRole = roleForState(newState, leadRole);
        stateSinceNs = System.nanoTime();
        handler.removeCallbacks(errorHide);
        if (gameMode) {
            hideNow();
            return;
        }
        switch (newState) {
            case READY:
                // Fade out in the frame loop, then remove windows
                // and stop drawing entirely (idle = zero cost).
                if (showing) {
                    fadingOut = true;
                    startFrames();
                }
                break;
            case SEARCHING:
                ensureAdded();
                fadingOut = false;
                setOverrideColor(0);
                spread();
                startFrames();
                break;
            case EXECUTING:
                ensureAdded();
                fadingOut = false;
                setOverrideColor(0);
                if (targetX >= 0 && targetY >= 0) {
                    gatherRing(targetX, targetY, 260);
                } else {
                    gatherRing(screenW() / 2,
                            (int) (screenH() * 0.45f), 300);
                }
                startFrames();
                break;
            case WAITING_APPROVAL:
                ensureAdded();
                fadingOut = false;
                setOverrideColor(Ui.AMBER);
                if (targetX >= 0 && targetY >= 0) {
                    gatherRing(targetX, targetY, 320);
                }
                startFrames();
                break;
            case ERROR:
                ensureAdded();
                fadingOut = false;
                setOverrideColor(Ui.RED);
                startFrames();
                handler.postDelayed(errorHide, 1100);
                break;
            default: // orbit states
                ensureAdded();
                fadingOut = false;
                setOverrideColor(0);
                startFrames();
                break;
        }
        for (ArrowView v : views) {
            if (v != null) v.invalidate();
        }
    }

    // ---- Frame engine ----

    private boolean needsFrames() {
        if (!showing || gameMode) return false;
        if (fadingOut) return true;
        if (state == Ui.AgentState.SEARCHING
                || isOrbitState(state)
                || state == Ui.AgentState.WAITING_APPROVAL
                || state == Ui.AgentState.ERROR) {
            return true;
        }
        for (boolean active : motionActive) {
            if (active) return true;
        }
        return false;
    }

    private void startFrames() {
        if (frameRunning || !showing) return;
        frameRunning = true;
        lastFrameNs = 0;
        Choreographer.getInstance()
                .postFrameCallback(frameCallback);
    }

    private void stopFrames() {
        if (frameRunning) {
            Choreographer.getInstance()
                    .removeFrameCallback(frameCallback);
            frameRunning = false;
        }
    }

    private void stepFrame(long frameTimeNs) {
        float dtMs = lastFrameNs == 0
                ? 16.7f : clampDeltaMs(frameTimeNs - lastFrameNs);
        lastFrameNs = frameTimeNs;
        float elapsedSec =
                (frameTimeNs - stateSinceNs) / 1000000000f;
        int size = sizePx();
        float w = screenW();
        float h = screenH();

        // Alpha: fade in on show, out at idle.
        float targetAlpha = fadingOut
                ? 0f : alphaForState(state);
        if (targetAlpha == 0f && !fadingOut) {
            targetAlpha = 0.92f;
        }
        fadeAlpha += (targetAlpha - fadeAlpha)
                * springFactor(dtMs, 10f);
        if (fadingOut && fadeAlpha < 0.02f) {
            hideNow();
            return;
        }

        boolean orbit = isOrbitState(state);
        boolean searching = state == Ui.AgentState.SEARCHING;
        boolean pulsing =
                state == Ui.AgentState.WAITING_APPROVAL
                        || state == Ui.AgentState.ERROR;
        float pulseScale = pulsing
                ? 1f + 0.16f * (0.5f + 0.5f * (float) Math.sin(
                        elapsedSec * (state
                                == Ui.AgentState.ERROR
                                ? 18f : 7f)))
                : 1f;

        int cx = targetX >= 0 ? targetX : (int) (w / 2f);
        int cy = targetY >= 0 ? targetY : (int) (h * 0.42f);
        boolean tight = state == Ui.AgentState.CODING
                || state == Ui.AgentState.DESIGNING
                || state == Ui.AgentState.TESTING;
        float orbitRadius = Ui.dp(context, tight ? 54 : 78);
        float orbitAngle = elapsedSec * 0.55f;

        for (int i = 0; i < COUNT; i++) {
            if (views[i] == null || params[i] == null) continue;
            float prevX = xs[i];
            float prevY = ys[i];

            if (motionActive[i]) {
                float t = (frameTimeNs - motionStartNs[i])
                        / (motionDurMs[i] * 1000000f);
                if (t >= 1f) {
                    xs[i] = endX[i];
                    ys[i] = endY[i];
                    motionActive[i] = false;
                } else {
                    float e = easeOutCubic(t);
                    xs[i] = bezier(startX[i], ctrlX[i],
                            endX[i], e);
                    ys[i] = bezier(startY[i], ctrlY[i],
                            endY[i], e);
                }
            } else if (orbit) {
                double angle = orbitAngle
                        + i * (Math.PI * 2 / COUNT)
                        - Math.PI / 2;
                float bob = (float) Math.sin(
                        elapsedSec * 2.2f + i * 1.1f)
                        * Ui.dp(context, 4);
                float rHere = i == leadRole.ordinal()
                        ? orbitRadius * 0.55f : orbitRadius;
                float tx = clamp(
                        cx + (float) Math.cos(angle)
                                * rHere - size / 2f,
                        0, w - size);
                float ty = clamp(
                        cy + (float) Math.sin(angle)
                                * rHere - size / 2f + bob,
                        0, h - size);
                float f = springFactor(dtMs, 5.5f);
                xs[i] += (tx - xs[i]) * f;
                ys[i] += (ty - ys[i]) * f;
            } else if (searching) {
                // Gentle sinusoidal drift around spread spots.
                float[][] spots = SPOTS;
                float tx = spots[i][0] * w
                        + (float) Math.sin(elapsedSec * 0.7f
                                + i * 1.7f) * w * 0.045f;
                float ty = spots[i][1] * h
                        + (float) Math.cos(elapsedSec * 0.55f
                                + i * 2.3f) * h * 0.035f;
                float f = springFactor(dtMs, 3.2f);
                xs[i] += (clamp(tx, 0, w - size) - xs[i]) * f;
                ys[i] += (clamp(ty, 0, h - size) - ys[i]) * f;
            }

            // Trail heading only when direction really changes.
            float vx = xs[i] - prevX;
            float vy = ys[i] - prevY;
            views[i].setVelocity(vx * 60f, vy * 60f);

            int px = Math.round(xs[i]);
            int py = Math.round(ys[i]);
            if (px != lastPx[i] || py != lastPy[i]) {
                lastPx[i] = px;
                lastPy[i] = py;
                params[i].x = px;
                params[i].y = py;
                try {
                    wm.updateViewLayout(views[i], params[i]);
                } catch (Exception ignored) {
                }
            }
            boolean lead = i == leadRole.ordinal();
            float wantAlpha = fadeAlpha * (lead ? 1f : 0.55f);
            if (Math.abs(views[i].getAlpha() - wantAlpha)
                    > 0.01f) {
                views[i].setAlpha(wantAlpha);
            }
            float wantScale = pulseScale * (lead ? 1.3f : 0.88f);
            if (Math.abs(views[i].getScaleX() - wantScale)
                    > 0.005f) {
                views[i].setScaleX(wantScale);
                views[i].setScaleY(wantScale);
            }
            views[i].setLead(lead);
        }
    }

    private static final float[][] SPOTS = {
            {0.18f, 0.22f}, {0.50f, 0.16f}, {0.82f, 0.22f},
            {0.24f, 0.48f}, {0.76f, 0.48f},
            {0.34f, 0.74f}, {0.66f, 0.74f},
    };

    private void ensureAdded() {
        if (showing) return;
        int added = 0;
        int size = sizePx();
        fadeAlpha = 0f;
        for (int i = 0; i < COUNT; i++) {
            if (views[i] == null) {
                views[i] = new ArrowView(context, COLORS[i],
                        i + 1);
            }
            views[i].setAlpha(0f);
            views[i].setScaleX(1f);
            views[i].setScaleY(1f);
            int type = Build.VERSION.SDK_INT
                    >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams
                            .TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            params[i] = new WindowManager.LayoutParams(
                    size, size, type,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams
                                    .FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams
                                    .FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams
                                    .FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            params[i].gravity = Gravity.TOP | Gravity.LEFT;
            xs[i] = screenW() / 2f - size / 2f;
            ys[i] = screenH() * 0.42f - size / 2f;
            lastPx[i] = Math.round(xs[i]);
            lastPy[i] = Math.round(ys[i]);
            params[i].x = lastPx[i];
            params[i].y = lastPy[i];
            motionActive[i] = false;
            try {
                wm.addView(views[i], params[i]);
                added++;
            } catch (Exception ignored) {
            }
        }
        showing = added > 0;
    }

    private void spread() {
        float w = screenW();
        float h = screenH();
        for (int i = 0; i < COUNT; i++) {
            animateTo(i, SPOTS[i][0] * w, SPOTS[i][1] * h,
                    460 + i * 40);
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Gathers all seven cursors in a ring around (x, y). */
    public void gatherAt(final int x, final int y,
                         final Runnable done) {
        handler.post(new Runnable() {
            @Override public void run() {
                targetX = x;
                targetY = y;
                if (gameMode) {
                    if (done != null) done.run();
                    return;
                }
                state = Ui.AgentState.EXECUTING;
                stateSinceNs = System.nanoTime();
                fadingOut = false;
                handler.removeCallbacks(errorHide);
                ensureAdded();
                setOverrideColor(0);
                gatherRing(x, y, 250);
                startFrames();
                handler.postDelayed(new Runnable() {
                    @Override public void run() {
                        pulseOnce();
                        handler.postDelayed(new Runnable() {
                            @Override public void run() {
                                if (done != null) done.run();
                            }
                        }, 130);
                    }
                }, 330);
            }
        });
    }

    private void gatherRing(int x, int y, long baseDuration) {
        int size = sizePx();
        float radius = Ui.dp(context, 52);
        for (int i = 0; i < COUNT; i++) {
            double angle = i * (Math.PI * 2 / COUNT)
                    - Math.PI / 2;
            // The specialist leads: closest to the action point.
            float rHere = i == leadRole.ordinal()
                    ? Ui.dp(context, 24) : radius;
            float tx = clamp(
                    x + (float) Math.cos(angle) * rHere
                            - size / 2f,
                    0, screenW() - size);
            float ty = clamp(
                    y + (float) Math.sin(angle) * rHere
                            - size / 2f,
                    0, screenH() - size);
            animateTo(i, tx, ty, baseDuration + i * 18);
        }
    }

    private void pulseOnce() {
        for (int i = 0; i < COUNT; i++) {
            if (views[i] == null) continue;
            final ArrowView v = views[i];
            v.animate().scaleX(1.35f).scaleY(1.35f)
                    .setDuration(120)
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(150).start();
                        }
                    }).start();
        }
    }

    private void setOverrideColor(int color) {
        for (ArrowView v : views) {
            if (v != null) v.setOverrideColor(color);
        }
    }

    /**
     * Curved flight to (tx, ty): quadratic bezier whose control
     * point bows perpendicular to the path (alternating side per
     * arrow), eased out in the frame loop.
     */
    private void animateTo(int i, float tx, float ty,
                           long durationMs) {
        if (views[i] == null) return;
        startX[i] = xs[i];
        startY[i] = ys[i];
        endX[i] = tx;
        endY[i] = ty;
        float dx = tx - xs[i];
        float dy = ty - ys[i];
        float len = (float) Math.hypot(dx, dy);
        float bow = Math.min(len * 0.22f, Ui.dp(context, 90))
                * (i % 2 == 0 ? 1f : -1f);
        if (len > 1f) {
            ctrlX[i] = (xs[i] + tx) / 2f - dy / len * bow;
            ctrlY[i] = (ys[i] + ty) / 2f + dx / len * bow;
        } else {
            ctrlX[i] = tx;
            ctrlY[i] = ty;
        }
        motionStartNs[i] = System.nanoTime();
        motionDurMs[i] = Math.max(90, durationMs);
        motionActive[i] = true;
        startFrames();
    }

    public void hide() {
        handler.post(new Runnable() {
            @Override public void run() {
                state = Ui.AgentState.READY;
                hideNow();
            }
        });
    }

    /** Synchronous teardown for Service.onDestroy. */
    public void destroy() {
        state = Ui.AgentState.READY;
        hideNow();
    }

    /** Rotation / resize: keep every arrow on the new screen. */
    public void onScreenChanged() {
        handler.post(new Runnable() {
            @Override public void run() {
                targetX = targetX < 0 ? -1
                        : (int) clamp(targetX, 0, screenW());
                targetY = targetY < 0 ? -1
                        : (int) clamp(targetY, 0, screenH());
                if (!showing) return;
                int size = sizePx();
                for (int i = 0; i < COUNT; i++) {
                    xs[i] = clamp(xs[i], 0, screenW() - size);
                    ys[i] = clamp(ys[i], 0, screenH() - size);
                    endX[i] = clamp(endX[i], 0, screenW() - size);
                    endY[i] = clamp(endY[i], 0, screenH() - size);
                }
                if (state == Ui.AgentState.EXECUTING
                        && targetX >= 0) {
                    gatherRing(targetX, targetY, 260);
                }
                startFrames();
            }
        });
    }

    private void hideNow() {
        fadingOut = false;
        handler.removeCallbacks(errorHide);
        stopFrames();
        if (!showing) return;
        for (int i = 0; i < COUNT; i++) {
            motionActive[i] = false;
            if (views[i] != null) {
                views[i].animate().cancel();
                try {
                    wm.removeView(views[i]);
                } catch (Exception ignored) {
                }
                views[i] = null;
                params[i] = null;
            }
        }
        showing = false;
    }

    /** One numbered mouse-arrow cursor (sleek shape, light trail). */
    static class ArrowView extends View {
        private final int color;
        private final int number;
        private int overrideColor = 0;
        private boolean lead = false;
        private float velX = 0f;
        private float velY = 0f;
        private final Paint fill =
                new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke =
                new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badge =
                new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label =
                new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trail =
                new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadow =
                new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();
        private final Paint.FontMetrics fm =
                new Paint.FontMetrics();

        ArrowView(Context c, int color, int number) {
            super(c);
            this.color = color;
            this.number = number;
            fill.setStyle(Paint.Style.FILL);
            stroke.setColor(Color.argb(235, 255, 255, 255));
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(1f, Ui.dp(c, 1)));
            stroke.setStrokeJoin(Paint.Join.ROUND);
            badge.setColor(Color.argb(240, 255, 255, 255));
            badge.setStyle(Paint.Style.FILL);
            label.setTextAlign(Paint.Align.CENTER);
            label.setFakeBoldText(true);
            trail.setStyle(Paint.Style.FILL);
            shadow.setColor(Color.argb(60, 43, 33, 26));
            shadow.setStyle(Paint.Style.FILL);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        void setLead(boolean on) {
            if (lead == on) return;
            lead = on;
            invalidate();
        }

        void setOverrideColor(int c) {
            if (overrideColor == c) return;
            overrideColor = c;
            invalidate();
        }

        void setVelocity(float vx, float vy) {
            // Only redraw when heading/speed bucket changes:
            // the trail is the only velocity-dependent pixels.
            if (Math.abs(vx - velX) < 90f
                    && Math.abs(vy - velY) < 90f) {
                velX = vx;
                velY = vy;
                return;
            }
            velX = vx;
            velY = vy;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h) / 30f;
            int shown = overrideColor != 0 ? overrideColor : color;
            arrow.reset();
            arrow.moveTo(7 * s, 3 * s);
            arrow.lineTo(7 * s, 25 * s);
            arrow.lineTo(13 * s, 19.5f * s);
            arrow.lineTo(17 * s, 30 * s);
            arrow.lineTo(21.5f * s, 28 * s);
            arrow.lineTo(17.5f * s, 17.5f * s);
            arrow.lineTo(26 * s, 17.5f * s);
            arrow.close();
            double len = Math.hypot(velX, velY);
            if (len > 240) {
                float ux = (float) (-velX / len);
                float uy = (float) (-velY / len);
                for (int t = 2; t >= 1; t--) {
                    trail.setColor(shown);
                    trail.setAlpha(t == 2 ? 30 : 62);
                    canvas.save();
                    canvas.translate(ux * t * 3.2f * s,
                            uy * t * 3.2f * s);
                    canvas.drawPath(arrow, trail);
                    canvas.restore();
                }
            }
            canvas.save();
            canvas.translate(1.5f * s, 2f * s);
            canvas.drawPath(arrow, shadow);
            canvas.restore();
            fill.setColor(shown);
            canvas.drawPath(arrow, fill);
            canvas.drawPath(arrow, stroke);
            if (lead) {
                // Glowing halo: this specialist is leading.
                trail.setColor(shown);
                trail.setAlpha(70);
                canvas.drawCircle(15f * s, 15f * s, 15f * s,
                        trail);
                trail.setAlpha(110);
                stroke.setColor(shown);
                canvas.drawCircle(15f * s, 15f * s, 14f * s,
                        stroke);
                stroke.setColor(Color.argb(235, 255, 255, 255));
            }
            float cx = 25.5f * s;
            float cy = 25.5f * s;
            float r = 7.5f * s;
            canvas.drawCircle(cx, cy, r, badge);
            drawRoleIcon(canvas, cx, cy, s, shown);
        }
        /** Tiny role glyph in the badge: palette/code/film/
         *  gamepad/globe/mic/phone — drawn, never an emoji. */
        private void drawRoleIcon(Canvas canvas, float cx,
                                  float cy, float s, int col) {
            label.setColor(col);
            label.setStyle(Paint.Style.STROKE);
            label.setStrokeWidth(1.6f * s);
            label.setStrokeCap(Paint.Cap.ROUND);
            float u = 3.4f * s;
            switch (number) {
                case 1: // draw: palette dots
                    label.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx - u * 0.6f, cy - u * 0.5f,
                            1.5f * s, label);
                    canvas.drawCircle(cx + u * 0.7f, cy - u * 0.4f,
                            1.5f * s, label);
                    canvas.drawCircle(cx, cy + u * 0.7f,
                            1.5f * s, label);
                    break;
                case 2: // code: </> chevrons
                    canvas.drawLine(cx - u, cy - u * 0.7f,
                            cx - u * 0.25f, cy, label);
                    canvas.drawLine(cx - u * 0.25f, cy,
                            cx - u, cy + u * 0.7f, label);
                    canvas.drawLine(cx + u, cy - u * 0.7f,
                            cx + u * 0.25f, cy, label);
                    canvas.drawLine(cx + u * 0.25f, cy,
                            cx + u, cy + u * 0.7f, label);
                    break;
                case 3: // edit: film frame
                    canvas.drawRect(cx - u, cy - u * 0.75f,
                            cx + u, cy + u * 0.75f, label);
                    canvas.drawLine(cx - u * 0.35f, cy - u * 0.75f,
                            cx - u * 0.35f, cy + u * 0.75f, label);
                    canvas.drawLine(cx + u * 0.35f, cy - u * 0.75f,
                            cx + u * 0.35f, cy + u * 0.75f, label);
                    break;
                case 4: // game: d-pad cross
                    canvas.drawLine(cx, cy - u, cx, cy + u, label);
                    canvas.drawLine(cx - u, cy, cx + u, cy, label);
                    break;
                case 5: // web: globe
                    canvas.drawCircle(cx, cy, u, label);
                    canvas.drawLine(cx - u, cy, cx + u, cy, label);
                    canvas.drawLine(cx, cy - u, cx, cy + u, label);
                    break;
                case 6: // voice: mic
                    canvas.drawLine(cx, cy - u, cx, cy + u * 0.3f,
                            label);
                    canvas.drawLine(cx, cy + u * 0.3f, cx,
                            cy + u, label);
                    canvas.drawLine(cx - u * 0.7f, cy + u,
                            cx + u * 0.7f, cy + u, label);
                    break;
                default: // phone: handset-ish arc + dot
                    canvas.drawArc(cx - u, cy - u, cx + u, cy + u,
                            200f, 140f, false, label);
                    label.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx, cy + u * 0.55f,
                            1.4f * s, label);
                    break;
            }
            label.setStyle(Paint.Style.FILL);
        }
    }
}

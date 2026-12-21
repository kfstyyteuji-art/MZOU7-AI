package com.teuji.mzou7agent;

import android.content.Context;
import android.content.res.ColorStateList;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Shared styling helpers (programmatic UI, no XML layouts, no libraries).
 *
 * v14: clean AI-platform identity — silver / white / black /
 * brown only — plus the single shared
 * {@link AgentState} vocabulary used by the main screen header, the
 * floating bubble ring/label, the floating panel and the seven cursors,
 * so every surface always shows the same real engine state.
 */
final class Ui {
    // Hex literals (not Color.parseColor) so this class initialises on
    // a desktop JVM too: inferState/geometry stay unit-testable.
    // v16: palette is mutable for the white/black screen theme;
    // applyTheme() is called before any view is built.
    static boolean dark = false;
    // v23 identity: true white / true black, caramel, silver.
    static int BG = 0xFFFFFFFF;
    static int CARD = 0xFFFFFFFF;
    static int CARD2 = 0xFFF6F0E7;
    static int GLASS = 0xF5FFFFFF;
    static int TEXT = 0xFF1D1712;
    static int MUTED = 0xFF8B7D6E;
    static int ACCENT = 0xFFA96A38;
    static int ACCENT2 = 0xFF6B3F22;
    static int CYAN = 0xFF9AA3B2;
    static int TEAL = 0xFFC68B59;
    static int PINK = 0xFFC68B59;
    static int GREEN = 0xFFA96A38;
    static int RED = 0xFF6B3F22;
    static int AMBER = 0xFFB57E42;
    static int STROKE = 0xFFE4D3BC;
    static int STROKE_SOFT = 0xFFF0E4D2;
    static final int CARAMEL = 0xFFC68B59;
    static final int CARAMEL_DEEP = 0xFF8A5527;
    static final int SILVER = 0xFFD8DCE3;

    /** White screen (light) / black screen (dark), silver-brown. */
    static void applyTheme(boolean darkTheme) {
        dark = darkTheme;
        if (dark) {
            BG = 0xFF000000;
            CARD = 0xFF14100D;
            CARD2 = 0xFF211912;
            GLASS = 0xF514100D;
            TEXT = 0xFFF7EFE3;
            MUTED = 0xFFB7A693;
            ACCENT = 0xFFD29A63;
            ACCENT2 = 0xFFEBC49B;
            CYAN = 0xFFD8DCE3;
            TEAL = 0xFFD29A63;
            PINK = 0xFFD29A63;
            GREEN = 0xFFD29A63;
            RED = 0xFFEBC49B;
            AMBER = 0xFFE0A968;
            STROKE = 0xFF453527;
            STROKE_SOFT = 0xFF2E241B;
        } else {
            BG = 0xFFFFFFFF;
            CARD = 0xFFFFFFFF;
            CARD2 = 0xFFF6F0E7;
            GLASS = 0xF5FFFFFF;
            TEXT = 0xFF1D1712;
            MUTED = 0xFF8B7D6E;
            ACCENT = 0xFFA96A38;
            ACCENT2 = 0xFF6B3F22;
            CYAN = 0xFF9AA3B2;
            TEAL = 0xFFC68B59;
            PINK = 0xFFC68B59;
            GREEN = 0xFFA96A38;
            RED = 0xFF6B3F22;
            AMBER = 0xFFB57E42;
            STROKE = 0xFFE4D3BC;
            STROKE_SOFT = 0xFFF0E4D2;
        }
    }

    private Ui() {}

    // ------------------------------------------------------------------
    // Shared agent state (v7)
    // ------------------------------------------------------------------

    /**
     * The one state vocabulary for the whole app. The coordinator's new
     * engine should drive it through
     * {@code FloatingService.setEngineState(state, detail)} (and, for the
     * cursors' gather point, {@code FloatingService.setEngineTarget(x,y)}
     * or {@code CursorOverlay.setTarget(x,y)}). Until then
     * FloatingService infers it from the current engine/executor status
     * and log lines via {@link #inferState(String, boolean)}.
     */
    enum AgentState {
        READY("جاهز", GREEN),
        THINKING("يفكر", ACCENT),
        SEARCHING("يبحث", CYAN),
        PLANNING("يخطط", 0xFF8E95A5),
        EXECUTING("ينفذ", 0xFF7A4A2B),
        CODING("يبرمج", 0xFF4E2E1B),
        DESIGNING("يصمم", ACCENT2),
        TESTING("يختبر", 0xFFB07A4F),
        WAITING_APPROVAL("ينتظر موافقتك", AMBER),
        ERROR("خطأ", RED);

        final String label;
        final int color;

        AgentState(String label, int color) {
            this.label = label;
            this.color = color;
        }

        boolean isBusy() {
            return this != READY && this != ERROR;
        }
    }

    /**
     * Best-effort state from a real status/log line of the current
     * engine. Explicit coordinator calls always win over this inference
     * (FloatingService only infers when no explicit state was just set).
     */
    /** Returns null when the line carries no state signal. */
    static AgentState inferState(String message, boolean running) {
        if (message == null) return null;
        String m = message;
        if (containsAny(m, "ضغطت إيقاف", "أوقفت المهمة", "تم إيقاف",
                "وقفت المحادثة", "أُلغي")) {
            return AgentState.READY;
        }
        if (containsAny(m, "تأكيد", "موافقة", "موافقتك", "نفّذ؟",
                "سؤال من الوكيل", "بانتظار", "ينتظر", "كمّلت",
                "تسجيل دخولك", "سجّل دخول", "كابتشا", "تدخّلك")) {
            return AgentState.WAITING_APPROVAL;
        }
        if (isErrorLine(m)) {
            return AgentState.ERROR;
        }
        if (containsAny(m, "يختبر", "اختبار", "فحص", "تحقق", "بيتحقق")) {
            return AgentState.TESTING;
        }
        if (containsAny(m, "يبرمج", "كود", "برمجة", "🎨")) {
            // External creation work is coding/designing; design wins.
            if (containsAny(m, "يصمم", "تصميم", "شخصية", "3D", "مجسم")) {
                return AgentState.DESIGNING;
            }
            return AgentState.CODING;
        }
        if (containsAny(m, "يصمم", "تصميم", "شخصية", "مجسم")) {
            return AgentState.DESIGNING;
        }
        if (containsAny(m, "يخطط", "خطة", "خطط", "🧠", "نموذج")) {
            return AgentState.PLANNING;
        }
        if (containsAny(m, "يبحث", "بحث", "دوّر", "بدوّر", "🔎", "عناصر الشاشة",
                "بيشوف الشاشة", "لقطة")) {
            return AgentState.SEARCHING;
        }
        if (containsAny(m, "استلمت", "يفكر", "بيفكر", "🎤", "بسمعك")) {
            return AgentState.THINKING;
        }
        if (containsAny(m, "ينفذ", "بنفّذ", "ضغط", "فتحت", "كتبت", "مررت",
                "🚀", "⚡", "خطوة")) {
            return AgentState.EXECUTING;
        }
        if (containsAny(m, "خلصت", "تمّت", "أنجزت", "جاهز", "✅")) {
            return running ? AgentState.EXECUTING : AgentState.READY;
        }
        // Generic log line: keep the current real state instead of
        // flapping EXECUTING -> THINKING on every neutral message.
        return null;
    }

    private static boolean containsAny(String s, String... needles) {
        for (String n : needles) if (s.contains(n)) return true;
        return false;
    }

    /** Error lines must stay visible in chat/log, never Toast-only. */
    static boolean isErrorLine(String m) {
        return m != null && containsAny(m, "⚠️", "⛔", "خطأ", "فشل",
                "ما قدرت", "وقفت المهمة", "غير مفهومة", "ما لقيت");
    }

    /** Explicit waiting banner for panel/header (approval or login). */
    static String waitingText(String detail) {
        String d = detail == null ? "" : detail.trim();
        if (d.contains("تسجيل") || d.contains("دخول")
                || d.contains("كابتشا")) {
            return "⏳ ينتظر تسجيل دخولك/تدخّلك"
                    + (d.isEmpty() ? "" : ": " + d);
        }
        return "⏳ ينتظر موافقتك — ما بينفّذ شي قبل ما توافق"
                + (d.isEmpty() ? "" : ": " + d);
    }

    // ------------------------------------------------------------------
    // Pure overlay geometry (unit-tested; RTL-proof absolute pixels)
    // ------------------------------------------------------------------

    static int clampInt(int v, int lo, int hi) {
        if (hi < lo) return lo;
        return Math.max(lo, Math.min(v, hi));
    }

    /** Panel width: ~78% of screen, never above cap, never tiny. */
    static int panelWidthPx(int screenW, int pct, int capPx) {
        int p = clampInt(pct, 60, 78);
        int byPct = (int) (screenW * p / 100f);
        return Math.max(1, Math.min(byPct, capPx));
    }

    /** Bubble x may tuck peekPx off either edge, no further. */
    static int clampBubbleX(int x, int screenW, int bubbleW, int peekPx) {
        return clampInt(x, -peekPx, screenW - bubbleW + peekPx);
    }

    static int clampBubbleY(int y, int screenH, int bubbleH, int marginPx) {
        return clampInt(y, marginPx, screenH - bubbleH - marginPx);
    }

    /** Edge the bubble snaps to, from its centre (absolute LEFT x). */
    static int snapBubbleX(int x, int screenW, int bubbleW, int peekPx) {
        return x + bubbleW / 2 < screenW / 2
                ? -peekPx : screenW - bubbleW + peekPx;
    }

    // ------------------------------------------------------------------
    // Drawables
    // ------------------------------------------------------------------

    static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable rounded(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, Math.round(radiusDp)));
        return d;
    }

    static GradientDrawable roundedStroke(int color, int strokeColor, int strokeDp,
                                          float radiusDp, Context c) {
        GradientDrawable d = rounded(color, radiusDp, c);
        d.setStroke(dp(c, strokeDp), strokeColor);
        return d;
    }

    /** Signature silver -> brown -> black gradient, rounded. */
    static GradientDrawable gradient(float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFD9A876, ACCENT, ACCENT2});
        d.setCornerRadius(dp(c, Math.round(radiusDp)));
        return d;
    }

    static GradientDrawable gradientColors(int[] colors, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(dp(c, Math.round(radiusDp)));
        return d;
    }

    /** Clean warm-white backdrop with a silver wash. */
    static GradientDrawable appBackground() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xFF000000, 0xFF050403, 0xFF14100D}
                        : new int[]{0xFFFFFFFF, 0xFFFCF8F1,
                                0xFFF6EFE3});
    }

    /** Dark glass card with a soft light stroke. */
    static GradientDrawable glassCard(float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xFF211912, CARD, 0xFF0A0806}
                        : new int[]{0xFFFFFFFF, CARD, 0xFFFAF3E8});
        d.setCornerRadius(dp(c, Math.round(radiusDp)));
        d.setStroke(Math.max(1, dp(c, 1)), STROKE_SOFT);
        return d;
    }

    /** Lighter, more translucent glass (chat bubbles, floating panel). */
    static GradientDrawable glassSoft(float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{CARD, CARD2});
        d.setCornerRadius(dp(c, Math.round(radiusDp)));
        d.setStroke(Math.max(1, dp(c, 1)), STROKE_SOFT);
        return d;
    }

    /** Gradient orb background with a state-coloured ring. */
    static GradientDrawable orb(int ringColor, Context c) {
        GradientDrawable d = gradient(999, c);
        d.setStroke(dp(c, 2), ringColor);
        return d;
    }


    // ------------------------------------------------------------------
    // v11 identity: cosmic backdrop, central orb, new bubbles
    // ------------------------------------------------------------------

    /** Asymmetric chat bubble (user: violet->pink, agent: glass). */
    static GradientDrawable chatBubble(boolean user, Context c) {
        GradientDrawable d = user
                ? new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        dark ? new int[]{0xFF2B2B2B, 0xFF232323}
                                : new int[]{0xFFF3E7D7, 0xFFF6EDE0})
                : new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                        new int[]{CARD, CARD2});
        float big = dp(c, 26);
        float small = dp(c, 8);
        // RTL: user bubble tail at bottom-start, agent at bottom-end.
        d.setCornerRadii(user
                ? new float[]{big, big, big, big, big, big, small, small}
                : new float[]{big, big, big, big, small, small, big, big});
        d.setStroke(Math.max(1, dp(c, 1)),
                user ? Color.argb(160, 201, 205, 214) : STROKE);
        return d;
    }

    /** Circular glowing action button background (mic/send/gear). */
    static GradientDrawable circleGlow(boolean primary, Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                primary ? new int[]{0xFFE3B57F, 0xFFB57E42, 0xFF8A5527}
                        : new int[]{CARD, CARD2});
        d.setShape(GradientDrawable.OVAL);
        d.setStroke(dp(c, 1), primary
                ? Color.argb(220, 255, 240, 220)
                : STROKE);
        return d;
    }

    /** Floating panel: clean white/silver, brown rim. */
    static GradientDrawable panelGlass(Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{CARD, BG, CARD2});
        d.setCornerRadius(dp(c, 30));
        d.setStroke(dp(c, 1), STROKE);
        return d;
    }

    /** Work banner background (warm silver/brown). */
    static GradientDrawable pendingGlass(Context c) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xFF2A211A, 0xFF211D19}
                        : new int[]{0xFFF6EFE6, 0xFFEEE5D8});
        d.setCornerRadius(dp(c, 18));
        d.setStroke(dp(c, 1), Color.argb(255, 176, 122, 79));
        return d;
    }

    /**
     * Clean AI-platform backdrop: warm white, faint silver grid,
     * soft silver/brown glows and thin rings. Cheap on the A05.
     */
    static class CosmicView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CosmicView(Context c) {
            super(c);
            setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(0, 0, w, h,
                    dark ? new int[]{0xFF000000, 0xFF070605,
                                    0xFF171310}
                            : new int[]{0xFFFFFDF8, 0xFFFAF3E8,
                                    0xFFF3E7D5},
                    null, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            // Warm ivory glows (silver + caramel), v19 reference.
            glow(canvas, w * 0.85f, h * 0.08f, w * 0.60f,
                    Color.argb(dark ? 70 : 60, 216, 220, 227));
            glow(canvas, w * 0.05f, h * 0.30f, w * 0.50f,
                    Color.argb(dark ? 55 : 42, 198, 139, 89));
            glow(canvas, w * 0.95f, h * 0.82f, w * 0.48f,
                    Color.argb(dark ? 60 : 46, 169, 106, 56));
            glow(canvas, w * 0.50f, h * 0.16f, w * 0.42f,
                    Color.argb(dark ? 46 : 34, 227, 181, 127));
            // Flowing silk ribbons sweeping the corners.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            for (int i = 0; i < 5; i++) {
                float off = i * dp(getContext(), 16);
                paint.setStrokeWidth(dp(getContext(), 10 - i));
                paint.setColor(Color.argb(
                        dark ? 26 : 34,
                        i % 2 == 0 ? 216 : 198,
                        i % 2 == 0 ? 220 : 139,
                        i % 2 == 0 ? 227 : 89));
                Path silk = new Path();
                silk.moveTo(-w * 0.15f, h * 0.62f + off);
                silk.cubicTo(w * 0.30f, h * 0.48f + off,
                        w * 0.62f, h * 0.86f + off,
                        w * 1.15f, h * 0.55f + off);
                canvas.drawPath(silk, paint);
                Path silkTop = new Path();
                silkTop.moveTo(w * 0.45f, -h * 0.05f + off);
                silkTop.cubicTo(w * 0.80f, h * 0.10f + off,
                        w * 0.95f, h * 0.28f + off,
                        w * 1.18f, h * 0.42f + off);
                canvas.drawPath(silkTop, paint);
            }
            // Tiny sparkles.
            paint.setStyle(Paint.Style.FILL);
            float[][] sparks = {{0.78f, 0.14f}, {0.16f, 0.24f},
                    {0.88f, 0.46f}, {0.10f, 0.72f}, {0.70f, 0.90f}};
            for (float[] s : sparks) {
                float x = w * s[0];
                float y = h * s[1];
                float r = dp(getContext(), 5);
                paint.setColor(Color.argb(dark ? 150 : 110,
                        227, 181, 127));
                Path star = new Path();
                star.moveTo(x, y - r);
                star.quadTo(x, y, x + r, y);
                star.quadTo(x, y, x, y + r);
                star.quadTo(x, y, x - r, y);
                star.quadTo(x, y, x, y - r);
                canvas.drawPath(star, paint);
            }
        }

        private void glow(Canvas canvas, float cx, float cy, float r,
                          int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, r,
                    color, Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
        }
    }

    /**
     * Central AI orb: glowing gradient core, state ring, and the
     * seven mini arrows orbiting it. Pulse speed follows the real
     * engine state; idle is a slow breath.
     */
    static class OrbView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private AgentState state = AgentState.READY;
        private float pulse = 0f;
        private float spin = 0f;
        private ValueAnimator anim;

        OrbView(Context c) {
            super(c);
            setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            startAnim(2600);
        }

        void setState(AgentState newState) {
            if (newState == null || newState == state) return;
            state = newState;
            startAnim(state == AgentState.READY ? 2600
                    : state == AgentState.WAITING_APPROVAL ? 700
                    : state == AgentState.ERROR ? 450 : 1100);
            invalidate();
        }

        private void startAnim(long duration) {
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(duration);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setRepeatMode(ValueAnimator.REVERSE);
            anim.addUpdateListener(
                    new ValueAnimator.AnimatorUpdateListener() {
                        @Override public void onAnimationUpdate(
                                ValueAnimator a) {
                            pulse = (Float) a.getAnimatedValue();
                            spin = (spin + 0.6f) % 360f;
                            invalidate();
                        }
                    });
            anim.start();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            anim = null;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float orbit = Math.min(w, h) / 2f - dp(getContext(), 10);
            float core = orbit * 0.58f
                    + pulse * dp(getContext(), 3);
            // Halo.
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, orbit * 1.15f,
                    Color.argb(110, Color.red(state.color),
                            Color.green(state.color),
                            Color.blue(state.color)),
                    Color.TRANSPARENT, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, orbit * 1.15f, paint);
            paint.setShader(null);
            // Orbit ring.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 1));
            paint.setColor(Color.argb(110, 176, 122, 79));
            canvas.drawCircle(cx, cy, orbit, paint);
            paint.setColor(Color.argb(70, 142, 149, 165));
            canvas.drawCircle(cx, cy, orbit * 0.82f, paint);
            // Seven mini arrows on the orbit.
            int[] colors = {0xFF171512, 0xFF7A4A2B, 0xFFC9CDD6,
                    0xFFB07A4F, 0xFF8E95A5, 0xFF4E2E1B, 0xFFFFFFFF};
            for (int i = 0; i < 7; i++) {
                double ang = Math.toRadians(spin + i * 360.0 / 7);
                float x = cx + (float) Math.cos(ang) * orbit;
                float y = cy + (float) Math.sin(ang) * orbit;
                drawMiniArrow(canvas, x, y, dp(getContext(), 7),
                        colors[i]);
            }
            // Core.
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(cx - core, cy - core,
                    cx + core, cy + core,
                    new int[]{0xFFC9CDD6, 0xFF7A4A2B, 0xFF171512},
                    null, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, core, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(getContext(), 2));
            paint.setColor(state.color);
            canvas.drawCircle(cx, cy, core, paint);
            // Gloss + 7.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(70, 255, 255, 255));
            canvas.drawCircle(cx - core * 0.35f, cy - core * 0.42f,
                    core * 0.34f, paint);
            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            paint.setTextSize(core * 1.05f);
            Paint.FontMetrics fm = paint.getFontMetrics();
            canvas.drawText("7", cx,
                    cy - (fm.ascent + fm.descent) / 2f, paint);
            // Voice-wave ticks while busy.
            if (state.isBusy()) {
                paint.setStrokeWidth(dp(getContext(), 2));
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.argb(200, 122, 74, 43));
                for (int i = -2; i <= 2; i++) {
                    float x = cx + i * dp(getContext(), 9);
                    float len = dp(getContext(), 5)
                            + pulse * dp(getContext(), 7)
                            * (1f - Math.abs(i) * 0.18f);
                    canvas.drawLine(x, cy + core + dp(getContext(), 8)
                                    - len / 2f,
                            x, cy + core + dp(getContext(), 8) + len / 2f,
                            paint);
                }
            }
        }

        private void drawMiniArrow(Canvas canvas, float x, float y,
                                   float s, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            Path arrow = new Path();
            arrow.moveTo(x, y - s);
            arrow.lineTo(x + s * 0.75f, y + s * 0.8f);
            arrow.lineTo(x, y + s * 0.35f);
            arrow.lineTo(x - s * 0.75f, y + s * 0.8f);
            arrow.close();
            canvas.drawPath(arrow, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(Color.argb(220, 255, 255, 255));
            canvas.drawPath(arrow, paint);
        }
    }

    // ------------------------------------------------------------------
    // Widgets
    // ------------------------------------------------------------------

    /** v30: no emoji in any interface label, ever. */
    static String noEmoji(String s) {
        if (s == null) return "";
        return ChatText.stripEmoji(s);
    }

    static TextView text(Context c, String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(noEmoji(s));
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        t.setGravity(Gravity.START);
        if (bold) t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setLineSpacing(dp(c, 3), 1.18f);
        return t;
    }

    static Button button(Context c, String label, int bg, int fg) {
        Button b = new Button(c);
        b.setText(noEmoji(label));
        b.setTextSize(15);
        b.setTextColor(fg);
        b.setAllCaps(false);
        b.setTypeface(b.getTypeface(), Typeface.BOLD);
        GradientDrawable shape = bg == ACCENT
                ? gradient(18, c)
                : roundedStroke(bg, STROKE_SOFT, 1, 18, c);
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(70, 255, 255, 255)),
                shape, null));
        b.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 52));
        b.setLetterSpacing(0.01f);
        b.setElevation(dp(c, 2));
        return b;
    }

    /** Round drawn-icon button (speaker/gear/mic/send/attach). */
    static ImageButton iconButton(Context c, String kind,
                                  boolean primary, String desc) {
        ImageButton b = new ImageButton(c);
        b.setImageDrawable(drawnIcon(c, kind,
                primary ? Color.WHITE : ACCENT));
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(
                        Color.argb(70, 255, 255, 255)),
                circleGlow(primary, c), null));
        b.setContentDescription(desc);
        b.setPadding(dp(c, 13), dp(c, 13), dp(c, 13), dp(c, 13));
        b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        b.setElevation(dp(c, primary ? 8 : 4));
        return b;
    }

    /** Settings icon tile: drawn icon in a soft rounded square. */
    static android.widget.ImageView iconTile(Context c, String kind,
                                             int tint) {
        android.widget.ImageView v =
                new android.widget.ImageView(c);
        v.setImageDrawable(drawnIcon(c, kind, Color.WHITE));
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{tint, ACCENT2});
        bg.setCornerRadius(dp(c, 15));
        v.setBackground(bg);
        v.setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11));
        v.setElevation(dp(c, 3));
        return v;
    }

    /** Animated voice waveform strip (silver/caramel bars). */
    static class WaveView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float phase = 0f;
        private boolean active = false;
        private ValueAnimator anim;

        WaveView(Context c) {
            super(c);
            setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        }

        void setActive(boolean on) {
            active = on;
            if (on && anim == null) {
                anim = ValueAnimator.ofFloat(0f, 6.283f);
                anim.setDuration(900);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.addUpdateListener(
                        new ValueAnimator.AnimatorUpdateListener() {
                            @Override public void onAnimationUpdate(
                                    ValueAnimator a) {
                                phase = (Float) a.getAnimatedValue();
                                invalidate();
                            }
                        });
                anim.start();
            } else if (!on && anim != null) {
                anim.cancel();
                anim = null;
                invalidate();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            anim = null;
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            int bars = 41;
            float step = w / bars;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Math.max(2f, step * 0.34f));
            for (int i = 0; i < bars; i++) {
                float t = i / (float) (bars - 1);
                float env = (float) Math.sin(t * Math.PI);
                double wave = active
                        ? 0.35 + 0.65 * Math.abs(Math.sin(
                                phase + i * 0.55))
                        : 0.22;
                float len = (float) (h * 0.12f
                        + h * 0.80f * env * wave);
                float x = step * (i + 0.5f);
                paint.setColor(i % 3 == 0
                        ? Color.argb(230, 216, 220, 227)
                        : Color.argb(235, 227, 181, 127));
                canvas.drawLine(x, h / 2f - len / 2f,
                        x, h / 2f + len / 2f, paint);
            }
        }
    }

    /**
     * v16 drawn permission icon (no emoji): overlay layers,
     * accessibility person, microphone, bell, battery, gear,
     * shield, check. Rendered to a bitmap drawable at 24dp.
     */
    static android.graphics.drawable.Drawable drawnIcon(
            Context c, String kind, int color) {
        int px = dp(c, 24);
        android.graphics.Bitmap bmp = android.graphics.Bitmap
                .createBitmap(px, px,
                        android.graphics.Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float u = px / 24f;
        p.setStrokeWidth(1.9f * u);
        if ("overlay".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(new RectF(3*u, 7*u, 17*u, 20*u),
                    2*u, 2*u, p);
            canvas.drawRoundRect(new RectF(7*u, 3*u, 21*u, 16*u),
                    2*u, 2*u, p);
        } else if ("accessibility".equals(kind)) {
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(12*u, 4.6f*u, 2.1f*u, p);
            p.setStyle(Paint.Style.STROKE);
            canvas.drawLine(4.5f*u, 9*u, 19.5f*u, 9*u, p);
            canvas.drawLine(12*u, 9*u, 12*u, 14*u, p);
            canvas.drawLine(12*u, 14*u, 8.5f*u, 20.5f*u, p);
            canvas.drawLine(12*u, 14*u, 15.5f*u, 20.5f*u, p);
        } else if ("mic".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(new RectF(9*u, 2.5f*u, 15*u, 13*u),
                    3*u, 3*u, p);
            canvas.drawArc(new RectF(5.5f*u, 8*u, 18.5f*u, 18*u),
                    0, 180, false, p);
            canvas.drawLine(12*u, 18*u, 12*u, 21.5f*u, p);
        } else if ("bell".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            Path bell = new Path();
            bell.moveTo(6*u, 17*u);
            bell.cubicTo(6*u, 10*u, 8*u, 5*u, 12*u, 5*u);
            bell.cubicTo(16*u, 5*u, 18*u, 10*u, 18*u, 17*u);
            bell.close();
            canvas.drawPath(bell, p);
            canvas.drawLine(4.5f*u, 17*u, 19.5f*u, 17*u, p);
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(12*u, 20*u, 1.6f*u, p);
        } else if ("battery".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(new RectF(2.5f*u, 8*u, 19*u, 16*u),
                    2*u, 2*u, p);
            canvas.drawLine(21.5f*u, 10.5f*u, 21.5f*u, 13.5f*u, p);
            p.setStyle(Paint.Style.FILL);
            Path bolt = new Path();
            bolt.moveTo(11.5f*u, 9.5f*u);
            bolt.lineTo(8.5f*u, 13*u);
            bolt.lineTo(10.8f*u, 13*u);
            bolt.lineTo(9.8f*u, 15.5f*u);
            bolt.lineTo(13.5f*u, 11.5f*u);
            bolt.lineTo(11.2f*u, 11.5f*u);
            bolt.close();
            canvas.drawPath(bolt, p);
        } else if ("shield".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            Path sh = new Path();
            sh.moveTo(12*u, 2.5f*u);
            sh.lineTo(19*u, 5*u);
            sh.cubicTo(19*u, 12*u, 16.5f*u, 18*u, 12*u, 21.5f*u);
            sh.cubicTo(7.5f*u, 18*u, 5*u, 12*u, 5*u, 5*u);
            sh.close();
            canvas.drawPath(sh, p);
            canvas.drawLine(8.8f*u, 12*u, 11.2f*u, 14.4f*u, p);
            canvas.drawLine(11.2f*u, 14.4f*u, 15.4f*u, 9.6f*u, p);
        } else if ("check".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(12*u, 12*u, 9*u, p);
            canvas.drawLine(8*u, 12.5f*u, 10.8f*u, 15.3f*u, p);
            canvas.drawLine(10.8f*u, 15.3f*u, 16.2f*u, 9*u, p);
        } else if ("keyboard".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(2.5f*u, 6*u, 21.5f*u, 18*u,
                    2.5f*u, 2.5f*u, p);
            p.setStyle(Paint.Style.FILL);
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 5; col++) {
                    canvas.drawCircle((6 + col * 3) * u,
                            (10 + row * 3.4f) * u, 0.9f*u, p);
                }
            }
            canvas.drawLine(8*u, 16.2f*u, 16*u, 16.2f*u, p);
        } else if ("account".equals(kind)) {
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(12*u, 8*u, 3.6f*u, p);
            canvas.drawArc(new RectF(4.5f*u, 13*u, 19.5f*u, 23*u),
                    180, 180, true, p);
        } else if ("wave".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            float[] hs = {5, 9, 13, 9, 5};
            for (int i = 0; i < 5; i++) {
                float x = (5.5f + i * 3.25f) * u;
                canvas.drawLine(x, (12 - hs[i] / 2f) * u,
                        x, (12 + hs[i] / 2f) * u, p);
            }
        } else if ("globe".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(12*u, 12*u, 9*u, p);
            canvas.drawLine(3*u, 12*u, 21*u, 12*u, p);
            canvas.drawOval(new RectF(8*u, 3*u, 16*u, 21*u), p);
        } else if ("pen".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawLine(5*u, 19*u, 6.2f*u, 14.5f*u, p);
            canvas.drawLine(6.2f*u, 14.5f*u, 16.5f*u, 4.2f*u, p);
            canvas.drawLine(16.5f*u, 4.2f*u, 19.8f*u, 7.5f*u, p);
            canvas.drawLine(19.8f*u, 7.5f*u, 9.5f*u, 17.8f*u, p);
            canvas.drawLine(9.5f*u, 17.8f*u, 5*u, 19*u, p);
        } else if ("brain".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawArc(new RectF(3.5f*u, 5*u, 12*u, 13*u),
                    90, 270, false, p);
            canvas.drawArc(new RectF(12*u, 5*u, 20.5f*u, 13*u),
                    270, 270, false, p);
            canvas.drawArc(new RectF(3.5f*u, 11*u, 12*u, 19.5f*u),
                    90, 270, false, p);
            canvas.drawArc(new RectF(12*u, 11*u, 20.5f*u, 19.5f*u),
                    270, 270, false, p);
            canvas.drawLine(12*u, 5*u, 12*u, 19.5f*u, p);
        } else if ("bubble".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(12*u, 11*u, 7.5f*u, p);
            canvas.drawLine(8*u, 17.5f*u, 6*u, 21.5f*u, p);
            canvas.drawLine(6*u, 21.5f*u, 11*u, 18.2f*u, p);
        } else if ("gesture".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(12*u, 12*u, 3*u, p);
            canvas.drawArc(new RectF(6.5f*u, 6.5f*u, 17.5f*u, 17.5f*u),
                    -60, 240, false, p);
            canvas.drawArc(new RectF(3*u, 3*u, 21*u, 21*u),
                    -60, 240, false, p);
        } else if ("rocket".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            Path rk = new Path();
            rk.moveTo(12*u, 2.5f*u);
            rk.cubicTo(16*u, 6*u, 17*u, 11*u, 15.5f*u, 16*u);
            rk.lineTo(8.5f*u, 16*u);
            rk.cubicTo(7*u, 11*u, 8*u, 6*u, 12*u, 2.5f*u);
            canvas.drawPath(rk, p);
            canvas.drawCircle(12*u, 9.5f*u, 2.2f*u, p);
            canvas.drawLine(8.5f*u, 16*u, 5.5f*u, 20*u, p);
            canvas.drawLine(15.5f*u, 16*u, 18.5f*u, 20*u, p);
            canvas.drawLine(12*u, 18*u, 12*u, 21.5f*u, p);
        } else if ("memory".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(new RectF(6*u, 6*u, 18*u, 18*u),
                    2*u, 2*u, p);
            canvas.drawRoundRect(new RectF(9.5f*u, 9.5f*u,
                    14.5f*u, 14.5f*u), 1*u, 1*u, p);
            for (int i = 0; i < 3; i++) {
                float v = (8.5f + i * 3.5f) * u;
                canvas.drawLine(v, 6*u, v, 3*u, p);
                canvas.drawLine(v, 18*u, v, 21*u, p);
                canvas.drawLine(6*u, v, 3*u, v, p);
                canvas.drawLine(18*u, v, 21*u, v, p);
            }
        } else if ("lock".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(new RectF(5*u, 10.5f*u, 19*u, 20.5f*u),
                    2*u, 2*u, p);
            canvas.drawArc(new RectF(8*u, 3.5f*u, 16*u, 13*u),
                    180, 180, false, p);
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(12*u, 15.5f*u, 1.8f*u, p);
        } else if ("info".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(12*u, 12*u, 9*u, p);
            canvas.drawLine(12*u, 11*u, 12*u, 16.5f*u, p);
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(12*u, 7.8f*u, 1.4f*u, p);
        } else if ("sun".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(12*u, 12*u, 4.2f*u, p);
            for (int i = 0; i < 8; i++) {
                double a = Math.toRadians(i * 45);
                canvas.drawLine(
                        (float) (12*u + Math.cos(a) * 6.8f*u),
                        (float) (12*u + Math.sin(a) * 6.8f*u),
                        (float) (12*u + Math.cos(a) * 9.4f*u),
                        (float) (12*u + Math.sin(a) * 9.4f*u), p);
            }
        } else if ("moon".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            Path mn = new Path();
            mn.arcTo(new RectF(4*u, 3*u, 20*u, 21*u), 60, 240);
            mn.arcTo(new RectF(9*u, 3*u, 23*u, 21*u), 300, -240);
            mn.close();
            canvas.drawPath(mn, p);
        } else if ("sparkle".equals(kind)) {
            p.setStyle(Paint.Style.FILL);
            Path sp = new Path();
            sp.moveTo(12*u, 2.5f*u);
            sp.quadTo(13.5f*u, 10.5f*u, 21.5f*u, 12*u);
            sp.quadTo(13.5f*u, 13.5f*u, 12*u, 21.5f*u);
            sp.quadTo(10.5f*u, 13.5f*u, 2.5f*u, 12*u);
            sp.quadTo(10.5f*u, 10.5f*u, 12*u, 2.5f*u);
            canvas.drawPath(sp, p);
        } else if ("plus".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawLine(12*u, 5*u, 12*u, 19*u, p);
            canvas.drawLine(5*u, 12*u, 19*u, 12*u, p);
        } else if ("send".equals(kind)) {
            p.setStyle(Paint.Style.FILL);
            Path plane = new Path();
            plane.moveTo(21*u, 3*u);
            plane.lineTo(3.5f*u, 10.5f*u);
            plane.lineTo(10*u, 13.5f*u);
            plane.lineTo(12.5f*u, 20.5f*u);
            plane.lineTo(15.5f*u, 14.5f*u);
            plane.lineTo(21*u, 3*u);
            plane.close();
            canvas.drawPath(plane, p);
        } else if ("stop".equals(kind)) {
            p.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(new RectF(6*u, 6*u, 18*u, 18*u),
                    2.5f*u, 2.5f*u, p);
        } else if ("speaker".equals(kind)) {
            p.setStyle(Paint.Style.FILL);
            Path spk = new Path();
            spk.moveTo(4*u, 9.5f*u);
            spk.lineTo(8*u, 9.5f*u);
            spk.lineTo(14*u, 4.5f*u);
            spk.lineTo(14*u, 19.5f*u);
            spk.lineTo(8*u, 14.5f*u);
            spk.lineTo(4*u, 14.5f*u);
            spk.close();
            canvas.drawPath(spk, p);
            p.setStyle(Paint.Style.STROKE);
            canvas.drawArc(new RectF(13*u, 7*u, 21*u, 17*u),
                    -55, 110, false, p);
        } else if ("copy".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawRoundRect(new RectF(8*u, 8*u, 20*u, 20*u),
                    2*u, 2*u, p);
            canvas.drawRoundRect(new RectF(4*u, 4*u, 16*u, 16*u),
                    2*u, 2*u, p);
        } else if ("like".equals(kind)
                || "dislike".equals(kind)) {
            canvas.save();
            if ("dislike".equals(kind)) {
                canvas.scale(1f, -1f, 12*u, 12*u);
            }
            p.setStyle(Paint.Style.STROKE);
            Path thumb = new Path();
            thumb.moveTo(7*u, 21*u);
            thumb.lineTo(7*u, 11*u);
            thumb.lineTo(11.5f*u, 11*u);
            thumb.lineTo(13.2f*u, 3.8f*u);
            thumb.cubicTo(15.8f*u, 3.8f*u, 16.6f*u, 6*u,
                    15.6f*u, 9.6f*u);
            thumb.lineTo(20.2f*u, 9.6f*u);
            thumb.cubicTo(21.4f*u, 9.6f*u, 22*u, 10.8f*u,
                    21.6f*u, 12.2f*u);
            thumb.lineTo(19.8f*u, 19.4f*u);
            thumb.cubicTo(19.5f*u, 20.6f*u, 18.6f*u, 21*u,
                    17.4f*u, 21*u);
            thumb.close();
            canvas.drawPath(thumb, p);
            canvas.drawLine(7*u, 11*u, 7*u, 21*u, p);
            canvas.restore();
        } else if ("menu".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawLine(4*u, 7*u, 20*u, 7*u, p);
            canvas.drawLine(4*u, 12*u, 20*u, 12*u, p);
            canvas.drawLine(4*u, 17*u, 20*u, 17*u, p);
        } else if ("close".equals(kind)) {
            p.setStyle(Paint.Style.STROKE);
            canvas.drawLine(6*u, 6*u, 18*u, 18*u, p);
            canvas.drawLine(18*u, 6*u, 6*u, 18*u, p);
        } else { // gear
            p.setStyle(Paint.Style.STROKE);
            canvas.drawCircle(12*u, 12*u, 3.4f*u, p);
            for (int i = 0; i < 8; i++) {
                double a = Math.toRadians(i * 45);
                canvas.drawLine(
                        (float) (12*u + Math.cos(a) * 6.2f*u),
                        (float) (12*u + Math.sin(a) * 6.2f*u),
                        (float) (12*u + Math.cos(a) * 9.2f*u),
                        (float) (12*u + Math.sin(a) * 9.2f*u), p);
            }
        }
        android.graphics.drawable.BitmapDrawable d =
                new android.graphics.drawable.BitmapDrawable(
                        c.getResources(), bmp);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /** Real permission button: drawn icon + clear text + state. */
    static Button permissionButton(Context c, String iconKind,
                                   String label, boolean enabled) {
        Button b = button(c, label + (enabled ? "  —  مفعّل"
                : "  —  غير مفعّل"),
                enabled ? CARD2 : ACCENT,
                enabled ? ACCENT : Color.WHITE);
        b.setCompoundDrawablesRelative(
                drawnIcon(c, iconKind,
                        enabled ? ACCENT : Color.WHITE),
                null, null, null);
        b.setCompoundDrawablePadding(dp(c, 10));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(c, 56));
        return b;
    }

    /** Small pill label. NOT for feature shortcuts (v8+ rule). */
    static TextView chip(Context c, String label, boolean highlighted) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(13.5f);
        t.setTextColor(highlighted ? Color.WHITE : TEXT);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable shape = highlighted
                ? gradient(999, c)
                : roundedStroke(CARD2, STROKE, 1, 999, c);
        t.setBackground(new RippleDrawable(
                ColorStateList.valueOf(Color.argb(70, 255, 255, 255)),
                shape, null));
        t.setPadding(dp(c, 14), dp(c, 8), dp(c, 14), dp(c, 8));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** Coloured status pill: green when on, red/amber when off. */
    static TextView statusPill(Context c, boolean ok, String okText, String noText) {
        TextView t = new TextView(c);
        t.setText(ok ? "●  " + okText : "●  " + noText);
        t.setTextSize(13);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setTextColor(ok ? GREEN : AMBER);
        t.setBackground(roundedStroke(
                ok ? Color.argb(36, 122, 74, 43) : Color.argb(40, 176, 122, 79),
                ok ? Color.argb(120, 122, 74, 43) : Color.argb(130, 176, 122, 79),
                1, 999, c));
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        return t;
    }

    /** Live engine-state pill (dot + Arabic label, state colour). */
    static TextView statePill(Context c, AgentState state) {
        TextView t = new TextView(c);
        styleStatePill(t, state, c);
        t.setTextSize(13);
        t.setTypeface(t.getTypeface(), Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6));
        return t;
    }

    static void styleStatePill(TextView t, AgentState state, Context c) {
        if (t == null || state == null) return;
        t.setText("●  " + state.label);
        t.setTextColor(state.color);
        int base = state.color;
        t.setBackground(roundedStroke(
                Color.argb(42, Color.red(base), Color.green(base), Color.blue(base)),
                Color.argb(130, Color.red(base), Color.green(base), Color.blue(base)),
                1, 999, c));
    }

    static LinearLayout.LayoutParams matchWrap(Context c, int topMarginDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, topMarginDp);
        return p;
    }

    static void elevation(View v, Context c, int dpValue) {
        v.setElevation(dp(c, dpValue));
    }

    /** Fast, light entrance: fade + tiny rise. Never slow. */
    static void animateIn(View v) {
        if (v == null) return;
        v.setAlpha(0f);
        v.setTranslationY(14f);
        v.animate().alpha(1f).translationY(0f).setDuration(180)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        v.setAlpha(1f);
                        v.setTranslationY(0f);
                    }
                }).start();
    }

    /** Instant press feedback: light haptic + tiny scale, no delay. */
    static void feedback(View v) {
        if (v == null) return;
        try {
            v.performHapticFeedback(
                    android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (Exception ignored) {
        }
        pressFeedback(v);
    }

    /** Quick press feedback for tappable cards/buttons. */
    static void pressFeedback(final View v) {
        v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(70)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        v.animate().scaleX(1f).scaleY(1f)
                                .setDuration(110).start();
                    }
                }).start();
    }
}

package com.teuji.mzou7agent;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Original MZOU/7 mascot: a cute baby silver fox with a brown
 * knitted scarf and a "7" badge, drawn programmatically (light
 * on the Galaxy A05). v17: the user found the realistic fox
 * scary, so it is now chibi-cute — round plump head, big shiny
 * round eyes, small rounded ears, short soft muzzle, tiny
 * smile and light pink blush, no vertical pupils or sharp
 * features. It reacts to the real engine state: blinks and
 * looks toward typing/touch, thinks with scanning eyes + dots,
 * listens with ear rings, speaks with a moving mouth + waves,
 * celebrates on completion, and gently alerts when waiting for
 * the user's approval. Not copied from any platform's character.
 *
 * Drawing reuses static Paint/Path/RectF objects and caches the
 * gradients per geometry, so a frame allocates almost nothing.
 */
final class MascotView extends View {

    enum Mode { IDLE, THINKING, LISTENING, SPEAKING, CELEBRATE,
            WAITING, ERROR }

    // Silver / white / black / brown identity only.
    static final int SILVER = 0xFFC9CDD6;
    static final int SILVER_DARK = 0xFF8E95A5;
    static final int SILVER_LIGHT = 0xFFF2F3F5;
    static final int BLACK = 0xFF141414;
    static final int BROWN = 0xFF7A4A2B;
    static final int BROWN_DARK = 0xFF4E2E1B;
    static final int BROWN_LIGHT = 0xFFB07A4F;

    // Extra shades of the same four hues, for fur depth.
    private static final int INK = 0xFF211A14;          // black-brown
    private static final int FUR_DEEP = 0xFF6E7686;     // deep silver
    private static final int FUR_MID = 0xFFAEB4C2;      // mid silver
    private static final int CREAM = 0xFFFBF8F2;        // warm white
    private static final int IRIS = 0xFF8A5527;         // brown iris
    private static final int BLUSH = 0xFFF2A7A7;        // soft pink
    private static final int INNER_EAR = 0xFFF3C6B8;    // warm pink
    private static final int[] CONFETTI = {SILVER_DARK, BROWN,
            BROWN_LIGHT, BLACK, SILVER, BROWN, SILVER_DARK};

    // Reused drawing objects (UI thread only, like the views).
    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint TEXT_P =
            new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path PATH_A = new Path();
    private static final Path PATH_B = new Path();
    private static final RectF RECT = new RectF();
    private static final Paint.FontMetrics FM =
            new Paint.FontMetrics();

    // Gradient cache, rebuilt only when the geometry changes.
    private static float gradCx = Float.NaN;
    private static float gradCy = Float.NaN;
    private static float gradR = Float.NaN;
    private static Shader gHead;
    private static Shader gEarL;
    private static Shader gEarR;
    private static Shader gInnerEar;
    private static Shader gMuzzle;
    private static Shader gNose;
    private static Shader gScarf;
    private static Shader gTail;
    private static Shader gShadow;
    private static Shader gBadge;

    private Mode mode = Mode.IDLE;
    /** v22: free fox — no ring, no circular clip cage. */
    private boolean freeFox = false;

    void setFreeFox(boolean free) { freeFox = free; invalidate(); }

    // v26 fox mood energy: tail wag + bounce follow his mood.
    private static float moodTail = 1f;
    private static float moodBounce = 1f;

    void setMoodEnergy(float tail, float bounce) {
        moodTail = Math.max(0.2f, Math.min(2.2f, tail));
        moodBounce = Math.max(0.2f, Math.min(2f, bounce));
        invalidate();
    }
    boolean isFreeFox() { return freeFox; }
    private float lookX = 0f;   // -1..1
    private float lookY = 0f;   // -1..1
    private long modeSince = System.currentTimeMillis();
    private long tapAt = 0;
    private long playUntil = 0;
    private static long playUntilGlobal = 0;
    private boolean attached = false;
    private final RectF boxRect = new RectF();

    // v18: real 3D-rendered cute fox (generated for MZOU/7, brown
    // scarf + silver 7 badge), drawn clipped in a soft circle with
    // live motion over it. Vector drawing remains the fallback.
    private static Bitmap foxBitmap;
    private static Bitmap foxWalk; // v24 full-body 4-frame sheet
    private static boolean foxTried;

    static void ensureBitmap(Context c) {
        if (foxTried || c == null) return;
        foxTried = true;
        try {
            foxBitmap = BitmapFactory.decodeResource(
                    c.getResources(), R.drawable.fox_full);
            foxWalk = BitmapFactory.decodeResource(
                    c.getResources(), R.drawable.fox_walk);
        } catch (Exception ignored) {
            foxBitmap = null;
        }
    }

    MascotView(Context c) {
        super(c);
        ensureBitmap(c);
        setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        setContentDescription("شخصية MZOU/7");
        setClickable(true);
    }

    void setMode(Mode m) {
        if (m == null || m == mode) return;
        mode = m;
        modeSince = System.currentTimeMillis();
        invalidate();
    }

    Mode mode() { return mode; }

    void setState(Ui.AgentState state) {
        if (state == null) { setMode(Mode.IDLE); return; }
        switch (state) {
            case READY: setMode(Mode.IDLE); break;
            case WAITING_APPROVAL: setMode(Mode.WAITING); break;
            case ERROR: setMode(Mode.ERROR); break;
            default: setMode(Mode.THINKING); break;
        }
    }

    /** Look toward typing (down) or a touch point, -1..1 each. */
    void lookAt(float x, float y) {
        lookX = Math.max(-1f, Math.min(1f, x));
        lookY = Math.max(-1f, Math.min(1f, y));
        invalidate();
    }

    void celebrate() {
        setMode(Mode.CELEBRATE);
        tapAt = System.currentTimeMillis();
        playUntil = tapAt + 1800;
        invalidate();
    }

    /** v19 play: jump + spin + hearts/stars for ~1.8s. */
    void play() {
        tapAt = System.currentTimeMillis();
        playUntil = tapAt + 1800;
        playUntilGlobal = playUntil;
        if (mode == Mode.IDLE || mode == Mode.CELEBRATE) {
            setMode(Mode.CELEBRATE);
        }
        invalidate();
    }

    boolean isPlaying() {
        return System.currentTimeMillis() < playUntil;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            lookAt(cx == 0 ? 0 : (e.getX() - cx) / cx,
                    cy == 0 ? 0 : (e.getY() - cy) / cy);
            tapAt = System.currentTimeMillis();
            if (mode == Mode.IDLE || mode == Mode.CELEBRATE) {
                setMode(Mode.CELEBRATE);
            }
            performClick();
            return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        postInvalidateDelayed(50);
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        long now = System.currentTimeMillis();
        float phase = (now % 4000) / 4000f;
        // Celebrate auto-returns to idle after ~2.4s.
        Mode drawMode = mode;
        if (mode == Mode.CELEBRATE && now - modeSince > 2400) {
            drawMode = Mode.IDLE;
            mode = Mode.IDLE;
        }
        boxRect.set(w * 0.06f, h * 0.04f, w * 0.94f, h * 0.96f);
        drawMascot(canvas, boxRect, drawMode, phase, lookX, lookY,
                now, freeFox);
        if (attached) postInvalidateDelayed(50); // ~20fps, light
    }

    /**
     * Shared drawing (main screen, panel, bubble face). phase is
     * 0..1 looping; now drives blink/bounce timing.
     */
    static void drawMascot(Canvas canvas, RectF box, Mode mode,
                           float phase, float lookX, float lookY,
                           long now) {
        drawMascot(canvas, box, mode, phase, lookX, lookY, now,
                false);
    }

    static void drawMascot(Canvas canvas, RectF box, Mode mode,
                           float phase, float lookX, float lookY,
                           long now, boolean freeFox) {
        if (mode == null) mode = Mode.IDLE;
        if (foxBitmap != null && !foxBitmap.isRecycled()) {
            drawFoxBitmap(canvas, box, mode, phase, lookX, lookY,
                    now, freeFox);
            return;
        }
        float w = box.width();
        float h = box.height();
        float cx = box.centerX();
        float unit = Math.min(w, h);
        if (unit <= 0) return;
        float r = unit * 0.31f;                 // head half-width
        float cy = box.top + h * 0.45f;         // head centre
        ensureGradients(cx, cy, r);

        // Gentle bob / celebrate jump / waiting tilt.
        float bob = (float) Math.sin(phase * Math.PI * 2)
                * unit * 0.012f;
        float jump = 0f;
        if (mode == Mode.CELEBRATE) {
            jump = -(float) Math.abs(Math.sin(phase * Math.PI * 4))
                    * unit * 0.07f;
        }
        float tilt = mode == Mode.WAITING
                ? (float) Math.sin(phase * Math.PI * 2) * 4f : 0f;

        // Soft shadow under the fox (stays put while it bobs).
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(gShadow);
        RECT.set(cx - r * 0.95f, cy + r * 1.30f,
                cx + r * 0.95f, cy + r * 1.66f);
        canvas.drawOval(RECT, P);
        P.setShader(null);

        canvas.save();
        canvas.translate(0, bob + jump);
        canvas.rotate(tilt, cx, box.centerY());

        // Listening rings around the head.
        if (mode == Mode.LISTENING) {
            paint(Paint.Style.STROKE, BROWN);
            P.setStrokeWidth(Math.max(1.5f, unit * 0.012f));
            for (int i = 1; i <= 2; i++) {
                float rr = r * (1.22f + i * 0.18f)
                        + (float) Math.sin(phase * Math.PI * 2 + i)
                        * unit * 0.015f;
                P.setColor(Color.argb(140 - i * 45, 122, 74, 43));
                canvas.drawCircle(cx, cy - r * 0.10f, rr, P);
            }
        }

        // Ears perk up when listening, droop on error/waiting.
        float perk = mode == Mode.LISTENING ? r * 0.06f : 0f;
        float droop = mode == Mode.ERROR ? r * 0.16f
                : mode == Mode.WAITING ? r * 0.07f : 0f;
        float twitch = (float) Math.max(0,
                Math.sin(phase * Math.PI * 2 - 1.2f) - 0.96f)
                * r * 0.5f;
        drawEar(canvas, cx, cy, r, -1, perk, droop + twitch);
        drawEar(canvas, cx, cy, r, 1, perk, droop);

        drawHead(canvas, cx, cy, r);
        drawCheeksAndMuzzle(canvas, cx, cy, r);
        drawEyes(canvas, cx, cy, r, mode, phase, lookX, lookY,
                now);
        drawNoseAndMouth(canvas, cx, cy, r, mode, phase);
        drawScarf(canvas, cx, cy, r);

        canvas.restore();

        drawExtras(canvas, box, cx, cy, r, unit, mode, phase);
    }

    /**
     * v18 3D fox: the rendered image clipped to a soft circle,
     * breathing (gentle scale), bobbing, tilting toward look,
     * blinking (fur-coloured lids over the real eyes), speaking
     * waves + mouth glow, listening rings, thinking dots and
     * celebrate confetti — a living character, not a still photo.
     */
    /**
     * v23: real 3D-rendered fox with its background removed
     * (transparent cut-out), drawn as a free figure — no ring,
     * no circle, no rounded frame, no box on any screen.
     * Walk cycle: double-frequency bob, side sway, squash and
     * stretch, shadow that breathes with the steps; plus
     * breathing, tilt toward look, realistic blink lids over
     * the real eyes, speaking mouth glow + waves, listening
     * rings (sound, not a frame), thinking dots, celebrate
     * jump + hearts. Multi-layer canvas, ~20fps, light on A05.
     */
    private static void drawFoxBitmap(Canvas canvas, RectF box,
                                      Mode mode, float phase,
                                      float lookX, float lookY,
                                      long now, boolean freeFox) {
        float unit = Math.min(box.width(), box.height());
        if (unit <= 0) return;
        float cx = box.centerX();
        float cy = box.centerY();
        double t = phase * Math.PI * 2;
        boolean playing = now < playUntilGlobal;
        float playT = playing
                ? 1f - (playUntilGlobal - now) / 1800f : 0f;
        // v25: sitting calmly by default (breathing, blinking,
        // tail wagging); walk cycle only when actually roaming
        // or playing/celebrating.
        boolean walking = freeFox || playing
                || mode == Mode.CELEBRATE;
        // Walk cycle (faster while working).
        double walkSpeed = mode == Mode.THINKING
                || mode == Mode.SPEAKING ? 2.0 : 1.0;
        double wt = now / 1000.0 * Math.PI * 2 * 0.9 * walkSpeed;
        float stepBob = walking
                ? -(float) Math.abs(Math.sin(wt))
                        * unit * 0.020f * moodBounce : 0f;
        float sway = walking
                ? (float) Math.sin(wt) * 2.6f : 0f;
        float squash = 1f + (float) Math.sin(wt * 2) * 0.012f;
        float breathe = 1f + (float) Math.sin(t) * 0.010f;
        float jump = mode == Mode.CELEBRATE
                ? -(float) Math.abs(Math.sin(t * 2)) * unit * 0.05f
                : 0f;
        if (playing) {
            jump -= (float) Math.sin(playT * Math.PI)
                    * unit * 0.08f;
        }
        float tilt = sway + lookX * 3.5f
                + (mode == Mode.WAITING
                        ? (float) Math.sin(t) * 3f : 0f)
                + (playing ? (float) Math.sin(playT * Math.PI * 2)
                        * 12f : 0f)
                + (mode == Mode.ERROR ? 4f : 0f);

        // v24 full body with legs: 4-frame walk sheet, legs
        // actually alternate; standing frame when calm.
        Bitmap sheet = foxWalk != null && !foxWalk.isRecycled()
                ? foxWalk : foxBitmap;
        int frames = sheet == foxWalk ? 4 : 1;
        int frame = walking
                ? (int) ((now / 160) % frames) : frames - 1;
        float bw = sheet.getWidth() / (float) frames;
        float bh = sheet.getHeight();
        float scale = Math.min(box.width() / bw,
                box.height() / bh) * 0.98f;
        float iw = bw * scale;
        float ih = bh * scale;
        float left = cx - iw / 2f + lookX * unit * 0.012f;
        float top = cy - ih / 2f + lookY * unit * 0.010f;

        // v25: fixed ground shadow — same place and size,
        // never chasing the fox or pulsing annoyingly.
        float shadowW = iw * 0.58f;
        paint(Paint.Style.FILL, Color.argb(48, 30, 20, 12));
        RECT.set(cx - shadowW / 2f, box.bottom - unit * 0.055f,
                cx + shadowW / 2f, box.bottom - unit * 0.008f);
        canvas.drawOval(RECT, P);

        // Listening sound rings (not a frame around the fox).
        if (mode == Mode.LISTENING) {
            paint(Paint.Style.STROKE, BROWN);
            P.setStrokeWidth(Math.max(1.5f, unit * 0.011f));
            for (int i = 1; i <= 2; i++) {
                float ringR = unit * (0.40f + i * 0.09f)
                        + (float) Math.sin(t + i) * unit * 0.012f;
                P.setColor(Color.argb(150 - i * 50, 122, 74, 43));
                canvas.drawCircle(cx, cy + stepBob, ringR, P);
            }
        }

        canvas.save();
        canvas.translate(0, stepBob + jump);
        canvas.rotate(tilt, cx, box.bottom);
        canvas.scale(breathe, squash * breathe, cx, box.bottom);
        // v25: tail wags naturally while sitting — a soft
        // teardrop rotating around its base at the fox's side,
        // cream tip, gentle sine sway.
        {
            float tailBaseX = left + iw * 0.78f;
            float tailBaseY = top + ih * 0.92f;
            float wag = (float) Math.sin(now / (420.0 / moodTail)) * 13f * Math.min(1.4f, moodTail);
            canvas.save();
            canvas.rotate(wag, tailBaseX, tailBaseY);
            android.graphics.Path tail =
                    new android.graphics.Path();
            tail.moveTo(tailBaseX, tailBaseY);
            tail.cubicTo(tailBaseX + iw * 0.16f,
                    tailBaseY - ih * 0.02f,
                    tailBaseX + iw * 0.20f,
                    tailBaseY - ih * 0.22f,
                    tailBaseX + iw * 0.10f,
                    tailBaseY - ih * 0.34f);
            tail.cubicTo(tailBaseX + iw * 0.02f,
                    tailBaseY - ih * 0.20f,
                    tailBaseX - iw * 0.03f,
                    tailBaseY - ih * 0.08f,
                    tailBaseX, tailBaseY);
            tail.close();
            paint(Paint.Style.FILL, 0xFFC97A3D);
            canvas.drawPath(tail, P);
            paint(Paint.Style.FILL, 0xFFF3E4CF);
            RECT.set(tailBaseX + iw * 0.045f,
                    tailBaseY - ih * 0.36f,
                    tailBaseX + iw * 0.155f,
                    tailBaseY - ih * 0.24f);
            canvas.drawOval(RECT, P);
            canvas.restore();
        }
        RECT.set(left, top, left + iw, top + ih);
        paint(Paint.Style.FILL, Color.WHITE);
        P.setFilterBitmap(true);
        android.graphics.Rect src = new android.graphics.Rect(
                (int) (frame * bw), 0,
                (int) ((frame + 1) * bw), (int) bh);
        canvas.drawBitmap(sheet, src, RECT, P);
        P.setFilterBitmap(false);

        // Blink: fur lids sweep over the real eyes every ~3.4s
        // (fast close, slower natural open).
        long cycle = now % 3400;
        float lid = 0f;
        if (cycle < 90) {
            lid = cycle / 90f;
        } else if (cycle < 300) {
            float k = (cycle - 90) / 210f;
            lid = 1f - k * k * (3f - 2f * k);
        }
        if (mode == Mode.ERROR) lid = Math.max(lid, 0.55f);
        if (lid > 0.03f) {
            float[][] eyes = {{0.345f, 0.295f}, {0.615f, 0.285f}};
            float imgL = left, imgT = top;
            for (float[] e : eyes) {
                float ex = imgL + iw * e[0];
                float ey = imgT + ih * e[1];
                float ew = iw * 0.085f;
                float eh = ih * 0.075f;
                paint(Paint.Style.FILL, 0xFFC07A44);
                RECT.set(ex - ew, ey - eh,
                        ex + ew, ey - eh + eh * 2f * lid);
                canvas.drawOval(RECT, P);
                paint(Paint.Style.STROKE, 0xFF8A5527);
                P.setStrokeWidth(Math.max(1f, unit * 0.006f));
                canvas.drawArc(RECT, 15, 150, false, P);
            }
            RECT.set(left, top, left + iw, top + ih);
        }

        // Speaking: warm mouth glow pulsing with the voice.
        if (mode == Mode.SPEAKING) {
            float mx = left + iw * 0.485f;
            float my = top + ih * 0.370f;
            float open = 0.5f + 0.5f
                    * (float) Math.sin(now / 90.0);
            paint(Paint.Style.FILL,
                    Color.argb(90 + (int) (70 * open), 122, 60, 35));
            RECT.set(mx - unit * 0.035f,
                    my - unit * (0.008f + 0.016f * open),
                    mx + unit * 0.035f,
                    my + unit * (0.008f + 0.016f * open));
            canvas.drawOval(RECT, P);
        }
        canvas.restore();

        // Speaking waves at both sides.
        if (mode == Mode.SPEAKING) {
            paint(Paint.Style.STROKE, BROWN);
            P.setStrokeWidth(Math.max(1.5f, unit * 0.011f));
            for (int side = -1; side <= 1; side += 2) {
                for (int i = 0; i < 3; i++) {
                    float wave = 0.5f + 0.5f * (float) Math.sin(
                            now / 140.0 - i * 0.9);
                    float wx = cx + side * (iw * 0.52f
                            + i * unit * 0.045f);
                    float wh = unit * (0.05f + 0.07f * wave);
                    P.setColor(Color.argb(200 - i * 55, 122, 74, 43));
                    canvas.drawLine(wx, cy + stepBob - wh / 2f,
                            wx, cy + stepBob + wh / 2f, P);
                }
            }
        }
        // Thinking dots above the head.
        if (mode == Mode.THINKING) {
            for (int i = 0; i < 3; i++) {
                float bounce = (float) Math.max(0,
                        Math.sin(now / 220.0 - i * 0.8));
                paint(Paint.Style.FILL,
                        Color.argb(220, 169, 106, 56));
                canvas.drawCircle(
                        cx + (i - 1) * unit * 0.09f,
                        top - unit * (0.02f + 0.035f * bounce),
                        unit * 0.020f, P);
            }
        }
        // Play hearts + stars floating up around the fox.
        if (playing) {
            for (int i = 0; i < 6; i++) {
                float fx = cx + (i - 2.5f) * unit * 0.16f
                        + (float) Math.sin(now / 300.0 + i) * unit
                        * 0.02f;
                float fy = cy - unit * 0.30f
                        - playT * unit * 0.30f
                        - (i % 3) * unit * 0.05f;
                float hs = unit * 0.028f * (1f - playT * 0.4f);
                int alpha = (int) (235 * (1f - playT * 0.7f));
                if (i % 2 == 0) {
                    paint(Paint.Style.FILL,
                            Color.argb(alpha, 232, 130, 130));
                    PATH_B.reset();
                    PATH_B.moveTo(fx, fy + hs * 1.4f);
                    PATH_B.cubicTo(fx - hs * 2.2f, fy - hs * 0.4f,
                            fx - hs * 0.9f, fy - hs * 2.0f,
                            fx, fy - hs * 0.7f);
                    PATH_B.cubicTo(fx + hs * 0.9f, fy - hs * 2.0f,
                            fx + hs * 2.2f, fy - hs * 0.4f,
                            fx, fy + hs * 1.4f);
                    canvas.drawPath(PATH_B, P);
                } else {
                    paint(Paint.Style.FILL,
                            Color.argb(alpha, 240, 196, 130));
                    PATH_B.reset();
                    PATH_B.moveTo(fx, fy - hs * 1.8f);
                    PATH_B.quadTo(fx, fy, fx + hs * 1.8f, fy);
                    PATH_B.quadTo(fx, fy, fx, fy + hs * 1.8f);
                    PATH_B.quadTo(fx, fy, fx - hs * 1.8f, fy);
                    PATH_B.quadTo(fx, fy, fx, fy - hs * 1.8f);
                    canvas.drawPath(PATH_B, P);
                }
            }
        }
    }



    /** Round chibi head outline (vector fallback fox). */
    private static void buildHeadPath(Path path, float cx,
                                      float cy, float r) {
        path.reset();
        path.moveTo(cx, cy - r * 0.92f);
        path.cubicTo(cx + r * 0.72f, cy - r * 0.92f,
                cx + r * 1.02f, cy - r * 0.38f,
                cx + r * 0.96f, cy + r * 0.18f);
        path.cubicTo(cx + r * 0.88f, cy + r * 0.72f,
                cx + r * 0.48f, cy + r * 1.02f,
                cx, cy + r * 1.02f);
        path.cubicTo(cx - r * 0.48f, cy + r * 1.02f,
                cx - r * 0.88f, cy + r * 0.72f,
                cx - r * 0.96f, cy + r * 0.18f);
        path.cubicTo(cx - r * 1.02f, cy - r * 0.38f,
                cx - r * 0.72f, cy - r * 0.92f,
                cx, cy - r * 0.92f);
        path.close();
    }

    private static void drawHead(Canvas canvas, float cx, float cy,
                                 float r) {
        buildHeadPath(PATH_A, cx, cy, r);
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(gHead);
        canvas.drawPath(PATH_A, P);
        P.setShader(null);

        canvas.save();
        canvas.clipPath(PATH_A);
        // Inner edge shading so the head reads round, not flat.
        paint(Paint.Style.STROKE,
                Color.argb(70, 110, 118, 134));
        P.setStrokeWidth(r * 0.16f);
        canvas.drawPath(PATH_A, P);
        // Forehead cap: a slightly deeper silver with a centre
        // fur tuft, like a fox's darker crown.
        PATH_B.reset();
        PATH_B.moveTo(cx - r * 0.62f, cy - r * 0.60f);
        PATH_B.quadTo(cx, cy - r * 0.98f,
                cx + r * 0.62f, cy - r * 0.60f);
        PATH_B.quadTo(cx + r * 0.42f, cy - r * 0.54f,
                cx + r * 0.24f, cy - r * 0.62f);
        PATH_B.quadTo(cx + r * 0.12f, cy - r * 0.50f,
                cx, cy - r * 0.60f);
        PATH_B.quadTo(cx - r * 0.12f, cy - r * 0.50f,
                cx - r * 0.24f, cy - r * 0.62f);
        PATH_B.quadTo(cx - r * 0.40f, cy - r * 0.56f,
                cx - r * 0.66f, cy - r * 0.66f);
        PATH_B.close();
        paint(Paint.Style.FILL, Color.argb(55, 110, 118, 134));
        canvas.drawPath(PATH_B, P);
        // Short fur strokes on the forehead.
        paint(Paint.Style.STROKE,
                Color.argb(90, 242, 243, 245));
        P.setStrokeWidth(Math.max(1f, r * 0.016f));
        for (int i = -2; i <= 2; i++) {
            float fx = cx + i * r * 0.17f;
            float fy = cy - r * (0.78f - Math.abs(i) * 0.05f);
            canvas.drawLine(fx, fy, fx + i * r * 0.02f,
                    fy + r * 0.11f, P);
        }
        canvas.restore();

        // Soft dark outline.
        paint(Paint.Style.STROKE, Color.argb(190, 33, 26, 20));
        P.setStrokeWidth(Math.max(1.2f, r * 0.022f));
        canvas.drawPath(PATH_A, P);
    }

    private static void drawEar(Canvas canvas, float cx, float cy,
                                float r, int side, float perk,
                                float droop) {
        // v17 cute: small rounded ears, soft warm-pink inner.
        float tipX = cx + side * (r * 0.70f + perk * 0.5f);
        float tipY = cy - r * 1.13f - perk + droop;
        PATH_A.reset();
        PATH_A.moveTo(cx + side * r * 0.16f, cy - r * 0.78f);
        PATH_A.cubicTo(cx + side * r * 0.30f, cy - r * 1.02f,
                tipX - side * r * 0.20f, tipY - r * 0.02f,
                tipX, tipY);
        PATH_A.cubicTo(tipX + side * r * 0.22f, tipY + r * 0.04f,
                cx + side * r * 0.98f, cy - r * 0.72f + droop,
                cx + side * r * 0.94f, cy - r * 0.34f);
        PATH_A.quadTo(cx + side * r * 0.52f, cy - r * 0.52f,
                cx + side * r * 0.16f, cy - r * 0.78f);
        PATH_A.close();
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(side < 0 ? gEarL : gEarR);
        canvas.drawPath(PATH_A, P);
        P.setShader(null);

        // Inner ear: soft warm pink, rounded.
        PATH_B.reset();
        PATH_B.moveTo(cx + side * r * 0.36f, cy - r * 0.72f);
        PATH_B.cubicTo(cx + side * r * 0.46f, cy - r * 0.92f,
                cx + side * r * 0.62f, tipY + r * 0.16f,
                cx + side * r * 0.70f, tipY + r * 0.17f);
        PATH_B.cubicTo(cx + side * r * 0.82f, cy - r * 0.70f + droop,
                cx + side * r * 0.82f, cy - r * 0.52f,
                cx + side * r * 0.76f, cy - r * 0.44f);
        PATH_B.quadTo(cx + side * r * 0.54f, cy - r * 0.54f,
                cx + side * r * 0.36f, cy - r * 0.72f);
        PATH_B.close();
        paint(Paint.Style.FILL, INNER_EAR);
        canvas.drawPath(PATH_B, P);

        paint(Paint.Style.STROKE, Color.argb(150, 78, 46, 27));
        P.setStrokeWidth(Math.max(1.2f, r * 0.02f));
        canvas.drawPath(PATH_A, P);
    }

    // ------------------------------------------------- cheeks + muzzle

    private static void drawCheeksAndMuzzle(Canvas canvas, float cx,
                                            float cy, float r) {
        // v17 cute: soft white cheek ovals + light pink blush.
        for (int s = -1; s <= 1; s += 2) {
            paint(Paint.Style.FILL,
                    Color.argb(210, 251, 248, 242));
            RECT.set(cx + s * r * 0.62f - r * 0.34f,
                    cy + r * 0.18f,
                    cx + s * r * 0.62f + r * 0.34f,
                    cy + r * 0.72f);
            canvas.drawOval(RECT, P);
            // Blush: two soft pink layers.
            paint(Paint.Style.FILL, Color.argb(70, 242, 167, 167));
            RECT.set(cx + s * r * 0.66f - r * 0.20f,
                    cy + r * 0.24f,
                    cx + s * r * 0.66f + r * 0.20f,
                    cy + r * 0.48f);
            canvas.drawOval(RECT, P);
            paint(Paint.Style.FILL, Color.argb(85, 242, 167, 167));
            RECT.set(cx + s * r * 0.66f - r * 0.13f,
                    cy + r * 0.29f,
                    cx + s * r * 0.66f + r * 0.13f,
                    cy + r * 0.44f);
            canvas.drawOval(RECT, P);
        }

        // Short soft muzzle: a wide rounded oval, not pointed.
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(gMuzzle);
        RECT.set(cx - r * 0.42f, cy + r * 0.22f,
                cx + r * 0.42f, cy + r * 0.88f);
        canvas.drawOval(RECT, P);
        P.setShader(null);
    }

    // ------------------------------------------------------------ eyes

    private static void drawEyes(Canvas canvas, float cx, float cy,
                                 float r, Mode mode, float phase,
                                 float lookX, float lookY, long now) {
        // Smooth blink: lids close and reopen over ~220ms.
        float open = 1f;
        long t = now % 3400;
        if (t > 3180) {
            open = 1f - 0.94f * (float) Math.sin(
                    (t - 3180) / 220f * Math.PI);
        }
        float scanX = mode == Mode.THINKING
                ? (float) Math.sin(phase * Math.PI * 4) * 0.7f
                : lookX;
        float gazeX = scanX;
        float gazeY = mode == Mode.THINKING ? -0.35f : lookY;
        float eyeY = cy - r * 0.16f + gazeY * r * 0.03f;
        float eyeOff = r * 0.40f;

        for (int s = -1; s <= 1; s += 2) {
            float ex = cx + s * eyeOff;
            // Brow ridge, angled by mood.
            float browLift = mode == Mode.WAITING ? r * 0.05f
                    : mode == Mode.ERROR ? -r * 0.02f : 0f;
            float browTilt = mode == Mode.ERROR
                    ? s * r * 0.07f : 0f;
            paint(Paint.Style.STROKE,
                    Color.argb(80, 122, 74, 43));
            P.setStrokeWidth(Math.max(1.2f, r * 0.024f));
            PATH_B.reset();
            PATH_B.moveTo(ex - s * r * 0.17f,
                    eyeY - r * 0.24f - browLift + browTilt);
            PATH_B.quadTo(ex, eyeY - r * 0.31f - browLift,
                    ex + s * r * 0.19f,
                    eyeY - r * 0.22f - browLift - browTilt);
            canvas.drawPath(PATH_B, P);

            if (mode == Mode.CELEBRATE) {
                // Happy closed arcs with little lashes.
                paint(Paint.Style.STROKE, INK);
                P.setStrokeWidth(Math.max(2f, r * 0.045f));
                RECT.set(ex - r * 0.17f, eyeY - r * 0.12f,
                        ex + r * 0.17f, eyeY + r * 0.17f);
                canvas.drawArc(RECT, 195, 150, false, P);
                P.setStrokeWidth(Math.max(1.2f, r * 0.026f));
                canvas.drawLine(ex + s * r * 0.16f,
                        eyeY - r * 0.03f,
                        ex + s * r * 0.23f, eyeY - r * 0.09f, P);
                continue;
            }
            float lidOpen = mode == Mode.ERROR
                    ? Math.min(open, 0.45f) : open;
            drawEye(canvas, ex, eyeY, r, s, gazeX, gazeY,
                    lidOpen);
        }
    }

    private static void drawEye(Canvas canvas, float ex, float ey,
                                float r, int side, float gazeX,
                                float gazeY, float open) {
        // v17 cute: big round shiny eye, round pupil, twin
        // catchlights. No almond sweep, no vertical pupil.
        float hw = r * 0.185f;
        float hh = Math.max(r * 0.014f, r * 0.205f * open);
        paint(Paint.Style.FILL, Color.WHITE);
        RECT.set(ex - hw, ey - hh, ex + hw, ey + hh);
        canvas.drawOval(RECT, P);

        if (open > 0.18f) {
            canvas.save();
            PATH_A.reset();
            PATH_A.addOval(new RectF(ex - hw, ey - hh,
                    ex + hw, ey + hh), Path.Direction.CW);
            canvas.clipPath(PATH_A);
            float ix = ex + gazeX * r * 0.045f;
            float iy = ey + gazeY * r * 0.04f;
            float ir = r * 0.155f;
            // Warm brown iris, dark rim to honey core.
            paint(Paint.Style.FILL, BROWN_DARK);
            canvas.drawCircle(ix, iy, ir, P);
            paint(Paint.Style.FILL, IRIS);
            canvas.drawCircle(ix, iy, ir * 0.84f, P);
            paint(Paint.Style.FILL, BROWN_LIGHT);
            canvas.drawCircle(ix, iy + ir * 0.18f, ir * 0.58f, P);
            // Round pupil.
            paint(Paint.Style.FILL, BLACK);
            canvas.drawCircle(ix, iy, ir * 0.46f, P);
            // Big twin catchlights = friendly shine.
            paint(Paint.Style.FILL, Color.WHITE);
            canvas.drawCircle(ix - ir * 0.36f, iy - ir * 0.40f,
                    ir * 0.34f, P);
            paint(Paint.Style.FILL,
                    Color.argb(220, 255, 255, 255));
            canvas.drawCircle(ix + ir * 0.40f, iy + ir * 0.44f,
                    ir * 0.18f, P);
            canvas.restore();
        }

        // Soft upper lid line, rounded ends, no sharp wing.
        paint(Paint.Style.STROKE, INK);
        P.setStrokeWidth(Math.max(1.6f, r * 0.04f));
        RECT.set(ex - hw, ey - hh, ex + hw, ey + hh);
        canvas.drawArc(RECT, 180, 180, false, P);
        // One tiny soft lash tick at the outer corner.
        P.setStrokeWidth(Math.max(1.2f, r * 0.028f));
        canvas.drawLine(ex + side * hw * 0.92f, ey - hh * 0.55f,
                ex + side * hw * 1.12f, ey - hh * 0.78f, P);
    }

    // ---------------------------------------------------- nose + mouth

    private static void drawNoseAndMouth(Canvas canvas, float cx,
                                         float cy, float r,
                                         Mode mode, float phase) {
        // v17 cute: small rounded button nose.
        PATH_A.reset();
        PATH_A.moveTo(cx - r * 0.11f, cy + r * 0.34f);
        PATH_A.quadTo(cx, cy + r * 0.27f,
                cx + r * 0.11f, cy + r * 0.34f);
        PATH_A.quadTo(cx + r * 0.12f, cy + r * 0.44f,
                cx, cy + r * 0.50f);
        PATH_A.quadTo(cx - r * 0.12f, cy + r * 0.44f,
                cx - r * 0.11f, cy + r * 0.34f);
        PATH_A.close();
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(gNose);
        canvas.drawPath(PATH_A, P);
        P.setShader(null);
        // Nostrils.
        paint(Paint.Style.STROKE, Color.argb(120, 0, 0, 0));
        P.setStrokeWidth(Math.max(1f, r * 0.02f));
        for (int s = -1; s <= 1; s += 2) {
            RECT.set(cx + s * r * 0.075f - r * 0.045f,
                    cy + r * 0.345f,
                    cx + s * r * 0.075f + r * 0.045f,
                    cy + r * 0.425f);
            canvas.drawArc(RECT, s < 0 ? 300 : 160, 140, false, P);
        }
        // Wet shine on top of the nose.
        paint(Paint.Style.FILL, Color.argb(170, 255, 255, 255));
        RECT.set(cx - r * 0.085f, cy + r * 0.255f,
                cx + r * 0.015f, cy + r * 0.325f);
        canvas.drawOval(RECT, P);

        // Philtrum line down to the mouth.
        paint(Paint.Style.STROKE, Color.argb(170, 33, 26, 20));
        P.setStrokeWidth(Math.max(1.2f, r * 0.022f));
        canvas.drawLine(cx, cy + r * 0.505f, cx, cy + r * 0.575f,
                P);

        if (mode == Mode.SPEAKING) {
            float open = 0.09f + 0.11f
                    * (float) Math.abs(Math.sin(phase * Math.PI * 6));
            // Open mouth: dark inside, tongue, top teeth.
            PATH_A.reset();
            PATH_A.moveTo(cx - r * 0.17f, cy + r * 0.575f);
            PATH_A.quadTo(cx, cy + r * 0.63f,
                    cx + r * 0.17f, cy + r * 0.575f);
            PATH_A.quadTo(cx + r * 0.13f,
                    cy + r * (0.60f + open),
                    cx, cy + r * (0.62f + open));
            PATH_A.quadTo(cx - r * 0.13f,
                    cy + r * (0.60f + open),
                    cx - r * 0.17f, cy + r * 0.575f);
            PATH_A.close();
            paint(Paint.Style.FILL, BROWN_DARK);
            canvas.drawPath(PATH_A, P);
            canvas.save();
            canvas.clipPath(PATH_A);
            paint(Paint.Style.FILL, BROWN_LIGHT);
            RECT.set(cx - r * 0.11f,
                    cy + r * (0.56f + open * 0.75f),
                    cx + r * 0.11f,
                    cy + r * (0.72f + open));
            canvas.drawOval(RECT, P);
            paint(Paint.Style.FILL, Color.WHITE);
            RECT.set(cx - r * 0.13f, cy + r * 0.55f,
                    cx + r * 0.13f, cy + r * 0.625f);
            canvas.drawRect(RECT, P);
            canvas.restore();
            paint(Paint.Style.STROKE, INK);
            P.setStrokeWidth(Math.max(1.2f, r * 0.022f));
            canvas.drawPath(PATH_A, P);
            // Sound waves on both sides.
            paint(Paint.Style.STROKE, BROWN);
            P.setStrokeWidth(Math.max(1.5f, r * 0.035f));
            for (int s = -1; s <= 1; s += 2) {
                for (int i = 1; i <= 2; i++) {
                    float rr = r * (0.20f + i * 0.15f);
                    RECT.set(cx + s * r * 0.52f - rr,
                            cy + r * 0.62f - rr,
                            cx + s * r * 0.52f + rr,
                            cy + r * 0.62f + rr);
                    canvas.drawArc(RECT, s > 0 ? -48 : 132, 96,
                            false, P);
                }
            }
        } else if (mode == Mode.WAITING) {
            paint(Paint.Style.STROKE, INK);
            P.setStrokeWidth(Math.max(1.4f, r * 0.03f));
            canvas.drawCircle(cx, cy + r * 0.66f, r * 0.07f, P);
        } else if (mode == Mode.ERROR) {
            // Small wavy, unhappy mouth.
            paint(Paint.Style.STROKE, INK);
            P.setStrokeWidth(Math.max(1.4f, r * 0.03f));
            PATH_A.reset();
            PATH_A.moveTo(cx - r * 0.16f, cy + r * 0.68f);
            PATH_A.quadTo(cx - r * 0.08f, cy + r * 0.62f,
                    cx, cy + r * 0.68f);
            PATH_A.quadTo(cx + r * 0.08f, cy + r * 0.74f,
                    cx + r * 0.16f, cy + r * 0.68f);
            canvas.drawPath(PATH_A, P);
        } else if (mode == Mode.CELEBRATE) {
            // Open happy smile with tongue.
            PATH_A.reset();
            PATH_A.moveTo(cx - r * 0.22f, cy + r * 0.57f);
            PATH_A.quadTo(cx, cy + r * 0.92f,
                    cx + r * 0.22f, cy + r * 0.57f);
            PATH_A.quadTo(cx, cy + r * 0.70f,
                    cx - r * 0.22f, cy + r * 0.57f);
            PATH_A.close();
            paint(Paint.Style.FILL, BROWN_DARK);
            canvas.drawPath(PATH_A, P);
            canvas.save();
            canvas.clipPath(PATH_A);
            paint(Paint.Style.FILL, BROWN_LIGHT);
            RECT.set(cx - r * 0.13f, cy + r * 0.70f,
                    cx + r * 0.13f, cy + r * 0.90f);
            canvas.drawOval(RECT, P);
            canvas.restore();
            paint(Paint.Style.STROKE, INK);
            P.setStrokeWidth(Math.max(1.2f, r * 0.024f));
            canvas.drawPath(PATH_A, P);
        } else {
            // Tiny cute smile: two small soft curves.
            paint(Paint.Style.STROKE, INK);
            P.setStrokeWidth(Math.max(1.4f, r * 0.03f));
            for (int s = -1; s <= 1; s += 2) {
                PATH_A.reset();
                PATH_A.moveTo(cx, cy + r * 0.575f);
                PATH_A.quadTo(cx + s * r * 0.09f, cy + r * 0.69f,
                        cx + s * r * 0.185f, cy + r * 0.625f);
                canvas.drawPath(PATH_A, P);
            }
        }
    }

    // ----------------------------------------------------------- scarf

    private static void drawScarf(Canvas canvas, float cx, float cy,
                                  float r) {
        // Hanging tail first, so the wrap band covers its top.
        PATH_B.reset();
        PATH_B.moveTo(cx + r * 0.36f, cy + r * 1.08f);
        PATH_B.lineTo(cx + r * 0.78f, cy + r * 1.04f);
        PATH_B.lineTo(cx + r * 0.72f, cy + r * 1.50f);
        // Fringed bottom edge.
        PATH_B.lineTo(cx + r * 0.63f, cy + r * 1.42f);
        PATH_B.lineTo(cx + r * 0.55f, cy + r * 1.52f);
        PATH_B.lineTo(cx + r * 0.46f, cy + r * 1.43f);
        PATH_B.lineTo(cx + r * 0.38f, cy + r * 1.50f);
        PATH_B.close();
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(gTail);
        canvas.drawPath(PATH_B, P);
        P.setShader(null);
        canvas.save();
        canvas.clipPath(PATH_B);
        // Woven stripes across the tail.
        paint(Paint.Style.FILL, Color.argb(120, 176, 122, 79));
        canvas.drawRect(cx + r * 0.30f, cy + r * 1.24f,
                cx + r * 0.85f, cy + r * 1.31f, P);
        paint(Paint.Style.FILL, Color.argb(110, 78, 46, 27));
        canvas.drawRect(cx + r * 0.30f, cy + r * 1.35f,
                cx + r * 0.85f, cy + r * 1.40f, P);
        // Fold shadow down the middle.
        paint(Paint.Style.STROKE, Color.argb(90, 78, 46, 27));
        P.setStrokeWidth(r * 0.05f);
        canvas.drawLine(cx + r * 0.57f, cy + r * 1.06f,
                cx + r * 0.55f, cy + r * 1.48f, P);
        canvas.restore();
        paint(Paint.Style.STROKE, Color.argb(170, 78, 46, 27));
        P.setStrokeWidth(Math.max(1f, r * 0.018f));
        canvas.drawPath(PATH_B, P);

        // Wrap band, dipping under the chin.
        PATH_A.reset();
        PATH_A.moveTo(cx - r * 0.90f, cy + r * 0.78f);
        PATH_A.quadTo(cx, cy + r * 1.04f,
                cx + r * 0.90f, cy + r * 0.78f);
        PATH_A.quadTo(cx + r * 0.92f, cy + r * 1.02f,
                cx + r * 0.84f, cy + r * 1.14f);
        PATH_A.quadTo(cx, cy + r * 1.38f,
                cx - r * 0.84f, cy + r * 1.14f);
        PATH_A.quadTo(cx - r * 0.92f, cy + r * 1.02f,
                cx - r * 0.90f, cy + r * 0.78f);
        PATH_A.close();
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(gScarf);
        canvas.drawPath(PATH_A, P);
        P.setShader(null);

        canvas.save();
        canvas.clipPath(PATH_A);
        // Fold shadows curving with the wrap.
        paint(Paint.Style.STROKE, Color.argb(95, 78, 46, 27));
        P.setStrokeWidth(r * 0.045f);
        for (int i = -2; i <= 2; i++) {
            if (i == 0) continue;
            float fx = cx + i * r * 0.34f;
            PATH_B.reset();
            PATH_B.moveTo(fx, cy + r * 0.80f);
            PATH_B.quadTo(fx + i * r * 0.03f, cy + r * 1.05f,
                    fx, cy + r * 1.30f);
            canvas.drawPath(PATH_B, P);
        }
        // Knit texture: rows of small chevrons.
        paint(Paint.Style.STROKE,
                Color.argb(85, 214, 170, 128));
        P.setStrokeWidth(Math.max(1f, r * 0.018f));
        for (int row = 0; row < 3; row++) {
            float ky = cy + r * (0.94f + row * 0.13f);
            for (int i = -5; i <= 5; i++) {
                float kx = cx + i * r * 0.16f
                        + (row % 2) * r * 0.08f;
                float dip = r * 0.045f
                        * (1f - Math.abs(i) / 6f);
                canvas.drawLine(kx - r * 0.045f, ky + dip,
                        kx, ky + dip + r * 0.045f, P);
                canvas.drawLine(kx, ky + dip + r * 0.045f,
                        kx + r * 0.045f, ky + dip, P);
            }
        }
        // Top edge light, bottom edge shade.
        paint(Paint.Style.STROKE,
                Color.argb(130, 214, 170, 128));
        P.setStrokeWidth(r * 0.035f);
        PATH_B.reset();
        PATH_B.moveTo(cx - r * 0.90f, cy + r * 0.78f);
        PATH_B.quadTo(cx, cy + r * 1.04f,
                cx + r * 0.90f, cy + r * 0.78f);
        canvas.drawPath(PATH_B, P);
        paint(Paint.Style.STROKE, Color.argb(110, 78, 46, 27));
        PATH_B.reset();
        PATH_B.moveTo(cx - r * 0.84f, cy + r * 1.14f);
        PATH_B.quadTo(cx, cy + r * 1.38f,
                cx + r * 0.84f, cy + r * 1.14f);
        canvas.drawPath(PATH_B, P);
        canvas.restore();

        paint(Paint.Style.STROKE, Color.argb(190, 78, 46, 27));
        P.setStrokeWidth(Math.max(1.2f, r * 0.02f));
        canvas.drawPath(PATH_A, P);

        // "7" badge pinned on the left of the scarf.
        float badgeR = r * 0.215f;
        float badgeX = cx - r * 0.47f;
        float badgeY = cy + r * 1.03f;
        paint(Paint.Style.FILL, Color.argb(70, 20, 20, 20));
        canvas.drawCircle(badgeX + r * 0.02f,
                badgeY + r * 0.03f, badgeR, P);
        paint(Paint.Style.FILL, Color.WHITE);
        P.setShader(gBadge);
        canvas.drawCircle(badgeX, badgeY, badgeR, P);
        P.setShader(null);
        paint(Paint.Style.STROKE, BROWN_DARK);
        P.setStrokeWidth(Math.max(1.4f, r * 0.032f));
        canvas.drawCircle(badgeX, badgeY, badgeR, P);
        // Stitched inner ring.
        paint(Paint.Style.STROKE, Color.argb(120, 122, 74, 43));
        P.setStrokeWidth(Math.max(1f, r * 0.014f));
        canvas.drawCircle(badgeX, badgeY, badgeR * 0.82f, P);
        TEXT_P.setColor(BROWN_DARK);
        TEXT_P.setTextAlign(Paint.Align.CENTER);
        TEXT_P.setTypeface(Typeface.DEFAULT_BOLD);
        TEXT_P.setTextSize(badgeR * 1.3f);
        TEXT_P.getFontMetrics(FM);
        canvas.drawText("7", badgeX,
                badgeY - (FM.ascent + FM.descent) / 2f, TEXT_P);
        // Pin shine.
        paint(Paint.Style.FILL, Color.argb(150, 255, 255, 255));
        canvas.drawCircle(badgeX - badgeR * 0.38f,
                badgeY - badgeR * 0.42f, badgeR * 0.16f, P);
    }

    // ---------------------------------------------------------- extras

    private static void drawExtras(Canvas canvas, RectF box,
                                   float cx, float cy, float r,
                                   float unit, Mode mode,
                                   float phase) {
        if (mode == Mode.THINKING) {
            for (int i = 0; i < 3; i++) {
                float lift = (float) Math.max(0,
                        Math.sin(phase * Math.PI * 2 - i * 0.9f));
                float dx = cx + (i - 1) * unit * 0.09f;
                float dy = box.top + box.height() * 0.055f
                        - lift * unit * 0.02f;
                float dr = unit * 0.022f + lift * unit * 0.008f;
                paint(Paint.Style.FILL,
                        i == 1 ? BROWN : SILVER_DARK);
                canvas.drawCircle(dx, dy, dr, P);
                paint(Paint.Style.FILL,
                        Color.argb(180, 255, 255, 255));
                canvas.drawCircle(dx - dr * 0.35f, dy - dr * 0.35f,
                        dr * 0.32f, P);
            }
        } else if (mode == Mode.WAITING) {
            float pulse = 0.5f + 0.5f
                    * (float) Math.sin(phase * Math.PI * 2);
            float ax = cx + r * 1.08f;
            float ay = box.top + box.height() * 0.16f;
            float ar = unit * (0.045f + pulse * 0.012f);
            paint(Paint.Style.FILL, BROWN);
            canvas.drawCircle(ax, ay, ar, P);
            paint(Paint.Style.STROKE, Color.WHITE);
            P.setStrokeWidth(Math.max(1.2f, unit * 0.008f));
            canvas.drawCircle(ax, ay, ar, P);
            TEXT_P.setColor(Color.WHITE);
            TEXT_P.setTextAlign(Paint.Align.CENTER);
            TEXT_P.setTypeface(Typeface.DEFAULT_BOLD);
            TEXT_P.setTextSize(unit * 0.07f);
            TEXT_P.getFontMetrics(FM);
            canvas.drawText("!", ax,
                    ay - (FM.ascent + FM.descent) / 2f, TEXT_P);
        } else if (mode == Mode.CELEBRATE) {
            for (int i = 0; i < 7; i++) {
                double ang = Math.toRadians(i * 360.0 / 7 - 90);
                float dist = unit * (0.40f + 0.05f
                        * (float) Math.sin(phase * Math.PI * 4 + i));
                float x = cx + (float) Math.cos(ang) * dist;
                float y = box.centerY()
                        + (float) Math.sin(ang) * dist * 0.9f;
                paint(Paint.Style.FILL, CONFETTI[i]);
                if (i % 2 == 0) {
                    canvas.save();
                    canvas.rotate(i * 37 + phase * 180, x, y);
                    canvas.drawRect(x - unit * 0.018f,
                            y - unit * 0.008f,
                            x + unit * 0.018f,
                            y + unit * 0.008f, P);
                    canvas.restore();
                } else {
                    canvas.drawCircle(x, y, unit * 0.013f, P);
                }
            }
        }
    }

    // ---------------------------------------------------------- helpers

    private static void paint(Paint.Style style, int color) {
        P.setShader(null);
        P.setStyle(style);
        P.setColor(color);
        P.setStrokeCap(Paint.Cap.ROUND);
        P.setStrokeJoin(Paint.Join.ROUND);
    }

    private static void ensureGradients(float cx, float cy, float r) {
        if (Math.abs(cx - gradCx) < 0.5f
                && Math.abs(cy - gradCy) < 0.5f
                && Math.abs(r - gradR) < 0.5f) {
            return;
        }
        gradCx = cx;
        gradCy = cy;
        gradR = r;
        // Fur: bright crown fading to deeper silver at the edges.
        gHead = new RadialGradient(cx - r * 0.30f, cy - r * 0.55f,
                r * 1.55f,
                new int[]{CREAM, SILVER_LIGHT, SILVER, FUR_MID},
                new float[]{0f, 0.45f, 0.78f, 1f},
                Shader.TileMode.CLAMP);
        // Ears: deep silver tip down to mid silver base.
        gEarL = new LinearGradient(cx - r * 0.79f, cy - r * 1.34f,
                cx - r * 0.45f, cy - r * 0.35f,
                new int[]{SILVER_DARK, FUR_MID, SILVER},
                null, Shader.TileMode.CLAMP);
        gEarR = new LinearGradient(cx + r * 0.79f, cy - r * 1.34f,
                cx + r * 0.45f, cy - r * 0.35f,
                new int[]{SILVER_DARK, FUR_MID, SILVER},
                null, Shader.TileMode.CLAMP);
        gInnerEar = new LinearGradient(cx, cy - r * 1.15f,
                cx, cy - r * 0.42f,
                new int[]{BROWN, BROWN_LIGHT, CREAM},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP);
        gMuzzle = new RadialGradient(cx, cy + r * 0.38f, r * 0.62f,
                new int[]{Color.WHITE, CREAM, 0xFFE9E2D6},
                new float[]{0f, 0.65f, 1f},
                Shader.TileMode.CLAMP);
        gNose = new RadialGradient(cx - r * 0.05f, cy + r * 0.28f,
                r * 0.30f,
                new int[]{0xFF5A4232, INK, BLACK},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP);
        gScarf = new LinearGradient(cx, cy + r * 0.78f,
                cx, cy + r * 1.34f,
                new int[]{BROWN_LIGHT, BROWN, BROWN_DARK},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP);
        gTail = new LinearGradient(cx + r * 0.55f, cy + r * 1.04f,
                cx + r * 0.55f, cy + r * 1.52f,
                new int[]{BROWN, BROWN_DARK},
                null, Shader.TileMode.CLAMP);
        gShadow = new RadialGradient(cx, cy + r * 1.48f, r * 0.95f,
                new int[]{Color.argb(95, 20, 20, 20),
                        Color.argb(0, 20, 20, 20)},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP);
        gBadge = new RadialGradient(cx - r * 0.55f, cy + r * 0.94f,
                r * 0.34f,
                new int[]{Color.WHITE, SILVER_LIGHT, SILVER},
                new float[]{0f, 0.6f, 1f},
                Shader.TileMode.CLAMP);
    }
}

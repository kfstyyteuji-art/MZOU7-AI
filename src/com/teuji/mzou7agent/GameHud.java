package com.teuji.mzou7agent;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;

/**
 * v12 game HUD: while playing, the seven arrows hide and these
 * indicators show what the agent is doing instead — a target ring
 * on the visible point it acts on, a short direction line, an
 * action badge ("أسرّع", "أنعطف يميناً", "أنتظر"), a confidence
 * bar, and a tappable stop dot. Indicators only ever mark what is
 * visible on screen; nothing hidden is ever pointed at.
 */
final class GameHud {

    interface StopListener {
        void onStopTapped();
    }

    private final Context context;
    private final WindowManager wm;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final StopListener stopListener;

    private HudView hudView;
    private Button stopButton;
    private boolean showing = false;

    GameHud(Context context, StopListener stopListener) {
        this.context = context.getApplicationContext();
        this.wm = (WindowManager) this.context.getSystemService(
                Context.WINDOW_SERVICE);
        this.stopListener = stopListener;
    }

    private int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    void show() {
        handler.post(new Runnable() {
            @Override public void run() {
                if (showing) return;
                try {
                    hudView = new HudView(context);
                    WindowManager.LayoutParams p =
                            new WindowManager.LayoutParams(
                                    WindowManager.LayoutParams.MATCH_PARENT,
                                    WindowManager.LayoutParams.MATCH_PARENT,
                                    overlayType(),
                                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                            | WindowManager.LayoutParams
                                                    .FLAG_NOT_TOUCHABLE
                                            | WindowManager.LayoutParams
                                                    .FLAG_LAYOUT_IN_SCREEN,
                                    PixelFormat.TRANSLUCENT);
                    p.gravity = Gravity.TOP | Gravity.START;
                    wm.addView(hudView, p);

                    stopButton = new Button(context);
                    stopButton.setText("إيقاف");
                    stopButton.setTextSize(16);
                    stopButton.setTextColor(Color.WHITE);
                    stopButton.setBackground(Ui.roundedStroke(
                            Color.argb(230, 78, 46, 27),
                            Color.WHITE, 1, 999, context));
                    stopButton.setContentDescription("إيقاف اللعب");
                    stopButton.setOnClickListener(
                            new View.OnClickListener() {
                                @Override public void onClick(View v) {
                                    if (stopListener != null) {
                                        stopListener.onStopTapped();
                                    }
                                }
                            });
                    int size = Ui.dp(context, 48);
                    WindowManager.LayoutParams sp =
                            new WindowManager.LayoutParams(size, size,
                                    overlayType(),
                                    WindowManager.LayoutParams
                                            .FLAG_NOT_FOCUSABLE,
                                    PixelFormat.TRANSLUCENT);
                    sp.gravity = Gravity.TOP | Gravity.END;
                    sp.x = Ui.dp(context, 10);
                    sp.y = Ui.dp(context, 54);
                    wm.addView(stopButton, sp);
                    showing = true;
                } catch (Exception e) {
                    showing = false;
                }
            }
        });
    }

    /** action fractions are 0..1 of the screen. */
    void update(final GameEngine.Action action, final String gameLabel) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (hudView != null) {
                    hudView.setAction(action, gameLabel);
                }
            }
        });
    }

    void hide() {
        handler.post(new Runnable() {
            @Override public void run() {
                hideNow();
            }
        });
    }

    void destroy() {
        hideNow();
    }

    private void hideNow() {
        if (hudView != null) {
            try { wm.removeView(hudView); } catch (Exception ignored) {}
            hudView = null;
        }
        if (stopButton != null) {
            try { wm.removeView(stopButton); } catch (Exception ignored) {}
            stopButton = null;
        }
        showing = false;
    }

    boolean isShowing() {
        return showing;
    }

    private static final class HudView extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint barFg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private GameEngine.Action action;
        private String gameLabel = "";

        HudView(Context context) {
            super(context);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(Ui.dp(context, 3));
            ring.setColor(Ui.CYAN);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(Ui.dp(context, 3));
            line.setColor(Ui.ACCENT2);
            badgeBg.setColor(Color.argb(225, 20, 20, 20));
            badgeText.setColor(Color.WHITE);
            badgeText.setTextSize(Ui.dp(context, 15));
            badgeText.setFakeBoldText(true);
            barBg.setColor(Color.argb(160, 255, 255, 255));
            barFg.setColor(0xFFB07A4F);
        }

        void setAction(GameEngine.Action a, String label) {
            action = a;
            gameLabel = label == null ? "" : label;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (action == null) return;
            int w = getWidth();
            int h = getHeight();
            float tx = action.x1 * w;
            float ty = action.y1 * h;
            float r = Ui.dp(getContext(), 30);
            // Target ring on the visible point being acted on.
            canvas.drawCircle(tx, ty, r, ring);
            canvas.drawCircle(tx, ty, r * 0.45f, ring);
            // Short direction line toward the gesture end / heading.
            float ex = action.x2 * w;
            float ey = action.y2 * h;
            if (Math.abs(ex - tx) + Math.abs(ey - ty) > 8) {
                canvas.drawLine(tx, ty, ex, ey, line);
                canvas.drawCircle(ex, ey, Ui.dp(getContext(), 6), line);
            }
            // Action badge, top centre, never covering game centre.
            String text = "🎮 " + (gameLabel.isEmpty() ? "" : gameLabel
                    + " — ") + action.labelAr;
            float tw = badgeText.measureText(text);
            float pad = Ui.dp(getContext(), 14);
            float bw = tw + pad * 2;
            float bh = Ui.dp(getContext(), 40);
            float bx = (w - bw) / 2f;
            float by = Ui.dp(getContext(), 10);
            canvas.drawRoundRect(bx, by, bx + bw, by + bh,
                    bh / 2f, bh / 2f, badgeBg);
            canvas.drawText(text, bx + pad,
                    by + bh / 2f + badgeText.getTextSize() * 0.36f,
                    badgeText);
            // Confidence bar under the badge.
            float barW = Ui.dp(getContext(), 140);
            float barX = (w - barW) / 2f;
            float barY = by + bh + Ui.dp(getContext(), 6);
            float barH = Ui.dp(getContext(), 6);
            canvas.drawRoundRect(barX, barY, barX + barW, barY + barH,
                    barH / 2f, barH / 2f, barBg);
            double conf = Math.max(0, Math.min(1, action.confidence));
            canvas.drawRoundRect(barX, barY,
                    barX + (float) (barW * conf), barY + barH,
                    barH / 2f, barH / 2f, barFg);
        }
    }
}

package sk.vision.assistant;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Visible Pilot cursor + status capsule (v2.7).
 *  Shown ONLY while a Pilot task runs and ONLY when Používateľ granted
 *  "display over other apps" (SYSTEM_ALERT_WINDOW) himself in system
 *  settings. Without that permission nothing is drawn here — the
 *  runner falls back to an ongoing notification plus the floating
 *  accessibility STOP button. The cursor moves to the target before
 *  the click and ripples on click, so every action is visible;
 *  there are no hidden actions. The capsule shows the current step
 *  and a STOP button. Everything disappears when the task ends. */
public final class PilotOverlay {
    private PilotOverlay() {}

    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static WindowManager wm;
    private static LinearLayout capsule;
    private static TextView capsuleText;
    private static CursorView cursor;
    private static WindowManager.LayoutParams cursorLp;
    private static Runnable stopCallback;
    private static int cursorX = -1, cursorY = -1;

    public static boolean canShow(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    public static boolean isShowing() { return capsule != null; }

    /** Show capsule + cursor. Returns false when overlay permission
     *  is missing (caller uses notification + STOP fallback). */
    public static boolean show(Context ctx, Runnable onStop) {
        if (!canShow(ctx)) return false;
        stopCallback = onStop;
        if (capsule != null) return true;
        try {
            wm = (WindowManager) ctx.getSystemService(
                    Context.WINDOW_SERVICE);
            if (wm == null) return false;
            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            capsule = new LinearLayout(ctx);
            capsule.setOrientation(LinearLayout.HORIZONTAL);
            capsule.setGravity(Gravity.CENTER_VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xE60B1B2A);
            bg.setCornerRadius(48f);
            bg.setStroke(3, 0xFF19D3FF);
            capsule.setBackground(bg);
            capsule.setPadding(36, 18, 18, 18);
            capsuleText = new TextView(ctx);
            capsuleText.setTextColor(Color.WHITE);
            capsuleText.setTextSize(14);
            capsuleText.setMaxLines(2);
            capsule.addView(capsuleText,
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT));
            Button stop = new Button(ctx);
            stop.setText("■ STOP");
            stop.setTextColor(Color.WHITE);
            stop.setBackgroundColor(0xFFC62828);
            stop.setOnClickListener(v -> {
                Runnable cb = stopCallback;
                hide();
                if (cb != null) cb.run();
            });
            LinearLayout.LayoutParams stopLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            stopLp.leftMargin = 24;
            capsule.addView(stop, stopLp);

            WindowManager.LayoutParams capLp =
                    new WindowManager.LayoutParams(
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            type,
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                            PixelFormat.TRANSLUCENT);
            capLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            capLp.y = 90;
            wm.addView(capsule, capLp);

            cursor = new CursorView(ctx);
            int size = 120;
            cursorLp = new WindowManager.LayoutParams(size, size, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT);
            cursorLp.gravity = Gravity.TOP | Gravity.START;
            android.util.DisplayMetrics dm =
                    ctx.getResources().getDisplayMetrics();
            cursorX = dm.widthPixels / 2;
            cursorY = dm.heightPixels / 2;
            cursorLp.x = cursorX - size / 2;
            cursorLp.y = cursorY - size / 2;
            wm.addView(cursor, cursorLp);
            return true;
        } catch (Exception e) {
            hide();
            return false;
        }
    }

    public static void update(String text) {
        UI.post(() -> {
            if (capsuleText != null) capsuleText.setText(text);
        });
    }

    /** Animate the cursor to the target, then run onArrived (the
     *  click itself) with a ripple. Without overlay, runs at once. */
    public static void moveCursorTo(int x, int y, Runnable onArrived) {
        if (cursor == null || wm == null || x <= 0 || y <= 0) {
            if (onArrived != null) onArrived.run();
            return;
        }
        final int fromX = cursorX, fromY = cursorY;
        final long start = System.currentTimeMillis();
        final long duration = 420;
        UI.post(new Runnable() {
            @Override public void run() {
                if (cursor == null || wm == null) {
                    if (onArrived != null) onArrived.run();
                    return;
                }
                float t = Math.min(1f,
                        (System.currentTimeMillis() - start)
                                / (float) duration);
                float e = 1f - (1f - t) * (1f - t);
                cursorX = Math.round(fromX + (x - fromX) * e);
                cursorY = Math.round(fromY + (y - fromY) * e);
                cursorLp.x = cursorX - 60;
                cursorLp.y = cursorY - 60;
                try { wm.updateViewLayout(cursor, cursorLp); }
                catch (Exception ignored) {}
                if (t < 1f) {
                    UI.postDelayed(this, 16);
                } else {
                    cursor.ripple();
                    if (onArrived != null) {
                        UI.postDelayed(onArrived, 160);
                    }
                }
            }
        });
    }

    public static void hide() {
        UI.post(() -> {
            try {
                if (wm != null && capsule != null) wm.removeView(capsule);
            } catch (Exception ignored) {}
            try {
                if (wm != null && cursor != null) wm.removeView(cursor);
            } catch (Exception ignored) {}
            capsule = null;
            capsuleText = null;
            cursor = null;
            cursorLp = null;
            stopCallback = null;
        });
    }

    /** Ring cursor with click ripple. */
    static final class CursorView extends View {
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long rippleStart = 0;

        CursorView(Context ctx) {
            super(ctx);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(7f);
            ring.setColor(0xFF19D3FF);
            dot.setStyle(Paint.Style.FILL);
            dot.setColor(0xFFFFFFFF);
        }

        void ripple() {
            rippleStart = System.currentTimeMillis();
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            c.drawCircle(cx, cy, 30f, ring);
            c.drawCircle(cx, cy, 7f, dot);
            if (rippleStart > 0) {
                float t = (System.currentTimeMillis() - rippleStart)
                        / 380f;
                if (t < 1f) {
                    Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
                    rp.setStyle(Paint.Style.STROKE);
                    rp.setStrokeWidth(6f);
                    rp.setColor(0xFF19D3FF);
                    rp.setAlpha(Math.round(255 * (1f - t)));
                    c.drawCircle(cx, cy, 30f + 28f * t, rp);
                    postInvalidateDelayed(16);
                } else {
                    rippleStart = 0;
                }
            }
        }
    }
}

package sk.vision.assistant;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Animated HUD core drawn with Canvas: segmented rings, radar sweep,
 *  battery arc and a voice line that reacts to the assistant state.
 *  Original artwork, no external assets. */
public final class HudView extends View {
    public static final int IDLE = 0, LISTENING = 1, THINKING = 2, SPEAKING = 3;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent = Color.rgb(0, 229, 255);
    private int accent2 = Color.rgb(0, 229, 255);
    private int state = IDLE;
    private float battery = -1f; // 0..1, -1 unknown
    private long start = System.currentTimeMillis();
    private boolean running = true;

    public HudView(Context c) {
        super(c);
        setBackgroundColor(Color.TRANSPARENT);
    }

    public void setAccent(boolean cyan) {
        if (cyan) { accent = Color.rgb(0, 229, 255); accent2 = Color.rgb(64, 140, 255); }
        else { accent = Color.rgb(255, 64, 48); accent2 = Color.rgb(255, 140, 60); }
        invalidate();
    }

    public void setState(int s) { state = s; invalidate(); }
    public int getState() { return state; }
    public void setBattery(float f) { battery = f; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        postInvalidateOnAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    private int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - 8f;
        if (r <= 10) return;
        long now = System.currentTimeMillis();
        float t = (now - start) / 1000f;

        float speed = state == LISTENING ? 1.6f : state == THINKING ? 2.6f
                : state == SPEAKING ? 1.2f : 0.45f;
        float pulse = 1f + 0.02f * (float) Math.sin(t * (state == IDLE ? 1.6 : 5.0));

        // backdrop grid circles
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 1; i <= 3; i++) {
            paint.setColor(withAlpha(accent, 26));
            paint.setStrokeWidth(1f);
            cv.drawCircle(cx, cy, r * i / 3f, paint);
        }
        // cross lines
        paint.setColor(withAlpha(accent, 34));
        cv.drawLine(cx - r, cy, cx + r, cy, paint);
        cv.drawLine(cx, cy - r, cx, cy + r, paint);

        // radar sweep
        float sweep = (t * 55f * speed) % 360f;
        paint.setStyle(Paint.Style.FILL);
        RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
        for (int i = 0; i < 28; i++) {
            paint.setColor(withAlpha(accent, (int) (70 * (1f - i / 28f))));
            cv.drawArc(oval, sweep - i * 1.6f, 1.6f, true, paint);
        }

        // outer segmented ring (rotates slowly)
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(3f, r * 0.045f));
        float rot = t * 14f * speed;
        for (int i = 0; i < 36; i++) {
            paint.setColor(withAlpha(i % 6 == 0 ? accent2 : accent, i % 6 == 0 ? 220 : 150));
            float rr = r * 0.97f;
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                    rot + i * 10f, 6.5f, false, paint);
        }

        // battery arc
        if (battery >= 0) {
            float rr = r * 0.86f;
            paint.setStrokeWidth(Math.max(4f, r * 0.06f));
            paint.setColor(withAlpha(Color.WHITE, 40));
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr), -90, 360, false, paint);
            paint.setColor(battery < 0.2f ? Color.rgb(255, 170, 0) : accent2);
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                    -90, 360f * battery, false, paint);
        }

        // inner counter-rotating ring with ticks
        float rr2 = r * 0.70f * pulse;
        paint.setStrokeWidth(Math.max(2f, r * 0.03f));
        float rot2 = -t * 22f * speed;
        for (int i = 0; i < 24; i++) {
            paint.setColor(withAlpha(accent, 190));
            cv.drawArc(new RectF(cx - rr2, cy - rr2, cx + rr2, cy + rr2),
                    rot2 + i * 15f, 9f, false, paint);
        }

        // core disc
        float core = r * 0.46f * pulse;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(24, 4, 6));
        cv.drawCircle(cx, cy, core, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, r * 0.025f));
        paint.setColor(accent);
        cv.drawCircle(cx, cy, core, paint);
        paint.setColor(withAlpha(accent, 90));
        cv.drawCircle(cx, cy, core * 0.78f, paint);

        // eyes (angled slits)
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(state == IDLE ? withAlpha(accent, 200) : Color.rgb(255, 220, 220));
        float ew = core * 0.34f, eh = core * 0.10f;
        float ey = cy - core * 0.22f;
        drawEye(cv, cx - core * 0.42f, ey, ew, eh, true);
        drawEye(cv, cx + core * 0.42f, ey, ew, eh, false);

        // mouth / voice line
        float my = cy + core * 0.34f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, r * 0.022f));
        paint.setColor(accent2);
        float half = core * 0.55f;
        float prevX = cx - half, prevY = my;
        for (int i = 1; i <= 40; i++) {
            float x = cx - half + (2 * half) * i / 40f;
            float amp;
            if (state == SPEAKING) amp = core * 0.16f * (float) Math.sin(t * 13 + i * 0.7)
                    * (float) Math.sin(Math.PI * i / 40f);
            else if (state == LISTENING) amp = core * 0.10f * (float) Math.sin(t * 9 + i * 0.5)
                    * (float) Math.sin(Math.PI * i / 40f);
            else if (state == THINKING) amp = core * 0.05f * (float) Math.sin(t * 16 + i * 1.1);
            else amp = core * 0.015f * (float) Math.sin(t * 2 + i * 0.4);
            float y = my + amp;
            cv.drawLine(prevX, prevY, x, y, paint);
            prevX = x; prevY = y;
        }

        // state label under core handled by activity; keep animating
        if (running) postInvalidateOnAnimation();
    }

    private void drawEye(Canvas cv, float cx, float cy, float w, float h, boolean left) {
        android.graphics.Path path = new android.graphics.Path();
        float tilt = h * 1.6f;
        if (left) {
            path.moveTo(cx - w / 2, cy - tilt);
            path.lineTo(cx + w / 2, cy + tilt * 0.4f);
            path.lineTo(cx + w / 2, cy + tilt * 0.4f + h);
            path.lineTo(cx - w / 2, cy - tilt + h);
        } else {
            path.moveTo(cx + w / 2, cy - tilt);
            path.lineTo(cx - w / 2, cy + tilt * 0.4f);
            path.lineTo(cx - w / 2, cy + tilt * 0.4f + h);
            path.lineTo(cx + w / 2, cy - tilt + h);
        }
        path.close();
        cv.drawPath(path, paint);
    }
}

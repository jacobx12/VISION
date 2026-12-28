package sk.vision.assistant;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

/** Small live HUD graphs: percentage bars + animated activity sparkline. */
public final class GraphView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent = Color.rgb(0, 229, 255);
    private float battery = 0f, ram = 0f, storage = 0f;
    private long start = System.currentTimeMillis();
    private boolean running = true;

    public GraphView(Context c) { super(c); }

    public void setAccent(int color) { accent = color; invalidate(); }
    public void setValues(float battery, float ram, float storage) {
        this.battery = clamp(battery);
        this.ram = clamp(ram);
        this.storage = clamp(storage);
        invalidate();
    }

    private float clamp(float v) { return Math.max(0f, Math.min(1f, v)); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        postInvalidateOnAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float w = getWidth(), h = getHeight();
        if (w < 40 || h < 40) return;
        float t = (System.currentTimeMillis() - start) / 1000f;

        // sparkline (core activity)
        float graphH = h * 0.52f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(Color.argb(50, Color.red(accent), Color.green(accent), Color.blue(accent)));
        for (int i = 1; i <= 3; i++) {
            float y = graphH * i / 4f;
            cv.drawLine(0, y, w, y, paint);
        }
        paint.setStrokeWidth(2.5f);
        paint.setColor(accent);
        float prevX = 0, prevY = graphH / 2;
        int points = 60;
        for (int i = 1; i <= points; i++) {
            float x = w * i / points;
            float v = 0.5f
                    + 0.28f * (float) Math.sin(t * 1.7 + i * 0.35)
                    + 0.14f * (float) Math.sin(t * 3.9 + i * 0.9)
                    + 0.08f * (float) Math.sin(t * 8.0 + i * 2.1);
            float y = graphH * (1f - clamp(v));
            cv.drawLine(prevX, prevY, x, y, paint);
            prevX = x; prevY = y;
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(36, Color.red(accent), Color.green(accent), Color.blue(accent)));
        android.graphics.Path fill = new android.graphics.Path();
        fill.moveTo(0, graphH);
        for (int i = 0; i <= points; i++) {
            float x = w * i / points;
            float v = 0.5f
                    + 0.28f * (float) Math.sin(t * 1.7 + i * 0.35)
                    + 0.14f * (float) Math.sin(t * 3.9 + i * 0.9)
                    + 0.08f * (float) Math.sin(t * 8.0 + i * 2.1);
            fill.lineTo(x, graphH * (1f - clamp(v)));
        }
        fill.lineTo(w, graphH);
        fill.close();
        cv.drawPath(fill, paint);

        // bars
        String[] labels = {"BAT", "RAM", "DISK"};
        float[] values = {battery, ram, storage};
        float barTop = graphH + h * 0.10f;
        float barH = h * 0.075f;
        float gap = h * 0.055f;
        paint.setTextSize(h * 0.085f);
        for (int i = 0; i < 3; i++) {
            float y = barTop + i * (barH + gap);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.rgb(140, 160, 175));
            cv.drawText(labels[i], 0, y + barH * 0.85f, paint);
            float x0 = w * 0.14f, x1 = w * 0.86f;
            paint.setColor(Color.argb(60, 255, 255, 255));
            cv.drawRect(x0, y, x1, y + barH, paint);
            paint.setColor(values[i] > 0.9f ? Color.rgb(255, 170, 0) : accent);
            cv.drawRect(x0, y, x0 + (x1 - x0) * values[i], y + barH, paint);
            paint.setColor(Color.rgb(232, 240, 246));
            cv.drawText(Math.round(values[i] * 100) + "%", w * 0.88f, y + barH * 0.85f, paint);
        }
        if (running) postInvalidateOnAnimation();
    }
}

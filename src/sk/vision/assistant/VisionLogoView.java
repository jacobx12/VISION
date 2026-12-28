package sk.vision.assistant;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.LinearGradient;
import android.graphics.Color;
import android.view.View;

/** Lightweight vector-like VISION brand mark drawn natively at any density. */
public final class VisionLogoView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path v = new Path();
    private final RectF oval = new RectF();

    public VisionLogoView(Context context) {
        super(context);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setContentDescription("VISION logo");
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) * 0.43f;

        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.rgb(6, 18, 32));
        canvas.drawCircle(cx, cy, r * 1.05f, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, r * 0.045f));
        p.setColor(Color.argb(110, 31, 153, 222));
        canvas.drawCircle(cx, cy, r * 0.91f, p);

        p.setStrokeWidth(Math.max(1f, r * 0.055f));
        p.setColor(Color.argb(190, 0, 220, 255));
        oval.set(cx - r * 1.02f, cy - r * 0.31f,
                cx + r * 1.02f, cy + r * 0.31f);
        canvas.save();
        canvas.rotate(-24f, cx, cy);
        canvas.drawOval(oval, p);
        canvas.restore();

        v.reset();
        v.moveTo(cx - r * 0.57f, cy - r * 0.48f);
        v.lineTo(cx, cy + r * 0.53f);
        v.lineTo(cx + r * 0.57f, cy - r * 0.48f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(r * 0.19f);
        p.setShader(new LinearGradient(cx, cy - r * 0.55f,
                cx, cy + r * 0.58f,
                new int[]{Color.rgb(180, 251, 255), Color.rgb(0, 183, 255),
                        Color.rgb(47, 105, 255)}, null, Shader.TileMode.CLAMP));
        canvas.drawPath(v, p);
        p.setShader(null);
    }
}

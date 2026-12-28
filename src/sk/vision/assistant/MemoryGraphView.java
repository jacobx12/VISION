package sk.vision.assistant;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Cerebro memory graph: facts as nodes, shared keywords as edges.
 *  Tap a node to hear/see the fact. */
public final class MemoryGraphView extends View {
    public interface OnNodeTap { void onTap(int index); }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<String> facts = new ArrayList<>();
    private int accent = Color.rgb(0, 229, 255);
    private OnNodeTap listener;
    private final List<float[]> positions = new ArrayList<>();

    public MemoryGraphView(Context c) { super(c); }

    public void setFacts(List<String> facts, int accent, OnNodeTap listener) {
        this.facts = facts == null ? new ArrayList<>() : facts;
        this.accent = accent;
        this.listener = listener;
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float w = getWidth(), h = getHeight();
        if (w < 40 || h < 40) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(8, 14, 22));
        cv.drawRect(0, 0, w, h, paint);
        int n = Math.min(facts.size(), 24);
        positions.clear();
        float cx = w / 2f, cy = h / 2f;
        float radius = Math.min(w, h) * 0.38f;
        for (int i = 0; i < n; i++) {
            double angle = 2 * Math.PI * i / Math.max(1, n) - Math.PI / 2;
            float ring = (i % 3 == 2) ? radius * 0.55f : radius;
            positions.add(new float[]{
                    cx + (float) Math.cos(angle) * ring,
                    cy + (float) Math.sin(angle) * ring});
        }
        // edges by shared tokens
        List<Set<String>> tokenSets = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            tokenSets.add(new HashSet<>(Tools.tokens(facts.get(i))));
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.4f);
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                int shared = 0;
                for (String t : tokenSets.get(i)) {
                    if (t.length() >= 4 && tokenSets.get(j).contains(t)) shared++;
                }
                if (shared > 0) {
                    paint.setColor(Color.argb(Math.min(200, 50 + shared * 45),
                            Color.red(accent), Color.green(accent), Color.blue(accent)));
                    cv.drawLine(positions.get(i)[0], positions.get(i)[1],
                            positions.get(j)[0], positions.get(j)[1], paint);
                }
            }
        }
        // centre core
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(accent);
        cv.drawCircle(cx, cy, 10f, paint);
        paint.setColor(Color.argb(70, Color.red(accent), Color.green(accent),
                Color.blue(accent)));
        cv.drawCircle(cx, cy, 22f, paint);
        // nodes + labels
        paint.setTextSize(24f);
        for (int i = 0; i < n; i++) {
            float x = positions.get(i)[0], y = positions.get(i)[1];
            paint.setColor(Color.argb(60, Color.red(accent), Color.green(accent),
                    Color.blue(accent)));
            cv.drawCircle(x, y, 15f, paint);
            paint.setColor(accent);
            cv.drawCircle(x, y, 7f, paint);
            String label = facts.get(i);
            if (label.length() > 16) label = label.substring(0, 16) + "…";
            paint.setColor(Color.rgb(210, 226, 238));
            float tw = paint.measureText(label);
            float tx = Math.max(4, Math.min(w - tw - 4, x - tw / 2f));
            cv.drawText(label, tx, y - 20f, paint);
        }
        if (n == 0) {
            paint.setColor(Color.rgb(140, 160, 175));
            paint.setTextSize(28f);
            String msg = "Pamäť je prázdna";
            cv.drawText(msg, cx - paint.measureText(msg) / 2f, cy + 60f, paint);
        }
    }

    @Override public boolean onTouchEvent(android.view.MotionEvent e) {
        if (e.getAction() == android.view.MotionEvent.ACTION_DOWN
                && listener != null) {
            float best = 60f;
            int bestIdx = -1;
            for (int i = 0; i < positions.size(); i++) {
                float dx = e.getX() - positions.get(i)[0];
                float dy = e.getY() - positions.get(i)[1];
                float d = (float) Math.hypot(dx, dy);
                if (d < best) { best = d; bestIdx = i; }
            }
            if (bestIdx >= 0) {
                listener.onTap(bestIdx);
                return true;
            }
        }
        return super.onTouchEvent(e);
    }
}

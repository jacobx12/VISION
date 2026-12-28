package sk.vision.assistant;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Procedural animated face / Arc Core / Reactor drawn with Canvas.
 *  Original geometry (points, lines, translucent planes) — no external
 *  model or assets. Lip-sync follows the spoken text (vowel shapes),
 *  gaze follows touch, expressions follow the assistant state. */
public final class FaceView extends View {
    public static final int IDLE = 0, LISTENING = 1, THINKING = 2, SPEAKING = 3;
    public static final int ALARM = 4, GAMING = 5, CHILL = 6, SLEEP = 7, ERROR = 8;

    public static final int MODE_BLUE = 3;
    private final VisionBlueCore blueCore = new VisionBlueCore();
    private int blueStyle = 0;
    public void setBlueStyle(int style) { blueStyle = Math.max(0, Math.min(2, style)); invalidate(); }
    public static final int MODE_FACE = 0, MODE_CORE = 1, MODE_REACTOR = 2;
    public static final int FACE_METAL = 0, FACE_JARVIS = 1, FACE_AVATAR = 2;
    public static final int BG_GRID = 0, BG_HEX = 1, BG_STARS = 2, BG_PLAIN = 3;
    public static final int MOTION_FULL = 0, MOTION_CALM = 1, MOTION_STILL = 2;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int accent = Color.rgb(38, 135, 255);
    private int accent2 = Color.rgb(64, 140, 255);
    private int state = IDLE;
    private int mode = MODE_FACE;
    private int faceStyle = FACE_AVATAR;
    private Bitmap avatarUpper, avatarJaw;
    private boolean avatarLoadTried = false;
    private int bgStyle = BG_GRID;
    private int motion = MOTION_FULL;
    private boolean glow = true;
    private boolean scanlines = false;
    private boolean night = false;
    private float battery = -1f;
    private float micLevel = 0f;
    private long start = System.currentTimeMillis();
    private boolean running = true;
    private float bootProgress = 0f;

    // gaze / touch
    private float gazeX = 0f, gazeY = 0f, gazeTX = 0f, gazeTY = 0f;
    private long lastTouchAt = 0;
    // Autonomous micro-behaviour: short glances, head turns and natural pauses.
    private long nextIdleLookAt = System.currentTimeMillis() + 1800;
    private long idleLookUntil = 0;
    private float idleLookX = 0f, idleLookY = 0f;
    private float headRoll = 0f, headBob = 0f, headYaw = 0f, headPitch = 0f;

    // lip-sync
    private String speakText = "";
    private long speakStart = 0;
    private long speakDurMs = 0;
    private int rangeStart = -1, rangeEnd = -1; // from TTS onRangeStart
    private long rangeAt = 0;
    private float mouthOpenSmooth = 0.04f, mouthWideSmooth = 0.7f;
    private float jawSmooth = 0f;
    private float exprBrow = 0f, exprSmile = 0f, exprEyeOpen = 1f;

    // blink
    private long nextBlink = System.currentTimeMillis() + 1800;
    private long blinkStart = 0;

    public FaceView(Context c) {
        super(c);
        setBackgroundColor(Color.TRANSPARENT);
    }

    public void setAccent(boolean cyan) {
        if (cyan) { // Jarvis blue: cyan + deep blue sibling, no stray red
            accent = Color.rgb(38, 135, 255);
            accent2 = Color.rgb(64, 140, 255);
        } else {    // Ultron red: red + warm orange sibling
            accent = Color.rgb(255, 64, 48);
            accent2 = Color.rgb(255, 140, 60);
        }
        invalidate();
    }

    public void setState(int s) { state = s; invalidate(); }
    public int getState() { return state; }
    public void setBattery(float f) { battery = f; }
    public void setMicLevel(float v) { micLevel = Math.max(0f, Math.min(1f, v)); }
    public void setMode(int m) { mode = m; invalidate(); }
    public void setFaceStyle(int f) { faceStyle = f; invalidate(); }
    public int getFaceStyle() { return faceStyle; }
    public void setBgStyle(int b) { bgStyle = b; invalidate(); }
    public void setMotion(int m) { motion = m; invalidate(); }
    public void setGlow(boolean g) { glow = g; invalidate(); }
    public void setScanlines(boolean s) { scanlines = s; invalidate(); }
    public void setNight(boolean n) { night = n; invalidate(); }
    public void startBoot() { bootProgress = 0f; start = System.currentTimeMillis(); }

    /** Feed the text being spoken so the mouth can lip-sync to it. */
    public void speakText(String text, long estDurMs) {
        speakText = text == null ? "" : text;
        speakStart = System.currentTimeMillis();
        speakDurMs = Math.max(400, estDurMs);
    }

    public void stopSpeaking() {
        speakDurMs = 0; speakText = ""; rangeStart = -1; rangeEnd = -1;
    }

    /** Exact character range the TTS engine is speaking right now. */
    public void setSpeakingRange(int start, int end) {
        rangeStart = start; rangeEnd = end;
        rangeAt = System.currentTimeMillis();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        postInvalidateOnAnimation();
    }

    @Override protected void onDetachedFromWindow() {
        running = false;
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float w = getWidth(), h = getHeight();
        if (w > 0 && h > 0) {
            gazeTX = clamp((e.getX() / w - 0.5f) * 2f, -1f, 1f);
            gazeTY = clamp((e.getY() / h - 0.5f) * 2f, -1f, 1f);
            lastTouchAt = System.currentTimeMillis();
        }
        if (e.getAction() == MotionEvent.ACTION_UP) performClick();
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private int withAlpha(int color, int alpha) {
        int a = night ? (int) (alpha * 0.55f) : alpha;
        return Color.argb(Math.max(0, Math.min(255, a)),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    private int dim(int color, float f) {
        if (night) f *= 0.55f;
        return Color.rgb((int) (Color.red(color) * f),
                (int) (Color.green(color) * f), (int) (Color.blue(color) * f));
    }

    /** Mouth openness 0..1 and width factor from current spoken char. */
    private float[] mouthShape(long now, float t) {
        float open = 0.04f, wide = 0.7f;
        if (state == SPEAKING && speakDurMs > 0 && !speakText.isEmpty()) {
            float p = (now - speakStart) / (float) speakDurMs;
            if (p >= 0f && p <= 1.05f) {
                int idx;
                if (rangeStart >= 0 && now - rangeAt < 2500) {
                    // real TTS position: walk inside the spoken range
                    int span = Math.max(1, rangeEnd - rangeStart);
                    float within = Math.min(1f, (now - rangeAt) / (span * 55f));
                    idx = Math.min(speakText.length() - 1,
                            rangeStart + (int) (within * span));
                } else {
                    idx = Math.min(speakText.length() - 1,
                            (int) (Math.min(1f, p) * speakText.length()));
                }
                char ch = Character.toLowerCase(speakText.charAt(idx));
                switch (ch) {
                    case 'a': case 'á': case 'ä': open = 0.95f; wide = 0.75f; break;
                    case 'e': case 'é': open = 0.55f; wide = 1.0f; break;
                    case 'i': case 'í': case 'y': case 'ý': open = 0.32f; wide = 1.05f; break;
                    case 'o': case 'ó': case 'ô': open = 0.8f; wide = 0.45f; break;
                    case 'u': case 'ú': open = 0.55f; wide = 0.35f; break;
                    case 'm': case 'b': case 'p': open = 0.03f; wide = 0.8f; break;
                    case ' ': case '.': case ',': open = 0.08f; wide = 0.7f; break;
                    default: open = 0.42f + 0.18f * (float) Math.sin(t * 17f); wide = 0.8f;
                }
                open *= 0.88f + 0.12f * (float) Math.sin(t * 23f);
                return smoothMouth(clamp(open, 0f, 1f), wide);
            }
        }
        if (state == LISTENING) open = 0.10f + micLevel * 0.25f;
        else if (state == ALARM) open = 0.35f + 0.2f * (float) Math.sin(t * 10f);
        else if (state == CHILL) { open = 0.10f; wide = 0.95f; }
        else if (state == SLEEP) open = 0.03f;
        return smoothMouth(open, wide);
    }

    /** Temporal smoothing so lips/jaw glide instead of snapping per frame. */
    private float[] smoothMouth(float open, float wide) {
        mouthOpenSmooth += (open - mouthOpenSmooth) * 0.45f;
        mouthWideSmooth += (wide - mouthWideSmooth) * 0.35f;
        jawSmooth += (mouthOpenSmooth - jawSmooth) * 0.30f;
        return new float[]{mouthOpenSmooth, mouthWideSmooth};
    }

    private float blinkFactor(long now) {
        if (state == SLEEP) return 0.06f;
        if (now > nextBlink && blinkStart == 0) blinkStart = now;
        if (blinkStart > 0) {
            float p = (now - blinkStart) / 220f;
            if (p >= 1f) {
                blinkStart = 0;
                nextBlink = now + 1600 + (long) (Math.random() * 2800);
                return 1f;
            }
            return 1f - 0.92f * (float) Math.sin(p * Math.PI);
        }
        return 1f;
    }

    @Override protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float r = Math.min(w, h) / 2f - 6f;
        if (r <= 12) return;
        long now = System.currentTimeMillis();
        float t = (now - start) / 1000f;
        if (bootProgress < 1f) bootProgress = Math.min(1f, bootProgress + 0.016f);
        float motionF = motion == MOTION_STILL ? 0.08f : motion == MOTION_CALM ? 0.45f : 1f;

        // Touch takes priority. When untouched, the assistant makes brief,
        // restrained glances instead of staring motionless into the camera.
        if (now - lastTouchAt > 2600) {
            if (now >= nextIdleLookAt) {
                idleLookX = (float) (Math.random() * 1.25 - 0.625);
                idleLookY = (float) (Math.random() * 0.72 - 0.36);
                idleLookUntil = now + 650 + (long) (Math.random() * 850);
                nextIdleLookAt = now + 2600 + (long) (Math.random() * 3000);
            }
            if (now < idleLookUntil) {
                gazeTX = idleLookX;
                gazeTY = idleLookY;
            } else {
                gazeTX = 0f;
                gazeTY = 0f;
            }
        }
        if (state == THINKING) { // glance upward while processing
            gazeTX = 0.58f; gazeTY = -0.52f;
        } else if (state == LISTENING) {
            // small attention shifts while listening; actual touch still wins
            if (now - lastTouchAt > 2600 && now < idleLookUntil) {
                gazeTX = idleLookX * 0.72f;
                gazeTY = idleLookY * 0.72f;
            }
        }
        gazeX += (gazeTX - gazeX) * (state == THINKING ? 0.12f : 0.075f);
        gazeY += (gazeTY - gazeY) * (state == THINKING ? 0.12f : 0.075f);

        // Shared 2.5D head rig: autonomous turns, nods and attentive leans.
        FaceMotion.Pose pose = FaceMotion.sample(t, state, gazeX, gazeY,
                motion, r);
        float ease = motion == MOTION_STILL ? 0.035f : 0.075f;
        headYaw += (pose.yaw - headYaw) * ease;
        headPitch += (pose.pitch - headPitch) * ease;
        headRoll += (pose.roll - headRoll) * ease;
        headBob += (pose.bob - headBob) * ease;

        if (mode == MODE_BLUE) {
            blueCore.draw(cv, cx, cy, r, t * motionF, blueStyle);
            if (running && motion != MOTION_STILL) postInvalidateOnAnimation();
            return;
        }
        drawBackground(cv, cx, cy, r, t, motionF);
        if (mode == MODE_FACE) {
            cv.save();
            cv.rotate(headRoll, cx, cy);
            float yawScale = 1f - Math.min(0.055f, Math.abs(headYaw) * 0.008f);
            cv.scale(yawScale, 1f + headPitch * 0.0025f, cx, cy);
            cv.translate(headYaw * r * 0.006f,
                    headBob + headPitch * r * 0.0045f);
            if (faceStyle == FACE_AVATAR) drawAvatarFace(cv, cx, cy, r, t, now, motionF);
            else if (faceStyle == FACE_METAL) drawMetalFace(cv, cx, cy, r, t, now, motionF);
            else drawFace(cv, cx, cy, r, t, now, motionF);
            cv.restore();
        } else if (mode == MODE_REACTOR) drawReactor(cv, cx, cy, r, t, motionF);
        else drawCore(cv, cx, cy, r, t, motionF);
        drawOuterRings(cv, cx, cy, r, t, motionF);
        if (scanlines) drawScanlines(cv, w, h);
        if (running && motion != MOTION_STILL) postInvalidateOnAnimation();
        else if (running) postInvalidateDelayed(400);
    }

    private void drawBackground(Canvas cv, float cx, float cy, float r,
                                float t, float motionF) {
        paint.setStyle(Paint.Style.STROKE);
        if (bgStyle == BG_GRID) {
            paint.setStrokeWidth(1f);
            for (int i = 1; i <= 3; i++) {
                paint.setColor(withAlpha(accent, 24));
                cv.drawCircle(cx, cy, r * i / 3f, paint);
            }
            paint.setColor(withAlpha(accent, 30));
            cv.drawLine(cx - r, cy, cx + r, cy, paint);
            cv.drawLine(cx, cy - r, cx, cy + r, paint);
            for (int i = 0; i < 12; i++) {
                double a = i * Math.PI / 6;
                paint.setColor(withAlpha(accent, 18));
                cv.drawLine(cx + (float) Math.cos(a) * r * 0.55f,
                        cy + (float) Math.sin(a) * r * 0.55f,
                        cx + (float) Math.cos(a) * r,
                        cy + (float) Math.sin(a) * r, paint);
            }
        } else if (bgStyle == BG_HEX) {
            paint.setStrokeWidth(1f);
            float hr = r * 0.16f;
            for (int row = -3; row <= 3; row++) {
                for (int col = -3; col <= 3; col++) {
                    float hx = cx + col * hr * 1.74f + (row % 2 == 0 ? 0 : hr * 0.87f);
                    float hy = cy + row * hr * 1.5f;
                    if (Math.hypot(hx - cx, hy - cy) > r * 0.98f) continue;
                    paint.setColor(withAlpha(accent, 26));
                    Path hex = new Path();
                    for (int k = 0; k < 6; k++) {
                        double a = Math.PI / 3 * k + Math.PI / 6;
                        float px = hx + (float) Math.cos(a) * hr;
                        float py = hy + (float) Math.sin(a) * hr;
                        if (k == 0) hex.moveTo(px, py); else hex.lineTo(px, py);
                    }
                    hex.close();
                    cv.drawPath(hex, paint);
                }
            }
        } else if (bgStyle == BG_STARS) {
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 90; i++) {
                double a = i * 2.39996; // golden angle spread, deterministic
                double rad = r * Math.sqrt((i + 0.5) / 90.0);
                float sx = cx + (float) (Math.cos(a) * rad);
                float sy = cy + (float) (Math.sin(a) * rad);
                float tw = 0.5f + 0.5f * (float) Math.sin(t * (1 + i % 5) * motionF + i);
                paint.setColor(withAlpha(accent,
                        (int) (40 + 110 * tw)));
                cv.drawCircle(sx, sy, i % 9 == 0 ? 2.2f : 1.2f, paint);
            }
        }
        // radar sweep (not in plain mode)
        if (bgStyle != BG_PLAIN) {
            float speed = state == LISTENING ? 1.6f : state == THINKING ? 2.6f
                    : state == SPEAKING ? 1.2f : 0.45f;
            float sweep = (t * 55f * speed * motionF) % 360f;
            paint.setStyle(Paint.Style.FILL);
            RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
            for (int i = 0; i < 26; i++) {
                paint.setColor(withAlpha(accent, (int) (52 * (1f - i / 26f))));
                cv.drawArc(oval, sweep - i * 1.6f, 1.6f, true, paint);
            }
        }
    }

    private void drawOuterRings(Canvas cv, float cx, float cy, float r,
                                float t, float motionF) {
        float speed = state == LISTENING ? 1.6f : state == THINKING ? 2.6f
                : state == SPEAKING ? 1.2f : state == ALARM ? 2.2f : 0.45f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(3f, r * 0.04f));
        float rot = t * 14f * speed * motionF;
        float boot = bootProgress;
        int segs = (int) (36 * boot);
        for (int i = 0; i < segs; i++) {
            paint.setColor(withAlpha(i % 6 == 0 ? accent2 : accent,
                    i % 6 == 0 ? 220 : 140));
            float rr = r * 0.97f;
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                    rot + i * 10f, 6.5f, false, paint);
        }
        if (battery >= 0) {
            float rr = r * 0.885f;
            paint.setStrokeWidth(Math.max(4f, r * 0.05f));
            paint.setColor(withAlpha(Color.WHITE, 36));
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr), -90, 360, false, paint);
            paint.setColor(battery < 0.2f ? Color.rgb(255, 170, 0) : accent);
            if (night) paint.setColor(dim(paint.getColor(), 0.7f));
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                    -90, 360f * battery * boot, false, paint);
        }
        // bearing ticks
        paint.setStrokeWidth(Math.max(1.5f, r * 0.012f));
        for (int i = 0; i < 60; i++) {
            double a = Math.toRadians(i * 6 - 90);
            float r1 = r * (i % 5 == 0 ? 0.80f : 0.83f);
            float r2 = r * 0.855f;
            paint.setColor(withAlpha(accent, i % 5 == 0 ? 170 : 80));
            cv.drawLine(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1,
                    cx + (float) Math.cos(a) * r2, cy + (float) Math.sin(a) * r2, paint);
        }
    }

    private void drawCore(Canvas cv, float cx, float cy, float r,
                          float t, float motionF) {
        float speed = state == THINKING ? 2.4f : state == LISTENING ? 1.5f : 0.8f;
        float pulse = 1f + 0.03f * (float) Math.sin(t * 4 * motionF);
        paint.setStyle(Paint.Style.STROKE);
        for (int ring = 0; ring < 3; ring++) {
            float rr = r * (0.72f - ring * 0.16f) * pulse;
            paint.setStrokeWidth(Math.max(2f, r * 0.035f));
            float rot = (ring % 2 == 0 ? 1 : -1) * t * (18 + ring * 9) * speed * motionF;
            int seg = 18 - ring * 4;
            for (int i = 0; i < seg; i++) {
                paint.setColor(withAlpha(ring == 1 ? accent2 : accent, 200 - ring * 35));
                cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                        rot + i * (360f / seg), 360f / seg * 0.62f, false, paint);
            }
        }
        float core = r * 0.30f * pulse * bootProgress;
        paint.setStyle(Paint.Style.FILL);
        if (glow) {
            for (int i = 4; i >= 1; i--) {
                paint.setColor(withAlpha(accent, 18 * i));
                cv.drawCircle(cx, cy, core * (1f + i * 0.22f), paint);
            }
        }
        paint.setColor(dim(accent, 0.85f));
        cv.drawCircle(cx, cy, core, paint);
        paint.setColor(Color.argb(night ? 140 : 230, 255, 255, 255));
        cv.drawCircle(cx, cy, core * 0.42f, paint);
        drawVoiceLine(cv, cx, cy + r * 0.62f, r * 0.55f, r, t);
    }

    private void drawReactor(Canvas cv, float cx, float cy, float r,
                             float t, float motionF) {
        // gyro rings with pseudo-3D tilt
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 3; i++) {
            float tilt = 0.28f + 0.55f * Math.abs((float) Math.sin(
                    t * 0.7f * motionF + i * 2.1f));
            float rr = r * 0.68f;
            paint.setStrokeWidth(Math.max(2.5f, r * 0.03f));
            paint.setColor(withAlpha(i == 1 ? accent2 : accent, 210));
            cv.save();
            cv.translate(cx, cy);
            cv.rotate(i * 60f + t * 6f * motionF);
            cv.drawOval(new RectF(-rr, -rr * tilt, rr, rr * tilt), paint);
            // nodes on the ring
            paint.setStyle(Paint.Style.FILL);
            for (int k = 0; k < 6; k++) {
                double a = k * Math.PI / 3 + t * 1.4f * motionF;
                float nx = (float) Math.cos(a) * rr;
                float ny = (float) Math.sin(a) * rr * tilt;
                paint.setColor(withAlpha(accent, 230));
                cv.drawCircle(nx, ny, r * 0.022f, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            cv.restore();
        }
        float core = r * 0.34f * bootProgress;
        paint.setStyle(Paint.Style.FILL);
        if (glow) {
            for (int i = 4; i >= 1; i--) {
                paint.setColor(withAlpha(accent, 16 * i));
                cv.drawCircle(cx, cy, core * (1f + i * 0.25f), paint);
            }
        }
        paint.setColor(dim(Color.rgb(10, 26, 38), 1f));
        cv.drawCircle(cx, cy, core, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, r * 0.025f));
        paint.setColor(accent);
        cv.drawCircle(cx, cy, core, paint);
        // inner triangle reactor
        Path tri = new Path();
        for (int k = 0; k < 3; k++) {
            double a = -Math.PI / 2 + k * 2 * Math.PI / 3 + t * 0.5f * motionF;
            float px = cx + (float) Math.cos(a) * core * 0.62f;
            float py = cy + (float) Math.sin(a) * core * 0.62f;
            if (k == 0) tri.moveTo(px, py); else tri.lineTo(px, py);
        }
        tri.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(accent, 200));
        cv.drawPath(tri, paint);
        drawVoiceLine(cv, cx, cy + r * 0.62f, r * 0.55f, r, t);
    }

    private void drawVoiceLine(Canvas cv, float cx, float my, float half,
                               float r, float t) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, r * 0.02f));
        paint.setColor(accent2);
        float prevX = cx - half, prevY = my;
        for (int i = 1; i <= 40; i++) {
            float x = cx - half + (2 * half) * i / 40f;
            float amp;
            if (state == SPEAKING) amp = r * 0.09f * (float) Math.sin(t * 13 + i * 0.7)
                    * (float) Math.sin(Math.PI * i / 40f);
            else if (state == LISTENING) amp = r * (0.03f + micLevel * 0.10f)
                    * (float) Math.sin(t * 9 + i * 0.5) * (float) Math.sin(Math.PI * i / 40f);
            else if (state == THINKING) amp = r * 0.03f * (float) Math.sin(t * 16 + i * 1.1);
            else amp = r * 0.008f * (float) Math.sin(t * 2 + i * 0.4);
            float y = my + amp;
            cv.drawLine(prevX, prevY, x, y, paint);
            prevX = x; prevY = y;
        }
    }

    // ---------------- the face ----------------
    private void drawFace(Canvas cv, float cx, float cy, float r,
                          float t, long now, float motionF) {
        float breathe = 1f + 0.012f * (float) Math.sin(t * 1.7f * motionF);
        float boot = 0.35f + 0.65f * bootProgress;
        float headW = r * 0.60f * breathe * boot;
        float headH = r * 0.76f * breathe * boot;
        float tiltX = gazeX * r * 0.045f + (float) Math.sin(t * 0.6f * motionF) * r * 0.012f;
        float tiltY = gazeY * r * 0.03f + (float) Math.sin(t * 1.7f * motionF) * r * 0.014f;
        float hx = cx + tiltX, hy = cy + tiltY;

        int faceCol = state == ALARM ? Color.rgb(255, 90, 60)
                : state == ERROR ? Color.rgb(255, 170, 0) : accent;

        // --- expression targets, eased so the face morphs, never snaps ---
        float browT = state == ALARM || state == GAMING ? 1f
                : state == THINKING ? 0.55f : state == LISTENING ? -0.45f
                : state == ERROR ? -0.35f : state == CHILL ? -0.15f : 0f;
        float smileT = state == CHILL ? 1f : state == SPEAKING ? 0.25f
                : state == ALARM || state == GAMING ? -0.5f
                : state == ERROR ? -0.4f : 0.15f;
        float eyeT = state == SLEEP ? 0.08f : state == CHILL ? 0.72f
                : state == LISTENING ? 1.12f : state == ALARM ? 0.85f : 1f;
        exprBrow += (browT - exprBrow) * 0.07f;
        exprSmile += (smileT - exprSmile) * 0.07f;
        exprEyeOpen += (eyeT - exprEyeOpen) * 0.09f;

        float[] ms = mouthShape(now, t);
        float jaw = jawSmooth; // 0..1, drives chin/jaw drop while speaking

        // --- energy particles orbiting the head ---
        if (motion != MOTION_STILL) {
            paint.setStyle(Paint.Style.FILL);
            int pn = state == THINKING ? 42 : state == SPEAKING ? 34 : 24;
            for (int i = 0; i < pn; i++) {
                double a = i * 2.39996 + t * (0.25f + (i % 5) * 0.07f) * motionF
                        * (i % 2 == 0 ? 1 : -1);
                double rad = r * (0.80 + 0.10 * Math.sin(t * 1.3f * motionF + i * 1.7));
                float px = cx + (float) Math.cos(a) * (float) rad;
                float py = cy + (float) Math.sin(a) * (float) rad * 0.96f;
                float tw = 0.5f + 0.5f * (float) Math.sin(t * 3f * motionF + i * 2.3f);
                paint.setColor(withAlpha(i % 6 == 0 ? accent2 : faceCol,
                        (int) (50 + 130 * tw)));
                cv.drawCircle(px, py, r * (i % 8 == 0 ? 0.012f : 0.007f), paint);
            }
        }

        // --- halo ---
        if (glow) {
            paint.setStyle(Paint.Style.FILL);
            for (int i = 3; i >= 1; i--) {
                paint.setColor(withAlpha(faceCol, 11 * i));
                cv.drawOval(new RectF(hx - headW * (1 + i * 0.11f), hy - headH * (1 + i * 0.09f),
                        hx + headW * (1 + i * 0.11f), hy + headH * (1 + i * 0.09f)), paint);
            }
        }

        // --- head volume: layered vertical gradient planes ---
        // jaw drops with speech, so the chin is part of the animation
        float chinY = hy + headH * (1f + jaw * 0.045f);
        Path head = headPath(hx, hy, headW, headH, chinY);
        paint.setStyle(Paint.Style.FILL);
        // base
        paint.setColor(dim(Color.rgb(13, 30, 44), 1f));
        cv.drawPath(head, paint);
        // light from upper-left: stacked translucent offsets clipped to head
        cv.save();
        cv.clipPath(head);
        for (int i = 6; i >= 1; i--) {
            float f = i / 6f;
            paint.setColor(withAlpha(faceCol, (int) (10 + 26 * (1 - f))));
            cv.drawOval(new RectF(hx - headW * (0.35f + f * 0.85f),
                    hy - headH * (0.55f + f * 0.75f),
                    hx + headW * (0.95f - f * 0.35f),
                    hy + headH * (0.95f - f * 0.25f)), paint);
        }
        // shadow right side + under jaw
        paint.setColor(Color.argb(night ? 60 : 96, 2, 6, 12));
        cv.drawOval(new RectF(hx + headW * 0.25f, hy - headH * 0.9f,
                hx + headW * 1.25f, hy + headH * 1.05f), paint);
        paint.setColor(Color.argb(night ? 46 : 74, 2, 6, 12));
        cv.drawOval(new RectF(hx - headW * 0.8f, hy + headH * 0.55f,
                hx + headW * 0.8f, hy + headH * 1.25f), paint);
        // cheekbone highlights
        paint.setColor(withAlpha(Color.WHITE, 26));
        cv.drawOval(new RectF(hx - headW * 0.78f, hy + headH * 0.02f,
                hx - headW * 0.30f, hy + headH * 0.34f), paint);
        cv.drawOval(new RectF(hx + headW * 0.30f, hy + headH * 0.02f,
                hx + headW * 0.78f, hy + headH * 0.34f), paint);
        // temple shading
        paint.setColor(Color.argb(52, 2, 6, 12));
        cv.drawOval(new RectF(hx - headW * 1.05f, hy - headH * 0.75f,
                hx - headW * 0.62f, hy - headH * 0.05f), paint);
        cv.drawOval(new RectF(hx + headW * 0.62f, hy - headH * 0.75f,
                hx + headW * 1.05f, hy - headH * 0.05f), paint);
        cv.restore();

        // --- facet planes (cheeks / forehead / jaw) ---
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(faceCol, 22));
        Path cheekL = new Path();
        cheekL.moveTo(hx - headW * 0.88f, hy - headH * 0.06f);
        cheekL.lineTo(hx - headW * 0.30f, hy + headH * 0.16f);
        cheekL.lineTo(hx - headW * 0.40f, hy + headH * 0.80f);
        cheekL.lineTo(hx - headW * 0.80f, hy + headH * 0.44f);
        cheekL.close();
        cv.drawPath(cheekL, paint);
        Path cheekR = new Path();
        cheekR.moveTo(hx + headW * 0.88f, hy - headH * 0.06f);
        cheekR.lineTo(hx + headW * 0.30f, hy + headH * 0.16f);
        cheekR.lineTo(hx + headW * 0.40f, hy + headH * 0.80f);
        cheekR.lineTo(hx + headW * 0.80f, hy + headH * 0.44f);
        cheekR.close();
        cv.drawPath(cheekR, paint);
        paint.setColor(withAlpha(faceCol, 15));
        Path fore = new Path();
        fore.moveTo(hx - headW * 0.72f, hy - headH * 0.80f);
        fore.lineTo(hx + headW * 0.72f, hy - headH * 0.80f);
        fore.lineTo(hx + headW * 0.56f, hy - headH * 0.38f);
        fore.lineTo(hx - headW * 0.56f, hy - headH * 0.38f);
        fore.close();
        cv.drawPath(fore, paint);
        // jaw plane brightens while speaking
        paint.setColor(withAlpha(faceCol, (int) (14 + 30 * jaw)));
        Path jawPlane = new Path();
        jawPlane.moveTo(hx - headW * 0.55f, hy + headH * 0.52f);
        jawPlane.lineTo(hx + headW * 0.55f, hy + headH * 0.52f);
        jawPlane.lineTo(hx + headW * 0.30f, chinY - headH * 0.04f);
        jawPlane.lineTo(hx - headW * 0.30f, chinY - headH * 0.04f);
        jawPlane.close();
        cv.drawPath(jawPlane, paint);

        // --- wireframe curvature ---
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.1f, r * 0.007f));
        for (int i = 1; i <= 4; i++) {
            float f = i / 5f;
            paint.setColor(withAlpha(faceCol, 40));
            cv.drawOval(new RectF(hx - headW * f, hy - headH * (0.25f + 0.75f * f),
                    hx + headW * f, hy + headH * (0.25f + 0.75f * f)), paint);
        }
        for (int i = -2; i <= 2; i++) {
            if (i == 0) continue;
            paint.setColor(withAlpha(faceCol, 30));
            float yy = hy + i * headH * 0.30f;
            float ww = headW * (i == -2 ? 0.82f : i == 2 ? 0.55f : 0.92f);
            cv.drawArc(new RectF(hx - ww, yy - headH * 0.16f, hx + ww, yy + headH * 0.16f),
                    15, 150, false, paint);
        }
        // outline with soft outer echo
        paint.setStrokeWidth(Math.max(2f, r * 0.016f));
        paint.setColor(withAlpha(faceCol, 235));
        cv.drawPath(head, paint);
        paint.setStrokeWidth(Math.max(1f, r * 0.007f));
        paint.setColor(withAlpha(faceCol, 70));
        cv.drawPath(headPath(hx, hy, headW * 1.045f, headH * 1.035f, chinY + headH * 0.03f), paint);

        // --- ears / side nodes with pulse ---
        float earPulse = 1f + (state == LISTENING ? micLevel * 0.7f
                : 0.12f * (float) Math.sin(t * 3f * motionF));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(faceCol, 210));
        cv.drawCircle(hx - headW * 0.99f, hy + headH * 0.05f, r * 0.033f * earPulse, paint);
        cv.drawCircle(hx + headW * 0.99f, hy + headH * 0.05f, r * 0.033f * earPulse, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.4f, r * 0.009f));
        paint.setColor(withAlpha(faceCol, 130));
        cv.drawCircle(hx - headW * 0.99f, hy + headH * 0.05f, r * 0.062f * earPulse, paint);
        cv.drawCircle(hx + headW * 0.99f, hy + headH * 0.05f, r * 0.062f * earPulse, paint);

        float eyeY = hy - headH * 0.12f;
        float eyeDX = headW * 0.38f;
        float blink = blinkFactor(now) * exprEyeOpen;
        float browY = eyeY - headH * 0.21f - exprBrow * -headH * 0.02f
                + (exprBrow < 0 ? exprBrow * headH * 0.05f : 0f);
        float browAngle = exprBrow * headH * 0.085f;

        drawBrow(cv, hx - eyeDX, browY, headW * 0.31f, browAngle, true, faceCol, r);
        drawBrow(cv, hx + eyeDX, browY, headW * 0.31f, browAngle, false, faceCol, r);
        drawEye(cv, hx - eyeDX, eyeY, headW * 0.27f, headH * 0.118f, blink, faceCol, r);
        drawEye(cv, hx + eyeDX, eyeY, headW * 0.27f, headH * 0.118f, blink, faceCol, r);

        // --- nose with bridge shadow and nostril hint ---
        float noseX = hx + gazeX * headW * 0.05f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.7f, r * 0.012f));
        paint.setColor(withAlpha(faceCol, 205));
        Path nose = new Path();
        nose.moveTo(noseX - headW * 0.03f, eyeY + headH * 0.05f);
        nose.cubicTo(noseX + headW * 0.02f, hy + headH * 0.18f,
                noseX + headW * 0.05f, hy + headH * 0.28f,
                noseX + headW * 0.02f, hy + headH * 0.34f);
        cv.drawPath(nose, paint);
        paint.setColor(withAlpha(faceCol, 150));
        Path noseBase = new Path();
        noseBase.moveTo(noseX - headW * 0.10f, hy + headH * 0.40f);
        noseBase.quadTo(noseX, hy + headH * 0.44f, noseX + headW * 0.10f, hy + headH * 0.40f);
        cv.drawPath(noseBase, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(faceCol, 170));
        cv.drawCircle(noseX - headW * 0.055f, hy + headH * 0.405f, r * 0.008f, paint);
        cv.drawCircle(noseX + headW * 0.055f, hy + headH * 0.405f, r * 0.008f, paint);
        // nose side shadow
        paint.setColor(Color.argb(46, 2, 6, 12));
        cv.drawOval(new RectF(noseX + headW * 0.02f, eyeY + headH * 0.08f,
                noseX + headW * 0.16f, hy + headH * 0.42f), paint);

        // --- mouth: cavity, teeth hint, tongue, shaped lips ---
        float mouthY = hy + headH * 0.57f + jaw * headH * 0.02f;
        float mouthW = headW * 0.42f * ms[1];
        float mouthOpen = headH * 0.17f * ms[0];
        float smile = exprSmile * headH * 0.045f;
        if (mouthOpen > r * 0.010f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dim(Color.rgb(6, 14, 22), 1f));
            cv.drawOval(new RectF(hx - mouthW, mouthY - mouthOpen * 0.42f,
                    hx + mouthW, mouthY + mouthOpen), paint);
            // upper teeth hint when mouth opens wide
            if (ms[0] > 0.38f) {
                paint.setColor(Color.argb(night ? 120 : 205, 225, 245, 255));
                float tw = mouthW * 0.72f;
                cv.drawRoundRect(new RectF(hx - tw, mouthY - mouthOpen * 0.40f,
                        hx + tw, mouthY - mouthOpen * 0.40f + mouthOpen * 0.34f),
                        r * 0.01f, r * 0.01f, paint);
                // tooth separations
                paint.setColor(Color.argb(90, 10, 30, 44));
                for (int i = -2; i <= 2; i++) {
                    float tx = hx + i * tw * 0.36f;
                    cv.drawRect(tx, mouthY - mouthOpen * 0.40f,
                            tx + Math.max(1f, r * 0.004f),
                            mouthY - mouthOpen * 0.06f, paint);
                }
            }
            // tongue
            paint.setColor(withAlpha(accent2, 150));
            cv.drawOval(new RectF(hx - mouthW * 0.52f, mouthY + mouthOpen * 0.38f,
                    hx + mouthW * 0.52f, mouthY + mouthOpen * 0.98f), paint);
        }
        // lips: upper with cupid's bow, lower fuller
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Math.max(2.4f, r * 0.020f));
        paint.setColor(withAlpha(faceCol, 248));
        Path upper = new Path();
        upper.moveTo(hx - mouthW, mouthY - smile * 0.35f);
        upper.cubicTo(hx - mouthW * 0.45f, mouthY - mouthOpen * 0.62f - headH * 0.018f,
                hx - mouthW * 0.14f, mouthY - mouthOpen * 0.30f,
                hx, mouthY - mouthOpen * 0.48f);
        upper.cubicTo(hx + mouthW * 0.14f, mouthY - mouthOpen * 0.30f,
                hx + mouthW * 0.45f, mouthY - mouthOpen * 0.62f - headH * 0.018f,
                hx + mouthW, mouthY - smile * 0.35f);
        cv.drawPath(upper, paint);
        paint.setStrokeWidth(Math.max(2.8f, r * 0.024f));
        Path lower = new Path();
        lower.moveTo(hx - mouthW, mouthY - smile * 0.35f);
        lower.cubicTo(hx - mouthW * 0.48f, mouthY + mouthOpen + smile,
                hx + mouthW * 0.48f, mouthY + mouthOpen + smile,
                hx + mouthW, mouthY - smile * 0.35f);
        cv.drawPath(lower, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        // mouth corner dimples when smiling
        if (exprSmile > 0.3f) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(faceCol, 160));
            cv.drawCircle(hx - mouthW * 1.06f, mouthY - smile * 0.5f, r * 0.010f, paint);
            cv.drawCircle(hx + mouthW * 1.06f, mouthY - smile * 0.5f, r * 0.010f, paint);
        }
        // chin crease
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, r * 0.008f));
        paint.setColor(withAlpha(faceCol, 90));
        cv.drawArc(new RectF(hx - headW * 0.20f, chinY - headH * 0.16f,
                hx + headW * 0.20f, chinY - headH * 0.02f), 20, 140, false, paint);

        // --- forehead core ---
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(faceCol, state == THINKING ? 255 : 175));
        float dotR = r * 0.027f * (1f + 0.28f * (float) Math.sin(t * 5 * motionF));
        cv.drawCircle(hx, hy - headH * 0.60f, dotR, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, r * 0.009f));
        paint.setColor(withAlpha(faceCol, 130));
        cv.drawCircle(hx, hy - headH * 0.60f, dotR * 2.1f, paint);
        if (state == THINKING) {
            float rr = dotR * (2.6f + 0.5f * (float) Math.sin(t * 7f * motionF));
            paint.setColor(withAlpha(faceCol, 90));
            cv.drawCircle(hx, hy - headH * 0.60f, rr, paint);
        }

        // listening mic level arc around chin
        if (state == LISTENING) {
            paint.setStrokeWidth(Math.max(3f, r * 0.025f));
            paint.setColor(withAlpha(accent2, 220));
            float rr = r * 0.80f;
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                    35, 110f * Math.max(0.08f, micLevel), false, paint);
        }
    }


    // ---------------- Hacker avatar face (3.1, default) ----------------
    // Generated silver-metal head (assets) split into upper head + jaw
    // layer; jaw follows TTS lip-sync, eyes pulse/blink, head tilts
    // with gaze/touch and state. Falls back to procedural metal face
    // if the asset cannot be decoded.
    private void ensureAvatarBitmaps() {
        if (avatarLoadTried) return;
        avatarLoadTried = true;
        try {
            avatarUpper = BitmapFactory.decodeStream(
                    getContext().getAssets().open("avatar_face_upper.webp"));
            avatarJaw = BitmapFactory.decodeStream(
                    getContext().getAssets().open("avatar_face_jaw.webp"));
        } catch (Exception e) {
            avatarUpper = null; avatarJaw = null;
        }
    }

    private void drawAvatarFace(Canvas cv, float cx, float cy, float r,
                                float t, long now, float motionF) {
        ensureAvatarBitmaps();
        if (avatarUpper == null || avatarJaw == null) {
            drawMetalFace(cv, cx, cy, r, t, now, motionF);
            return;
        }
        float[] mouth = mouthShape(now, t);
        float jaw = state == SPEAKING ? jawSmooth
                : state == ALARM ? 0.25f + 0.2f * (float) Math.sin(t * 10f)
                : state == LISTENING ? 0.06f + micLevel * 0.18f : 0.03f;
        jaw = clamp(jaw, 0f, 1f);
        float blink = blinkFactor(now);
        float breathe = 1f + 0.008f * (float) Math.sin(t * 1.7f * motionF);
        float imgH = r * 1.86f * breathe * bootProgress; // 3.2: head fills HUD like avatar
        float imgW = imgH * avatarUpper.getWidth() / (float) avatarUpper.getHeight();
        float left = cx - imgW / 2f + gazeX * r * 0.035f * motionF;
        float top = cy - imgH / 2f + gazeY * r * 0.025f * motionF
                + (state == SLEEP ? r * 0.03f : 0f);
        float jawTopFrac = 823f / 1062f;   // jaw layer offset in source crop
        float jawDrop = jaw * r * 0.098f * motionF; // 3.2: clearer jaw/teeth travel

        cv.save();
        Path clip = new Path();
        clip.addCircle(cx, cy, r * 0.865f, Path.Direction.CW);
        cv.clipPath(clip);
        cv.rotate(gazeX * 2.2f * motionF
                + (state == THINKING ? -2.5f : state == CHILL ? 1.5f : 0f), cx, cy);
        Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        // 3.2: keep metal plates crisp — slight contrast/saturation lift
        // so silver reflections and red eyes read like the avatar.
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
        cm.setSaturation(1.12f);
        android.graphics.ColorMatrix contrast = new android.graphics.ColorMatrix(
                new float[]{1.10f,0,0,0,-12, 0,1.10f,0,0,-12,
                        0,0,1.10f,0,-12, 0,0,0,1,0});
        cm.postConcat(contrast);
        bmp.setColorFilter(new android.graphics.ColorMatrixColorFilter(cm));
        if (night || state == SLEEP) bmp.setAlpha(185);
        RectF dst = new RectF(left, top, left + imgW, top + imgH);
        cv.drawBitmap(avatarUpper, null, dst, bmp);
        // red glow in the mouth gap while the jaw is open
        if (jaw > 0.05f) {
            float gy = top + imgH * 0.822f + jawDrop * 0.45f;
            paint.setStyle(Paint.Style.FILL);
            for (int i = 3; i >= 1; i--) {
                paint.setColor(withAlpha(Color.rgb(255, 32, 24),
                        (int) (jaw * 70f / i)));
                cv.drawOval(new RectF(cx - imgW * 0.17f * i / 2f, gy - r * 0.035f * i,
                        cx + imgW * 0.17f * i / 2f, gy + r * 0.035f * i), paint);
            }
        }
        float jawH = imgH * avatarJaw.getHeight() / (float) avatarUpper.getHeight();
        RectF jawDst = new RectF(left, top + imgH * jawTopFrac + jawDrop,
                left + imgW, top + imgH * jawTopFrac + jawDrop + jawH);
        cv.drawBitmap(avatarJaw, null, jawDst, bmp);
        // 3.2: travelling specular sweep across the metal plates +
        // red rim light, so the head feels lit, not pasted.
        if (glow && state != SLEEP) {
            float sweepX = left + imgW * (0.5f + 0.42f
                    * (float) Math.sin(t * 0.55f * motionF));
            paint.setStyle(Paint.Style.FILL);
            for (int i = 4; i >= 1; i--) {
                paint.setColor(withAlpha(Color.WHITE, 7 * i));
                Path band = new Path();
                float bw = imgW * 0.055f * i;
                band.moveTo(sweepX - bw, top + imgH);
                band.lineTo(sweepX + bw, top + imgH);
                band.lineTo(sweepX + bw + imgW * 0.22f, top);
                band.lineTo(sweepX - bw + imgW * 0.22f, top);
                band.close();
                cv.drawPath(band, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(2f, r * 0.016f));
            paint.setColor(withAlpha(Color.rgb(255, 45, 32),
                    state == ALARM ? 190 : 110));
            cv.drawArc(new RectF(cx - r * 0.845f, cy - r * 0.845f,
                    cx + r * 0.845f, cy + r * 0.845f), 118, 104, false, paint);
            cv.drawArc(new RectF(cx - r * 0.845f, cy - r * 0.845f,
                    cx + r * 0.845f, cy + r * 0.845f), -42, 104, false, paint);
            // teeth glint while speaking
            if (jaw > 0.08f) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(withAlpha(Color.WHITE, (int) (jaw * 90f)));
                float ty = top + imgH * 0.815f + jawDrop * 0.25f;
                cv.drawOval(new RectF(cx - imgW * 0.16f, ty - r * 0.012f,
                        cx + imgW * 0.16f, ty + r * 0.012f), paint);
            }
        }
        // eyes: pulse glow + blink lids over the red eyes in the image
        float pulse = 0.75f + 0.25f * (float) Math.sin(t * (state == ALARM ? 9f : 3.2f));
        int eyeGlow = state == ALARM ? 255 : state == LISTENING ? 240
                : state == THINKING ? 200 : state == SLEEP ? 30 : 185;
        float[] eyeFx = {0.285f, 0.715f};
        for (float fx : eyeFx) {
            float ex = left + imgW * fx, ey = top + imgH * 0.512f;
            if (glow && state != SLEEP) {
                paint.setStyle(Paint.Style.FILL);
                for (int i = 3; i >= 1; i--) {
                    paint.setColor(withAlpha(Color.rgb(255, 40, 30),
                            (int) (eyeGlow * pulse / (i * 2.2f))));
                    cv.drawOval(new RectF(ex - r * 0.055f * i, ey - r * 0.030f * i,
                            ex + r * 0.055f * i, ey + r * 0.030f * i), paint);
                }
            }
            if (blink < 0.98f) { // dark lid closes over the eye
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(withAlpha(Color.BLACK, (int) (235 * (1f - blink))));
                float lidH = r * 0.085f * (1f - blink);
                cv.drawOval(new RectF(ex - r * 0.105f, ey - r * 0.055f,
                        ex + r * 0.105f, ey - r * 0.055f + lidH), paint);
            }
        }
        // state tint wash (alarm/thinking/gaming/chill)
        int tint = state == ALARM ? Color.rgb(255, 30, 20)
                : state == THINKING ? Color.rgb(255, 150, 40)
                : state == GAMING ? Color.rgb(200, 60, 255)
                : state == CHILL ? Color.rgb(40, 160, 255) : 0;
        if (tint != 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(tint, state == ALARM
                    ? (int) (34 + 26 * Math.sin(t * 9f)) : 20));
            cv.drawCircle(cx, cy, r * 0.865f, paint);
        }
        cv.restore();
    }

    // ---------------- metal Ultron face (3.0, default) ----------------
    // Original procedural geometry: segmented metal plates, sharp jaw,
    // red glowing eyes, grille teeth that move with TTS lip-sync.
    private Path poly(float hx, float hy, float hw, float hh, float[] pts) {
        Path p = new Path();
        for (int i = 0; i < pts.length; i += 2) {
            float x = hx + pts[i] * hw, y = hy + pts[i + 1] * hh;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.close();
        return p;
    }

    private void fillPoly(Canvas cv, float hx, float hy, float hw, float hh,
                          float[] pts, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        cv.drawPath(poly(hx, hy, hw, hh, pts), paint);
    }

    private void seam(Canvas cv, float hx, float hy, float hw, float hh,
                      float[] pts, int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(color);
        Path p = new Path();
        for (int i = 0; i < pts.length; i += 2) {
            float x = hx + pts[i] * hw, y = hy + pts[i + 1] * hh;
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        cv.drawPath(p, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private int metal(int r, int g, int b) {
        return night ? Color.rgb(r * 55 / 100, g * 55 / 100, b * 60 / 100)
                : Color.rgb(r, g, b);
    }

    private void drawMetalFace(Canvas cv, float cx, float cy, float r,
                               float t, long now, float motionF) {
        float breathe = 1f + 0.008f * (float) Math.sin(t * 1.7f * motionF);
        float boot = 0.35f + 0.65f * bootProgress;
        float hw = r * 0.64f * breathe * boot;
        float hh = r * 0.79f * breathe * boot;
        float hx = cx + gazeX * r * 0.035f
                + (float) Math.sin(t * 0.6f * motionF) * r * 0.010f;
        float hy = cy - r * 0.03f + gazeY * r * 0.025f
                + (float) Math.sin(t * 1.7f * motionF) * r * 0.010f;

        float browT = state == ALARM || state == GAMING ? 1f
                : state == THINKING ? 0.6f : state == LISTENING ? -0.35f
                : state == ERROR ? -0.3f : 0.25f;
        float eyeT = state == SLEEP ? 0.10f : state == CHILL ? 0.75f
                : state == LISTENING ? 1.15f : 1f;
        exprBrow += (browT - exprBrow) * 0.07f;
        exprEyeOpen += (eyeT - exprEyeOpen) * 0.09f;
        float[] ms = mouthShape(now, t);
        float jaw = jawSmooth;
        float jawDrop = jaw * 0.11f; // in hh units
        int red = Color.rgb(255, 42, 26);
        int redHot = Color.rgb(255, 120, 70);

        // dark disc behind head so metal separates from HUD background
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(night ? 120 : 170, 4, 6, 10));
        cv.drawCircle(cx, cy, r * 0.80f, paint);
        if (glow) {
            for (int i = 3; i >= 1; i--) {
                paint.setColor(Color.argb(5 * i, 255, 50, 30));
                cv.drawOval(new RectF(hx - hw * (1 + i * 0.13f), hy - hh * (1 + i * 0.10f),
                        hx + hw * (1 + i * 0.13f), hy + hh * (1.05f + i * 0.10f)), paint);
            }
        }

        // neck + shoulder plates
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.34f, 0.82f, 0.34f, 0.82f, 0.48f, 1.22f, -0.48f, 1.22f},
                metal(38, 42, 50));
        for (int i = 0; i < 3; i++) {
            float yy = 0.90f + i * 0.11f;
            seam(cv, hx, hy, hw, hh, new float[]{-0.40f - i * 0.03f, yy,
                    0.40f + i * 0.03f, yy}, metal(16, 18, 22), Math.max(2f, r * 0.012f));
            seam(cv, hx, hy, hw, hh, new float[]{-0.40f - i * 0.03f, yy + 0.018f,
                    0.40f + i * 0.03f, yy + 0.018f}, metal(120, 128, 138),
                    Math.max(1f, r * 0.006f));
        }
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -1.25f, 1.28f, -0.42f, 1.05f, -0.30f, 1.30f, -1.05f, 1.34f},
                metal(52, 58, 68));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                1.25f, 1.28f, 0.42f, 1.05f, 0.30f, 1.30f, 1.05f, 1.34f},
                metal(40, 45, 54));

        // head silhouette (angular, sharp jaw)
        float[] skull = {
                0f, -1.00f, 0.42f, -0.97f, 0.74f, -0.82f, 0.90f, -0.48f,
                0.88f, -0.10f, 0.97f, 0.16f, 0.80f, 0.46f, 0.58f, 0.80f,
                0.34f, 0.99f, 0f, 1.03f, -0.34f, 0.99f, -0.58f, 0.80f,
                -0.80f, 0.46f, -0.97f, 0.16f, -0.88f, -0.10f, -0.90f, -0.48f,
                -0.74f, -0.82f, -0.42f, -0.97f};
        fillPoly(cv, hx, hy, hw, hh, skull, metal(74, 82, 92));

        // left light / right shadow volume, clipped to skull
        cv.save();
        cv.clipPath(poly(hx, hy, hw, hh, skull));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(night ? 40 : 74, 230, 238, 245));
        cv.drawOval(new RectF(hx - hw * 1.15f, hy - hh * 1.15f,
                hx + hw * 0.25f, hy + hh * 0.55f), paint);
        paint.setColor(Color.argb(night ? 70 : 118, 5, 7, 10));
        cv.drawOval(new RectF(hx + hw * 0.18f, hy - hh * 1.05f,
                hx + hw * 1.30f, hy + hh * 1.10f), paint);
        paint.setColor(Color.argb(70, 5, 7, 10));
        cv.drawOval(new RectF(hx - hw * 0.85f, hy + hh * 0.55f,
                hx + hw * 0.85f, hy + hh * 1.30f), paint);
        cv.restore();

        // crown / forehead plates
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0f, -1.00f, 0.42f, -0.97f, 0.66f, -0.80f, 0.52f, -0.52f,
                0.18f, -0.46f, 0f, -0.50f}, metal(112, 120, 130));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0f, -1.00f, -0.42f, -0.97f, -0.66f, -0.80f, -0.52f, -0.52f,
                -0.18f, -0.46f, 0f, -0.50f}, metal(140, 148, 158));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.18f, -0.46f, 0.18f, -0.46f, 0.13f, -0.18f, -0.13f, -0.18f},
                metal(96, 104, 114));
        // temple plates
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.74f, -0.82f, -0.52f, -0.52f, -0.56f, -0.16f, -0.88f, -0.10f,
                -0.90f, -0.48f}, metal(88, 96, 106));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0.74f, -0.82f, 0.52f, -0.52f, 0.56f, -0.16f, 0.88f, -0.10f,
                0.90f, -0.48f}, metal(58, 64, 74));
        // cheek plates (angular, not circles)
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.88f, -0.10f, -0.56f, -0.16f, -0.34f, 0.08f, -0.38f, 0.44f,
                -0.72f, 0.52f, -0.97f, 0.16f}, metal(122, 130, 140));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0.88f, -0.10f, 0.56f, -0.16f, 0.34f, 0.08f, 0.38f, 0.44f,
                0.72f, 0.52f, 0.97f, 0.16f}, metal(66, 72, 82));
        // cheek highlight facets
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.82f, 0.02f, -0.44f, 0.02f, -0.52f, 0.30f, -0.84f, 0.30f},
                Color.argb(night ? 26 : 52, 235, 242, 248));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0.82f, 0.02f, 0.44f, 0.02f, 0.52f, 0.30f, 0.84f, 0.30f},
                Color.argb(night ? 14 : 28, 235, 242, 248));

        // ear discs
        for (int side = -1; side <= 1; side += 2) {
            float ex = hx + side * hw * 0.93f, ey = hy + hh * 0.02f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(metal(44, 49, 58));
            cv.drawCircle(ex, ey, r * 0.075f, paint);
            paint.setColor(metal(104, 112, 122));
            cv.drawCircle(ex - side * r * 0.012f, ey - r * 0.012f, r * 0.052f, paint);
            paint.setColor(metal(24, 27, 33));
            cv.drawCircle(ex, ey, r * 0.028f, paint);
            paint.setColor(withAlpha(red, state == LISTENING ? 255 : 170));
            cv.drawCircle(ex, ey, r * 0.013f, paint);
        }

        // panel seams + rivets
        int seamCol = metal(18, 20, 25);
        float seamW = Math.max(1.6f, r * 0.009f);
        seam(cv, hx, hy, hw, hh, new float[]{0f, -1.0f, 0f, -0.50f}, seamCol, seamW);
        seam(cv, hx, hy, hw, hh, new float[]{-0.66f, -0.80f, -0.52f, -0.52f,
                -0.18f, -0.46f, 0.18f, -0.46f, 0.52f, -0.52f, 0.66f, -0.80f},
                seamCol, seamW);
        seam(cv, hx, hy, hw, hh, new float[]{-0.56f, -0.16f, -0.34f, 0.08f,
                -0.38f, 0.44f}, seamCol, seamW);
        seam(cv, hx, hy, hw, hh, new float[]{0.56f, -0.16f, 0.34f, 0.08f,
                0.38f, 0.44f}, seamCol, seamW);
        seam(cv, hx, hy, hw, hh, new float[]{-0.72f, 0.52f, -0.38f, 0.44f,
                0.38f, 0.44f, 0.72f, 0.52f}, seamCol, seamW);
        paint.setStyle(Paint.Style.FILL);
        float[][] rivets = {{-0.60f, -0.72f}, {0.60f, -0.72f}, {-0.80f, -0.34f},
                {0.80f, -0.34f}, {-0.78f, 0.38f}, {0.78f, 0.38f},
                {-0.30f, -0.88f}, {0.30f, -0.88f}};
        for (float[] rv : rivets) {
            paint.setColor(metal(30, 33, 39));
            cv.drawCircle(hx + rv[0] * hw, hy + rv[1] * hh, r * 0.011f, paint);
            paint.setColor(metal(170, 178, 188));
            cv.drawCircle(hx + rv[0] * hw - r * 0.003f, hy + rv[1] * hh - r * 0.003f,
                    r * 0.005f, paint);
        }
        // forehead core
        paint.setColor(withAlpha(red, state == THINKING ? 255 : 190));
        cv.drawCircle(hx, hy - hh * 0.62f, r * 0.020f, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.4f, r * 0.008f));
        paint.setColor(metal(28, 31, 37));
        cv.drawCircle(hx, hy - hh * 0.62f, r * 0.038f, paint);

        // heavy brow plates (expression angle)
        float browDrop = exprBrow * 0.055f;
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.68f, -0.34f - browDrop * 0.4f, -0.10f, -0.30f + browDrop,
                -0.12f, -0.16f + browDrop, -0.62f, -0.18f - browDrop * 0.4f},
                metal(150, 158, 168));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0.68f, -0.34f - browDrop * 0.4f, 0.10f, -0.30f + browDrop,
                0.12f, -0.16f + browDrop, 0.62f, -0.18f - browDrop * 0.4f},
                metal(96, 103, 113));
        seam(cv, hx, hy, hw, hh, new float[]{-0.68f, -0.34f - browDrop * 0.4f,
                -0.10f, -0.30f + browDrop}, metal(210, 218, 226), seamW);
        seam(cv, hx, hy, hw, hh, new float[]{0.68f, -0.34f - browDrop * 0.4f,
                0.10f, -0.30f + browDrop}, metal(150, 158, 168), seamW);

        // deep eye sockets + red glowing eyes
        float blink = blinkFactor(now) * exprEyeOpen;
        for (int side = -1; side <= 1; side += 2) {
            float ex = hx + side * hw * 0.38f;
            float ey = hy - hh * 0.055f;
            float ew = hw * 0.27f, eh = hh * 0.100f;
            // socket
            fillPoly(cv, hx, hy, hw, hh, new float[]{
                    side * 0.10f, -0.17f + browDrop, side * 0.66f, -0.15f,
                    side * 0.62f, 0.06f, side * 0.16f, 0.09f},
                    metal(10, 11, 14));
            if (glow) {
                paint.setStyle(Paint.Style.FILL);
                int ga = state == ALARM ? 120 : state == SLEEP ? 26 : 78;
                paint.setColor(Color.argb(ga, 255, 42, 26));
                cv.drawOval(new RectF(ex - ew * 1.25f, ey - eh * 1.9f,
                        ex + ew * 1.25f, ey + eh * 1.9f), paint);
            }
            float open = Math.max(0.05f, Math.min(1.15f, blink));
            float gx = gazeX * ew * 0.30f, gy = gazeY * eh * 0.45f;
            // glowing almond/trapezoid eye
            Path eye = new Path();
            eye.moveTo(ex - ew + gx, ey + gy);
            eye.cubicTo(ex - ew * 0.35f + gx, ey - eh * open + gy,
                    ex + ew * 0.45f + gx, ey - eh * 0.82f * open + gy,
                    ex + ew + gx, ey - eh * 0.12f * open + gy);
            eye.cubicTo(ex + ew * 0.40f + gx, ey + eh * 0.72f * open + gy,
                    ex - ew * 0.40f + gx, ey + eh * 0.78f * open + gy,
                    ex - ew + gx, ey + gy);
            eye.close();
            paint.setStyle(Paint.Style.FILL);
            int eyeAlpha = state == SLEEP ? 90 : 255;
            paint.setColor(Color.argb(eyeAlpha, 255, 42, 26));
            cv.drawPath(eye, paint);
            // hot core
            paint.setColor(Color.argb(state == SLEEP ? 70 : 235, 255, 170, 120));
            cv.drawOval(new RectF(ex - ew * 0.42f + gx, ey - eh * 0.34f * open + gy,
                    ex + ew * 0.42f + gx, ey + eh * 0.34f * open + gy), paint);
            paint.setColor(Color.argb(state == SLEEP ? 60 : 255, 255, 235, 220));
            cv.drawCircle(ex + gx, ey + gy, Math.max(1.5f, eh * 0.20f * open), paint);
            // metal upper lid plate closes over the glow when blinking
            if (open < 0.98f) {
                float lidY = ey - eh * 1.15f + (1f - open) * eh * 1.9f;
                fillPoly(cv, hx, hy, hw, hh, new float[]{
                        side * 0.10f, -0.17f + browDrop, side * 0.66f, -0.15f,
                        side * 0.64f, (lidY - hy) / hh, side * 0.12f, (lidY - hy) / hh},
                        side < 0 ? metal(126, 134, 144) : metal(84, 91, 101));
            }
        }

        // nose plate
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.11f, -0.14f, 0.11f, -0.14f, 0.17f, 0.24f, 0.10f, 0.34f,
                -0.10f, 0.34f, -0.17f, 0.24f}, metal(104, 112, 122));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0f, -0.14f, 0.11f, -0.14f, 0.17f, 0.24f, 0.10f, 0.34f, 0f, 0.34f},
                metal(70, 77, 87));
        seam(cv, hx, hy, hw, hh, new float[]{-0.11f, -0.14f, -0.17f, 0.24f,
                -0.10f, 0.34f, 0.10f, 0.34f, 0.17f, 0.24f, 0.11f, -0.14f},
                seamCol, seamW);
        seam(cv, hx, hy, hw, hh, new float[]{-0.075f, 0.27f, -0.025f, 0.30f},
                metal(14, 15, 18), Math.max(2.2f, r * 0.014f));
        seam(cv, hx, hy, hw, hh, new float[]{0.075f, 0.27f, 0.025f, 0.30f},
                metal(14, 15, 18), Math.max(2.2f, r * 0.014f));

        // jaw plate (moves down while speaking)
        float jy = jawDrop;
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.72f, 0.52f, 0.72f, 0.52f, 0.58f, 0.80f + jy, 0.34f, 0.99f + jy,
                0f, 1.03f + jy, -0.34f, 0.99f + jy, -0.58f, 0.80f + jy},
                metal(86, 94, 104));
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                0f, 0.52f, 0.72f, 0.52f, 0.58f, 0.80f + jy, 0.34f, 0.99f + jy,
                0f, 1.03f + jy}, metal(58, 64, 74));
        seam(cv, hx, hy, hw, hh, new float[]{-0.72f, 0.52f, -0.58f, 0.80f + jy,
                -0.34f, 0.99f + jy, 0f, 1.03f + jy, 0.34f, 0.99f + jy,
                0.58f, 0.80f + jy, 0.72f, 0.52f}, seamCol, seamW * 1.3f);
        // chin plate
        fillPoly(cv, hx, hy, hw, hh, new float[]{
                -0.30f, 0.84f + jy, 0.30f, 0.84f + jy, 0.20f, 1.00f + jy,
                -0.20f, 1.00f + jy}, metal(116, 124, 134));

        // mouth grille: dark cavity, red inner glow, metal teeth bars
        float mouthW = hw * 0.53f * (0.72f + 0.28f * ms[1]);
        float mouthTop = hy + hh * 0.46f;
        float mouthBot = hy + hh * (0.66f + jawDrop);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(metal(8, 9, 12));
        cv.drawRoundRect(new RectF(hx - mouthW, mouthTop, hx + mouthW, mouthBot),
                r * 0.018f, r * 0.018f, paint);
        if (ms[0] > 0.10f || state == ALARM) {
            paint.setColor(Color.argb((int) (60 + 150 * ms[0]), 255, 42, 26));
            cv.drawOval(new RectF(hx - mouthW * 0.72f, mouthTop + (mouthBot - mouthTop) * 0.22f,
                    hx + mouthW * 0.72f, mouthBot - (mouthBot - mouthTop) * 0.10f), paint);
        }
        // upper teeth (fixed to skull)
        int teeth = 7;
        float toothW = (mouthW * 2f) / teeth;
        for (int i = 0; i < teeth; i++) {
            float tx = hx - mouthW + i * toothW;
            float th = hh * 0.095f * (i == 0 || i == teeth - 1 ? 1.25f : 1f);
            paint.setColor(i % 2 == 0 ? metal(168, 176, 186) : metal(132, 140, 150));
            cv.drawRect(tx + toothW * 0.10f, mouthTop + r * 0.004f,
                    tx + toothW * 0.90f, mouthTop + th, paint);
            paint.setColor(metal(28, 31, 37));
            cv.drawRect(tx + toothW * 0.10f, mouthTop + th - Math.max(1.5f, r * 0.006f),
                    tx + toothW * 0.90f, mouthTop + th, paint);
        }
        // lower teeth (ride the jaw)
        float lowerBase = mouthBot - r * 0.004f;
        for (int i = 0; i < teeth; i++) {
            float tx = hx - mouthW + i * toothW;
            float th = hh * 0.080f * (i == 0 || i == teeth - 1 ? 1.2f : 1f);
            paint.setColor(i % 2 == 0 ? metal(140, 148, 158) : metal(108, 116, 126));
            cv.drawRect(tx + toothW * 0.12f, lowerBase - th,
                    tx + toothW * 0.88f, lowerBase, paint);
        }
        // grille frame
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2.2f, r * 0.013f));
        paint.setColor(metal(20, 22, 27));
        cv.drawRoundRect(new RectF(hx - mouthW, mouthTop, hx + mouthW, mouthBot),
                r * 0.018f, r * 0.018f, paint);
        paint.setStrokeWidth(Math.max(1f, r * 0.006f));
        paint.setColor(metal(178, 186, 196));
        cv.drawLine(hx - mouthW, mouthTop, hx + mouthW, mouthTop, paint);

        // skull outline + top highlight
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2.2f, r * 0.014f));
        paint.setColor(metal(16, 18, 22));
        cv.drawPath(poly(hx, hy, hw, hh, skull), paint);
        seam(cv, hx, hy, hw, hh, new float[]{-0.74f, -0.82f, -0.42f, -0.97f,
                0f, -1.0f, 0.42f, -0.97f}, metal(205, 213, 221),
                Math.max(1.4f, r * 0.008f));
        // scratches
        seam(cv, hx, hy, hw, hh, new float[]{-0.62f, 0.18f, -0.50f, 0.30f},
                Color.argb(90, 220, 228, 235), Math.max(1f, r * 0.005f));
        seam(cv, hx, hy, hw, hh, new float[]{0.55f, -0.62f, 0.64f, -0.50f},
                Color.argb(70, 220, 228, 235), Math.max(1f, r * 0.005f));

        if (state == LISTENING) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(3f, r * 0.025f));
            paint.setColor(withAlpha(redHot, 220));
            float rr = r * 0.80f;
            cv.drawArc(new RectF(cx - rr, cy - rr, cx + rr, cy + rr),
                    35, 110f * Math.max(0.08f, micLevel), false, paint);
        }
    }

    private Path headPath(float hx, float hy, float headW, float headH, float chinY) {
        Path head = new Path();
        head.moveTo(hx, hy - headH);
        head.cubicTo(hx + headW * 0.95f, hy - headH * 0.92f,
                hx + headW, hy - headH * 0.25f, hx + headW * 0.86f, hy + headH * 0.28f);
        head.cubicTo(hx + headW * 0.72f, hy + headH * 0.72f,
                hx + headW * 0.38f, chinY, hx, chinY);
        head.cubicTo(hx - headW * 0.38f, chinY,
                hx - headW * 0.72f, hy + headH * 0.72f, hx - headW * 0.86f, hy + headH * 0.28f);
        head.cubicTo(hx - headW, hy - headH * 0.25f,
                hx - headW * 0.95f, hy - headH * 0.92f, hx, hy - headH);
        head.close();
        return head;
    }

    private void drawBrow(Canvas cv, float cx, float cy, float w, float angle,
                          boolean left, int col, float r) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(3f, r * 0.026f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(withAlpha(col, 240));
        Path brow = new Path();
        float innerY = cy + angle;          // inner end lower when angry/focused
        float outerY = cy - angle * 0.35f;
        if (left) {
            brow.moveTo(cx - w, outerY);
            brow.quadTo(cx, cy - r * 0.02f, cx + w, innerY);
        } else {
            brow.moveTo(cx + w, outerY);
            brow.quadTo(cx, cy - r * 0.02f, cx - w, innerY);
        }
        cv.drawPath(brow, paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawEye(Canvas cv, float cx, float cy, float w, float h,
                         float blink, int col, float r) {
        float hh = Math.max(h * 0.06f, h * blink);
        // eye socket glow
        if (glow) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(withAlpha(col, 34));
            cv.drawOval(new RectF(cx - w * 1.25f, cy - h * 1.5f,
                    cx + w * 1.25f, cy + h * 1.5f), paint);
        }
        // almond shape
        Path eye = new Path();
        eye.moveTo(cx - w, cy);
        eye.cubicTo(cx - w * 0.4f, cy - hh, cx + w * 0.4f, cy - hh, cx + w, cy);
        eye.cubicTo(cx + w * 0.4f, cy + hh * 0.85f, cx - w * 0.4f, cy + hh * 0.85f, cx - w, cy);
        eye.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(dim(Color.rgb(6, 16, 24), 1f));
        cv.drawPath(eye, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.8f, r * 0.014f));
        paint.setColor(withAlpha(col, 235));
        cv.drawPath(eye, paint);
        if (blink < 0.25f) return; // closed: just the line
        // iris + pupil following gaze
        float ix = cx + gazeX * w * 0.38f;
        float iy = cy + gazeY * hh * 0.38f;
        float irisR = Math.min(w * 0.42f, hh * 0.95f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(withAlpha(col, 235));
        cv.drawCircle(ix, iy, irisR, paint);
        // iris detail: inner ring + radial spokes
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, r * 0.006f));
        paint.setColor(withAlpha(Color.WHITE, 90));
        cv.drawCircle(ix, iy, irisR * 0.72f, paint);
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            cv.drawLine(ix + (float) Math.cos(a) * irisR * 0.5f,
                    iy + (float) Math.sin(a) * irisR * 0.5f,
                    ix + (float) Math.cos(a) * irisR * 0.95f,
                    iy + (float) Math.sin(a) * irisR * 0.95f, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(4, 10, 16));
        cv.drawCircle(ix, iy, irisR * 0.48f, paint);
        paint.setColor(Color.argb(night ? 160 : 235, 255, 255, 255));
        cv.drawCircle(ix - irisR * 0.3f, iy - irisR * 0.3f, irisR * 0.18f, paint);
        // lower lid line, softer
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.4f, r * 0.010f));
        paint.setColor(withAlpha(col, 150));
        Path lowerLid = new Path();
        lowerLid.moveTo(cx - w, cy);
        lowerLid.cubicTo(cx - w * 0.4f, cy + hh * 0.95f,
                cx + w * 0.4f, cy + hh * 0.95f, cx + w, cy);
        cv.drawPath(lowerLid, paint);
        // upper lid line
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2.4f, r * 0.018f));
        paint.setColor(withAlpha(col, 250));
        Path lid = new Path();
        lid.moveTo(cx - w, cy);
        lid.cubicTo(cx - w * 0.4f, cy - hh * 1.08f, cx + w * 0.4f, cy - hh * 1.08f, cx + w, cy);
        cv.drawPath(lid, paint);
    }

    private void drawScanlines(Canvas cv, float w, float h) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(26, 0, 0, 0));
        for (float y = 0; y < h; y += 6f) cv.drawRect(0, y, w, y + 2f, paint);
    }
}

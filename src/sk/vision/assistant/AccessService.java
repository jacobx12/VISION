package sk.vision.assistant;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

/** App control (v2.3). Default off; Používateľ enables it himself in system
 *  settings. Reads the visible screen structure and performs actions
 *  ONLY through AppControlRunner, which enforces the allowlist,
 *  confirmations and logging. This service itself never acts on its
 *  own, never reads password content and never types passwords.
 *  While a task runs it shows a floating STOP button
 *  (TYPE_ACCESSIBILITY_OVERLAY needs no extra permission). */
public final class AccessService extends AccessibilityService {
    private static AccessService instance;
    private String currentPackage = "";
    private Button stopButton;
    private Runnable stopCallback;

    public static boolean isEnabled(Context ctx) {
        try {
            String flat = Settings.Secure.getString(
                    ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return flat != null && flat.contains(ctx.getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    public static AccessService get() { return instance; }

    @Override protected void onServiceConnected() { instance = this; }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getPackageName() != null) {
            String pkg = String.valueOf(event.getPackageName());
            if (!pkg.equals(getPackageName())) currentPackage = pkg;
        }
    }

    @Override public void onInterrupt() {}

    @Override public boolean onUnbind(android.content.Intent intent) {
        hideStopButton();
        if (instance == this) instance = null;
        return super.onUnbind(intent);
    }

    public String currentPackage() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && root.getPackageName() != null) {
            String pkg = String.valueOf(root.getPackageName());
            root.recycle();
            if (!pkg.equals(getPackageName())) return pkg;
        }
        return currentPackage;
    }

    // ---------------- screen snapshot ----------------
    /** Copy of the visible tree as pure AppControl.Node (password text
     *  is dropped here, at the source). */
    public AppControl.Node snapshot() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        AppControl.Node copy = copyNode(root, 0);
        root.recycle();
        return copy;
    }

    private AppControl.Node copyNode(AccessibilityNodeInfo n, int depth) {
        AppControl.Node out = new AppControl.Node();
        out.password = n.isPassword();
        out.text = out.password || n.getText() == null
                ? "" : String.valueOf(n.getText());
        out.desc = n.getContentDescription() == null
                ? "" : String.valueOf(n.getContentDescription());
        out.className = n.getClassName() == null
                ? "" : String.valueOf(n.getClassName());
        out.viewId = n.getViewIdResourceName() == null
                ? "" : n.getViewIdResourceName();
        out.clickable = n.isClickable();
        out.longClickable = n.isLongClickable();
        out.editable = n.isEditable();
        out.scrollable = n.isScrollable();
        out.checkable = n.isCheckable();
        out.checked = n.isChecked();
        out.enabled = n.isEnabled();
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        out.left = r.left; out.top = r.top; out.right = r.right; out.bottom = r.bottom;
        if (depth < 16) {
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo child = n.getChild(i);
                if (child != null) {
                    out.add(copyNode(child, depth + 1));
                    child.recycle();
                }
            }
        }
        return out;
    }

    public String readScreenText(boolean en) {
        return AppControl.summarize(snapshot(), currentPackage(), en);
    }

    // ---------------- actions (runner-gated) ----------------
    /** Click/long-press element matching text. Result: done/failed
     *  prefix + message, so the runner can log honestly. */
    public String clickByText(String wanted, boolean longPress, boolean en) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "failed|" + (en
                ? "Screen is not readable right now."
                : "Obrazovku teraz neviem prečítať.");
        AppControl.Node snap = copyNode(root, 0);
        AppControl.Node target = AppControl.find(snap, wanted);
        String result;
        if (target == null) {
            result = "failed|" + (en ? "Element not found: " : "Prvok som nenašiel: ")
                    + wanted;
        } else if (target.password) {
            result = "failed|" + (en ? "Password fields are never touched."
                    : "Heslových polí sa nikdy nedotýkam.");
        } else {
            AccessibilityNodeInfo live = findLive(root, target);
            boolean ok = false;
            AccessibilityNodeInfo node = live;
            while (node != null && !ok) {
                if (longPress ? node.isLongClickable() : node.isClickable()) {
                    ok = node.performAction(longPress
                            ? AccessibilityNodeInfo.ACTION_LONG_CLICK
                            : AccessibilityNodeInfo.ACTION_CLICK);
                }
                if (!ok) node = node.getParent();
            }
            if (!ok) ok = tapAt(target, longPress);
            result = ok
                    ? "done|" + (en ? "Clicked: " : "Kliknuté: ") + target.label()
                    : "failed|" + (en ? "Click failed: " : "Kliknutie zlyhalo: ")
                            + wanted;
        }
        root.recycle();
        return result;
    }

    /** Type into a field (hint optional). Password fields refused. */
    public String typeText(String text, String fieldHint, boolean en) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "failed|" + (en
                ? "Screen is not readable right now."
                : "Obrazovku teraz neviem prečítať.");
        AppControl.Node snap = copyNode(root, 0);
        AppControl.Node field = AppControl.findField(snap, fieldHint);
        String result;
        if (field == null) {
            result = "failed|" + (en ? "No text field on screen."
                    : "Na obrazovke nie je textové pole.");
        } else {
            AccessibilityNodeInfo live = findLive(root, field);
            boolean ok = false;
            if (live != null && !live.isPassword()) {
                live.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                live.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                Bundle args = new Bundle();
                args.putCharSequence(
                        AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                        text);
                ok = live.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            }
            result = ok
                    ? "done|" + (en ? "Typed: " : "Napísané: ") + text
                    : "failed|" + (en ? "Typing failed." : "Písanie zlyhalo.");
        }
        root.recycle();
        return result;
    }

    public String scroll(String direction, boolean en) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        boolean down = !"up".equals(direction) && !"hore".equals(direction);
        boolean ok = false;
        if (root != null) {
            AccessibilityNodeInfo scroller = findScrollable(root, 0);
            if (scroller != null) {
                ok = scroller.performAction(down
                        ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            }
            root.recycle();
        }
        if (!ok) ok = swipe(down);
        return ok ? "done|" + (en ? "Scrolled " : "Scrollované ")
                        + (down ? (en ? "down." : "dole.") : (en ? "up." : "hore."))
                  : "failed|" + (en ? "Scroll failed." : "Scroll zlyhal.");
    }

    public String globalAction(String which, boolean en) {
        int action;
        String label;
        switch (which) {
            case "back": action = GLOBAL_ACTION_BACK;
                label = en ? "Back." : "Späť."; break;
            case "home": action = GLOBAL_ACTION_HOME;
                label = en ? "Home screen." : "Domovská obrazovka."; break;
            case "recents": action = GLOBAL_ACTION_RECENTS;
                label = en ? "Recent apps." : "Nedávne appky."; break;
            default: return "failed|?";
        }
        boolean ok = performGlobalAction(action);
        return (ok ? "done|" : "failed|") + label;
    }

    // ---------------- helpers ----------------
    private AccessibilityNodeInfo findLive(AccessibilityNodeInfo root,
                                           AppControl.Node target) {
        Rect want = new Rect(target.left, target.top, target.right, target.bottom);
        return findLiveRec(root, target, want, 0);
    }
    private AccessibilityNodeInfo findLiveRec(AccessibilityNodeInfo n,
                                              AppControl.Node target,
                                              Rect want, int depth) {
        if (n == null || depth > 16) return null;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        String label = n.isPassword() ? ""
                : n.getText() != null ? String.valueOf(n.getText())
                : n.getContentDescription() != null
                        ? String.valueOf(n.getContentDescription()) : "";
        if (r.equals(want) && label.trim().equals(target.label())) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo child = n.getChild(i);
            if (child != null) {
                AccessibilityNodeInfo hit = findLiveRec(child, target, want, depth + 1);
                if (hit != null) return hit;
                child.recycle();
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findScrollable(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 16) return null;
        if (n.isScrollable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo child = n.getChild(i);
            if (child != null) {
                AccessibilityNodeInfo hit = findScrollable(child, depth + 1);
                if (hit != null) return hit;
                child.recycle();
            }
        }
        return null;
    }

    private boolean tapAt(AppControl.Node target, boolean longPress) {
        int x = (target.left + target.right) / 2;
        int y = (target.top + target.bottom) / 2;
        if (x <= 0 || y <= 0) return false;
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(
                        path, 0, longPress ? 650 : 90))
                .build();
        return dispatchGesture(gesture, null, null);
    }

    private boolean swipe(boolean down) {
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int x = dm.widthPixels / 2;
        int y1 = (int) (dm.heightPixels * (down ? 0.72 : 0.30));
        int y2 = (int) (dm.heightPixels * (down ? 0.30 : 0.72));
        Path path = new Path();
        path.moveTo(x, y1);
        path.lineTo(x, y2);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 320))
                .build();
        return dispatchGesture(gesture, null, null);
    }

    // ---------------- eyes (v2.6) ----------------
    /** Screenshot of the active window via Accessibility (API 30+).
     *  Blocking with timeout; null when Android/app refuses
     *  (FLAG_SECURE, old API, rate limit). Caller must run the
     *  VisionCore privacy gate BEFORE calling this and must recycle
     *  the bitmap. The image is never saved here. */
    public Bitmap takeScreenshotBitmap() {
        if (Build.VERSION.SDK_INT < 30) return null;
        final Bitmap[] out = new Bitmap[1];
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY,
                    new java.util.concurrent.Executor() {
                        @Override public void execute(Runnable r) {
                            new Thread(r).start();
                        }
                    },
                    new TakeScreenshotCallback() {
                        @Override public void onSuccess(
                                ScreenshotResult result) {
                            try {
                                HardwareBuffer buffer =
                                        result.getHardwareBuffer();
                                Bitmap wrapped = Bitmap.wrapHardwareBuffer(
                                        buffer, result.getColorSpace());
                                if (wrapped != null) {
                                    out[0] = wrapped.copy(
                                            Bitmap.Config.ARGB_8888, false);
                                    wrapped.recycle();
                                }
                                buffer.close();
                            } catch (Exception ignored) {
                                out[0] = null;
                            }
                            latch.countDown();
                        }
                        @Override public void onFailure(int errorCode) {
                            latch.countDown();
                        }
                    });
            latch.await(6, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            return null;
        }
        return out[0];
    }

    /** Tap at screen coordinates (numbered-element click). Runner /
     *  confirmation gating lives in the caller. */
    public boolean clickAt(int x, int y) {
        if (x <= 0 || y <= 0) return false;
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(
                        path, 0, 90))
                .build();
        return dispatchGesture(gesture, null, null);
    }

    // ---------------- Pilot+ (v2.7) ----------------
    /** Center of the element Pilot is about to touch, so the visible
     *  cursor can move there BEFORE the click. Null when unknown. */
    public int[] targetCenter(AppControl.Step step) {
        AppControl.Node snap = snapshot();
        if (snap == null) return null;
        AppControl.Node target = null;
        if (step.type == AppControl.StepType.CLICK
                || step.type == AppControl.StepType.LONG_CLICK) {
            target = AppControl.find(snap, step.arg);
        } else if (step.type == AppControl.StepType.TYPE) {
            target = AppControl.findField(snap, step.arg2);
        }
        if (target == null || target.password) return null;
        int x = (target.left + target.right) / 2;
        int y = (target.top + target.bottom) / 2;
        return x > 0 && y > 0 ? new int[]{x, y} : null;
    }

    /** Alternate approach when text search failed: screenshot + OCR
     *  (eyes from 2.6), find the wanted label among OCR lines and
     *  tap its center. Blocking — background thread only. Privacy
     *  gate runs first; screenshot lives only in memory. */
    public String clickByOcr(String wanted, boolean en) {
        String pkg = currentPackage();
        AppControl.Node tree = snapshot();
        if (!VisionCore.mayCapture(pkg, tree)) {
            return "failed|" + VisionCore.captureRefusal(pkg, tree, en);
        }
        Bitmap shot = takeScreenshotBitmap();
        if (shot == null) {
            return "failed|" + (en
                    ? "Screenshot not available for OCR click."
                    : "Screenshot pre OCR klik nie je dostupný.");
        }
        try {
            Vision.Analysis an = Vision.analyze(shot, true, false, false);
            String w = Commands.fold(wanted);
            VisionCore.OcrLine best = null;
            int bestScore = 0;
            for (VisionCore.OcrLine line : an.ocr) {
                String label = Commands.fold(line.text);
                int score = label.equals(w) ? 100
                        : label.startsWith(w) ? 80
                        : label.contains(w) ? 60 : 0;
                if (score > bestScore) { bestScore = score; best = line; }
            }
            if (best == null || bestScore < 60) {
                return "failed|" + (en
                        ? "OCR did not find: " + wanted
                        : "OCR nenašlo: " + wanted);
            }
            int x = (best.left + best.right) / 2;
            int y = (best.top + best.bottom) / 2;
            boolean ok = clickAt(x, y);
            return ok
                    ? "done|" + (en ? "Clicked via OCR: " : "Kliknuté cez OCR: ")
                            + best.text
                    : "failed|" + (en ? "OCR click failed." : "OCR klik zlyhal.");
        } finally {
            shot.recycle();
        }
    }

    // ---------------- floating STOP ----------------
    public void showStopButton(Runnable onStop) {
        stopCallback = onStop;
        if (stopButton != null) return;
        try {
            Button b = new Button(this);
            b.setText("■ STOP");
            b.setTextColor(Color.WHITE);
            b.setBackgroundColor(0xCCC62828);
            b.setOnClickListener(v -> {
                Runnable cb = stopCallback;
                hideStopButton();
                if (cb != null) cb.run();
            });
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.END;
            lp.x = 24; lp.y = 140;
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm != null) {
                wm.addView(b, lp);
                stopButton = b;
            }
        } catch (Exception ignored) {
            stopButton = null;
        }
    }

    public void hideStopButton() {
        if (stopButton != null) {
            try {
                WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                if (wm != null) wm.removeView(stopButton);
            } catch (Exception ignored) {}
            stopButton = null;
        }
        stopCallback = null;
    }
}

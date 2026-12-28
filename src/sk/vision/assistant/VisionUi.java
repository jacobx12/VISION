package sk.vision.assistant;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.Collections;

/** Eyes screen (v2.6): camera preview (front/back), one-tap analysis
 *  (OCR + QR/barcode + labels, on-device), menu translation, screen
 *  vision, privacy switches and the eyes log. Photos are analysed in
 *  memory; saving/sharing happens only on the user's explicit tap. */
public final class VisionUi {
    private VisionUi() {}

    private static CameraDevice camera;
    private static CameraCaptureSession session;
    private static ImageReader reader;
    private static HandlerThread thread;
    private static Handler bg;
    private static boolean frontCamera = false;
    private static Bitmap lastPhoto;
    private static Vision.Analysis lastAnalysis;

    public static void build(MainActivity a) {
        boolean en = "en".equals(a.uiLang());
        LinearLayout head = a.card(en ? "👁 EYES" : "👁 OČI");
        head.addView(a.text(en
            ? "VISION sees the screen and through the camera. OCR, QR "
              + "codes and object labels run on-device (ML Kit); photos "
              + "and screenshots are not saved or sent unless you say so."
            : "VISION vidí obrazovku aj kamerou. OCR, QR kódy a označky "
              + "objektov bežia v telefóne (ML Kit); fotky a screenshoty "
              + "sa neukladajú ani neposielajú, kým to sám nepovieš.",
                14, MainActivity.TEXT, false));
        a.content.addView(head);

        // ---- screen vision ----
        LinearLayout screen = a.card(en ? "SCREEN VISION" : "VIDENIE OBRAZOVKY");
        boolean access = AccessService.isEnabled(a);
        screen.addView(a.text(access
            ? (en ? "App control is on. \"What is on screen\" reads the "
                    + "tree + OCR and numbers the elements."
                  : "Ovládanie appiek je zapnuté. „Čo je na obrazovke“ "
                    + "prečíta strom + OCR a očísluje prvky.")
            : (en ? "App control is off. Enable VISION app control in "
                    + "phone settings (Accessibility) so I can see other "
                    + "apps. Bank/password screens are always refused."
                  : "Ovládanie appiek je vypnuté. Zapni VISION ovládanie "
                    + "appiek v nastaveniach telefónu (Prístupnosť), aby "
                    + "som videl iné appky. Bankové a heslové obrazovky "
                    + "vždy odmietnem."),
                14, MainActivity.TEXT, false));
        LinearLayout srow = a.row();
        Button look = a.button(en ? "👁 What is on screen"
                                  : "👁 Čo je na obrazovke", true);
        look.setOnClickListener(v -> {
            a.showScreen("chat");
            a.runCommand(en ? "what is on screen" : "čo je na obrazovke",
                    false);
        });
        srow.addView(look);
        if (!access) {
            Button open = a.button(en ? "Accessibility settings"
                                      : "Nastavenia prístupnosti", false);
            open.setOnClickListener(v -> {
                try {
                    a.startActivity(new android.content.Intent(
                            android.provider.Settings
                                    .ACTION_ACCESSIBILITY_SETTINGS));
                } catch (Exception e) {
                    a.toast(en ? "Settings not found."
                               : "Nastavenia sa nenašli.");
                }
            });
            srow.addView(open);
        }
        screen.addView(srow);
        a.content.addView(screen);

        // ---- camera ----
        LinearLayout cam = a.card(en ? "CAMERA EYES" : "KAMERA");
        boolean permitted = a.checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
        if (!permitted) {
            cam.addView(a.text(en
                ? "Camera permission is needed only here, when you tap "
                  + "Analyse. Nothing is recorded in the background."
                : "Povolenie kamery treba len tu, keď ťukneš Analyzovať. "
                  + "Na pozadí sa nič nenahráva.",
                    14, MainActivity.TEXT, false));
            Button grant = a.button(en ? "Allow camera" : "Povoliť kameru",
                    true);
            grant.setOnClickListener(v -> a.requestPermissions(
                    new String[]{Manifest.permission.CAMERA}, 607));
            cam.addView(grant);
            a.content.addView(cam);
        } else {
            TextureView preview = new TextureView(a);
            int h = a.dp(320);
            preview.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, h));
            cam.addView(preview);
            TextView status = a.text(en ? "Camera starting…"
                                        : "Kamera sa spúšťa…",
                    13, MainActivity.MUTED, false);
            cam.addView(status);
            TextView result = a.text("", 14, MainActivity.TEXT, false);
            LinearLayout crow = a.row();
            Button analyze = a.button(en ? "👁 Analyse" : "👁 Analyzovať",
                    true);
            analyze.setOnClickListener(v -> captureAndAnalyze(a, en, result,
                    status));
            crow.addView(analyze);
            Button flip = a.button(frontCamera
                    ? (en ? "Back camera" : "Zadná kamera")
                    : (en ? "Front camera" : "Predná kamera"), false);
            flip.setOnClickListener(v -> {
                frontCamera = !frontCamera;
                closeCamera();
                a.showScreen("oci");
            });
            crow.addView(flip);
            cam.addView(crow);
            LinearLayout crow2 = a.row();
            Button translate = a.button(en ? "Translate text"
                                           : "Preložiť text", false);
            translate.setOnClickListener(v -> translateLast(a, en, result));
            crow2.addView(translate);
            Button save = a.button(en ? "Save photo" : "Uložiť fotku",
                    false);
            save.setOnClickListener(v -> saveLast(a, en));
            crow2.addView(save);
            Button remember = a.button(en ? "Save text to memory"
                                          : "Uložiť text do pamäte", false);
            remember.setOnClickListener(v -> rememberLast(a, en));
            crow2.addView(remember);
            cam.addView(crow2);
            cam.addView(result);
            a.content.addView(cam);
            startPreview(a, preview, status, en);
        }

        // ---- examples ----
        LinearLayout ex = a.card(en ? "TRY IT" : "VYSKÚŠAJ");
        String[][] examples = en
            ? new String[][]{
                {"What is on screen", "what is on screen"},
                {"Read the screen", "read screen"},
                {"Click number 1", "click number 1"},
                {"Open eyes", "open eyes"}}
            : new String[][]{
                {"Čo je na obrazovke", "čo je na obrazovke"},
                {"Prečítaj obrazovku", "prečítaj obrazovku"},
                {"Klikni na číslo 1", "klikni na číslo 1"},
                {"Otvor oči", "otvor oči"}};
        for (String[] e : examples) {
            Button b = a.button(e[0], false);
            b.setOnClickListener(v -> {
                closeCamera();
                a.showScreen("chat");
                a.runCommand(e[1], false);
            });
            ex.addView(b);
        }
        a.content.addView(ex);

        // ---- privacy ----
        LinearLayout priv = a.card(en ? "PRIVACY" : "SÚKROMIE");
        priv.addView(a.text(en
            ? "Bank, payment and password screens are never captured. "
              + "The AI brain receives OCR text, not the image, unless "
              + "you allow images below. Every use of the eyes is "
              + "logged (what, never the content)."
            : "Bankové, platobné a heslové obrazovky nikdy nezachytím. "
              + "AI mozog dostáva OCR text, nie obrázok, kým nižšie "
              + "obrázky nedovolíš. Každé použitie očí je v logu "
              + "(čo, nikdy obsah).",
                14, MainActivity.TEXT, false));
        Ext.addToggle(a, priv,
                en ? "Allow sending images to the AI brain"
                   : "Dovoliť posielať obrázky AI mozgu",
                "eyes_send_image", false);
        String log = a.store.get("eyes_log", "");
        priv.addView(a.text(log.isEmpty()
                ? (en ? "Eyes log is empty." : "Log očí je prázdny.")
                : log, 12, MainActivity.MUTED, false));
        a.content.addView(priv);
    }

    // ---------------- camera plumbing ----------------
    private static void startPreview(MainActivity a, TextureView preview,
                                     TextView status, boolean en) {
        preview.setSurfaceTextureListener(
                new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(
                    SurfaceTexture surface, int w, int h) {
                openCamera(a, preview, status, en);
            }
            @Override public void onSurfaceTextureSizeChanged(
                    SurfaceTexture surface, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(
                    SurfaceTexture surface) {
                closeCamera();
                return true;
            }
            @Override public void onSurfaceTextureUpdated(
                    SurfaceTexture surface) {}
        });
        if (preview.isAvailable()) openCamera(a, preview, status, en);
    }

    private static void openCamera(MainActivity a, TextureView preview,
                                   TextView status, boolean en) {
        closeCamera();
        try {
            thread = new HandlerThread("ultron-eyes");
            thread.start();
            bg = new Handler(thread.getLooper());
            CameraManager cm = (CameraManager) a.getSystemService(
                    android.content.Context.CAMERA_SERVICE);
            String chosen = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(
                        CameraCharacteristics.LENS_FACING);
                boolean isFront = facing != null && facing
                        == CameraCharacteristics.LENS_FACING_FRONT;
                if (isFront == frontCamera) { chosen = id; break; }
                if (chosen == null) chosen = id;
            }
            if (chosen == null) {
                status.setText(en ? "No camera found."
                                  : "Kamera sa nenašla.");
                return;
            }
            reader = ImageReader.newInstance(1920, 1440,
                    ImageFormat.JPEG, 2);
            final String cameraId = chosen;
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice device) {
                    camera = device;
                    try {
                        SurfaceTexture st = preview.getSurfaceTexture();
                        if (st == null) return;
                        st.setDefaultBufferSize(1280, 960);
                        Surface previewSurface = new Surface(st);
                        device.createCaptureSession(
                                java.util.Arrays.asList(previewSurface,
                                        reader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(
                                    CameraCaptureSession s) {
                                session = s;
                                try {
                                    CaptureRequest.Builder req = device
                                            .createCaptureRequest(
                                                    CameraDevice
                                                            .TEMPLATE_PREVIEW);
                                    req.addTarget(previewSurface);
                                    req.set(CaptureRequest.CONTROL_AF_MODE,
                                            CaptureRequest
                                                    .CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                    s.setRepeatingRequest(req.build(),
                                            null, bg);
                                    a.ui.post(() -> status.setText(en
                                        ? "Camera ready. Point and tap Analyse."
                                        : "Kamera pripravená. Namier a ťukni Analyzovať."));
                                } catch (Exception e) {
                                    a.ui.post(() -> status.setText(
                                            "Kamera: " + e.getMessage()));
                                }
                            }
                            @Override public void onConfigureFailed(
                                    CameraCaptureSession s) {
                                a.ui.post(() -> status.setText(en
                                    ? "Camera preview failed."
                                    : "Náhľad kamery zlyhal."));
                            }
                        }, bg);
                    } catch (Exception e) {
                        a.ui.post(() -> status.setText(
                                "Kamera: " + e.getMessage()));
                    }
                }
                @Override public void onDisconnected(CameraDevice device) {
                    device.close();
                    camera = null;
                }
                @Override public void onError(CameraDevice device,
                                              int error) {
                    device.close();
                    camera = null;
                    a.ui.post(() -> status.setText(en
                        ? "Camera error " + error
                        : "Chyba kamery " + error));
                }
            }, bg);
        } catch (CameraAccessException | SecurityException e) {
            status.setText((en ? "Camera unavailable: "
                               : "Kamera nedostupná: ") + e.getMessage());
        }
    }

    static void closeCamera() {
        try { if (session != null) session.close(); } catch (Exception ignored) {}
        try { if (camera != null) camera.close(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        session = null; camera = null; reader = null;
        if (thread != null) {
            thread.quitSafely();
            thread = null;
            bg = null;
        }
    }

    private static void captureAndAnalyze(MainActivity a, boolean en,
                                          TextView result,
                                          TextView status) {
        if (camera == null || session == null || reader == null) {
            status.setText(en ? "Camera is not ready yet."
                              : "Kamera ešte nie je pripravená.");
            return;
        }
        status.setText(en ? "Looking…" : "Pozerám sa…");
        reader.setOnImageAvailableListener(r -> {
            Image image = null;
            try {
                image = r.acquireLatestImage();
                if (image == null) return;
                ByteBuffer buffer = image.getPlanes()[0].getBuffer();
                byte[] bytes = new byte[buffer.remaining()];
                buffer.get(bytes);
                Bitmap bmp = BitmapFactory.decodeByteArray(
                        bytes, 0, bytes.length);
                if (bmp != null) {
                    Matrix m = new Matrix();
                    m.postRotate(frontCamera ? 270 : 90);
                    Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0,
                            bmp.getWidth(), bmp.getHeight(), m, true);
                    if (rotated != bmp) bmp.recycle();
                    lastPhoto = rotated;
                    Vision.Analysis an = Vision.analyze(rotated,
                            true, true, true);
                    lastAnalysis = an;
                    Vision.logEyes(a, en ? "camera analysis"
                                         : "analýza kamery",
                            frontCamera ? "front" : "back");
                    String text = an.format(en);
                    a.ui.post(() -> {
                        result.setText(text);
                        status.setText(en ? "Done. Source: eyes (OCR/QR/labels on-device)."
                                          : "Hotové. Zdroj: oči (OCR/QR/označky v telefóne).");
                        a.addAssistantMessage(text, true);
                    });
                }
            } catch (Exception e) {
                a.ui.post(() -> status.setText(
                        (en ? "Analysis failed: " : "Analýza zlyhala: ")
                                + e.getMessage()));
            } finally {
                if (image != null) image.close();
            }
        }, bg);
        try {
            CaptureRequest.Builder req = camera.createCaptureRequest(
                    CameraDevice.TEMPLATE_STILL_CAPTURE);
            req.addTarget(reader.getSurface());
            req.set(CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            req.set(CaptureRequest.JPEG_ORIENTATION, 0);
            session.capture(req.build(), null, bg);
        } catch (Exception e) {
            status.setText((en ? "Capture failed: " : "Fotenie zlyhalo: ")
                    + e.getMessage());
        }
    }

    private static void translateLast(MainActivity a, boolean en,
                                      TextView result) {
        if (lastAnalysis == null || lastAnalysis.ocr.isEmpty()) {
            a.toast(en ? "Analyse a photo with text first."
                       : "Najprv analyzuj fotku s textom.");
            return;
        }
        String plain = VisionCore.ocrPlainText(lastAnalysis.ocr, 1500);
        String translated = Tools.translateOffline(plain);
        String text = (en ? "Original:\n" : "Originál:\n") + plain
                + (en ? "\n\nTranslation (offline dictionary; AI brain "
                        + "translates better):\n"
                      : "\n\nPreklad (offline slovník; AI mozog preloží "
                        + "lepšie):\n")
                + translated;
        result.setText(text);
        Vision.logEyes(a, en ? "menu translation" : "preklad menu", "");
        a.addAssistantMessage(text, false);
    }

    private static void saveLast(MainActivity a, boolean en) {
        if (lastPhoto == null) {
            a.toast(en ? "Analyse a photo first."
                       : "Najprv analyzuj fotku.");
            return;
        }
        a.confirm(en ? "Save photo?" : "Uložiť fotku?",
                en ? "Save the analysed photo into the app files?"
                   : "Uložiť analyzovanú fotku do súborov appky?",
                () -> new Thread(() -> {
                    try {
                        java.io.File dir = new java.io.File(
                                a.getFilesDir(), "eyes");
                        //noinspection ResultOfMethodCallIgnored
                        dir.mkdirs();
                        java.io.File f = new java.io.File(dir,
                                "photo-" + System.currentTimeMillis()
                                        + ".jpg");
                        java.io.FileOutputStream out =
                                new java.io.FileOutputStream(f);
                        lastPhoto.compress(Bitmap.CompressFormat.JPEG,
                                90, out);
                        out.close();
                        Vision.logEyes(a, en ? "photo saved"
                                             : "fotka uložená", f.getName());
                        a.ui.post(() -> a.toast(en
                                ? "Saved: " + f.getName()
                                : "Uložené: " + f.getName()));
                    } catch (Exception e) {
                        a.ui.post(() -> a.toast(
                                (en ? "Save failed: " : "Uloženie zlyhalo: ")
                                        + e.getMessage()));
                    }
                }).start());
    }

    private static void rememberLast(MainActivity a, boolean en) {
        if (lastAnalysis == null || lastAnalysis.ocr.isEmpty()) {
            a.toast(en ? "Analyse a photo with text first."
                       : "Najprv analyzuj fotku s textom.");
            return;
        }
        String plain = VisionCore.ocrPlainText(lastAnalysis.ocr, 800);
        a.confirm(en ? "Save to memory?" : "Uložiť do pamäte?",
                plain,
                () -> {
                    Store.Fact f = a.store.addFact(plain, "oči");
                    a.reply(en ? "Saved to memory." : "Uložené do pamäte.");
                    a.showUndo(en ? "Saved to memory (eyes)."
                                  : "Uložené do pamäte (oči).",
                            () -> a.store.removeFact(f.id));
                });
    }

    /** Last camera/shared analysis as text for the AI tool. */
    public static String lastAnalysisText() {
        return lastAnalysis == null ? "" : lastAnalysis.format(false);
    }

    /** Shared image into Ultron: analyse and offer actions. */
    public static void showSharedImage(MainActivity a,
                                       android.net.Uri uri) {
        boolean en = "en".equals(a.uiLang());
        a.showScreen("chat");
        new Thread(() -> {
            Bitmap bmp = null;
            try {
                java.io.InputStream in =
                        a.getContentResolver().openInputStream(uri);
                if (in != null) {
                    bmp = BitmapFactory.decodeStream(in);
                    in.close();
                }
            } catch (Exception ignored) {}
            if (bmp == null) {
                a.ui.post(() -> a.reply(en
                    ? "I could not open the shared image."
                    : "Zdieľaný obrázok sa mi nepodarilo otvoriť."));
                return;
            }
            Vision.Analysis an = Vision.analyze(bmp, true, true, true);
            lastPhoto = bmp;
            lastAnalysis = an;
            Vision.logEyes(a, en ? "shared image" : "zdieľaný obrázok", "");
            String text = an.format(en);
            a.ui.post(() -> {
                a.addAssistantMessage(text, true);
                new android.app.AlertDialog.Builder(a)
                        .setTitle(en ? "Shared image" : "Zdieľaný obrázok")
                        .setMessage(AppControl.truncate(text, 900))
                        .setPositiveButton(en ? "Translate text"
                                              : "Preložiť text",
                                (d, w) -> {
                                    String plain = VisionCore
                                            .ocrPlainText(an.ocr, 1500);
                                    a.reply(plain.isEmpty()
                                        ? (en ? "No text to translate."
                                              : "Žiadny text na preklad.")
                                        : Tools.translateOffline(plain));
                                })
                        .setNeutralButton(en ? "Save to memory"
                                             : "Uložiť do pamäte",
                                (d, w) -> rememberLast(a, en))
                        .setNegativeButton(en ? "Close" : "Zavrieť", null)
                        .show();
            });
        }).start();
    }
}

package sk.vision.assistant;

import android.graphics.Bitmap;
import android.graphics.Rect;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.label.ImageLabel;
import com.google.mlkit.vision.label.ImageLabeling;
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Eyes (v2.6): on-device ML Kit OCR / barcode / image labeling and
 *  Accessibility screenshot vision. Everything runs in the phone;
 *  images are analysed in memory and never saved or sent anywhere
 *  by this class. Blocking methods — call from a background thread. */
public final class Vision {
    private Vision() {}

    public static final class Analysis {
        public final List<VisionCore.OcrLine> ocr = new ArrayList<>();
        public final List<VisionCore.BarcodeInfo> codes = new ArrayList<>();
        public final List<VisionCore.LabelInfo> labels = new ArrayList<>();
        public String error = "";
        public String format(boolean en) {
            if (!error.isEmpty()) {
                return (en ? "Eyes failed: " : "Oči zlyhali: ") + error;
            }
            return VisionCore.formatAnalysis(ocr, codes, labels, en);
        }
    }

    /** Last numbered elements from screen vision, for "click number N". */
    static volatile List<VisionCore.Element> lastElements =
            new ArrayList<>();
    static volatile String lastElementsPkg = "";

    private static <T> T await(Task<T> task) throws Exception {
        return Tasks.await(task, 20, TimeUnit.SECONDS);
    }

    /** OCR + codes + labels on one bitmap, fully on-device. */
    public static Analysis analyze(Bitmap bmp, boolean ocr,
                                   boolean codes, boolean labels) {
        Analysis out = new Analysis();
        if (bmp == null) {
            out.error = "no image";
            return out;
        }
        InputImage image = InputImage.fromBitmap(bmp, 0);
        StringBuilder errors = new StringBuilder();
        if (ocr) {
            try {
                Text text = await(TextRecognition.getClient(
                        TextRecognizerOptions.DEFAULT_OPTIONS)
                        .process(image));
                if (text != null) {
                    for (Text.TextBlock block : text.getTextBlocks()) {
                        for (Text.Line line : block.getLines()) {
                            Rect r = line.getBoundingBox();
                            out.ocr.add(new VisionCore.OcrLine(
                                    line.getText(),
                                    r == null ? 0 : r.left,
                                    r == null ? 0 : r.top,
                                    r == null ? 0 : r.right,
                                    r == null ? 0 : r.bottom));
                        }
                    }
                }
            } catch (Exception e) {
                errors.append("OCR: ").append(shortMsg(e)).append(" ");
            }
        }
        if (codes) {
            try {
                List<Barcode> found = await(
                        BarcodeScanning.getClient().process(image));
                if (found != null) {
                    for (Barcode b : found) {
                        String value = b.getRawValue();
                        if (value == null || value.trim().isEmpty()) continue;
                        out.codes.add(new VisionCore.BarcodeInfo(
                                formatName(b.getFormat()), value));
                    }
                }
            } catch (Exception e) {
                errors.append("QR: ").append(shortMsg(e)).append(" ");
            }
        }
        if (labels) {
            try {
                List<ImageLabel> found = await(ImageLabeling.getClient(
                        ImageLabelerOptions.DEFAULT_OPTIONS).process(image));
                if (found != null) {
                    for (ImageLabel l : found) {
                        out.labels.add(new VisionCore.LabelInfo(
                                l.getText(), l.getConfidence()));
                    }
                }
            } catch (Exception e) {
                errors.append("labels: ").append(shortMsg(e)).append(" ");
            }
        }
        if (out.ocr.isEmpty() && out.codes.isEmpty()
                && out.labels.isEmpty() && errors.length() > 0) {
            out.error = errors.toString().trim();
        }
        return out;
    }

    static String formatName(int format) {
        switch (format) {
            case Barcode.FORMAT_QR_CODE: return "QR_CODE";
            case Barcode.FORMAT_EAN_13: return "EAN_13";
            case Barcode.FORMAT_EAN_8: return "EAN_8";
            case Barcode.FORMAT_UPC_A: return "UPC_A";
            case Barcode.FORMAT_UPC_E: return "UPC_E";
            case Barcode.FORMAT_CODE_128: return "CODE_128";
            case Barcode.FORMAT_CODE_39: return "CODE_39";
            case Barcode.FORMAT_CODE_93: return "CODE_93";
            case Barcode.FORMAT_CODABAR: return "CODABAR";
            case Barcode.FORMAT_ITF: return "ITF";
            case Barcode.FORMAT_DATA_MATRIX: return "DATA_MATRIX";
            case Barcode.FORMAT_PDF417: return "PDF417";
            case Barcode.FORMAT_AZTEC: return "AZTEC";
            default: return "CODE";
        }
    }

    private static String shortMsg(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty()
                ? e.getClass().getSimpleName()
                : AppControl.truncate(m, 120);
    }

    /** Log one use of the eyes (what, never the content). */
    static void logEyes(MainActivity a, String what, String detail) {
        try {
            String prev = a.store.get("eyes_log", "");
            String line = new java.text.SimpleDateFormat(
                    "dd.MM. HH:mm", java.util.Locale.ROOT)
                    .format(new java.util.Date())
                    + " " + VisionCore.logLine(what, detail);
            String next = prev.isEmpty() ? line : line + "\n" + prev;
            if (next.length() > 3000) next = next.substring(0, 3000);
            a.store.put("eyes_log", next);
            a.store.log("hotové", "Oči: " + what);
        } catch (Exception ignored) {}
    }

    /**
     * Screen vision: accessibility tree + screenshot OCR merged into
     * numbered elements. Refuses forbidden packages and password
     * screens before any screenshot. The screenshot bitmap lives only
     * in memory for OCR and is recycled here; nothing is saved.
     * Blocking — background thread only.
     */
    public static String screenVision(MainActivity a, boolean en) {
        AccessService svc = AccessService.get();
        if (svc == null) {
            return en
                ? "App control service is not running, so I cannot see "
                  + "the screen. Enable VISION app control in phone "
                  + "settings (Accessibility) first."
                : "Služba ovládania appiek nebeží, takže obrazovku "
                  + "nevidím. Zapni VISION ovládanie appiek v "
                  + "nastaveniach telefónu (Prístupnosť).";
        }
        String pkg = svc.currentPackage();
        AppControl.Node tree = svc.snapshot();
        if (!VisionCore.mayCapture(pkg, tree)) {
            logEyes(a, en ? "screen refused" : "obrazovka odmietnutá", pkg);
            return VisionCore.captureRefusal(pkg, tree, en);
        }
        Bitmap shot = svc.takeScreenshotBitmap();
        List<VisionCore.OcrLine> ocr = new ArrayList<>();
        String shotNote = "";
        if (shot != null) {
            try {
                Analysis an = analyze(shot, true, true, false);
                ocr = an.ocr;
                if (!an.codes.isEmpty()) {
                    shotNote = "\n" + VisionCore.formatAnalysis(
                            new ArrayList<>(), an.codes,
                            new ArrayList<>(), en);
                }
                if (!an.error.isEmpty()) {
                    shotNote += "\n" + (en ? "OCR note: " : "Poznámka OCR: ")
                            + an.error;
                }
            } finally {
                shot.recycle();
            }
        } else {
            shotNote = "\n" + (en
                ? "Screenshot was not available (the app may protect "
                  + "the screen, FLAG_SECURE). Tree text only."
                : "Screenshot nebol dostupný (appka môže obrazovku "
                  + "chrániť, FLAG_SECURE). Len text zo stromu.");
        }
        List<VisionCore.Element> elements =
                VisionCore.numberedElements(tree, ocr, 40);
        lastElements = elements;
        lastElementsPkg = pkg;
        logEyes(a, en ? "screen vision" : "videnie obrazovky", pkg);
        Learning.record(a.store, pkg, "screen_vision",
                shot != null, elements.size() + " elements");
        StringBuilder sb = new StringBuilder();
        sb.append(AppControl.summarize(tree, pkg, en));
        sb.append("\n").append(VisionCore.formatNumbered(elements, en));
        sb.append(shotNote);
        sb.append(en
            ? "\nSource: eyes (accessibility tree + on-device OCR). "
              + "Screenshot was not saved or sent."
            : "\nZdroj: oči (strom prístupnosti + OCR v telefóne). "
              + "Screenshot sa neuložil ani neposlal.");
        return AppControl.truncate(sb.toString(), 4200);
    }

    /** Click a numbered element from the last screen vision. The
     *  caller must have the user's confirmation first (Pilot plan). */
    public static String clickNumbered(MainActivity a, int number,
                                       boolean en) {
        AccessService svc = AccessService.get();
        if (svc == null) {
            return en ? "App control service is not running."
                      : "Služba ovládania appiek nebeží.";
        }
        String pkg = svc.currentPackage();
        if (AppControl.isForbiddenPackage(pkg)) {
            return VisionCore.captureRefusal(pkg, null, en);
        }
        if (!pkg.equals(lastElementsPkg)) {
            return en
                ? "The screen changed since I looked. Ask me what is "
                  + "on screen first, then pick a number."
                : "Obrazovka sa od môjho pohľadu zmenila. Najprv sa "
                  + "opýtaj, čo je na obrazovke, potom vyber číslo.";
        }
        VisionCore.Element target = null;
        for (VisionCore.Element e : lastElements) {
            if (e.number == number) { target = e; break; }
        }
        if (target == null) {
            return en ? "No element number " + number
                        + ". Ask me what is on screen first."
                      : "Prvok číslo " + number + " nemám. Najprv sa "
                        + "opýtaj, čo je na obrazovke.";
        }
        boolean ok = svc.clickAt(target.cx, target.cy);
        Learning.record(a.store, pkg, "click_number", ok, target.label);
        logEyes(a, en ? "click numbered" : "klik na číslo",
                number + " " + target.label);
        return ok
            ? (en ? "Clicked number " : "Kliknuté na číslo ")
              + number + ": " + target.label
            : (en ? "Click failed on number " : "Kliknutie zlyhalo na číslo ")
              + number + ": " + target.label;
    }
}

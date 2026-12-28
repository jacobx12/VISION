package sk.vision.assistant;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Transcribe screen (v2.9): offline Whisper transcription of
 *  recordings. Model choice (tiny/base) with download/import/delete,
 *  explicit SK/EN language, recordings from filesDir/nahravky
 *  (Meeting scribe) plus SAF audio import, transcription with
 *  progress and [mm:ss] lines, then summary / save-to-memory /
 *  copy — saving happens only on the user's tap plus confirmation.
 *  Audio and transcripts stay on the phone; nothing is sent.
 *
 *  Integration: showScreen case "prepis" -> TranscribeUi.build(a),
 *  and MainActivity.onActivityResult must offer the result to
 *  TranscribeUi.onActivityResult(...) before its own
 *  resultCode/data.getData() early return, because a multi-file
 *  SAF pick can carry the uris only in ClipData. */
public final class TranscribeUi {
    private TranscribeUi() {}

    public static final String SCREEN = "prepis";
    /** SAF request codes; 501-506 are taken in MainActivity. */
    public static final int REQ_TRANSCRIBE_AUDIO_IMPORT = 507;
    public static final int REQ_TRANSCRIBE_MODEL_IMPORT = 508;

    private static String selectedPath = "";
    private static Transcribe.Result lastResult;
    private static String lastSourceName = "";
    private static String lastSummary = "";
    private static String partialText = "";
    private static String modelStatus = "";
    private static String transcribeStatus = "";

    static boolean en(MainActivity a) { return Ext.en(a); }
    static String L(MainActivity a, String sk, String en) {
        return Ext.L(a, sk, en);
    }

    private static String selectedModel(MainActivity a) {
        String stored = a.store.get("transcribe_model", "");
        if (Transcribe.isModel(stored)) return stored;
        if (Transcribe.modelReady(a, Transcribe.BASE)) return Transcribe.BASE;
        if (Transcribe.modelReady(a, Transcribe.TINY)) return Transcribe.TINY;
        return Transcribe.BASE; // recommended for Slovak
    }

    private static String selectedLanguage(MainActivity a) {
        String stored = a.store.get("transcribe_lang", "");
        if ("sk".equals(stored) || "en".equals(stored)) return stored;
        return en(a) ? "en" : "sk";
    }

    private static void refresh(MainActivity a) {
        if (SCREEN.equals(a.currentScreen)) a.showScreen(SCREEN);
    }

    public static void build(MainActivity a) {
        String model = selectedModel(a);
        String language = selectedLanguage(a);
        buildHead(a);
        buildModel(a, model);
        buildLanguage(a, language);
        buildRecordings(a);
        buildTranscribe(a, model, language);
    }

    // ---------------- head ----------------
    private static void buildHead(MainActivity a) {
        LinearLayout head = a.card(L(a, "🎙 PREPIS NAHRÁVOK",
                "🎙 TRANSCRIBE RECORDINGS"));
        head.addView(a.text(L(a,
                "Offline prepis nahrávok a stretnutí modelom Whisper "
                + "priamo v telefóne — zvuk ani prepis nikam neodchádza. "
                + "Angličtina je dobrá aj na malom modeli; slovenčina je "
                + "experimentálna, pre ňu odporúčam väčší model base "
                + "a aj tak čakaj chyby v menách a tichej reči.",
                "Offline transcription of recordings and meetings with "
                + "Whisper right on the phone — audio and transcript "
                + "never leave it. English is good even on the small "
                + "model; Slovak is experimental, use the larger base "
                + "model for it and still expect mistakes in names and "
                + "quiet speech."),
                14, MainActivity.TEXT, false));
        a.content.addView(head);
    }

    // ---------------- model ----------------
    private static void buildModel(MainActivity a, String model) {
        LinearLayout card = a.card(L(a, "MODEL WHISPER", "WHISPER MODEL"));
        LinearLayout row = a.row();
        for (String id : Transcribe.modelIds()) {
            boolean ready = Transcribe.modelReady(a, id);
            Button b = a.button((ready ? "● " : "○ ") + id + " ("
                    + Transcribe.modelSizeText(id) + ")",
                    id.equals(model));
            b.setOnClickListener(v -> {
                a.store.put("transcribe_model", id);
                modelStatus = "";
                refresh(a);
            });
            row.addView(b);
        }
        card.addView(row);
        card.addView(a.text(L(a,
                "tiny: rýchlejší, slabší — hlavne angličtina. "
                + "base: pomalší, pre slovenčinu odporúčaný. "
                + "Model sa sťahuje raz (Wi-Fi odporúčaná), potom prepis "
                + "funguje aj offline. Whisper je MIT licencia.",
                "tiny: faster, weaker — mainly English. "
                + "base: slower, recommended for Slovak. "
                + "The model downloads once (Wi-Fi recommended), then "
                + "transcription works offline. Whisper is MIT licensed."),
                12, MainActivity.MUTED, false));

        boolean ready = Transcribe.modelReady(a, model);
        int present = Transcribe.presentFiles(a, model);
        long have = Transcribe.downloadedBytes(a, model);
        String state;
        if (ready) {
            state = "● " + L(a, "Model " + model + " je pripravený.",
                    "Model " + model + " is ready.");
        } else if (have > 0) {
            state = "○ " + L(a,
                    "Model " + model + " je neúplný (" + present + "/3 "
                    + "súborov, " + Transcribe.sizeText(have) + " z "
                    + Transcribe.modelSizeText(model)
                    + ") — stiahnutie bude pokračovať.",
                    "Model " + model + " is incomplete (" + present
                    + "/3 files, " + Transcribe.sizeText(have) + " of "
                    + Transcribe.modelSizeText(model)
                    + ") — the download will resume.");
        } else {
            state = "○ " + L(a, "Model " + model + " nie je stiahnutý.",
                    "Model " + model + " is not downloaded.");
        }
        card.addView(a.text(state, 13, MainActivity.TEXT, true));

        TextView progress = a.text(modelStatus, 13, MainActivity.MUTED,
                false);
        card.addView(progress);

        LinearLayout actions = a.row();
        boolean downloading = Transcribe.isDownloading();
        Button download = a.button(downloading
                ? L(a, "Zrušiť sťahovanie", "Cancel download")
                : (ready ? L(a, "Skontrolovať / opraviť",
                        "Verify / repair")
                         : L(a, "Stiahnuť model", "Download model")),
                !ready && !downloading);
        download.setOnClickListener(v -> {
            if (Transcribe.isDownloading()) {
                Transcribe.cancelDownload();
                modelStatus = L(a, "Ruším…", "Cancelling…");
                progress.setText(modelStatus);
                return;
            }
            modelStatus = L(a, "Sťahujem model " + model + "…",
                    "Downloading model " + model + "…");
            progress.setText(modelStatus);
            download.setText(L(a, "Zrušiť sťahovanie", "Cancel download"));
            Transcribe.download(a, model, en(a), new Transcribe.Progress() {
                @Override public void onProgress(long done, long total) {
                    modelStatus = Transcribe.sizeText(done) + " / "
                            + Transcribe.sizeText(total) + " ("
                            + (total == 0 ? 0 : done * 100 / total) + " %)";
                    a.ui.post(() -> {
                        if (progress.isAttachedToWindow()) {
                            progress.setText(modelStatus);
                        }
                    });
                }
                @Override public void onDone(boolean ok, String message) {
                    modelStatus = message;
                    a.ui.post(() -> {
                        a.toast(message);
                        a.store.log(ok ? "hotové" : "zlyhalo",
                                "Whisper model " + model + ": " + message);
                        refresh(a);
                    });
                }
            });
        });
        actions.addView(download);

        Button importBtn = a.button(L(a, "Importovať súbory",
                "Import files"), false);
        importBtn.setOnClickListener(v -> pickFiles(a,
                REQ_TRANSCRIBE_MODEL_IMPORT, "*/*", true));
        actions.addView(importBtn);

        if (have > 0 && !downloading) {
            Button delete = a.button(L(a, "Zmazať model",
                    "Delete model"), false);
            delete.setOnClickListener(v -> a.confirm(
                    L(a, "Zmazať model " + model + "?",
                            "Delete model " + model + "?"),
                    L(a, "Uvoľní sa " + Transcribe.sizeText(have)
                            + ". Prepis týmto modelom prestane fungovať, "
                            + "kým ho znova nestiahneš alebo neimportuješ.",
                            "Frees " + Transcribe.sizeText(have)
                            + ". Transcription with this model stops "
                            + "working until you download or import it "
                            + "again."),
                    () -> {
                        boolean ok = Transcribe.deleteModel(a, model);
                        modelStatus = ok
                                ? L(a, "Model " + model + " zmazaný.",
                                        "Model " + model + " deleted.")
                                : L(a, "Model sa nedá zmazať práve teraz.",
                                        "The model cannot be deleted now.");
                        a.toast(modelStatus);
                        refresh(a);
                    }));
            actions.addView(delete);
        }
        card.addView(actions);
        card.addView(a.text(L(a,
                "Import: vyber 3 súbory modelu naraz ("
                + model + "-encoder.int8.onnx, " + model
                + "-decoder.int8.onnx, " + model
                + "-tokens.txt) — každý overím SHA-256, cudzí súbor "
                + "odmietnem.",
                "Import: pick the 3 model files at once ("
                + model + "-encoder.int8.onnx, " + model
                + "-decoder.int8.onnx, " + model
                + "-tokens.txt) — each is SHA-256 verified, foreign "
                + "files are refused."),
                12, MainActivity.MUTED, false));
        a.content.addView(card);
    }

    // ---------------- language ----------------
    private static void buildLanguage(MainActivity a, String language) {
        LinearLayout card = a.card(L(a, "JAZYK NAHRÁVKY",
                "RECORDING LANGUAGE"));
        LinearLayout row = a.row();
        String[][] langs = {
            {"sk", L(a, "Slovenčina", "Slovak")},
            {"en", L(a, "Angličtina", "English")},
        };
        for (String[] lang : langs) {
            Button b = a.button(lang[1], lang[0].equals(language));
            b.setOnClickListener(v -> {
                a.store.put("transcribe_lang", lang[0]);
                refresh(a);
            });
            row.addView(b);
        }
        card.addView(row);
        card.addView(a.text(L(a,
                "Vyber jazyk, ktorým sa v nahrávke hovorí. Automatickú "
                + "detekciu Whisper cez sherpa-onnx spoľahlivo nevie, "
                + "preto tu nie je — zlý jazyk = zlý prepis.",
                "Pick the language spoken in the recording. Whisper "
                + "through sherpa-onnx has no reliable auto-detection, "
                + "so it is not offered — wrong language, wrong "
                + "transcript."),
                12, MainActivity.MUTED, false));
        a.content.addView(card);
    }

    // ---------------- recordings ----------------
    private static void buildRecordings(MainActivity a) {
        LinearLayout card = a.card(L(a, "NAHRÁVKY", "RECORDINGS"));
        Button importBtn = a.button(L(a, "Importovať audio súbor",
                "Import audio file"), false);
        importBtn.setOnClickListener(v -> pickFiles(a,
                REQ_TRANSCRIBE_AUDIO_IMPORT, "audio/*", false));
        card.addView(importBtn);
        card.addView(a.text(L(a,
                "Nahrávky z Meeting scribe sa tu objavia samé. Import "
                + "skopíruje vybraný súbor (m4a/aac/mp3/wav/ogg…) do "
                + "súborov appky, originál zostáva nedotknutý.",
                "Meeting scribe recordings appear here on their own. "
                + "Import copies the picked file (m4a/aac/mp3/wav/ogg…) "
                + "into the app files; the original stays untouched."),
                12, MainActivity.MUTED, false));

        File[] recordings = Transcribe.listRecordings(a);
        if (recordings.length == 0) {
            card.addView(a.text(L(a,
                    "Zatiaľ žiadna nahrávka. Nahraj stretnutie cez "
                    + "Meeting scribe alebo importuj audio súbor.",
                    "No recordings yet. Record a meeting with Meeting "
                    + "scribe or import an audio file."),
                    13, MainActivity.MUTED, false));
        }
        SimpleDateFormat df = new SimpleDateFormat("dd.MM. HH:mm",
                Locale.ROOT);
        int shown = Math.min(recordings.length, 30);
        for (int i = 0; i < shown; i++) {
            final File file = recordings[i];
            boolean selected = file.getAbsolutePath().equals(selectedPath);
            Button b = a.button((selected ? "● " : "○ ") + file.getName()
                    + " · " + Transcribe.sizeText(file.length())
                    + " · " + df.format(new Date(file.lastModified())),
                    selected);
            b.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            b.setOnClickListener(v -> {
                if (!file.getAbsolutePath().equals(selectedPath)) {
                    selectedPath = file.getAbsolutePath();
                    lastResult = null;
                    lastSummary = "";
                    partialText = "";
                    transcribeStatus = "";
                }
                refresh(a);
            });
            card.addView(b);
        }
        if (recordings.length > shown) {
            card.addView(a.text(L(a,
                    "Zobrazených " + shown + " najnovších z "
                    + recordings.length + " nahrávok.",
                    "Showing the " + shown + " newest of "
                    + recordings.length + " recordings."),
                    12, MainActivity.MUTED, false));
        }
        a.content.addView(card);
    }

    // ---------------- transcription ----------------
    private static void buildTranscribe(MainActivity a, String model,
                                        String language) {
        LinearLayout card = a.card(L(a, "PREPIS", "TRANSCRIPTION"));
        final File selected = selectedPath.isEmpty()
                ? null : new File(selectedPath);
        boolean hasFile = selected != null && selected.isFile();
        card.addView(a.text(hasFile
                ? L(a, "Vybraná nahrávka: ", "Selected recording: ")
                        + selected.getName() + " · "
                        + Transcribe.sizeText(selected.length())
                        + " · model " + model + " · "
                        + language.toUpperCase(Locale.ROOT)
                : L(a, "Najprv vyber nahrávku vyššie.",
                        "Pick a recording above first."),
                13, MainActivity.TEXT, false));

        TextView status = a.text(transcribeStatus, 13, MainActivity.MUTED,
                false);
        card.addView(status);

        boolean running = Transcribe.isTranscribing();
        LinearLayout row = a.row();
        Button start = a.button(running
                ? L(a, "Prepisujem…", "Transcribing…")
                : L(a, "🎙 Prepísať", "🎙 Transcribe"), true);
        start.setEnabled(!running);
        Button cancel = a.button(L(a, "Zrušiť prepis",
                "Cancel transcription"), false);
        cancel.setVisibility(running ? View.VISIBLE : View.GONE);
        cancel.setOnClickListener(v -> {
            Transcribe.cancelTranscribe();
            transcribeStatus = L(a,
                    "Ruším po dokončení aktuálneho okna…",
                    "Cancelling after the current window finishes…");
            status.setText(transcribeStatus);
        });
        final TextView[] resultHolder = new TextView[1];
        start.setOnClickListener(v -> startTranscription(a, selected,
                model, language, status, start, cancel, resultHolder[0]));
        row.addView(start);
        row.addView(cancel);
        card.addView(row);
        card.addView(a.text(L(a,
                "Prepis beží po ~25-sekundových oknách; base model je "
                + "na telefóne pomalší než reálny čas, dlhé stretnutie "
                + "môže trvať dlho. Segmenty pribúdajú priebežne.",
                "Transcription runs in ~25-second windows; the base "
                + "model is slower than real time on the phone, so a "
                + "long meeting can take a while. Segments appear as "
                + "they finish."),
                12, MainActivity.MUTED, false));

        String shownText = running || lastResult == null
                ? partialText
                : lastResult.text;
        final TextView resultView = a.text(
                shownText == null ? "" : shownText, 14,
                MainActivity.TEXT, false);
        resultView.setTextIsSelectable(true);
        resultHolder[0] = resultView;
        card.addView(resultView);
        if ((shownText == null || shownText.isEmpty())
                && lastResult != null && !running) {
            card.addView(a.text(L(a,
                    "V nahrávke som nerozpoznal žiadnu reč. Skús model "
                    + "base, správny jazyk alebo hlasnejšiu nahrávku.",
                    "No speech recognized. Try the base model, the "
                    + "right language, or a louder recording."),
                    13, MainActivity.MUTED, false));
        }

        if (!lastSummary.isEmpty()) {
            card.addView(a.text(L(a, "ZHRNUTIE (offline výťažok)",
                    "SUMMARY (offline extract)"),
                    13, MainActivity.MUTED, true));
            TextView summary = a.text(lastSummary, 14, MainActivity.TEXT,
                    false);
            summary.setTextIsSelectable(true);
            card.addView(summary);
        }

        if (lastResult != null && !lastResult.plainText.isEmpty()
                && !running) {
            LinearLayout actions = a.row();
            Button summarize = a.button(L(a, "Zhrnúť", "Summarize"),
                    false);
            summarize.setOnClickListener(v -> {
                lastSummary = Transcribe.summarize(lastResult.plainText, 5);
                if (lastSummary.isEmpty()) {
                    lastSummary = lastResult.plainText;
                }
                a.toast(L(a, "Zhrnutie hotové (offline výťažok viet).",
                        "Summary ready (offline sentence extract)."));
                refresh(a);
            });
            actions.addView(summarize);
            Button save = a.button(L(a, "Uložiť do pamäte",
                    "Save to memory"), false);
            save.setOnClickListener(v -> saveToMemory(a));
            actions.addView(save);
            Button copy = a.button(L(a, "Kopírovať", "Copy"), false);
            copy.setOnClickListener(v -> {
                ClipboardManager cm = (ClipboardManager)
                        a.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText(
                            "ultron-prepis", lastResult.text));
                    a.toast(L(a, "Prepis skopírovaný s časovými značkami.",
                            "Transcript copied with timestamps."));
                }
            });
            actions.addView(copy);
            card.addView(actions);
        }
        a.content.addView(card);
    }

    private static void startTranscription(MainActivity a, File selected,
                                           String model, String language,
                                           TextView status, Button start,
                                           Button cancel,
                                           TextView resultView) {
        if (selected == null || !selected.isFile()) {
            a.toast(L(a, "Najprv vyber nahrávku.",
                    "Pick a recording first."));
            return;
        }
        if (!Transcribe.modelReady(a, model)) {
            transcribeStatus = L(a,
                    "Model " + model + " ešte nie je pripravený — "
                    + "stiahni alebo importuj ho vyššie.",
                    "Model " + model + " is not ready yet — download "
                    + "or import it above.");
            status.setText(transcribeStatus);
            a.toast(transcribeStatus);
            return;
        }
        lastResult = null;
        lastSummary = "";
        partialText = "";
        lastSourceName = selected.getName();
        transcribeStatus = L(a, "Pripravujem model a dekódujem zvuk…",
                "Preparing the model and decoding audio…");
        status.setText(transcribeStatus);
        if (resultView != null) resultView.setText("");
        start.setEnabled(false);
        start.setText(L(a, "Prepisujem…", "Transcribing…"));
        cancel.setVisibility(View.VISIBLE);
        final String sourceName = selected.getName();
        Transcribe.transcribeFile(a, selected, model, language, en(a),
                new Transcribe.TranscribeProgress() {
            @Override public void onProgress(int percent, String stage) {
                transcribeStatus = stage + (percent >= 0
                        ? " (" + percent + " %)" : "");
                a.ui.post(() -> {
                    if (status.isAttachedToWindow()) {
                        status.setText(transcribeStatus);
                    }
                });
            }
            @Override public void onSegment(String line) {
                partialText = partialText.isEmpty()
                        ? line : partialText + "\n" + line;
                final String shown = partialText;
                a.ui.post(() -> {
                    if (resultView != null
                            && resultView.isAttachedToWindow()) {
                        resultView.setText(shown);
                    }
                });
            }
            @Override public void onDone(boolean ok, String message,
                                         Transcribe.Result result) {
                transcribeStatus = message;
                if (result != null) {
                    lastResult = result;
                    lastSourceName = sourceName;
                    partialText = result.text;
                }
                a.ui.post(() -> {
                    a.toast(message);
                    a.store.log(ok ? "hotové" : "zlyhalo",
                            "Prepis " + sourceName + " (" + model + "/"
                            + language + "): " + message);
                    refresh(a);
                });
            }
        });
    }

    private static void saveToMemory(MainActivity a) {
        if (lastResult == null || lastResult.plainText.isEmpty()) {
            a.toast(L(a, "Najprv niečo prepíš.",
                    "Transcribe something first."));
            return;
        }
        boolean useSummary = !lastSummary.isEmpty();
        String body = useSummary ? lastSummary : lastResult.plainText;
        boolean truncated = false;
        if (body.length() > 4000) {
            body = body.substring(0, 4000);
            truncated = true;
        }
        String header = L(a, "Prepis nahrávky ", "Transcript of ")
                + (lastSourceName.isEmpty() ? "?" : lastSourceName)
                + " (" + lastResult.modelId + "/"
                + lastResult.language.toUpperCase(Locale.ROOT) + ", "
                + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT)
                        .format(new Date()) + ")"
                + (useSummary ? L(a, " — zhrnutie", " — summary") : "")
                + ": ";
        final String factText = header + body
                + (truncated ? "…" : "");
        String preview = factText.length() > 700
                ? factText.substring(0, 700) + "…" : factText;
        a.confirm(L(a, "Uložiť do pamäte?", "Save to memory?"),
                preview + "\n\n" + L(a,
                        useSummary
                                ? "Uloží sa zhrnutie, nie celý prepis."
                                : "Uloží sa text prepisu"
                                  + (truncated
                                          ? " (skrátený na 4000 znakov)"
                                          : "")
                                  + ". Celý prepis s časovými značkami "
                                  + "si vieš skopírovať tlačidlom Kopírovať.",
                        useSummary
                                ? "The summary will be saved, not the "
                                  + "whole transcript."
                                : "The transcript text will be saved"
                                  + (truncated
                                          ? " (cut to 4000 characters)"
                                          : "")
                                  + ". Copy the full timestamped "
                                  + "transcript with the Copy button."),
                () -> {
                    Store.Fact fact = a.store.addFact(factText, "prepis");
                    a.toast(L(a, "Uložené do pamäte.",
                            "Saved to memory."));
                    a.store.log("hotové",
                            "Prepis uložený do pamäte (" + lastSourceName
                            + ").");
                    a.showUndo(L(a, "Uložené do pamäte (prepis).",
                            "Saved to memory (transcript)."),
                            () -> a.store.removeFact(fact.id));
                });
    }

    // ---------------- SAF ----------------
    private static void pickFiles(MainActivity a, int requestCode,
                                  String type, boolean multiple) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        if (multiple) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            a.startActivityForResult(i, requestCode);
        } catch (Exception e) {
            a.toast(L(a, "Výber súboru sa nepodarilo otvoriť.",
                    "Could not open the file picker."));
        }
    }

    /** Returns true when the request code belongs to this screen.
     *  MainActivity must call this before its own early return on
     *  resultCode/data.getData() (multi-pick uris live in ClipData). */
    public static boolean onActivityResult(MainActivity a, int requestCode,
                                           int resultCode, Intent data) {
        if (requestCode != REQ_TRANSCRIBE_AUDIO_IMPORT
                && requestCode != REQ_TRANSCRIBE_MODEL_IMPORT) {
            return false;
        }
        if (resultCode != Activity.RESULT_OK || data == null) return true;
        List<Uri> uris = pickedUris(data);
        if (uris.isEmpty()) {
            a.toast(L(a, "Nevybral sa žiadny súbor.",
                    "No file was selected."));
            return true;
        }
        if (requestCode == REQ_TRANSCRIBE_MODEL_IMPORT) {
            importModelFiles(a, uris);
        } else {
            importAudioFile(a, uris.get(0));
        }
        return true;
    }

    /** Convenience overload without a result code. */
    public static boolean onActivityResult(MainActivity a, int requestCode,
                                           Intent data) {
        return onActivityResult(a, requestCode,
                data == null ? Activity.RESULT_CANCELED : Activity.RESULT_OK,
                data);
    }

    private static List<Uri> pickedUris(Intent data) {
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri uri = clip.getItemAt(i).getUri();
                if (uri != null && !uris.contains(uri)) uris.add(uri);
            }
        }
        Uri single = data.getData();
        if (single != null && !uris.contains(single)) uris.add(single);
        return uris;
    }

    private static void importModelFiles(MainActivity a, List<Uri> uris) {
        String model = selectedModel(a);
        modelStatus = L(a, "Importujem súbory modelu " + model + "…",
                "Importing " + model + " model files…");
        a.toast(modelStatus);
        Transcribe.importModel(a, model, uris, en(a),
                new Transcribe.Progress() {
            @Override public void onProgress(long done, long total) {
                modelStatus = L(a, "Importujem… ", "Importing… ")
                        + Transcribe.sizeText(done) + " / "
                        + Transcribe.sizeText(total);
            }
            @Override public void onDone(boolean ok, String message) {
                modelStatus = message;
                a.ui.post(() -> {
                    a.toast(message);
                    a.store.log(ok ? "hotové" : "zlyhalo",
                            "Import Whisper modelu " + model + ": "
                            + message);
                    refresh(a);
                });
            }
        });
        refresh(a);
    }

    private static void importAudioFile(MainActivity a, Uri uri) {
        a.toast(L(a, "Importujem nahrávku…", "Importing recording…"));
        new Thread(() -> {
            String fail = null;
            File saved = null;
            try {
                String name = Transcribe.displayName(a, uri);
                String clean = Transcribe.sanitizeFileName(
                        name == null ? "nahravka.m4a" : name);
                if (!Transcribe.isAudioFileName(clean)) clean += ".m4a";
                File dir = Transcribe.recordingsDir(a);
                saved = uniqueFile(dir, clean);
                try (InputStream in = a.getContentResolver()
                        .openInputStream(uri);
                     OutputStream out = new FileOutputStream(saved)) {
                    if (in == null) {
                        throw new Exception(L(a,
                                "Súbor sa nedá otvoriť.",
                                "Cannot open the file."));
                    }
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                if (saved.length() == 0) {
                    saved.delete();
                    throw new Exception(L(a, "Súbor je prázdny.",
                            "The file is empty."));
                }
            } catch (Exception e) {
                fail = e.getMessage() == null
                        ? e.getClass().getSimpleName() : e.getMessage();
                if (saved != null && saved.exists()) saved.delete();
                saved = null;
            }
            final File done = saved;
            final String error = fail;
            a.ui.post(() -> {
                if (done != null) {
                    selectedPath = done.getAbsolutePath();
                    lastResult = null;
                    lastSummary = "";
                    partialText = "";
                    transcribeStatus = "";
                    a.toast(L(a, "Nahrávka importovaná: ",
                            "Recording imported: ") + done.getName());
                    a.store.log("hotové",
                            "Import nahrávky " + done.getName());
                } else {
                    a.toast(L(a, "Import nahrávky zlyhal: ",
                            "Recording import failed: ") + error);
                    a.store.log("zlyhalo",
                            "Import nahrávky: " + error);
                }
                refresh(a);
            });
        }).start();
    }

    private static File uniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) return candidate;
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            candidate = new File(dir, stem + "-" + i + ext);
            if (!candidate.exists()) return candidate;
        }
        return new File(dir, stem + "-" + System.currentTimeMillis() + ext);
    }
}

package sk.vision.assistant;

import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/** Minimal RecognitionService required by the voice-interaction
 *  declaration. Ultron's own listening uses the system
 *  SpeechRecognizer inside MainActivity; this stub never records
 *  audio itself and immediately reports that it is not the active
 *  recognizer, so nothing is silently captured. */
public final class AssistantRecognition extends RecognitionService {
    @Override protected void onStartListening(Intent recognizerIntent,
                                              Callback listener) {
        try {
            listener.error(SpeechRecognizer.ERROR_CLIENT);
        } catch (Exception ignored) {}
    }

    @Override protected void onCancel(Callback listener) {}

    @Override protected void onStopListening(Callback listener) {}

    @Override public void onDestroy() {
        super.onDestroy();
    }

    // Bundle import kept for signature clarity in future expansion.
    @SuppressWarnings("unused")
    private Bundle unused;
}

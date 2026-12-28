package sk.vision.assistant;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.voice.VoiceInteractionService;
import android.service.voice.VoiceInteractionSession;
import android.service.voice.VoiceInteractionSessionService;

/** System assistant (v2.7): when Používateľ picks Ultron as the phone's
 *  assistant (ROLE_ASSISTANT), long-press / assist gesture opens
 *  Ultron listening instead of Gemini. The session simply launches
 *  MainActivity in voice mode — all intelligence stays in the app.
 *  Honest limit (also stated in UI): AppFunctions of other apps can
 *  only be called by the system assistant on Android 16+, so app
 *  control still goes through the Accessibility Pilot. */
public final class AssistantService extends VoiceInteractionService {
    @Override public void onReady() {
        super.onReady();
    }

    public static final class SessionService
            extends VoiceInteractionSessionService {
        @Override public VoiceInteractionSession onNewSession(Bundle args) {
            return new Session(this);
        }
    }

    static final class Session extends VoiceInteractionSession {
        Session(Context context) { super(context); }

        @Override public void onShow(Bundle args, int showFlags) {
            super.onShow(args, showFlags);
            try {
                Intent i = new Intent(getContext(), MainActivity.class);
                i.putExtra("action", "voice");
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                getContext().startActivity(i);
            } catch (Exception ignored) {}
            hide();
        }
    }
}

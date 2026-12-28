package sk.vision.assistant;

import java.util.HashSet;
import java.util.Set;

/** 6.5 backup export/import policy: ALLOWLIST, not denylist.
 *
 *  Before 6.5 Store.exportJson() copied every preference except
 *  *_enc / pin_hash, so a shared backup also carried the results
 *  gallery (megabytes of HTML), the team board, connector caches
 *  (Gmail/Calendar/Tasks), home location, the Google e-mail, the
 *  Spotify PKCE verifier/state in plain text, pin_salt and the
 *  access/eyes/comm logs. Now only the settings named here may
 *  leave the phone, and import accepts exactly the same set, so
 *  an old bloated backup cannot smuggle those keys back in.
 *
 *  User content Používateľ explicitly backs up (facts, reminders,
 *  projects, routines, watches, macros, agents, project meta)
 *  stays in the top-level export fields in Store; secret notes
 *  and the two-messages history no longer leave the phone.
 *  Pure logic (no Android imports), unit-tested off-device. */
public final class BackupPolicy {
    private BackupPolicy() {}

    /** Top-level user-content arrays kept in the backup. */
    public static final String[] CONTENT_KEYS = {
        "away_tasks", "custom_routines", "price_watches",
        "macros", "topic_watches", "agents", "project_meta"};

    private static final Set<String> SETTINGS = new HashSet<>();
    static {
        String[] keys = {
            // identity / language / mode (also top-level fields)
            "assistant_name", "user_name", "city", "mode",
            "accent_cyan", "voice_on", "language", "ui_language",
            "last_lang", "formal", "business_goal", "agent",
            "persona", "persona_clean", "proactivity",
            // routines / quiet hours / briefing
            "routine_on", "routine_hour", "routine_min",
            "quiet_from", "quiet_to", "briefing_news",
            "briefing_voice", "evening_briefing", "auto_facts",
            "continuous_mode", "checkin_on", "callme_on",
            "caller_announce", "night_mode", "night_maint",
            "monitor_on", "monitor_interval_min",
            "crypto_threshold_pct",
            // AI brain + model choices (never keys/endpoints/ids)
            "brain_pref", "brain_tier_auto", "ai_provider",
            "advisor_on", "tool_budget", "answer_length",
            "creativity", "openrouter_model", "nvidia_model",
            "gemini_model", "groq_model", "cloudflare_model",
            "claude_model", "openai_model", "custom_model",
            "offline_model", "nvidia_verified_models",
            "nvidia_agent_ids", "team_nvidia_parallel_count",
            // voice / audio / wake settings (never logs/state)
            "voice_pitch", "voice_rate", "voice_profile",
            "audio_mic_pref", "audio_out_pref", "deep_vocal",
            "barge_in", "gestures_on", "game_mode",
            "game_mode_voice", "wake_enabled", "wake_fg_enabled",
            "wake_word", "wake_sensitivity", "wake_listen_seconds",
            "wake_quiet", "wake_screen_off_only", "wake_action",
            "voiceid_on", "voiceid_threshold_pct",
            "transcribe_lang", "transcribe_model",
            // appearance / safety switches (never pin material)
            "app_brightness", "code_font", "perm_mode",
            "trust_level", "biometric_confirm", "status_notif",
            "always_on", "face_lock_on", "sentry_face_lock",
            "web_template", "web_color",
        };
        for (String k : keys) SETTINGS.add(k);
    }

    /** Safe preference prefixes: provider/module/connector
     *  on-off switches, per-language TTS voice names and HUD
     *  appearance switches. Nothing else may pass by prefix. */
    private static final String[] PREFIXES = {
        "ai_on_", "module_", "connector_", "tts_voice_", "hud_"};

    /** May this preference key be written to / read from a
     *  backup file? Default is NO. */
    public static boolean settingAllowed(String key) {
        if (key == null || key.isEmpty()) return false;
        if (key.contains("_enc") || key.contains("pin_")
                || key.contains("oauth") || key.contains("secret")
                || key.contains("token") || key.contains("password")
                || key.contains("cache") || key.contains("log")
                || key.contains("history")) {
            return false;
        }
        if (SETTINGS.contains(key)) return true;
        for (String p : PREFIXES) {
            if (key.startsWith(p)) return true;
        }
        return false;
    }

    public static boolean contentAllowed(String key) {
        if (key == null) return false;
        for (String k : CONTENT_KEYS) {
            if (k.equals(key)) return true;
        }
        return false;
    }
}

package org.telegram.messenger.voicechanger;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import java.util.UUID;

public final class VoiceChangerConfig {
    private static final String PREFS_NAME = "vc_preferences";
    private static final String KEY_SERVER_URL = "server_url";
    private static final String KEY_TOKEN = "auth_token";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_ACTIVE_VOICE_ID = "active_voice_id";
    private static final String KEY_ENABLED = "vc_enabled";
    private static final String KEY_PITCH = "vc_pitch_shift";
    private static final String KEY_INDEX_RATE = "vc_index_rate";
    private static final String KEY_PROTECT = "vc_protect";
    private static final String KEY_SAMPLE_RATE = "vc_sample_rate";
    private static final String KEY_CHUNK_MS = "vc_chunk_ms";
    private static final String KEY_MAX_LATENCY_MS = "vc_max_latency_ms";

    public static final String DEFAULT_SERVER_URL = "https://anupamjain0986--voiceshift-ai-web.us-east.modal.run";
    public static final String DEFAULT_VOICE_ID = "preset_deep";
    public static final String CONSENT_TEXT_VERSION = "v1-2026-12";

    private VoiceChangerConfig() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getServerUrl(Context context) {
        String saved = prefs(context).getString(KEY_SERVER_URL, null);
        String url = (saved != null && !saved.isEmpty()) ? saved : DEFAULT_SERVER_URL;
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    public static void setServerUrl(Context context, String url) {
        String clean = url == null ? "" : url.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        prefs(context).edit().putString(KEY_SERVER_URL, clean).apply();
    }

    public static String getWsUrl(Context context, String token, String voiceId, int sampleRate, int chunkMs) {
        String http = getServerUrl(context);
        String wsBase;
        if (http.startsWith("https://")) {
            wsBase = "wss://" + http.substring(8);
        } else if (http.startsWith("http://")) {
            wsBase = "ws://" + http.substring(7);
        } else {
            wsBase = "wss://" + http;
        }
        return wsBase + "/ws/stream?token=" + token
                + "&voice_id=" + voiceId
                + "&sample_rate=" + sampleRate
                + "&chunk_ms=" + chunkMs;
    }

    public static String getToken(Context context) {
        return prefs(context).getString(KEY_TOKEN, null);
    }

    public static void setToken(Context context, String token) {
        prefs(context).edit().putString(KEY_TOKEN, token).apply();
    }

    public static String getDeviceId(Context context) {
        String existing = prefs(context).getString(KEY_DEVICE_ID, null);
        if (existing != null && !existing.isEmpty()) {
            return existing;
        }
        String androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
        String generated = (androidId != null && !androidId.isEmpty())
                ? "tg_and_" + androidId
                : "tg_and_" + UUID.randomUUID();
        prefs(context).edit().putString(KEY_DEVICE_ID, generated).apply();
        return generated;
    }

    public static String getActiveVoiceId(Context context) {
        String id = prefs(context).getString(KEY_ACTIVE_VOICE_ID, DEFAULT_VOICE_ID);
        return (id == null || id.isEmpty()) ? DEFAULT_VOICE_ID : id;
    }

    public static void setActiveVoiceId(Context context, String voiceId) {
        prefs(context).edit().putString(KEY_ACTIVE_VOICE_ID, voiceId).apply();
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static float getPitchShift(Context context) {
        return prefs(context).getFloat(KEY_PITCH, 0f);
    }

    public static void setPitchShift(Context context, float semitones) {
        float clamped = Math.max(-14f, Math.min(14f, semitones));
        prefs(context).edit().putFloat(KEY_PITCH, clamped).apply();
    }

    public static float getIndexRate(Context context) {
        return prefs(context).getFloat(KEY_INDEX_RATE, 0.05f);
    }

    public static void setIndexRate(Context context, float val) {
        prefs(context).edit().putFloat(KEY_INDEX_RATE, Math.max(0f, Math.min(0.60f, val))).apply();
    }

    public static float getProtect(Context context) {
        return prefs(context).getFloat(KEY_PROTECT, 0.22f);
    }

    public static void setProtect(Context context, float val) {
        prefs(context).edit().putFloat(KEY_PROTECT, Math.max(0.10f, Math.min(0.50f, val))).apply();
    }

    public static int getSampleRate(Context context) {
        return prefs(context).getInt(KEY_SAMPLE_RATE, 16000);
    }

    public static int getChunkMs(Context context) {
        return prefs(context).getInt(KEY_CHUNK_MS, 120);
    }

    public static long getMaxLatencyMs(Context context) {
        return prefs(context).getLong(KEY_MAX_LATENCY_MS, 350L);
    }
}

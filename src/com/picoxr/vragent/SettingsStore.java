package com.picoxr.vragent;

import android.content.Context;
import android.content.SharedPreferences;

/** Persistent settings for the agent (API key, model, TTS). */
public final class SettingsStore {

    private static final String PREFS = "vragent";
    private static final String KEY_API = "api_key";
    private static final String KEY_MODEL = "model";
    private static final String KEY_TTS = "tts";
    private static final String KEY_TTS_RATE = "tts_rate";
    private static final String KEY_SYSTEM = "system_prompt";

    public static final String DEFAULT_MODEL = "deepseek-v4.1-flash";

    /** Models offered in the settings spinner. */
    public static final String[] MODELS = {
            "deepseek-v4.1-flash",
            "deepseek-v4-pro",
            "glm-5.3-flash",
            "glm-5.3",
            "kimi-k3",
            "kimi-k3.1-pro",
            "qwen3.8-flash",
            "qwen3.8-max",
            "minimax-m3.1-flash",
            "grok-4.7",
            "claude-haiku-5-5",
            "gpt-6-luna"
    };

    public static final String DEFAULT_SYSTEM =
            "You are a helpful VR assistant. Keep answers short and speakable. "
                    + "Reply in the same language as the user.";

    private SettingsStore() { }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String apiKey(Context c) {
        return prefs(c).getString(KEY_API, "");
    }

    public static void setApiKey(Context c, String key) {
        prefs(c).edit().putString(KEY_API, key == null ? "" : key.trim()).apply();
    }

    public static String model(Context c) {
        return prefs(c).getString(KEY_MODEL, DEFAULT_MODEL);
    }

    public static void setModel(Context c, String model) {
        prefs(c).edit().putString(KEY_MODEL,
                (model == null || model.isEmpty()) ? DEFAULT_MODEL : model).apply();
    }

    public static boolean ttsEnabled(Context c) {
        return prefs(c).getBoolean(KEY_TTS, true);
    }

    public static void setTtsEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_TTS, on).apply();
    }

    /** TTS speech rate, 1.0 = normal. Default is a bit faster. */
    public static float ttsRate(Context c) {
        return prefs(c).getFloat(KEY_TTS_RATE, 1.2f);
    }

    public static void setTtsRate(Context c, float rate) {
        if (rate < 0.5f) rate = 0.5f;
        if (rate > 2.0f) rate = 2.0f;
        prefs(c).edit().putFloat(KEY_TTS_RATE, rate).apply();
    }

    public static String systemPrompt(Context c) {
        return prefs(c).getString(KEY_SYSTEM, DEFAULT_SYSTEM);
    }

    public static void setSystemPrompt(Context c, String prompt) {
        prefs(c).edit().putString(KEY_SYSTEM,
                (prompt == null || prompt.isEmpty()) ? DEFAULT_SYSTEM : prompt).apply();
    }
}

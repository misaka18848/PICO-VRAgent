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
    private static final String KEY_THINKING = "thinking";
    private static final String KEY_WAKE_ENABLED = "wake_enabled";
    private static final String KEY_WAKE_WORD = "wake_word";

    public static final String DEFAULT_MODEL = "deepseek-v4.1-flash";
    public static final String DEFAULT_WAKE_WORD = "你好御坂";

    /** Thinking / reasoning effort values accepted by OpenCode Go. */
    public static final String DEFAULT_THINKING = "default";
    public static final String[] THINKING_LABELS = {"默认", "低", "高", "最高"};
    public static final String[] THINKING_VALUES = {"default", "low", "high", "max"};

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

    /** "default" means do not send reasoning_effort. */
    public static String thinking(Context c) {
        String v = prefs(c).getString(KEY_THINKING, DEFAULT_THINKING);
        for (String s : THINKING_VALUES) {
            if (s.equals(v)) return v;
        }
        return DEFAULT_THINKING;
    }

    public static void setThinking(Context c, String value) {
        String v = DEFAULT_THINKING;
        for (String s : THINKING_VALUES) {
            if (s.equals(value)) { v = value; break; }
        }
        prefs(c).edit().putString(KEY_THINKING, v).apply();
    }

    public static String thinkingLabel(Context c) {
        String v = thinking(c);
        for (int i = 0; i < THINKING_VALUES.length; i++) {
            if (THINKING_VALUES[i].equals(v)) {
                return i < THINKING_LABELS.length ? THINKING_LABELS[i] : v;
            }
        }
        return THINKING_LABELS[0];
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

    public static boolean wakeEnabled(Context c) {
        return prefs(c).getBoolean(KEY_WAKE_ENABLED, false);
    }

    public static void setWakeEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_WAKE_ENABLED, on).apply();
    }

    public static String wakeWord(Context c) {
        String w = prefs(c).getString(KEY_WAKE_WORD, DEFAULT_WAKE_WORD);
        return (w == null || w.trim().isEmpty()) ? DEFAULT_WAKE_WORD : w.trim();
    }

    public static void setWakeWord(Context c, String word) {
        String w = word == null ? "" : word.trim();
        prefs(c).edit().putString(KEY_WAKE_WORD,
                w.isEmpty() ? DEFAULT_WAKE_WORD : w).apply();
    }

    public static String systemPrompt(Context c) {
        return prefs(c).getString(KEY_SYSTEM, DEFAULT_SYSTEM);
    }

    public static void setSystemPrompt(Context c, String prompt) {
        prefs(c).edit().putString(KEY_SYSTEM,
                (prompt == null || prompt.isEmpty()) ? DEFAULT_SYSTEM : prompt).apply();
    }
}

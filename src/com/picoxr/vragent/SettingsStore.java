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
    private static final String KEY_TTS_VOLUME = "tts_volume";
    private static final String KEY_SYSTEM = "system_prompt";
    private static final String KEY_THINKING = "thinking";
    private static final String KEY_WAKE_ENABLED = "wake_enabled";
    private static final String KEY_WAKE_WORD = "wake_word";
    private static final String KEY_COMPANION = "companion_enabled";
    private static final String KEY_COMPANION_PROACTIVE = "companion_proactive";
    private static final String KEY_COMPANION_TOOLS = "companion_tools";
    private static final String KEY_COMPANION_SAVER = "companion_saver";
    private static final String KEY_COMPANION_CHECK_MIN = "companion_check_min";
    private static final String KEY_COMPANION_CHECK_MAX = "companion_check_max";
    private static final String KEY_COMPANION_SENS = "companion_sensitivity";
    private static final String KEY_COMPANION_QUALITY = "companion_quality";
    private static final String KEY_COMPANION_HI_GAP = "companion_hi_gap";
    private static final String KEY_COMPANION_HI_PER_MIN = "companion_hi_per_min";
    private static final String KEY_COMPANION_COMMENT_MIN = "companion_comment_min";
    private static final String KEY_COMPANION_COMMENT_MAX = "companion_comment_max";
    private static final String KEY_COMPANION_COMMENT_RATE = "companion_comment_rate";
    private static final String KEY_TOOL_ROUNDS = "tool_rounds";
    private static final String KEY_CMD_CONFIRM = "command_confirm";

    public static final String DEFAULT_MODEL = "deepseek-v4.1-flash";
    public static final String DEFAULT_WAKE_WORD = "你好御坂";

    /** Thinking / reasoning effort values accepted by OpenCode Go. */
    public static final String DEFAULT_THINKING = "default";
    public static final String[] THINKING_LABELS = {"默认", "低", "高", "最高"};
    public static final String[] THINKING_LABELS_EN = {"Default", "Low", "High", "Max"};
    public static final String[] THINKING_VALUES = {"default", "low", "high", "max"};

    public static String[] thinkingLabels(Context c) {
        return Lang.isEnglish(c) ? THINKING_LABELS_EN : THINKING_LABELS;
    }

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
        String[] labels = thinkingLabels(c);
        for (int i = 0; i < THINKING_VALUES.length; i++) {
            if (THINKING_VALUES[i].equals(v)) {
                return i < labels.length ? labels[i] : v;
            }
        }
        return labels[0];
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

    /** TTS output volume, 0.0 .. 1.0. */
    public static float ttsVolume(Context c) {
        float v = prefs(c).getFloat(KEY_TTS_VOLUME, 1.0f);
        if (v < 0f) v = 0f;
        if (v > 1f) v = 1f;
        return v;
    }

    public static void setTtsVolume(Context c, float volume) {
        if (volume < 0f) volume = 0f;
        if (volume > 1f) volume = 1f;
        prefs(c).edit().putFloat(KEY_TTS_VOLUME, volume).apply();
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

    // ---------------- companion mode ----------------

    public static boolean companionEnabled(Context c) {
        return prefs(c).getBoolean(KEY_COMPANION, false);
    }

    public static void setCompanionEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_COMPANION, on).apply();
    }

    public static boolean companionProactive(Context c) {
        return prefs(c).getBoolean(KEY_COMPANION_PROACTIVE, true);
    }

    public static void setCompanionProactive(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_COMPANION_PROACTIVE, on).apply();
    }

    public static boolean companionTools(Context c) {
        return prefs(c).getBoolean(KEY_COMPANION_TOOLS, false);
    }

    public static void setCompanionTools(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_COMPANION_TOOLS, on).apply();
    }

    public static boolean companionSaver(Context c) {
        return prefs(c).getBoolean(KEY_COMPANION_SAVER, false);
    }

    public static void setCompanionSaver(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_COMPANION_SAVER, on).apply();
    }

    public static float companionCheckMin(Context c) {
        return clamp(prefs(c).getFloat(KEY_COMPANION_CHECK_MIN, 0.1f), 0.05f, 1f);
    }

    public static float companionCheckMax(Context c) {
        return clamp(prefs(c).getFloat(KEY_COMPANION_CHECK_MAX, 1.0f), 0.05f, 1f);
    }

    public static void setCompanionCheckRange(Context c, float min, float max) {
        min = clamp(min, 0.05f, 1f);
        max = clamp(max, 0.05f, 1f);
        if (max < min) { float t = min; min = max; max = t; }
        prefs(c).edit()
                .putFloat(KEY_COMPANION_CHECK_MIN, min)
                .putFloat(KEY_COMPANION_CHECK_MAX, max)
                .apply();
    }

    /** 0.05 (insensitive) .. 0.95 (very sensitive). */
    public static float companionSensitivity(Context c) {
        return clamp(prefs(c).getFloat(KEY_COMPANION_SENS, 0.5f), 0.05f, 0.95f);
    }

    public static void setCompanionSensitivity(Context c, float v) {
        prefs(c).edit().putFloat(KEY_COMPANION_SENS, clamp(v, 0.05f, 0.95f)).apply();
    }

    /** Max width of the high-resolution frame (low-res is half of this). */
    public static int companionQuality(Context c) {
        int v = prefs(c).getInt(KEY_COMPANION_QUALITY, 960);
        if (v < 480) v = 480;
        if (v > 1600) v = 1600;
        return v;
    }

    public static void setCompanionQuality(Context c, int v) {
        if (v < 480) v = 480;
        if (v > 1600) v = 1600;
        prefs(c).edit().putInt(KEY_COMPANION_QUALITY, v).apply();
    }

    public static int companionHiGapSec(Context c) {
        int v = prefs(c).getInt(KEY_COMPANION_HI_GAP, 5);
        return Math.max(3, Math.min(30, v));
    }

    public static void setCompanionHiGapSec(Context c, int v) {
        prefs(c).edit().putInt(KEY_COMPANION_HI_GAP, Math.max(3, Math.min(30, v))).apply();
    }

    public static int companionHiPerMin(Context c) {
        int v = prefs(c).getInt(KEY_COMPANION_HI_PER_MIN, 12);
        return Math.max(1, Math.min(60, v));
    }

    public static void setCompanionHiPerMin(Context c, int v) {
        prefs(c).edit().putInt(KEY_COMPANION_HI_PER_MIN, Math.max(1, Math.min(60, v))).apply();
    }

    public static int companionCommentMinSec(Context c) {
        int v = prefs(c).getInt(KEY_COMPANION_COMMENT_MIN, 10);
        return Math.max(5, Math.min(120, v));
    }

    public static int companionCommentMaxSec(Context c) {
        int v = prefs(c).getInt(KEY_COMPANION_COMMENT_MAX, 120);
        return Math.max(10, Math.min(600, v));
    }

    public static void setCompanionCommentRange(Context c, int min, int max) {
        min = Math.max(5, Math.min(120, min));
        max = Math.max(10, Math.min(600, max));
        if (max < min) { int t = min; min = max; max = t; }
        prefs(c).edit()
                .putInt(KEY_COMPANION_COMMENT_MIN, min)
                .putInt(KEY_COMPANION_COMMENT_MAX, max)
                .apply();
    }

    public static int companionCommentsPerMin(Context c) {
        int v = prefs(c).getInt(KEY_COMPANION_COMMENT_RATE, 2);
        return Math.max(1, Math.min(6, v));
    }

    public static void setCompanionCommentsPerMin(Context c, int v) {
        prefs(c).edit().putInt(KEY_COMPANION_COMMENT_RATE,
                Math.max(1, Math.min(6, v))).apply();
    }

    /** Whether run_command must be confirmed by the user before executing. */
    public static boolean commandConfirm(Context c) {
        return prefs(c).getBoolean(KEY_CMD_CONFIRM, true);
    }

    public static void setCommandConfirm(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_CMD_CONFIRM, on).apply();
    }

    /** Tool round limit in normal mode; 0 means unlimited. */
    public static int maxToolRounds(Context c) {
        int v = prefs(c).getInt(KEY_TOOL_ROUNDS, 20);
        if (v < 0) v = 20;
        if (v > 1000) v = 1000;
        return v;
    }

    public static void setMaxToolRounds(Context c, int v) {
        if (v < 0) v = 0;
        if (v > 1000) v = 1000;
        prefs(c).edit().putInt(KEY_TOOL_ROUNDS, v).apply();
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    public static String systemPrompt(Context c) {
        return prefs(c).getString(KEY_SYSTEM, DEFAULT_SYSTEM);
    }

    public static void setSystemPrompt(Context c, String prompt) {
        prefs(c).edit().putString(KEY_SYSTEM,
                (prompt == null || prompt.isEmpty()) ? DEFAULT_SYSTEM : prompt).apply();
    }
}

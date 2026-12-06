package com.picoxr.vragent;

import android.content.Context;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Vision watch policy returned by the model in a hidden first line:
 * {@code [[watch check=0.5 hi=5 gap=30 detail=low]]}.
 *
 * Values are always clamped by the user's settings; the model can only make
 * the client more or less eager within those bounds.
 */
public final class WatchPolicy {

    private static final Pattern LINE = Pattern.compile(
            "^\\s*\\[\\[\\s*watch\\s+([^\\]]+)\\]\\]\\s*",
            Pattern.CASE_INSENSITIVE);

    /** Change-detection rate in frames per second (local capture only). */
    public volatile float checkFps = 0.5f;
    /** Minimum interval between high-resolution change frames. */
    public volatile int hiGapMs = 5000;
    /** Minimum interval between proactive comments. */
    public volatile int commentGapMs = 30000;
    /** Whether proactive frames should use the high-resolution image. */
    public volatile boolean highDetail = false;

    /** Returns the text with the control line stripped; updates the policy. */
    public String parseAndStrip(String full, Context context) {
        if (full == null) return "";
        String text = full.trim();
        Matcher m = LINE.matcher(text);
        if (!m.find()) return full;

        String body = m.group(1);
        text = text.substring(m.end()).trim();
        for (String part : body.split("\\s+")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String key = part.substring(0, eq).toLowerCase();
            String value = part.substring(eq + 1);
            try {
                if ("check".equals(key)) {
                    float min = SettingsStore.companionCheckMin(context);
                    float max = SettingsStore.companionCheckMax(context);
                    checkFps = clamp(Float.parseFloat(value), min, max);
                } else if ("hi".equals(key)) {
                    int sec = Math.max(3, Math.min(30, Integer.parseInt(value)));
                    hiGapMs = sec * 1000;
                } else if ("gap".equals(key)) {
                    int min = SettingsStore.companionCommentMinSec(context);
                    int max = SettingsStore.companionCommentMaxSec(context);
                    int sec = Math.max(min, Math.min(max, Integer.parseInt(value)));
                    commentGapMs = sec * 1000;
                } else if ("detail".equals(key)) {
                    highDetail = "high".equalsIgnoreCase(value);
                }
            } catch (Throwable ignored) { }
        }
        return text;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}

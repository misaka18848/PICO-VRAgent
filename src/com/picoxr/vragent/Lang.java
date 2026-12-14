package com.picoxr.vragent;

import android.content.Context;

import java.util.Locale;

/** Tiny UI-language helper: follows the system locale (English vs Chinese). */
public final class Lang {

    private Lang() { }

    public static boolean isEnglish(Context context) {
        try {
            Locale locale = context.getResources().getConfiguration()
                    .getLocales().get(0);
            if (locale != null) {
                // Chinese UI for zh; English for English and any other system language.
                return !"zh".equalsIgnoreCase(locale.getLanguage());
            }
        } catch (Throwable ignored) { }
        return !"zh".equalsIgnoreCase(Locale.getDefault().getLanguage());
    }

    public static String t(Context context, String zh, String en) {
        return isEnglish(context) ? en : zh;
    }

    /** Best-effort translation for wake-word validation errors. */
    public static String localizeError(Context context, String msg) {
        if (msg == null || !isEnglish(context)) return msg;
        return msg.replace("请输入唤醒词", "Enter a wake word")
                .replace("唤醒词为空", "Wake word is empty")
                .replace("字母 ", "Letter ")
                .replace(" 不受支持", " is not supported")
                .replace("无法转为拼音: ", "Cannot convert to pinyin: ")
                .replace("不支持的拼音声母: ", "Unsupported pinyin initial: ")
                .replace("不支持的拼音韵母: ", "Unsupported pinyin final: ");
    }
}

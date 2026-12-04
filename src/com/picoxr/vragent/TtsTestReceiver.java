package com.picoxr.vragent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * TTS diagnostic:
 * <pre>
 *   adb shell am broadcast -a com.picoxr.vragent.TTS_TEST -p com.picoxr.vragent
 *   adb shell am broadcast -a com.picoxr.vragent.TTS_TEST \
 *       --es text "你好，我是你的 VR Agent" -p com.picoxr.vragent
 * </pre>
 */
public class TtsTestReceiver extends BroadcastReceiver {

    private static final String DEFAULT_TEXT =
            "你好，我是你的 VR Agent，可以帮你打开 YouTube，也能回答任何问题。";

    @Override
    public void onReceive(Context context, Intent intent) {
        String text = intent == null ? null : intent.getStringExtra("text");
        if (text == null || text.trim().isEmpty()) text = DEFAULT_TEXT;
        Log.i("VrAgentTts", "TTS_TEST " + text + " rate=" + SettingsStore.ttsRate(context));
        TtsEngine.get(context).speak(text, SettingsStore.ttsRate(context));
    }
}

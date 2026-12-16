package com.picoxr.vragent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Debug/automation entry:
 * <pre>
 *   adb shell am broadcast -a com.picoxr.vragent.SEND_TEXT \
 *       --es text "你好" -p com.picoxr.vragent
 *   adb shell am broadcast -a com.picoxr.vragent.VOICE -p com.picoxr.vragent
 * </pre>
 */
public class CommandReceiver extends BroadcastReceiver {

    public static final String ACTION_SEND = "com.picoxr.vragent.SEND_TEXT";
    /** External voice toggle entry (adb / controller shortcut). */
    public static final String ACTION_VOICE = "com.picoxr.vragent.VOICE";
    /** Answer a destructive-action confirmation: --ez approve true|false */
    public static final String ACTION_CONFIRM = "com.picoxr.vragent.CONFIRM";
    /** Show / hide / clear actions (the service itself is not exported). */
    public static final String ACTION_SHOW = "com.picoxr.vragent.SHOW_UI";
    public static final String ACTION_HIDE = "com.picoxr.vragent.HIDE_UI";
    public static final String ACTION_CLEAR = "com.picoxr.vragent.CLEAR_UI";
    /** Automation: set reasoning effort (default/low/high/max). */
    public static final String ACTION_THINKING = "com.picoxr.vragent.SET_THINKING";
    /** Simulate wake-word detection (opens the panel and starts voice input). */
    public static final String ACTION_WAKE_TEST = "com.picoxr.vragent.WAKE_TEST";
    /** Automation: set wake word / enable: --es word "你好御坂" --ez enabled true */
    public static final String ACTION_WAKE_SET = "com.picoxr.vragent.SET_WAKE";
    /** Automation: companion mode on/off: --ez enabled true|false */
    public static final String ACTION_COMPANION = "com.picoxr.vragent.SET_COMPANION";
    /** Automation: command confirmation on/off: --ez enabled true|false */
    public static final String ACTION_CMD_CONFIRM = "com.picoxr.vragent.SET_CMD_CONFIRM";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (ACTION_SEND.equals(action)) {
            String text = intent.getStringExtra("text");
            Log.i("VrAgentCmd", "SEND_TEXT " + text);
            Intent svc = new Intent(context, AgentService.class);
            svc.setAction(AgentService.ACTION_SEND);
            svc.putExtra("text", text);
            context.startForegroundService(svc);
        } else if (ACTION_VOICE.equals(action)) {
            Log.i("VrAgentCmd", "VOICE toggle");
            Intent svc = new Intent(context, AgentService.class);
            svc.setAction(AgentService.ACTION_VOICE);
            context.startForegroundService(svc);
        } else if (ACTION_CONFIRM.equals(action)) {
            boolean approve = intent.getBooleanExtra("approve", false);
            Log.i("VrAgentCmd", "CONFIRM " + approve);
            Intent svc = new Intent(context, AgentService.class);
            svc.setAction(AgentService.ACTION_CONFIRM);
            svc.putExtra("approve", approve);
            context.startForegroundService(svc);
        } else if (ACTION_THINKING.equals(action)) {
            String level = intent.getStringExtra("level");
            SettingsStore.setThinking(context, level);
            Log.i("VrAgentCmd", "thinking=" + SettingsStore.thinking(context));
        } else if (ACTION_WAKE_TEST.equals(action)) {
            Log.i("VrAgentCmd", "WAKE_TEST");
            Intent svc = new Intent(context, AgentService.class);
            svc.setAction(AgentService.ACTION_WAKE_TEST);
            context.startForegroundService(svc);
        } else if (ACTION_CMD_CONFIRM.equals(action)) {
            boolean enabled = intent.getBooleanExtra("enabled", true);
            SettingsStore.setCommandConfirm(context, enabled);
            Log.i("VrAgentCmd", "command confirm=" + enabled);
        } else if (ACTION_WAKE_SET.equals(action)) {            String word = intent.getStringExtra("word");
            boolean enabled = intent.getBooleanExtra("enabled",
                    SettingsStore.wakeEnabled(context));
            if (word != null) SettingsStore.setWakeWord(context, word);
            SettingsStore.setWakeEnabled(context, enabled);
            Log.i("VrAgentCmd", "wake enabled=" + enabled
                    + " word=" + SettingsStore.wakeWord(context));
            Intent svc = new Intent(context, AgentService.class);
            svc.setAction(AgentService.ACTION_WAKE_RELOAD);
            context.startForegroundService(svc);
        } else if (ACTION_COMPANION.equals(action)) {
            boolean enabled = intent.getBooleanExtra("enabled", true);
            Log.i("VrAgentCmd", "companion enabled=" + enabled);
            SettingsStore.setCompanionEnabled(context, enabled);
            Intent svc = new Intent(context, AgentService.class);
            svc.setAction(AgentService.ACTION_COMPANION);
            svc.putExtra("enabled", enabled);
            context.startForegroundService(svc);
        } else if (ACTION_SHOW.equals(action) || ACTION_HIDE.equals(action)
                || ACTION_CLEAR.equals(action)) {
            Log.i("VrAgentCmd", action);
            Intent svc = new Intent(context, AgentService.class);
            svc.setAction(ACTION_SHOW.equals(action) ? AgentService.ACTION_SHOW
                    : ACTION_HIDE.equals(action) ? AgentService.ACTION_HIDE
                    : AgentService.ACTION_CLEAR);
            context.startForegroundService(svc);
        }
    }
}

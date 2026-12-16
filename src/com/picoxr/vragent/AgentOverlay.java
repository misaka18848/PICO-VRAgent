package com.picoxr.vragent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compact floating agent panel. Visual language follows PICO's own settings
 * app (decompiled palette): dark #292929 surfaces, #393943 cards, purple
 * #6656BE accent, 24dp-style rounding.
 *
 * <p>Only core chat controls live here: transcript, mic, send, scroll
 * up/down (dragging the ray would move the panel), new chat, settings and
 * close. Model/TTS/system-prompt settings are in {@link MainActivity}.</p>
 */
public final class AgentOverlay {

    private static volatile AgentOverlay sInstance;

    private static final String TAG = "VrAgentUi";
    private static final String IME_PACKAGE = "com.iflytek.inputmethod.pico";
    private static final String PREFS = "vragent";
    private static final String KEY_HISTORY = "history";
    private static final String KEY_SESSION = "session_id";
    private static final int MAX_CONTEXT = 30;

    // PICO OS UI palette (from com.picovr.settings resources).
    private static final int COLOR_BG = 0xD9292929;
    private static final int COLOR_CARD = 0xFF393943;
    private static final int COLOR_CARD_SOFT = 0x3329292D;
    private static final int COLOR_ACCENT = 0xFF6656BE;
    private static final int COLOR_ACCENT_LIGHT = 0xFF927CFF;
    private static final int COLOR_TEXT = 0xFFEEEEEE;
    private static final int COLOR_TEXT2 = 0xFFC6C6C6;
    private static final int COLOR_DANGER = 0xFFDD434D;
    private static final int COLOR_DANGER_BG = 0xF23A1F1F;

    private static final String VOICE_PROMPT =
            "用户主要通过语音输入（讯飞语音识别）。识别文本可能出现同音字、错别字、漏字、"
                    + "断句错误或缺少标点。请结合上下文推断用户的真实意图，不要因为字面错误而误解；"
                    + "关键信息不确定时先用一句话确认。";

    private static final String COMPANION_PROMPT =
            "陪伴模式：用户可能正在打游戏或看电影。像朋友一样用 1-2 句短句回应，口语化，"
                    + "不要长篇大论，不要念列表，不要主动控制媒体或打开应用。"
                    + "画面中可能包含助手自己的悬浮 UI，它不是游戏/电影内容，请忽略，不要评论它。"
                    + "主动评论时只针对当前画面里值得说的点，不剧透用户还没看到的内容，不要重复上一句。"
                    + "你可以调用 companion_control 按用户的自然语言退出/暂停/恢复陪伴模式，"
                    + "或临时静音/取消静音主动吐槽；不要只等固定口令。";

    private static final String PROACTIVE_PROMPT =
            "你现在是在主动看一眼用户当前的游戏/电影画面。"
                    + "如果值得说一句短吐槽就回复一句；如果没什么值得说的，只回复 SILENT。"
                    + "不要解释你在看画面，不要调用工具，不要剧透，不要重复最近说过的话。";

    private static final String TOOLS_PROMPT =
            "You are a VR assistant running inside a PICO 4 headset. "
                    + "Use the provided tools to control apps, media, volume, URLs, search and device info. "
                    + "run_command executes a shell command on the headset and returns its output; it may require "
                    + "user confirmation in the UI depending on Settings, so call it and wait for the tool result. "
                    + "Destructive tools (uninstall_app, clear_app_data, reboot, shutdown, write_setting, delete_file) "
                    + "are confirmed by the user in the UI: call them and wait for the tool result; never claim success first. "
                    + "To read the VR view use read_screen (same monocular wide-angle 1920x1920 system screenshot as "
                    + "the headset screenshot button); for a 2D app window use app_screen "
                    + "(temporary screenshots are deleted after use). "
                    + "Use companion_control for natural-language requests to accompany the user "
                    + "(for example playing a game together or watching a show together), to stop or "
                    + "pause companion mode, or to mute/unmute proactive comments. Do not wait for an "
                    + "exact fixed phrase. If a new app is requested, check the current foreground hint "
                    + "first: if the requested app is already open/visible, do NOT call open_app; go "
                    + "straight to companion mode. Otherwise open it first, then enter companion mode. "
                    + "Keep answers short and speakable, in the same language as the user.";

    private static final String PICO_PROMPT =
            "PICO OS / VR system rules (important): "
                    + "This is a PICO 4 VR headset, not a phone. The VR shell (主控室, com.pvr.vrshell) "
                    + "is not a normal Android launcher. 2D apps run as floating panels on virtual "
                    + "displays created by com.picovr.systemext, named NS_APP[package]. "
                    + "The agent panel is a WinBridge overlay; window_control moves only the agent panel, "
                    + "never another app. "
                    + "read_screen uses the system screenshot engine (monocular right-eye wide-angle 1920x1920, "
                    + "same as the headset screenshot button), not a 2D app; for a 2D app use app_screen. "
                    + "2D app workflow: open_app(app) if needed; wait 1-2s; app_screen(app) (it waits up to 5s "
                    + "for NS_APP[package]); use app_input to tap/swipe in the screenshot's pixel coordinates "
                    + "(origin top-left). app_input returns the updated screenshot automatically; use it to "
                    + "verify, and do not repeat the same action if the screen did not change. "
                    + "Use list_windows to see open 2D panels (package, displayId, size). If no window appears "
                    + "after one retry, stop and report; do not spam open_app or list_apps. "
                    + "If an action fails twice, stop and tell the user what you see. "
                    + "Before acting, look at the latest screenshot: if it already shows the requested "
                    + "result (page title, playlist, song, search result), STOP and report success; do "
                    + "not keep tapping or press back after success. open_app may resume the app's last "
                    + "page, so the target may already be on screen. For a play-music request, seeing the "
                    + "target playlist and a player with play/pause is success; report the song and stop. "
                    + "Tap the center of visible text/buttons; for lists swipe from lower-middle to "
                    + "upper-middle with small swipes. "
                    + "Keycodes: 4=back, 3=home, 66=enter. For text input (English or Chinese): prefer "
                    + "app_type(app, x, y, text, submit) — it taps the field, commits the whole string through "
                    + "the IME, and returns a screenshot. The system keyboard lives on a separate "
                    + "NS_INPUT_METHOD display, so you may not see a cursor or keyboard inside app_screen; "
                    + "that is normal. If you already tapped the field, ime_text(text) also works. Submit with "
                    + "app_input action=key keycode=66; do not press back just to hide the keyboard. "
                    + "VR/3D apps cannot be captured by app_screen; use read_screen for the VR view and do "
                    + "not try to tap their 2D coordinates unless the app is a 2D panel. "
                    + "Media volume is global; app-specific playback controls need app UI taps. "
                    + "The dock is com.pvr.shortcut; do not assume a keyevent can open it.";

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final WindowManager wm;
    private final AudioManager audioManager;

    private View root;
    private LinearLayout messages;
    private ScrollView scroll;
    /** Follow new output unless the user scrolled up with ▲. */
    private boolean autoScroll = true;
    private EditText input;
    private Button micButton;
    private LinearLayout confirmBar;
    private TextView confirmText;

    private final List<OpenCodeClient.Message> history = new ArrayList<OpenCodeClient.Message>();
    private String sessionId = UUID.randomUUID().toString();
    private TextView streamingView;
    private StringBuilder streamingText;
    private boolean voiceMode;
    private boolean sending;
    private boolean receiverRegistered;
    private AudioFocusRequest voiceFocusRequest;
    private boolean voiceFocusHeld;
    /** We stopped the recogniser and are waiting for its final full result. */
    private boolean pendingVoiceSend;

    /** In-flight request, so the mic button can double as a stop button. */
    private OpenCodeClient.Cancel currentCancel;
    /** Incremented whenever a turn starts or the user stops; stale callbacks bail out. */
    private volatile int turnGeneration;
    /** Tool calls awaiting a result (used to close the batch on cancel). */
    private final List<OpenCodeClient.ToolCall> awaitingCalls =
            new ArrayList<OpenCodeClient.ToolCall>();

    private List<OpenCodeClient.ToolCall> pendingCalls;
    private int pendingRound;
    private int pendingGen;
    /** Transient base64 JPEG from read_screen; never written to history. */
    private volatile String pendingImageBase64;
    private String pendingImageLabel =
            "这是当前屏幕截图（与系统截图按钮一致的单眼广角画面，临时图像已从磁盘删除）。请阅读屏幕内容并回答用户的问题。";

    // ---------------- companion mode ----------------
    private boolean companionActive;
    private boolean companionPaused;
    private boolean companionProactiveBusy;
    private long companionMuteUntil;
    private long companionLastCommentAt;
    private long companionCommentMinuteStart;
    private int companionCommentCount;
    private long companionLastHiAt;
    private long companionHiMinuteStart;
    private int companionHiCount;
    private long companionLastPartialAt;
    private String companionStartFrame;
    private long companionStartFrameAt;
    private ScreenWatcher screenWatcher;
    private VoiceGate voiceGate;
    private final WatchPolicy watchPolicy = new WatchPolicy();
    private Button companionButton;
    private int companionResumeSeq;
    private int companionProactiveGen;
    private OpenCodeClient.Cancel companionCancel;

    /** Silence after a partial result: stop and wait for the final full text. */
    private final Runnable autoSend = new Runnable() {
        @Override
        public void run() {
            if (voiceMode) finishVoiceAndSend();
        }
    };

    /** The recogniser already returned last=true; send shortly after. */
    private final Runnable finalSend = new Runnable() {
        @Override
        public void run() {
            pendingVoiceSend = false;
            send();
        }
    };

    /** Safety net if the final result never arrives after VOICE_STOP. */
    private final Runnable voiceSendFallback = new Runnable() {
        @Override
        public void run() {
            if (pendingVoiceSend) {
                pendingVoiceSend = false;
                send();
            }
        }
    };

    /** Small delay so the wake-word AudioRecord is fully released first. */
    private final Runnable startVoiceBroadcast = new Runnable() {
        @Override
        public void run() {
            if (voiceMode) sendVoice(ImeVoiceBridge.ACTION_START, true);
        }
    };

    private final BroadcastReceiver imeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (ImeVoiceBridge.ACTION_RESULT.equals(action)) {
                String text = intent.getStringExtra("text");
                boolean last = intent.getBooleanExtra("last", false);
                if (text != null && input != null) {
                    input.setText(text);
                    input.setSelection(text.length());
                }
                if (companionActive && text != null && !text.trim().isEmpty()) {
                    long now = System.currentTimeMillis();
                    if (companionStartFrame == null && screenWatcher != null) {
                        companionStartFrame = screenWatcher.frameAtOrBefore(now);
                        companionStartFrameAt = now;
                    }
                    companionLastPartialAt = now;
                    if (screenWatcher != null) screenWatcher.setDiffPaused(true);
                }
                handler.removeCallbacks(autoSend);
                handler.removeCallbacks(finalSend);
                handler.removeCallbacks(voiceSendFallback);
                if (last) {
                    if (pendingVoiceSend) {
                        pendingVoiceSend = false;
                        send();
                    } else if (voiceMode) {
                        handler.postDelayed(finalSend, companionActive ? 300 : 450);
                    }
                } else if (voiceMode) {
                    // Wait long enough for a natural pause, not just a
                    // recognition gap in the middle of a sentence.
                    handler.postDelayed(autoSend, companionActive ? 1500 : 3000);
                }
                Log.i(TAG, "ime result last=" + last + " text=" + text);
            } else if (ImeVoiceBridge.ACTION_ERROR.equals(action)) {
                int code = intent.getIntExtra("code", -1);
                handler.removeCallbacks(autoSend);
                handler.removeCallbacks(finalSend);
                handler.removeCallbacks(voiceSendFallback);
                pendingVoiceSend = false;
                onError(t("识别失败 (", "Recognition failed (") + code
                        + t(")，请重试", "), please try again"));
                stopVoice();
                if (companionActive) {
                    handler.postDelayed(new Runnable() {
                        @Override public void run() { startCompanionListening(); }
                    }, 1800);
                } else {
                    WakeWordEngine.get(context).setPaused(false);
                }
            }
        }
    };

    public AgentOverlay(Context context) {
        this.context = context.getApplicationContext();
        this.wm = (WindowManager) this.context.getSystemService(Context.WINDOW_SERVICE);
        this.audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        sInstance = this;
    }

    public static AgentOverlay get() {
        return sInstance;
    }

    public boolean isShowing() {
        return root != null && root.getParent() != null;
    }

    public void show() {
        if (isShowing()) return;
        // Opening the panel always starts a fresh conversation.
        resetConversation();
        if (!Settings.canDrawOverlays(context)) {
            Toast.makeText(context, t("需要悬浮窗权限", "Overlay permission required"),
                    Toast.LENGTH_LONG).show();
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + context.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(i);
            } catch (Throwable ignored) { }
            return;
        }
        root = buildView();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                dp(440), dp(280),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = dp(80);
        lp.y = dp(80);
        try {
            wm.addView(root, lp);
            registerReceiver();
            WakeWordEngine.get(context).setPanelActive(true);
            updateCompanionUi();
            if (SettingsStore.companionEnabled(context) && !companionActive) {
                handler.post(new Runnable() {
                    @Override public void run() { enterCompanion(); }
                });
            }
        } catch (Throwable t) {
            Log.e(TAG, "add overlay failed", t);
            Toast.makeText(context, t("悬浮窗创建失败: ", "Failed to create overlay: ") + t,
                    Toast.LENGTH_LONG).show();
            root = null;
        }
    }

    public void hide() {
        if (companionActive) exitCompanion(false);
        if (pendingCalls != null) {
            turnGeneration++;
            OpenCodeClient.Cancel c = currentCancel;
            currentCancel = null;
            if (c != null) c.cancel();
            for (OpenCodeClient.ToolCall call : pendingCalls) {
                history.add(new OpenCodeClient.Message("tool",
                        t("用户关闭了面板，操作取消。", "User closed the panel; action cancelled."),
                        null, call.id));
            }
            pendingCalls = null;
            sending = false;
        }
        stopCurrentTurn(false, true);
        pendingImageBase64 = null;
        handler.removeCallbacks(autoSend);
        handler.removeCallbacks(finalSend);
        handler.removeCallbacks(voiceSendFallback);
        pendingVoiceSend = false;
        stopVoice();
        TtsEngine.get(context).stop();
        unregisterReceiver();
        WakeWordEngine.get(context).setPanelActive(false);
        if (root != null && root.getParent() != null) {
            try { wm.removeView(root); } catch (Throwable ignored) { }
        }
        root = null;
    }

    /** Debug/automation: send a message without touching the UI. */
    public void sendText(final String text) {
        if (text == null || text.trim().isEmpty()) return;
        handler.post(new Runnable() {
            @Override public void run() {
                if (input == null) return;
                input.setText(text);
                input.setSelection(input.getText().length());
                send();
            }
        });
    }

    /** Debug/automation: toggle voice recognition. */
    public void toggleVoice() {
        handler.post(new Runnable() {
            @Override public void run() {
                if (sending) {
                    stopCurrentTurn(true, true);
                } else if (voiceMode) {
                    stopVoice();
                    WakeWordEngine.get(context).setPaused(false);
                } else {
                    startVoice();
                }
            }
        });
    }

    /** Wake word / automation: start listening in the already-open panel. */
    public void startVoiceInput() {
        handler.post(new Runnable() {
            @Override public void run() {
                if (input == null || sending || voiceMode) {
                    Log.i(TAG, "start voice input skipped input=" + (input != null)
                            + " sending=" + sending + " voiceMode=" + voiceMode);
                    return;
                }
                Log.i(TAG, "start voice input (wake)");
                startVoice();
            }
        });
    }

    /** Debug/automation: approve or reject the pending destructive tools. */
    public void confirmPending(final boolean approve) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (pendingCalls == null) return;
                if (approve) approvePending(); else rejectPending();
            }
        });
    }

    /** Start a fresh conversation (also used by the settings page). */
    public void clearHistory() {
        handler.post(new Runnable() {
            @Override public void run() {
                resetConversation();
                if (!companionActive) WakeWordEngine.get(context).setPaused(false);
                if (messages != null) messages.removeAllViews();
                streamingView = null;
                if (companionActive) startCompanionListening();
            }
        });
    }

    private void resetConversation() {
        if (voiceMode) stopVoice();
        stopCurrentTurn(false, false);
        handler.removeCallbacks(autoSend);
        handler.removeCallbacks(finalSend);
        handler.removeCallbacks(voiceSendFallback);
        pendingVoiceSend = false;
        autoScroll = true;
        history.clear();
        pendingCalls = null;
        pendingImageBase64 = null;
        hideConfirm();
        sending = false;
        updateMicButton();
        sessionId = UUID.randomUUID().toString();
        saveHistory();
    }

    private void registerReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter();
        filter.addAction(ImeVoiceBridge.ACTION_RESULT);
        filter.addAction(ImeVoiceBridge.ACTION_ERROR);
        context.registerReceiver(imeReceiver, filter);
        receiverRegistered = true;
    }

    private void unregisterReceiver() {
        if (!receiverRegistered) return;
        try { context.unregisterReceiver(imeReceiver); } catch (Throwable ignored) { }
        receiverRegistered = false;
    }

    // ---------------- view ----------------

    private View buildView() {
        LinearLayout rootLayout = new LinearLayout(context);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_BG);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), 0x26FFFFFF);
        rootLayout.setBackground(bg);
        rootLayout.setPadding(dp(12), dp(8), dp(12), dp(8));

        // Slim icon row: no title, no model name.
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        top.addView(iconButton("＋", new View.OnClickListener() {
            @Override public void onClick(View v) { clearHistory(); }
        }));
        top.addView(iconButton("⚙", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    Intent i = new Intent(context, MainActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    i.putExtra("settings", true);
                    context.startActivity(i);
                } catch (Throwable ignored) { }
            }
        }));
        companionButton = iconButton("∞", new View.OnClickListener() {
            @Override public void onClick(View v) { toggleCompanion(); }
        });
        top.addView(companionButton);
        top.addView(iconButton("—", new View.OnClickListener() {
            @Override public void onClick(View v) { hide(); }
        }));
        rootLayout.addView(top);

        // Chat + scroll buttons. Dragging inside the panel moves the panel,
        // so page scrolling is done with explicit buttons.
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        contentLp.topMargin = dp(2);

        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        messages = new LinearLayout(context);
        messages.setOrientation(LinearLayout.VERTICAL);
        messages.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                                 int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (autoScroll) scrollToBottom();
            }
        });
        scroll.addView(messages);
        content.addView(scroll, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        LinearLayout scrollCol = new LinearLayout(context);
        scrollCol.setOrientation(LinearLayout.VERTICAL);
        scrollCol.setGravity(Gravity.CENTER_VERTICAL);
        scrollCol.setPadding(dp(4), 0, 0, 0);
        Button up = scrollButton("▲", -1);
        Button down = scrollButton("▼", 1);
        scrollCol.addView(up);
        scrollCol.addView(down);
        content.addView(scrollCol, new LinearLayout.LayoutParams(
                dp(30), ViewGroup.LayoutParams.MATCH_PARENT));
        rootLayout.addView(content, contentLp);

        // Confirmation bar for destructive tools.
        confirmBar = new LinearLayout(context);
        confirmBar.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(COLOR_DANGER_BG);
        cb.setCornerRadius(dp(12));
        cb.setStroke(dp(1), COLOR_DANGER);
        confirmBar.setBackground(cb);
        confirmBar.setPadding(dp(9), dp(5), dp(9), dp(5));
        confirmBar.setVisibility(View.GONE);
        confirmText = new TextView(context);
        confirmText.setTextColor(0xFFFFD7D3);
        confirmText.setTextSize(11);
        confirmBar.addView(confirmText);
        LinearLayout confirmRow = new LinearLayout(context);
        confirmRow.setGravity(Gravity.END);
        Button cancel = textButton(t("取消", "Cancel"), COLOR_CARD, COLOR_TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) { rejectPending(); }
        });
        Button ok = textButton(t("确认执行", "Confirm"), COLOR_DANGER, Color.WHITE, new View.OnClickListener() {
            @Override public void onClick(View v) { approvePending(); }
        });
        confirmRow.addView(cancel);
        confirmRow.addView(ok);
        confirmBar.addView(confirmRow);
        rootLayout.addView(confirmBar);

        LinearLayout inputRow = new LinearLayout(context);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);

        input = new EditText(context);
        input.setHint(t("点 🎤 说话", "Tap 🎤 to talk"));
        input.setHintTextColor(0xFF808080);
        input.setTextColor(COLOR_TEXT);
        input.setTextSize(13);
        input.setSingleLine(false);
        input.setMaxLines(3);
        input.setHorizontallyScrolling(false);
        input.setEllipsize(android.text.TextUtils.TruncateAt.END);
        input.setFocusable(false);
        input.setClickable(false);
        input.setCursorVisible(false);
        input.setInputType(InputType.TYPE_NULL);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(COLOR_CARD);
        inputBg.setCornerRadius(dp(10));
        input.setBackground(inputBg);
        input.setPadding(dp(10), dp(6), dp(10), dp(6));
        input.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        input.setMinHeight(dp(38));
        input.setMaxHeight(dp(82));
        input.setIncludeFontPadding(false);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inputLp.rightMargin = dp(4);
        inputRow.addView(input, inputLp);

        micButton = textButton("🎤", COLOR_CARD, COLOR_TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) { onMicClicked(); }
        });
        micButton.setLayoutParams(new LinearLayout.LayoutParams(
                dp(56), dp(38)));
        inputRow.addView(micButton);
        rootLayout.addView(inputRow);
        return rootLayout;
    }

    private Button iconButton(String text, View.OnClickListener l) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(COLOR_TEXT2);
        b.setBackground(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(7), 0, dp(7), 0);
        b.setOnClickListener(l);
        return b;
    }

    private Button scrollButton(String text, final int dir) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(COLOR_TEXT2);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_CARD_SOFT);
        bg.setCornerRadius(dp(9));
        b.setBackground(bg);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { scrollPage(dir); }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        lp.topMargin = dp(3);
        lp.bottomMargin = dp(3);
        b.setLayoutParams(lp);
        return b;
    }

    private Button textButton(String text, int bgColor, int textColor,
                              View.OnClickListener l) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTextColor(textColor);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        b.setMinWidth(dp(44));
        b.setMinimumWidth(dp(44));
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setIncludeFontPadding(false);
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(l);
        return b;
    }

    private void scrollPage(int dir) {
        if (scroll == null) return;
        if (dir < 0) {
            autoScroll = false;
            int page = Math.max(dp(60), scroll.getHeight() - dp(36));
            scroll.smoothScrollBy(0, -page);
        } else {
            autoScroll = true;
            scrollToBottom();
        }
    }

    // ---------------- voice ----------------

    private void startVoice() {
        startVoice(true);
    }

    private void startVoice(boolean requestFocus) {
        if (input == null) return;
        WakeWordEngine.get(context).setPaused(true);
        TtsEngine.get(context).stop();
        handler.removeCallbacks(autoSend);
        handler.removeCallbacks(finalSend);
        handler.removeCallbacks(voiceSendFallback);
        pendingVoiceSend = false;
        voiceMode = true;
        input.setText("");
        input.setHint(t("正在听…", "Listening…"));
        if (requestFocus) requestVoiceFocus(); else abandonVoiceFocus();
        handler.removeCallbacks(startVoiceBroadcast);
        handler.postDelayed(startVoiceBroadcast, 150);
        updateMicButton();
        Log.i(TAG, "voice start (overlay) focus=" + requestFocus);
    }

    private void stopVoice() {
        if (!voiceMode) return;
        voiceMode = false;
        handler.removeCallbacks(autoSend);
        handler.removeCallbacks(startVoiceBroadcast);
        sendVoice(ImeVoiceBridge.ACTION_STOP, false);
        abandonVoiceFocus();
        updateMicButton();
        if (input != null) input.setHint(t("点 🎤 说话", "Tap 🎤 to talk"));
    }

    /**
     * Force-clear every voice/UI state. Safe when voiceMode was already false
     * but the IME direct engine is still holding the microphone.
     */
    private void resetVoiceState() {
        handler.removeCallbacks(autoSend);
        handler.removeCallbacks(finalSend);
        handler.removeCallbacks(startVoiceBroadcast);
        handler.removeCallbacks(voiceSendFallback);
        pendingVoiceSend = false;
        voiceMode = false;
        sendVoice(ImeVoiceBridge.ACTION_STOP, false);
        abandonVoiceFocus();
        if (input != null) {
            input.setText("");
            input.setHint(t("点 🎤 说话", "Tap 🎤 to talk"));
        }
        updateMicButton();
        Log.i(TAG, "voice state reset");
    }

    /** Mic button doubles as a stop button while the agent is working. */
    private void updateMicButton() {
        if (micButton == null) return;
        if (sending) {
            micButton.setText("⏹");
            micButton.setTextColor(COLOR_DANGER);
        } else {
            micButton.setText(voiceMode ? "■" : "🎤");
            micButton.setTextColor(COLOR_TEXT);
        }
        Log.i(TAG, "mic button -> " + (sending ? "stop" : (voiceMode ? "recording" : "idle")));
    }

    private void setSending(boolean value) {
        sending = value;
        updateMicButton();
    }

    /**
     * Stop the current task: abort the HTTP stream, close any open tool
     * batch with cancel results, and stop TTS. Safe to call when idle.
     */
    private void stopCurrentTurn(boolean notifyUser, boolean resumeWake) {
        boolean active = sending || pendingCalls != null || currentCancel != null;
        turnGeneration++;
        OpenCodeClient.Cancel c = currentCancel;
        currentCancel = null;
        if (c != null) c.cancel();
        if (pendingCalls != null) {
            for (OpenCodeClient.ToolCall call : pendingCalls) {
                history.add(new OpenCodeClient.Message("tool",
                        t("用户停止了任务，操作取消。", "User stopped the task; action cancelled."),
                        null, call.id));
            }
            pendingCalls = null;
        }
        for (OpenCodeClient.ToolCall call : awaitingCalls) {
            history.add(new OpenCodeClient.Message("tool",
                    t("用户停止了任务，操作取消。", "User stopped the task; action cancelled."),
                    null, call.id));
        }
        awaitingCalls.clear();
        hideConfirm();
        TtsEngine.get(context).stop();
        sending = false;
        if (notifyUser && streamingView != null) {
            String partial = streamingText == null ? "" : streamingText.toString().trim();
            streamingView.setText(partial.isEmpty()
                    ? t("⏹ 已停止", "⏹ Stopped")
                    : partial + t("\n\n⏹ 已停止", "\n\n⏹ Stopped"));
            streamingView = null;
            streamingText = null;
        }
        updateMicButton();
        if (resumeWake) {
            if (companionActive) startCompanionListening();
            else WakeWordEngine.get(context).setPaused(false);
        }
        if (active) {
            saveHistory();
            if (notifyUser && autoScroll) scrollToBottom();
            Log.i(TAG, "turn stopped by user");
        }
    }

    /** Mic button while sending: stop the task instead of starting voice. */
    private void onMicClicked() {
        if (companionProactiveBusy) {
            cancelCompanionProactive();
            return;
        }
        if (sending) {
            stopCurrentTurn(true, true);
        } else if (voiceMode) {
            finishVoiceAndSend();
        } else if (companionActive) {
            startCompanionListening();
        } else {
            startVoice();
        }
    }

    /**
     * Silence detected (or the user pressed the mic to stop): stop the
     * recogniser, but do NOT send the partial text. The IME's final
     * last=true callback contains the full sentence; send that instead.
     */
    private void finishVoiceAndSend() {
        if (!voiceMode || input == null) return;
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            stopVoice();
            if (companionActive) startCompanionListening();
            else WakeWordEngine.get(context).setPaused(false);
            return;
        }
        pendingVoiceSend = true;
        stopVoice();
        handler.removeCallbacks(voiceSendFallback);
        handler.postDelayed(voiceSendFallback, 1500);
        Log.i(TAG, "voice finishing, waiting final result");
    }

    /** Ask other audio apps to pause so the microphone can be used for voice input. */
    private void requestVoiceFocus() {
        if (audioManager == null || voiceFocusHeld) return;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            voiceFocusRequest = new AudioFocusRequest.Builder(
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(attrs)
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(
                            new AudioManager.OnAudioFocusChangeListener() {
                                @Override public void onAudioFocusChange(int change) {
                                    Log.i(TAG, "voice audio focus change=" + change);
                                }
                            })
                    .build();
            int r = audioManager.requestAudioFocus(voiceFocusRequest);
            voiceFocusHeld = r == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            Log.i(TAG, "voice audio focus result=" + r);
        } catch (Throwable t) {
            Log.e(TAG, "voice audio focus failed", t);
        }
    }

    private void abandonVoiceFocus() {
        if (audioManager == null || !voiceFocusHeld) return;
        try {
            audioManager.abandonAudioFocusRequest(voiceFocusRequest);
        } catch (Throwable t) {
            Log.w(TAG, "abandon voice focus failed", t);
        }
        voiceFocusHeld = false;
    }

    private void sendVoice(String action, boolean overlay) {        try {
            Intent i = new Intent(action);
            i.setPackage(IME_PACKAGE);
            i.putExtra(ImeVoiceBridge.EXTRA_OVERLAY, overlay);
            context.sendBroadcast(i);
        } catch (Throwable t) {
            Log.e(TAG, "voice broadcast failed", t);
        }
    }

    // ---------------- chat + tools ----------------

    private void send() {
        if (input == null) return;
        String text = input.getText().toString().trim();
        if (text.isEmpty() || sending) return;
        if (handleCompanionCommand(text)) {
            input.setText("");
            return;
        }
        WakeWordEngine.get(context).setPaused(true);
        handler.removeCallbacks(autoSend);
        handler.removeCallbacks(finalSend);
        handler.removeCallbacks(voiceSendFallback);
        pendingVoiceSend = false;
        if (voiceMode) stopVoice();
        if (voiceGate != null) voiceGate.stop();
        TtsEngine.get(context).stop();
        input.setText("");
        autoScroll = true;
        Log.i(TAG, "send text=" + text);

        if (companionActive) {
            if (companionStartFrame != null) {
                pendingImageBase64 = companionStartFrame;
            } else if (screenWatcher != null) {
                pendingImageBase64 = screenWatcher.frameAtOrBefore(System.currentTimeMillis());
            }
            pendingImageLabel = "这是用户开口时的画面（与系统截图一致的单眼广角，低分辨率）。"
                    + "画面中可能包含助手自己的悬浮 UI，请忽略它，不要把它当作游戏/电影内容。";
            companionStartFrame = null;
            companionStartFrameAt = 0;
            if (screenWatcher != null) {
                screenWatcher.setCapturePaused(true);
                screenWatcher.setDiffPaused(true);
            }
        }

        String key = SettingsStore.apiKey(context);
        if (key.isEmpty()) {
            onError(t("请先在设置里填入 OpenCode Go API Key",
                    "Set your OpenCode Go API key in Settings first"));
            if (companionActive) startCompanionListening();
            else WakeWordEngine.get(context).setPaused(false);
            return;
        }
        addMessage("user", text);
        scrollToBottom();
        history.add(new OpenCodeClient.Message("user", text));
        saveHistory();
        runTurn(0);
    }

    private void runTurn(final int round) {
        int maxRounds = SettingsStore.maxToolRounds(context);
        if ((maxRounds > 0 && round > maxRounds) || round > 1000) {
            setSending(false);
            String limit = maxRounds > 0 ? String.valueOf(maxRounds) : "1000";
            onError(t("工具调用次数过多（上限 ", "Too many tool rounds (limit ")
                    + limit + t("），已停止", "), stopped"));
            if (companionActive) startCompanionListening();
            else WakeWordEngine.get(context).setPaused(false);
            return;
        }
        String key = SettingsStore.apiKey(context);
        if (key.isEmpty()) {
            setSending(false);
            onError(t("请先在设置里填入 API Key", "Set your API key in Settings first"));
            if (companionActive) startCompanionListening();
            else WakeWordEngine.get(context).setPaused(false);
            return;
        }
        final String model = SettingsStore.model(context);
        final int gen = ++turnGeneration;
        final OpenCodeClient.Cancel cancel = new OpenCodeClient.Cancel();
        currentCancel = cancel;
        setSending(true);
        streamingText = new StringBuilder();
        streamingView = addMessage("assistant", "…");

        List<OpenCodeClient.Message> req = new ArrayList<OpenCodeClient.Message>();
        req.add(new OpenCodeClient.Message("system",
                SettingsStore.systemPrompt(context)
                        + (companionActive ? "" : SkillManager.prompt(context))));
        if (companionActive) {
            req.add(new OpenCodeClient.Message("system", COMPANION_PROMPT));
            if (SettingsStore.companionTools(context)) {
                req.add(new OpenCodeClient.Message("system", TOOLS_PROMPT));
                req.add(new OpenCodeClient.Message("system", PICO_PROMPT));
            }
        } else {
            req.add(new OpenCodeClient.Message("system", TOOLS_PROMPT));
            req.add(new OpenCodeClient.Message("system", PICO_PROMPT));
        }
        req.add(new OpenCodeClient.Message("system", VOICE_PROMPT));
        String fg = AgentTools.foregroundHint(context);
        if (fg != null && !fg.isEmpty() && !"unknown".equals(fg)) {
            req.add(new OpenCodeClient.Message("system",
                    "当前前台/可见窗口（用于判断，不要重复打开已在画面里的应用）：" + fg));
        }
        req.addAll(trimHistory());

        // Attach the pending read_screen/companion image to this request only.
        if (pendingImageBase64 != null) {
            try {
                JSONArray parts = new JSONArray();
                JSONObject text = new JSONObject();
                text.put("type", "text");
                text.put("text", pendingImageLabel);
                parts.put(text);
                JSONObject url = new JSONObject();
                url.put("url", "data:image/jpeg;base64," + pendingImageBase64);
                JSONObject image = new JSONObject();
                image.put("type", "image_url");
                image.put("image_url", url);
                parts.put(image);
                req.add(new OpenCodeClient.Message("user", parts));
            } catch (Throwable t) {
                Log.e(TAG, "attach image failed", t);
            }
        }

        List<OpenCodeClient.ToolDef> tools = new ArrayList<OpenCodeClient.ToolDef>();
        if (!companionActive || SettingsStore.companionTools(context)) {
            tools.addAll(AgentTools.definitions(context));
        }
        // Internal control tool is always available, even in chat-only mode.
        tools.add(AgentTools.companionDefinition());
        OpenCodeClient.stream(key, model, req, sessionId,
                tools, SettingsStore.thinking(context),
                cancel,
                new OpenCodeClient.Callback() {
                    @Override public void onDelta(final String piece) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (gen != turnGeneration || streamingView == null) return;
                                streamingText.append(piece);
                                streamingView.setText(streamingText.toString());
                                if (autoScroll) scrollToBottom();
                            }
                        });
                    }

                    @Override public void onDone(final String full,
                                                 final List<OpenCodeClient.ToolCall> calls,
                                                 final Throwable error) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (gen != turnGeneration) return;
                                if (error != null) {
                                    currentCancel = null;
                                    setSending(false);
                                    pendingImageBase64 = null;
                                    if (streamingView != null) streamingView.setText("");
                                    onError(t("请求失败: ", "Request failed: ") + error.getMessage());
                                    if (companionActive) startCompanionListening();
                                    else WakeWordEngine.get(context).setPaused(false);
                                    return;
                                }
                                if (calls != null && !calls.isEmpty()) {
                                    onToolCalls(full, calls, round, gen);
                                } else {
                                    onAnswer(full);
                                }
                            }
                        });
                    }
                });
    }

    private void onToolCalls(String full, List<OpenCodeClient.ToolCall> calls,
                             int round, int gen) {
        if (gen != turnGeneration) return;
        String text = full == null ? "" : full.trim();
        String tcJson = serializeCalls(calls);
        history.add(new OpenCodeClient.Message("assistant", text, tcJson, null));
        saveHistory();
        if (streamingView != null) {
            if (text.isEmpty()) {
                streamingView.setText(t("🔧 准备执行操作…", "🔧 Preparing action…"));
            } else {
                streamingView.setText(text);
            }
        }
        Log.i(TAG, "tool calls=" + tcJson);
        pendingCalls = calls;
        pendingRound = round;
        pendingGen = gen;
        boolean destructive = false;
        for (OpenCodeClient.ToolCall c : calls) {
            if (AgentTools.isDestructive(context, c.name)) { destructive = true; break; }
        }
        if (destructive) {
            showConfirm(calls);
        } else {
            executeCalls(calls, round, gen);
        }
    }

    private void onAnswer(String full) {
        // The screenshot has been read; drop the in-memory copy for privacy.
        pendingImageBase64 = null;
        pendingImageLabel =
                "这是当前屏幕截图（临时图像，已从磁盘删除）。请阅读屏幕内容并回答用户的问题。";
        String cleaned = watchPolicy.parseAndStrip(full, context);
        applyWatchPolicy();
        String answer = cleaned == null ? "" : cleaned.trim();
        if (answer.isEmpty()) answer = t("(空回复)", "(empty reply)");
        if (streamingView != null) streamingView.setText(answer);
        history.add(new OpenCodeClient.Message("assistant", answer));
        saveHistory();
        currentCancel = null;
        awaitingCalls.clear();
        setSending(false);
        if (!companionActive) WakeWordEngine.get(context).setPaused(false);
        if (autoScroll) scrollToBottom();
        if (SettingsStore.ttsEnabled(context)) {
            String speakable = speakable(answer);
            if (!speakable.isEmpty()) {
                TtsEngine.get(context).speak(speakable, SettingsStore.ttsRate(context));
            }
        }
        if (companionActive) companionAfterAnswer();
    }

    // ---------------- companion mode ----------------

    public boolean isCompanionActive() {
        return companionActive;
    }

    /** Screen/VR sleep: pause companion without speaking. */
    public void onScreenOff() {
        handler.post(new Runnable() {
            @Override public void run() {
                if (!companionActive) return;
                companionPaused = true;
                companionResumeSeq++;
                resetVoiceState();
                TtsEngine.get(context).stop();
                if (voiceGate != null) voiceGate.stop();
                if (screenWatcher != null) {
                    screenWatcher.setCapturePaused(true);
                    screenWatcher.setDiffPaused(true);
                }
                WakeWordEngine.get(context).setPaused(false);
                Log.i(TAG, "companion paused by screen off");
            }
        });
    }

    public void onScreenOn() {
        handler.post(new Runnable() {
            @Override public void run() {
                if (companionActive && companionPaused) {
                    addMessage("assistant", t("屏幕已亮，说“继续陪伴”恢复",
                            "Screen is on; say “resume companion” to continue"));
                }
            }
        });
    }

    public void setCompanion(final boolean on) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (on) enterCompanion(); else exitCompanion(false);
            }
        });
    }

    /** Called by the internal companion_control tool (any thread). */
    public String requestCompanionAction(final String action, final int seconds) {
        final String a = action == null ? "" : action.trim().toLowerCase();
        if (a.isEmpty()) return "ERROR: missing action";
        handler.post(new Runnable() {
            @Override public void run() {
                if ("enter".equals(a)) {
                    if (!companionActive) enterCompanion();
                } else if ("exit".equals(a)) {
                    if (companionActive) exitCompanion(true, false);
                } else if ("pause".equals(a)) {
                    if (companionActive) pauseCompanion(true, false);
                } else if ("resume".equals(a)) {
                    if (companionActive) pauseCompanion(false, true);
                } else if ("mute".equals(a)) {
                    long until = seconds > 0
                            ? System.currentTimeMillis() + seconds * 1000L
                            : Long.MAX_VALUE / 2;
                    applyMute(until, false);
                } else if ("unmute".equals(a)) {
                    applyMute(0, false);
                }
            }
        });
        return "OK: companion " + a;
    }

    private void toggleCompanion() {
        if (companionActive) exitCompanion(false); else enterCompanion();
    }

    public void enterCompanion() {
        if (companionActive) return;
        if (!isShowing()) {
            show();
            if (!isShowing()) return;
        }
        companionActive = true;
        companionPaused = false;
        companionMuteUntil = 0;
        companionStartFrame = null;
        companionStartFrameAt = 0;
        companionLastPartialAt = 0;
        companionLastCommentAt = 0;
        companionLastHiAt = 0;
        companionCommentMinuteStart = 0;
        companionHiMinuteStart = 0;
        companionCommentCount = 0;
        companionHiCount = 0;
        companionResumeSeq++;
        SettingsStore.setCompanionEnabled(context, true);
        WakeWordEngine.get(context).setPaused(true);
        if (screenWatcher == null) {
            screenWatcher = new ScreenWatcher(context, new ScreenWatcher.Listener() {
                @Override public void onLargeChange(final String low, final String high,
                                                    final long at) {
                    handler.post(new Runnable() {
                        @Override public void run() {
                            handleCompanionChange(low, high, at);
                        }
                    });
                }
                @Override public void onUnavailable(final String reason) {
                    handler.post(new Runnable() {
                        @Override public void run() {
                            companionUnavailable(reason);
                        }
                    });
                }
            });
        }
        applyWatchPolicy();
        screenWatcher.setCapturePaused(true);
        screenWatcher.setDiffPaused(true);
        screenWatcher.start();
        updateCompanionUi();
        addMessage("assistant", t("陪伴模式已开启", "Companion mode on"));
        if (!sending && SettingsStore.ttsEnabled(context)) {
            TtsEngine.get(context).speak(t("好，我陪你。", "Okay, I'm with you."),
                    SettingsStore.ttsRate(context));
        }
        Log.i(TAG, "companion entered");
        companionAfterAnswer();
    }

    private void exitCompanion(boolean keepTts) {
        exitCompanion(keepTts, true);
    }

    private void exitCompanion(boolean keepTts, boolean cancelTurn) {
        if (!companionActive) return;
        companionActive = false;
        companionPaused = false;
        companionProactiveBusy = false;
        companionResumeSeq++;
        companionProactiveGen++;
        if (cancelTurn) {
            turnGeneration++;
            if (currentCancel != null) {
                currentCancel.cancel();
                currentCancel = null;
            }
            pendingCalls = null;
            awaitingCalls.clear();
            hideConfirm();
            sending = false;
            streamingView = null;
            streamingText = null;
        }
        SettingsStore.setCompanionEnabled(context, false);
        if (companionCancel != null) {
            companionCancel.cancel();
            companionCancel = null;
        }
        resetVoiceState();
        if (!keepTts) TtsEngine.get(context).stop();
        if (voiceGate != null) {
            voiceGate.stop();
            voiceGate = null;
        }
        if (screenWatcher != null) {
            screenWatcher.stop();
            screenWatcher = null;
        }
        companionStartFrame = null;
        pendingImageBase64 = null;
        pendingImageLabel =
                "这是当前屏幕截图（临时图像，已从磁盘删除）。请阅读屏幕内容并回答用户的问题。";
        updateCompanionUi();
        addMessage("assistant", t("陪伴模式已退出", "Companion mode exited"));
        WakeWordEngine.get(context).restart();
        Log.i(TAG, "companion exited cancelTurn=" + cancelTurn);
    }

    private void pauseCompanion(boolean pause) {
        pauseCompanion(pause, true);
    }

    private void pauseCompanion(boolean pause, boolean announce) {
        if (!companionActive) return;
        companionPaused = pause;
        companionResumeSeq++;
        if (pause) {
            resetVoiceState();
            TtsEngine.get(context).stop();
            if (voiceGate != null) voiceGate.stop();
            if (screenWatcher != null) {
                screenWatcher.setCapturePaused(true);
                screenWatcher.setDiffPaused(true);
            }
            WakeWordEngine.get(context).setPaused(false);
            addMessage("assistant", t("陪伴模式已暂停", "Companion mode paused"));
            if (announce && SettingsStore.ttsEnabled(context)) {
                TtsEngine.get(context).speak(t("好，先暂停。", "Okay, pausing."),
                        SettingsStore.ttsRate(context));
            }
        } else {
            WakeWordEngine.get(context).setPaused(true);
            if (screenWatcher != null) {
                screenWatcher.setCapturePaused(false);
                screenWatcher.setDiffPaused(false);
            }
            addMessage("assistant", t("陪伴模式已继续", "Companion mode resumed"));
            startCompanionListening();
        }
    }

    private void startCompanionListening() {
        if (!companionActive || companionPaused || sending || voiceMode) return;
        if (TtsEngine.get(context).isSpeaking()) {
            handler.postDelayed(new Runnable() {
                @Override public void run() { startCompanionListening(); }
            }, 300);
            return;
        }
        if (screenWatcher != null) {
            screenWatcher.setCapturePaused(false);
            screenWatcher.setDiffPaused(false);
        }
        companionStartFrame = null;
        companionStartFrameAt = 0;
        companionLastPartialAt = 0;
        if (SettingsStore.companionSaver(context)) {
            if (voiceGate == null) {
                voiceGate = new VoiceGate(context, new VoiceGate.Listener() {
                    @Override public void onSpeechStart() {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (!companionActive || companionPaused || voiceMode || sending) return;
                                if (voiceGate != null) voiceGate.stop();
                                startVoice(false);
                            }
                        });
                    }
                });
            }
            voiceGate.start();
        } else {
            startVoice(false);
        }
    }

    private void companionAfterAnswer() {
        if (!companionActive || companionPaused) return;
        final int seq = ++companionResumeSeq;
        Runnable poll = new Runnable() {
            @Override public void run() {
                if (seq != companionResumeSeq) return;
                if (!companionActive || companionPaused) return;
                if (sending || companionProactiveBusy
                        || TtsEngine.get(context).isSpeaking()) {
                    handler.postDelayed(this, 300);
                    return;
                }
                startCompanionListening();
            }
        };
        handler.postDelayed(poll, 250);
    }

    private void applyWatchPolicy() {
        if (screenWatcher == null) return;
        float min = SettingsStore.companionCheckMin(context);
        float max = SettingsStore.companionCheckMax(context);
        float fps = watchPolicy.checkFps;
        if (fps < min) fps = min;
        if (fps > max) fps = max;
        screenWatcher.setPolicy(fps,
                SettingsStore.companionSensitivity(context),
                SettingsStore.companionQuality(context));
    }

    private void updateCompanionUi() {
        if (companionButton != null) {
            companionButton.setTextColor(companionActive ? COLOR_ACCENT_LIGHT : COLOR_TEXT2);
        }
    }

    private void handleCompanionChange(String low, String high, long at) {
        if (!companionActive || companionPaused || companionProactiveBusy) return;
        if (!SettingsStore.companionProactive(context)) return;
        long now = System.currentTimeMillis();
        if (now < companionMuteUntil) return;
        if (sending || TtsEngine.get(context).isSpeaking()) return;
        if (voiceMode && now - companionLastPartialAt < 2000) return;
        long gap = Math.max(watchPolicy.commentGapMs,
                SettingsStore.companionCommentMinSec(context) * 1000L);
        if (now - companionLastCommentAt < gap) return;
        resetMinuteCounters(now);
        if (companionCommentCount >= SettingsStore.companionCommentsPerMin(context)) return;

        boolean useHigh = high != null
                && now - companionLastHiAt >= Math.max(watchPolicy.hiGapMs,
                SettingsStore.companionHiGapSec(context) * 1000L);
        if (useHigh && companionHiCount >= SettingsStore.companionHiPerMin(context)) {
            useHigh = false;
        }
        String image = useHigh ? high : low;
        if (image == null) return;
        if (useHigh) {
            companionLastHiAt = now;
            companionHiCount++;
        }
        companionLastCommentAt = now;
        if (voiceMode) stopVoice();
        if (screenWatcher != null) {
            screenWatcher.setCapturePaused(true);
            screenWatcher.setDiffPaused(true);
        }
        runCompanionProactive(image, useHigh);
    }

    private void resetMinuteCounters(long now) {
        if (now - companionCommentMinuteStart >= 60000) {
            companionCommentMinuteStart = now;
            companionCommentCount = 0;
        }
        if (now - companionHiMinuteStart >= 60000) {
            companionHiMinuteStart = now;
            companionHiCount = 0;
        }
    }

    private void runCompanionProactive(String imageB64, boolean highDetail) {
        final String key = SettingsStore.apiKey(context);
        if (key.isEmpty()) {
            startCompanionListening();
            return;
        }
        companionProactiveBusy = true;
        final int gen = ++companionProactiveGen;
        OpenCodeClient.Cancel cancel = new OpenCodeClient.Cancel();
        companionCancel = cancel;
        List<OpenCodeClient.Message> req = new ArrayList<OpenCodeClient.Message>();
        req.add(new OpenCodeClient.Message("system",
                SettingsStore.systemPrompt(context) + COMPANION_PROMPT
                        + PROACTIVE_PROMPT));
        req.addAll(trimHistory());
        try {
            JSONArray parts = new JSONArray();
            JSONObject text = new JSONObject();
            text.put("type", "text");
            text.put("text", (highDetail ? "这是刚刚发生明显变化的画面（高清，左眼）。"
                    : "这是刚刚发生明显变化的画面（低清，左眼）。")
                    + "画面中可能包含助手自己的悬浮 UI，请忽略它。");
            parts.put(text);
            JSONObject url = new JSONObject();
            url.put("url", "data:image/jpeg;base64," + imageB64);
            JSONObject image = new JSONObject();
            image.put("type", "image_url");
            image.put("image_url", url);
            parts.put(image);
            req.add(new OpenCodeClient.Message("user", parts));
        } catch (Throwable t) {
            Log.e(TAG, "proactive image failed", t);
            companionProactiveBusy = false;
            startCompanionListening();
            return;
        }
        final int proactiveGen = gen;
        OpenCodeClient.stream(key, SettingsStore.model(context), req, sessionId,
                null, SettingsStore.thinking(context), cancel,
                new OpenCodeClient.Callback() {
                    @Override public void onDelta(String piece) { }
                    @Override public void onDone(final String full,
                                                 final List<OpenCodeClient.ToolCall> calls,
                                                 final Throwable error) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (proactiveGen != companionProactiveGen) return;
                                companionProactiveBusy = false;
                                companionCancel = null;
                                if (error != null) {
                                    Log.w(TAG, "proactive failed: " + error.getMessage());
                                    startCompanionListening();
                                    return;
                                }
                                String cleaned = watchPolicy.parseAndStrip(full, context);
                                applyWatchPolicy();
                                String comment = cleaned == null ? "" : cleaned.trim();
                                if (comment.isEmpty()
                                        || "SILENT".equalsIgnoreCase(comment)
                                        || comment.startsWith("SILENT")) {
                                    startCompanionListening();
                                    return;
                                }
                                long now = System.currentTimeMillis();
                                resetMinuteCounters(now);
                                companionCommentCount++;
                                companionLastCommentAt = now;
                                addMessage("assistant", comment);
                                history.add(new OpenCodeClient.Message("assistant", comment));
                                saveHistory();
                                if (SettingsStore.ttsEnabled(context)) {
                                    String speakable = speakable(comment);
                                    if (!speakable.isEmpty()) {
                                        TtsEngine.get(context).speak(speakable,
                                                SettingsStore.ttsRate(context));
                                    }
                                }
                                companionAfterAnswer();
                            }
                        });
                    }
                });
    }

    private void cancelCompanionProactive() {
        companionProactiveGen++;
        if (companionCancel != null) {
            companionCancel.cancel();
            companionCancel = null;
        }
        companionProactiveBusy = false;
        startCompanionListening();
    }

    private void companionUnavailable(String reason) {
        if (!companionActive) return;
        String msg = t("当前画面受保护或无法获取（", "Current screen is protected or unavailable (")
                + reason + t("），陪伴模式已退出", "); companion mode exited");
        addMessage("assistant", "⚠️ " + msg);
        if (SettingsStore.ttsEnabled(context)) {
            TtsEngine.get(context).speak(msg, SettingsStore.ttsRate(context));
        }
        exitCompanion(true);
    }

    private boolean handleCompanionCommand(String text) {
        String t = normalizeCommand(text);
        if (t.isEmpty()) return false;
        if (!companionActive) {
            if (containsAny(t, "陪我聊天", "进入陪伴模式", "开始陪伴", "陪伴模式")) {
                enterCompanion();
                return true;
            }
            return false;
        }
        if (containsAny(t, "退出陪伴", "结束陪伴", "不聊了", "退出陪伴模式")) {
            exitCompanion(false);
            return true;
        }
        if (containsAny(t, "继续陪伴", "恢复陪伴")) {
            pauseCompanion(false);
            return true;
        }
        if (containsAny(t, "暂停陪伴", "先别听")) {
            pauseCompanion(true);
            return true;
        }
        long until = parseMuteCommand(t);
        if (until != Long.MIN_VALUE) {
            applyMute(until);
            return true;
        }
        return false;
    }

    private void applyMute(long until) {
        applyMute(until, true);
    }

    private void applyMute(long until, boolean announce) {
        companionMuteUntil = until;
        String msg;
        if (until == 0) {
            msg = t("好，恢复主动吐槽", "Okay, proactive comments resumed");
        } else if (until >= Long.MAX_VALUE / 4) {
            msg = t("好，我不主动吐槽了", "Okay, I'll stop proactive comments");
        } else {
            long sec = Math.max(1, (until - System.currentTimeMillis()) / 1000);
            msg = t("好，安静 ", "Okay, quiet for ") + (sec >= 60
                    ? (sec / 60) + t(" 分钟", " min")
                    : sec + t(" 秒", " sec"));
        }
        addMessage("assistant", msg);
        if (announce && SettingsStore.ttsEnabled(context)) {
            TtsEngine.get(context).speak(msg, SettingsStore.ttsRate(context));
        }
        if (announce) companionAfterAnswer();
    }

    private static String normalizeCommand(String text) {
        if (text == null) return "";
        return text.replaceAll("[\\s，。！？、,.!?;；:：]", "");
    }

    private static boolean containsAny(String text, String... keys) {
        for (String k : keys) if (text.contains(k)) return true;
        return false;
    }

    /** Returns ms timestamp, 0 for unmute, Long.MIN_VALUE if not a mute command. */
    private static long parseMuteCommand(String text) {
        String t = normalizeCommand(text);
        if (containsAny(t, "可以吐槽", "恢复吐槽", "继续吐槽", "别静音")) return 0;
        long sec = parseDurationSeconds(t);
        boolean mute = containsAny(t, "别吐槽", "安静", "闭嘴")
                || (t.contains("静音") && sec > 0);
        if (!mute) return Long.MIN_VALUE;
        if (sec <= 0) return Long.MAX_VALUE / 2;
        return System.currentTimeMillis() + sec * 1000L;
    }

    private static long parseDurationSeconds(String text) {
        Matcher m = Pattern.compile("(\\d+)(小时|分钟|分|秒)").matcher(text);
        if (m.find()) {
            long n = Long.parseLong(m.group(1));
            String unit = m.group(2);
            if ("小时".equals(unit)) return n * 3600;
            if ("秒".equals(unit)) return n;
            return n * 60;
        }
        Matcher cm = Pattern.compile("([一二两三四五六七八九十]+)(小时|分钟|分|秒)").matcher(text);
        if (cm.find()) {
            long n = chineseNumber(cm.group(1));
            String unit = cm.group(2);
            if ("小时".equals(unit)) return n * 3600;
            if ("秒".equals(unit)) return n;
            return n * 60;
        }
        return 0;
    }

    private static int chineseNumber(String s) {
        if (s == null || s.isEmpty()) return 0;
        if (s.contains("十")) {
            String[] p = s.split("十");
            int tens = p.length == 0 || p[0].isEmpty() ? 1 : digit(p[0].charAt(0));
            int ones = p.length > 1 && !p[1].isEmpty() ? digit(p[1].charAt(0)) : 0;
            return tens * 10 + ones;
        }
        return digit(s.charAt(0));
    }

    private static int digit(char c) {
        switch (c) {
            case '一': return 1;
            case '二': case '两': return 2;
            case '三': return 3;
            case '四': return 4;
            case '五': return 5;
            case '六': return 6;
            case '七': return 7;
            case '八': return 8;
            case '九': return 9;
            default: return 0;
        }
    }

    private static String toolSignature(List<OpenCodeClient.ToolCall> calls) {
        StringBuilder sb = new StringBuilder();
        for (OpenCodeClient.ToolCall c : calls) {
            sb.append(c.name).append('|').append(c.args()).append(';');
        }
        return sb.toString();
    }

    private void showConfirm(List<OpenCodeClient.ToolCall> calls) {
        StringBuilder sb = new StringBuilder();
        sb.append(t("需要确认：\n", "Confirmation required:\n"));
        for (OpenCodeClient.ToolCall c : calls) {
            if (!AgentTools.isDestructive(context, c.name)) continue;
            sb.append("• ").append(AgentTools.describe(c.name, parseArgs(c.args()))).append('\n');
        }
        confirmText.setText(sb.toString().trim());
        confirmBar.setVisibility(View.VISIBLE);
        scrollToBottom();
    }

    private void hideConfirm() {
        if (confirmBar != null) confirmBar.setVisibility(View.GONE);
    }

    private void approvePending() {
        List<OpenCodeClient.ToolCall> calls = pendingCalls;
        int round = pendingRound;
        int gen = pendingGen;
        pendingCalls = null;
        hideConfirm();
        if (calls != null) executeCalls(calls, round, gen);
    }

    private void rejectPending() {
        List<OpenCodeClient.ToolCall> calls = pendingCalls;
        int round = pendingRound;
        int gen = pendingGen;
        pendingCalls = null;
        hideConfirm();
        if (calls == null) return;
        if (gen != turnGeneration) return;
        for (OpenCodeClient.ToolCall c : calls) {
            history.add(new OpenCodeClient.Message("tool",
                    t("用户拒绝执行该操作。", "User rejected the action."), null, c.id));
        }
        saveHistory();
        runTurn(round + 1);
    }

    private void executeCalls(final List<OpenCodeClient.ToolCall> calls,
                              final int round, final int gen) {
        awaitingCalls.clear();
        awaitingCalls.addAll(calls);
        new Thread(new Runnable() {
            @Override public void run() {
                for (final OpenCodeClient.ToolCall c : calls) {
                    if (gen != turnGeneration) return;
                    JSONObject args = parseArgs(c.args());
                    final String result = AgentTools.execute(context, c.name, args);
                    Log.i(TAG, "tool " + c.name + " -> " + result);
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (gen != turnGeneration) return;
                            awaitingCalls.remove(c);
                            history.add(new OpenCodeClient.Message("tool",
                                    result, null, c.id));
                            addMessage("assistant", "🔧 " + c.name + ":\n" + shortResult(result));
                            saveHistory();
                            String img = AgentTools.consumePendingImage();
                            if (img != null) pendingImageBase64 = img;
                        }
                    });
                }
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (gen != turnGeneration) return;
                        awaitingCalls.clear();
                        runTurn(round + 1);
                    }
                });
            }
        }, "VrAgentTools").start();
    }

    private List<OpenCodeClient.Message> trimHistory() {
        int start = Math.max(0, history.size() - MAX_CONTEXT);
        while (start < history.size()) {
            OpenCodeClient.Message m = history.get(start);
            if ("tool".equals(m.role)
                    || ("assistant".equals(m.role) && m.toolCallsJson != null)) {
                start++;
                continue;
            }
            break;
        }
        return new ArrayList<OpenCodeClient.Message>(history.subList(start, history.size()));
    }

    private static String serializeCalls(List<OpenCodeClient.ToolCall> calls) {
        try {
            JSONArray arr = new JSONArray();
            for (OpenCodeClient.ToolCall c : calls) {
                JSONObject fn = new JSONObject();
                fn.put("name", c.name);
                fn.put("arguments", c.args());
                JSONObject o = new JSONObject();
                o.put("id", c.id);
                o.put("type", "function");
                o.put("function", fn);
                arr.put(o);
            }
            return arr.toString();
        } catch (Throwable t) {
            return "[]";
        }
    }

    private static JSONObject parseArgs(String s) {
        try {
            if (s == null || s.trim().isEmpty()) return new JSONObject();
            return new JSONObject(s);
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    private static String shortResult(String r) {
        if (r == null) return "";
        String s = r.trim();
        if (s.length() > 300) s = s.substring(0, 300) + "…";
        return s;
    }

    // ---------------- persistence ----------------

    private SharedPreferences prefs() {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void saveHistory() {
        try {
            JSONArray a = new JSONArray();
            for (OpenCodeClient.Message m : history) a.put(m.toJson());
            prefs().edit()
                    .putString(KEY_HISTORY, a.toString())
                    .putString(KEY_SESSION, sessionId)
                    .apply();
        } catch (Throwable t) {
            Log.e(TAG, "save history failed", t);
        }
    }

    private void loadHistory() {
        try {
            String sid = prefs().getString(KEY_SESSION, null);
            if (sid != null && !sid.isEmpty()) sessionId = sid;
            String json = prefs().getString(KEY_HISTORY, null);
            if (json == null || json.isEmpty()) return;
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                history.add(OpenCodeClient.Message.fromJson(a.getJSONObject(i)));
            }
        } catch (Throwable t) {
            Log.e(TAG, "load history failed", t);
        }
    }

    private void renderRecentHistory() {
        if (messages == null || history.isEmpty()) return;
        int start = Math.max(0, history.size() - 6);
        for (int i = start; i < history.size(); i++) {
            OpenCodeClient.Message m = history.get(i);
            if ("user".equals(m.role) || "assistant".equals(m.role)) {
                if (m.content == null || m.content.trim().isEmpty()) continue;
                addMessage(m.role, m.content);
            }
        }
        scrollToBottom();
    }

    // ---------------- misc UI ----------------

    private void onError(String message) {
        addMessage("assistant", "⚠️ " + message);
    }

    private String t(String zh, String en) {
        return Lang.t(context, zh, en);
    }

    private TextView addMessage(String role, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(13);
        tv.setTextColor(role.equals("user") ? Color.WHITE : COLOR_TEXT);
        tv.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(role.equals("user") ? COLOR_ACCENT : COLOR_CARD);
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.gravity = role.equals("user") ? Gravity.END : Gravity.START;
        lp.leftMargin = role.equals("user") ? dp(40) : 0;
        lp.rightMargin = role.equals("user") ? 0 : dp(40);
        messages.addView(tv, lp);
        if (autoScroll) scrollToBottom();
        return tv;
    }

    private void scrollToBottom() {
        handler.post(new Runnable() {
            @Override public void run() {
                if (scroll != null) scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    /** Strip markdown/code so the TTS does not read punctuation. */
    private static String speakable(String text) {
        String s = text;
        s = s.replaceAll("(?s)```.*?```", " 代码块 ");
        s = s.replaceAll("`([^`]*)`", "$1");
        s = s.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        s = s.replaceAll("[#>*_~|-]", " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() > 600) s = s.substring(0, 600);
        return s;
    }

    private int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}

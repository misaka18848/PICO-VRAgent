package com.picoxr.vragent;

import android.app.Activity;
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Settings page for the agent. Visual language follows PICO's settings app
 * (decompiled palette): #1E1E21 background, #29292D cards, #6656BE accent.
 */
public class MainActivity extends Activity {

    private static final String IME_PACKAGE = "com.iflytek.inputmethod.pico";

    private static final int COLOR_BG = 0xFF1E1E21;
    private static final int COLOR_CARD = 0xFF29292D;
    private static final int COLOR_FIELD = 0xFF393943;
    private static final int COLOR_ACCENT = 0xFF6656BE;
    private static final int COLOR_ACCENT_LIGHT = 0xFFA493FF;
    private static final int COLOR_TEXT = 0xFFEEEEEE;
    private static final int COLOR_TEXT2 = 0xFFC6C6C6;

    private EditText keyField;
    private EditText modelField;
    private EditText promptField;
    private CheckBox ttsBox;
    private TextView status;
    private TextView ttsInfo;
    private Spinner modelSpinner;
    private Spinner thinkingSpinner;
    private CheckBox wakeBox;
    private EditText wakeField;
    private TextView wakeStatus;
    private CheckBox companionBox;
    private CheckBox proactiveBox;
    private CheckBox companionToolsBox;
    private CheckBox saverBox;
    private EditText checkMinField;
    private EditText checkMaxField;
    private EditText sensField;
    private EditText qualityField;
    private EditText hiGapField;
    private EditText hiPerMinField;
    private EditText commentMinField;
    private EditText commentMaxField;
    private EditText commentRateField;
    private Spinner toolRoundsSpinner;
    private CheckBox cmdConfirmBox;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(COLOR_BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(28), dp(22), dp(28), dp(22));
        root.setBackgroundColor(COLOR_BG);

        TextView title = new TextView(this);
        title.setText("VR Agent");
        title.setTextColor(Color.WHITE);
        title.setTextSize(26);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(t("OpenCode Go · PICO 4 悬浮助手",
                "OpenCode Go · PICO 4 floating assistant"));
        subtitle.setTextColor(COLOR_ACCENT_LIGHT);
        subtitle.setTextSize(12);
        subtitle.setPadding(0, dp(2), 0, dp(10));
        root.addView(subtitle);

        status = new TextView(this);
        status.setTextColor(COLOR_TEXT2);
        status.setTextSize(12);
        status.setPadding(0, 0, 0, dp(12));
        root.addView(status);

        // ---- Connection ----
        LinearLayout conn = card();
        conn.addView(section(t("连接", "Connection")));
        conn.addView(label("OpenCode Go API Key"));
        keyField = field("sk-...");
        keyField.setText(SettingsStore.apiKey(this));
        keyField.setSingleLine(true);
        keyField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        conn.addView(keyField);

        conn.addView(label(t("模型", "Model")));
        modelSpinner = new Spinner(this);
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, SettingsStore.MODELS) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(COLOR_TEXT);
                tv.setTextSize(14);
                return tv;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                tv.setTextColor(COLOR_TEXT);
                tv.setTextSize(14);
                tv.setBackgroundColor(COLOR_CARD);
                tv.setPadding(dp(12), dp(8), dp(12), dp(8));
                return tv;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modelSpinner.setAdapter(adapter);
        modelSpinner.setBackgroundColor(COLOR_FIELD);
        int idx = indexOf(SettingsStore.MODELS, SettingsStore.model(this));
        modelSpinner.setSelection(idx >= 0 ? idx : 0);
        conn.addView(modelSpinner);

        conn.addView(label(t("自定义模型 ID（可留空）", "Custom model ID (optional)")));
        modelField = field(SettingsStore.DEFAULT_MODEL);
        modelField.setText(SettingsStore.model(this));
        modelField.setSingleLine(true);
        modelField.setInputType(InputType.TYPE_CLASS_TEXT);
        conn.addView(modelField);
        modelSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                                 int position, long id) {
                modelField.setText(SettingsStore.MODELS[position]);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        conn.addView(label(t("思考强度", "Thinking effort")));
        thinkingSpinner = new Spinner(this);
        ArrayAdapter<String> thinkAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, SettingsStore.thinkingLabels(this)) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(COLOR_TEXT);
                tv.setTextSize(14);
                return tv;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                tv.setTextColor(COLOR_TEXT);
                tv.setTextSize(14);
                tv.setBackgroundColor(COLOR_CARD);
                tv.setPadding(dp(12), dp(8), dp(12), dp(8));
                return tv;
            }
        };
        thinkAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        thinkingSpinner.setAdapter(thinkAdapter);
        thinkingSpinner.setBackgroundColor(COLOR_FIELD);
        int thinkIdx = indexOf(SettingsStore.THINKING_VALUES, SettingsStore.thinking(this));
        thinkingSpinner.setSelection(thinkIdx >= 0 ? thinkIdx : 0);
        thinkingSpinner.setOnItemSelectedListener(
                new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                                 int position, long id) {
                SettingsStore.setThinking(MainActivity.this,
                        SettingsStore.THINKING_VALUES[position]);
                refreshStatus();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        conn.addView(thinkingSpinner);
        conn.addView(label(t("默认=不发送 reasoning_effort；低/高/最高 = low/high/max",
                "Default = omit reasoning_effort; Low/High/Max = low/high/max")));
        root.addView(conn);

        // ---- Voice ----
        LinearLayout voice = card();
        voice.addView(section(t("语音", "Voice")));
        ttsBox = new CheckBox(this);
        ttsBox.setText(t("TTS 朗读回复（中英混合）", "Read replies with TTS (Chinese + English)"));
        ttsBox.setTextColor(COLOR_TEXT);
        ttsBox.setTextSize(14);
        ttsBox.setChecked(SettingsStore.ttsEnabled(this));
        voice.addView(ttsBox);

        final TextView rateLabel = new TextView(this);
        rateLabel.setTextColor(COLOR_TEXT2);
        rateLabel.setTextSize(12);
        rateLabel.setPadding(0, dp(8), 0, dp(2));
        voice.addView(rateLabel);
        SeekBar rateBar = new SeekBar(this);
        rateBar.setMax(150);
        rateBar.setProgress(Math.round((SettingsStore.ttsRate(this) - 0.5f) * 100));
        rateBar.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        rateBar.setThumbTintList(ColorStateList.valueOf(COLOR_ACCENT_LIGHT));
        final Runnable updateRate = new Runnable() {
            @Override public void run() {
                float rate = 0.5f + rateBar.getProgress() / 100f;
                SettingsStore.setTtsRate(MainActivity.this, rate);
                rateLabel.setText(t("语速：", "Speed: ") + Math.round(rate * 100) + "%");
            }
        };
        rateBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                updateRate.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        updateRate.run();
        voice.addView(rateBar);

        final TextView volumeLabel = new TextView(this);
        volumeLabel.setTextColor(COLOR_TEXT2);
        volumeLabel.setTextSize(12);
        volumeLabel.setPadding(0, dp(8), 0, dp(2));
        voice.addView(volumeLabel);
        SeekBar volumeBar = new SeekBar(this);
        volumeBar.setMax(100);
        volumeBar.setProgress(Math.round(SettingsStore.ttsVolume(this) * 100));
        volumeBar.setProgressTintList(ColorStateList.valueOf(COLOR_ACCENT));
        volumeBar.setThumbTintList(ColorStateList.valueOf(COLOR_ACCENT_LIGHT));
        final Runnable updateVolume = new Runnable() {
            @Override public void run() {
                float volume = volumeBar.getProgress() / 100f;
                SettingsStore.setTtsVolume(MainActivity.this, volume);
                volumeLabel.setText(t("音量：", "Volume: ") + Math.round(volume * 100) + "%");
            }
        };
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                updateVolume.run();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        updateVolume.run();
        voice.addView(volumeBar);

        ttsInfo = new TextView(this);
        ttsInfo.setTextColor(COLOR_TEXT2);
        ttsInfo.setTextSize(12);
        ttsInfo.setPadding(0, dp(4), 0, dp(8));
        voice.addView(ttsInfo);

        voice.addView(button(t("TTS 测试", "Test TTS"), COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        TtsEngine.get(MainActivity.this).speak(
                                t("你好，我是你的 VR 助手，可以中英混合。",
                                        "Hello, I am your VR assistant. I can speak Chinese and English."),
                                1.0f);
                        status.setText(t("TTS 播放中…", "TTS playing…"));
                    }
                }));
        root.addView(voice);

        // ---- Wake word ----
        LinearLayout wake = card();
        wake.addView(section(t("唤醒词", "Wake word")));
        wakeBox = new CheckBox(this);
        wakeBox.setText(t("启用自定义唤醒词（常驻监听）", "Enable custom wake word (always listening)"));
        wakeBox.setTextColor(COLOR_TEXT);
        wakeBox.setTextSize(14);
        wakeBox.setChecked(SettingsStore.wakeEnabled(this));
        wake.addView(wakeBox);

        wake.addView(label(t("唤醒词（中文，例如：你好御坂）", "Wake word (Chinese, e.g. 你好御坂)")));
        wakeField = field(t("你好御坂", "你好御坂"));
        wakeField.setText(SettingsStore.wakeWord(this));
        wakeField.setSingleLine(true);
        wakeField.setInputType(InputType.TYPE_CLASS_TEXT);
        wake.addView(wakeField);

        wakeStatus = new TextView(this);
        wakeStatus.setTextColor(COLOR_TEXT2);
        wakeStatus.setTextSize(12);
        wakeStatus.setPadding(0, dp(6), 0, dp(4));
        wake.addView(wakeStatus);

        LinearLayout wakeRow = new LinearLayout(this);
        wakeRow.setOrientation(LinearLayout.HORIZONTAL);
        wakeRow.setPadding(0, dp(8), 0, 0);
        wakeRow.addView(button(t("应用唤醒词", "Apply wake word"), COLOR_ACCENT, Color.WHITE,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { applyWake(true); }
                }), weight());
        wakeRow.addView(button(t("麦克风权限", "Microphone permission"), COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (hasMic()) {
                            Toast.makeText(MainActivity.this,
                                    t("麦克风已授权", "Microphone already granted"),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            requestMic();
                        }
                    }
                }), weight());
        wake.addView(wakeRow);
        wake.addView(label(t("唤醒后自动打开面板并开始语音输入。常驻监听会增加耗电；"
                        + "仅支持中文/拼音，英文按字母识别。",
                "Opening the panel starts voice input automatically. Always-on listening uses more battery; "
                        + "Chinese/pinyin only, English letters are handled as letter tokens.")));
        root.addView(wake);

        // ---- Companion ----
        LinearLayout comp = card();
        comp.addView(section(t("陪伴模式（持续激活）", "Companion mode (continuous)")));
        companionBox = new CheckBox(this);
        companionBox.setText(t("开启陪伴模式", "Enable companion mode"));
        companionBox.setTextColor(COLOR_TEXT);
        companionBox.setTextSize(14);
        companionBox.setChecked(SettingsStore.companionEnabled(this));
        comp.addView(companionBox);

        proactiveBox = new CheckBox(this);
        proactiveBox.setText(t("允许主动吐槽", "Allow proactive comments"));
        proactiveBox.setTextColor(COLOR_TEXT);
        proactiveBox.setTextSize(14);
        proactiveBox.setChecked(SettingsStore.companionProactive(this));
        comp.addView(proactiveBox);

        companionToolsBox = new CheckBox(this);
        companionToolsBox.setText(t("陪伴模式允许工具调用", "Allow tools in companion mode"));
        companionToolsBox.setTextColor(COLOR_TEXT);
        companionToolsBox.setTextSize(14);
        companionToolsBox.setChecked(SettingsStore.companionTools(this));
        comp.addView(companionToolsBox);

        saverBox = new CheckBox(this);
        saverBox.setText(t("省流模式（VAD 触发 ASR）", "Data saver (VAD-triggered ASR)"));
        saverBox.setTextColor(COLOR_TEXT);
        saverBox.setTextSize(14);
        saverBox.setChecked(SettingsStore.companionSaver(this));
        comp.addView(saverBox);

        comp.addView(label(t("检测频率下限 / 上限（fps，0.05–1）",
                "Detection rate min / max (fps, 0.05–1)")));
        checkMinField = numField(String.valueOf(SettingsStore.companionCheckMin(this)));
        checkMaxField = numField(String.valueOf(SettingsStore.companionCheckMax(this)));
        comp.addView(pairRow(checkMinField, checkMaxField));

        comp.addView(label(t("变化灵敏度（0.05–0.95）", "Change sensitivity (0.05–0.95)")));
        sensField = numField(String.valueOf(SettingsStore.companionSensitivity(this)));
        comp.addView(sensField);

        comp.addView(label(t("画面质量宽度（480–1600）", "Frame width (480–1600)")));
        qualityField = numField(String.valueOf(SettingsStore.companionQuality(this)));
        comp.addView(qualityField);

        comp.addView(label(t("高清帧最小间隔（秒，3–30）", "High-res frame min interval (s, 3–30)")));
        hiGapField = numField(String.valueOf(SettingsStore.companionHiGapSec(this)));
        comp.addView(hiGapField);

        comp.addView(label(t("高清帧每分钟上限（1–60）", "High-res frames per minute (1–60)")));
        hiPerMinField = numField(String.valueOf(SettingsStore.companionHiPerMin(this)));
        comp.addView(hiPerMinField);

        comp.addView(label(t("吐槽最短 / 最长间隔（秒，5–600）",
                "Comment min / max interval (s, 5–600)")));
        commentMinField = numField(String.valueOf(SettingsStore.companionCommentMinSec(this)));
        commentMaxField = numField(String.valueOf(SettingsStore.companionCommentMaxSec(this)));
        comp.addView(pairRow(commentMinField, commentMaxField));

        comp.addView(label(t("每分钟吐槽上限（1–6）", "Comments per minute (1–6)")));
        commentRateField = numField(String.valueOf(SettingsStore.companionCommentsPerMin(this)));
        comp.addView(commentRateField);

        comp.addView(label(t("临时静音用语音控制，例如“安静 2 分钟”或“可以吐槽了”。",
                "Temporary mute is voice-controlled, e.g. “be quiet for 2 minutes” or “you can comment again”.")));
        root.addView(comp);

        // ---- Agent ----
        LinearLayout agent = card();
        agent.addView(section(t("助手", "Assistant")));
        cmdConfirmBox = new CheckBox(this);
        cmdConfirmBox.setText(t("执行命令前需要用户确认",
                "Confirm before executing commands"));
        cmdConfirmBox.setTextColor(COLOR_TEXT);
        cmdConfirmBox.setTextSize(14);
        cmdConfirmBox.setChecked(SettingsStore.commandConfirm(this));
        agent.addView(cmdConfirmBox);
        agent.addView(label(t("开启：Agent 执行 shell 命令前需确认；关闭：直接执行。",
                "On: confirm before the agent runs a shell command. Off: run immediately.")));
        agent.addView(label("System Prompt"));
        promptField = field("");
        promptField.setText(SettingsStore.systemPrompt(this));
        promptField.setTextSize(13);
        promptField.setMinLines(3);
        promptField.setMaxLines(6);
        promptField.setGravity(Gravity.TOP | Gravity.START);
        agent.addView(promptField);

        agent.addView(label(t("普通模式工具调用轮数", "Tool call rounds (normal mode)")));
        toolRoundsSpinner = new Spinner(this);
        final String[] roundLabels = {"10", "20", "50", "100", t("不限", "Unlimited")};
        final int[] roundValues = {10, 20, 50, 100, 0};
        ArrayAdapter<String> roundAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, roundLabels) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(COLOR_TEXT);
                tv.setTextSize(14);
                return tv;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                tv.setTextColor(COLOR_TEXT);
                tv.setTextSize(14);
                tv.setBackgroundColor(COLOR_CARD);
                tv.setPadding(dp(12), dp(8), dp(12), dp(8));
                return tv;
            }
        };
        roundAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        toolRoundsSpinner.setAdapter(roundAdapter);
        toolRoundsSpinner.setBackgroundColor(COLOR_FIELD);
        int currentRounds = SettingsStore.maxToolRounds(this);
        int roundIndex = 1;
        for (int i = 0; i < roundValues.length; i++) {
            if (roundValues[i] == currentRounds) { roundIndex = i; break; }
        }
        toolRoundsSpinner.setSelection(roundIndex);
        agent.addView(toolRoundsSpinner);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, dp(10), 0, 0);
        row1.addView(button(t("打开面板", "Open panel"), COLOR_ACCENT, Color.WHITE,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        save();
                        startService(AgentService.ACTION_SHOW);
                        status.setText(t("面板已打开", "Panel opened"));
                    }
                }), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        agent.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(8), 0, 0);
        row2.addView(button(t("停止面板", "Stop panel"), COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startService(AgentService.ACTION_HIDE);
                        status.setText(t("面板已停止", "Panel stopped"));
                    }
                }), weight());
        row2.addView(button(t("清空会话", "Clear chat"), COLOR_FIELD, 0xFFFF9AA0,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startService(AgentService.ACTION_CLEAR);
                        status.setText(t("会话已清空", "Chat cleared"));
                    }
                }), weight());
        agent.addView(row2);
        root.addView(agent);

        // ---- Debug ----
        LinearLayout debug = card();
        debug.addView(section(t("调试", "Debug")));
        debug.addView(button(t("悬浮窗权限设置", "Overlay permission"), COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        } catch (Throwable t) {
                            Toast.makeText(MainActivity.this,
                                    t("打开失败: ", "Open failed: ") + t,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                }));
        debug.addView(button(t("语音开始/停止", "Voice start/stop"), COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Intent i = new Intent(CommandReceiver.ACTION_VOICE);
                        i.setPackage(getPackageName());
                        sendBroadcast(i);
                        status.setText(t("已发送语音切换", "Voice toggle sent"));
                    }
                }));
        root.addView(debug);

        scroll.addView(root);
        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View divider = new View(this);
        divider.setBackgroundColor(0x22FFFFFF);
        page.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        LinearLayout saveBar = new LinearLayout(this);
        saveBar.setOrientation(LinearLayout.HORIZONTAL);
        saveBar.setPadding(dp(20), dp(8), dp(20), dp(12));
        saveBar.setBackgroundColor(COLOR_BG);
        saveBar.addView(button(t("保存全部设置", "Save all settings"), COLOR_ACCENT, Color.WHITE,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { save(); }
                }), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(saveBar);

        setContentView(page);

        refreshStatus();
        // The system TTS engine initialises asynchronously; refresh once ready.
        handler.postDelayed(new Runnable() {
            @Override public void run() { refreshStatus(); }
        }, 2000);

        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        refreshStatus();
        handleIntent(intent);
    }

    /**
     * Launched from the launcher -> show the floating panel and close settings.
     * Launched with settings=true (gear in the panel) -> keep the settings page.
     */
    private void handleIntent(Intent intent) {
        boolean settingsMode = intent != null
                && intent.getBooleanExtra("settings", false);
        if (settingsMode) return;
        if (intent != null && intent.getBooleanExtra("start_agent", false)) {
            save();
        }
        openAgent(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        handler.postDelayed(new Runnable() {
            @Override public void run() { refreshStatus(); }
        }, 2000);
    }

    private void save() {
        boolean oldCompanion = SettingsStore.companionEnabled(this);
        SettingsStore.setApiKey(this, keyField.getText().toString());
        String model = modelField.getText().toString().trim();
        SettingsStore.setModel(this, model);
        SettingsStore.setSystemPrompt(this, promptField.getText().toString().trim());
        SettingsStore.setTtsEnabled(this, ttsBox.isChecked());
        if (cmdConfirmBox != null) {
            SettingsStore.setCommandConfirm(this, cmdConfirmBox.isChecked());
        }
        applyWake(false);

        SettingsStore.setCompanionProactive(this, proactiveBox.isChecked());
        SettingsStore.setCompanionTools(this, companionToolsBox.isChecked());
        SettingsStore.setCompanionSaver(this, saverBox.isChecked());
        SettingsStore.setCompanionCheckRange(this,
                readFloat(checkMinField, 0.1f, 0.05f, 1f),
                readFloat(checkMaxField, 1f, 0.05f, 1f));
        SettingsStore.setCompanionSensitivity(this,
                readFloat(sensField, 0.5f, 0.05f, 0.95f));
        SettingsStore.setCompanionQuality(this,
                readInt(qualityField, 960, 480, 1600));
        SettingsStore.setCompanionHiGapSec(this,
                readInt(hiGapField, 5, 3, 30));
        SettingsStore.setCompanionHiPerMin(this,
                readInt(hiPerMinField, 12, 1, 60));
        SettingsStore.setCompanionCommentRange(this,
                readInt(commentMinField, 10, 5, 600),
                readInt(commentMaxField, 120, 5, 600));
        SettingsStore.setCompanionCommentsPerMin(this,
                readInt(commentRateField, 2, 1, 6));
        int[] roundValues = {10, 20, 50, 100, 0};
        int rp = toolRoundsSpinner == null ? 1 : toolRoundsSpinner.getSelectedItemPosition();
        if (rp < 0 || rp >= roundValues.length) rp = 1;
        SettingsStore.setMaxToolRounds(this, roundValues[rp]);

        boolean newCompanion = companionBox.isChecked();
        SettingsStore.setCompanionEnabled(this, newCompanion);
        if (oldCompanion != newCompanion) {
            Intent svc = new Intent(this, AgentService.class);
            svc.setAction(AgentService.ACTION_COMPANION);
            svc.putExtra("enabled", newCompanion);
            startForegroundService(svc);
        }
        Toast.makeText(this, t("已保存", "Saved"), Toast.LENGTH_SHORT).show();
    }

    private String t(String zh, String en) {
        return Lang.t(this, zh, en);
    }

    private EditText numField(String value) {
        EditText e = field("");
        e.setText(value);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        return e;
    }

    private LinearLayout pairRow(EditText a, EditText b) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.addView(a, weight());
        r.addView(b, weight());
        return r;
    }

    private static float readFloat(EditText e, float def, float lo, float hi) {
        try {
            float v = Float.parseFloat(e.getText().toString().trim());
            if (v < lo) v = lo;
            if (v > hi) v = hi;
            return v;
        } catch (Throwable t) {
            return def;
        }
    }

    private static int readInt(EditText e, int def, int lo, int hi) {
        try {
            int v = Integer.parseInt(e.getText().toString().trim());
            if (v < lo) v = lo;
            if (v > hi) v = hi;
            return v;
        } catch (Throwable t) {
            return def;
        }
    }

    private boolean hasMic() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMic() {
        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1001);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != 1001) return;
        if (grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            applyWake(false);
            Toast.makeText(this, t("麦克风已授权", "Microphone granted"),
                    Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, t("没有麦克风权限，唤醒词无法使用",
                            "Microphone permission missing; wake word is unavailable"),
                    Toast.LENGTH_LONG).show();
            refreshStatus();
        }
    }

    /**
     * Validate and persist the wake-word settings, then ask the service to
     * rebuild the listener. Also used by save().
     */
    private void applyWake(boolean interactive) {
        String word = wakeField.getText().toString().trim();
        if (word.isEmpty()) word = SettingsStore.DEFAULT_WAKE_WORD;
        wakeField.setText(word);
        boolean on = wakeBox.isChecked();
        if (on) {
            String error = WakeWordEngine.validateWord(this, word);
            if (error != null) {
                wakeBox.setChecked(false);
                on = false;
                if (wakeStatus != null) wakeStatus.setText(t("唤醒词无效：", "Invalid wake word: ") + error);
                Toast.makeText(this, t("唤醒词无效：", "Invalid wake word: ") + error,
                        Toast.LENGTH_LONG).show();
            }
        }
        SettingsStore.setWakeWord(this, word);
        SettingsStore.setWakeEnabled(this, on);
        if (on && !hasMic() && interactive) requestMic();
        startService(AgentService.ACTION_WAKE_RELOAD);
        refreshStatus();
    }

    private void openAgent(boolean finishSettings) {
        startService(AgentService.ACTION_SHOW);
        if (finishSettings) {
            // Let the service start before the panel task disappears.
            handler.postDelayed(new Runnable() {
                @Override public void run() { finish(); }
            }, 150);
        }
    }

    private void startService(String action) {
        Intent svc = new Intent(this, AgentService.class);
        svc.setAction(action);
        startForegroundService(svc);
    }

    private void refreshStatus() {
        boolean system = TtsEngine.get(this).isSystemEngine();
        status.setText(t("模型: ", "Model: ") + SettingsStore.model(this)
                + t("  ·  思考 ", "  ·  Thinking ")
                + SettingsStore.thinkingLabel(this)
                + t("  ·  TTS ", "  ·  TTS ")
                + (system ? t("讯飞", "iFlytek") : t("离线", "Offline"))
                + t("  ·  陪伴 ", "  ·  Companion ")
                + (SettingsStore.companionEnabled(this) ? t("开", "On") : t("关", "Off"))
                + (SettingsStore.apiKey(this).isEmpty()
                        ? t("  ·  未设置 Key", "  ·  No API key")
                        : t("  ·  Key 已设置", "  ·  API key set")));
        if (ttsInfo != null) {
            ttsInfo.setText(t("引擎：", "Engine: ") + (system
                    ? t("讯飞语音引擎（系统）", "iFlytek speech engine (system)")
                    : t("sherpa-onnx 离线兜底", "sherpa-onnx offline fallback")));
        }
        if (wakeStatus != null) {
            String state = WakeWordEngine.get(this).status();
            wakeStatus.setText(t("状态：", "Status: ") + state
                    + (hasMic() ? "" : t("  ·  未授权麦克风", "  ·  Microphone not granted")));
        }
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_CARD);
        bg.setCornerRadius(dp(18));
        c.setBackground(bg);
        c.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView section(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(COLOR_ACCENT_LIGHT);
        tv.setTextSize(13);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, 0, 0, dp(8));
        return tv;
    }

    private TextView label(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(COLOR_TEXT2);
        tv.setTextSize(11);
        tv.setPadding(0, dp(10), 0, dp(3));
        return tv;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(0xFF808080);
        e.setTextColor(COLOR_TEXT);
        e.setTextSize(14);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_FIELD);
        bg.setCornerRadius(dp(10));
        e.setBackground(bg);
        e.setPadding(dp(12), dp(8), dp(12), dp(8));
        return e;
    }

    private Button button(String text, int bgColor, int textColor,
                          View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(textColor);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(12));
        b.setBackground(bg);
        b.setMinHeight(dp(42));
        b.setOnClickListener(l);
        return b;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(4);
        lp.leftMargin = dp(4);
        return lp;
    }

    private static int indexOf(String[] a, String v) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(v)) return i;
        return -1;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

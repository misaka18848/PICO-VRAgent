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
        subtitle.setText("OpenCode Go · PICO 4 悬浮助手");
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
        conn.addView(section("连接"));
        conn.addView(label("OpenCode Go API Key"));
        keyField = field("sk-...");
        keyField.setText(SettingsStore.apiKey(this));
        keyField.setSingleLine(true);
        keyField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        conn.addView(keyField);

        conn.addView(label("模型"));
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

        conn.addView(label("自定义模型 ID（可留空）"));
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

        conn.addView(label("思考强度"));
        thinkingSpinner = new Spinner(this);
        ArrayAdapter<String> thinkAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item, SettingsStore.THINKING_LABELS) {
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
        conn.addView(label("默认=不发送 reasoning_effort；低/高/最高 = low/high/max"));
        root.addView(conn);

        // ---- Voice ----
        LinearLayout voice = card();
        voice.addView(section("语音"));
        ttsBox = new CheckBox(this);
        ttsBox.setText("TTS 朗读回复（中英混合）");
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
                rateLabel.setText("语速：" + Math.round(rate * 100) + "%");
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

        ttsInfo = new TextView(this);
        ttsInfo.setTextColor(COLOR_TEXT2);
        ttsInfo.setTextSize(12);
        ttsInfo.setPadding(0, dp(4), 0, dp(8));
        voice.addView(ttsInfo);

        voice.addView(button("TTS 测试", COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        TtsEngine.get(MainActivity.this).speak(
                                "你好，我是你的 VR 助手，可以中英混合。", 1.0f);
                        status.setText("TTS 播放中…");
                    }
                }));
        root.addView(voice);

        // ---- Wake word ----
        LinearLayout wake = card();
        wake.addView(section("唤醒词"));
        wakeBox = new CheckBox(this);
        wakeBox.setText("启用自定义唤醒词（常驻监听）");
        wakeBox.setTextColor(COLOR_TEXT);
        wakeBox.setTextSize(14);
        wakeBox.setChecked(SettingsStore.wakeEnabled(this));
        wake.addView(wakeBox);

        wake.addView(label("唤醒词（中文，例如：你好御坂）"));
        wakeField = field("你好御坂");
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
        wakeRow.addView(button("应用唤醒词", COLOR_ACCENT, Color.WHITE,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { applyWake(true); }
                }), weight());
        wakeRow.addView(button("麦克风权限", COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (hasMic()) {
                            Toast.makeText(MainActivity.this, "麦克风已授权",
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            requestMic();
                        }
                    }
                }), weight());
        wake.addView(wakeRow);
        wake.addView(label("唤醒后自动打开面板并开始语音输入。常驻监听会增加耗电；"
                + "仅支持中文/拼音，英文按字母识别。"));
        root.addView(wake);

        // ---- Agent ----
        LinearLayout agent = card();
        agent.addView(section("助手"));
        agent.addView(label("System Prompt"));
        promptField = field("");
        promptField.setText(SettingsStore.systemPrompt(this));
        promptField.setTextSize(13);
        promptField.setMinLines(3);
        promptField.setMaxLines(6);
        promptField.setGravity(Gravity.TOP | Gravity.START);
        agent.addView(promptField);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setPadding(0, dp(10), 0, 0);
        row1.addView(button("打开面板", COLOR_ACCENT, Color.WHITE,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        save();
                        startService(AgentService.ACTION_SHOW);
                        status.setText("面板已打开");
                    }
                }), new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        agent.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(8), 0, 0);
        row2.addView(button("停止面板", COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startService(AgentService.ACTION_HIDE);
                        status.setText("面板已停止");
                    }
                }), weight());
        row2.addView(button("清空会话", COLOR_FIELD, 0xFFFF9AA0,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startService(AgentService.ACTION_CLEAR);
                        status.setText("会话已清空");
                    }
                }), weight());
        agent.addView(row2);
        root.addView(agent);

        // ---- Debug ----
        LinearLayout debug = card();
        debug.addView(section("调试"));
        debug.addView(button("悬浮窗权限设置", COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName()));
                            startActivity(i);
                        } catch (Throwable t) {
                            Toast.makeText(MainActivity.this, "打开失败: " + t,
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                }));
        debug.addView(button("语音开始/停止", COLOR_FIELD, COLOR_TEXT,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Intent i = new Intent(CommandReceiver.ACTION_VOICE);
                        i.setPackage(getPackageName());
                        sendBroadcast(i);
                        status.setText("已发送语音切换");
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
        saveBar.addView(button("保存全部设置", COLOR_ACCENT, Color.WHITE,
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
        SettingsStore.setApiKey(this, keyField.getText().toString());
        String model = modelField.getText().toString().trim();
        SettingsStore.setModel(this, model);
        SettingsStore.setSystemPrompt(this, promptField.getText().toString().trim());
        SettingsStore.setTtsEnabled(this, ttsBox.isChecked());
        applyWake(false);
        Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, "麦克风已授权", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "没有麦克风权限，唤醒词无法使用",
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
                if (wakeStatus != null) wakeStatus.setText("唤醒词无效：" + error);
                Toast.makeText(this, "唤醒词无效：" + error, Toast.LENGTH_LONG).show();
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
        status.setText("模型: " + SettingsStore.model(this)
                + "  ·  思考 " + SettingsStore.thinkingLabel(this)
                + "  ·  TTS " + (system ? "讯飞" : "离线")
                + (SettingsStore.apiKey(this).isEmpty() ? "  ·  未设置 Key" : "  ·  Key 已设置"));
        if (ttsInfo != null) {
            ttsInfo.setText("引擎：" + (system
                    ? "讯飞语音引擎（系统）" : "sherpa-onnx 离线兜底"));
        }
        if (wakeStatus != null) {
            String state = WakeWordEngine.get(this).status();
            wakeStatus.setText("状态：" + state
                    + (hasMic() ? "" : "  ·  未授权麦克风"));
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

package com.picoxr.vragent;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.PowerManager;
import android.util.Log;

import com.k2fsa.sherpa.onnx.FeatureConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotter;
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig;
import com.k2fsa.sherpa.onnx.KeywordSpotterResult;
import com.k2fsa.sherpa.onnx.OnlineModelConfig;
import com.k2fsa.sherpa.onnx.OnlineStream;
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Always-on custom wake word using sherpa-onnx keyword spotting.
 *
 * <p>The bundled model is a small zipformer trained on WenetSpeech with
 * pinyin (initial + final) tokens. A user-typed Chinese wake word is converted
 * to pinyin with Android's ICU Han-Latin transliterator, split into
 * initial/final tokens and written to a sherpa keywords file at runtime, so
 * the wake word can be changed in Settings without rebuilding the APK.</p>
 *
 * <p>The engine owns the microphone only while idle. AgentOverlay pauses it
 * whenever voice recognition or an agent turn is active; TtsEngine playback
 * is also ignored to avoid the assistant waking itself.</p>
 */
public final class WakeWordEngine {

    private static final String TAG = "VrAgentWake";

    private static final int SAMPLE_RATE = 16000;
    private static final int CHUNK_SAMPLES = 1600; // 100 ms

    private static final String MODEL_DIR = "kws";
    private static final String ENCODER = "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx";
    private static final String DECODER = "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx";
    private static final String JOINER = "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx";
    private static final String TOKENS = "tokens.txt";
    private static final String KEYWORDS = "keywords.txt";

    private static final String[] MODEL_FILES = {ENCODER, DECODER, JOINER, TOKENS};
    private static final String VOWELS =
            "aeiouüāáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜêńňǹ";

    private static volatile WakeWordEngine sInstance;
    private static volatile Map<String, Boolean> sTokens;

    public interface Listener {
        void onWakeWord(String word);
    }

    private final Context context;
    private final Object lock = new Object();
    private final short[] pcm = new short[CHUNK_SAMPLES];
    private final PowerManager power;
    private final AudioManager audio;

    private volatile Listener listener;
    private volatile boolean wanted;
    private volatile boolean paused = true;
    private volatile boolean panelActive;
    private volatile boolean screenOn = true;
    private volatile boolean running = true;
    private volatile boolean listening;
    private volatile String status = "Disabled";

    private Thread thread;
    private volatile AudioRecord record;
    private KeywordSpotter spotter;
    private OnlineStream stream;
    private String activeWord;
    private boolean skippingTtsAudio;
    /** Cached pre-roll so a keyword's first syllable is not clipped. */
    private final float[][] preRoll = new float[3][];
    private int preRollPos;
    private int preRollFill;
    private boolean speechActive;
    private int silentAfterSpeech;
    private int idleChunks;
    private int silenceCheckCounter;
    private volatile boolean reloadSpotter;

    public static WakeWordEngine get(Context context) {
        WakeWordEngine e = sInstance;
        if (e == null) {
            synchronized (WakeWordEngine.class) {
                e = sInstance;
                if (e == null) {
                    e = new WakeWordEngine(context.getApplicationContext());
                    sInstance = e;
                }
            }
        }
        return e;
    }

    private WakeWordEngine(Context context) {
        this.context = context;
        this.power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        this.audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        this.status = t("未启用", "Disabled");
    }

    private String t(String zh, String en) {
        return Lang.t(context, zh, en);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public String status() {
        return status;
    }

    public boolean isListening() {
        return listening;
    }

    public String activeWord() {
        return activeWord == null ? "" : activeWord;
    }

    /** Re-read settings and (re)arm the listener. Safe from the main thread. */
    public void reload() {        ensureThread();
        wanted = SettingsStore.wakeEnabled(context);
        if (!wanted) {
            paused = true;
            releaseRecord();
            status = t("未启用", "Disabled");
            return;
        }
        if (!panelActive) {
            paused = true;
            releaseRecord();
            status = t("面板未打开", "Panel closed");
            return;
        }
        if (!screenOn) {
            paused = true;
            releaseRecord();
            status = t("屏幕已关闭", "Screen off");
            return;
        }
        if (!hasMicPermission()) {
            paused = true;
            releaseRecord();
            status = t("未授权麦克风", "Microphone not granted");
            return;
        }
        paused = false;
        status = listening ? t("监听中", "Listening") : t("启动中…", "Starting…");
    }

    /**
     * Force the wake loop to rebuild its model/stream. Used after companion
     * mode, which can leave the recogniser's audio/decoder state stale.
     */
    public void restart() {
        ensureThread();
        wanted = SettingsStore.wakeEnabled(context);
        reloadSpotter = true;
        paused = false;
        releaseRecord();
        status = wanted ? t("重启中…", "Restarting…") : t("未启用", "Disabled");
        Log.i(TAG, "wake restart requested");
    }

    private boolean gateOpen() {
        return wanted && screenOn && panelActive;
    }

    /** The floating panel is open: only then may the wake word listen. */
    public void setPanelActive(boolean active) {
        if (panelActive == active) return;
        panelActive = active;
        if (!active) {
            paused = true;
            releaseRecord();
            status = wanted ? t("面板未打开", "Panel closed") : t("未启用", "Disabled");
            Log.i(TAG, "panel closed -> wake paused");
        } else {
            Log.i(TAG, "panel open -> wake armed");
            reload();
        }
    }

    /** Screen/VR sleep: free the microphone immediately. */
    public void setScreenOn(boolean on) {
        if (screenOn == on) return;
        screenOn = on;
        if (!on) {
            paused = true;
            releaseRecord();
            if (wanted) status = t("屏幕已关闭", "Screen off");
            Log.i(TAG, "screen off -> wake paused");
        } else if (wanted && panelActive) {
            reload();
        }
    }

    /** Stop capturing while the agent is talking/listening. */
    public void setPaused(boolean value) {
        if (paused == value) return;
        if (value) {
            paused = true;
            releaseRecord();
            if (wanted && panelActive && screenOn) status = t("已暂停（对话中）", "Paused (in conversation)");
        } else {
            paused = false;
            reload();
        }
    }

    public void shutdown() {
        running = false;
        wanted = false;
        paused = true;
        releaseRecord();
        Thread t = thread;
        thread = null;
        if (t != null) t.interrupt();
    }

    private void ensureThread() {
        synchronized (lock) {
            if (thread != null && thread.isAlive()) return;
            running = true;
            thread = new Thread(new Runnable() {
                @Override public void run() {
                    loop();
                }
            }, "VrAgentWake");
            thread.start();
        }
    }

    private void loop() {
        Log.i(TAG, "wake loop started");
        try {
            while (running) {
                try {
                    if (reloadSpotter) {
                        reloadSpotter = false;
                        closeSpotter();
                        activeWord = null;
                        status = t("重启中…", "Restarting…");
                    }
                    if (power != null && !power.isInteractive()) {
                        // Polling only turns capture off. Turning it back on is
                        // driven by ACTION_SCREEN_ON / ACTION_USER_PRESENT, so a
                        // spurious isInteractive() reading cannot re-arm it.
                        setScreenOn(false);
                    }
                    if (!gateOpen() || paused) {
                        releaseRecord();
                        if (!wanted) status = t("未启用", "Disabled");
                        else if (!screenOn) status = t("屏幕已关闭", "Screen off");
                        else if (!panelActive) status = t("面板未打开", "Panel closed");
                        sleep(120);
                        continue;
                    }
                    if (!hasMicPermission()) {
                        status = t("未授权麦克风", "Microphone not granted");
                        releaseRecord();
                        sleep(800);
                        continue;
                    }
                    String word = SettingsStore.wakeWord(context);
                    if (spotter == null || !word.equals(activeWord)) {
                        if (!initSpotter(word)) {
                            releaseRecord();
                            sleep(2000);
                            continue;
                        }
                    }
                    // The user may have entered companion mode/TTS while the
                    // model was loading; honor the pause before opening the mic.
                    if (!gateOpen() || paused) {
                        releaseRecord();
                        sleep(120);
                        continue;
                    }
                    if (record == null) {
                        String other = otherRecorderPackage();
                        if (other != null) {
                            status = t("麦克风被 ", "Microphone used by ") + other
                                    + t(" 占用", "");
                            sleep(1200);
                            continue;
                        }
                        if (!openRecord()) {
                            status = t("麦克风打开失败", "Failed to open microphone");
                            sleep(1200);
                            continue;
                        }
                        resetStream();
                        skippingTtsAudio = false;
                        status = t("监听中", "Listening");
                        listening = true;
                        Log.i(TAG, "listening for " + activeWord);
                    }

                    if (TtsEngine.get(context).isSpeaking()) {
                        if (!skippingTtsAudio) {
                            skippingTtsAudio = true;
                            resetStream();
                        }
                        sleep(80);
                        continue;
                    }
                    if (skippingTtsAudio) {
                        skippingTtsAudio = false;
                        resetStream();
                    }

                    AudioRecord r = record;
                    if (r == null) continue;
                    if ((++silenceCheckCounter % 10) == 0) {
                        if (isSilenced(r)) {
                            Log.i(TAG, "mic silenced by another app -> release");
                            status = t("麦克风被其他应用占用", "Microphone is used by another app");
                            releaseRecord();
                            sleep(1000);
                            continue;
                        }
                        String other = otherRecorderPackage();
                        if (other != null) {
                            Log.i(TAG, "yielding mic to " + other);
                            status = t("麦克风被 ", "Microphone used by ") + other
                                    + t(" 占用", "");
                            releaseRecord();
                            sleep(1000);
                            continue;
                        }
                    }
                    int n = r.read(pcm, 0, pcm.length);
                    if (n <= 0) {
                        if (n == AudioRecord.ERROR_DEAD_OBJECT
                                || n == AudioRecord.ERROR_INVALID_OPERATION) {
                            releaseRecord();
                        }
                        sleep(50);
                        continue;
                    }
                    float[] samples = new float[n];
                    float energy = 0f;
                    for (int i = 0; i < n; i++) {
                        samples[i] = pcm[i] / 32768f;
                        energy += samples[i] * samples[i];
                    }
                    float rms = (float) Math.sqrt(energy / Math.max(1, n));
                    handleChunk(samples, rms);
                } catch (Throwable t) {
                    Log.e(TAG, "wake loop error", t);
                    status = Lang.t(context, "监听异常: ", "Monitor error: ")
                            + t.getMessage();
                    releaseRecord();
                    sleep(1000);
                }
            }
        } finally {
            closeResources();
            Log.i(TAG, "wake loop stopped");
        }
    }

    private void process(float[] samples) {
        KeywordSpotter k = spotter;
        OnlineStream s = stream;
        if (k == null || s == null) return;
        s.acceptWaveform(samples, SAMPLE_RATE);
        while (k.isReady(s)) {
            k.decode(s);
            KeywordSpotterResult r = k.getResult(s);
            String keyword = r.getKeyword();
            if (keyword != null && !keyword.trim().isEmpty()) {
                k.reset(s);
                onDetected(keyword.trim());
                return;
            }
        }
    }

    /**
     * Energy gate: skip feature extraction/model work while the mic is quiet.
     * This cuts idle CPU from ~20% of one core to almost nothing.
     */
    private void handleChunk(float[] samples, float rms) {
        boolean voiced = rms >= 0.0035f;
        if (voiced) {
            if (!speechActive) {
                speechActive = true;
                // Replay the last ~300 ms so the first syllable is not clipped.
                int start = preRollFill < preRoll.length ? 0 : preRollPos;
                int count = preRollFill;
                for (int i = 0; i < count; i++) {
                    float[] c = preRoll[(start + i) % preRoll.length];
                    if (c != null) process(c);
                }
                preRollFill = 0;
                Log.d(TAG, "speech start (idle chunks=" + idleChunks + ")");
            }
            silentAfterSpeech = 0;
            process(samples);
        } else if (speechActive) {
            // Keep feeding a short tail so a keyword ending in silence is scored.
            if (++silentAfterSpeech <= 5) {
                process(samples);
            } else {
                speechActive = false;
                silentAfterSpeech = 0;
                resetStream();
                Log.d(TAG, "speech end");
            }
        } else {
            preRoll[preRollPos] = samples;
            preRollPos = (preRollPos + 1) % preRoll.length;
            if (preRollFill < preRoll.length) preRollFill++;
            idleChunks++;
        }
    }

    private void onDetected(String keyword) {
        Log.i(TAG, "wake word detected: " + keyword);
        paused = true;
        listening = false;
        status = t("已唤醒", "Wake word detected");
        releaseRecord();
        TtsEngine.get(context).stop();
        Listener l = listener;
        if (l != null) l.onWakeWord(keyword);
    }

    private boolean initSpotter(String word) {
        closeSpotter();
        try {
            ensureModelFiles();
            String keywordLine = buildKeywordLine(word, tokens(context));
            if (keywordLine == null) {
                throw new IllegalArgumentException(Lang.t(context,
                        "唤醒词为空", "Wake word is empty"));
            }
            File kw = new File(modelDir(), KEYWORDS);
            writeText(kw, keywordLine + "\n");
            spotter = createSpotter();
            stream = spotter.createStream("");
            activeWord = word;
            status = t("监听中", "Listening");
            Log.i(TAG, "keyword line: " + keywordLine);
            return true;
        } catch (Throwable err) {
            activeWord = null;
            status = Lang.t(context, "唤醒词无效: ", "Invalid wake word: ")
                    + Lang.localizeError(context, shortMessage(err));
            Log.e(TAG, "init wake word failed: " + word, err);
            return false;
        }
    }

    private KeywordSpotter createSpotter() {
        File d = modelDir();
        FeatureConfig feat = new FeatureConfig();
        feat.setSampleRate(SAMPLE_RATE);
        feat.setFeatureDim(80);
        feat.setDither(0f);

        OnlineTransducerModelConfig tr = new OnlineTransducerModelConfig();
        tr.setEncoder(new File(d, ENCODER).getAbsolutePath());
        tr.setDecoder(new File(d, DECODER).getAbsolutePath());
        tr.setJoiner(new File(d, JOINER).getAbsolutePath());

        OnlineModelConfig model = new OnlineModelConfig();
        model.setTransducer(tr);
        model.setTokens(new File(d, TOKENS).getAbsolutePath());
        model.setNumThreads(1);
        model.setDebug(false);
        model.setProvider("cpu");

        KeywordSpotterConfig cfg = new KeywordSpotterConfig();
        cfg.setFeatConfig(feat);
        cfg.setModelConfig(model);
        cfg.setMaxActivePaths(4);
        cfg.setKeywordsFile(new File(d, KEYWORDS).getAbsolutePath());
        cfg.setKeywordsScore(1.0f);
        cfg.setKeywordsThreshold(0.25f);
        cfg.setNumTrailingBlanks(1);
        // Absolute paths on internal storage: use a null AssetManager, as in TtsEngine.
        return new KeywordSpotter(null, cfg);
    }

    /** True when the system muted our capture because another app has the mic. */
    private boolean isSilenced(AudioRecord r) {
        try {
            AudioRecordingConfiguration c = r.getActiveRecordingConfiguration();
            return c != null && c.isClientSilenced();
        } catch (Throwable t) {
            return false;
        }
    }

    /** "其他应用" while another recorder owns/uses the mic, otherwise null. */
    private String otherRecorderPackage() {
        if (audio == null) return null;
        try {
            List<AudioRecordingConfiguration> configs = audio.getActiveRecordingConfigurations();
            if (configs == null) return null;
            AudioRecord self = record;
            int selfSession = -1;
            if (self != null) {
                try { selfSession = self.getAudioSessionId(); } catch (Throwable ignored) { }
            }
            int others = 0;
            for (AudioRecordingConfiguration c : configs) {
                // REMOTE_SUBMIX clients are playback taps, not mic users.
                if (c.getClientAudioSource() == MediaRecorder.AudioSource.REMOTE_SUBMIX) continue;
                if (selfSession >= 0 && c.getClientAudioSessionId() == selfSession) continue;
                others++;
            }
            if (others > 0) return t("其他应用", "another app");
        } catch (Throwable t) {
            Log.w(TAG, "active recordings query failed", t);
        }
        return null;
    }

    private boolean openRecord() {        releaseRecord();
        try {
            int min = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int buf = Math.max(min, SAMPLE_RATE / 5 * 2);
            AudioRecord r = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(buf)
                    .build();
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                try { r.release(); } catch (Throwable ignored) { }
                return false;
            }
            r.startRecording();
            if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                try { r.stop(); } catch (Throwable ignored) { }
                try { r.release(); } catch (Throwable ignored) { }
                return false;
            }
            record = r;
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "open mic failed", t);
            return false;
        }
    }

    private void releaseRecord() {
        AudioRecord r;
        synchronized (lock) {
            r = record;
            record = null;
            listening = false;
        }
        if (r == null) return;
        try { r.stop(); } catch (Throwable ignored) { }
        try { r.release(); } catch (Throwable ignored) { }
    }

    private void resetStream() {
        try {
            if (spotter != null && stream != null) spotter.reset(stream);
        } catch (Throwable t) {
            Log.w(TAG, "reset stream failed", t);
        }
    }

    private void closeSpotter() {
        OnlineStream s = stream;
        stream = null;
        if (s != null) {
            try { s.release(); } catch (Throwable ignored) { }
        }
        KeywordSpotter k = spotter;
        spotter = null;
        if (k != null) {
            try { k.release(); } catch (Throwable ignored) { }
        }
    }

    private void closeResources() {
        releaseRecord();
        closeSpotter();
        listening = false;
    }

    private boolean hasMicPermission() {
        return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private File modelDir() {
        return new File(context.getFilesDir(), MODEL_DIR);
    }

    private void ensureModelFiles() throws IOException {
        File dir = modelDir();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("无法创建模型目录");
        }
        for (String name : MODEL_FILES) {
            File out = new File(dir, name);
            if (out.exists() && out.length() > 0) continue;
            InputStream in = context.getAssets().open(MODEL_DIR + "/" + name);
            OutputStream os = new FileOutputStream(out);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                os.flush();
            } finally {
                try { in.close(); } catch (Throwable ignored) { }
                try { os.close(); } catch (Throwable ignored) { }
            }
            Log.i(TAG, "copied model " + name + " (" + out.length() + " B)");
        }
    }

    private static void writeText(File f, String text) throws IOException {
        OutputStream os = new FileOutputStream(f);
        try {
            os.write(text.getBytes(StandardCharsets.UTF_8));
            os.flush();
        } finally {
            try { os.close(); } catch (Throwable ignored) { }
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    private static String shortMessage(Throwable t) {
        String m = t.getMessage();
        if (m == null || m.isEmpty()) m = t.getClass().getSimpleName();
        if (m.length() > 80) m = m.substring(0, 80) + "…";
        return m;
    }

    // ---------------- keyword generation ----------------

    /** Returns null if the wake word is supported, otherwise a user-facing error. */
    public static String validateWord(Context context, String word) {
        if (word == null || word.trim().isEmpty()) {
            return Lang.t(context, "请输入唤醒词", "Enter a wake word");
        }
        try {
            String line = buildKeywordLine(word.trim(), tokens(context));
            if (line == null || line.isEmpty()) {
                return Lang.t(context, "唤醒词无法转换", "Cannot convert wake word");
            }
            return null;
        } catch (Throwable t) {
            return Lang.localizeError(context, shortMessage(t));
        }
    }

    /**
     * Convert a user wake word to a sherpa keywords line, e.g.
     * "你好御坂" -> "n ǐ h ǎo y ù b ǎn @你好御坂".
     */
    static String buildKeywordLine(String raw, Map<String, Boolean> tokens) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) return null;
        String pinyin;
        try {
            pinyin = android.icu.text.Transliterator
                    .getInstance("Han-Latin").transliterate(text);
        } catch (Throwable t) {
            pinyin = text;
        }
        String[] pieces = pinyin.trim().split("\\s+");
        List<String> out = new ArrayList<String>();
        for (String piece : pieces) {
            piece = piece.replaceAll("[^\\p{L}]", "");
            if (piece.isEmpty()) continue;
            if (isAsciiLetters(piece)) {
                for (int i = 0; i < piece.length(); i++) {
                    String tok = String.valueOf(Character.toUpperCase(piece.charAt(i)));
                    if (!tokens.containsKey(tok)) {
                        throw new IllegalArgumentException("字母 " + tok + " 不受支持");
                    }
                    out.add(tok);
                }
                continue;
            }
            int vi = firstVowel(piece);
            if (vi < 0) throw new IllegalArgumentException("无法转为拼音: " + piece);
            String initial = vi == 0 ? "" : piece.substring(0, vi);
            String finals = piece.substring(vi);
            if (!initial.isEmpty() && !tokens.containsKey(initial)) {
                throw new IllegalArgumentException("不支持的拼音声母: " + initial);
            }
            if (!tokens.containsKey(finals)) {
                throw new IllegalArgumentException("不支持的拼音韵母: " + finals);
            }
            if (!initial.isEmpty()) out.add(initial);
            out.add(finals);
        }
        if (out.isEmpty()) return null;
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) line.append(' ');
            line.append(out.get(i));
        }
        String display = text.replace('\n', '_').replace('\r', '_')
                .replace(' ', '_').replace('\t', '_');
        line.append(" @").append(display);
        return line.toString();
    }

    private static boolean isAsciiLetters(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) return false;
        }
        return true;
    }

    private static int firstVowel(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (VOWELS.indexOf(s.charAt(i)) >= 0) return i;
        }
        return -1;
    }

    private static Map<String, Boolean> tokens(Context context) throws IOException {
        Map<String, Boolean> cached = sTokens;
        if (cached != null) return cached;
        synchronized (WakeWordEngine.class) {
            if (sTokens != null) return sTokens;
            InputStream in = context.getAssets().open(MODEL_DIR + "/" + TOKENS);
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
            Map<String, Boolean> map = new HashMap<String, Boolean>();
            String line;
            while ((line = r.readLine()) != null) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                int sp = t.indexOf(' ');
                map.put(sp > 0 ? t.substring(0, sp) : t, Boolean.TRUE);
            }
            r.close();
            sTokens = map;
            return map;
        }
    }
}

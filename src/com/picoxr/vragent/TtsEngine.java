package com.picoxr.vragent;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Log;

import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsPocketModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsZipVoiceModelConfig;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Offline TTS using sherpa-onnx.
 *
 * <p>Two engines are used so that Chinese stays fast and English is really
 * spoken:</p>
 * <ul>
 *   <li>Chinese: {@code matcha-icefall-zh-en} (Matcha, 16 kHz, fast).</li>
 *   <li>English: {@code vits-melo-tts-zh_en} (VITS, 44.1 kHz, ~119k English
 *       words in its lexicon).</li>
 * </ul>
 *
 * <p>Replies are split into Chinese/English runs; each run is synthesised by
 * the matching engine and played in order, so a mostly-Chinese answer does
 * not pay the slow VITS cost and English words are not dropped.</p>
 *
 * <p>Fallbacks: MeloTTS for everything (if Matcha is missing) or the
 * Chinese-only Piper voice.</p>
 */
public final class TtsEngine {

    private static final String TAG = "VrAgentTts";
    private static final String MATCHA_DIR = "matcha-icefall-zh-en";
    private static final String MELO_DIR = "vits-melo-tts-zh_en";
    private static final String PIPER_DIR = "vits-piper-zh_CN-xiao_ya-medium";
    /** Installed system TTS engine (iFlytek, offline zh/en). */
    public static final String SYSTEM_ENGINE = "com.iflytek.speechsuite";
    private static final int THREADS = 4;

    private static volatile TtsEngine sInstance;

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CountDownLatch initDone = new CountDownLatch(1);
    private volatile TextToSpeech systemTts;
    private volatile boolean systemReady;
    private volatile OfflineTts ttsZh;
    private volatile OfflineTts ttsEn;
    /** Bumped on every speak/stop so an in-flight synthesis aborts. */
    private volatile int speakSeq;
    private volatile AudioTrack track;
    /** Approximate end of audible TTS; used to keep wake-word capture quiet. */
    private volatile long speakingUntil;

    public static TtsEngine get(Context context) {
        TtsEngine e = sInstance;
        if (e == null) {
            synchronized (TtsEngine.class) {
                e = sInstance;
                if (e == null) {
                    e = new TtsEngine(context.getApplicationContext());
                    sInstance = e;
                }
            }
        }
        return e;
    }

    private TtsEngine(Context context) {
        this.context = context;
        main.post(new Runnable() {
            @Override
            public void run() {
                initSystemTts();
            }
        });
    }

    /** Prefer an installed offline TTS engine; fall back to sherpa-onnx. */
    private void initSystemTts() {
        boolean installed = false;
        try {
            context.getPackageManager().getPackageInfo(SYSTEM_ENGINE, 0);
            installed = true;
        } catch (Throwable ignored) { }
        Log.i(TAG, "trying system TTS engine "
                + (installed ? SYSTEM_ENGINE : "<default>"));
        try {
            TextToSpeech.OnInitListener listener = new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    TextToSpeech t = systemTts;
                    if (status == TextToSpeech.SUCCESS && t != null) {
                        int r = t.setLanguage(Locale.CHINA);
                        systemReady = r != TextToSpeech.LANG_MISSING_DATA
                                && r != TextToSpeech.LANG_NOT_SUPPORTED;
                        Log.i(TAG, "system TTS init status=" + status
                                + " setLanguage=" + r + " ready=" + systemReady);
                    } else {
                        Log.w(TAG, "system TTS init failed status=" + status);
                    }
                    if (!systemReady) initFallback();
                    initDone.countDown();
                }
            };
            systemTts = installed
                    ? new TextToSpeech(context, listener, SYSTEM_ENGINE)
                    : new TextToSpeech(context, listener);
        } catch (Throwable t) {
            Log.e(TAG, "system TTS create failed", t);
            initFallback();
            initDone.countDown();
        }
    }

    /** True when an installed system TTS engine is used instead of sherpa. */
    public boolean isSystemEngine() {
        return systemReady;
    }

    private void initFallback() {
        // A separate thread (not the playback executor) so a queued speak()
        // waiting on initDone cannot deadlock the build.
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    buildEngines();
                    Log.i(TAG, "engine ready zh=" + (ttsZh != null)
                            + " en=" + (ttsEn != null));
                } catch (Throwable t) {
                    Log.e(TAG, "engine init failed", t);
                } finally {
                    initDone.countDown();
                }
            }
        }, "VrAgentTtsInit").start();
    }

    private void buildEngines() {
        File base = context.getExternalFilesDir("tts");
        File matchaDir = new File(base, MATCHA_DIR);
        File matchaModel = new File(matchaDir, "model-steps-3.onnx");
        File matchaVocoder = new File(matchaDir, "vocos-16khz-univ.onnx");
        File meloDir = new File(base, MELO_DIR);
        File meloModel = new File(meloDir, "model.int8.onnx");
        if (!meloModel.exists()) meloModel = new File(meloDir, "model.onnx");
        File piperDir = new File(base, PIPER_DIR);
        File piperModel = new File(piperDir, "zh_CN-xiao_ya-medium.onnx");

        if (matchaModel.exists() && matchaVocoder.exists()) {
            ttsZh = buildMatcha(matchaDir, matchaModel, matchaVocoder);
            String model = matchaModel.getAbsolutePath();
            Log.i(TAG, "zh model=" + model + " (matcha)");
            if (meloModel.exists()) {
                ttsEn = buildMelo(meloDir, meloModel);
                Log.i(TAG, "en model=" + meloModel.getAbsolutePath() + " (melo)");
            }
        } else if (meloModel.exists()) {
            ttsZh = buildMelo(meloDir, meloModel);
            Log.i(TAG, "model=" + meloModel.getAbsolutePath()
                    + " (melo zh_en, single engine)");
        } else {
            ttsZh = buildPiper(piperDir, piperModel);
            Log.i(TAG, "model=" + piperModel.getAbsolutePath()
                    + " exists=" + piperModel.exists() + " (piper fallback)");
        }
    }

    private OfflineTts buildMatcha(File dir, File model, File vocoder) {
        OfflineTtsMatchaModelConfig matcha = new OfflineTtsMatchaModelConfig(
                model.getAbsolutePath(),
                vocoder.getAbsolutePath(),
                new File(dir, "lexicon.txt").getAbsolutePath(),
                new File(dir, "tokens.txt").getAbsolutePath(),
                new File(dir, "espeak-ng-data").getAbsolutePath(),
                "",
                1.0f, 1.0f);
        return create(matcha, new OfflineTtsVitsModelConfig(), "");
    }

    private OfflineTts buildMelo(File dir, File model) {
        OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig(
                model.getAbsolutePath(),
                new File(dir, "lexicon.txt").getAbsolutePath(),
                new File(dir, "tokens.txt").getAbsolutePath(),
                "",
                new File(dir, "dict").getAbsolutePath(),
                0.667f, 0.8f, 1.0f);
        return create(new OfflineTtsMatchaModelConfig(), vits, "");
    }

    private OfflineTts buildPiper(File dir, File model) {
        String rules = new File(dir, "phone.fst").getAbsolutePath()
                + "," + new File(dir, "date.fst").getAbsolutePath()
                + "," + new File(dir, "number.fst").getAbsolutePath();
        OfflineTtsVitsModelConfig vits = new OfflineTtsVitsModelConfig(
                model.getAbsolutePath(),
                new File(dir, "lexicon.txt").getAbsolutePath(),
                new File(dir, "tokens.txt").getAbsolutePath(),
                "", "",
                0.667f, 0.8f, 1.0f);
        return create(new OfflineTtsMatchaModelConfig(), vits, rules);
    }

    private OfflineTts create(OfflineTtsMatchaModelConfig matcha,
                              OfflineTtsVitsModelConfig vits,
                              String rules) {
        OfflineTtsModelConfig modelConfig = new OfflineTtsModelConfig(
                vits,
                matcha,
                new OfflineTtsKokoroModelConfig(),
                new OfflineTtsZipVoiceModelConfig(),
                new OfflineTtsKittenModelConfig(),
                new OfflineTtsPocketModelConfig(),
                new OfflineTtsSupertonicModelConfig(),
                THREADS, false, "cpu");
        OfflineTtsConfig config = new OfflineTtsConfig(
                modelConfig, rules, "", 1, 0.2f);
        // Absolute paths on external storage: sherpa-onnx requires a null
        // AssetManager (see file-utils.cc / issue #2562).
        return new OfflineTts(null, config);
    }

    /**
     * Queue a phrase; returns immediately. Replaces the current playback.
     * Chinese and English runs go to different engines; long runs are split
     * into sentence chunks so the first sentence starts sooner.
     */
    public void speak(final String text, final float speed) {
        if (text == null || text.length() == 0) return;
        stop();
        markSpeaking(text, speed);
        final int seq = ++speakSeq;
        if (systemReady) {
            speakSystem(text, speed, seq);
            return;
        }
        final List<Segment> segments = splitByLanguage(text);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    initDone.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) { }
                if (seq != speakSeq) return;
                if (systemReady) {
                    speakSystem(text, speed, seq);
                    return;
                }
                try {
                    Log.i(TAG, "sherpa speak text=" + text);
                    for (Segment seg : segments) {
                        if (seq != speakSeq) return;
                        OfflineTts engine = (seg.english && ttsEn != null)
                                ? ttsEn : ttsZh;
                        if (engine == null) {
                            Log.e(TAG, "engine not ready");
                            return;
                        }
                        for (String chunk : splitSentences(seg.text)) {
                            if (seq != speakSeq) return;
                            synthAndPlay(engine, chunk, speed, seq);
                        }
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "speak failed", t);
                }
            }
        });
    }

    private void speakSystem(final String text, final float speed, final int seq) {
        main.post(new Runnable() {
            @Override
            public void run() {
                TextToSpeech t = systemTts;
                if (t == null || seq != speakSeq) return;
                try {
                    t.setSpeechRate(speed);
                } catch (Throwable ignored) { }
                Bundle params = new Bundle();
                params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,
                        SettingsStore.ttsVolume(context));
                int r = t.speak(text, TextToSpeech.QUEUE_FLUSH, params,
                        "vragent-" + seq);
                Log.i(TAG, "system speak text=" + text + " result=" + r);
            }
        });
    }

    private void synthAndPlay(OfflineTts engine, String text, float speed, int seq) {
        long start = System.currentTimeMillis();
        GeneratedAudio audio = engine.generate(text, 0, speed);
        long elapsed = System.currentTimeMillis() - start;
        float[] samples = audio.getSamples();
        int sampleRate = audio.getSampleRate();
        if (samples == null || samples.length == 0) {
            Log.w(TAG, "empty audio chunk=" + text);
            return;
        }
        float duration = samples.length / (float) sampleRate;
        Log.i(TAG, "generated text=" + text + " samples=" + samples.length
                + " rate=" + sampleRate + " dur=" + duration
                + " elapsedMs=" + elapsed
                + " rtf=" + (elapsed / 1000f / duration));
        if (seq != speakSeq) return;
        try {
            play(samples, sampleRate, seq);
        } catch (Throwable t) {
            Log.e(TAG, "play failed", t);
        }
    }

    public void stop() {
        speakingUntil = 0;
        speakSeq++;
        TextToSpeech st = systemTts;
        if (st != null) {
            try { st.stop(); } catch (Throwable ignored) { }
        }
        AudioTrack t = track;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                t.stop();
            } catch (Throwable ignored) { }
            try {
                t.release();
            } catch (Throwable ignored) { }
            track = null;
        }
    }

    private static final class Segment {
        final String text;
        final boolean english;

        Segment(String text, boolean english) {
            this.text = text;
            this.english = english;
        }
    }

    /** Split into runs of Chinese vs. Latin/English characters. */
    private static List<Segment> splitByLanguage(String text) {
        List<Segment> out = new ArrayList<Segment>();
        StringBuilder cur = new StringBuilder();
        Boolean curEn = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            Boolean en;
            if (isCjk(c)) {
                en = Boolean.FALSE;
            } else if (isLatin(c)) {
                en = Boolean.TRUE;
            } else {
                // Punctuation and spaces stay with the current run.
                cur.append(c);
                continue;
            }
            if (curEn != null && !curEn.equals(en)) {
                addSegment(out, cur.toString(), curEn);
                cur.setLength(0);
            }
            curEn = en;
            cur.append(c);
        }
        if (cur.length() > 0) {
            addSegment(out, cur.toString(), curEn == null ? Boolean.FALSE : curEn);
        }
        return out;
    }

    private static void addSegment(List<Segment> out, String s, Boolean en) {
        String t = s.trim();
        if (!t.isEmpty()) out.add(new Segment(t, en != null && en));
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0xF900 && c <= 0xFAFF);
    }

    private static boolean isLatin(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9');
    }

    /**
     * Split at sentence punctuation and merge short pieces into chunks of at
     * most ~60 chars.
     */
    private static List<String> splitSentences(String text) {
        List<String> raw = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            cur.append(c);
            boolean end = c == '。' || c == '！' || c == '？' || c == '；'
                    || c == '!' || c == '?' || c == ';' || c == '\n';
            if (!end && c == '.' && (i + 1 >= text.length()
                    || Character.isWhitespace(text.charAt(i + 1)))) {
                end = true;
            }
            if (end) {
                String s = cur.toString().trim();
                if (!s.isEmpty()) raw.add(s);
                cur.setLength(0);
            }
        }
        String tail = cur.toString().trim();
        if (!tail.isEmpty()) raw.add(tail);

        List<String> out = new ArrayList<String>();
        StringBuilder merged = new StringBuilder();
        for (String s : raw) {
            if (merged.length() > 0 && merged.length() + s.length() > 60) {
                out.add(merged.toString());
                merged.setLength(0);
            }
            merged.append(s);
        }
        if (merged.length() > 0) out.add(merged.toString());
        return out;
    }

    /** True while TTS is (approximately) audible; wake-word mic is ignored. */
    public boolean isSpeaking() {
        return speakingUntil > android.os.SystemClock.uptimeMillis();
    }

    private void markSpeaking(String text, float speed) {
        float rate = speed < 0.5f ? 0.5f : speed;
        long ms = (long) (text.length() * 300 / rate) + 3000L;
        if (ms < 3000L) ms = 3000L;
        if (ms > 300000L) ms = 300000L;
        speakingUntil = android.os.SystemClock.uptimeMillis() + ms;
    }

    private void play(float[] samples, int sampleRate, int seq) throws Exception {
        short[] pcm = new short[samples.length];
        for (int i = 0; i < samples.length; i++) {
            float v = samples[i];
            if (v > 1f) v = 1f;
            if (v < -1f) v = -1f;
            pcm[i] = (short) (v * 32767f);
        }
        int minBuf = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT);
        long audioMs = pcm.length * 1000L / Math.max(1, sampleRate);
        speakingUntil = Math.max(speakingUntil,
                android.os.SystemClock.uptimeMillis() + audioMs + 300);
        int bufSize = Math.max(minBuf, 8192);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANT)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(bufSize)
                .build();
        track = t;
        try {
            t.setVolume(SettingsStore.ttsVolume(context));
        } catch (Throwable ignored) { }
        t.play();
        int offset = 0;
        while (offset < pcm.length && seq == speakSeq) {
            int n = Math.min(4096, pcm.length - offset);
            int wrote = t.write(pcm, offset, n);
            if (wrote <= 0) break;
            offset += wrote;
        }
        if (seq == speakSeq) {
            // Let the last buffer drain.
            Thread.sleep(150);
        }
        try {
            t.stop();
        } catch (Throwable ignored) { }
        t.release();
        if (track == t) track = null;
    }

    public void shutdown() {
        stop();
        TextToSpeech st = systemTts;
        systemTts = null;
        if (st != null) {
            try { st.shutdown(); } catch (Throwable ignored) { }
        }
        OfflineTts zh = ttsZh;
        OfflineTts en = ttsEn;
        ttsZh = null;
        ttsEn = null;
        if (zh != null) {
            try { zh.release(); } catch (Throwable ignored) { }
        }
        if (en != null) {
            try { en.release(); } catch (Throwable ignored) { }
        }
        executor.shutdownNow();
    }
}

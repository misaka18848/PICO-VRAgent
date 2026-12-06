package com.picoxr.vragent;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

/**
 * Tiny local VAD used by companion mode's data-saving option. It only answers
 * "did the user start speaking?", then the IME takes over for recognition.
 */
public final class VoiceGate {

    private static final String TAG = "VrAgentGate";
    private static final int SAMPLE_RATE = 16000;
    private static final int CHUNK = 1600;

    public interface Listener {
        void onSpeechStart();
    }

    private final Context context;
    private final Listener listener;
    private volatile boolean running;
    private volatile int generation;
    private Thread thread;
    private AudioRecord record;

    public VoiceGate(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        if (running) return;
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) return;
        running = true;
        final int gen = ++generation;
        thread = new Thread(new Runnable() {
            @Override public void run() { loop(gen); }
        }, "VrAgentGate");
        thread.start();
        Log.i(TAG, "gate started");
    }

    public void stop() {
        running = false;
        generation++;
        release();
        thread = null;
        Log.i(TAG, "gate stopped");
    }

    private void loop(int gen) {
        short[] pcm = new short[CHUNK];
        boolean fired = false;
        while (running && gen == generation) {
            try {
                if (record == null) {
                    if (!open()) {
                        sleep(600);
                        continue;
                    }
                }
                int n = record.read(pcm, 0, pcm.length);
                if (n <= 0) {
                    release();
                    sleep(200);
                    continue;
                }
                double energy = 0;
                for (int i = 0; i < n; i++) {
                    double v = pcm[i] / 32768.0;
                    energy += v * v;
                }
                double rms = Math.sqrt(energy / Math.max(1, n));
                if (!fired && rms >= 0.0035) {
                    fired = true;
                    Log.i(TAG, "speech onset rms=" + rms);
                    if (listener != null) listener.onSpeechStart();
                }
            } catch (Throwable t) {
                Log.e(TAG, "gate loop error", t);
                release();
                sleep(500);
            }
        }
        release();
    }

    private boolean open() {
        try {
            int min = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            AudioRecord r = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(min, 6400))
                    .build();
            if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                try { r.release(); } catch (Throwable ignored) { }
                return false;
            }
            r.startRecording();
            record = r;
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "gate open failed", t);
            return false;
        }
    }

    private void release() {
        AudioRecord r = record;
        record = null;
        if (r == null) return;
        try { r.stop(); } catch (Throwable ignored) { }
        try { r.release(); } catch (Throwable ignored) { }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

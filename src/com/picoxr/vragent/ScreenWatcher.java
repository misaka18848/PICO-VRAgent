package com.picoxr.vragent;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayDeque;

/**
 * Local visual watcher for companion mode.
 *
 * <p>Captures the system screenshot view (monocular wide-angle 1920x1920,
 * same as the headset screenshot button) at a model-controlled rate (max
 * 1 fps), computes a cheap change score, and emits a high-resolution frame
 * when the scene changes significantly. Head motion (gyroscope) suppresses
 * false "scene changes". All images are transient and deleted immediately.</p>
 */
public final class ScreenWatcher {

    private static final String TAG = "VrAgentScreen";
    private static final int RING = 4;

    public interface Listener {
        void onLargeChange(String lowB64, String highB64, long at);
        void onUnavailable(String reason);
    }

    private static final class Frame {
        final long at;
        final String b64;
        Frame(long at, String b64) { this.at = at; this.b64 = b64; }
    }

    private final Context context;
    private final Listener listener;
    private final ArrayDeque<Frame> ring = new ArrayDeque<Frame>();

    private volatile boolean running;
    private volatile int generation;
    private volatile boolean capturePaused;
    private volatile boolean diffPaused;
    private volatile float checkFps = 0.5f;
    private volatile float sensitivity = 0.5f;
    private volatile int highWidth = 960;
    private volatile int lowWidth = 480;

    private volatile String lastHigh;
    private volatile long lastHighAt;

    private Thread thread;
    private int[] prevGray;
    private int settleFrames;
    private int blackCount;

    private SensorManager sensorManager;
    private Sensor gyro;
    private volatile boolean hasGyro;
    private volatile long lastMotionAt;

    private final SensorEventListener gyroListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            float x = event.values[0];
            float y = event.values[1];
            float z = event.values[2];
            float speed = (float) Math.sqrt(x * x + y * y + z * z);
            if (speed > 0.35f) lastMotionAt = SystemClock.uptimeMillis();
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    public ScreenWatcher(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    public void start() {
        if (running) return;
        running = true;
        final int gen = ++generation;
        registerGyro();
        thread = new Thread(new Runnable() {
            @Override public void run() { loop(gen); }
        }, "VrAgentScreen");
        thread.start();
        Log.i(TAG, "screen watcher started");
    }

    public void stop() {
        running = false;
        generation++;
        thread = null;
        unregisterGyro();
        synchronized (ring) {
            ring.clear();
        }
        lastHigh = null;
        lastHighAt = 0;
        Log.i(TAG, "screen watcher stopped");
    }

    public void setCapturePaused(boolean paused) {
        capturePaused = paused;
    }

    public void setDiffPaused(boolean paused) {
        diffPaused = paused;
        if (paused) {
            prevGray = null;
            settleFrames = 1;
        }
    }

    public void setPolicy(float checkFps, float sensitivity, int highWidth) {
        if (checkFps < 0.05f) checkFps = 0.05f;
        if (checkFps > 1f) checkFps = 1f;
        this.checkFps = checkFps;
        this.sensitivity = sensitivity;
        this.highWidth = highWidth;
        this.lowWidth = Math.max(320, highWidth / 2);
    }

    public String frameAtOrBefore(long time) {
        synchronized (ring) {
            Frame best = null;
            for (Frame f : ring) {
                if (f.at <= time && (best == null || f.at > best.at)) best = f;
            }
            if (best == null && !ring.isEmpty()) best = ring.peekFirst();
            return best == null ? null : best.b64;
        }
    }

    public String lastHigh() { return lastHigh; }
    public long lastHighAt() { return lastHighAt; }

    private void loop(int gen) {
        while (running && gen == generation) {
            long started = System.currentTimeMillis();
            try {
                if (capturePaused) {
                    sleep(100);
                    continue;
                }
                Bitmap full = capture();
                if (full == null) {
                    sleep(500);
                    continue;
                }
                boolean cropped = false;
                Bitmap src = full;
                if (full.getWidth() >= full.getHeight() * 1.8) {
                    src = Bitmap.createBitmap(full, 0, 0, full.getHeight(), full.getHeight());
                    cropped = true;
                }
                Bitmap low = scale(src, lowWidth);
                Bitmap high = scale(src, highWidth);
                String lowB64 = encode(low, 68);
                if (lowB64 != null) {
                    synchronized (ring) {
                        ring.addLast(new Frame(started, lowB64));
                        while (ring.size() > RING) ring.removeFirst();
                    }
                }

                if (isBlack(low)) {
                    blackCount++;
                    if (blackCount >= 3) {
                        Log.w(TAG, "screen appears black/secure -> unavailable");
                        running = false;
                        if (listener != null) listener.onUnavailable(
                                Lang.t(context, "画面受保护或全黑", "screen protected or all black"));
                        recycle(low, high, src, full, cropped);
                        break;
                    }
                } else {
                    blackCount = 0;
                }

                if (!diffPaused) {
                    boolean stable = !hasGyro
                            || SystemClock.uptimeMillis() - lastMotionAt > 500;
                    if (!stable) {
                        prevGray = null;
                        settleFrames = 2;
                    } else {
                        int[] gray = gray(low);
                        if (settleFrames > 0) {
                            settleFrames--;
                            prevGray = gray;
                        } else if (prevGray == null) {
                            prevGray = gray;
                        } else {
                            double score = score(prevGray, gray);
                            prevGray = gray;
                            double threshold = 0.24 - 0.16 * sensitivity;
                            if (score >= threshold) {
                                String highB64 = encode(high, 80);
                                lastHigh = highB64;
                                lastHighAt = started;
                                // Re-baseline so one change does not fire repeatedly.
                                prevGray = gray;
                                settleFrames = 1;
                                Log.i(TAG, "large change score=" + score
                                        + " threshold=" + threshold);
                                if (listener != null) {
                                    listener.onLargeChange(lowB64, highB64, started);
                                }
                            }
                        }
                    }
                } else {
                    prevGray = null;
                    settleFrames = 1;
                }

                recycle(low, high, src, full, cropped);
            } catch (Throwable t) {
                Log.e(TAG, "screen loop error", t);
                sleep(500);
            }
            long elapsed = System.currentTimeMillis() - started;
            long gap = (long) (1000f / checkFps);
            sleep(Math.max(60, gap - elapsed));
        }
        if (gen == generation) {
            unregisterGyro();
            Log.i(TAG, "screen loop stopped");
        }
    }

    private Bitmap capture() {
        // Prefer the system screenshot engine: monocular wide-angle 1920x1920
        // JPEG, identical framing to the headset screenshot button.
        File dir = context.getExternalFilesDir(null);
        if (dir == null) dir = context.getCacheDir();
        File sys = new File(dir, "companion-" + System.currentTimeMillis() + ".jpg");
        Bitmap bmp = null;
        try {
            String got = SystemScreenshot.captureToFile(context, sys, true);
            if (got != null && sys.exists()) bmp = BitmapFactory.decodeFile(got);
        } catch (Throwable t) {
            Log.e(TAG, "system screenshot decode failed", t);
        } finally {
            try { if (sys.exists()) sys.delete(); } catch (Throwable ignored) { }
        }
        if (bmp != null) return bmp;

        // Fallback: raw screencap (stereo eye buffer; caller crops one eye).
        File f = new File(context.getCacheDir(),
                "companion-" + System.currentTimeMillis() + ".png");
        String path = f.getAbsolutePath();
        int rc = runSu("screencap -p '" + path + "'", 8000);
        try {
            if (rc == 0 && f.exists()) bmp = BitmapFactory.decodeFile(path);
        } catch (Throwable t) {
            Log.e(TAG, "decode failed", t);
        } finally {
            try { if (f.exists()) f.delete(); } catch (Throwable ignored) { }
        }
        return bmp;
    }

    private static Bitmap scale(Bitmap src, int width) {
        if (src.getWidth() <= width) return src;
        int h = Math.max(1, src.getHeight() * width / src.getWidth());
        return Bitmap.createScaledBitmap(src, width, h, true);
    }

    private static void recycle(Bitmap low, Bitmap high, Bitmap src,
                                Bitmap full, boolean cropped) {
        try { if (low != null) low.recycle(); } catch (Throwable ignored) { }
        try { if (high != null && high != low) high.recycle(); } catch (Throwable ignored) { }
        try {
            if (src != null && src != low && src != high) src.recycle();
        } catch (Throwable ignored) { }
        try {
            if (full != null && full != src && full != low && full != high) full.recycle();
        } catch (Throwable ignored) { }
    }

    private static String encode(Bitmap bmp, int quality) {
        if (bmp == null) return null;
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos);
            return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        } catch (Throwable t) {
            Log.e(TAG, "encode failed", t);
            return null;
        }
    }

    private static int[] gray(Bitmap bmp) {
        Bitmap s = Bitmap.createScaledBitmap(bmp, 64, 36, true);
        int[] px = new int[64 * 36];
        s.getPixels(px, 0, 64, 0, 0, 64, 36);
        if (s != bmp) s.recycle();
        int[] g = new int[px.length];
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            g[i] = (((c >> 16) & 0xff) * 77
                    + ((c >> 8) & 0xff) * 150
                    + (c & 0xff) * 29) >> 8;
        }
        return g;
    }

    private static double score(int[] a, int[] b) {
        if (a == null || b == null || a.length != b.length) return 1.0;
        long sum = 0;
        int blocks = 0;
        for (int by = 0; by < 4; by++) {
            for (int bx = 0; bx < 4; bx++) {
                long blockSum = 0;
                int n = 0;
                for (int y = by * 9; y < by * 9 + 9; y++) {
                    for (int x = bx * 16; x < bx * 16 + 16; x++) {
                        int d = Math.abs(a[y * 64 + x] - b[y * 64 + x]);
                        blockSum += d;
                        sum += d;
                        n++;
                    }
                }
                if (n > 0 && blockSum / n > 12) blocks++;
            }
        }
        double mean = sum / (double) a.length / 255.0;
        double blockRatio = blocks / 16.0;
        return 0.65 * mean + 0.35 * blockRatio;
    }

    private static boolean isBlack(Bitmap bmp) {
        if (bmp == null) return true;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int stepX = Math.max(1, w / 16);
        int stepY = Math.max(1, h / 9);
        double sum = 0;
        double sum2 = 0;
        int n = 0;
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int c = bmp.getPixel(x, y);
                int l = (((c >> 16) & 0xff) * 77
                        + ((c >> 8) & 0xff) * 150
                        + (c & 0xff) * 29) >> 8;
                sum += l;
                sum2 += l * l;
                n++;
            }
        }
        if (n == 0) return true;
        double avg = sum / n;
        double var = sum2 / n - avg * avg;
        return avg < 6 && var < 12;
    }

    private void registerGyro() {
        try {
            sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager == null) return;
            gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            if (gyro == null) return;
            sensorManager.registerListener(gyroListener, gyro,
                    SensorManager.SENSOR_DELAY_GAME);
            hasGyro = true;
        } catch (Throwable t) {
            Log.w(TAG, "gyro unavailable", t);
        }
    }

    private void unregisterGyro() {
        try {
            if (sensorManager != null) sensorManager.unregisterListener(gyroListener);
        } catch (Throwable ignored) { }
        hasGyro = false;
    }

    private static int runSu(String command, int timeoutMs) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
            p.getOutputStream().close();
            if (!p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                try { p.destroy(); } catch (Throwable ignored) { }
                return -1;
            }
            return p.exitValue();
        } catch (Throwable t) {
            Log.e(TAG, "su failed: " + command, t);
            return -1;
        } finally {
            if (p != null) {
                try { p.getInputStream().close(); } catch (Throwable ignored) { }
                try { p.getErrorStream().close(); } catch (Throwable ignored) { }
            }
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

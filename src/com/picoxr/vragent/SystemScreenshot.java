package com.picoxr.vragent;

import android.content.Context;
import android.os.PowerManager;
import android.util.Log;

import java.io.File;

/**
 * Uses PICO's system screenshot service (the same path as the system screenshot
 * button). Unlike raw {@code screencap}, which returns a side-by-side stereo
 * eye buffer, this captures a monocular right-eye wide-angle 1920x1920 JPEG.
 *
 * <p>Service: {@code com.bytedance.pico.screencapture/.ScreenCaptureService}
 * with action {@code pvr.intent.action.SCREEN_SHOT} and string extra
 * {@code from}. Optional extras: {@code file_path} (must be under
 * /storage/emulated/0), {@code hide_toast}, {@code shot_mute}.</p>
 */
final class SystemScreenshot {
    private static final String TAG = "VrAgentShot";
    private static final String CAPTURE_PKG = "com.bytedance.pico.screencapture";
    private static final String ACTION = "pvr.intent.action.SCREEN_SHOT";
    private static final String FROM = "com.picoxr.vragent";
    private static final String DEFAULT_DIR =
            "/storage/emulated/0/Pictures/Screenshots";
    private static final Object LOCK = new Object();

    private SystemScreenshot() { }

    /**
     * Trigger a normal system screenshot (saved to Pictures/Screenshots with
     * the standard Screenshot_*.jpeg name, toast and sound) and return the new
     * file path, or null on failure.
     */
    static String captureDefault(Context ctx) {
        if (!isInteractive(ctx)) {
            Log.w(TAG, "screen is off, screenshot skipped");
            return null;
        }
        synchronized (LOCK) {
            String before = latest(DEFAULT_DIR);
            if (before == null) before = "";
            AgentTools.su("am startservice -a " + ACTION
                    + " --es from " + FROM + " -p " + CAPTURE_PKG, 8000);
            long deadline = System.currentTimeMillis() + 6000;
            while (System.currentTimeMillis() < deadline) {
                sleep(120);
                String now = latest(DEFAULT_DIR);
                if (now != null && !now.equals(before)) {
                    sleep(100);
                    return now;
                }
            }
            Log.w(TAG, "system screenshot timed out (default dir); resetting capture service");
            AgentTools.su("am force-stop " + CAPTURE_PKG, 4000);
            return null;
        }
    }

    /**
     * Capture through the system screenshot service into {@code dest}.
     * When {@code quiet} is true the toast and shutter sound are suppressed.
     * Returns the path on success, or null on failure.
     */
    static String captureToFile(Context ctx, File dest, boolean quiet) {
        if (dest == null) return null;
        if (!isInteractive(ctx)) {
            Log.w(TAG, "screen is off, screenshot skipped");
            return null;
        }
        synchronized (LOCK) {
            try {
                if (dest.exists()) dest.delete();
                File parent = dest.getParentFile();
                if (parent != null && !parent.exists()) parent.mkdirs();
            } catch (Throwable ignored) { }
            String path = dest.getAbsolutePath();
            String cmd = "am startservice -a " + ACTION
                    + " --es from " + FROM
                    + " --es file_path " + quote(path)
                    + (quiet ? " --ez hide_toast true --ez shot_mute true" : "")
                    + " -p " + CAPTURE_PKG;
            AgentTools.su(cmd, 8000);
            long deadline = System.currentTimeMillis() + 6000;
            while (System.currentTimeMillis() < deadline) {
                try {
                    if (dest.exists() && dest.length() > 0) {
                        sleep(150);
                        if (dest.exists() && dest.length() > 0) return path;
                    }
                } catch (Throwable ignored) { }
                sleep(80);
            }
            Log.w(TAG, "system screenshot timed out (file); resetting capture service");
            AgentTools.su("am force-stop " + CAPTURE_PKG, 4000);
            return null;
        }
    }

    private static boolean isInteractive(Context ctx) {
        try {
            if (ctx == null) return true;
            PowerManager pm = (PowerManager) ctx.getSystemService(
                    Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    private static String latest(String dir) {
        String out = AgentTools.su(
                "ls -t " + quote(dir) + "/Screenshot_*.jpeg 2>/dev/null | head -1",
                3000);
        if (out == null) return null;
        out = out.trim();
        if (out.startsWith("/storage/") && out.endsWith(".jpeg")
                && !out.contains("\n")) {
            return out;
        }
        return null;
    }

    private static String quote(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

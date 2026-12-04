package com.picoxr.vragent;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

/** Foreground service that owns the floating agent panel and preloads TTS. */
public class AgentService extends Service {

    private static final String TAG = "VrAgentService";
    private static final String CHANNEL = "vragent";
    public static final String ACTION_SHOW = "com.picoxr.vragent.SHOW";
    public static final String ACTION_HIDE = "com.picoxr.vragent.HIDE";
    public static final String ACTION_SEND = "com.picoxr.vragent.SEND";
    public static final String ACTION_VOICE = "com.picoxr.vragent.VOICE_TOGGLE";
    public static final String ACTION_CONFIRM = "com.picoxr.vragent.CONFIRM";
    public static final String ACTION_CLEAR = "com.picoxr.vragent.CLEAR";

    private AgentOverlay overlay;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "VR Agent", NotificationManager.IMPORTANCE_LOW));
        }
        Notification n = new Notification.Builder(this, CHANNEL)
                .setContentTitle("VR Agent")
                .setContentText("悬浮助手运行中")
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .build();
        startForeground(1, n);
        loadKeyFile();
        overlay = new AgentOverlay(this);
        // Preload TTS (system engine init / sherpa model load is slow).
        new Thread(new Runnable() {
            @Override public void run() {
                TtsEngine.get(AgentService.this);
            }
        }, "VrAgentTtsInit").start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_SHOW : intent.getAction();
        if (overlay == null) overlay = new AgentOverlay(this);
        if (ACTION_HIDE.equals(action)) {
            overlay.hide();
        } else if (ACTION_SEND.equals(action)) {
            overlay.show();
            overlay.sendText(intent.getStringExtra("text"));
        } else if (ACTION_VOICE.equals(action)) {
            overlay.show();
            overlay.toggleVoice();
        } else if (ACTION_CONFIRM.equals(action)) {
            overlay.show();
            overlay.confirmPending(intent.getBooleanExtra("approve", false));
        } else if (ACTION_CLEAR.equals(action)) {
            overlay.clearHistory();
        } else {
            overlay.show();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (overlay != null) overlay.hide();
        TtsEngine.get(this).stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /**
     * Dev convenience: if files/opencode_key.txt exists, use it. This avoids
     * typing a long key with the VR keyboard and keeps it out of chat/logs.
     */
    private void loadKeyFile() {
        try {
            java.io.File f = new java.io.File(getExternalFilesDir(null), "opencode_key.txt");
            if (!f.exists()) return;
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
            String key = r.readLine();
            r.close();
            if (key != null && !key.trim().isEmpty()) {
                SettingsStore.setApiKey(this, key.trim());
                Log.i(TAG, "API key loaded from files/opencode_key.txt");
            }
        } catch (Throwable t) {
            Log.e(TAG, "load key file failed", t);
        }
    }
}

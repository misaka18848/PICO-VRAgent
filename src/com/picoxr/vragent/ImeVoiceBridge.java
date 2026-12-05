package com.picoxr.vragent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;

import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Programmatic voice input through the iFlytek IME.
 *
 * <p>Static analysis (iFlytek 11.0 on PICO 4 5.13.7):</p>
 * <ul>
 *   <li>The keyboard mic button ({@code R.id.fl_speech}) calls
 *       {@code app.djq.onClick} → {@code dkg.F()};</li>
 *   <li>{@code dkg.F()} checks {@code RECORD_AUDIO} and calls the private
 *       {@code dkg.H()};</li>
 *   <li>{@code dkg.H()} calls {@code cav.a(true)} and
 *       {@code coz.a(true,true,0)};</li>
 *   <li>{@code coz} (singleton {@code coz.c()}) drives
 *       {@code XFSpeechRecognizer} and a 16 kHz {@code dqn} recorder; results
 *       go to {@code dkh} → {@code dkg.a(String,boolean)} →
 *       {@code commitTextBySpeech} into the focused input field.</li>
 * </ul>
 *
 * <p>Reverse-engineered requirements:</p>
 * <ul>
 *   <li>IME must be the active input method and a text field must be focused
 *       (InputConnection);</li>
 *   <li>{@code ckp.j()} must have run (it copies {@code assets/speech/esrres}
 *       and initializes {@code coz} with the workspace);</li>
 *   <li><b>RECORD_AUDIO must be granted to the IME</b> - it is a runtime
 *       permission and is NOT granted by default on this build. Grant it with:
 *       {@code pm grant com.iflytek.inputmethod.pico android.permission.RECORD_AUDIO};</li>
 *   <li>a {@code dkg} instance must exist (keyboard created; it installs the
 *       {@code cox} listener).</li>
 * </ul>
 */
public final class ImeVoiceBridge {

    public static final String ACTION_START = "com.picoxr.vragent.VOICE_START";
    public static final String ACTION_STOP = "com.picoxr.vragent.VOICE_STOP";
    public static final String ACTION_CANCEL = "com.picoxr.vragent.VOICE_CANCEL";
    /** Extra on ACTION_START: deliver results by broadcast, skip commitText. */
    public static final String EXTRA_OVERLAY = "overlay";
    /** Broadcast sent to the agent with the full recognised text. */
    public static final String ACTION_RESULT = "com.picoxr.vragent.IME_RESULT";
    /** Broadcast sent to the agent when recognition fails. */
    public static final String ACTION_ERROR = "com.picoxr.vragent.IME_ERROR";
    /** Commit arbitrary UTF-8 text into the focused app field. */
    public static final String ACTION_COMMIT = "com.picoxr.vragent.IME_COMMIT";

    private static final String TAG = "VrAgentIme";
    private static final Object LOCK = new Object();
    private static boolean sRegistered;
    private static volatile Object sDkg;
    private static volatile Object sEngine;
    private static volatile Context sContext;
    /** Overlay mode: results go to the agent, NOT to the focused input field. */
    private static volatile boolean sOverlay;
    /** The overlay path started the engine directly (not via dkg.F()). */
    private static volatile boolean sDirectStart;
    private static final StringBuilder sCommitted = new StringBuilder();
    private static final StringBuilder sPending = new StringBuilder();

    private ImeVoiceBridge() { }

    static void install(final ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.iflytek.inputmethod.FlyIME", cl, "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                register((Context) p.thisObject, cl);
                            } catch (Throwable t) {
                                Log.e(TAG, "register receiver failed", t);
                                XposedBridge.log(t);
                            }
                        }
                    });
            Log.i(TAG, "hooked FlyIME.onCreate");
        } catch (Throwable t) {
            Log.e(TAG, "hook FlyIME failed", t);
            XposedBridge.log(t);
        }

        // Capture the active keyboard ViewModel; dkg.F() is exactly what the
        // mic button triggers (permission check + cav.a(true) + coz.a(...)).
        try {
            Class<?> dkgCls = XposedHelpers.findClass("app.dkg", cl);
            XposedBridge.hookAllConstructors(dkgCls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    sDkg = p.thisObject;
                    Log.i(TAG, "dkg ready " + sDkg
                            + " loader=" + sDkg.getClass().getClassLoader());
                }
            });
            Log.i(TAG, "hooked dkg constructors");
        } catch (Throwable t) {
            Log.e(TAG, "hook dkg failed", t);
            XposedBridge.log(t);
        }

        // In overlay mode the agent consumes the recogniser output directly,
        // so suppress the IME's commitText (there is no focused field and we
        // must not leak text into whatever app is behind the panel).
        try {
            XposedHelpers.findAndHookMethod(
                    "app.dkg", cl, "a", String.class, boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam p) {
                            if (sOverlay) {
                                Log.i(TAG, "overlay mode: skip dkg commit");
                                p.setResult(null);
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            Log.i(TAG, "dkg commit text=" + p.args[0]
                                    + " last=" + p.args[1]);
                        }
                    });
        } catch (Throwable t) {
            Log.e(TAG, "hook dkg commit failed", t);
        }

        // Diagnostics: engine init / start session / results.
        try {
            XposedHelpers.findAndHookMethod(
                    "app.ckp", cl, "j", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                ClassLoader loader = p.thisObject.getClass().getClassLoader();
                                Class<?> coz = XposedHelpers.findClass("app.coz", loader);
                                sEngine = XposedHelpers.callStaticMethod(coz, "c");
                                Log.i(TAG, "speech init (ckp.j) done engine=" + sEngine
                                        + " loader=" + loader);
                            } catch (Throwable t) {
                                Log.e(TAG, "capture engine failed", t);
                            }
                        }
                    });
            Log.i(TAG, "hooked ckp.j");
        } catch (Throwable t) {
            Log.e(TAG, "hook ckp.j failed", t);
        }

        try {
            XposedHelpers.findAndHookMethod(
                    "com.iflytek.speechlib.interfaces.XFSpeechRecognizer", cl,
                    "startListening", boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            Log.i(TAG, "native startListening -> " + p.getResult());
                        }
                    });
            Log.i(TAG, "hooked startListening");
        } catch (Throwable t) {
            Log.e(TAG, "hook startListening failed", t);
        }

        try {
            XposedHelpers.findAndHookMethod(
                    "app.cpb", cl, "onError",
                    long.class, int.class, String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            Log.i(TAG, "speech onError code=" + p.args[1]);
                            if (sOverlay) {
                                sendToAgent(new android.content.Intent(ACTION_ERROR)
                                        .putExtra("code", (Integer) p.args[1]));
                            }
                        }
                    });
            XposedHelpers.findAndHookMethod(
                    "app.cpb", cl, "onResultCallBack",
                    long.class, long.class, String.class, boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam p) {
                            String json = (String) p.args[2];
                            boolean last = Boolean.TRUE.equals(p.args[3]);
                            Log.i(TAG, "speech result=" + json + " last=" + last);
                            if (sOverlay) handleResult(json, last);
                        }
                    });
            Log.i(TAG, "hooked speech callbacks");
        } catch (Throwable t) {
            Log.e(TAG, "hook speech callbacks failed", t);
        }
    }

    private static void register(final Context ctx, final ClassLoader cl) {
        synchronized (LOCK) {
            if (sRegistered) return;
            sRegistered = true;
        }
        sContext = ctx.getApplicationContext();
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_START);
        filter.addAction(ACTION_STOP);
        filter.addAction(ACTION_CANCEL);
        filter.addAction(ACTION_COMMIT);
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                Log.i(TAG, "broadcast " + action);
                if (ACTION_START.equals(action)) {
                    sOverlay = intent.getBooleanExtra(EXTRA_OVERLAY, false);
                    synchronized (sCommitted) {
                        sCommitted.setLength(0);
                        sPending.setLength(0);
                    }
                    Log.i(TAG, "overlay mode=" + sOverlay);
                    start(cl);
                } else if (ACTION_COMMIT.equals(action)) {
                    commitText(intent.getStringExtra("text"));
                } else if (ACTION_CANCEL.equals(action)) {
                    sOverlay = false;
                    cancel(cl);
                } else if (ACTION_STOP.equals(action)) {
                    sOverlay = false;
                    stop(cl);
                }
            }
        }, filter);
        Log.i(TAG, "voice receiver registered");
    }

    /** Commit UTF-8 text (including Chinese) to the focused app input field. */
    private static void commitText(String text) {
        if (text == null || text.isEmpty()) return;
        Object dkg = sDkg;
        if (dkg == null) {
            Log.w(TAG, "commitText: keyboard not ready");
            return;
        }
        try {
            // dkg.a() expects the recogniser's JSON payload, not raw text.
            org.json.JSONObject payload = new org.json.JSONObject();
            payload.put("result", text);
            payload.put("pgs", "");
            // Let the IME's own commit path run (it targets the focused field).
            sOverlay = false;
            XposedHelpers.callMethod(dkg, "a", payload.toString(), Boolean.TRUE);
            Log.i(TAG, "commitText len=" + text.length());
        } catch (Throwable t) {
            Log.e(TAG, "commitText failed", t);
            XposedBridge.log(t);
        }
    }

    /**
     * Accumulate the recogniser's deltas exactly like app.dkg.b()/commit does:
     * {@code pgs=apd} appends a new segment, anything else replaces the
     * current partial, {@code last} flushes it.
     */
    private static void handleResult(String json, boolean last) {
        if (json == null || json.isEmpty()) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            String result = o.optString("result");
            String pgs = o.optString("pgs");
            if (result.isEmpty()) return;
            String full;
            synchronized (sCommitted) {
                if ("apd".equals(pgs)) {
                    sCommitted.append(sPending);
                    sPending.setLength(0);
                    sPending.append(result);
                } else {
                    sPending.setLength(0);
                    sPending.append(result);
                }
                if (last) {
                    sCommitted.append(sPending);
                    sPending.setLength(0);
                }
                full = sCommitted.toString() + sPending.toString();
            }
            sendToAgent(new Intent(ACTION_RESULT)
                    .putExtra("text", full)
                    .putExtra("last", last));
        } catch (Throwable t) {
            Log.e(TAG, "handleResult failed", t);
        }
    }

    private static void sendToAgent(Intent i) {
        Context ctx = sContext;
        if (ctx == null) return;
        try {
            i.setPackage("com.picoxr.vragent");
            ctx.sendBroadcast(i);
        } catch (Throwable t) {
            Log.e(TAG, "send broadcast failed", t);
        }
    }

    private static boolean isListening() {
        Object dkg = sDkg;
        if (dkg == null) return false;
        try {
            Object p = XposedHelpers.getObjectField(dkg, "p");
            Object v = XposedHelpers.callMethod(p, "a");
            return Boolean.TRUE.equals(v);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void start(ClassLoader cl) {
        // Overlay mode: start the recogniser engine directly. dkg.F() also
        // touches the IME voice window, which can NPE when another app is on
        // top (or the keyboard was never shown), killing the IME process.
        if (sOverlay && startEngineDirect(cl)) {
            Log.i(TAG, "engine direct start (overlay)");
            return;
        }
        Object dkg = sDkg;
        if (dkg != null) {
            try {
                if (!isListening()) {
                    XposedHelpers.callMethod(dkg, "F");
                    Log.i(TAG, "dkg.F() start");
                } else {
                    Log.i(TAG, "already listening");
                }
                return;
            } catch (Throwable t) {
                Log.e(TAG, "dkg.F failed", t);
                XposedBridge.log(t);
            }
        }
        // Fallback: call the engine directly (requires dkg's listener to exist).
        try {
            Object engine = engine(cl);
            Method m = engine.getClass().getDeclaredMethod(
                    "a", boolean.class, boolean.class, int.class);
            m.setAccessible(true);
            m.invoke(engine, true, true, 0);
            Log.i(TAG, "engine.a(true,true,0) fallback");
        } catch (Throwable t) {
            Log.e(TAG, "voice start failed", t);
            XposedBridge.log(t);
        }
    }

    /** Start the engine without any IME UI; used in overlay mode. */
    private static boolean startEngineDirect(ClassLoader cl) {
        if (sDirectStart) stop(cl);
        try {
            Object engine = engine(cl);
            Method m = engine.getClass().getDeclaredMethod(
                    "a", boolean.class, boolean.class, int.class);
            m.setAccessible(true);
            m.invoke(engine, true, true, 0);
            sDirectStart = true;
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "engine direct start failed", t);
            return false;
        }
    }

    private static void stop(ClassLoader cl) {
        boolean direct = sDirectStart;
        sDirectStart = false;
        Object dkg = sDkg;
        if (dkg != null) {
            try {
                if (isListening()) {
                    XposedHelpers.callMethod(dkg, "H");
                    Log.i(TAG, "dkg.H() stop");
                }
            } catch (Throwable t) {
                Log.e(TAG, "dkg.H failed", t);
            }
        }
        if (direct) {
            try {
                Method m = engine(cl).getClass().getDeclaredMethod("a");
                m.setAccessible(true);
                m.invoke(engine(cl));
                Log.i(TAG, "engine.a() stop (direct)");
            } catch (Throwable t) {
                Log.e(TAG, "direct stop failed", t);
            }
        }
    }

    private static void cancel(ClassLoader cl) {
        sDirectStart = false;
        try {
            Method m = engine(cl).getClass().getDeclaredMethod("b");
            m.setAccessible(true);
            m.invoke(engine(cl));
            Log.i(TAG, "engine.b() cancel");
        } catch (Throwable t) {
            Log.e(TAG, "voice cancel failed", t);
        }
    }

    private static Object engine(ClassLoader cl) {
        Object engine = sEngine;
        if (engine != null) return engine;
        Class<?> cls = XposedHelpers.findClass("app.coz", cl);
        engine = XposedHelpers.callStaticMethod(cls, "c");
        sEngine = engine;
        return engine;
    }
}

package app.applepatches.extension.applemusic.playback;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

public final class VolumeFadeController {
    public static final int MIN_DURATION_MS = 100;
    public static final int MAX_DURATION_MS = 1500;
    public static final int DEFAULT_DURATION_MS = 350;
    private static final long STEP_MS = 16L;
    private static final int STATE_PLAYING = 1;

    private static final String PREFS_NAME = "applepatches_volume_fade";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_DURATION_MS = "duration_ms";
    private static final String KEY_FADE_PAUSE = "fade_pause";
    private static final String KEY_FADE_RESUME = "fade_resume";
    private static final String KEY_FADE_SEEK = "fade_seek";

    private static volatile boolean enabled = true;
    private static volatile int durationMs = DEFAULT_DURATION_MS;
    private static volatile boolean fadeOnPause = true;
    private static volatile boolean fadeOnResume = true;
    private static volatile boolean fadeOnSeek = false;

    private static volatile float currentGain = 1f;
    private static volatile boolean bypassPause = false;
    private static volatile boolean fadingOutToPause = false;
    private static long rampStartMs = 0L;
    private static float rampFrom = 1f;
    private static float rampTo = 1f;
    private static int rampDurationMs = DEFAULT_DURATION_MS;
    private static Runnable rampDoneAction = null;

    private static WeakReference<Object> activeController = new WeakReference<>(null);
    private static Handler mainHandler;
    private static Field playerField;
    private static Method setVolumeMethod;
    private static Method pauseMethod;
    private static Method getStateMethod;

    private static final Runnable RAMP_STEP = new Runnable() {
        @Override
        public void run() {
            stepRamp();
        }
    };

    private VolumeFadeController() {}

    private static Handler handler() {
        Handler h = mainHandler;
        if (h == null) {
            h = new Handler(Looper.getMainLooper());
            mainHandler = h;
        }
        return h;
    }

    public static void initialize(Context context) {
        if (context == null) return;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        enabled = prefs.getBoolean(KEY_ENABLED, true);
        durationMs = clampDuration(prefs.getInt(KEY_DURATION_MS, DEFAULT_DURATION_MS));
        fadeOnPause = prefs.getBoolean(KEY_FADE_PAUSE, true);
        fadeOnResume = prefs.getBoolean(KEY_FADE_RESUME, true);
        fadeOnSeek = prefs.getBoolean(KEY_FADE_SEEK, false);
    }

    public static boolean isEnabled() { return enabled; }
    public static int durationMs() { return durationMs; }
    public static boolean fadeOnPause() { return fadeOnPause; }
    public static boolean fadeOnResume() { return fadeOnResume; }
    public static boolean fadeOnSeek() { return fadeOnSeek; }

    public static void save(Context context, boolean isEnabled, int durMs,
                            boolean onPause, boolean onResume, boolean onSeek) {
        enabled = isEnabled;
        durationMs = clampDuration(durMs);
        fadeOnPause = onPause;
        fadeOnResume = onResume;
        fadeOnSeek = onSeek;
        if (!isEnabled && fadingOutToPause) {
            cancelRamp(true);
        }
        if (context == null) return;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putInt(KEY_DURATION_MS, durationMs)
                .putBoolean(KEY_FADE_PAUSE, fadeOnPause)
                .putBoolean(KEY_FADE_RESUME, fadeOnResume)
                .putBoolean(KEY_FADE_SEEK, fadeOnSeek)
                .apply();
    }

    public static int clampDuration(int ms) {
        return Math.max(MIN_DURATION_MS, Math.min(MAX_DURATION_MS, ms));
    }

    public static float easeOut(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        float inv = 1f - c;
        return 1f - inv * inv;
    }

    public static float easeIn(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        return c * c;
    }

    public static boolean shouldDelayPause(Object controller) {
        if (controller == null) return false;
        activeController = new WeakReference<>(controller);
        if (bypassPause) {
            bypassPause = false;
            return false;
        }
        if (!enabled || !fadeOnPause) {
            cancelRamp(true);
            return false;
        }
        if (fadingOutToPause) {
            return true;
        }
        if (getPlaybackState(controller) != STATE_PLAYING || currentGain <= 0.08f) {
            cancelRamp(true);
            return false;
        }
        fadingOutToPause = true;
        final Object target = controller;
        startRamp(currentGain, 0f, durationMs, () -> {
            fadingOutToPause = false;
            bypassPause = true;
            invokePause(target);
            handler().postDelayed(() -> {
                if (!fadingOutToPause) {
                    applyVolume(target, 1f);
                }
            }, 120L);
        });
        return true;
    }

    public static void onPlay(Object controller) {
        if (controller != null) {
            activeController = new WeakReference<>(controller);
        }
        boolean wasFadingOut = fadingOutToPause;
        fadingOutToPause = false;
        if (!enabled || !fadeOnResume) {
            cancelRamp(true);
            return;
        }
        float start = wasFadingOut ? currentGain : 0.05f;
        applyVolume(controller, start);
        startRamp(start, 1f, durationMs, null);
    }

    public static void onSeek(Object controller) {
        if (controller != null) {
            activeController = new WeakReference<>(controller);
        }
        if (!enabled || !fadeOnSeek || fadingOutToPause) return;
        int dipMs = Math.max(80, Math.min(250, durationMs / 2));
        applyVolume(controller, 0.2f);
        startRamp(0.2f, 1f, dipMs, null);
    }

    public static void onStopOrRelease(Object controller) {
        if (controller != null) {
            activeController = new WeakReference<>(controller);
        }
        cancelRamp(true);
    }

    private static void startRamp(float from, float to, int durMs, Runnable onDone) {
        Handler h = handler();
        h.removeCallbacks(RAMP_STEP);
        rampFrom = from;
        rampTo = to;
        rampDurationMs = Math.max(16, durMs);
        rampStartMs = SystemClock.uptimeMillis();
        rampDoneAction = onDone;
        h.post(RAMP_STEP);
    }

    private static void stepRamp() {
        long elapsed = SystemClock.uptimeMillis() - rampStartMs;
        float t = Math.min(1f, (float) elapsed / (float) rampDurationMs);
        float shaped = rampTo > rampFrom ? easeOut(t) : easeIn(t);
        float value = rampFrom + (rampTo - rampFrom) * shaped;
        applyVolume(activeController.get(), value);
        if (t >= 1f) {
            Runnable done = rampDoneAction;
            rampDoneAction = null;
            if (done != null) {
                done.run();
            }
            return;
        }
        handler().postDelayed(RAMP_STEP, STEP_MS);
    }

    private static void cancelRamp(boolean restoreFull) {
        fadingOutToPause = false;
        rampDoneAction = null;
        if (mainHandler != null) {
            mainHandler.removeCallbacks(RAMP_STEP);
        }
        if (restoreFull) {
            applyVolume(activeController.get(), 1f);
        }
    }

    private static int getPlaybackState(Object controller) {
        try {
            Method gsm = getStateMethod;
            if (gsm == null || !gsm.getDeclaringClass().isInstance(controller)) {
                gsm = controller.getClass().getMethod("getPlaybackState");
                getStateMethod = gsm;
            }
            Object result = gsm.invoke(controller);
            return result instanceof Integer ? (Integer) result : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static void invokePause(Object controller) {
        if (controller == null) return;
        try {
            Method pm = pauseMethod;
            if (pm == null || !pm.getDeclaringClass().isInstance(controller)) {
                pm = controller.getClass().getMethod("pause");
                pauseMethod = pm;
            }
            pm.invoke(controller);
        } catch (Throwable ignored) {
            bypassPause = false;
        }
    }

    private static void applyVolume(Object controller, float volume) {
        float clamped = Math.max(0f, Math.min(1f, volume));
        currentGain = clamped;
        if (controller == null) return;
        try {
            Field pf = playerField;
            if (pf == null || !pf.getDeclaringClass().isInstance(controller)) {
                pf = controller.getClass().getDeclaredField("player");
                pf.setAccessible(true);
                playerField = pf;
            }
            Object player = pf.get(controller);
            if (player == null) return;
            Method svm = setVolumeMethod;
            if (svm == null || !svm.getDeclaringClass().isInstance(player)) {
                svm = player.getClass().getMethod("setVolume", float.class);
                setVolumeMethod = svm;
            }
            svm.invoke(player, clamped);
        } catch (Throwable ignored) {
        }
    }
}

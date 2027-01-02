package app.applepatches.extension.applemusic.playback;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

public final class SleepTimerController {
    public static final int MODE_OFF = 0;
    public static final int MODE_TIMED = 1;
    public static final int MODE_END_OF_TRACK = 2;

    public static final long FADE_WINDOW_MS = 15_000L;
    public static final int[] PRESET_MINUTES = {5, 10, 15, 30, 45, 60, 90};

    private static final String PREFS_NAME = "applepatches_sleep_timer";
    private static final String KEY_FADE_OUT = "fade_out";
    private static final String KEY_CUSTOM_MINUTES = "custom_minutes";

    private static volatile Context appContext;
    private static volatile boolean fadeOutEnabled = true;
    private static volatile int customMinutes = 20;
    private static volatile int mode = MODE_OFF;
    private static volatile long endTimeMs = 0L;
    private static volatile boolean fading = false;

    private static volatile WeakReference<Object> activeController = new WeakReference<>(null);
    private static volatile Handler mainHandler;
    private static Runnable pendingRestore;
    private static Field playerField;
    private static Method setVolumeMethod;
    private static Method pauseMethod;

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            onTick();
        }
    };

    private SleepTimerController() {}

    private static Handler handler() {
        Handler h = mainHandler;
        if (h == null) {
            synchronized (SleepTimerController.class) {
                h = mainHandler;
                if (h == null) {
                    h = new Handler(Looper.getMainLooper());
                    mainHandler = h;
                }
            }
        }
        return h;
    }

    private static void cancelPendingRestore() {
        Handler h = mainHandler;
        Runnable r;
        synchronized (SleepTimerController.class) {
            r = pendingRestore;
            pendingRestore = null;
        }
        if (h != null && r != null) {
            h.removeCallbacks(r);
        }
    }

    private static void scheduleRestore() {
        Handler h = handler();
        Runnable r = new Runnable() {
            @Override
            public void run() {
                synchronized (SleepTimerController.class) {
                    if (pendingRestore != this) return;
                    pendingRestore = null;
                }
                if (fading || VolumeFadeController.isFadingOutToPause()) return;
                restoreVolume();
            }
        };
        synchronized (SleepTimerController.class) {
            if (pendingRestore != null) {
                h.removeCallbacks(pendingRestore);
            }
            pendingRestore = r;
            h.postDelayed(r, 250L);
        }
    }

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        fadeOutEnabled = prefs.getBoolean(KEY_FADE_OUT, true);
        customMinutes = clampMinutes(prefs.getInt(KEY_CUSTOM_MINUTES, 20));
    }

    public static int mode() {
        return mode;
    }

    public static boolean isActive() {
        return mode != MODE_OFF;
    }

    public static boolean isFadeOutEnabled() {
        return fadeOutEnabled;
    }

    public static void setFadeOutEnabled(Context context, boolean enabled) {
        fadeOutEnabled = enabled;
        Context c = context != null ? context : appContext;
        if (c != null) {
            c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_FADE_OUT, enabled)
                    .apply();
        }
    }

    public static int customMinutes() {
        return customMinutes;
    }

    public static void setCustomMinutes(Context context, int minutes) {
        customMinutes = clampMinutes(minutes);
        Context c = context != null ? context : appContext;
        if (c != null) {
            c.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_CUSTOM_MINUTES, customMinutes)
                    .apply();
        }
    }

    public static long remainingMs() {
        if (mode != MODE_TIMED) return 0L;
        return Math.max(0L, endTimeMs - SystemClock.elapsedRealtime());
    }

    public static void startMinutes(int minutes) {
        int clamped = clampMinutes(minutes);
        cancelPendingRestore();
        mode = MODE_TIMED;
        fading = false;
        endTimeMs = SystemClock.elapsedRealtime() + clamped * 60_000L;
        Handler h = handler();
        h.removeCallbacks(TICK);
        h.post(TICK);
    }

    public static void startEndOfTrack() {
        cancelPendingRestore();
        mode = MODE_END_OF_TRACK;
        fading = false;
        endTimeMs = 0L;
        handler().removeCallbacks(TICK);
        restoreVolume();
    }

    public static void cancel() {
        cancelPendingRestore();
        mode = MODE_OFF;
        endTimeMs = 0L;
        boolean wasFading = fading;
        fading = false;
        Handler h = mainHandler;
        if (h != null) {
            h.removeCallbacks(TICK);
        }
        if (wasFading) {
            restoreVolume();
        }
    }

    public static void attach(Object controller) {
        if (controller != null) {
            activeController = new WeakReference<>(controller);
        }
    }

    public static void onPlay(Object controller) {
        attach(controller);
        cancelPendingRestore();
        if (fading) {
            fading = false;
            restoreVolume();
        }
    }

    public static void onStopOrRelease(Object controller) {
        attach(controller);
        cancelPendingRestore();
        if (fading) {
            fading = false;
            restoreVolume();
        }
    }

    public static void onTrackBoundary(Object controller) {
        attach(controller);
        if (mode == MODE_END_OF_TRACK) {
            cancelPendingRestore();
            mode = MODE_OFF;
            endTimeMs = 0L;
            fading = false;
            pauseController(controller);
        }
    }

    private static void onTick() {
        if (mode != MODE_TIMED) return;
        long rem = endTimeMs - SystemClock.elapsedRealtime();
        if (rem <= 0L) {
            Object controller = activeController.get();
            mode = MODE_OFF;
            endTimeMs = 0L;
            boolean wasFading = fading;
            fading = false;
            pauseController(controller);
            if (wasFading && !VolumeFadeController.isFadingOutToPause()) {
                scheduleRestore();
            }
            return;
        }
        if (fadeOutEnabled && rem <= FADE_WINDOW_MS) {
            fading = true;
            setVolume(fadeGain(rem, FADE_WINDOW_MS));
            handler().postDelayed(TICK, 200L);
        } else {
            if (fading) {
                fading = false;
                restoreVolume();
            }
            handler().postDelayed(TICK, Math.min(1000L, Math.max(200L, rem - FADE_WINDOW_MS)));
        }
    }

    static float fadeGain(long remainingMs, long fadeWindowMs) {
        if (fadeWindowMs <= 0L) return 1f;
        if (remainingMs <= 0L) return 0f;
        if (remainingMs >= fadeWindowMs) return 1f;
        float t = (float) remainingMs / (float) fadeWindowMs;
        // Quadratic curve sounds much smoother perceptually than linear attenuation.
        return t * t;
    }

    static int clampMinutes(int minutes) {
        return Math.max(1, Math.min(180, minutes));
    }

    public static String formatRemaining(long remainingMs) {
        long totalSec = Math.max(0L, (remainingMs + 999L) / 1000L);
        long hours = totalSec / 3600L;
        long minutes = (totalSec % 3600L) / 60L;
        long seconds = totalSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    private static void restoreVolume() {
        setVolume(1f);
    }

    private static void setVolume(float volume) {
        Object controller = activeController.get();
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
            float clamped = Math.max(0f, Math.min(1f, volume));
            svm.invoke(player, clamped);
        } catch (Throwable ignored) {
        }
    }

    private static void pauseController(Object controller) {
        if (controller == null) return;
        try {
            Method pm = pauseMethod;
            if (pm == null || !pm.getDeclaringClass().isInstance(controller)) {
                pm = controller.getClass().getMethod("pause");
                pauseMethod = pm;
            }
            pm.invoke(controller);
        } catch (Throwable ignored) {
        }
    }
}

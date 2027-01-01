package app.applepatches.extension.applemusic.automix;

import android.content.Context;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Syncs native Apple Music {@code PlayerAudioFadeControl} crossfade state and duration
 * with user preferences. AutoMix DSP and tempo ramping have been removed.
 */
public final class AutoMixController {
    private static final String TAG = "AppleMusicCrossfade";

    private static volatile Context appContext;
    private static volatile WeakReference<Object> activeFadeControl = new WeakReference<>(null);

    private static volatile boolean reflectionReady;
    private static Field crossFadeStateField;
    private static Field crossFadeDurationField;
    private static Method setCrossFadeStateMethod;
    private static Method setCrossFadeDurationMethod;

    private AutoMixController() {}

    public static void initialize(Context ctx) {
        if (ctx != null && appContext == null) {
            appContext = ctx.getApplicationContext();
            AutoMixPrefs.syncAppleCrossfadePrefs(appContext);
        }
    }

    static void syncActiveFadeControl(Context ctx) {
        Object fadeControl = activeFadeControl.get();
        if (fadeControl != null && ctx != null) {
            applyFadeControlSettings(fadeControl, ctx);
        }
    }

    public static void syncFadeControl(Object fadeControl) {
        if (fadeControl == null) return;
        activeFadeControl = new WeakReference<>(fadeControl);
        Context ctx = appContext;
        if (ctx != null) {
            applyFadeControlSettings(fadeControl, ctx);
        }
    }

    private static void applyFadeControlSettings(Object fadeControl, Context ctx) {
        if (fadeControl == null || ctx == null) return;
        try {
            ensureReflection(fadeControl);
            int desiredState = AutoMixPrefs.getAppleCrossfadeState(ctx);
            int desiredDuration = AutoMixPrefs.getCrossfadeDurationSec(ctx);
            if (crossFadeDurationField != null && setCrossFadeDurationMethod != null) {
                int currentDur = crossFadeDurationField.getInt(fadeControl);
                if (currentDur != desiredDuration) {
                    setCrossFadeDurationMethod.invoke(fadeControl, desiredDuration);
                }
            }
            if (crossFadeStateField != null && setCrossFadeStateMethod != null) {
                int currentState = crossFadeStateField.getInt(fadeControl);
                if (currentState != desiredState) {
                    setCrossFadeStateMethod.invoke(fadeControl, desiredState);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed syncing PlayerAudioFadeControl state", t);
        }
    }

    private static void ensureReflection(Object fadeControl) {
        if (reflectionReady) return;
        synchronized (AutoMixController.class) {
            if (reflectionReady) return;
            Class<?> ctrl = fadeControl.getClass();
            try {
                crossFadeStateField = ctrl.getDeclaredField("crossFadeState");
                crossFadeStateField.setAccessible(true);
                setCrossFadeStateMethod = findMethod(ctrl, "setCrossFadeState", int.class);
            } catch (Throwable t) {
                Log.w(TAG, "crossFadeState unavailable", t);
            }
            try {
                crossFadeDurationField = ctrl.getDeclaredField("crossFadeDuration");
                crossFadeDurationField.setAccessible(true);
                setCrossFadeDurationMethod = findMethod(ctrl, "setCrossFadeDuration", int.class);
            } catch (Throwable t) {
                Log.w(TAG, "crossFadeDuration unavailable", t);
            }
            reflectionReady = true;
        }
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... params)
            throws NoSuchMethodException {
        try {
            Method m = type.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
            return type.getMethod(name, params);
        }
    }
}

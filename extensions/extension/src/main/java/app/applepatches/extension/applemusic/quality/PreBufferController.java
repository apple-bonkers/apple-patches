package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Runtime configuration for ExoPlayer {@code DefaultLoadControl} in-memory buffer durations.
 * Applies values via reflection after {@code DefaultLoadControl.<init>} so Apple Music's
 * customized {@code minBufferAudioMs}/{@code minBufferVideoMs} parameter layout never throws
 * {@code IllegalArgumentException}. Does not modify disk or HTTP caching.
 */
public final class PreBufferController {
    private static final String TAG = "AppleMusicPreBuffer";
    private static final String PREFS_NAME = "applepatches_pre_buffer";
    private static final String KEY_PROFILE = "profile";

    public static final int PROFILE_NORMAL = 0;
    public static final int PROFILE_BALANCED = 1;
    public static final int PROFILE_HIGH = 2;
    public static final int PROFILE_LOSSLESS_MAX = 3;

    public static final class Config {
        public final int profile;
        public final int minBufferMs;
        public final int maxBufferMs;
        public final int playbackBufferMs;
        public final int rebufferMs;

        public Config(int profile, int minBufferMs, int maxBufferMs,
                      int playbackBufferMs, int rebufferMs) {
            this.profile = profile;
            this.minBufferMs = minBufferMs;
            this.maxBufferMs = maxBufferMs;
            this.playbackBufferMs = playbackBufferMs;
            this.rebufferMs = rebufferMs;
        }
    }

    private static volatile int cachedProfile = PROFILE_BALANCED;
    private static volatile boolean initialized = false;
    private static final Set<Object> LOAD_CONTROLS =
            Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));

    private PreBufferController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        cachedProfile = clampProfile(prefs.getInt(KEY_PROFILE, PROFILE_BALANCED));
        initialized = true;
    }

    public static int getProfile(Context context) {
        if (context != null && !initialized) {
            initialize(context);
        }
        return cachedProfile;
    }

    public static void setProfile(Context context, int profile) {
        int clamped = clampProfile(profile);
        cachedProfile = clamped;
        initialized = true;
        if (context != null) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_PROFILE, clamped).apply();
        }
        Object[] snapshot;
        synchronized (LOAD_CONTROLS) {
            snapshot = LOAD_CONTROLS.toArray();
        }
        for (Object lc : snapshot) {
            if (lc != null) applyToLoadControl(lc);
        }
    }

    public static Config configForProfile(int profile) {
        switch (clampProfile(profile)) {
            case PROFILE_BALANCED:
                return new Config(PROFILE_BALANCED, 30_000, 90_000, 1_500, 3_000);
            case PROFILE_HIGH:
                return new Config(PROFILE_HIGH, 45_000, 150_000, 2_500, 4_000);
            case PROFILE_LOSSLESS_MAX:
                return new Config(PROFILE_LOSSLESS_MAX, 60_000, 240_000, 3_500, 5_000);
            case PROFILE_NORMAL:
            default:
                return new Config(PROFILE_NORMAL, 0, 0, 0, 0);
        }
    }

    /**
     * Hooked right before {@code return-void} of {@code DefaultLoadControl.<init>}.
     * Adjusts microsecond duration fields safely while maintaining all ExoPlayer invariants.
     */
    public static void applyToLoadControl(Object loadControl) {
        if (loadControl == null) return;
        LOAD_CONTROLS.add(loadControl);
        if (!AudioQualityFeatures.preBuffer()) return;

        Config cfg = configForProfile(cachedProfile);
        if (cfg.profile == PROFILE_NORMAL) return;
        applyConfigToLoadControl(loadControl, cfg);
    }

    static void applyConfigToLoadControl(Object loadControl, Config cfg) {
        if (loadControl == null || cfg == null || cfg.profile == PROFILE_NORMAL) return;
        try {
            Class<?> cls = loadControl.getClass();
            Field minAudioField = findLongField(cls, "minBufferAudioUs", "minBufferUs");
            Field minVideoField = findLongField(cls, "minBufferVideoUs");
            Field maxField = findLongField(cls, "maxBufferUs");
            Field playbackField = findLongField(cls, "bufferForPlaybackUs");
            Field rebufferField = findLongField(cls, "bufferForPlaybackAfterRebufferUs");

            if (minAudioField == null || maxField == null) {
                logWarn("PreBuffer: expected DefaultLoadControl duration fields not found on " + cls.getName(), null);
                return;
            }

            long stockMinAudioUs = minAudioField.getLong(loadControl);
            long stockMinVideoUs = minVideoField != null ? minVideoField.getLong(loadControl) : 0L;
            long stockMaxUs = maxField.getLong(loadControl);
            long stockPlaybackUs = playbackField != null ? playbackField.getLong(loadControl) : 0L;
            long stockRebufferUs = rebufferField != null ? rebufferField.getLong(loadControl) : 0L;

            long targetMinAudioUs = Math.max(stockMinAudioUs, cfg.minBufferMs * 1000L);
            long targetMinVideoUs = stockMinVideoUs;
            long targetMaxUs = Math.max(
                    Math.max(stockMaxUs, cfg.maxBufferMs * 1000L),
                    Math.max(targetMinAudioUs, targetMinVideoUs));
            long targetPlaybackUs = Math.min(targetMinAudioUs, Math.max(stockPlaybackUs, cfg.playbackBufferMs * 1000L));
            long targetRebufferUs = Math.min(targetMinAudioUs, Math.max(stockRebufferUs, cfg.rebufferMs * 1000L));

            minAudioField.setLong(loadControl, targetMinAudioUs);
            maxField.setLong(loadControl, targetMaxUs);
            if (playbackField != null) playbackField.setLong(loadControl, targetPlaybackUs);
            if (rebufferField != null) rebufferField.setLong(loadControl, targetRebufferUs);

            logInfo(String.format(
                    "PreBuffer applied: profile=%d minAudioMs=%d minVideoMs=%d maxMs=%d startMs=%d rebufferMs=%d",
                    cfg.profile,
                    targetMinAudioUs / 1000L,
                    targetMinVideoUs / 1000L,
                    targetMaxUs / 1000L,
                    targetPlaybackUs / 1000L,
                    targetRebufferUs / 1000L));
        } catch (Throwable t) {
            logWarn("PreBuffer: failed applying durations safely", t);
        }
    }

    private static void logInfo(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    private static void logWarn(String message, Throwable error) {
        try {
            if (error != null) Log.w(TAG, message, error);
            else Log.w(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    private static Field findLongField(Class<?> cls, String... names) {
        for (String name : names) {
            Class<?> current = cls;
            while (current != null && current != Object.class) {
                try {
                    Field f = current.getDeclaredField(name);
                    if (f.getType() == long.class) {
                        f.setAccessible(true);
                        return f;
                    }
                } catch (NoSuchFieldException ignored) {
                }
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private static int clampProfile(int profile) {
        if (profile < PROFILE_NORMAL || profile > PROFILE_LOSSLESS_MAX) return PROFILE_BALANCED;
        return profile;
    }
}

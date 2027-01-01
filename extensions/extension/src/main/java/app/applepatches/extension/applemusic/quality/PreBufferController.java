package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

/**
 * Runtime configuration for ExoPlayer {@code DefaultLoadControl} in-memory buffer durations.
 * Does not modify disk or HTTP caching.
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

    public static int resolveMinBufferMs(int stockMinMs) {
        if (!AudioQualityFeatures.preBuffer()) return stockMinMs;
        Config cfg = configForProfile(cachedProfile);
        if (cfg.profile == PROFILE_NORMAL) return stockMinMs;
        int chosen = Math.max(stockMinMs, cfg.minBufferMs);
        Log.i(TAG, "PreBuffer applied: profile=" + cfg.profile + " minMs=" + chosen);
        return chosen;
    }

    public static int resolveMaxBufferMs(int stockMaxMs) {
        if (!AudioQualityFeatures.preBuffer()) return stockMaxMs;
        Config cfg = configForProfile(cachedProfile);
        if (cfg.profile == PROFILE_NORMAL) return stockMaxMs;
        return Math.max(Math.max(stockMaxMs, cfg.maxBufferMs), cfg.minBufferMs);
    }

    public static int resolvePlaybackBufferMs(int stockPlaybackMs) {
        if (!AudioQualityFeatures.preBuffer()) return stockPlaybackMs;
        Config cfg = configForProfile(cachedProfile);
        if (cfg.profile == PROFILE_NORMAL) return stockPlaybackMs;
        return Math.min(cfg.minBufferMs, Math.max(stockPlaybackMs, cfg.playbackBufferMs));
    }

    public static int resolveRebufferMs(int stockRebufferMs) {
        if (!AudioQualityFeatures.preBuffer()) return stockRebufferMs;
        Config cfg = configForProfile(cachedProfile);
        if (cfg.profile == PROFILE_NORMAL) return stockRebufferMs;
        return Math.min(cfg.minBufferMs, Math.max(stockRebufferMs, cfg.rebufferMs));
    }

    private static int clampProfile(int profile) {
        if (profile < PROFILE_NORMAL || profile > PROFILE_LOSSLESS_MAX) return PROFILE_BALANCED;
        return profile;
    }
}

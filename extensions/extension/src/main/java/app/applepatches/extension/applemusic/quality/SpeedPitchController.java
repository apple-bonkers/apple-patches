package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.ByteBuffer;
import java.util.WeakHashMap;

/**
 * Runtime controller for Speed &amp; Pitch presets. All speed resampling, pitch shifting, and
 * Schroeder reverb run inside {@link SpeedPitchAudioProcessor} on ExoPlayer's audio thread via
 * {@link SpeedPitchDsp} — no cross-thread {@code MediaClock.setPlaybackParameters} mutations are
 * performed on {@code SVAudioRendererV2}.
 */
public final class SpeedPitchController {
    private static final String PREFS_NAME = "applepatches_speed_pitch";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PRESET = "preset";
    private static final String KEY_SPEED = "speed";
    private static final String KEY_PITCH = "pitch_st";
    private static final String KEY_REVERB = "reverb_pct";
    private static final String KEY_LINK = "link_speed_pitch";

    private static volatile Context appContext;
    private static volatile SpeedPitchDsp.Params cachedParams = SpeedPitchDsp.Params.defaults();
    private static final WeakHashMap<Object, SpeedPitchDsp> PROCESSORS = new WeakHashMap<>();

    // Speed-scaled lyrics clock state (guards against AudioTrack advancing at 1.0x while resampled PCM plays at speed*x).
    private static final Object LYRICS_CLOCK_LOCK = new Object();
    private static final long SEEK_JUMP_THRESHOLD_MS = 1500L;
    private static boolean lyricsClockInitialized;
    private static long lyricsAnchorRawMs;
    private static double lyricsAnchorVirtualMs;
    private static long lyricsLastRawMs;
    private static float lyricsLastSpeed = 1.0f;

    private SpeedPitchController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        cachedParams = loadParams(appContext);
    }

    public static SpeedPitchDsp.Params currentParams() {
        return cachedParams;
    }

    public static boolean isSpeedPitchActive() {
        if (!AudioQualityFeatures.speedPitch()) return false;
        return cachedParams.hasSpeedOrPitchChange();
    }

    /**
     * Scales a raw playback position (ms) into the song's true timeline position when
     * {@link SpeedPitchDsp} is resampling audio at a speed other than {@code 1.0x}.
     * Re-anchors cleanly on seeks, new tracks, and mid-song preset changes.
     */
    public static long adjustLyricsPositionMs(long rawPositionMs) {
        if (rawPositionMs < 0L) return rawPositionMs;
        float speed = 1.0f;
        if (AudioQualityFeatures.speedPitch()) {
            SpeedPitchDsp.Params p = cachedParams;
            if (p.enabled && Math.abs(p.speed - 1.0f) >= 0.005f
                    && !EightDAudioController.isBypassedForBitPerfect(appContext)) {
                speed = SpeedPitchDsp.clampSpeed(p.speed);
            }
        }
        return adjustLyricsPositionMs(rawPositionMs, speed);
    }

    static long adjustLyricsPositionMs(long rawPositionMs, float speed) {
        if (rawPositionMs < 0L) return rawPositionMs;
        synchronized (LYRICS_CLOCK_LOCK) {
            if (!lyricsClockInitialized) {
                lyricsClockInitialized = true;
                lyricsAnchorRawMs = rawPositionMs;
                lyricsAnchorVirtualMs = rawPositionMs;
                lyricsLastRawMs = rawPositionMs;
                lyricsLastSpeed = speed;
                return rawPositionMs;
            }
            long stepRaw = rawPositionMs - lyricsLastRawMs;
            if (stepRaw < -SEEK_JUMP_THRESHOLD_MS || stepRaw > SEEK_JUMP_THRESHOLD_MS) {
                // Seek, skip, or new track: re-anchor to the new position directly.
                lyricsAnchorRawMs = rawPositionMs;
                lyricsAnchorVirtualMs = rawPositionMs;
                lyricsLastRawMs = rawPositionMs;
                lyricsLastSpeed = speed;
                return rawPositionMs;
            }
            double currentVirtual = lyricsAnchorVirtualMs + (rawPositionMs - lyricsAnchorRawMs) * lyricsLastSpeed;
            if (Math.abs(speed - lyricsLastSpeed) >= 0.001f) {
                // Mid-song speed change: keep the current song position continuous.
                lyricsAnchorRawMs = rawPositionMs;
                lyricsAnchorVirtualMs = currentVirtual;
                lyricsLastSpeed = speed;
            } else if (Math.abs(speed - 1.0f) < 0.005f) {
                lyricsAnchorRawMs = rawPositionMs;
                lyricsAnchorVirtualMs = rawPositionMs;
                currentVirtual = rawPositionMs;
            }
            lyricsLastRawMs = rawPositionMs;
            return Math.max(0L, Math.round(currentVirtual));
        }
    }

    static void resetLyricsClockForTest() {
        synchronized (LYRICS_CLOCK_LOCK) {
            lyricsClockInitialized = false;
            lyricsAnchorRawMs = 0L;
            lyricsAnchorVirtualMs = 0.0;
            lyricsLastRawMs = 0L;
            lyricsLastSpeed = 1.0f;
        }
    }

    public static SpeedPitchDsp.Params loadParams(Context context) {
        if (context == null) return SpeedPitchDsp.Params.defaults();
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
        int preset = prefs.getInt(KEY_PRESET, SpeedPitchDsp.PRESET_NORMAL);
        float speed = prefs.getFloat(KEY_SPEED, 1.0f);
        float pitch = prefs.getFloat(KEY_PITCH, 0f);
        int reverb = prefs.getInt(KEY_REVERB, 0);
        boolean link = prefs.getBoolean(KEY_LINK, true);
        return new SpeedPitchDsp.Params(enabled, preset, speed, pitch, reverb, link);
    }

    public static void saveParams(Context context, SpeedPitchDsp.Params params) {
        if (params == null) return;
        cachedParams = params;
        if (context != null) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_ENABLED, params.enabled)
                    .putInt(KEY_PRESET, params.preset)
                    .putFloat(KEY_SPEED, params.speed)
                    .putFloat(KEY_PITCH, params.pitchSemitones)
                    .putInt(KEY_REVERB, params.reverbPercent)
                    .putBoolean(KEY_LINK, params.linkSpeedPitch)
                    .apply();
        }
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return false;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.isActive()) return false;
        if (!SpeedPitchDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;
        return !EightDAudioController.isBypassedForBitPerfect(appContext);
    }

    public static int estimateOutputBytes(Object processor, int inputBytes,
                                          int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return 0;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.isActive()) return 0;
        if (!SpeedPitchDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return 0;
        if (EightDAudioController.isBypassedForBitPerfect(appContext)) return 0;
        return SpeedPitchDsp.estimateOutputBytes(inputBytes, channelCount, encoding, p);
    }

    public static boolean process(Object processor, ByteBuffer input, ByteBuffer output,
                                  int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return false;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.isActive()) return false;
        SpeedPitchDsp dsp;
        synchronized (PROCESSORS) {
            dsp = PROCESSORS.get(processor);
            if (dsp == null) {
                dsp = new SpeedPitchDsp();
                PROCESSORS.put(processor, dsp);
            }
        }
        return dsp.process(input, output, sampleRateHz, channelCount, encoding, p);
    }

    public static void flush(Object processor) {
        synchronized (PROCESSORS) {
            SpeedPitchDsp dsp = PROCESSORS.get(processor);
            if (dsp != null) dsp.flush();
        }
    }

    public static void reset(Object processor) {
        synchronized (PROCESSORS) {
            SpeedPitchDsp dsp = PROCESSORS.remove(processor);
            if (dsp != null) dsp.reset();
        }
    }
}

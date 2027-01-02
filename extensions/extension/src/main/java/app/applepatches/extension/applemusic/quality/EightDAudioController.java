package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioTrack;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Runtime controller bridging ExoPlayer's {@link EightDAudioProcessor} with persisted preferences,
 * continuous cross-track orbit phase, and USB Bit-Perfect / Dolby Atmos bypass rules.
 */
public final class EightDAudioController {
    private static final String PREFS_NAME = "applepatches_eight_d_audio";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PRESET = "preset";
    private static final String KEY_SPEED = "speed_seconds";
    private static final String KEY_WIDTH = "width_percent";
    private static final String KEY_REVERB = "reverb_percent";
    private static final String KEY_DIRECTION = "direction";
    private static final long BYPASS_CACHE_TTL_MS = 100L;

    private static volatile Context appContext;
    private static volatile EightDDsp.Params cachedParams = EightDDsp.Params.defaults();
    private static volatile long bitPerfectCacheUntilMs;
    private static volatile boolean bitPerfectCacheValue;
    private static final WeakHashMap<Object, EightDDsp> PROCESSORS = new WeakHashMap<>();
    // Shared phase bits so new/flushed processors resume rotation without jumping to center.
    private static final AtomicLong SHARED_PHASE_BITS = new AtomicLong(Double.doubleToLongBits(0.0));

    private EightDAudioController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        cachedParams = loadParams(appContext);
    }

    public static EightDDsp.Params currentParams() {
        return cachedParams;
    }

    public static EightDDsp.Params loadParams(Context context) {
        if (context == null) return EightDDsp.Params.defaults();
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
        int preset = prefs.getInt(KEY_PRESET, EightDDsp.PRESET_CLASSIC_ORBIT);
        int speed = prefs.getInt(KEY_SPEED, EightDDsp.DEFAULT_SPEED_SECONDS);
        int width = prefs.getInt(KEY_WIDTH, EightDDsp.DEFAULT_WIDTH_PERCENT);
        int reverb = prefs.getInt(KEY_REVERB, EightDDsp.DEFAULT_REVERB_PERCENT);
        int direction = prefs.getInt(KEY_DIRECTION, EightDDsp.DEFAULT_DIRECTION);
        return new EightDDsp.Params(enabled, preset, speed, width, reverb, direction);
    }

    public static void saveParams(Context context, EightDDsp.Params params) {
        if (params == null) return;
        cachedParams = params;
        if (context == null) return;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, params.enabled)
                .putInt(KEY_PRESET, params.preset)
                .putInt(KEY_SPEED, params.speedSeconds)
                .putInt(KEY_WIDTH, params.widthPercent)
                .putInt(KEY_REVERB, params.reverbPercent)
                .putInt(KEY_DIRECTION, params.direction)
                .apply();
    }

    static boolean isBypassedForBitPerfect(Context context) {
        if (!AudioQualityFeatures.usbDacOutput() || context == null) return false;
        try {
            if (UsbDirectAudioEngine.isStreamOrClaimActiveFast()) return true;
        } catch (Throwable ignored) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        if (now > 0L && now < bitPerfectCacheUntilMs) {
            return bitPerfectCacheValue;
        }
        boolean active = queryBitPerfectTrackActive();
        if (now > 0L) {
            bitPerfectCacheValue = active;
            bitPerfectCacheUntilMs = now + BYPASS_CACHE_TTL_MS;
        }
        return active;
    }

    static boolean isBypassedForBitPerfectFresh(Context context) {
        if (!AudioQualityFeatures.usbDacOutput() || context == null) return false;
        try {
            if (UsbDirectAudioEngine.isStreamOrClaimActiveFast()) return true;
        } catch (Throwable ignored) {
            return false;
        }
        boolean active = queryBitPerfectTrackActive();
        long now = SystemClock.uptimeMillis();
        if (now > 0L) {
            bitPerfectCacheValue = active;
            bitPerfectCacheUntilMs = now + BYPASS_CACHE_TTL_MS;
        }
        return active;
    }

    private static boolean queryBitPerfectTrackActive() {
        try {
            AudioTrack liveTrack = AudioQualityMonitor.getActiveAudioTrack();
            if (liveTrack == null) return false;
            AudioDeviceInfo routed = liveTrack.getRoutedDevice();
            return AudioQualityBitPerfect.isBitPerfectTrackActive(liveTrack, routed != null ? routed.getId() : -1);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isBypassedForBinaural() {
        try {
            return SpatialRenditions.playingBinaural();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.eightDAudio()) return false;
        EightDDsp.Params params = cachedParams;
        if (!params.enabled) return false;
        if (!EightDDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;
        if (isBypassedForBinaural()) return false;
        if (isBypassedForBitPerfect(appContext)) return false;
        return true;
    }

    public static boolean process(Object processor, ByteBuffer input, ByteBuffer output,
                                  int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.eightDAudio()) return false;
        EightDDsp.Params params = cachedParams;
        if (!params.enabled) return false;
        EightDDsp dsp;
        synchronized (PROCESSORS) {
            dsp = PROCESSORS.get(processor);
            if (dsp == null) {
                dsp = new EightDDsp(Double.longBitsToDouble(SHARED_PHASE_BITS.get()));
                PROCESSORS.put(processor, dsp);
            }
        }
        boolean handled = dsp.process(input, output, sampleRateHz, channelCount, encoding, params);
        if (handled) {
            SHARED_PHASE_BITS.set(Double.doubleToLongBits(dsp.getPhase()));
        }
        return handled;
    }

    public static void flush(Object processor) {
        synchronized (PROCESSORS) {
            EightDDsp dsp = PROCESSORS.get(processor);
            if (dsp != null) {
                SHARED_PHASE_BITS.set(Double.doubleToLongBits(dsp.getPhase()));
                dsp.flush();
            }
        }
    }

    public static void reset(Object processor) {
        synchronized (PROCESSORS) {
            EightDDsp dsp = PROCESSORS.remove(processor);
            if (dsp != null) {
                SHARED_PHASE_BITS.set(Double.doubleToLongBits(dsp.getPhase()));
                dsp.reset();
            }
        }
    }
}

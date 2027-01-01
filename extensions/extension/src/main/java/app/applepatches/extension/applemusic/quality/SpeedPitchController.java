package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Runtime controller for Speed & Pitch presets: applies ExoPlayer {@code PlaybackParameters(speed, pitch)}
 * to active renderers and runs {@link SpeedPitchDsp} reverb in {@link SpeedPitchAudioProcessor}.
 * Pauses AutoMix tempo-matching while active.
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
    private static final Set<Object> RENDERERS =
            Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));

    private static volatile boolean reflectionReady;
    private static Constructor<?> playbackParamsCtor;
    private static Object defaultPlaybackParams;
    private static Method setPlaybackParamsMethod;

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
        applyToTrackedRenderers();
    }

    public static void registerRenderer(Object renderer) {
        if (renderer == null) return;
        RENDERERS.add(renderer);
        if (isSpeedPitchActive() && !EightDAudioController.isBypassedForBitPerfect(appContext)) {
            applyToRenderer(renderer);
        }
    }

    private static void applyToTrackedRenderers() {
        Object[] snapshot;
        synchronized (RENDERERS) {
            snapshot = RENDERERS.toArray();
        }
        for (Object r : snapshot) {
            if (r != null) applyToRenderer(r);
        }
    }

    private static void applyToRenderer(Object renderer) {
        try {
            ensureReflection(renderer);
            if (setPlaybackParamsMethod == null || !setPlaybackParamsMethod.getDeclaringClass().isInstance(renderer)) {
                return;
            }
            SpeedPitchDsp.Params p = cachedParams;
            boolean bypassed = !AudioQualityFeatures.speedPitch()
                    || !p.enabled
                    || EightDAudioController.isBypassedForBitPerfect(appContext);
            Object target = (bypassed || !p.hasSpeedOrPitchChange())
                    ? defaultPlaybackParams
                    : playbackParamsCtor.newInstance(p.speed, p.pitchRatio());
            setPlaybackParamsMethod.invoke(renderer, target);
        } catch (Throwable ignored) {
        }
    }

    private static void ensureReflection(Object renderer) {
        if (reflectionReady) return;
        synchronized (SpeedPitchController.class) {
            if (reflectionReady) return;
            try {
                ClassLoader cl = renderer.getClass().getClassLoader();
                Class<?> paramsCls = Class.forName("com.google.android.exoplayer2.PlaybackParameters", false, cl);
                playbackParamsCtor = paramsCls.getConstructor(float.class, float.class);
                try {
                    defaultPlaybackParams = paramsCls.getField("DEFAULT").get(null);
                } catch (Throwable ignored) {
                    defaultPlaybackParams = playbackParamsCtor.newInstance(1.0f, 1.0f);
                }
                Class<?> mediaClockCls = Class.forName("com.google.android.exoplayer2.util.MediaClock", false, cl);
                setPlaybackParamsMethod = mediaClockCls.getMethod("setPlaybackParameters", paramsCls);
            } catch (Throwable ignored) {
            }
            reflectionReady = true;
        }
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return false;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.hasReverb()) return false;
        if (!SpeedPitchDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;
        return !EightDAudioController.isBypassedForBitPerfect(appContext);
    }

    public static boolean process(Object processor, ByteBuffer input, ByteBuffer output,
                                  int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return false;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.hasReverb()) return false;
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

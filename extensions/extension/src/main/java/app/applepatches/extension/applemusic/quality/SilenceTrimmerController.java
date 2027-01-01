package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.ByteBuffer;
import java.util.WeakHashMap;

/**
 * Runtime controller for {@link SilenceTrimmerAudioProcessor}. Bypasses automatically during
 * USB DAC bit-perfect playback.
 */
public final class SilenceTrimmerController {
    private static final String PREFS_NAME = "applepatches_silence_trimmer";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_THRESHOLD_DB = "threshold_db";
    private static final String KEY_MIN_SILENCE_MS = "min_silence_ms";
    private static final String KEY_EDGES_ONLY = "edges_only";

    private static volatile Context appContext;
    private static volatile SilenceTrimmerDsp.Params cachedParams = SilenceTrimmerDsp.Params.defaults();
    private static final WeakHashMap<Object, SilenceTrimmerDsp> PROCESSORS = new WeakHashMap<>();

    private SilenceTrimmerController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        cachedParams = loadParams(appContext);
    }

    public static SilenceTrimmerDsp.Params currentParams() {
        return cachedParams;
    }

    public static SilenceTrimmerDsp.Params loadParams(Context context) {
        if (context == null) return SilenceTrimmerDsp.Params.defaults();
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
        int threshold = prefs.getInt(KEY_THRESHOLD_DB, SilenceTrimmerDsp.DEFAULT_THRESHOLD_DB);
        int minMs = prefs.getInt(KEY_MIN_SILENCE_MS, SilenceTrimmerDsp.DEFAULT_MIN_SILENCE_MS);
        boolean edgesOnly = prefs.getBoolean(KEY_EDGES_ONLY, false);
        return new SilenceTrimmerDsp.Params(enabled, threshold, minMs, edgesOnly);
    }

    public static void saveParams(Context context, SilenceTrimmerDsp.Params params) {
        if (params == null) return;
        cachedParams = params;
        if (context == null) return;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, params.enabled)
                .putInt(KEY_THRESHOLD_DB, params.thresholdDb)
                .putInt(KEY_MIN_SILENCE_MS, params.minSilenceMs)
                .putBoolean(KEY_EDGES_ONLY, params.edgesOnly)
                .apply();
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.silenceTrimmer()) return false;
        if (!cachedParams.enabled) return false;
        if (!SilenceTrimmerDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;
        return !EightDAudioController.isBypassedForBitPerfect(appContext);
    }

    public static int process(Object processor, ByteBuffer input, ByteBuffer output,
                              int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.silenceTrimmer() || !cachedParams.enabled) return -1;
        SilenceTrimmerDsp dsp;
        synchronized (PROCESSORS) {
            dsp = PROCESSORS.get(processor);
            if (dsp == null) {
                dsp = new SilenceTrimmerDsp();
                PROCESSORS.put(processor, dsp);
            }
        }
        return dsp.process(input, output, sampleRateHz, channelCount, encoding, cachedParams);
    }

    public static void flush(Object processor) {
        synchronized (PROCESSORS) {
            SilenceTrimmerDsp dsp = PROCESSORS.get(processor);
            if (dsp != null) dsp.flush();
        }
    }

    public static void reset(Object processor) {
        synchronized (PROCESSORS) {
            SilenceTrimmerDsp dsp = PROCESSORS.remove(processor);
            if (dsp != null) dsp.reset();
        }
    }
}

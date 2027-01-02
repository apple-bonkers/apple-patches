package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.WeakHashMap;

/**
 * Runtime coordinator for Spatial Audio (Phase 1 Spatializer bridge, Phase 2 universal
 * pure-Java SpatialDsp processor, Phase 3 per-device Sony/Sennheiser profiles).
 */
public final class SpatialAudioController {
    private static final String TAG = "ApplepatchesSpatial";
    private static final String PREFS = "applepatches_spatial";
    private static final String KEY_MODE = "mode";
    private static final String KEY_WIDTH = "width";
    private static final String KEY_CROSSFEED = "crossfeed";
    private static final String KEY_AMBIANCE = "ambiance";
    private static final String KEY_HEAD_TRACKING = "head_tracking";
    private static final String KEY_REMEMBER_PREFIX = "dev_enabled:";
    private static final String KEY_DEV_PREFIX = "dev:";

    @SuppressWarnings("unchecked")
    private static final WeakReference<SpatialDsp>[] EMPTY_DSP_REFS = (WeakReference<SpatialDsp>[]) new WeakReference<?>[0];

    private static final WeakHashMap<Object, SpatialDsp> PROCESSORS = new WeakHashMap<>();
    private static volatile WeakReference<SpatialDsp>[] processorRefs = EMPTY_DSP_REFS;
    private static volatile Context appContext;
    private static volatile SharedPreferences prefs;
    private static volatile SpatialDsp.Params cachedParams = SpatialDsp.Params.defaults();
    private static volatile SpatialHeadTracker headTracker;
    private static volatile String lastDeviceKey = SpatialDeviceProfiles.KEY_GLOBAL;
    private static volatile String lastDeviceName = "";

    private SpatialAudioController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        appContext = app;
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        headTracker = new SpatialHeadTracker(app, (yaw, pitch, roll) -> {
            WeakReference<SpatialDsp>[] refs = processorRefs;
            for (WeakReference<SpatialDsp> ref : refs) {
                SpatialDsp dsp = ref.get();
                if (dsp != null) dsp.setHeadOrientation(yaw, pitch, roll);
            }
        });
        AudioPipelineHooks.registerPassthroughPolicy(SpatialAudioController::allowPassthrough);
        reloadActiveParams();
    }

    public static SpatialDsp.Params currentParams() {
        return cachedParams;
    }

    static boolean allowPassthrough(String mimeType) {
        if (!AudioQualityFeatures.spatialAudio()) return true;
        if (mimeType == null) return true;
        SpatialDsp.Params params = cachedParams;
        // Force decoded PCM only when built-in binaural DSP or OS Spatializer (for Pixel head tracking)
        // needs discrete multichannel PCM rather than a compressed Dolby bitstream.
        boolean wantsDecodedDolby = params.mode == SpatialDsp.MODE_BINAURAL_ATMOS
                || (params.mode == SpatialDsp.MODE_OS_SPATIALIZER && params.headTrackingEnabled);
        if (!wantsDecodedDolby) return true;
        boolean isDolby = "audio/eac3-joc".equalsIgnoreCase(mimeType)
                || "audio/eac3".equalsIgnoreCase(mimeType)
                || "audio/ac3".equalsIgnoreCase(mimeType)
                || "audio/ac4".equalsIgnoreCase(mimeType);
        if (!isDolby) return true;
        return !hasPlatformDecoder(mimeType);
    }

    private static boolean hasPlatformDecoder(String mimeType) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (mimeType.equalsIgnoreCase(type)) {
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Decoder probe failed for " + mimeType, t);
        }
        return false;
    }

    static synchronized void reloadActiveParams() {
        SharedPreferences sp = prefs;
        if (sp == null) return;
        DeviceInfo active = probeActiveDevice(appContext);
        lastDeviceKey = active.key;
        lastDeviceName = active.name;
        if (sp.getBoolean(KEY_REMEMBER_PREFIX + active.key, false)) {
            cachedParams = readParams(sp, KEY_DEV_PREFIX + active.key + ":");
        } else {
            cachedParams = readParams(sp, "");
        }
        updateHeadTrackerState();
    }

    private static SpatialDsp.Params readParams(SharedPreferences sp, String prefix) {
        return new SpatialDsp.Params(
                sp.getInt(prefix + KEY_MODE, SpatialDsp.MODE_OFF),
                sp.getInt(prefix + KEY_WIDTH, SpatialDsp.DEFAULT_WIDTH),
                sp.getInt(prefix + KEY_CROSSFEED, SpatialDsp.DEFAULT_CROSSFEED),
                sp.getInt(prefix + KEY_AMBIANCE, SpatialDsp.DEFAULT_AMBIANCE),
                sp.getBoolean(prefix + KEY_HEAD_TRACKING, true)
        );
    }

    private static void writeParams(SharedPreferences.Editor editor, String prefix, SpatialDsp.Params params) {
        editor.putInt(prefix + KEY_MODE, params.mode)
                .putInt(prefix + KEY_WIDTH, params.widthPercent)
                .putInt(prefix + KEY_CROSSFEED, params.crossfeedPercent)
                .putInt(prefix + KEY_AMBIANCE, params.ambiancePercent)
                .putBoolean(prefix + KEY_HEAD_TRACKING, params.headTrackingEnabled);
    }

    static synchronized void saveParams(SpatialDsp.Params params, boolean saveForCurrentDevice) {
        SharedPreferences sp = prefs;
        if (sp == null || params == null) return;
        DeviceInfo active = probeActiveDevice(appContext);
        lastDeviceKey = active.key;
        lastDeviceName = active.name;
        SharedPreferences.Editor editor = sp.edit();
        if (saveForCurrentDevice) {
            editor.putBoolean(KEY_REMEMBER_PREFIX + active.key, true);
            writeParams(editor, KEY_DEV_PREFIX + active.key + ":", params);
        } else {
            writeParams(editor, "", params);
        }
        editor.apply();
        int previousMode = cachedParams.mode;
        cachedParams = params;
        updateHeadTrackerState();
        if (previousMode != params.mode) {
            PlaybackQualitySwitch.notifyAudioQualityChanged();
            AudioQualityMonitor.notifyUsbDirectStateChanged();
        }
    }

    static boolean hasProfileForCurrentDevice() {
        SharedPreferences sp = prefs;
        if (sp == null) return false;
        DeviceInfo active = probeActiveDevice(appContext);
        return sp.getBoolean(KEY_REMEMBER_PREFIX + active.key, false);
    }

    static synchronized void setRememberForCurrentDevice(boolean remember) {
        SharedPreferences sp = prefs;
        if (sp == null) return;
        DeviceInfo active = probeActiveDevice(appContext);
        SharedPreferences.Editor editor = sp.edit();
        if (remember) {
            editor.putBoolean(KEY_REMEMBER_PREFIX + active.key, true);
            writeParams(editor, KEY_DEV_PREFIX + active.key + ":", cachedParams);
        } else {
            editor.remove(KEY_REMEMBER_PREFIX + active.key);
            String prefix = KEY_DEV_PREFIX + active.key + ":";
            editor.remove(prefix + KEY_MODE)
                    .remove(prefix + KEY_WIDTH)
                    .remove(prefix + KEY_CROSSFEED)
                    .remove(prefix + KEY_AMBIANCE)
                    .remove(prefix + KEY_HEAD_TRACKING);
        }
        editor.apply();
        reloadActiveParams();
    }

    static void recenterHeadTracker() {
        SpatialHeadTracker ht = headTracker;
        if (ht != null) ht.recenter();
    }

    private static void updateHeadTrackerState() {
        SpatialHeadTracker ht = headTracker;
        if (ht == null) return;
        SpatialDsp.Params params = cachedParams;
        if (params.headTrackingEnabled && params.mode == SpatialDsp.MODE_BINAURAL_ATMOS && ht.isSensorAvailable()) {
            ht.start();
        } else {
            ht.stop();
        }
    }

    static SpatialDeviceProfiles.StatusSnapshot captureStatus(Context context) {
        Context ctx = context != null ? context : appContext;
        if (ctx != null && prefs == null) initialize(ctx);
        reloadActiveParams();
        SpatializerBridge.PlatformState plat = SpatializerBridge.queryPlatformState(ctx);
        DeviceInfo active = probeActiveDevice(ctx);
        boolean binauralPlaying = SpatialRenditions.playingBinaural();
        boolean bitPerfect = EightDAudioController.isBypassedForBitPerfectFresh(ctx);
        return new SpatialDeviceProfiles.StatusSnapshot(
                plat.immersiveLevel,
                plat.available,
                plat.enabled,
                plat.headTrackerAvailable,
                SpatialDeviceProfiles.isSamsungDevice(Build.MANUFACTURER),
                SpatialDeviceProfiles.isPixelDevice(Build.MANUFACTURER, Build.MODEL),
                active.name,
                active.key,
                SpatialDeviceProfiles.isLikelySonyHeadTrackingHeadset(active.name),
                SpatialDeviceProfiles.isLikelySennheiserHeadset(active.name),
                cachedParams.mode,
                binauralPlaying,
                bitPerfect
        );
    }

    static boolean isBitPerfectOrDirectActive(Context context) {
        return EightDAudioController.isBypassedForBitPerfect(context);
    }

    // =========================================================================
    // ExoPlayer BaseAudioProcessor entry points (called from SpatialAudioProcessor)
    // =========================================================================

    public static int outputChannelCount(int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.spatialAudio()) return channelCount;
        SpatialDsp.Params params = cachedParams;
        if (!params.usesBuiltInDsp()) return channelCount;
        if (SpatialRenditions.playingBinaural() || isBitPerfectOrDirectActive(appContext)) return channelCount;
        if (!SpatialDsp.isSupportedEncoding(encoding) || !SpatialDsp.isSupportedSampleRate(sampleRateHz)) {
            return channelCount;
        }
        return SpatialDsp.outputChannelCount(params.mode, channelCount);
    }

    public static int outputBytesForInput(int inputBytes, int inputChannels, int outputChannels) {
        if (inputChannels <= 0 || outputChannels <= 0 || inputChannels == outputChannels) {
            return inputBytes;
        }
        return (int) (((long) inputBytes * outputChannels) / inputChannels);
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.spatialAudio()) return false;
        SpatialDsp.Params params = cachedParams;
        if (!params.usesBuiltInDsp()) return false;
        if (SpatialRenditions.playingBinaural() || isBitPerfectOrDirectActive(appContext)) return false;
        return SpatialDsp.isSupportedEncoding(encoding)
                && SpatialDsp.isSupportedSampleRate(sampleRateHz)
                && SpatialDsp.isSupportedChannelCount(params.mode, channelCount);
    }

    public static boolean process(
            Object processor,
            ByteBuffer input,
            ByteBuffer output,
            int sampleRateHz,
            int channelCount,
            int encoding) {
        SpatialDsp.Params params = cachedParams;
        if (!shouldProcess(processor, sampleRateHz, channelCount, encoding, params)) return false;
        SpatialDsp dsp;
        synchronized (PROCESSORS) {
            dsp = PROCESSORS.get(processor);
            if (dsp == null) {
                dsp = new SpatialDsp();
                PROCESSORS.put(processor, dsp);
                rebuildProcessorRefsLocked();
            }
        }
        return dsp.process(input, output, sampleRateHz, channelCount, encoding, params);
    }

    private static boolean shouldProcess(
            Object processor, int sampleRateHz, int channelCount, int encoding, SpatialDsp.Params params) {
        if (!AudioQualityFeatures.spatialAudio()) return false;
        if (!params.usesBuiltInDsp()) return false;
        if (SpatialRenditions.playingBinaural() || isBitPerfectOrDirectActive(appContext)) return false;
        return SpatialDsp.isSupportedEncoding(encoding)
                && SpatialDsp.isSupportedSampleRate(sampleRateHz)
                && SpatialDsp.isSupportedChannelCount(params.mode, channelCount);
    }

    public static void flush(Object processor) {
        SpatialDsp dsp;
        synchronized (PROCESSORS) {
            dsp = PROCESSORS.get(processor);
        }
        if (dsp != null) dsp.reset();
    }

    public static void reset(Object processor) {
        synchronized (PROCESSORS) {
            if (PROCESSORS.remove(processor) != null) {
                rebuildProcessorRefsLocked();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void rebuildProcessorRefsLocked() {
        int size = PROCESSORS.size();
        if (size == 0) {
            processorRefs = EMPTY_DSP_REFS;
            return;
        }
        WeakReference<SpatialDsp>[] next = (WeakReference<SpatialDsp>[]) new WeakReference<?>[size];
        int i = 0;
        for (SpatialDsp dsp : PROCESSORS.values()) {
            if (dsp != null) {
                next[i++] = new WeakReference<>(dsp);
            }
        }
        processorRefs = i == next.length ? next : Arrays.copyOf(next, i);
    }

    // =========================================================================
    // Active output device lookup
    // =========================================================================

    static final class DeviceInfo {
        final int type;
        final String name;
        final String key;

        DeviceInfo(int type, String name, String key) {
            this.type = type;
            this.name = name;
            this.key = key;
        }
    }

    static DeviceInfo probeActiveDevice(Context context) {
        if (context == null) {
            return new DeviceInfo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", SpatialDeviceProfiles.KEY_GLOBAL);
        }
        try {
            AudioManager am = context.getSystemService(AudioManager.class);
            if (am == null) {
                return new DeviceInfo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", SpatialDeviceProfiles.KEY_GLOBAL);
            }
            AudioDeviceInfo[] outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            AudioDeviceInfo best = null;
            int bestPrio = -1;
            if (outputs != null) {
                for (AudioDeviceInfo dev : outputs) {
                    if (dev == null || !dev.isSink()) continue;
                    int p = AudioQualityModels.outputDevicePriority(dev.getType());
                    if (p > bestPrio) {
                        bestPrio = p;
                        best = dev;
                    }
                }
            }
            if (best == null) {
                return new DeviceInfo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", SpatialDeviceProfiles.KEY_GLOBAL);
            }
            CharSequence pn = best.getProductName();
            String name = pn != null ? pn.toString().trim() : "";
            String addr = "";
            try {
                String rawAddr = best.getAddress();
                if (rawAddr != null) addr = rawAddr.trim();
            } catch (Throwable ignored) {
            }
            return new DeviceInfo(best.getType(), name, SpatialDeviceProfiles.deviceKey(best.getType(), name, addr));
        } catch (Throwable ignored) {
            return new DeviceInfo(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "", SpatialDeviceProfiles.KEY_GLOBAL);
        }
    }
}

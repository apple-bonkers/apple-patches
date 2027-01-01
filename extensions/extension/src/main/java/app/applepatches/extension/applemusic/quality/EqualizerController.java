package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioTrack;

import java.nio.ByteBuffer;
import java.util.WeakHashMap;

/**
 * Runtime controller for {@link EqualizerAudioProcessor} with per-output-device profiles
 * (Speaker, Bluetooth, Wired / USB) and automatic bypass during USB DAC bit-perfect playback.
 */
public final class EqualizerController {
    public static final int ROUTE_SPEAKER = 0;
    public static final int ROUTE_BLUETOOTH = 1;
    public static final int ROUTE_WIRED_USB = 2;

    private static final String PREFS_NAME = "applepatches_equalizer";
    private static final String KEY_ENABLED = "enabled";

    private static volatile Context appContext;
    private static volatile boolean enabledCached = false;
    private static volatile int activeRoute = ROUTE_SPEAKER;
    private static final EqualizerDsp.Profile[] ROUTE_PROFILES = {
            EqualizerDsp.Profile.flat(),
            EqualizerDsp.Profile.flat(),
            EqualizerDsp.Profile.flat()
    };
    private static final WeakHashMap<Object, EqualizerDsp> PROCESSORS = new WeakHashMap<>();

    private EqualizerController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        enabledCached = prefs.getBoolean(KEY_ENABLED, false);
        for (int route = 0; route < 3; route++) {
            ROUTE_PROFILES[route] = loadProfile(appContext, route);
        }
        activeRoute = detectCurrentRoute();
    }

    public static boolean isEnabled() {
        return enabledCached;
    }

    public static void setEnabled(Context context, boolean enabled) {
        enabledCached = enabled;
        if (context != null) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_ENABLED, enabled).apply();
        }
    }

    public static int detectCurrentRoute() {
        try {
            AudioTrack track = AudioQualityMonitor.getActiveAudioTrack();
            AudioDeviceInfo device = track != null ? track.getRoutedDevice() : null;
            if (device == null) return ROUTE_SPEAKER;
            int type = device.getType();
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                    || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    || type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    || type == AudioDeviceInfo.TYPE_BLE_BROADCAST
                    || type == AudioDeviceInfo.TYPE_HEARING_AID) {
                return ROUTE_BLUETOOTH;
            }
            if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                    || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                    || type == AudioDeviceInfo.TYPE_USB_DEVICE
                    || type == AudioDeviceInfo.TYPE_USB_ACCESSORY
                    || type == AudioDeviceInfo.TYPE_USB_HEADSET
                    || type == AudioDeviceInfo.TYPE_AUX_LINE
                    || type == AudioDeviceInfo.TYPE_LINE_ANALOG
                    || type == AudioDeviceInfo.TYPE_LINE_DIGITAL) {
                return ROUTE_WIRED_USB;
            }
        } catch (Throwable ignored) {
        }
        return ROUTE_SPEAKER;
    }

    public static int getActiveRoute() {
        return activeRoute;
    }

    public static EqualizerDsp.Profile getProfile(int route) {
        int r = clampRoute(route);
        return ROUTE_PROFILES[r];
    }

    public static EqualizerDsp.Profile getCurrentProfile() {
        return getProfile(activeRoute);
    }

    public static EqualizerDsp.Profile loadProfile(Context context, int route) {
        if (context == null) return EqualizerDsp.Profile.flat();
        int r = clampRoute(route);
        String p = "r" + r + "_";
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        int preset = prefs.getInt(p + "preset", EqualizerDsp.PRESET_FLAT);
        float preamp = prefs.getFloat(p + "preamp", 0f);
        float bass = prefs.getFloat(p + "bass", 0f);
        float treble = prefs.getFloat(p + "treble", 0f);
        float[] freqs = new float[EqualizerDsp.BAND_COUNT];
        float[] gains = new float[EqualizerDsp.BAND_COUNT];
        float[] qs = new float[EqualizerDsp.BAND_COUNT];
        for (int i = 0; i < EqualizerDsp.BAND_COUNT; i++) {
            freqs[i] = prefs.getFloat(p + "f" + i, AutoEqParser.STANDARD_FREQS[i]);
            gains[i] = prefs.getFloat(p + "g" + i, 0f);
            qs[i] = prefs.getFloat(p + "q" + i, EqualizerDsp.DEFAULT_BAND_Q);
        }
        return new EqualizerDsp.Profile(preset, preamp, bass, treble, freqs, gains, qs);
    }

    public static void saveProfile(Context context, int route, EqualizerDsp.Profile profile) {
        if (profile == null) return;
        int r = clampRoute(route);
        ROUTE_PROFILES[r] = profile;
        if (context == null) return;
        String p = "r" + r + "_";
        SharedPreferences.Editor ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        ed.putInt(p + "preset", profile.preset);
        ed.putFloat(p + "preamp", profile.preampDb);
        ed.putFloat(p + "bass", profile.bassShelfDb);
        ed.putFloat(p + "treble", profile.trebleShelfDb);
        for (int i = 0; i < EqualizerDsp.BAND_COUNT; i++) {
            ed.putFloat(p + "f" + i, profile.freqs[i]);
            ed.putFloat(p + "g" + i, profile.gainsDb[i]);
            ed.putFloat(p + "q" + i, profile.qs[i]);
        }
        ed.apply();
    }

    static boolean isBypassedForBitPerfect(Context context) {
        return EightDAudioController.isBypassedForBitPerfect(context);
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.equalizer()) return false;
        if (!enabledCached) return false;
        if (!EqualizerDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;
        if (isBypassedForBitPerfect(appContext)) return false;
        int route = detectCurrentRoute();
        activeRoute = route;
        return !ROUTE_PROFILES[route].isUnity();
    }

    public static boolean process(Object processor, ByteBuffer input, ByteBuffer output,
                                  int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.equalizer() || !enabledCached) return false;
        int route = detectCurrentRoute();
        activeRoute = route;
        EqualizerDsp.Profile profile = ROUTE_PROFILES[route];
        if (profile.isUnity()) return false;
        EqualizerDsp dsp;
        synchronized (PROCESSORS) {
            dsp = PROCESSORS.get(processor);
            if (dsp == null) {
                dsp = new EqualizerDsp();
                PROCESSORS.put(processor, dsp);
            }
        }
        return dsp.process(input, output, sampleRateHz, channelCount, encoding, profile);
    }

    public static void flush(Object processor) {
        synchronized (PROCESSORS) {
            EqualizerDsp dsp = PROCESSORS.get(processor);
            if (dsp != null) dsp.flush();
        }
    }

    public static void reset(Object processor) {
        synchronized (PROCESSORS) {
            EqualizerDsp dsp = PROCESSORS.remove(processor);
            if (dsp != null) dsp.reset();
        }
    }

    private static int clampRoute(int route) {
        if (route < 0 || route > 2) return ROUTE_SPEAKER;
        return route;
    }
}

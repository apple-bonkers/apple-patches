package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceInfo;
import android.media.AudioTrack;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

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
    private static final String KEY_SAVED_PROFILES = "saved_profiles";
    private static final int MAX_SAVED_PROFILES = 64;
    private static final long ROUTE_CACHE_TTL_MS = 100L;

    public static final class SavedProfile {
        public final String name;
        public final EqualizerDsp.Profile profile;

        public SavedProfile(String name, EqualizerDsp.Profile profile) {
            this.name = name;
            this.profile = profile;
        }
    }

    private static volatile Context appContext;
    private static volatile boolean enabledCached = false;
    private static volatile int activeRoute = ROUTE_SPEAKER;
    private static volatile long routeCacheUntilMs;
    private static final AtomicReferenceArray<EqualizerDsp.Profile> ROUTE_PROFILES =
            new AtomicReferenceArray<>(new EqualizerDsp.Profile[] {
                    EqualizerDsp.Profile.flat(),
                    EqualizerDsp.Profile.flat(),
                    EqualizerDsp.Profile.flat()
            });
    private static final WeakHashMap<Object, EqualizerDsp> PROCESSORS = new WeakHashMap<>();

    private EqualizerController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        enabledCached = prefs.getBoolean(KEY_ENABLED, false);
        for (int route = 0; route < 3; route++) {
            ROUTE_PROFILES.set(route, loadProfile(appContext, route));
        }
        activeRoute = detectCurrentRoute();
        long now = SystemClock.uptimeMillis();
        routeCacheUntilMs = now > 0L ? now + ROUTE_CACHE_TTL_MS : 0L;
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
        return ROUTE_PROFILES.get(r);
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
        ROUTE_PROFILES.set(r, profile);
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

    public static void saveProfile(Context context, int route, EqualizerDsp.Profile profile, String savedName) {
        saveProfile(context, route, profile);
        setActiveSavedName(context, route, savedName);
    }

    public static String getActiveSavedName(Context context, int route) {
        if (context == null) return null;
        int r = clampRoute(route);
        String name = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString("r" + r + "_saved_name", null);
        return (name == null || name.trim().isEmpty()) ? null : name.trim();
    }

    public static void setActiveSavedName(Context context, int route, String name) {
        if (context == null) return;
        int r = clampRoute(route);
        SharedPreferences.Editor ed = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit();
        String trimmed = name != null ? name.trim() : null;
        if (trimmed == null || trimmed.isEmpty()) {
            ed.remove("r" + r + "_saved_name");
        } else {
            ed.putString("r" + r + "_saved_name", trimmed);
        }
        ed.apply();
    }

    public static List<SavedProfile> loadSavedProfiles(Context context) {
        List<SavedProfile> result = new ArrayList<>();
        if (context == null) return result;
        String raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_SAVED_PROFILES, null);
        if (raw == null || raw.isEmpty()) return result;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                String name = obj.optString("name", "").trim();
                if (name.isEmpty()) continue;
                int preset = obj.optInt("preset", EqualizerDsp.PRESET_AUTO_EQ);
                float preamp = (float) obj.optDouble("preamp", 0.0);
                float bass = (float) obj.optDouble("bass", 0.0);
                float treble = (float) obj.optDouble("treble", 0.0);
                float[] freqs = readFloatArray(obj.optJSONArray("freqs"), AutoEqParser.STANDARD_FREQS);
                float[] gains = readFloatArray(obj.optJSONArray("gains"), new float[EqualizerDsp.BAND_COUNT]);
                float[] defaultQs = new float[EqualizerDsp.BAND_COUNT];
                java.util.Arrays.fill(defaultQs, EqualizerDsp.DEFAULT_BAND_Q);
                float[] qs = readFloatArray(obj.optJSONArray("qs"), defaultQs);
                result.add(new SavedProfile(name,
                        new EqualizerDsp.Profile(preset, preamp, bass, treble, freqs, gains, qs)));
            }
        } catch (JSONException ignored) {
        }
        return result;
    }

    public static void saveNamedProfile(Context context, String name, EqualizerDsp.Profile profile) {
        if (context == null || profile == null || name == null) return;
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return;
        List<SavedProfile> list = loadSavedProfiles(context);
        int existing = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).name.equalsIgnoreCase(trimmed)) {
                existing = i;
                break;
            }
        }
        SavedProfile entry = new SavedProfile(trimmed, profile);
        if (existing >= 0) {
            list.set(existing, entry);
        } else {
            if (list.size() >= MAX_SAVED_PROFILES) {
                list.remove(0);
            }
            list.add(entry);
        }
        persistSavedProfiles(context, list);
    }

    public static boolean renameSavedProfile(Context context, String oldName, String newName) {
        if (context == null || oldName == null || newName == null) return false;
        String trimmedOld = oldName.trim();
        String trimmedNew = newName.trim();
        if (trimmedOld.isEmpty() || trimmedNew.isEmpty()) return false;
        List<SavedProfile> list = loadSavedProfiles(context);
        int targetIndex = -1;
        for (int i = 0; i < list.size(); i++) {
            String current = list.get(i).name;
            if (current.equalsIgnoreCase(trimmedOld)) {
                targetIndex = i;
            } else if (current.equalsIgnoreCase(trimmedNew)) {
                return false;
            }
        }
        if (targetIndex < 0) return false;
        SavedProfile oldEntry = list.get(targetIndex);
        list.set(targetIndex, new SavedProfile(trimmedNew, oldEntry.profile));
        persistSavedProfiles(context, list);
        for (int r = 0; r < 3; r++) {
            String active = getActiveSavedName(context, r);
            if (active != null && active.equalsIgnoreCase(trimmedOld)) {
                setActiveSavedName(context, r, trimmedNew);
            }
        }
        return true;
    }

    public static boolean deleteSavedProfile(Context context, String name) {
        if (context == null || name == null) return false;
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return false;
        List<SavedProfile> list = loadSavedProfiles(context);
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).name.equalsIgnoreCase(trimmed)) {
                list.remove(i);
                removed = true;
            }
        }
        if (removed) {
            persistSavedProfiles(context, list);
            for (int r = 0; r < 3; r++) {
                String active = getActiveSavedName(context, r);
                if (active != null && active.equalsIgnoreCase(trimmed)) {
                    setActiveSavedName(context, r, null);
                }
            }
        }
        return removed;
    }

    private static void persistSavedProfiles(Context context, List<SavedProfile> list) {
        JSONArray array = new JSONArray();
        for (SavedProfile entry : list) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("name", entry.name);
                obj.put("preset", entry.profile.preset);
                obj.put("preamp", (double) entry.profile.preampDb);
                obj.put("bass", (double) entry.profile.bassShelfDb);
                obj.put("treble", (double) entry.profile.trebleShelfDb);
                obj.put("freqs", toJsonArray(entry.profile.freqs));
                obj.put("gains", toJsonArray(entry.profile.gainsDb));
                obj.put("qs", toJsonArray(entry.profile.qs));
                array.put(obj);
            } catch (JSONException ignored) {
            }
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY_SAVED_PROFILES, array.toString()).apply();
    }

    private static JSONArray toJsonArray(float[] values) throws JSONException {
        JSONArray arr = new JSONArray();
        for (float v : values) {
            arr.put(Float.isFinite(v) ? (double) v : 0.0);
        }
        return arr;
    }

    private static float[] readFloatArray(JSONArray arr, float[] fallback) {
        float[] out = new float[EqualizerDsp.BAND_COUNT];
        for (int i = 0; i < out.length; i++) {
            float def = i < fallback.length ? fallback[i] : 0f;
            if (arr != null && i < arr.length()) {
                double v = arr.optDouble(i, def);
                out[i] = Double.isFinite(v) ? (float) v : def;
            } else {
                out[i] = def;
            }
        }
        return out;
    }

    static boolean isBypassedForBitPerfect(Context context) {
        return EightDAudioController.isBypassedForBitPerfect(context);
    }

    private static int getCachedOrDetectRoute() {
        long now = SystemClock.uptimeMillis();
        if (now > 0L && now < routeCacheUntilMs) {
            return activeRoute;
        }
        int route = detectCurrentRoute();
        activeRoute = route;
        if (now > 0L) {
            routeCacheUntilMs = now + ROUTE_CACHE_TTL_MS;
        }
        return route;
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.equalizer()) return false;
        if (!enabledCached) return false;
        if (!EqualizerDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;
        if (isBypassedForBitPerfect(appContext)) return false;
        int route = getCachedOrDetectRoute();
        return !ROUTE_PROFILES.get(route).isUnity();
    }

    public static boolean process(Object processor, ByteBuffer input, ByteBuffer output,
                                  int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.equalizer() || !enabledCached) return false;
        int route = getCachedOrDetectRoute();
        EqualizerDsp.Profile profile = ROUTE_PROFILES.get(route);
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

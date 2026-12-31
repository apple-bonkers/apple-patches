package app.applepatches.extension.applemusic.quality;

import java.util.Locale;

/**
 * Pure-Java device classification and profile matching helpers for per-device spatial audio presets.
 * Unit-tested in {@code :extensions:extension:test}.
 */
public final class SpatialDeviceProfiles {
    public static final String KEY_GLOBAL = "global";

    private SpatialDeviceProfiles() {}

    public static String deviceKey(int deviceType, String productName, String address) {
        String cleanAddr = address == null ? "" : address.trim().toUpperCase(Locale.ROOT);
        if (!cleanAddr.isEmpty() && !"00:00:00:00:00:00".equals(cleanAddr)) {
            return "addr:" + cleanAddr;
        }
        String cleanName = productName == null ? "" : productName.trim().toLowerCase(Locale.ROOT);
        if (!cleanName.isEmpty()) {
            return "name:" + deviceType + ":" + cleanName;
        }
        return "type:" + deviceType;
    }

    public static boolean isLikelySonyHeadTrackingHeadset(String productName) {
        if (productName == null || productName.isEmpty()) return false;
        String upper = productName.toUpperCase(Locale.ROOT);
        return upper.contains("WH-1000XM5")
                || upper.contains("WH-1000XM6")
                || upper.contains("WF-1000XM5")
                || upper.contains("WF-1000XM6")
                || upper.contains("ULT WEAR")
                || upper.contains("WH-ULT900N")
                || upper.contains("LINKBUDS")
                || upper.contains("WH-CH720N");
    }

    public static boolean isLikelySennheiserHeadset(String productName) {
        if (productName == null || productName.isEmpty()) return false;
        String upper = productName.toUpperCase(Locale.ROOT);
        return upper.contains("SENNHEISER")
                || upper.contains("MOMENTUM")
                || upper.contains("ACCENTUM")
                || upper.contains("MTW4")
                || upper.contains("MTW3")
                || upper.contains("HD 600")
                || upper.contains("HD 650")
                || upper.contains("HD 660")
                || upper.contains("HD 560")
                || upper.contains("HD 800")
                || upper.contains("HD 820")
                || upper.contains("HD600")
                || upper.contains("HD650")
                || upper.contains("HD660S")
                || upper.contains("HD800")
                || upper.contains("IE 200")
                || upper.contains("IE 600")
                || upper.contains("IE 900");
    }

    public static boolean isSamsungDevice(String manufacturer) {
        return manufacturer != null && manufacturer.trim().toLowerCase(Locale.ROOT).contains("samsung");
    }

    public static boolean isPixelDevice(String manufacturer, String model) {
        String m = manufacturer == null ? "" : manufacturer.trim().toLowerCase(Locale.ROOT);
        String mdl = model == null ? "" : model.trim().toLowerCase(Locale.ROOT);
        return m.contains("google") || mdl.startsWith("pixel");
    }

    public static SpatialDsp.Params suggestedPreset(String productName, boolean osHeadTrackerAvailable) {
        if (isLikelySonyHeadTrackingHeadset(productName)) {
            if (osHeadTrackerAvailable) {
                return new SpatialDsp.Params(SpatialDsp.MODE_OS_SPATIALIZER, 65, 45, 35, true);
            }
            return new SpatialDsp.Params(SpatialDsp.MODE_BINAURAL_ATMOS, 70, 45, 40, true);
        }
        if (isLikelySennheiserHeadset(productName)) {
            return new SpatialDsp.Params(SpatialDsp.MODE_CROSSFEED, 75, 40, 20, false);
        }
        return new SpatialDsp.Params(SpatialDsp.MODE_OS_SPATIALIZER,
                SpatialDsp.DEFAULT_WIDTH, SpatialDsp.DEFAULT_CROSSFEED, SpatialDsp.DEFAULT_AMBIANCE, true);
    }

    public static final class StatusSnapshot {
        public final int immersiveLevel;
        public final boolean available;
        public final boolean enabled;
        public final boolean headTrackerAvailable;
        public final boolean isSamsung;
        public final boolean isPixel;
        public final String deviceName;
        public final String deviceKey;
        public final boolean sonyHeadset;
        public final boolean sennheiserHeadset;
        public final int activeMode;
        public final boolean bypassedForBinaural;
        public final boolean bypassedForBitPerfect;

        public StatusSnapshot(
                int immersiveLevel,
                boolean available,
                boolean enabled,
                boolean headTrackerAvailable,
                boolean isSamsung,
                boolean isPixel,
                String deviceName,
                String deviceKey,
                boolean sonyHeadset,
                boolean sennheiserHeadset,
                int activeMode,
                boolean bypassedForBinaural,
                boolean bypassedForBitPerfect) {
            this.immersiveLevel = immersiveLevel;
            this.available = available;
            this.enabled = enabled;
            this.headTrackerAvailable = headTrackerAvailable;
            this.isSamsung = isSamsung;
            this.isPixel = isPixel;
            this.deviceName = deviceName == null ? "" : deviceName;
            this.deviceKey = deviceKey == null ? "" : deviceKey;
            this.sonyHeadset = sonyHeadset;
            this.sennheiserHeadset = sennheiserHeadset;
            this.activeMode = activeMode;
            this.bypassedForBinaural = bypassedForBinaural;
            this.bypassedForBitPerfect = bypassedForBitPerfect;
        }

        public boolean showSamsungSonyNote() {
            return isSamsung && sonyHeadset && !headTrackerAvailable;
        }
    }
}

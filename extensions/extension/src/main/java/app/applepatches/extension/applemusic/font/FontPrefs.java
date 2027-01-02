package app.applepatches.extension.applemusic.font;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

final class FontPrefs {
    private static final String PREFS_NAME = "applepatches_custom_font";

    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_SOURCE = "source";
    private static final String KEY_SCOPE = "scope";
    private static final String KEY_KEEP_SF_LATIN = "keep_sf_latin";
    private static final String KEY_DISABLE_SF_TRACKING = "disable_sf_tracking";
    private static final String KEY_WEIGHT_OFFSET = "weight_offset";
    private static final String KEY_CONFIG_VERSION = "config_version";

    static final int MIN_WEIGHT_OFFSET = -200;
    static final int MAX_WEIGHT_OFFSET = 200;

    enum FontSource {
        CUSTOM_FILE,
        SYSTEM_SANS,
        SYSTEM_SERIF,
        SYSTEM_MONOSPACE;

        static FontSource fromName(String name) {
            if (name == null) return CUSTOM_FILE;
            for (FontSource s : values()) {
                if (s.name().equals(name)) return s;
            }
            return CUSTOM_FILE;
        }
    }

    enum FontScope {
        ALL,
        LYRICS_ONLY,
        UI_ONLY;

        static FontScope fromName(String name) {
            if (name == null) return ALL;
            for (FontScope s : values()) {
                if (s.name().equals(name)) return s;
            }
            return ALL;
        }
    }

    enum FontSlot {
        MAIN_REGULAR("main_regular.font"),
        MAIN_BOLD("main_bold.font"),
        LYRICS_REGULAR("lyrics_regular.font"),
        LYRICS_BOLD("lyrics_bold.font");

        final String fileName;

        FontSlot(String fileName) {
            this.fileName = fileName;
        }
    }

    private static final class Snapshot {
        final boolean enabled;
        final FontSource source;
        final FontScope scope;
        final boolean keepSfLatin;
        final boolean disableSfTracking;
        final int weightOffset;
        final long configVersion;
        final boolean[] slotExists;

        Snapshot(boolean enabled, FontSource source, FontScope scope,
                 boolean keepSfLatin, boolean disableSfTracking, int weightOffset,
                 long configVersion, boolean[] slotExists) {
            this.enabled = enabled;
            this.source = source;
            this.scope = scope;
            this.keepSfLatin = keepSfLatin;
            this.disableSfTracking = disableSfTracking;
            this.weightOffset = weightOffset;
            this.configVersion = configVersion;
            this.slotExists = slotExists;
        }
    }

    private static volatile Snapshot cached;

    private FontPrefs() {}

    private static Context appContext(Context ctx) {
        Context app = ctx.getApplicationContext();
        return app != null ? app : ctx;
    }

    private static SharedPreferences prefs(Context ctx) {
        return appContext(ctx).getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static Snapshot snapshot(Context ctx) {
        Snapshot s = cached;
        if (s != null) return s;
        synchronized (FontPrefs.class) {
            s = cached;
            if (s != null) return s;
            Context app = appContext(ctx);
            SharedPreferences p = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            File dir = fontDir(app);
            FontSlot[] slots = FontSlot.values();
            boolean[] exists = new boolean[slots.length];
            for (int i = 0; i < slots.length; i++) {
                File f = new File(dir, slots[i].fileName);
                exists[i] = f.isFile() && f.length() >= 12L;
            }
            s = new Snapshot(
                    p.getBoolean(KEY_ENABLED, false),
                    FontSource.fromName(p.getString(KEY_SOURCE, FontSource.CUSTOM_FILE.name())),
                    FontScope.fromName(p.getString(KEY_SCOPE, FontScope.ALL.name())),
                    p.getBoolean(KEY_KEEP_SF_LATIN, false),
                    p.getBoolean(KEY_DISABLE_SF_TRACKING, true),
                    clampWeightOffset(p.getInt(KEY_WEIGHT_OFFSET, 0)),
                    p.getLong(KEY_CONFIG_VERSION, 1L),
                    exists
            );
            cached = s;
            return s;
        }
    }

    private static void applyVersionBumpLocked(SharedPreferences p, SharedPreferences.Editor editor) {
        editor.putLong(KEY_CONFIG_VERSION, p.getLong(KEY_CONFIG_VERSION, 1L) + 1L).apply();
        cached = null;
    }

    static boolean isEnabled(Context ctx) {
        return snapshot(ctx).enabled;
    }

    static void setEnabled(Context ctx, boolean value) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().putBoolean(KEY_ENABLED, value));
        }
    }

    static FontSource getSource(Context ctx) {
        return snapshot(ctx).source;
    }

    static void setSource(Context ctx, FontSource source) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().putString(KEY_SOURCE, source.name()));
        }
    }

    static FontScope getScope(Context ctx) {
        return snapshot(ctx).scope;
    }

    static void setScope(Context ctx, FontScope scope) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().putString(KEY_SCOPE, scope.name()));
        }
    }

    static boolean isKeepSfProLatin(Context ctx) {
        return snapshot(ctx).keepSfLatin;
    }

    static void setKeepSfProLatin(Context ctx, boolean value) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().putBoolean(KEY_KEEP_SF_LATIN, value));
        }
    }

    static boolean isDisableSfTracking(Context ctx) {
        return snapshot(ctx).disableSfTracking;
    }

    static void setDisableSfTracking(Context ctx, boolean value) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().putBoolean(KEY_DISABLE_SF_TRACKING, value));
        }
    }

    static int getWeightOffset(Context ctx) {
        return snapshot(ctx).weightOffset;
    }

    static void setWeightOffset(Context ctx, int value) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().putInt(KEY_WEIGHT_OFFSET, clampWeightOffset(value)));
        }
    }

    static int clampWeightOffset(int value) {
        return Math.max(MIN_WEIGHT_OFFSET, Math.min(MAX_WEIGHT_OFFSET, value));
    }

    static long getConfigVersion(Context ctx) {
        return snapshot(ctx).configVersion;
    }

    static void bumpVersion(Context ctx) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit());
        }
    }

    static File fontDir(Context ctx) {
        File dir = new File(appContext(ctx).getFilesDir(), "applepatches_custom_font");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    static File slotFile(Context ctx, FontSlot slot) {
        return new File(fontDir(ctx), slot.fileName);
    }

    static boolean hasSlotFile(Context ctx, FontSlot slot) {
        return snapshot(ctx).slotExists[slot.ordinal()];
    }

    static String getSlotDisplayName(Context ctx, FontSlot slot) {
        return prefs(ctx).getString("slot_name_" + slot.name(), "");
    }

    static void setSlotDisplayName(Context ctx, FontSlot slot, String name) {
        synchronized (FontPrefs.class) {
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().putString("slot_name_" + slot.name(), name == null ? "" : name));
        }
    }

    static void clearSlot(Context ctx, FontSlot slot) {
        synchronized (FontPrefs.class) {
            File f = slotFile(ctx, slot);
            if (f.exists()) f.delete();
            SharedPreferences p = prefs(ctx);
            applyVersionBumpLocked(p, p.edit().remove("slot_name_" + slot.name()));
        }
    }
}

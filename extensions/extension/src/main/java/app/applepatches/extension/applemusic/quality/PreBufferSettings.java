package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

/**
 * Pre-buffer settings screen under {@code Apple Patches > Audio}.
 * Adjusts ExoPlayer in-memory buffer durations only (no disk cache changes).
 */
public final class PreBufferSettings {
    private PreBufferSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.preBuffer();
    }

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        return profileName(activity, PreBufferController.getProfile(activity));
    }

    private static String profileName(Activity activity, int profile) {
        switch (profile) {
            case PreBufferController.PROFILE_BALANCED: return str(activity, "profile_balanced");
            case PreBufferController.PROFILE_HIGH: return str(activity, "profile_high");
            case PreBufferController.PROFILE_LOSSLESS_MAX: return str(activity, "profile_lossless_max");
            default: return str(activity, "profile_normal");
        }
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key) {
        int id = AudioQualityStrings.id(activity, "string", "applepatches_prebuf_" + key);
        if (id == 0) return key;
        try {
            return activity.getString(id);
        } catch (RuntimeException ignored) {
            return key;
        }
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();

        Page(Activity activity, Runnable onChanged) {
            super(activity, title(activity), str(activity, "back"));
            dialog.setOnDismissListener(d -> {
                if (onChanged != null) onChanged.run();
            });
            render();
        }

        private void render() {
            body.removeAllViews();
            body.addView(sectionHeader(str(activity, "section_profiles")));
            LinearLayout card = card();
            int current = PreBufferController.getProfile(activity);
            int[] ids = {
                    PreBufferController.PROFILE_NORMAL,
                    PreBufferController.PROFILE_BALANCED,
                    PreBufferController.PROFILE_HIGH,
                    PreBufferController.PROFILE_LOSSLESS_MAX
            };
            String[] descs = {
                    "profile_normal_desc",
                    "profile_balanced_desc",
                    "profile_high_desc",
                    "profile_lossless_max_desc"
            };
            for (int i = 0; i < ids.length; i++) {
                if (i > 0) card.addView(separator(), sepParams());
                int profile = ids[i];
                View row = addRadioRow(card,
                        profileName(activity, profile),
                        str(activity, descs[i]),
                        current == profile,
                        () -> {
                            PreBufferController.setProfile(activity, profile);
                            render();
                        });
                row.setMinimumHeight(dp(48));
            }
            body.addView(card, cardParams());

            LinearLayout note = card();
            note.addView(text(str(activity, "restart_note"), 13, false, secondary));
            body.addView(note, cardParams());
        }
    }
}

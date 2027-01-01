package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

/**
 * 8D Audio settings screen under {@code Apple Patches > Audio} and the Now Playing audio quality sheet.
 * Provides an enable toggle (starts Off), Classic Orbit / Wide Hall / Gentle Sway / Custom presets,
 * direction selector (Clockwise, Counter-clockwise, Figure-8), and live speed / width / reverb sliders.
 */
public final class EightDAudioSettings {
    private EightDAudioSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.eightDAudio();
    }

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        EightDDsp.Params params = EightDAudioController.currentParams();
        if (!params.enabled) return str(activity, "off");
        return presetName(activity, params.preset);
    }

    static String presetName(Activity activity, int preset) {
        switch (preset) {
            case EightDDsp.PRESET_WIDE_HALL:
                return str(activity, "preset_wide_hall");
            case EightDDsp.PRESET_GENTLE_SWAY:
                return str(activity, "preset_gentle_sway");
            case EightDDsp.PRESET_CUSTOM:
                return str(activity, "preset_custom");
            case EightDDsp.PRESET_CLASSIC_ORBIT:
            default:
                return str(activity, "preset_classic_orbit");
        }
    }

    static String statusLine(Activity activity) {
        EightDDsp.Params params = EightDAudioController.currentParams();
        if (!params.enabled) return str(activity, "status_off");
        if (EightDAudioController.isBypassedForBitPerfect(activity)) {
            return str(activity, "status_bypass_bit_perfect");
        }
        if (EightDAudioController.isBypassedForBinaural()) {
            return str(activity, "status_bypass_binaural");
        }
        return str(activity, "status_active", presetName(activity, params.preset), params.speedSeconds);
    }

    static String formatSheetStatus(Activity activity) {
        if (!AudioQualityFeatures.eightDAudio()) return "";
        return str(activity, "sheet_header") + ": " + statusLine(activity);
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key, Object... args) {
        int id = AudioQualityStrings.id(activity, "string", "applepatches_eight_d_" + key);
        if (id == 0) return key;
        try {
            return args.length == 0 ? activity.getString(id) : activity.getString(id, args);
        } catch (RuntimeException ignored) {
            return key;
        }
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();
        private EightDDsp.Params draft;

        Page(Activity activity, Runnable onChanged) {
            super(activity, title(activity), str(activity, "back"));
            this.draft = EightDAudioController.loadParams(activity);
            dialog.setOnDismissListener(d -> {
                if (onChanged != null) onChanged.run();
            });
            render();
        }

        private void render() {
            body.removeAllViews();

            // Master toggle + live status
            LinearLayout mainCard = card();
            addSwitchRow(mainCard,
                    str(activity, "enabled"),
                    statusLine(activity),
                    draft.enabled,
                    checked -> {
                        draft = draft.withEnabled(checked);
                        EightDAudioController.saveParams(activity, draft);
                        render();
                    });
            body.addView(mainCard, cardParams());

            // Presets
            body.addView(sectionHeader(str(activity, "section_presets")));
            LinearLayout presets = card();
            int[] presetIds = {
                    EightDDsp.PRESET_CLASSIC_ORBIT,
                    EightDDsp.PRESET_WIDE_HALL,
                    EightDDsp.PRESET_GENTLE_SWAY,
                    EightDDsp.PRESET_CUSTOM
            };
            String[] presetKeys = {
                    "preset_classic_orbit",
                    "preset_wide_hall",
                    "preset_gentle_sway",
                    "preset_custom"
            };
            String[] presetDescs = {
                    "preset_classic_orbit_desc",
                    "preset_wide_hall_desc",
                    "preset_gentle_sway_desc",
                    "preset_custom_desc"
            };
            for (int i = 0; i < presetIds.length; i++) {
                if (i > 0) presets.addView(separator(), sepParams());
                int preset = presetIds[i];
                View row = addRadioRow(presets,
                        str(activity, presetKeys[i]),
                        str(activity, presetDescs[i]),
                        draft.preset == preset,
                        () -> {
                            if (preset == EightDDsp.PRESET_CUSTOM) return;
                            draft = EightDDsp.Params.forPreset(draft.enabled, preset);
                            EightDAudioController.saveParams(activity, draft);
                            render();
                        });
                row.setMinimumHeight(dp(48));
            }
            body.addView(presets, cardParams());

            // Direction
            body.addView(sectionHeader(str(activity, "section_direction")));
            LinearLayout directions = card();
            int[] dirIds = {
                    EightDDsp.DIRECTION_CLOCKWISE,
                    EightDDsp.DIRECTION_COUNTER_CLOCKWISE,
                    EightDDsp.DIRECTION_FIGURE_EIGHT
            };
            String[] dirKeys = {"dir_cw", "dir_ccw", "dir_figure_eight"};
            for (int i = 0; i < dirIds.length; i++) {
                if (i > 0) directions.addView(separator(), sepParams());
                int direction = dirIds[i];
                View row = addRadioRow(directions,
                        str(activity, dirKeys[i]),
                        null,
                        draft.direction == direction,
                        () -> {
                            draft = draft.withDirection(direction);
                            EightDAudioController.saveParams(activity, draft);
                            render();
                        });
                row.setMinimumHeight(dp(48));
            }
            body.addView(directions, cardParams());

            // Tuning sliders
            body.addView(sectionHeader(str(activity, "section_tuning")));
            LinearLayout tuning = card();
            int speedMax = EightDDsp.MAX_SPEED_SECONDS - EightDDsp.MIN_SPEED_SECONDS;
            addSliderRow(tuning,
                    str(activity, "speed"),
                    draft.speedSeconds - EightDDsp.MIN_SPEED_SECONDS,
                    speedMax,
                    progress -> str(activity, "speed_value", EightDDsp.MIN_SPEED_SECONDS + progress),
                    progress -> {
                        draft = draft.withSpeedSeconds(EightDDsp.MIN_SPEED_SECONDS + progress);
                        EightDAudioController.saveParams(activity, draft);
                    },
                    this::render);

            tuning.addView(separator(), sepParams());
            addSliderRow(tuning,
                    str(activity, "width"),
                    draft.widthPercent,
                    100,
                    progress -> progress + "%",
                    progress -> {
                        draft = draft.withWidthPercent(progress);
                        EightDAudioController.saveParams(activity, draft);
                    },
                    this::render);

            tuning.addView(separator(), sepParams());
            addSliderRow(tuning,
                    str(activity, "reverb"),
                    draft.reverbPercent,
                    100,
                    progress -> progress + "%",
                    progress -> {
                        draft = draft.withReverbPercent(progress);
                        EightDAudioController.saveParams(activity, draft);
                    },
                    this::render);

            body.addView(tuning, cardParams());
        }

        private void addSliderRow(LinearLayout parent, String labelText, int progress, int max,
                                  java.util.function.IntFunction<String> formatter,
                                  java.util.function.IntConsumer onCommit,
                                  Runnable onDone) {
            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView labelView = text(labelText, 15, false, primary);
            TextView valueView = text(formatter.apply(progress), 14, true, secondary);
            header.addView(labelView, new LinearLayout.LayoutParams(0, -2, 1f));
            header.addView(valueView);
            parent.addView(header);

            SeekBar bar = new SeekBar(activity);
            bar.setMax(max);
            bar.setProgress(progress);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int value, boolean fromUser) {
                    valueView.setText(formatter.apply(value));
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {}

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    onCommit.accept(seekBar.getProgress());
                    if (onDone != null) onDone.run();
                }
            });
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
            barParams.topMargin = dp(6);
            parent.addView(bar, barParams);
        }
    }
}

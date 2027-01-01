package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

import java.util.Locale;

/**
 * Speed & Pitch presets settings screen under {@code Apple Patches > Audio} and the Now Playing
 * audio quality sheet.
 */
public final class SpeedPitchSettings {
    private SpeedPitchSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.speedPitch();
    }

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        SpeedPitchDsp.Params p = SpeedPitchController.currentParams();
        if (!p.enabled) return str(activity, "off");
        return presetName(activity, p.preset) + String.format(Locale.US, " · %.2fx", p.speed);
    }

    static String statusLine(Activity activity) {
        SpeedPitchDsp.Params p = SpeedPitchController.currentParams();
        if (!p.enabled) return str(activity, "status_off");
        if (EightDAudioController.isBypassedForBitPerfect(activity)) {
            return str(activity, "status_bypass_bit_perfect");
        }
        return str(activity, "status_active",
                presetName(activity, p.preset),
                String.format(Locale.US, "%.2fx", p.speed),
                String.format(Locale.US, "%+.1f st", p.pitchSemitones),
                p.reverbPercent);
    }

    static String formatSheetStatus(Activity activity) {
        if (!AudioQualityFeatures.speedPitch()) return "";
        return str(activity, "sheet_header") + ": " + statusLine(activity);
    }

    private static String presetName(Activity activity, int preset) {
        switch (preset) {
            case SpeedPitchDsp.PRESET_NIGHTCORE: return str(activity, "preset_nightcore");
            case SpeedPitchDsp.PRESET_SLOWED_REVERB: return str(activity, "preset_slowed_reverb");
            case SpeedPitchDsp.PRESET_DAYCORE: return str(activity, "preset_daycore");
            case SpeedPitchDsp.PRESET_CUSTOM: return str(activity, "preset_custom");
            default: return str(activity, "preset_normal");
        }
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key, Object... args) {
        int id = AudioQualityStrings.id(activity, "string", "applepatches_sp_" + key);
        if (id == 0) return key;
        try {
            return args.length == 0 ? activity.getString(id) : activity.getString(id, args);
        } catch (RuntimeException ignored) {
            return key;
        }
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();
        private SpeedPitchDsp.Params draft;

        Page(Activity activity, Runnable onChanged) {
            super(activity, title(activity), str(activity, "back"));
            this.draft = SpeedPitchController.loadParams(activity);
            dialog.setOnDismissListener(d -> {
                if (onChanged != null) onChanged.run();
            });
            render();
        }

        private void render() {
            body.removeAllViews();

            LinearLayout mainCard = card();
            addSwitchRow(mainCard,
                    str(activity, "enabled"),
                    statusLine(activity),
                    draft.enabled,
                    checked -> {
                        draft = draft.withEnabled(checked);
                        SpeedPitchController.saveParams(activity, draft);
                        render();
                    });
            body.addView(mainCard, cardParams());

            body.addView(sectionHeader(str(activity, "section_presets")));
            LinearLayout presets = card();
            int[] ids = {
                    SpeedPitchDsp.PRESET_NORMAL,
                    SpeedPitchDsp.PRESET_NIGHTCORE,
                    SpeedPitchDsp.PRESET_SLOWED_REVERB,
                    SpeedPitchDsp.PRESET_DAYCORE,
                    SpeedPitchDsp.PRESET_CUSTOM
            };
            String[] descs = {
                    "preset_normal_desc",
                    "preset_nightcore_desc",
                    "preset_slowed_reverb_desc",
                    "preset_daycore_desc",
                    "preset_custom_desc"
            };
            for (int i = 0; i < ids.length; i++) {
                if (i > 0) presets.addView(separator(), sepParams());
                int preset = ids[i];
                View row = addRadioRow(presets,
                        presetName(activity, preset),
                        str(activity, descs[i]),
                        draft.preset == preset,
                        () -> {
                            if (preset == SpeedPitchDsp.PRESET_CUSTOM) return;
                            draft = SpeedPitchDsp.Params.forPreset(draft.enabled, preset);
                            SpeedPitchController.saveParams(activity, draft);
                            render();
                        });
                row.setMinimumHeight(dp(48));
            }
            body.addView(presets, cardParams());

            body.addView(sectionHeader(str(activity, "section_tuning")));
            LinearLayout tuning = card();
            addSwitchRow(tuning,
                    str(activity, "link_speed_pitch"),
                    str(activity, "link_speed_pitch_desc"),
                    draft.linkSpeedPitch,
                    checked -> {
                        draft = draft.withLinkSpeedPitch(checked);
                        SpeedPitchController.saveParams(activity, draft);
                        render();
                    });
            tuning.addView(separator(), sepParams());

            int speedProgress = Math.round((draft.speed - 0.50f) * 100f);
            addSliderRow(tuning, str(activity, "speed"), speedProgress, 150,
                    p -> String.format(Locale.US, "%.2fx", 0.50f + p * 0.01f),
                    p -> {
                        draft = draft.withSpeed(0.50f + p * 0.01f);
                        SpeedPitchController.saveParams(activity, draft);
                    }, this::render);

            tuning.addView(separator(), sepParams());
            int pitchProgress = Math.round((draft.pitchSemitones + 12f) * 2f);
            addSliderRow(tuning, str(activity, "pitch"), pitchProgress, 48,
                    p -> String.format(Locale.US, "%+.1f st", (p / 2f) - 12f),
                    p -> {
                        draft = draft.withPitchSemitones((p / 2f) - 12f);
                        SpeedPitchController.saveParams(activity, draft);
                    }, this::render);

            tuning.addView(separator(), sepParams());
            addSliderRow(tuning, str(activity, "reverb"), draft.reverbPercent, 100,
                    p -> p + "%",
                    p -> {
                        draft = draft.withReverbPercent(p);
                        SpeedPitchController.saveParams(activity, draft);
                    }, this::render);

            tuning.addView(separator(), sepParams());
            addActionRow(tuning, str(activity, "reset"), null, () -> {
                draft = SpeedPitchDsp.Params.forPreset(false, SpeedPitchDsp.PRESET_NORMAL);
                SpeedPitchController.saveParams(activity, draft);
                render();
            });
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
            bar.setProgress(Math.max(0, Math.min(max, progress)));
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

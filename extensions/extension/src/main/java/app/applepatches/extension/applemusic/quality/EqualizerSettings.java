package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

import java.util.Locale;

/**
 * 10-band Equalizer & AutoEq settings screen under {@code Apple Patches > Audio} and the Now Playing
 * audio quality sheet.
 */
public final class EqualizerSettings {
    private EqualizerSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.equalizer();
    }

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        if (!EqualizerController.isEnabled()) return str(activity, "off");
        int route = EqualizerController.detectCurrentRoute();
        return presetName(activity, EqualizerController.getProfile(route).preset)
                + " · " + routeName(activity, route);
    }

    static String statusLine(Activity activity) {
        if (!EqualizerController.isEnabled()) return str(activity, "status_off");
        if (EqualizerController.isBypassedForBitPerfect(activity)) {
            return str(activity, "status_bypass_bit_perfect");
        }
        int route = EqualizerController.detectCurrentRoute();
        EqualizerDsp.Profile p = EqualizerController.getProfile(route);
        return str(activity, "status_active", presetName(activity, p.preset), routeName(activity, route));
    }

    static String formatSheetStatus(Activity activity) {
        if (!AudioQualityFeatures.equalizer()) return "";
        return str(activity, "sheet_header") + ": " + statusLine(activity);
    }

    private static String routeName(Activity activity, int route) {
        switch (route) {
            case EqualizerController.ROUTE_BLUETOOTH: return str(activity, "route_bluetooth");
            case EqualizerController.ROUTE_WIRED_USB: return str(activity, "route_wired_usb");
            default: return str(activity, "route_speaker");
        }
    }

    private static String presetName(Activity activity, int preset) {
        switch (preset) {
            case EqualizerDsp.PRESET_BASS_BOOST: return str(activity, "preset_bass_boost");
            case EqualizerDsp.PRESET_VOCAL: return str(activity, "preset_vocal");
            case EqualizerDsp.PRESET_ELECTRONIC: return str(activity, "preset_electronic");
            case EqualizerDsp.PRESET_ROCK: return str(activity, "preset_rock");
            case EqualizerDsp.PRESET_ACOUSTIC: return str(activity, "preset_acoustic");
            case EqualizerDsp.PRESET_LATE_NIGHT: return str(activity, "preset_late_night");
            case EqualizerDsp.PRESET_TREBLE_BOOST: return str(activity, "preset_treble_boost");
            case EqualizerDsp.PRESET_AUTO_EQ: return str(activity, "preset_auto_eq");
            case EqualizerDsp.PRESET_CUSTOM: return str(activity, "preset_custom");
            default: return str(activity, "preset_flat");
        }
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key, Object... args) {
        int id = AudioQualityStrings.id(activity, "string", "applepatches_eq_" + key);
        if (id == 0) return key;
        try {
            return args.length == 0 ? activity.getString(id) : activity.getString(id, args);
        } catch (RuntimeException ignored) {
            return key;
        }
    }

    private static String formatDb(float db) {
        return String.format(Locale.US, "%+.1f dB", db);
    }

    private static String formatHz(float hz) {
        if (hz >= 1000f) {
            float k = hz / 1000f;
            return Math.abs(k - Math.round(k)) < 0.05f
                    ? String.format(Locale.US, "%.0f kHz", k)
                    : String.format(Locale.US, "%.1f kHz", k);
        }
        return String.format(Locale.US, "%.0f Hz", hz);
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();
        private int editingRoute;
        private EqualizerDsp.Profile draft;

        Page(Activity activity, Runnable onChanged) {
            super(activity, title(activity), str(activity, "back"));
            this.editingRoute = EqualizerController.detectCurrentRoute();
            this.draft = EqualizerController.loadProfile(activity, editingRoute);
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
                    EqualizerController.isEnabled(),
                    checked -> {
                        EqualizerController.setEnabled(activity, checked);
                        render();
                    });
            body.addView(mainCard, cardParams());

            // Output-device profile selector
            body.addView(sectionHeader(str(activity, "section_device_profile")));
            LinearLayout routes = card();
            int[] routeIds = {
                    EqualizerController.ROUTE_SPEAKER,
                    EqualizerController.ROUTE_BLUETOOTH,
                    EqualizerController.ROUTE_WIRED_USB
            };
            for (int i = 0; i < routeIds.length; i++) {
                if (i > 0) routes.addView(separator(), sepParams());
                int r = routeIds[i];
                View row = addRadioRow(routes,
                        routeName(activity, r),
                        null,
                        editingRoute == r,
                        () -> {
                            editingRoute = r;
                            draft = EqualizerController.loadProfile(activity, editingRoute);
                            render();
                        });
                row.setMinimumHeight(dp(46));
            }
            body.addView(routes, cardParams());

            // Actions (Preset picker, AutoEq import, Reset)
            body.addView(sectionHeader(str(activity, "section_presets")));
            LinearLayout actions = card();
            addActionRow(actions, str(activity, "preset"), presetName(activity, draft.preset), this::openPresetPicker);
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "import_autoeq_file"), str(activity, "import_autoeq_file_desc"), this::pickAutoEqFile);
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "import_autoeq"), str(activity, "import_autoeq_desc"), this::openAutoEqDialog);
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "reset"), null, () -> {
                draft = EqualizerDsp.Profile.flat();
                EqualizerController.saveProfile(activity, editingRoute, draft);
                render();
            });
            body.addView(actions, cardParams());

            // Preamp & shelves
            body.addView(sectionHeader(str(activity, "section_tone")));
            LinearLayout tone = card();
            addGainSlider(tone, str(activity, "preamp"), draft.preampDb, db -> {
                draft = draft.withPreamp(db);
                EqualizerController.saveProfile(activity, editingRoute, draft);
            });
            tone.addView(separator(), sepParams());
            addGainSlider(tone, str(activity, "bass_shelf"), draft.bassShelfDb, db -> {
                draft = draft.withBassShelf(db);
                EqualizerController.saveProfile(activity, editingRoute, draft);
            });
            tone.addView(separator(), sepParams());
            addGainSlider(tone, str(activity, "treble_shelf"), draft.trebleShelfDb, db -> {
                draft = draft.withTrebleShelf(db);
                EqualizerController.saveProfile(activity, editingRoute, draft);
            });
            body.addView(tone, cardParams());

            // 10 peaking bands
            body.addView(sectionHeader(str(activity, "section_bands")));
            LinearLayout bandsCard = card();
            for (int i = 0; i < EqualizerDsp.BAND_COUNT; i++) {
                if (i > 0) bandsCard.addView(separator(), sepParams());
                int idx = i;
                addGainSlider(bandsCard, formatHz(draft.freqs[i]), draft.gainsDb[i], db -> {
                    draft = draft.withBandGain(idx, db);
                    EqualizerController.saveProfile(activity, editingRoute, draft);
                });
            }
            body.addView(bandsCard, cardParams());
        }

        private void openPresetPicker() {
            int[] ids = {
                    EqualizerDsp.PRESET_FLAT,
                    EqualizerDsp.PRESET_BASS_BOOST,
                    EqualizerDsp.PRESET_VOCAL,
                    EqualizerDsp.PRESET_ELECTRONIC,
                    EqualizerDsp.PRESET_ROCK,
                    EqualizerDsp.PRESET_ACOUSTIC,
                    EqualizerDsp.PRESET_LATE_NIGHT,
                    EqualizerDsp.PRESET_TREBLE_BOOST
            };
            String[] labels = new String[ids.length];
            int checked = 0;
            for (int i = 0; i < ids.length; i++) {
                labels[i] = presetName(activity, ids[i]);
                if (ids[i] == draft.preset) checked = i;
            }
            new AlertDialog.Builder(activity)
                    .setTitle(str(activity, "preset"))
                    .setSingleChoiceItems(labels, checked, (d, which) -> {
                        draft = EqualizerDsp.Profile.forPreset(ids[which]);
                        EqualizerController.saveProfile(activity, editingRoute, draft);
                        d.dismiss();
                        render();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void pickAutoEqFile() {
            AutoEqPickerFragment.pick(activity, editingRoute, (route, profile, fileName) -> {
                if (route == editingRoute) {
                    draft = profile;
                }
                if (dialog.isShowing()) {
                    render();
                }
            });
        }

        private void openAutoEqDialog() {
            EditText input = new EditText(activity);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setMinLines(5);
            input.setGravity(Gravity.TOP | Gravity.START);
            input.setHint(str(activity, "import_autoeq_hint"));
            int pad = dp(16);
            input.setPadding(pad, pad, pad, pad);

            new AlertDialog.Builder(activity)
                    .setTitle(str(activity, "import_autoeq"))
                    .setView(input)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        EqualizerDsp.Profile parsed = AutoEqParser.parse(input.getText().toString());
                        if (parsed == null) {
                            Toast.makeText(activity, str(activity, "import_autoeq_failed"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        draft = parsed;
                        EqualizerController.saveProfile(activity, editingRoute, draft);
                        EqualizerController.setEnabled(activity, true);
                        Toast.makeText(activity, str(activity, "import_autoeq_ok"), Toast.LENGTH_SHORT).show();
                        render();
                    })
                    .setNeutralButton(str(activity, "import_autoeq_choose_file"), (d, w) -> pickAutoEqFile())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void addGainSlider(LinearLayout parent, String labelText, float db,
                                   java.util.function.Consumer<Float> onCommit) {
            int max = 48; // 0.5 dB steps from -12.0 to +12.0
            int initial = Math.max(0, Math.min(max, Math.round((db + 12.0f) * 2.0f)));

            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView labelView = text(labelText, 14, false, primary);
            TextView valueView = text(formatDb(db), 13, true, secondary);
            header.addView(labelView, new LinearLayout.LayoutParams(0, -2, 1f));
            header.addView(valueView);
            parent.addView(header);

            SeekBar bar = new SeekBar(activity);
            bar.setMax(max);
            bar.setProgress(initial);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int value, boolean fromUser) {
                    valueView.setText(formatDb((value / 2.0f) - 12.0f));
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {}

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    onCommit.accept((seekBar.getProgress() / 2.0f) - 12.0f);
                }
            });
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
            barParams.topMargin = dp(4);
            parent.addView(bar, barParams);
        }
    }
}

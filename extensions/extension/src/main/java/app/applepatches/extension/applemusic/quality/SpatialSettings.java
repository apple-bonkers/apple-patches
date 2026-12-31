package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

/**
 * Spatial Audio settings screen under {@code Apple Patches > Audio}.
 * Supports Google Pixel native Spatializer + Sony head tracking, Samsung One UI Dolby Atmos
 * status, universal pure-Java DSP modes (Crossfeed, 360° Upmix, Atmos Binaural), and
 * per-device Sony/Sennheiser profile memory.
 */
public final class SpatialSettings {
    private SpatialSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.spatialAudio();
    }

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        SpatialDsp.Params params = SpatialAudioController.currentParams();
        switch (params.mode) {
            case SpatialDsp.MODE_OS_SPATIALIZER:
                return str(activity, "mode_os_short");
            case SpatialDsp.MODE_CLEAN_STEREO:
                return str(activity, "mode_clean_short");
            case SpatialDsp.MODE_CROSSFEED:
                return str(activity, "mode_crossfeed_short");
            case SpatialDsp.MODE_STEREO_UPMIX:
                return str(activity, "mode_upmix_short");
            case SpatialDsp.MODE_BINAURAL_ATMOS:
                return str(activity, "mode_binaural_short");
            default:
                return str(activity, "mode_off");
        }
    }

    static String formatSheetStatus(Activity activity) {
        if (!AudioQualityFeatures.spatialAudio()) return "";
        SpatialDeviceProfiles.StatusSnapshot snap = SpatialAudioController.captureStatus(activity);
        StringBuilder sb = new StringBuilder();
        sb.append(str(activity, "sheet_header")).append(": ").append(summary(activity));
        if (snap.bypassedForBitPerfect) {
            sb.append(" · ").append(str(activity, "status_bypass_bit_perfect"));
        } else if (snap.bypassedForBinaural) {
            sb.append(" · ").append(str(activity, "status_bypass_binaural"));
        } else if (snap.available) {
            String osState = snap.enabled
                    ? (snap.headTrackerAvailable ? str(activity, "status_os_head_tracking")
                    : str(activity, "status_os_enabled"))
                    : str(activity, "status_os_disabled");
            sb.append(" · ").append(osState);
        }
        if (snap.showSamsungSonyNote()) {
            sb.append("\n").append(str(activity, "samsung_sony_note"));
        }
        return sb.toString();
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key, Object... args) {
        int id = AudioQualityStrings.id(activity, "string", "applepatches_spatial_" + key);
        if (id == 0) return key;
        try {
            return args.length == 0 ? activity.getString(id) : activity.getString(id, args);
        } catch (RuntimeException ignored) {
            return key;
        }
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();
        private final Runnable onChanged;
        private SpatialDsp.Params draft;
        private boolean rememberDevice;

        Page(Activity activity, Runnable onChanged) {
            super(activity, title(activity), str(activity, "back"));
            this.onChanged = onChanged;
            SpatialAudioController.reloadActiveParams();
            this.draft = SpatialAudioController.currentParams();
            this.rememberDevice = SpatialAudioController.hasProfileForCurrentDevice();
            dialog.setOnDismissListener(d -> {
                if (onChanged != null) onChanged.run();
            });
            render();
        }

        private void render() {
            body.removeAllViews();
            SpatialDeviceProfiles.StatusSnapshot snap = SpatialAudioController.captureStatus(activity);

            // Status card
            body.addView(sectionHeader(str(activity, "section_status")));
            LinearLayout statusCard = card();
            String deviceLabel = snap.deviceName.isEmpty() ? str(activity, "device_unknown") : snap.deviceName;
            statusCard.addView(text(deviceLabel, 15, true, primary));

            StringBuilder statusText = new StringBuilder();
            if (snap.available) {
                statusText.append(str(activity, snap.enabled
                        ? (snap.headTrackerAvailable ? "status_os_head_tracking" : "status_os_enabled")
                        : "status_os_disabled"));
                statusText.append(" (");
                statusText.append(snap.immersiveLevel == SpatializerBridge.LEVEL_MULTICHANNEL
                        ? str(activity, "level_multichannel")
                        : str(activity, "level_other"));
                statusText.append(")");
            } else {
                statusText.append(str(activity, "status_os_unavailable"));
            }
            if (snap.bypassedForBitPerfect) {
                statusText.append("\n").append(str(activity, "status_bypass_bit_perfect"));
            } else if (snap.bypassedForBinaural) {
                statusText.append("\n").append(str(activity, "status_bypass_binaural"));
            }
            TextView detail = text(statusText.toString(), 13, false, secondary);
            detail.setPadding(0, dp(4), 0, 0);
            detail.setLineSpacing(dp(2), 1f);
            statusCard.addView(detail);

            if (snap.showSamsungSonyNote()) {
                TextView note = text(str(activity, "samsung_sony_note"), 13, false, accent);
                note.setPadding(0, dp(8), 0, 0);
                note.setLineSpacing(dp(2), 1f);
                statusCard.addView(note);
            }
            body.addView(statusCard, cardParams());

            // Mode selector
            body.addView(sectionHeader(str(activity, "section_mode")));
            LinearLayout modes = card();
            int[] ids = {
                    SpatialDsp.MODE_OS_SPATIALIZER,
                    SpatialDsp.MODE_BINAURAL_ATMOS,
                    SpatialDsp.MODE_CROSSFEED,
                    SpatialDsp.MODE_STEREO_UPMIX,
                    SpatialDsp.MODE_CLEAN_STEREO,
                    SpatialDsp.MODE_OFF
            };
            String[] keys = {"mode_os", "mode_binaural", "mode_crossfeed", "mode_upmix", "mode_clean", "mode_off"};
            for (int i = 0; i < ids.length; i++) {
                if (i > 0) modes.addView(separator(), sepParams());
                int mode = ids[i];
                String summaryKey = keys[i] + "_desc";
                String summaryText = mode == SpatialDsp.MODE_OFF ? null : str(activity, summaryKey);
                View row = addRadioRow(modes, str(activity, keys[i]), summaryText, draft.mode == mode, () -> {
                    draft = new SpatialDsp.Params(mode, draft.widthPercent, draft.crossfeedPercent,
                            draft.ambiancePercent, draft.headTrackingEnabled);
                    SpatialAudioController.saveParams(draft, rememberDevice);
                    render();
                });
                row.setMinimumHeight(dp(48));
            }
            body.addView(modes, cardParams());

            // Tuning controls when using DSP or OS Spatializer head tracking
            if (draft.usesBuiltInDsp() || draft.mode == SpatialDsp.MODE_OS_SPATIALIZER) {
                body.addView(sectionHeader(str(activity, "section_tuning")));
                LinearLayout tuning = card();
                boolean addedAny = false;

                if (draft.mode == SpatialDsp.MODE_BINAURAL_ATMOS || draft.mode == SpatialDsp.MODE_OS_SPATIALIZER) {
                    addSwitchRow(tuning, str(activity, "head_tracking"),
                            str(activity, "head_tracking_desc"),
                            draft.headTrackingEnabled,
                            checked -> {
                                draft = new SpatialDsp.Params(draft.mode, draft.widthPercent,
                                        draft.crossfeedPercent, draft.ambiancePercent, checked);
                                SpatialAudioController.saveParams(draft, rememberDevice);
                            });
                    addedAny = true;
                    if (draft.mode == SpatialDsp.MODE_BINAURAL_ATMOS && draft.headTrackingEnabled) {
                        tuning.addView(separator(), sepParams());
                        addActionRow(tuning, str(activity, "recenter"), null, () -> {
                            SpatialAudioController.recenterHeadTracker();
                            Toast.makeText(activity, str(activity, "recentered"), Toast.LENGTH_SHORT).show();
                        });
                    }
                }

                if (draft.usesBuiltInDsp()) {
                    if (addedAny) tuning.addView(separator(), sepParams());
                    addSliderRow(tuning, str(activity, "width"), draft.widthPercent, value -> {
                        draft = new SpatialDsp.Params(draft.mode, value, draft.crossfeedPercent,
                                draft.ambiancePercent, draft.headTrackingEnabled);
                        SpatialAudioController.saveParams(draft, rememberDevice);
                    });
                    if (draft.mode == SpatialDsp.MODE_CROSSFEED || draft.mode == SpatialDsp.MODE_STEREO_UPMIX) {
                        tuning.addView(separator(), sepParams());
                        addSliderRow(tuning, str(activity, "crossfeed"), draft.crossfeedPercent, value -> {
                            draft = new SpatialDsp.Params(draft.mode, draft.widthPercent, value,
                                    draft.ambiancePercent, draft.headTrackingEnabled);
                            SpatialAudioController.saveParams(draft, rememberDevice);
                        });
                    }
                    if (draft.mode == SpatialDsp.MODE_STEREO_UPMIX || draft.mode == SpatialDsp.MODE_BINAURAL_ATMOS) {
                        tuning.addView(separator(), sepParams());
                        addSliderRow(tuning, str(activity, "ambiance"), draft.ambiancePercent, value -> {
                            draft = new SpatialDsp.Params(draft.mode, draft.widthPercent,
                                    draft.crossfeedPercent, value, draft.headTrackingEnabled);
                            SpatialAudioController.saveParams(draft, rememberDevice);
                        });
                    }
                }
                body.addView(tuning, cardParams());
            }

            // Phase 3: Per-device profiles (Sony / Sennheiser)
            body.addView(sectionHeader(str(activity, "section_device_profile")));
            LinearLayout profileCard = card();
            addSwitchRow(profileCard,
                    str(activity, "remember_device"),
                    str(activity, "remember_device_desc", deviceLabel),
                    rememberDevice,
                    checked -> {
                        rememberDevice = checked;
                        SpatialAudioController.setRememberForCurrentDevice(checked);
                        draft = SpatialAudioController.currentParams();
                        render();
                    });
            if (snap.sonyHeadset || snap.sennheiserHeadset) {
                profileCard.addView(separator(), sepParams());
                String suggestKey = snap.sonyHeadset ? "apply_sony_preset" : "apply_sennheiser_preset";
                addActionRow(profileCard, str(activity, suggestKey), null, () -> {
                    draft = SpatialDeviceProfiles.suggestedPreset(snap.deviceName, snap.headTrackerAvailable);
                    rememberDevice = true;
                    SpatialAudioController.saveParams(draft, true);
                    render();
                });
            }
            body.addView(profileCard, cardParams());
        }

        private void addSliderRow(LinearLayout parent, String labelText, int value, java.util.function.IntConsumer onValue) {
            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView labelView = text(labelText, 15, false, primary);
            TextView percentView = text(value + "%", 14, true, secondary);
            header.addView(labelView, new LinearLayout.LayoutParams(0, -2, 1f));
            header.addView(percentView);
            parent.addView(header);

            SeekBar bar = new SeekBar(activity);
            bar.setMax(100);
            bar.setProgress(value);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    percentView.setText(progress + "%");
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {}

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    onValue.accept(seekBar.getProgress());
                }
            });
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
            barParams.topMargin = dp(6);
            parent.addView(bar, barParams);
        }
    }
}

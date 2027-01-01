package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

/**
 * Silence Trimmer settings screen under {@code Apple Patches > Audio}.
 */
public final class SilenceTrimmerSettings {
    private SilenceTrimmerSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.silenceTrimmer();
    }

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        SilenceTrimmerDsp.Params p = SilenceTrimmerController.currentParams();
        if (!p.enabled) return str(activity, "off");
        return str(activity, "summary_active", p.thresholdDb, p.minSilenceMs);
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key, Object... args) {
        int id = AudioQualityStrings.id(activity, "string", "applepatches_trim_" + key);
        if (id == 0) return key;
        try {
            return args.length == 0 ? activity.getString(id) : activity.getString(id, args);
        } catch (RuntimeException ignored) {
            return key;
        }
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();
        private SilenceTrimmerDsp.Params draft;

        Page(Activity activity, Runnable onChanged) {
            super(activity, title(activity), str(activity, "back"));
            this.draft = SilenceTrimmerController.loadParams(activity);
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
                    summary(activity),
                    draft.enabled,
                    checked -> {
                        draft = draft.withEnabled(checked);
                        SilenceTrimmerController.saveParams(activity, draft);
                        render();
                    });
            mainCard.addView(separator(), sepParams());
            addSwitchRow(mainCard,
                    str(activity, "edges_only"),
                    str(activity, "edges_only_desc"),
                    draft.edgesOnly,
                    checked -> {
                        draft = draft.withEdgesOnly(checked);
                        SilenceTrimmerController.saveParams(activity, draft);
                    });
            body.addView(mainCard, cardParams());

            body.addView(sectionHeader(str(activity, "section_tuning")));
            LinearLayout tuning = card();
            addSliderRow(tuning, str(activity, "threshold"),
                    draft.thresholdDb - SilenceTrimmerDsp.MIN_THRESHOLD_DB,
                    SilenceTrimmerDsp.MAX_THRESHOLD_DB - SilenceTrimmerDsp.MIN_THRESHOLD_DB,
                    v -> (SilenceTrimmerDsp.MIN_THRESHOLD_DB + v) + " dB",
                    v -> {
                        draft = draft.withThresholdDb(SilenceTrimmerDsp.MIN_THRESHOLD_DB + v);
                        SilenceTrimmerController.saveParams(activity, draft);
                    });
            tuning.addView(separator(), sepParams());
            addSliderRow(tuning, str(activity, "min_silence"),
                    (draft.minSilenceMs - SilenceTrimmerDsp.MIN_SILENCE_MS) / 50,
                    (SilenceTrimmerDsp.MAX_SILENCE_MS - SilenceTrimmerDsp.MIN_SILENCE_MS) / 50,
                    v -> (SilenceTrimmerDsp.MIN_SILENCE_MS + v * 50) + " ms",
                    v -> {
                        draft = draft.withMinSilenceMs(SilenceTrimmerDsp.MIN_SILENCE_MS + v * 50);
                        SilenceTrimmerController.saveParams(activity, draft);
                    });
            body.addView(tuning, cardParams());
        }

        private void addSliderRow(LinearLayout parent, String labelText, int progress, int max,
                                  java.util.function.IntFunction<String> formatter,
                                  java.util.function.IntConsumer onCommit) {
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
                }
            });
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
            barParams.topMargin = dp(6);
            parent.addView(bar, barParams);
        }
    }
}

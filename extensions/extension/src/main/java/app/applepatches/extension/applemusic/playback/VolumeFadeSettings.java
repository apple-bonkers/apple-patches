package app.applepatches.extension.applemusic.playback;

import android.app.Activity;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

public final class VolumeFadeSettings {
    private VolumeFadeSettings() {}

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        if (!VolumeFadeController.isEnabled()) return str(activity, "off");
        return str(activity, "summary_active", VolumeFadeController.durationMs());
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key, Object... args) {
        int id = activity.getResources().getIdentifier("applepatches_fade_" + key, "string", activity.getPackageName());
        if (id == 0) return key;
        try {
            return args.length == 0 ? activity.getString(id) : activity.getString(id, args);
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

            LinearLayout mainCard = card();
            addSwitchRow(mainCard,
                    str(activity, "enabled"),
                    summary(activity),
                    VolumeFadeController.isEnabled(),
                    checked -> {
                        VolumeFadeController.save(activity, checked,
                                VolumeFadeController.durationMs(),
                                VolumeFadeController.fadeOnPause(),
                                VolumeFadeController.fadeOnResume(),
                                VolumeFadeController.fadeOnSeek());
                        render();
                    });
            body.addView(mainCard, cardParams());

            body.addView(sectionHeader(str(activity, "duration")));
            LinearLayout durCard = card();
            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            TextView valueLabel = text(VolumeFadeController.durationMs() + " ms", 15, true, primary);
            header.addView(valueLabel, new LinearLayout.LayoutParams(0, -2, 1f));
            durCard.addView(header);

            int steps = (VolumeFadeController.MAX_DURATION_MS - VolumeFadeController.MIN_DURATION_MS) / 50;
            SeekBar bar = new SeekBar(activity);
            bar.setMax(steps);
            bar.setProgress((VolumeFadeController.durationMs() - VolumeFadeController.MIN_DURATION_MS) / 50);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    valueLabel.setText((VolumeFadeController.MIN_DURATION_MS + progress * 50) + " ms");
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {}

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    int ms = VolumeFadeController.MIN_DURATION_MS + seekBar.getProgress() * 50;
                    VolumeFadeController.save(activity,
                            VolumeFadeController.isEnabled(),
                            ms,
                            VolumeFadeController.fadeOnPause(),
                            VolumeFadeController.fadeOnResume(),
                            VolumeFadeController.fadeOnSeek());
                }
            });
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
            barParams.topMargin = dp(6);
            durCard.addView(bar, barParams);
            body.addView(durCard, cardParams());

            body.addView(sectionHeader(str(activity, "options")));
            LinearLayout options = card();
            addSwitchRow(options,
                    str(activity, "on_pause"),
                    str(activity, "on_pause_summary"),
                    VolumeFadeController.fadeOnPause(),
                    checked -> VolumeFadeController.save(activity,
                            VolumeFadeController.isEnabled(),
                            VolumeFadeController.durationMs(),
                            checked,
                            VolumeFadeController.fadeOnResume(),
                            VolumeFadeController.fadeOnSeek()));
            options.addView(separator(), sepParams());
            addSwitchRow(options,
                    str(activity, "on_resume"),
                    str(activity, "on_resume_summary"),
                    VolumeFadeController.fadeOnResume(),
                    checked -> VolumeFadeController.save(activity,
                            VolumeFadeController.isEnabled(),
                            VolumeFadeController.durationMs(),
                            VolumeFadeController.fadeOnPause(),
                            checked,
                            VolumeFadeController.fadeOnSeek()));
            options.addView(separator(), sepParams());
            addSwitchRow(options,
                    str(activity, "on_seek"),
                    str(activity, "on_seek_summary"),
                    VolumeFadeController.fadeOnSeek(),
                    checked -> VolumeFadeController.save(activity,
                            VolumeFadeController.isEnabled(),
                            VolumeFadeController.durationMs(),
                            VolumeFadeController.fadeOnPause(),
                            VolumeFadeController.fadeOnResume(),
                            checked));
            body.addView(options, cardParams());
        }
    }
}

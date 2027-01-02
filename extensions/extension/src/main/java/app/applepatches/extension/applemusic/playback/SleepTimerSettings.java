package app.applepatches.extension.applemusic.playback;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

public final class SleepTimerSettings {
    private SleepTimerSettings() {}

    public static String title(Activity activity) {
        return str(activity, "title");
    }

    public static String summary(Activity activity) {
        int mode = SleepTimerController.mode();
        if (mode == SleepTimerController.MODE_END_OF_TRACK) {
            return str(activity, "summary_track");
        }
        if (mode == SleepTimerController.MODE_TIMED) {
            return str(activity, "summary_remaining",
                    SleepTimerController.formatRemaining(SleepTimerController.remainingMs()));
        }
        return str(activity, "off");
    }

    public static void open(Activity activity, Runnable onChanged) {
        new Page(activity, onChanged);
    }

    private static String str(Activity activity, String key, Object... args) {
        int id = activity.getResources().getIdentifier("applepatches_sleep_" + key, "string", activity.getPackageName());
        if (id == 0) return key;
        try {
            return args.length == 0 ? activity.getString(id) : activity.getString(id, args);
        } catch (RuntimeException ignored) {
            return key;
        }
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();
        private final Handler uiHandler = new Handler(Looper.getMainLooper());
        private final Runnable refreshTick = new Runnable() {
            @Override
            public void run() {
                if (!dialog.isShowing()) return;
                updateStatusLabel();
                if (SleepTimerController.mode() == SleepTimerController.MODE_TIMED) {
                    uiHandler.postDelayed(this, 1000L);
                }
            }
        };
        private TextView statusView;

        Page(Activity activity, Runnable onChanged) {
            super(activity, title(activity), str(activity, "back"));
            dialog.setOnDismissListener(d -> {
                uiHandler.removeCallbacks(refreshTick);
                if (onChanged != null) onChanged.run();
            });
            render();
        }

        private void updateStatusLabel() {
            if (statusView != null) {
                statusView.setText(summary(activity));
            }
        }

        private void render() {
            uiHandler.removeCallbacks(refreshTick);
            body.removeAllViews();

            LinearLayout statusCard = card();
            statusView = text(summary(activity), 16, true, primary);
            statusCard.addView(statusView);
            statusCard.addView(separator(), sepParams());
            addSwitchRow(statusCard,
                    str(activity, "fade_out"),
                    str(activity, "fade_out_summary"),
                    SleepTimerController.isFadeOutEnabled(),
                    checked -> SleepTimerController.setFadeOutEnabled(activity, checked));
            body.addView(statusCard, cardParams());

            body.addView(sectionHeader(str(activity, "presets")));
            LinearLayout presets = card();
            View offRow = addRadioRow(presets, str(activity, "off"), null,
                    SleepTimerController.mode() == SleepTimerController.MODE_OFF, () -> {
                        SleepTimerController.cancel();
                        render();
                    });
            offRow.setMinimumHeight(dp(44));
            presets.addView(separator(), sepParams());
            View trackRow = addRadioRow(presets, str(activity, "end_of_track"), null,
                    SleepTimerController.mode() == SleepTimerController.MODE_END_OF_TRACK, () -> {
                        SleepTimerController.startEndOfTrack();
                        render();
                    });
            trackRow.setMinimumHeight(dp(44));
            for (int minutes : SleepTimerController.PRESET_MINUTES) {
                presets.addView(separator(), sepParams());
                addActionRow(presets, str(activity, "minutes", minutes), null, () -> {
                    SleepTimerController.startMinutes(minutes);
                    render();
                });
                View row = presets.getChildAt(presets.getChildCount() - 1);
                if (row != null) row.setMinimumHeight(dp(44));
            }
            body.addView(presets, cardParams());

            body.addView(sectionHeader(str(activity, "custom")));
            LinearLayout customCard = card();
            LinearLayout header = new LinearLayout(activity);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            int initial = SleepTimerController.customMinutes();
            TextView valueLabel = text(str(activity, "minutes", initial), 15, true, primary);
            header.addView(valueLabel, new LinearLayout.LayoutParams(0, -2, 1f));
            customCard.addView(header);

            SeekBar bar = new SeekBar(activity);
            bar.setMax(179);
            bar.setProgress(Math.max(0, Math.min(179, initial - 1)));
            final TextView[] startCustomLabel = new TextView[1];
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    int mins = progress + 1;
                    valueLabel.setText(str(activity, "minutes", mins));
                    if (startCustomLabel[0] != null) {
                        startCustomLabel[0].setText(str(activity, "start_custom", mins));
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {}

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    SleepTimerController.setCustomMinutes(activity, seekBar.getProgress() + 1);
                }
            });
            LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(-1, -2);
            barParams.topMargin = dp(6);
            customCard.addView(bar, barParams);
            customCard.addView(separator(), sepParams());
            addActionRow(customCard, str(activity, "start_custom", initial), null, () -> {
                int mins = bar.getProgress() + 1;
                SleepTimerController.setCustomMinutes(activity, mins);
                SleepTimerController.startMinutes(mins);
                render();
            });
            View startRow = customCard.getChildAt(customCard.getChildCount() - 1);
            if (startRow instanceof LinearLayout) {
                View labels = ((LinearLayout) startRow).getChildAt(0);
                if (labels instanceof LinearLayout) {
                    View titleView = ((LinearLayout) labels).getChildAt(0);
                    if (titleView instanceof TextView) {
                        startCustomLabel[0] = (TextView) titleView;
                    }
                }
            }
            body.addView(customCard, cardParams());

            if (SleepTimerController.mode() == SleepTimerController.MODE_TIMED) {
                uiHandler.postDelayed(refreshTick, 1000L);
            }
        }
    }
}

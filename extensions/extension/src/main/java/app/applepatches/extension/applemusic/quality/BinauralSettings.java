package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.os.Build;

import app.applepatches.extension.applemusic.appearance.SettingsDialog;

public final class BinauralSettings {
    private BinauralSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.automaticBinaural();
    }

    public static String title(Activity activity) {
        return AudioQualityStrings.text(activity, "binaural_playback");
    }

    public static void open(Activity activity) {
        int currentMode = HeadphoneBinaural.getMode(activity);
        int checkedIndex = switch (currentMode) {
            case HeadphoneBinaural.MODE_AUTOMATIC -> 0;
            case HeadphoneBinaural.MODE_ALWAYS -> 1;
            default -> 2;
        };
        String[] choices = new String[]{
                AudioQualityStrings.text(activity, "binaural_mode_automatic"),
                AudioQualityStrings.text(activity, "binaural_mode_always"),
                AudioQualityStrings.text(activity, "binaural_mode_off")
        };
        SettingsDialog dialog = new SettingsDialog(activity, title(activity))
                .setSingleChoiceItems(choices, checkedIndex, false, which -> {
                    int nextMode = switch (which) {
                        case 0 -> HeadphoneBinaural.MODE_AUTOMATIC;
                        case 1 -> HeadphoneBinaural.MODE_ALWAYS;
                        default -> HeadphoneBinaural.MODE_OFF;
                    };
                    HeadphoneBinaural.setMode(activity, nextMode);
                    AudioQualityController.requestQualityEntryRefresh();
                    PlaybackQualitySwitch.notifyAudioQualityChanged();
                });
        boolean hasLeftAction = false;
        if (Build.VERSION.SDK_INT >= 31 && !AudioQualityMonitor.hasBluetoothConnectPermission(activity)) {
            dialog.addActionButton(AudioQualityStrings.text(activity, "binaural_allow_bluetooth"), false, true,
                    () -> activity.requestPermissions(
                            new String[]{AudioQualityMonitor.PERM_BLUETOOTH_CONNECT}, 0x4b30));
            hasLeftAction = true;
        }
        if (PlaybackQualitySwitch.mode() != PlaybackQualitySwitch.DEFAULT) {
            dialog.addActionButton(AudioQualityStrings.text(activity, "binaural_auto_quality"), false, true,
                    () -> PlaybackQualitySwitch.select(PlaybackQualitySwitch.DEFAULT));
            hasLeftAction = true;
        }
        if (hasLeftAction) {
            dialog.addSpacer();
        }
        dialog.addActionButton(activity.getString(android.R.string.ok), true, true, null);
        dialog.show();
    }
}

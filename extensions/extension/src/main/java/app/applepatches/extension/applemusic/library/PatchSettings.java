package app.applepatches.extension.applemusic.library;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.Toast;

import app.applepatches.extension.applemusic.analysis.TempoKeyController;
import app.applepatches.extension.applemusic.appearance.SettingsPage;
import app.applepatches.extension.applemusic.automix.AutoMixSettings;
import app.applepatches.extension.applemusic.font.FontController;
import app.applepatches.extension.applemusic.glass.GlassSettings;
import app.applepatches.extension.applemusic.immersive.ImmersiveSettings;
import app.applepatches.extension.applemusic.lyrics.LrclibController;
import app.applepatches.extension.applemusic.lyrics.LyricsFeatures;
import app.applepatches.extension.applemusic.menus.StartupTabController;
import app.applepatches.extension.applemusic.playback.AudioDucking;
import app.applepatches.extension.applemusic.playback.BackgroundPlayback;
import app.applepatches.extension.applemusic.playback.SleepTimerSettings;
import app.applepatches.extension.applemusic.playback.VolumeFadeSettings;
import app.applepatches.extension.applemusic.quality.AudioQualityFeatures;
import app.applepatches.extension.applemusic.quality.BinauralSettings;
import app.applepatches.extension.applemusic.quality.EightDAudioSettings;
import app.applepatches.extension.applemusic.quality.PreBufferSettings;
import app.applepatches.extension.applemusic.quality.SilenceTrimmerSettings;
import app.applepatches.extension.applemusic.quality.SpatialSettings;
import app.applepatches.extension.applemusic.quality.SpeedPitchSettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PatchSettings {
    public static final String MINIMIZE_BOTTOM_BAR = "minimize_bottom_bar";
    public static final String MINIMIZED_LEFT_TAB = "minimized_left_tab";
    public static final String SWIPE_TRACKS = "now_playing_swipe_tracks";
    public static final String SWIPE_UP = "now_playing_swipe_up";
    private static final String TITLE = "Apple Patches";
    private static final String GITHUB_PROFILE = "https://github.com/apple-bonkers";
    private static WeakReference<Activity> owner = new WeakReference<>(null);

    private PatchSettings() {}

    // Each selected patch enables its own entry. Its resources may otherwise be absent.
    static boolean customFont() { return false; }
    static boolean navigation() { return false; }
    static boolean startupTab() { return false; }
    static boolean liquidGlass() { return false; }
    static boolean minimizeBottomBar() { return false; }
    static boolean tempoKey() { return false; }
    static boolean immersive() { return false; }
    static boolean nowPlayingGestures() { return false; }
    static boolean lyrics() { return false; }
    static boolean sing() { return false; }
    static boolean backgroundPlayback() { return false; }
    static boolean disableAudioDucking() { return false; }
    static boolean sleepTimer() { return false; }
    static boolean volumeFade() { return false; }
    static boolean libraryTools() { return false; }
    static boolean metadataRepair() { return false; }
    static boolean unavailableRepair() { return false; }
    static boolean discord() { return false; }
    static boolean listenBrainz() { return false; }
    static boolean autoMix() { return false; }

    public static void attach(Object fragment) {
        try {
            owner = new WeakReference<>((Activity) MusicReflection.call(fragment, "getActivity"));
        } catch (ReflectiveOperationException | RuntimeException error) {
            owner.clear();
            Log.w(TITLE, "Could not attach to Apple Music settings", error);
        }
    }

    public static List<?> withEntry(List<?> items) {
        WeakReference<Activity> reference = owner;
        Activity activity = reference.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return items;
        try {
            String lyricsTitle = lyrics() ? LrclibController.settingsTitle(activity) : null;
            List<LicenseDocument> licenses = LicenseDocument.forPatches(
                    LyricsFeatures.pronunciation(), AudioQualityFeatures.usbDacOutput(), sing());
            if (!hasAppearance(activity) && lyricsTitle == null && !hasAudio()
                    && !hasLibrary() && !discord() && !listenBrainz() && licenses.isEmpty()) return items;

            Object action = MusicReflection.action(() -> {
                Activity current = reference.get();
                if (current != null && !current.isFinishing() && !current.isDestroyed()) {
                    new Page(current, lyricsTitle, licenses);
                }
            });
            Object row = MusicReflection.create("com.apple.android.music.settings2.model.b$b$b",
                    TITLE, null, false, null, null, action, 382);
            Object category = MusicReflection.create("com.apple.android.music.settings2.model.b$a",
                    null, Collections.singletonList(row), null, 59);
            List<Object> result = new ArrayList<>(items);
            result.add(Math.min(1, result.size()), category);
            return result;
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(TITLE, "Could not add the patch settings entry", error);
            return items;
        }
    }

    private static boolean hasAppearance(Context context) {
        return customFont() || navigation() || startupTab() || hasGlass() || hasBottomBarMinimizer(context)
                || immersive() || nowPlayingGestures() || tempoKey();
    }

    private static boolean hasBottomBarMinimizer(Context context) {
        return minimizeBottomBar() && !usesNavigationDrawer(context);
    }

    public static boolean usesNavigationDrawer(Context context) {
        var resources = context.getResources();
        int id = resources.getIdentifier("useNavigationDrawer", "bool", context.getPackageName());
        return id != 0 && resources.getBoolean(id);
    }

    public static SharedPreferences appearancePreferences(Context context) {
        return context.getSharedPreferences("applepatches_appearance", Context.MODE_PRIVATE);
    }

    private static boolean hasGlass() {
        return Build.VERSION.SDK_INT >= 33 && liquidGlass();
    }

    private static boolean hasAudio() {
        return autoMix() || BinauralSettings.available() || SpatialSettings.available()
                || EightDAudioSettings.available()
                || SpeedPitchSettings.available() || SilenceTrimmerSettings.available()
                || sing() || backgroundPlayback() || disableAudioDucking()
                || sleepTimer() || volumeFade();
    }

    private static boolean hasLibrary() {
        return libraryTools() || metadataRepair() || unavailableRepair();
    }

    public static String label(Context context, String key) {
        return context.getString(LibraryStrings.id(context, "string", "applepatches_settings_" + key));
    }

    public static String backLabel(Context context) {
        return label(context, "back");
    }

    private static final class GesturePage extends SettingsPage {
        private final SharedPreferences preferences;
        private final LinearLayout choices;

        GesturePage(Activity activity) {
            super(activity, label(activity, "now_playing_gestures"), backLabel(activity));
            preferences = appearancePreferences(activity);
            LinearLayout body = createScrollBody();
            LinearLayout tracks = card();
            body.addView(tracks, cardParams());
            addSwitchRow(tracks, label(activity, SWIPE_TRACKS),
                    label(activity, "now_playing_swipe_tracks_summary"),
                    preferences.getBoolean(SWIPE_TRACKS, true),
                    enabled -> preferences.edit().putBoolean(SWIPE_TRACKS, enabled).apply());
            body.addView(sectionHeader(label(activity, SWIPE_UP)));
            choices = card();
            body.addView(choices, cardParams());
            showChoices(preferences.getString(SWIPE_UP, "lyrics"));
        }

        private void showChoices(String selected) {
            choices.removeAllViews();
            for (String key : new String[]{"lyrics", "queue", "off"}) {
                if (choices.getChildCount() > 0) choices.addView(separator(), sepParams());
                View row = addRadioRow(choices, label(activity, key), null, key.equals(selected), () -> {
                    preferences.edit().putString(SWIPE_UP, key).apply();
                    showChoices(key);
                });
                row.setMinimumHeight(dp(48));
            }
        }
    }

    private static final class Page extends SettingsPage {
        private final LinearLayout body = createScrollBody();

        Page(Activity activity, String lyricsTitle, List<LicenseDocument> licenses) {
            super(activity, TITLE, backLabel(activity));
            if (hasAppearance(activity)) showAppearance(section("appearance"));
            if (lyricsTitle != null) {
                entry(section("lyrics"), lyricsTitle, () -> LrclibController.openSettings(activity));
            }
            if (hasAudio()) {
                LinearLayout audio = section("audio");
                if (autoMix()) {
                    addActionRow(audio, AutoMixSettings.title(activity), AutoMixSettings.summary(activity),
                            () -> AutoMixSettings.open(activity));
                }
                if (BinauralSettings.available()) {
                    entry(audio, BinauralSettings.title(activity), () -> BinauralSettings.open(activity));
                }
                if (SpatialSettings.available()) {
                    addActionRow(audio, SpatialSettings.title(activity), SpatialSettings.summary(activity),
                            () -> SpatialSettings.open(activity, () -> {
                                if (dialog.isShowing()) {
                                    dialog.dismiss();
                                    new Page(activity, lyricsTitle, licenses);
                                }
                            }));
                }
                if (EightDAudioSettings.available()) {
                    addActionRow(audio, EightDAudioSettings.title(activity), EightDAudioSettings.summary(activity),
                            () -> EightDAudioSettings.open(activity, () -> {
                                if (dialog.isShowing()) {
                                    dialog.dismiss();
                                    new Page(activity, lyricsTitle, licenses);
                                }
                            }));
                }
                if (SpeedPitchSettings.available()) {
                    addActionRow(audio, SpeedPitchSettings.title(activity), SpeedPitchSettings.summary(activity),
                            () -> SpeedPitchSettings.open(activity, () -> {
                                if (dialog.isShowing()) {
                                    dialog.dismiss();
                                    new Page(activity, lyricsTitle, licenses);
                                }
                            }));
                }
                if (SilenceTrimmerSettings.available()) {
                    addActionRow(audio, SilenceTrimmerSettings.title(activity), SilenceTrimmerSettings.summary(activity),
                            () -> SilenceTrimmerSettings.open(activity, () -> {
                                if (dialog.isShowing()) {
                                    dialog.dismiss();
                                    new Page(activity, lyricsTitle, licenses);
                                }
                            }));
                }
                if (PreBufferSettings.available()) {
                    addActionRow(audio, PreBufferSettings.title(activity), PreBufferSettings.summary(activity),
                            () -> PreBufferSettings.open(activity, () -> {
                                if (dialog.isShowing()) {
                                    dialog.dismiss();
                                    new Page(activity, lyricsTitle, licenses);
                                }
                            }));
                }
                if (sing()) entry(audio, SingSettings.title(activity), () -> SingSettings.open(activity));
                if (backgroundPlayback()) {
                    separateRows(audio);
                    Switch control = addSwitchRow(audio, label(activity, "background_playback"),
                            label(activity, "background_playback_summary"), BackgroundPlayback.enabled(activity),
                            checked -> BackgroundPlayback.setEnabled(activity, checked));
                    ((View) control.getParent()).setPadding(0, dp(10), 0, dp(10));
                }
                if (disableAudioDucking()) {
                    separateRows(audio);
                    Switch control = addSwitchRow(audio, label(activity, "disable_audio_ducking"),
                            label(activity, "disable_audio_ducking_summary"), AudioDucking.enabled(activity),
                            checked -> AudioDucking.setEnabled(activity, checked));
                    ((View) control.getParent()).setPadding(0, dp(10), 0, dp(10));
                }
                if (sleepTimer()) {
                    separateRows(audio);
                    addActionRow(audio, SleepTimerSettings.title(activity), SleepTimerSettings.summary(activity),
                            () -> SleepTimerSettings.open(activity, () -> {
                                if (dialog.isShowing()) {
                                    dialog.dismiss();
                                    new Page(activity, lyricsTitle, licenses);
                                }
                            }));
                }
                if (volumeFade()) {
                    separateRows(audio);
                    addActionRow(audio, VolumeFadeSettings.title(activity), VolumeFadeSettings.summary(activity),
                            () -> VolumeFadeSettings.open(activity, () -> {
                                if (dialog.isShowing()) {
                                    dialog.dismiss();
                                    new Page(activity, lyricsTitle, licenses);
                                }
                            }));
                }
            }
            if (hasLibrary()) {
                LinearLayout library = section("library");
                if (libraryTools()) entry(library, label(activity, "backup"), this::showBackup);
                if (metadataRepair()) entry(library, MetadataStrings.text(activity, "scan_action"),
                        () -> MetadataRepair.open(activity));
                if (unavailableRepair()) entry(library, UnavailableStrings.text(activity, "scan_action"),
                        () -> UnavailableRepair.open(activity));
            }
            if (discord() || listenBrainz()) {
                LinearLayout services = section("services");
                if (discord()) {
                    entry(services, "Discord Rich Presence", () -> DiscordSettings.open(activity));
                }
                if (listenBrainz()) {
                    separateRows(services);
                    entry(services, "ListenBrainz", () -> ListenBrainzSettings.open(activity));
                }
            }
            LinearLayout about = section("about");
            app.applepatches.extension.applemusic.diagnostics.DiagnosticsPage.populateAbout(
                    this, about, () -> {
                        if (!licenses.isEmpty()) {
                            entry(about, label(activity, "licenses"), () -> LicensePage.open(activity, licenses));
                        }
                    });
            body.addView(sectionHeader("GitHub"));
            LinearLayout links = addListGroup(body);
            Drawable mark = icon("github");
            mark.setTint(primary);
            addActionRow(links, label(activity, "repository"), "apple-bonkers/morphe-patches", mark,
                    () -> openLink(GITHUB_PROFILE + "/morphe-patches"));
        }

        private Drawable icon(String name) {
            int id = LibraryStrings.id(activity, "drawable", "applepatches_settings_" + name);
            return activity.getDrawable(id).mutate();
        }

        private void openLink(String url) {
            try {
                activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (ActivityNotFoundException | SecurityException error) {
                Toast.makeText(activity, label(activity, "link_error"), Toast.LENGTH_SHORT).show();
            }
        }

        private LinearLayout section(String key) {
            body.addView(sectionHeader(label(activity, key)));
            return addListGroup(body);
        }

        private void entry(LinearLayout group, String title, Runnable open) {
            addActionRow(group, title, null, open);
        }

        private void showAppearance(LinearLayout group) {
            group.removeAllViews();
            Runnable refresh = () -> {
                if (dialog.isShowing()) showAppearance(group);
            };
            if (customFont()) entry(group, FontController.settingsTitle(activity),
                    () -> FontController.openSettings(activity));
            if (navigation()) entry(group, MenuSettings.title(activity), () -> MenuSettings.open(activity, refresh));
            if (startupTab()) {
                separateRows(group);
                StartupTabController.addSettingsRow(this, group, refresh);
            }
            if (hasGlass()) entry(group, label(activity, "glass"), () -> new GlassSettings(activity));
            if (hasBottomBarMinimizer(activity)) {
                SharedPreferences preferences = appearancePreferences(activity);
                boolean enabled = preferences.getBoolean(MINIMIZE_BOTTOM_BAR, true);
                separateRows(group);
                Switch control = addSwitchRow(group, label(activity, "minimize_bottom_bar"),
                        label(activity, "minimize_bottom_bar_summary"), enabled, checked -> {
                            preferences.edit().putBoolean(MINIMIZE_BOTTOM_BAR, checked).apply();
                            refresh.run();
                        });
                ((View) control.getParent()).setPadding(0, dp(10), 0, dp(10));
                if (enabled) MenuSettings.addMinimizedLeftTabRow(this, group, refresh);
            }
            if (tempoKey()) {
                separateRows(group);
                Switch control = addSwitchRow(group, label(activity, "tempo_key"),
                        label(activity, "tempo_key_description"), TempoKeyController.enabled(activity),
                        checked -> TempoKeyController.setEnabled(activity, checked));
                ((View) control.getParent()).setPadding(0, dp(10), 0, dp(10));
            }
            if (immersive()) {
                addActionRow(group, ImmersiveSettings.settingsTitle(activity), ImmersiveSettings.summary(activity),
                        () -> ImmersiveSettings.open(activity, refresh));
            }
            if (nowPlayingGestures()) {
                entry(group, label(activity, "now_playing_gestures"), () -> new GesturePage(activity));
            }
        }

        private void showBackup() {
            SettingsPage page = new SettingsPage(activity, label(activity, "backup"), backLabel(activity));
            LinearLayout group = page.addListGroup(page.createScrollBody());
            String[] labels = {"export_all", "export_playlists", "import_backup"};
            for (int i = 0; i < labels.length; i++) {
                int action = i;
                page.addActionRow(group, LibraryStrings.text(activity, labels[i]), null,
                        () -> LibraryTools.open(activity, action));
            }
        }
    }
}

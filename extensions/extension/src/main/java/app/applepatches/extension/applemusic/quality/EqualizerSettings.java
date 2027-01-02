package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.util.Log;

import app.applepatches.extension.applemusic.appearance.SettingsDialog;
import app.applepatches.extension.applemusic.appearance.SettingsPage;
import app.applepatches.extension.applemusic.library.MusicReflection;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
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
        return activePresetLabel(activity, route, EqualizerController.getProfile(route).preset)
                + " · " + routeName(activity, route);
    }

    static String statusLine(Activity activity) {
        if (!EqualizerController.isEnabled()) return str(activity, "status_off");
        if (EqualizerController.isBypassedForBitPerfect(activity)) {
            return str(activity, "status_bypass_bit_perfect");
        }
        int route = EqualizerController.detectCurrentRoute();
        EqualizerDsp.Profile p = EqualizerController.getProfile(route);
        return str(activity, "status_active", activePresetLabel(activity, route, p.preset), routeName(activity, route));
    }

    private static String activePresetLabel(Activity activity, int route, int preset) {
        String savedName = EqualizerController.getActiveSavedName(activity, route);
        return savedName != null ? savedName : presetName(activity, preset);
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

    private static final String TAG = "ApplePatchesEq";
    private static WeakReference<Activity> owner = new WeakReference<>(null);

    public static void attach(Activity activity) {
        if (activity != null) {
            EqualizerController.initialize(activity);
            owner = new WeakReference<>(activity);
        }
    }

    public static List<?> withPreference(List<?> items) {
        Activity activity = owner.get();
        if (activity == null || activity.isFinishing() || items == null) return items;
        EqualizerController.initialize(activity);
        try {
            String rowTitle = resolveNativeEqualizerTitle(activity);
            String rowSummary = summary(activity);
            Object action = MusicReflection.action(() -> {
                Activity current = owner.get();
                if (current != null && !current.isFinishing()) {
                    open(current, null);
                }
            });
            Object eqRow = MusicReflection.create(
                    "com.apple.android.music.settings2.model.b$b$b",
                    rowTitle, rowSummary, false, null, null, action,
                    rowSummary == null ? 382 : 378);

            List<Object> result = new ArrayList<>(items.size() + 1);
            boolean replaced = false;
            for (Object item : items) {
                if (!replaced && isEqualizerPreference(item, rowTitle)) {
                    result.add(eqRow);
                    replaced = true;
                } else {
                    result.add(item);
                }
            }
            if (!replaced) {
                int insertAt = Math.min(2, result.size());
                result.add(insertAt, eqRow);
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "Could not replace Equalizer settings row", e);
            return items;
        }
    }

    private static String resolveNativeEqualizerTitle(Activity activity) {
        String[] candidates = {
                "setting_equalizer_title",
                "settings_equalizer_title",
                "equalizer_title",
                "equalizer"
        };
        for (String name : candidates) {
            try {
                int id = activity.getResources().getIdentifier(name, "string", activity.getPackageName());
                if (id != 0) {
                    String value = activity.getString(id);
                    if (value != null && !value.isEmpty()) return value;
                }
            } catch (RuntimeException ignored) {
            }
        }
        return "Equalizer";
    }

    private static boolean isEqualizerPreference(Object item, String nativeTitle) {
        if (item == null) return false;
        try {
            Object label = item.getClass().getMethod("a").invoke(item);
            if (label instanceof String text) {
                if (text.equalsIgnoreCase(nativeTitle)
                        || text.equalsIgnoreCase("Equalizer")
                        || text.equals("イコライザ")
                        || text.equals("イコライザー")) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return false;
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

            // Actions (Preset picker, AutoEq database/import, Saved profiles, Reset)
            body.addView(sectionHeader(str(activity, "section_presets")));
            LinearLayout actions = card();
            addActionRow(actions, str(activity, "preset"),
                    activePresetLabel(activity, editingRoute, draft.preset), this::openPresetPicker);
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "save_profile"),
                    str(activity, "save_profile_desc"), this::openSaveProfileDialog);
            List<EqualizerController.SavedProfile> saved = EqualizerController.loadSavedProfiles(activity);
            if (!saved.isEmpty()) {
                actions.addView(separator(), sepParams());
                addActionRow(actions, str(activity, "manage_saved_profiles"),
                        str(activity, "manage_saved_profiles_count", saved.size()),
                        this::openManageSavedProfilesDialog);
            }
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "browse_autoeq"), str(activity, "browse_autoeq_desc"), this::openAutoEqBrowser);
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "import_autoeq_file"), str(activity, "import_autoeq_file_desc"), this::pickAutoEqFile);
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "import_autoeq"), str(activity, "import_autoeq_desc"), this::openAutoEqDialog);
            actions.addView(separator(), sepParams());
            addActionRow(actions, str(activity, "reset"), null, () -> {
                draft = EqualizerDsp.Profile.flat();
                EqualizerController.saveProfile(activity, editingRoute, draft, null);
                render();
            });
            body.addView(actions, cardParams());

            // Preamp & shelves
            body.addView(sectionHeader(str(activity, "section_tone")));
            LinearLayout tone = card();
            addGainSlider(tone, str(activity, "preamp"), draft.preampDb, db -> {
                draft = draft.withPreamp(db);
                EqualizerController.saveProfile(activity, editingRoute, draft, null);
            });
            tone.addView(separator(), sepParams());
            addGainSlider(tone, str(activity, "bass_shelf"), draft.bassShelfDb, db -> {
                draft = draft.withBassShelf(db);
                EqualizerController.saveProfile(activity, editingRoute, draft, null);
            });
            tone.addView(separator(), sepParams());
            addGainSlider(tone, str(activity, "treble_shelf"), draft.trebleShelfDb, db -> {
                draft = draft.withTrebleShelf(db);
                EqualizerController.saveProfile(activity, editingRoute, draft, null);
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
                    EqualizerController.saveProfile(activity, editingRoute, draft, null);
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
            List<EqualizerController.SavedProfile> saved = EqualizerController.loadSavedProfiles(activity);
            String activeSaved = EqualizerController.getActiveSavedName(activity, editingRoute);

            String[] labels = new String[ids.length + saved.size()];
            int checked = -1;
            for (int i = 0; i < ids.length; i++) {
                labels[i] = presetName(activity, ids[i]);
                if (activeSaved == null && ids[i] == draft.preset) checked = i;
            }
            for (int i = 0; i < saved.size(); i++) {
                EqualizerController.SavedProfile sp = saved.get(i);
                labels[ids.length + i] = sp.name;
                if (activeSaved != null && activeSaved.equalsIgnoreCase(sp.name)) {
                    checked = ids.length + i;
                }
            }
            new SettingsDialog(activity, str(activity, "preset"))
                    .setSingleChoiceItems(labels, checked, true, which -> {
                        if (which < ids.length) {
                            draft = EqualizerDsp.Profile.forPreset(ids[which]);
                            EqualizerController.saveProfile(activity, editingRoute, draft, null);
                        } else {
                            EqualizerController.SavedProfile chosen = saved.get(which - ids.length);
                            draft = chosen.profile;
                            EqualizerController.saveProfile(activity, editingRoute, draft, chosen.name);
                        }
                        render();
                    })
                    .addActionButton(activity.getString(android.R.string.cancel), false, true, null)
                    .show();
        }

        private void openSaveProfileDialog() {
            SettingsDialog modal = new SettingsDialog(activity, str(activity, "save_profile"));

            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(16);
            container.setPadding(pad, dp(12), pad, dp(14));

            EditText input = new EditText(activity);
            input.setSingleLine(true);
            input.setHint(str(activity, "save_profile_hint"));
            String current = EqualizerController.getActiveSavedName(activity, editingRoute);
            if (current != null) {
                input.setText(current);
                input.setSelection(current.length());
            }
            input.setTextColor(modal.primary);
            input.setHintTextColor(modal.secondary);
            input.setTextSize(15f);
            input.setBackground(modal.roundedField());
            input.setPadding(dp(14), dp(10), dp(14), dp(10));
            container.addView(input, new LinearLayout.LayoutParams(-1, -2));

            modal.setBody(container)
                    .addActionButton(activity.getString(android.R.string.cancel), false, true, null)
                    .addActionButton(activity.getString(android.R.string.ok), true, false, () -> {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty()) {
                            Toast.makeText(activity, str(activity, "save_profile_empty"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        EqualizerController.saveNamedProfile(activity, name, draft);
                        EqualizerController.setActiveSavedName(activity, editingRoute, name);
                        Toast.makeText(activity, str(activity, "save_profile_ok", name), Toast.LENGTH_SHORT).show();
                        modal.dismiss();
                        render();
                    })
                    .show();
        }

        private void openManageSavedProfilesDialog() {
            List<EqualizerController.SavedProfile> saved = EqualizerController.loadSavedProfiles(activity);
            if (saved.isEmpty()) return;
            String[] labels = new String[saved.size()];
            for (int i = 0; i < saved.size(); i++) {
                labels[i] = saved.get(i).name;
            }
            new SettingsDialog(activity, str(activity, "manage_saved_profiles"))
                    .setSingleChoiceItems(labels, -1, true, which -> {
                        EqualizerController.SavedProfile target = saved.get(which);
                        String[] actions = {
                                str(activity, "apply_profile"),
                                str(activity, "rename_profile"),
                                str(activity, "delete_profile")
                        };
                        new SettingsDialog(activity, target.name)
                                .setSingleChoiceItems(actions, -1, true, action -> {
                                    if (action == 0) {
                                        draft = target.profile;
                                        EqualizerController.saveProfile(activity, editingRoute, draft, target.name);
                                        render();
                                    } else if (action == 1) {
                                        openRenameProfileDialog(target);
                                    } else if (action == 2) {
                                        EqualizerController.deleteSavedProfile(activity, target.name);
                                        Toast.makeText(activity, str(activity, "delete_profile_ok", target.name), Toast.LENGTH_SHORT).show();
                                        render();
                                    }
                                })
                                .addActionButton(activity.getString(android.R.string.cancel), false, true, null)
                                .show();
                    })
                    .addActionButton(activity.getString(android.R.string.cancel), false, true, null)
                    .show();
        }

        private void openRenameProfileDialog(EqualizerController.SavedProfile target) {
            SettingsDialog modal = new SettingsDialog(activity, str(activity, "rename_profile"));

            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(16);
            container.setPadding(pad, dp(12), pad, dp(14));

            EditText input = new EditText(activity);
            input.setSingleLine(true);
            input.setHint(str(activity, "save_profile_hint"));
            input.setText(target.name);
            input.setSelection(target.name.length());
            input.setTextColor(modal.primary);
            input.setHintTextColor(modal.secondary);
            input.setTextSize(15f);
            input.setBackground(modal.roundedField());
            input.setPadding(dp(14), dp(10), dp(14), dp(10));
            container.addView(input, new LinearLayout.LayoutParams(-1, -2));

            modal.setBody(container)
                    .addActionButton(activity.getString(android.R.string.cancel), false, true, null)
                    .addActionButton(activity.getString(android.R.string.ok), true, false, () -> {
                        String newName = input.getText().toString().trim();
                        if (newName.isEmpty()) {
                            Toast.makeText(activity, str(activity, "save_profile_empty"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!EqualizerController.renameSavedProfile(activity, target.name, newName)) {
                            Toast.makeText(activity, str(activity, "rename_profile_exists", newName), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Toast.makeText(activity, str(activity, "rename_profile_ok", newName), Toast.LENGTH_SHORT).show();
                        modal.dismiss();
                        render();
                    })
                    .show();
        }

        private void openAutoEqBrowser() {
            final int targetRoute = editingRoute;
            final SettingsDialog browser = new SettingsDialog(activity, str(activity, "browse_autoeq"));

            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(16);
            container.setPadding(pad, dp(12), pad, 0);

            EditText search = new EditText(activity);
            search.setSingleLine(true);
            search.setHint(str(activity, "browse_autoeq_search_hint"));
            search.setTextColor(browser.primary);
            search.setHintTextColor(browser.secondary);
            search.setTextSize(15f);
            search.setBackground(browser.roundedField());
            search.setPadding(dp(14), dp(10), dp(14), dp(10));
            container.addView(search, new LinearLayout.LayoutParams(-1, -2));

            TextView status = new TextView(activity);
            status.setText(str(activity, "browse_autoeq_loading"));
            status.setTextSize(12.5f);
            status.setTextColor(browser.secondary);
            status.setPadding(dp(4), dp(8), dp(4), dp(6));
            container.addView(status, new LinearLayout.LayoutParams(-1, -2));

            ListView list = new ListView(activity);
            list.setDivider(new ColorDrawable(browser.separator));
            list.setDividerHeight(1);
            final List<AutoEqDatabase.Entry> allEntries = new ArrayList<>();
            final List<AutoEqDatabase.Entry> shownEntries = new ArrayList<>();
            final BaseAdapter adapter = new BaseAdapter() {
                @Override public int getCount() { return shownEntries.size(); }
                @Override public Object getItem(int position) { return shownEntries.get(position); }
                @Override public long getItemId(int position) { return position; }

                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    LinearLayout row;
                    TextView nameView;
                    TextView sourceView;
                    if (convertView instanceof LinearLayout) {
                        row = (LinearLayout) convertView;
                        nameView = (TextView) row.getChildAt(0);
                        sourceView = (TextView) row.getChildAt(1);
                    } else {
                        row = new LinearLayout(activity);
                        row.setOrientation(LinearLayout.VERTICAL);
                        row.setPadding(dp(6), dp(10), dp(6), dp(10));
                        nameView = new TextView(activity);
                        nameView.setTextSize(14.5f);
                        nameView.setTextColor(browser.primary);
                        nameView.setTypeface(browser.regular);
                        nameView.setSingleLine(true);
                        nameView.setEllipsize(TextUtils.TruncateAt.END);
                        sourceView = new TextView(activity);
                        sourceView.setTextSize(12f);
                        sourceView.setTextColor(browser.secondary);
                        sourceView.setSingleLine(true);
                        sourceView.setEllipsize(TextUtils.TruncateAt.END);
                        row.addView(nameView, new LinearLayout.LayoutParams(-1, -2));
                        row.addView(sourceView, new LinearLayout.LayoutParams(-1, -2));
                    }
                    AutoEqDatabase.Entry e = shownEntries.get(position);
                    nameView.setText(e.name);
                    if (e.source.isEmpty()) {
                        sourceView.setVisibility(View.GONE);
                    } else {
                        sourceView.setVisibility(View.VISIBLE);
                        sourceView.setText(e.source);
                    }
                    return row;
                }
            };
            list.setAdapter(adapter);
            container.addView(list, new LinearLayout.LayoutParams(-1, dp(320)));

            final Runnable updateList = () -> {
                List<AutoEqDatabase.Entry> matches =
                        AutoEqDatabase.filter(allEntries, search.getText().toString(), 80);
                shownEntries.clear();
                shownEntries.addAll(matches);
                adapter.notifyDataSetChanged();
                if (allEntries.isEmpty()) {
                    return;
                }
                status.setText(matches.isEmpty()
                        ? str(activity, "browse_autoeq_empty")
                        : str(activity, "browse_autoeq_count", allEntries.size()));
            };

            final java.util.function.Consumer<Boolean> loadIndex = force -> {
                status.setText(str(activity, "browse_autoeq_loading"));
                AutoEqDatabase.loadIndexAsync(activity, force, new AutoEqDatabase.IndexCallback() {
                    @Override
                    public void onLoaded(List<AutoEqDatabase.Entry> entries) {
                        allEntries.clear();
                        allEntries.addAll(entries);
                        updateList.run();
                    }

                    @Override
                    public void onError(String message) {
                        status.setText(str(activity, "browse_autoeq_error")
                                + (message != null && !message.isEmpty() ? " (" + message + ")" : ""));
                    }
                });
            };

            browser.setBody(container)
                    .addActionButton(str(activity, "browse_autoeq_refresh"), false, false, () -> loadIndex.accept(true))
                    .addSpacer()
                    .addActionButton(activity.getString(android.R.string.cancel), false, true, null);

            final boolean[] downloading = {false};
            list.setOnItemClickListener((parent, view, position, id) -> {
                if (downloading[0] || position < 0 || position >= shownEntries.size()) return;
                AutoEqDatabase.Entry entry = shownEntries.get(position);
                downloading[0] = true;
                status.setText(str(activity, "browse_autoeq_downloading", entry.name));
                AutoEqDatabase.loadProfileAsync(entry, new AutoEqDatabase.ProfileCallback() {
                    @Override
                    public void onLoaded(AutoEqDatabase.Entry e, EqualizerDsp.Profile profile) {
                        downloading[0] = false;
                        EqualizerController.saveNamedProfile(activity, e.name, profile);
                        EqualizerController.saveProfile(activity, targetRoute, profile, e.name);
                        EqualizerController.setEnabled(activity, true);
                        if (targetRoute == editingRoute) {
                            draft = profile;
                        }
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        Toast.makeText(activity, str(activity, "import_autoeq_file_ok", e.name), Toast.LENGTH_SHORT).show();
                        if (browser.isShowing()) browser.dismiss();
                        if (dialog.isShowing()) render();
                    }

                    @Override
                    public void onError(String message) {
                        downloading[0] = false;
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        status.setText(str(activity, "browse_autoeq_error")
                                + (message != null && !message.isEmpty() ? " (" + message + ")" : ""));
                    }
                });
            });

            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    updateList.run();
                }
            });

            browser.show();
            loadIndex.accept(false);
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
            SettingsDialog modal = new SettingsDialog(activity, str(activity, "import_autoeq"));

            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(16);
            container.setPadding(pad, dp(12), pad, dp(14));

            EditText input = new EditText(activity);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setMinLines(5);
            input.setGravity(Gravity.TOP | Gravity.START);
            input.setHint(str(activity, "import_autoeq_hint"));
            input.setTextColor(modal.primary);
            input.setHintTextColor(modal.secondary);
            input.setTextSize(13.5f);
            input.setBackground(modal.roundedField());
            input.setPadding(dp(12), dp(10), dp(12), dp(10));
            container.addView(input, new LinearLayout.LayoutParams(-1, -2));

            modal.setBody(container)
                    .addActionButton(str(activity, "import_autoeq_choose_file"), false, true, this::pickAutoEqFile)
                    .addSpacer()
                    .addActionButton(activity.getString(android.R.string.cancel), false, true, null)
                    .addActionButton(activity.getString(android.R.string.ok), true, true, () -> {
                        EqualizerDsp.Profile parsed = AutoEqParser.parse(input.getText().toString());
                        if (parsed == null) {
                            Toast.makeText(activity, str(activity, "import_autoeq_failed"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        draft = parsed;
                        EqualizerController.saveProfile(activity, editingRoute, draft, null);
                        EqualizerController.setEnabled(activity, true);
                        Toast.makeText(activity, str(activity, "import_autoeq_ok"), Toast.LENGTH_SHORT).show();
                        render();
                    })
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

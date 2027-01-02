package app.applepatches.extension.applemusic.menus;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;

import app.applepatches.extension.applemusic.appearance.ChoiceSettingsPage;
import app.applepatches.extension.applemusic.appearance.SettingsPage;
import app.applepatches.extension.applemusic.library.PatchSettings;

import java.util.ArrayList;
import java.util.List;

public final class StartupTabController {
    private static final String PREFS_NAME = "applepatches_startup_tab";
    private static final String KEY_TAB = "tab";

    private static final String[][] OPTIONS = {
            {"", "applepatches_startup_default"},
            {"HOME", "listen_now"},
            {"NEW", "new_tab_name"},
            {"RADIO", "radio"},
            {"LIBRARY", "setting_library"},
            {"SEARCH", "search"},
    };

    private static volatile String selectedTab = "";

    private StartupTabController() {}

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        SharedPreferences prefs = (app != null ? app : context)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        selectedTab = sanitize(prefs.getString(KEY_TAB, ""));
    }

    public static String selectedTab() {
        return selectedTab;
    }

    public static void setSelectedTab(Context context, String tab) {
        selectedTab = sanitize(tab);
        if (context == null) return;
        Context app = context.getApplicationContext();
        (app != null ? app : context)
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TAB, selectedTab)
                .apply();
    }

    public static String sanitize(String tab) {
        if (tab == null || tab.isEmpty()) return "";
        for (int i = 1; i < OPTIONS.length; i++) {
            if (OPTIONS[i][0].equalsIgnoreCase(tab)) {
                return OPTIONS[i][0];
            }
        }
        return "";
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Enum<?> resolveDefaultTab(Enum<?> fallback) {
        String chosen = selectedTab;
        if (fallback == null || chosen == null || chosen.isEmpty()) {
            return fallback;
        }
        try {
            Class<? extends Enum> enumType = fallback.getDeclaringClass();
            return Enum.valueOf(enumType, chosen);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    public static String resolveLastSeenIdentifier(String fallback) {
        String chosen = selectedTab;
        if (chosen == null || chosen.isEmpty()) {
            return fallback;
        }
        return chosen;
    }

    public static String title(Activity activity) {
        return str(activity, "applepatches_startup_title");
    }

    public static String currentLabel(Activity activity) {
        String current = selectedTab;
        for (String[] opt : OPTIONS) {
            if (opt[0].equals(current)) {
                return str(activity, opt[1]);
            }
        }
        return str(activity, "applepatches_startup_default");
    }

    public static void addSettingsRow(SettingsPage page, LinearLayout group, Runnable refresh) {
        Activity activity = page.activity;
        List<String> keys = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (String[] opt : OPTIONS) {
            keys.add(opt[0]);
            labels.add(str(activity, opt[1]));
        }
        int selected = Math.max(0, keys.indexOf(selectedTab));
        String title = title(activity);
        page.addActionRow(group, title, labels.get(selected), () -> {
            ChoiceSettingsPage picker = new ChoiceSettingsPage(
                    activity,
                    title,
                    PatchSettings.backLabel(activity),
                    labels,
                    selected,
                    str(activity, "applepatches_startup_hint"),
                    index -> setSelectedTab(activity, keys.get(index))
            );
            picker.dialog.setOnDismissListener(d -> {
                if (refresh != null) refresh.run();
            });
        });
    }

    private static String str(Activity activity, String name) {
        int id = activity.getResources().getIdentifier(name, "string", activity.getPackageName());
        if (id == 0) return name;
        try {
            return activity.getString(id);
        } catch (RuntimeException ignored) {
            return name;
        }
    }
}

package app.applepatches.extension.applemusic.diagnostics;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.Toast;

import app.applepatches.extension.applemusic.appearance.SettingsPage;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static app.applepatches.extension.applemusic.diagnostics.PatchDiagnostics.*;
import static app.applepatches.extension.applemusic.library.PatchSettings.backLabel;
import static app.applepatches.extension.applemusic.library.PatchSettings.label;

public final class DiagnosticsPage extends SettingsPage {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Apple Patches diagnostics");
        thread.setDaemon(true);
        return thread;
    });
    private final LinearLayout body = createScrollBody();

    static void runIfShowing(SettingsPage page, Runnable action) {
        Activity activity = page.activity;
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed() && page.dialog.isShowing()) action.run();
        });
    }

    public static void populateAbout(SettingsPage page, LinearLayout group, Runnable footer) {
        Activity activity = page.activity;
        if (store == null) install(activity.getApplication());
        IO.execute(() -> {
            String version = BuildInfo.load(activity).summary();
            String status = summary(activity);
            runIfShowing(page, () -> {
                group.removeAllViews();
                page.addActionRow(group, label(activity, "version_info"), version, () -> new VersionInfoPage(activity));
                page.addActionRow(group, label(activity, "diagnostics"), status, () -> {
                    DiagnosticsPage logs = new DiagnosticsPage(activity);
                    logs.dialog.setOnDismissListener(d -> populateAbout(page, group, footer));
                });
                footer.run();
            });
        });
    }

    private static String summary(Activity activity) {
        String state = label(activity, debugEnabled() ? "debug_on" : "debug_off");
        try {
            return label(activity, "crash_count") + " " + store.crashCount() + " • " + state;
        } catch (Exception ignored) {
            return state;
        }
    }

    private DiagnosticsPage(Activity activity) {
        super(activity, label(activity, "diagnostics"), backLabel(activity));
        refresh();
    }

    private void refresh() {
        IO.execute(() -> {
            String status = summary(activity);
            runIfShowing(this, () -> showControls(status));
        });
    }

    private void showControls(String status) {
        body.removeAllViews();
        LinearLayout capture = addListGroup(body);
        Switch crash = addSwitchRow(capture, label(activity, "crash_capture"), label(activity, "crash_hint"), crashEnabled(),
                value -> update(() -> { setCrashEnabled(value); return null; }));
        ((View) crash.getParent()).setPadding(0, dp(10), 0, dp(10));
        capture.addView(separator(), sepParams());
        Switch debug = addSwitchRow(capture, label(activity, "debug_logging"), label(activity, "debug_hint"), debugEnabled(),
                value -> update(() -> { setDebugEnabled(value); return null; }));
        ((View) debug.getParent()).setPadding(0, dp(10), 0, dp(10));

        body.addView(sectionHeader(status));
        LinearLayout logs = addListGroup(body);
        viewer(logs, "crash_logs", null, () -> store.crashes());
        viewer(logs, "debug_logs", null, () -> store.debugLogs());
        viewer(logs, "logcat", label(activity, "logcat_hint"), PatchDiagnostics::captureOwnLogcat);
        viewer(logs, "report", label(activity, "report_hint"),
                () -> store.report(BuildInfo.load(activity).report(label(activity, "applied_patches"))));
        LinearLayout clear = addListGroup(body);
        addActionRow(clear, label(activity, "clear_logs"), null, () ->
                new AlertDialog.Builder(activity).setMessage(label(activity, "clear_confirm"))
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(label(activity, "clear_logs"), (d, which) -> update(() -> {
                            store.clearAll(System.currentTimeMillis());
                            return null;
                        })).show());
    }

    private void viewer(LinearLayout group, String key, String summary, Callable<String> load) {
        addActionRow(group, label(activity, key), summary, () -> new LogViewerPage(activity, key, load));
    }

    private void update(Callable<Void> action) {
        IO.execute(() -> {
            try {
                action.call();
            } catch (Exception error) {
                runIfShowing(this, () -> Toast.makeText(activity,
                        label(activity, "diagnostic_error"), Toast.LENGTH_SHORT).show());
            }
            refresh();
        });
    }
}

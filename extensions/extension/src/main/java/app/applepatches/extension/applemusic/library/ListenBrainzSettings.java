package app.applepatches.extension.applemusic.library;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import app.applepatches.extension.applemusic.appearance.SettingsPage;
import app.applepatches.extension.applemusic.listenbrainz.ListenBrainzPayload;
import app.applepatches.extension.applemusic.listenbrainz.ListenBrainzScrobbler;

public final class ListenBrainzSettings {
    private static final String TOKEN_URL = "https://listenbrainz.org/settings/";

    private ListenBrainzSettings() {}

    public static String text(Context context, String key) {
        int id = context.getResources().getIdentifier(
                "applepatches_listenbrainz_" + key, "string", context.getPackageName());
        return id != 0 ? context.getString(id) : key;
    }

    public static void open(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        new Page(activity);
    }

    private static String maskedToken(String token) {
        if (token == null || token.isEmpty()) return "";
        if (token.length() <= 8) return "••••••••";
        return token.substring(0, 4) + "••••" + token.substring(token.length() - 4);
    }

    private static final class Page extends SettingsPage {
        private final SharedPreferences prefs;
        private final LinearLayout body = createScrollBody();

        Page(Activity activity) {
            super(activity, "ListenBrainz", PatchSettings.backLabel(activity));
            prefs = ListenBrainzScrobbler.preferences(activity);
            refresh();
        }

        private void refresh() {
            body.removeAllViews();

            LinearLayout playback = addListGroup(body);
            addSwitchRow(playback,
                    ListenBrainzSettings.text(activity, "enable"),
                    ListenBrainzSettings.text(activity, "enable_summary"),
                    ListenBrainzScrobbler.isEnabled(prefs),
                    checked -> {
                        prefs.edit().putBoolean("enabled", checked).apply();
                        ListenBrainzScrobbler.refreshSettings(activity);
                    }).setMinHeight(dp(52));
            separateRows(playback);
            addSwitchRow(playback,
                    ListenBrainzSettings.text(activity, "now_playing"),
                    null,
                    ListenBrainzScrobbler.sendNowPlaying(prefs),
                    checked -> {
                        prefs.edit().putBoolean("now_playing", checked).apply();
                        ListenBrainzScrobbler.refreshSettings(activity);
                    }).setMinHeight(dp(52));

            body.addView(sectionHeader(ListenBrainzSettings.text(activity, "account")));
            LinearLayout account = addListGroup(body);
            String tok = ListenBrainzScrobbler.token(prefs);
            addActionRow(account,
                    ListenBrainzSettings.text(activity, "token_title"),
                    tok.isEmpty() ? ListenBrainzSettings.text(activity, "token_missing") : maskedToken(tok),
                    () -> editToken(activity));
            separateRows(account);
            addActionRow(account,
                    ListenBrainzSettings.text(activity, "test_connection"),
                    null,
                    () -> testToken(activity));
            separateRows(account);
            addActionRow(account,
                    ListenBrainzSettings.text(activity, "get_token"),
                    "listenbrainz.org/settings",
                    () -> {
                        try {
                            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(TOKEN_URL)));
                        } catch (Throwable ignored) {
                            Toast.makeText(activity, TOKEN_URL, Toast.LENGTH_SHORT).show();
                        }
                    });
            separateRows(account);
            String server = ListenBrainzScrobbler.baseUrl(prefs);
            addActionRow(account,
                    ListenBrainzSettings.text(activity, "server_url"),
                    server,
                    () -> editServerUrl(activity));

            body.addView(sectionHeader(ListenBrainzSettings.text(activity, "status")));
            LinearLayout status = addListGroup(body);
            int total = ListenBrainzScrobbler.scrobbleCount(prefs);
            int pending = ListenBrainzScrobbler.pendingCount(prefs);
            String last = ListenBrainzScrobbler.lastStatus(prefs);
            String summary = ListenBrainzSettings.text(activity, "scrobble_count") + ": " + total
                    + (pending > 0 ? " • " + ListenBrainzSettings.text(activity, "queued") + ": " + pending : "");
            addActionRow(status,
                    last.isEmpty() ? ListenBrainzSettings.text(activity, "idle") : last,
                    summary,
                    this::refresh);
        }

        private void editToken(Activity activity) {
            EditText input = new EditText(activity);
            input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setHint(ListenBrainzSettings.text(activity, "token_hint"));
            input.setText(ListenBrainzScrobbler.token(prefs));
            showInputDialog(activity, ListenBrainzSettings.text(activity, "token_title"), input, value -> {
                prefs.edit().putString("user_token", value.trim()).apply();
                ListenBrainzScrobbler.refreshSettings(activity);
                refresh();
            });
        }

        private void editServerUrl(Activity activity) {
            EditText input = new EditText(activity);
            input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            input.setHint(ListenBrainzPayload.DEFAULT_BASE_URL);
            input.setText(ListenBrainzScrobbler.baseUrl(prefs));
            showInputDialog(activity, ListenBrainzSettings.text(activity, "server_url"), input, value -> {
                String normalized = ListenBrainzPayload.normalizeBaseUrl(value);
                prefs.edit().putString("base_url", normalized).apply();
                ListenBrainzScrobbler.refreshSettings(activity);
                refresh();
            });
        }

        private void testToken(Activity activity) {
            String tok = ListenBrainzScrobbler.token(prefs);
            if (tok.isEmpty()) {
                Toast.makeText(activity, ListenBrainzSettings.text(activity, "token_missing"), Toast.LENGTH_SHORT).show();
                return;
            }
            Toast.makeText(activity, ListenBrainzSettings.text(activity, "testing"), Toast.LENGTH_SHORT).show();
            ListenBrainzScrobbler.validateToken(ListenBrainzScrobbler.baseUrl(prefs), tok, result ->
                    activity.runOnUiThread(() -> {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        if (result.startsWith("OK:")) {
                            String user = result.substring(3);
                            String msg = ListenBrainzSettings.text(activity, "connected") + (user.isEmpty() ? "" : ": " + user);
                            prefs.edit().putString("last_status", msg).apply();
                            Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
                        } else {
                            String err = result.startsWith("ERROR:") ? result.substring(6) : result;
                            String msg = ListenBrainzSettings.text(activity, "connection_failed") + ": " + err;
                            prefs.edit().putString("last_status", msg).apply();
                            Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
                        }
                        if (dialog.isShowing()) refresh();
                    }));
        }

        private void showInputDialog(Activity activity, String title, EditText input, java.util.function.Consumer<String> onSave) {
            LinearLayout container = new LinearLayout(activity);
            container.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(20);
            container.setPadding(pad, dp(8), pad, dp(8));
            container.addView(input, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            Dialog d = new android.app.AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setView(container)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok, (dlg, which) -> onSave.accept(input.getText().toString()))
                    .create();
            d.show();
        }
    }
}

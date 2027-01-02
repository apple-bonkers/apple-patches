package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Log;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Headless fragment launching Android's document picker to import an AutoEq {@code .txt} file
 * ({@code ParametricEQ} or {@code GraphicEQ} format). Mirrors {@code FontPickerFragment}.
 */
@SuppressWarnings("deprecation")
public final class AutoEqPickerFragment extends Fragment {
    private static final String TAG = "ApplepatchesAutoEqPicker";
    private static final String LOG_TAG = "AppleMusicEq";
    private static final int REQ_PICK_FILE = 0x5647;
    private static final int MAX_FILE_BYTES = 256 * 1024;

    interface Callback {
        void onProfileImported(int route, EqualizerDsp.Profile profile, String fileName);
    }

    private int pendingRoute;
    private Callback pendingCallback;

    static void pick(Activity activity, int route, Callback callback) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        FragmentManager fm = activity.getFragmentManager();
        AutoEqPickerFragment frag =
                (AutoEqPickerFragment) fm.findFragmentByTag(TAG);
        if (frag == null) {
            frag = new AutoEqPickerFragment();
            if (!attachFragment(fm, frag)) return;
        }
        frag.pendingRoute = route;
        frag.pendingCallback = callback;

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain", "text/*", "application/octet-stream"});
        try {
            frag.startActivityForResult(intent, REQ_PICK_FILE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, str(activity, "import_autoeq_picker_unavailable"), Toast.LENGTH_SHORT).show();
        }
    }

    private static boolean attachFragment(FragmentManager fm, Fragment frag) {
        try {
            fm.beginTransaction().add(frag, TAG).commit();
        } catch (IllegalStateException e) {
            try {
                fm.beginTransaction().add(frag, TAG).commitAllowingStateLoss();
            } catch (IllegalStateException ignored) {
                return false;
            }
        }
        try {
            fm.executePendingTransactions();
        } catch (IllegalStateException ignored) {
            return frag.isAdded();
        }
        return true;
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_FILE) return;
        Activity act = getActivity();
        int route = pendingRoute;
        Callback cb = pendingCallback;
        pendingCallback = null;

        if (act == null || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        importUri(act, route, data.getData(), cb);
    }

    private void importUri(Activity act, int route, Uri uri, Callback cb) {
        try {
            String text = readText(act, uri);
            EqualizerDsp.Profile parsed = AutoEqParser.parse(text);
            if (parsed == null) {
                Toast.makeText(act, str(act, "import_autoeq_failed"), Toast.LENGTH_LONG).show();
                return;
            }
            String fileName = queryFileName(act, uri);
            String profileName = stripExtension(fileName);
            EqualizerController.saveNamedProfile(act, profileName, parsed);
            EqualizerController.saveProfile(act, route, parsed, profileName);
            EqualizerController.setEnabled(act, true);
            Toast.makeText(act, str(act, "import_autoeq_file_ok", fileName), Toast.LENGTH_SHORT).show();
            if (cb != null) cb.onProfileImported(route, parsed, profileName);
        } catch (IOException | RuntimeException e) {
            Log.w(LOG_TAG, "Failed importing AutoEq file", e);
            Toast.makeText(act, str(act, "import_autoeq_file_error"), Toast.LENGTH_LONG).show();
        }
    }

    private static String readText(Activity act, Uri uri) throws IOException {
        try (InputStream in = act.getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("Null InputStream for URI");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_FILE_BYTES) {
                    throw new IOException("AutoEq file exceeds 256 KB limit");
                }
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String queryFileName(Activity act, Uri uri) {
        try (Cursor c = act.getContentResolver().query(
                uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.trim().isEmpty()) return name.trim();
            }
        } catch (RuntimeException ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null && !last.trim().isEmpty() ? last.trim() : "AutoEq.txt";
    }

    private static String stripExtension(String name) {
        if (name == null) return "AutoEq";
        String trimmed = name.trim();
        int dot = trimmed.lastIndexOf('.');
        if (dot > 0 && dot >= trimmed.length() - 5) {
            trimmed = trimmed.substring(0, dot).trim();
        }
        return trimmed.isEmpty() ? "AutoEq" : trimmed;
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
}

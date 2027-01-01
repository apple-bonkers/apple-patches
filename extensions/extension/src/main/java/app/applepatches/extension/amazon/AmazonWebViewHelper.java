package app.applepatches.extension.amazon;

import android.os.Build;
import android.webkit.WebSettings;
import android.webkit.WebView;

public final class AmazonWebViewHelper {
    private AmazonWebViewHelper() {}

    public static void enableWebViewDarkMode(WebView view) {
        if (view == null) return;
        try {
            WebSettings settings = view.getSettings();
            if (settings == null) return;
            if (Build.VERSION.SDK_INT >= 33) {
                settings.setAlgorithmicDarkeningAllowed(true);
            }
        } catch (Throwable ignored) {
        }
    }
}

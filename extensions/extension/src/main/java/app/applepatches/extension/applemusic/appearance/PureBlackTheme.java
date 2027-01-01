package app.applepatches.extension.applemusic.appearance;

import android.app.Activity;
import android.app.Application;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Window;

/**
 * Runtime companion for {@code PureBlackThemePatch}. Applies a pure {@code #000000} window
 * background (and black navigation/status bars when in night mode) without overriding
 * Material You accents, Liquid Glass bars, or Now Playing artwork-tinted backdrops.
 */
public final class PureBlackTheme {
    private static volatile boolean initialized = false;

    private PureBlackTheme() {}

    public static void initialize(Application application) {
        if (application == null || initialized) return;
        initialized = true;
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                applyIfDark(activity);
            }

            @Override
            public void onActivityStarted(Activity activity) {
                applyIfDark(activity);
            }

            @Override
            public void onActivityResumed(Activity activity) {}

            @Override
            public void onActivityPaused(Activity activity) {}

            @Override
            public void onActivityStopped(Activity activity) {}

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}

            @Override
            public void onActivityDestroyed(Activity activity) {}
        });
    }

    public static boolean isDarkMode(Activity activity) {
        if (activity == null) return false;
        int mask = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    public static void applyIfDark(Activity activity) {
        if (!isDarkMode(activity)) return;
        try {
            Window window = activity.getWindow();
            if (window == null) return;
            window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            window.setNavigationBarColor(Color.BLACK);
            window.setStatusBarColor(Color.BLACK);
        } catch (Throwable ignored) {
        }
    }
}

package app.applepatches.extension.applemusic.playback;

import app.applepatches.extension.applemusic.menus.StartupTabController;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PlaybackAndStartupHelpersTest {

    @Test
    public void sleepTimerFormatsAndCurvesFadeProperly() {
        assertEquals("0:00", SleepTimerController.formatRemaining(0L));
        assertEquals("14:32", SleepTimerController.formatRemaining(872_000L));
        assertEquals("1:05:00", SleepTimerController.formatRemaining(3_900_000L));
        assertEquals(1f, SleepTimerController.fadeGain(15_000L, 15_000L), 0.0001f);
        assertEquals(0.25f, SleepTimerController.fadeGain(7_500L, 15_000L), 0.0001f);
        assertEquals(0f, SleepTimerController.fadeGain(0L, 15_000L), 0.0001f);
        assertEquals(1, SleepTimerController.clampMinutes(0));
        assertEquals(180, SleepTimerController.clampMinutes(500));
    }

    @Test
    public void volumeFadeCurvesAndClampsProperly() {
        assertEquals(VolumeFadeController.MIN_DURATION_MS, VolumeFadeController.clampDuration(10));
        assertEquals(VolumeFadeController.MAX_DURATION_MS, VolumeFadeController.clampDuration(9999));
        assertEquals(0f, VolumeFadeController.easeIn(0f), 0.0001f);
        assertEquals(1f, VolumeFadeController.easeIn(1f), 0.0001f);
        assertEquals(0f, VolumeFadeController.easeOut(0f), 0.0001f);
        assertEquals(1f, VolumeFadeController.easeOut(1f), 0.0001f);
        assertTrue(VolumeFadeController.easeOut(0.5f) > 0.5f);
        assertTrue(VolumeFadeController.easeIn(0.5f) < 0.5f);
    }

    @Test
    public void startupTabSanitizesKnownTabsOnly() {
        assertEquals("", StartupTabController.sanitize(null));
        assertEquals("", StartupTabController.sanitize(""));
        assertEquals("", StartupTabController.sanitize("UNKNOWN"));
        assertEquals("LIBRARY", StartupTabController.sanitize("library"));
        assertEquals("SEARCH", StartupTabController.sanitize("SEARCH"));
        assertEquals("HOME", StartupTabController.sanitize("Home"));
    }
}

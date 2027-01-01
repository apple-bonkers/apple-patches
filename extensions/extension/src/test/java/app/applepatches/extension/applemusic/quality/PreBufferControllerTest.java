package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PreBufferControllerTest {
    @Test
    public void presetDurationsSatisfyExoPlayerInvariants() {
        int[] profiles = {
                PreBufferController.PROFILE_BALANCED,
                PreBufferController.PROFILE_HIGH,
                PreBufferController.PROFILE_LOSSLESS_MAX
        };
        for (int id : profiles) {
            PreBufferController.Config c = PreBufferController.configForProfile(id);
            assertTrue("playback <= min for " + id, c.playbackBufferMs <= c.minBufferMs);
            assertTrue("rebuffer <= min for " + id, c.rebufferMs <= c.minBufferMs);
            assertTrue("min <= max for " + id, c.minBufferMs <= c.maxBufferMs);
            assertTrue("positive durations for " + id, c.playbackBufferMs > 0 && c.rebufferMs > 0);
        }
        PreBufferController.Config normal = PreBufferController.configForProfile(PreBufferController.PROFILE_NORMAL);
        assertEquals(0, normal.minBufferMs);
        assertEquals(0, normal.maxBufferMs);
    }
}

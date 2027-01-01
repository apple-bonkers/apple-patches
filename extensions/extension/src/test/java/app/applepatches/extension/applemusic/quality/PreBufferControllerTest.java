package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class PreBufferControllerTest {
    private static final class FakeAppleLoadControl {
        long minBufferAudioUs = 120_000_000L;
        long minBufferVideoUs = 50_000_000L;
        long maxBufferUs = 120_000_000L;
        long bufferForPlaybackUs = 2_500_000L;
        long bufferForPlaybackAfterRebufferUs = 5_000_000L;
    }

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

    @Test
    public void applyRespectsAppleMusicMinBufferAudioUsInvariant() {
        FakeAppleLoadControl lc = new FakeAppleLoadControl();
        PreBufferController.applyConfigToLoadControl(
                lc, PreBufferController.configForProfile(PreBufferController.PROFILE_BALANCED));
        assertTrue("maxBufferUs >= minBufferAudioUs", lc.maxBufferUs >= lc.minBufferAudioUs);
        assertTrue("maxBufferUs >= minBufferVideoUs", lc.maxBufferUs >= lc.minBufferVideoUs);
        assertTrue("playback <= minAudio", lc.bufferForPlaybackUs <= lc.minBufferAudioUs);
        assertTrue("rebuffer <= minAudio", lc.bufferForPlaybackAfterRebufferUs <= lc.minBufferAudioUs);
        assertEquals(120_000_000L, lc.minBufferAudioUs);
        assertEquals(120_000_000L, lc.maxBufferUs);

        PreBufferController.applyConfigToLoadControl(
                lc, PreBufferController.configForProfile(PreBufferController.PROFILE_LOSSLESS_MAX));
        assertEquals(240_000_000L, lc.maxBufferUs);
    }
}

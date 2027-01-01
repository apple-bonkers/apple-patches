package app.applepatches.extension.applemusic.quality;

import app.applepatches.extension.applemusic.automix.AutoMixAudioProcessor;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AudioPipelineHooksTest {
    @Test
    public void recognizesAllAppendedProcessorsAnywhereInArray() {
        assertFalse(AudioPipelineHooks.hasAppendedProcessor(null));
        assertFalse(AudioPipelineHooks.hasAppendedProcessor(new Object[0]));
        assertFalse(AudioPipelineHooks.hasAppendedProcessor(new Object[]{new Object()}));

        assertTrue(AudioPipelineHooks.hasAppendedProcessor(new Object[]{new SpatialAudioProcessor()}));
        assertTrue(AudioPipelineHooks.hasAppendedProcessor(new Object[]{new EightDAudioProcessor()}));
        assertTrue(AudioPipelineHooks.hasAppendedProcessor(new Object[]{new AutoMixAudioProcessor()}));
        // Even when followed by another processor, the array must still trigger float-chain extension.
        assertTrue(AudioPipelineHooks.hasAppendedProcessor(new Object[]{new EightDAudioProcessor(), new Object()}));
    }
}

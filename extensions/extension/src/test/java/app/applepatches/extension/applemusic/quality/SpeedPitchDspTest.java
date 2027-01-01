package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SpeedPitchDspTest {
    private static final int SR = 48000;

    @Test
    public void presetsProduceExpectedSpeedPitchAndReverb() {
        SpeedPitchDsp.Params nc = SpeedPitchDsp.Params.forPreset(true, SpeedPitchDsp.PRESET_NIGHTCORE);
        assertEquals(1.25f, nc.speed, 0.001f);
        assertEquals(1.25f, nc.pitchRatio(), 0.01f);
        assertEquals(0, nc.reverbPercent);

        SpeedPitchDsp.Params sr = SpeedPitchDsp.Params.forPreset(true, SpeedPitchDsp.PRESET_SLOWED_REVERB);
        assertEquals(0.85f, sr.speed, 0.001f);
        assertEquals(0.85f, sr.pitchRatio(), 0.01f);
        assertEquals(45, sr.reverbPercent);
        assertTrue(sr.hasSpeedOrPitchChange());
        assertTrue(sr.hasReverb());
    }

    @Test
    public void reverbProducesBoundedNonZeroTailOnSilence() {
        int frames = 4096;
        ByteBuffer in = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        in.putFloat(0.8f);
        in.putFloat(0.8f);
        for (int i = 2; i < frames * 2; i++) in.putFloat(0f);
        in.flip();

        ByteBuffer out = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        SpeedPitchDsp dsp = new SpeedPitchDsp();
        SpeedPitchDsp.Params params = SpeedPitchDsp.Params.forPreset(true, SpeedPitchDsp.PRESET_SLOWED_REVERB);
        assertTrue(dsp.process(in, out, SR, 2, SpeedPitchDsp.ENCODING_PCM_FLOAT, params));
        out.flip();

        double tailEnergy = 0.0;
        for (int i = 1500 * 8; i + 3 < out.limit(); i += 4) {
            float v = out.getFloat(i);
            assertTrue(Float.isFinite(v) && Math.abs(v) <= 1.0f);
            tailEnergy += v * v;
        }
        assertTrue("Expected audible Schroeder reverb tail", tailEnergy > 1e-4);
    }
}

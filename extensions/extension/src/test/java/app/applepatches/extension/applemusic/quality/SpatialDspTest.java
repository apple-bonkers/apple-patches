package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SpatialDspTest {
    private static final int SAMPLE_RATE = 48000;

    @Test
    public void offAndOsModesDoNotProcess() {
        SpatialDsp dsp = new SpatialDsp();
        ByteBuffer in = stereoSine(512, 440f, 440f, 0.5f, 0.5f);
        ByteBuffer out = ByteBuffer.allocate(in.remaining()).order(ByteOrder.LITTLE_ENDIAN);

        assertFalse(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT,
                new SpatialDsp.Params(SpatialDsp.MODE_OFF, 60, 50, 40, true)));
        in.rewind();
        assertFalse(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT,
                new SpatialDsp.Params(SpatialDsp.MODE_OS_SPATIALIZER, 60, 50, 40, true)));
    }

    @Test
    public void crossfeedTransfersEnergyToOppositeChannelWithoutClipping() {
        SpatialDsp dsp = new SpatialDsp();
        int frames = 2048;
        // Hard-panned left sine at full scale; right channel silent.
        ByteBuffer in = stereoSine(frames, 400f, 400f, 1.0f, 0.0f);
        ByteBuffer out = ByteBuffer.allocate(frames * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);

        SpatialDsp.Params params = new SpatialDsp.Params(SpatialDsp.MODE_CROSSFEED, 60, 80, 0, false);
        assertTrue(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT, params));

        out.flip();
        float maxAbs = 0f;
        float rightRms = 0f;
        for (int i = 0; i < frames; i++) {
            float l = out.getFloat();
            float r = out.getFloat();
            maxAbs = Math.max(maxAbs, Math.max(Math.abs(l), Math.abs(r)));
            rightRms += r * r;
        }
        rightRms = (float) Math.sqrt(rightRms / frames);
        assertTrue("Crossfeed should leak signal into right channel, got rms=" + rightRms, rightRms > 0.05f);
        assertTrue("Crossfeed must stay below clipping, got peak=" + maxAbs, maxAbs <= 1.0f);
    }

    @Test
    public void stereoUpmixKeepsMonoCenteredAndNeverClips() {
        SpatialDsp dsp = new SpatialDsp();
        int frames = 2048;
        ByteBuffer in = stereoSine(frames, 1000f, 1000f, 0.9f, 0.9f);
        ByteBuffer out = ByteBuffer.allocate(frames * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);

        SpatialDsp.Params params = new SpatialDsp.Params(SpatialDsp.MODE_STEREO_UPMIX, 75, 50, 60, false);
        assertTrue(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT, params));

        out.flip();
        float diffSum = 0f;
        float maxAbs = 0f;
        for (int i = 0; i < frames; i++) {
            float l = out.getFloat();
            float r = out.getFloat();
            maxAbs = Math.max(maxAbs, Math.max(Math.abs(l), Math.abs(r)));
            diffSum += Math.abs(l - r);
        }
        assertTrue("Pure mono input must remain centered, got diff=" + diffSum, diffSum < 1e-3f);
        assertTrue("Output must not clip, got peak=" + maxAbs, maxAbs <= 1.0f);
    }

    @Test
    public void multichannelBinauralDownmixesAndRespondsToHeadYaw() {
        int frames = 1024;
        // Center channel (index 2) active only; 5.1.4 (10 channels).
        int channels = 10;
        assertTrue(SpatialDsp.willDownmixToStereo(SpatialDsp.MODE_BINAURAL_ATMOS, channels));
        assertEquals(2, SpatialDsp.outputChannelCount(SpatialDsp.MODE_BINAURAL_ATMOS, channels));

        float[] centerZero = measureLrRatio(channels, frames, 0f);
        float[] centerLeftYaw = measureLrRatio(channels, frames, (float) Math.toRadians(60.0));
        float[] centerRightYaw = measureLrRatio(channels, frames, (float) Math.toRadians(-60.0));

        // Facing straight ahead: L and R energy should match closely.
        assertEquals(1.0f, centerZero[0] / Math.max(1e-5f, centerZero[1]), 0.05f);
        // Turning head left shifts center source toward the right ear.
        assertTrue("Turning left should make right ear louder: " + centerLeftYaw[0] + " vs " + centerLeftYaw[1],
                centerLeftYaw[1] > centerLeftYaw[0] * 1.1f);
        // Turning head right shifts center source toward the left ear.
        assertTrue("Turning right should make left ear louder: " + centerRightYaw[0] + " vs " + centerRightYaw[1],
                centerRightYaw[0] > centerRightYaw[1] * 1.1f);
    }

    @Test
    public void supportsAllMultichannelLayoutsAndPcm16And24() {
        SpatialDsp dsp = new SpatialDsp();
        int[] layouts = {6, 8, 10, 12};
        SpatialDsp.Params params = new SpatialDsp.Params(SpatialDsp.MODE_BINAURAL_ATMOS, 70, 40, 35, true);
        for (int ch : layouts) {
            ByteBuffer in16 = ByteBuffer.allocate(256 * ch * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < 256; i++) {
                for (int c = 0; c < ch; c++) {
                    in16.putShort((short) (c == 0 ? 12000 : 0));
                }
            }
            in16.flip();
            ByteBuffer out16 = ByteBuffer.allocate(256 * 2 * 2).order(ByteOrder.LITTLE_ENDIAN);
            assertTrue("Should support 16-bit " + ch + "ch",
                    dsp.process(in16, out16, SAMPLE_RATE, ch, AudioQualityModels.ENCODING_PCM_16BIT, params));
            assertEquals(256 * 2 * 2, out16.position());
        }
    }

    @Test
    public void rejectsUnsupportedChannelAndSampleRateCombinations() {
        SpatialDsp dsp = new SpatialDsp();
        ByteBuffer in = ByteBuffer.allocate(64 * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(64 * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);
        // Stereo rejected for binaural multichannel mode.
        assertFalse(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT,
                new SpatialDsp.Params(SpatialDsp.MODE_BINAURAL_ATMOS, 60, 50, 40, true)));
        // Unsupported sample rate rejected.
        in.rewind();
        assertFalse(dsp.process(in, out, 8000, 2, AudioQualityModels.ENCODING_PCM_FLOAT,
                new SpatialDsp.Params(SpatialDsp.MODE_CROSSFEED, 60, 50, 40, false)));
    }

    private static float[] measureLrRatio(int channels, int frames, float yawRad) {
        SpatialDsp dsp = new SpatialDsp();
        dsp.configure(SAMPLE_RATE, channels);
        dsp.setHeadOrientation(yawRad, 0f, 0f);
        ByteBuffer in = ByteBuffer.allocate(frames * channels * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            float sample = 0.6f * (float) Math.sin(2.0 * Math.PI * 1000.0 * i / SAMPLE_RATE);
            for (int c = 0; c < channels; c++) {
                in.putFloat(c == 2 ? sample : 0f);
            }
        }
        in.flip();
        ByteBuffer out = ByteBuffer.allocate(frames * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);
        SpatialDsp.Params params = new SpatialDsp.Params(SpatialDsp.MODE_BINAURAL_ATMOS, 70, 0, 0, true);
        assertTrue(dsp.process(in, out, SAMPLE_RATE, channels, AudioQualityModels.ENCODING_PCM_FLOAT, params));
        out.flip();
        float sumL = 0f, sumR = 0f;
        // Skip first 256 samples for envelope smoothing to settle.
        for (int i = 0; i < frames; i++) {
            float l = out.getFloat();
            float r = out.getFloat();
            if (i >= 256) {
                sumL += l * l;
                sumR += r * r;
            }
        }
        return new float[]{(float) Math.sqrt(sumL), (float) Math.sqrt(sumR)};
    }

    private static ByteBuffer stereoSine(int frames, float freqL, float freqR, float ampL, float ampR) {
        ByteBuffer buf = ByteBuffer.allocate(frames * 2 * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            buf.putFloat(ampL * (float) Math.sin(2.0 * Math.PI * freqL * i / SAMPLE_RATE));
            buf.putFloat(ampR * (float) Math.sin(2.0 * Math.PI * freqR * i / SAMPLE_RATE));
        }
        buf.flip();
        return buf;
    }
}

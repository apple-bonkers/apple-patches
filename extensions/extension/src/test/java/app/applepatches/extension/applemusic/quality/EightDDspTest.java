package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EightDDspTest {
    private static final int SAMPLE_RATE = 48000;

    @Test
    public void defaultsAndPresetsAreConsistent() {
        EightDDsp.Params def = EightDDsp.Params.defaults();
        assertFalse(def.enabled);
        assertEquals(EightDDsp.PRESET_CLASSIC_ORBIT, def.preset);
        assertEquals(10, def.speedSeconds);
        assertEquals(85, def.widthPercent);
        assertEquals(30, def.reverbPercent);
        assertEquals(EightDDsp.DIRECTION_CLOCKWISE, def.direction);

        EightDDsp.Params hall = EightDDsp.Params.forPreset(true, EightDDsp.PRESET_WIDE_HALL);
        assertTrue(hall.enabled);
        assertEquals(EightDDsp.PRESET_WIDE_HALL, hall.preset);
        assertEquals(EightDDsp.DIRECTION_FIGURE_EIGHT, hall.direction);

        EightDDsp.Params sway = EightDDsp.Params.forPreset(true, EightDDsp.PRESET_GENTLE_SWAY);
        assertEquals(EightDDsp.PRESET_GENTLE_SWAY, sway.preset);
        assertEquals(EightDDsp.DIRECTION_COUNTER_CLOCKWISE, sway.direction);

        EightDDsp.Params custom = def.withEnabled(true).withSpeedSeconds(7);
        assertEquals(EightDDsp.PRESET_CUSTOM, custom.preset);
        assertEquals(7, custom.speedSeconds);

        // Restoring the exact Classic Orbit values re-detects the preset.
        assertEquals(EightDDsp.PRESET_CLASSIC_ORBIT, custom.withSpeedSeconds(10).preset);

        // Clamping checks.
        assertEquals(EightDDsp.MIN_SPEED_SECONDS, custom.withSpeedSeconds(1).speedSeconds);
        assertEquals(EightDDsp.MAX_SPEED_SECONDS, custom.withSpeedSeconds(99).speedSeconds);
        assertEquals(0, custom.withWidthPercent(-10).widthPercent);
        assertEquals(100, custom.withReverbPercent(150).reverbPercent);
    }

    @Test
    public void rejectsUnsupportedFormatsAndDisabledState() {
        EightDDsp dsp = new EightDDsp();
        ByteBuffer in = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        EightDDsp.Params off = EightDDsp.Params.defaults();
        EightDDsp.Params on = off.withEnabled(true);

        assertFalse(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_16BIT, off));
        assertFalse(dsp.process(in, out, SAMPLE_RATE, 1, AudioQualityModels.ENCODING_PCM_16BIT, on));
        assertFalse(dsp.process(in, out, SAMPLE_RATE, 6, AudioQualityModels.ENCODING_PCM_16BIT, on));
        assertFalse(dsp.process(in, out, 16000, 2, AudioQualityModels.ENCODING_PCM_16BIT, on));
        assertFalse(dsp.process(in, out, SAMPLE_RATE, 2, 99999, on));
    }

    @Test
    public void processesAllSupportedEncodingsWithoutClipping() {
        int[] encodings = {
                AudioQualityModels.ENCODING_PCM_16BIT,
                AudioQualityModels.ENCODING_PCM_24BIT_PACKED,
                AudioQualityModels.EXO_ENCODING_PCM_24BIT,
                AudioQualityModels.ENCODING_PCM_FLOAT
        };
        EightDDsp.Params params = EightDDsp.Params.forPreset(true, EightDDsp.PRESET_CLASSIC_ORBIT);
        int frames = 1024;

        for (int encoding : encodings) {
            EightDDsp dsp = new EightDDsp();
            int bps = EightDDsp.bytesPerSample(encoding);
            int bytes = frames * 2 * bps;
            ByteBuffer in = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer out = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
            for (int f = 0; f < frames; f++) {
                float s = (float) (0.7 * Math.sin(2.0 * Math.PI * 440.0 * f / SAMPLE_RATE));
                putSample(in, encoding, s);
                putSample(in, encoding, s);
            }
            in.flip();
            assertTrue(dsp.process(in, out, SAMPLE_RATE, 2, encoding, params));
            assertEquals(bytes, out.position());
            assertEquals(0, in.remaining());
            out.flip();
            float maxAbs = 0f;
            for (int i = 0; i < frames * 2; i++) {
                float v = readSample(out, encoding);
                assertTrue("Output must be finite for encoding " + encoding, Float.isFinite(v));
                assertTrue("Output must stay in [-1, 1] for encoding " + encoding, Math.abs(v) <= 1.0001f);
                maxAbs = Math.max(maxAbs, Math.abs(v));
            }
            assertTrue("Expected audible output for encoding " + encoding, maxAbs > 0.05f);
        }
    }

    @Test
    public void clockwiseAndCounterClockwisePanOppositeSidesAtQuarterOrbit() {
        double quarter = Math.PI / 2.0;
        EightDDsp cw = new EightDDsp(quarter);
        EightDDsp ccw = new EightDDsp(quarter);
        EightDDsp fig8 = new EightDDsp(quarter);

        float[] lrCw = processRms(cw, EightDDsp.Params.forPreset(true, EightDDsp.PRESET_CLASSIC_ORBIT)
                .withDirection(EightDDsp.DIRECTION_CLOCKWISE).withReverbPercent(0).withWidthPercent(100));
        float[] lrCcw = processRms(ccw, EightDDsp.Params.forPreset(true, EightDDsp.PRESET_CLASSIC_ORBIT)
                .withDirection(EightDDsp.DIRECTION_COUNTER_CLOCKWISE).withReverbPercent(0).withWidthPercent(100));
        float[] lrFig8 = processRms(fig8, EightDDsp.Params.forPreset(true, EightDDsp.PRESET_WIDE_HALL)
                .withReverbPercent(0));

        assertTrue("CW at PI/2 should favor right ear", lrCw[1] > lrCw[0] * 1.5f);
        assertTrue("CCW at PI/2 should favor left ear", lrCcw[0] > lrCcw[1] * 1.5f);
        assertTrue("Figure-8 should modulate stereo balance", Math.abs(lrFig8[0] - lrFig8[1]) > 0.05f);
    }

    @Test
    public void reverbDecaysAndFlushPreservesContinuousPhase() {
        EightDDsp dsp = new EightDDsp(0.0);
        EightDDsp.Params params = EightDDsp.Params.forPreset(true, EightDDsp.PRESET_WIDE_HALL);
        int frames = 4096;
        int bytes = frames * 2 * 4;

        // Impulse followed by silence.
        ByteBuffer in = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
        in.putFloat(0.9f);
        in.putFloat(0.9f);
        for (int i = 2; i < frames * 2; i++) in.putFloat(0f);
        in.flip();
        assertTrue(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT, params));
        out.flip();
        float tailEnergy = 0f;
        out.position(2000 * 8);
        while (out.hasRemaining()) {
            float v = out.getFloat();
            tailEnergy += v * v;
        }
        assertTrue("Expected audible reverb tail", tailEnergy > 1e-4f);

        double phaseBeforeFlush = dsp.getPhase();
        assertTrue("Phase should advance during processing", phaseBeforeFlush > 0.0);
        dsp.flush();
        assertEquals("flush() must preserve continuous orbit phase", phaseBeforeFlush, dsp.getPhase(), 1e-9);

        // After flush, pure silence must output silence.
        in.clear();
        out.clear();
        for (int i = 0; i < frames * 2; i++) in.putFloat(0f);
        in.flip();
        assertTrue(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT, params));
        out.flip();
        float residual = 0f;
        while (out.hasRemaining()) residual += Math.abs(out.getFloat());
        assertEquals("Expected cleared reverb tail after flush", 0f, residual, 1e-6f);
    }

    private static float[] processRms(EightDDsp dsp, EightDDsp.Params params) {
        int frames = 2048;
        int bytes = frames * 2 * 4;
        ByteBuffer in = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int f = 0; f < frames; f++) {
            float s = (float) (0.5 * Math.sin(2.0 * Math.PI * 300.0 * f / SAMPLE_RATE));
            in.putFloat(s);
            in.putFloat(s);
        }
        in.flip();
        assertTrue(dsp.process(in, out, SAMPLE_RATE, 2, AudioQualityModels.ENCODING_PCM_FLOAT, params));
        out.flip();
        double sumL = 0, sumR = 0;
        for (int f = 0; f < frames; f++) {
            float l = out.getFloat();
            float r = out.getFloat();
            if (f > 1024) { // allow smoothing to settle
                sumL += l * l;
                sumR += r * r;
            }
        }
        int n = frames - 1024;
        return new float[]{(float) Math.sqrt(sumL / n), (float) Math.sqrt(sumR / n)};
    }

    private static void putSample(ByteBuffer buf, int encoding, float s) {
        if (encoding == AudioQualityModels.ENCODING_PCM_16BIT) {
            buf.putShort((short) Math.round(s * 32767f));
        } else if (encoding == AudioQualityModels.ENCODING_PCM_24BIT_PACKED
                || encoding == AudioQualityModels.EXO_ENCODING_PCM_24BIT) {
            int v = Math.round(s * 8388607f);
            buf.put((byte) (v & 0xFF));
            buf.put((byte) ((v >> 8) & 0xFF));
            buf.put((byte) ((v >> 16) & 0xFF));
        } else {
            buf.putFloat(s);
        }
    }

    private static float readSample(ByteBuffer buf, int encoding) {
        if (encoding == AudioQualityModels.ENCODING_PCM_16BIT) {
            return buf.getShort() / 32768f;
        } else if (encoding == AudioQualityModels.ENCODING_PCM_24BIT_PACKED
                || encoding == AudioQualityModels.EXO_ENCODING_PCM_24BIT) {
            int b0 = buf.get() & 0xFF;
            int b1 = buf.get() & 0xFF;
            int b2 = buf.get();
            return ((b2 << 16) | (b1 << 8) | b0) / 8388608f;
        } else {
            return buf.getFloat();
        }
    }
}

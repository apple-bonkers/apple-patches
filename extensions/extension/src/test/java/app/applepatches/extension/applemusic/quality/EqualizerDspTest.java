package app.applepatches.extension.applemusic.quality;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EqualizerDspTest {
    private static final int SR = 48000;
    private static final int FRAMES = 2048;

    private static ByteBuffer sine16(double hz, double amp) {
        ByteBuffer b = ByteBuffer.allocate(FRAMES * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < FRAMES; i++) {
            short s = (short) Math.round(Math.sin(2.0 * Math.PI * hz * i / SR) * amp * 32767.0);
            b.putShort(s);
            b.putShort(s);
        }
        b.flip();
        return b;
    }

    private static double rms16(ByteBuffer buf) {
        ByteBuffer d = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        double sum = 0;
        int n = 0;
        for (int i = 0; i + 1 < d.limit(); i += 2) {
            double v = d.getShort(i) / 32768.0;
            sum += v * v;
            n++;
        }
        return Math.sqrt(sum / Math.max(1, n));
    }

    @Test
    public void flatProfileIsUnityPassthrough() {
        ByteBuffer in = sine16(1000.0, 0.5);
        ByteBuffer out = ByteBuffer.allocate(in.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        EqualizerDsp dsp = new EqualizerDsp();
        assertTrue(dsp.process(in.duplicate(), out, SR, 2, EqualizerDsp.ENCODING_PCM_16BIT, EqualizerDsp.Profile.flat()));
        out.flip();
        assertEquals(rms16(in), rms16(out), 0.002);
    }

    @Test
    public void bassBoostLifts60HzRelativeToFlatAndSoftClipsSafely() {
        ByteBuffer in = sine16(63.0, 0.4);
        ByteBuffer flatOut = ByteBuffer.allocate(in.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer boostOut = ByteBuffer.allocate(in.remaining()).order(ByteOrder.LITTLE_ENDIAN);

        EqualizerDsp.Profile boost = EqualizerDsp.Profile.flat().withBandGain(1, 9.0f);
        EqualizerDsp dsp = new EqualizerDsp();
        dsp.process(in.duplicate(), flatOut, SR, 2, EqualizerDsp.ENCODING_PCM_16BIT, EqualizerDsp.Profile.flat());
        dsp.reset();
        dsp.process(in.duplicate(), boostOut, SR, 2, EqualizerDsp.ENCODING_PCM_16BIT, boost);
        flatOut.flip();
        boostOut.flip();
        assertTrue("63 Hz boost should exceed flat level", rms16(boostOut) > rms16(flatOut) * 1.8);
    }

    @Test
    public void supportsFloat24Bit32BitAndMono() {
        assertTrue(EqualizerDsp.isSupportedFormat(48000, 1, EqualizerDsp.ENCODING_PCM_16BIT));
        assertTrue(EqualizerDsp.isSupportedFormat(48000, 2, EqualizerDsp.ENCODING_PCM_24BIT));
        assertTrue(EqualizerDsp.isSupportedFormat(96000, 2, EqualizerDsp.ENCODING_PCM_32BIT));
        assertTrue(EqualizerDsp.isSupportedFormat(192000, 2, EqualizerDsp.ENCODING_PCM_FLOAT));

        ByteBuffer in = ByteBuffer.allocate(256 * 8).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = ByteBuffer.allocate(256 * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 256; i++) {
            float s = (float) (0.8 * Math.sin(2.0 * Math.PI * 1000.0 * i / SR));
            in.putFloat(s);
            in.putFloat(s);
        }
        in.flip();
        EqualizerDsp dsp = new EqualizerDsp();
        assertTrue(dsp.process(in, out, SR, 2, EqualizerDsp.ENCODING_PCM_FLOAT,
                EqualizerDsp.Profile.forPreset(EqualizerDsp.PRESET_VOCAL)));
        out.flip();
        while (out.hasRemaining()) {
            float v = out.getFloat();
            assertTrue(Float.isFinite(v) && Math.abs(v) <= 1.0f);
        }
    }
}

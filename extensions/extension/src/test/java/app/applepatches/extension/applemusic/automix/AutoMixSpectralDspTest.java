package app.applepatches.extension.applemusic.automix;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class AutoMixSpectralDspTest {
    private static final int SAMPLE_RATE = 48000;
    private static final int FRAMES = 2048;

    private static ByteBuffer sineStereo16(double freqHz, double leftAmp, double rightAmp) {
        ByteBuffer buf = ByteBuffer.allocate(FRAMES * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < FRAMES; i++) {
            double s = Math.sin(2.0 * Math.PI * freqHz * i / SAMPLE_RATE);
            buf.putShort((short) Math.round(s * leftAmp * 16000.0));
            buf.putShort((short) Math.round(s * rightAmp * 16000.0));
        }
        buf.flip();
        return buf;
    }

    private static ByteBuffer sineStereoFloat(double freqHz, double leftAmp, double rightAmp) {
        ByteBuffer buf = ByteBuffer.allocate(FRAMES * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < FRAMES; i++) {
            float s = (float) Math.sin(2.0 * Math.PI * freqHz * i / SAMPLE_RATE);
            buf.putFloat((float) (s * leftAmp * 0.5));
            buf.putFloat((float) (s * rightAmp * 0.5));
        }
        buf.flip();
        return buf;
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

    private static double rmsFloat(ByteBuffer buf) {
        ByteBuffer d = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        double sum = 0;
        int n = 0;
        for (int i = 0; i + 3 < d.limit(); i += 4) {
            double v = d.getFloat(i);
            assertTrue("Sample must stay finite and bounded", Double.isFinite(v) && Math.abs(v) <= 1.0);
            sum += v * v;
            n++;
        }
        return Math.sqrt(sum / Math.max(1, n));
    }

    @Test
    public void outgoingDropsBassEarlyAndDucksCenterVocals() {
        ByteBuffer bassOrig = sineStereo16(80.0, 1.0, 1.0);
        double bassBefore = rms16(bassOrig);
        AutoMixSpectralDsp.ProcessorState ps = new AutoMixSpectralDsp.ProcessorState();
        AutoMixSpectralDsp.processBufferInPlace(
                bassOrig, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_OUTGOING, 0.70f, 0.85f, 0);
        double bassAfter = rms16(bassOrig);
        assertTrue("Outgoing 80Hz bass should be strongly attenuated", bassAfter < bassBefore * 0.45);

        // Center-panned 1kHz vocal vs side-panned 1kHz stereo synth
        ByteBuffer centerVocal = sineStereo16(1000.0, 1.0, 1.0);
        double centerBefore = rms16(centerVocal);
        ps.resetFilters();
        AutoMixSpectralDsp.processBufferInPlace(
                centerVocal, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_OUTGOING, 0.85f, 0.90f, 0);
        double centerAfter = rms16(centerVocal);

        ByteBuffer sideSynth = sineStereo16(1000.0, 1.0, -1.0);
        double sideBefore = rms16(sideSynth);
        ps.resetFilters();
        AutoMixSpectralDsp.processBufferInPlace(
                sideSynth, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_OUTGOING, 0.85f, 0.90f, 0);
        double sideAfter = rms16(sideSynth);

        assertTrue("Center vocal should duck more than side stereo", (centerAfter / centerBefore) < (sideAfter / sideBefore));
    }

    @Test
    public void incomingHoldsBassThenSwapsInCleanlyOnFloatPcm() {
        ByteBuffer earlyBass = sineStereoFloat(80.0, 1.0, 1.0);
        double before = rmsFloat(earlyBass);
        AutoMixSpectralDsp.ProcessorState ps = new AutoMixSpectralDsp.ProcessorState();
        AutoMixSpectralDsp.processBufferInPlace(
                earlyBass, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_FLOAT,
                AutoMixSpectralDsp.ROLE_INCOMING, 0.15f, 0.85f, 2);
        double earlyAfter = rmsFloat(earlyBass);

        ByteBuffer lateBass = sineStereoFloat(80.0, 1.0, 1.0);
        ps.resetFilters();
        AutoMixSpectralDsp.processBufferInPlace(
                lateBass, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_FLOAT,
                AutoMixSpectralDsp.ROLE_INCOMING, 0.90f, 0.85f, 2);
        double lateAfter = rmsFloat(lateBass);

        assertTrue("Incoming bass early should be quieter than late", earlyAfter < before * 0.45 && lateAfter > earlyAfter * 2.0);
    }

    @Test
    public void passthroughWhenRoleNoneOrZeroSeparation() {
        ByteBuffer orig = sineStereo16(440.0, 1.0, 0.5);
        ByteBuffer copy = ByteBuffer.allocate(orig.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        copy.put(orig.duplicate());
        copy.flip();

        AutoMixSpectralDsp.ProcessorState ps = new AutoMixSpectralDsp.ProcessorState();
        AutoMixSpectralDsp.processBufferInPlace(
                copy, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_NONE, 0.5f, 0.8f, 0);
        assertEquals(orig, copy);
    }

    @Test
    public void linksFloatChainProcessorBeforeRendererBinding() {
        AutoMixAudioProcessor intProc = new AutoMixAudioProcessor();
        AutoMixAudioProcessor floatProc = new AutoMixAudioProcessor();
        Object renderer = new Object();

        AutoMixSpectralDsp.linkFloatChainProcessors(new Object[]{floatProc}, new Object[]{intProc});
        assertNull(AutoMixSpectralDsp.getRendererForProcessor(floatProc));

        AutoMixSpectralDsp.bindProcessorToRenderer(intProc, renderer);
        assertSame(renderer, AutoMixSpectralDsp.getRendererForProcessor(intProc));
        assertSame(renderer, AutoMixSpectralDsp.getRendererForProcessor(floatProc));

        AutoMixSpectralDsp.setRendererMixState(renderer, AutoMixSpectralDsp.ROLE_OUTGOING, 0.5f, 0.8f, 0);
        ByteBuffer input = ByteBuffer.allocateDirect(64).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 16; i++) input.putFloat(0.25f);
        input.flip();
        ByteBuffer out1 = AutoMixSpectralDsp.processInput(floatProc, input, SAMPLE_RATE, 2, AutoMixSpectralDsp.ENCODING_PCM_FLOAT);
        assertNotNull(out1);
        assertEquals(64, out1.remaining());

        input.position(0);
        ByteBuffer out2 = AutoMixSpectralDsp.processInput(floatProc, input, SAMPLE_RATE, 2, AutoMixSpectralDsp.ENCODING_PCM_FLOAT);
        assertSame(out1, out2);

        AutoMixSpectralDsp.clearRendererMixState(renderer);
        AutoMixSpectralDsp.onReset(floatProc);
        AutoMixSpectralDsp.onReset(intProc);
    }

    @Test
    public void smartDjStylesEchoTailAndExtendedPcmFormats() {
        assertEquals(AutoMixSpectralDsp.STYLE_ECHO_OUT, AutoMixSpectralDsp.resolveAutoStyle(0.5f, 0.5f, true));
        assertEquals(AutoMixSpectralDsp.STYLE_BASS_SWAP, AutoMixSpectralDsp.resolveAutoStyle(0.45f, 0.2f, false));
        assertEquals(AutoMixSpectralDsp.STYLE_FILTER_SWEEP, AutoMixSpectralDsp.resolveAutoStyle(0.15f, 0.1f, false));
        assertEquals(375f, AutoMixSpectralDsp.computeEchoDelayMs(120.0), 0.5f);

        assertTrue(AutoMixSpectralDsp.isSupportedFormat(48000, 1, AutoMixSpectralDsp.ENCODING_PCM_16BIT));
        assertTrue(AutoMixSpectralDsp.isSupportedFormat(48000, 2, AutoMixSpectralDsp.ENCODING_PCM_24BIT));
        assertTrue(AutoMixSpectralDsp.isSupportedFormat(96000, 2, AutoMixSpectralDsp.ENCODING_PCM_32BIT));

        // Echo-Out delay line produces a non-zero tail on silence after an impulse.
        AutoMixAudioProcessor proc = new AutoMixAudioProcessor();
        Object renderer = new Object();
        AutoMixSpectralDsp.bindProcessorToRenderer(proc, renderer);
        AutoMixSpectralDsp.setRendererSmartDjState(
                renderer, AutoMixSpectralDsp.ROLE_OUTGOING, AutoMixSpectralDsp.STYLE_ECHO_OUT,
                0.35f, 0.9f, 0, 220f, true);
        int frames = 16000;
        ByteBuffer buf = ByteBuffer.allocateDirect(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        buf.putFloat(0.8f);
        buf.putFloat(0.8f);
        for (int i = 2; i < frames * 2; i++) buf.putFloat(0f);
        buf.flip();
        ByteBuffer out = AutoMixSpectralDsp.processInput(proc, buf, SAMPLE_RATE, 2, AutoMixSpectralDsp.ENCODING_PCM_FLOAT);
        assertNotNull(out);
        double tailEnergy = 0.0;
        for (int i = 10000 * 8; i + 3 < out.limit(); i += 4) {
            float v = out.getFloat(i);
            assertTrue(Float.isFinite(v) && Math.abs(v) <= 1.0f);
            tailEnergy += v * v;
        }
        assertTrue("Expected audible Echo-Out delay tail", tailEnergy > 1e-4);

        AutoMixSpectralDsp.clearRendererMixState(renderer);
        AutoMixSpectralDsp.onReset(proc);
    }
}

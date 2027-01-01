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
        assertTrue(nc.isActive());

        SpeedPitchDsp.Params sr = SpeedPitchDsp.Params.forPreset(true, SpeedPitchDsp.PRESET_SLOWED_REVERB);
        assertEquals(0.85f, sr.speed, 0.001f);
        assertEquals(0.85f, sr.pitchRatio(), 0.01f);
        assertEquals(45, sr.reverbPercent);
        assertTrue(sr.hasSpeedOrPitchChange());
        assertTrue(sr.hasReverb());
    }

    @Test
    public void nightcoreResamplesSmoothlyAcrossChunksWithoutStatic() {
        SpeedPitchDsp dsp = new SpeedPitchDsp();
        SpeedPitchDsp.Params params = SpeedPitchDsp.Params.forPreset(true, SpeedPitchDsp.PRESET_NIGHTCORE);
        int totalFrames = 0;
        int totalOutFrames = 0;
        int zeroCrossings = 0;
        short prevL = 0;
        boolean havePrev = false;

        double freq = 440.0;
        for (int chunk = 0; chunk < 10; chunk++) {
            int frames = 1024;
            ByteBuffer in = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (int f = 0; f < frames; f++) {
                double t = (totalFrames + f) / (double) SR;
                short s = (short) Math.round(Math.sin(2.0 * Math.PI * freq * t) * 16000.0);
                in.putShort(s);
                in.putShort(s);
            }
            in.flip();
            totalFrames += frames;

            int est = SpeedPitchDsp.estimateOutputBytes(in.remaining(), 2, SpeedPitchDsp.ENCODING_PCM_16BIT, params);
            ByteBuffer out = ByteBuffer.allocate(est).order(ByteOrder.LITTLE_ENDIAN);
            assertTrue(dsp.process(in, out, SR, 2, SpeedPitchDsp.ENCODING_PCM_16BIT, params));
            assertEquals(0, in.remaining());
            out.flip();

            int outFrames = out.remaining() / 4;
            totalOutFrames += outFrames;
            for (int f = 0; f < outFrames; f++) {
                short l = out.getShort();
                out.getShort();
                if (havePrev) {
                    int delta = Math.abs(l - prevL);
                    assertTrue("Unexpected discontinuity (static spike): " + delta, delta < 4000);
                    if (prevL <= 0 && l > 0) zeroCrossings++;
                }
                prevL = l;
                havePrev = true;
            }
        }

        double expectedOutFrames = totalFrames / 1.25;
        assertTrue("Expected ~" + expectedOutFrames + " frames, got " + totalOutFrames,
                Math.abs(totalOutFrames - expectedOutFrames) < 16);
        double durationSec = totalOutFrames / (double) SR;
        double measuredFreq = zeroCrossings / durationSec;
        assertTrue("Expected ~550 Hz (1.25x 440 Hz), got " + measuredFreq,
                Math.abs(measuredFreq - 550.0) < 15.0);
    }

    @Test
    public void reverbProducesBoundedNonZeroTailOnSilence() {
        int frames = 4096;
        ByteBuffer in = ByteBuffer.allocate(frames * 8).order(ByteOrder.LITTLE_ENDIAN);
        in.putFloat(0.8f);
        in.putFloat(0.8f);
        for (int i = 2; i < frames * 2; i++) in.putFloat(0f);
        in.flip();

        SpeedPitchDsp.Params params = SpeedPitchDsp.Params.forPreset(true, SpeedPitchDsp.PRESET_SLOWED_REVERB);
        int est = SpeedPitchDsp.estimateOutputBytes(in.remaining(), 2, SpeedPitchDsp.ENCODING_PCM_FLOAT, params);
        ByteBuffer out = ByteBuffer.allocate(est).order(ByteOrder.LITTLE_ENDIAN);
        SpeedPitchDsp dsp = new SpeedPitchDsp();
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

    @Test
    public void unlinkedPitchShiftProducesFiniteBoundedOutput() {
        int frames = 4096;
        ByteBuffer in = ByteBuffer.allocate(frames * 6).order(ByteOrder.LITTLE_ENDIAN); // PCM 24-bit stereo
        for (int f = 0; f < frames; f++) {
            int v = (int) Math.round(Math.sin(2.0 * Math.PI * 440.0 * f / SR) * 4000000.0);
            for (int ch = 0; ch < 2; ch++) {
                in.put((byte) (v & 0xFF));
                in.put((byte) ((v >> 8) & 0xFF));
                in.put((byte) ((v >> 16) & 0xFF));
            }
        }
        in.flip();

        SpeedPitchDsp.Params params = new SpeedPitchDsp.Params(
                true, SpeedPitchDsp.PRESET_CUSTOM, 1.0f, 4.0f, 0, false);
        int est = SpeedPitchDsp.estimateOutputBytes(in.remaining(), 2, SpeedPitchDsp.ENCODING_PCM_24BIT, params);
        ByteBuffer out = ByteBuffer.allocate(est).order(ByteOrder.LITTLE_ENDIAN);
        SpeedPitchDsp dsp = new SpeedPitchDsp();
        assertTrue(dsp.process(in, out, SR, 2, SpeedPitchDsp.ENCODING_PCM_24BIT, params));
        out.flip();
        assertEquals(frames * 6, out.remaining());
        dsp.flush();
    }

    @Test
    public void lyricsClockTracksCheckpointsAcrossLongSleepsAndMidSongSwitches() {
        Object proc = new Object();
        SpeedPitchController.resetLyricsClockForTest();
        try {
            // Simulate 40s of real output at 1.25x Nightcore -> 50s of song input (1s steps).
            for (int i = 0; i < 40; i++) {
                SpeedPitchController.recordProcessedFrames(proc, 60_000, 48_000, SR);
            }
            // User starts at t=0; long inter-line sleeps (4s, 8s, 20s) must NOT reset anchor.
            SpeedPitchController.resetLyricsClockForTest();
            assertEquals(0L, SpeedPitchController.adjustLyricsPositionMs(0L, 1.25f));
            for (int i = 0; i < 40; i++) {
                SpeedPitchController.recordProcessedFrames(proc, 60_000, 48_000, SR);
            }
            assertEquals(5_000L, SpeedPitchController.adjustLyricsPositionMs(4_000L, 1.25f));
            assertEquals(15_000L, SpeedPitchController.adjustLyricsPositionMs(12_000L, 1.25f));
            assertEquals(40_000L, SpeedPitchController.adjustLyricsPositionMs(32_000L, 1.25f));
            assertEquals(50_000L, SpeedPitchController.adjustLyricsPositionMs(40_000L, 1.25f));

            // Mid-song switch to 0.85x Slowed + Reverb for 20s real -> +17s song (67s total).
            for (int i = 0; i < 20; i++) {
                SpeedPitchController.recordProcessedFrames(proc, 40_800, 48_000, SR);
            }
            assertEquals(67_000L, SpeedPitchController.adjustLyricsPositionMs(60_000L, 0.85f));

            // Switch back to 1.0x Normal mid-song: preserves +7s cumulative lead (67s -> 72s at raw 65s).
            assertEquals(72_000L, SpeedPitchController.adjustLyricsPositionMs(65_000L, 1.0f));

            // Seek / flush to 90s with 2s buffered ahead at 1.25x: anchor stays at 90s (zero buffer lead error).
            SpeedPitchController.flush(proc);
            for (int i = 0; i < 2; i++) {
                SpeedPitchController.recordProcessedFrames(proc, 60_000, 48_000, SR);
            }
            assertEquals(90_000L, SpeedPitchController.adjustLyricsPositionMs(90_000L, 1.25f));
            assertEquals(91_250L, SpeedPitchController.adjustLyricsPositionMs(91_000L, 1.25f));
        } finally {
            SpeedPitchController.resetLyricsClockForTest();
        }
    }

    @Test
    public void lyricsClockHandlesLateOpenMidSong() {
        Object proc = new Object();
        SpeedPitchController.resetLyricsClockForTest();
        try {
            // Song plays 60s at 1.25x before user ever opens Lyrics.
            for (int i = 0; i < 60; i++) {
                SpeedPitchController.recordProcessedFrames(proc, 60_000, 48_000, SR);
            }
            // Opening Lyrics at raw=60s snaps straight to 75s instead of lagging 15s behind.
            assertEquals(75_000L, SpeedPitchController.adjustLyricsPositionMs(60_000L, 1.25f));
        } finally {
            SpeedPitchController.resetLyricsClockForTest();
        }
    }

    @Test
    public void lyricsTimerDelayScalesByInverseSpeedAndLeavesSentinels() {
        assertEquals(1_600L, SpeedPitchController.scaleLyricsDelayMs(2_000L, 1.25f));
        assertEquals(2_353L, SpeedPitchController.scaleLyricsDelayMs(2_000L, 0.85f));
        assertEquals(2_000L, SpeedPitchController.scaleLyricsDelayMs(2_000L, 1.0f));
        assertEquals(0L, SpeedPitchController.scaleLyricsDelayMs(0L, 1.25f));
        assertEquals(-1L, SpeedPitchController.scaleLyricsDelayMs(-1L, 1.25f));
        assertEquals(120_000L, SpeedPitchController.scaleLyricsDelayMs(120_000L, 1.25f));
        assertEquals(16L, SpeedPitchController.scaleLyricsDelayMs(10L, 2.0f));
    }
}

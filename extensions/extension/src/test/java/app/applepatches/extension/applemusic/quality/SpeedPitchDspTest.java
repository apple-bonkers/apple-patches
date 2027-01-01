package app.applepatches.extension.applemusic.quality;

import android.media.session.PlaybackState;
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
    public void sinkTimelineTracksMidSongSwitchesGaplessOffsetAndBufferAhead() {
        Object sinkA = new Object();
        Object sinkB = new Object();
        long startUs = 60_000_000L; // simulate gapless Track 2 starting at 60s
        SpeedPitchController.clearTimelinesForTest();
        try {
            // 1. 1.0x passthrough for 30s -> exact raw position
            for (int i = 0; i < 30; i++) {
                SpeedPitchController.recordFramesForTest(sinkA, 48_000, 48_000, SR);
            }
            assertEquals(startUs + 30_000_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkA, startUs + 30_000_000L, startUs, 1.0f));

            // 2. Mid-song switch to 1.25x Nightcore for 20s output (+25s input -> 55s input at 50s output)
            for (int i = 0; i < 20; i++) {
                SpeedPitchController.recordFramesForTest(sinkA, 60_000, 48_000, SR);
            }
            assertEquals(startUs + 55_000_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkA, startUs + 50_000_000L, startUs, 1.25f));

            // 3. Mid-song switch to 0.85x Slowed + Reverb for 20s output (+17s input -> 72s input at 70s output)
            for (int i = 0; i < 20; i++) {
                SpeedPitchController.recordFramesForTest(sinkA, 40_800, 48_000, SR);
            }
            assertEquals(startUs + 72_000_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkA, startUs + 70_000_000L, startUs, 0.85f));

            // 4. Mid-song switch back to 1.0x passthrough for 10s output (+10s input -> 82s input at 80s output)
            for (int i = 0; i < 10; i++) {
                SpeedPitchController.recordFramesForTest(sinkA, 48_000, 48_000, SR);
            }
            assertEquals(startUs + 82_000_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkA, startUs + 80_000_000L, startUs, 1.0f));

            // 5. Buffer-ahead on independent sinkB: 5s buffered at 1.25x (6.25s input), played=1s -> 1.25s
            for (int i = 0; i < 5; i++) {
                SpeedPitchController.recordFramesForTest(sinkB, 60_000, 48_000, SR);
            }
            assertEquals(1_250_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkB, 1_000_000L, 0L, 1.25f));

            // 6. Flushing sinkB must not disturb sinkA
            SpeedPitchController.onSinkFlush(sinkB);
            assertEquals(1_000_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkB, 1_000_000L, 0L, 1.25f));
            assertEquals(startUs + 82_000_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkA, startUs + 80_000_000L, startUs, 1.0f));

            // 7. CURRENT_POSITION_NOT_SET passes through unchanged
            assertEquals(Long.MIN_VALUE,
                    SpeedPitchController.adjustSinkPositionUs(sinkA, Long.MIN_VALUE, startUs, 1.25f));

            // 8. Flushing sinkA resets back to 1:1
            SpeedPitchController.onSinkFlush(sinkA);
            assertEquals(startUs + 10_000_000L,
                    SpeedPitchController.adjustSinkPositionUs(sinkA, startUs + 10_000_000L, startUs, 1.25f));
        } finally {
            SpeedPitchController.clearTimelinesForTest();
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
        assertEquals(8L, SpeedPitchController.scaleLyricsDelayMs(10L, 2.0f));
    }

    @Test
    public void sinkTimelineNeverMovesBackwardDuringForwardPlayback() {
        Object sink = new Object();
        SpeedPitchController.clearTimelinesForTest();
        try {
            // Seed 1s of 1.25x audio (1.25s input for 1.0s output).
            SpeedPitchController.recordFramesForTest(sink, 60_000, 48_000, SR);
            // Poll slightly ahead of buffered output at 1.25x -> extrapolated to ~1.50s input.
            long first = SpeedPitchController.adjustSinkPositionUs(sink, 1_200_000L, 0L, 1.25f);
            // Now a chunk arrives at a slower rate (0.85x), pulling the raw curve down slightly.
            SpeedPitchController.recordFramesForTest(sink, 40_800, 48_000, SR);
            long second = SpeedPitchController.adjustSinkPositionUs(sink, 1_210_000L, 0L, 0.85f);
            assertTrue("Expected monotonic position, got " + second + " < " + first, second >= first);
        } finally {
            SpeedPitchController.clearTimelinesForTest();
        }
    }

    @Test
    public void playbackStateSpeedScalesOnlyWhenPlayingAtUnitySpeed() {
        assertEquals(1.25f, SpeedPitchController.adjustPlaybackStateSpeed(PlaybackState.STATE_PLAYING, 1.0f, 1.25f), 0.0001f);
        assertEquals(0.85f, SpeedPitchController.adjustPlaybackStateSpeed(PlaybackState.STATE_PLAYING, 1.0f, 0.85f), 0.0001f);
        assertEquals(1.0f, SpeedPitchController.adjustPlaybackStateSpeed(PlaybackState.STATE_PAUSED, 1.0f, 1.25f), 0.0001f);
        assertEquals(0.0f, SpeedPitchController.adjustPlaybackStateSpeed(PlaybackState.STATE_PAUSED, 0.0f, 1.25f), 0.0001f);
        assertEquals(2.0f, SpeedPitchController.adjustPlaybackStateSpeed(PlaybackState.STATE_PLAYING, 2.0f, 1.25f), 0.0001f);
    }
}

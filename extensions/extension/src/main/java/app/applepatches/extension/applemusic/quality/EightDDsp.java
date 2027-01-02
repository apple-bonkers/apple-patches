package app.applepatches.extension.applemusic.quality;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Pure-Java, Android-independent 8D audio DSP engine supporting:
 * <ul>
 *   <li>Continuous LFO orbit rotation (clockwise, counter-clockwise, or figure-8 / auto-alternate).</li>
 *   <li>Equal-power stereo panning with subtle ITD fractional delay and head-shadow low-pass damping.</li>
 *   <li>Lightweight stereo Schroeder reverb (4 parallel comb filters + 2 all-pass filters per channel).</li>
 *   <li>Presets: {@link #PRESET_CLASSIC_ORBIT}, {@link #PRESET_WIDE_HALL}, {@link #PRESET_GENTLE_SWAY},
 *       and {@link #PRESET_CUSTOM}.</li>
 * </ul>
 * <p>Unit-tested directly without an Android emulator.</p>
 */
public final class EightDDsp {
    public static final int PRESET_CLASSIC_ORBIT = 0;
    public static final int PRESET_WIDE_HALL = 1;
    public static final int PRESET_GENTLE_SWAY = 2;
    public static final int PRESET_CUSTOM = 3;

    public static final int DIRECTION_CLOCKWISE = 0;
    public static final int DIRECTION_COUNTER_CLOCKWISE = 1;
    public static final int DIRECTION_FIGURE_EIGHT = 2;

    public static final int MIN_SPEED_SECONDS = 4;
    public static final int MAX_SPEED_SECONDS = 24;
    public static final int DEFAULT_SPEED_SECONDS = 10;
    public static final int DEFAULT_WIDTH_PERCENT = 85;
    public static final int DEFAULT_REVERB_PERCENT = 30;
    public static final int DEFAULT_DIRECTION = DIRECTION_CLOCKWISE;

    private static final double TWO_PI = 2.0 * Math.PI;
    private static final float HALF_PI_F = (float) (0.5 * Math.PI);
    private static final float MAX_ITD_MS = 0.45f;
    private static final float SOFT_LIMIT_THRESHOLD = 0.88f;

    private static final int SIN_LUT_SIZE = 1024;
    private static final int SIN_LUT_MASK = SIN_LUT_SIZE - 1;
    private static final int SIN_LUT_QUARTER = SIN_LUT_SIZE >> 2;
    private static final double SIN_LUT_SCALE = SIN_LUT_SIZE / TWO_PI;
    private static final float[] SIN_LUT = buildSinLut();

    private static float[] buildSinLut() {
        float[] lut = new float[SIN_LUT_SIZE + 1];
        for (int i = 0; i < SIN_LUT_SIZE; i++) {
            lut[i] = (float) Math.sin(TWO_PI * i / SIN_LUT_SIZE);
        }
        lut[SIN_LUT_SIZE] = 0f;
        return lut;
    }

    private static float sinLutRad(double rad) {
        double pos = rad * SIN_LUT_SCALE;
        int raw = (int) pos;
        if (pos < raw) raw--;
        float frac = (float) (pos - raw);
        int i0 = raw & SIN_LUT_MASK;
        float v0 = SIN_LUT[i0];
        return v0 + (SIN_LUT[i0 + 1] - v0) * frac;
    }

    private static float cosLutRad(double rad) {
        double pos = rad * SIN_LUT_SCALE + SIN_LUT_QUARTER;
        int raw = (int) pos;
        if (pos < raw) raw--;
        float frac = (float) (pos - raw);
        int i0 = raw & SIN_LUT_MASK;
        float v0 = SIN_LUT[i0];
        return v0 + (SIN_LUT[i0 + 1] - v0) * frac;
    }

    // Classic Freeverb/Schroeder prime-ratio comb/allpass delay lengths at 44.1 kHz.
    private static final int[] COMB_BASE_SAMPLES = {1116, 1188, 1277, 1356};
    private static final int[] ALLPASS_BASE_SAMPLES = {556, 441};
    private static final int RIGHT_STEREO_SPREAD = 23;
    private static final float ALLPASS_GAIN = 0.5f;

    public static final class Params {
        public final boolean enabled;
        public final int preset;
        public final int speedSeconds;
        public final int widthPercent;
        public final int reverbPercent;
        public final int direction;

        public Params(boolean enabled, int preset, int speedSeconds, int widthPercent, int reverbPercent, int direction) {
            this.enabled = enabled;
            this.speedSeconds = clampSpeed(speedSeconds);
            this.widthPercent = clampPercent(widthPercent);
            this.reverbPercent = clampPercent(reverbPercent);
            this.direction = clampDirection(direction);
            this.preset = detectOrClampPreset(preset, this.speedSeconds, this.widthPercent, this.reverbPercent, this.direction);
        }

        public static Params defaults() {
            return forPreset(false, PRESET_CLASSIC_ORBIT);
        }

        public static Params forPreset(boolean enabled, int preset) {
            switch (preset) {
                case PRESET_WIDE_HALL:
                    return new Params(enabled, PRESET_WIDE_HALL, 14, 95, 60, DIRECTION_FIGURE_EIGHT);
                case PRESET_GENTLE_SWAY:
                    return new Params(enabled, PRESET_GENTLE_SWAY, 16, 45, 20, DIRECTION_COUNTER_CLOCKWISE);
                case PRESET_CLASSIC_ORBIT:
                default:
                    return new Params(enabled, PRESET_CLASSIC_ORBIT, DEFAULT_SPEED_SECONDS,
                            DEFAULT_WIDTH_PERCENT, DEFAULT_REVERB_PERCENT, DEFAULT_DIRECTION);
            }
        }

        public Params withEnabled(boolean value) {
            return new Params(value, preset, speedSeconds, widthPercent, reverbPercent, direction);
        }

        public Params withSpeedSeconds(int value) {
            return new Params(enabled, PRESET_CUSTOM, value, widthPercent, reverbPercent, direction);
        }

        public Params withWidthPercent(int value) {
            return new Params(enabled, PRESET_CUSTOM, speedSeconds, value, reverbPercent, direction);
        }

        public Params withReverbPercent(int value) {
            return new Params(enabled, PRESET_CUSTOM, speedSeconds, widthPercent, value, direction);
        }

        public Params withDirection(int value) {
            return new Params(enabled, PRESET_CUSTOM, speedSeconds, widthPercent, reverbPercent, value);
        }
    }

    public static int clampSpeed(int seconds) {
        return Math.max(MIN_SPEED_SECONDS, Math.min(MAX_SPEED_SECONDS, seconds));
    }

    public static int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    public static int clampDirection(int direction) {
        return (direction >= DIRECTION_CLOCKWISE && direction <= DIRECTION_FIGURE_EIGHT)
                ? direction : DIRECTION_CLOCKWISE;
    }

    private static int detectOrClampPreset(int requested, int speed, int width, int reverb, int direction) {
        if (speed == DEFAULT_SPEED_SECONDS && width == DEFAULT_WIDTH_PERCENT
                && reverb == DEFAULT_REVERB_PERCENT && direction == DIRECTION_CLOCKWISE) {
            return PRESET_CLASSIC_ORBIT;
        }
        if (speed == 14 && width == 95 && reverb == 60 && direction == DIRECTION_FIGURE_EIGHT) {
            return PRESET_WIDE_HALL;
        }
        if (speed == 16 && width == 45 && reverb == 20 && direction == DIRECTION_COUNTER_CLOCKWISE) {
            return PRESET_GENTLE_SWAY;
        }
        return (requested >= PRESET_CLASSIC_ORBIT && requested <= PRESET_CUSTOM) ? PRESET_CUSTOM : PRESET_CUSTOM;
    }

    public static boolean isSupportedEncoding(int encoding) {
        return encoding == AudioQualityModels.ENCODING_PCM_16BIT
                || encoding == AudioQualityModels.ENCODING_PCM_24BIT_PACKED
                || encoding == AudioQualityModels.EXO_ENCODING_PCM_24BIT
                || encoding == AudioQualityModels.ENCODING_PCM_FLOAT;
    }

    public static int bytesPerSample(int encoding) {
        switch (encoding) {
            case AudioQualityModels.ENCODING_PCM_16BIT:
                return 2;
            case AudioQualityModels.ENCODING_PCM_24BIT_PACKED:
            case AudioQualityModels.EXO_ENCODING_PCM_24BIT:
                return 3;
            case AudioQualityModels.ENCODING_PCM_FLOAT:
                return 4;
            default:
                return 0;
        }
    }

    public static boolean isSupportedSampleRate(int sampleRateHz) {
        return sampleRateHz >= 32000 && sampleRateHz <= 192000;
    }

    public static boolean isSupportedFormat(int sampleRateHz, int channelCount, int encoding) {
        return channelCount == 2 && isSupportedSampleRate(sampleRateHz) && isSupportedEncoding(encoding);
    }

    private int sampleRate;
    private float smoothCoeff;
    private double phase; // [0, 2*PI)

    // One-pole smoothed controls to keep parameter changes click-free.
    private float smoothWidth;
    private float smoothReverb;
    private float smoothPan;
    private boolean smoothInitialized;

    // Fractional ITD ring buffer (stereo).
    private float[] itdDelayL = new float[0];
    private float[] itdDelayR = new float[0];
    private int itdMask;
    private int itdWritePos;
    private float maxItdSamples;

    // Head-shadow low-pass filter state.
    private float shadowL;
    private float shadowR;

    // Stereo Schroeder reverb state.
    private float[][] combBufL = new float[COMB_BASE_SAMPLES.length][0];
    private float[][] combBufR = new float[COMB_BASE_SAMPLES.length][0];
    private int[] combIdxL = new int[COMB_BASE_SAMPLES.length];
    private int[] combIdxR = new int[COMB_BASE_SAMPLES.length];
    private float[] combStoreL = new float[COMB_BASE_SAMPLES.length];
    private float[] combStoreR = new float[COMB_BASE_SAMPLES.length];

    private float[][] apBufL = new float[ALLPASS_BASE_SAMPLES.length][0];
    private float[][] apBufR = new float[ALLPASS_BASE_SAMPLES.length][0];
    private int[] apIdxL = new int[ALLPASS_BASE_SAMPLES.length];
    private int[] apIdxR = new int[ALLPASS_BASE_SAMPLES.length];

    public EightDDsp() {}

    public EightDDsp(double initialPhase) {
        setPhase(initialPhase);
    }

    public double getPhase() {
        return phase;
    }

    public void setPhase(double phase) {
        double wrapped = phase % TWO_PI;
        if (wrapped < 0.0) wrapped += TWO_PI;
        this.phase = wrapped;
    }

    /**
     * Clears delay lines and reverb tails WITHOUT resetting the continuous orbit phase.
     */
    public void flush() {
        clearFloatArray(itdDelayL);
        clearFloatArray(itdDelayR);
        itdWritePos = 0;
        shadowL = 0f;
        shadowR = 0f;
        for (int i = 0; i < COMB_BASE_SAMPLES.length; i++) {
            clearFloatArray(combBufL[i]);
            clearFloatArray(combBufR[i]);
            combIdxL[i] = 0;
            combIdxR[i] = 0;
            combStoreL[i] = 0f;
            combStoreR[i] = 0f;
        }
        for (int i = 0; i < ALLPASS_BASE_SAMPLES.length; i++) {
            clearFloatArray(apBufL[i]);
            clearFloatArray(apBufR[i]);
            apIdxL[i] = 0;
            apIdxR[i] = 0;
        }
    }

    public void reset() {
        flush();
        smoothInitialized = false;
    }

    private void ensurePrepared(int sampleRateHz) {
        if (this.sampleRate == sampleRateHz && itdDelayL.length > 0) return;
        this.sampleRate = sampleRateHz;
        this.smoothCoeff = 1.0f - (float) Math.exp(-1.0 / Math.max(1.0, sampleRateHz * 0.015));

        this.maxItdSamples = Math.max(1f, sampleRateHz * (MAX_ITD_MS / 1000.0f));
        int minDelay = (int) Math.ceil(maxItdSamples) + 4;
        int pow2 = 16;
        while (pow2 < minDelay) pow2 <<= 1;
        itdDelayL = new float[pow2];
        itdDelayR = new float[pow2];
        itdMask = pow2 - 1;
        itdWritePos = 0;

        double scale = sampleRateHz / 44100.0;
        for (int i = 0; i < COMB_BASE_SAMPLES.length; i++) {
            int lenL = Math.max(16, (int) Math.round(COMB_BASE_SAMPLES[i] * scale));
            int lenR = Math.max(16, (int) Math.round((COMB_BASE_SAMPLES[i] + RIGHT_STEREO_SPREAD) * scale));
            combBufL[i] = new float[lenL];
            combBufR[i] = new float[lenR];
            combIdxL[i] = 0;
            combIdxR[i] = 0;
            combStoreL[i] = 0f;
            combStoreR[i] = 0f;
        }
        for (int i = 0; i < ALLPASS_BASE_SAMPLES.length; i++) {
            int lenL = Math.max(16, (int) Math.round(ALLPASS_BASE_SAMPLES[i] * scale));
            int lenR = Math.max(16, (int) Math.round((ALLPASS_BASE_SAMPLES[i] + RIGHT_STEREO_SPREAD) * scale));
            apBufL[i] = new float[lenL];
            apBufR[i] = new float[lenR];
            apIdxL[i] = 0;
            apIdxR[i] = 0;
        }
        shadowL = 0f;
        shadowR = 0f;
    }

    public boolean process(ByteBuffer input, ByteBuffer output, int sampleRateHz, int channelCount, int encoding, Params params) {
        if (input == null || output == null || params == null || !params.enabled) return false;
        if (!isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;

        int bps = bytesPerSample(encoding);
        int frameBytes = bps * 2;
        int remaining = input.remaining();
        if (remaining < frameBytes || output.remaining() < remaining) return false;

        ensurePrepared(sampleRateHz);

        input.order(ByteOrder.LITTLE_ENDIAN);
        output.order(ByteOrder.LITTLE_ENDIAN);

        int frames = remaining / frameBytes;
        double phaseInc = TWO_PI / Math.max(1.0, sampleRateHz * (double) params.speedSeconds);
        float targetWidth = params.widthPercent / 100.0f;
        float targetReverb = params.reverbPercent / 100.0f;
        float smoothCoeff = this.smoothCoeff;

        if (!smoothInitialized) {
            smoothWidth = targetWidth;
            smoothReverb = targetReverb;
            smoothPan = computePan(phase, params.direction);
            smoothInitialized = true;
        }

        // Mild feedback & damping tuned to feel spacious without muddying vocals.
        float combFeedback = 0.72f + 0.14f * targetReverb;
        float combDamp = 0.28f;
        float combDampInv = 1.0f - combDamp;

        for (int f = 0; f < frames; f++) {
            float inL = readSample(input, encoding);
            float inR = readSample(input, encoding);

            smoothWidth += (targetWidth - smoothWidth) * smoothCoeff;
            smoothReverb += (targetReverb - smoothReverb) * smoothCoeff;

            double currentPhase = phase;
            float rawPan = computePan(currentPhase, params.direction); // -1 (L) .. +1 (R)
            smoothPan += (rawPan - smoothPan) * smoothCoeff;

            float pan = smoothPan * smoothWidth; // -1 .. +1
            // Equal-power pan angle in [0, PI/2]: 0 = hard L, PI/2 = hard R.
            float angle = (pan * 0.5f + 0.5f) * HALF_PI_F;
            float gainL = cosLutRad(angle);
            float gainR = sinLutRad(angle);

            // Depth cue: source moving "behind" listener slightly softens highs.
            float frontBack = cosLutRad(currentPhase); // +1 front, -1 back
            float rearFactor = Math.max(0f, -frontBack) * smoothWidth;

            // Keep stereo clarity by blending a mono-focused virtual source with residual stereo image.
            float mono = 0.5f * (inL + inR);
            float side = 0.5f * (inL - inR);
            float focusBlend = 0.35f + 0.55f * smoothWidth;
            float srcL = mono * (1.0f - (1.0f - focusBlend)) + inL * (1.0f - focusBlend) + side * (1.0f - 0.5f * smoothWidth);
            float srcR = mono * (1.0f - (1.0f - focusBlend)) + inR * (1.0f - focusBlend) - side * (1.0f - 0.5f * smoothWidth);
            // Normalize so unity stays near 1.0 at center.
            srcL *= 0.5f;
            srcR *= 0.5f;

            // Write into fractional ITD delay lines.
            itdDelayL[itdWritePos] = srcL;
            itdDelayR[itdWritePos] = srcR;

            float delaySamplesL = Math.max(0f, pan) * maxItdSamples;
            float delaySamplesR = Math.max(0f, -pan) * maxItdSamples;
            float itdL = readLinear(itdDelayL, itdWritePos, itdMask, delaySamplesL);
            float itdR = readLinear(itdDelayR, itdWritePos, itdMask, delaySamplesR);
            itdWritePos = (itdWritePos + 1) & itdMask;

            // Head-shadow low-pass filter on the far ear and slightly when behind.
            float shadowAlphaL = shadowCutoffAlpha(Math.max(0f, pan) * 0.65f + rearFactor * 0.35f);
            float shadowAlphaR = shadowCutoffAlpha(Math.max(0f, -pan) * 0.65f + rearFactor * 0.35f);
            shadowL += (itdL - shadowL) * shadowAlphaL;
            shadowR += (itdR - shadowR) * shadowAlphaR;

            float dryL = shadowL * (gainL * 1.32f);
            float dryR = shadowR * (gainR * 1.32f);

            // Stereo Schroeder reverb tail.
            float wetL = 0f;
            float wetR = 0f;
            float revIn = (dryL + dryR) * 0.25f;
            if (smoothReverb > 0.001f) {
                for (int c = 0; c < COMB_BASE_SAMPLES.length; c++) {
                    float[] bL = combBufL[c];
                    int iL = combIdxL[c];
                    float yL = bL[iL];
                    combStoreL[c] = yL * combDampInv + combStoreL[c] * combDamp;
                    bL[iL] = revIn + combStoreL[c] * combFeedback;
                    combIdxL[c] = (iL + 1 == bL.length) ? 0 : iL + 1;
                    wetL += yL;

                    float[] bR = combBufR[c];
                    int iR = combIdxR[c];
                    float yR = bR[iR];
                    combStoreR[c] = yR * combDampInv + combStoreR[c] * combDamp;
                    bR[iR] = revIn + combStoreR[c] * combFeedback;
                    combIdxR[c] = (iR + 1 == bR.length) ? 0 : iR + 1;
                    wetR += yR;
                }
                for (int a = 0; a < ALLPASS_BASE_SAMPLES.length; a++) {
                    float[] bL = apBufL[a];
                    int iL = apIdxL[a];
                    float bufOutL = bL[iL];
                    float nextL = -wetL + bufOutL;
                    bL[iL] = wetL + bufOutL * ALLPASS_GAIN;
                    apIdxL[a] = (iL + 1 == bL.length) ? 0 : iL + 1;
                    wetL = nextL;

                    float[] bR = apBufR[a];
                    int iR = apIdxR[a];
                    float bufOutR = bR[iR];
                    float nextR = -wetR + bufOutR;
                    bR[iR] = wetR + bufOutR * ALLPASS_GAIN;
                    apIdxR[a] = (iR + 1 == bR.length) ? 0 : iR + 1;
                    wetR = nextR;
                }
                wetL *= 0.25f;
                wetR *= 0.25f;
            }

            float dryMix = 1.0f - 0.30f * smoothReverb;
            float wetMix = 0.55f * smoothReverb;
            float outL = softLimit(dryL * dryMix + wetL * wetMix);
            float outR = softLimit(dryR * dryMix + wetR * wetMix);

            writeSample(output, encoding, outL);
            writeSample(output, encoding, outR);

            phase += phaseInc;
            if (phase >= TWO_PI) phase -= TWO_PI;
        }
        return true;
    }

    private static float computePan(double phase, int direction) {
        switch (direction) {
            case DIRECTION_COUNTER_CLOCKWISE:
                return -sinLutRad(phase);
            case DIRECTION_FIGURE_EIGHT:
                // Smooth figure-8 sweep: primary azimuth oscillation with gentle double-speed contour.
                return 0.78f * sinLutRad(phase) + 0.22f * sinLutRad(2.0 * phase);
            case DIRECTION_CLOCKWISE:
            default:
                return sinLutRad(phase);
        }
    }

    private static float shadowCutoffAlpha(float amount) {
        // amount=0 -> nearly transparent (0.95), amount=1 -> gentle head shadow (0.28).
        float clamped = Math.max(0f, Math.min(1f, amount));
        return 0.95f - 0.67f * clamped;
    }

    private static float readLinear(float[] buffer, int writePos, int mask, float delaySamples) {
        float readPos = writePos + (mask + 1) - delaySamples;
        int idx = (int) readPos;
        float frac = readPos - idx;
        int i0 = idx & mask;
        int i1 = (i0 + 1) & mask;
        return buffer[i0] + (buffer[i1] - buffer[i0]) * frac;
    }

    private static float softLimit(float x) {
        if (!Float.isFinite(x)) return 0f;
        float abs = Math.abs(x);
        if (abs <= SOFT_LIMIT_THRESHOLD) return x;
        float excess = abs - SOFT_LIMIT_THRESHOLD;
        float headroom = 1.0f - SOFT_LIMIT_THRESHOLD;
        float compressed = SOFT_LIMIT_THRESHOLD + headroom * (excess / (excess + headroom));
        return x >= 0f ? Math.min(1.0f, compressed) : Math.max(-1.0f, -compressed);
    }

    private static void clearFloatArray(float[] arr) {
        if (arr == null) return;
        for (int i = 0; i < arr.length; i++) arr[i] = 0f;
    }

    private static float readSample(ByteBuffer buf, int encoding) {
        switch (encoding) {
            case AudioQualityModels.ENCODING_PCM_16BIT:
                return buf.getShort() / 32768.0f;
            case AudioQualityModels.ENCODING_PCM_24BIT_PACKED:
            case AudioQualityModels.EXO_ENCODING_PCM_24BIT: {
                int b0 = buf.get() & 0xFF;
                int b1 = buf.get() & 0xFF;
                int b2 = buf.get(); // sign-extended
                int v = (b2 << 16) | (b1 << 8) | b0;
                return v / 8388608.0f;
            }
            case AudioQualityModels.ENCODING_PCM_FLOAT:
                return buf.getFloat();
            default:
                return 0f;
        }
    }

    private static void writeSample(ByteBuffer buf, int encoding, float sample) {
        float clamped = Math.max(-1.0f, Math.min(1.0f, Float.isFinite(sample) ? sample : 0f));
        switch (encoding) {
            case AudioQualityModels.ENCODING_PCM_16BIT: {
                int v = Math.round(clamped * 32767.0f);
                if (v > 32767) v = 32767;
                else if (v < -32768) v = -32768;
                buf.putShort((short) v);
                break;
            }
            case AudioQualityModels.ENCODING_PCM_24BIT_PACKED:
            case AudioQualityModels.EXO_ENCODING_PCM_24BIT: {
                int v = Math.round(clamped * 8388607.0f);
                if (v > 8388607) v = 8388607;
                else if (v < -8388608) v = -8388608;
                buf.put((byte) (v & 0xFF));
                buf.put((byte) ((v >> 8) & 0xFF));
                buf.put((byte) ((v >> 16) & 0xFF));
                break;
            }
            case AudioQualityModels.ENCODING_PCM_FLOAT:
                buf.putFloat(clamped);
                break;
            default:
                break;
        }
    }
}

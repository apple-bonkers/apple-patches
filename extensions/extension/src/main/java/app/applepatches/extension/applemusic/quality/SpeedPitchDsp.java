package app.applepatches.extension.applemusic.quality;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Pure-Java floating-point DSP for Speed & Pitch presets:
 * <ul>
 *   <li>4-point Catmull-Rom cubic resampler for seamless, click-free linked speed+pitch
 *       (Nightcore, Slowed + Reverb, Daycore) across PCM 16-bit, 24-bit, 32-bit, and float.</li>
 *   <li>Dual-grain Hann-windowed pitch shifter when speed and pitch are unlinked.</li>
 *   <li>Stereo Schroeder reverb (4 parallel damped comb filters + 2 series all-pass diffusers).</li>
 * </ul>
 * Runs entirely on ExoPlayer's audio thread inside {@link SpeedPitchAudioProcessor}, avoiding
 * cross-thread {@code MediaClock.setPlaybackParameters} mutations on {@code SVAudioRendererV2}
 * which caused static distortion whenever speed differed from 1.0x.
 */
public final class SpeedPitchDsp {
    public static final int PRESET_NORMAL = 0;
    public static final int PRESET_NIGHTCORE = 1;
    public static final int PRESET_SLOWED_REVERB = 2;
    public static final int PRESET_DAYCORE = 3;
    public static final int PRESET_CUSTOM = 4;

    public static final float MIN_SPEED = 0.50f;
    public static final float MAX_SPEED = 2.00f;
    public static final float MIN_PITCH_ST = -12.0f;
    public static final float MAX_PITCH_ST = 12.0f;

    public static final int ENCODING_PCM_16BIT = 2;
    public static final int ENCODING_PCM_FLOAT = 4;
    public static final int ENCODING_PCM_24BIT = 0x20000000;
    public static final int ENCODING_PCM_32BIT = 0x30000000;

    // Classic Freeverb-inspired comb & all-pass delay times (milliseconds, stereo offset on R).
    private static final float[] COMB_MS_L = {25.3f, 26.9f, 28.9f, 30.7f};
    private static final float[] COMB_MS_R = {26.1f, 27.7f, 29.7f, 31.6f};
    private static final float[] ALLPASS_MS = {5.1f, 1.7f};
    private static final float COMB_FEEDBACK = 0.78f;
    private static final float COMB_DAMP = 0.28f;
    private static final float ALLPASS_GAIN = 0.50f;
    private static final float SOFT_CLIP_KNEE = 0.92f;
    private static final float SOFT_CLIP_HEAD = 0.08f;

    private static final int HIST_LEN = 4;
    private static final float GRAIN_MS = 45.0f;
    private static final int HANN_LUT_SIZE = 1024;
    private static final float[] HANN_LUT = buildHannLut();

    private static float[] buildHannLut() {
        float[] lut = new float[HANN_LUT_SIZE + 1];
        for (int i = 0; i < HANN_LUT_SIZE; i++) {
            lut[i] = 0.5f * (1f - (float) Math.cos(2.0 * Math.PI * i / HANN_LUT_SIZE));
        }
        lut[HANN_LUT_SIZE] = 0f;
        return lut;
    }

    private static float hannWindow(double phase) {
        double pos = phase * HANN_LUT_SIZE;
        int i0 = (int) pos;
        if (i0 < 0) i0 = 0;
        else if (i0 >= HANN_LUT_SIZE) i0 = HANN_LUT_SIZE - 1;
        float frac = (float) (pos - i0);
        float v0 = HANN_LUT[i0];
        return v0 + (HANN_LUT[i0 + 1] - v0) * frac;
    }

    public static final class Params {
        public final boolean enabled;
        public final int preset;
        public final float speed;
        public final float pitchSemitones;
        public final int reverbPercent;
        public final boolean linkSpeedPitch;

        public Params(boolean enabled, int preset, float speed, float pitchSemitones,
                      int reverbPercent, boolean linkSpeedPitch) {
            this.enabled = enabled;
            this.preset = preset;
            this.speed = clampSpeed(speed);
            this.pitchSemitones = clampPitch(pitchSemitones);
            this.reverbPercent = Math.max(0, Math.min(100, reverbPercent));
            this.linkSpeedPitch = linkSpeedPitch;
        }

        public static Params defaults() {
            return forPreset(false, PRESET_NORMAL);
        }

        public static Params forPreset(boolean enabled, int preset) {
            switch (preset) {
                case PRESET_NIGHTCORE:
                    return new Params(enabled, PRESET_NIGHTCORE, 1.25f, speedToSemitones(1.25f), 0, true);
                case PRESET_SLOWED_REVERB:
                    return new Params(enabled, PRESET_SLOWED_REVERB, 0.85f, speedToSemitones(0.85f), 45, true);
                case PRESET_DAYCORE:
                    return new Params(enabled, PRESET_DAYCORE, 0.82f, speedToSemitones(0.82f), 15, true);
                case PRESET_CUSTOM:
                    return new Params(enabled, PRESET_CUSTOM, 1.0f, 0f, 0, false);
                case PRESET_NORMAL:
                default:
                    return new Params(enabled, PRESET_NORMAL, 1.0f, 0f, 0, true);
            }
        }

        public float pitchRatio() {
            return semitonesToRatio(pitchSemitones);
        }

        public boolean hasSpeedOrPitchChange() {
            return enabled && (Math.abs(speed - 1.0f) >= 0.005f || Math.abs(pitchSemitones) >= 0.05f);
        }

        public boolean hasReverb() {
            return enabled && reverbPercent > 0;
        }

        public boolean isActive() {
            return hasSpeedOrPitchChange() || hasReverb();
        }

        public Params withEnabled(boolean v) {
            return new Params(v, preset, speed, pitchSemitones, reverbPercent, linkSpeedPitch);
        }

        public Params withSpeed(float nextSpeed) {
            float s = clampSpeed(nextSpeed);
            float p = linkSpeedPitch ? speedToSemitones(s) : pitchSemitones;
            return new Params(enabled, PRESET_CUSTOM, s, p, reverbPercent, linkSpeedPitch);
        }

        public Params withPitchSemitones(float nextPitch) {
            float p = clampPitch(nextPitch);
            float s = linkSpeedPitch ? clampSpeed(semitonesToRatio(p)) : speed;
            return new Params(enabled, PRESET_CUSTOM, s, p, reverbPercent, linkSpeedPitch);
        }

        public Params withReverbPercent(int nextReverb) {
            return new Params(enabled, PRESET_CUSTOM, speed, pitchSemitones, nextReverb, linkSpeedPitch);
        }

        public Params withLinkSpeedPitch(boolean link) {
            float p = link ? speedToSemitones(speed) : pitchSemitones;
            return new Params(enabled, preset, speed, p, reverbPercent, link);
        }
    }

    private static final class Comb {
        final float[] buf;
        int idx = 0;
        float lp = 0f;

        Comb(int size) {
            this.buf = new float[Math.max(16, size)];
        }

        void reset() {
            Arrays.fill(buf, 0f);
            idx = 0;
            lp = 0f;
        }

        float process(float x) {
            float y = buf[idx];
            lp = y * (1f - COMB_DAMP) + lp * COMB_DAMP;
            buf[idx] = softClip(x + lp * COMB_FEEDBACK);
            idx++;
            if (idx >= buf.length) idx = 0;
            return y;
        }
    }

    private static final class AllPass {
        final float[] buf;
        int idx = 0;

        AllPass(int size) {
            this.buf = new float[Math.max(8, size)];
        }

        void reset() {
            Arrays.fill(buf, 0f);
            idx = 0;
        }

        float process(float x) {
            float delayed = buf[idx];
            float out = -x + delayed;
            buf[idx] = softClip(x + delayed * ALLPASS_GAIN);
            idx++;
            if (idx >= buf.length) idx = 0;
            return out;
        }
    }

    // Reverb state
    private int allocatedSampleRate = -1;
    private Comb[] combsL;
    private Comb[] combsR;
    private AllPass[] allpassL;
    private AllPass[] allpassR;
    private float smoothWet = 0f;
    private boolean wetInitialized = false;

    // Resampler state (stores last 4 frames [-4, -3, -2, -1] before current chunk)
    private final float[] histL = new float[HIST_LEN];
    private final float[] histR = new float[HIST_LEN];
    private double readPos = 0.0;
    private boolean historyInitialized = false;

    // Unlinked dual-grain pitch shifter state
    private float[] psBufL;
    private float[] psBufR;
    private int psGrain = 0;
    private int psWrite = 0;
    private double psPhase = 0.0;
    private float outL = 0f;
    private float outR = 0f;

    private int lastInputFrames = 0;
    private int lastOutputFrames = 0;

    public int lastInputFrames() {
        return lastInputFrames;
    }

    public int lastOutputFrames() {
        return lastOutputFrames;
    }

    public static float speedToSemitones(float speed) {
        return clampPitch((float) (12.0 * Math.log(Math.max(0.1, speed)) / Math.log(2.0)));
    }

    public static float semitonesToRatio(float semitones) {
        return (float) Math.pow(2.0, semitones / 12.0);
    }

    public static float clampSpeed(float speed) {
        if (!Float.isFinite(speed)) return 1.0f;
        return Math.max(MIN_SPEED, Math.min(MAX_SPEED, speed));
    }

    public static float clampPitch(float st) {
        if (!Float.isFinite(st)) return 0f;
        return Math.max(MIN_PITCH_ST, Math.min(MAX_PITCH_ST, st));
    }

    public static boolean isSupportedFormat(int sampleRateHz, int channelCount, int encoding) {
        if (channelCount != 1 && channelCount != 2) return false;
        if (sampleRateHz < 8000 || sampleRateHz > 192000) return false;
        return encoding == ENCODING_PCM_16BIT
                || encoding == ENCODING_PCM_FLOAT
                || encoding == ENCODING_PCM_24BIT
                || encoding == ENCODING_PCM_32BIT;
    }

    private static int bytesPerSample(int encoding) {
        switch (encoding) {
            case ENCODING_PCM_16BIT: return 2;
            case ENCODING_PCM_24BIT: return 3;
            case ENCODING_PCM_FLOAT:
            case ENCODING_PCM_32BIT: return 4;
            default: return 0;
        }
    }

    public static int estimateOutputBytes(int inputBytes, int channelCount, int encoding, Params params) {
        if (inputBytes <= 0 || params == null || !params.isActive()) return 0;
        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        if (frameSize <= 0) return 0;
        int inputFrames = inputBytes / frameSize;
        if (inputFrames <= 0) return 0;
        if (Math.abs(params.speed - 1.0f) < 0.005f) {
            return inputFrames * frameSize;
        }
        int maxFrames = (int) Math.ceil(inputFrames / Math.max(MIN_SPEED, params.speed)) + 8;
        if (maxFrames < 1) maxFrames = 1;
        return maxFrames * frameSize;
    }

    private void ensureBuffers(int sampleRate) {
        if (allocatedSampleRate == sampleRate && combsL != null && psBufL != null) return;
        allocatedSampleRate = sampleRate;
        combsL = new Comb[COMB_MS_L.length];
        combsR = new Comb[COMB_MS_R.length];
        for (int i = 0; i < COMB_MS_L.length; i++) {
            combsL[i] = new Comb(Math.round(COMB_MS_L[i] * sampleRate / 1000f));
            combsR[i] = new Comb(Math.round(COMB_MS_R[i] * sampleRate / 1000f));
        }
        allpassL = new AllPass[ALLPASS_MS.length];
        allpassR = new AllPass[ALLPASS_MS.length];
        for (int i = 0; i < ALLPASS_MS.length; i++) {
            int sz = Math.round(ALLPASS_MS[i] * sampleRate / 1000f);
            allpassL[i] = new AllPass(sz);
            allpassR[i] = new AllPass(sz + 13);
        }
        int grain = Math.max(128, Math.round(GRAIN_MS * sampleRate / 1000f));
        if ((grain & 1) != 0) grain++;
        psGrain = grain;
        psBufL = new float[grain * 2];
        psBufR = new float[grain * 2];
        psWrite = 0;
        psPhase = 0.0;
    }

    public void flush() {
        if (combsL != null) {
            for (Comb c : combsL) c.reset();
            for (Comb c : combsR) c.reset();
        }
        if (allpassL != null) {
            for (AllPass a : allpassL) a.reset();
            for (AllPass a : allpassR) a.reset();
        }
        if (psBufL != null) {
            Arrays.fill(psBufL, 0f);
            Arrays.fill(psBufR, 0f);
            psWrite = 0;
            psPhase = 0.0;
        }
        Arrays.fill(histL, 0f);
        Arrays.fill(histR, 0f);
        readPos = 0.0;
        historyInitialized = false;
        wetInitialized = false;
    }

    public void reset() {
        flush();
        allocatedSampleRate = -1;
        combsL = null;
        combsR = null;
        allpassL = null;
        allpassR = null;
        psBufL = null;
        psBufR = null;
        psGrain = 0;
        smoothWet = 0f;
    }

    public boolean process(ByteBuffer input, ByteBuffer output, int sampleRateHz,
                           int channelCount, int encoding, Params params) {
        if (input == null || output == null || params == null || !params.isActive()) return false;
        if (!isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;

        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        int frameCount = input.remaining() / frameSize;
        if (frameCount <= 0) return false;
        int maxOutFrames = output.remaining() / frameSize;
        if (maxOutFrames <= 0) return false;

        ensureBuffers(sampleRateHz);

        boolean useResampler = Math.abs(params.speed - 1.0f) >= 0.005f;
        float speed = useResampler ? clampSpeed(params.speed) : 1.0f;
        float targetPitchRatio = params.linkSpeedPitch ? speed : params.pitchRatio();
        float residualPitch = targetPitchRatio / speed;
        boolean usePitchShift = Math.abs(residualPitch - 1.0f) >= 0.01f;
        if (usePitchShift) {
            residualPitch = Math.max(0.5f, Math.min(2.0f, residualPitch));
        }
        boolean useReverb = params.hasReverb();
        float targetWet = useReverb ? Math.max(0f, Math.min(0.65f, params.reverbPercent * 0.0065f)) : 0f;
        if (!wetInitialized) {
            smoothWet = targetWet;
            wetInitialized = true;
        }

        ByteOrder inOrder = input.order();
        ByteOrder outOrder = output.order();
        input.order(ByteOrder.LITTLE_ENDIAN);
        output.order(ByteOrder.LITTLE_ENDIAN);
        int inBase = input.position();
        int outBase = output.position();

        int outFrames = 0;
        try {
            if (useResampler) {
                if (!historyInitialized) {
                    float firstL = readSample(input, inBase, encoding);
                    float firstR = (channelCount == 2) ? readSample(input, inBase + bps, encoding) : firstL;
                    Arrays.fill(histL, firstL);
                    Arrays.fill(histR, firstR);
                    readPos = 0.0;
                    historyInitialized = true;
                }

                double estOut = Math.max(1.0, (frameCount - 2.0 - readPos) / speed);
                float wetStep = (float) ((targetWet - smoothWet) / estOut);
                float wet = smoothWet;

                double limit = frameCount - 2.0;
                while (readPos < limit && outFrames < maxOutFrames) {
                    int i = (int) Math.floor(readPos);
                    float frac = (float) (readPos - i);

                    float l0 = sampleAt(input, inBase, frameSize, bps, 0, frameCount, encoding, histL, i - 1);
                    float l1 = sampleAt(input, inBase, frameSize, bps, 0, frameCount, encoding, histL, i);
                    float l2 = sampleAt(input, inBase, frameSize, bps, 0, frameCount, encoding, histL, i + 1);
                    float l3 = sampleAt(input, inBase, frameSize, bps, 0, frameCount, encoding, histL, i + 2);
                    float l = cubicHermite(l0, l1, l2, l3, frac);

                    float r;
                    if (channelCount == 2) {
                        float r0 = sampleAt(input, inBase, frameSize, bps, 1, frameCount, encoding, histR, i - 1);
                        float r1 = sampleAt(input, inBase, frameSize, bps, 1, frameCount, encoding, histR, i);
                        float r2 = sampleAt(input, inBase, frameSize, bps, 1, frameCount, encoding, histR, i + 1);
                        float r3 = sampleAt(input, inBase, frameSize, bps, 1, frameCount, encoding, histR, i + 2);
                        r = cubicHermite(r0, r1, r2, r3, frac);
                    } else {
                        r = l;
                    }

                    if (usePitchShift) {
                        processPitchShift(l, r, residualPitch);
                        l = outL;
                        r = outR;
                    }
                    if (useReverb) {
                        wet += wetStep;
                        processReverb(l, r, wet);
                        l = outL;
                        r = outR;
                    }

                    int outOff = outBase + outFrames * frameSize;
                    writeSample(output, outOff, l, encoding);
                    if (channelCount == 2) {
                        writeSample(output, outOff + bps, r, encoding);
                    }
                    outFrames++;
                    readPos += speed;
                }

                readPos -= frameCount;
                // Clamp safety in case of extreme chunk discontinuities.
                if (readPos < -HIST_LEN) readPos = -2.0;
                updateHistory(input, inBase, frameSize, bps, frameCount, channelCount, encoding);
            } else {
                historyInitialized = false;
                readPos = 0.0;
                int frames = Math.min(frameCount, maxOutFrames);
                float wetStep = (targetWet - smoothWet) / frames;
                float wet = smoothWet;

                for (int f = 0; f < frames; f++) {
                    int inOff = inBase + f * frameSize;
                    int outOff = outBase + f * frameSize;
                    float l = readSample(input, inOff, encoding);
                    float r = (channelCount == 2) ? readSample(input, inOff + bps, encoding) : l;

                    if (usePitchShift) {
                        processPitchShift(l, r, residualPitch);
                        l = outL;
                        r = outR;
                    }
                    if (useReverb) {
                        wet += wetStep;
                        processReverb(l, r, wet);
                        l = outL;
                        r = outR;
                    }

                    writeSample(output, outOff, l, encoding);
                    if (channelCount == 2) {
                        writeSample(output, outOff + bps, r, encoding);
                    }
                }
                outFrames = frames;
            }

            smoothWet = targetWet;
            lastInputFrames = frameCount;
            lastOutputFrames = outFrames;
            int consumedBytes = frameCount * frameSize;
            int writtenBytes = outFrames * frameSize;
            input.position(inBase + consumedBytes);
            output.position(outBase + writtenBytes);
            return true;
        } finally {
            input.order(inOrder);
            output.order(outOrder);
        }
    }

    private void processPitchShift(float inL, float inR, float pitchRatio) {
        int bufLen = psBufL.length;
        psBufL[psWrite] = inL;
        psBufR[psWrite] = inR;

        double p0 = psPhase;
        double p1 = p0 + 0.5;
        if (p1 >= 1.0) p1 -= 1.0;

        float w0 = hannWindow(p0);
        float w1 = 1f - w0;

        double d0 = p0 * psGrain;
        double d1 = p1 * psGrain;

        float l0 = readRingLinear(psBufL, psWrite, d0, bufLen);
        float l1 = readRingLinear(psBufL, psWrite, d1, bufLen);
        float r0 = readRingLinear(psBufR, psWrite, d0, bufLen);
        float r1 = readRingLinear(psBufR, psWrite, d1, bufLen);

        psWrite++;
        if (psWrite >= bufLen) psWrite = 0;

        double phaseInc = (1.0 - pitchRatio) / psGrain;
        psPhase += phaseInc;
        while (psPhase >= 1.0) psPhase -= 1.0;
        while (psPhase < 0.0) psPhase += 1.0;

        outL = w0 * l0 + w1 * l1;
        outR = w0 * r0 + w1 * r1;
    }

    private static float readRingLinear(float[] buf, int writeIdx, double delay, int len) {
        double idx = writeIdx - delay;
        while (idx < 0.0) idx += len;
        while (idx >= len) idx -= len;
        int i0 = (int) idx;
        int i1 = i0 + 1;
        if (i1 >= len) i1 = 0;
        float frac = (float) (idx - i0);
        return buf[i0] + (buf[i1] - buf[i0]) * frac;
    }

    private void processReverb(float l, float r, float wet) {
        float mono = 0.5f * (l + r) * 0.25f;
        float revL = 0f;
        float revR = 0f;
        for (int i = 0; i < combsL.length; i++) {
            revL += combsL[i].process(mono);
            revR += combsR[i].process(mono);
        }
        for (int i = 0; i < allpassL.length; i++) {
            revL = allpassL[i].process(revL);
            revR = allpassR[i].process(revR);
        }
        float dryGain = 1.0f - wet * 0.28f;
        outL = l * dryGain + revL * wet;
        outR = r * dryGain + revR * wet;
    }

    private static float sampleAt(ByteBuffer in, int inBase, int frameSize, int bps, int ch,
                                  int frameCount, int encoding, float[] hist, int idx) {
        if (idx < 0) {
            int hIdx = HIST_LEN + idx;
            if (hIdx < 0) hIdx = 0;
            if (hIdx >= HIST_LEN) hIdx = HIST_LEN - 1;
            return hist[hIdx];
        }
        if (idx >= frameCount) idx = frameCount - 1;
        return readSample(in, inBase + idx * frameSize + ch * bps, encoding);
    }

    private void updateHistory(ByteBuffer in, int inBase, int frameSize, int bps,
                               int frameCount, int channelCount, int encoding) {
        if (frameCount >= HIST_LEN) {
            int start = frameCount - HIST_LEN;
            for (int k = 0; k < HIST_LEN; k++) {
                int off = inBase + (start + k) * frameSize;
                float l = readSample(in, off, encoding);
                histL[k] = l;
                histR[k] = (channelCount == 2) ? readSample(in, off + bps, encoding) : l;
            }
        } else {
            int keep = HIST_LEN - frameCount;
            System.arraycopy(histL, frameCount, histL, 0, keep);
            System.arraycopy(histR, frameCount, histR, 0, keep);
            for (int k = 0; k < frameCount; k++) {
                int off = inBase + k * frameSize;
                float l = readSample(in, off, encoding);
                histL[keep + k] = l;
                histR[keep + k] = (channelCount == 2) ? readSample(in, off + bps, encoding) : l;
            }
        }
    }

    private static float cubicHermite(float y0, float y1, float y2, float y3, float t) {
        float c0 = y1;
        float c1 = 0.5f * (y2 - y0);
        float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
        float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
        return ((c3 * t + c2) * t + c1) * t + c0;
    }

    private static float readSample(ByteBuffer buf, int offset, int encoding) {
        switch (encoding) {
            case ENCODING_PCM_16BIT:
                return buf.getShort(offset) / 32768.0f;
            case ENCODING_PCM_FLOAT: {
                float v = buf.getFloat(offset);
                return Float.isFinite(v) ? v : 0f;
            }
            case ENCODING_PCM_24BIT: {
                int b0 = buf.get(offset) & 0xFF;
                int b1 = buf.get(offset + 1) & 0xFF;
                int b2 = buf.get(offset + 2);
                return ((b2 << 16) | (b1 << 8) | b0) / 8388608.0f;
            }
            case ENCODING_PCM_32BIT:
                return (float) (buf.getInt(offset) / 2147483648.0);
            default:
                return 0f;
        }
    }

    private static void writeSample(ByteBuffer buf, int offset, float sample, int encoding) {
        float s = softClip(sample);
        switch (encoding) {
            case ENCODING_PCM_16BIT: {
                int v = Math.round(s * 32767.0f);
                if (v > 32767) v = 32767;
                if (v < -32768) v = -32768;
                buf.putShort(offset, (short) v);
                break;
            }
            case ENCODING_PCM_FLOAT:
                buf.putFloat(offset, s);
                break;
            case ENCODING_PCM_24BIT: {
                int v = Math.round(s * 8388607.0f);
                if (v > 8388607) v = 8388607;
                if (v < -8388608) v = -8388608;
                buf.put(offset, (byte) (v & 0xFF));
                buf.put(offset + 1, (byte) ((v >> 8) & 0xFF));
                buf.put(offset + 2, (byte) ((v >> 16) & 0xFF));
                break;
            }
            case ENCODING_PCM_32BIT: {
                long v = Math.round(s * 2147483647.0);
                if (v > Integer.MAX_VALUE) v = Integer.MAX_VALUE;
                if (v < Integer.MIN_VALUE) v = Integer.MIN_VALUE;
                buf.putInt(offset, (int) v);
                break;
            }
            default:
                break;
        }
    }

    public static float softClip(float x) {
        if (Float.isNaN(x) || Float.isInfinite(x)) return 0f;
        float abs = Math.abs(x);
        if (abs <= SOFT_CLIP_KNEE) return x;
        float excess = abs - SOFT_CLIP_KNEE;
        float compressed = SOFT_CLIP_KNEE + SOFT_CLIP_HEAD * (excess / (excess + SOFT_CLIP_HEAD));
        return x >= 0f ? Math.min(1f, compressed) : Math.max(-1f, -compressed);
    }
}

package app.applepatches.extension.applemusic.quality;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Pure-Java stereo Schroeder reverb DSP (4 parallel damped comb filters + 2 series all-pass
 * diffusers) paired with {@code PlaybackParameters(speed, pitch)} for Nightcore, Slowed + Reverb,
 * Daycore, and custom presets.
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

    private int allocatedSampleRate = -1;
    private Comb[] combsL;
    private Comb[] combsR;
    private AllPass[] allpassL;
    private AllPass[] allpassR;
    private float smoothWet = 0f;
    private boolean wetInitialized = false;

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

    private void ensureBuffers(int sampleRate) {
        if (allocatedSampleRate == sampleRate && combsL != null) return;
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
        wetInitialized = false;
    }

    public void reset() {
        flush();
        allocatedSampleRate = -1;
        combsL = null;
        combsR = null;
        allpassL = null;
        allpassR = null;
        smoothWet = 0f;
    }

    public boolean process(ByteBuffer input, ByteBuffer output, int sampleRateHz,
                           int channelCount, int encoding, Params params) {
        if (input == null || output == null || params == null || !params.hasReverb()) return false;
        if (!isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;

        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        int frameCount = input.remaining() / frameSize;
        if (frameCount <= 0) return false;

        ensureBuffers(sampleRateHz);

        float targetWet = Math.max(0f, Math.min(0.65f, params.reverbPercent * 0.0065f));
        if (!wetInitialized) {
            smoothWet = targetWet;
            wetInitialized = true;
        }
        float wetStep = (targetWet - smoothWet) / frameCount;
        float wet = smoothWet;

        ByteBuffer in = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer out = output.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int inBase = in.position();
        int outBase = out.position();

        for (int f = 0; f < frameCount; f++) {
            wet += wetStep;
            int inOff = inBase + f * frameSize;
            int outOff = outBase + f * frameSize;

            float l = readSample(in, inOff, encoding);
            float r = (channelCount == 2) ? readSample(in, inOff + bps, encoding) : l;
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
            float outL = l * dryGain + revL * wet;
            float outR = r * dryGain + revR * wet;

            writeSample(out, outOff, outL, encoding);
            if (channelCount == 2) {
                writeSample(out, outOff + bps, outR, encoding);
            }
        }

        smoothWet = targetWet;
        int totalBytes = frameCount * frameSize;
        input.position(input.position() + totalBytes);
        output.position(output.position() + totalBytes);
        return true;
    }

    private static float readSample(ByteBuffer buf, int offset, int encoding) {
        switch (encoding) {
            case ENCODING_PCM_16BIT:
                return buf.getShort(offset) / 32768.0f;
            case ENCODING_PCM_FLOAT: {
                float v = buf.getFloat(offset);
                return Float.isNaN(v) ? 0f : v;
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

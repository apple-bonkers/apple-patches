package app.applepatches.extension.applemusic.quality;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Pure-Java 10-band peaking EQ + preamp + bass/treble shelves using double-precision
 * Direct Form II Transposed biquads. Supports PCM 16-bit, 24-bit, 32-bit, and float (mono/stereo).
 */
public final class EqualizerDsp {
    public static final int BAND_COUNT = 10;
    public static final float MIN_GAIN_DB = -12.0f;
    public static final float MAX_GAIN_DB = 12.0f;
    public static final float DEFAULT_BAND_Q = 1.414f;
    public static final float BASS_SHELF_HZ = 80.0f;
    public static final float TREBLE_SHELF_HZ = 10000.0f;

    public static final int PRESET_FLAT = 0;
    public static final int PRESET_BASS_BOOST = 1;
    public static final int PRESET_VOCAL = 2;
    public static final int PRESET_ELECTRONIC = 3;
    public static final int PRESET_ROCK = 4;
    public static final int PRESET_ACOUSTIC = 5;
    public static final int PRESET_LATE_NIGHT = 6;
    public static final int PRESET_TREBLE_BOOST = 7;
    public static final int PRESET_AUTO_EQ = 8;
    public static final int PRESET_CUSTOM = 9;

    public static final int ENCODING_PCM_16BIT = 2;
    public static final int ENCODING_PCM_FLOAT = 4;
    public static final int ENCODING_PCM_24BIT = 0x20000000;
    public static final int ENCODING_PCM_32BIT = 0x30000000;

    private static final float SOFT_CLIP_KNEE = 0.95f;
    private static final float SOFT_CLIP_HEAD = 0.05f;

    public static final class Profile {
        public final int preset;
        public final float preampDb;
        public final float bassShelfDb;
        public final float trebleShelfDb;
        public final float[] freqs;
        public final float[] gainsDb;
        public final float[] qs;

        public Profile(int preset, float preampDb, float bassShelfDb, float trebleShelfDb,
                       float[] freqs, float[] gainsDb, float[] qs) {
            this.preset = preset;
            this.preampDb = clampDb(preampDb);
            this.bassShelfDb = clampDb(bassShelfDb);
            this.trebleShelfDb = clampDb(trebleShelfDb);
            this.freqs = copyAndSanitizeFreqs(freqs);
            this.gainsDb = copyAndSanitizeGains(gainsDb);
            this.qs = copyAndSanitizeQs(qs);
        }

        public static Profile flat() {
            return new Profile(PRESET_FLAT, 0f, 0f, 0f,
                    AutoEqParser.STANDARD_FREQS, new float[BAND_COUNT], defaultQs());
        }

        public static Profile forPreset(int preset) {
            float[] gains;
            float preamp = 0f;
            float bass = 0f;
            float treble = 0f;
            switch (preset) {
                case PRESET_BASS_BOOST:
                    gains = new float[]{5.0f, 4.5f, 3.5f, 1.5f, 0f, 0f, 0f, 0.5f, 1.0f, 1.0f};
                    preamp = -4.0f;
                    bass = 2.0f;
                    break;
                case PRESET_VOCAL:
                    gains = new float[]{-2.0f, -1.5f, -0.5f, 1.0f, 2.5f, 3.5f, 3.0f, 1.5f, 0f, -1.0f};
                    preamp = -2.5f;
                    break;
                case PRESET_ELECTRONIC:
                    gains = new float[]{4.5f, 3.5f, 1.5f, -0.5f, -1.5f, 0.5f, 1.5f, 3.0f, 4.0f, 3.5f};
                    preamp = -3.5f;
                    break;
                case PRESET_ROCK:
                    gains = new float[]{4.0f, 3.0f, 1.5f, 0f, -1.5f, -1.0f, 1.0f, 2.5f, 3.5f, 4.0f};
                    preamp = -3.0f;
                    break;
                case PRESET_ACOUSTIC:
                    gains = new float[]{2.0f, 1.5f, 1.0f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 2.0f, 1.0f};
                    preamp = -2.0f;
                    break;
                case PRESET_LATE_NIGHT:
                    gains = new float[]{-2.5f, -1.5f, 0f, 1.5f, 2.5f, 2.5f, 1.5f, 0f, -1.5f, -2.5f};
                    preamp = -1.5f;
                    break;
                case PRESET_TREBLE_BOOST:
                    gains = new float[]{0f, 0f, 0f, 0f, 0f, 1.0f, 2.0f, 3.5f, 4.5f, 5.0f};
                    preamp = -3.5f;
                    treble = 1.5f;
                    break;
                case PRESET_FLAT:
                default:
                    return flat();
            }
            return new Profile(preset, preamp, bass, treble,
                    AutoEqParser.STANDARD_FREQS, gains, defaultQs());
        }

        public Profile withPreamp(float db) {
            return new Profile(preset, db, bassShelfDb, trebleShelfDb, freqs, gainsDb, qs);
        }

        public Profile withBassShelf(float db) {
            return new Profile(PRESET_CUSTOM, preampDb, db, trebleShelfDb, freqs, gainsDb, qs);
        }

        public Profile withTrebleShelf(float db) {
            return new Profile(PRESET_CUSTOM, preampDb, bassShelfDb, db, freqs, gainsDb, qs);
        }

        public Profile withBandGain(int index, float db) {
            float[] next = Arrays.copyOf(gainsDb, BAND_COUNT);
            if (index >= 0 && index < BAND_COUNT) next[index] = clampDb(db);
            return new Profile(PRESET_CUSTOM, preampDb, bassShelfDb, trebleShelfDb, freqs, next, qs);
        }

        public boolean isUnity() {
            if (Math.abs(preampDb) > 0.05f || Math.abs(bassShelfDb) > 0.05f || Math.abs(trebleShelfDb) > 0.05f) {
                return false;
            }
            for (float g : gainsDb) {
                if (Math.abs(g) > 0.05f) return false;
            }
            return true;
        }

        private static float[] defaultQs() {
            float[] arr = new float[BAND_COUNT];
            Arrays.fill(arr, DEFAULT_BAND_Q);
            return arr;
        }

        private static float[] copyAndSanitizeFreqs(float[] src) {
            float[] out = Arrays.copyOf(AutoEqParser.STANDARD_FREQS, BAND_COUNT);
            if (src != null) {
                for (int i = 0; i < Math.min(BAND_COUNT, src.length); i++) {
                    if (Float.isFinite(src[i]) && src[i] >= 15f && src[i] <= 22000f) out[i] = src[i];
                }
            }
            return out;
        }

        private static float[] copyAndSanitizeGains(float[] src) {
            float[] out = new float[BAND_COUNT];
            if (src != null) {
                for (int i = 0; i < Math.min(BAND_COUNT, src.length); i++) {
                    out[i] = clampDb(src[i]);
                }
            }
            return out;
        }

        private static float[] copyAndSanitizeQs(float[] src) {
            float[] out = defaultQs();
            if (src != null) {
                for (int i = 0; i < Math.min(BAND_COUNT, src.length); i++) {
                    if (Float.isFinite(src[i])) out[i] = Math.max(0.2f, Math.min(12.0f, src[i]));
                }
            }
            return out;
        }
    }

    private static final class Biquad {
        double b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0;
        double z1 = 0.0, z2 = 0.0;
        boolean identity = true;

        void reset() {
            z1 = 0.0;
            z2 = 0.0;
        }

        void copyCoeffsFrom(Biquad other) {
            this.b0 = other.b0;
            this.b1 = other.b1;
            this.b2 = other.b2;
            this.a1 = other.a1;
            this.a2 = other.a2;
            this.identity = other.identity;
            if (this.identity) {
                z1 = 0.0;
                z2 = 0.0;
            }
        }

        void setIdentity() {
            b0 = 1.0; b1 = 0.0; b2 = 0.0; a1 = 0.0; a2 = 0.0;
            z1 = 0.0; z2 = 0.0;
            identity = true;
        }

        void setPeaking(double sampleRate, double fcHz, double q, double gainDb) {
            if (Math.abs(gainDb) < 0.05) {
                setIdentity();
                return;
            }
            identity = false;
            double fc = Math.max(15.0, Math.min(sampleRate * 0.45, fcHz));
            double a = Math.pow(10.0, gainDb / 40.0);
            double w0 = 2.0 * Math.PI * fc / sampleRate;
            double cosW = Math.cos(w0);
            double alpha = Math.sin(w0) / (2.0 * Math.max(0.2, q));
            double a0 = 1.0 + alpha / a;
            b0 = (1.0 + alpha * a) / a0;
            b1 = (-2.0 * cosW) / a0;
            b2 = (1.0 - alpha * a) / a0;
            a1 = (-2.0 * cosW) / a0;
            a2 = (1.0 - alpha / a) / a0;
        }

        void setShelf(double sampleRate, double fcHz, double gainDb, boolean highShelf) {
            if (Math.abs(gainDb) < 0.05) {
                setIdentity();
                return;
            }
            identity = false;
            double fc = Math.max(20.0, Math.min(sampleRate * 0.45, fcHz));
            double a = Math.pow(10.0, gainDb / 40.0);
            double w0 = 2.0 * Math.PI * fc / sampleRate;
            double cosW = Math.cos(w0);
            double alpha = Math.sin(w0) / 2.0 * Math.sqrt(2.0);
            double twoSqrtAAlpha = 2.0 * Math.sqrt(a) * alpha;
            double a0;
            if (!highShelf) {
                a0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha;
                b0 = (a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha)) / a0;
                b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)) / a0;
                b2 = (a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha)) / a0;
                a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW)) / a0;
                a2 = ((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha) / a0;
            } else {
                a0 = (a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha;
                b0 = (a * ((a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha)) / a0;
                b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)) / a0;
                b2 = (a * ((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha)) / a0;
                a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW)) / a0;
                a2 = ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha) / a0;
            }
        }

        float process(float x) {
            double out = b0 * x + z1;
            z1 = b1 * x - a1 * out + z2;
            z2 = b2 * x - a2 * out;
            return (float) out;
        }
    }

    private final Biquad lowShelfL = new Biquad();
    private final Biquad lowShelfR = new Biquad();
    private final Biquad highShelfL = new Biquad();
    private final Biquad highShelfR = new Biquad();
    private final Biquad[] bandsL = new Biquad[BAND_COUNT];
    private final Biquad[] bandsR = new Biquad[BAND_COUNT];
    private final Biquad[] activeL = new Biquad[BAND_COUNT + 2];
    private final Biquad[] activeR = new Biquad[BAND_COUNT + 2];
    private int activeCount = 0;

    private int lastSampleRate = -1;
    private Profile lastProfile;
    private float cachedTargetPreamp = 1.0f;
    private float smoothPreamp = 1.0f;
    private boolean preampInitialized = false;

    public EqualizerDsp() {
        for (int i = 0; i < BAND_COUNT; i++) {
            bandsL[i] = new Biquad();
            bandsR[i] = new Biquad();
        }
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

    public void flush() {
        lowShelfL.reset(); lowShelfR.reset();
        highShelfL.reset(); highShelfR.reset();
        for (int i = 0; i < BAND_COUNT; i++) {
            bandsL[i].reset();
            bandsR[i].reset();
        }
    }

    public void reset() {
        flush();
        lastSampleRate = -1;
        lastProfile = null;
        cachedTargetPreamp = 1.0f;
        smoothPreamp = 1.0f;
        preampInitialized = false;
    }

    public boolean process(ByteBuffer input, ByteBuffer output, int sampleRateHz,
                           int channelCount, int encoding, Profile profile) {
        if (input == null || output == null || profile == null) return false;
        if (!isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;

        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        int frameCount = input.remaining() / frameSize;
        if (frameCount <= 0) return false;

        if (lastSampleRate != sampleRateHz) {
            flush();
            lastSampleRate = sampleRateHz;
            lastProfile = null;
        }
        if (lastProfile != profile) {
            updateCoefficients(sampleRateHz, profile);
            lastProfile = profile;
        }

        float targetPreamp = cachedTargetPreamp;
        if (!preampInitialized) {
            smoothPreamp = targetPreamp;
            preampInitialized = true;
        }
        float preampStep = (targetPreamp - smoothPreamp) / frameCount;
        float preamp = smoothPreamp;

        ByteOrder inOrder = input.order();
        ByteOrder outOrder = output.order();
        input.order(ByteOrder.LITTLE_ENDIAN);
        output.order(ByteOrder.LITTLE_ENDIAN);
        int inBase = input.position();
        int outBase = output.position();
        int count = activeCount;
        try {
            for (int f = 0; f < frameCount; f++) {
                preamp += preampStep;
                int inOff = inBase + f * frameSize;
                int outOff = outBase + f * frameSize;

                float l = readSample(input, inOff, encoding) * preamp;
                float r = (channelCount == 2) ? readSample(input, inOff + bps, encoding) * preamp : l;

                for (int i = 0; i < count; i++) l = activeL[i].process(l);

                if (channelCount == 2) {
                    for (int i = 0; i < count; i++) r = activeR[i].process(r);
                } else {
                    r = l;
                }

                writeSample(output, outOff, l, encoding);
                if (channelCount == 2) {
                    writeSample(output, outOff + bps, r, encoding);
                }
            }

            smoothPreamp = targetPreamp;
            int totalBytes = frameCount * frameSize;
            input.position(inBase + totalBytes);
            output.position(outBase + totalBytes);
            return true;
        } finally {
            input.order(inOrder);
            output.order(outOrder);
        }
    }

    private void updateCoefficients(int sampleRate, Profile p) {
        lowShelfL.setShelf(sampleRate, BASS_SHELF_HZ, p.bassShelfDb, false);
        lowShelfR.copyCoeffsFrom(lowShelfL);
        highShelfL.setShelf(sampleRate, TREBLE_SHELF_HZ, p.trebleShelfDb, true);
        highShelfR.copyCoeffsFrom(highShelfL);
        int count = 0;
        if (!lowShelfL.identity) {
            activeL[count] = lowShelfL;
            activeR[count] = lowShelfR;
            count++;
        }
        for (int i = 0; i < BAND_COUNT; i++) {
            bandsL[i].setPeaking(sampleRate, p.freqs[i], p.qs[i], p.gainsDb[i]);
            bandsR[i].copyCoeffsFrom(bandsL[i]);
            if (!bandsL[i].identity) {
                activeL[count] = bandsL[i];
                activeR[count] = bandsR[i];
                count++;
            }
        }
        if (!highShelfL.identity) {
            activeL[count] = highShelfL;
            activeR[count] = highShelfR;
            count++;
        }
        activeCount = count;
        cachedTargetPreamp = (float) Math.pow(10.0, p.preampDb / 20.0);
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

    public static float clampDb(float db) {
        if (!Float.isFinite(db)) return 0f;
        return Math.max(MIN_GAIN_DB, Math.min(MAX_GAIN_DB, db));
    }
}

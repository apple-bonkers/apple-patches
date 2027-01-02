package app.applepatches.extension.applemusic.quality;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Pure-Java, Android-independent spatial audio DSP engine supporting:
 * <ul>
 *   <li>{@link #MODE_OFF}: bit-exact passthrough.</li>
 *   <li>{@link #MODE_OS_SPATIALIZER}: passes audio to Android's Spatializer / Samsung Dolby Atmos.</li>
 *   <li>{@link #MODE_CLEAN_STEREO}: bypasses OS spatializers without adding DSP.</li>
 *   <li>{@link #MODE_CROSSFEED}: Bauer/BS2B-inspired natural stage crossfeed (great for Sennheiser HD / Momentum).</li>
 *   <li>{@link #MODE_STEREO_UPMIX}: Mid/Side ambient extraction with Haas delays and early reflections (360° stage).</li>
 *   <li>{@link #MODE_BINAURAL_ATMOS}: Multichannel PCM (5.1 / 7.1 / 5.1.4 / 7.1.4) to stereo binaural renderer
 *       with parametric ITD, head-shadow low-pass ILD, elevation pinna cues, and live yaw/pitch/roll head tracking.</li>
 * </ul>
 * <p>Unit-tested directly in {@code :extensions:extension:test} without an Android emulator.</p>
 */
public final class SpatialDsp {
    public static final int MODE_OFF = 0;
    public static final int MODE_OS_SPATIALIZER = 1;
    public static final int MODE_CLEAN_STEREO = 2;
    public static final int MODE_CROSSFEED = 3;
    public static final int MODE_STEREO_UPMIX = 4;
    public static final int MODE_BINAURAL_ATMOS = 5;

    public static final int DEFAULT_WIDTH = 65;      // 0..100
    public static final int DEFAULT_CROSSFEED = 50;  // 0..100
    public static final int DEFAULT_AMBIANCE = 40;   // 0..100

    private static final float SPEED_OF_SOUND = 343.0f;
    private static final float HEAD_RADIUS_M = 0.0875f;
    private static final float TWO_PI = (float) (2.0 * Math.PI);
    private static final float SOFT_LIMIT_THRESHOLD = 0.88f;
    private static final float MAX_DELAY_MS = 38.0f;
    private static final float MAX_ITD_MS = 1.0f;

    // Virtual speaker azimuths (radians, 0 = front, + = left, - = right) and elevations (radians).
    private static final float[][] LAYOUT_6CH = {
            deg(30f, 0f), deg(-30f, 0f), deg(0f, 0f), null, deg(110f, 0f), deg(-110f, 0f)
    };
    private static final float[][] LAYOUT_8CH = {
            deg(30f, 0f), deg(-30f, 0f), deg(0f, 0f), null,
            deg(110f, 0f), deg(-110f, 0f), deg(145f, 0f), deg(-145f, 0f)
    };
    private static final float[][] LAYOUT_10CH = {
            deg(30f, 0f), deg(-30f, 0f), deg(0f, 0f), null,
            deg(110f, 0f), deg(-110f, 0f),
            deg(45f, 45f), deg(-45f, 45f), deg(135f, 45f), deg(-135f, 45f)
    };
    private static final float[][] LAYOUT_12CH = {
            deg(30f, 0f), deg(-30f, 0f), deg(0f, 0f), null,
            deg(110f, 0f), deg(-110f, 0f), deg(145f, 0f), deg(-145f, 0f),
            deg(45f, 45f), deg(-45f, 45f), deg(135f, 45f), deg(-135f, 45f)
    };

    private static float[] deg(float azimuthDeg, float elevationDeg) {
        float az = (float) Math.toRadians(azimuthDeg);
        float el = (float) Math.toRadians(elevationDeg);
        float cosEl = (float) Math.cos(el);
        return new float[]{
                (float) (Math.sin(az) * cosEl),  // +left (x)
                (float) (Math.cos(az) * cosEl),  // +front (y)
                (float) Math.sin(el)             // +up (z)
        };
    }

    public static final class Params {
        public final int mode;
        public final int widthPercent;
        public final int crossfeedPercent;
        public final int ambiancePercent;
        public final boolean headTrackingEnabled;

        public Params(int mode, int widthPercent, int crossfeedPercent, int ambiancePercent, boolean headTrackingEnabled) {
            this.mode = clampMode(mode);
            this.widthPercent = clampPercent(widthPercent);
            this.crossfeedPercent = clampPercent(crossfeedPercent);
            this.ambiancePercent = clampPercent(ambiancePercent);
            this.headTrackingEnabled = headTrackingEnabled;
        }

        public static Params defaults() {
            return new Params(MODE_OFF, DEFAULT_WIDTH, DEFAULT_CROSSFEED, DEFAULT_AMBIANCE, true);
        }

        public boolean usesBuiltInDsp() {
            return mode == MODE_CROSSFEED || mode == MODE_STEREO_UPMIX || mode == MODE_BINAURAL_ATMOS;
        }
    }

    private static int clampMode(int mode) {
        return (mode >= MODE_OFF && mode <= MODE_BINAURAL_ATMOS) ? mode : MODE_OFF;
    }

    private static int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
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
        return sampleRateHz >= 24000 && sampleRateHz <= 192000;
    }

    public static boolean isSupportedChannelCount(int mode, int channelCount) {
        if (mode == MODE_CROSSFEED || mode == MODE_STEREO_UPMIX) {
            return channelCount == 2;
        }
        if (mode == MODE_BINAURAL_ATMOS) {
            return channelCount == 6 || channelCount == 8 || channelCount == 10 || channelCount == 12;
        }
        return false;
    }

    public static boolean willDownmixToStereo(int mode, int inputChannels) {
        return mode == MODE_BINAURAL_ATMOS && isSupportedChannelCount(mode, inputChannels);
    }

    public static int outputChannelCount(int mode, int inputChannels) {
        return willDownmixToStereo(mode, inputChannels) ? 2 : inputChannels;
    }

    private int sampleRate;
    private int inputChannels;
    private int delayMask;
    private int delaySize;
    private int writePos;

    // Crossfeed state (2 channels: 0=L, 1=R)
    private float cfLpL, cfLpR;
    private float[] cfDelayL = new float[0];
    private float[] cfDelayR = new float[0];
    private int cfDelayMask;
    private int cfWritePos;

    // Stereo-to-360 upmix state (Haas ambient delays + early reflections + gentle air filter)
    private float[] upmixDelayL = new float[0];
    private float[] upmixDelayR = new float[0];
    private float upmixLpState;
    private float upmixHpL, upmixHpR;

    // Multichannel binaural delay lines & one-pole head-shadow low-pass filters per channel
    private float[][] binDelay = new float[0][];
    private float[] binLpL = new float[0];
    private float[] binLpR = new float[0];
    private float[] binPinnaPrev = new float[0];
    private float[] binPinnaState = new float[0];
    private float[] binEnvL = new float[0];
    private float[] binEnvR = new float[0];
    private int binDelayMask;
    private int binWritePos;

    // Live head orientation (radians: yaw +left, pitch +up, roll +tilt right)
    private volatile float headYaw;
    private volatile float headPitch;
    private volatile float headRoll;

    // Reusable per-channel binaural parameters & cache key
    private float[] binGainL = new float[0];
    private float[] binGainR = new float[0];
    private int[] binDelayL = new int[0];
    private int[] binDelayR = new int[0];
    private float[] binAlphaL = new float[0];
    private float[] binAlphaR = new float[0];
    private float[] binPinnaBoost = new float[0];
    private boolean binCoeffsValid;
    private float lastBinYaw;
    private float lastBinPitch;
    private float lastBinRoll;
    private int lastBinWidthPercent;
    private int lastBinAmbiancePercent;
    private boolean lastBinHeadTracking;
    private int lastBinChannels;
    private int lastBinSampleRate;
    private float cachedAmbAlpha;
    private float cachedAmbGain;
    private int cachedAmbDelayL;
    private int cachedAmbDelayR;

    public synchronized void configure(int sampleRateHz, int channelCount) {
        this.sampleRate = sampleRateHz;
        this.inputChannels = channelCount;

        int maxUpmixSamples = Math.max(64, (int) Math.ceil(sampleRateHz * (MAX_DELAY_MS / 1000.0f)));
        delaySize = nextPowerOfTwo(maxUpmixSamples);
        delayMask = delaySize - 1;
        upmixDelayL = new float[delaySize];
        upmixDelayR = new float[delaySize];

        int maxCfSamples = Math.max(32, (int) Math.ceil(sampleRateHz * 0.002f));
        int cfSize = nextPowerOfTwo(maxCfSamples);
        cfDelayMask = cfSize - 1;
        cfDelayL = new float[cfSize];
        cfDelayR = new float[cfSize];

        int maxItdSamples = Math.max(32, (int) Math.ceil(sampleRateHz * (MAX_ITD_MS / 1000.0f)) + 8);
        int binSize = nextPowerOfTwo(maxItdSamples);
        binDelayMask = binSize - 1;
        int ch = Math.max(1, channelCount);
        binDelay = new float[ch][binSize];
        binLpL = new float[ch];
        binLpR = new float[ch];
        binPinnaPrev = new float[ch];
        binPinnaState = new float[ch];
        binEnvL = new float[ch];
        binEnvR = new float[ch];

        binGainL = new float[ch];
        binGainR = new float[ch];
        binDelayL = new int[ch];
        binDelayR = new int[ch];
        binAlphaL = new float[ch];
        binAlphaR = new float[ch];
        binPinnaBoost = new float[ch];
        binCoeffsValid = false;
        reset();
    }

    public synchronized void reset() {
        writePos = 0;
        cfWritePos = 0;
        binWritePos = 0;
        cfLpL = 0f;
        cfLpR = 0f;
        upmixLpState = 0f;
        upmixHpL = 0f;
        upmixHpR = 0f;
        java.util.Arrays.fill(upmixDelayL, 0f);
        java.util.Arrays.fill(upmixDelayR, 0f);
        java.util.Arrays.fill(cfDelayL, 0f);
        java.util.Arrays.fill(cfDelayR, 0f);
        for (float[] line : binDelay) {
            java.util.Arrays.fill(line, 0f);
        }
        java.util.Arrays.fill(binLpL, 0f);
        java.util.Arrays.fill(binLpR, 0f);
        java.util.Arrays.fill(binPinnaPrev, 0f);
        java.util.Arrays.fill(binPinnaState, 0f);
        java.util.Arrays.fill(binEnvL, 0f);
        java.util.Arrays.fill(binEnvR, 0f);
        binCoeffsValid = false;
    }

    public void setHeadOrientation(float yawRad, float pitchRad, float rollRad) {
        if (Float.isFinite(yawRad)) this.headYaw = yawRad;
        if (Float.isFinite(pitchRad)) this.headPitch = pitchRad;
        if (Float.isFinite(rollRad)) this.headRoll = rollRad;
    }

    public void clearHeadOrientation() {
        this.headYaw = 0f;
        this.headPitch = 0f;
        this.headRoll = 0f;
    }

    /**
     * Processes {@code input} according to {@code params} and writes interleaved PCM into {@code output}.
     * Returns {@code false} if the format/mode should be passed through unmodified.
     */
    public boolean process(
            ByteBuffer input,
            ByteBuffer output,
            int sampleRateHz,
            int channelCount,
            int encoding,
            Params params) {
        if (input == null || output == null || params == null || !params.usesBuiltInDsp()) {
            return false;
        }
        if (!isSupportedEncoding(encoding) || !isSupportedSampleRate(sampleRateHz)
                || !isSupportedChannelCount(params.mode, channelCount)) {
            return false;
        }
        int bps = bytesPerSample(encoding);
        int inFrameBytes = bps * channelCount;
        int remaining = input.remaining();
        int frames = remaining / inFrameBytes;
        if (frames <= 0) return false;

        int outChannels = outputChannelCount(params.mode, channelCount);
        int outBytes = frames * outChannels * bps;
        if (output.remaining() < outBytes) return false;

        if (sampleRate != sampleRateHz || inputChannels != channelCount) {
            configure(sampleRateHz, channelCount);
        }

        ByteOrder inOrder = input.order();
        ByteOrder outOrder = output.order();
        input.order(ByteOrder.LITTLE_ENDIAN);
        output.order(ByteOrder.LITTLE_ENDIAN);
        try {
            switch (params.mode) {
                case MODE_CROSSFEED:
                    processCrossfeed(input, output, frames, encoding, params);
                    break;
                case MODE_STEREO_UPMIX:
                    processStereoUpmix(input, output, frames, encoding, params);
                    break;
                case MODE_BINAURAL_ATMOS:
                    processBinauralMultichannel(input, output, frames, channelCount, encoding, params);
                    break;
                default:
                    return false;
            }
            return true;
        } finally {
            input.order(inOrder);
            output.order(outOrder);
        }
    }

    private void processCrossfeed(ByteBuffer in, ByteBuffer out, int frames, int encoding, Params params) {
        float amount = params.crossfeedPercent / 100.0f;
        float width = params.widthPercent / 100.0f;
        // Bauer/BS2B-style: ~700 Hz crossfeed low-pass, ~0.27 ms ITD delay, gentle dry/wet balance.
        float cutoffHz = 650.0f + (1.0f - amount) * 120.0f;
        float lpAlpha = onePoleAlpha(cutoffHz, sampleRate);
        float delaySamplesF = Math.min(cfDelayMask - 1, Math.max(1f, sampleRate * 0.00027f));
        int delaySamples = Math.round(delaySamplesF);
        float crossGain = 0.08f + amount * 0.30f;  // up to ~-8.4 dB crossfeed
        float directGain = 1.0f - crossGain * 0.45f;
        float widthGain = 0.85f + width * 0.30f;

        for (int i = 0; i < frames; i++) {
            float l = readSample(in, encoding);
            float r = readSample(in, encoding);

            cfDelayL[cfWritePos] = l;
            cfDelayR[cfWritePos] = r;
            int readIdx = (cfWritePos - delaySamples) & cfDelayMask;
            float dl = cfDelayL[readIdx];
            float dr = cfDelayR[readIdx];
            cfWritePos = (cfWritePos + 1) & cfDelayMask;

            cfLpL += lpAlpha * (dl - cfLpL);
            cfLpR += lpAlpha * (dr - cfLpR);

            float outL = l * directGain + cfLpR * crossGain;
            float outR = r * directGain + cfLpL * crossGain;

            // Gentle M/S width trim so open-back headphones preserve crisp imaging.
            float mid = 0.5f * (outL + outR);
            float side = 0.5f * (outL - outR) * widthGain;
            writeSample(out, softLimit(mid + side), encoding);
            writeSample(out, softLimit(mid - side), encoding);
        }
    }

    private void processStereoUpmix(ByteBuffer in, ByteBuffer out, int frames, int encoding, Params params) {
        float width = params.widthPercent / 100.0f;
        float ambiance = params.ambiancePercent / 100.0f;
        float cross = params.crossfeedPercent / 100.0f;

        int haasL = Math.min(delayMask - 1, Math.max(8, Math.round(sampleRate * (0.011f + ambiance * 0.006f))));
        int haasR = Math.min(delayMask - 1, Math.max(12, Math.round(sampleRate * (0.017f + ambiance * 0.009f))));
        int earlyL = Math.min(delayMask - 1, Math.max(16, Math.round(sampleRate * 0.029f)));
        int earlyR = Math.min(delayMask - 1, Math.max(20, Math.round(sampleRate * 0.034f)));

        float ambLpAlpha = onePoleAlpha(3400.0f - ambiance * 600.0f, sampleRate);
        float hpAlpha = onePoleAlpha(180.0f, sampleRate);
        float sideScale = 0.85f + width * 0.65f;
        float ambGain = ambiance * 0.24f;
        float crossGain = cross * 0.14f;
        // Preserve headroom when widening/adding reflections.
        float masterTrim = 0.86f - ambiance * 0.06f;

        for (int i = 0; i < frames; i++) {
            float l = readSample(in, encoding);
            float r = readSample(in, encoding);

            // Mid/Side keeps lead vocals anchored cleanly in the center.
            float mid = 0.5f * (l + r);
            float side = 0.5f * (l - r);

            // High-pass ambient side feed so bass stays tight and centered.
            upmixLpState += ambLpAlpha * (side - upmixLpState);
            float ambSource = upmixLpState;

            upmixDelayL[writePos] = ambSource;
            upmixDelayR[writePos] = -ambSource;

            float dL = upmixDelayL[(writePos - haasL) & delayMask];
            float dR = upmixDelayR[(writePos - haasR) & delayMask];
            float eL = upmixDelayL[(writePos - earlyL) & delayMask] * 0.45f;
            float eR = upmixDelayR[(writePos - earlyR) & delayMask] * 0.45f;
            writePos = (writePos + 1) & delayMask;

            // Remove sub-180 Hz rumble from delayed ambient taps.
            upmixHpL += hpAlpha * (dL + eL - upmixHpL);
            upmixHpR += hpAlpha * (dR + eR - upmixHpR);
            float ambientL = (dL + eL - upmixHpL) * ambGain;
            float ambientR = (dR + eR - upmixHpR) * ambGain;

            float wideL = mid + side * sideScale;
            float wideR = mid - side * sideScale;

            float outL = (wideL + ambientL + wideR * crossGain) * masterTrim;
            float outR = (wideR + ambientR + wideL * crossGain) * masterTrim;

            writeSample(out, softLimit(outL), encoding);
            writeSample(out, softLimit(outR), encoding);
        }
    }

    private void processBinauralMultichannel(
            ByteBuffer in,
            ByteBuffer out,
            int frames,
            int channels,
            int encoding,
            Params params) {
        float[][] layout;
        switch (channels) {
            case 6:
                layout = LAYOUT_6CH;
                break;
            case 8:
                layout = LAYOUT_8CH;
                break;
            case 10:
                layout = LAYOUT_10CH;
                break;
            case 12:
                layout = LAYOUT_12CH;
                break;
            default:
                layout = LAYOUT_6CH;
                break;
        }

        float yaw = params.headTrackingEnabled ? headYaw : 0f;
        float pitch = params.headTrackingEnabled ? headPitch : 0f;
        float roll = params.headTrackingEnabled ? headRoll : 0f;

        float[] gainL = binGainL;
        float[] gainR = binGainR;
        int[] delayL = binDelayL;
        int[] delayR = binDelayR;
        float[] alphaL = binAlphaL;
        float[] alphaR = binAlphaR;
        float[] pinnaBoost = binPinnaBoost;

        if (!binCoeffsValid
                || lastBinChannels != channels
                || lastBinSampleRate != sampleRate
                || lastBinWidthPercent != params.widthPercent
                || lastBinAmbiancePercent != params.ambiancePercent
                || lastBinHeadTracking != params.headTrackingEnabled
                || lastBinYaw != yaw
                || lastBinPitch != pitch
                || lastBinRoll != roll) {
            float width = params.widthPercent / 100.0f;
            float ambiance = params.ambiancePercent / 100.0f;

            float cosY = (float) Math.cos(-yaw);
            float sinY = (float) Math.sin(-yaw);
            float cosP = (float) Math.cos(-pitch);
            float sinP = (float) Math.sin(-pitch);
            float cosR = (float) Math.cos(-roll);
            float sinR = (float) Math.sin(-roll);

            float headScale = 0.72f + width * 0.48f;
            float normScale = channels >= 10 ? 0.30f : 0.36f;

            for (int ch = 0; ch < channels; ch++) {
                float[] dir = layout[ch];
                if (dir == null) {
                    // LFE channel: gentle centered mono weight without ITD coloration.
                    delayL[ch] = 0;
                    delayR[ch] = 0;
                    gainL[ch] = 0.25f * normScale;
                    gainR[ch] = 0.25f * normScale;
                    alphaL[ch] = 1.0f;
                    alphaR[ch] = 1.0f;
                    pinnaBoost[ch] = 0f;
                    continue;
                }
                // Rotate virtual speaker position inverse to head orientation (+x = left, +y = front).
                float x0 = dir[0] * cosY + dir[1] * sinY;
                float y0 = -dir[0] * sinY + dir[1] * cosY;
                float z0 = dir[2];

                float y1 = y0 * cosP - z0 * sinP;
                float z1 = y0 * sinP + z0 * cosP;
                float x2 = x0 * cosR - z1 * sinR;
                float z2 = x0 * sinR + z1 * cosR;

                // Lateral coordinate x2 in [-1, +1] (+left, -right).
                float lat = Math.max(-1f, Math.min(1f, x2 * headScale));
                float azAbs = (float) Math.abs(Math.atan2(lat, Math.max(0.01f, Math.abs(y1))));
                // Woodworth spherical head ITD formula (in seconds).
                float itdSec = (HEAD_RADIUS_M / SPEED_OF_SOUND) * (azAbs + (float) Math.sin(azAbs));
                int itdSamples = Math.min(binDelayMask - 2, Math.max(0, Math.round(itdSec * sampleRate)));

                if (lat >= 0f) {
                    delayL[ch] = 0;
                    delayR[ch] = itdSamples;
                    // Ipsilateral brighter, contralateral shadowed.
                    gainL[ch] = (0.78f + 0.34f * lat) * normScale;
                    gainR[ch] = (0.78f - 0.32f * lat) * normScale;
                    alphaL[ch] = 1.0f;
                    alphaR[ch] = onePoleAlpha(9500.0f - lat * 7200.0f, sampleRate);
                } else {
                    float rLat = -lat;
                    delayL[ch] = itdSamples;
                    delayR[ch] = 0;
                    gainL[ch] = (0.78f - 0.32f * rLat) * normScale;
                    gainR[ch] = (0.78f + 0.34f * rLat) * normScale;
                    alphaL[ch] = onePoleAlpha(9500.0f - rLat * 7200.0f, sampleRate);
                    alphaR[ch] = 1.0f;
                }
                // Subtle front/back & height pinna cue (presence air for elevated channels, softer rear).
                float rearAtten = y1 < 0f ? (1.0f + y1 * 0.14f) : 1.0f;
                gainL[ch] *= rearAtten;
                gainR[ch] *= rearAtten;
                pinnaBoost[ch] = z2 > 0.1f ? (z2 * 0.18f) : 0f;
            }

            cachedAmbAlpha = onePoleAlpha(2800.0f, sampleRate);
            cachedAmbGain = ambiance * 0.10f;
            cachedAmbDelayL = Math.min(delayMask - 1, Math.max(12, Math.round(sampleRate * 0.019f)));
            cachedAmbDelayR = Math.min(delayMask - 1, Math.max(16, Math.round(sampleRate * 0.025f)));

            lastBinChannels = channels;
            lastBinSampleRate = sampleRate;
            lastBinWidthPercent = params.widthPercent;
            lastBinAmbiancePercent = params.ambiancePercent;
            lastBinHeadTracking = params.headTrackingEnabled;
            lastBinYaw = yaw;
            lastBinPitch = pitch;
            lastBinRoll = roll;
            binCoeffsValid = true;
        }

        float ambAlpha = cachedAmbAlpha;
        float ambGain = cachedAmbGain;
        int ambDelayL = cachedAmbDelayL;
        int ambDelayR = cachedAmbDelayR;

        for (int f = 0; f < frames; f++) {
            float sumL = 0f;
            float sumR = 0f;
            float ambFeed = 0f;

            for (int ch = 0; ch < channels; ch++) {
                float s = readSample(in, encoding);
                float[] line = binDelay[ch];
                line[binWritePos] = s;

                float dl = line[(binWritePos - delayL[ch]) & binDelayMask];
                float dr = line[(binWritePos - delayR[ch]) & binDelayMask];

                // Apply contralateral head-shadow low-pass filter smoothly.
                binLpL[ch] += alphaL[ch] * (dl - binLpL[ch]);
                binLpR[ch] += alphaR[ch] * (dr - binLpR[ch]);

                // Gentle high-frequency emphasis for height channels (5.1.4 / 7.1.4).
                float pinna = 0f;
                if (pinnaBoost[ch] > 0f) {
                    float diff = s - binPinnaPrev[ch];
                    binPinnaPrev[ch] = s;
                    binPinnaState[ch] += 0.35f * (diff - binPinnaState[ch]);
                    pinna = binPinnaState[ch] * pinnaBoost[ch];
                }

                // Smooth tiny gain transitions to avoid zipper noise while rotating head.
                binEnvL[ch] += 0.02f * (gainL[ch] - binEnvL[ch]);
                binEnvR[ch] += 0.02f * (gainR[ch] - binEnvR[ch]);

                sumL += (binLpL[ch] + pinna) * binEnvL[ch];
                sumR += (binLpR[ch] + pinna) * binEnvR[ch];

                if (layout[ch] != null && ch >= 4) {
                    ambFeed += s * 0.35f;
                }
            }
            binWritePos = (binWritePos + 1) & binDelayMask;

            if (ambGain > 0f) {
                upmixLpState += ambAlpha * (ambFeed - upmixLpState);
                upmixDelayL[writePos] = upmixLpState;
                upmixDelayR[writePos] = -upmixLpState;
                sumL += upmixDelayL[(writePos - ambDelayL) & delayMask] * ambGain;
                sumR += upmixDelayR[(writePos - ambDelayR) & delayMask] * ambGain;
                writePos = (writePos + 1) & delayMask;
            }

            writeSample(out, softLimit(sumL), encoding);
            writeSample(out, softLimit(sumR), encoding);
        }
    }

    private static float onePoleAlpha(float cutoffHz, int sampleRate) {
        if (cutoffHz <= 10f || sampleRate <= 0) return 0.0f;
        if (cutoffHz >= sampleRate * 0.45f) return 1.0f;
        float x = (float) Math.exp(-TWO_PI * cutoffHz / sampleRate);
        return Math.max(0.0f, Math.min(1.0f, 1.0f - x));
    }

    private static float softLimit(float x) {
        float abs = Math.abs(x);
        if (abs <= SOFT_LIMIT_THRESHOLD) return x;
        float sign = x < 0f ? -1f : 1f;
        float excess = (abs - SOFT_LIMIT_THRESHOLD) / (1.0f - SOFT_LIMIT_THRESHOLD);
        float limited = SOFT_LIMIT_THRESHOLD + (1.0f - SOFT_LIMIT_THRESHOLD) * (float) Math.tanh(excess);
        return sign * Math.min(0.999f, limited);
    }

    private static int nextPowerOfTwo(int value) {
        int n = 1;
        while (n < value && n > 0) n <<= 1;
        return Math.max(16, n);
    }

    private static float readSample(ByteBuffer buf, int encoding) {
        switch (encoding) {
            case AudioQualityModels.ENCODING_PCM_16BIT:
                return buf.getShort() / 32768.0f;
            case AudioQualityModels.ENCODING_PCM_24BIT_PACKED:
            case AudioQualityModels.EXO_ENCODING_PCM_24BIT: {
                int b0 = buf.get() & 0xFF;
                int b1 = buf.get() & 0xFF;
                int b2 = buf.get();
                int value = (b2 << 16) | (b1 << 8) | b0;
                return value / 8388608.0f;
            }
            case AudioQualityModels.ENCODING_PCM_FLOAT: {
                float f = buf.getFloat();
                return Float.isFinite(f) ? f : 0f;
            }
            default:
                return 0f;
        }
    }

    private static void writeSample(ByteBuffer buf, float sample, int encoding) {
        float clamped = Math.max(-1.0f, Math.min(1.0f, sample));
        switch (encoding) {
            case AudioQualityModels.ENCODING_PCM_16BIT: {
                int v = Math.round(clamped * 32767.0f);
                buf.putShort((short) Math.max(-32768, Math.min(32767, v)));
                break;
            }
            case AudioQualityModels.ENCODING_PCM_24BIT_PACKED:
            case AudioQualityModels.EXO_ENCODING_PCM_24BIT: {
                int v = Math.round(clamped * 8388607.0f);
                v = Math.max(-8388608, Math.min(8388607, v));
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

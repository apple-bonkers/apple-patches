package app.applepatches.extension.applemusic.automix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Real-time stereo/mono PCM DSP engine for AutoMix, upgraded with MaterialTidal's Smart DJ design:
 * <ul>
 *   <li>4th-order Linkwitz-Riley (LR4) 2-band bass-swap crossover (~185 Hz).</li>
 *   <li>Sweeping resonant HPF (outgoing) / LPF (incoming) DJ filters.</li>
 *   <li>Stereo Mid/Side vocal-formant bandpass ducking (1350 Hz, Q = 0.72).</li>
 *   <li>Warm BPM-synced stereo ping-pong Echo-Out feedback delay tail (3.2 kHz LPF damping).</li>
 *   <li>Soft-clip limiter, per-block parameter smoothing, and cheap non-destructive live telemetry.</li>
 *   <li>Zero steady-state allocations (per-processor reusable direct buffer & delay line).</li>
 * </ul>
 * Supports {@code PCM_16BIT}, {@code PCM_FLOAT}, {@code PCM_24BIT}, and {@code PCM_32BIT} mono/stereo.
 */
public final class AutoMixSpectralDsp {
    public static final int ROLE_NONE = 0;
    public static final int ROLE_OUTGOING = 1;
    public static final int ROLE_INCOMING = 2;

    public static final int STYLE_AUTO = 0;
    public static final int STYLE_BASS_SWAP = 1;
    public static final int STYLE_FILTER_SWEEP = 2;
    public static final int STYLE_ECHO_OUT = 3;

    public static final int ENCODING_PCM_16BIT = 2;
    public static final int ENCODING_PCM_FLOAT = 4;
    public static final int ENCODING_PCM_24BIT = 0x20000000;
    public static final int ENCODING_PCM_32BIT = 0x30000000;

    private static final float ECHO_FEEDBACK = 0.42f;
    private static final float ECHO_WET_GAIN = 0.45f;
    private static final float ECHO_DRY_TRIM = 0.18f;
    private static final float ECHO_LPF_CUTOFF_HZ = 3200f;
    private static final int COEFF_UPDATE_STRIDE = 64;
    private static final float SOFT_CLIP_KNEE = 0.90f;
    private static final float SOFT_CLIP_HEAD = 0.10f;
    private static final double BUTTERWORTH_Q = 0.7071067811865476;
    private static final double DEFAULT_BASS_CROSSOVER_HZ = 185.0;
    private static final String PROCESSOR_CLASS_NAME =
            "app.applepatches.extension.applemusic.automix.AutoMixAudioProcessor";

    public static final class MixState {
        public volatile int role = ROLE_NONE;
        public volatile int style = STYLE_BASS_SWAP;
        public volatile float progress = 0.0f;
        public volatile float separation = 0.70f;
        public volatile int fadeCurve = 0;
        public volatile float bassCrossoverHz = (float) DEFAULT_BASS_CROSSOVER_HZ;
        public volatile float bassGain = 1.0f;
        public volatile float midHighGain = 1.0f;
        public volatile float hpfCutoffHz = 20f;
        public volatile float lpfCutoffHz = 20000f;
        public volatile float vocalDuck = 0f;
        public volatile float echoSend = 0f;
        public volatile float echoDelayMs = 375f;
        public volatile boolean hasExplicitDsp = false;
    }

    private static final class Biquad {
        double b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0;
        double z1 = 0.0, z2 = 0.0;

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
        }

        void setLowPass(double sampleRate, double cutoffHz, double q) {
            double fc = clampDouble(cutoffHz, 20.0, sampleRate * 0.45);
            double w0 = 2.0 * Math.PI * fc / sampleRate;
            double cosW = Math.cos(w0);
            double sinW = Math.sin(w0);
            double alpha = sinW / (2.0 * Math.max(0.1, q));
            double a0 = 1.0 + alpha;
            b0 = ((1.0 - cosW) * 0.5) / a0;
            b1 = (1.0 - cosW) / a0;
            b2 = b0;
            a1 = (-2.0 * cosW) / a0;
            a2 = (1.0 - alpha) / a0;
        }

        void setHighPass(double sampleRate, double cutoffHz, double q) {
            double fc = clampDouble(cutoffHz, 15.0, sampleRate * 0.45);
            double w0 = 2.0 * Math.PI * fc / sampleRate;
            double cosW = Math.cos(w0);
            double sinW = Math.sin(w0);
            double alpha = sinW / (2.0 * Math.max(0.1, q));
            double a0 = 1.0 + alpha;
            b0 = ((1.0 + cosW) * 0.5) / a0;
            b1 = (-(1.0 + cosW)) / a0;
            b2 = b0;
            a1 = (-2.0 * cosW) / a0;
            a2 = (1.0 - alpha) / a0;
        }

        void setBandPass(double sampleRate, double centerHz, double q) {
            double fc = clampDouble(centerHz, 80.0, sampleRate * 0.42);
            double w0 = 2.0 * Math.PI * fc / sampleRate;
            double cosW = Math.cos(w0);
            double sinW = Math.sin(w0);
            double alpha = sinW / (2.0 * Math.max(0.1, q));
            double a0 = 1.0 + alpha;
            b0 = alpha / a0;
            b1 = 0.0;
            b2 = -alpha / a0;
            a1 = (-2.0 * cosW) / a0;
            a2 = (1.0 - alpha) / a0;
        }

        float process(float x) {
            double out = b0 * x + z1;
            z1 = b1 * x - a1 * out + z2;
            z2 = b2 * x - a2 * out;
            return (float) out;
        }
    }

    public static final class ProcessorState {
        public volatile float liveRms = 0f;
        public volatile float liveBassRatio = 0f;
        public volatile boolean echoTailActive = false;

        private float telemetryLp = 0f;
        private int lastSampleRate = -1;
        private ByteBuffer scratchBuffer;

        // Linkwitz-Riley 4th-order (2 cascaded Butterworth biquads) crossover
        private final Biquad lrLp1L = new Biquad();
        private final Biquad lrLp2L = new Biquad();
        private final Biquad lrLp1R = new Biquad();
        private final Biquad lrLp2R = new Biquad();
        private final Biquad lrHp1L = new Biquad();
        private final Biquad lrHp2L = new Biquad();
        private final Biquad lrHp1R = new Biquad();
        private final Biquad lrHp2R = new Biquad();

        // Sweeping resonant HPF/LPF filter
        private final Biquad sweepFilterL = new Biquad();
        private final Biquad sweepFilterR = new Biquad();

        // Mid/Side vocal-formant bandpass (1350 Hz, Q = 0.72)
        private final Biquad vocalBpMid = new Biquad();

        // Parameter smoothing
        private boolean sawIdleAudio = false;
        private boolean smoothedInitialized = false;
        private int lastRole = ROLE_NONE;
        private boolean lrEngaged = false;
        private float smoothBassGain = 1.0f;
        private float smoothMidHighGain = 1.0f;
        private float smoothVocalDuck = 0f;
        private float smoothEchoSend = 0f;
        private float smoothHpfHz = 20f;
        private float smoothLpfHz = 20000f;
        private float smoothHpfMix = 0f;
        private float smoothLpfMix = 0f;
        private float tailFade = 1.0f;
        private float lastEchoDelayMs = 375f;

        // Echo-Out stereo ping-pong circular delay line
        private float[] delayL;
        private float[] delayR;
        private int delayWriteIdx = 0;
        private int delaySampleRate = 0;
        private float echoLpL = 0f;
        private float echoLpR = 0f;

        ByteBuffer ensureScratch(int byteCount) {
            if (scratchBuffer == null || scratchBuffer.capacity() < byteCount) {
                scratchBuffer = ByteBuffer.allocateDirect(Math.max(byteCount, 16384))
                        .order(ByteOrder.LITTLE_ENDIAN);
            }
            scratchBuffer.clear();
            scratchBuffer.limit(byteCount);
            return scratchBuffer;
        }

        private void ensureDelayLine(int sampleRate) {
            if (delayL == null || delaySampleRate != sampleRate) {
                int cap = Math.max(1024, Math.min(sampleRate, 96000));
                delayL = new float[cap];
                delayR = new float[cap];
                delayWriteIdx = 0;
                delaySampleRate = sampleRate;
                echoLpL = 0f;
                echoLpR = 0f;
            }
        }

        private void clearDelayLine() {
            echoLpL = 0f;
            echoLpR = 0f;
            echoTailActive = false;
            tailFade = 1.0f;
            delayWriteIdx = 0;
            if (delayL != null) Arrays.fill(delayL, 0f);
            if (delayR != null) Arrays.fill(delayR, 0f);
        }

        public void resetFilters() {
            lrLp1L.reset(); lrLp2L.reset(); lrLp1R.reset(); lrLp2R.reset();
            lrHp1L.reset(); lrHp2L.reset(); lrHp1R.reset(); lrHp2R.reset();
            sweepFilterL.reset(); sweepFilterR.reset();
            vocalBpMid.reset();
            smoothedInitialized = false;
            lastRole = ROLE_NONE;
            lrEngaged = false;
            smoothBassGain = 1.0f;
            smoothMidHighGain = 1.0f;
            smoothVocalDuck = 0f;
            smoothEchoSend = 0f;
            smoothHpfHz = 20f;
            smoothLpfHz = 20000f;
            smoothHpfMix = 0f;
            smoothLpfMix = 0f;
            lastEchoDelayMs = 375f;
            telemetryLp = 0f;
            clearDelayLine();
        }
    }

    private static final Map<Object, MixState> RENDERER_MIX_STATES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Object> PROCESSOR_TO_RENDERER =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Object> PROCESSOR_ALIASES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, ProcessorState> PROCESSOR_STATES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, float[]> RENDERER_TELEMETRY =
            Collections.synchronizedMap(new WeakHashMap<>());

    private AutoMixSpectralDsp() {}

    public static void bindProcessorToRenderer(Object processor, Object renderer) {
        if (processor != null && renderer != null) {
            PROCESSOR_TO_RENDERER.put(processor, renderer);
        }
    }

    /**
     * Links any AutoMixAudioProcessor appended to DefaultAudioSink's float-PCM chain to the
     * corresponding processor from the renderer's integer-PCM chain so both resolve to the
     * same renderer even when DefaultAudioSink.<init> runs inside super.<init>.
     */
    public static void linkFloatChainProcessors(Object[] floatChain, Object[] intChain) {
        if (floatChain == null || intChain == null) return;
        Object intProc = findAutoMixProcessor(intChain);
        if (intProc == null) return;
        Object floatProc = findAutoMixProcessor(floatChain);
        if (floatProc == null || floatProc == intProc) return;
        Object renderer = PROCESSOR_TO_RENDERER.get(intProc);
        if (renderer != null) {
            PROCESSOR_TO_RENDERER.put(floatProc, renderer);
        }
        PROCESSOR_ALIASES.put(floatProc, intProc);
    }

    private static Object findAutoMixProcessor(Object[] chain) {
        for (Object item : chain) {
            if (item != null && PROCESSOR_CLASS_NAME.equals(item.getClass().getName())) {
                return item;
            }
        }
        return null;
    }

    public static Object getRendererForProcessor(Object processor) {
        if (processor == null) return null;
        Object renderer = PROCESSOR_TO_RENDERER.get(processor);
        if (renderer != null) return renderer;
        Object alias = PROCESSOR_ALIASES.get(processor);
        if (alias != null) {
            renderer = PROCESSOR_TO_RENDERER.get(alias);
            if (renderer != null) {
                PROCESSOR_TO_RENDERER.put(processor, renderer);
                PROCESSOR_ALIASES.remove(processor);
            }
        }
        return renderer;
    }

    public static float getRendererBassRatio(Object renderer) {
        float[] t = renderer != null ? RENDERER_TELEMETRY.get(renderer) : null;
        return t != null ? t[1] : 0f;
    }

    public static float getRendererRms(Object renderer) {
        float[] t = renderer != null ? RENDERER_TELEMETRY.get(renderer) : null;
        return t != null ? t[0] : 0f;
    }

    public static int resolveAutoStyle(float bassRatio, float rms, boolean bpmOrKeyClash) {
        if (bpmOrKeyClash) return STYLE_ECHO_OUT;
        if (bassRatio > 0.35f || (rms > 0.18f && bassRatio > 0.25f)) return STYLE_BASS_SWAP;
        return STYLE_FILTER_SWEEP;
    }

    public static float computeEchoDelayMs(double bpm) {
        if (!Double.isFinite(bpm) || bpm < 60.0) return 375f;
        return clampFloat((float) (45000.0 / bpm), 220f, 560f);
    }

    public static void setRendererMixState(
            Object renderer,
            int role,
            float progress,
            float separation,
            int fadeCurve) {
        setRendererSmartDjState(renderer, role, STYLE_BASS_SWAP, progress, separation, fadeCurve, 375f, true);
    }

    public static void setRendererSmartDjState(
            Object renderer,
            int role,
            int resolvedStyle,
            float progress,
            float separation,
            int fadeCurve,
            float echoDelayMs,
            boolean duckVocals) {
        if (renderer == null) return;
        if (role == ROLE_NONE) {
            RENDERER_MIX_STATES.remove(renderer);
            return;
        }
        MixState state = new MixState();
        float t = AutoMixMath.shapedProgress(progress, fadeCurve);
        float sep = clamp01(separation);
        state.role = role;
        state.style = resolvedStyle;
        state.progress = clamp01(progress);
        state.separation = sep;
        state.fadeCurve = fadeCurve;
        state.bassCrossoverHz = (float) DEFAULT_BASS_CROSSOVER_HZ;
        state.echoDelayMs = clampFloat(echoDelayMs, 150f, 750f);
        state.midHighGain = 1.0f;
        state.hasExplicitDsp = true;

        if (role == ROLE_OUTGOING) {
            switch (resolvedStyle) {
                case STYLE_ECHO_OUT:
                    state.bassGain = 1.0f - sep * (float) smoothstep(0.05, 0.35, t);
                    state.hpfCutoffHz = expSweep(30f, 1600f, (float) smoothstep(0.10, 0.65, t));
                    state.echoSend = t < 0.56f ? sep * 0.42f * (float) smoothstep(0.10, 0.42, t) : 0f;
                    break;
                case STYLE_FILTER_SWEEP:
                    state.bassGain = 1.0f - sep * (float) smoothstep(0.18, 0.65, t);
                    state.hpfCutoffHz = expSweep(25f, 2400f, (float) smoothstep(0.08, 0.95, t));
                    state.echoSend = 0f;
                    break;
                case STYLE_BASS_SWAP:
                default:
                    state.bassGain = 1.0f - sep * (float) smoothstep(0.34, 0.58, t);
                    state.hpfCutoffHz = expSweep(25f, 420f, (float) smoothstep(0.55, 1.0, t));
                    state.echoSend = 0f;
                    break;
            }
            state.lpfCutoffHz = 20000f;
            state.vocalDuck = duckVocals ? sep * 0.72f * (float) smoothstep(0.35, 0.85, t) : 0f;
        } else {
            switch (resolvedStyle) {
                case STYLE_ECHO_OUT:
                    state.bassGain = (1.0f - sep) + sep * (float) smoothstep(0.18, 0.45, t);
                    state.lpfCutoffHz = expSweep(2800f, 19500f, (float) smoothstep(0.0, 0.42, t));
                    break;
                case STYLE_FILTER_SWEEP:
                    state.bassGain = (1.0f - sep) + sep * (float) smoothstep(0.32, 0.78, t);
                    state.lpfCutoffHz = expSweep(900f, 19500f, (float) smoothstep(0.0, 0.85, t));
                    break;
                case STYLE_BASS_SWAP:
                default:
                    state.bassGain = (1.0f - sep) + sep * (float) smoothstep(0.44, 0.66, t);
                    state.lpfCutoffHz = expSweep(4500f, 19500f, (float) smoothstep(0.0, 0.55, t));
                    break;
            }
            state.hpfCutoffHz = 20f;
            state.echoSend = 0f;
            state.vocalDuck = duckVocals ? sep * 0.60f * (float) (1.0 - smoothstep(0.48, 0.82, t)) : 0f;
        }
        RENDERER_MIX_STATES.put(renderer, state);
    }

    public static void clearRendererMixState(Object renderer) {
        if (renderer != null) {
            RENDERER_MIX_STATES.remove(renderer);
        }
    }

    public static boolean isSupportedFormat(int sampleRate, int channelCount, int encoding) {
        if (channelCount != 1 && channelCount != 2) return false;
        if (sampleRate < 8000 || sampleRate > 192000) return false;
        return encoding == ENCODING_PCM_16BIT
                || encoding == ENCODING_PCM_FLOAT
                || encoding == ENCODING_PCM_24BIT
                || encoding == ENCODING_PCM_32BIT;
    }

    private static int bytesPerSample(int encoding) {
        switch (encoding) {
            case ENCODING_PCM_16BIT:
                return 2;
            case ENCODING_PCM_24BIT:
                return 3;
            case ENCODING_PCM_FLOAT:
            case ENCODING_PCM_32BIT:
                return 4;
            default:
                return 0;
        }
    }

    public static void onFlush(Object processor) {
        ProcessorState ps = PROCESSOR_STATES.get(processor);
        if (ps != null) ps.resetFilters();
    }

    public static void onReset(Object processor) {
        PROCESSOR_STATES.remove(processor);
    }

    /**
     * Processes input PCM if the owning renderer is in an active AutoMix transition or echo tail.
     * Always samples cheap non-destructive RMS/bass telemetry when idle so Auto style stays informed.
     */
    public static ByteBuffer processInput(
            Object processor,
            ByteBuffer input,
            int sampleRate,
            int channelCount,
            int encoding) {
        if (processor == null || input == null || !input.hasRemaining()) return null;
        if (!isSupportedFormat(sampleRate, channelCount, encoding)) return null;

        Object renderer = getRendererForProcessor(processor);
        if (renderer == null) return null;

        ProcessorState ps = PROCESSOR_STATES.get(processor);
        if (ps == null) {
            ps = new ProcessorState();
            PROCESSOR_STATES.put(processor, ps);
        }

        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        int frameCount = input.remaining() / frameSize;
        if (frameCount <= 0) return null;

        updateTelemetry(ps, renderer, input, encoding, sampleRate, channelCount, frameSize, frameCount);

        MixState mix = RENDERER_MIX_STATES.get(renderer);
        boolean needsEcho = (mix != null && mix.echoSend > 0.01f) || ps.echoTailActive;
        boolean active = mix != null && mix.role != ROLE_NONE && mix.separation > 0.01f;
        if (!active && !needsEcho) {
            ps.sawIdleAudio = true;
            ps.lrEngaged = false;
            ps.lastRole = ROLE_NONE;
            return null;
        }

        if (ps.lastSampleRate != sampleRate) {
            ps.resetFilters();
            ps.lastSampleRate = sampleRate;
        }

        int totalBytes = frameCount * frameSize;
        ByteBuffer out = ps.ensureScratch(totalBytes);
        int startPos = input.position();
        ByteBuffer src = input.duplicate();
        src.limit(startPos + totalBytes);
        out.put(src);
        out.flip();
        input.position(startPos + totalBytes);

        if (mix != null && mix.hasExplicitDsp) {
            processSmartDjInPlace(out, ps, sampleRate, channelCount, encoding, mix, needsEcho);
        } else if (mix != null) {
            processBufferInPlace(out, ps, sampleRate, encoding, mix.role, mix.progress, mix.separation, mix.fadeCurve);
        } else {
            // Drain lingering echo tail smoothly onto clean audio without running outgoing EQ/HPF.
            ps.lrEngaged = false;
            processEchoDrainInPlace(out, ps, sampleRate, channelCount, encoding);
        }
        out.position(0);
        out.limit(totalBytes);
        return out;
    }

    /**
     * Legacy helper kept for existing JVM unit tests; routes through the LR4 + vocal-formant engine.
     */
    public static void processBufferInPlace(
            ByteBuffer buffer,
            ProcessorState ps,
            int sampleRate,
            int encoding,
            int role,
            float rawProgress,
            float separation,
            int fadeCurve) {
        if (buffer == null || ps == null || role == ROLE_NONE || separation <= 0.01f) return;
        MixState state = new MixState();
        float p = AutoMixMath.shapedProgress(rawProgress, fadeCurve);
        float sep = clamp01(separation);
        state.role = role;
        state.style = STYLE_BASS_SWAP;
        state.progress = p;
        state.separation = sep;
        state.fadeCurve = fadeCurve;
        state.bassCrossoverHz = (float) DEFAULT_BASS_CROSSOVER_HZ;
        state.midHighGain = 1.0f;
        if (role == ROLE_OUTGOING) {
            float bassFade = Math.min(1.0f, p / 0.60f);
            state.bassGain = 1.0f - sep * 0.90f * bassFade;
            state.vocalDuck = sep * 0.65f * p;
            state.hpfCutoffHz = expSweep(25f, 420f, (float) smoothstep(0.55, 1.0, p));
        } else {
            float bassEnter = p <= 0.42f ? 0.0f : Math.min(1.0f, (p - 0.42f) / 0.43f);
            state.bassGain = (1.0f - sep * 0.85f) + sep * 0.85f * bassEnter;
            state.vocalDuck = sep * 0.35f * (1.0f - p);
            state.lpfCutoffHz = expSweep(4500f, 19500f, (float) smoothstep(0.0, 0.55, p));
        }
        processSmartDjInPlace(buffer, ps, sampleRate, 2, encoding, state, false);
    }

    private static void processEchoDrainInPlace(
            ByteBuffer buffer,
            ProcessorState ps,
            int sampleRate,
            int channelCount,
            int encoding) {
        if (!ps.echoTailActive || ps.delayL == null || ps.delayR == null) {
            ps.clearDelayLine();
            return;
        }
        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        int basePos = buffer.position();
        int frameCount = buffer.remaining() / frameSize;
        if (frameCount <= 0) return;

        int cap = ps.delayL.length;
        int delaySamples = Math.max(1, Math.min(cap - 1, Math.round((ps.lastEchoDelayMs * sampleRate) / 1000f)));
        float echoAlpha = (float) (1.0 - Math.exp(-2.0 * Math.PI * ECHO_LPF_CUTOFF_HZ / sampleRate));
        float fadeStep = (float) Math.exp(-1.0 / Math.max(1.0, sampleRate * 0.18));
        ByteBuffer buf = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        double maxTailEnergy = 0.0;

        for (int f = 0; f < frameCount; f++) {
            int off = basePos + f * frameSize;
            float l = readSample(buf, off, encoding);
            float r = (channelCount == 2) ? readSample(buf, off + bps, encoding) : l;

            int readIdx = ps.delayWriteIdx - delaySamples;
            if (readIdx < 0) readIdx += cap;
            float wetL = ps.delayL[readIdx];
            float wetR = ps.delayR[readIdx];

            float fbL = softClip(wetR * ECHO_FEEDBACK);
            float fbR = softClip(wetL * ECHO_FEEDBACK);
            ps.echoLpL += echoAlpha * (fbL - ps.echoLpL);
            ps.echoLpR += echoAlpha * (fbR - ps.echoLpR);

            ps.delayL[ps.delayWriteIdx] = ps.echoLpL;
            ps.delayR[ps.delayWriteIdx] = ps.echoLpR;
            ps.delayWriteIdx++;
            if (ps.delayWriteIdx >= cap) ps.delayWriteIdx = 0;

            float g = ECHO_WET_GAIN * ps.tailFade;
            l += wetL * g;
            r += wetR * g;
            ps.tailFade *= fadeStep;

            double e = Math.max(Math.abs(wetL), Math.abs(wetR)) * ps.tailFade;
            if (e > maxTailEnergy) maxTailEnergy = e;

            writeSample(buf, off, l, encoding);
            if (channelCount == 2) {
                writeSample(buf, off + bps, r, encoding);
            }
        }

        if (maxTailEnergy <= 1e-4 || ps.tailFade <= 0.002f) {
            ps.clearDelayLine();
        }
    }

    static void processSmartDjInPlace(
            ByteBuffer buffer,
            ProcessorState ps,
            int sampleRate,
            int channelCount,
            int encoding,
            MixState params,
            boolean needsEcho) {
        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        int basePos = buffer.position();
        int frameCount = buffer.remaining() / frameSize;
        if (frameCount <= 0) return;

        if (ps.lastSampleRate != sampleRate) {
            ps.resetFilters();
            ps.lastSampleRate = sampleRate;
        }

        float targetBg = clamp01(params.bassGain);
        float targetHg = clamp01(params.midHighGain);
        float targetVd = clamp01(params.vocalDuck);
        float targetEs = clamp01(params.echoSend);

        boolean wantsHpf = (params.role == ROLE_OUTGOING) && params.hpfCutoffHz > 30f;
        boolean wantsLpf = (params.role == ROLE_INCOMING) && params.lpfCutoffHz < sampleRate * 0.42f;
        float targetHpfHz = wantsHpf ? clampFloat(params.hpfCutoffHz, 20f, sampleRate * 0.42f) : 20f;
        float targetLpfHz = wantsLpf ? clampFloat(params.lpfCutoffHz, 60f, sampleRate * 0.45f) : (sampleRate * 0.45f);
        float targetHpfMix = wantsHpf ? 1.0f : 0.0f;
        float targetLpfMix = wantsLpf ? 1.0f : 0.0f;

        boolean isFreshStart = !ps.smoothedInitialized || ps.lastRole != params.role;
        if (isFreshStart) {
            if (!ps.sawIdleAudio) {
                // Direct unit-test or cold start: snap immediately so first frame matches target.
                ps.smoothBassGain = targetBg;
                ps.smoothMidHighGain = targetHg;
                ps.smoothVocalDuck = targetVd;
                ps.smoothEchoSend = targetEs;
                ps.smoothHpfHz = targetHpfHz;
                ps.smoothLpfHz = targetLpfHz;
                ps.smoothHpfMix = targetHpfMix;
                ps.smoothLpfMix = targetLpfMix;
            } else if (ps.lastRole != params.role) {
                // Live audio entering a transition: ramp smoothly from unity with zero clicks.
                ps.smoothBassGain = 1.0f;
                ps.smoothMidHighGain = 1.0f;
                ps.smoothVocalDuck = 0f;
                ps.smoothEchoSend = 0f;
                ps.smoothHpfHz = 20f;
                ps.smoothLpfHz = sampleRate * 0.45f;
                ps.smoothHpfMix = 0f;
                ps.smoothLpfMix = 0f;
                ps.lrEngaged = false;
            }
            ps.smoothedInitialized = true;
            ps.lastRole = params.role;
        }

        // Keep LR4 crossover continuously engaged once active for this transition so bassGain
        // crossing 1.0 never toggles dry <-> 360-degree-phase-shifted output mid-song.
        boolean needsCrossover = Math.abs(targetBg - 1.0f) > 0.005f
                || Math.abs(targetHg - 1.0f) > 0.005f
                || Math.abs(ps.smoothBassGain - 1.0f) > 0.005f
                || Math.abs(ps.smoothMidHighGain - 1.0f) > 0.005f;
        if (needsCrossover) {
            ps.lrEngaged = true;
        }
        boolean useCrossover = ps.lrEngaged;
        if (useCrossover) {
            double fc = clampDouble(params.bassCrossoverHz, 60.0, 400.0);
            ps.lrLp1L.setLowPass(sampleRate, fc, BUTTERWORTH_Q);
            ps.lrLp2L.copyCoeffsFrom(ps.lrLp1L);
            ps.lrLp1R.copyCoeffsFrom(ps.lrLp1L);
            ps.lrLp2R.copyCoeffsFrom(ps.lrLp1L);

            ps.lrHp1L.setHighPass(sampleRate, fc, BUTTERWORTH_Q);
            ps.lrHp2L.copyCoeffsFrom(ps.lrHp1L);
            ps.lrHp1R.copyCoeffsFrom(ps.lrHp1L);
            ps.lrHp2R.copyCoeffsFrom(ps.lrHp1L);
        }

        boolean useSweep = wantsHpf || wantsLpf || ps.smoothHpfMix > 0.005f || ps.smoothLpfMix > 0.005f;
        boolean useHpfMode = (params.role == ROLE_OUTGOING);

        boolean useVocalDuck = (channelCount == 2)
                && (targetVd > 0.01f || ps.smoothVocalDuck > 0.01f);
        if (useVocalDuck) {
            ps.vocalBpMid.setBandPass(sampleRate, 1350.0, 0.72);
        }

        int delaySamples = 0;
        float echoAlpha = 0f;
        if (needsEcho) {
            ps.ensureDelayLine(sampleRate);
            ps.tailFade = 1.0f;
            ps.lastEchoDelayMs = clampFloat(params.echoDelayMs, 150f, 750f);
            int maxDelay = ps.delayL.length - 1;
            delaySamples = Math.max(1, Math.min(maxDelay, Math.round((ps.lastEchoDelayMs * sampleRate) / 1000f)));
            echoAlpha = (float) (1.0 - Math.exp(-2.0 * Math.PI * ECHO_LPF_CUTOFF_HZ / sampleRate));
        }

        ByteBuffer buf = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        float invFrames = 1.0f / Math.max(1, frameCount);

        float bassStep = (targetBg - ps.smoothBassGain) * invFrames;
        float hiStep = (targetHg - ps.smoothMidHighGain) * invFrames;
        float vocalStep = (targetVd - ps.smoothVocalDuck) * invFrames;
        float echoStep = (targetEs - ps.smoothEchoSend) * invFrames;
        float hpfMixStep = (targetHpfMix - ps.smoothHpfMix) * invFrames;
        float lpfMixStep = (targetLpfMix - ps.smoothLpfMix) * invFrames;

        int numSubBlocks = Math.max(1, (frameCount + COEFF_UPDATE_STRIDE - 1) / COEFF_UPDATE_STRIDE);
        double hpfRatio = Math.pow(
                Math.max(20.0, targetHpfHz) / Math.max(20.0, ps.smoothHpfHz), 1.0 / numSubBlocks);
        double lpfRatio = Math.pow(
                Math.max(60.0, targetLpfHz) / Math.max(60.0, ps.smoothLpfHz), 1.0 / numSubBlocks);

        float bg = ps.smoothBassGain;
        float hg = ps.smoothMidHighGain;
        float vd = ps.smoothVocalDuck;
        float es = ps.smoothEchoSend;
        float hpfMix = ps.smoothHpfMix;
        float lpfMix = ps.smoothLpfMix;
        float curHpfHz = ps.smoothHpfHz;
        float curLpfHz = ps.smoothLpfHz;
        double maxTailEnergy = 0.0;

        for (int f = 0; f < frameCount; f++) {
            if (useSweep && (f % COEFF_UPDATE_STRIDE == 0)) {
                curHpfHz = clampFloat((float) (curHpfHz * hpfRatio), 20f, sampleRate * 0.42f);
                curLpfHz = clampFloat((float) (curLpfHz * lpfRatio), 60f, sampleRate * 0.45f);
                if (useHpfMode) {
                    ps.sweepFilterL.setHighPass(sampleRate, curHpfHz, BUTTERWORTH_Q);
                } else {
                    ps.sweepFilterL.setLowPass(sampleRate, curLpfHz, BUTTERWORTH_Q);
                }
                ps.sweepFilterR.copyCoeffsFrom(ps.sweepFilterL);
            }

            int off = basePos + f * frameSize;
            float l = readSample(buf, off, encoding);
            float r = (channelCount == 2) ? readSample(buf, off + bps, encoding) : l;

            bg += bassStep;
            hg += hiStep;
            vd += vocalStep;
            es += echoStep;
            hpfMix += hpfMixStep;
            lpfMix += lpfMixStep;

            // 1. LR4 2-band bass crossover (kept phase-continuous across the entire transition)
            if (useCrossover) {
                float lowL = ps.lrLp2L.process(ps.lrLp1L.process(l));
                float hiL = ps.lrHp2L.process(ps.lrHp1L.process(l));
                l = lowL * bg + hiL * hg;
                if (channelCount == 2) {
                    float lowR = ps.lrLp2R.process(ps.lrLp1R.process(r));
                    float hiR = ps.lrHp2R.process(ps.lrHp1R.process(r));
                    r = lowR * bg + hiR * hg;
                } else {
                    r = l;
                }
            }

            // 2. Smoothly swept Butterworth HPF (outgoing) or LPF (incoming) with dry/wet bypass fade
            if (useSweep) {
                float wetMix = useHpfMode ? hpfMix : lpfMix;
                float fl = ps.sweepFilterL.process(l);
                float fr = (channelCount == 2) ? ps.sweepFilterR.process(r) : fl;
                if (wetMix >= 0.999f) {
                    l = fl;
                    r = fr;
                } else if (wetMix > 0.001f) {
                    l = l * (1.0f - wetMix) + fl * wetMix;
                    r = r * (1.0f - wetMix) + fr * wetMix;
                }
            }

            // 3. Stereo Mid/Side vocal-formant band ducking
            if (useVocalDuck && vd > 0.005f) {
                float mid = 0.5f * (l + r);
                float side = 0.5f * (l - r);
                float vocalBand = ps.vocalBpMid.process(mid);
                float midOut = mid - vd * vocalBand;
                l = midOut + side;
                r = midOut - side;
            }

            // 4. Warm stereo ping-pong Echo-Out feedback delay with internal soft-limiting
            if (needsEcho) {
                int cap = ps.delayL.length;
                int readIdx = ps.delayWriteIdx - delaySamples;
                if (readIdx < 0) readIdx += cap;
                float wetL = ps.delayL[readIdx];
                float wetR = ps.delayR[readIdx];

                float fbL = softClip(l * es + wetR * ECHO_FEEDBACK);
                float fbR = softClip(r * es + wetL * ECHO_FEEDBACK);
                ps.echoLpL += echoAlpha * (fbL - ps.echoLpL);
                ps.echoLpR += echoAlpha * (fbR - ps.echoLpR);

                ps.delayL[ps.delayWriteIdx] = ps.echoLpL;
                ps.delayR[ps.delayWriteIdx] = ps.echoLpR;
                ps.delayWriteIdx++;
                if (ps.delayWriteIdx >= cap) ps.delayWriteIdx = 0;

                float dryTrim = 1.0f - ECHO_DRY_TRIM * es;
                l = l * dryTrim + wetL * ECHO_WET_GAIN;
                r = r * dryTrim + wetR * ECHO_WET_GAIN;

                double e = Math.max(Math.abs(wetL), Math.abs(wetR));
                if (e > maxTailEnergy) maxTailEnergy = e;
            }

            writeSample(buf, off, l, encoding);
            if (channelCount == 2) {
                writeSample(buf, off + bps, r, encoding);
            }
        }

        ps.smoothBassGain = targetBg;
        ps.smoothMidHighGain = targetHg;
        ps.smoothVocalDuck = targetVd;
        ps.smoothEchoSend = targetEs;
        ps.smoothHpfHz = targetHpfHz;
        ps.smoothLpfHz = targetLpfHz;
        ps.smoothHpfMix = targetHpfMix;
        ps.smoothLpfMix = targetLpfMix;

        if (needsEcho) {
            ps.echoTailActive = targetEs > 0.01f || maxTailEnergy > 1e-4;
        }
    }

    private static void updateTelemetry(
            ProcessorState state,
            Object renderer,
            ByteBuffer input,
            int encoding,
            int sampleRate,
            int channelCount,
            int frameSize,
            int frameCount) {
        ByteBuffer dup = input.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int basePos = dup.position();
        int bps = bytesPerSample(encoding);
        float alpha = (float) (1.0 - Math.exp(-2.0 * Math.PI * 200.0 / Math.max(1000.0, sampleRate / 8.0)));
        float lp = state.telemetryLp;

        double totalSum = 0.0;
        double bassSum = 0.0;
        int samples = 0;

        for (int f = 0; f < frameCount; f += 8) {
            int off = basePos + f * frameSize;
            float l = readSample(dup, off, encoding);
            float r = (channelCount == 2) ? readSample(dup, off + bps, encoding) : l;
            float m = 0.5f * (l + r);
            lp += alpha * (m - lp);
            totalSum += m * m;
            bassSum += lp * lp;
            samples++;
        }
        state.telemetryLp = lp;
        if (samples > 0) {
            float rms = (float) Math.sqrt(totalSum / samples);
            float bassRatio = totalSum > 1e-9 ? clamp01((float) Math.sqrt(bassSum / totalSum)) : 0f;
            state.liveRms = state.liveRms * 0.7f + clamp01(rms) * 0.3f;
            state.liveBassRatio = state.liveBassRatio * 0.7f + bassRatio * 0.3f;
            float[] arr = RENDERER_TELEMETRY.get(renderer);
            if (arr == null) {
                arr = new float[2];
                RENDERER_TELEMETRY.put(renderer, arr);
            }
            arr[0] = state.liveRms;
            arr[1] = state.liveBassRatio;
        }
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

    private static float expSweep(float startHz, float endHz, float u) {
        float c = clamp01(u);
        return (float) (startHz * Math.pow(endHz / Math.max(1f, startHz), c));
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        if (edge1 <= edge0) return x >= edge1 ? 1.0 : 0.0;
        double u = (x - edge0) / (edge1 - edge0);
        if (u <= 0.0) return 0.0;
        if (u >= 1.0) return 1.0;
        return u * u * (3.0 - 2.0 * u);
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v) || v <= 0f) return 0f;
        return Math.min(1f, v);
    }

    private static float clampFloat(float v, float min, float max) {
        if (Float.isNaN(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    private static double clampDouble(double v, double min, double max) {
        if (Double.isNaN(v)) return min;
        return Math.max(min, Math.min(max, v));
    }
}

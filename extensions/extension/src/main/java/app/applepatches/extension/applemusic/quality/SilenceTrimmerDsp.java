package app.applepatches.extension.applemusic.quality;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Zero-latency PCM silence trimmer supporting 16-bit, 24-bit, 32-bit, and float (mono/stereo).
 * Retains a short fade/padding margin so note attacks and decays are never clipped.
 */
public final class SilenceTrimmerDsp {
    public static final int DEFAULT_THRESHOLD_DB = -45;
    public static final int MIN_THRESHOLD_DB = -60;
    public static final int MAX_THRESHOLD_DB = -25;
    public static final int DEFAULT_MIN_SILENCE_MS = 250;
    public static final int MIN_SILENCE_MS = 100;
    public static final int MAX_SILENCE_MS = 1000;

    public static final int ENCODING_PCM_16BIT = 2;
    public static final int ENCODING_PCM_FLOAT = 4;
    public static final int ENCODING_PCM_24BIT = 0x20000000;
    public static final int ENCODING_PCM_32BIT = 0x30000000;

    public static final class Params {
        public final boolean enabled;
        public final int thresholdDb;
        public final int minSilenceMs;
        public final boolean edgesOnly;
        public final float thresholdLinear;

        public Params(boolean enabled, int thresholdDb, int minSilenceMs, boolean edgesOnly) {
            this.enabled = enabled;
            this.thresholdDb = Math.max(MIN_THRESHOLD_DB, Math.min(MAX_THRESHOLD_DB, thresholdDb));
            this.minSilenceMs = Math.max(MIN_SILENCE_MS, Math.min(MAX_SILENCE_MS, minSilenceMs));
            this.edgesOnly = edgesOnly;
            this.thresholdLinear = (float) Math.pow(10.0, this.thresholdDb / 20.0);
        }

        public static Params defaults() {
            return new Params(false, DEFAULT_THRESHOLD_DB, DEFAULT_MIN_SILENCE_MS, false);
        }

        public float thresholdLinear() {
            return thresholdLinear;
        }

        public Params withEnabled(boolean v) {
            return new Params(v, thresholdDb, minSilenceMs, edgesOnly);
        }

        public Params withThresholdDb(int db) {
            return new Params(enabled, db, minSilenceMs, edgesOnly);
        }

        public Params withMinSilenceMs(int ms) {
            return new Params(enabled, thresholdDb, ms, edgesOnly);
        }

        public Params withEdgesOnly(boolean v) {
            return new Params(enabled, thresholdDb, minSilenceMs, v);
        }
    }

    private boolean sawAudio = false;
    private boolean trimming = false;
    private int consecutiveSilentFrames = 0;
    private int fadeInRemaining = 0;
    private int lastSampleRate = -1;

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
        sawAudio = false;
        trimming = false;
        consecutiveSilentFrames = 0;
        fadeInRemaining = 0;
    }

    public void reset() {
        flush();
        lastSampleRate = -1;
    }

    /**
     * Copies audible frames from {@code input} to {@code output} while dropping sustained silence.
     * Advances {@code input} by all consumed full frames and {@code output} by written bytes.
     *
     * @return number of output bytes written (may be 0 when an entire chunk is dropped as silence).
     */
    public int process(ByteBuffer input, ByteBuffer output, int sampleRateHz,
                       int channelCount, int encoding, Params params) {
        if (input == null || output == null || params == null || !params.enabled) return -1;
        if (!isSupportedFormat(sampleRateHz, channelCount, encoding)) return -1;

        int bps = bytesPerSample(encoding);
        int frameSize = bps * channelCount;
        int frameCount = input.remaining() / frameSize;
        if (frameCount <= 0) return 0;

        if (lastSampleRate != sampleRateHz) {
            flush();
            lastSampleRate = sampleRateHz;
        }

        float threshold = params.thresholdLinear;
        int minSilentFrames = Math.max(1, Math.round((params.minSilenceMs * (float) sampleRateHz) / 1000f));
        int fadeFrames = Math.max(1, Math.round((15f * sampleRateHz) / 1000f));

        ByteOrder inOrder = input.order();
        ByteOrder outOrder = output.order();
        input.order(ByteOrder.LITTLE_ENDIAN);
        output.order(ByteOrder.LITTLE_ENDIAN);
        int inBase = input.position();
        int outBase = output.position();
        int writtenFrames = 0;
        try {
            for (int f = 0; f < frameCount; f++) {
                int inOff = inBase + f * frameSize;
                float l = readSample(input, inOff, encoding);
                float r = (channelCount == 2) ? readSample(input, inOff + bps, encoding) : l;
                float peak = Math.max(Math.abs(l), Math.abs(r));

                boolean isSilent = peak < threshold;
                if (isSilent) {
                    consecutiveSilentFrames++;
                    // In edges-only mode, trim leading silence immediately before first audible frame,
                    // and leave mid-track silences intact.
                    if (params.edgesOnly && !sawAudio) {
                        trimming = true;
                        continue;
                    }
                    if (!params.edgesOnly && consecutiveSilentFrames > minSilentFrames) {
                        trimming = true;
                        continue;
                    }
                } else {
                    sawAudio = true;
                    consecutiveSilentFrames = 0;
                    if (trimming) {
                        trimming = false;
                        fadeInRemaining = fadeFrames;
                    }
                }

                if (fadeInRemaining > 0) {
                    float g = 1.0f - ((float) fadeInRemaining / fadeFrames);
                    l *= g;
                    r *= g;
                    fadeInRemaining--;
                }

                int outOff = outBase + writtenFrames * frameSize;
                writeSample(output, outOff, l, encoding);
                if (channelCount == 2) {
                    writeSample(output, outOff + bps, r, encoding);
                }
                writtenFrames++;
            }

            int consumedBytes = frameCount * frameSize;
            int writtenBytes = writtenFrames * frameSize;
            input.position(inBase + consumedBytes);
            output.position(outBase + writtenBytes);
            return writtenBytes;
        } finally {
            input.order(inOrder);
            output.order(outOrder);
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
        float s = Float.isFinite(sample) ? Math.max(-1f, Math.min(1f, sample)) : 0f;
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
}

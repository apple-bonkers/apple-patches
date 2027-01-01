package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import java.nio.ByteBuffer;
import java.util.WeakHashMap;

/**
 * Runtime controller for Speed &amp; Pitch presets. All speed resampling, pitch shifting, and
 * Schroeder reverb run inside {@link SpeedPitchAudioProcessor} on ExoPlayer's audio thread via
 * {@link SpeedPitchDsp} — no cross-thread {@code MediaClock.setPlaybackParameters} mutations are
 * performed on {@code SVAudioRendererV2}.
 *
 * <p>Tracks a per-{@code DefaultAudioSink} cumulative {@code (outputUs -> inputUs)} checkpoint
 * table directly from the frames consumed and emitted by that sink's bound
 * {@link SpeedPitchAudioProcessor} instances (including {@code 1.0x} passthrough frames). Adjusting
 * {@code DefaultAudioSink.getCurrentPositionUs(Z)J} keeps ExoPlayer's master clock, the Now
 * Playing scrubber, and synced lyrics aligned across long sleeps, mid-song preset changes,
 * switches back to {@code 1.0x}, buffer-ahead, and multiple concurrent sinks.
 */
public final class SpeedPitchController {
    private static final String TAG = "ApplePatchesSpeed";
    private static final String PREFS_NAME = "applepatches_speed_pitch";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PRESET = "preset";
    private static final String KEY_SPEED = "speed";
    private static final String KEY_PITCH = "pitch_st";
    private static final String KEY_REVERB = "reverb_pct";
    private static final String KEY_LINK = "link_speed_pitch";

    // Per-sink checkpoint ring buffer: 16384 entries @ 50ms = ~13.6 minutes of exact history (~256 KB).
    private static final int CP_CAP = 16384;
    private static final double CHECKPOINT_INTERVAL_US = 50_000.0;
    private static final long MAX_SCALABLE_DELAY_MS = 60_000L;
    // Allow ~120 Hz pacing instead of clamping short word-sync animation delays up to 60 Hz.
    private static final long MIN_SCALED_DELAY_MS = 8L;
    private static final long LOG_INTERVAL_MS = 3_000L;

    private static volatile Context appContext;
    private static volatile SpeedPitchDsp.Params cachedParams = SpeedPitchDsp.Params.defaults();
    private static volatile Runnable lyricsResyncListener;
    private static final WeakHashMap<Object, SpeedPitchDsp> PROCESSORS = new WeakHashMap<>();

    private static final Object TIMELINE_LOCK = new Object();
    private static final WeakHashMap<Object, Object> PROCESSOR_TO_SINK = new WeakHashMap<>();
    private static final WeakHashMap<Object, SinkTimeline> SINK_TIMELINES = new WeakHashMap<>();
    private static long lastDiagLogMs = 0L;

    private static final class SinkTimeline {
        final double[] cpOutUs = new double[CP_CAP];
        final double[] cpInUs = new double[CP_CAP];
        int cpHead = 0;
        int cpCount = 0;
        double cumOutUs = 0.0;
        double cumInUs = 0.0;
        double lastCpOutUs = -CHECKPOINT_INTERVAL_US;
        double lastPlayedOutputUs = -1.0;
        double lastMappedInputUs = -1.0;
        boolean hasSpeedDeviation = false;

        void recordFrames(int inFrames, int outFrames, int sampleRateHz) {
            if (inFrames <= 0 || outFrames < 0 || sampleRateHz <= 0) return;
            double inDeltaUs = inFrames * 1_000_000.0 / sampleRateHz;
            double outDeltaUs = outFrames * 1_000_000.0 / sampleRateHz;
            if (inFrames != outFrames && !hasSpeedDeviation) {
                // Anchor the transition from 1.0x passthrough into resampling right before this chunk.
                pushCheckpoint(cumOutUs, cumInUs);
                lastCpOutUs = cumOutUs;
                hasSpeedDeviation = true;
            }
            cumInUs += inDeltaUs;
            cumOutUs += outDeltaUs;
            if (hasSpeedDeviation && (cpCount == 0 || cumOutUs - lastCpOutUs >= CHECKPOINT_INTERVAL_US)) {
                pushCheckpoint(cumOutUs, cumInUs);
                lastCpOutUs = cumOutUs;
            }
        }

        private void pushCheckpoint(double outUs, double inUs) {
            int idx;
            if (cpCount < CP_CAP) {
                idx = (cpHead + cpCount) % CP_CAP;
                cpCount++;
            } else {
                idx = cpHead;
                cpHead = (cpHead + 1) % CP_CAP;
            }
            cpOutUs[idx] = outUs;
            cpInUs[idx] = inUs;
        }

        double mapOutputUsToInputUs(double playedOutputUs, float currentSpeed) {
            if (!hasSpeedDeviation || cpCount == 0) {
                lastPlayedOutputUs = playedOutputUs;
                lastMappedInputUs = playedOutputUs;
                return playedOutputUs;
            }
            int oldestIdx = cpHead;
            int newestIdx = (cpHead + cpCount - 1) % CP_CAP;
            double oldestOut = cpOutUs[oldestIdx];
            double oldestIn = cpInUs[oldestIdx];
            double newestOut = cpOutUs[newestIdx];
            double newestIn = cpInUs[newestIdx];

            double mapped;
            if (playedOutputUs <= oldestOut) {
                mapped = Math.max(0.0, oldestIn - (oldestOut - playedOutputUs) * currentSpeed);
            } else if (playedOutputUs >= newestOut) {
                if (playedOutputUs <= cumOutUs && cumOutUs > newestOut) {
                    double t = (playedOutputUs - newestOut) / (cumOutUs - newestOut);
                    mapped = newestIn + (cumInUs - newestIn) * t;
                } else {
                    mapped = cumInUs + (playedOutputUs - cumOutUs) * currentSpeed;
                }
            } else {
                int lo = 0;
                int hi = cpCount - 1;
                while (lo + 1 < hi) {
                    int mid = (lo + hi) >>> 1;
                    int idx = (cpHead + mid) % CP_CAP;
                    if (cpOutUs[idx] <= playedOutputUs) {
                        lo = mid;
                    } else {
                        hi = mid;
                    }
                }
                int i0 = (cpHead + lo) % CP_CAP;
                int i1 = (cpHead + hi) % CP_CAP;
                double o0 = cpOutUs[i0];
                double o1 = cpOutUs[i1];
                double span = o1 - o0;
                if (span <= 1e-6) {
                    mapped = cpInUs[i1];
                } else {
                    double t = (playedOutputUs - o0) / span;
                    mapped = cpInUs[i0] + (cpInUs[i1] - cpInUs[i0]) * t;
                }
            }

            // Keep word-synced lyric progress monotonic during forward playback so chunk rounding
            // or concurrent audio-thread updates never make the highlight jump backward.
            if (lastPlayedOutputUs >= 0.0 && playedOutputUs >= lastPlayedOutputUs && mapped < lastMappedInputUs) {
                mapped = lastMappedInputUs;
            }
            lastPlayedOutputUs = playedOutputUs;
            lastMappedInputUs = mapped;
            return mapped;
        }

        void reset() {
            cpHead = 0;
            cpCount = 0;
            cumOutUs = 0.0;
            cumInUs = 0.0;
            lastCpOutUs = -CHECKPOINT_INTERVAL_US;
            lastPlayedOutputUs = -1.0;
            lastMappedInputUs = -1.0;
            hasSpeedDeviation = false;
        }
    }

    private SpeedPitchController() {}

    public static void setLyricsResyncListener(Runnable listener) {
        lyricsResyncListener = listener;
    }

    public static void initialize(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        cachedParams = loadParams(appContext);
    }

    public static SpeedPitchDsp.Params currentParams() {
        return cachedParams;
    }

    public static boolean isSpeedPitchActive() {
        if (!AudioQualityFeatures.speedPitch()) return false;
        return cachedParams.hasSpeedOrPitchChange();
    }

    private static float activeSpeed() {
        if (!AudioQualityFeatures.speedPitch()) return 1.0f;
        SpeedPitchDsp.Params p = cachedParams;
        if (p.enabled && Math.abs(p.speed - 1.0f) >= 0.005f
                && !EightDAudioController.isBypassedForBitPerfect(appContext)) {
            return SpeedPitchDsp.clampSpeed(p.speed);
        }
        return 1.0f;
    }

    public static void bindSinkProcessors(Object sink, Object[] processors) {
        if (sink == null || processors == null) return;
        synchronized (TIMELINE_LOCK) {
            for (Object p : processors) {
                if (p instanceof SpeedPitchAudioProcessor) {
                    PROCESSOR_TO_SINK.put(p, sink);
                }
            }
        }
    }

    public static void onSinkFlush(Object sink) {
        if (sink == null) return;
        synchronized (TIMELINE_LOCK) {
            SinkTimeline timeline = SINK_TIMELINES.get(sink);
            if (timeline != null) timeline.reset();
        }
    }

    public static void onSinkReset(Object sink) {
        if (sink == null) return;
        synchronized (TIMELINE_LOCK) {
            SINK_TIMELINES.remove(sink);
        }
    }

    public static void recordPassthrough(Object processor, int inputBytes,
                                         int sampleRateHz, int channelCount, int encoding) {
        if (processor == null || inputBytes <= 0 || channelCount <= 0 || sampleRateHz <= 0) return;
        int bps = bytesPerSample(encoding);
        if (bps <= 0) return;
        int frames = inputBytes / (bps * channelCount);
        if (frames <= 0) return;
        recordFramesForProcessor(processor, frames, frames, sampleRateHz);
    }

    private static int bytesPerSample(int encoding) {
        switch (encoding) {
            case SpeedPitchDsp.ENCODING_PCM_16BIT: return 2;
            case SpeedPitchDsp.ENCODING_PCM_24BIT: return 3;
            case SpeedPitchDsp.ENCODING_PCM_FLOAT:
            case SpeedPitchDsp.ENCODING_PCM_32BIT: return 4;
            default: return 0;
        }
    }

    private static void recordFramesForProcessor(Object processor, int inputFrames, int outputFrames,
                                                 int sampleRateHz) {
        if (processor == null || inputFrames <= 0 || sampleRateHz <= 0) return;
        synchronized (TIMELINE_LOCK) {
            Object sink = PROCESSOR_TO_SINK.get(processor);
            if (sink == null) return;
            SinkTimeline timeline = SINK_TIMELINES.get(sink);
            if (timeline == null) {
                timeline = new SinkTimeline();
                SINK_TIMELINES.put(sink, timeline);
            }
            timeline.recordFrames(inputFrames, outputFrames, sampleRateHz);
        }
    }

    public static long adjustSinkPositionUs(Object sink, long rawPositionUs, long startMediaTimeUs) {
        if (sink == null || rawPositionUs == Long.MIN_VALUE) return rawPositionUs;
        if (!AudioQualityFeatures.speedPitch()) return rawPositionUs;
        float speed = activeSpeed();
        long adjusted = adjustSinkPositionUs(sink, rawPositionUs, startMediaTimeUs, speed);
        if (adjusted != rawPositionUs) {
            long now = System.currentTimeMillis();
            double cumOutUs;
            double cumInUs;
            boolean shouldLog = false;
            synchronized (TIMELINE_LOCK) {
                SinkTimeline timeline = SINK_TIMELINES.get(sink);
                cumOutUs = timeline != null ? timeline.cumOutUs : 0.0;
                cumInUs = timeline != null ? timeline.cumInUs : 0.0;
                if (now - lastDiagLogMs >= LOG_INTERVAL_MS) {
                    lastDiagLogMs = now;
                    shouldLog = true;
                }
            }
            if (shouldLog) {
                logInfo("sinkPos rawMs=" + (rawPositionUs / 1000L)
                        + " adjMs=" + (adjusted / 1000L)
                        + " speed=" + speed
                        + " outMs=" + Math.round(cumOutUs / 1000.0)
                        + " inMs=" + Math.round(cumInUs / 1000.0));
            }
        }
        return adjusted;
    }

    static long adjustSinkPositionUs(Object sink, long rawPositionUs, long startMediaTimeUs, float speed) {
        if (sink == null || rawPositionUs == Long.MIN_VALUE) return rawPositionUs;
        synchronized (TIMELINE_LOCK) {
            SinkTimeline timeline = SINK_TIMELINES.get(sink);
            if (timeline == null || !timeline.hasSpeedDeviation) {
                return rawPositionUs;
            }
            double playedOutputUs = rawPositionUs - startMediaTimeUs;
            if (playedOutputUs <= 0.0) {
                return rawPositionUs;
            }
            double mappedInputUs = timeline.mapOutputUsToInputUs(playedOutputUs, speed);
            return startMediaTimeUs + Math.round(mappedInputUs);
        }
    }

    private static void logInfo(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    public static boolean postDelayedScaled(Handler handler, Runnable action, long delayMs) {
        if (handler == null || action == null) return false;
        return handler.postDelayed(action, scaleLyricsDelayMs(delayMs, activeSpeed()));
    }

    public static boolean postAtTimeScaled(Handler handler, Runnable action, long uptimeMillis) {
        if (handler == null || action == null) return false;
        long now = SystemClock.uptimeMillis();
        long delay = uptimeMillis - now;
        return handler.postAtTime(action, now + scaleLyricsDelayMs(delay, activeSpeed()));
    }

    public static boolean sendMessageDelayedScaled(Handler handler, Message msg, long delayMs) {
        if (handler == null || msg == null) return false;
        return handler.sendMessageDelayed(msg, scaleLyricsDelayMs(delayMs, activeSpeed()));
    }

    public static boolean sendEmptyMessageDelayedScaled(Handler handler, int what, long delayMs) {
        if (handler == null) return false;
        return handler.sendEmptyMessageDelayed(what, scaleLyricsDelayMs(delayMs, activeSpeed()));
    }

    public static boolean viewPostDelayedScaled(View view, Runnable action, long delayMs) {
        if (view == null || action == null) return false;
        return view.postDelayed(action, scaleLyricsDelayMs(delayMs, activeSpeed()));
    }

    static long scaleLyricsDelayMs(long delayMs, float speed) {
        if (delayMs <= 0L || delayMs > MAX_SCALABLE_DELAY_MS) return delayMs;
        if (!Float.isFinite(speed) || Math.abs(speed - 1.0f) < 0.005f) return delayMs;
        return Math.max(MIN_SCALED_DELAY_MS, Math.round(delayMs / speed));
    }

    public static PlaybackState.Builder setPlaybackStateScaled(PlaybackState.Builder builder,
                                                               int state, long position, float playbackSpeed) {
        return builder.setState(state, position, adjustPlaybackStateSpeed(state, playbackSpeed));
    }

    public static PlaybackState.Builder setPlaybackStateScaled(PlaybackState.Builder builder,
                                                               int state, long position, float playbackSpeed,
                                                               long updateTime) {
        return builder.setState(state, position, adjustPlaybackStateSpeed(state, playbackSpeed), updateTime);
    }

    private static float adjustPlaybackStateSpeed(int state, float speed) {
        return adjustPlaybackStateSpeed(state, speed, activeSpeed());
    }

    static float adjustPlaybackStateSpeed(int state, float speed, float activeSpeed) {
        if (state == PlaybackState.STATE_PLAYING && Math.abs(speed - 1.0f) < 0.005f) {
            return activeSpeed;
        }
        return speed;
    }

    static void recordFramesForTest(Object sink, int inFrames, int outFrames, int sampleRateHz) {
        synchronized (TIMELINE_LOCK) {
            SinkTimeline timeline = SINK_TIMELINES.get(sink);
            if (timeline == null) {
                timeline = new SinkTimeline();
                SINK_TIMELINES.put(sink, timeline);
            }
            timeline.recordFrames(inFrames, outFrames, sampleRateHz);
        }
    }

    static void clearTimelinesForTest() {
        synchronized (TIMELINE_LOCK) {
            PROCESSOR_TO_SINK.clear();
            SINK_TIMELINES.clear();
            lastDiagLogMs = 0L;
        }
    }

    public static SpeedPitchDsp.Params loadParams(Context context) {
        if (context == null) return SpeedPitchDsp.Params.defaults();
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(KEY_ENABLED, false);
        int preset = prefs.getInt(KEY_PRESET, SpeedPitchDsp.PRESET_NORMAL);
        float speed = prefs.getFloat(KEY_SPEED, 1.0f);
        float pitch = prefs.getFloat(KEY_PITCH, 0f);
        int reverb = prefs.getInt(KEY_REVERB, 0);
        boolean link = prefs.getBoolean(KEY_LINK, true);
        return new SpeedPitchDsp.Params(enabled, preset, speed, pitch, reverb, link);
    }

    public static void saveParams(Context context, SpeedPitchDsp.Params params) {
        if (params == null) return;
        float prevSpeed = activeSpeed();
        cachedParams = params;
        float nextSpeed = activeSpeed();
        if (context != null) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_ENABLED, params.enabled)
                    .putInt(KEY_PRESET, params.preset)
                    .putFloat(KEY_SPEED, params.speed)
                    .putFloat(KEY_PITCH, params.pitchSemitones)
                    .putInt(KEY_REVERB, params.reverbPercent)
                    .putBoolean(KEY_LINK, params.linkSpeedPitch)
                    .apply();
        }
        if (Math.abs(nextSpeed - prevSpeed) >= 0.005f) {
            Runnable listener = lyricsResyncListener;
            if (listener != null) {
                try {
                    listener.run();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static boolean shouldProcess(Object processor, int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return false;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.isActive()) return false;
        if (!SpeedPitchDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return false;
        return !EightDAudioController.isBypassedForBitPerfect(appContext);
    }

    public static int estimateOutputBytes(Object processor, int inputBytes,
                                          int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return 0;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.isActive()) return 0;
        if (!SpeedPitchDsp.isSupportedFormat(sampleRateHz, channelCount, encoding)) return 0;
        if (EightDAudioController.isBypassedForBitPerfect(appContext)) return 0;
        return SpeedPitchDsp.estimateOutputBytes(inputBytes, channelCount, encoding, p);
    }

    public static boolean process(Object processor, ByteBuffer input, ByteBuffer output,
                                  int sampleRateHz, int channelCount, int encoding) {
        if (!AudioQualityFeatures.speedPitch()) return false;
        SpeedPitchDsp.Params p = cachedParams;
        if (!p.isActive()) return false;
        SpeedPitchDsp dsp;
        synchronized (PROCESSORS) {
            dsp = PROCESSORS.get(processor);
            if (dsp == null) {
                dsp = new SpeedPitchDsp();
                PROCESSORS.put(processor, dsp);
            }
        }
        boolean ok = dsp.process(input, output, sampleRateHz, channelCount, encoding, p);
        if (ok) {
            recordFramesForProcessor(processor, dsp.lastInputFrames(), dsp.lastOutputFrames(), sampleRateHz);
        }
        return ok;
    }

    public static void flush(Object processor) {
        synchronized (PROCESSORS) {
            SpeedPitchDsp dsp = PROCESSORS.get(processor);
            if (dsp != null) dsp.flush();
        }
    }

    public static void reset(Object processor) {
        synchronized (PROCESSORS) {
            SpeedPitchDsp dsp = PROCESSORS.remove(processor);
            if (dsp != null) dsp.reset();
        }
    }
}

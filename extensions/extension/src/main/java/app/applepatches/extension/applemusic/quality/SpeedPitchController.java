package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;

import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.util.WeakHashMap;

/**
 * Runtime controller for Speed &amp; Pitch presets. All speed resampling, pitch shifting, and
 * Schroeder reverb run inside {@link SpeedPitchAudioProcessor} on ExoPlayer's audio thread via
 * {@link SpeedPitchDsp} — no cross-thread {@code MediaClock.setPlaybackParameters} mutations are
 * performed on {@code SVAudioRendererV2}.
 *
 * <p>Tracks a cumulative {@code (outputMs -> inputMs)} checkpoint table directly from the frames
 * consumed and emitted by {@link SpeedPitchDsp} so lyrics stay sample-accurate across long
 * inter-line sleeps, interludes, mid-song preset changes, late Lyrics opens, and switches back to
 * {@code 1.0x}. Resets cleanly on {@link #flush(Object)} / {@link #reset(Object)} (seeks and track
 * changes).
 */
public final class SpeedPitchController {
    private static final String PREFS_NAME = "applepatches_speed_pitch";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_PRESET = "preset";
    private static final String KEY_SPEED = "speed";
    private static final String KEY_PITCH = "pitch_st";
    private static final String KEY_REVERB = "reverb_pct";
    private static final String KEY_LINK = "link_speed_pitch";

    // Checkpoint ring buffer: 4096 entries @ 200ms = ~13.6 minutes of exact history (~64 KB).
    private static final int CP_CAP = 4096;
    private static final double CHECKPOINT_INTERVAL_MS = 200.0;
    private static final double LATE_OPEN_THRESHOLD_MS = 2500.0;
    private static final long BACKWARD_SEEK_THRESHOLD_MS = 500L;
    private static final long MAX_SCALABLE_DELAY_MS = 60_000L;
    private static final long MIN_SCALED_DELAY_MS = 16L;

    private static volatile Context appContext;
    private static volatile SpeedPitchDsp.Params cachedParams = SpeedPitchDsp.Params.defaults();
    private static final WeakHashMap<Object, SpeedPitchDsp> PROCESSORS = new WeakHashMap<>();

    private static final Object LYRICS_CLOCK_LOCK = new Object();
    private static WeakReference<Object> activeProcessor = new WeakReference<>(null);
    private static final double[] cpOutMs = new double[CP_CAP];
    private static final double[] cpInMs = new double[CP_CAP];
    private static int cpHead = 0;
    private static int cpCount = 0;
    private static double cumOutMs = 0.0;
    private static double cumInMs = 0.0;
    private static double lastCpOutMs = -CHECKPOINT_INTERVAL_MS;
    private static long anchorRawMs = 0L;
    private static boolean anchorResolved = false;
    private static long lastRawMs = -1L;

    private SpeedPitchController() {}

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

    /**
     * Converts a raw playback position (ms) from {@code AudioTrack} into the song's true timeline
     * position using the cumulative {@code (outputMs -> inputMs)} checkpoints recorded by
     * {@link SpeedPitchDsp}.
     */
    public static long adjustLyricsPositionMs(long rawPositionMs) {
        if (rawPositionMs < 0L) return rawPositionMs;
        return adjustLyricsPositionMs(rawPositionMs, activeSpeed());
    }

    static long adjustLyricsPositionMs(long rawPositionMs, float currentSpeed) {
        if (rawPositionMs < 0L) return rawPositionMs;
        synchronized (LYRICS_CLOCK_LOCK) {
            if (lastRawMs >= 0L && rawPositionMs < lastRawMs - BACKWARD_SEEK_THRESHOLD_MS) {
                // Backward jump (replay, seek, or next track) without an intervening flush.
                resetTimelineLocked();
                anchorRawMs = rawPositionMs;
                anchorResolved = true;
                lastRawMs = rawPositionMs;
                return rawPositionMs;
            }
            if (!anchorResolved) {
                // If AudioProcessor has already emitted more than initial buffer-ahead, the user
                // opened Lyrics mid-song; back-compute anchorRawMs so Lyrics snaps right to the
                // current song line instead of starting behind.
                if (cumOutMs > LATE_OPEN_THRESHOLD_MS) {
                    anchorRawMs = Math.max(0L, rawPositionMs - Math.round(cumOutMs));
                } else {
                    anchorRawMs = rawPositionMs;
                }
                anchorResolved = true;
            }
            lastRawMs = rawPositionMs;

            if (cpCount == 0) {
                if (Math.abs(currentSpeed - 1.0f) < 0.005f) {
                    // Pure passthrough at 1.0x: track anchor tightly so a mid-song speed switch
                    // starts measuring right from the switch point.
                    anchorRawMs = rawPositionMs;
                    return rawPositionMs;
                }
                // Active speed selected before the first checkpoint arrives: extrapolate cleanly.
                double relOut = Math.max(0.0, rawPositionMs - anchorRawMs);
                return Math.max(0L, Math.round(anchorRawMs + relOut * currentSpeed));
            }

            double relOut = rawPositionMs - anchorRawMs;
            if (relOut <= 0.0) {
                return Math.max(0L, rawPositionMs);
            }
            double mappedIn = interpolateInputMsLocked(relOut, currentSpeed);
            return Math.max(0L, Math.round(anchorRawMs + mappedIn));
        }
    }

    /**
     * Scales a relative {@link Handler#postDelayed(Runnable, long)} delay inside the lyrics view
     * so timers wake up on the beat at non-1.0x playback speeds.
     */
    public static boolean postDelayedScaled(Handler handler, Runnable action, long delayMs) {
        if (handler == null || action == null) return false;
        long scaled = scaleLyricsDelayMs(delayMs, activeSpeed());
        return handler.postDelayed(action, scaled);
    }

    static long scaleLyricsDelayMs(long delayMs, float speed) {
        if (delayMs <= 0L || delayMs > MAX_SCALABLE_DELAY_MS) return delayMs;
        if (!Float.isFinite(speed) || Math.abs(speed - 1.0f) < 0.005f) return delayMs;
        return Math.max(MIN_SCALED_DELAY_MS, Math.round(delayMs / speed));
    }

    static void recordProcessedFrames(Object processor, int inputFrames, int outputFrames, int sampleRateHz) {
        if (inputFrames <= 0 || sampleRateHz <= 0) return;
        double inDeltaMs = inputFrames * 1000.0 / sampleRateHz;
        double outDeltaMs = outputFrames * 1000.0 / sampleRateHz;
        synchronized (LYRICS_CLOCK_LOCK) {
            if (processor != null) {
                activeProcessor = new WeakReference<>(processor);
            }
            if (cpCount == 0) {
                pushCheckpointLocked(0.0, 0.0);
                lastCpOutMs = 0.0;
            }
            cumInMs += inDeltaMs;
            cumOutMs += outDeltaMs;
            if (cumOutMs - lastCpOutMs >= CHECKPOINT_INTERVAL_MS) {
                pushCheckpointLocked(cumOutMs, cumInMs);
                lastCpOutMs = cumOutMs;
            }
        }
    }

    private static void pushCheckpointLocked(double outMs, double inMs) {
        int idx;
        if (cpCount < CP_CAP) {
            idx = (cpHead + cpCount) % CP_CAP;
            cpCount++;
        } else {
            // Ring full: overwrite oldest entry and advance head.
            idx = cpHead;
            cpHead = (cpHead + 1) % CP_CAP;
        }
        cpOutMs[idx] = outMs;
        cpInMs[idx] = inMs;
    }

    private static double interpolateInputMsLocked(double relOut, float currentSpeed) {
        int oldestIdx = cpHead;
        int newestIdx = (cpHead + cpCount - 1) % CP_CAP;
        double oldestOut = cpOutMs[oldestIdx];
        double oldestIn = cpInMs[oldestIdx];
        double newestOut = cpOutMs[newestIdx];
        double newestIn = cpInMs[newestIdx];

        if (relOut <= oldestOut) {
            return Math.max(0.0, oldestIn - (oldestOut - relOut) * currentSpeed);
        }
        if (relOut >= newestOut) {
            // If playback is running ahead of the last checkpoint (either small buffer gap or
            // user switched back to 1.0x passthrough mid-song), extrapolate using current speed.
            double baseIn = newestIn;
            double baseOut = newestOut;
            if (Math.abs(currentSpeed - 1.0f) >= 0.005f && cumOutMs > newestOut) {
                return cumInMs + (relOut - cumOutMs) * currentSpeed;
            }
            return baseIn + (relOut - baseOut) * currentSpeed;
        }

        // Binary search in circular buffer [0 .. cpCount - 1]
        int lo = 0;
        int hi = cpCount - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            int idx = (cpHead + mid) % CP_CAP;
            if (cpOutMs[idx] <= relOut) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        int i0 = (cpHead + lo) % CP_CAP;
        int i1 = (cpHead + hi) % CP_CAP;
        double o0 = cpOutMs[i0];
        double o1 = cpOutMs[i1];
        double span = o1 - o0;
        if (span <= 1e-6) return cpInMs[i1];
        double t = (relOut - o0) / span;
        return cpInMs[i0] + (cpInMs[i1] - cpInMs[i0]) * t;
    }

    private static void resetTimelineLocked() {
        cpHead = 0;
        cpCount = 0;
        cumOutMs = 0.0;
        cumInMs = 0.0;
        lastCpOutMs = -CHECKPOINT_INTERVAL_MS;
        anchorRawMs = 0L;
        anchorResolved = false;
        lastRawMs = -1L;
    }

    static void resetLyricsClockForTest() {
        synchronized (LYRICS_CLOCK_LOCK) {
            resetTimelineLocked();
            activeProcessor = new WeakReference<>(null);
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
        SpeedPitchDsp.Params prev = cachedParams;
        cachedParams = params;
        boolean wasActive = prev != null && prev.enabled && Math.abs(prev.speed - 1.0f) >= 0.005f;
        boolean nowActive = params.enabled && Math.abs(params.speed - 1.0f) >= 0.005f;
        if (!wasActive && nowActive) {
            // Transitioning from 1.0x passthrough into active resampling without a flush:
            // anchor the new checkpoint stream to the last observed playback position.
            synchronized (LYRICS_CLOCK_LOCK) {
                if (cpCount > 0 && lastRawMs >= 0L) {
                    // Flush stale prior speed checkpoint tail at current virtual position.
                    double currentVirtual = anchorResolved
                            ? anchorRawMs + interpolateInputMsLocked(Math.max(0.0, lastRawMs - anchorRawMs), 1.0f)
                            : lastRawMs;
                    long nextAnchor = Math.max(0L, Math.round(currentVirtual));
                    cpHead = 0;
                    cpCount = 0;
                    cumOutMs = 0.0;
                    cumInMs = 0.0;
                    lastCpOutMs = -CHECKPOINT_INTERVAL_MS;
                    anchorRawMs = nextAnchor;
                    anchorResolved = true;
                } else if (lastRawMs >= 0L) {
                    anchorRawMs = lastRawMs;
                    anchorResolved = true;
                }
            }
        }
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
            recordProcessedFrames(processor, dsp.lastInputFrames(), dsp.lastOutputFrames(), sampleRateHz);
        }
        return ok;
    }

    public static void flush(Object processor) {
        synchronized (PROCESSORS) {
            SpeedPitchDsp dsp = PROCESSORS.get(processor);
            if (dsp != null) dsp.flush();
        }
        synchronized (LYRICS_CLOCK_LOCK) {
            Object current = activeProcessor.get();
            if (current == null || current == processor) {
                resetTimelineLocked();
            }
        }
    }

    public static void reset(Object processor) {
        synchronized (PROCESSORS) {
            SpeedPitchDsp dsp = PROCESSORS.remove(processor);
            if (dsp != null) dsp.reset();
        }
        synchronized (LYRICS_CLOCK_LOCK) {
            Object current = activeProcessor.get();
            if (current == null || current == processor) {
                resetTimelineLocked();
                activeProcessor = new WeakReference<>(null);
            }
        }
    }
}

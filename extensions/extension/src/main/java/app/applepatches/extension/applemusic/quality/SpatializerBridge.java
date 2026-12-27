package app.applepatches.extension.applemusic.quality;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.Spatializer;
import android.os.Build;
import android.util.Log;

import java.util.concurrent.Executor;

/**
 * Bridges Apple Music's AudioTrack creation and Audio Quality Sheet with Android 13+'s
 * native {@link Spatializer} API (Google Pixel open Spatializer + Sony head tracking,
 * and safe non-double-processed routing on Samsung Galaxy One UI).
 */
public final class SpatializerBridge {
    private static final String TAG = "ApplepatchesSpatial";

    public static final int LEVEL_NONE = 0;
    public static final int LEVEL_MULTICHANNEL = 1;
    public static final int LEVEL_OTHER = 2;

    private static volatile Object stateListener;
    private static volatile Object headTrackerListener;
    private static volatile Spatializer subscribedSpatializer;

    private SpatializerBridge() {}

    static final class PlatformState {
        static final PlatformState UNAVAILABLE = new PlatformState(LEVEL_NONE, false, false, false);
        final int immersiveLevel;
        final boolean available;
        final boolean enabled;
        final boolean headTrackerAvailable;

        PlatformState(int immersiveLevel, boolean available, boolean enabled, boolean headTrackerAvailable) {
            this.immersiveLevel = immersiveLevel;
            this.available = available;
            this.enabled = enabled;
            this.headTrackerAvailable = headTrackerAvailable;
        }
    }

    static PlatformState queryPlatformState(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 32) {
            return PlatformState.UNAVAILABLE;
        }
        try {
            AudioManager am = context.getSystemService(AudioManager.class);
            if (am == null) return PlatformState.UNAVAILABLE;
            Spatializer sp = am.getSpatializer();
            if (sp == null) return PlatformState.UNAVAILABLE;
            int level = sp.getImmersiveAudioLevel();
            boolean available = sp.isAvailable();
            boolean enabled = sp.isEnabled();
            boolean headTracker = Build.VERSION.SDK_INT >= 33 && sp.isHeadTrackerAvailable();
            return new PlatformState(level, available, enabled, headTracker);
        } catch (Throwable t) {
            Log.w(TAG, "Spatializer query failed", t);
            return PlatformState.UNAVAILABLE;
        }
    }

    static synchronized void startListening(Context context, Runnable onChange) {
        if (context == null || onChange == null || Build.VERSION.SDK_INT < 32) return;
        stopListening();
        try {
            AudioManager am = context.getSystemService(AudioManager.class);
            if (am == null) return;
            Spatializer sp = am.getSpatializer();
            if (sp == null) return;
            Executor main = context.getMainExecutor();
            Spatializer.OnSpatializerStateChangedListener sl = new Spatializer.OnSpatializerStateChangedListener() {
                @Override
                public void onSpatializerEnabledChanged(Spatializer spat, boolean enabled) {
                    onChange.run();
                }

                @Override
                public void onSpatializerAvailableChanged(Spatializer spat, boolean available) {
                    onChange.run();
                }
            };
            sp.addOnSpatializerStateChangedListener(main, sl);
            stateListener = sl;
            if (Build.VERSION.SDK_INT >= 33) {
                Spatializer.OnHeadTrackerAvailableListener htl = (spat, available) -> onChange.run();
                sp.addOnHeadTrackerAvailableListener(main, htl);
                headTrackerListener = htl;
            }
            subscribedSpatializer = sp;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to subscribe to Spatializer callbacks", t);
            stopListening();
        }
    }

    static synchronized void stopListening() {
        Spatializer sp = subscribedSpatializer;
        if (sp != null && Build.VERSION.SDK_INT >= 32) {
            try {
                if (stateListener instanceof Spatializer.OnSpatializerStateChangedListener sl) {
                    sp.removeOnSpatializerStateChangedListener(sl);
                }
            } catch (Throwable ignored) {
            }
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    if (headTrackerListener instanceof Spatializer.OnHeadTrackerAvailableListener htl) {
                        sp.removeOnHeadTrackerAvailableListener(htl);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        subscribedSpatializer = null;
        stateListener = null;
        headTrackerListener = null;
    }

    /**
     * Adjusts {@link AudioAttributes} for Android 12L+/13+ Spatializer behavior:
     * <ul>
     *   <li>Apple's pre-rendered binaural mix or active built-in spatial DSP sets
     *       {@code setIsContentSpatialized(true)} so Pixel Spatializer / Samsung Dolby Atmos
     *       will not double-process the audio.</li>
     *   <li>{@link SpatialDsp#MODE_CLEAN_STEREO} sets {@code SPATIALIZATION_BEHAVIOR_NEVER}.</li>
     *   <li>{@link SpatialDsp#MODE_OS_SPATIALIZER} on non-binaural content sets
     *       {@code SPATIALIZATION_BEHAVIOR_AUTO} + {@code setIsContentSpatialized(false)}
     *       so Pixel Spatializer + Sony head tracking (and Samsung Atmos) can engage.</li>
     * </ul>
     */
    static AudioAttributes adjustAttributes(AudioAttributes original, int mode, boolean alreadySpatialized) {
        if (original == null || Build.VERSION.SDK_INT < 32) return original;
        boolean markPreSpatialized = alreadySpatialized
                || mode == SpatialDsp.MODE_CROSSFEED
                || mode == SpatialDsp.MODE_STEREO_UPMIX
                || mode == SpatialDsp.MODE_BINAURAL_ATMOS;
        boolean neverSpatialize = !markPreSpatialized && mode == SpatialDsp.MODE_CLEAN_STEREO;
        if (!markPreSpatialized && !neverSpatialize && mode != SpatialDsp.MODE_OS_SPATIALIZER) {
            return original;
        }
        try {
            AudioAttributes.Builder builder = new AudioAttributes.Builder()
                    .setUsage(original.getUsage())
                    .setContentType(original.getContentType())
                    .setFlags(original.getFlags());
            if (Build.VERSION.SDK_INT >= 29) {
                builder.setAllowedCapturePolicy(original.getAllowedCapturePolicy());
            }
            if (neverSpatialize) {
                builder.setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_NEVER);
            } else {
                builder.setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_AUTO);
                builder.setIsContentSpatialized(markPreSpatialized);
            }
            return builder.build();
        } catch (Throwable t) {
            Log.w(TAG, "Failed to adjust AudioAttributes for Spatializer", t);
            return original;
        }
    }

    /**
     * Hooked into DefaultAudioSink$Configuration.createAudioTrackV21() after USB bit-perfect check.
     * Returns {@code null} when no spatial attribute adjustment is needed so Apple Music builds
     * the AudioTrack normally.
     */
    public static AudioTrack tryCreateSpatialAudioTrack(
            AudioAttributes audioAttributes,
            int sampleRateHz,
            int channelMask,
            int exoOutputEncoding,
            int bufferSizeBytes,
            int audioSessionId) {
        if (!AudioQualityFeatures.spatialAudio() || Build.VERSION.SDK_INT < 32 || audioAttributes == null) {
            return null;
        }
        if (audioAttributes.getUsage() != AudioAttributes.USAGE_MEDIA) {
            return null;
        }
        SpatialDsp.Params params = SpatialAudioController.currentParams();
        boolean binauralPlaying = SpatialRenditions.playingBinaural();
        boolean needsAdjust = binauralPlaying
                || params.mode == SpatialDsp.MODE_CLEAN_STEREO
                || params.mode == SpatialDsp.MODE_OS_SPATIALIZER
                || params.usesBuiltInDsp();
        if (!needsAdjust) return null;

        // Avoid interfering with compressed passthrough bitstreams.
        if (exoOutputEncoding != AudioQualityModels.ENCODING_PCM_16BIT
                && exoOutputEncoding != AudioQualityModels.ENCODING_PCM_24BIT_PACKED
                && exoOutputEncoding != AudioQualityModels.EXO_ENCODING_PCM_24BIT
                && exoOutputEncoding != AudioQualityModels.ENCODING_PCM_FLOAT
                && exoOutputEncoding != AudioQualityModels.ENCODING_PCM_32BIT
                && exoOutputEncoding != AudioQualityModels.EXO_ENCODING_PCM_32BIT) {
            return null;
        }

        int platformEncoding;
        switch (exoOutputEncoding) {
            case AudioQualityModels.EXO_ENCODING_PCM_24BIT:
                platformEncoding = AudioFormat.ENCODING_PCM_24BIT_PACKED;
                break;
            case AudioQualityModels.EXO_ENCODING_PCM_32BIT:
                platformEncoding = AudioFormat.ENCODING_PCM_32BIT;
                break;
            default:
                platformEncoding = exoOutputEncoding;
                break;
        }

        AudioAttributes adjusted = adjustAttributes(audioAttributes, params.mode, binauralPlaying);
        if (adjusted == audioAttributes) return null;

        try {
            AudioFormat format = new AudioFormat.Builder()
                    .setSampleRate(sampleRateHz)
                    .setChannelMask(channelMask)
                    .setEncoding(platformEncoding)
                    .build();
            int minBuf = AudioTrack.getMinBufferSize(sampleRateHz, channelMask, platformEncoding);
            if (minBuf <= 0) return null;
            int targetBuf = Math.max(minBuf, bufferSizeBytes);
            AudioTrack.Builder builder = new AudioTrack.Builder()
                    .setAudioAttributes(adjusted)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(targetBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM);
            if (audioSessionId > 0) {
                builder.setSessionId(audioSessionId);
            }
            AudioTrack track = builder.build();
            if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                track.release();
                return null;
            }
            return track;
        } catch (Throwable t) {
            Log.w(TAG, "Spatial AudioTrack creation fell back to default", t);
            return null;
        }
    }
}

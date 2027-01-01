package app.applepatches.extension.applemusic.quality;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared registry allowing independent audio-pipeline patches (such as On-device vocal
 * separation and Spatial Audio) to coexist on the same ExoPlayer renderer and AudioSink
 * hooks without duplicating method overrides.
 */
public final class AudioPipelineHooks {
    public interface PassthroughPolicy {
        /** Return {@code false} to force MediaCodec PCM decoding instead of bitstream passthrough. */
        boolean allowPassthrough(String mimeType);
    }

    private static final CopyOnWriteArrayList<PassthroughPolicy> PASSTHROUGH_POLICIES =
            new CopyOnWriteArrayList<>();
    private static final String SING_PROCESSOR_CLASS =
            "app.applepatches.extension.applemusic.sing.SingAudioProcessor";
    private static final String SPATIAL_PROCESSOR_CLASS =
            "app.applepatches.extension.applemusic.quality.SpatialAudioProcessor";
    private static final String EIGHT_D_PROCESSOR_CLASS =
            "app.applepatches.extension.applemusic.quality.EightDAudioProcessor";
    private static final String AUTOMIX_PROCESSOR_CLASS =
            "app.applepatches.extension.applemusic.automix.AutoMixAudioProcessor";
    private static final String EQ_PROCESSOR_CLASS =
            "app.applepatches.extension.applemusic.quality.EqualizerAudioProcessor";
    private static final String SPEED_PITCH_PROCESSOR_CLASS =
            "app.applepatches.extension.applemusic.quality.SpeedPitchAudioProcessor";
    private static final String SILENCE_TRIMMER_PROCESSOR_CLASS =
            "app.applepatches.extension.applemusic.quality.SilenceTrimmerAudioProcessor";

    private AudioPipelineHooks() {}

    public static void registerPassthroughPolicy(PassthroughPolicy policy) {
        if (policy != null && !PASSTHROUGH_POLICIES.contains(policy)) {
            PASSTHROUGH_POLICIES.add(policy);
        }
    }

    /**
     * Called by SVMediaCodecAudioRenderer.allowPassthrough(int, String).
     * Returns {@code false} if any registered consumer needs decoded PCM for this MIME type.
     */
    public static boolean shouldAllowPassthrough(String mimeType) {
        for (PassthroughPolicy policy : PASSTHROUGH_POLICIES) {
            try {
                if (!policy.allowPassthrough(mimeType)) {
                    return false;
                }
            } catch (Throwable ignored) {
                // Keep playback safe if a policy throws.
            }
        }
        return true;
    }

    /**
     * Returns {@code true} if the given processor array contains a processor appended by
     * an Apple Patches audio pipeline patch.
     */
    public static boolean hasAppendedProcessor(Object[] processors) {
        if (processors == null || processors.length == 0) return false;
        for (Object processor : processors) {
            if (processor == null) continue;
            String name = processor.getClass().getName();
            if (SING_PROCESSOR_CLASS.equals(name)
                    || SPATIAL_PROCESSOR_CLASS.equals(name)
                    || EIGHT_D_PROCESSOR_CLASS.equals(name)
                    || AUTOMIX_PROCESSOR_CLASS.equals(name)
                    || EQ_PROCESSOR_CLASS.equals(name)
                    || SPEED_PITCH_PROCESSOR_CLASS.equals(name)
                    || SILENCE_TRIMMER_PROCESSOR_CLASS.equals(name)) {
                return true;
            }
        }
        return false;
    }
}

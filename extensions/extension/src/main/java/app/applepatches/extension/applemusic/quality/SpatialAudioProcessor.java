package app.applepatches.extension.applemusic.quality;

/**
 * ExoPlayer {@code BaseAudioProcessor} shell bound at patch time by {@code SpatialAudioPatch}.
 * Mirrors {@code SingAudioProcessor} so the extension compiles without an ExoPlayer dependency.
 */
public final class SpatialAudioProcessor {
    public SpatialAudioProcessor() {}
}

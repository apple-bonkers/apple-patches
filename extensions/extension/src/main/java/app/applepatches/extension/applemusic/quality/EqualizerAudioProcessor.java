package app.applepatches.extension.applemusic.quality;

/**
 * ExoPlayer {@code BaseAudioProcessor} shell bound at patch time by {@code EqualizerPatch}.
 * Mirrors {@code EightDAudioProcessor} so the extension compiles without an ExoPlayer dependency.
 */
public final class EqualizerAudioProcessor {
    public EqualizerAudioProcessor() {}
}

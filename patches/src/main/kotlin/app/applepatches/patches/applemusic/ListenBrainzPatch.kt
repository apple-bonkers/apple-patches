package app.applepatches.patches.applemusic

import app.morphe.patcher.patch.bytecodePatch

private const val LISTENBRAINZ = "Lapp/applepatches/extension/applemusic/listenbrainz/ListenBrainzScrobbler;"

private val listenBrainzStrings = settingsStrings("listenbrainz", "strings")

@Suppress("unused")
val listenBrainzPatch = bytecodePatch(
    name = "ListenBrainz scrobbling",
    description = "Scrobbles played tracks and sends Now Playing updates to ListenBrainz using your personal user token. Configure in Apple Patches > Services.",
    default = false,
) {
    category("Integrations & Auto")
    compatibleWith(appleMusicCompatibility)
    dependsOn(appleMusicSettingsPatch, listenBrainzStrings)
    extendWith("extensions/extension.mpe")

    execute {
        observePlaybackSessions(LISTENBRAINZ)
        enableSettingsEntry("listenBrainz")
    }
}

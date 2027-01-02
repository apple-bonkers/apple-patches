package app.applepatches.patches.applemusic

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode

private const val PLAYBACK_CTRL = "Lcom/apple/android/music/playback/controller/LocalMediaPlayerController;"
private const val MEDIA_PLAYER = "Lcom/apple/android/music/playback/player/MediaPlayer;"
private const val QUEUE_ITEM = "Lcom/apple/android/music/playback/model/PlayerQueueItem;"
private const val SLEEP_TIMER = "Lapp/applepatches/extension/applemusic/playback/SleepTimerController;"

private val sleepTimerStrings = settingsStrings("sleeptimer", "strings")

@Suppress("unused")
val sleepTimerPatch = bytecodePatch(
    name = "Sleep timer",
    description = "Adds a sleep timer under Apple Patches > Audio with preset durations, custom minutes, end-of-track stop, and optional 15-second fade out.",
    default = false,
) {
    category("Audio & Playback")
    dependsOn(appleMusicSettingsPatch, sleepTimerStrings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $SLEEP_TIMER->initialize(Landroid/content/Context;)V",
        )

        val local = mutableClassDefBy(PLAYBACK_CTRL)
        fun method(name: String, vararg params: String) = local.methods.single {
            it.name == name && it.parameterTypes == params.toList() && it.returnType == "V"
        }

        method("play").addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $SLEEP_TIMER->onPlay(Ljava/lang/Object;)V",
        )
        for (name in listOf("pause", "stop", "release")) {
            method(name).addInstruction(
                0,
                "invoke-static/range {p0 .. p0}, $SLEEP_TIMER->onStopOrRelease(Ljava/lang/Object;)V",
            )
        }
        method("onItemEnded", MEDIA_PLAYER, QUEUE_ITEM, "J").addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $SLEEP_TIMER->onTrackBoundary(Ljava/lang/Object;)V",
        )
        method("onPlaybackIndexChanged", MEDIA_PLAYER, "I", "I").addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $SLEEP_TIMER->onTrackBoundary(Ljava/lang/Object;)V",
        )

        enableSettingsEntry("sleepTimer")
    }
}

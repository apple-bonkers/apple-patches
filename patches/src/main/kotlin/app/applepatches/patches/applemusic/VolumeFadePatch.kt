package app.applepatches.patches.applemusic

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode

private const val PLAYBACK_CTRL = "Lcom/apple/android/music/playback/controller/LocalMediaPlayerController;"
private const val VOLUME_FADE = "Lapp/applepatches/extension/applemusic/playback/VolumeFadeController;"

private val volumeFadeStrings = settingsStrings("volumefade", "strings")

@Suppress("unused")
val volumeFadePatch = bytecodePatch(
    name = "Volume fade",
    description = "Smoothly ramps volume down before pausing, up when resuming, and optionally on seek. Configurable under Apple Patches > Audio.",
    default = false,
) {
    category("Audio & Playback")
    dependsOn(appleMusicSettingsPatch, volumeFadeStrings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $VOLUME_FADE->initialize(Landroid/content/Context;)V",
        )

        val local = mutableClassDefBy(PLAYBACK_CTRL)
        fun method(name: String, vararg params: String) = local.methods.single {
            it.name == name && it.parameterTypes == params.toList() && it.returnType == "V"
        }

        val pauseMethod = method("pause")
        val pauseImpl = checkNotNull(pauseMethod.implementation) {
            "Missing implementation for $PLAYBACK_CTRL.pause()"
        }
        check(pauseImpl.registerCount >= 2) {
            "Expected at least 1 local register in $PLAYBACK_CTRL.pause(), found ${pauseImpl.registerCount}"
        }
        pauseMethod.addInstructionsWithLabels(
            0,
            """
                invoke-static/range {p0 .. p0}, $VOLUME_FADE->shouldDelayPause(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :applepatches_real_pause
                return-void
            """,
            ExternalLabel("applepatches_real_pause", pauseMethod.getInstruction(0)),
        )
        method("play").addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $VOLUME_FADE->onPlay(Ljava/lang/Object;)V",
        )
        method("seekToPosition", "J").addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $VOLUME_FADE->onSeek(Ljava/lang/Object;)V",
        )
        for (name in listOf("stop", "release")) {
            method(name).addInstruction(
                0,
                "invoke-static/range {p0 .. p0}, $VOLUME_FADE->onStopOrRelease(Ljava/lang/Object;)V",
            )
        }

        enableSettingsEntry("volumeFade")
    }
}

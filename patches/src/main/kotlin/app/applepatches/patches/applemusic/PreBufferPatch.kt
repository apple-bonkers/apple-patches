package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode

private const val PREBUFFER_CONTROLLER = "Lapp/applepatches/extension/applemusic/quality/PreBufferController;"

private object DefaultLoadControlInit : Fingerprint(
    definingClass = "Lcom/google/android/exoplayer2/DefaultLoadControl;",
    name = "<init>",
    returnType = "V",
    custom = { method, _ ->
        val params = method.parameterTypes
        params.size >= 5 && params[0].contains("Allocator") && params.subList(1, 5).all { it == "I" }
    },
)

private val preBufferStrings = settingsStrings("prebuffer", "strings")

@Suppress("unused")
val preBufferPatch = bytecodePatch(
    name = "Pre-buffer tuning",
    description = "Adds Normal, Balanced, High, and Lossless Max presets tuning ExoPlayer's in-memory pre-buffer durations under Apple Patches > Audio without modifying disk cache.",
    default = false,
) {
    category("Audio & Playback")
    dependsOn(audioQualityBasePatch, appleMusicSettingsPatch, preBufferStrings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        enableAudioQualityFeature("preBuffer")

        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $PREBUFFER_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        val init = DefaultLoadControlInit.method
        val impl = checkNotNull(init.implementation)
        val lastIdx = impl.instructions.lastIndex
        check(lastIdx >= 0 && impl.instructions[lastIdx].opcode == Opcode.RETURN_VOID) {
            "Expected return-void at end of DefaultLoadControl.<init>."
        }
        // Apply buffer durations after DefaultLoadControl finishes initializing and validating
        // Apple Music's customized minBufferAudioMs/minBufferVideoMs/maxBufferMs fields.
        init.addInstruction(
            lastIdx,
            "invoke-static/range {p0 .. p0}, $PREBUFFER_CONTROLLER->applyToLoadControl(Ljava/lang/Object;)V",
        )
    }
}

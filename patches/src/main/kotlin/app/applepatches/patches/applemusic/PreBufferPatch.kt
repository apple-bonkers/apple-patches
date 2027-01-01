package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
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
        val regCount = checkNotNull(init.implementation).registerCount
        check(regCount >= 6) { "Unexpected register count in DefaultLoadControl.<init>: $regCount" }
        // In ExoPlayer 2 DefaultLoadControl.<init>(allocator, minBufferMs, maxBufferMs,
        // bufferForPlaybackMs, bufferForPlaybackAfterRebufferMs, ...), args map to p2..p5.
        init.addInstructions(
            0,
            """
                invoke-static/range {p2 .. p2}, $PREBUFFER_CONTROLLER->resolveMinBufferMs(I)I
                move-result p2
                invoke-static/range {p3 .. p3}, $PREBUFFER_CONTROLLER->resolveMaxBufferMs(I)I
                move-result p3
                invoke-static/range {p4 .. p4}, $PREBUFFER_CONTROLLER->resolvePlaybackBufferMs(I)I
                move-result p4
                invoke-static/range {p5 .. p5}, $PREBUFFER_CONTROLLER->resolveRebufferMs(I)I
                move-result p5
            """,
        )
    }
}

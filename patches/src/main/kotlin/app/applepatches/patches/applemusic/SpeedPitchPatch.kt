package app.applepatches.patches.applemusic

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val SP_PROCESSOR = "Lapp/applepatches/extension/applemusic/quality/SpeedPitchAudioProcessor;"
private const val SP_CONTROLLER = "Lapp/applepatches/extension/applemusic/quality/SpeedPitchController;"
private const val SP_BUFFER = "Ljava/nio/ByteBuffer;"
private const val SP_LYRICS_FRAGMENT = "Lcom/apple/android/music/player/fragment/PlayerLyricsViewFragment;"
private const val SP_LYRICS_FRAGMENT_PREFIX = "Lcom/apple/android/music/player/fragment/PlayerLyricsViewFragment\$"

private val speedPitchStrings = settingsStrings("speedpitch", "strings")

@Suppress("unused")
val speedPitchPatch = bytecodePatch(
    name = "Speed and pitch presets",
    description = "Adds Nightcore, Slowed + Reverb, Daycore, and custom speed, pitch, and reverb controls under Apple Patches > Audio and the Now Playing audio quality sheet. Keeps synced lyrics aligned with the active playback speed.",
    default = false,
) {
    dependsOn(audioQualityBasePatch, audioPipelineHookPatch, appleMusicSettingsPatch, speedPitchStrings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        enableAudioQualityFeature("speedPitch")

        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $SP_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        mutableClassDefBy(SP_PROCESSOR).bindSpeedPitchProcessor()
        registerAudioProcessor(SP_PROCESSOR)
        wrapLyricsPositionReads()
    }
}

private fun BytecodePatchContext.wrapLyricsPositionReads() {
    classDefForEach { classDef ->
        if (classDef.type != SP_LYRICS_FRAGMENT && !classDef.type.startsWith(SP_LYRICS_FRAGMENT_PREFIX)) {
            return@classDefForEach
        }
        val mutableClass = mutableClassDefBy(classDef.type)
        for (method in mutableClass.methods) {
            val impl = method.implementation ?: continue
            val insns = impl.instructions
            // 1. Scale Handler.postDelayed(Runnable, J)Z so lyric timers wake up on the beat.
            for (i in insns.indices) {
                val insn = insns[i]
                if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) continue
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (ref.definingClass != "Landroid/os/Handler;" ||
                    ref.name != "postDelayed" ||
                    ref.parameterTypes != listOf("Ljava/lang/Runnable;", "J") ||
                    ref.returnType != "Z"
                ) continue
                val replacement = if (insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE && insn is RegisterRangeInstruction) {
                    val start = insn.startRegister
                    val end = start + insn.registerCount - 1
                    "invoke-static/range {v$start .. v$end}, $SP_CONTROLLER->postDelayedScaled(Landroid/os/Handler;Ljava/lang/Runnable;J)Z"
                } else if (insn is FiveRegisterInstruction) {
                    "invoke-static {v${insn.registerC}, v${insn.registerD}, v${insn.registerE}, v${insn.registerF}}, $SP_CONTROLLER->postDelayedScaled(Landroid/os/Handler;Ljava/lang/Runnable;J)Z"
                } else {
                    continue
                }
                method.replaceInstruction(i, replacement)
            }
            // 2. Map raw AudioTrack getCurrentPosition()J onto the resampled song timeline.
            val hits = mutableListOf<Pair<Int, Int>>()
            for (i in 0 until insns.size - 1) {
                val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (ref.name == "getCurrentPosition" && ref.parameterTypes.isEmpty() && ref.returnType == "J") {
                    val move = insns[i + 1]
                    if (move.opcode == Opcode.MOVE_RESULT_WIDE && move is OneRegisterInstruction) {
                        hits.add((i + 2) to move.registerA)
                    }
                }
            }
            for ((insertAt, regA) in hits.asReversed()) {
                val regB = regA + 1
                method.addInstructions(
                    insertAt,
                    """
                        invoke-static/range {v$regA .. v$regB}, $SP_CONTROLLER->adjustLyricsPositionMs(J)J
                        move-result-wide v$regA
                    """,
                )
            }
        }
    }
}

private fun MutableClass.bindSpeedPitchProcessor() {
    setSuperClass(PIPELINE_BASE_PROCESSOR)
    methods.single { it.name == "<init>" }.replaceInstruction(
        0, "invoke-direct {p0}, $PIPELINE_BASE_PROCESSOR-><init>()V",
    )

    addSpMethod(
        name = "appendTo",
        parameters = listOf(PIPELINE_AUDIO_PROCESSORS),
        returnType = PIPELINE_AUDIO_PROCESSORS,
        registers = 4,
        accessFlags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
        body = """
            array-length v0, p0
            add-int/lit8 v1, v0, 0x1
            invoke-static {p0, v1}, Ljava/util/Arrays;->copyOf([Ljava/lang/Object;I)[Ljava/lang/Object;
            move-result-object v1
            check-cast v1, $PIPELINE_AUDIO_PROCESSORS
            new-instance v2, $SP_PROCESSOR
            invoke-direct {v2}, $SP_PROCESSOR-><init>()V
            aput-object v2, v1, v0
            return-object v1
        """,
    )

    addSpMethod(
        name = "onConfigure",
        parameters = listOf(PIPELINE_AUDIO_FORMAT),
        returnType = PIPELINE_AUDIO_FORMAT,
        registers = 2,
        body = """
            return-object p1
        """,
    )

    addSpMethod(
        name = "queueInput",
        parameters = listOf(SP_BUFFER),
        returnType = "V",
        registers = 14,
        body = """
            invoke-virtual {p1}, Ljava/nio/Buffer;->remaining()I
            move-result v0
            if-nez v0, :have_bytes
            return-void
            :have_bytes
            iget-object v1, p0, $PIPELINE_BASE_PROCESSOR->inputAudioFormat:$PIPELINE_AUDIO_FORMAT
            iget v9, v1, $PIPELINE_AUDIO_FORMAT->sampleRate:I
            iget v10, v1, $PIPELINE_AUDIO_FORMAT->channelCount:I
            iget v11, v1, $PIPELINE_AUDIO_FORMAT->encoding:I
            move-object/from16 v6, p0
            move v7, v0
            move v8, v9
            move v9, v10
            move v10, v11
            invoke-static/range {v6 .. v10}, $SP_CONTROLLER->estimateOutputBytes(Ljava/lang/Object;IIII)I
            move-result v3
            if-lez v3, :passthrough
            iget v9, v1, $PIPELINE_AUDIO_FORMAT->sampleRate:I
            iget v10, v1, $PIPELINE_AUDIO_FORMAT->channelCount:I
            iget v11, v1, $PIPELINE_AUDIO_FORMAT->encoding:I
            invoke-virtual {p0, v3}, $PIPELINE_BASE_PROCESSOR->replaceOutputBuffer(I)$SP_BUFFER
            move-result-object v8
            invoke-virtual {p1}, Ljava/nio/Buffer;->position()I
            move-result v4
            move-object/from16 v6, p0
            move-object/from16 v7, p1
            invoke-static/range {v6 .. v11}, $SP_CONTROLLER->process(Ljava/lang/Object;$SP_BUFFER${SP_BUFFER}III)Z
            move-result v5
            if-eqz v5, :restore_passthrough
            invoke-virtual {v8}, Ljava/nio/Buffer;->flip()Ljava/nio/Buffer;
            return-void
            :restore_passthrough
            invoke-virtual {p1, v4}, Ljava/nio/Buffer;->position(I)Ljava/nio/Buffer;
            :passthrough
            invoke-virtual {p0, v0}, $PIPELINE_BASE_PROCESSOR->replaceOutputBuffer(I)$SP_BUFFER
            move-result-object v8
            invoke-virtual {v8, p1}, $SP_BUFFER->put($SP_BUFFER)$SP_BUFFER
            invoke-virtual {v8}, Ljava/nio/Buffer;->flip()Ljava/nio/Buffer;
            return-void
        """,
    )

    addSpMethod(
        name = "onFlush",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        body = """
            invoke-static {p0}, $SP_CONTROLLER->flush(Ljava/lang/Object;)V
            return-void
        """,
    )

    addSpMethod(
        name = "onReset",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        body = """
            invoke-static {p0}, $SP_CONTROLLER->reset(Ljava/lang/Object;)V
            return-void
        """,
    )
}

private fun MutableClass.addSpMethod(
    name: String,
    parameters: List<String>,
    returnType: String,
    registers: Int,
    accessFlags: Int = AccessFlags.PUBLIC.value,
    body: String,
) {
    val method = ImmutableMethod(
        type,
        name,
        parameters.map { ImmutableMethodParameter(it, null, null) },
        returnType,
        accessFlags,
        null,
        null,
        MutableMethodImplementation(registers),
    ).toMutable()
    method.addInstructionsWithLabels(0, body)
    methods.add(method)
}

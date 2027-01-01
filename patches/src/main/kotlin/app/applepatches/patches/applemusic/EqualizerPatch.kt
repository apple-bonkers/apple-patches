package app.applepatches.patches.applemusic

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val EQ_PROCESSOR = "Lapp/applepatches/extension/applemusic/quality/EqualizerAudioProcessor;"
private const val EQ_CONTROLLER = "Lapp/applepatches/extension/applemusic/quality/EqualizerController;"
private const val EQ_BUFFER = "Ljava/nio/ByteBuffer;"

private val equalizerStrings = settingsStrings("equalizer", "strings")

@Suppress("unused")
val equalizerPatch = bytecodePatch(
    name = "10-band equalizer",
    description = "Adds a 10-band peaking EQ with preamp, bass/treble shelves, built-in presets, AutoEq text import, and per-output-device profiles (Speaker, Bluetooth, Wired/USB).",
    default = false,
) {
    dependsOn(audioQualityBasePatch, audioPipelineHookPatch, appleMusicSettingsPatch, equalizerStrings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        enableAudioQualityFeature("equalizer")

        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $EQ_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        mutableClassDefBy(EQ_PROCESSOR).bindEqualizerProcessor()
        registerAudioProcessor(EQ_PROCESSOR)
    }
}

private fun MutableClass.bindEqualizerProcessor() {
    setSuperClass(PIPELINE_BASE_PROCESSOR)
    methods.single { it.name == "<init>" }.replaceInstruction(
        0, "invoke-direct {p0}, $PIPELINE_BASE_PROCESSOR-><init>()V",
    )

    addEqMethod(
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
            new-instance v2, $EQ_PROCESSOR
            invoke-direct {v2}, $EQ_PROCESSOR-><init>()V
            aput-object v2, v1, v0
            return-object v1
        """,
    )

    addEqMethod(
        name = "onConfigure",
        parameters = listOf(PIPELINE_AUDIO_FORMAT),
        returnType = PIPELINE_AUDIO_FORMAT,
        registers = 2,
        body = """
            return-object p1
        """,
    )

    addEqMethod(
        name = "queueInput",
        parameters = listOf(EQ_BUFFER),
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
            invoke-static {p0, v9, v10, v11}, $EQ_CONTROLLER->shouldProcess(Ljava/lang/Object;III)Z
            move-result v3
            if-eqz v3, :passthrough
            invoke-virtual {p0, v0}, $PIPELINE_BASE_PROCESSOR->replaceOutputBuffer(I)$EQ_BUFFER
            move-result-object v8
            invoke-virtual {p1}, Ljava/nio/Buffer;->position()I
            move-result v4
            move-object/from16 v6, p0
            move-object/from16 v7, p1
            invoke-static/range {v6 .. v11}, $EQ_CONTROLLER->process(Ljava/lang/Object;$EQ_BUFFER${EQ_BUFFER}III)Z
            move-result v5
            if-eqz v5, :restore_passthrough
            invoke-virtual {v8}, Ljava/nio/Buffer;->flip()Ljava/nio/Buffer;
            return-void
            :restore_passthrough
            invoke-virtual {p1, v4}, Ljava/nio/Buffer;->position(I)Ljava/nio/Buffer;
            :passthrough
            invoke-virtual {p0, v0}, $PIPELINE_BASE_PROCESSOR->replaceOutputBuffer(I)$EQ_BUFFER
            move-result-object v8
            invoke-virtual {v8, p1}, $EQ_BUFFER->put($EQ_BUFFER)$EQ_BUFFER
            invoke-virtual {v8}, Ljava/nio/Buffer;->flip()Ljava/nio/Buffer;
            return-void
        """,
    )

    addEqMethod(
        name = "onFlush",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        body = """
            invoke-static {p0}, $EQ_CONTROLLER->flush(Ljava/lang/Object;)V
            return-void
        """,
    )

    addEqMethod(
        name = "onReset",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        body = """
            invoke-static {p0}, $EQ_CONTROLLER->reset(Ljava/lang/Object;)V
            return-void
        """,
    )
}

private fun MutableClass.addEqMethod(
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

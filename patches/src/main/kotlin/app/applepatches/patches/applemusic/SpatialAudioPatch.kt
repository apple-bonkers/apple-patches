package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val SPATIAL_PROCESSOR = "Lapp/applepatches/extension/applemusic/quality/SpatialAudioProcessor;"
private const val SPATIAL_CONTROLLER = "Lapp/applepatches/extension/applemusic/quality/SpatialAudioController;"
private const val SPATIALIZER_BRIDGE = "Lapp/applepatches/extension/applemusic/quality/SpatializerBridge;"
private const val BUFFER = "Ljava/nio/ByteBuffer;"

private val spatialStrings = settingsStrings("spatial", "strings")

private object SpatialSinkConfigCreateAudioTrack : Fingerprint(
    definingClass = SINK_CONFIG,
    name = "createAudioTrackV21",
    parameters = listOf("Z", EXO_AUDIO_ATTRS, "I"),
    returnType = "Landroid/media/AudioTrack;",
)

@Suppress("unused")
val spatialAudioPatch = bytecodePatch(
    name = "Spatial Audio Engine",
    description = "Adds Android 13+ Spatializer & Sony head-tracking integration (Pixel), double-spatialization protection for Pixel and Samsung, universal pure-Java DSP modes (Sennheiser-friendly crossfeed, 360° stereo upmix, and Dolby Atmos PCM binaural rendering), and per-device profiles under Apple Patches > Audio.",
    default = false,
) {
    category("Audio & Playback")
    dependsOn(audioQualityBasePatch, audioPipelineHookPatch, appleMusicSettingsPatch, spatialStrings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        enableAudioQualityFeature("spatialAudio")

        // 1. Initialize SpatialAudioController at Application.onCreate.
        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $SPATIAL_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        // 2. Bind SpatialAudioProcessor to ExoPlayer BaseAudioProcessor and register on shared pipeline hook.
        mutableClassDefBy(SPATIAL_PROCESSOR).bindSpatialProcessor()
        registerAudioProcessor(SPATIAL_PROCESSOR)

        // 3. Tag AudioTrack AudioAttributes for Android 12L+/13+ Spatializer behavior.
        // Note: if UsbDacOutputPatch also patches createAudioTrackV21, its bit-perfect check runs before
        // or after this hook safely because SpatializerBridge skips non-PCM and USB bit-perfect falls back cleanly.
        val configClass = SpatialSinkConfigCreateAudioTrack.classDef
        val createTrackMethod = SpatialSinkConfigCreateAudioTrack.method
        configClass.addSpatialMethod(
            name = "applepatchesTryCreateSpatialTrack",
            parameters = listOf("Z", EXO_AUDIO_ATTRS, "I"),
            returnType = "Landroid/media/AudioTrack;",
            registers = 12,
            accessFlags = AccessFlags.PRIVATE.value,
            body = """
                move/from16 v6, p1
                if-nez v6, :fallback
                move-object/from16 v7, p0
                iget-boolean v6, v7, $SINK_CONFIG->isInputPcm:Z
                if-eqz v6, :fallback
                move-object/from16 v6, p2
                if-eqz v6, :fallback
                invoke-virtual {v6}, $EXO_AUDIO_ATTRS->getAudioAttributesV21()Landroid/media/AudioAttributes;
                move-result-object v0
                iget v1, v7, $SINK_CONFIG->outputSampleRate:I
                iget v2, v7, $SINK_CONFIG->outputChannelConfig:I
                iget v3, v7, $SINK_CONFIG->outputEncoding:I
                iget v4, v7, $SINK_CONFIG->bufferSize:I
                move/from16 v5, p3
                invoke-static/range {v0 .. v5}, $SPATIALIZER_BRIDGE->tryCreateSpatialAudioTrack(Landroid/media/AudioAttributes;IIIII)Landroid/media/AudioTrack;
                move-result-object v0
                return-object v0
                :fallback
                const/4 v0, 0x0
                return-object v0
            """,
        )
        // Insert at the end of any existing patch prefixes (just before the original AudioTrack creation body)
        // so UsbDacOutputPatch's USB Bit-Perfect track creation always gets first priority.
        val insertIndex = createTrackMethod.instructions.indexOfFirst { ins ->
            ins.opcode != Opcode.INVOKE_DIRECT_RANGE &&
                ins.opcode != Opcode.MOVE_RESULT_OBJECT &&
                ins.opcode != Opcode.IF_NEZ &&
                ins.opcode != Opcode.GOTO &&
                ins.opcode != Opcode.RETURN_OBJECT
        }.coerceAtLeast(0)
        createTrackMethod.addInstructionsWithLabels(
            insertIndex,
            """
                invoke-direct/range {p0 .. p3}, $SINK_CONFIG->applepatchesTryCreateSpatialTrack(Z${EXO_AUDIO_ATTRS}I)Landroid/media/AudioTrack;
                move-result-object v0
                if-nez v0, :applepatches_return_spatial
                goto :applepatches_native_spatial_track
                :applepatches_return_spatial
                return-object v0
            """,
            ExternalLabel("applepatches_native_spatial_track", createTrackMethod.getInstruction(insertIndex)),
        )
    }
}

private fun MutableClass.bindSpatialProcessor() {
    setSuperClass(PIPELINE_BASE_PROCESSOR)
    methods.single { it.name == "<init>" }.replaceInstruction(
        0, "invoke-direct {p0}, $PIPELINE_BASE_PROCESSOR-><init>()V",
    )

    addSpatialMethod(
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
            new-instance v2, $SPATIAL_PROCESSOR
            invoke-direct {v2}, $SPATIAL_PROCESSOR-><init>()V
            aput-object v2, v1, v0
            return-object v1
        """,
    )

    addSpatialMethod(
        name = "onConfigure",
        parameters = listOf(PIPELINE_AUDIO_FORMAT),
        returnType = PIPELINE_AUDIO_FORMAT,
        registers = 6,
        body = """
            iget v0, p1, $PIPELINE_AUDIO_FORMAT->sampleRate:I
            iget v1, p1, $PIPELINE_AUDIO_FORMAT->channelCount:I
            iget v2, p1, $PIPELINE_AUDIO_FORMAT->encoding:I
            invoke-static {v0, v1, v2}, $SPATIAL_CONTROLLER->outputChannelCount(III)I
            move-result v3
            if-ne v3, v1, :downmix
            return-object p1
            :downmix
            new-instance v4, $PIPELINE_AUDIO_FORMAT
            invoke-direct {v4, v0, v3, v2}, $PIPELINE_AUDIO_FORMAT-><init>(III)V
            return-object v4
        """,
    )

    addSpatialMethod(
        name = "queueInput",
        parameters = listOf(BUFFER),
        returnType = "V",
        registers = 14,
        body = """
            invoke-virtual {p1}, Ljava/nio/Buffer;->remaining()I
            move-result v0
            if-nez v0, :have_bytes
            return-void
            :have_bytes
            iget-object v1, p0, $PIPELINE_BASE_PROCESSOR->inputAudioFormat:$PIPELINE_AUDIO_FORMAT
            iget-object v2, p0, $PIPELINE_BASE_PROCESSOR->outputAudioFormat:$PIPELINE_AUDIO_FORMAT
            iget v9, v1, $PIPELINE_AUDIO_FORMAT->sampleRate:I
            iget v10, v1, $PIPELINE_AUDIO_FORMAT->channelCount:I
            iget v11, v1, $PIPELINE_AUDIO_FORMAT->encoding:I
            invoke-static {p0, v9, v10, v11}, $SPATIAL_CONTROLLER->shouldProcess(Ljava/lang/Object;III)Z
            move-result v3
            if-eqz v3, :passthrough
            iget v3, v2, $PIPELINE_AUDIO_FORMAT->channelCount:I
            invoke-static {v0, v10, v3}, $SPATIAL_CONTROLLER->outputBytesForInput(III)I
            move-result v3
            invoke-virtual {p0, v3}, $PIPELINE_BASE_PROCESSOR->replaceOutputBuffer(I)$BUFFER
            move-result-object v8
            invoke-virtual {p1}, Ljava/nio/Buffer;->position()I
            move-result v4
            move-object/from16 v6, p0
            move-object/from16 v7, p1
            invoke-static/range {v6 .. v11}, $SPATIAL_CONTROLLER->process(Ljava/lang/Object;$BUFFER${BUFFER}III)Z
            move-result v5
            if-eqz v5, :restore_passthrough
            invoke-virtual {v8}, Ljava/nio/Buffer;->flip()Ljava/nio/Buffer;
            return-void
            :restore_passthrough
            invoke-virtual {p1, v4}, Ljava/nio/Buffer;->position(I)Ljava/nio/Buffer;
            :passthrough
            invoke-virtual {p0, v0}, $PIPELINE_BASE_PROCESSOR->replaceOutputBuffer(I)$BUFFER
            move-result-object v8
            invoke-virtual {v8, p1}, $BUFFER->put($BUFFER)$BUFFER
            invoke-virtual {v8}, Ljava/nio/Buffer;->flip()Ljava/nio/Buffer;
            return-void
        """,
    )

    addSpatialMethod(
        name = "onFlush",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        body = """
            invoke-static {p0}, $SPATIAL_CONTROLLER->flush(Ljava/lang/Object;)V
            return-void
        """,
    )

    addSpatialMethod(
        name = "onReset",
        parameters = emptyList(),
        returnType = "V",
        registers = 1,
        body = """
            invoke-static {p0}, $SPATIAL_CONTROLLER->reset(Ljava/lang/Object;)V
            return-void
        """,
    )
}

private fun MutableClass.addSpatialMethod(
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

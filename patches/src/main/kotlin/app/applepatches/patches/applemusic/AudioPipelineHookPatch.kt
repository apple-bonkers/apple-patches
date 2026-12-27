package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

internal const val PIPELINE_RENDERER = "Lcom/apple/android/music/playback/renderer/SVAudioRendererV2;"
internal const val PIPELINE_MEDIACODEC_RENDERER = "Lcom/apple/android/music/playback/renderer/SVMediaCodecAudioRenderer;"
private const val BASE_MEDIACODEC_RENDERER = "Lcom/google/android/exoplayer2/audio/MediaCodecAudioRenderer;"
private const val PIPELINE_AUDIO_SINK = "Lcom/google/android/exoplayer2/audio/DefaultAudioSink;"
internal const val PIPELINE_AUDIO_PROCESSORS = "[Lcom/google/android/exoplayer2/audio/AudioProcessor;"
internal const val PIPELINE_BASE_PROCESSOR = "Lcom/google/android/exoplayer2/audio/BaseAudioProcessor;"
internal const val PIPELINE_AUDIO_FORMAT = "Lcom/google/android/exoplayer2/audio/AudioProcessor\$AudioFormat;"
internal const val PIPELINE_HOOKS = "Lapp/applepatches/extension/applemusic/quality/AudioPipelineHooks;"
private const val EXTEND_PROCESSORS_METHOD = "applepatchesExtendAudioProcessors"

private object PipelineCreateProcessors : Fingerprint(
    definingClass = PIPELINE_RENDERER,
    name = "createAudioProcessors",
    parameters = emptyList(),
    returnType = PIPELINE_AUDIO_PROCESSORS,
)

private object PipelineSinkConstructor : Fingerprint(
    definingClass = PIPELINE_AUDIO_SINK,
    name = "<init>",
    parameters = listOf(
        "Lcom/google/android/exoplayer2/audio/AudioCapabilities;", PIPELINE_AUDIO_PROCESSORS, "Z", "Z",
    ),
    returnType = "V",
)

private object PipelineMediaCodecConstructor : Fingerprint(
    definingClass = PIPELINE_MEDIACODEC_RENDERER,
    name = "<init>",
    parameters = listOf(
        "Landroid/content/Context;",
        "Lcom/google/android/exoplayer2/mediacodec/MediaCodecSelector;",
        "Landroid/os/Handler;",
        "Lcom/google/android/exoplayer2/audio/AudioRendererEventListener;",
        "Lcom/google/android/exoplayer2/appleextersion/DecryptoProxyWrapper;",
        "Lcom/google/android/exoplayer2/drm/appledrm/DrmManager;",
        "Lcom/google/android/exoplayer2/audio/AudioCapabilities;",
        "Z",
        PIPELINE_AUDIO_PROCESSORS,
    ),
    returnType = "V",
)

/**
 * Shared internal hook allowing [vocalSeparationPatch] and [spatialAudioPatch] to attach
 * ExoPlayer AudioProcessors and passthrough overrides without conflicting.
 */
internal val audioPipelineHookPatch = bytecodePatch {
    extendWith("extensions/extension.mpe")

    execute {
        val rendererClass = PipelineCreateProcessors.classDef
        rendererClass.addPipelineMethod(
            name = EXTEND_PROCESSORS_METHOD,
            parameters = listOf(PIPELINE_AUDIO_PROCESSORS),
            returnType = PIPELINE_AUDIO_PROCESSORS,
            registers = 2,
            accessFlags = AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            body = """
                return-object p0
            """,
        )

        val createProcessors = PipelineCreateProcessors.method
        val originalName = createProcessors.name
        val nativeName = "applepatchesNativeAudioProcessors"
        createProcessors.name = nativeName
        rendererClass.addPipelineMethod(
            name = originalName,
            parameters = emptyList(),
            returnType = PIPELINE_AUDIO_PROCESSORS,
            registers = 2,
            accessFlags = createProcessors.accessFlags,
            body = """
                invoke-direct {p0}, $PIPELINE_RENDERER->$nativeName()$PIPELINE_AUDIO_PROCESSORS
                move-result-object v0
                invoke-static {v0}, $PIPELINE_RENDERER->$EXTEND_PROCESSORS_METHOD($PIPELINE_AUDIO_PROCESSORS)$PIPELINE_AUDIO_PROCESSORS
                move-result-object v0
                return-object v0
            """,
        )

        val mediaCodecInit = PipelineMediaCodecConstructor.method
        val castIndex = mediaCodecInit.instructions.indexOfFirst { instruction ->
            instruction.opcode == Opcode.CHECK_CAST &&
                ((instruction as? ReferenceInstruction)?.reference as? TypeReference)?.type == PIPELINE_AUDIO_PROCESSORS
        }
        check(castIndex >= 0) { "Missing AudioProcessor[] cast in SVMediaCodecAudioRenderer.<init>." }
        val processorArrayReg = (mediaCodecInit.getInstruction(castIndex) as OneRegisterInstruction).registerA
        mediaCodecInit.addInstructions(
            castIndex + 1,
            """
                invoke-static {v$processorArrayReg}, $PIPELINE_RENDERER->$EXTEND_PROCESSORS_METHOD($PIPELINE_AUDIO_PROCESSORS)$PIPELINE_AUDIO_PROCESSORS
                move-result-object v$processorArrayReg
            """,
        )

        val mediaCodecClass = PipelineMediaCodecConstructor.classDef
        check(mediaCodecClass.methods.none { it.name == "allowPassthrough" }) {
            "Unexpected existing allowPassthrough override in SVMediaCodecAudioRenderer."
        }
        mediaCodecClass.addPipelineMethod(
            name = "allowPassthrough",
            parameters = listOf("I", "Ljava/lang/String;"),
            returnType = "Z",
            registers = 4,
            body = """
                invoke-static {p2}, $PIPELINE_HOOKS->shouldAllowPassthrough(Ljava/lang/String;)Z
                move-result v0
                if-nez v0, :native
                const/4 v0, 0x0
                return v0
                :native
                invoke-super {p0, p1, p2}, $BASE_MEDIACODEC_RENDERER->allowPassthrough(ILjava/lang/String;)Z
                move-result v0
                return v0
            """,
        )

        val sinkConstructor = PipelineSinkConstructor.method
        val sinkImplementation = checkNotNull(sinkConstructor.implementation)
        val sinkReturn = sinkImplementation.instructions.last()
        check(sinkImplementation.registerCount == 6 && sinkReturn.opcode == Opcode.RETURN_VOID)
        // Only patched renderers supply a processor array ending in an Apple Patches processor.
        // The float chain needs its own instances after Apple's integer-to-float converter.
        sinkConstructor.addInstructionsWithLabels(
            sinkImplementation.instructions.lastIndex,
            """
                if-eqz p3, :finish
                invoke-static {p2}, $PIPELINE_HOOKS->hasAppendedProcessor([Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :finish
                iget-object v0, p0, $PIPELINE_AUDIO_SINK->toFloatPcmAvailableAudioProcessors:$PIPELINE_AUDIO_PROCESSORS
                invoke-static {v0}, $PIPELINE_RENDERER->$EXTEND_PROCESSORS_METHOD($PIPELINE_AUDIO_PROCESSORS)$PIPELINE_AUDIO_PROCESSORS
                move-result-object v0
                iput-object v0, p0, $PIPELINE_AUDIO_SINK->toFloatPcmAvailableAudioProcessors:$PIPELINE_AUDIO_PROCESSORS
            """,
            ExternalLabel("finish", sinkReturn),
        )
    }
}

internal fun BytecodePatchContext.registerAudioProcessor(processorClass: String) {
    val extender = mutableClassDefBy(PIPELINE_RENDERER).methods.single {
        it.name == EXTEND_PROCESSORS_METHOD &&
            it.parameterTypes == listOf(PIPELINE_AUDIO_PROCESSORS) &&
            it.returnType == PIPELINE_AUDIO_PROCESSORS
    }
    check(extender.implementation!!.registerCount >= 2)
    val retIndex = extender.instructions.indexOfLast { it.opcode == Opcode.RETURN_OBJECT }
    check(retIndex >= 0) { "Missing return-object in $EXTEND_PROCESSORS_METHOD" }
    extender.addInstructions(
        retIndex,
        """
            invoke-static/range {p0 .. p0}, $processorClass->appendTo($PIPELINE_AUDIO_PROCESSORS)$PIPELINE_AUDIO_PROCESSORS
            move-result-object p0
        """,
    )
}

internal fun BytecodePatchContext.registerPassthroughVeto(targetClass: String) {
    val method = mutableClassDefBy(PIPELINE_HOOKS).methods.single {
        it.name == "shouldAllowPassthrough" &&
            it.parameterTypes == listOf("Ljava/lang/String;") &&
            it.returnType == "Z"
    }
    check(method.implementation!!.registerCount >= 2)
    method.addInstructionsWithLabels(
        0,
        """
            invoke-static/range {p0 .. p0}, $targetClass->shouldAllowPassthrough(Ljava/lang/String;)Z
            move-result v0
            if-nez v0, :applepatches_next_veto
            const/4 v0, 0x0
            return v0
        """,
        ExternalLabel("applepatches_next_veto", method.getInstruction(0)),
    )
}

private fun MutableClass.addPipelineMethod(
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

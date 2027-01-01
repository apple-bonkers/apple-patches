package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

private const val SP_PROCESSOR = "Lapp/applepatches/extension/applemusic/quality/SpeedPitchAudioProcessor;"
private const val SP_CONTROLLER = "Lapp/applepatches/extension/applemusic/quality/SpeedPitchController;"
private const val SP_BUFFER = "Ljava/nio/ByteBuffer;"
private const val SP_LYRICS_FRAGMENT = "Lcom/apple/android/music/player/fragment/PlayerLyricsViewFragment;"
private const val SP_LYRICS_FRAGMENT_PREFIX = "Lcom/apple/android/music/player/fragment/PlayerLyricsViewFragment\$"
private const val SP_PLAYBACK_STATE_BUILDER = "Landroid/media/session/PlaybackState\$Builder;"

private val speedPitchStrings = settingsStrings("speedpitch", "strings")

private object SpeedPitchSinkInit : Fingerprint(
    definingClass = DEFAULT_AUDIO_SINK,
    name = "<init>",
    parameters = listOf(
        "Lcom/google/android/exoplayer2/audio/AudioCapabilities;", PIPELINE_AUDIO_PROCESSORS, "Z", "Z",
    ),
    returnType = "V",
)

private object SpeedPitchSinkFlush : Fingerprint(
    definingClass = DEFAULT_AUDIO_SINK,
    name = "flush",
    parameters = emptyList(),
    returnType = "V",
)

private object SpeedPitchSinkReset : Fingerprint(
    definingClass = DEFAULT_AUDIO_SINK,
    name = "reset",
    parameters = emptyList(),
    returnType = "V",
)

private object SpeedPitchSinkGetCurrentPositionUs : Fingerprint(
    definingClass = DEFAULT_AUDIO_SINK,
    name = "getCurrentPositionUs",
    parameters = listOf("Z"),
    returnType = "J",
)

private object SpeedPitchLyricsTimerTick : Fingerprint(
    name = "run",
    parameters = emptyList(),
    returnType = "V",
    filters = listOf(
        methodCall(name = "getMediaBrowser"),
        methodCall(name = "getPlaybackState", returnType = "I"),
        methodCall(definingClass = SP_LYRICS_FRAGMENT, parameters = listOf("I"), returnType = "J"),
    ),
    custom = { _, owner ->
        "Ljava/lang/Runnable;" in owner.interfaces && owner.instanceFields.any { it.type == SP_LYRICS_FRAGMENT }
    },
)

private object SpeedPitchLyricsProcessEvents : Fingerprint(
    definingClass = SP_LYRICS_FRAGMENT,
    parameters = listOf("I"),
    returnType = "J",
    filters = listOf(
        methodCall(name = "getMediaBrowser"),
        methodCall(name = "isPlaying", returnType = "Z"),
        methodCall(name = "getCurrentPosition", returnType = "J"),
    ),
)

@Suppress("unused")
val speedPitchPatch = bytecodePatch(
    name = "Speed and pitch presets",
    description = "Adds Nightcore, Slowed + Reverb, Daycore, and custom speed, pitch, and reverb controls under Apple Patches > Audio and the Now Playing audio quality sheet. Keeps playback progress and synced lyrics aligned with the active playback speed.",
    default = false,
) {
    category("Audio & Playback")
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
        hookAudioSinkClock()
        scaleLyricsTimers()
        scalePlaybackStateSpeed()
    }
}

private fun BytecodePatchContext.hookAudioSinkClock() {
    val sinkClass = SpeedPitchSinkInit.classDef
    val processorFields = sinkClass.instanceFields.filter { it.type == PIPELINE_AUDIO_PROCESSORS }
    check(processorFields.isNotEmpty()) { "Missing AudioProcessor[] fields on $DEFAULT_AUDIO_SINK." }

    val bindBody = buildString {
        for (field in processorFields) {
            appendLine("iget-object v0, p0, $field")
            appendLine("invoke-static {p0, v0}, $SP_CONTROLLER->bindSinkProcessors(Ljava/lang/Object;[Ljava/lang/Object;)V")
        }
        appendLine("return-void")
    }
    sinkClass.addSpMethod(
        name = "applepatchesBindSpeedPitchSink",
        parameters = emptyList(),
        returnType = "V",
        registers = 3,
        accessFlags = AccessFlags.PRIVATE.value,
        body = bindBody,
    )

    val sinkInit = SpeedPitchSinkInit.method
    val lastIdx = sinkInit.instructions.lastIndex
    check(lastIdx >= 0 && sinkInit.instructions[lastIdx].opcode == Opcode.RETURN_VOID) {
        "Expected return-void at end of $DEFAULT_AUDIO_SINK.<init>."
    }
    // Use replaceInstruction so branch labels targeting return-void (e.g. AudioPipelineHookPatch's :finish) still bind.
    sinkInit.replaceInstruction(
        lastIdx,
        "invoke-direct/range {p0 .. p0}, $DEFAULT_AUDIO_SINK->applepatchesBindSpeedPitchSink()V",
    )
    sinkInit.addInstruction(lastIdx + 1, "return-void")

    SpeedPitchSinkFlush.method.addInstruction(
        0,
        "invoke-static/range {p0 .. p0}, $SP_CONTROLLER->onSinkFlush(Ljava/lang/Object;)V",
    )
    SpeedPitchSinkReset.method.addInstruction(
        0,
        "invoke-static/range {p0 .. p0}, $SP_CONTROLLER->onSinkReset(Ljava/lang/Object;)V",
    )

    val getPosMethod = SpeedPitchSinkGetCurrentPositionUs.method
    val startMediaTimeUsField = sinkClass.instanceFields.firstOrNull {
        it.name == "startMediaTimeUs" && it.type == "J"
    } ?: getPosMethod.instructions.mapNotNull { insn ->
        if (insn.opcode == Opcode.IGET_WIDE) {
            (insn as? ReferenceInstruction)?.reference as? FieldReference
        } else {
            null
        }
    }.firstOrNull { it.definingClass == DEFAULT_AUDIO_SINK && it.type == "J" }
    checkNotNull(startMediaTimeUsField) { "Missing startMediaTimeUs field on $DEFAULT_AUDIO_SINK." }

    val origAccess = getPosMethod.accessFlags
    val nativePosName = "applepatchesNativeGetCurrentPositionUs"
    val invokeNative = if (AccessFlags.PRIVATE.isSet(origAccess)) "invoke-direct" else "invoke-virtual"
    getPosMethod.name = nativePosName
    sinkClass.addSpMethod(
        name = "getCurrentPositionUs",
        parameters = listOf("Z"),
        returnType = "J",
        registers = 7,
        accessFlags = origAccess,
        body = """
            $invokeNative {p0, p1}, $DEFAULT_AUDIO_SINK->$nativePosName(Z)J
            move-result-wide v1
            move-object/from16 v0, p0
            iget-wide v3, p0, $startMediaTimeUsField
            invoke-static/range {v0 .. v4}, $SP_CONTROLLER->adjustSinkPositionUs(Ljava/lang/Object;JJ)J
            move-result-wide v0
            return-wide v0
        """,
    )
}

private fun BytecodePatchContext.scaleLyricsTimers() {
    val targetTypes = linkedSetOf(SpeedPitchLyricsTimerTick.classDef.type)
    classDefForEach { classDef ->
        if ((classDef.type == SP_LYRICS_FRAGMENT || classDef.type.startsWith(SP_LYRICS_FRAGMENT_PREFIX)) &&
            DexIndex.mayContainAnyType(classDef, "Landroid/os/Handler;", "Landroid/view/View;") &&
            classDef.methods.any { methodHasTimerCall(it) }
        ) {
            targetTypes.add(classDef.type)
        }
    }
    for (type in targetTypes) {
        val mutableClass = mutableClassDefBy(type)
        for (method in mutableClass.methods) {
            rewriteTimerCalls(method)
        }
    }
    // Ensure processEvents itself is covered even if matched via subclass/owner.
    rewriteTimerCalls(SpeedPitchLyricsProcessEvents.method)
}

private fun methodHasTimerCall(method: com.android.tools.smali.dexlib2.iface.Method): Boolean {
    val impl = method.implementation ?: return false
    for (insn in impl.instructions) {
        val op = insn.opcode
        if (op != Opcode.INVOKE_VIRTUAL && op != Opcode.INVOKE_VIRTUAL_RANGE) continue
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
        val dc = ref.definingClass
        if (dc == "Landroid/os/Handler;" || dc == "Landroid/view/View;") {
            val name = ref.name
            if (name == "postDelayed" || name == "postAtTime" ||
                name == "sendMessageDelayed" || name == "sendEmptyMessageDelayed"
            ) return true
        }
    }
    return false
}

private fun rewriteTimerCalls(method: MutableMethod) {
    val impl = method.implementation ?: return
    val insns = impl.instructions.toList()
    for (i in insns.indices) {
        val insn = insns[i]
        if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) continue
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
        val replacementMethod = when {
            ref.definingClass == "Landroid/os/Handler;" &&
                ref.name == "postDelayed" &&
                ref.parameterTypes == listOf("Ljava/lang/Runnable;", "J") &&
                ref.returnType == "Z" ->
                "postDelayedScaled(Landroid/os/Handler;Ljava/lang/Runnable;J)Z"

            ref.definingClass == "Landroid/os/Handler;" &&
                ref.name == "postAtTime" &&
                ref.parameterTypes == listOf("Ljava/lang/Runnable;", "J") &&
                ref.returnType == "Z" ->
                "postAtTimeScaled(Landroid/os/Handler;Ljava/lang/Runnable;J)Z"

            ref.definingClass == "Landroid/os/Handler;" &&
                ref.name == "sendMessageDelayed" &&
                ref.parameterTypes == listOf("Landroid/os/Message;", "J") &&
                ref.returnType == "Z" ->
                "sendMessageDelayedScaled(Landroid/os/Handler;Landroid/os/Message;J)Z"

            ref.definingClass == "Landroid/os/Handler;" &&
                ref.name == "sendEmptyMessageDelayed" &&
                ref.parameterTypes == listOf("I", "J") &&
                ref.returnType == "Z" ->
                "sendEmptyMessageDelayedScaled(Landroid/os/Handler;IJ)Z"

            ref.definingClass == "Landroid/view/View;" &&
                ref.name == "postDelayed" &&
                ref.parameterTypes == listOf("Ljava/lang/Runnable;", "J") &&
                ref.returnType == "Z" ->
                "viewPostDelayedScaled(Landroid/view/View;Ljava/lang/Runnable;J)Z"

            else -> continue
        }
        val replacement = if (insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE && insn is RegisterRangeInstruction) {
            val start = method.formatRegister(insn.startRegister)
            val end = method.formatRegister(insn.startRegister + insn.registerCount - 1)
            "invoke-static/range {$start .. $end}, $SP_CONTROLLER->$replacementMethod"
        } else if (insn is FiveRegisterInstruction) {
            val regs = listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG)
                .take(insn.registerCount)
                .joinToString(", ") { method.formatRegister(it) }
            "invoke-static {$regs}, $SP_CONTROLLER->$replacementMethod"
        } else {
            continue
        }
        method.replaceInstruction(i, replacement)
    }
}

private fun BytecodePatchContext.scalePlaybackStateSpeed() {
    val targetTypes = mutableListOf<String>()
    classDefForEach { classDef ->
        if (classDef.type.startsWith("Lapp/applepatches/")) return@classDefForEach
        if (!DexIndex.mayContainType(classDef, SP_PLAYBACK_STATE_BUILDER) ||
            !DexIndex.mayContainString(classDef, "setState")
        ) return@classDefForEach
        val hasSetState = classDef.methods.any { method ->
            method.implementation?.instructions?.any { insn ->
                (insn.opcode == Opcode.INVOKE_VIRTUAL || insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE) &&
                    ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let { ref ->
                        ref.definingClass == SP_PLAYBACK_STATE_BUILDER &&
                            ref.name == "setState" &&
                            ref.returnType == SP_PLAYBACK_STATE_BUILDER &&
                            (ref.parameterTypes == listOf("I", "J", "F") ||
                                ref.parameterTypes == listOf("I", "J", "F", "J"))
                    } == true
            } == true
        }
        if (hasSetState) targetTypes.add(classDef.type)
    }
    for (type in targetTypes) {
        val mutableClass = mutableClassDefBy(type)
        for (method in mutableClass.methods) {
            val impl = method.implementation ?: continue
            val insns = impl.instructions.toList()
            for (i in insns.indices) {
                val insn = insns[i]
                if (insn.opcode != Opcode.INVOKE_VIRTUAL && insn.opcode != Opcode.INVOKE_VIRTUAL_RANGE) continue
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (ref.definingClass != SP_PLAYBACK_STATE_BUILDER ||
                    ref.name != "setState" ||
                    ref.returnType != SP_PLAYBACK_STATE_BUILDER
                ) continue
                val targetMethod = when (ref.parameterTypes) {
                    listOf("I", "J", "F") ->
                        "setPlaybackStateScaled(${SP_PLAYBACK_STATE_BUILDER}IJF)$SP_PLAYBACK_STATE_BUILDER"

                    listOf("I", "J", "F", "J") ->
                        "setPlaybackStateScaled(${SP_PLAYBACK_STATE_BUILDER}IJFJ)$SP_PLAYBACK_STATE_BUILDER"

                    else -> continue
                }
                val replacement = if (insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE && insn is RegisterRangeInstruction) {
                    val start = method.formatRegister(insn.startRegister)
                    val end = method.formatRegister(insn.startRegister + insn.registerCount - 1)
                    "invoke-static/range {$start .. $end}, $SP_CONTROLLER->$targetMethod"
                } else if (insn is FiveRegisterInstruction) {
                    val regs = listOf(insn.registerC, insn.registerD, insn.registerE, insn.registerF, insn.registerG)
                        .take(insn.registerCount)
                        .joinToString(", ") { method.formatRegister(it) }
                    "invoke-static {$regs}, $SP_CONTROLLER->$targetMethod"
                } else {
                    continue
                }
                method.replaceInstruction(i, replacement)
            }
        }
    }
}

private fun MutableMethod.formatRegister(register: Int): String {
    val paramRegisters = parameterTypes.sumOf { type -> if (type == "J" || type == "D") 2 else 1 } +
        if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    val localCount = checkNotNull(implementation).registerCount - paramRegisters
    return if (register < localCount) "v$register" else "p${register - localCount}"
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
            iget v8, v1, $PIPELINE_AUDIO_FORMAT->sampleRate:I
            iget v9, v1, $PIPELINE_AUDIO_FORMAT->channelCount:I
            iget v10, v1, $PIPELINE_AUDIO_FORMAT->encoding:I
            move-object/from16 v6, p0
            move v7, v0
            invoke-static/range {v6 .. v10}, $SP_CONTROLLER->recordPassthrough(Ljava/lang/Object;IIII)V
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

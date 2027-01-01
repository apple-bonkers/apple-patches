package app.applepatches.patches.applemusic

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val AUTOMIX_CONTROLLER = "Lapp/applepatches/extension/applemusic/automix/AutoMixController;"
private const val AUTOMIX_SETTINGS = "Lapp/applepatches/extension/applemusic/automix/AutoMixSettings;"
private const val FADE_CONTROL = "Lcom/apple/android/music/playback/player/PlayerAudioFadeControl;"
private const val PERIOD_HOLDER = "Lcom/google/android/exoplayer2/MediaPeriodHolder;"

private object AutoMixAppOnCreate : Fingerprint(
    definingClass = "Lcom/apple/android/music/AppleMusicApplication;",
    name = "onCreate",
    parameters = emptyList(),
    returnType = "V",
)

private object AutoMixSettingsCreated : Fingerprint(
    definingClass = "Lcom/apple/android/music/settings2/fragment/SettingsFragment;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

private object AutoMixAudioSettings : Fingerprint(
    definingClass = "Lcom/apple/android/music/settings2/model/SettingsViewModel;",
    name = "getAudioCategory",
    returnType = "Lcom/apple/android/music/settings2/model/b\$a;",
)

private object MaybeStartCrossFading : Fingerprint(
    definingClass = FADE_CONTROL,
    name = "maybeStartCrossFading",
    parameters = listOf(PERIOD_HOLDER, PERIOD_HOLDER, "J"),
    returnType = "Z",
)

private val autoMixResources = resourcePatch {
    execute {
        listOf("values", "values-ja").forEach { directory ->
            checkNotNull(
                AutoMixAppOnCreate::class.java.getResourceAsStream(
                    "/applemusic/automix/$directory/applepatches_automix.xml",
                ),
            ).use { input ->
                document(input).use { translations ->
                    document("res/$directory/strings.xml").use { destination ->
                        val entries = translations.getElementsByTagName("string")
                        for (index in 0 until entries.length) {
                            destination.documentElement.appendChild(
                                destination.importNode(entries.item(index), true),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Suppress("unused")
val autoMixPatch = bytecodePatch(
    name = "Crossfade settings",
    description = "Adds expanded Crossfade controls (Automatic/Manual, duration slider, smooth skip, and exclusion rules) under Settings > Audio using Apple Music's native crossfade engine.",
    default = false,
) {
    dependsOn(autoMixResources, appleMusicLibraryBindings, appleMusicSettingsPatch)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        enableSettingsEntry("autoMix")
        // 1. Initialize and sync native Crossfade preferences on startup.
        AutoMixAppOnCreate.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $AUTOMIX_CONTROLLER->initialize(Landroid/content/Context;)V",
        )

        // 2. Replace Crossfade with expanded Crossfade settings entry under Settings > Audio.
        val getActivity = mutableClassDefBy("Lcom/apple/android/music/common/BaseActivityFragment;").methods.single {
            it.name == "getActivity" && it.parameterTypes.isEmpty() && it.returnType == "Landroid/app/Activity;"
        }
        val created = AutoMixSettingsCreated.method
        check(created.implementation!!.registerCount > created.parameterTypes.size + 1)
        created.addInstructions(
            0,
            """
                invoke-virtual/range {p0 .. p0}, $getActivity
                move-result-object v0
                invoke-static {v0}, $AUTOMIX_SETTINGS->attach(Landroid/app/Activity;)V
            """,
        )
        val audio = AutoMixAudioSettings.method
        val category = audio.instructions.indices.single { i ->
            val call = (audio.instructions[i] as? ReferenceInstruction)?.reference as? MethodReference
            call?.definingClass == audio.returnType && call.name == "<init>" &&
                call.parameterTypes == listOf("Ljava/lang/String;", "Ljava/util/List;", "Ljava/lang/CharSequence;", "I")
        }
        val rows = (audio.instructions[category] as FiveRegisterInstruction).registerE
        audio.addInstructions(
            category,
            """
                invoke-static/range {v$rows .. v$rows}, $AUTOMIX_SETTINGS->withPreference(Ljava/util/List;)Ljava/util/List;
                move-result-object v$rows
            """,
        )

        // 3. Keep PlayerAudioFadeControl state/duration synced with Crossfade preferences.
        MaybeStartCrossFading.method.addInstruction(
            0,
            "invoke-static/range {p0 .. p0}, $AUTOMIX_CONTROLLER->syncFadeControl(Ljava/lang/Object;)V",
        )
    }
}

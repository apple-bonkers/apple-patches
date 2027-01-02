package app.applepatches.patches.applemusic

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val NAV_MODEL = "Lcom/apple/android/music/common/NavTabsViewModel;"
private const val STARTUP_TAB = "Lapp/applepatches/extension/applemusic/menus/StartupTabController;"

private val startupTabStrings = settingsStrings("startuptab", "strings")

@Suppress("unused")
val defaultStartupTabPatch = bytecodePatch(
    name = "Default startup tab",
    description = "Choose which tab (Home, New, Radio, Library, or Search) opens when launching Apple Music under Apple Patches > Appearance and controls.",
    default = false,
) {
    category("Appearance & Interface")
    dependsOn(appleMusicSettingsPatch, startupTabStrings)
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $STARTUP_TAB->initialize(Landroid/content/Context;)V",
        )

        val navModel = mutableClassDefBy(NAV_MODEL)
        val destinationType = navModel.methods.single { it.name == "getSelectedTab" }.returnType

        val getter = navModel.methods.single {
            it.name == "access\$getDEFAULT_START_TAB\$cp" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == destinationType
        }
        val getterRet = getter.instructions.indexOfLast { it.opcode == Opcode.RETURN_OBJECT }
        check(getterRet >= 0) { "Missing return-object in $NAV_MODEL.access\$getDEFAULT_START_TAB\$cp" }
        val retReg = (getter.instructions[getterRet] as OneRegisterInstruction).registerA
        getter.replaceInstruction(
            getterRet,
            "invoke-static/range {v$retReg .. v$retReg}, $STARTUP_TAB->resolveDefaultTab(Ljava/lang/Enum;)Ljava/lang/Enum;",
        )
        getter.addInstructions(
            getterRet + 1,
            """
                move-result-object v$retReg
                check-cast v$retReg, $destinationType
                return-object v$retReg
            """,
        )

        val init = navModel.methods.single {
            it.name == "<init>" && it.parameterTypes == listOf("Landroid/app/Application;")
        }
        val defaultLoads = init.instructions.withIndex().filter { (_, insn) ->
            insn.opcode == Opcode.SGET_OBJECT &&
                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let {
                    it.definingClass == NAV_MODEL && it.name == "DEFAULT_START_TAB" && it.type == destinationType
                } == true
        }
        check(defaultLoads.isNotEmpty()) { "Missing DEFAULT_START_TAB read in $NAV_MODEL.<init>" }
        for ((idx, insn) in defaultLoads.asReversed()) {
            val reg = (insn as OneRegisterInstruction).registerA
            init.addInstructions(
                idx + 1,
                """
                    invoke-static/range {v$reg .. v$reg}, $STARTUP_TAB->resolveDefaultTab(Ljava/lang/Enum;)Ljava/lang/Enum;
                    move-result-object v$reg
                    check-cast v$reg, $destinationType
                """,
            )
        }

        val lastSeen = navModel.methods.single {
            it.name == "getLastSeenBottomTabIdentifier" &&
                it.parameterTypes.isEmpty() &&
                it.returnType == "Ljava/lang/String;"
        }
        val lastSeenReturns = lastSeen.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_OBJECT }
            .map { it.index }
        check(lastSeenReturns.isNotEmpty()) { "Missing return-object in $NAV_MODEL.getLastSeenBottomTabIdentifier" }
        for (idx in lastSeenReturns.asReversed()) {
            val reg = (lastSeen.instructions[idx] as OneRegisterInstruction).registerA
            lastSeen.replaceInstruction(
                idx,
                "invoke-static/range {v$reg .. v$reg}, $STARTUP_TAB->resolveLastSeenIdentifier(Ljava/lang/String;)Ljava/lang/String;",
            )
            lastSeen.addInstructions(
                idx + 1,
                """
                    move-result-object v$reg
                    return-object v$reg
                """,
            )
        }

        enableSettingsEntry("startupTab")
    }
}

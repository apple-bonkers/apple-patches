package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val BOTTOM_TABS = "Lcom/amazon/mShop/rendering/BottomTabsBarV2;"
private const val FILTER = "Lapp/applepatches/extension/amazon/AmazonRufusFilter;"

private object RebuildBottomTabs : Fingerprint(
    definingClass = BOTTOM_TABS,
    name = "rebuildButtons",
    parameters = emptyList(),
    returnType = "V",
    filters = listOf(
        methodCall(
            definingClass = "Ljava/util/Collections;",
            name = "sort",
            parameters = listOf("Ljava/util/List;", "Ljava/util/Comparator;"),
            returnType = "V",
        ),
    ),
)

private object IsRufusIngressTab : Fingerprint(
    definingClass = "Lcom/google/android/material/tabs/AmazonTabLayout;",
    name = "isRufusIngressTab",
    parameters = listOf("Lcom/google/android/material/tabs/TabLayout\$Tab;"),
    returnType = "Z",
)

@Suppress("unused")
val amazonHideRufusPatch = bytecodePatch(
    name = "Hide Alexa AI / Rufus tab",
    description = "Removes the Rufus / Alexa AI tab from the bottom navigation bar.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val method = RebuildBottomTabs.method
        val sortIdx = method.instructions.indexOfFirst { insn ->
            insn.opcode == Opcode.INVOKE_STATIC &&
                ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.let { ref ->
                    ref.definingClass == "Ljava/util/Collections;" &&
                        ref.name == "sort" &&
                        ref.parameterTypes == listOf("Ljava/util/List;", "Ljava/util/Comparator;")
                } == true
        }
        check(sortIdx >= 0) { "Missing Collections.sort call in $BOTTOM_TABS.rebuildButtons" }
        val listReg = (method.instructions[sortIdx] as FiveRegisterInstruction).registerC
        method.addInstruction(
            sortIdx,
            "invoke-static {v$listReg}, $FILTER->filterTabs(Ljava/util/List;)V",
        )

        // When configurable bottom tabs are disabled, AmazonTabLayout.isRufusIngressTab falls
        // back to checking (position + 1 == tabCount). With Rufus removed, Browse becomes the
        // last tab and would otherwise be treated as Rufus, preventing the selection indicator
        // line from moving onto Browse.
        IsRufusIngressTab.method.addInstructions(
            0,
            """
                const/4 v0, 0x0
                return v0
            """,
        )
    }
}

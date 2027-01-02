package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode

private const val SHARE_MANAGER = "Lcom/amazon/mShop/share/SharableAppInfoManager;"
private const val LINK_CLEANER = "Lapp/applepatches/extension/amazon/AmazonLinkCleaner;"

private object ShareReplaceRefMarker : Fingerprint(
    definingClass = SHARE_MANAGER,
    name = "replaceRefMarker",
    parameters = listOf("Landroid/content/Intent;", "Lcom/amazon/mShop/share/SharableAppInfo;"),
    returnType = "V",
)

@Suppress("unused")
val amazonCleanShareLinksPatch = bytecodePatch(
    name = "Clean share links",
    description = "Strips tracking parameters from shared Amazon URLs and shortens product links to amazon.<tld>/dp/<ASIN>.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val method = ShareReplaceRefMarker.method
        val returns = method.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
            .map { it.index }
        check(returns.isNotEmpty()) { "Missing return-void in $SHARE_MANAGER.replaceRefMarker" }
        for (idx in returns.asReversed()) {
            method.addInstruction(
                idx,
                "invoke-static/range {p0 .. p0}, $LINK_CLEANER->cleanShareIntent(Landroid/content/Intent;)V",
            )
        }
    }
}

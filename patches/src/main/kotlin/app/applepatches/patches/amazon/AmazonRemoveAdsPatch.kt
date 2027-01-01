package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel

private const val WEB_CLIENT = "Lcom/amazon/mShop/web/MShopWebViewClient;"
private const val AD_BLOCK = "Lapp/applepatches/extension/amazon/AmazonAdBlock;"

private object AdBlockShouldIntercept : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "shouldInterceptRequest",
    parameters = listOf("Landroid/webkit/WebView;", "Landroid/webkit/WebResourceRequest;"),
    returnType = "Landroid/webkit/WebResourceResponse;",
)

private object AdBlockOnPageFinished : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageFinished",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;"),
    returnType = "V",
)

@Suppress("unused")
val amazonRemoveAdsPatch = bytecodePatch(
    name = "Remove ads",
    description = "Blocks Amazon ad/tracking requests and hides sponsored results in product and search pages.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val intercept = AdBlockShouldIntercept.method
        intercept.addInstructionsWithLabels(
            0,
            """
                invoke-static {p2}, $AD_BLOCK->intercept(Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;
                move-result-object v0
                if-eqz v0, :allow_request
                return-object v0
            """,
            ExternalLabel("allow_request", intercept.getInstruction(0)),
        )
        AdBlockOnPageFinished.method.addInstruction(
            0,
            "invoke-static {p1}, $AD_BLOCK->injectAdHideCss(Landroid/webkit/WebView;)V",
        )
    }
}

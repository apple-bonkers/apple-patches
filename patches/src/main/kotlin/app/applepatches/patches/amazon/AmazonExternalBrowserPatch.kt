package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel

private const val WEB_CLIENT = "Lcom/amazon/mShop/web/MShopWebViewClient;"
private const val EXTERNAL_BROWSER = "Lapp/applepatches/extension/amazon/AmazonExternalBrowser;"

private object ExternalBrowserOverrideUrl : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "shouldOverrideUrlLoading",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;"),
    returnType = "Z",
)

@Suppress("unused")
val amazonExternalBrowserPatch = bytecodePatch(
    name = "Open external links in browser",
    description = "Opens non-Amazon links in your default browser instead of inside Amazon Shopping's WebView, while keeping auth and payment flows in-app.",
    default = false,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val method = ExternalBrowserOverrideUrl.method
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static/range {p1 .. p2}, $EXTERNAL_BROWSER->maybeOpenExternal(Landroid/webkit/WebView;Ljava/lang/String;)Z
                move-result v0
                if-eqz v0, :stay_in_app
                const/4 v0, 0x1
                return v0
            """,
            ExternalLabel("stay_in_app", method.getInstruction(0)),
        )
    }
}

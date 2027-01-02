package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.bytecodePatch

private const val WEB_CLIENT = "Lcom/amazon/mShop/web/MShopWebViewClient;"
private const val VIDEO_AUTOPLAY = "Lapp/applepatches/extension/amazon/AmazonVideoAutoplay;"

private object AutoplayOnPageStarted : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageStarted",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;", "Landroid/graphics/Bitmap;"),
    returnType = "V",
)

private object AutoplayOnPageFinished : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageFinished",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;"),
    returnType = "V",
)

@Suppress("unused")
val amazonDisableVideoAutoplayPatch = bytecodePatch(
    name = "Disable video autoplay",
    description = "Prevents product and live videos from autoplaying inside Amazon Shopping pages until you tap play.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        AutoplayOnPageStarted.method.addInstruction(
            0,
            "invoke-static {p1}, $VIDEO_AUTOPLAY->prepareWebView(Landroid/webkit/WebView;)V",
        )
        AutoplayOnPageFinished.method.addInstruction(
            0,
            "invoke-static {p1}, $VIDEO_AUTOPLAY->blockAutoplay(Landroid/webkit/WebView;)V",
        )
    }
}

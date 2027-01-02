package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.bytecodePatch

private const val WEB_CLIENT = "Lcom/amazon/mShop/web/MShopWebViewClient;"
private const val UPSELL_FILTER = "Lapp/applepatches/extension/amazon/AmazonUpsellFilter;"

private object UpsellsOnPageFinished : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageFinished",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;"),
    returnType = "V",
)

@Suppress("unused")
val amazonHideUpsellsPatch = bytecodePatch(
    name = "Hide shopping upsells and clutter",
    description = "Hides Amazon Live, Prime/Audible/Kindle promo banners, Subscribe & Save upsells, and cross-sell carousels like Frequently Bought Together.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        UpsellsOnPageFinished.method.addInstruction(
            0,
            "invoke-static {p1}, $UPSELL_FILTER->injectUpsellHideCss(Landroid/webkit/WebView;)V",
        )
    }
}

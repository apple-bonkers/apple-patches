package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.bytecodePatch

private const val WEB_CLIENT = "Lcom/amazon/mShop/web/MShopWebViewClient;"
private const val PRICE_HISTORY = "Lapp/applepatches/extension/amazon/AmazonPriceHistory;"

private object PriceHistoryOnPageFinished : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageFinished",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;"),
    returnType = "V",
)

@Suppress("unused")
val amazonPriceHistoryPatch = bytecodePatch(
    name = "Price history chart",
    description = "Adds a floating Price History button on Amazon product pages showing an embedded CamelCamelCamel price chart with 1M/3M/6M/1Y/All views and Keepa link.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        PriceHistoryOnPageFinished.method.addInstruction(
            0,
            "invoke-static {p1, p2}, $PRICE_HISTORY->onPageFinished(Landroid/webkit/WebView;Ljava/lang/String;)V",
        )
    }
}

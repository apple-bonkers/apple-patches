package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel

private const val WEB_CLIENT = "Lcom/amazon/mShop/web/MShopWebViewClient;"
private const val TELEMETRY_BLOCK = "Lapp/applepatches/extension/amazon/AmazonTelemetryBlock;"

private object TelemetryShouldIntercept : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "shouldInterceptRequest",
    parameters = listOf("Landroid/webkit/WebView;", "Landroid/webkit/WebResourceRequest;"),
    returnType = "Landroid/webkit/WebResourceResponse;",
)

@Suppress("unused")
val amazonDisableTelemetryPatch = bytecodePatch(
    name = "Disable telemetry and analytics",
    description = "Blocks Amazon Shopping metrics, telemetry, and analytics WebView requests without affecting browsing or checkout.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        val intercept = TelemetryShouldIntercept.method
        intercept.addInstructionsWithLabels(
            0,
            """
                invoke-static {p2}, $TELEMETRY_BLOCK->intercept(Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;
                move-result-object v0
                if-eqz v0, :allow_request
                return-object v0
            """,
            ExternalLabel("allow_request", intercept.getInstruction(0)),
        )
    }
}

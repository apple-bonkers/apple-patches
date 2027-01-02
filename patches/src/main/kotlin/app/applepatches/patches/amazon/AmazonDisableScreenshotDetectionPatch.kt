package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch

private object ScreenshotHelperOnScreenshot : Fingerprint(
    definingClass = "Lcom/amazon/mShop/bottomsheetframework/screenshot/ScreenshotHelper;",
    name = "onScreenshot",
    parameters = emptyList(),
    returnType = "V",
)

private object StoreModesScreenCaptureEnabled : Fingerprint(
    definingClass = "Lcom/amazon/mShop/storemodes/compose/StoreModesScreenCaptureController;",
    name = "isEnabled",
    parameters = emptyList(),
    returnType = "Z",
)

@Suppress("unused")
val amazonDisableScreenshotDetectionPatch = bytecodePatch(
    name = "Disable screenshot detection",
    description = "Disables Amazon Shopping's screenshot share-sheet detection and screen capture blocking.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)

    execute {
        ScreenshotHelperOnScreenshot.method.addInstruction(0, "return-void")
        StoreModesScreenCaptureEnabled.method.addInstructions(
            0,
            """
                const/4 v0, 0x0
                return v0
            """,
        )
    }
}

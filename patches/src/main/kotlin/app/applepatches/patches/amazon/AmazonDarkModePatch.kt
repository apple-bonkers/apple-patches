package app.applepatches.patches.amazon

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch

private const val DARK_SERVICE = "Lcom/amazon/mShop/darkMode/DarkModeServiceImpl;"
private const val PREF_ENUM = "Lcom/amazon/mShop/skin/AppearancePreference;"
private const val WEB_CLIENT = "Lcom/amazon/mShop/web/MShopWebViewClient;"
private const val HELPER = "Lapp/applepatches/extension/amazon/AmazonWebViewHelper;"

private object DarkModeEnabled : Fingerprint(
    definingClass = DARK_SERVICE,
    name = "isDarkModeExperienceEnabled",
    parameters = emptyList(),
    returnType = "Z",
)

private object DarkModeActive : Fingerprint(
    definingClass = DARK_SERVICE,
    name = "isDarkModeExperienceActive",
    parameters = emptyList(),
    returnType = "Z",
)

private object DarkModePreference : Fingerprint(
    definingClass = DARK_SERVICE,
    name = "getAppearancePreference",
    parameters = emptyList(),
    returnType = PREF_ENUM,
)

private object DarkModeNightConstant : Fingerprint(
    definingClass = DARK_SERVICE,
    name = "nightModeConstant",
    parameters = listOf("Z", PREF_ENUM),
    returnType = "I",
)

private object DarkModeOnPageStarted : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageStarted",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;", "Landroid/graphics/Bitmap;"),
    returnType = "V",
)

private object DarkModeOnPageCommitVisible : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageCommitVisible",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;"),
    returnType = "V",
)

private object DarkModeOnPageFinished : Fingerprint(
    definingClass = WEB_CLIENT,
    name = "onPageFinished",
    parameters = listOf("Landroid/webkit/WebView;", "Ljava/lang/String;"),
    returnType = "V",
)

@Suppress("unused")
val amazonDarkModePatch = bytecodePatch(
    name = "Dark mode",
    description = "Forces Amazon Shopping's built-in dark mode experience and applies a custom dark WebView theme that preserves product images and icons.",
    default = true,
) {
    category("Amazon Shopping")
    compatibleWith(amazonCompatibility)
    extendWith("extensions/extension.mpe")

    execute {
        DarkModeEnabled.method.addInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
        DarkModeActive.method.addInstructions(
            0,
            """
                const/4 v0, 0x1
                return v0
            """,
        )
        DarkModePreference.method.addInstructions(
            0,
            """
                sget-object v0, $PREF_ENUM->DARK:$PREF_ENUM
                return-object v0
            """,
        )
        DarkModeNightConstant.method.addInstructions(
            0,
            """
                const/4 v0, 0x2
                return v0
            """,
        )
        DarkModeOnPageStarted.method.addInstruction(
            0,
            "invoke-static {p1}, $HELPER->prepareWebView(Landroid/webkit/WebView;)V",
        )
        DarkModeOnPageCommitVisible.method.addInstruction(
            0,
            "invoke-static {p1}, $HELPER->enableWebViewDarkMode(Landroid/webkit/WebView;)V",
        )
        DarkModeOnPageFinished.method.addInstruction(
            0,
            "invoke-static {p1}, $HELPER->enableWebViewDarkMode(Landroid/webkit/WebView;)V",
        )
    }
}

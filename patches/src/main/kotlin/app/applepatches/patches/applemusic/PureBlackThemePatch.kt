package app.applepatches.patches.applemusic

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.ResourcePatchContext
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode
import org.w3c.dom.Element
import kotlin.math.pow

private const val PURE_BLACK_HELPER = "Lapp/applepatches/extension/applemusic/appearance/PureBlackTheme;"
private const val CARD_STYLE_LIFTED = "Lifted (#0A0A0A)"
private const val CARD_STYLE_FLAT = "Flat (#000000)"

private val surfaceTokens = listOf(
    "background",
    "window_bg",
    "windowbackground",
    "surface",
    "sheet",
    "dialog",
    "card",
    "toolbar",
    "navbar",
    "nav_bar",
    "bottom_bar",
    "tab_bar",
    "list_bg",
    "content_bg",
)

private val excludeTokens = listOf(
    "accent",
    "primary",
    "key_color",
    "tint",
    "text",
    "icon",
    "stroke",
    "divider",
    "badge",
    "button",
    "ripple",
    "artwork",
    "now_playing",
    "player",
)

private val elevatedTokens = listOf("card", "sheet", "dialog", "elevated", "modal", "menu", "surface_variant")

private fun pureBlackResources(cardColorHex: () -> String) = resourcePatch {
    execute {
        val cardHex = cardColorHex()
        overrideNightColors("res/values-night/colors.xml", cardHex)
        overrideNightColors("res/values-night-v31/colors.xml", cardHex)
        overrideNightStyles("res/values-night/styles.xml")
    }
}

private fun ResourcePatchContext.overrideNightColors(path: String, cardHex: String) {
    val file = get(path)
    if (!file.exists()) return
    document(path).use { doc ->
        val entries = doc.getElementsByTagName("color")
        for (i in 0 until entries.length) {
            val elem = entries.item(i) as? Element ?: continue
            val name = elem.getAttribute("name").lowercase()
            if (surfaceTokens.none { name.contains(it) }) continue
            if (excludeTokens.any { name.contains(it) }) continue
            val raw = elem.textContent?.trim() ?: continue
            if (!isDarkOpaqueHex(raw)) continue
            val isElevated = elevatedTokens.any { name.contains(it) }
            elem.textContent = if (isElevated) cardHex else "#000000"
        }
    }
}

private fun ResourcePatchContext.overrideNightStyles(path: String) {
    val file = get(path)
    if (!file.exists()) return
    document(path).use { doc ->
        val styles = doc.getElementsByTagName("style")
        for (i in 0 until styles.length) {
            val style = styles.item(i) as? Element ?: continue
            val styleName = style.getAttribute("name")
            if (!styleName.contains("Theme", ignoreCase = true)) continue
            val items = style.getElementsByTagName("item")
            for (j in 0 until items.length) {
                val item = items.item(j) as? Element ?: continue
                val itemName = item.getAttribute("name")
                if (itemName == "android:windowBackground") {
                    val value = item.textContent?.trim().orEmpty()
                    if (isDarkOpaqueHex(value)) {
                        item.textContent = "#000000"
                    }
                }
            }
        }
    }
}

private fun isDarkOpaqueHex(raw: String): Boolean {
    val hex = raw.removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return false
    val rgbHex = if (hex.length == 8) {
        val alpha = hex.substring(0, 2).toIntOrNull(16) ?: return false
        if (alpha < 0xE6) return false // Preserve translucent overlays/glass
        hex.substring(2)
    } else {
        hex
    }
    val r = rgbHex.substring(0, 2).toIntOrNull(16) ?: return false
    val g = rgbHex.substring(2, 4).toIntOrNull(16) ?: return false
    val b = rgbHex.substring(4, 6).toIntOrNull(16) ?: return false
    fun lin(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    val luminance = 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    return luminance < 0.12
}

@Suppress("unused")
val pureBlackThemePatch = bytecodePatch(
    name = "Pure Black (AMOLED) theme",
    description = "Overrides dark-mode window and surface backgrounds to pure #000000 with an optional subtle #0A0A0A card lift, preserving Material You accents, Liquid Glass, and Now Playing artwork backgrounds.",
    default = false,
) {
    category("Appearance & Theme")
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")

    val cardStyle by stringOption(
        key = "cardStyle",
        default = CARD_STYLE_LIFTED,
        values = mapOf(
            CARD_STYLE_LIFTED to CARD_STYLE_LIFTED,
            CARD_STYLE_FLAT to CARD_STYLE_FLAT,
        ),
        title = "Card surface style",
        description = "Choose subtle #0A0A0A lifted cards or completely flat #000000 surfaces in dark mode.",
        required = false,
    )

    dependsOn(pureBlackResources { if (cardStyle == CARD_STYLE_FLAT) "#000000" else "#0A0A0A" })

    execute {
        val appOnCreate = AppleMusicAppOnCreate.method
        val superOnCreateIdx = appOnCreate.instructions.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
        check(superOnCreateIdx >= 0) { "Missing super.onCreate() in AppleMusicApplication.onCreate." }
        appOnCreate.addInstruction(
            superOnCreateIdx + 1,
            "invoke-static/range {p0 .. p0}, $PURE_BLACK_HELPER->initialize(Landroid/app/Application;)V",
        )
    }
}

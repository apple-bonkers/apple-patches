package app.applepatches.patches.amazon

import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.Compatibility

internal val amazonCompatibility = Compatibility(
    name = "Amazon Shopping",
    packageName = "com.amazon.mShop.android.shopping",
    apkFileType = ApkFileType.APKM,
    appIconColor = 0xFF9900,
    targets = listOf(AppTarget("32.21.0.100")),
)

package app.applepatches.patches.applemusic

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags

private const val GESTURES = "Lapp/applepatches/extension/applemusic/gestures/NowPlayingGestures;"

@Suppress("unused")
val nowPlayingGesturesPatch = bytecodePatch(
    name = "Now Playing swipe gestures",
    description = "Swipe left or right to change tracks on Now Playing, the mini-player, or the track header in Lyrics and Queue. Swipe up on Now Playing to open Lyrics or Queue.",
    default = false,
) {
    category("Player & Interface")
    compatibleWith(appleMusicCompatibility)
    extendWith("extensions/extension.mpe")
    dependsOn(appleMusicSettingsPatch, playerTouchDispatch, miniPlayerTransport)

    execute {
        enableSettingsEntry("nowPlayingGestures")
        bindPlayerSheetState(GESTURES)

        val host = MainActivityCreated.classDef
        val clear = "invoke-static/range {p0 .. p0}, $GESTURES->clear(Landroid/app/Activity;)V"
        check(host.methods.none { it.name == "onPause" && it.parameterTypes.isEmpty() })
        host.addHelper("onPause", emptyList(), "V", 1, AccessFlags.PUBLIC.value, """
            $clear
            invoke-super {p0}, ${host.superclass}->onPause()V
            return-void
        """)
        host.methods.single { it.name == "onDestroy" && it.parameterTypes.isEmpty() }.addInstruction(0, clear)
    }

    // Run after all insertions so Immersive observes first and a claimed swipe cancels
    // Glass, the native touch target and the bottom-bar scroll observer in that order.
    finalize {
        val dispatch = MainActivityCreated.classDef.methods.single { it.name == "applepatchesDispatchPlayerTouch" }
        dispatch.addInstructionsWithLabels(0, """
            invoke-static {p0, p1}, $GESTURES->onTouch(Landroid/app/Activity;Landroid/view/MotionEvent;)Z
            move-result v0
            if-eqz v0, :pass
            return v0
        """, ExternalLabel("pass", dispatch.getInstruction(0)))
    }
}

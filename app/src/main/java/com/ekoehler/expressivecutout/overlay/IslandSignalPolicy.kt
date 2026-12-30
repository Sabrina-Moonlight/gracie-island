package com.ekoehler.expressivecutout.overlay

import android.content.res.Configuration
import com.ekoehler.expressivecutout.core.CutoutSignal
import com.ekoehler.expressivecutout.core.DynamicTile
import com.ekoehler.expressivecutout.core.SystemEventType
import com.ekoehler.expressivecutout.data.BehaviourSettings
import com.ekoehler.expressivecutout.data.HorizontalCutoutMode
import com.ekoehler.expressivecutout.data.MusicTileSettings

/** Preference rules applied to an incoming signal before it becomes an [IslandEvent]. */
internal object IslandSignalPolicy {

    /** Whether the user's preferences say this signal must not be shown at all. */
    fun shouldDrop(
        signal: CutoutSignal,
        eventEnabled: Map<SystemEventType, Boolean>,
        tileEnabled: Map<DynamicTile, Boolean>,
        disabledApps: Set<String>,
        behaviour: BehaviourSettings,
    ): Boolean = when {
        // System events the user disabled for the pill.
        signal is CutoutSignal.System && eventEnabled[signal.type] == false -> true
        // Tiles the user turned off.
        signal is CutoutSignal.Music && tileEnabled[DynamicTile.MUSIC] == false -> true
        signal is CutoutSignal.Call && tileEnabled[DynamicTile.PHONE] == false -> true
        signal is CutoutSignal.Timer && tileEnabled[DynamicTile.TIMER] == false -> true
        // Anything posted by an app the user muted on the Apps screen.
        sourcePackage(signal)?.let { it in disabledApps } == true -> true
        // Silent notifications, when configured to ignore them.
        else -> signal is CutoutSignal.Notification &&
            behaviour.ignoreSilentNotifications && signal.isSilent
    }

    /** Whether the signal's app is set to "Normal only" (no expanded state). */
    fun isNormalOnly(signal: CutoutSignal, normalOnlyApps: Set<String>): Boolean =
        sourcePackage(signal)?.let { it in normalOnlyApps } == true

    /** Whether the pill should open expanded as soon as this signal arrives. */
    fun effectiveAutoExpand(
        signal: CutoutSignal,
        behaviour: BehaviourSettings,
        music: MusicTileSettings,
        normalOnlyApps: Set<String>,
        orientation: Int,
        landscapeOrientation: Int = Configuration.ORIENTATION_LANDSCAPE,
    ): Boolean {
        val noExpandLandscape = orientation == landscapeOrientation &&
            (behaviour.horizontalCutoutMode == HorizontalCutoutMode.NORMAL_ONLY ||
                behaviour.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA)
        if (noExpandLandscape || isNormalOnly(signal, normalOnlyApps)) return false
        return when (signal) {
            is CutoutSignal.Notification -> behaviour.notificationsAutoExpand
            is CutoutSignal.Music -> music.expandOnPlay
            // The phone tile has no expanded state — it is shown as one bigger normal cutout.
            is CutoutSignal.Call -> false
            is CutoutSignal.Timer -> false
            is CutoutSignal.System -> false
            is CutoutSignal.SystemEnded -> false
        }
    }

    /** The app a signal came from, or null for a device-level event. */
    private fun sourcePackage(signal: CutoutSignal): String? = when (signal) {
        is CutoutSignal.Notification -> signal.packageName
        is CutoutSignal.Music -> signal.packageName
        is CutoutSignal.Call -> signal.packageName
        is CutoutSignal.Timer -> signal.packageName
        is CutoutSignal.System -> null
        is CutoutSignal.SystemEnded -> null
    }
}

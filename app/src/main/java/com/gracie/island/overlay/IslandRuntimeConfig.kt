package com.gracie.island.overlay

import com.gracie.island.core.DynamicTile
import com.gracie.island.core.SystemEventType
import com.gracie.island.data.AppearanceSettings
import com.gracie.island.data.BehaviourSettings
import com.gracie.island.data.CutoutColor
import com.gracie.island.data.DynamicRole
import com.gracie.island.data.EmptyPillInfoSettings
import com.gracie.island.data.IconSource
import com.gracie.island.data.IslandLayout
import com.gracie.island.data.MusicTileSettings
import com.gracie.island.data.PermissionDotColors
import com.gracie.island.data.PermissionDotPosition
import com.gracie.island.data.PhoneTileSettings
import com.gracie.island.data.TimerTileSettings

/**
 * Snapshot of every preference the overlay reads while resolving and drawing a signal.
 * Phase 1 (dual-write): [IslandOverlayController] still keeps the individual fields and
 * mirrors them here on every change so later call sites can switch to one object.
 */
internal data class IslandRuntimeConfig(
    val layout: IslandLayout = IslandLayout.DEFAULT,
    val behaviour: BehaviourSettings = BehaviourSettings(),
    val appearance: AppearanceSettings = AppearanceSettings(),
    val emptyPillInfo: EmptyPillInfoSettings = EmptyPillInfoSettings(),
    val permissionDotEnabled: Boolean = false,
    val permissionDotPosition: PermissionDotPosition = PermissionDotPosition.RIGHT,
    val permissionDotColors: PermissionDotColors = PermissionDotColors(),
    val permissionDotVertical: Boolean = false,
    val customIcons: Map<SystemEventType, IconSource> = emptyMap(),
    val eventEnabled: Map<SystemEventType, Boolean> = emptyMap(),
    val eventDurations: Map<SystemEventType, Int> = emptyMap(),
    val eventPersistent: Map<SystemEventType, Boolean> = emptyMap(),
    val eventAnimatedIcons: Map<SystemEventType, Boolean> = emptyMap(),
    val eventAnimatedIconLoops: Map<SystemEventType, Boolean> = emptyMap(),
    val eventColors: Map<SystemEventType, CutoutColor> = emptyMap(),
    val eventDynamicColor: Boolean = false,
    val eventDynamicColorRole: DynamicRole = DynamicRole.PRIMARY,
    val eventDynamicColorOpacity: Float = 1f,
    val tileEnabled: Map<DynamicTile, Boolean> = emptyMap(),
    val disabledApps: Set<String> = emptySet(),
    val normalOnlyApps: Set<String> = emptySet(),
    val music: MusicTileSettings = MusicTileSettings(),
    val phone: PhoneTileSettings = PhoneTileSettings(),
    val timer: TimerTileSettings = TimerTileSettings(),
    val hotspot: HotspotCard? = null,
)

/**
 * Expand / collapse control surface kept in sync with the legacy flows on the controller.
 * [forced] overrides the pill open state when non-null; the epoch counters trigger
 * open/collapse animations in Compose without changing the underlying event.
 */
internal data class IslandExpandState(
    val forced: Boolean? = null,
    val expanded: Boolean = false,
    val collapseEpoch: Long = 0L,
    val openEpoch: Long = 0L,
)

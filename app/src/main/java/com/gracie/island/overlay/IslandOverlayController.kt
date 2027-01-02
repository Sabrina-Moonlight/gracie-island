package com.gracie.island.overlay

import com.gracie.island.core.CallAudioBus
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Region
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.gracie.island.R
import com.gracie.island.core.CenterShortcutExecutor
import com.gracie.island.core.CutoutMetrics
import com.gracie.island.core.CutoutSignal
import com.gracie.island.core.CutoutKind
import com.gracie.island.core.CutoutWidthBus
import com.gracie.island.core.DynamicTile
import com.gracie.island.core.IslandEventBus
import com.gracie.island.core.IslandPreviewBus
import com.gracie.island.core.PermissionDotPreviewBus
import com.gracie.island.core.ForegroundAppBus
import com.gracie.island.core.NowPlayingBus
import com.gracie.island.core.OnCallBus
import com.gracie.island.core.RunningTimerBus
import com.gracie.island.core.SystemEventType
import com.gracie.island.core.stateFamily
import com.gracie.island.data.AppPreferences
import com.gracie.island.data.AppearancePreferences
import com.gracie.island.data.AppearanceSettings
import com.gracie.island.data.BehaviourPreferences
import com.gracie.island.data.BehaviourSettings
import com.gracie.island.data.CenterShortcut
import com.gracie.island.data.EmptyClickAction
import com.gracie.island.data.asHiddenEmptyCutout
import com.gracie.island.data.GlobalAction
import com.gracie.island.data.HorizontalCutoutMode
import com.gracie.island.data.SatellitePosition
import com.gracie.island.data.StatusDotSide
import com.gracie.island.data.CutoutColor
import com.gracie.island.data.DynamicRole
import com.gracie.island.data.DynamicTilePreferences
import com.gracie.island.data.EventPreferences
import com.gracie.island.data.IconPreferences
import com.gracie.island.data.IconSource
import com.gracie.island.data.EmptyPillInfoPreferences
import com.gracie.island.data.EmptyPillInfoSettings
import com.gracie.island.data.IslandDimensions
import com.gracie.island.data.asEmptyInfoCutout
import com.gracie.island.data.widenedRightFor
import com.gracie.island.data.emptyInfoSideRoomDp
import com.gracie.island.events.BatteryBus
import com.gracie.island.events.CellBus
import com.gracie.island.events.headphoneLowPercent
import com.gracie.island.events.WifiBus
import com.gracie.island.swe.SweData
import com.gracie.island.data.IslandLayout
import com.gracie.island.data.bottomEarDp
import com.gracie.island.data.notchOverhangDp
import com.gracie.island.data.LayoutPreferences
import com.gracie.island.data.asCallCutout
import com.gracie.island.data.asSplitCallCutout
import com.gracie.island.data.asTinyCutout
import com.gracie.island.data.MusicTilePreferences
import com.gracie.island.data.MusicTileSettings
import com.gracie.island.data.PermissionDotColors
import com.gracie.island.data.PermissionDotPosition
import com.gracie.island.data.PermissionDotPreferences
import com.gracie.island.data.PhoneTilePreferences
import com.gracie.island.data.PhoneTileSettings
import com.gracie.island.data.TimerTilePreferences
import com.gracie.island.data.TimerTileSettings
import com.gracie.island.service.CutoutNotificationListenerService
import com.gracie.island.system.HotspotClients
import com.gracie.island.system.LocalizedOverlayContent
import com.gracie.island.system.LocalizedStrings
import com.gracie.island.system.PermissionUsage
import com.gracie.island.system.PermissionUsageMonitor
import com.gracie.island.system.ShizukuState
import com.gracie.island.system.ShizukuStatus
import com.gracie.island.ui.theme.GracieIslandTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.reflect.Proxy
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Owns the single overlay window and drives it from the [IslandEventBus]. Created and
 * destroyed by the accessibility service, whose context is required to add a
 * TYPE_ACCESSIBILITY_OVERLAY window without the SYSTEM_ALERT_WINDOW permission.
 *
 * The window is a fixed, full-width band (its height only changes when the layout config
 * changes). The island's size, position and corners are animated inside it by Compose, so
 * expand/collapse never resizes the window per frame — that was the source of the jank. The
 * window is made non-touchable while nothing is showing so it doesn't block the screen.
 *
 * So the fixed window doesn't swallow touches around the island (e.g. the notification-shade
 * pull), a touchable region tracking just the pill's rectangle is installed on the window (see
 * [installTouchableRegion]); everything outside it falls through to the app behind. Crucially this
 * only marks which pixels are touchable — it never resizes the window — so the animation stays
 * smooth. It relies on a semi-private API and degrades gracefully (window stays fully touchable)
 * where that isn't available.
 */
class IslandOverlayController(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val windowManager = requireNotNull(context.getSystemService<WindowManager>())
    private val displayManager = context.getSystemService<DisplayManager>()
    private val keyguardManager = context.getSystemService<KeyguardManager>()
    private val lifecycleOwner = OverlayLifecycleOwner()
    private val resolver = IconResolver(context)
    private val strings = LocalizedStrings(context)
    private val iconPreferences = IconPreferences(context)
    private val layoutPreferences = LayoutPreferences(context)
    private val behaviourPreferences = BehaviourPreferences(context)
    private val appearancePreferences = AppearancePreferences(context)
    private val eventPreferences = EventPreferences(context)
    private val dynamicTilePreferences = DynamicTilePreferences(context)
    private val musicTilePreferences = MusicTilePreferences(context)
    private val phoneTilePreferences = PhoneTilePreferences(context)
    private val timerTilePreferences = TimerTilePreferences(context)
    private val appPreferences = AppPreferences(context)
    private val permissionDotPreferences = PermissionDotPreferences(context)
    private val emptyPillInfoPreferences = EmptyPillInfoPreferences(context)
    private val density = context.resources.displayMetrics.density

    /**
     * Full display width, used by the island to size itself as a percentage of the screen. Read
     * from the *current* window metrics so it follows the device between portrait and landscape —
     * recomputed on rotation by [onOrientationChanged]. (maximumWindowMetrics would stay pinned to
     * the natural orientation, leaving the landscape pill and its touchable-region carve-out
     * mis-sized.) The px value is read live by the touchable region; the dp value is a flow so the
     * pill re-sizes on rotation without recreating the ComposeView.
     */
    private var displayWidthPx: Int = computeDisplayWidthPx()
    private val displayWidthDp = MutableStateFlow((displayWidthPx / density).toInt())

    /**
     * The screen width in dp *without* the truncation of [displayWidthDp]. A full-width island sized
     * from the truncated value falls up to a pixel short of the screen edge.
     */
    private val displayWidthExactDp = MutableStateFlow(displayWidthPx / density)

    /**
     * The camera cutout's right edge in dp, measured from the screen's horizontal centre, or null
     * on a device that reports no cutout. The music tile's tiny "Mini player" pill hangs off it;
     * everything else is centred and ignores this. Re-measured on rotation, since the hole moves to
     * a side edge in landscape.
     */
    private val cameraRightEdgeDp = MutableStateFlow(measureCameraRightEdgeDp())

    /**
     * The camera cutout's left edge in dp, measured from the screen's horizontal centre (negative to
     * its left), or null on a device that reports no cutout. The status dot is parked beside it.
     * Re-measured on rotation like [cameraRightEdgeDp].
     */
    private val cameraLeftEdgeDp = MutableStateFlow(measureCameraLeftEdgeDp())

    /** Half the camera's height on a landscape screen, 0 otherwise: what the stuck pill steps past. */
    private val cameraHalfHeightDp = MutableStateFlow(measureCameraHalfHeightDp())

    /**
     * The orientation the live window geometry was built for, so [onOrientationChanged] only reacts
     * to an actual portrait <-> landscape flip. Also the single source of truth for the current
     * orientation, ready for orientation-specific layout settings later.
     */
    private var currentOrientation: Int = context.resources.configuration.orientation
    private val orientationState = MutableStateFlow(currentOrientation)

    /**
     * The live display rotation (Surface.ROTATION_*). Tracked separately from [currentOrientation]
     * because a 90° <-> 270° flip keeps the orientation LANDSCAPE yet moves the camera to the
     * opposite edge, so stick-to-camera must react to it too. The flow drives the pill's rotated
     * rendering so it re-orients on that flip without recreating the ComposeView.
     */
    private var currentRotation: Int = currentDisplayRotation()
    private val rotationState = MutableStateFlow(currentRotation)

    /** Rotation, size and camera cutout of the display, all read at the same moment from the same source. */
    private data class DisplayGeometry(
        val rotation: Int,
        val widthPx: Int,
        val heightPx: Int,
        val cutout: RectF?,
    )

    /** The last display geometry the island was placed for; a display event that changes nothing is ignored. */
    private var lastGeometry: DisplayGeometry = readDisplayGeometry()

    /**
     * Hears every real change of the screen (rotation, size, camera cutout), including the ones the
     * configuration callback never reports, such as flipping landscape <-> reverse landscape.
     */
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) onDisplayGeometryChanged()
        }
    }

    /**
     * True when the landscape camera is on the right edge. A flow (not computed once per rotation in
     * the composition) so it can be re-measured just after a rotation, when Android sometimes still
     * reports the old display values.
     */
    private val cameraOnRightState = MutableStateFlow(
        (getLandscapeCameraGravity() and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT,
    )

    /**
     * Set while a rotation cross-fade is applying the new geometry with the island hidden, so the
     * pill snaps to its new shape/placement instead of sliding there — the movement stays invisible
     * and only the fade is seen.
     */
    private val rotationSnapState = MutableStateFlow(false)

    private val displayHeightPx: Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.maximumWindowMetrics.bounds.height()
        } else {
            @Suppress("DEPRECATION")
            context.resources.displayMetrics.heightPixels
        }
    private val displayHeightDp: Int = (displayHeightPx / density).toInt()

    private val currentEvent = MutableStateFlow<IslandEvent?>(null)

    /**
     * The event parked in the satellite bubble beside the pill, or null when the island is whole.
     * Holds whatever [currentEvent] displaced, so a pinned live tile stays visible instead of
     * vanishing until [livePillToReturnTo] brings it back. Capacity is exactly one.
     */
    private val satelliteEvent = MutableStateFlow<IslandEvent?>(null)
    private var satelliteDismissJob: Job? = null
    private var satelliteSystemEventType: SystemEventType? = null

    /**
     * When the pill's / bubble's auto-dismiss is due, or null while that slot is pinned (a live
     * tile). Carried across a demotion so a notification pushed into the bubble expires on its
     * original schedule rather than getting a fresh lease.
     */
    private var currentDeadlineMs: Long? = null
    private var satelliteDeadlineMs: Long? = null

    /**
     * Set while the pill is showing an event tapped out of the bubble. The two slots are swapped
     * for the duration so the expanded cutout acts on a real [currentEvent], and swapped back when
     * it collapses — the bubble is hidden while expanded, so the user never sees them move.
     */
    private var restoreSlotsOnCollapse = false
    private val layoutState = MutableStateFlow(IslandLayout.DEFAULT)
    private val forcedExpanded = MutableStateFlow<Boolean?>(null)
    private val behaviourState = MutableStateFlow(BehaviourSettings())
    private val appearanceState = MutableStateFlow(AppearanceSettings())

    /**
     * Aggregated preference snapshot. Updated whenever a mirrored field changes so future
     * call sites can read one object instead of a dozen maps. Phase 1: dual-write only.
     */
    private val runtimeConfig = MutableStateFlow(IslandRuntimeConfig())

    /** Expand control counters + forced flag, kept in sync with the legacy flows/vars. */
    private val expandState = MutableStateFlow(IslandExpandState())

    /**
     * Whether the permission dots are switched on, and which end of the pill they sit on. *What* to
     * draw comes from [PermissionUsageMonitor] instead; the enabled flag is mirrored separately so
     * the island can keep the (empty) dot row mounted and let each dot animate itself.
     */
    /** The resting pill's clock / unread / battery settings; read by the composition and the touch region alike. */
    private val emptyInfoState = MutableStateFlow(EmptyPillInfoSettings())
    private val permissionDotEnabledState = MutableStateFlow(false)
    private val permissionDotPositionState = MutableStateFlow(PermissionDotPosition.RIGHT)
    private val permissionDotColorsState = MutableStateFlow(PermissionDotColors())
    private val permissionDotVerticalState = MutableStateFlow(false)
    private var customIcons: Map<SystemEventType, IconSource> = emptyMap()
    private var eventEnabled: Map<SystemEventType, Boolean> = emptyMap()
    private var eventDurations: Map<SystemEventType, Int> = emptyMap()
    private var eventPersistent: Map<SystemEventType, Boolean> = emptyMap()
    private var eventAnimatedIcons: Map<SystemEventType, Boolean> = emptyMap()
    private var eventAnimatedIconLoops: Map<SystemEventType, Boolean> = emptyMap()
    private var eventColors: Map<SystemEventType, CutoutColor> = emptyMap()

    /** Hotspot card options (count style, Turn-off colour) handed to every resolved event. */
    private var hotspotCard: HotspotCard? = null
    /**
     * The system event currently on the pill, so its auto-dismiss uses that event's own duration
     * override (null while a notification or live tile is showing → the global normal duration).
     */
    private var currentSystemEventType: SystemEventType? = null

    /**
     * The notification key the pill last mirrored, so the listener can be told the moment that pill
     * goes away and a notification it was holding back is due in the panel. See
     * [observeMirroredKey].
     */
    private var mirroredKey: String? = null
    private var eventDynamicColor: Boolean = false
    private var eventDynamicColorRole: DynamicRole = DynamicRole.PRIMARY
    private var eventDynamicColorOpacity: Float = 1f
    private var tileEnabled: Map<DynamicTile, Boolean> = emptyMap()
    /** Packages the user muted on the Apps screen: nothing they post reaches the cutout. */
    private var disabledApps: Set<String> = emptySet()
    /** Packages allowed on the cutout but never allowed to expand it on their own. */
    private var normalOnlyApps: Set<String> = emptySet()
    private var musicSettings: MusicTileSettings = MusicTileSettings()
    private var phoneSettings: PhoneTileSettings = PhoneTileSettings()
    private var timerSettings: TimerTileSettings = TimerTileSettings()
    private var previewPinned = false
    private var previewExpanded = false
    private val expandedState = MutableStateFlow(false)

    /** Whether the island is open. Observed by the overlay, see [isStuckToCamera]. */
    private var expanded: Boolean
        get() = expandedState.value
        set(value) {
            expandedState.value = value
            publishExpandState()
        }
    /**
     * True while a media session is actively playing; keeps the music cutout pinned up (no
     * auto-dismiss) for as long as playback lasts.
     */
    private var musicPlaying = false
    /**
     * The last resolved music event, so the pill can return after a notification/system event that
     * briefly took over the cutout while playback carried on.
     */
    private var lastMusicEvent: IslandEvent? = null
    /**
     * The package of the app currently in the foreground, from the accessibility service. Drives
     * the "Visible in player app" option: when off, the music cutout hides while this matches the
     * player.
     */
    private var foregroundPackage: String? = null
    /**
     * True while the music cutout is being held hidden because the playing app is in the foreground
     * and "Visible in player app" is off, so it can be brought back when the user leaves that app.
     */
    private var playerAppHidden = false
    /**
     * True while the phone cutout is being held hidden because the phone app is full screen in the
     * foreground, so it can be brought back when the user leaves the phone app.
     */
    private var phoneAppHidden = false
    /**
     * True while a phone call is present; keeps the call cutout pinned up (no auto-dismiss) for the
     * whole call, and — like [lastMusicEvent] — lets the pill return after an interruption.
     */
    private var callActive = false
    private var lastCallEvent: IslandEvent? = null
    /**
     * True while a countdown timer is running; keeps the timer cutout pinned up (no auto-dismiss)
     * for the whole countdown, and — like [lastCallEvent] — lets the pill return after an
     * interruption.
     */
    private var timerActive = false
    private var lastTimerEvent: IslandEvent? = null
    // True while the device is locked (screen off or keyguard active); keeps the locked cutout pinned
    // up (no auto-dismiss) until the screen is unlocked.
    private var isDeviceLocked = false
    private var lastLockEvent: IslandEvent? = null

    /**
     * The one system event kept up for as long as its state lasts (its "Persistent event" switch is
     * on), and its type. Like [lastLockEvent] it is what the pill returns to after an interruption;
     * both are cleared when a same-family signal ends it or the user dismisses it.
     */
    private var persistentEvent: IslandEvent? = null
    private var persistentType: SystemEventType? = null
    private var headphonesLow = false

    /** The low battery warning, remembered so it returns after something else had the island. */
    private var lowHeadphoneEvent: IslandEvent? = null

    /** The user swiped the warning away: it stays away until the headset recovers or leaves. */
    private var lowHeadphoneSwiped = false

    /** A neutral sample shown while the settings screen pins the island open. */
    private val previewEvent by lazy {
        IslandEvent(
            id = -1L,
            icon = IslandIcon.Vector(Icons.Rounded.Tune),
            label = strings.get(R.string.preview_label),
            detail = strings.get(R.string.preview_detail),
            appName = strings.get(R.string.app_name),
            postTimeMs = System.currentTimeMillis(),
            accent = Color(0xFF60A5FA),
            appColor = Color(0xFF60A5FA),
        )
    }

    private var composeView: ComposeView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var dismissJob: Job? = null
    private var windowResizeJob: Job? = null
    private var cutoutWidthJob: Job? = null
    private val collapseTrigger = MutableStateFlow(0L)

    /** Counts the taps that opened the bubble's event, see [onSatellitePromote]. */
    private val openRequest = MutableStateFlow(0L)

    /**
     * The installed OnComputeInternalInsetsListener (a reflection Proxy), kept so it can be
     * removed.
     */
    private var insetsListener: Any? = null

    /**
     * True while the window has been torn down because "hide on lockscreen" or "hide in landscape"
     * is active. Guards signal handling and drives whether the window currently exists.
     */
    private var overlayHidden = false
    private var savedEventBeforeHide: IslandEvent? = null

    /** Guards against double [start] from the accessibility service reconnect path. */
    private var started = false

    /**
     * Re-evaluate lock visibility whenever the screen or lock state changes. All are protected
     * system broadcasts.
     */
    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = applyLockVisibility()
    }

    /**
     * Brings the island up: the fake lifecycle, the overlay window, the lock receiver, and one
     * collector per preference group. Mirrored by [stop].
     */
    fun start() {
        if (started) return
        started = true
        lifecycleOwner.onCreate()
        addOverlay()
        registerLockReceiver()
        displayManager?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        observeIconPreferences()
        observeLayout()
        observeBehaviour()
        observeAppearance()
        observeEventPreferences()
        observeEventDurations()
        observeEventPersistent()
        observeEventAnimatedIcons()
        observeAppCounts()
        observeEventColors()
        observeHotspotCard()
        HotspotClients.start(scope)
        observeEventDynamicColor()
        observeEventDynamicColorRole()
        observeEventDynamicColorOpacity()
        observeTilePreferences()
        observeAppPreferences()
        observePermissionDotSettings()
        observeEmptyPillInfo()
        observeMusicSettings()
        observePhoneSettings()
        observeTimerSettings()
        observeNowPlaying()
        observeForegroundApp()
        observeOnCall()
        observeRunningTimer()
        observePreviewPin()
        observeSignals()
        observeVisibility()
        observeMirroredKey()
    }

    /**
     * Takes the island down and undoes everything [start] set up, releasing anything the rest of
     * the system would otherwise keep holding on the island's behalf.
     */
    fun stop() {
        // Cancel timed work first so nothing fires after the window is gone.
        satelliteDismissJob?.cancel()
        satelliteDismissJob = null
        dismissJob?.cancel()
        dismissJob = null
        windowResizeJob?.cancel()
        windowResizeJob = null
        // Nothing is left to widen the cutout, so hand the status bar back rather than leaving it
        // blank for as long as the service stays off.
        cutoutWidthJob?.cancel()
        cutoutWidthJob = null
        // The island is going away with a pill still up, so nothing is left to mirror the
        // notification it was standing in for — hand it back to the panel before the collector that
        // would normally notice dies with the scope.
        mirroredKey?.let { CutoutNotificationListenerService.release(it) }
        mirroredKey = null
        CutoutWidthBus.update(kind = null, grownForDots = false, grownForStatusDot = false)
        runCatching { context.unregisterReceiver(lockReceiver) }
        runCatching { displayManager?.unregisterDisplayListener(displayListener) }
        removeOverlay()
        lifecycleOwner.onDestroy()
        HotspotClients.stop()
        started = false
        scope.cancel()
    }

    /**
     * Watches for the screen locking and unlocking, which the "hide on lockscreen" setting acts on.
     */
    private fun registerLockReceiver() {
        ContextCompat.registerReceiver(
            context,
            lockReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
    }

    /**
     * Enforce "hide on lockscreen" and "hide in landscape" by fully adding or removing the overlay window.
     * Tearing the window down — rather than just hiding it — means nothing is composed or drawn while
     * locked or in landscape, and gesture areas stay completely unblocked.
     */
    private fun applyLockVisibility() {
        val isKeyguardLocked = keyguardManager?.isKeyguardLocked == true
        val isDeviceLockedActual = keyguardManager?.isDeviceLocked == true
        isDeviceLocked = isDeviceLockedActual
        val cfg = runtimeConfig.value
        val shouldHideLock = cfg.behaviour.hideOnLockscreen && isKeyguardLocked
        val isLandscapeHidden = cfg.behaviour.horizontalCutoutMode == HorizontalCutoutMode.HIDDEN ||
            cfg.behaviour.hideInLandscape
        val shouldHideLandscape = isLandscapeHidden &&
            currentOrientation == Configuration.ORIENTATION_LANDSCAPE
        val shouldHide = shouldHideLock || shouldHideLandscape

        when {
            shouldHide && !overlayHidden -> {
                overlayHidden = true
                dismissJob?.cancel()
                windowResizeJob?.cancel()
                if (currentEvent.value != null) {
                    savedEventBeforeHide = currentEvent.value
                }
                currentEvent.value = null
                removeOverlay()
            }

            !shouldHide && overlayHidden -> {
                overlayHidden = false
                addOverlay()
                syncWindowSize()
                restoreActiveState()
            }

            !shouldHide && !overlayHidden && isDeviceLockedActual && currentEvent.value == null -> {
                showLockedEvent()
            }

            !shouldHide && !overlayHidden && !isDeviceLockedActual && currentEvent.value?.id == lastLockEvent?.id && lastLockEvent != null -> {
                lastLockEvent = null
                IslandEventBus.emit(CutoutSignal.System(SystemEventType.DEVICE_UNLOCKED))
            }
        }
    }

    private fun showLockedEvent() {
        val cfg = runtimeConfig.value
        if (!cfg.behaviour.cutoutEnabled || cfg.eventEnabled[SystemEventType.DEVICE_LOCKED] == false) return
        val lockedSignal = CutoutSignal.System(SystemEventType.DEVICE_LOCKED)
        val resolved = resolveFromConfig(lockedSignal)
            .copy(initiallyExpanded = false, normalOnly = false)
        isDeviceLocked = true
        lastLockEvent = resolved
        currentEvent.value = resolved
        dismissJob?.cancel()
        syncWindowSize()
    }

    /**
     * Puts back whatever should be on screen after the island was hidden, in priority order: a
     * pinned preview, then a call, then music, then a timer, then whatever pill was interrupted.
     * Only the last of those is given a fresh dismiss timer, since the live tiles stay until their
     * state ends.
     */
    private fun restoreActiveState() {
        // Drop stale live-tile snapshots before asking the arbiter: a call/music/timer that already
        // ended must not come back after lock or hide.
        if (!callActive || OnCallBus.state.value == null) {
            lastCallEvent = null
        }
        if (!musicPlaying || NowPlayingBus.state.value == null) {
            lastMusicEvent = null
        }
        if (!timerActive || RunningTimerBus.state.value == null) {
            lastTimerEvent = null
        }
        val decision = IslandEventArbiter.decideRestore(
            IslandEventArbiter.RestoreInput(
                previewPinned = previewPinned,
                previewExpanded = previewExpanded,
                previewEvent = previewEvent,
                callActive = callActive && lastCallEvent != null,
                lastCallEvent = lastCallEvent,
                musicPlaying = musicPlaying && lastMusicEvent != null && !playerAppHidden,
                lastMusicEvent = lastMusicEvent,
                playerAppHidden = playerAppHidden,
                musicDocks = musicDocks(),
                timerActive = timerActive && lastTimerEvent != null,
                lastTimerEvent = lastTimerEvent,
                isDeviceLocked = isDeviceLocked,
                lastLockEvent = lastLockEvent,
                persistentEvent = persistentEvent,
                persistentType = persistentType,
                savedEventBeforeHide = savedEventBeforeHide,
            ),
        )
        when (decision) {
            is IslandEventArbiter.RestoreDecision.Preview -> {
                dismissJob?.cancel()
                setForcedExpanded(decision.expanded)
                expanded = decision.expanded
                currentEvent.value = decision.event
                setTouchable(false)
            }
            is IslandEventArbiter.RestoreDecision.Call -> {
                dismissJob?.cancel()
                expanded = false
                currentEvent.value = decision.event
            }
            is IslandEventArbiter.RestoreDecision.Music -> {
                dismissJob?.cancel()
                currentEvent.value = decision.event
            }
            is IslandEventArbiter.RestoreDecision.Timer -> {
                dismissJob?.cancel()
                currentEvent.value = decision.event
            }
            is IslandEventArbiter.RestoreDecision.LockPinned -> {
                dismissJob?.cancel()
                expanded = false
                currentEvent.value = decision.event
            }
            is IslandEventArbiter.RestoreDecision.Persistent -> {
                dismissJob?.cancel()
                expanded = false
                currentSystemEventType = decision.type
                currentEvent.value = decision.event
            }
            IslandEventArbiter.RestoreDecision.ShowDefaultLocked -> {
                showLockedEvent()
            }
            is IslandEventArbiter.RestoreDecision.Interrupted -> {
                // One-shot system/notification pill: only restore if we still have a snapshot.
                val event = decision.event
                dismissJob?.cancel()
                expanded = decision.expanded
                currentEvent.value = event
                savedEventBeforeHide = null
                syncWindowSize()
                scheduleDismiss()
            }
            IslandEventArbiter.RestoreDecision.None -> Unit
        }
        syncMusicDock()
    }

    /**
     * Whether the island is drawn stuck to the camera. The one exception in that mode is the open
     * music player, which is placed and sized as in Center until it closes.
     */
    private fun isStuckToCamera(open: Boolean = expanded): Boolean =
        orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
            behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA &&
            !(open && currentEvent.value?.media != null)

    /**
     * The open music player while the mode is Stick to camera: it stays on the camera's side of the
     * screen, just past the hole, instead of moving to the top centre.
     */
    private fun isPlayerAtCamera(open: Boolean = expanded): Boolean =
        orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
            behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA &&
            open && currentEvent.value?.media != null

    /**
     * Landscape with Stick to camera. The window then keeps one size and place for both the stuck pill
     * and the open player: resizing it as the player closed made the island jump around.
     */
    private fun isStickWindow(): Boolean =
        orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
            behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA

    private fun playerHeightPx(layout: IslandLayout): Int {
        val dims = effectiveDims(layout, expanded = true)
        // Centred on the camera, so the swipe-down stretch needs room at both ends.
        val heightDp = dims.heightDp + dims.bottomEarDp + currentHeightBonusDp(true) +
            (PULL_STRETCH_MAX_DP + WINDOW_MARGIN_DP) * 2
        return (heightDp * density).toInt()
    }

    /** How far the player moves off the camera's line so a camera near a corner leaves it on screen. */
    private fun playerShiftPx(layout: IslandLayout): Int {
        val bounds = CutoutMetrics.displayCutoutBoundsPx(context) ?: return 0
        val (_, heightPx) = currentScreenSizePx()
        val offset = (bounds.centerY() - heightPx / 2f).roundToInt()
        val room = ((heightPx - playerHeightPx(layout)) / 2).coerceAtLeast(0)
        return offset.coerceIn(-room, room) - offset
    }

    /** How far in from the camera's screen edge the player starts, so the hole never covers it. */
    private fun playerSideInsetDp(): Float {
        val bounds = CutoutMetrics.displayCutoutBoundsPx(context) ?: return PLAYER_SIDE_MARGIN_DP
        val (widthPx, _) = currentScreenSizePx()
        val onRight = (getLandscapeCameraGravity() and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT
        val holeDepthPx = if (onRight) widthPx - bounds.left else bounds.right
        return holeDepthPx / density + SPLIT_CAMERA_GAP_DP
    }

    /** The player beside the camera is as wide as in portrait: a share of the screen's short side. */
    private fun playerSideWidthDp(layout: IslandLayout): Float {
        val (widthPx, heightPx) = currentScreenSizePx()
        return minOf(widthPx, heightPx) / density * layout.expanded.widthPercent / 100f
    }

    /** Whether the shown event may not open in the current landscape mode. */
    private fun isNoExpandLandscape(): Boolean {
        if (currentOrientation != Configuration.ORIENTATION_LANDSCAPE) return false
        return when (runtimeConfig.value.behaviour.horizontalCutoutMode) {
            HorizontalCutoutMode.NORMAL_ONLY -> true
            HorizontalCutoutMode.STICK_TO_CAMERA -> currentEvent.value?.media == null
            else -> false
        }
    }

    /** The current window width in px, following the device's live orientation. */
    private fun computeDisplayWidthPx(): Int {
        val (width, height) = currentScreenSizePx()
        // In landscape mode, size relative to portrait width so the pill remains reasonably sized
        // and leaves ample space on either side of the top edge for the notification shade pull.
        // Judge landscape from the window's own shape, not from [currentOrientation]: this runs while
        // the properties are still initialising (before [currentOrientation] has a value) and during a
        // rotation (before it is updated), when that field would still be wrong.
        return if (width > height) minOf(width, height) else width
    }

    /**
     * React to a device rotation. The pill sizes itself as a percentage of the screen width, so on a
     * portrait <-> landscape flip both the pill and the window that hugs it ([syncWindowSize]) must be
     * recomputed for the new width — otherwise the landscape window is sized for portrait and the band
     * ends up covering the shade-pull area. Recompute the width, let the pill re-size via [displayWidthDp],
     * and re-hug the window; the window is updated in place, never torn down (re-adding it leaves the
     * overlay fully touchable).
     *
     * Gated on an actual portrait <-> landscape flip via [currentOrientation]; other configuration
     * changes (font scale, night mode, …) are ignored. This is the hook for orientation-specific layout
     * settings later — [currentOrientation] is the single place the live orientation is tracked.
     */
    fun onOrientationChanged(orientation: Int) {
        val rotation = currentDisplayRotation()
        if (orientation == currentOrientation && rotation == currentRotation) return
        val view = composeView
        // With nothing on screen there is nothing to cross-fade — apply the new geometry at once.
        if (view == null || overlayHidden) {
            applyRotation(orientation, rotation)
            return
        }
        // Stuck to the camera the island is pinned to one spot per orientation and is meant to simply
        // be there, so the cross-fade below is the whole of what reads as it travelling: the fade-out
        // leaves it sitting at its portrait placement on an already-landscape screen. Swap outright
        // instead, holding the snap over the frame that adopts the new geometry so nothing springs.
        if (behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA) {
            rotationSnapState.value = true
            applyRotation(orientation, rotation)
            view.post { rotationSnapState.value = false }
            return
        }
        // Cross-fade across the rotation: fade the island out at its old placement, snap to the new
        // geometry while it is invisible (so it never slides from the top band to the side edge),
        // then fade it back in.
        view.animate().cancel()
        view.animate()
            .alpha(0f)
            .setDuration(ROTATION_FADE_MS)
            .withEndAction {
                rotationSnapState.value = true
                applyRotation(orientation, rotation)
                val revealed = composeView
                if (revealed == null || overlayHidden) {
                    rotationSnapState.value = false
                    return@withEndAction
                }
                revealed.animate()
                    .alpha(1f)
                    .setDuration(ROTATION_FADE_MS)
                    .withEndAction { rotationSnapState.value = false }
                    .start()
            }
            .start()
    }

    /** Re-read the screen width, the camera position and the camera side from the live display. */
    private fun refreshGeometry() {
        val widthPx = computeDisplayWidthPx()
        displayWidthPx = widthPx
        val widthDp = (widthPx / density).toInt()
        if (displayWidthDp.value != widthDp) displayWidthDp.value = widthDp
        val widthExact = widthPx / density
        if (displayWidthExactDp.value != widthExact) displayWidthExactDp.value = widthExact
        val right = measureCameraRightEdgeDp()
        if (cameraRightEdgeDp.value != right) cameraRightEdgeDp.value = right
        val left = measureCameraLeftEdgeDp()
        if (cameraLeftEdgeDp.value != left) cameraLeftEdgeDp.value = left
        val half = measureCameraHalfHeightDp()
        if (cameraHalfHeightDp.value != half) cameraHalfHeightDp.value = half
        val onRight =
            (getLandscapeCameraGravity() and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT
        if (cameraOnRightState.value != onRight) cameraOnRightState.value = onRight
    }

    /** Rotation, size and camera cutout as the display reports them right now. */
    private fun readDisplayGeometry(): DisplayGeometry {
        val (widthPx, heightPx) = currentScreenSizePx()
        return DisplayGeometry(
            rotation = currentDisplayRotation(),
            widthPx = widthPx,
            heightPx = heightPx,
            cutout = CutoutMetrics.displayCutoutBoundsPx(context),
        )
    }

    /**
     * The screen really changed (reported by [displayListener], no fixed delays). A new rotation or
     * orientation goes through [onOrientationChanged]; if only the size or the camera data arrived
     * late, the geometry is read again and the window is re-placed.
     */
    private fun onDisplayGeometryChanged() {
        val geometry = readDisplayGeometry()
        if (geometry == lastGeometry) return
        lastGeometry = geometry
        val orientation = if (geometry.widthPx > geometry.heightPx) {
            Configuration.ORIENTATION_LANDSCAPE
        } else {
            Configuration.ORIENTATION_PORTRAIT
        }
        if (orientation != currentOrientation || geometry.rotation != currentRotation) {
            onOrientationChanged(orientation)
            return
        }
        if (composeView == null) return
        refreshGeometry()
        if (overlayHidden) return
        windowResizeJob?.cancel()
        resizeWindow(
            windowWidthPx(layoutState.value),
            windowHeightPx(layoutState.value, expanded),
        )
    }

    /** Second look at the geometry shortly after a rotation; re-places the window only if it changed. */
    private fun remeasureAfterRotation() {
        if (composeView == null || currentDisplayRotation() != currentRotation) return
        refreshGeometry()
        if (overlayHidden) return
        windowResizeJob?.cancel()
        resizeWindow(
            windowWidthPx(layoutState.value),
            windowHeightPx(layoutState.value, expanded),
        )
    }

    /** Adopt a new orientation/rotation: resize to the live width and re-place the window. */
    private fun applyRotation(orientation: Int, rotation: Int) {
        lastGeometry = readDisplayGeometry()
        currentOrientation = orientation
        currentRotation = rotation
        orientationState.value = orientation
        rotationState.value = rotation
        refreshGeometry()
        applyLockVisibility()
        // A landscape mode without a bubble gives playing music back to the pill.
        if (isLandscapeSplitSuppressed()) {
            clearSatellite()
            if (!overlayHidden && runtimeConfig.value.behaviour.splitIslandEnabled) restoreMusicToPill()
        }
        syncMusicDock()
        // Right after a rotation Android can still hand out the previous display's cutout and size, which
        // leaves the island on the wrong edge or the wrong width. Measure again once it has settled.
        composeView?.postDelayed({ remeasureAfterRotation() }, REMEASURE_DELAY_MS)
        composeView?.postDelayed({ remeasureAfterRotation() }, REMEASURE_DELAY_MS * 3)
        if (overlayHidden) return
        // Resize straight to the final geometry in one step (not the usual grow-then-shrink), while the
        // island is still invisible mid cross-fade. The delayed shrink would otherwise fire after the
        // fade-in and visibly slide the pill back to its place.
        windowResizeJob?.cancel()
        resizeWindow(
            windowWidthPx(layoutState.value),
            windowHeightPx(layoutState.value, expanded),
        )
    }

    /**
     * Creates the Compose-hosting overlay window and attaches it to the window manager. This is the
     * one place the island touches the framework's view system.
     */
    private fun addOverlay() {
        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_OUTSIDE || event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    onOutsideTouch()
                }
                false
            }
            setContent {
                val collapse by collapseTrigger.collectAsStateWithLifecycle()
                val opening by openRequest.collectAsStateWithLifecycle()
                val event by currentEvent.collectAsStateWithLifecycle()
                val satellite by satelliteEvent.collectAsStateWithLifecycle()
                val layout by layoutState.collectAsStateWithLifecycle()
                val forced by forcedExpanded.collectAsStateWithLifecycle()
                val behaviour by behaviourState.collectAsStateWithLifecycle()
                val appearance by appearanceState.collectAsStateWithLifecycle()
                val widthDp by displayWidthDp.collectAsStateWithLifecycle()
                val exactWidthDp by displayWidthExactDp.collectAsStateWithLifecycle()
                val cameraRightDp by cameraRightEdgeDp.collectAsStateWithLifecycle()
                val cameraLeftDp by cameraLeftEdgeDp.collectAsStateWithLifecycle()
                val cameraHalfDp by cameraHalfHeightDp.collectAsStateWithLifecycle()
                val orientation by orientationState.collectAsStateWithLifecycle()
                val rotation by rotationState.collectAsStateWithLifecycle()
                val snapGeometry by rotationSnapState.collectAsStateWithLifecycle()
                val permissionUsage by PermissionUsageMonitor.usage.collectAsStateWithLifecycle()
                val emptyInfo by emptyInfoState.collectAsStateWithLifecycle()
                val unreadCounts by CutoutNotificationListenerService.unreadCounts.collectAsStateWithLifecycle()
                val battery by BatteryBus.status.collectAsStateWithLifecycle()
                val wifi by WifiBus.status.collectAsStateWithLifecycle()
                val cell by CellBus.status.collectAsStateWithLifecycle()
                val hotspot by HotspotClients.state.collectAsStateWithLifecycle()
                val shizukuStatus by ShizukuState.status.collectAsStateWithLifecycle()
                val permissionDotsEnabled by permissionDotEnabledState.collectAsStateWithLifecycle()
                val permissionDotPosition by permissionDotPositionState.collectAsStateWithLifecycle()
                val permissionDotColors by permissionDotColorsState.collectAsStateWithLifecycle()
                val permissionDotVertical by permissionDotVerticalState.collectAsStateWithLifecycle()
                // The dot settings screen shows every enabled dot here, switch on or not.
                val permissionDotPreview by PermissionDotPreviewBus.active.collectAsStateWithLifecycle()
                val isStickMode = orientation == Configuration.ORIENTATION_LANDSCAPE &&
                    behaviour.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA
                // Stuck to the camera only the music player opens.
                val isNoExpandLandscape = orientation == Configuration.ORIENTATION_LANDSCAPE &&
                    (behaviour.horizontalCutoutMode == HorizontalCutoutMode.NORMAL_ONLY ||
                     (isStickMode && event?.media == null))
                // "Forced collapsed" only belongs to the modes that never expand (and to the settings
                // preview). Left over from one of them — an event that arrived while stuck to the
                // camera, say — it would make a tap in Center open the app instead of the player.
                val previewPinnedNow by IslandPreviewBus.active.collectAsStateWithLifecycle()
                val effectiveForced = when {
                    isNoExpandLandscape -> false
                    forced == false && !previewPinnedNow -> null
                    else -> forced
                }
                val open by expandedState.collectAsStateWithLifecycle()
                val isStickToCamera = isStickMode && !(open && event?.media != null)
                val playerAtCamera = isStickMode && !isStickToCamera
                val cameraOnRight by cameraOnRightState.collectAsStateWithLifecycle()
                // Stuck to the camera, the pill must sit on the same edge the window is anchored to
                // (the real camera side), not the edge the rotation value suggests.
                val rot270 = if (isStickMode) cameraOnRight else rotation == Surface.ROTATION_270

                // With Split island on, the lit dots ride in the bubble and the pill draws none.
                val dotsInBubble = dotsGoInBubble(
                    splitEnabled = behaviour.splitIslandEnabled && !layout.collapsed.isNotch,
                    dotsOn = permissionDotsEnabled || permissionDotPreview,
                    usage = permissionUsage,
                    landscape = orientation == Configuration.ORIENTATION_LANDSCAPE,
                    mode = behaviour.horizontalCutoutMode,
                )

                LocalizedOverlayContent {
                    GracieIslandTheme {
                        DynamicIsland(
                            event = event,
                            collapsed = layout.collapsed,
                            expanded = layout.expanded,
                            displayWidthDp = widthDp,
                            displayWidthExactDp = exactWidthDp,
                            cameraRightEdgeDp = cameraRightDp,
                            cameraLeftEdgeDp = cameraLeftDp,
                            forcedExpanded = effectiveForced,
                            collapseTrigger = collapse,
                            openRequest = opening,
                            isStickToCamera = isStickToCamera,
                            sideInsetDp = if (playerAtCamera) playerSideInsetDp() else null,
                            sideWidthDp = if (playerAtCamera) playerSideWidthDp(layout) else null,
                            sideShiftYDp = if (playerAtCamera) playerShiftPx(layout) / density else 0f,
                            isRotation270 = rot270,
                            snapGeometry = snapGeometry,
                            offsetYDp = layout.collapsed.offsetYDp,
                            animationStyle = behaviour.animationStyle,
                            animationSpeed = behaviour.animationSpeed,
                            animationBounce = behaviour.animationBounce,
                            animationDurationMs = behaviour.animationDurationMs,
                            autoCollapse = behaviour.expandedAutoCollapse,
                            autoCollapseMs = behaviour.expandedCollapseSeconds * 1_000L,
                            appearance = appearance,
                            showActions = behaviour.showActionButtons,
                            normalTap = behaviour.normalTap,
                            normalSwipeUp = behaviour.normalSwipeUp,
                            expandedTap = behaviour.expandedTap,
                            expandedSwipeUp = behaviour.expandedSwipeUp,
                            expandedSwipeDown = behaviour.expandedSwipeDown,
                            normalSwipeLeft = behaviour.normalSwipeLeft,
                            normalSwipeRight = behaviour.normalSwipeRight,
                            expandedSwipeLeft = behaviour.expandedSwipeLeft,
                            expandedSwipeRight = behaviour.expandedSwipeRight,
                            showsWhenEmpty = behaviour.emptyPillActive ||
                                (behaviour.cutoutEnabled && satellite?.media != null),
                            showEmptyCutout = behaviour.showEmptyCutout || satellite?.media != null,
                            hiddenEmptyWidthPercent = behaviour.hiddenEmptyWidthPercent,
                            emptyIcon = behaviour.showsWhenEmptyIcon.takeIf { behaviour.showsWhenEmptyShowIcon },
                            emptyIconColor = behaviour.showsWhenEmptyIconColor,
                            emptyInfo = emptyInfo,
                            unreadCounts = unreadCounts,
                            battery = battery,
                            wifi = wifi,
                            cell = cell,
                            hotspot = hotspot,
                            canTurnOffHotspot = shizukuStatus == ShizukuStatus.READY,
                            onTurnOffHotspot = ::onTurnOffHotspot,
                            emptyOpensCenter = behaviour.showsWhenEmptyClickAction == EmptyClickAction.OPEN_CENTER,
                            centerShortcuts = behaviour.centerShortcuts,
                            centerShowLabels = behaviour.centerShowLabels,
                            centerFillContainers = behaviour.centerFillContainers,
                            centerThemedIcons = behaviour.centerThemedIcons,
                            actionButtonAnimation = behaviour.actionButtonAnimation,
                            vibrateOnTap = behaviour.vibrateOnTap,
                            hapticsOnPop = behaviour.hapticsOnPop,
                            statusDotEnabled = behaviour.showStatusDot,
                            statusDotSide = behaviour.statusDotSide,
                            permissionDotsEnabled = permissionDotsEnabled || permissionDotPreview,
                            permissionUsage = if (dotsInBubble) PermissionUsage() else permissionUsage,
                            bubbleDots = if (dotsInBubble) permissionUsage else PermissionUsage(),
                            permissionDotPosition = permissionDotPosition,
                            permissionDotColors = permissionDotColors,
                            permissionDotsVertical = permissionDotVertical,
                            satellite = satellite,
                            satellitePosition = behaviour.satellitePosition,
                            cameraOnRight = cameraOnRight,
                            cameraHalfHeightDp = cameraHalfDp,
                            onSwipeToCamera = if (orientation == Configuration.ORIENTATION_LANDSCAPE &&
                                (behaviour.horizontalCutoutMode == HorizontalCutoutMode.CENTER ||
                                    behaviour.horizontalCutoutMode == HorizontalCutoutMode.NORMAL_ONLY)
                            ) ::onSwipeToCamera else null,
                            onSwipeToCenter = if (isStickToCamera) ::onSwipeToCenter else null,
                            onSatelliteClick = ::onSatellitePromote,
                            onEmptyClick = ::onEmptyClick,
                            onCenterShortcut = ::onCenterShortcut,
                            onExpandedChange = ::onExpandedChanged,
                            onActivate = ::onActivate,
                            onOpenCall = ::onOpenCall,
                            onAction = ::onAction,
                            onReply = ::onReply,
                            onReplyActiveChange = ::onReplyActive,
                            onDismiss = ::onDismiss,
                            onPinToggle = ::onPinToggle,
                        )
                    }
                }
            }
        }
        val params = buildLayoutParams()
        windowManager.addView(view, params)
        composeView = view
        layoutParams = params
        installTouchableRegion(view)
        syncTouchable()
    }

    /**
     * Re-applies the touch flag from the current state. A newly added window needs it because it
     * starts non-touchable (for example after the device is locked and unlocked).
     */
    private fun syncTouchable() {
        setTouchable(
            !previewPinned && (currentEvent.value != null || satelliteEvent.value != null ||
                (runtimeConfig.value.behaviour.emptyPillActive)),
        )
    }

    /**
     * Detaches the overlay window immediately, rather than posting the removal, so a teardown can't
     * leave a view behind on a service that is already going away.
     */
    private fun removeOverlay() {
        composeView?.let { windowManager.removeViewImmediate(it) }
        composeView = null
        insetsListener = null
    }

    /** Copies every mirrored preference into [runtimeConfig]. Call after changing any of them. */
    private fun publishRuntimeConfig() {
        runtimeConfig.value = IslandRuntimeConfig(
            layout = layoutState.value,
            behaviour = behaviourState.value,
            appearance = appearanceState.value,
            emptyPillInfo = emptyInfoState.value,
            permissionDotEnabled = permissionDotEnabledState.value,
            permissionDotPosition = permissionDotPositionState.value,
            permissionDotColors = permissionDotColorsState.value,
            permissionDotVertical = permissionDotVerticalState.value,
            customIcons = customIcons,
            eventEnabled = eventEnabled,
            eventDurations = eventDurations,
            eventPersistent = eventPersistent,
            eventAnimatedIcons = eventAnimatedIcons,
            eventAnimatedIconLoops = eventAnimatedIconLoops,
            eventColors = eventColors,
            eventDynamicColor = eventDynamicColor,
            eventDynamicColorRole = eventDynamicColorRole,
            eventDynamicColorOpacity = eventDynamicColorOpacity,
            tileEnabled = tileEnabled,
            disabledApps = disabledApps,
            normalOnlyApps = normalOnlyApps,
            music = musicSettings,
            phone = phoneSettings,
            timer = timerSettings,
            hotspot = hotspotCard,
        )
    }

    private fun publishExpandState() {
        expandState.value = IslandExpandState(
            forced = forcedExpanded.value,
            expanded = expandedState.value,
            collapseEpoch = collapseTrigger.value,
            openEpoch = openRequest.value,
        )
    }

    private fun setForcedExpanded(value: Boolean?) {
        forcedExpanded.value = value
        publishExpandState()
    }

    private fun bumpCollapseEpoch() {
        collapseTrigger.value = System.currentTimeMillis()
        publishExpandState()
    }

    private fun bumpOpenEpoch() {
        openRequest.value++
        publishExpandState()
    }

    /** Resolves [signal] using the current [runtimeConfig] snapshot (phase 2 read path). */
    private fun resolveFromConfig(signal: CutoutSignal) =
        runtimeConfig.value.let { cfg ->
            resolver.resolve(
                signal = signal,
                customIcons = cfg.customIcons,
                musicSettings = cfg.music,
                phoneSettings = cfg.phone,
                timerSettings = cfg.timer,
                dynamicEventColor = cfg.eventDynamicColor,
                dynamicEventColorRole = cfg.eventDynamicColorRole,
                dynamicEventColorOpacity = cfg.eventDynamicColorOpacity,
                animatedIconEnabled = cfg.eventAnimatedIcons,
                animatedIconLoop = cfg.eventAnimatedIconLoops,
                eventColorOverrides = cfg.eventColors,
                hotspot = cfg.hotspot,
                appearance = cfg.appearance,
            )
        }

    /** Mirrors the user's per-event icon overrides into [customIcons]. */
    private fun observeIconPreferences() = scope.launch {
        iconPreferences.customIcons.collect {
            customIcons = it
            publishRuntimeConfig()
        }
    }

    /**
     * Mirrors the behaviour settings, applying lock visibility as they arrive so a toggle takes
     * effect at once rather than at the next lock.
     */
    private fun observeBehaviour() = scope.launch {
        behaviourPreferences.settings.collect {
            val previousMode = behaviourState.value.horizontalCutoutMode
            behaviourState.value = it
            publishRuntimeConfig()
            // Music is handled by the dock; anything else parked has nowhere to go without a bubble.
            if (isLandscapeSplitSuppressed() && satelliteEvent.value?.media == null) clearSatellite()
            syncMusicDock()
            if (it.horizontalCutoutMode != previousMode && !previewPinned) {
                // The new mode decides whether the island may expand, so drop whatever the old one left.
                setForcedExpanded(
                    when (it.horizontalCutoutMode) {
                        HorizontalCutoutMode.NORMAL_ONLY, HorizontalCutoutMode.STICK_TO_CAMERA ->
                            if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) false else null
                        else -> null
                    },
                )
                syncWindowSize()
            }
            // Toggling "hide on lockscreen" (or first load while already locked) must take effect now.
            applyLockVisibility()
        }
    }

    /**
     * Mirrors the appearance settings, re-syncing the window because the action-button height feeds
     * the expanded window's size.
     */
    private fun observeAppearance() = scope.launch {
        appearancePreferences.settings.collect {
            appearanceState.value = it
            publishRuntimeConfig()
            // The action-button height feeds the expanded window's extra room; keep them in step.
            syncWindowSize()
        }
    }

    /** Mirrors the per-event enabled switches into [eventEnabled]. */
    private fun observeEventPreferences() = scope.launch {
        eventPreferences.enabled.collect {
            eventEnabled = it
            publishRuntimeConfig()
        }
    }

    /** Mirrors the per-event duration overrides into [eventDurations]. */
    private fun observeEventDurations() = scope.launch {
        eventPreferences.durations.collect {
            eventDurations = it
            publishRuntimeConfig()
        }
    }

    /**
     * Mirrors the per-event "Persistent event" switches into [eventPersistent], and lets go of the
     * recorded persistent event at once if its own switch was just turned off.
     */
    private fun observeEventPersistent() = scope.launch {
        eventPreferences.persistent.collect {
            eventPersistent = it
            publishRuntimeConfig()
            releasePersistentIfSwitchedOff()
        }
    }

    /**
     * Whether [type] is kept up while its state lasts. [SystemEventType.DEVICE_LOCKED] is excluded:
     * it is always pinned through [isDeviceLocked] instead.
     */
    private fun isPersistentType(type: SystemEventType): Boolean = when (type) {
        // A running download always stays up (with its progress ring) until it completes or is cancelled.
        SystemEventType.DOWNLOAD_STARTED -> true
        // Headphone battery stays up only while it is low.
        SystemEventType.HEADPHONE_BATTERY -> headphonesLow
        SystemEventType.DEVICE_LOCKED -> false
        else -> runtimeConfig.value.eventPersistent[type] == true
    }

    /** Whether [event] is one of the Downloads system events (started / complete). */
    private fun isDownloadEvent(event: IslandEvent?): Boolean =
        event?.actionIntentAction == android.app.DownloadManager.ACTION_VIEW_DOWNLOADS

    /**
     * Hands the recorded persistent event back to a normal dismiss timer, wherever it sits, once its
     * switch is off — so the change takes effect while the event is still shown.
     */
    private fun releasePersistentIfSwitchedOff() {
        val type = persistentType ?: return
        val event = persistentEvent ?: return
        if (isPersistentType(type)) return
        persistentEvent = null
        persistentType = null
        if (currentEvent.value?.id == event.id) scheduleDismiss()
        satelliteEvent.value?.takeIf { it.id == event.id }
            ?.let { parkInSatellite(it, systemEventDeadline(type), type) }
    }

    /**
     * Ends the persistent event of [type]'s state family, if one is up. Called before the enabled
     * filter so a switched-off counterpart event still ends it. When the incoming event will take
     * over the very slot it sits in ([incomingTakesOver]) the swap is left to
     * [replaceSystemEventIfNeeded]; otherwise it is taken off the island here.
     */
    private fun endPersistentEvent(type: SystemEventType, incomingTakesOver: Boolean) {
        val ended = persistentEvent ?: return
        if (persistentType?.stateFamily != type.stateFamily) return
        persistentEvent = null
        persistentType = null
        if (savedEventBeforeHide?.id == ended.id) savedEventBeforeHide = null
        val inPill = currentEvent.value?.id == ended.id
        val inBubble = !inPill && satelliteEvent.value?.id == ended.id
        val slotType = if (inPill) currentSystemEventType else satelliteSystemEventType
        if (incomingTakesOver && slotType?.stateFamily == type.stateFamily) return
        if (inPill) dismissIsland() else if (inBubble) clearSatellite()
    }

    /**
     * Mirrors the animated-icon switches and their loop flags, which are stored apart but always
     * read together.
     */
    private fun observeEventAnimatedIcons() {
        scope.launch {
            eventPreferences.animatedIcons.collect {
                eventAnimatedIcons = it
                publishRuntimeConfig()
            }
        }
        scope.launch {
            eventPreferences.animatedIconLoops.collect {
                eventAnimatedIconLoops = it
                publishRuntimeConfig()
            }
        }
    }

    /** Stops the hotspot through Shizuku, off the main thread because it is a blocking binder call. */
    private fun onTurnOffHotspot() {
        scope.launch(Dispatchers.IO) {
            if (!HotspotClients.stopHotspot()) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, strings.get(R.string.hotspot_turn_off_failed), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Mirrors the hotspot count and Turn-off colour options into [hotspotCard] and tells [HotspotClients] whether to poll. */
    private fun observeHotspotCard() = scope.launch {
        combine(
            eventPreferences.hotspotCountEnabled,
            eventPreferences.hotspotCountStyle,
            eventPreferences.hotspotTurnOffColor,
        ) { enabled, style, color ->
            HotspotClients.setEnabled(enabled)
            HotspotCard(style.takeIf { enabled }, color)
        }.collect {
            hotspotCard = it
            publishRuntimeConfig()
        }
    }

    /** Mirrors the per-event colour overrides into [eventColors]. */
    private fun observeEventColors() = scope.launch {
        eventPreferences.colors.collect {
            eventColors = it
            publishRuntimeConfig()
        }
    }

    /** Mirrors whether events take their colour from Material You into [eventDynamicColor]. */
    private fun observeEventDynamicColor() = scope.launch {
        eventPreferences.dynamicColor.collect {
            eventDynamicColor = it
            publishRuntimeConfig()
        }
    }

    /** Mirrors which Material You role events use into [eventDynamicColorRole]. */
    private fun observeEventDynamicColorRole() = scope.launch {
        eventPreferences.dynamicColorRole.collect {
            eventDynamicColorRole = it
            publishRuntimeConfig()
        }
    }

    /** Mirrors the Material You colour opacity into [eventDynamicColorOpacity]. */
    private fun observeEventDynamicColorOpacity() = scope.launch {
        eventPreferences.dynamicColorOpacity.collect {
            eventDynamicColorOpacity = it
            publishRuntimeConfig()
        }
    }

    /** Mirrors which dynamic tiles are enabled into [tileEnabled]. */
    private fun observeTilePreferences() = scope.launch {
        dynamicTilePreferences.enabled.collect {
            tileEnabled = it
            publishRuntimeConfig()
            syncMusicDock()
        }
    }

    /**
     * Mirrors both per-app sets: the apps the island is off for, and the ones limited to the
     * collapsed cutout.
     */
    private fun observeAppPreferences() {
        scope.launch {
            appPreferences.disabledPackages.collect {
                disabledApps = it
                publishRuntimeConfig()
            }
        }
        scope.launch {
            appPreferences.normalOnlyPackages.collect {
                normalOnlyApps = it
                publishRuntimeConfig()
            }
        }
    }

    /** Mirrors the permission-dot switch, its placement and each dot's colour into their states. */
    /**
     * Mirrors the resting pill's info settings into [emptyInfoState], and keeps the window and touch
     * region in step with the unread count and battery / Wi-Fi presence, which all change the pill's width.
     */
    /**
     * Writes how many notifications the same app has on the trailing edge of its notification pill,
     * from two up, and follows the count as they arrive and are dismissed.
     */
    private fun observeAppCounts() = scope.launch {
        combine(currentEvent, CutoutNotificationListenerService.appCounts, ::Pair).collect { (event, counts) ->
            if (event?.notificationKey == null || event.timer != null || event.call != null ||
                event.media != null
            ) {
                return@collect
            }
            val count = counts[event.packageName] ?: 0
            val label = when {
                count > 99 -> "99+"
                count > 1 -> count.toString()
                else -> null
            }
            if (event.trailingText != label) {
                currentEvent.value = event.copy(trailingText = label)
                syncWindowSize()
            }
        }
    }

    private fun observeEmptyPillInfo() {
        scope.launch {
            emptyPillInfoPreferences.settings.collect {
                emptyInfoState.value = it
                publishRuntimeConfig()
                syncWindowSize()
            }
        }
        scope.launch {
            combine(
                CutoutNotificationListenerService.unreadCounts,
                BatteryBus.status.map { it != null },
                WifiBus.status.map { it != null },
                CellBus.status.map { it != null },
            ) { it.toList() }
                .distinctUntilChanged()
                .collect { syncWindowSize() }
        }
    }

    /** The side the user picked for the dots, except that the microphone's button goes right of the camera. */
    private fun dotsSide(): PermissionDotPosition =
        if (pillUsage().showsDeafenButton && cameraRightEdgeDp.value != null) {
            PermissionDotPosition.RIGHT
        } else {
            permissionDotPositionState.value
        }

    /**
     * Whether the lit dots ride in the bubble beside the pill instead of on it. In landscape the
     * Center and Stick to camera modes do it as in portrait.
     */
    private fun dotsGoInBubble(
        splitEnabled: Boolean,
        dotsOn: Boolean,
        usage: PermissionUsage,
        landscape: Boolean,
        mode: HorizontalCutoutMode,
    ): Boolean = splitEnabled && dotsOn && usage.count > 0 &&
        (!landscape || mode == HorizontalCutoutMode.CENTER || mode == HorizontalCutoutMode.STICK_TO_CAMERA)

    private fun dotsInBubbleNow(): Boolean = dotsGoInBubble(
        splitEnabled = behaviourState.value.splitIslandEnabled && !layoutState.value.collapsed.isNotch,
        dotsOn = permissionDotEnabledState.value || PermissionDotPreviewBus.active.value,
        usage = PermissionUsageMonitor.usage.value,
        landscape = orientationState.value == Configuration.ORIENTATION_LANDSCAPE,
        mode = behaviourState.value.horizontalCutoutMode,
    )

    /** The usage the pill itself has to seat: none while the dots are in the bubble. */
    private fun pillUsage(): PermissionUsage =
        if (dotsInBubbleNow()) PermissionUsage() else PermissionUsageMonitor.usage.value

    /** Whether the bubble is up for the dots right now, under the conditions [DynamicIsland] draws it. */
    private fun dotBubbleShown(): Boolean =
        !expanded && dotsInBubbleNow() && currentEvent.value?.call == null && !isTinyTile()

    /**
     * The bubble's left and right edges in pixels from the middle of the window, or null when none is
     * up. It starts a gap past the pill's end, as [DynamicIsland] places it.
     */
    private fun bubbleEdgesPx(): Pair<Int, Int>? {
        val dotBubble = dotBubbleShown()
        // Parked is not the same as drawn: during a call or beside a tiny pill the bubble is hidden,
        // and its spot must let touches through to the app behind.
        val parked = satelliteSplitDp() > 0
        if (expanded || (!parked && !dotBubble)) return null
        val collapsed = layoutState.value.collapsed
        val dims = effectiveDims(layoutState.value, expanded = false)
        val gapPx = (SATELLITE_GAP_DP * density).toInt()
        val dotBonusPx = (permissionDotWidthBonusDp(false) * density).toInt()
        val trailingGrowthPx = (statusDotGrowthDp(false) * density).toInt()
        val textGrowthPx = (textGrowthDp(false) * density).toInt()
        val splitPx = (satelliteSplitDp() * density).toInt()
        val pillWidthPx = displayWidthPx * dims.widthPercent / 100 + dotBonusPx * 2 + trailingGrowthPx * 2 + textGrowthPx * 2 - splitPx +
            notchOverhangPx(dims)
        val split = splitPillNow()
        val pillCenterPx = split?.let { (it.edges.centerDp * density).toInt() }
            ?: ((dims.offsetXDp * density).toInt() + satelliteShiftPx(splitPx))
        val toPill = (split?.let { (it.edges.widthDp * density).toInt() } ?: pillWidthPx) / 2 + gapPx
        val widthDp = if (dotBubble) {
            dotBubbleWidthDp(collapsed.heightDp, PermissionUsageMonitor.usage.value, satelliteSplitDp() > 0)
        } else {
            collapsed.heightDp
        }
        val widthPx = (widthDp * density).toInt()
        return if (behaviourState.value.satellitePosition == SatellitePosition.LEFT) {
            val right = pillCenterPx - toPill
            right - widthPx to right
        } else {
            val left = pillCenterPx + toPill
            left to left + widthPx
        }
    }

    /**
     * The resting pill's cutout: the collapsed one widened to hold the clock, unread count and battery
     * on either side of the camera. Mirrors [DynamicIsland] so the touchable region matches the drawing;
     * with nothing to show it is the collapsed cutout, untouched.
     */
    private fun emptyPillCutout(collapsed: IslandDimensions): IslandDimensions {
        val behaviour = behaviourState.value
        // Music parked beside the pill needs a pill to sit next to, so it is drawn then.
        if (!behaviour.showEmptyCutout && satelliteEvent.value?.media == null) {
            val hidden = collapsed.asHiddenEmptyCutout(behaviour.hiddenEmptyWidthPercent)
            val usage = pillUsage()
            val dotsOn = permissionDotEnabledState.value || PermissionDotPreviewBus.active.value
            if (!dotsOn || !usage.showsDeafenButton) return hidden
            return hidden.widenedRightFor(
                displayWidthDp.value,
                permissionDotEndInsetDp(collapsed.heightDp) +
                    permissionDotVisibleWidthDp(usage, collapsed.heightDp, permissionDotVerticalState.value),
                cameraRightEdgeDp.value,
            )
        }
        val info = emptyInfoState.value
        val sweData = SweData(
            CutoutNotificationListenerService.unreadCounts.value,
            BatteryBus.status.value,
            WifiBus.status.value,
            CellBus.status.value,
        )
        val hasItems = emptyPillHasItems(info, sweData)
        if (!hasItems && !pillUsage().showsDeafenButton) return collapsed
        val dotsEnabled = permissionDotEnabledState.value || PermissionDotPreviewBus.active.value
        val dotRoomDp = if (dotsEnabled) {
            emptyPillDotRoomDp(pillUsage(), collapsed.heightDp, permissionDotVerticalState.value)
        } else {
            0f
        }
        if (!hasItems) {
            val needed = if (dotRoomDp > 0f && dotsSide() != PermissionDotPosition.LEFT) {
                permissionDotEndInsetDp(collapsed.heightDp) + permissionDotVisibleWidthDp(
                    pillUsage(), collapsed.heightDp, permissionDotVerticalState.value,
                )
            } else {
                0f
            }
            return collapsed.widenedRightFor(displayWidthDp.value, needed, cameraRightEdgeDp.value)
        }
        val onLeft = dotsSide() == PermissionDotPosition.LEFT
        val dotsLeftDp = if (onLeft) dotRoomDp else 0f
        val dotsRightDp = if (onLeft) 0f else dotRoomDp
        val (left, right) = emptyPillSideWidthsDp(
            info,
            collapsed.heightDp,
            density,
            sweData,
            dotsLeftDp,
            dotsRightDp,
            emptyInfoSideRoomDp(displayWidthDp.value, cameraRightEdgeDp.value),
        )
        return collapsed.asEmptyInfoCutout(displayWidthDp.value, left, right, cameraRightEdgeDp.value)
    }

    private fun observePermissionDotSettings() {
        scope.launch {
            permissionDotPreferences.enabled.collect {
                permissionDotEnabledState.value = it
                publishRuntimeConfig()
            }
        }
        scope.launch {
            permissionDotPreferences.position.collect {
                permissionDotPositionState.value = it
                publishRuntimeConfig()
            }
        }
        scope.launch {
            permissionDotPreferences.colors.collect {
                permissionDotColorsState.value = it
                publishRuntimeConfig()
            }
        }
        scope.launch {
            permissionDotPreferences.deafenButton.collect {
                DeafenSwitch.enabled = it
                // A call left deafened would have no button to bring it back.
                if (!it) CallAudioBus.releaseDeafen()
                syncWindowSize()
            }
        }
        scope.launch {
            permissionDotPreferences.vertical.collect {
                permissionDotVerticalState.value = it
                publishRuntimeConfig()
            }
        }
        // A dot lighting up or going out changes how wide the pill is drawn, so the window has to
        // follow — the geometry flows above do the same by way of their own observers.
        scope.launch {
            PermissionUsageMonitor.usage
                .map { it.count to it.microphone }
                .distinctUntilChanged()
                .collect { syncWindowSize() }
        }
        // The dots' bubble reaches further once nothing is parked in it, as the pill grows back.
        scope.launch {
            satelliteEvent
                .map { it != null }
                .distinctUntilChanged()
                .collect { if (dotBubbleShown()) syncWindowSize() }
        }
    }

    /**
     * Mirrors the music tile settings, re-applying player-app visibility so that toggle takes
     * effect mid-playback.
     */
    private fun observeMusicSettings() = scope.launch {
        musicTilePreferences.settings.collect {
            musicSettings = it
            publishRuntimeConfig()
            refreshMusicEvent()
            // Toggling "Visible in player app" should take effect immediately, even mid-playback.
            applyPlayerAppVisibility()
        }
    }

    /**
     * Re-resolves the live music event so display settings changed in the settings screen are
     * visible without waiting for the next track or restarting the overlay service.
     */
    private fun refreshMusicEvent() {
        val nowPlaying = NowPlayingBus.state.value ?: return
        val previous = lastMusicEvent ?: return
        val signal = CutoutSignal.Music(
            packageName = nowPlaying.packageName,
            title = nowPlaying.title,
            artist = nowPlaying.artist,
            contentIntent = previous.contentIntent,
        )
        val refreshed = resolveFromConfig(signal).copy(
            initiallyExpanded = previous.initiallyExpanded,
            normalOnly = previous.normalOnly,
        )
        lastMusicEvent = refreshed
        if (currentEvent.value?.media != null) {
            currentEvent.value = refreshed
            syncWindowSize()
        }
    }

    /** Mirrors the phone tile settings into [phoneSettings]. */
    private fun observePhoneSettings() = scope.launch {
        phoneTilePreferences.settings.collect {
            phoneSettings = it
            publishRuntimeConfig()
        }
    }

    /** Mirrors the timer tile settings into [timerSettings]. */
    private fun observeTimerSettings() = scope.launch {
        timerTilePreferences.settings.collect {
            timerSettings = it
            publishRuntimeConfig()
        }
    }

    /**
     * Follow live playback so the music cutout stays up for exactly as long as music plays. While
     * something is playing we hold the (already-shown) music pill open indefinitely; when it pauses
     * or the session ends we hand it back to the normal auto-dismiss timer so it fades out.
     */
    private fun observeNowPlaying() = scope.launch {
        NowPlayingBus.state.collect { now ->
            // A paused session still counts as live: the pill stays up until the player app closes
            // its session (the monitor drops stopped/ended sessions), not when playback pauses.
            musicPlaying = now != null
            pruneSatellite()
            // Once the session ends there's nothing to return to.
            if (now == null) lastMusicEvent = null
            // Playback starting/stopping (or switching apps) can change whether the player is the
            // foreground app, so re-evaluate the "Visible in player app" hide.
            applyPlayerAppVisibility()
            syncMusicDock()
            // Only steer the music pill; leave notifications/system events to their own timers.
            if (previewPinned || currentEvent.value?.media == null) return@collect
            if (musicPlaying) dismissJob?.cancel() else scheduleDismiss()
        }
    }

    /**
     * Track the foreground app so the music cutout can hide while the playing app is open (the
     * "Visible in player app" option). The package name arrives from the accessibility service's
     * window-state-changed events; no window content is read.
     */
    private fun observeForegroundApp() = scope.launch {
        ForegroundAppBus.packageName.collect { pkg ->
            foregroundPackage = pkg
            applyPlayerAppVisibility()
            applyPhoneAppVisibility()
        }
    }

    /** True when the app handling the live call is the one in the foreground. */
    private fun phoneAppInForeground(): Boolean {
        val phonePkg = OnCallBus.state.value?.packageName ?: return false
        if (phonePkg == context.packageName) return false
        return foregroundPackage != null && foregroundPackage == phonePkg
    }

    /**
     * The phone cutout should be held hidden right now: a call is active and the phone app is
     * full screen in the foreground.
     */
    private fun shouldHideForPhoneApp(): Boolean =
        callActive && phoneAppInForeground()

    /**
     * Clear the call cutout while the phone app is in the foreground full screen; when the user
     * leaves that app while a call is still running, bring the call cutout back.
     */
    private fun applyPhoneAppVisibility() {
        if (previewPinned || overlayHidden) return
        if (shouldHideForPhoneApp()) {
            if (phoneAppHidden) return
            phoneAppHidden = true
            if (currentEvent.value?.call != null) {
                dismissJob?.cancel()
                setForcedExpanded(null)
                expanded = false
                currentEvent.value = null
                syncWindowSize()
            }
        } else {
            if (!phoneAppHidden) return
            phoneAppHidden = false
            if (currentEvent.value == null) {
                callPillToReturnTo()?.let { pill ->
                    setForcedExpanded(null)
                    expanded = false
                    currentEvent.value = pill
                    syncWindowSize()
                }
            }
        }
    }

    /** True when the app currently playing music is the one in the foreground. */
    private fun musicPlayerInForeground(): Boolean {
        val player = NowPlayingBus.state.value?.packageName ?: return false
        return foregroundPackage != null && foregroundPackage == player
    }

    /**
     * The music cutout should be held hidden right now: "Visible in player app" is off, music is
     * playing, and the playing app is the one on screen.
     */
    private fun shouldHideForPlayerApp(): Boolean =
        !runtimeConfig.value.music.visibleInPlayerApp && musicPlaying && musicPlayerInForeground()

    /**
     * Enforce "Visible in player app": while the playing app is in the foreground and the option is
     * off, clear the music cutout (only the music pill — notifications and other events are left
     * alone); when the user leaves that app, bring the music pill back if playback is still live and
     * nothing else has taken the cutout. Idempotent via [playerAppHidden].
     */
    private fun applyPlayerAppVisibility() {
        if (previewPinned || overlayHidden) return
        if (shouldHideForPlayerApp()) {
            if (playerAppHidden) return
            playerAppHidden = true
            if (satelliteEvent.value?.media != null) clearSatellite()
            if (currentEvent.value?.media != null) {
                dismissJob?.cancel()
                setForcedExpanded(null)
                expanded = false
                currentEvent.value = null
                syncWindowSize()
            }
        } else {
            if (!playerAppHidden) return
            playerAppHidden = false
            if (musicDocks()) {
                syncMusicDock()
            } else if (currentEvent.value == null) {
                musicPillToReturnTo()?.let { pill ->
                    setForcedExpanded(null)
                    expanded = false
                    currentEvent.value = pill
                    syncWindowSize()
                }
            }
        }
    }

    /** The music cutout should stay pinned up (no auto-dismiss) while music is playing. */
    private fun isPinnedMusic(): Boolean = musicPlaying && currentEvent.value?.media != null

    /**
     * Follow the live call so the phone cutout stays up for exactly as long as the call lasts. The
     * call is "active" while the dialer's notification exists ([OnCallBus] non-null); when it ends we
     * hand the pill back to the normal auto-dismiss timer so it fades out. Mirrors [observeNowPlaying].
     */
    private fun observeOnCall() = scope.launch {
        OnCallBus.state.collect { call ->
            callActive = call != null
            pruneSatellite()
            if (call == null) {
                lastCallEvent = null
                phoneAppHidden = false
            }
            applyPhoneAppVisibility()
            Log.i(TAG, "CALL bus=${if (call == null) "cleared" else "live"} pillIsCall=${currentEvent.value?.call != null}")
            // Only steer the call pill; leave notifications/system events to their own timers.
            if (previewPinned || currentEvent.value?.call == null) return@collect
            // A call that has ended takes its pill with it. Handing it to the auto-dismiss timer
            // instead would leave a dead call on the cutout for the whole normal duration.
            if (callActive) dismissJob?.cancel() else dismissIsland()
        }
    }

    /** The phone cutout should stay pinned up (no auto-dismiss) while a call is in progress. */
    private fun isPinnedCall(): Boolean = callActive && currentEvent.value?.call != null

    /**
     * Follow the live countdown so the timer cutout stays up for exactly as long as the timer runs.
     * The timer is "active" while the clock app's count-down notification exists ([RunningTimerBus]
     * non-null); when it is reset or finishes we hand the pill back to the normal auto-dismiss timer.
     * Mirrors [observeOnCall].
     */
    private fun observeRunningTimer() = scope.launch {
        RunningTimerBus.state.collect { timer ->
            timerActive = timer != null
            pruneSatellite()
            if (timer == null) lastTimerEvent = null
            // Only steer the timer pill; leave notifications/system events to their own timers.
            if (previewPinned || currentEvent.value?.timer == null) return@collect
            // The clock re-posts (updating this bus) whenever the timer's state changes, so refresh the
            // shown pill's buttons and label in place — that's how Pause / Add 1 min flip to Resume /
            // Reset when paused. Done here rather than by re-emitting the signal so the pill's expanded
            // state and dismiss timing are left untouched.
            if (timer != null) {
                currentEvent.value = currentEvent.value?.copy(
                    actions = resolver.timerActions(timer.actions),
                    label = timer.label?.takeIf { it.isNotBlank() }
                        ?: strings.get(DynamicTile.TIMER.labelRes),
                )
                lastTimerEvent = currentEvent.value
            }
            if (timerActive) dismissJob?.cancel() else scheduleDismiss()
        }
    }

    /** The timer cutout should stay pinned up (no auto-dismiss) while a countdown is running. */
    private fun isPinnedTimer(): Boolean = timerActive && currentEvent.value?.timer != null

    /** The lock cutout should stay pinned up (no auto-dismiss) while the device is locked. */
    private fun isPinnedLock(): Boolean = isDeviceLocked && currentEvent.value?.id == lastLockEvent?.id

    /** The persistent system event is the one on the pill, so it gets no dismiss timer. */
    private fun isPinnedPersistent(): Boolean =
        persistentEvent != null && currentEvent.value?.id == persistentEvent?.id

    private fun isPinnedLowHeadphone(): Boolean =
        isPinnedPersistent() && persistentType == SystemEventType.HEADPHONE_BATTERY

    private fun forgetLowHeadphone() {
        lowHeadphoneEvent = null
        lowHeadphoneSwiped = false
    }

    /**
     * Any live tile (music, a call, a running timer, lock status, or a persistent system event) is
     * currently pinned up.
     */
    private fun isPinnedLiveTile(): Boolean =
        isPinnedMusic() || isPinnedCall() || isPinnedTimer() || isPinnedLock() || isPinnedPersistent()

    /**
     * Mirrors the island geometry, re-sizing the window as it changes so a slider drag in settings
     * is visible live.
     */
    private fun observeLayout() = scope.launch {
        layoutPreferences.layout.collect { layout ->
            layoutState.value = layout.rendered()
            publishRuntimeConfig()
            syncMusicDock()
            syncWindowSize()
        }
    }

    /**
     * Only intercept touches while the island is actually on screen — plus while the resting empty
     * cutout is showing, so tapping it still gives the "boop" scale feedback. The touchable region
     * ([pillTouchRect]) keeps that to the pill's own rectangle, so the shade pull beside it is
     * unaffected; the pill's own footprint does stop passing touches through.
     * While a preview is pinned (in settings), touches are disabled so settings controls remain interactive.
     */
    private fun observeVisibility() = scope.launch {
        combine(currentEvent, behaviourState, satelliteEvent, ::Triple).collect { (event, behaviour) ->
            syncWindowSize()
            setTouchable(
                !previewPinned && (event != null || satelliteEvent.value != null ||
                    (behaviour.emptyPillActive)),
            )
        }
    }

    /**
     * Hand a mirrored notification back to the panel as soon as its pill leaves the island, however
     * it leaves: the auto-dismiss timer ran out, an expanded pill shrank away, another event took the
     * island over, the overlay was torn down for the lockscreen. Watching the shown event rather than
     * hooking each of those paths is what keeps the two in step — nothing can make the pill vanish
     * without passing through here.
     *
     * The user-driven endings (a swipe, a tap, an action) reach the listener first and by their own
     * route, having already told it to throw the notification away instead; this then finds nothing
     * left to release.
     */
    private fun observeMirroredKey() = scope.launch {
        currentEvent.collect { event ->
            val key = event?.notificationKey
            val previous = mirroredKey
            if (previous != null && previous != key) CutoutNotificationListenerService.release(previous)
            mirroredKey = key
        }
    }

    /**
     * Resize the window to hug the current island state (collapsed vs expanded) in *both* width and
     * height, so the empty band around the pill stops swallowing touches — most importantly the
     * notification-shade pull, which happens beside the pill. Hugging the width (not spanning the whole
     * screen) is what keeps the shade reachable in landscape: the wide areas either side of the pill are
     * then outside the window entirely and fall through, rather than relying on the touchable-region
     * carve-out — which the framework does not honour for this overlay in landscape.
     *
     * The pill itself is still animated inside Compose — this only changes the window at the two rest
     * states, never per frame, so the expand/collapse animation stays smooth.
     *
     * Width is held at the widest state (never varied on expand/collapse): the window is centred, so
     * resizing its width mid-animation would re-centre it a frame out of step with the pill and make the
     * pill appear to slide sideways. Height is safe to vary because the window is top-anchored (it grows
     * downward), and is grown immediately on expand but shrunk only after the collapse animation finishes,
     * so the window always has room for the pill and never clips it mid-animation.
     */
    private fun syncWindowSize() {
        requestWindowSize(
            windowWidthPx(layoutState.value),
            windowHeightPx(layoutState.value, expanded),
        )
        publishCutoutWidth()
    }

    /**
     * Reports to [CutoutWidthBus] which [CutoutKind] the island is drawing right now, so the
     * "Automatically hide status bar icons" settings can follow the pill.
     *
     * Also reports whether the pill is grown on its trailing edge to seat the permission dots, which
     * the system icons sit behind, and whether it is grown on its leading edge to seat the status
     * dot, which the notification icons sit behind: the pill only widens by a few dp there, so each
     * is published on its own rather than as the whole cutout being wider.
     *
     * Timed like [requestWindowSize] and for the same reason: growing leads so the icons are gone
     * before the pill covers them, while narrowing waits out the collapse animation so they don't
     * reappear under a pill that is still shrinking. A kind ranking above the published one (or any
     * kind after the island was down) lands at once; a lower one or null waits for the delay. The
     * flags use the OR of old and new, so one that just came on lands at once and one that just went
     * off waits.
     */
    private fun publishCutoutWidth() {
        val kind = currentCutoutKind()
        val split = splitPillNow()
        val splitBaseWidthDp = displayWidthExactDp.value * layoutState.value.collapsed.widthPercent / 100f
        val splitOffsetDp = layoutState.value.collapsed.offsetXDp
        // A split pill grows on one side only: past the pair's own right or left edge.
        val grownForDots = permissionDotWidthBonusDp(expanded = false) > 0 ||
            (split != null && split.edges.rightDp > splitOffsetDp + splitBaseWidthDp / 2f)
        val grownForStatusDot = statusDotGrowthDp(expanded = false) > 0 ||
            textGrowthDp(expanded = false) > 0 ||
            (split != null && split.edges.leftDp < splitOffsetDp - splitBaseWidthDp / 2f)
        val published = CutoutWidthBus.kind.value
        val grows = kind != null && (published == null || kind.ordinal > published.ordinal)
        cutoutWidthJob?.cancel()
        CutoutWidthBus.update(
            kind = if (grows) kind else published,
            grownForDots = grownForDots || CutoutWidthBus.grownForDots.value,
            grownForStatusDot = grownForStatusDot || CutoutWidthBus.grownForStatusDot.value,
        )
        if (kind == CutoutWidthBus.kind.value && grownForDots == CutoutWidthBus.grownForDots.value &&
            grownForStatusDot == CutoutWidthBus.grownForStatusDot.value
        ) return
        cutoutWidthJob = scope.launch {
            delay(WINDOW_SHRINK_DELAY_MS)
            CutoutWidthBus.update(kind, grownForDots, grownForStatusDot)
        }
    }

    /**
     * The [CutoutKind] being drawn, or null while the island is down. The satellite bubble counts
     * as [CutoutKind.WIDE] because the pair spans more of the bar than the pill alone.
     */
    private fun currentCutoutKind(): CutoutKind? {
        val shown = currentEvent.value != null || satelliteEvent.value != null ||
            (runtimeConfig.value.behaviour.emptyPillActive)
        return when {
            !shown -> null
            expanded -> CutoutKind.EXPANDED
            isTinyTile() -> CutoutKind.MINI
            currentEvent.value?.call != null || satelliteSplitDp() > 0 -> CutoutKind.WIDE
            else -> CutoutKind.NORMAL
        }
    }

    /**
     * Resizes the window to fit, growing at once but shrinking only after [WINDOW_SHRINK_DELAY_MS].
     * The window has to be big enough before the island animates into it, so the grow leads and the
     * shrink waits for the animation to finish.
     */
    private fun requestWindowSize(targetWidthPx: Int, targetHeightPx: Int) {
        val params = layoutParams ?: return
        windowResizeJob?.cancel()
        val currentWidth = params.width
        val currentHeight = params.height
        // MATCH_PARENT is -1; treat it as "already large enough" so the first sizing shrinks straight to fit.
        val grownWidth = if (currentWidth < 0) targetWidthPx else maxOf(targetWidthPx, currentWidth)
        val grownHeight = maxOf(targetHeightPx, currentHeight)
        resizeWindow(grownWidth, grownHeight)
        val shrinks = (currentWidth >= 0 && targetWidthPx < currentWidth) || targetHeightPx < currentHeight
        if (shrinks) {
            windowResizeJob = scope.launch {
                delay(WINDOW_SHRINK_DELAY_MS)
                resizeWindow(targetWidthPx, targetHeightPx)
            }
        }
    }

    /**
     * Applies a window size, gravity and offset in one pass, skipping the call entirely when
     * nothing changed so an unchanged layout costs no framework work.
     */
    private fun resizeWindow(targetWidthPx: Int, targetHeightPx: Int) {
        val view = composeView ?: return
        val params = layoutParams ?: return
        val targetGravity = computeWindowGravity()
        val targetY = computeWindowOffsetY()
        if (params.width != targetWidthPx || params.height != targetHeightPx ||
            params.gravity != targetGravity || params.y != targetY
        ) {
            params.width = targetWidthPx
            params.height = targetHeightPx
            params.gravity = targetGravity
            params.y = targetY
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    /**
     * Lets touches through or catches them, so the island only steals input while there is
     * something on screen to press.
     */
    private fun setTouchable(touchable: Boolean) {
        val view = composeView ?: return
        val params = layoutParams ?: return
        val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val newFlags = if (touchable) params.flags and flag.inv() else params.flags or flag
        if (newFlags != params.flags) {
            params.flags = newFlags
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    /**
     * Restrict the (fixed) window's touchable area to the pill's rectangle, so touches anywhere
     * else fall through to whatever is behind — the app, and the status bar / notification shade.
     * This is done with [ViewTreeObserver]'s hidden OnComputeInternalInsetsListener: it only marks
     * which pixels are touchable and is re-evaluated on the view's normal traversals, so the pill
     * can animate freely without the window ever being resized. Reflection + a Proxy are needed
     * because the listener type is not public; if any part is unavailable we simply skip it and the
     * window stays fully touchable (the pre-existing behaviour), never crashing.
     */
    private fun installTouchableRegion(view: View) {
        runCatching {
            val listenerClass =
                Class.forName("android.view.ViewTreeObserver\$OnComputeInternalInsetsListener")
            val infoClass = Class.forName("android.view.ViewTreeObserver\$InternalInsetsInfo")
            val setTouchableInsets = infoClass.getMethod("setTouchableInsets", Int::class.javaPrimitiveType)
            val touchableRegionField = infoClass.getField("touchableRegion")
            val touchableInsetsRegion = infoClass.getField("TOUCHABLE_INSETS_REGION").getInt(null)
            val addListener =
                ViewTreeObserver::class.java.getMethod("addOnComputeInternalInsetsListener", listenerClass)

            val proxy = Proxy.newProxyInstance(listenerClass.classLoader, arrayOf(listenerClass)) { self, method, args ->
                when (method.name) {
                    "onComputeInternalInsets" -> {
                        val info = args?.getOrNull(0)
                        if (info != null) {
                            setTouchableInsets.invoke(info, touchableInsetsRegion)
                            val region = touchableRegionField.get(info) as Region
                            region.setEmpty()
                            for (rect in touchRects(view.width, view.height)) {
                                region.op(rect, Region.Op.UNION)
                            }
                        }
                        null
                    }
                    "equals" -> self === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(self)
                    "toString" -> "IslandTouchableRegionListener"
                    else -> null
                }
            }
            addListener.invoke(view.viewTreeObserver, proxy)
            insetsListener = proxy
        }.onFailure { Log.w(TAG, "Touchable region unavailable; overlay stays fully touchable", it) }
    }

    /**
     * Every rectangle that should accept touches: the pill, plus the satellite bubble when one is up.
     * A union rather than one bounding box, so the gap between them keeps falling through to the app
     * underneath instead of swallowing a shade pull.
     */
    private fun touchRects(viewWidth: Int, viewHeight: Int): List<Rect> {
        val pill = pillTouchRect(viewWidth, viewHeight)
        val satellite = satelliteTouchRect(viewWidth, viewHeight)
        val callCapsule = callCapsuleTouchRect(viewWidth, viewHeight)
        return listOfNotNull(pill, satellite, callCapsule)
    }

    /**
     * The detached hang-up capsule's rectangle, or null unless a connected call is drawn split.
     * Mirrors the offsets [DynamicIsland] places it at — the pill's centre, out past half the pill's
     * width plus the gap — so what is tappable is exactly what is drawn.
     */
    private fun callCapsuleTouchRect(viewWidth: Int, viewHeight: Int): Rect? {
        if (!isSplitCall() || !hasHangUpCapsule()) return null
        val dims = effectiveDims(layoutState.value, expanded = false)
        val gapPx = (callSplitGapDp(dims.isNotch) * density).toInt()
        val capsuleWidthPx = (callSplitHangUpWidthDp(dims.heightDp) * density).toInt()
        val pillWidthPx = displayWidthPx * dims.widthPercent / 100 + notchOverhangPx(dims)
        val margin = (TOUCH_MARGIN_DP * density).toInt()
        val pillCenterX = viewWidth / 2 + (dims.offsetXDp * density).toInt()
        val capsuleCenterX = pillCenterX + pillWidthPx / 2 + gapPx + capsuleWidthPx / 2
        val topPx = (dims.offsetYDp * density).toInt()
        val bottomPx = topPx + (dims.heightDp * density).toInt()
        return Rect(
            (capsuleCenterX - capsuleWidthPx / 2 - margin).coerceAtLeast(0),
            (topPx - margin).coerceAtLeast(0),
            (capsuleCenterX + capsuleWidthPx / 2 + margin).coerceAtMost(viewWidth),
            (bottomPx + margin).coerceAtMost(if (viewHeight > 0) viewHeight else bottomPx + margin),
        )
    }

    /**
     * The satellite bubble's rectangle in the window's own coordinates, or null when no bubble is up.
     * Mirrors the offsets [DynamicIsland] places it at - the pill's centre, out past half the pill's
     * width plus the gap - so what is tappable is exactly what is drawn.
     */
    private fun satelliteTouchRect(viewWidth: Int, viewHeight: Int): Rect? {
        if (expanded) return null
        if (isStuckToCamera()) {
            val up = satelliteSplitDp() > 0 || dotBubbleShown()
            return if (up) stuckSatelliteTouchRect(viewWidth, viewHeight) else null
        }
        val (left, right) = bubbleEdgesPx() ?: return null
        val collapsed = layoutState.value.collapsed
        val margin = (TOUCH_MARGIN_DP * density).toInt()
        val topPx = (collapsed.offsetYDp * density).toInt()
        val bottomPx = topPx + (collapsed.heightDp * density).toInt()
        return Rect(
            (viewWidth / 2 + left - margin).coerceAtLeast(0),
            (topPx - margin).coerceAtLeast(0),
            (viewWidth / 2 + right + margin).coerceAtMost(viewWidth),
            (bottomPx + margin).coerceAtMost(if (viewHeight > 0) viewHeight else bottomPx + margin),
        )
    }

    /**
     * The bubble's rectangle when the island is stuck to the camera: the pair runs down the screen's
     * side, so the bubble sits above the pill (the "right" setting) or below it.
     */
    private fun stuckSatelliteTouchRect(viewWidth: Int, viewHeight: Int): Rect {
        val collapsed = layoutState.value.collapsed
        val splitPx = (satelliteSplitDp() * density).toInt()
        val diameterPx = (collapsed.heightDp * density).toInt()
        // With lit dots the bubble stretches along the screen's side.
        val bubbleDp = if (dotBubbleShown()) {
            dotBubbleWidthDp(collapsed.heightDp, PermissionUsageMonitor.usage.value, splitPx > 0)
        } else {
            collapsed.heightDp
        }
        val bubblePx = (bubbleDp * density).toInt()
        val gapPx = (SATELLITE_GAP_DP * density).toInt()
        val reach = currentStickReach()
        val lengthPx = ((displayWidthDp.value * (collapsed.widthPercent / 100f) + reach.extraDp) * density).toInt() - splitPx
        val margin = (STICK_TOUCH_MARGIN_DP * density).toInt()
        val edgePx = (collapsed.offsetYDp * density).toInt()
        val cameraOnRight = (getLandscapeCameraGravity() and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT
        val left = if (cameraOnRight) viewWidth - edgePx - diameterPx else edgePx
        val pillCenterY = viewHeight / 2 - satelliteShiftPx(splitPx) + (reach.shiftDp * density).toInt()
        val step = lengthPx / 2 + gapPx + bubblePx / 2
        val centerY = if (behaviourState.value.satellitePosition == SatellitePosition.RIGHT) {
            pillCenterY - step
        } else {
            pillCenterY + step
        }
        return Rect(
            (left - margin).coerceAtLeast(0),
            (centerY - bubblePx / 2 - margin).coerceAtLeast(0),
            (left + diameterPx + margin).coerceAtMost(viewWidth),
            (centerY + bubblePx / 2 + margin).coerceAtMost(viewHeight),
        )
    }

    /**
     * The pill's rectangle in the (full-width) window's own coordinates: centred, shifted by the
     * state's offset, tall enough to include the expanded action chips, and grown by a small margin
     * so the rounded edges, drop shadow and tap "boop" scale all stay comfortably tappable.
     */
    private fun pillTouchRect(viewWidth: Int, viewHeight: Int): Rect {
        if (isPlayerAtCamera()) {
            val dims = effectiveDims(layoutState.value, expanded = true)
            val widthPx = (playerSideWidthDp(layoutState.value) * density).toInt()
            val heightPx = ((dims.heightDp + dims.bottomEarDp + currentHeightBonusDp(true)) * density).toInt()
            val insetPx = (playerSideInsetDp() * density).toInt()
            val onRight = (getLandscapeCameraGravity() and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT
            val left = if (onRight) viewWidth - insetPx - widthPx else insetPx
            val top = (viewHeight - heightPx) / 2 + playerShiftPx(layoutState.value)
            return Rect(
                left.coerceAtLeast(0),
                top.coerceAtLeast(0),
                (left + widthPx).coerceAtMost(viewWidth),
                (top + heightPx).coerceAtMost(viewHeight),
            )
        }
        val isStickToCamera = isStuckToCamera()
        if (isStickToCamera) {
            // Only the strip the island is drawn on takes touches. The window around it is a little
            // bigger (room for the shadow and the press scale), and that spare room must fall
            // through to the app behind instead of being a dead area beside the island.
            val dims = effectiveDims(layoutState.value, expanded = false)
            val margin = (STICK_TOUCH_MARGIN_DP * density).toInt()
            val widthPx = (dims.heightDp * density).toInt()
            val splitPx = (satelliteSplitDp() * density).toInt()
            val reach = currentStickReach()
            val lengthPx = ((displayWidthDp.value * (dims.widthPercent / 100f) + dims.notchOverhangDp * 2 +
                reach.extraDp) * density).toInt() - splitPx
            val edgePx = (dims.offsetYDp * density).toInt()
            // The strip sits against the edge the camera is on: the left one unless the display is
            // turned the other way, mirroring how [DynamicIsland] aligns it.
            val cameraOnRight = (getLandscapeCameraGravity() and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT
            val left = if (cameraOnRight) viewWidth - edgePx - widthPx else edgePx
            val top = (viewHeight - lengthPx) / 2 - satelliteShiftPx(splitPx) + (reach.shiftDp * density).toInt()
            return Rect(
                (left - margin).coerceAtLeast(0),
                (top - margin).coerceAtLeast(0),
                (left + widthPx + margin).coerceAtMost(viewWidth),
                (top + lengthPx + margin).coerceAtMost(viewHeight),
            )
        }
        val dims = effectiveDims(layoutState.value, expanded)
        val bonusDp = currentHeightBonusDp(expanded)
        val dotBonusPx = (permissionDotWidthBonusDp(expanded) * density).toInt()
        val trailingGrowthPx = (statusDotGrowthDp(expanded) * density).toInt()
        val textGrowthPx = (textGrowthDp(expanded) * density).toInt()
        val splitPx = (satelliteSplitDp() * density).toInt()
        val split = if (expanded) null else splitPillNow()
        val pillWidthPx = split?.let { (it.edges.widthDp * density).toInt() }
            ?: (displayWidthPx * dims.widthPercent / 100 + dotBonusPx * 2 + trailingGrowthPx * 2 +
                textGrowthPx * 2 - splitPx + notchOverhangPx(dims))
        val margin = (TOUCH_MARGIN_DP * density).toInt()
        // The pill grows evenly on both sides for the dots and the status dot, so its centre stays
        // put; a bubble beside it pushes the centre away by half of the width it gave up.
        val centerX = viewWidth / 2 + (split?.let { (it.edges.centerDp * density).toInt() }
            ?: ((dims.offsetXDp * density).toInt() + satelliteShiftPx(splitPx)))
        val topPx = (dims.offsetYDp * density).toInt()
        val bottomPx = ((dims.offsetYDp + dims.heightDp + dims.bottomEarDp + bonusDp) * density).toInt()
        return Rect(
            (centerX - pillWidthPx / 2 - margin).coerceAtLeast(0),
            (topPx - margin).coerceAtLeast(0),
            (centerX + pillWidthPx / 2 + margin).coerceAtMost(viewWidth),
            (bottomPx + margin).coerceAtMost(if (viewHeight > 0) viewHeight else bottomPx + margin),
        )
    }

    /** Tall enough for whichever state extends lowest — used for the initial, safe window size. */
    private fun windowHeightPx(layout: IslandLayout): Int {
        if (isStickWindow()) return currentScreenSizePx().second
        val collapsed = layout.collapsed
        val expanded = layout.expanded
        val lowestDp = maxOf(
            collapsed.offsetYDp + collapsed.heightDp,
            expanded.offsetYDp + expanded.heightDp + expanded.bottomEarDp + PULL_STRETCH_MAX_DP,
        )
        return ((lowestDp + WINDOW_MARGIN_DP) * density).toInt()
    }

    /**
     * Height needed to contain just one state's pill, plus room for action chips and for the swipe
     * down stretch when expanded.
     */
    private fun windowHeightPx(layout: IslandLayout, expanded: Boolean): Int {
        // The screen's height holds both the stuck pill and the player; touches outside them fall through.
        if (isStickWindow()) return currentScreenSizePx().second
        val dims = effectiveDims(layout, expanded)
        val bonus = currentHeightBonusDp(expanded)
        val pullHeadroom = if (expanded) PULL_STRETCH_MAX_DP else 0
        return ((dims.offsetYDp + dims.heightDp + dims.bottomEarDp + bonus + pullHeadroom + WINDOW_MARGIN_DP) * density).toInt()
    }

    /** Wide enough for whichever state is widest — used for the initial, safe window size. */
    private fun windowWidthPx(layout: IslandLayout): Int {
        val collapsedWidth = windowWidthPx(layout, expanded = false)
        // Stuck to the camera both states already share one width.
        if (isStickWindow()) return collapsedWidth
        return maxOf(collapsedWidth, windowWidthPx(layout, expanded = true))
    }

    /**
     * Width needed to contain just one state's pill, centred, with room for its horizontal offset and a
     * margin on each side (for the rounded edges, shadow and tap "boop" scale). Capped at the display
     * width so a very wide pill falls back to a full-width band. Keeping this to the pill (rather than the
     * whole screen) is what lets the notification shade be pulled from beside the pill in landscape.
     */
    private fun windowWidthPx(layout: IslandLayout, expanded: Boolean): Int {
        if (isStickWindow()) {
            val stuck = effectiveDims(layout, expanded = false)
            val totalDp = maxOf(
                (stuck.offsetYDp + stuck.heightDp + TOUCH_MARGIN_DP * 2).toFloat(),
                playerSideInsetDp() + playerSideWidthDp(layout) + WINDOW_MARGIN_DP,
            )
            return (totalDp * density).toInt().coerceAtMost(displayWidthPx)
        }
        val dims = effectiveDims(layout, expanded)
        // The window is centred on the screen, so a pill pushed off-centre (the tiny "Mini player"
        // parked beside the camera) needs twice its offset of extra width or it is clipped.
        val islandWidthDp = displayWidthDp.value * (dims.widthPercent / 100f) +
            permissionDotWidthBonusDp(expanded) * 2 + statusDotGrowthDp(expanded) * 2 +
            textGrowthDp(expanded) * 2 + abs(dims.offsetXDp) * 2 +
            dims.notchOverhangDp * 2 +
            if (!expanded && isSplitCall() && hasHangUpCapsule()) {
                (callSplitGapDp(dims.isNotch) + callSplitHangUpWidthDp(dims.heightDp)) * 2f
            } else {
                0f
            }
        // Never wider than the screen: a window that overhangs it gets re-placed by the system on every
        // resize, which slid the whole island sideways for a moment after a width change.
        // The window is centred, so a split pill that grew to one side needs that reach on both.
        val splitReachDp = if (expanded) 0f else splitPillNow()?.edges?.let { edges ->
            val bubbleDp = satelliteSplitDp()
            val onLeft = behaviourState.value.satellitePosition == SatellitePosition.LEFT
            2f * maxOf(
                -edges.leftDp + if (onLeft) bubbleDp else 0,
                edges.rightDp + if (onLeft) 0 else bubbleDp,
            )
        } ?: 0f
        // The bubble of dots reaches past the pill, on one side only: the centred window needs it twice.
        val dotReachDp = bubbleEdgesPx()?.takeIf { !expanded && dotBubbleShown() }
            ?.let { (left, right) -> 2f * maxOf(-left, right) / density } ?: 0f
        // Capped at the real screen, not [displayWidthPx]: in landscape that is the short side, which
        // cut off a bubble reaching past a wide pill although the screen had room for it.
        return ((maxOf(islandWidthDp, splitReachDp, dotReachDp) + WINDOW_MARGIN_DP * 2) * density).toInt()
            .coerceAtMost(currentScreenSizePx().first)
    }

    /**
     * The ears a notch hangs off each side, in pixels — the amount every touch rectangle has to grow
     * by so what is tappable still matches what [DynamicIsland] draws.
     */
    private fun notchOverhangPx(dims: IslandDimensions): Int =
        (dims.notchOverhangDp * 2 * density).toInt()

    /**
     * How much wider the collapsed pill is drawn to fit the permission dots on its trailing edge, so
     * the window and the touchable region cover the grown pill rather than clipping it. Mirrors the
     * conditions [DynamicIsland] draws the dots under.
     */
    private fun permissionDotWidthBonusDp(expanded: Boolean): Int {
        if (expanded) return 0
        if (splitPillNow() != null) return 0
        if (!permissionDotEnabledState.value && !PermissionDotPreviewBus.active.value) return 0
        val event = currentEvent.value
        if (event?.call != null) return 0
        if (event == null) return 0
        val isStickToCamera = orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
            behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA
        val statusDotShown = event.statusDotColor != null && behaviourState.value.showStatusDot &&
            !isTinyTile(event) && !isStickToCamera
        // Dots seated on the left (see [dotsOnLeftNow]) grow the pill through the camera rule instead.
        if (dotsOnLeftNow(statusDotShown)) return 0
        // With nothing on the trailing edge the dots fit as they are, unless the camera is in the way.
        val statusDotTrailing = statusDotOnTrailingEdge(statusDotShown)
        if (!event.hasCollapsedTrailingContent() && !statusDotTrailing && cameraRightEdgeDp.value == null) return 0
        val collapsed = layoutState.value.collapsed
        val roomDp = permissionDotTrailingInsetDp(
            pillUsage(),
            collapsed.heightDp,
            permissionDotVerticalState.value,
        )
        if (roomDp == 0) return 0
        // Same geometry as [DynamicIsland]: the dots only grow the pill by what its own width lacks.
        val splitDp = satelliteSplitDp()
        val shiftDp = when {
            splitDp == 0 -> 0f
            behaviourState.value.satellitePosition == SatellitePosition.LEFT -> splitDp / 2f
            else -> -splitDp / 2f
        }
        val pillRightDp = collapsed.offsetXDp + shiftDp +
            (displayWidthExactDp.value * collapsed.widthPercent / 100f - splitDp) / 2f
        val spareDp = permissionDotSpareRoomDp(
            pillRightDp,
            cameraRightEdgeDp.value,
            collapsed.heightDp,
            event.collapsedTrailingContentWidthDp(collapsed.heightDp, statusDotTrailing),
        )
        return permissionDotTrailingGrowthDp(roomDp, spareDp)
    }

    /**
     * How much wider the collapsed pill is drawn on its trailing edge to seat the status dot past
     * the camera hole, so the window and the touchable region cover the grown pill. Mirrors the
     * conditions and geometry [DynamicIsland] grows it under.
     */
    private fun statusDotGrowthDp(expanded: Boolean): Int {
        if (expanded) return 0
        if (splitPillNow() != null) return 0
        val event = currentEvent.value ?: return 0
        if (event.statusDotColor == null || !behaviourState.value.showStatusDot) return 0
        if (event.call != null || isTinyTile(event)) return 0
        val isStickToCamera = orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
            behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA
        if (isStickToCamera) return 0
        val collapsed = layoutState.value.collapsed
        val splitDp = satelliteSplitDp()
        val shiftDp = when {
            splitDp == 0 -> 0f
            behaviourState.value.satellitePosition == SatellitePosition.LEFT -> splitDp / 2f
            else -> -splitDp / 2f
        }
        val pillLeftBaseDp = collapsed.offsetXDp + shiftDp -
            (displayWidthExactDp.value * collapsed.widthPercent / 100f - splitDp) / 2f
        val pillLeftDp = pillLeftBaseDp - permissionDotWidthBonusDp(false)
        val leftDotsDp = if (dotsOnLeftNow(statusDotShownOnPill(event))) {
            permissionDotLeadingInsetDp(
                pillUsage(),
                collapsed.heightDp,
                permissionDotVerticalState.value,
            )
        } else {
            0
        }
        val pillRightDp = pillLeftBaseDp +
            (displayWidthExactDp.value * collapsed.widthPercent / 100f - splitDp)
        if (statusDotOnLeft(event)) {
            return statusDotLeadingGrowthDp(pillLeftDp, cameraLeftEdgeDp.value, collapsed.heightDp, leftDotsDp)
        }
        val trailingGrowthDp = permissionDotWidthBonusDp(false)
        val dotsShown = permissionDotEnabledState.value || PermissionDotPreviewBus.active.value
        val insetDp = if (dotsShown && !dotsOnLeftNow(statusDotShownOnPill(event))) {
            permissionDotTrailingInsetDp(
                pillUsage(),
                collapsed.heightDp,
                permissionDotVerticalState.value,
            )
        } else {
            0
        }
        val contentDp = event.collapsedTrailingContentWidthDp(collapsed.heightDp, false)
        return statusDotTrailingGrowthDp(
            pillLeftDp,
            pillRightDp + trailingGrowthDp - insetDp - trailingContentRoomDp(contentDp, collapsed.heightDp),
            cameraRightEdgeDp.value,
            collapsed.heightDp,
            leftDotsDp,
        )
    }

    /** The side the status dot takes for [event], chosen the way [DynamicIsland] chooses it. */
    private fun statusDotOnLeft(event: IslandEvent): Boolean {
        val collapsed = layoutState.value.collapsed
        val splitDp = satelliteSplitDp()
        val shiftDp = when {
            splitDp == 0 -> 0f
            behaviourState.value.satellitePosition == SatellitePosition.LEFT -> splitDp / 2f
            else -> -splitDp / 2f
        }
        val width = displayWidthExactDp.value * collapsed.widthPercent / 100f - splitDp
        return statusDotPrefersLeft(
            configuredLeft = behaviourState.value.statusDotSide == StatusDotSide.LEFT,
            pillLeftDp = collapsed.offsetXDp + shiftDp - width / 2f,
            pillRightDp = collapsed.offsetXDp + shiftDp + width / 2f,
            cameraLeftEdgeDp = cameraLeftEdgeDp.value,
            cameraRightEdgeDp = cameraRightEdgeDp.value,
            heightDp = collapsed.heightDp,
            usage = pillUsage(),
            vertical = permissionDotVerticalState.value,
            contentWidthDp = event.collapsedTrailingContentWidthDp(collapsed.heightDp, false),
        )
    }

    /** Whether a shown status dot sits on the pill's trailing edge (right of the camera) and so needs room there. */
    private fun statusDotOnTrailingEdge(statusDotShown: Boolean): Boolean =
        statusDotShown && currentEvent.value?.let { !statusDotOnLeft(it) } == true

    /**
     * How much wider the collapsed pill is drawn on EACH side, beyond the status dot's own growth, so
     * nothing sits under the camera. Mirrors the conditions and geometry [DynamicIsland] grows it
     * under, so the window and the touchable region cover the grown pill.
     */
    private fun textGrowthDp(expanded: Boolean): Int {
        if (expanded) return 0
        if (splitPillNow() != null) return 0
        val event = currentEvent.value ?: return 0
        if (event.call != null || isTinyTile(event)) return 0
        val isStickToCamera = orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
            behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA
        if (isStickToCamera) return 0
        val collapsed = layoutState.value.collapsed
        val splitDp = satelliteSplitDp()
        val shiftDp = when {
            splitDp == 0 -> 0f
            behaviourState.value.satellitePosition == SatellitePosition.LEFT -> splitDp / 2f
            else -> -splitDp / 2f
        }
        val width = displayWidthExactDp.value * collapsed.widthPercent / 100f - splitDp
        val pillRightDp = collapsed.offsetXDp + shiftDp + width / 2f
        val pillLeftDp = collapsed.offsetXDp + shiftDp - width / 2f
        val usage = pillUsage()
        val vertical = permissionDotVerticalState.value
        val dotsShown = permissionDotEnabledState.value || PermissionDotPreviewBus.active.value
        val dotsOnLeft = dotsOnLeftNow(statusDotShownOnPill(event))
        val leftDotsDp = if (dotsOnLeft) {
            permissionDotLeadingInsetDp(usage, collapsed.heightDp, vertical)
        } else {
            0
        }
        val trailingGrowthDp = permissionDotWidthBonusDp(false)
        val trailingInsetDp = if (dotsShown && !dotsOnLeft) {
            permissionDotTrailingInsetDp(usage, collapsed.heightDp, vertical)
        } else {
            0
        }
        val contentDp = event.collapsedTrailingContentWidthDp(collapsed.heightDp, false)
        val contentGrowthDp = cameraSideGrowthDp(
            pillLeftDp,
            pillRightDp,
            cameraLeftEdgeDp.value,
            cameraRightEdgeDp.value,
            collapsed.heightDp,
            leftDotsDp,
            if (contentDp > 0f) contentDp + trailingInsetDp - trailingGrowthDp else 0f,
        )
        val micGrowthDp = if (dotsShown) {
            micDotGrowthDp(
                usage,
                collapsed.heightDp,
                vertical,
                pillRightDp + trailingGrowthDp,
                cameraLeftEdgeDp.value,
                cameraRightEdgeDp.value,
            )
        } else {
            0
        }
        return (maxOf(contentGrowthDp, micGrowthDp) - statusDotGrowthDp(false)).coerceAtLeast(0)
    }

    /** Whether the collapsed pill shows its status dot for [event], under the same conditions [DynamicIsland] does. */
    private fun statusDotShownOnPill(event: IslandEvent): Boolean {
        if (event.statusDotColor == null || !behaviourState.value.showStatusDot) return false
        if (event.call != null || isTinyTile(event)) return false
        return !(orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
            behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA)
    }

    /**
     * Whether the permission dots are drawn on the pill's left right now: the side the user chose,
     * unless the other side has more room (see [permissionDotsOnLeftSide]). Same inputs and same rule
     * as [DynamicIsland], so the window and the touchable region follow the dots.
     */
    private fun dotsOnLeftNow(statusDotShown: Boolean): Boolean {
        if (!(permissionDotEnabledState.value || PermissionDotPreviewBus.active.value)) return false
        val collapsed = layoutState.value.collapsed
        val splitDp = satelliteSplitDp()
        val shiftDp = when {
            splitDp == 0 -> 0f
            behaviourState.value.satellitePosition == SatellitePosition.LEFT -> splitDp / 2f
            else -> -splitDp / 2f
        }
        val width = displayWidthExactDp.value * collapsed.widthPercent / 100f - splitDp
        val left = collapsed.offsetXDp + shiftDp - width / 2f
        return permissionDotsOnLeftSide(
            configuredLeft = dotsSide() == PermissionDotPosition.LEFT,
            usage = pillUsage(),
            heightDp = collapsed.heightDp,
            vertical = permissionDotVerticalState.value,
            pillLeftBaseDp = left,
            pillRightBaseDp = left + width,
            cameraLeftEdgeDp = cameraLeftEdgeDp.value,
            cameraRightEdgeDp = cameraRightEdgeDp.value,
            trailingContentWidthDp =
                currentEvent.value?.collapsedTrailingContentWidthDp(
                    collapsed.heightDp,
                    statusDotOnTrailingEdge(statusDotShown),
                ) ?: 0f,
        )
    }

    /**
     * How much width the collapsed pill gives up to the bubble beside it — the bubble's diameter (the
     * pill's own height, so it reads as a circle of the same scale) plus the gap. The pair keeps the
     * normal cutout's total width rather than growing past it, so the overlay window never has to
     * change size for a split: nothing to re-centre, and the pill can't slide off the camera.
     *
     * Mirrors what [DynamicIsland] draws, so the touchable region tracks the shrunken pill.
     */
    private fun satelliteSplitDp(): Int {
        if (satelliteEvent.value == null) return 0
        if (expanded) return 0
        if (currentEvent.value?.call != null) return 0
        // The tiny cutout has no width to give away.
        if (isTinyTile()) return 0
        if (isLandscapeSplitSuppressed()) return 0
        return layoutState.value.collapsed.heightDp + SATELLITE_GAP_DP
    }

    /**
     * The split pill's own layout when the camera is in its way, or null when the usual rules apply.
     * Same inputs as [DynamicIsland] gives [splitPill], so the window and touch area match the drawing.
     */
    private fun splitPillNow(): SplitPill? {
        if (satelliteSplitDp() == 0 || isStuckToCamera()) return null
        val event = currentEvent.value
        if (event == null && !restingPillShown()) return null
        return splitPill(
            collapsed = layoutState.value.collapsed,
            displayWidthDp = displayWidthExactDp.value,
            cameraLeftEdgeDp = cameraLeftEdgeDp.value,
            cameraRightEdgeDp = cameraRightEdgeDp.value,
            bubbleOnRight = behaviourState.value.satellitePosition == SatellitePosition.RIGHT,
            event = event,
            statusDotShown = event != null && statusDotShownOnPill(event),
            dotsEnabled = permissionDotEnabledState.value || PermissionDotPreviewBus.active.value,
            usage = pillUsage(),
            vertical = permissionDotVerticalState.value,
            emptyInfo = emptyInfoState.value,
            sweData = SweData(
                CutoutNotificationListenerService.unreadCounts.value,
                BatteryBus.status.value,
                WifiBus.status.value,
                CellBus.status.value,
            ),
            hasEmptyIcon = behaviourState.value.showsWhenEmptyShowIcon &&
                behaviourState.value.showsWhenEmptyIcon != null,
            density = density,
        )
    }

    /** Which way the pill's centre steps to make room: away from the side the bubble takes. */
    private fun satelliteShiftPx(splitPx: Int): Int =
        if (behaviourState.value.satellitePosition == SatellitePosition.LEFT) splitPx / 2 else -splitPx / 2

    /** In landscape only the Center and Stick to camera modes draw the bubble. */
    private fun isLandscapeSplitSuppressed(): Boolean {
        if (orientationState.value != Configuration.ORIENTATION_LANDSCAPE) return false
        val mode = behaviourState.value.horizontalCutoutMode
        return mode != HorizontalCutoutMode.CENTER && mode != HorizontalCutoutMode.STICK_TO_CAMERA
    }

    /**
     * Whether the pill is wide enough to give a bubble's worth of width away and still be a pill.
     * Derived from the real geometry rather than a hard-coded width percentage, so a user on a narrow
     * cutout loses the bubble exactly when the split would start to look degenerate. Two floors: what
     * it gives up (or the remainder stops reaching across the camera hole) and twice its own height
     * (or the "pill" collapses towards a circle of its own).
     */
    private fun satelliteFitsWidth(): Boolean {
        val collapsed = layoutState.value.collapsed
        val splitDp = collapsed.heightDp + SATELLITE_GAP_DP
        val pillDp = displayWidthDp.value * (collapsed.widthPercent / 100f) - splitDp
        return pillDp >= splitDp && pillDp >= collapsed.heightDp * 2
    }

    /**
     * Whether [displaced] may be parked in the bubble as [incoming] takes the pill. Every
     * suppression lives here so the rule set is in one place: a call owns the whole cutout and must
     * never be demoted, and the same notification must never occupy both slots.
     */
    private fun satelliteAllowed(displaced: IslandEvent, incoming: IslandEvent): Boolean {
        if (!runtimeConfig.value.behaviour.splitIslandEnabled) return false
        // A download never takes the bubble: it would sit there as a second, stray download icon.
        if (isDownloadEvent(displaced)) return false
        // A notch is one shape cut out of the screen edge; a second bubble floating beside it reads
        // as a stray dot rather than as part of it, so the setting is locked off in the UI too.
        if (layoutState.value.collapsed.isNotch) return false
        if (isLandscapeSplitSuppressed()) return false
        if (displaced.call != null || incoming.call != null) return false
        if (isTinyTile(displaced) || isTinyTile(incoming)) return false
        if (isTwoRowCall()) return false
        val key = displaced.notificationKey
        if (key != null && key == incoming.notificationKey) return false
        if (displaced.id == incoming.id) return false
        if (!satelliteFitsWidth()) return false
        return true
    }

    /**
     * Whether both events are the same live tile. A tile is a singleton — one media session, one
     * timer, one call — so a signal for one that is already up restates it rather than
     * arriving as a second event to park beside itself. Compared on which tile field is set rather
     * than on ids or notification keys: every resolve mints a fresh id, and the music and timer tiles
     * deliberately carry no notification key, so neither of those catches a repeat.
     */
    private fun isSameTile(a: IslandEvent, b: IslandEvent): Boolean =
        (a.media != null && b.media != null) ||
            (a.timer != null && b.timer != null) ||
            (a.call != null && b.call != null)

    /**
     * Parks [displaced] in the bubble as [incoming] takes the pill, leaves the bubble untouched when
     * the two are the same tile, and clears it when the hand-off isn't allowed for any other reason.
     * A pinned live tile arrives with a null [deadlineMs] and so persists for as long as its bus says
     * it is live; a transient keeps the deadline it already had.
     */
    private fun demoteToSatellite(displaced: IslandEvent?, incoming: IslandEvent, deadlineMs: Long?) {
        // The same live tile restating itself (metadata arriving late, a track change, a timer
        // re-post) just replaces the pill: one tile must never hold both slots at once. The bubble is
        // left as it is rather than cleared — whatever is parked there is an unrelated event, and this
        // hand-off doesn't concern it.
        if (displaced != null && isSameTile(displaced, incoming)) return
        // Docked music keeps the bubble; the pill's old event makes way for the new one.
        if (satelliteEvent.value?.media != null && musicDocks()) return
        // A displaced download is dropped from the bubble path entirely (the bubble is left as it is);
        // a running one comes back on the pill through the persistent-event fallback.
        if (displaced != null && isDownloadEvent(displaced)) return
        // A live tile owns the bubble for as long as it is live, so a pinned notification being
        // displaced does not evict it: the old one is dropped instead.
        if (displaced != null && displaced.pinned && isLiveTileEvent(satelliteEvent.value)) return
        if (displaced == null || !satelliteAllowed(displaced, incoming)) {
            clearSatellite()
            return
        }
        parkInSatellite(displaced, deadlineMs, currentSystemEventType)
        syncWindowSize()
    }

    /**
     * Puts [event] in the bubble with [deadlineMs] as its own expiry, arming the job that empties the
     * bubble when it comes due. A null deadline is a pinned live tile: no timer, it leaves when its
     * bus says so.
     */
    private fun parkInSatellite(
        event: IslandEvent,
        deadlineMs: Long?,
        systemEventType: SystemEventType? = null,
    ) {
        satelliteDismissJob?.cancel()
        satelliteEvent.value = event
        satelliteSystemEventType = systemEventType
        satelliteDeadlineMs = deadlineMs
        if (deadlineMs != null) {
            satelliteDismissJob = scope.launch {
                val remaining = deadlineMs - System.currentTimeMillis()
                if (remaining > 0) delay(remaining)
                if (satelliteEvent.value?.id == event.id) clearSatellite()
            }
        }
    }

    /** Arms the pill's auto-dismiss for an already-known [deadlineMs], or pins it when that is null. */
    private fun armPillDismiss(deadlineMs: Long?) {
        dismissJob?.cancel()
        currentDeadlineMs = deadlineMs
        if (deadlineMs == null) return
        dismissJob = scope.launch {
            val remaining = deadlineMs - System.currentTimeMillis()
            if (remaining > 0) delay(remaining)
            dismissIsland()
        }
    }

    /**
     * Whether playback lives in the bubble: with the split on, music stays there for as long as its
     * session is live, leaving the pill to the resting cutout and to whatever else arrives.
     */
    private fun musicDocks(): Boolean =
        !previewPinned && musicSplitAvailable() && musicPlaying && lastMusicEvent != null &&
            !shouldHideForPlayerApp()

    /** The settings and geometry half of [musicDocks]: whether a bubble can hold music at all. */
    private fun musicSplitAvailable(): Boolean {
        val cfg = runtimeConfig.value
        return cfg.behaviour.cutoutEnabled && cfg.behaviour.splitIslandEnabled &&
            cfg.tileEnabled[DynamicTile.MUSIC] != false && !cfg.layout.collapsed.isNotch &&
            !isLandscapeSplitSuppressed() && satelliteFitsWidth()
    }

    /**
     * Puts music where it belongs after anything that may have moved it: into the bubble while
     * [musicDocks], and back onto a free pill when the bubble stops being available. An expanded
     * player is left open; it returns to the bubble once it collapses.
     */
    private fun syncMusicDock() {
        if (previewPinned || overlayHidden) return
        if (!musicDocks()) {
            if (satelliteEvent.value?.media != null && !musicSplitAvailable()) {
                clearSatellite()
                restoreMusicToPill()
            }
            return
        }
        val music = lastMusicEvent ?: return
        if (currentEvent.value?.media != null) {
            if (expanded) return
            dismissJob?.cancel()
            currentDeadlineMs = null
            setForcedExpanded(null)
            currentEvent.value = null
        }
        if (satelliteEvent.value?.id != music.id) parkInSatellite(music.copy(initiallyExpanded = false), null)
        syncWindowSize()
    }

    private fun restoreMusicToPill() {
        if (currentEvent.value != null || satelliteEvent.value != null) return
        musicPillToReturnTo()?.let { pill ->
            setForcedExpanded(null)
            expanded = false
            currentEvent.value = pill
            syncWindowSize()
        }
    }

    /** The resting cutout is up: by the user's setting, or because music is parked beside it. */
    private fun restingPillShown(): Boolean {
        val cfg = runtimeConfig.value
        return cfg.behaviour.emptyPillActive ||
            (cfg.behaviour.cutoutEnabled && satelliteEvent.value?.media != null)
    }

    /** Empties the bubble and stops whatever was going to empty it. */
    private fun clearSatellite() {
        satelliteDismissJob?.cancel()
        satelliteDismissJob = null
        satelliteDeadlineMs = null
        satelliteSystemEventType = null
        if (satelliteEvent.value != null) {
            satelliteEvent.value = null
            syncWindowSize()
        }
    }

    /**
     * Drops a parked live tile from the bubble once its own bus stops reporting it live - the bubble
     * has no timer of its own in that case, so without this the tile would sit there for good.
     */
    private fun pruneSatellite() {
        val bubble = satelliteEvent.value ?: return
        val stale = when {
            bubble.media != null -> !musicPlaying
            bubble.call != null -> !callActive
            bubble.timer != null -> !timerActive
            else -> false
        }
        if (stale) clearSatellite()
    }

    /**
     * Moves whatever is in the bubble into the pill, always collapsed, and reports whether it did.
     *
     * The pill being replaced may have been expanded — the user swiping an open notification away is
     * the common case — and the promoted event must not inherit that. It is a normal cutout: a
     * notification or a dynamic tile, either way collapsed. Left to the new event's id alone the
     * composable can carry the open state over, so the collapse is asked for explicitly.
     *
     * A transient carries its own remaining time across rather than getting a fresh lease, and one
     * whose time already ran out while it sat in the bubble is dropped instead of being promoted for
     * a frame. A live tile has no deadline and stays pinned.
     */
    private fun promoteSatelliteCollapsed(): Boolean {
        restoreSlotsOnCollapse = false
        val bubble = satelliteEvent.value ?: return false
        if (bubble.media != null && musicDocks()) return false
        val deadline = satelliteDeadlineMs
        val bubbleSystemEventType = satelliteSystemEventType
        val expired = deadline != null && deadline <= System.currentTimeMillis()
        clearSatellite()
        if (expired) return false
        setForcedExpanded(null)
        expanded = false
        currentSystemEventType = bubbleSystemEventType
        currentEvent.value = bubble.copy(initiallyExpanded = false)
        currentDeadlineMs = deadline
        bumpCollapseEpoch()
        if (deadline != null) {
            dismissJob = scope.launch {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining > 0) delay(remaining)
                dismissIsland()
            }
        }
        syncWindowSize()
        return true
    }

    /**
     * Opens the bubble's event on tap, since the tap is a request to read the thing rather than to
     * reorder the island.
     *
     * The two slots are swapped for the duration rather than the tapped event merely being drawn
     * expanded, so every action, reply and dismiss inside the expanded cutout acts on a real
     * [currentEvent] and there is no second notion of "which event is open". The bubble is hidden
     * while expanded, so the swap is never seen, and [restoreSlots] puts both back on collapse —
     * from the user's side neither one ever moved, and neither is lost.
     */
    private fun onSatellitePromote() {
        val bubble = satelliteEvent.value ?: return
        // An app the user set to "Normal only" has no expanded state to open, so a tap opens the app
        // instead, exactly as it would on the pill, and the island is left alone.
        // Stuck to the camera only the player opens, so anything else opens its app too.
        if (bubble.normalOnly || (bubble.media == null && isStuckToCamera(open = false))) {
            bubble.contentIntent?.let { sendPendingIntent(it) }
            return
        }
        val bubbleDeadline = satelliteDeadlineMs
        val bubbleSystemEventType = satelliteSystemEventType
        val pill = currentEvent.value
        val pillDeadline = currentDeadlineMs
        val pillSystemEventType = currentSystemEventType
        satelliteDismissJob?.cancel()
        satelliteEvent.value = null
        satelliteSystemEventType = null
        satelliteDeadlineMs = null
        setForcedExpanded(null)
        currentSystemEventType = null
        expanded = true
        bumpOpenEpoch()
        currentEvent.value = bubble.copy(initiallyExpanded = true)
        armPillDismiss(bubbleDeadline)
        if (pill != null && satelliteAllowed(pill, bubble)) {
            parkInSatellite(pill.copy(initiallyExpanded = false), pillDeadline, pillSystemEventType)
            restoreSlotsOnCollapse = true
        }
        currentSystemEventType = bubbleSystemEventType
        syncWindowSize()
    }

    /**
     * Undoes the swap [onSatellitePromote] made: the event that was expanded goes back to the bubble,
     * the one it displaced back to the pill, each keeping the deadline it still had.
     */
    private fun restoreSlots() {
        val opened = currentEvent.value
        val parked = satelliteEvent.value
        if (opened == null || parked == null) return
        val openedDeadline = currentDeadlineMs
        val parkedDeadline = satelliteDeadlineMs
        val openedSystemEventType = currentSystemEventType
        val parkedSystemEventType = satelliteSystemEventType
        satelliteDismissJob?.cancel()
        satelliteEvent.value = null
        satelliteSystemEventType = null
        satelliteDeadlineMs = null
        setForcedExpanded(null)
        expanded = false
        currentSystemEventType = parkedSystemEventType
        currentEvent.value = parked.copy(initiallyExpanded = false)
        armPillDismiss(parkedDeadline)
        parkInSatellite(opened.copy(initiallyExpanded = false), openedDeadline, openedSystemEventType)
        bumpCollapseEpoch()
        syncWindowSize()
    }

    /**
     * The dimensions the island is actually drawn at right now: the expanded state when expanded, the
     * bigger call cutout when the shown event is a phone call (it has no expanded state), otherwise
     * the normal collapsed pill. Keeps the window height and touchable region in step with what
     * [DynamicIsland] renders.
     */
    private fun effectiveDims(layout: IslandLayout, expanded: Boolean): IslandDimensions {
        val event = currentEvent.value
        return when {
            // The expanded music tile ignores the configured expanded height and sizes itself from
            // its own content, so the window has to follow it rather than the layout.
            expanded && event?.media != null ->
                layout.expanded.copy(heightDp = mediaExpandedBaseHeightDp(layout.expanded.topMarginDp))
            expanded -> layout.expanded
            // "Mini player" / "Mini call" shrink the normal cutout to the tiny pill, so the window
            // and the touchable region have to shrink with it.
            isTinyTile() -> layout.collapsed.asTinyCutout(displayWidthDp.value, cameraRightEdgeDp.value)
            event?.call != null && isStuckToCamera(open = false) -> layout.collapsed
            event?.call != null -> {
                val incoming = OnCallBus.state.value?.ongoing == false
                if (isTwoRowCall()) {
                    // The two-row incoming layout starts from the expanded cutout (grown by the button
                    // row via currentHeightBonusDp).
                    layout.expanded
                } else if (isSplitCall()) {
                    // The split connected call keeps the normal pill's height and corners, sized and
                    // placed around the camera hole; its hang-up button lives in a capsule beside it.
                    layout.collapsed.asSplitCallCutout(
                        displayWidthDp = displayWidthDp.value,
                        contentWidthDp = callSplitContentWidthDp(
                            heightDp = layout.collapsed.heightDp,
                            density = density,
                            longClock = callClockCarriesHours(OnCallBus.state.value?.startTimeMs),
                        ),
                        cameraRightEdgeDp = cameraRightEdgeDp.value,
                    )
                } else {
                    // Match the pill's name-driven width so the trailing call button(s) stay tappable:
                    // one for a connected call's hang-up, two for a one-line incoming's decline + answer.
                    val trailingButtons = when {
                        !(event.call.showActions && event.actions.isNotEmpty()) -> 0
                        incoming -> 2
                        else -> 1
                    }
                    layout.collapsed.asCallCutout(
                        callCutoutWidthPercent(event.label, trailingButtons, incoming, displayWidthDp.value, density),
                    )
                }
            }
            event == null && restingPillShown() &&
                !(orientationState.value == Configuration.ORIENTATION_LANDSCAPE &&
                    behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA) ->
                emptyPillCutout(layout.collapsed)
            else -> layout.collapsed
        }
    }

    /**
     * Whether the shown call is drawn split — a narrow pill plus the detached hang-up capsule.
     * Mirrors [usesSplitCallCutout] so the touchable region matches what the island renders.
     */
    /** Whether the call app gave a hang-up action, i.e. whether the split draws the capsule at all. */
    private fun hasHangUpCapsule(): Boolean = currentEvent.value?.actions?.isNotEmpty() == true

    private fun isSplitCall(): Boolean = !isStuckToCamera(open = false) && usesSplitCallCutout(
        event = currentEvent.value,
        callOngoing = OnCallBus.state.value?.ongoing == true,
        expanded = expanded,
        tiny = isTinyTile(),
    )

    /**
     * The extra height the currently-drawn state claims below its base dimensions: the expanded island's
     * action row when expanded, or the incoming two-row call layout's button row. Mirrors the height
     * bonus [DynamicIsland] applies, so the window and touchable region stay as tall as what it renders.
     */
    private fun currentHeightBonusDp(expanded: Boolean): Int {
        val event = currentEvent.value
        val topMarginExtra = maxOf(0, layoutState.value.expanded.topMarginDp - IslandDimensions.DEFAULT_TOP_MARGIN_DP)
        return when {
            // The expanded connected call stacks its own two button rows under the caller row.
            expanded && event?.call != null ->
                callExpandedExtraDp(event.call.showActions && event.actions.isNotEmpty())
            // The empty pill's expanded "center" (no event) claims room for its shortcut row.
            expanded && event == null &&
                behaviourState.value.showsWhenEmptyClickAction == EmptyClickAction.OPEN_CENTER ->
                CENTER_SHORTCUTS_EXTRA_DP
            expanded -> {
                val maxCutoutDp = (displayHeightDp * 70 / 100)
                if (appearanceState.value.showFullNotificationText) {
                    maxOf(expandedActionsBonusDp(), maxCutoutDp - layoutState.value.expanded.heightDp)
                } else {
                    expandedActionsBonusDp()
                }
            }
            isTwoRowCall() -> callIncomingExtraDp()
            else -> 0
        }
    }

    /**
     * Whether an event draws the tiny cutout right now — the music "Mini player" or a connected
     * call's "Mini call". Defaults to the shown event; mirrors what [DynamicIsland] renders.
     */
    private fun isTinyTile(event: IslandEvent? = currentEvent.value): Boolean =
        event?.usesTinyCutout(callOngoing = OnCallBus.state.value?.ongoing == true) == true &&
            // Stuck to the camera nothing is tiny, as [DynamicIsland] draws it.
            !isStuckToCamera(open = false)

    /** Whether the shown event is an incoming call rendered in the taller two-row layout. */
    private fun isTwoRowCall(): Boolean {
        val event = currentEvent.value ?: return false
        val call = event.call ?: return false
        val incoming = OnCallBus.state.value?.ongoing == false
        return incoming && call.incomingExpandedLayout && call.showActions && event.actions.isNotEmpty()
    }

    /**
     * The extra height the expanded island claims for its bottom rows, mirroring the composable: the
     * control row, plus the music progress bar when that's shown as a third row of its own.
     */
    private fun expandedActionsBonusDp(): Int {
        val event = currentEvent.value
        val hasActions = behaviourState.value.showActionButtons && event?.actions?.isNotEmpty() == true
        val hasMediaControls = event?.media?.showControls == true
        val hasCallActions = event?.call?.showActions == true && event.actions.isNotEmpty()
        val hasTimerActions = event?.timer?.showActions == true && event.actions.isNotEmpty()
        val controlsExtra =
            if (hasActions || hasMediaControls || hasCallActions || hasTimerActions) {
                expandedActionsExtraDp(appearanceState.value.actionButtonHeightDp)
            } else {
                0
            }
        val progressExtra = if (event?.media?.showProgress == true) expandedMediaProgressExtraDp() else 0
        return controlsExtra + progressExtra
    }

    /** While pinned (settings open), keep a persistent preview matching the tab being edited. */
    private fun observePreviewPin() = scope.launch {
        combine(IslandPreviewBus.active, IslandPreviewBus.expandedPreview, ::Pair)
            .collect { (pinned, expandedTab) ->
                previewPinned = pinned
                previewExpanded = expandedTab
                val isNoExpandLandscape = currentOrientation == Configuration.ORIENTATION_LANDSCAPE &&
                    (behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.NORMAL_ONLY ||
                     behaviourState.value.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA)
                val targetExpanded = if (isNoExpandLandscape) false else expandedTab
                if (pinned) {
                    dismissJob?.cancel()
                    setForcedExpanded(targetExpanded)
                    expanded = targetExpanded
                    currentEvent.value = previewEvent
                } else {
                    setForcedExpanded(if (isNoExpandLandscape) false else null)
                    expanded = false
                    currentEvent.value = null
                }
                syncMusicDock()
                setTouchable(
                    !pinned && (currentEvent.value != null || satelliteEvent.value != null ||
                        (runtimeConfig.value.behaviour.emptyPillActive)),
                )
                syncWindowSize()
            }
    }

    /**
     * Replaces an existing same-family system event in its current slot without demoting it.
     */
    private fun replaceSystemEventIfNeeded(
        type: SystemEventType,
        event: IslandEvent,
    ): Boolean {
        val transition = replaceSystemEventInSlots(
            slots = SystemEventSlots(
                primary = currentEvent.value,
                primaryType = currentSystemEventType,
                satellite = satelliteEvent.value,
                satelliteType = satelliteSystemEventType,
            ),
            incomingType = type,
            incoming = event,
        )
        if (!transition.handled) return false

        currentEvent.value = transition.slots.primary
        currentSystemEventType = transition.slots.primaryType
        satelliteDismissJob?.cancel()
        satelliteEvent.value = transition.slots.satellite
        satelliteSystemEventType = transition.slots.satelliteType
        satelliteDeadlineMs = if (transition.slots.satelliteType == type) {
            systemEventDeadline(type)
        } else {
            satelliteDeadlineMs
        }
        if (satelliteEvent.value != null && satelliteDeadlineMs != null) {
            val deadline = satelliteDeadlineMs ?: return true
            satelliteDismissJob = scope.launch {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining > 0) delay(remaining)
                if (satelliteEvent.value?.id == transition.slots.satellite?.id) clearSatellite()
            }
        }
        scheduleDismiss()
        syncWindowSize()
        return true
    }

    /**
     * Calculates the expiry time for a transient system event, or null for a persistent one, which
     * has no timer and leaves when its state ends.
     */
    private fun systemEventDeadline(type: SystemEventType): Long? {
        if (isPersistentType(type)) return null
        return System.currentTimeMillis() +
            (runtimeConfig.value.eventDurations[type] ?: runtimeConfig.value.behaviour.normalDurationSeconds) * 1_000L
    }

    /**
     * The single consumer of [IslandEventBus]: turns each signal into a pill or a live tile,
     * honouring the per-event and per-tile switches the user set.
     */
    private fun observeSignals() = scope.launch {
        IslandEventBus.signals.collect { signal ->
            // The id of the download already up, when this signal is a progress update for it: the update
            // keeps that id so the pill is refreshed in place instead of popping again at every percent.
            val liveDownloadId = persistentEvent?.id.takeIf {
                signal is CutoutSignal.System && signal.type == SystemEventType.DOWNLOAD_STARTED &&
                    persistentType == SystemEventType.DOWNLOAD_STARTED
            }
            // An end signal only ever ends a persistent event; it has nothing of its own to show
            if (signal is CutoutSignal.SystemEnded) {
                if (signal.type == SystemEventType.HEADPHONE_BATTERY) forgetLowHeadphone()
                endPersistentEvent(signal.type, incomingTakesOver = false)
                return@collect
            }
            if (signal is CutoutSignal.System && signal.type == SystemEventType.HEADPHONE_BATTERY) {
                headphonesLow = (signal.batteryLevel ?: 100) <= headphoneLowPercent
                if (!headphonesLow) forgetLowHeadphone() else if (lowHeadphoneSwiped) return@collect
            }
            // Must precede the enabled filter below: a switched-off counterpart still ends the state
            val cfgEarly = runtimeConfig.value
            if (signal is CutoutSignal.System) {
                endPersistentEvent(
                    signal.type,
                    incomingTakesOver = cfgEarly.eventEnabled[signal.type] != false &&
                        cfgEarly.behaviour.cutoutEnabled && !overlayHidden,
                )
            }
            // Preference gates: tile switches, muted apps, silent notifications.
            val cfg = cfgEarly
            if (IslandSignalPolicy.shouldDrop(
                    signal,
                    cfg.eventEnabled,
                    cfg.tileEnabled,
                    cfg.disabledApps,
                    cfg.behaviour,
                )
            ) {
                return@collect
            }

            // "Normal only": this app's pill has no expanded state at all. Suppressing auto-expand
            // here keeps the window from ever being sized for it; the flag carried on the event is
            // what stops a tap toggling it open (and opens the app instead) — see [IslandEvent.normalOnly].
            val normalOnly = IslandSignalPolicy.isNormalOnly(signal, cfg.normalOnlyApps)
            val autoExpand = IslandSignalPolicy.effectiveAutoExpand(
                signal = signal,
                behaviour = cfg.behaviour,
                music = cfg.music,
                normalOnlyApps = cfg.normalOnlyApps,
                orientation = currentOrientation,
                landscapeOrientation = Configuration.ORIENTATION_LANDSCAPE,
            )

            // Used further down to keep the pill closed in the no-expand landscape modes.
            val isNoExpandLandscape = currentOrientation == Configuration.ORIENTATION_LANDSCAPE &&
                (cfg.behaviour.horizontalCutoutMode == HorizontalCutoutMode.NORMAL_ONLY ||
                    cfg.behaviour.horizontalCutoutMode == HorizontalCutoutMode.STICK_TO_CAMERA)

            val resolvedEvent = resolveFromConfig(signal).copy(
                initiallyExpanded = autoExpand,
                normalOnly = normalOnly,
                pinned = when (signal) {
                    is CutoutSignal.Notification -> cfg.behaviour.pinNotificationsMode.pinsNotifications
                    is CutoutSignal.System -> cfg.behaviour.pinNotificationsMode.pinsSystemEvents
                    else -> false
                },
            ).let { if (liveDownloadId != null) it.copy(id = liveDownloadId) else it }

            if (signal is CutoutSignal.System && signal.type == SystemEventType.HEADPHONE_BATTERY &&
                headphonesLow && cfg.eventEnabled[signal.type] != false
            ) {
                lowHeadphoneEvent = resolvedEvent
            }

            if (overlayHidden) {
                if (runtimeConfig.value.behaviour.cutoutEnabled) {
                    savedEventBeforeHide = resolvedEvent
                    when (signal) {
                        is CutoutSignal.Music -> {
                            musicPlaying = true
                            lastMusicEvent = resolvedEvent
                        }
                        is CutoutSignal.Call -> {
                            callActive = true
                            lastCallEvent = resolvedEvent
                        }
                        is CutoutSignal.Timer -> {
                            timerActive = true
                            lastTimerEvent = resolvedEvent
                        }
                        is CutoutSignal.System -> {
                            if (signal.type == SystemEventType.DEVICE_LOCKED) {
                                isDeviceLocked = true
                                lastLockEvent = resolvedEvent
                            } else if (signal.type == SystemEventType.DEVICE_UNLOCKED) {
                                isDeviceLocked = false
                                lastLockEvent = null
                            }
                            if (isPersistentType(signal.type)) {
                                persistentEvent = resolvedEvent
                                persistentType = signal.type
                            }
                        }
                        else -> {}
                    }
                }
                return@collect
            }

            if (!behaviourState.value.cutoutEnabled) return@collect

            // Headphone battery never takes the island from something else: a low one waits for it
            // to be free, any other is skipped.
            if (signal is CutoutSignal.System && signal.type == SystemEventType.HEADPHONE_BATTERY) {
                // Its own tile doesn't count: an update must replace the number on screen.
                val busy = currentSystemEventType != SystemEventType.HEADPHONE_BATTERY &&
                    currentEvent.value?.let { it.id != persistentEvent?.id } == true
                if (busy) {
                    // A running download keeps its place; the warning is remembered for later.
                    if (headphonesLow && persistentType != SystemEventType.DOWNLOAD_STARTED) {
                        persistentEvent = resolvedEvent
                        persistentType = signal.type
                    }
                    return@collect
                }
            }

            val previousPersistentId = persistentEvent?.id
            if (signal is CutoutSignal.System && isPersistentType(signal.type)) {
                persistentEvent = resolvedEvent
                persistentType = signal.type
            }

            // The running download is parked behind another pill (or was swiped away): only what it will
            // show when it comes back is refreshed; it must not pop up again at every percent.
            if (liveDownloadId != null && currentEvent.value?.id != liveDownloadId &&
                satelliteEvent.value?.id != liveDownloadId
            ) {
                return@collect
            }

            if (signal is CutoutSignal.System &&
                replaceSystemEventIfNeeded(signal.type, resolvedEvent)
            ) {
                return@collect
            }

            if (signal is CutoutSignal.Music) {
                musicPlaying = true
                lastMusicEvent = resolvedEvent
                val bubble = satelliteEvent.value?.takeIf { it.media != null }
                if (bubble != null && shouldHideForPlayerApp()) {
                    playerAppHidden = true
                    clearSatellite()
                    return@collect
                }
                // An open player is updated in place below; otherwise music goes to its bubble
                // without touching whatever holds the pill.
                if (musicDocks() && !(currentEvent.value?.media != null && expanded)) {
                    playerAppHidden = false
                    if (bubble != null) {
                        val updated = resolvedEvent.copy(id = bubble.id, initiallyExpanded = false)
                        lastMusicEvent = updated
                        satelliteEvent.value = updated
                    }
                    syncMusicDock()
                    return@collect
                }
            }

            val existing = currentEvent.value
            // A track change while the music tile is already up (e.g. skipping several songs in a row
            // from the expanded player) updates that tile in place: same id, same expanded state, same
            // window. Treating it as a brand-new event would collapse the player after the first skip
            // and restart its entrance animation on every one after it.
            if (signal is CutoutSignal.Music && existing?.media != null && !playerAppHidden) {
                val updated = resolvedEvent.copy(
                    id = existing.id,
                    initiallyExpanded = existing.initiallyExpanded,
                    pinned = existing.pinned,
                )
                musicPlaying = true
                lastMusicEvent = updated
                currentEvent.value = updated
                dismissJob?.cancel()
                syncWindowSize()
                if (shouldHideForPlayerApp()) {
                    playerAppHidden = true
                    setForcedExpanded(null)
                    expanded = false
                    currentEvent.value = null
                    syncWindowSize()
                }
                return@collect
            }
            if (signal is CutoutSignal.Notification && signal.key != null &&
                existing != null && existing.notificationKey == signal.key
            ) {
                currentEvent.value = resolvedEvent.copy(id = existing.id, pinned = existing.pinned || resolvedEvent.pinned)
                syncWindowSize()
                scheduleDismiss()
                return@collect
            }

            // Park whatever the pill is losing in the bubble, carrying its own deadline over, so a
            // pinned live tile stays visible rather than disappearing until livePillToReturnTo
            // brings it back. Cleared straight after: scheduleDismiss re-arms it below for a
            // transient, and the pinned branches leave it null.
            restoreSlotsOnCollapse = false
            demoteToSatellite(existing, resolvedEvent, currentDeadlineMs)
            currentDeadlineMs = null
            // Only the latest persistent event is kept, so an older one parked in the bubble would
            // never be ended by its own signal
            if (previousPersistentId != null && previousPersistentId != persistentEvent?.id &&
                satelliteEvent.value?.id == previousPersistentId
            ) {
                clearSatellite()
            }
            // Remember the system event (if any) so its auto-dismiss honours its per-event duration.
            currentSystemEventType = (signal as? CutoutSignal.System)?.type
            setForcedExpanded(if (isNoExpandLandscape) false else null)
            expanded = autoExpand
            currentEvent.value = resolvedEvent
            syncWindowSize()
            // A music/call/timer signal is only emitted while that tile is live, so pin it up rather than
            // starting the auto-dismiss timer — it stays for as long as playback / the call / the timer lasts.
            when (signal) {
                is CutoutSignal.Music -> {
                    musicPlaying = true
                    lastMusicEvent = resolvedEvent
                    dismissJob?.cancel()
                }

                is CutoutSignal.Call -> {
                    callActive = true
                    lastCallEvent = resolvedEvent
                    dismissJob?.cancel()
                }

                is CutoutSignal.Timer -> {
                    timerActive = true
                    lastTimerEvent = resolvedEvent
                    dismissJob?.cancel()
                }

                is CutoutSignal.System -> {
                    if (signal.type == SystemEventType.DEVICE_LOCKED) {
                        isDeviceLocked = true
                        lastLockEvent = resolvedEvent
                        dismissJob?.cancel()
                    } else if (signal.type == SystemEventType.DEVICE_UNLOCKED) {
                        isDeviceLocked = false
                        lastLockEvent = null
                        scheduleDismiss()
                    } else {
                        scheduleDismiss()
                    }
                }

                else -> scheduleDismiss()
            }
            // Playback is now tracked (musicPlaying / lastMusicEvent), so if "Visible in player app"
            // is off and the playing app is on screen, hide the music cutout we just showed. It
            // returns via musicPillToReturnTo() once the user leaves that app.
            if (signal is CutoutSignal.Music && shouldHideForPlayerApp()) {
                playerAppHidden = true
                dismissJob?.cancel()
                setForcedExpanded(null)
                expanded = false
                currentEvent.value = null
                syncWindowSize()
            }
            if (signal is CutoutSignal.Call && shouldHideForPhoneApp()) {
                phoneAppHidden = true
                setForcedExpanded(null)
                expanded = false
                currentEvent.value = null
                syncWindowSize()
            }
        }
    }

    /** Landscape: the pill was swiped toward the camera, so it sticks to it. */
    private fun onSwipeToCamera() = switchHorizontalMode(HorizontalCutoutMode.STICK_TO_CAMERA)

    /** Landscape: the stuck-to-camera pill was swiped up, so it goes back to the centre. */
    private fun onSwipeToCenter() = switchHorizontalMode(HorizontalCutoutMode.CENTER)

    /**
     * Changes the landscape behaviour from a swipe: applied at once (the pill snaps to its new
     * placement instead of springing there, like on a rotation) and then saved, so Behaviour shows
     * the same choice.
     */
    private fun switchHorizontalMode(mode: HorizontalCutoutMode) {
        if (currentOrientation != Configuration.ORIENTATION_LANDSCAPE || previewPinned) return
        if (behaviourState.value.horizontalCutoutMode == mode) return
        rotationSnapState.value = true
        behaviourState.value = behaviourState.value.copy(
            horizontalCutoutMode = mode,
            hideInLandscape = false,
        )
        publishRuntimeConfig()
        setForcedExpanded(if (mode == HorizontalCutoutMode.STICK_TO_CAMERA) false else null)
        expanded = false
        syncWindowSize()
        syncMusicDock()
        composeView?.post { rotationSnapState.value = false }
        scope.launch { behaviourPreferences.setHorizontalCutoutMode(mode) }
    }

    /** Pause auto-dismiss while expanded; on collapse either hide or return to the normal cutout. */
    private fun onExpandedChanged(isExpanded: Boolean) {
        val targetExpanded = if (isNoExpandLandscape()) false else isExpanded
        // The resting empty pill's "center" has no event to dismiss — just keep the window and
        // touchable region sized to whatever it's showing (collapsed pill vs. expanded grid).
        if (currentEvent.value == null) {
            expanded = targetExpanded
            // Sync the flashlight state when the center opens so a torch shortcut shows lit/unlit.
            if (targetExpanded) CenterShortcutExecutor.syncTorchState(context)
            syncWindowSize()
            return
        }
        val wasExpanded = expanded
        expanded = targetExpanded
        // A player with nothing borrowed to give back returns to its bubble as it collapses.
        if (!targetExpanded && currentEvent.value?.media != null && musicDocks() &&
            !(restoreSlotsOnCollapse && satelliteEvent.value != null)
        ) {
            restoreSlotsOnCollapse = false
            syncMusicDock()
            return
        }
        // An event tapped out of the bubble borrowed the pill for as long as it was open; give it back.
        if (!targetExpanded && restoreSlotsOnCollapse) {
            restoreSlotsOnCollapse = false
            if (runtimeConfig.value.behaviour.expandedDisappearOnShrink) {
                // The user asked for an expanded cutout to vanish on shrink rather than settle back,
                // so hand the island to what it displaced instead of returning it to the bubble.
                dismissJob?.cancel()
                promoteSatelliteCollapsed()
                syncMusicDock()
            } else {
                restoreSlots()
            }
            return
        }
        syncWindowSize()
        when {
            targetExpanded -> dismissJob?.cancel()
            previewPinned -> Unit
            // While music plays or a call is live, keep the collapsed pill up instead of dismissing.
            isPinnedLiveTile() -> dismissJob?.cancel()
            // Shrinking back from expanded and configured to vanish rather than stay.
            wasExpanded && behaviourState.value.expandedDisappearOnShrink && currentEvent.value?.pinned != true -> {
                dismissJob?.cancel()
                currentEvent.value = null
            }

            else -> scheduleDismiss()
        }
    }

    /**
     * Fire the current notification's tap action and dismiss the island, mirroring what tapping
     * the real notification does. A live tile is the exception: tapping it opens its app (the
     * dialer's in-call screen, the player) but leaves the pill up, since the call/playback is still
     * running and there'd otherwise be no way to bring the tile back. It stays until the call ends
     * or the user swipes it away.
     */
    /**
     * A tap on the resting (empty) pill. Its behaviour is the user's "On click" choice: [OPEN_APP]
     * launches the chosen app; [NONE] (and, for now, the reserved [OPEN_CENTER]) do nothing beyond
     * the press animation the pill already plays.
     */
    private fun onEmptyClick() {
        val behaviour = behaviourState.value
        if (behaviour.showsWhenEmptyClickAction == EmptyClickAction.OPEN_NOTIFICATIONS) {
            CenterShortcutExecutor.execute(CenterShortcut.Global(GlobalAction.NOTIFICATIONS), context)
            return
        }
        if (behaviour.showsWhenEmptyClickAction != EmptyClickAction.OPEN_APP) return
        val packageName = behaviour.showsWhenEmptyClickPackage ?: return
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return
        runCatching { context.startActivity(launch) }
    }

    /**
     * Run a shortcut tapped in the expanded center. The composable has already begun collapsing the
     * center as it calls this; for actions that capture or cover the screen (screenshot, power menu)
     * we give that collapse a beat to finish so the overlay isn't in the shot / behind the dialog.
     */
    private fun onCenterShortcut(shortcut: CenterShortcut) {
        val settleFirst = shortcut is CenterShortcut.Global &&
            (shortcut.action == GlobalAction.SCREENSHOT || shortcut.action == GlobalAction.POWER_DIALOG)
        if (settleFirst) {
            scope.launch {
                delay(CENTER_ACTION_SETTLE_MS)
                CenterShortcutExecutor.execute(shortcut, context)
            }
        } else {
            CenterShortcutExecutor.execute(shortcut, context)
        }
    }

    /**
     * Tap on the pill: open what it points at. Reading the event before [dismissIsland] clears it,
     * since settling the notification needs its key.
     */
    private fun onActivate() {
        val event = currentEvent.value
        val intent = event?.contentIntent
        val action = event?.actionIntentAction
        if (isPinnedLiveTile() && !isPinnedPersistent()) {
            dismissJob?.cancel()
            intent?.let(::sendPendingIntent)
            return
        }
        event?.notificationKey?.let { CutoutNotificationListenerService.settle(it) }
        // Only a swipe takes the low headphone warning down; a tap just opens the settings.
        if (!isPinnedLowHeadphone()) dismissIsland()
        if (intent != null) {
            sendPendingIntent(intent)
        } else if (action != null) {
            runCatching {
                val launchIntent = Intent(action).apply {
                    event.actionIntentUri?.let { data = Uri.parse(it) }
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(launchIntent)
            }.onFailure { Log.w(TAG, "Failed to launch settings action", it) }
        }
    }

    /**
     * The expanded call card's "Open" button: hand the live call back to the dialer's own in-call
     * screen, leaving the pill up (the call is still running). Telecom is asked first because it
     * raises the in-call screen itself — the call notification's content intent would be an activity
     * start from our overlay, which Android 14+ can silently drop, and the in-app test call carries
     * no content intent at all. That intent is the fallback, then simply launching the app that owns
     * the call.
     */
    private fun onOpenCall() {
        dismissJob?.cancel()
        val packageName = OnCallBus.state.value?.packageName
        if (packageName != null && packageName != context.packageName) {
            val telecom = context.getSystemService<TelecomManager>()
            if (telecom != null) {
                runCatching { telecom.showInCallScreen(false) }
                    .onSuccess { return }
                    .onFailure { Log.w(TAG, "Failed to show the in-call screen", it) }
            }
        }
        val intent = currentEvent.value?.contentIntent
        if (intent != null) {
            sendPendingIntent(intent)
            return
        }
        val launch = packageName
            ?.let { context.packageManager.getLaunchIntentForPackage(it) }
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: return
        runCatching { context.startActivity(launch) }
            .onFailure { Log.w(TAG, "Failed to open the calling app", it) }
    }

    /**
     * Swipe-to-dismiss: hide the island and, when it mirrors a real notification, clear that
     * notification from the system too (like swiping it away in the shade).
     */
    private fun onDismiss() {
        currentEvent.value?.notificationKey?.let { CutoutNotificationListenerService.dismiss(it) }
        if (isPinnedLowHeadphone()) {
            forgetLowHeadphone()
            lowHeadphoneSwiped = true
        }
        dismissIsland()
    }

    /**
     * Pin or unpin the shown notification. Goes through [scheduleDismiss] either way: it cancels the
     * running timer first, so a pin leaves none and an unpin restarts the normal one.
     */
    private fun onPinToggle() {
        val event = currentEvent.value ?: return
        currentEvent.value = event.copy(pinned = !event.pinned)
        scheduleDismiss()
    }

    /** Fire one of the notification's action buttons, then dismiss the island. */
    private fun onAction(action: IslandAction) {
        // Timer actions act on the clock's own countdown notification. A destructive one (Reset / Stop)
        // ends the timer, so dismiss the pill right away for instant feedback — like a call's hang-up —
        // rather than letting it linger until the removed notification trips the auto-dismiss timer.
        // The others (Pause / Resume / Add 1 min) only change a running timer, so keep the pill up.
        if (currentEvent.value?.timer != null) {
            if (action.destructive) dismissIsland()
            action.intent?.let(::sendPendingIntent)
            return
        }
        currentEvent.value?.notificationKey?.let { CutoutNotificationListenerService.settle(it) }
        dismissIsland()
        action.intent?.let(::sendPendingIntent)
    }

    /**
     * Send a typed reply through the action's intent by packing the text into the [RemoteInput]s
     * the action declared, then dismiss the island (the message is on its way).
     */
    private fun onReply(action: IslandAction, text: String) {
        val reply = action.reply ?: return
        val intent = action.intent ?: return
        currentEvent.value?.notificationKey?.let { CutoutNotificationListenerService.settle(it) }
        dismissIsland()
        val fillIn = Intent()
        val results = Bundle().apply { putCharSequence(reply.resultKey, text) }
        RemoteInput.addResultsToIntent(reply.remoteInputs.toTypedArray(), fillIn, results)
        sendPendingIntent(intent, fillIn)
    }

    /**
     * A reply field opened or closed. The overlay window is normally non-focusable so it never
     * steals input; while typing we clear that flag so the soft keyboard can reach the field, and
     * pause auto-dismiss so the island can't vanish mid-message.
     */
    private fun onReplyActive(active: Boolean) {
        if (active) dismissJob?.cancel()
        setFocusable(active)
    }

    /**
     * When the user clicks or taps outside of the expanded island, minimize it in a shrink animation.
     */
    private fun onOutsideTouch() {
        if (shouldCollapseOnOutsideTouch(expanded, previewPinned)) {
            bumpCollapseEpoch()
        }
    }

    /**
     * Takes or releases window focus. Only held while a reply field is open, since a focusable
     * overlay would otherwise swallow the keyboard from the app underneath.
     */
    private fun setFocusable(focusable: Boolean) {
        val view = composeView ?: return
        val params = layoutParams ?: return
        val flag = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val newFlags = if (focusable) params.flags and flag.inv() else params.flags or flag
        if (newFlags != params.flags) {
            params.flags = newFlags
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    /**
     * Cancel any pending auto-dismiss and hide the island immediately. If the event being hidden was
     * a notification/system event that had briefly taken over from live music, return to the music
     * pill — but only after a short beat, so it eases back in rather than snapping in the instant the
     * interruption clears (which read as laggy). Re-checks playback after the delay in case it ended.
     */
    private fun dismissIsland() {
        dismissJob?.cancel()
        // A persistent pill that leaves the island was dismissed (or ended): it must not come back
        if (isPinnedPersistent()) {
            persistentEvent = null
            persistentType = null
        }
        restoreSlotsOnCollapse = false
        setForcedExpanded(null)
        expanded = false
        // Whatever is parked in the bubble is already visible, so slide it into the pill rather than
        // clearing the island and waiting out the usual return delay, which would read as a stutter.
        if (promoteSatelliteCollapsed()) return
        val returnToLive = livePillToReturnTo() != null
        currentEvent.value = null
        syncWindowSize()
        syncMusicDock()
        if (returnToLive) {
            dismissJob = scope.launch {
                delay(MUSIC_RETURN_DELAY_MS)
                livePillToReturnTo()?.let { pill ->
                    setForcedExpanded(null)
                    expanded = false
                    currentEvent.value = pill
                    syncWindowSize()
                }
            }
        }
    }

    /**
     * The collapsed live-tile pill to fall back to when an interrupting event is hidden, or null to
     * clear the island. A live call takes precedence over music, which takes precedence over lock state.
     * Each returns its pill only when the hidden event wasn't a live pill itself, that tile is still live,
     * and the tile is enabled.
     */
    private fun livePillToReturnTo(): IslandEvent? =
        callPillToReturnTo() ?: musicPillToReturnTo() ?: timerPillToReturnTo() ?: lockPillToReturnTo()
            ?: persistentPillToReturnTo()

    /** True while a live pill occupies either slot (so we never "return" on top of one). */
    private fun showingLiveTile(): Boolean =
        isLiveTileEvent(currentEvent.value) || satelliteEvent.value.let { bubble ->
            // Docked music is always there, so it must not keep a timer or the lock from returning.
            isLiveTileEvent(bubble) && !(bubble?.media != null && musicDocks())
        }

    /** Whether [event] is one of the live tiles, in whichever slot it happens to sit. */
    private fun isLiveTileEvent(event: IslandEvent?): Boolean = event?.let {
        it.media != null || it.call != null || it.timer != null || (isDeviceLocked && it.id == lastLockEvent?.id) ||
            it.id == persistentEvent?.id
    } == true

    /**
     * The app a signal came from, or null for a device-level event (which belongs to no app and is
     * governed by the Events screen instead).
     */


    /**
     * The music pill to fall back to once a transient pill is done, or null when music shouldn't be
     * showing.
     */
    private fun musicPillToReturnTo(): IslandEvent? {
        if (showingLiveTile()) return null
        if (musicDocks()) return null
        if (!musicPlaying) return null
        if (runtimeConfig.value.tileEnabled[DynamicTile.MUSIC] == false) return null
        // Stay hidden while the playing app is in the foreground and "Visible in player app" is off.
        if (shouldHideForPlayerApp()) return null
        return lastMusicEvent?.copy(initiallyExpanded = false)
    }

    /**
     * The call pill to fall back to once a transient pill is done, or null when no call should be
     * showing.
     */
    private fun callPillToReturnTo(): IslandEvent? {
        if (showingLiveTile()) return null
        if (!callActive) return null
        val cfg = runtimeConfig.value
        if (cfg.tileEnabled[DynamicTile.PHONE] == false) return null
        // The dialer stays on the call bus even when muted, so don't bring its pill back.
        if (OnCallBus.state.value?.packageName in cfg.disabledApps) return null
        if (shouldHideForPhoneApp()) return null
        return lastCallEvent?.copy(initiallyExpanded = false)
    }

    /**
     * The timer pill to fall back to once a transient pill is done, or null when no timer should be
     * showing.
     */
    private fun timerPillToReturnTo(): IslandEvent? {
        if (showingLiveTile()) return null
        if (!timerActive) return null
        if (runtimeConfig.value.tileEnabled[DynamicTile.TIMER] == false) return null
        return lastTimerEvent?.copy(initiallyExpanded = false)
    }

    private fun lockPillToReturnTo(): IslandEvent? {
        if (showingLiveTile()) return null
        if (!isDeviceLocked) return null
        val cfg = runtimeConfig.value
        if (cfg.eventEnabled[SystemEventType.DEVICE_LOCKED] == false) return null
        if (!cfg.behaviour.cutoutEnabled) return null
        return lastLockEvent?.copy(initiallyExpanded = false)
    }

    /**
     * The persistent system event's pill to fall back to once an interrupting pill is done, or null
     * when none is up, it is already on screen, or its event has since been switched off.
     */
    private fun persistentPillToReturnTo(): IslandEvent? {
        if (showingLiveTile()) return null
        // Another persistent event may have taken the warning's place; it gets it back afterwards.
        if (persistentEvent == null) {
            lowHeadphoneEvent?.let {
                persistentEvent = it
                persistentType = SystemEventType.HEADPHONE_BATTERY
            }
        }
        val type = persistentType ?: return null
        val cfg = runtimeConfig.value
        if (cfg.eventEnabled[type] == false) return null
        if (!cfg.behaviour.cutoutEnabled) return null
        return persistentEvent?.copy(initiallyExpanded = false)
    }

    /**
     * Fired from an accessibility overlay (not a foreground activity), so on Android 14+ we must
     * explicitly opt the pending intent into starting an activity from the background, or the
     * launch is silently dropped.
     */
    private fun sendPendingIntent(intent: PendingIntent, fillIn: Intent? = null) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                    .toBundle()
                intent.send(context, 0, fillIn, null, null, null, options)
            } else {
                intent.send(context, 0, fillIn)
            }
        }.onFailure { Log.w(TAG, "Failed to send pending intent", it) }
    }

    /**
     * Arms the timer that dismisses the current pill, preferring a per-event duration override over
     * the global one. A live tile is never given a timer: it stays until its state ends.
     */
    private fun scheduleDismiss() {
        dismissJob?.cancel()
        currentDeadlineMs = null
        // Never time out a live cutout while it's active — it stays until playback / the call stops.
        if (isPinnedLiveTile() || currentEvent.value?.pinned == true) return
        // A system event with its own duration override wins; everything else uses the global normal.
        // Clamp so a bad preference value cannot arm a 0 ms or multi-hour timer.
        val cfg = runtimeConfig.value
        val rawSeconds = currentSystemEventType?.let { cfg.eventDurations[it] }
            ?: cfg.behaviour.normalDurationSeconds
        val seconds = rawSeconds.coerceIn(MIN_DISMISS_SECONDS, MAX_DISMISS_SECONDS)
        currentDeadlineMs = System.currentTimeMillis() + seconds * 1_000L
        dismissJob = scope.launch {
            delay(seconds * 1_000L)
            // Return to the pinned preview if settings is still open.
            if (previewPinned) {
                expanded = previewExpanded
                setForcedExpanded(previewExpanded)
                currentEvent.value = previewEvent
                syncWindowSize()
                return@launch
            }
            // Whatever is parked in the bubble is already on screen, so promote that copy rather
            // than letting livePillToReturnTo resolve a second one.
            if (promoteSatelliteCollapsed()) return@launch
            val livePill = livePillToReturnTo()
            when {
                // A live tile outlived an interrupting event — fall back to its pill, collapsed.
                livePill != null -> {
                    expanded = false
                    setForcedExpanded(null)
                    currentEvent.value = livePill
                }
                else -> {
                    expanded = false
                    setForcedExpanded(null)
                    currentEvent.value = null
                }
            }
            syncWindowSize()
            syncMusicDock()
        }
    }

    /**
     * Where the island sits in its window. Centred at the top everywhere except landscape with
     * stick-to-camera on, where it follows the physical camera instead.
     */
    private fun computeWindowGravity(): Int {
        if (currentOrientation != Configuration.ORIENTATION_LANDSCAPE) {
            return Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
        return if (isStuckToCamera() || isPlayerAtCamera()) {
            getLandscapeCameraGravity()
        } else {
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        }
    }

    /** The display's current rotation, read through the window manager rather than the context. */
    private fun currentDisplayRotation(): Int {
        // Read from the WindowManager's display, not context.display: the accessibility service's
        // context is not a visual/display context, so context.display throws on API R+.
        @Suppress("DEPRECATION")
        return windowManager.defaultDisplay?.rotation ?: Surface.ROTATION_0
    }

    /**
     * The current display size in px in the live orientation (width, height). Read from the same
     * display as the rotation and the camera cutout, so the three always agree; the window metrics
     * are only the fallback.
     */
    @Suppress("DEPRECATION")
    private fun currentScreenSizePx(): Pair<Int, Int> {
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            val metrics = DisplayMetrics()
            display.getRealMetrics(metrics)
            if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                return metrics.widthPixels to metrics.heightPixels
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            @Suppress("DEPRECATION")
            val metrics = context.resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }
    }

    /**
     * The camera cutout's right edge relative to the screen's horizontal centre, in dp. Null when
     * the device reports no cutout, which leaves [asTinyCutout] to assume a centred hole.
     */
    private fun measureCameraRightEdgeDp(): Float? {
        val bounds = CutoutMetrics.displayCutoutBoundsPx(context) ?: return null
        val (widthPx, heightPx) = currentScreenSizePx()
        // In landscape the hole sits on a side edge, nowhere near the centred pill. Measured from the
        // centre it would read as hundreds of dp and make the pill grow to "clear" it.
        if (widthPx > heightPx) return null
        return (bounds.right - widthPx / 2f) / density
    }

    /** The camera cutout's left edge relative to the screen's horizontal centre, in dp. Null without a cutout. */
    private fun measureCameraLeftEdgeDp(): Float? {
        val bounds = CutoutMetrics.displayCutoutBoundsPx(context) ?: return null
        val (widthPx, heightPx) = currentScreenSizePx()
        if (widthPx > heightPx) return null
        return (bounds.left - widthPx / 2f) / density
    }

    private fun measureCameraHalfHeightDp(): Float {
        val bounds = CutoutMetrics.displayCutoutBoundsPx(context) ?: return 0f
        val (widthPx, heightPx) = currentScreenSizePx()
        if (widthPx <= heightPx) return 0f
        return (bounds.height() / 2f / density).coerceAtMost(MAX_CAMERA_HALF_DP)
    }

    /** How much the stuck pill grows to clear the camera, see [stickCameraReach]. */
    private fun stickReach(
        dims: IslandDimensions,
        splitDp: Int,
        bubbleAbove: Boolean,
        hasIcon: Boolean,
        topContentDp: Float,
    ): StickReach =
        stickCameraReach(
            lengthDp = displayWidthDp.value * (dims.widthPercent / 100f),
            splitDp = splitDp.toFloat(),
            bubbleAbove = bubbleAbove,
            pillHeightDp = dims.heightDp,
            badgeDp = if (hasIcon) badgeSizeFor(dims.heightDp).value else 0f,
            cameraHalfDp = cameraHalfHeightDp.value,
            topContentDp = topContentDp,
        )

    /** [stickReach] for what is on screen right now. */
    private fun currentStickReach(): StickReach = stickReach(
        dims = effectiveDims(layoutState.value, expanded = false),
        splitDp = satelliteSplitDp(),
        bubbleAbove = behaviourState.value.satellitePosition == SatellitePosition.RIGHT,
        hasIcon = currentEvent.value != null ||
            (behaviourState.value.showsWhenEmptyShowIcon && behaviourState.value.showsWhenEmptyIcon != null),
        topContentDp = currentStickTopContentDp(),
    )

    /** [stickTopContentDp] for what is on screen right now, chosen as [DynamicIsland] chooses it. */
    private fun currentStickTopContentDp(): Float {
        val event = currentEvent.value
        val dotsShown = (permissionDotEnabledState.value || PermissionDotPreviewBus.active.value) &&
            event?.call == null
        val button = event?.media?.let { it.rightButton && !it.miniPlayer } == true
        return stickTopContentDp(
            heightDp = effectiveDims(layoutState.value, expanded = false).heightDp,
            usage = if (dotsShown) pillUsage() else PermissionUsage(),
            buttons = when {
                event?.call != null ->
                    event.stuckCallActions(OnCallBus.state.value?.ongoing == false).size
                button -> 1
                else -> 0
            },
            hasText = !button && event != null && event.showsTextWhenStuck && event.trailingText != null &&
                event.timer == null && event.progressData == null,
        )
    }

    /**
     * Which edge the (rotated) landscape pill hugs. Derived from the camera cutout's real position
     * (left/right half of the landscape screen) so it tracks the actual hole, falling back to the
     * display rotation when the cutout can't be measured.
     */
    private fun getLandscapeCameraGravity(): Int {
        // Measured off the display, never off [composeView]: in this very mode the window is a narrow
        // band already hugging one edge, so its own insets would report the hole relative to wherever
        // the island was last put rather than to the screen.
        val center = CutoutMetrics.displayCutoutBoundsPx(context)
        if (center != null) {
            val (widthPx, _) = currentScreenSizePx()
            return if (center.centerX() < widthPx / 2f) {
                Gravity.LEFT or Gravity.CENTER_VERTICAL
            } else {
                Gravity.RIGHT or Gravity.CENTER_VERTICAL
            }
        }
        return when (currentRotation) {
            Surface.ROTATION_270 -> Gravity.RIGHT or Gravity.CENTER_VERTICAL
            else -> Gravity.LEFT or Gravity.CENTER_VERTICAL
        }
    }

    /**
     * The window's vertical offset from its gravity anchor. For landscape stick-to-camera the window
     * hugs a side edge and is centred vertically, so shift it by the cutout's distance from the
     * screen's vertical centre — that plants the pill's midline directly over the physical camera.
     * Zero in every other case (portrait, or non-stick modes, position via gravity alone).
     *
     * Read from the display rather than from [composeView]'s insets: the window this offset places is
     * only as tall as the pill, so an insets-relative centre is measured against the window's own top
     * and comes out near zero, which then drags the window up by half the screen.
     */
    private fun computeWindowOffsetY(): Int {
        if (currentOrientation != Configuration.ORIENTATION_LANDSCAPE) return 0
        if (!isStuckToCamera() && !isPlayerAtCamera()) return 0
        val bounds = CutoutMetrics.displayCutoutBoundsPx(context) ?: return 0
        val (_, heightPx) = currentScreenSizePx()
        return (bounds.centerY() - heightPx / 2f).roundToInt()
    }

    /**
     * Builds the overlay window's parameters. Uses `TYPE_ACCESSIBILITY_OVERLAY` rather than
     * `SYSTEM_ALERT_WINDOW`, which is what lets the island draw with no draw-over-apps permission
     * at all.
     */
    private fun buildLayoutParams(): WindowManager.LayoutParams {
        @Suppress("DEPRECATION")
        val overlayType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        // A fixed band centred at the top, sized to hug the pill (see syncWindowSize) rather than span the
        // whole screen — so the areas either side stay free for the notification-shade pull, in landscape
        // too. Starts non-touchable (nothing showing) and becomes touchable only while the island is
        // visible (so tap-to-expand works). WATCH_OUTSIDE_TOUCH delivers ACTION_OUTSIDE when the user taps
        // outside the expanded island to trigger the shrink animation.
        return WindowManager.LayoutParams(
            windowWidthPx(IslandLayout.DEFAULT),
            windowHeightPx(IslandLayout.DEFAULT),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = computeWindowGravity()
            y = computeWindowOffsetY()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
    }

    internal companion object {
        private const val REMEASURE_DELAY_MS = 250L
        fun shouldCollapseOnOutsideTouch(isExpanded: Boolean, previewPinned: Boolean): Boolean =
            isExpanded && !previewPinned
        const val TAG = "IslandOverlay"
        const val WINDOW_MARGIN_DP = 24

        /** The player's distance from the screen edge when the display reports no camera hole. */
        const val PLAYER_SIDE_MARGIN_DP = 8f

        /** Half-length of the rotation cross-fade: island fades out, snaps, then fades back in. */
        const val ROTATION_FADE_MS = 150L

        /** Inclusive bounds for [scheduleDismiss] duration, in seconds. */
        const val MIN_DISMISS_SECONDS = 1
        const val MAX_DISMISS_SECONDS = 120

        /**
         * Slack around the pill's touchable rectangle so its rounded edges, shadow and tap "boop"
         * scale stay tappable — kept small so the shade-pull area beside the pill stays free.
         */
        const val TOUCH_MARGIN_DP = 12
        /** The slack around the stuck-to-camera island that still takes touches: just the press scale. */
        const val STICK_TOUCH_MARGIN_DP = 2

        /** Cap on the camera's half height, for phones that report a whole notch band as the cutout. */
        const val MAX_CAMERA_HALF_DP = 32f


        /**
         * Hold the (larger) expanded window size until the pill has finished its ~220ms collapse
         * animation, then shrink — so the collapse never clips and the freed area becomes tappable.
         */
        const val WINDOW_SHRINK_DELAY_MS = 300L

        /**
         * Beat between a dismissed interruption fading out and the music pill easing back in, so
         * the hand-off doesn't feel like an instant, janky swap.
         */
        const val MUSIC_RETURN_DELAY_MS = 350L

        /**
         * Let the center's collapse begin before a screen-capturing / screen-covering shortcut
         * fires, so the overlay isn't caught in the screenshot or left behind the power dialog.
         */
        const val CENTER_ACTION_SETTLE_MS = 260L
    }
}

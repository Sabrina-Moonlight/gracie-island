package com.gracie.island.events

import android.graphics.Bitmap
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import com.gracie.island.core.CutoutSignal
import com.gracie.island.core.IslandEventBus
import com.gracie.island.core.MediaProgress
import com.gracie.island.core.MediaTransport
import com.gracie.island.core.NowPlaying
import com.gracie.island.core.NowPlayingBus
import com.gracie.island.data.AppPreferences
import com.gracie.island.overlay.loadArtImageBitmapOrNull
import com.gracie.island.overlay.toArtImageBitmap
import com.gracie.island.service.CutoutNotificationListenerService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watches the device's active media sessions and drives the music tile. It keeps [NowPlayingBus]
 * in sync with the current session (title, artist, album art, play/pause state and a transport
 * handle) and republishes a [CutoutSignal.Music] whenever playback starts or the track changes, so
 * the island pops up. Access to media sessions is granted by the app's already-required
 * notification-listener binding — no extra permission is needed. Like [SystemEventMonitor], all
 * registration is dynamic and lives and dies with the hosting service.
 */
class MediaPlaybackMonitor(private val context: Context) {

    private val sessionManager = context.getSystemService<MediaSessionManager>()
    private val listenerComponent = ComponentName(context, CutoutNotificationListenerService::class.java)
    private val appPreferences = AppPreferences(context)
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** Controllers we're currently watching, paired with the callback registered on each. */
    private val watched = mutableMapOf<MediaController, MediaController.Callback>()

    /** Packages the user muted on the Apps screen; their sessions are ignored outright. */
    private var disabledApps: Set<String> = emptySet()

    /** The track last surfaced as a "show" signal, so we don't re-pop on every state tick. */
    private var lastShownKey: String? = null

    /** The pending "show" emission, held for [SHOW_DEBOUNCE_MS] so a start settles into one pop. */
    private var showJob: Job? = null

    /** The session the tile is showing, kept while nothing else is actually playing. */
    private var currentController: MediaController? = null

    /** The pending switch away from a session that stopped for a moment. */
    private var switchJob: Job? = null

    /** The last cover published and whose it was, to bridge the gap of a track change. */
    private var lastArtPackage: String? = null
    private var lastArt: ImageBitmap? = null
    private var lastBackgroundArt: ImageBitmap? = null
    private var holdArtUntilMs = 0L
    private var artHoldJob: Job? = null

    /** The last cover read from a URI, so it isn't decoded again on every playback tick. */
    /** Covers already read from a URI, newest last, so a sync never decodes the same one twice. */
    private val artCache = LinkedHashMap<String, ImageBitmap>()

    /** The last session bitmaps already processed, each with its result, oldest first. */
    private val processedArt = ArrayList<Pair<Bitmap, ImageBitmap>>()

    /** Whether the active-sessions listener is registered with Android. */
    private var registered = false

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            rebind(controllers.orEmpty())
        }

    /**
     * Begins watching the active media sessions and the muted-apps list. Does nothing
     * without notification access, since the session manager is unavailable until then.
     */
    fun start() {
        val manager = sessionManager ?: return
        // Muting an app mid-playback should drop its tile straight away, so re-sync on every change.
        scope.launch {
            appPreferences.disabledPackages.collect { disabled ->
                disabledApps = disabled
                sync()
            }
        }
        scope.launch {
            CutoutNotificationListenerService.bound.collect { bound ->
                if (bound) {
                    register(manager)
                } else {
                    unregister(manager)
                }
            }
        }
    }

    /**
     * Unregisters every session callback and clears the published state, so a disabled tile leaves
     * nothing behind on the island.
     */
    fun stop() {
        sessionManager?.let(::unregister)
        scope.coroutineContext.cancelChildren()
        clearPendingShow()
        forgetShownSession()
        NowPlayingBus.update(null)
    }

    private fun register(manager: MediaSessionManager) {
        if (registered) return
        runCatching {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent)
            val controllers = manager.getActiveSessions(listenerComponent)
            registered = true
            rebind(controllers)
        }.onFailure { error ->
            registered = false
            runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
            Log.w(TAG, "Media session access unavailable", error)
        }
    }

    private fun unregister(manager: MediaSessionManager) {
        if (!registered) return
        runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
            .onFailure { Log.w(TAG, "Failed to unregister media session listener", it) }
        registered = false
        watched.forEach { (controller, callback) -> controller.unregisterCallback(callback) }
        watched.clear()
        forgetShownSession()
        NowPlayingBus.update(null)
    }

    /** Drops what was remembered about the shown session, so nothing carries over a restart. */
    private fun forgetShownSession() {
        switchJob?.cancel()
        switchJob = null
        artHoldJob?.cancel()
        holdArtUntilMs = 0L
        currentController = null
        lastArtPackage = null
        lastArt = null
        lastBackgroundArt = null
        artCache.clear()
        processedArt.clear()
    }

    /** Forgets the surfaced track and drops any pop still waiting to fire. */
    private fun clearPendingShow() {
        showJob?.cancel()
        showJob = null
        lastShownKey = null
    }

    /** Attach callbacks to newly active sessions and detach ones that have gone away. */
    private fun rebind(controllers: List<MediaController>) {
        // The system hands out new controller objects on every change, so the same session is
        // recognised by its token. Comparing objects dropped every session for a moment, which closed
        // the music tile and opened it again.
        val tokens = controllers.map { it.sessionToken }.toSet()
        watched.keys.filter { it.sessionToken !in tokens }.toList().forEach(::release)
        val known = watched.keys.associateBy { it.sessionToken }
        val ordered = LinkedHashMap<MediaController, MediaController.Callback>()

        controllers.forEach { incoming ->
            val kept = known[incoming.sessionToken]
            if (kept != null) {
                watched[kept]?.let { ordered[kept] = it }
                return@forEach
            }
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = sync()
                override fun onMetadataChanged(metadata: MediaMetadata?) = sync()
                override fun onSessionDestroyed() = detach(incoming)
            }
            ordered[incoming] = callback
            incoming.registerCallback(callback)
        }
        // Keep the system's priority order.
        watched.clear()
        watched.putAll(ordered)
        sync()
    }

    private fun release(controller: MediaController) {
        watched.remove(controller)?.let { controller.unregisterCallback(it) }
    }

    private fun detach(controller: MediaController) {
        release(controller)
        sync()
    }

    private fun isAssistantPackage(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        return pkg == "com.google.android.googlequicksearchbox" ||
            pkg == "com.google.android.apps.googleassistant" ||
            pkg == "com.google.android.apps.bard" ||
            pkg == "com.samsung.android.bixby.agent" ||
            pkg == "com.samsung.android.bixby.service" ||
            pkg == "com.amazon.dee.app" ||
            pkg == "com.openai.chatgpt" ||
            pkg == "com.microsoft.copilot" ||
            pkg.contains("assistant") ||
            pkg.contains("bixby") ||
            pkg.contains("gemini")
    }

    /**
     * Recompute the surfaced session: prefer one that's actually playing, else any active one.
     * Publishes its live state to [NowPlayingBus] and pops the island when a new track starts.
     */
    private fun sync() {
        val validControllers = watched.keys.filter { controller ->
            controller.packageName !in disabledApps &&
                !isAssistantPackage(controller.packageName) &&
                !controller.isEnded
        }

        // Stay on the session already shown unless another one is really playing.
        val current = currentController?.takeIf { it in validControllers }
        val primary = current?.takeIf { it.isPlaying }
            ?: validControllers.firstOrNull { it.isPlaying }
            ?: current
            ?: validControllers.firstOrNull()

        // Some players report "stopped", or replace their session, for an instant between tracks.
        // Dropping the tile, or flashing another paused session's cover, would look like the island
        // closing and reopening, so give the shown one a moment to come back.
        val shown = currentController
        if (shown != null && current == null && primary?.isPlaying != true &&
            (primary == null || shown in watched) && shown.packageName !in disabledApps
        ) {
            if (switchJob == null) {
                switchJob = scope.launch {
                    delay(SWITCH_GRACE_MS)
                    switchJob = null
                    currentController = null
                    sync()
                }
            }
            return
        }
        switchJob?.cancel()
        switchJob = null
        currentController = primary

        if (primary == null) {
            NowPlayingBus.update(null)
            clearPendingShow()
            return
        }

        val playing = primary.isPlaying
        val metadata = primary.metadata

        val rawTitle = metadata?.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString()
            ?: metadata?.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)?.toString()
        val rawArtist = metadata?.getText(MediaMetadata.METADATA_KEY_ARTIST)?.toString()
            ?: metadata?.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)?.toString()
            ?: metadata?.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)?.toString()
            ?: metadata?.getText(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)?.toString()
            ?: metadata?.getText(MediaMetadata.METADATA_KEY_ALBUM)?.toString()
            ?: metadata?.getText(MediaMetadata.METADATA_KEY_AUTHOR)?.toString()

        var title = rawTitle
        var artist = rawArtist

        var trackArt = metadata?.trackArt("$title|$artist")
        var albumBackgroundArt = sharpest(metadata?.albumBackgroundArt("$title|$artist"), trackArt)

        // A new track often arrives with no cover, or a thumbnail, a moment before the real one.
        val previousArt = lastArt
        if (lastArtPackage == primary.packageName && previousArt != null && !previousArt.isThumbnail &&
            (trackArt == null || trackArt.isThumbnail)
        ) {
            val now = SystemClock.elapsedRealtime()
            if (holdArtUntilMs == 0L) {
                holdArtUntilMs = now + ART_HOLD_MS
                artHoldJob = scope.launch {
                    delay(ART_HOLD_MS)
                    sync()
                }
            }
            if (now < holdArtUntilMs) {
                trackArt = previousArt
                albumBackgroundArt = lastBackgroundArt
            }
        } else {
            holdArtUntilMs = 0L
            artHoldJob?.cancel()
        }
        if (trackArt !== previousArt) holdArtUntilMs = 0L
        lastArtPackage = primary.packageName
        lastArt = trackArt
        lastBackgroundArt = albumBackgroundArt

        NowPlayingBus.update(
            NowPlaying(
                packageName = primary.packageName,
                title = title,
                artist = artist,
                albumArt = trackArt,
                albumBackgroundArt = albumBackgroundArt,
                isPlaying = playing,
                transport = ControllerTransport(primary),
                progress = primary.progress(metadata, playing),
            ),
        )

        // Pop the island when a fresh track begins playing; reset when paused so a resume re-pops.
        if (!playing) {
            clearPendingShow()
            return
        }
        val key = "${primary.packageName}|$title|$artist"
        if (key == lastShownKey) return
        lastShownKey = key
        // Held briefly rather than emitted here: players routinely report STATE_PLAYING a tick or two
        // before publishing the track, so the same start arrives first as "no metadata" and then as
        // the real title — two different keys, which read as two tracks starting and would leave the
        // island showing the same tile twice. Waiting for the metadata to settle collapses that into
        // one pop carrying the final track, while a genuine track change is still its own pop.
        val signal = CutoutSignal.Music(
            packageName = primary.packageName,
            title = title,
            artist = artist,
            contentIntent = primary.sessionActivity,
        )
        showJob?.cancel()
        showJob = scope.launch {
            delay(SHOW_DEBOUNCE_MS)
            IslandEventBus.emit(signal)
        }
    }

    /** A session whose player stopped or errored out: the app was closed, so nothing is left to show. */
    private val MediaController.isEnded: Boolean
        get() = when (playbackState?.state) {
            PlaybackState.STATE_STOPPED,
            PlaybackState.STATE_NONE,
            PlaybackState.STATE_ERROR,
            -> true
            else -> false
        }

    /**
     * Playing, or in the brief hop between tracks. Players report SKIPPING_TO_NEXT/PREVIOUS while a
     * skip is in flight; counting those as playing keeps the pill from reading it as a pause and
     * scheduling a dismiss halfway through a run of skips.
     */
    private val MediaController.isPlaying: Boolean
        get() = when (playbackState?.state) {
            PlaybackState.STATE_PLAYING,
            PlaybackState.STATE_SKIPPING_TO_NEXT,
            PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
            PlaybackState.STATE_BUFFERING,
            -> true
            else -> false
        }

    /**
     * The session's position anchor. [PlaybackState.getPosition] is a sample taken at
     * [PlaybackState.getLastPositionUpdateTime], not a live figure — it is passed through as-is and
     * the tile extrapolates. Players that publish no duration, or a negative one for a live stream,
     * yield a null length and an indeterminate bar. A state carrying [PlaybackState.PLAYBACK_POSITION_UNKNOWN]
     * gives no anchor at all.
     */
    private fun MediaController.progress(metadata: MediaMetadata?, playing: Boolean): MediaProgress? {
        val state = playbackState ?: return null
        if (state.position == PlaybackState.PLAYBACK_POSITION_UNKNOWN) return null

        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.takeIf { it > 0L }
        // A paused session keeps its position but must not creep; a player reporting a nonsense
        // speed while playing is treated as ordinary 1x rather than freezing the bar.
        val speed = if (playing) state.playbackSpeed.takeIf { it > 0f } ?: 1f else 0f
        return MediaProgress(
            positionMs = state.position.coerceAtLeast(0L),
            durationMs = duration,
            speed = speed,
            anchorUptimeMs = state.lastPositionUpdateTime.takeIf { it > 0L } ?: SystemClock.elapsedRealtime(),
            seekable = state.actions and PlaybackState.ACTION_SEEK_TO != 0L,
        )
    }

    /**
     * The sharpest cover the session itself carries: a published bitmap or a URI we can read
     * locally. Android shrinks session bitmaps, so a local URI often holds a much larger copy. A
     * player pointing at a remote CDN (Spotify) with no bitmap yields null here and the tile falls
     * back to the cover lifted off its media notification — see
     * [com.gracie.island.core.MediaArtBus].
     */
    private fun MediaMetadata.trackArt(trackKey: String): ImageBitmap? = sharpest(
        trackArtUri()?.loadCached(trackKey) ?: albumArtUri()?.loadCached(trackKey),
        (getBitmap(MediaMetadata.METADATA_KEY_ART) ?: getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))
            ?.toCachedArt(),
    )
        // The display icon is often a small thumbnail, so it is the last resort.
        ?: getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)?.toCachedArt()

    /**
     * The cover with more real detail once cropped to a square, judged by its short side (a wide
     * video frame has many pixels that get cut off); [first] wins a tie.
     */
    private fun sharpest(first: ImageBitmap?, second: ImageBitmap?): ImageBitmap? =
        listOfNotNull(first, second).maxByOrNull { minOf(it.width, it.height) }

    /**
     * A session hands out a fresh copy of the same cover on every playback change. Scaling it and
     * looking for black bars again each time is wasted work on the main thread, so a cover with the
     * same pixels gets the same result back.
     */
    private fun Bitmap.toCachedArt(): ImageBitmap {
        processedArt.firstOrNull { (source, _) -> source.sameAs(this) }?.let { return it.second }
        return toArtImageBitmap().also {
            processedArt.add(this to it)
            if (processedArt.size > ART_CACHE_SIZE) processedArt.removeAt(0)
        }
    }

    private fun Uri.loadCached(trackKey: String): ImageBitmap? {
        // Remote covers can't be read (the app has no network access), so don't try on every sync.
        if (scheme == "http" || scheme == "https") return null
        val key = "$this|$trackKey"
        artCache[key]?.let { return it }
        return loadArtImageBitmapOrNull(context)?.also {
            artCache[key] = it
            while (artCache.size > ART_CACHE_SIZE) artCache.remove(artCache.keys.first())
        }
    }

    private val ImageBitmap.isThumbnail: Boolean
        get() = maxOf(width, height) < THUMBNAIL_PX

    private fun MediaMetadata.albumBackgroundArt(trackKey: String): ImageBitmap? = sharpest(
        albumArtUri()?.loadCached(trackKey),
        getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)?.toCachedArt(),
    )

    private fun MediaMetadata.trackArtUri(): Uri? = listOf(
        MediaMetadata.METADATA_KEY_ART_URI,
        MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
        MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
    ).firstNotNullOfOrNull { key -> getString(key)?.takeIf { it.isNotBlank() } }
        ?.let { runCatching { it.toUri() }.getOrNull() }

    private fun MediaMetadata.albumArtUri(): Uri? = getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
        ?.takeIf { it.isNotBlank() }
        ?.let { runCatching { it.toUri() }.getOrNull() }

    /** Bridges the tile's transport buttons to the active session's controls. */
    private class ControllerTransport(private val controller: MediaController) : MediaTransport {
        override fun previous() {
            runCatching { controller.transportControls.skipToPrevious() }
        }

        override fun playPause() {
            runCatching {
                // The same states the island draws as playing, so its pause button always pauses.
                when (controller.playbackState?.state) {
                    PlaybackState.STATE_PLAYING,
                    PlaybackState.STATE_BUFFERING,
                    PlaybackState.STATE_SKIPPING_TO_NEXT,
                    PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
                    PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM,
                    -> controller.transportControls.pause()
                    else -> controller.transportControls.play()
                }
            }
        }

        override fun next() {
            runCatching { controller.transportControls.skipToNext() }
        }

        override fun seekTo(positionMs: Long) {
            runCatching { controller.transportControls.seekTo(positionMs) }
        }
    }

    private companion object {
        const val TAG = "MediaPlaybackMonitor"

        /**
         * How long a new track is held before it pops the island, letting a session that reports its
         * playback state and its metadata in separate ticks settle into a single signal. Short enough
         * that a real track change still feels immediate.
         */
        const val SHOW_DEBOUNCE_MS = 250L

        /** How long a shown session may look stopped before a paused one takes its place. */
        const val SWITCH_GRACE_MS = 1500L

        /** How long the previous cover stays while the new track's own is still on its way. */
        const val ART_HOLD_MS = 1500L

        /** Covers smaller than this are treated as placeholders during a track change. */
        const val THUMBNAIL_PX = 256

        /** How many covers read from a URI are kept: this track's and the one before it. */
        const val ART_CACHE_SIZE = 4
    }
}

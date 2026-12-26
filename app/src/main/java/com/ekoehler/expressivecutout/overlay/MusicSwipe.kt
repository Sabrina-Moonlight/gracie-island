package com.ekoehler.expressivecutout.overlay

import androidx.compose.ui.unit.dp
import com.ekoehler.expressivecutout.core.NowPlayingBus
import kotlin.math.abs

/** How far a finger has to travel sideways on the music pill or bubble to change the song. */
internal val MUSIC_SKIP_THRESHOLD = 32.dp

/**
 * Pauses or resumes after a swipe of [dragPx] up or down; either way toggles. Returns false, doing
 * nothing, when the finger did not travel [thresholdPx] or there is no player.
 */
internal fun playPauseBySwipe(dragPx: Float, thresholdPx: Float): Boolean {
    if (abs(dragPx) < thresholdPx) return false
    val transport = NowPlayingBus.state.value?.transport ?: return false
    transport.playPause()
    return true
}

/** Whether something is playing right now, so a sideways swipe on its pill or bubble changes song. */
internal fun canSkipBySwipe(): Boolean = NowPlayingBus.state.value?.isPlaying == true

/**
 * Changes song after a sideways swipe of [dragPx]: left goes to the previous one, right to the next.
 * Returns false, doing nothing, when the finger did not travel [thresholdPx].
 */
internal fun skipBySwipe(dragPx: Float, thresholdPx: Float): Boolean {
    val transport = NowPlayingBus.state.value?.transport ?: return false
    when {
        dragPx <= -thresholdPx -> transport.previous()
        dragPx >= thresholdPx -> transport.next()
        else -> return false
    }
    return true
}

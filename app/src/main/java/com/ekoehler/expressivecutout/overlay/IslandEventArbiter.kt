package com.ekoehler.expressivecutout.overlay

import com.ekoehler.expressivecutout.core.SystemEventType

/** Decides what the island goes back to after it was hidden or interrupted. */
internal object IslandEventArbiter {

    data class RestoreInput(
        val previewPinned: Boolean,
        val previewExpanded: Boolean,
        val previewEvent: IslandEvent?,
        val callActive: Boolean,
        val lastCallEvent: IslandEvent?,
        val musicPlaying: Boolean,
        val lastMusicEvent: IslandEvent?,
        val playerAppHidden: Boolean,
        val musicDocks: Boolean,
        val timerActive: Boolean,
        val lastTimerEvent: IslandEvent?,
        val isDeviceLocked: Boolean,
        val lastLockEvent: IslandEvent?,
        val persistentEvent: IslandEvent?,
        val persistentType: SystemEventType?,
        val savedEventBeforeHide: IslandEvent?,
    )

    sealed interface RestoreDecision {
        data class Preview(val event: IslandEvent?, val expanded: Boolean) : RestoreDecision
        data class Call(val event: IslandEvent) : RestoreDecision
        data class Music(val event: IslandEvent) : RestoreDecision
        data class Timer(val event: IslandEvent) : RestoreDecision
        data class LockPinned(val event: IslandEvent) : RestoreDecision
        data class Persistent(val event: IslandEvent, val type: SystemEventType?) : RestoreDecision
        data object ShowDefaultLocked : RestoreDecision
        data class Interrupted(val event: IslandEvent, val expanded: Boolean) : RestoreDecision
        data object None : RestoreDecision
    }

    /** Priority: preview, call, music, timer, lock, persistent event, interrupted event. */
    fun decideRestore(input: RestoreInput): RestoreDecision = with(input) {
        when {
            previewPinned -> RestoreDecision.Preview(previewEvent, previewExpanded)
            callActive && lastCallEvent != null -> RestoreDecision.Call(lastCallEvent)
            musicPlaying && lastMusicEvent != null && !playerAppHidden && !musicDocks ->
                RestoreDecision.Music(lastMusicEvent)
            timerActive && lastTimerEvent != null -> RestoreDecision.Timer(lastTimerEvent)
            isDeviceLocked && lastLockEvent != null -> RestoreDecision.LockPinned(lastLockEvent)
            persistentEvent != null -> RestoreDecision.Persistent(persistentEvent, persistentType)
            isDeviceLocked -> RestoreDecision.ShowDefaultLocked
            savedEventBeforeHide != null -> RestoreDecision.Interrupted(
                savedEventBeforeHide,
                savedEventBeforeHide.initiallyExpanded,
            )
            else -> RestoreDecision.None
        }
    }
}

package com.gracie.island.overlay

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gracie.island.data.AppearanceSettings

/**
 * Gap between the pill and the satellite bubble — deliberately tight, so the two read as one system
 * rather than as two unrelated overlays. Shared with [IslandOverlayController], which reserves the
 * same room in the overlay window and in the touchable region.
 */
internal const val SATELLITE_GAP_DP = 8

/**
 * The satellite bubble: the event the pill displaced, parked beside it so it stays visible instead of
 * disappearing. Deliberately a circle of the collapsed pill's own height rather than a second pill —
 * a circle reads as "secondary" without the eye having to compare widths, and its width is a
 * constant, so the pill beside it never jitters as events come and go.
 *
 * Drawn with the collapsed pill's own [IslandSurface] and [EventBadge], so the two can't drift apart
 * in how they render a theme, a colour override or a tile's album art.
 *
 * With permission dots lit it stretches into a capsule [widthDp] long (upright when [vertical])
 * holding [dots] on its outer side,
 * so they never cover the pill. With nothing parked, [event] is null and it holds the dots alone.
 */
@Composable
internal fun SatelliteBubble(
    event: IslandEvent?,
    diameterDp: Int,
    widthDp: Dp,
    onLeft: Boolean,
    vertical: Boolean,
    dots: @Composable () -> Unit,
    appearance: AppearanceSettings,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val musicSwipes = event?.media?.swipeControls == true
    IslandSurface(
        modifier = modifier
            .size(
                width = if (vertical) diameterDp.dp else widthDp,
                height = if (vertical) widthDp else diameterDp.dp,
            )
            .pointerInput(Unit) { detectTapGestures(onTap = { onClick() }) }
            // The music bubble also changes song with a sideways swipe.
            .pointerInput(musicSwipes) {
                if (!musicSwipes) return@pointerInput
                var dragTotal = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onDragEnd = {
                        if (canSkipBySwipe()) skipBySwipe(dragTotal, MUSIC_SKIP_THRESHOLD.toPx())
                    },
                ) { change, dragAmount ->
                    dragTotal += dragAmount
                    change.consume()
                }
            }
            // And pauses or resumes with a swipe up or down.
            .pointerInput(musicSwipes) {
                if (!musicSwipes) return@pointerInput
                var dragTotal = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragTotal = 0f },
                    onDragEnd = { playPauseBySwipe(dragTotal, SWIPE_VERTICAL_THRESHOLD_DP.dp.toPx()) },
                ) { change, dragAmount ->
                    dragTotal += dragAmount
                    change.consume()
                }
            },
        shape = CircleShape,
        appearance = appearance,
        // The bubble is only ever a collapsed thing, so it never fades towards the expanded look.
        progress = 0f,
        appColor = event?.appColor,
    ) {
        val content: @Composable () -> Unit = {
            if (onLeft) dots()
            if (event != null) {
                Box(
                    modifier = Modifier.size(diameterDp.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // No call branch to ask for: a call owns the whole cutout and is never parked
                    // beside one.
                    EventBadge(
                        event = event,
                        badgeSize = badgeSizeFor(diameterDp),
                        iconSize = badgeIconSizeFor(diameterDp),
                        showCallPhoto = false,
                    )
                }
            }
            if (!onLeft) dots()
        }
        if (vertical) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { content() }
        } else {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) { content() }
        }
    }
}

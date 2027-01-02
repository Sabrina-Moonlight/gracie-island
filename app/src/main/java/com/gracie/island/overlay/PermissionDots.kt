package com.gracie.island.overlay

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gracie.island.R
import com.gracie.island.data.PermissionDotColors
import com.gracie.island.system.PermissionUsage
import kotlin.math.roundToInt

/** Mirrors the "deafen button" setting; snapshot state, so the island redraws when it changes. */
internal object DeafenSwitch {
    var enabled by mutableStateOf(true)
}

/** Whether the microphone's slot is the deafen button right now. */
internal val PermissionUsage.showsDeafenButton: Boolean
    get() = microphone && DeafenSwitch.enabled

/** A dot's diameter and the gap between two of them, both as a fraction of the pill's height. */
private const val DOT_SIZE_FRACTION = 0.20f
internal const val DOT_GAP_FRACTION = 0.14f

/**
 * The same two, for the stacked layout: three dots and their gaps have to share the pill's height
 * rather than its width, so both shrink to fit (3 × 0.15 + 3 × 0.06 = 0.63 of the height).
 */
private const val VERTICAL_DOT_SIZE_FRACTION = 0.15f
private const val VERTICAL_DOT_GAP_FRACTION = 0.06f

/**
 * The microphone's slot holds the deafen dot, drawn the same size as the other dots but sitting in a
 * wider slot. Stacked, the slot has to share the pill's height with the other two dots, so it shrinks
 * to what still fits. What can be tapped is larger than the slot (see [DeafenButton]).
 */
private const val DEAFEN_SIZE_FRACTION = 0.50f
private const val VERTICAL_DEAFEN_SIZE_FRACTION = 0.30f

/** Extra room on the deafen button's camera side, so it sits clear of the hole and is easier to hit. */
private const val DEAFEN_CAMERA_SPACE_DP = 12f

/**
 * Stuck to the camera, how far down the pill the deafen button takes taps, as a fraction of its
 * height: from the pill's end to just above the music button.
 */
private const val STUCK_DEAFEN_TOUCH_FRACTION = 0.95f

/** The deafen dot's two colours: green while the call is audible, red while it is deafened. */
internal val DEAFEN_OFF_COLOR = Color(0xFF19C337)
internal val DEAFEN_ON_COLOR = Color(0xFFE5484D)

/**
 * The gap between the pill's icon and the first dot, as a fraction of the pill's height. Sized so
 * the dots sit clear of the icon but still well inside the camera hole when placed on the left.
 */
private const val DOT_LEADING_GAP_FRACTION = 0.25f

/**
 * Inset from the pill's trailing edge, as a fraction of its height. A little deeper than the inset
 * the timer's remaining-time text and the progress ring use, so a dot — much smaller than either —
 * doesn't read as crowding the edge.
 */
private const val DOT_TRAILING_INSET_FRACTION = 0.36f

/**
 * How far from the pill's leading edge the dots start when placed on the left: past the icon badge
 * ([CollapsedContent] insets it by 0.16 and sizes it at 0.72 of the height) plus a gap.
 */
internal fun permissionDotStartInsetDp(heightDp: Int): Float =
    heightDp * (0.16f + 0.72f + DOT_LEADING_GAP_FRACTION)

/** How far from the pill's trailing edge the dots start when placed on the right. */
internal fun permissionDotEndInsetDp(heightDp: Int): Float = heightDp * DOT_TRAILING_INSET_FRACTION

/**
 * The inset collapsed content (the timer's remaining time, the progress ring) already keeps from the
 * pill's trailing edge. Shared with [permissionDotTrailingInsetDp] so shifting that content clear of
 * the dots is measured against the same edge the dots are.
 */
internal const val COLLAPSED_TRAILING_INSET_FRACTION = 0.24f

/**
 * How much wider the collapsed pill has to be to hold the dots on its trailing edge: their own inset
 * plus the room they occupy plus a gap, less the inset trailing content already keeps. Zero when
 * there is nothing to draw.
 *
 * The pill grows to the right by this much rather than moving its content, so a tile that writes on
 * that edge (the timer's remaining time, a progress ring) stays exactly where it was and the dots
 * land in the new space. Collapsed content is inset by the same amount, which is what keeps it put
 * inside the wider pill.
 */
internal fun permissionDotTrailingInsetDp(
    usage: PermissionUsage,
    heightDp: Int,
    vertical: Boolean = false,
): Int {
    if (usage.count == 0) return 0
    val room = permissionDotEndInsetDp(heightDp) +
        permissionDotVisibleWidthDp(usage, heightDp, vertical) +
        heightDp * DOT_GAP_FRACTION
    return (room - heightDp * COLLAPSED_TRAILING_INSET_FRACTION).coerceAtLeast(0f).roundToInt()
}

/**
 * How much the collapsed pill really has to grow for the dots: the room they need ([roomDp], see
 * [permissionDotTrailingInsetDp]) less the [spareDp] the pill already has free beside its trailing
 * content. Zero when the dots fit in the width the user chose, so the pill only widens when it must.
 */
internal fun permissionDotTrailingGrowthDp(roomDp: Int, spareDp: Float): Int =
    kotlin.math.ceil((roomDp - spareDp).coerceAtLeast(0f)).toInt().coerceAtMost(roomDp)

/**
 * The room [PermissionDotRow] needs on the trailing edge, so collapsed content that also sits there
 * can be shifted clear of it. Zero when there is nothing to draw.
 */
internal fun permissionDotRowWidthDp(usage: PermissionUsage, heightDp: Int, vertical: Boolean = false): Int {
    if (usage.count == 0) return 0
    // Stacked, the dots are only ever one wide however many are lit — and a smaller one at that.
    val count = if (vertical) 1 else usage.count
    val sizeFraction = if (vertical) VERTICAL_DOT_SIZE_FRACTION else DOT_SIZE_FRACTION
    val gapFraction = if (vertical) VERTICAL_DOT_GAP_FRACTION else DOT_GAP_FRACTION
    // The microphone's slot is the deafen button, wider than the dot it stands in for.
    val deafenFraction = if (vertical) VERTICAL_DEAFEN_SIZE_FRACTION else DEAFEN_SIZE_FRACTION
    val deafenExtra = if (usage.showsDeafenButton) {
        heightDp * (deafenFraction - sizeFraction) + DEAFEN_CAMERA_SPACE_DP
    } else {
        0f
    }
    val dots = count * heightDp * sizeFraction + deafenExtra
    // Each dot carries half a gap on each side, so one gap per dot.
    val gaps = count * heightDp * gapFraction
    return (dots + gaps).roundToInt()
}

/**
 * The part of [permissionDotRowWidthDp] that is actually seen, measured from the row's trailing end:
 * without the deafen button's invisible tap area on its camera side. Room is reserved for this only,
 * so the pill doesn't widen for space that draws nothing.
 */
internal fun permissionDotVisibleWidthDp(usage: PermissionUsage, heightDp: Int, vertical: Boolean = false): Int {
    val width = permissionDotRowWidthDp(usage, heightDp, vertical)
    if (!usage.showsDeafenButton) return width
    val dotFraction = if (vertical) VERTICAL_DOT_SIZE_FRACTION else DOT_SIZE_FRACTION
    val areaFraction = if (vertical) VERTICAL_DEAFEN_SIZE_FRACTION else DEAFEN_SIZE_FRACTION
    val unseen = DEAFEN_CAMERA_SPACE_DP + heightDp * (areaFraction - dotFraction) / 2f
    return (width - unseen).roundToInt().coerceAtLeast(0)
}

/**
 * The room the dots take on the leading side when placed on the left — their row plus one gap — so
 * the status dot, which also sits between the badge and the camera, can step past them. Zero when
 * no dot is lit.
 */
internal fun permissionDotLeadingInsetDp(usage: PermissionUsage, heightDp: Int, vertical: Boolean = false): Int {
    if (usage.count == 0) return 0
    return permissionDotRowWidthDp(usage, heightDp, vertical) + (heightDp * DOT_GAP_FRACTION).roundToInt()
}

/**
 * The microphone / camera / location dots, drawn on the collapsed pill while an app is using that
 * resource. Sized to [heightDp] so they follow the user's own geometry, and each fades and scales in
 * on its own so a second resource lighting up doesn't restart the first dot's animation.
 *
 * A dot also expands the row's width as it appears, which slides the dots already there along
 * instead of jumping them aside. The gap between dots is carried as each dot's own padding rather
 * than by the row's arrangement, so the space a dot needs grows with it — an arrangement gap would
 * pop into place the moment the dot became visible.
 *
 * The microphone's slot is a deafen dot (see [DeafenButton]): [deafened] turns it red instead of green
 * and [onToggleDeafen] is its tap.
 *
 * Each dot takes its colour from [colors], the user's own pick per resource. With [vertical] the
 * same dots stack into a column instead, which keeps the row's footprint one dot wide however many
 * resources are lit — worth it on a narrow pill, at the cost of the dots being smaller than the
 * height they share.
 */
@Composable
internal fun PermissionDotRow(
    usage: PermissionUsage,
    colors: PermissionDotColors,
    heightDp: Int,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    fullSizeDots: Boolean = false,
    onLeft: Boolean = false,
    deafened: Boolean = false,
    onToggleDeafen: () -> Unit = {},
) {
    // Microphone, camera, location — declared once so both directions draw the same three dots.
    // [fullSizeDots] keeps the dots at their normal size even when stacked: the pill stuck to the
    // camera is long, so there is no need to shrink them.
    val dots: @Composable () -> Unit = {
        DeafenButton(usage.showsDeafenButton, heightDp, vertical, fullSizeDots, onLeft, deafened, onToggleDeafen)
        // With the button off the microphone is a plain dot like the others.
        PermissionDot(
            usage.microphone && !usage.showsDeafenButton, colors.microphone.resolve(), heightDp, vertical, fullSizeDots,
        )
        PermissionDot(usage.camera, colors.camera.resolve(), heightDp, vertical, fullSizeDots)
        PermissionDot(usage.location, colors.location.resolve(), heightDp, vertical, fullSizeDots)
    }

    if (vertical) {
        // The microphone's camera room goes beside the whole column, so its dots stay in line.
        val cameraSpace by animateDpAsState(
            targetValue = if (usage.showsDeafenButton && !fullSizeDots) DEAFEN_CAMERA_SPACE_DP.dp else 0.dp,
            label = "deafenCameraSpace",
        )
        Column(
            modifier = modifier.padding(
                start = if (onLeft) 0.dp else cameraSpace,
                end = if (onLeft) cameraSpace else 0.dp,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            dots()
        }
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            dots()
            // On the left the camera is past the last dot, so the microphone's room goes there
            // rather than between its dot and the others.
            AnimatedVisibility(
                visible = usage.showsDeafenButton && onLeft,
                enter = expandHorizontally(clip = false),
                exit = shrinkHorizontally(clip = false),
            ) {
                Spacer(Modifier.width(deafenTrailingRoomDp(heightDp).dp))
            }
        }
    }
}

/** What the microphone's slot holds past its dot on the camera side, on a horizontal row. */
private fun deafenTrailingRoomDp(heightDp: Int): Float =
    heightDp * (DEAFEN_SIZE_FRACTION - DOT_SIZE_FRACTION) / 2f + DEAFEN_CAMERA_SPACE_DP

/**
 * One dot, popping in and out with the resource it stands for while its slot — the dot plus half a
 * gap on either side — grows and shrinks along the stack's own axis, which is what slides its
 * neighbours instead of jumping them aside.
 *
 * Stacked dots are scaled down to [VERTICAL_DOT_SIZE_FRACTION] so three of them plus their gaps
 * still fit inside the pill's height.
 */
@Composable
private fun PermissionDot(visible: Boolean, color: Color, heightDp: Int, vertical: Boolean, fullSize: Boolean) {
    val small = vertical && !fullSize
    val sizeFraction = if (small) VERTICAL_DOT_SIZE_FRACTION else DOT_SIZE_FRACTION
    val gapFraction = if (small) VERTICAL_DOT_GAP_FRACTION else DOT_GAP_FRACTION
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.4f) +
            if (vertical) expandVertically(clip = false) else expandHorizontally(clip = false),
        exit = fadeOut() + scaleOut(targetScale = 0.4f) +
            if (vertical) shrinkVertically(clip = false) else shrinkHorizontally(clip = false),
    ) {
        val gap = (heightDp * gapFraction / 2f).dp
        Box(
            modifier = Modifier
                .then(
                    if (vertical) Modifier.padding(vertical = gap)
                    else Modifier.padding(horizontal = gap)
                )
                .size((heightDp * sizeFraction).dp)
                .clip(CircleShape)
                .background(color),
        )
    }
}

/**
 * The microphone's slot: a dot like the camera's and location's that is also the deafen button. Green
 * while the call is audible, red while it is deafened; tapping it flips between the two. It shows
 * exactly while the microphone is — in practice while a call is on — whichever tile the pill is
 * wearing, so it needs no phone tile. Appears and leaves the way a dot does, so its neighbours slide
 * instead of jumping.
 *
 * The tap area is as tall as the pill and reaches its end, well past the slot the button takes in the
 * layout, so the dots and the pill keep their geometry.
 */
@Composable
private fun DeafenButton(
    visible: Boolean,
    heightDp: Int,
    vertical: Boolean,
    fullSize: Boolean,
    onLeft: Boolean,
    deafened: Boolean,
    onToggle: () -> Unit,
) {
    // Same gaps and dot size as the dots beside it; only the tap area around the dot is larger.
    val small = vertical && !fullSize
    val gapFraction = if (small) VERTICAL_DOT_GAP_FRACTION else DOT_GAP_FRACTION
    val dotFraction = if (small) VERTICAL_DOT_SIZE_FRACTION else DOT_SIZE_FRACTION
    val areaFraction = if (vertical) VERTICAL_DEAFEN_SIZE_FRACTION else DEAFEN_SIZE_FRACTION
    // Stuck to the camera (stacked at full size) the pill runs down the screen's side: no extra room.
    val cameraSpace = if (vertical && fullSize) 0f else DEAFEN_CAMERA_SPACE_DP
    val description = stringResource(if (deafened) R.string.phone_undeafen else R.string.phone_deafen)
    val stuck = vertical && fullSize
    val slotWidth = (heightDp * areaFraction + cameraSpace).dp
    val slotHeight = (heightDp * areaFraction).dp
    // The room the slot takes in the layout: stacked, the column adds the camera room itself; on the
    // left, the row adds it after the last dot. The tap area stays where the whole slot would be.
    val layoutWidth = when {
        vertical -> slotHeight
        onLeft -> slotWidth - deafenTrailingRoomDp(heightDp).dp
        else -> slotWidth
    }
    val gapDp = heightDp * gapFraction / 2f
    val endInset = permissionDotEndInsetDp(heightDp)
    // Along the pill the tap area runs on to the pill's end; stacked, it is centred on the slot.
    val touchWidth = when {
        stuck -> heightDp.dp
        else -> slotWidth + (endInset + gapDp * 2f).dp
    }
    val touchHeight = if (stuck) (heightDp * STUCK_DEAFEN_TOUCH_FRACTION).dp else heightDp.dp
    val unlaidHalf = (slotWidth - layoutWidth) / 2f
    val touchOffsetX = when {
        stuck -> 0.dp
        vertical && !onLeft -> (endInset / 2f).dp - unlaidHalf
        else -> (endInset / 2f).dp + unlaidHalf
    }
    // Stuck to the camera the slot sits near the pill's end, so the area is pulled up to start there.
    val touchOffsetY = if (stuck) {
        (heightDp * STUCK_DEAFEN_TOUCH_FRACTION / 2f - endInset - gapDp - heightDp * areaFraction / 2f).dp
    } else {
        0.dp
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 0.4f) +
            if (vertical) expandVertically(clip = false) else expandHorizontally(clip = false),
        exit = fadeOut() + scaleOut(targetScale = 0.4f) +
            if (vertical) shrinkVertically(clip = false) else shrinkHorizontally(clip = false),
    ) {
        val gap = gapDp.dp
        Box(
            modifier = Modifier
                .then(
                    if (vertical) Modifier.padding(vertical = gap)
                    else Modifier.padding(horizontal = gap)
                )
                .size(width = layoutWidth, height = slotHeight),
            // Stacked, the dot is centred in line with the others. In a row it keeps to the icon's or
            // the outer edge's side.
            contentAlignment = when {
                vertical -> Alignment.Center
                onLeft -> Alignment.CenterStart
                else -> Alignment.CenterEnd
            },
        ) {
            Box(
                modifier = Modifier
                    .padding(
                        start = if (!vertical && onLeft) (heightDp * (areaFraction - dotFraction) / 2f).dp else 0.dp,
                        end = if (!vertical && !onLeft) (heightDp * (areaFraction - dotFraction) / 2f).dp else 0.dp,
                    )
                    .size((heightDp * dotFraction).dp)
                    .clip(CircleShape)
                    .background(if (deafened) DEAFEN_ON_COLOR else DEAFEN_OFF_COLOR),
            )
            // Larger than the slot on purpose, and without a ripple: the colour is the feedback.
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(x = touchOffsetX, y = touchOffsetY)
                    .requiredSize(width = touchWidth, height = touchHeight)
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClick = onToggle,
                    )
                    .semantics { contentDescription = description },
            )
        }
    }
}

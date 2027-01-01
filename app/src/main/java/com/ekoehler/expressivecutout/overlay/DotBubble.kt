package com.ekoehler.expressivecutout.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ekoehler.expressivecutout.R
import com.ekoehler.expressivecutout.data.PermissionDotColors
import com.ekoehler.expressivecutout.system.PermissionUsage
import kotlin.math.ceil

/** The deafen button's tap width, circle and headset mark, as fractions of the bubble's height. */
private const val BUBBLE_MIC_SLOT_FRACTION = 0.75f
private const val BUBBLE_MIC_CIRCLE_FRACTION = 0.65f
private const val BUBBLE_MIC_ICON_FRACTION = 0.42f

/** A dot's size, a camera or location slot and the end padding, as fractions of the bubble's height. */
private const val BUBBLE_DOT_FRACTION = 0.20f
private const val BUBBLE_DOT_SLOT_FRACTION = 0.34f
private const val BUBBLE_PADDING_FRACTION = 0.20f

private fun micSlotDp(heightDp: Int): Int = ceil(heightDp * BUBBLE_MIC_SLOT_FRACTION).toInt()

/**
 * The width of the bubble that holds the lit dots, beside the parked event's badge when [hasBadge].
 * The microphone's slot brings its own padding; a plain dot at the end needs some added.
 */
internal fun dotBubbleWidthDp(heightDp: Int, usage: PermissionUsage, hasBadge: Boolean): Int {
    val plainDots = usage.count - if (usage.microphone) 1 else 0
    val dots = plainDots * heightDp * BUBBLE_DOT_SLOT_FRACTION +
        if (usage.microphone) micSlotDp(heightDp).toFloat() else 0f
    val padding = heightDp * BUBBLE_PADDING_FRACTION
    val width = if (hasBadge) {
        heightDp + dots + if (usage.microphone) 0f else padding
    } else {
        dots + if (usage.microphone) 0f else padding
    }
    return maxOf(heightDp, ceil(width).toInt())
}

/**
 * The lit dots as they sit in the bubble. The microphone's is the deafen button and goes at the
 * outer end, away from the badge, so a tap on it never lands on the cover. [onLeft] mirrors the order.
 */
@Composable
internal fun BubbleDots(
    usage: PermissionUsage,
    colors: PermissionDotColors,
    heightDp: Int,
    onLeft: Boolean,
    deafened: Boolean,
    onToggleDeafen: () -> Unit,
) {
    val camera: @Composable () -> Unit = {
        if (usage.camera) PlainDotSlot(colors.camera.resolve(), heightDp)
    }
    val location: @Composable () -> Unit = {
        if (usage.location) PlainDotSlot(colors.location.resolve(), heightDp)
    }
    val microphone: @Composable () -> Unit = {
        if (usage.microphone) DeafenSlot(heightDp, deafened, onToggleDeafen)
    }
    if (onLeft) {
        microphone()
        location()
        camera()
    } else {
        camera()
        location()
        microphone()
    }
}

@Composable
private fun PlainDotSlot(color: Color, heightDp: Int) {
    Box(
        modifier = Modifier.width((heightDp * BUBBLE_DOT_SLOT_FRACTION).dp).fillMaxHeight(),
        contentAlignment = Alignment.Center,
    ) {
        Dot(color, heightDp)
    }
}

@Composable
private fun DeafenSlot(heightDp: Int, deafened: Boolean, onToggle: () -> Unit) {
    val description = stringResource(if (deafened) R.string.phone_undeafen else R.string.phone_deafen)
    Box(
        modifier = Modifier
            .width(micSlotDp(heightDp).dp)
            .fillMaxHeight()
            .clickable(interactionSource = null, indication = null, onClick = onToggle)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size((heightDp * BUBBLE_MIC_CIRCLE_FRACTION).dp)
                .clip(CircleShape)
                .background(if (deafened) DEAFEN_ON_COLOR else DEAFEN_OFF_COLOR),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (deafened) Icons.Rounded.HeadsetOff else Icons.Rounded.Headset,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size((heightDp * BUBBLE_MIC_ICON_FRACTION).dp),
            )
        }
    }
}

@Composable
private fun Dot(color: Color, heightDp: Int) {
    Box(
        modifier = Modifier
            .size((heightDp * BUBBLE_DOT_FRACTION).dp)
            .clip(CircleShape)
            .background(color),
    )
}

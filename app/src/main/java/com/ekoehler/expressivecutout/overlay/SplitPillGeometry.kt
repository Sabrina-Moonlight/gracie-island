package com.ekoehler.expressivecutout.overlay

import com.ekoehler.expressivecutout.system.PermissionUsage

/**
 * The pure arithmetic of the pill while a satellite bubble shares the island. All positions are in dp
 * from the screen's horizontal centre.
 */

/** The room kept between the camera hole and anything drawn beside it. */
internal const val SPLIT_CAMERA_GAP_DP = 4f

/**
 * The split pill's edges. [moved] is true when what normally sits on the bubble's side now sits on
 * the other side of the camera.
 */
internal data class SplitPillEdges(
    val leftDp: Float,
    val rightDp: Float,
    val moved: Boolean,
    val bubbleOnRight: Boolean,
) {
    val widthDp: Float get() = rightDp - leftDp
    val centerDp: Float get() = (leftDp + rightDp) / 2f

    /** The same pill flipped across the screen's centre, bubble side included. */
    fun mirrored() = SplitPillEdges(-rightDp, -leftDp, moved, !bubbleOnRight)
}

/**
 * Places the split pill so nothing sits under the camera. The edge beside the bubble stays put (it
 * only reaches out far enough to cover the camera, so the bubble is never behind it); any room still
 * missing is added on the far side alone.
 *
 * @param baseLeftDp the pill's edges after giving the bubble its room, before any change.
 * @param splitDp the width the bubble and its gap took from the pill.
 * @param nearNeedDp room what normally sits on the bubble's side needs past the camera.
 * @param farKeptDp room the other side needs when the near content stays where it is.
 * @param farMovedDp room the other side needs when it takes the near content too.
 * @return null when the camera is nowhere near the pair, so the usual layout applies.
 */
internal fun splitPillEdges(
    baseLeftDp: Float,
    baseRightDp: Float,
    splitDp: Float,
    cameraLeftDp: Float,
    cameraRightDp: Float,
    screenHalfDp: Float,
    bubbleOnRight: Boolean,
    nearNeedDp: Float,
    farKeptDp: Float,
    farMovedDp: Float,
): SplitPillEdges? {
    val pairLeft = if (bubbleOnRight) baseLeftDp else baseLeftDp - splitDp
    val pairRight = if (bubbleOnRight) baseRightDp + splitDp else baseRightDp
    if (cameraRightDp <= pairLeft || cameraLeftDp >= pairRight) return null
    val pastRight = cameraRightDp + SPLIT_CAMERA_GAP_DP
    val pastLeft = cameraLeftDp - SPLIT_CAMERA_GAP_DP
    return if (bubbleOnRight) {
        val right = maxOf(baseRightDp, pastRight)
        // With the bubble on the right the content sits by the icon rather than past the camera,
        // unless the screen ends first and it still fits on the right.
        val moved = nearNeedDp > 0f &&
            (pastLeft - farMovedDp >= -screenHalfDp || nearNeedDp > right - pastRight)
        val far = if (moved) farMovedDp else farKeptDp
        val left = minOf(baseLeftDp, pastLeft - far).coerceAtLeast(-screenHalfDp)
        SplitPillEdges(left, right, moved, bubbleOnRight = true)
    } else {
        val left = minOf(baseLeftDp, pastLeft)
        val moved = nearNeedDp > pastLeft - left
        val far = if (moved) farMovedDp else farKeptDp
        val right = maxOf(baseRightDp, pastRight + far).coerceAtMost(screenHalfDp)
        SplitPillEdges(left, right, moved, bubbleOnRight = false)
    }
}

/** How much the pill stuck to the camera grows past each end so nothing sits under the hole. */
internal data class StickReach(val topDp: Float, val bottomDp: Float) {
    val extraDp: Float get() = topDp + bottomDp

    /** How far the pill's centre moves down to grow by different amounts at each end. */
    val shiftDp: Float get() = (bottomDp - topDp) / 2f
}

/**
 * Stuck to the camera the pill runs down the screen's side, centred on the camera, with its icon at
 * the bottom end and its button, text and permission dots at the top one. A short pill, or one that
 * gave room to the bubble, would leave some of that under the hole, so the pill grows at that end.
 * In a pair, the "right" bubble goes above the pill and the "left" one below it.
 *
 * @param lengthDp the length the pill and bubble share.
 * @param splitDp the part of it the bubble takes, 0 without a bubble.
 * @param badgeDp the size of the icon at the bottom end, 0 when there is none.
 * @param cameraHalfDp half the camera's height, 0 when there is no camera cutout.
 * @param topContentDp the length the content at the top end takes, see [stickTopContentDp].
 */
internal fun stickCameraReach(
    lengthDp: Float,
    splitDp: Float,
    bubbleAbove: Boolean,
    pillHeightDp: Int,
    badgeDp: Float,
    cameraHalfDp: Float,
    topContentDp: Float = 0f,
): StickReach {
    if (cameraHalfDp <= 0f) return StickReach(0f, 0f)
    val clear = cameraHalfDp + SPLIT_CAMERA_GAP_DP
    val half = lengthDp / 2f
    val bubbleBelow = splitDp > 0f && !bubbleAbove
    val bottomEnd = half - if (bubbleBelow) splitDp else 0f
    val iconRoom = if (badgeDp > 0f) badgeDp + pillHeightDp * STICK_ICON_INSET_FRACTION else 0f
    val iconBottom = if (badgeDp > 0f) clear + iconRoom - bottomEnd else 0f
    // The bubble below starts one pill height in from the pair's bottom end.
    val bubbleBottom = if (bubbleBelow) clear - (half - pillHeightDp) else 0f
    val bottom = maxOf(0f, iconBottom, bubbleBottom)
    // The bubble above ends one pill height in from the pair's top end.
    val bubbleTop = if (splitDp > 0f && bubbleAbove) clear - (half - pillHeightDp) else 0f
    val topEnd = half - if (bubbleAbove) splitDp else 0f
    val contentTop = if (topContentDp > 0f) clear + topContentDp - topEnd else 0f
    val top = maxOf(0f, bubbleTop, contentTop)
    return StickReach(top, bottom)
}

/** The column the lit permission dots take at the top end of the stuck pill, 0 with none lit. */
internal fun stickDotsColumnDp(usage: PermissionUsage, heightDp: Int): Float {
    if (usage.count == 0) return 0f
    // The microphone's slot holds the deafen button, which is bigger than a dot.
    val micExtra = if (usage.microphone) heightDp * 0.20f else 0f
    // The dots keep the same distance from the pill's end as on the normal pill.
    val endExtra = permissionDotEndInsetDp(heightDp) - heightDp * STICK_ICON_INSET_FRACTION
    return usage.count * heightDp * (0.20f + 0.14f) + heightDp * 0.06f + micExtra + endExtra
}

/** The length the content at the top end of the stuck pill takes, 0 when there is none. */
internal fun stickTopContentDp(
    heightDp: Int,
    usage: PermissionUsage,
    buttons: Int,
    hasText: Boolean,
): Float {
    val gapDp = heightDp * STICK_ICON_INSET_FRACTION
    val contentDp = when {
        buttons > 0 -> buttons * badgeSizeFor(heightDp).value + (buttons - 1) * gapDp
        hasText -> heightDp * STICK_TEXT_HEIGHT_FRACTION
        else -> 0f
    }
    val dotsDp = stickDotsColumnDp(usage, heightDp)
    if (contentDp == 0f && dotsDp == 0f) return 0f
    return heightDp * STICK_ICON_INSET_FRACTION + dotsDp + contentDp
}

/** The height of the stuck pill's line of text, as a fraction of its thickness. */
private const val STICK_TEXT_HEIGHT_FRACTION = 0.45f

/** The icon's distance from the stuck pill's end, as a fraction of its thickness. */
internal const val STICK_ICON_INSET_FRACTION = 0.14f

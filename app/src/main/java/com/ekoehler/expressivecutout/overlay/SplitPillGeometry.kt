package com.ekoehler.expressivecutout.overlay

/**
 * The pure arithmetic of the pill while a satellite bubble shares the island. All positions are in dp
 * from the screen's horizontal centre.
 */

/** The room kept between the camera hole and anything drawn beside it. */
internal const val SPLIT_CAMERA_GAP_DP = 4f

/**
 * The split pill's edges. [moved] is true when what normally sits on the bubble's side didn't fit
 * there and now sits on the other side of the camera.
 */
internal data class SplitPillEdges(
    val leftDp: Float,
    val rightDp: Float,
    val moved: Boolean,
    val bubbleOnRight: Boolean,
) {
    val widthDp: Float get() = rightDp - leftDp
    val centerDp: Float get() = (leftDp + rightDp) / 2f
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
        val moved = nearNeedDp > right - pastRight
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

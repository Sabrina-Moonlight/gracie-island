package com.ekoehler.expressivecutout.overlay

import com.ekoehler.expressivecutout.data.EmptyPillInfoSettings
import com.ekoehler.expressivecutout.data.IslandDimensions
import com.ekoehler.expressivecutout.swe.SweData
import com.ekoehler.expressivecutout.system.PermissionUsage

/** The badge's own width and its leading inset, as fractions of the pill's height. */
private const val SPLIT_BADGE_FRACTION = 0.72f
private const val SPLIT_BADGE_INSET_FRACTION = 0.16f

/** The status dot's box and the small gap beside items, as fractions of the pill's height. */
private const val SPLIT_STATUS_DOT_FRACTION = 0.45f
private const val SPLIT_ITEM_GAP_FRACTION = 0.14f

/**
 * Where the split pill and everything on it goes. The content positions are measured from the pill's
 * leading edge.
 *
 * @param badgeStartDp where the icon (or the resting pill's glyph) starts.
 * @param statusDotStartDp where the status dot's box starts.
 * @param trailingStartDp where the trailing content starts when it moved left of the camera; null
 *   while it stays on the trailing edge.
 * @param trailingInsetDp room kept on the trailing edge for permission dots drawn there.
 * @param emptyInfo the resting pill's widgets, all on one side when they don't fit on both.
 */
internal data class SplitPill(
    val edges: SplitPillEdges,
    val badgeStartDp: Float,
    val statusDotStartDp: Float,
    val trailingStartDp: Float?,
    val dotsOnLeft: Boolean,
    val dotsStartDp: Float,
    val trailingInsetDp: Int,
    val emptyInfo: EmptyPillInfoSettings,
    val emptyDotsLeftDp: Float,
    val emptyDotsRightDp: Float,
)

/**
 * The one description of the split pill, used both to draw it and to size its window and touch area.
 *
 * @param event the event on the pill, or null for the resting pill.
 * @param dotsEnabled whether permission dots are drawn at all.
 * @return null when the camera doesn't reach the pair, so the usual layout applies.
 */
internal fun splitPill(
    collapsed: IslandDimensions,
    displayWidthDp: Float,
    cameraLeftEdgeDp: Float?,
    cameraRightEdgeDp: Float?,
    bubbleOnRight: Boolean,
    event: IslandEvent?,
    statusDotShown: Boolean,
    dotsEnabled: Boolean,
    usage: PermissionUsage,
    vertical: Boolean,
    emptyInfo: EmptyPillInfoSettings,
    sweData: SweData,
    hasEmptyIcon: Boolean,
    density: Float,
): SplitPill? {
    if (cameraLeftEdgeDp == null || cameraRightEdgeDp == null) return null
    val heightDp = collapsed.heightDp
    val splitDp = (heightDp + SATELLITE_GAP_DP).toFloat()
    val width = displayWidthDp * collapsed.widthPercent / 100f - splitDp
    val shift = if (bubbleOnRight) -splitDp / 2f else splitDp / 2f
    val baseLeft = collapsed.offsetXDp + shift - width / 2f
    val dots = if (dotsEnabled) usage else PermissionUsage()

    val badge = heightDp * SPLIT_BADGE_FRACTION
    val badgeInset = heightDp * SPLIT_BADGE_INSET_FRACTION
    val statusBox = if (event != null && statusDotShown) heightDp * SPLIT_STATUS_DOT_FRACTION else 0f
    val gap = heightDp * SPLIT_ITEM_GAP_FRACTION

    val hasItems = event == null && emptyPillHasItems(emptyInfo, sweData)
    val hasBadge = event != null || (!hasItems && hasEmptyIcon)
    // Dots go on the side away from the bubble, where the pill has room to grow.
    val dotsOnLeft = bubbleOnRight
    val dotsAtEnd = if (dots.count > 0 && !dotsOnLeft) {
        permissionDotEndInsetDp(heightDp) + permissionDotVisibleWidthDp(dots, heightDp, vertical) + gap
    } else {
        0f
    }
    val dotsAfterBadge = if (dotsOnLeft) permissionDotLeadingInsetDp(dots, heightDp, vertical).toFloat() else 0f

    val content = event?.collapsedTrailingContentWidthDp(heightDp, false) ?: 0f
    val trailingGroup = (if (statusBox > 0f) statusBox + gap else 0f) +
        (if (content > 0f) content + heightDp * COLLAPSED_TRAILING_INSET_FRACTION else 0f)

    val nearNeed: Float
    val farKept: Float
    val farMoved: Float
    var merged = emptyInfo
    var emptyDotsLeft = 0f
    var emptyDotsRight = 0f
    if (hasItems) {
        val dotRoom = emptyPillDotRoomDp(dots, heightDp, vertical)
        if (dotsOnLeft) emptyDotsLeft = dotRoom else emptyDotsRight = dotRoom
        merged = EmptyPillInfoSettings(
            left = if (bubbleOnRight) emptyInfo.left + emptyInfo.right else emptyList(),
            right = if (bubbleOnRight) emptyList() else emptyInfo.left + emptyInfo.right,
        )
        val bare = emptyPillSideWidthsDp(emptyInfo, heightDp, density, sweData)
        val kept = emptyPillSideWidthsDp(emptyInfo, heightDp, density, sweData, emptyDotsLeft, emptyDotsRight)
        val moved = emptyPillSideWidthsDp(merged, heightDp, density, sweData, emptyDotsLeft, emptyDotsRight)
        nearNeed = if (bubbleOnRight) bare.second else bare.first
        farKept = if (bubbleOnRight) kept.first else kept.second
        farMoved = if (bubbleOnRight) moved.first else moved.second
    } else {
        val badgeRoom = if (hasBadge) badgeInset + badge else 0f
        if (bubbleOnRight) {
            nearNeed = trailingGroup
            farKept = badgeRoom + dotsAfterBadge
            farMoved = farKept + trailingGroup
        } else {
            nearNeed = badgeRoom
            farKept = dotsAtEnd + trailingGroup
            farMoved = farKept + badgeRoom
        }
    }

    val edges = splitPillEdges(
        baseLeftDp = baseLeft,
        baseRightDp = baseLeft + width,
        splitDp = splitDp,
        cameraLeftDp = cameraLeftEdgeDp,
        cameraRightDp = cameraRightEdgeDp,
        screenHalfDp = displayWidthDp / 2f,
        bubbleOnRight = bubbleOnRight,
        nearNeedDp = nearNeed,
        farKeptDp = farKept,
        farMovedDp = farMoved,
    ) ?: return null

    val pastCamera = cameraRightEdgeDp + SPLIT_CAMERA_GAP_DP - edges.leftDp
    val badgeStart = if (!bubbleOnRight && edges.moved) pastCamera else badgeInset
    val afterBadge = badge + badgeInset + dotsAfterBadge
    val statusStart = when {
        bubbleOnRight && edges.moved -> afterBadge
        bubbleOnRight || !edges.moved -> pastCamera
        else -> pastCamera + badge + badgeInset
    }
    val trailingStart = if (bubbleOnRight && edges.moved) {
        afterBadge + if (statusBox > 0f) statusBox + gap else gap
    } else {
        null
    }
    return SplitPill(
        edges = edges,
        badgeStartDp = badgeStart,
        statusDotStartDp = statusStart,
        trailingStartDp = trailingStart,
        dotsOnLeft = dotsOnLeft,
        // Past the badge when there is one, else at the pill's outer edge.
        dotsStartDp = if (hasBadge) permissionDotStartInsetDp(heightDp) else emptyPillEdgeInsetDp(heightDp),
        trailingInsetDp = if (!bubbleOnRight) permissionDotTrailingInsetDp(dots, heightDp, vertical) else 0,
        emptyInfo = if (edges.moved) merged else emptyInfo,
        emptyDotsLeftDp = emptyDotsLeft,
        emptyDotsRightDp = emptyDotsRight,
    )
}

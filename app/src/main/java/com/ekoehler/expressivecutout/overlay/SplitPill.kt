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

/** The air kept beside the icon when the trailing content sits next to it, about 12dp on a 34dp pill. */
private const val SPLIT_ICON_GAP_FRACTION = 0.35f

/**
 * Where the split pill and everything on it goes. The content positions are measured from the pill's
 * leading edge, or from its trailing edge when [mirrored].
 *
 * @param mirrored the bubble is on the left, so everything is the mirror image of the bubble on the
 *   right: the icon at the right end and the other content inwards from it.
 * @param badgeStartDp where the icon (or the resting pill's glyph) starts.
 * @param statusDotStartDp where the status dot's box starts.
 * @param trailingStartDp where the trailing content starts when it moved left of the camera; null
 *   while it stays on the trailing edge.
 * @param emptyInfo the resting pill's widgets, all on one side when they don't fit on both.
 */
internal data class SplitPill(
    val edges: SplitPillEdges,
    val badgeStartDp: Float,
    val statusDotStartDp: Float,
    val trailingStartDp: Float?,
    val dotsOnLeft: Boolean,
    val dotsStartDp: Float,
    val emptyInfo: EmptyPillInfoSettings,
    val emptyDotsLeftDp: Float,
    val emptyDotsRightDp: Float,
    val mirrored: Boolean,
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
    val iconGap = heightDp * SPLIT_ICON_GAP_FRACTION

    val hasItems = event == null && emptyPillHasItems(emptyInfo, sweData)
    val hasBadge = event != null || (!hasItems && hasEmptyIcon)
    // With the bubble on the left the pill is worked out as if it were on the right, on a mirrored
    // screen, and flipped back at the end. Resting widgets have their own sides and aren't flipped.
    val mirrored = !bubbleOnRight && !hasItems
    val asRight = bubbleOnRight || mirrored
    // Dots go on the side away from the bubble, where the pill has room to grow.
    val dotsAfterBadge = if (asRight) permissionDotLeadingInsetDp(dots, heightDp, vertical).toFloat() else 0f

    // The microphone keeps empty room on its camera side. With something else between the dots and
    // the camera that room isn't needed, and keeping it would push that content away from the icon.
    // Except beside the music button, which the microphone's tap area would then cover.
    val hasButton = event?.media?.let { it.rightButton && !it.miniPlayer } == true
    val micRoom = if (hasButton) {
        0f
    } else {
        (permissionDotRowWidthDp(dots, heightDp, vertical) -
            permissionDotVisibleWidthDp(dots, heightDp, vertical)).toFloat()
    }

    val content = event?.collapsedTrailingContentWidthDp(heightDp, false) ?: 0f
    val trailingGroup = (if (statusBox > 0f) statusBox + gap else 0f) +
        (if (content > 0f) content + heightDp * COLLAPSED_TRAILING_INSET_FRACTION else 0f)

    val nearNeed: Float
    val farKept: Float
    val farMoved: Float
    var merged = emptyInfo
    var emptyDotsLeft = 0f
    var emptyDotsRight = 0f
    var trimmedDotRoom = 0f
    if (hasItems) {
        val dotRoom = emptyPillDotRoomDp(dots, heightDp, vertical)
        // Widgets sharing the dots' side sit right beside them.
        val dotsSide = if (bubbleOnRight) emptyInfo.left else emptyInfo.right
        val trimmedRoom = (dotRoom - micRoom).coerceAtLeast(0f)
        trimmedDotRoom = trimmedRoom
        val keptRoom = if (dotsSide.any { it.isVisible(sweData) }) trimmedRoom else dotRoom
        if (bubbleOnRight) emptyDotsLeft = keptRoom else emptyDotsRight = keptRoom
        val movedLeft = if (bubbleOnRight) trimmedRoom else 0f
        val movedRight = if (bubbleOnRight) 0f else trimmedRoom
        merged = EmptyPillInfoSettings(
            left = if (bubbleOnRight) emptyInfo.left + emptyInfo.right else emptyList(),
            right = if (bubbleOnRight) emptyList() else emptyInfo.left + emptyInfo.right,
        )
        val bare = emptyPillSideWidthsDp(emptyInfo, heightDp, density, sweData)
        val kept = emptyPillSideWidthsDp(emptyInfo, heightDp, density, sweData, emptyDotsLeft, emptyDotsRight)
        val moved = emptyPillSideWidthsDp(merged, heightDp, density, sweData, movedLeft, movedRight)
        nearNeed = if (bubbleOnRight) bare.second else bare.first
        farKept = if (bubbleOnRight) kept.first else kept.second
        farMoved = if (bubbleOnRight) moved.first else moved.second
    } else {
        nearNeed = trailingGroup
        farKept = (if (hasBadge) badgeInset + badge else 0f) + dotsAfterBadge
        // The status box already brings its own gap; bare content trades it for the wider one.
        val extraGap = if (trailingGroup > 0f) iconGap - (if (statusBox > 0f) 0f else gap) else 0f
        farMoved = farKept + trailingGroup + extraGap - if (trailingGroup > 0f) micRoom else 0f
    }

    val cameraLeft = if (mirrored) -cameraRightEdgeDp else cameraLeftEdgeDp
    val cameraRight = if (mirrored) -cameraLeftEdgeDp else cameraRightEdgeDp
    val left = if (mirrored) -(baseLeft + width) else baseLeft
    val edges = splitPillEdges(
        baseLeftDp = left,
        baseRightDp = left + width,
        splitDp = splitDp,
        cameraLeftDp = cameraLeft,
        cameraRightDp = cameraRight,
        screenHalfDp = displayWidthDp / 2f,
        bubbleOnRight = asRight,
        nearNeedDp = nearNeed,
        farKeptDp = farKept,
        farMovedDp = farMoved,
    ) ?: return null

    val pastCamera = cameraRight + SPLIT_CAMERA_GAP_DP - edges.leftDp
    val besideBadge = badge + badgeInset + dotsAfterBadge - micRoom + iconGap
    val statusStart = if (asRight && edges.moved) besideBadge else pastCamera
    val trailingStart = if (asRight && edges.moved) {
        besideBadge + if (statusBox > 0f) statusBox + gap else 0f
    } else {
        null
    }
    return SplitPill(
        edges = if (mirrored) edges.mirrored() else edges,
        badgeStartDp = badgeInset,
        statusDotStartDp = statusStart,
        trailingStartDp = trailingStart,
        dotsOnLeft = bubbleOnRight,
        // Past the badge when there is one, else at the pill's outer edge.
        dotsStartDp = if (hasBadge) permissionDotStartInsetDp(heightDp) else emptyPillEdgeInsetDp(heightDp),
        emptyInfo = if (edges.moved) merged else emptyInfo,
        // Moved, the dots' side holds every widget.
        emptyDotsLeftDp = if (edges.moved && hasItems && bubbleOnRight) trimmedDotRoom else emptyDotsLeft,
        emptyDotsRightDp = if (edges.moved && hasItems && !bubbleOnRight) trimmedDotRoom else emptyDotsRight,
        mirrored = mirrored,
    )
}

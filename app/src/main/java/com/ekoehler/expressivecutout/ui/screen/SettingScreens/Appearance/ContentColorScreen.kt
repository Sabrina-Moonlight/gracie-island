package com.ekoehler.expressivecutout.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ekoehler.expressivecutout.R
import com.ekoehler.expressivecutout.overlay.IslandEvent
import com.ekoehler.expressivecutout.overlay.IslandIcon
import com.ekoehler.expressivecutout.overlay.IslandPreview
import com.ekoehler.expressivecutout.service.ProgressData
import com.ekoehler.expressivecutout.ui.AppViewModel
import com.ekoehler.expressivecutout.ui.components.ColorPickerCard
import com.ekoehler.expressivecutout.ui.components.PageTitle
import com.ekoehler.expressivecutout.ui.components.groupedShape

/** Accent used by the sample notification, matching the other appearance screens. */
private val PREVIEW_ACCENT = Color(0xFF60A5FA)

/** Top inset used by the preview: the island's own horizontal padding, not a camera band. */
private const val PREVIEW_TOP_MARGIN_DP = 18

/** How long ago the sample notification was posted, so its header reads "4m ago". */
private const val PREVIEW_AGE_MS = 4 * 60 * 1000L

/** How far along (out of 100) the sample progress bar is drawn. */
private const val PREVIEW_PROGRESS = 60

/**
 * "Content colours" screen (reached from the Appearance screen). Shows a sample expanded cutout and
 * one colour picker per element of it: badge container, badge content, app name, timestamp, title
 * and body text, plus the progress bar. Every picker offers a default option that keeps the
 * notification's own look.
 */
@Composable
internal fun ContentColorScreen(
    viewModel: AppViewModel,
    contentPadding: PaddingValues,
) {
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val layout by viewModel.layout.collectAsStateWithLifecycle()

    val previewAppName = stringResource(R.string.content_colors_preview_app_name)
    val previewTitle = stringResource(R.string.content_colors_preview_title)
    val previewBody = stringResource(R.string.content_colors_preview_body)
    val previewEvent = remember(previewAppName, previewTitle, previewBody) {
        IslandEvent(
            id = 0L,
            icon = IslandIcon.Vector(PREVIEW_BADGE_ICON),
            label = previewTitle,
            detail = previewBody,
            appName = previewAppName,
            postTimeMs = System.currentTimeMillis() - PREVIEW_AGE_MS,
            accent = PREVIEW_ACCENT,
            progressData = ProgressData(
                max = 100,
                current = PREVIEW_PROGRESS,
                isIndeterminate = false,
                title = previewTitle,
            ),
        )
    }
    val defaultLabel = stringResource(R.string.content_colors_default)
    val expanded = layout.expanded

    val layoutDirection = LocalLayoutDirection.current
    // The bottom inset goes to the scrolling list instead, so cards scroll under the nav bar
    val pinnedPadding = PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDirection),
        top = contentPadding.calculateTopPadding(),
        end = contentPadding.calculateEndPadding(layoutDirection),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(pinnedPadding),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PageTitle(text = stringResource(R.string.content_colors_title))

        // Expanded cutout preview, forced to show every element being coloured. It keeps the
        // configured width share, but of the card's own width, centred.
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val previewWidth = maxWidth * (expanded.widthPercent / 100f)
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                IslandPreview(
                    event = previewEvent,
                    width = previewWidth,
                    heightDp = expanded.heightDp,
                    cornerTopLeftDp = expanded.cornerTopLeftDp,
                    cornerTopRightDp = expanded.cornerTopRightDp,
                    cornerBottomLeftDp = expanded.cornerBottomLeftDp,
                    cornerBottomRightDp = expanded.cornerBottomRightDp,
                    topMarginDp = PREVIEW_TOP_MARGIN_DP,
                    expanded = true,
                    appearance = appearance.copy(showSourceAppName = true, showTimestamp = true),
                    showActions = false,
                    collapsedHeightDp = 12,
                    onHeightMeasured = {},
                )
            }
        }

        // Colour pickers, the only part of the page that scrolls
        Column(
            modifier = Modifier
                .weight(1f)
                // Clip to the first card's top corners so cards scroll out under a rounded edge
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .verticalScroll(rememberScrollState())
                .padding(bottom = contentPadding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ColorPickerCard(
                label = stringResource(R.string.content_colors_badge_container),
                selected = appearance.badgeContainerColor,
                onSelect = viewModel::setBadgeContainerColor,
                defaultLabel = defaultLabel,
                shape = groupedShape(isFirst = true),
                allowAppIcon = true,
            )
            ColorPickerCard(
                label = stringResource(R.string.content_colors_badge_content),
                selected = appearance.badgeContentColor,
                onSelect = viewModel::setBadgeContentColor,
                defaultLabel = defaultLabel,
                shape = groupedShape(),
                allowAppIcon = true,
            )
            ColorPickerCard(
                label = stringResource(R.string.content_colors_app_name),
                selected = appearance.appNameColor,
                onSelect = viewModel::setAppNameColor,
                defaultLabel = defaultLabel,
                shape = groupedShape(),
                allowAppIcon = true,
            )
            ColorPickerCard(
                label = stringResource(R.string.content_colors_timestamp),
                selected = appearance.timestampColor,
                onSelect = viewModel::setTimestampColor,
                defaultLabel = defaultLabel,
                shape = groupedShape(),
                allowAppIcon = true,
            )
            ColorPickerCard(
                label = stringResource(R.string.content_colors_title_text),
                selected = appearance.titleColor,
                onSelect = viewModel::setTitleColor,
                defaultLabel = defaultLabel,
                shape = groupedShape(),
                allowAppIcon = true,
            )
            ColorPickerCard(
                label = stringResource(R.string.appearance_text_color),
                selected = appearance.textColor,
                onSelect = viewModel::setTextColor,
                defaultLabel = stringResource(R.string.appearance_text_color_auto),
                shape = groupedShape(),
                allowAppIcon = true,
            )
            ColorPickerCard(
                label = stringResource(R.string.content_colors_progress_bar),
                selected = appearance.progressBarColor,
                onSelect = viewModel::setProgressBarColor,
                defaultLabel = defaultLabel,
                shape = groupedShape(isLast = true),
                allowAppIcon = true,
            )
        }
    }
}

/**
 * The sample badge glyph: a small rounded square turned 45° into a diamond. Drawn as a mask, so the
 * fill colour here is irrelevant; the badge tints it with the badge content colour.
 */
private val PREVIEW_BADGE_ICON: ImageVector = ImageVector.Builder(
    name = "PreviewBadgeDiamond",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).group(rotate = 45f, pivotX = 12f, pivotY = 12f) {
    path(fill = SolidColor(Color.Black)) {
        moveTo(9f, 6f)
        horizontalLineTo(15f)
        arcTo(3f, 3f, 0f, false, true, 18f, 9f)
        verticalLineTo(15f)
        arcTo(3f, 3f, 0f, false, true, 15f, 18f)
        horizontalLineTo(9f)
        arcTo(3f, 3f, 0f, false, true, 6f, 15f)
        verticalLineTo(9f)
        arcTo(3f, 3f, 0f, false, true, 9f, 6f)
        close()
    }
}.build()

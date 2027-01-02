package com.gracie.island.ui.screen.tiles

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import com.gracie.island.core.DynamicTile
import com.gracie.island.ui.AppViewModel

/**
 * Routes a [DynamicTile] to its own settings screen. Each tile's settings live in a dedicated file
 * in this package (e.g. [MusicTileScreen]); add a branch here when introducing a new tile.
 */
@Composable
internal fun TileSettingsScreen(
    tile: DynamicTile,
    viewModel: AppViewModel,
    contentPadding: PaddingValues,
) {
    when (tile) {
        DynamicTile.MUSIC -> MusicTileScreen(viewModel, contentPadding)
        DynamicTile.PHONE -> PhoneTileScreen(viewModel, contentPadding)
        DynamicTile.TIMER -> TimerTileScreen(viewModel, contentPadding)
    }
}

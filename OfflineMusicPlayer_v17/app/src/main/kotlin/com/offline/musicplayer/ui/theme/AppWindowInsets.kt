package com.offline.musicplayer.ui.theme

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable

/**
 * Centralized Edge-to-Edge WindowInsets architecture for the application.
 *
 * Ownership model (prevents duplicate insets and system bar overlap across Android 10-16):
 * 1. Root Scaffold (MusicAppRoot) uses [rootScaffold] (zero insets) and calls
 *    Modifier.consumeWindowInsets(innerPadding) on its NavHost container.
 *    - Top status bar inset is NOT applied by the root Scaffold; each destination owns its own
 *      header via [topBar] (applied once).
 *    - When MiniPlayerBar is visible, MiniPlayerBar consumes bottom navigation bar insets inside
 *      its Surface via [miniPlayer]. Root Scaffold propagates MiniPlayerBar's measured height
 *      through consumeWindowInsets(innerPadding), automatically reducing child Scaffolds'
 *      bottom inset to 0.dp so lists sit flush above the MiniPlayer.
 *    - When MiniPlayerBar is hidden, root innerPadding is 0.dp, so each screen's Scaffold applies
 *      [screenContent] once at the bottom and horizontal cutouts.
 */
object AppWindowInsets {

    val rootScaffold: WindowInsets = WindowInsets(0, 0, 0, 0)

    val topBar: WindowInsets
        @Composable
        get() = WindowInsets.systemBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

    val screenContent: WindowInsets
        @Composable
        get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

    val miniPlayer: WindowInsets
        @Composable
        get() = WindowInsets.navigationBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
}

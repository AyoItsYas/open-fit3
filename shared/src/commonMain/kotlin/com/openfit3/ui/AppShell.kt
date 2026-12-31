package com.openfit3.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.openfit3.band.BandQuickTile
import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.bluetooth.Fit3ControllerState
import com.openfit3.health.HealthRepository
import com.openfit3.health.HealthSummary
import com.openfit3.ui.format.formatTimeOfDay
import kotlinx.coroutines.launch
import com.openfit3.ui.screens.HealthScreen
import com.openfit3.ui.screens.HomeScreen

private enum class ShellPage(
    val label: String,
    val icon: ImageVector,
) {
    Home("Home", Icons.Default.Home),
    Health("Health", Icons.Default.Favorite),
}

/** Scroll distance required before the bottom bar toggles visibility. */
private val BottomBarScrollThreshold = 24.dp

@Composable
fun AppShell(
    onOpenSettings: () -> Unit,
    onOpenDebug: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenBandSettings: () -> Unit,
    quickTiles: List<BandQuickTile> = BandQuickTile.DEFAULT_QUICK_TILES,
    notificationSettings: NotificationSyncSettings = NotificationSyncSettings(),
    onQuickTilesChange: (List<BandQuickTile>) -> Unit = {},
    onToggleQuickTile: (BandQuickTile) -> Unit = {},
    onReconnect: () -> Unit = {},
    initialPage: Int = 0,
    onPageChanged: (Int) -> Unit = {},
    stickyBottomBar: Boolean = true,
    state: Fit3ControllerState = Fit3ControllerState(),
    activeProfileName: String? = null,
) {
    val pages = ShellPage.entries
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(pages.indices),
        pageCount = { pages.size },
    )
    val coroutineScope = rememberCoroutineScope()
    val navigationState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
    val bottomBarVisible = remember { mutableStateOf(true) }
    val thresholdPx = with(LocalDensity.current) { BottomBarScrollThreshold.toPx() }
    val healthSummary by produceState<HealthSummary?>(
        initialValue = HealthRepository.cachedTodaySummary(),
    ) {
        suspend fun refresh(forceRefresh: Boolean) {
            value = try {
                HealthRepository.loadToday(
                    forceRefresh = forceRefresh,
                    timeFormatter = ::formatTimeOfDay,
                )
            } catch (_: Throwable) {
                HealthSummary()
            }
        }
        refresh(forceRefresh = false)
        HealthRepository.updates.collect {
            refresh(forceRefresh = true)
        }
    }

    val nestedScrollConnection = remember(thresholdPx, stickyBottomBar) {
        var accumulatedScroll = 0f
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (stickyBottomBar) return Offset.Zero
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val delta = available.y
                if (delta == 0f) return Offset.Zero
                if (delta > 0f && accumulatedScroll < 0f) accumulatedScroll = 0f
                if (delta < 0f && accumulatedScroll > 0f) accumulatedScroll = 0f
                accumulatedScroll += delta
                when {
                    accumulatedScroll > thresholdPx -> {
                        // Positive delta scrolls content down, so hide the bar.
                        bottomBarVisible.value = false
                        accumulatedScroll = 0f
                    }
                    accumulatedScroll < -thresholdPx -> {
                        // Negative delta scrolls content up, so reveal the bar.
                        bottomBarVisible.value = true
                        accumulatedScroll = 0f
                    }
                }
                return Offset.Zero
            }
        }
    }

    fun selectPage(page: ShellPage) {
        coroutineScope.launch {
            pagerState.animateScrollToPage(page.ordinal)
        }
    }

    LaunchedEffect(pagerState.currentPage) {
        bottomBarVisible.value = true
        onPageChanged(pagerState.currentPage)
    }

    LaunchedEffect(stickyBottomBar) {
        if (stickyBottomBar) bottomBarVisible.value = true
    }

    NavigationBackHandler(
        state = navigationState,
        isBackEnabled = pagerState.currentPage != ShellPage.Home.ordinal,
        onBackCompleted = {
            coroutineScope.launch {
                pagerState.animateScrollToPage(ShellPage.Home.ordinal)
            }
        },
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            AnimatedVisibility(
                visible = bottomBarVisible.value,
                enter = slideInVertically { height -> height } +
                    expandVertically(expandFrom = Alignment.Bottom),
                exit = slideOutVertically { height -> height } +
                    shrinkVertically(shrinkTowards = Alignment.Bottom),
            ) {
                AppBottomBar(
                    selectedPage = pagerState.currentPage,
                    onSelect = { index -> selectPage(pages[index]) },
                )
            }
        },
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) { pageIndex ->
            when (pages[pageIndex]) {
                ShellPage.Home -> HomeScreen(
                    onOpenSettings = onOpenSettings,
                    onOpenDebug = onOpenDebug,
                    onOpenBandSettings = onOpenBandSettings,
                    quickTiles = quickTiles,
                    notificationSettings = notificationSettings,
                    onQuickTilesChange = onQuickTilesChange,
                    onToggleQuickTile = onToggleQuickTile,
                    onReconnect = onReconnect,
                    state = state,
                    activeProfileName = activeProfileName,
                )

                ShellPage.Health -> HealthScreen(
                    summary = healthSummary,
                    onOpenSleep = onOpenSleep,
                )
            }
        }
    }
}

@Composable
private fun AppBottomBar(
    selectedPage: Int,
    onSelect: (Int) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .navigationBarsPadding(),
    ) {
        NavigationBar(
            modifier = Modifier.height(64.dp),
            windowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = Color.Transparent,
            tonalElevation = 0.dp,
        ) {
            ShellPage.entries.forEach { page ->
                NavigationBarItem(
                    selected = page.ordinal == selectedPage,
                    onClick = { onSelect(page.ordinal) },
                    icon = {
                        Icon(
                            imageVector = page.icon,
                            contentDescription = page.label,
                        )
                    },
                    label = null,
                    alwaysShowLabel = false,
                )
            }
        }
    }
}

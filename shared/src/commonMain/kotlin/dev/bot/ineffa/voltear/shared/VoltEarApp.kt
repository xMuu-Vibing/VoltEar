package dev.bot.ineffa.voltear.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.ui.AboutScreen
import dev.bot.ineffa.voltear.shared.ui.BatteryCodeToolScreen
import dev.bot.ineffa.voltear.shared.ui.DebugScreen
import dev.bot.ineffa.voltear.shared.ui.DetailPage
import dev.bot.ineffa.voltear.shared.ui.DeviceScreen
import dev.bot.ineffa.voltear.shared.ui.FrameInspectorScreen
import dev.bot.ineffa.voltear.shared.ui.HistoryScreen
import dev.bot.ineffa.voltear.shared.ui.LicenseScreen
import dev.bot.ineffa.voltear.shared.ui.LogScreen
import dev.bot.ineffa.voltear.shared.ui.RootPage
import dev.bot.ineffa.voltear.shared.ui.SharedUiState
import dev.bot.ineffa.voltear.shared.ui.SnapshotDetailScreen
import dev.bot.ineffa.voltear.shared.ui.SupportedDevicesScreen
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ErrorCorrection
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@Composable
fun VoltEarApp(
    transport: MidiTransport,
    platform: PlatformServices = NoOpPlatformServices,
    appActive: Boolean = true,
    usbAttachSignal: Int = 0,
) {
    val state = remember(transport, platform) { SharedUiState(transport, platform) }

    LaunchedEffect(state) { state.start() }
    LaunchedEffect(state, appActive) { state.setActive(appActive) }
    LaunchedEffect(state, usbAttachSignal) {
        if (usbAttachSignal > 0) state.onUsbDeviceAttached()
    }
    DisposableEffect(state) { onDispose { state.dispose() } }

    PlatformBackHandler(
        enabled = state.detailPage != null || state.historySelecting || state.rootPage != RootPage.DEVICE,
    ) {
        state.navigateBack()
    }

    MiuixTheme(controller = remember { ThemeController() }) {
        Scaffold { _ ->
            val surface = MiuixTheme.colorScheme.surface
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(surface),
            ) {
                val wideLayout = maxWidth >= 720.dp
                val showBottomNav = !wideLayout &&
                    state.detailPage == null &&
                    !(state.rootPage == RootPage.HISTORY && state.historySelecting)

                if (wideLayout) {
                    Row(Modifier.fillMaxSize()) {
                        SideNavigation(state)
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(1f)
                                .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.End)),
                        ) {
                            PageContent(state, hasBottomBar = false)
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize()) {
                        PageContent(state, hasBottomBar = showBottomNav)
                        if (showBottomNav) {
                            BottomNavigation(state)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageContent(state: SharedUiState, hasBottomBar: Boolean) {
    when (state.detailPage) {
        DetailPage.LOGS -> LogScreen(state) { state.navigateBack() }
        DetailPage.BATTERY_DECODER -> BatteryCodeToolScreen(state) { state.navigateBack() }
        DetailPage.FRAME_INSPECTOR -> FrameInspectorScreen(state) { state.navigateBack() }
        DetailPage.LICENSES -> LicenseScreen { state.navigateBack() }
        DetailPage.SUPPORTED_DEVICES -> SupportedDevicesScreen { state.navigateBack() }
        DetailPage.SNAPSHOT_DETAIL -> SnapshotDetailScreen(state) { state.navigateBack() }
        null -> when (state.rootPage) {
            RootPage.DEVICE -> DeviceScreen(state, hasBottomBar = hasBottomBar)
            RootPage.HISTORY -> HistoryScreen(state, hasBottomBar = hasBottomBar)
            RootPage.DEBUG -> DebugScreen(state, hasBottomBar = hasBottomBar)
            RootPage.ABOUT -> AboutScreen(state, hasBottomBar = hasBottomBar)
        }
    }
}

@Composable
private fun SideNavigation(state: SharedUiState) {
    val railShape = RoundedCornerShape(28.dp)
    val railOutline = MiuixTheme.colorScheme.outline
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .windowInsetsPadding(
                WindowInsets.systemBars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start),
            )
            .width(264.dp)
            .padding(start = 24.dp, top = 24.dp, end = 0.dp, bottom = 24.dp)
            .shadow(8.dp, railShape, clip = false),
    ) {
        NavigationRail(
            modifier = Modifier
                .fillMaxSize()
                .clip(railShape)
                .border(1.dp, railOutline, railShape),
            expanded = true,
            expandedWidth = 240.dp,
            defaultWindowInsetsPadding = false,
            showDivider = false,
        ) {
            NavigationRailItem(
                selected = state.rootPage == RootPage.DEVICE,
                onClick = { state.selectRootPage(RootPage.DEVICE) },
                icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                label = "设备",
            )
            NavigationRailItem(
                selected = state.rootPage == RootPage.HISTORY,
                onClick = { state.selectRootPage(RootPage.HISTORY) },
                icon = MiuixIcons.Symbol.Playlist.toImageVector(),
                label = "历史",
            )
            NavigationRailItem(
                selected = state.rootPage == RootPage.DEBUG,
                onClick = { state.selectRootPage(RootPage.DEBUG) },
                icon = MiuixIcons.Symbol.ErrorCorrection.toImageVector(),
                label = "调试",
            )
            NavigationRailItem(
                selected = state.rootPage == RootPage.ABOUT,
                onClick = { state.selectRootPage(RootPage.ABOUT) },
                icon = MiuixIcons.Symbol.Info.toImageVector(),
                label = "关于",
            )
        }
    }
}

@Composable
private fun BottomNavigation(state: SharedUiState) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Bottom,
    ) {
        // FloatingNavigationBar 内部已处理 26dp + 导航栏底部安全区，外层不重复添加 padding。
        FloatingNavigationBar(
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FloatingNavigationBarItem(
                selected = state.rootPage == RootPage.DEVICE,
                onClick = { state.selectRootPage(RootPage.DEVICE) },
                icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                label = "设备",
            )
            FloatingNavigationBarItem(
                selected = state.rootPage == RootPage.HISTORY,
                onClick = { state.selectRootPage(RootPage.HISTORY) },
                icon = MiuixIcons.Symbol.Playlist.toImageVector(),
                label = "历史",
            )
            FloatingNavigationBarItem(
                selected = state.rootPage == RootPage.DEBUG,
                onClick = { state.selectRootPage(RootPage.DEBUG) },
                icon = MiuixIcons.Symbol.ErrorCorrection.toImageVector(),
                label = "调试",
            )
            FloatingNavigationBarItem(
                selected = state.rootPage == RootPage.ABOUT,
                onClick = { state.selectRootPage(RootPage.ABOUT) },
                icon = MiuixIcons.Symbol.Info.toImageVector(),
                label = "关于",
            )
        }
    }
}

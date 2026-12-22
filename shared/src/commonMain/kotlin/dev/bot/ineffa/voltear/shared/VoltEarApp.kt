package dev.bot.ineffa.voltear.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.basic.NavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.ErrorCorrection
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import dev.bot.ineffa.voltear.shared.ui.DebugScreen
import dev.bot.ineffa.voltear.shared.ui.AboutScreen
import dev.bot.ineffa.voltear.shared.ui.DetailPage
import dev.bot.ineffa.voltear.shared.ui.DeviceScreen
import dev.bot.ineffa.voltear.shared.ui.HistoryScreen
import dev.bot.ineffa.voltear.shared.ui.LicenseScreen
import dev.bot.ineffa.voltear.shared.ui.LogScreen
import dev.bot.ineffa.voltear.shared.ui.RootPage
import dev.bot.ineffa.voltear.shared.ui.SharedUiState
import dev.bot.ineffa.voltear.shared.ui.SupportedDevicesScreen

@Composable
fun VoltEarApp(transport: MidiTransport, appVersion: String = "未知") {
    val state = remember(transport, appVersion) { SharedUiState(transport, appVersion) }
    DisposableEffect(state) { onDispose { state.dispose() } }

    MiuixTheme(controller = remember { ThemeController() }) {
        Scaffold(contentWindowInsets = WindowInsets(0)) { _ ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wideLayout = maxWidth >= 720.dp
                if (wideLayout) {
                    Row(Modifier.fillMaxSize()) {
                        SideNavigation(state)
                        Box(Modifier.fillMaxHeight().weight(1f)) {
                            PageContent(state)
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize()) {
                        PageContent(state)
                        if (state.detailPage == null) {
                            BottomNavigation(state)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageContent(state: SharedUiState) {
    when (state.detailPage) {
        DetailPage.LOGS -> LogScreen(state) { state.detailPage = null }
        DetailPage.LICENSES -> LicenseScreen { state.detailPage = null }
        DetailPage.SUPPORTED_DEVICES -> SupportedDevicesScreen { state.detailPage = null }
        null -> when (state.rootPage) {
            RootPage.DEVICE -> DeviceScreen(state)
            RootPage.HISTORY -> HistoryScreen(state)
            RootPage.DEBUG -> DebugScreen(state)
            RootPage.ABOUT -> AboutScreen(state)
        }
    }
}

@Composable
private fun SideNavigation(state: SharedUiState) {
    val railShape = RoundedCornerShape(28.dp)
    val railOutline = MiuixTheme.colorScheme.outline
    Box(
        Modifier
            .fillMaxHeight()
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
                onClick = { state.rootPage = RootPage.DEVICE },
                icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                label = "设备",
            )
            NavigationRailItem(
                selected = state.rootPage == RootPage.HISTORY,
                onClick = { state.rootPage = RootPage.HISTORY },
                icon = MiuixIcons.Symbol.Playlist.toImageVector(),
                label = "历史",
            )
            NavigationRailItem(
                selected = state.rootPage == RootPage.DEBUG,
                onClick = { state.rootPage = RootPage.DEBUG },
                icon = MiuixIcons.Symbol.ErrorCorrection.toImageVector(),
                label = "调试",
            )
            NavigationRailItem(
                selected = state.rootPage == RootPage.ABOUT,
                onClick = { state.rootPage = RootPage.ABOUT },
                icon = MiuixIcons.Symbol.Info.toImageVector(),
                label = "关于",
            )
        }
    }
}

@Composable
private fun BottomNavigation(state: SharedUiState) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomCenter) {
            FloatingNavigationBar {
                FloatingNavigationBarItem(
                    selected = state.rootPage == RootPage.DEVICE,
                    onClick = { state.rootPage = RootPage.DEVICE },
                    icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                    label = "设备",
                )
                FloatingNavigationBarItem(
                    selected = state.rootPage == RootPage.HISTORY,
                    onClick = { state.rootPage = RootPage.HISTORY },
                    icon = MiuixIcons.Symbol.Playlist.toImageVector(),
                    label = "历史",
                )
                FloatingNavigationBarItem(
                    selected = state.rootPage == RootPage.DEBUG,
                    onClick = { state.rootPage = RootPage.DEBUG },
                    icon = MiuixIcons.Symbol.ErrorCorrection.toImageVector(),
                    label = "调试",
                )
                FloatingNavigationBarItem(
                    selected = state.rootPage == RootPage.ABOUT,
                    onClick = { state.rootPage = RootPage.ABOUT },
                    icon = MiuixIcons.Symbol.Info.toImageVector(),
                    label = "关于",
                )
            }
        }
    }
}

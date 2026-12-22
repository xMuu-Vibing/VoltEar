package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.runtime.Composable

@Composable
fun DebugScreen(
    state: SharedUiState,
    hasBottomBar: Boolean = true,
) {
    LogPageContent(
        state = state,
        title = "调试",
        onBack = null,
        hasBottomBar = hasBottomBar,
    )
}

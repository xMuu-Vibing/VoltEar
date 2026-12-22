package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun DebugScreen(state: SharedUiState) {
    AppPage("调试") {
        SectionTitle("日志")
        SettingsCard {
            SettingsRow("查看日志", "共 ${state.logs.size} 行") { state.detailPage = DetailPage.LOGS }
            SettingsRow("清空日志", "当前 ${state.logs.size} 行") { state.logs.clear() }
        }
        Spacer(Modifier.height(120.dp))
    }
}

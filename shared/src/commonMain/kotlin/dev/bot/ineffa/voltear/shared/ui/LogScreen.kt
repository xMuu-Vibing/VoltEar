package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text

@Composable
fun LogScreen(state: SharedUiState, onBack: () -> Unit) {
    AppPage("日志", onBack) {
        if (state.logs.isEmpty()) {
            Text("暂无日志")
        } else {
            state.logs.forEach { line -> Text(line) }
        }
        Spacer(Modifier.height(80.dp))
    }
}

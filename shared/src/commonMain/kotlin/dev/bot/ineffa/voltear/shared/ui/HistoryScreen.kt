package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Text

@Composable
fun HistoryScreen(state: SharedUiState) {
    AppPage("历史") {
        if (state.snapshots.isEmpty()) {
            Text("还没有连接快照")
            Text("连接设备并完成查询后，快照会显示在这里")
        } else {
            state.snapshots.forEach { snapshot ->
                SettingsCard {
                    BasicComponent(
                        title = snapshot.title,
                        summary = "${snapshot.model} · ${snapshot.voltage} · ${snapshot.soc}%",
                        onClick = {},
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(120.dp))
    }
}

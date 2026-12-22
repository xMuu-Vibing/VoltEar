package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol

@Composable
fun DebugScreen(
    state: SharedUiState,
    hasBottomBar: Boolean = true,
) {
    var actionMessage by remember { mutableStateOf("") }

    AppPage(
        title = "调试",
        bottomPadding = if (hasBottomBar) 104.dp else 32.dp,
    ) {
        GroupTitle("帮助")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            SettingsRow(
                title = "支持的设备",
                summary = "${PbProtocol.SUPPORTED_PRODUCT_IDS.size} 个已知型号",
                onClick = { state.openDetail(DetailPage.SUPPORTED_DEVICES) },
            )
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("日志")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            SettingsRow(
                title = "查看日志",
                summary = "共 ${state.logs.size} 行",
                onClick = { state.openDetail(DetailPage.LOGS) },
            )
            SettingsRow(
                title = "导出日志",
                summary = actionMessage.ifEmpty { "导出日志与历史快照" },
                onClick = { actionMessage = state.exportLogs() },
            )
            SettingsRow(
                title = "清空日志",
                summary = "当前 ${state.logs.size} 行",
                onClick = {
                    state.clearLogs()
                    actionMessage = "已清空"
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("关于")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            SettingsRow(
                title = "关于 VoltEar",
                summary = "版本信息、开源许可与协议来源",
                onClick = { state.selectRootPage(RootPage.ABOUT) },
            )
        }
    }
}

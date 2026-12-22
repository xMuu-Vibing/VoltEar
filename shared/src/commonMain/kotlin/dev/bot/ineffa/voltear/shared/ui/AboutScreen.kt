package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.AppInfo
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol

@Composable
fun AboutScreen(
    state: SharedUiState,
    hasBottomBar: Boolean = true,
) {
    AppPage(
        title = "关于",
        bottomPadding = if (hasBottomBar) 104.dp else 32.dp,
    ) {
        GroupTitle("App 版本信息")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            ValueLine("应用", "VoltEar")
            ValueLine("版本", AppInfo.VERSION_LABEL)
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("开源许可")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            SettingsRow(
                title = "第三方许可",
                summary = "查看核心依赖与许可正文",
                onClick = { state.openDetail(DetailPage.LICENSES) },
            )
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("设备支持")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            SettingsRow(
                title = "支持的设备",
                summary = "${PbProtocol.SUPPORTED_PRODUCT_IDS.size} 个已知型号",
                onClick = { state.openDetail(DetailPage.SUPPORTED_DEVICES) },
            )
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("协议来源")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            ValueLine("官方来源", "CUKTECH 官方调试页")
            SettingsRow("网址", "https://cuktech.com.cn/powerbank_support.html")
            ValueLine("同步日期", "2026-12-22")
        }
    }
}

package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.AppInfo
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol

private const val OFFICIAL_PROTOCOL_URL = "https://cuktech.com.cn/powerbank_support.html"

@Composable
fun AboutScreen(
    state: SharedUiState,
    hasBottomBar: Boolean = true,
) {
    val uriHandler = LocalUriHandler.current

    AppPage(
        title = "关于",
        bottomPadding = if (hasBottomBar) 104.dp else 32.dp,
    ) {
        GroupTitle("设备支持")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            SettingsRow(
                title = "支持的设备",
                summary = "${PbProtocol.SUPPORTED_PRODUCT_IDS.size} 个已知型号",
                endActions = { SettingsChevron("查看支持的设备") },
                onClick = { state.openDetail(DetailPage.SUPPORTED_DEVICES) },
            )
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("协议来源")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            SettingsRow(
                title = "CUKTECH 官方调试页",
                summary = OFFICIAL_PROTOCOL_URL,
                endActions = { SettingsChevron("打开官方调试页") },
                onClick = { runCatching { uriHandler.openUri(OFFICIAL_PROTOCOL_URL) } },
            )
            ValueLine("同步日期", "2026-12-22")
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("应用版本")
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
                endActions = { SettingsChevron("查看第三方许可") },
                onClick = { state.openDetail(DetailPage.LICENSES) },
            )
        }
    }
}

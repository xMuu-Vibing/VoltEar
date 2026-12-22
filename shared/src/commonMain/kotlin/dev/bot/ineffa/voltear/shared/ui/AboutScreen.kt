package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.AppInfo
import top.yukonga.miuix.kmp.basic.Text

@Composable
fun AboutScreen(state: SharedUiState) {
    AppPage("关于") {
        Text("VoltEar")
        Text("App 版本：${AppInfo.VERSION_LABEL}")

        SectionTitle("开源许可")
        SettingsCard {
            SettingsRow("第三方许可", "查看依赖许可") { state.detailPage = DetailPage.LICENSES }
        }

        SectionTitle("协议来源")
        SettingsCard {
            SettingsRow("官方来源", "CUKTECH 官方调试页")
            SettingsRow("网址", "https://cuktech.com.cn/powerbank_support.html")
            SettingsRow("同步日期", "2026-12-22")
        }

        Spacer(Modifier.height(120.dp))
    }
}

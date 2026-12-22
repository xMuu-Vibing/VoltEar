package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.AppInfo
import dev.bot.ineffa.voltear.shared.LicenseTexts
import dev.bot.ineffa.voltear.shared.PlatformBackHandler
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class LicenseEntry(
    val name: String,
    val version: String,
    val license: String,
)

private val coreLicenses = listOf(
    LicenseEntry("Kotlin Stdlib", AppInfo.KOTLIN_VERSION, "Apache-2.0"),
    LicenseEntry("Compose Multiplatform", AppInfo.COMPOSE_VERSION, "Apache-2.0"),
    LicenseEntry("Miuix UI", AppInfo.MIUIX_VERSION, "Apache-2.0"),
    LicenseEntry("Miuix Icons Symbol", AppInfo.MIUIX_VERSION, "Apache-2.0"),
    LicenseEntry("Kotlinx Coroutines", AppInfo.COROUTINES_VERSION, "Apache-2.0"),
    LicenseEntry("Kotlinx Datetime", AppInfo.DATETIME_VERSION, "Apache-2.0"),
)

@Composable
fun LicenseScreen(onBack: () -> Unit) {
    var activeLicense by remember { mutableStateOf<String?>(null) }

    PlatformBackHandler(enabled = activeLicense != null) {
        activeLicense = null
    }

    val currentLicense = activeLicense
    if (currentLicense != null) {
        LicenseDetailScreen(
            licenseId = currentLicense,
            onClose = { activeLicense = null },
        )
        return
    }

    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles

    AppPage(
        title = "第三方许可",
        onBack = onBack,
        bottomPadding = 32.dp,
    ) {
        GroupTitle("本项目")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            ValueLine("VoltEar", "Apache-2.0")
            SettingsRow(
                title = "Apache License 2.0",
                summary = "查看完整许可证正文",
                endActions = { SettingsChevron("查看全文") },
                onClick = { activeLicense = "Apache-2.0" },
            )
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("核心依赖 · 共 ${coreLicenses.size} 项")
        Spacer(Modifier.height(8.dp))
        SettingsCard {
            coreLicenses.forEach { entry ->
                ValueLine(
                    label = entry.name,
                    value = entry.license,
                    summary = "v${entry.version}",
                )
            }
        }
        Text(
            text = "所有核心依赖均为 Apache-2.0，版本号与构建配置同步",
            fontSize = ts.footnote2.fontSize,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp),
        )
    }
}

@Composable
private fun LicenseDetailScreen(
    licenseId: String,
    onClose: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val title = when (licenseId) {
        "Apache-2.0" -> "Apache License 2.0"
        "MIT" -> "MIT License"
        else -> "许可证正文"
    }
    val body = remember(licenseId) { LicenseTexts.textOf(licenseId) }

    AppPage(
        title = title,
        onBack = onClose,
        bottomPadding = 32.dp,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(14.dp),
        ) {
            SelectionContainer {
                Text(
                    text = body,
                    fontSize = ts.footnote2.fontSize,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}

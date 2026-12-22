package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.AppInfo
import dev.bot.ineffa.voltear.shared.LicenseTexts
import dev.bot.ineffa.voltear.shared.PlatformBackHandler
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.toImageVector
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

    AppLazyPage(
        title = "第三方许可",
        onBack = onBack,
        bottomPadding = 32.dp,
    ) {
        item(key = "summary") {
            Text(
                text = "共 ${coreLicenses.size} 项跨平台核心依赖（版本号与构建配置同步）",
                fontSize = ts.footnote1.fontSize,
                color = colors.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
            )
        }

        item(key = "fulltext") {
            SettingsCard {
                SettingsRow(
                    title = "Apache License 2.0",
                    summary = "查看全文",
                    endActions = {
                        Icon(
                            imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                            contentDescription = "查看全文",
                            modifier = Modifier.size(16.dp),
                            tint = colors.onSurfaceVariantSummary,
                        )
                    },
                    onClick = { activeLicense = "Apache-2.0" },
                )
                SettingsRow(
                    title = "MIT License",
                    summary = "查看全文",
                    endActions = {
                        Icon(
                            imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                            contentDescription = "查看全文",
                            modifier = Modifier.size(16.dp),
                            tint = colors.onSurfaceVariantSummary,
                        )
                    },
                    onClick = { activeLicense = "MIT" },
                )
            }
            Spacer(Modifier.height(16.dp))
            GroupTitle("核心依赖")
            Spacer(Modifier.height(8.dp))
        }

        items(
            items = coreLicenses,
            key = { it.name },
        ) { entry ->
            SettingsCard {
                SettingsRow(
                    title = entry.name,
                    summary = "v${entry.version} · ${entry.license}",
                )
            }
            Spacer(Modifier.height(8.dp))
        }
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
            Text(
                text = body,
                fontSize = ts.footnote2.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
        }
    }
}

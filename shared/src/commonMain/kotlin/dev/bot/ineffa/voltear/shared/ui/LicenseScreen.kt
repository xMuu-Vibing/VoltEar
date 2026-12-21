package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private data class LicenseEntry(val name: String, val version: String, val license: String)

private val licenses = listOf(
    LicenseEntry("Compose Multiplatform", "1.12.2", "Apache-2.0"),
    LicenseEntry("Miuix", "0.9.4", "Apache-2.0"),
    LicenseEntry("Kotlinx Coroutines", "1.10.2", "Apache-2.0"),
    LicenseEntry("Kotlinx Datetime", "0.7.1", "Apache-2.0"),
)

@Composable
fun LicenseScreen(onBack: () -> Unit) {
    AppPage("第三方许可", onBack) {
        licenses.forEach { entry ->
            SettingsCard {
                SettingsRow(entry.name, "${entry.version} · ${entry.license}")
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(80.dp))
    }
}

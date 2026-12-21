package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import top.yukonga.miuix.kmp.basic.Text

private val knownProducts = listOf(
    0x2140, 0x2150, 0x2141, 0x2142, 0x2151, 0x2102, 0x2146, 0x2147,
    0x2144, 0x2145, 0x2160, 0x2143, 0x2120, 0x2103, 0x2121,
)

@Composable
fun SupportedDevicesScreen(onBack: () -> Unit) {
    AppPage("支持的设备", onBack) {
        Text("已知型号 · 共 ${knownProducts.size} 个")
        Spacer(Modifier.height(8.dp))
        knownProducts.forEach { productId ->
            SettingsCard {
                SettingsRow(PbProtocol.modelName(productId), PbProtocol.productName(productId))
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(80.dp))
    }
}

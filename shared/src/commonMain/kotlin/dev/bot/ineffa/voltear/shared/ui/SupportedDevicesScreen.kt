package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.PlatformBackHandler
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private fun matchesDeviceQuery(productId: Int, query: String): Boolean {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return true
    val hex = (productId and 0xFFFF).toString(16).padStart(4, '0')
    val model = PbProtocol.modelName(productId)
    val name = PbProtocol.productName(productId)
    val haystack = "$model $name $hex 0x$hex".lowercase()
    return trimmed.lowercase().split(' ').filter { it.isNotEmpty() }.all { haystack.contains(it) }
}

@Composable
fun SupportedDevicesScreen(onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val allIds = PbProtocol.SUPPORTED_PRODUCT_IDS
    var query by remember { mutableStateOf("") }
    var sheetPid by remember { mutableStateOf<Int?>(null) }
    var contentPid by remember { mutableStateOf(0) }

    LaunchedEffect(sheetPid) {
        sheetPid?.let { contentPid = it }
    }

    val matched = remember(query, allIds) {
        allIds.filter { matchesDeviceQuery(it, query) }
    }

    PlatformBackHandler(enabled = sheetPid != null) {
        sheetPid = null
    }

    AppLazyPage(
        title = "支持的设备",
        onBack = onBack,
        bottomPadding = 32.dp,
    ) {
        item(key = "search") {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                label = "搜索型号、产品名或 0x 编号",
                singleLine = true,
            )
            Spacer(Modifier.height(12.dp))
            GroupTitle("已知型号 · 共 ${matched.size} / ${allIds.size}")
            Spacer(Modifier.height(8.dp))
        }

        if (matched.isEmpty()) {
            item(key = "empty") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Text(
                        text = "没有匹配的型号。换个关键词试试，也可以直接输入产品 ID 后四位。",
                        fontSize = ts.footnote1.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            items(
                items = matched,
                key = { it },
            ) { productId ->
                SettingsCard {
                    SettingsRow(
                        title = PbProtocol.modelName(productId),
                        summary = "${PbProtocol.productName(productId)} · ${formatProductIdHex(productId)}",
                        endActions = {
                            Icon(
                                imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                                contentDescription = "查看设备信息",
                                modifier = Modifier.size(16.dp),
                                tint = colors.onSurfaceVariantSummary,
                            )
                        },
                        onClick = { sheetPid = productId },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    OverlayBottomSheet(
        show = sheetPid != null,
        title = "设备信息",
        onDismissRequest = { sheetPid = null },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            ) {
                InfoBlock("型号名", PbProtocol.modelName(contentPid))
                Spacer(Modifier.height(12.dp))
                InfoBlock("商品名", PbProtocol.productName(contentPid))
                Spacer(Modifier.height(12.dp))
                InfoBlock("产品 ID", formatProductIdHex(contentPid))
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(colors.onSurfaceVariantSummary.copy(alpha = 0.18f)),
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "进入读取模式",
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "连续按 5 次设备按键",
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurface,
                )
            }
        }
    }
}

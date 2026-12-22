package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun LogScreen(
    state: SharedUiState,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    var feedback by remember { mutableStateOf("") }

    AppLazyPage(
        title = "日志",
        subtitle = "共 ${state.logs.size} 行",
        onBack = onBack,
        bottomPadding = 32.dp,
        actions = {
            IconButton(onClick = { feedback = state.exportLogs() }) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Share.toImageVector(),
                    contentDescription = "导出日志",
                    tint = colors.onSurface,
                )
            }
            IconButton(onClick = {
                state.clearLogs()
                feedback = "已清空"
            }) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                    contentDescription = "清空日志",
                    tint = colors.onSurface,
                )
            }
        },
    ) {
        if (feedback.isNotEmpty()) {
            item(key = "feedback") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 14.dp,
                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = feedback,
                        fontSize = ts.footnote1.fontSize,
                        color = colors.primary,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        if (state.logs.isEmpty()) {
            item(key = "empty") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Text(
                        text = "暂无日志",
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            items(
                items = state.logs,
                key = { it.id },
            ) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = entry.time,
                        fontSize = ts.footnote2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.width(64.dp),
                    )
                    Text(
                        text = entry.message,
                        fontSize = ts.footnote1.fontSize,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ArrowDown
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.SearchBoxClear
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun isErrorLogMessage(message: String): Boolean {
    val lower = message.lowercase()
    if (lower.contains("失败") ||
        lower.contains("无响应") ||
        lower.contains("无应答") ||
        lower.contains("超时") ||
        lower.contains("断开") ||
        lower.contains("丢弃") ||
        lower.contains("crc") ||
        lower.contains("状态不明") ||
        lower.contains("error") ||
        lower.contains("fail")
    ) {
        return true
    }
    // 避免把正常的「异常记录 · 无记录 / 读取结束」误判为通信错误
    return lower.contains("异常") && !lower.contains("异常记录")
}

internal fun filterLogs(
    logs: List<LogEntry>,
    query: String,
    errorsOnly: Boolean,
): List<LogEntry> {
    val tokens = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    return logs.filter { entry ->
        if (errorsOnly && !isErrorLogMessage(entry.message)) return@filter false
        if (tokens.isEmpty()) return@filter true
        val hay = "${entry.time} ${entry.message}".lowercase()
        tokens.all { hay.contains(it) }
    }
}

@Composable
fun LogScreen(
    state: SharedUiState,
    onBack: () -> Unit,
) {
    LogPageContent(
        state = state,
        title = "日志",
        onBack = onBack,
        hasBottomBar = false,
    )
}

@Composable
internal fun LogPageContent(
    state: SharedUiState,
    title: String,
    onBack: (() -> Unit)?,
    hasBottomBar: Boolean,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val queryState = rememberTextFieldState()
    var errorsOnly by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    var confirmingClear by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var initialScrolled by remember { mutableStateOf(false) }

    val allLogs = state.logs.toList()
    val errorCount = allLogs.count { isErrorLogMessage(it.message) }
    val query = queryState.text.toString()
    val filtered = filterLogs(allLogs, query, errorsOnly)

    val isAtBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total <= 1) true
            else (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= total - 2
        }
    }

    LaunchedEffect(feedback) {
        if (feedback.isNotEmpty()) {
            delay(2500L)
            feedback = ""
        }
    }

    LaunchedEffect(filtered.isNotEmpty()) {
        if (!initialScrolled && filtered.isNotEmpty()) {
            listState.scrollToItem(filtered.lastIndex)
            initialScrolled = true
        }
    }

    val latestId = filtered.lastOrNull()?.id
    LaunchedEffect(latestId) {
        if (initialScrolled && latestId != null && isAtBottom && filtered.isNotEmpty()) {
            listState.animateScrollToItem(filtered.lastIndex)
        }
    }

    AppLazyPage(
        title = title,
        subtitle = if (errorsOnly || query.isNotBlank()) {
            "匹配 ${filtered.size} / 共 ${allLogs.size} 行"
        } else {
            "共 ${allLogs.size} 行"
        },
        onBack = onBack,
        listState = listState,
        bottomPadding = when {
            filtered.isNotEmpty() -> if (hasBottomBar) 160.dp else 88.dp
            hasBottomBar -> 104.dp
            else -> 32.dp
        },
        actions = {
            IconButton(onClick = { feedback = state.exportLogs() }) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Share.toImageVector(),
                    contentDescription = "导出日志",
                    tint = colors.onSurface,
                )
            }
            IconButton(
                enabled = allLogs.isNotEmpty(),
                onClick = {
                    if (allLogs.isNotEmpty()) confirmingClear = true
                },
            ) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                    contentDescription = "清空日志",
                    tint = if (allLogs.isNotEmpty()) {
                        colors.onSurface
                    } else {
                        colors.onSurfaceVariantSummary.copy(alpha = 0.38f)
                    },
                )
            }
        },
        headerContent = {
            TextField(
                state = queryState,
                modifier = Modifier.fillMaxWidth(),
                label = "过滤关键词或时间",
                lineLimits = TextFieldLineLimits.SingleLine,
                trailingIcon = if (query.isNotEmpty()) {
                    {
                        IconButton(onClick = { queryState.clearText() }) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.SearchBoxClear.toImageVector(),
                                contentDescription = "清空过滤",
                                tint = colors.onSurfaceVariantSummary,
                            )
                        }
                    }
                } else {
                    null
                },
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterPill(
                    label = "全部 (${allLogs.size})",
                    selected = !errorsOnly,
                    onClick = { errorsOnly = false },
                )
                FilterPill(
                    label = "仅错误 ($errorCount)",
                    selected = errorsOnly,
                    onClick = { errorsOnly = true },
                )
            }
            if (feedback.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    showIndication = true,
                    onClick = { feedback = "" },
                ) {
                    Text(
                        text = feedback,
                        fontSize = ts.footnote1.fontSize,
                        color = colors.primary,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        },
        overlayContent = {
            if (filtered.isNotEmpty() && !isAtBottom) {
                FloatingActionButton(
                    onClick = {
                        if (filtered.isNotEmpty()) {
                            scope.launch {
                                listState.animateScrollToItem(filtered.lastIndex)
                            }
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(
                            end = 16.dp,
                            bottom = if (hasBottomBar) 100.dp else 20.dp,
                        ),
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.ArrowDown.toImageVector(),
                        contentDescription = "回到底部",
                        tint = colors.onPrimary,
                    )
                }
            }
        },
    ) {
        if (allLogs.isEmpty()) {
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
        } else if (filtered.isEmpty()) {
            item(key = "empty-filtered") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(16.dp),
                ) {
                    Text(
                        text = "没有匹配的日志",
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        } else {
            items(
                items = filtered,
                key = { it.id },
            ) { entry ->
                val isError = isErrorLogMessage(entry.message)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { feedback = state.copyLogEntry(entry) }
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = entry.time,
                        fontSize = ts.footnote2.fontSize,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Text(
                        text = entry.message,
                        fontSize = ts.footnote1.fontSize,
                        color = if (isError) colors.error else colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    ConfirmDialog(
        show = confirmingClear,
        title = "清空全部日志？",
        summary = "当前共 ${allLogs.size} 行，清空后无法恢复。",
        confirmText = "清空",
        onConfirm = {
            confirmingClear = false
            state.clearLogs()
            feedback = "已清空"
        },
        onDismiss = { confirmingClear = false },
    )
}

@Composable
private fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val container = if (selected) colors.primary else colors.secondaryContainer
    val content = if (selected) colors.onPrimary else colors.onSecondaryContainer
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            fontSize = ts.footnote2.fontSize,
            color = content,
            maxLines = 1,
            softWrap = false,
        )
    }
}

package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.PlatformBackHandler
import dev.bot.ineffa.voltear.shared.protocol.CommandResult
import dev.bot.ineffa.voltear.shared.protocol.CrcPolicy
import dev.bot.ineffa.voltear.shared.protocol.DebugProtocolTools
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import dev.bot.ineffa.voltear.shared.protocol.ProtocolSession
import dev.bot.ineffa.voltear.shared.protocol.TransportMode
import dev.bot.ineffa.voltear.shared.protocol.TransportModeOverride
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.SearchBoxClear
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class DebugSheet {
    CRC_POLICY,
    TRANSPORT_MODE,
}

private fun crcPolicyLabel(policy: CrcPolicy): String = when (policy) {
    CrcPolicy.COMPAT_STRICT_CRITICAL -> "兼容严格（推荐）"
    CrcPolicy.STRICT -> "严格丢弃"
    CrcPolicy.COMPAT_ALLOW_ALL -> "全部放行"
}

private fun crcPolicySummary(policy: CrcPolicy): String = when (policy) {
    CrcPolicy.COMPAT_STRICT_CRITICAL -> "只读遥测兼容放行并告警；握手/认证/写时间/故障复位拒绝坏帧"
    CrcPolicy.STRICT -> "所有 CRC 校验失败帧一律丢弃"
    CrcPolicy.COMPAT_ALLOW_ALL -> "对齐官网调试页，所有命令仅告警不阻断"
}

@Composable
fun DebugScreen(
    state: SharedUiState,
    hasBottomBar: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val allLogs = state.logs.toList()
    var feedback by remember { mutableStateOf("") }
    var confirmingClear by remember { mutableStateOf(false) }
    var activeSheet by remember { mutableStateOf<DebugSheet?>(null) }
    var shownSheet by remember { mutableStateOf(DebugSheet.CRC_POLICY) }
    var pendingRiskyCommand by remember { mutableStateOf<Pair<Int, ByteArray>?>(null) }

    LaunchedEffect(activeSheet) {
        activeSheet?.let { shownSheet = it }
    }

    LaunchedEffect(feedback) {
        if (feedback.isNotEmpty()) {
            delay(2500L)
            feedback = ""
        }
    }

    PlatformBackHandler(enabled = activeSheet != null) {
        activeSheet = null
    }

    AppPage(
        title = "调试",
        bottomPadding = if (hasBottomBar) 104.dp else 32.dp,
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
    ) {
        if (feedback.isNotEmpty()) {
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
            Spacer(Modifier.height(12.dp))
        }

        SessionDiagnosticsCard(state)

        Spacer(Modifier.height(16.dp))
        LogPreviewSection(
            state = state,
            allLogs = allLogs,
            onFeedback = { feedback = it },
        )

        Spacer(Modifier.height(16.dp))
        CommandTesterSection(
            state = state,
            onRequestRiskySend = { cmd, payload -> pendingRiskyCommand = cmd to payload },
            onFeedback = { feedback = it },
        )

        Spacer(Modifier.height(16.dp))
        ProtocolStrategySection(
            state = state,
            onSelectSheet = { activeSheet = it },
        )

        Spacer(Modifier.height(16.dp))
        OfflineToolsSection(state)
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

    val risky = pendingRiskyCommand
    ConfirmDialog(
        show = risky != null,
        title = if (risky != null) "发送非只读命令 ${formatByteHex(risky.first)}？" else "确认发送命令？",
        summary = if (risky != null) {
            "「${DebugProtocolTools.commandDisplayName(risky.first)}」不在只读白名单内，可能会修改设备状态或返回异常。确认继续发送？"
        } else {
            ""
        },
        confirmText = "仍要发送",
        onConfirm = {
            val pending = pendingRiskyCommand
            pendingRiskyCommand = null
            if (pending != null) {
                state.sendTestCommand(pending.first, pending.second)
            }
        },
        onDismiss = { pendingRiskyCommand = null },
    )

    OverlayBottomSheet(
        show = activeSheet != null,
        title = when (shownSheet) {
            DebugSheet.CRC_POLICY -> "CRC 校验策略"
            DebugSheet.TRANSPORT_MODE -> "通道模式覆写"
        },
        onDismissRequest = { activeSheet = null },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 20.dp),
        ) {
            SettingsCard {
                when (shownSheet) {
                    DebugSheet.CRC_POLICY -> {
                        CrcPolicy.entries.forEach { policy ->
                            val selected = state.crcPolicy == policy
                            SettingsRow(
                                title = crcPolicyLabel(policy),
                                summary = crcPolicySummary(policy),
                                endActions = if (selected) {
                                    { Chip("当前") }
                                } else {
                                    null
                                },
                                onClick = {
                                    state.updateCrcPolicy(policy)
                                    feedback = "已切换为 ${crcPolicyLabel(policy)}"
                                    activeSheet = null
                                },
                            )
                        }
                    }
                    DebugSheet.TRANSPORT_MODE -> {
                        TransportModeOverride.entries.forEach { mode ->
                            val selected = state.transportModeOverride == mode
                            SettingsRow(
                                title = mode.label,
                                summary = mode.summary,
                                endActions = if (selected) {
                                    { Chip("当前") }
                                } else {
                                    null
                                },
                                onClick = {
                                    state.updateTransportModeOverride(mode)
                                    feedback = "已切换为 ${mode.label}（下次连接生效）"
                                    activeSheet = null
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionDiagnosticsCard(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val diag = state.diagnostics
    val authed = state.connectionState == ProtocolSession.State.AUTHED
    val phaseLabel = when {
        authed -> "已认证"
        state.connectionState == ProtocolSession.State.CONNECTED -> "已连接，未认证"
        state.connectionState == ProtocolSession.State.CONNECTING -> "连接中"
        state.manualDisconnectHold -> "已手动断开"
        else -> "未连接"
    }
    val phaseColor = if (state.connectionState != ProtocolSession.State.IDLE) {
        colors.primary
    } else {
        colors.onSurfaceVariantSummary
    }
    val deviceLine = state.fixed?.let { PbProtocol.modelLabel(it.productId) }
        ?: state.connectedDeviceLabel.ifEmpty { "未连接设备" }
    val crcFailValue = if (diag.crcFailCount > 0 && diag.lastCrcFailCmd >= 0) {
        "${diag.crcFailCount} (${formatByteHex(diag.lastCrcFailCmd)})"
    } else {
        "${diag.crcFailCount} 次"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = phaseLabel,
                    fontSize = ts.body2.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = phaseColor,
                )
                Spacer(Modifier.weight(1f))
                Chip(state.transportMode?.label ?: state.transportModeOverride.label)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = deviceLine,
                fontSize = ts.title4.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DiagnosticMetric(
                    label = "RX 回调",
                    value = "${diag.rxCallbacks} 次",
                    valueColor = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                DiagnosticMetric(
                    label = "RX 字节",
                    value = "${diag.rxBytes} B",
                    valueColor = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                DiagnosticMetric(
                    label = "CRC 失败",
                    value = crcFailValue,
                    valueColor = if (diag.crcFailCount > 0) colors.error else colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    text = if (authed) "全量查询" else "扫描连接",
                    enabled = !state.isBusy,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    onClick = { state.refresh() },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "重连",
                    enabled = state.devices.isNotEmpty() && !state.isBusy,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    onClick = {
                        val target = PbProtocol.findPreferredDevice(state.devices)
                            ?: state.devices.firstOrNull()
                        if (target != null) {
                            state.connectDevice(target)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = "断开",
                    enabled = state.connectionState != ProtocolSession.State.IDLE && !state.isBusy,
                    insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    colors = ButtonDefaults.textButtonColors(
                        color = colors.error,
                        textColor = colors.onError,
                    ),
                    onClick = { state.disconnectSession() },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun DiagnosticMetric(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Column(
        modifier = modifier
            .background(colors.secondaryContainer.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            fontSize = ts.footnote2.fontSize,
            color = colors.onSurfaceVariantSummary,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = ts.body2.fontSize,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LogPreviewSection(
    state: SharedUiState,
    allLogs: List<LogEntry>,
    onFeedback: (String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val errorCount = allLogs.count { isErrorLogMessage(it.message) }
    val title = if (errorCount > 0) {
        "通信日志 · 共 ${allLogs.size} 行 · $errorCount 条错误"
    } else {
        "通信日志 · 共 ${allLogs.size} 行"
    }
    val recentLogs = allLogs.takeLast(4)

    GroupTitle(title)
    Spacer(Modifier.height(8.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (recentLogs.isEmpty()) {
            Text(
                text = "暂无通信日志",
                fontSize = ts.body2.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                recentLogs.forEach { entry ->
                    val isError = isErrorLogMessage(entry.message)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onFeedback(state.copyLogEntry(entry)) }
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = entry.time,
                            fontSize = ts.footnote2.fontSize,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            softWrap = false,
                            color = colors.onSurfaceVariantSummary,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = entry.message,
                            fontSize = ts.footnote1.fontSize,
                            color = if (isError) colors.error else colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    SettingsCard {
        SettingsRow(
            title = "查看全部日志",
            summary = "搜索、错误筛选、回到底部与单条复制",
            endActions = { SettingsChevron("查看全部日志") },
            onClick = { state.openDetail(DetailPage.LOGS) },
        )
        SettingsRow(
            title = "暂停自动轮询",
            summary = if (state.autoPollPaused) {
                "已暂停 2 秒轮询，便于观察单条测试指令"
            } else {
                "每 2 秒轮询动态数据与电芯电压"
            },
            endActions = {
                Switch(
                    checked = state.autoPollPaused,
                    onCheckedChange = { state.updateAutoPollPaused(it) },
                )
            },
            onClick = { state.updateAutoPollPaused(!state.autoPollPaused) },
        )
    }
}

@Composable
private fun CommandTesterSection(
    state: SharedUiState,
    onRequestRiskySend: (Int, ByteArray) -> Unit,
    onFeedback: (String) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val authed = state.connectionState == ProtocolSession.State.AUTHED
    val canSend = authed && !state.isBusy && !state.isSendingCommand
    var cellIndex by remember { mutableIntStateOf(0) }
    var customExpanded by remember { mutableStateOf(false) }
    val cmdHexState = rememberTextFieldState("50")
    val payloadHexState = rememberTextFieldState("")

    val cmdText = cmdHexState.text.toString()
    val payloadText = payloadHexState.text.toString()
    val cmdResult = DebugProtocolTools.parseHexByte(cmdText)
    val payloadResult = DebugProtocolTools.parseHexBytes(payloadText)
    val previewMode = state.transportMode ?: when (state.transportModeOverride) {
        TransportModeOverride.FORCE_CH9347 -> TransportMode.CH9347
        TransportModeOverride.FORCE_KTKUPT,
        TransportModeOverride.AUTO -> TransportMode.KTKUPT
    }
    val previewResult = when {
        cmdResult.isFailure -> Result.failure(cmdResult.exceptionOrNull()!!)
        payloadResult.isFailure -> Result.failure(payloadResult.exceptionOrNull()!!)
        else -> DebugProtocolTools.buildCommandPreview(
            command = cmdResult.getOrThrow(),
            payload = payloadResult.getOrThrow(),
            mode = previewMode,
        )
    }

    GroupTitle("测试指令")
    Spacer(Modifier.height(8.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!authed) {
                Text(
                    text = "请先连接并完成认证后再发送设备指令",
                    fontSize = ts.footnote1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            PresetRow(
                leftText = "0x50 固定信息",
                leftEnabled = canSend,
                onLeftClick = { state.sendTestCommand(PbProtocol.CMD_FIXED_INFO) },
                rightText = "0x51 动态信息",
                rightEnabled = canSend,
                onRightClick = { state.sendTestCommand(PbProtocol.CMD_DYNAMIC_INFO) },
            )
            PresetRow(
                leftText = "0x52 电芯电压",
                leftEnabled = canSend,
                onLeftClick = { state.sendTestCommand(PbProtocol.CMD_CELL_VOLTAGES) },
                rightText = "0x54 生产编码",
                rightEnabled = canSend,
                onRightClick = { state.sendTestCommand(PbProtocol.CMD_PRODUCTION_CODE) },
            )
            PresetRow(
                leftText = "0x55 设备时间",
                leftEnabled = canSend,
                onLeftClick = { state.sendTestCommand(PbProtocol.CMD_DEVICE_TIMESTAMP) },
                rightText = "0x59 生产时间",
                rightEnabled = canSend,
                onRightClick = { state.sendTestCommand(PbProtocol.CMD_PRODUCTION_TIME) },
            )
            PresetRow(
                leftText = "0x57/58 异常记录",
                leftEnabled = canSend,
                onLeftClick = { state.queryFaultRecordsDebug() },
                rightText = "0x53 电芯编码 #$cellIndex",
                rightEnabled = canSend,
                onRightClick = {
                    state.sendTestCommand(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(cellIndex.toByte()))
                },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "电芯序号",
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
                for (index in 0..3) {
                    SelectPill(
                        label = "$index",
                        selected = cellIndex == index,
                        onClick = { cellIndex = index },
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    SettingsCard {
        SettingsRow(
            title = "自定义协议帧",
            summary = if (customExpanded) "点击收起高级组帧发送器" else "输入命令码与十六进制载荷，自动封装发送",
            endActions = { Chip(if (customExpanded) "收起" else "展开") },
            onClick = { customExpanded = !customExpanded },
        )
        if (customExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            ) {
                TextField(
                    state = cmdHexState,
                    modifier = Modifier.fillMaxWidth(),
                    label = "命令码（Hex，如 50 或 0x50）",
                    lineLimits = TextFieldLineLimits.SingleLine,
                    trailingIcon = if (cmdText.isNotEmpty()) {
                        {
                            IconButton(onClick = { cmdHexState.clearText() }) {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.SearchBoxClear.toImageVector(),
                                    contentDescription = "清空命令码",
                                    tint = colors.onSurfaceVariantSummary,
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
                Spacer(Modifier.height(8.dp))
                TextField(
                    state = payloadHexState,
                    modifier = Modifier.fillMaxWidth(),
                    label = "载荷（可选 Hex，如 00 或 01 02）",
                    lineLimits = TextFieldLineLimits.SingleLine,
                    trailingIcon = if (payloadText.isNotEmpty()) {
                        {
                            IconButton(onClick = { payloadHexState.clearText() }) {
                                Icon(
                                    imageVector = MiuixIcons.Symbol.SearchBoxClear.toImageVector(),
                                    contentDescription = "清空载荷",
                                    tint = colors.onSurfaceVariantSummary,
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.secondaryContainer.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                ) {
                    previewResult
                        .onSuccess { preview ->
                            Text(
                                text = "裸帧 (${preview.rawFrameBytes}B): ${preview.rawFrameHex}\n" +
                                    "SysEx [${previewMode.label}] (${preview.totalWrappedBytes}B / ${preview.sysexPacketsHex.size}片)",
                                fontSize = ts.footnote2.fontSize,
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurface,
                            )
                        }
                        .onFailure { error ->
                            Text(
                                text = error.message ?: "参数格式有误",
                                fontSize = ts.footnote2.fontSize,
                                color = colors.error,
                            )
                        }
                }
                val parsedCmd = cmdResult.getOrNull()
                if (parsedCmd != null && !DebugProtocolTools.isReadOnlySafeCommand(parsedCmd)) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "非只读白名单命令（${DebugProtocolTools.commandDisplayName(parsedCmd)}），发送前将弹出风险确认",
                        fontSize = ts.footnote2.fontSize,
                        color = colors.error,
                    )
                }
                Spacer(Modifier.height(10.dp))
                TextButton(
                    text = if (state.isSendingCommand) "发送中…" else "发送自定义帧",
                    enabled = canSend && previewResult.isSuccess,
                    onClick = {
                        val cmd = cmdResult.getOrNull() ?: return@TextButton
                        val payload = payloadResult.getOrNull() ?: return@TextButton
                        if (DebugProtocolTools.isReadOnlySafeCommand(cmd)) {
                            state.sendTestCommand(cmd, payload)
                        } else {
                            onRequestRiskySend(cmd, payload)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    val lastResult = state.lastCommandResult
    if (lastResult != null) {
        Spacer(Modifier.height(10.dp))
        LastCommandResultCard(
            result = lastResult,
            onCopy = {
                val copyValue = lastResult.responseFrameHex.ifEmpty { lastResult.parsedSummary }
                if (copyValue.isNotEmpty()) {
                    onFeedback(state.copyText("指令响应", copyValue))
                }
            },
        )
    }
}

@Composable
private fun PresetRow(
    leftText: String,
    leftEnabled: Boolean,
    onLeftClick: () -> Unit,
    rightText: String,
    rightEnabled: Boolean,
    onRightClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(
            text = leftText,
            enabled = leftEnabled,
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            onClick = onLeftClick,
            modifier = Modifier.weight(1f),
        )
        TextButton(
            text = rightText,
            enabled = rightEnabled,
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            onClick = onRightClick,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LastCommandResultCard(
    result: CommandResult,
    onCopy: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val statusText: String
    val statusBg: Color
    val statusFg: Color
    when {
        !result.success -> {
            statusText = "失败"
            statusBg = colors.error.copy(alpha = 0.14f)
            statusFg = colors.error
        }
        result.crcValid == false -> {
            statusText = "CRC 失败"
            statusBg = Color(0xFFFF9F0A).copy(alpha = 0.16f)
            statusFg = Color(0xFFD97706)
        }
        else -> {
            statusText = "成功"
            statusBg = colors.primary.copy(alpha = 0.14f)
            statusFg = colors.primary
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
        showIndication = true,
        onClick = onCopy,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "${formatByteHex(result.command)} ${DebugProtocolTools.commandDisplayName(result.command)}",
                    fontSize = ts.body2.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Chip(
                    label = statusText,
                    containerColor = statusBg,
                    contentColor = statusFg,
                )
                Text(
                    text = "${result.elapsedMs} ms",
                    fontSize = ts.footnote2.fontSize,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (result.parsedSummary.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = result.parsedSummary,
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurface,
                )
            }
            if (result.errorMessage.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = result.errorMessage,
                    fontSize = ts.body2.fontSize,
                    color = colors.error,
                )
            }
            if (result.responseFrameHex.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.secondaryContainer.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(8.dp),
                ) {
                    Text(
                        text = result.responseFrameHex,
                        fontSize = ts.footnote2.fontSize,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "点按卡片复制载荷 Hex",
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    }
}

@Composable
private fun ProtocolStrategySection(
    state: SharedUiState,
    onSelectSheet: (DebugSheet) -> Unit,
) {
    GroupTitle("协议策略")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        SettingsRow(
            title = "CRC 校验策略",
            summary = crcPolicyLabel(state.crcPolicy),
            endActions = { SettingsChevron("选择 CRC 策略") },
            onClick = { onSelectSheet(DebugSheet.CRC_POLICY) },
        )
        SettingsRow(
            title = "通道模式",
            summary = "${state.transportModeOverride.label} · 下次连接生效",
            endActions = { SettingsChevron("选择通道模式") },
            onClick = { onSelectSheet(DebugSheet.TRANSPORT_MODE) },
        )
    }
}

@Composable
private fun OfflineToolsSection(state: SharedUiState) {
    GroupTitle("离线工具")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        SettingsRow(
            title = "电芯编码解析",
            summary = "离线解析厂商、型号与 GB/T 45565-2025 生产日期",
            endActions = { SettingsChevron("打开电芯编码解析") },
            onClick = { state.openDetail(DetailPage.BATTERY_DECODER) },
        )
        SettingsRow(
            title = "帧与 SysEx 解码",
            summary = "解包 CH9347 / KTKUPT SysEx、校验 CRC16 并解析字段",
            endActions = { SettingsChevron("打开帧与 SysEx 解码") },
            onClick = { state.openDetail(DetailPage.FRAME_INSPECTOR) },
        )
    }
}

@Composable
internal fun SelectPill(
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

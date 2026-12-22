package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.protocol.DebugProtocolTools
import dev.bot.ineffa.voltear.shared.protocol.FrameInspectMode
import dev.bot.ineffa.voltear.shared.protocol.FrameInspectResult
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.SearchBoxClear
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun BatteryCodeToolScreen(
    state: SharedUiState,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val codeState = rememberTextFieldState()
    var feedback by remember { mutableStateOf("") }
    val code = codeState.text.toString().trim()

    LaunchedEffect(feedback) {
        if (feedback.isNotEmpty()) {
            delay(2500L)
            feedback = ""
        }
    }

    AppPage(
        title = "电芯编码解析",
        onBack = onBack,
        bottomPadding = 32.dp,
    ) {
        TextField(
            state = codeState,
            modifier = Modifier.fillMaxWidth(),
            label = "输入或粘贴电芯编码（如 ATLD / LWN2 / BAKB）",
            lineLimits = TextFieldLineLimits.SingleLine,
            trailingIcon = if (codeState.text.isNotEmpty()) {
                {
                    IconButton(onClick = { codeState.clearText() }) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.SearchBoxClear.toImageVector(),
                            contentDescription = "清空编码",
                            tint = colors.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                null
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "示例",
                fontSize = ts.footnote2.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
            DebugProtocolTools.SAMPLE_BATTERY_CODES.forEach { (label, sample) ->
                SelectPill(
                    label = label,
                    selected = code.equals(sample, ignoreCase = true),
                    onClick = { codeState.setTextAndPlaceCursorAtEnd(sample) },
                )
            }
        }

        if (feedback.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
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

        Spacer(Modifier.height(16.dp))
        GroupTitle("解析结果")
        Spacer(Modifier.height(8.dp))
        if (code.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(16.dp),
            ) {
                Text(
                    text = "输入电芯编码或点击上方示例，即可离线识别厂商、型号与 GB/T 45565-2025 生产日期。",
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        } else {
            val info = PbProtocol.parseBatteryCode(code)
            SettingsCard {
                ValueLine("厂商", info.manufacturer)
                ValueLine("型号", info.model)
                ValueLine("生产日期", info.productionDate)
            }
            Spacer(Modifier.height(12.dp))
            TextButton(
                text = "复制解析结果",
                onClick = {
                    val text = "编码：$code\n厂商：${info.manufacturer}\n型号：${info.model}\n生产日期：${info.productionDate}"
                    feedback = state.copyText("电芯编码解析", text)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun FrameInspectorScreen(
    state: SharedUiState,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    var mode by remember { mutableStateOf(FrameInspectMode.AUTO) }
    val hexState = rememberTextFieldState()
    var feedback by remember { mutableStateOf("") }
    val inputText = hexState.text.toString()

    LaunchedEffect(feedback) {
        if (feedback.isNotEmpty()) {
            delay(2500L)
            feedback = ""
        }
    }

    AppPage(
        title = "帧与 SysEx 解码",
        onBack = onBack,
        bottomPadding = 32.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FrameInspectMode.entries.forEach { entry ->
                SelectPill(
                    label = entry.label,
                    selected = mode == entry,
                    onClick = { mode = entry },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        TextField(
            state = hexState,
            modifier = Modifier.fillMaxWidth(),
            label = "输入十六进制帧或 SysEx（支持空格/逗号/0x 前缀）",
            lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
            trailingIcon = if (inputText.isNotEmpty()) {
                {
                    IconButton(onClick = { hexState.clearText() }) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.SearchBoxClear.toImageVector(),
                            contentDescription = "清空输入",
                            tint = colors.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                null
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "示例",
                fontSize = ts.footnote2.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
            SelectPill(
                label = "CH9347 0x50",
                selected = inputText.trim() == DebugProtocolTools.SAMPLE_CH9347_FIXED_HEX,
                onClick = { hexState.setTextAndPlaceCursorAtEnd(DebugProtocolTools.SAMPLE_CH9347_FIXED_HEX) },
            )
            SelectPill(
                label = "KTKUPT 0x51",
                selected = inputText.trim() == DebugProtocolTools.SAMPLE_KTKUPT_DYNAMIC_HEX,
                onClick = { hexState.setTextAndPlaceCursorAtEnd(DebugProtocolTools.SAMPLE_KTKUPT_DYNAMIC_HEX) },
            )
            SelectPill(
                label = "裸帧 0x52",
                selected = inputText.trim() == DebugProtocolTools.SAMPLE_RAW_CELLS_HEX,
                onClick = { hexState.setTextAndPlaceCursorAtEnd(DebugProtocolTools.SAMPLE_RAW_CELLS_HEX) },
            )
        }

        if (feedback.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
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

        Spacer(Modifier.height(16.dp))
        GroupTitle("解码输出")
        Spacer(Modifier.height(8.dp))
        if (inputText.isBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(16.dp),
            ) {
                Text(
                    text = "粘贴日志中的十六进制数据或点击上方示例，可自动解包 SysEx、校验 CRC16 并解析协议字段。",
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        } else {
            val inspectResult = DebugProtocolTools.inspectRawBytes(inputText, mode)
            SelectionContainer {
                Column(modifier = Modifier.fillMaxWidth()) {
                    inspectResult
                        .onFailure { error ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                cornerRadius = 16.dp,
                                insideMargin = PaddingValues(14.dp),
                            ) {
                                Text(
                                    text = error.message ?: "输入格式有误",
                                    fontSize = ts.body2.fontSize,
                                    color = colors.error,
                                )
                            }
                        }
                        .onSuccess { res ->
                            SettingsCard {
                                ValueLine("输入长度", "${res.inputBytesCount} B")
                                ValueLine("识别模式", res.detectedModeLabel)
                                ValueLine("解出协议帧", "${res.frames.size} 帧")
                                ValueLine("控制帧", "${res.controlFrames.size} 帧")
                                ValueLine("输入 CRC16", res.inputCrc16Hex)
                            }

                            if (res.controlFrames.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                GroupTitle("控制帧 · 共 ${res.controlFrames.size} 帧")
                                Spacer(Modifier.height(8.dp))
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 16.dp,
                                    insideMargin = PaddingValues(14.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        res.controlFrames.forEach { ctrl ->
                                            Text(
                                                text = "类型 ${formatByteHex(ctrl.type)} · ${ctrl.payloadLen}B\n${ctrl.payloadHex.ifEmpty { "(空)" }}",
                                                fontSize = ts.footnote2.fontSize,
                                                fontFamily = FontFamily.Monospace,
                                                color = colors.onSurface,
                                            )
                                        }
                                    }
                                }
                            }

                            if (res.frames.isNotEmpty()) {
                                res.frames.forEachIndexed { index, frame ->
                                    Spacer(Modifier.height(12.dp))
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        cornerRadius = 16.dp,
                                        insideMargin = PaddingValues(14.dp),
                                    ) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = "帧 ${index + 1} · ${formatByteHex(frame.cmd)} ${frame.cmdName}",
                                                    fontSize = ts.body2.fontSize,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colors.onSurface,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                Chip(
                                                    label = if (frame.crcValid) "CRC 通过" else "CRC 失败",
                                                    containerColor = if (frame.crcValid) {
                                                        colors.primary.copy(alpha = 0.14f)
                                                    } else {
                                                        colors.error.copy(alpha = 0.14f)
                                                    },
                                                    contentColor = if (frame.crcValid) colors.primary else colors.error,
                                                )
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                text = frame.summary,
                                                fontSize = ts.body2.fontSize,
                                                color = colors.onSurface,
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(
                                                        colors.secondaryContainer.copy(alpha = 0.55f),
                                                        RoundedCornerShape(8.dp),
                                                    )
                                                    .padding(8.dp),
                                            ) {
                                                Text(
                                                    text = "载荷 (${frame.dataLen}B): ${frame.dataHex}",
                                                    fontSize = ts.footnote2.fontSize,
                                                    fontFamily = FontFamily.Monospace,
                                                    color = colors.onSurfaceVariantSummary,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else {
                                Spacer(Modifier.height(12.dp))
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    cornerRadius = 16.dp,
                                    insideMargin = PaddingValues(14.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = "未检测到完整 A5 ... 5A 协议帧",
                                            fontSize = ts.body2.fontSize,
                                            color = colors.onSurfaceVariantSummary,
                                        )
                                        val net = res.plainPayloadsHex.filter { it.isNotEmpty() }
                                        if (net.isNotEmpty()) {
                                            Text(
                                                text = "解包净载荷：\n${net.joinToString("\n")}",
                                                fontSize = ts.footnote2.fontSize,
                                                fontFamily = FontFamily.Monospace,
                                                color = colors.onSurface,
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            TextButton(
                                text = "复制解码报告",
                                onClick = {
                                    feedback = state.copyText("帧解码结果", formatInspectReport(res))
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                }
            }
        }
    }
}

private fun formatInspectReport(result: FrameInspectResult): String = buildString {
    appendLine("模式：${result.detectedModeLabel}")
    appendLine("输入长度：${result.inputBytesCount} B")
    appendLine("输入 CRC16：${result.inputCrc16Hex}")
    appendLine("控制帧：${result.controlFrames.size} 帧")
    result.controlFrames.forEachIndexed { i, ctrl ->
        appendLine("  [${i + 1}] 类型 ${formatByteHex(ctrl.type)} (${ctrl.payloadLen}B): ${ctrl.payloadHex}")
    }
    appendLine("协议帧：${result.frames.size} 帧")
    result.frames.forEachIndexed { i, frame ->
        val crcText = if (frame.crcValid) "CRC 通过" else "CRC 失败"
        appendLine("  [${i + 1}] ${formatByteHex(frame.cmd)} ${frame.cmdName} · $crcText")
        appendLine("      摘要：${frame.summary}")
        appendLine("      载荷 (${frame.dataLen}B): ${frame.dataHex}")
    }
}.trimEnd()

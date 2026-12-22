package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bot.ineffa.voltear.shared.protocol.FaultQueryStatus
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import dev.bot.ineffa.voltear.shared.protocol.ProtocolSession
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DeviceScreen(
    state: SharedUiState,
    hasBottomBar: Boolean = true,
) {
    AppPage(
        title = "设备",
        subtitle = state.status,
        bottomPadding = if (hasBottomBar) 104.dp else 32.dp,
        isRefreshing = state.isRefreshing,
        onRefresh = { state.refresh() },
    ) {
        StatusDashboard(state = state, onRefresh = { state.refresh() })

        if (state.connectionState != ProtocolSession.State.AUTHED && state.devices.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            GroupTitle("发现的设备 · 共 ${state.devices.size} 个")
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                state.devices.forEach { device ->
                    val desc = listOf(device.manufacturer, device.product)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                        .ifEmpty { "USB-MIDI" }
                    SettingsRow(
                        title = device.name.ifEmpty { "未命名设备" },
                        summary = desc,
                        onClick = { state.connectDevice(device) },
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OverviewGrid(state)

        Spacer(Modifier.height(16.dp))
        FirmwareSection(state)

        Spacer(Modifier.height(16.dp))
        BatterySpecSection(state)

        Spacer(Modifier.height(16.dp))
        CellVoltageSection(state)

        Spacer(Modifier.height(16.dp))
        RecordsSection(state)

        Spacer(Modifier.height(16.dp))
        FaultSection(state)
    }
}

@Composable
private fun StatusDashboard(
    state: SharedUiState,
    onRefresh: () -> Unit,
) {
    val fixed = state.fixed
    val dynamic = state.dynamic
    val authed = state.connectionState == ProtocolSession.State.AUTHED
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            cornerRadius = 18.dp,
            insideMargin = PaddingValues(16.dp),
            showIndication = true,
            onClick = onRefresh,
        ) {
            Column(modifier = Modifier.fillMaxHeight()) {
                Text(
                    text = if (authed) "运行中" else "待机",
                    fontSize = ts.body2.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = if (authed) colors.primary else colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = fixed?.let { PbProtocol.modelLabel(it.productId) } ?: "未连接",
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = dynamic?.soc?.toString() ?: "--",
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                    Text(
                        text = "%",
                        fontSize = ts.title3.fontSize,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                ProgressBar(
                    progress = (dynamic?.soc ?: 0) / 100f,
                    tint = colors.primary,
                    track = colors.secondaryContainer,
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        state.isRefreshing -> "正在刷新…"
                        authed -> "点击刷新数据"
                        else -> "点击扫描 / 刷新"
                    },
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChipCard(
                label = "电量",
                value = dynamic?.let { "${it.remainingCapacity} / ${it.fullChargeCapacity}" } ?: "--",
                chip = "mAh",
                modifier = Modifier.weight(1f),
            )
            ChipCard(
                label = "健康度",
                value = dynamic?.let { "${it.soh}%" } ?: "--",
                chip = "SOH",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun OverviewGrid(state: SharedUiState) {
    val dynamic = state.dynamic
    val cells = state.cells
    val cellSpread = if (cells.size < 2) "--" else "${cells.max() - cells.min()} mV"

    GroupTitle("概览")
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KVCard(
            title = "电气",
            chip = "ELEC",
            rows = listOf(
                "电压" to (dynamic?.let { formatVoltageMv(it.voltage) } ?: "--"),
                "电流" to (dynamic?.let { "${it.current} mA" } ?: "--"),
            ),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        KVCard(
            title = "温度",
            chip = "TEMP",
            rows = listOf(
                "电芯" to (dynamic?.let {
                    if (it.cellMinTemp == it.cellMaxTemp) "${it.cellMaxTemp} ℃"
                    else "${it.cellMinTemp} ~ ${it.cellMaxTemp} ℃"
                } ?: "--"),
                "MOS" to (dynamic?.let { "${it.mosMaxTemp} ℃" } ?: "--"),
            ),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
    Spacer(Modifier.height(12.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KVCard(
            title = "寿命",
            chip = "LIFE",
            rows = listOf(
                "循环" to (dynamic?.let { "${it.cycleCount} 次" } ?: "--"),
                "故障" to (dynamic?.let { "${it.faultCount} 次" } ?: "--"),
            ),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        KVCard(
            title = "电芯",
            chip = "CELL",
            rows = listOf(
                "电芯数" to (if (cells.isEmpty()) "--" else "${cells.size} 节"),
                "压差" to cellSpread,
            ),
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun FirmwareSection(state: SharedUiState) {
    val fixed = state.fixed
    GroupTitle("固件")
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatCard(
            label = "硬件",
            value = fixed?.hwText() ?: "--",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        StatCard(
            label = "BOOT",
            value = fixed?.bootText() ?: "--",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        StatCard(
            label = "APP",
            value = fixed?.appText() ?: "--",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun BatterySpecSection(state: SharedUiState) {
    val fixed = state.fixed
    GroupTitle("电池规格")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        ValueLine("串联数量", fixed?.cellSeries?.takeIf { it > 0 }?.let { "$it 串" } ?: "--")
        ValueLine("并联数量", fixed?.cellParallel?.takeIf { it > 0 }?.let { "$it 并" } ?: "--")
        ValueLine("单芯容量", fixed?.singleCellCapacity?.takeIf { it > 0 }?.let { "$it mAh" } ?: "--")
    }
}

@Composable
private fun CellVoltageSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val cells = state.cells

    GroupTitle("电芯电压")
    Spacer(Modifier.height(8.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (cells.isEmpty()) {
            Text(
                text = "尚未读取",
                fontSize = ts.body2.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
        } else {
            cells.forEachIndexed { index, mv ->
                val ratio = ((mv - 2500f) / 1700f).coerceIn(0f, 1f)
                val barColor = when {
                    mv < 3000 -> Color(0xFFE94634)
                    mv < 3300 -> Color(0xFFFF9F0A)
                    else -> Color(0xFF34C759)
                }
                if (index > 0) Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "电芯${index + 1}",
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.width(52.dp),
                    )
                    ProgressBar(
                        progress = ratio,
                        tint = barColor,
                        track = colors.secondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formatVoltageMv(mv),
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurface,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordsSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles

    GroupTitle("编码与记录")
    Spacer(Modifier.height(8.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val codes = state.batteryCodes
                val head = if (codes.isEmpty()) "电池编码" else "电池编码  ·  ${codes.size} 条"
                Text(
                    text = head,
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(6.dp))
                if (codes.isEmpty()) {
                    Text(
                        text = "未查询",
                        fontSize = ts.body1.fontSize,
                        color = colors.onSurface,
                    )
                } else {
                    codes.forEachIndexed { index, code ->
                        if (index > 0) Spacer(Modifier.height(14.dp))
                        Text(
                            text = code,
                            fontSize = ts.body1.fontSize,
                            color = colors.onSurface,
                        )
                        val info = PbProtocol.parseBatteryCode(code)
                        Spacer(Modifier.height(6.dp))
                        CodeMetaRow("厂商", info.manufacturer)
                        CodeMetaRow("型号", info.model)
                        CodeMetaRow("生产日期", info.productionDate)
                    }
                }
            }

            Column(modifier = Modifier.fillMaxWidth()) {
                when {
                    state.productionCode.isNotEmpty() -> {
                        InfoBlock("生产编码", state.productionCode)
                    }
                    state.productionCodeRaw.isNotEmpty() -> {
                        InfoBlock("生产编码", "已收到，无法解码为文本")
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = state.productionCodeRaw,
                            fontSize = ts.footnote1.fontSize,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    else -> {
                        InfoBlock("生产编码", "未查询")
                    }
                }
            }

            InfoBlock("设备时间", state.deviceTime.ifEmpty { "未查询" })
            InfoBlock("生产时间", state.productionTime.ifEmpty { "未查询" })
        }
    }
}

@Composable
private fun FaultSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles

    GroupTitle("异常记录")
    Spacer(Modifier.height(8.dp))
    when (state.faultQueryStatus) {
        FaultQueryStatus.UNQUERIED -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp),
            ) {
                Text(
                    text = "未查询",
                    fontSize = ts.body1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
        FaultQueryStatus.READ_FAILED -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp),
            ) {
                Column {
                    Text(
                        text = "读取失败",
                        fontSize = ts.body1.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = colors.error,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "命令 0x57 报告设备侧有记录，但 0x58 一条也没取回。这与「设备本来就没有记录」不是一回事。",
                        fontSize = ts.footnote1.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }
        FaultQueryStatus.UNKNOWN -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp),
            ) {
                Column {
                    Text(
                        text = "状态不明",
                        fontSize = ts.body1.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "重置指针命令 0x57 无响应，0x58 也未返回数据，无法判断设备上有没有记录。",
                        fontSize = ts.footnote1.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }
        FaultQueryStatus.OK -> {
            if (state.faultRecords.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(14.dp),
                ) {
                    Column {
                        Text(
                            text = "设备无异常记录",
                            fontSize = ts.body1.fontSize,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "设备侧没有存过异常记录。",
                            fontSize = ts.footnote1.fontSize,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                }
            } else {
                state.faultRecords.forEachIndexed { index, record ->
                    if (index > 0) Spacer(Modifier.height(8.dp))
                    FaultRecordCard(record)
                }
            }
        }
    }
}

@Composable
private fun FaultRecordCard(record: PbProtocol.FaultRecord) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val severityColor = when {
        record.severity >= 4 -> colors.error
        record.severity == 3 -> colors.primary
        else -> colors.onSurfaceVariantSummary
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = record.timeText,
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.weight(1f))
                Chip(record.name)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = record.detail,
                fontSize = ts.body1.fontSize,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "严重度",
                    fontSize = ts.footnote1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = record.severityText,
                    fontSize = ts.footnote1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = severityColor,
                )
            }
        }
    }
}

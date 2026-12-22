package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
    val hasData = state.fixed != null ||
        state.dynamic != null ||
        state.cells.isNotEmpty() ||
        state.batteryCodes.isNotEmpty() ||
        state.productionCode.isNotEmpty() ||
        state.productionCodeRaw.isNotEmpty() ||
        state.faultRecords.isNotEmpty()

    AppPage(
        title = "VoltEar",
        bottomPadding = if (hasBottomBar) 104.dp else 32.dp,
        isRefreshing = state.isRefreshing,
        onRefresh = { state.refresh() },
    ) {
        if (!hasData) {
            IdleHeroCard(state = state, onRefresh = { state.refresh() })

            if (state.devices.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                DiscoveredDevicesSection(state)
            }

            Spacer(Modifier.height(16.dp))
            ConnectionGuideSection(state)
        } else {
            StatusDashboard(state = state, onRefresh = { state.refresh() })

            if (state.connectionState != ProtocolSession.State.AUTHED && state.devices.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                DiscoveredDevicesSection(state)
            }

            Spacer(Modifier.height(16.dp))
            LiveStatusSection(state)

            Spacer(Modifier.height(16.dp))
            CellVoltageSection(state)

            Spacer(Modifier.height(16.dp))
            FaultSection(state)

            Spacer(Modifier.height(16.dp))
            BatteryInfoSection(state)

            Spacer(Modifier.height(16.dp))
            DeviceAndFirmwareSection(state)
        }
    }
}

@Composable
private fun IdleHeroCard(
    state: SharedUiState,
    onRefresh: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val phaseLabel = when (state.connectionState) {
        ProtocolSession.State.CONNECTING -> "连接中"
        ProtocolSession.State.CONNECTED -> "已连接，等待认证"
        ProtocolSession.State.AUTHED -> "已连接"
        ProtocolSession.State.IDLE -> "等待连接"
    }
    val headline = when (state.connectionState) {
        ProtocolSession.State.CONNECTING -> "正在连接设备…"
        ProtocolSession.State.CONNECTED -> "正在认证…"
        ProtocolSession.State.AUTHED -> "正在读取数据…"
        ProtocolSession.State.IDLE -> "未连接移动电源"
    }
    val statusNotice = state.status.takeIf {
        state.connectionState == ProtocolSession.State.IDLE &&
            !state.isRefreshing &&
            it.isNotEmpty() &&
            it != "未连接" &&
            it != "未发现设备"
    }
    val subtitle = when {
        state.isRefreshing -> "正在扫描并连接设备…"
        statusNotice != null -> "$statusNotice · 点击此处或下拉重试"
        state.devices.isNotEmpty() -> "已发现 ${state.devices.size} 个 USB-MIDI 设备，点击下方列表或此处刷新连接"
        else -> "点击此处或下拉重新扫描 USB-MIDI 设备"
    }
    val phaseColor = if (state.connectionState != ProtocolSession.State.IDLE) {
        colors.primary
    } else {
        colors.onSurfaceVariantSummary
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(16.dp),
        showIndication = true,
        onClick = onRefresh,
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
                Chip(state.transportMode?.label ?: "USB-MIDI")
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = headline,
                fontSize = ts.title3.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = subtitle,
                fontSize = ts.footnote1.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun DiscoveredDevicesSection(state: SharedUiState) {
    GroupTitle("发现的设备 · 共 ${state.devices.size} 个")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        state.devices.forEach { device ->
            val modeLabel = PbProtocol.detectTransportMode(device).label
            val details = buildList {
                add(modeLabel)
                if (device.manufacturer.isNotBlank()) add(device.manufacturer)
                if (device.product.isNotBlank() && !device.product.equals(device.name, ignoreCase = true)) {
                    add(device.product)
                }
            }
            SettingsRow(
                title = device.name.ifEmpty { "未命名设备" },
                summary = details.joinToString(" · ").ifEmpty { "USB-MIDI" },
                endActions = { SettingsChevron("连接设备") },
                onClick = { state.connectDevice(device) },
            )
        }
    }
}

@Composable
private fun ConnectionGuideSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val steps = listOf(
        "使用支持数据传输的 USB-C 线连接移动电源",
        "连续按 5 次设备按键，进入读取模式",
        "返回本页后会自动识别通道并读取信息",
    )

    GroupTitle("连接步骤")
    Spacer(Modifier.height(8.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            steps.forEachIndexed { index, text ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Chip("${index + 1}")
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = text,
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    SettingsCard {
        SettingsRow(
            title = "支持的设备",
            summary = "查看 ${PbProtocol.SUPPORTED_PRODUCT_IDS.size} 个已知型号与进入方式",
            endActions = { SettingsChevron("查看支持的设备") },
            onClick = { state.openDetail(DetailPage.SUPPORTED_DEVICES) },
        )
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
    val chargeLabel = dynamic?.let {
        when {
            it.current > 10 -> "充电中"
            it.current < -10 -> "放电中"
            else -> "静置"
        }
    }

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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (authed) "运行中" else "已暂停",
                        fontSize = ts.body2.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = if (authed) colors.primary else colors.onSurfaceVariantSummary,
                    )
                    if (chargeLabel != null) {
                        Spacer(Modifier.weight(1f))
                        Chip(chargeLabel)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = fixed?.let { PbProtocol.modelLabel(it.productId) } ?: "已连接设备",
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
                        else -> "点击重新连接"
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
                label = "容量",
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
private fun LiveStatusSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val dynamic = state.dynamic
    val maxTemp = dynamic?.let { maxOf(it.cellMaxTemp, it.mosMaxTemp) }
    val thermalLabel = when {
        maxTemp == null -> null
        maxTemp >= 60 -> "过热"
        maxTemp >= 45 -> "偏高"
        else -> null
    }
    val thermalBg = when (thermalLabel) {
        "过热" -> colors.error.copy(alpha = 0.14f)
        "偏高" -> Color(0xFFFF9F0A).copy(alpha = 0.16f)
        else -> colors.secondaryContainer
    }
    val thermalFg = when (thermalLabel) {
        "过热" -> colors.error
        "偏高" -> Color(0xFFD97706)
        else -> colors.onSecondaryContainer
    }

    GroupTitle("实时状态")
    Spacer(Modifier.height(8.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KVCard(
            title = "电气",
            chip = dynamic?.let { formatPowerW(it.voltage, it.current) },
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
            chip = thermalLabel,
            chipContainerColor = thermalBg,
            chipContentColor = thermalFg,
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
        StatCard(
            label = "循环次数",
            value = dynamic?.let { "${it.cycleCount} 次" } ?: "--",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        StatCard(
            label = "故障次数",
            value = dynamic?.let { "${it.faultCount} 次" } ?: "--",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun CellVoltageSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val cells = state.cells
    val header = when {
        cells.size >= 2 -> "电芯电压 · ${cells.size} 节 · 压差 ${cells.max() - cells.min()} mV"
        cells.size == 1 -> "电芯电压 · 1 节"
        else -> "电芯电压"
    }

    GroupTitle(header)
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
private fun FaultSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val header = if (state.faultRecords.isNotEmpty()) {
        "异常记录 · 共 ${state.faultRecords.size} 条"
    } else {
        "异常记录"
    }

    GroupTitle(header)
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
private fun BatteryInfoSection(state: SharedUiState) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val fixed = state.fixed
    val series = fixed?.cellSeries ?: 0
    val parallel = fixed?.cellParallel ?: 0
    val structureText = when {
        series > 0 && parallel > 0 -> "$series 串 $parallel 并"
        series > 0 -> "$series 串"
        parallel > 0 -> "$parallel 并"
        else -> "--"
    }

    GroupTitle("电池与电芯")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        ValueLine("电芯结构", structureText)
        ValueLine("单芯容量", fixed?.singleCellCapacity?.takeIf { it > 0 }?.let { "$it mAh" } ?: "--")
    }

    Spacer(Modifier.height(12.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        val codes = state.batteryCodes
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "电芯编码",
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
                if (codes.isNotEmpty()) {
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "共 ${codes.size} 条",
                        fontSize = ts.footnote2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (codes.isEmpty()) {
                Text(
                    text = "未查询",
                    fontSize = ts.body1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            } else {
                codes.forEachIndexed { index, code ->
                    if (index > 0) {
                        Spacer(Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(colors.onSurfaceVariantSummary.copy(alpha = 0.14f)),
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("电芯 ${index + 1}")
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = code,
                            fontSize = ts.body2.fontSize,
                            color = colors.onSurface,
                        )
                    }
                    val info = PbProtocol.parseBatteryCode(code)
                    Spacer(Modifier.height(6.dp))
                    CodeMetaRow("厂商", info.manufacturer)
                    CodeMetaRow("型号", info.model)
                    CodeMetaRow("生产日期", info.productionDate)
                }
            }
        }
    }
}

@Composable
private fun DeviceAndFirmwareSection(state: SharedUiState) {
    val fixed = state.fixed
    val prodCodeSummary = when {
        state.productionCode.isNotEmpty() -> state.productionCode
        state.productionCodeRaw.isNotEmpty() -> "已收到，无法解码为文本\n${state.productionCodeRaw}"
        else -> "未查询"
    }

    GroupTitle("设备与固件")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        ValueLine("产品 ID", fixed?.let { formatProductIdHex(it.productId) } ?: "--")
        ValueLine("硬件版本", fixed?.hwText() ?: "--")
        ValueLine("BOOT 版本", fixed?.bootText() ?: "--")
        ValueLine("APP 版本", fixed?.appText() ?: "--")
        ValueLine("生产时间", state.productionTime.ifEmpty { "未查询" })
        ValueLine("设备时间", state.deviceTime.ifEmpty { "未查询" })
        SettingsRow(
            title = "生产编码",
            summary = prodCodeSummary,
        )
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

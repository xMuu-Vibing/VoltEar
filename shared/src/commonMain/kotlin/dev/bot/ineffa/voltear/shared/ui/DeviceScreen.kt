package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.protocol.FaultQueryStatus
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import dev.bot.ineffa.voltear.shared.protocol.ProtocolSession
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.toImageVector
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
            DeviceHeaderRow(state = state, onRefresh = { state.refresh() })

            Spacer(Modifier.height(12.dp))
            StatusDashboard(state = state)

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
            FirmwareInfoSection(
                hwVersion = state.fixed?.hwText().orEmpty(),
                bootVersion = state.fixed?.bootText().orEmpty(),
                appVersion = state.fixed?.appText().orEmpty(),
                productionTime = state.productionTime,
                deviceTime = state.deviceTime,
                productionCode = state.productionCode,
                productionCodeRaw = state.productionCodeRaw,
                emptyVersionText = "--",
            )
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
private fun DeviceHeaderRow(
    state: SharedUiState,
    onRefresh: () -> Unit,
) {
    val (headline, metaLine) = deviceIdentityTexts(
        productId = state.fixed?.productId,
        fallbackHeadline = "已连接设备",
        fallbackMeta = if (state.connectionState == ProtocolSession.State.AUTHED) {
            "正在读取产品信息…"
        } else {
            "未读取产品信息"
        },
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DeviceIdentityCard(
            headline = headline,
            metaLine = metaLine,
            badge = state.transportMode?.label,
            fillHeight = true,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        RefreshActionCard(
            authed = state.connectionState == ProtocolSession.State.AUTHED,
            isRefreshing = state.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxHeight(),
        )
    }
}

@Composable
private fun RefreshActionCard(
    authed: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val label = when {
        isRefreshing -> "刷新中"
        authed -> "刷新"
        else -> "重连"
    }
    val contentColor = if (isRefreshing) {
        colors.onSurfaceVariantSummary
    } else {
        colors.primary
    }

    Card(
        modifier = modifier.widthIn(min = 76.dp),
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
        showIndication = true,
        onClick = { if (!isRefreshing) onRefresh() },
    ) {
        Column(
            modifier = Modifier
                .defaultMinSize(minWidth = 56.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label,
                fontSize = ts.footnote2.fontSize,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun StatusDashboard(state: SharedUiState) {
    val dynamic = state.dynamic
    val authed = state.connectionState == ProtocolSession.State.AUTHED
    SocOverviewRow(
        statusLabel = if (authed) "运行中" else "已暂停",
        statusHighlighted = authed,
        soc = dynamic?.soc,
        remainingCapacity = dynamic?.remainingCapacity,
        fullChargeCapacity = dynamic?.fullChargeCapacity,
        soh = dynamic?.soh,
        chargeLabel = dynamic?.let { formatChargeState(it.current) },
    )
}

@Composable
private fun LiveStatusSection(state: SharedUiState) {
    val dynamic = state.dynamic
    GroupTitle("实时状态")
    Spacer(Modifier.height(8.dp))
    TelemetryMetricsGrid(
        hasDynamic = dynamic != null,
        voltageMv = dynamic?.voltage ?: 0,
        currentMa = dynamic?.current ?: 0,
        cellMinTemp = dynamic?.cellMinTemp ?: 0,
        cellMaxTemp = dynamic?.cellMaxTemp ?: 0,
        mosMaxTemp = dynamic?.mosMaxTemp ?: 0,
        cycleCount = dynamic?.cycleCount ?: 0,
        faultCount = dynamic?.faultCount ?: 0,
    )
}

@Composable
private fun CellVoltageSection(state: SharedUiState) {
    GroupTitle(cellVoltageHeader(state.cells))
    Spacer(Modifier.height(8.dp))
    CellVoltageCard(cells = state.cells, emptyText = "尚未读取")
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
    val fixed = state.fixed
    val structureText = formatCellStructure(
        series = fixed?.cellSeries ?: 0,
        parallel = fixed?.cellParallel ?: 0,
        emptyText = "--",
    )

    GroupTitle("电池与电芯")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        ValueLine("电芯结构", structureText)
        ValueLine("单芯容量", fixed?.singleCellCapacity?.takeIf { it > 0 }?.let { "$it mAh" } ?: "--")
    }

    Spacer(Modifier.height(12.dp))
    BatteryCodesCard(state.batteryCodes)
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

package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun DeviceScreen(state: SharedUiState) {
    val scope = rememberCoroutineScope()
    AppPage("设备") {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                StatusDashboard(state, 160.dp) { scope.launch { state.refresh() } }
                state.devices.forEach { device ->
                    Spacer(Modifier.height(8.dp))
                    Card(cornerRadius = 16.dp) {
                        BasicComponent(
                            title = device.name.ifEmpty { "未命名设备" },
                            summary = device.manufacturer.ifEmpty { "USB-MIDI" },
                            onClick = { scope.launch { state.connectAndQuery(device) } },
                        )
                    }
                }
                OverviewGrid(state)
                FirmwareSection(state)
                BatterySpecSection(state)
                CellVoltageSection(state)
                RecordsSection(state)
                FaultSection(state)
                Spacer(Modifier.height(120.dp))
            }
        }
    }
}

@Composable
private fun StatusDashboard(state: SharedUiState, height: androidx.compose.ui.unit.Dp, onRefresh: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(height),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusCard(state, Modifier.weight(1f).fillMaxHeight(), onRefresh)
        Column(
            Modifier.weight(1f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ValueCard(
                "电量",
                state.dynamic?.let { "${it.soc}% · ${it.remainingCapacity} mAh" } ?: "--",
                Modifier.weight(1f),
            )
            ValueCard("健康度", state.dynamic?.let { "${it.soh}%" } ?: "--", Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatusCard(state: SharedUiState, modifier: Modifier = Modifier, onRefresh: () -> Unit = {}) {
    val fixed = state.fixed
    val colors = MiuixTheme.colorScheme
    Card(
        cornerRadius = 20.dp,
        modifier = modifier.fillMaxWidth(),
        showIndication = true,
        onClick = onRefresh,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(if (fixed == null) "待机" else "运行中", fontSize = 18.sp)
            Text(
                if (fixed == null) "未连接" else PbProtocol.modelName(fixed.productId),
                color = colors.onSurfaceVariantSummary,
                fontSize = 16.sp,
            )
            Spacer(Modifier.weight(1f))
            Text("点击刷新", color = colors.onSurfaceVariantSummary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun ValueCard(title: String, value: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    Card(cornerRadius = 16.dp, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = colors.onSurface, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(value, color = colors.onSurfaceVariantSummary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun OverviewGrid(state: SharedUiState) {
    val dynamic = state.dynamic
    val cells = state.cells
    val cellSpread = cells?.let { values -> if (values.isEmpty()) "--" else "${(values.maxOrNull() ?: 0) - (values.minOrNull() ?: 0)} mV" } ?: "--"
    SectionTitle("概览")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoCard("电气", "电压" to (dynamic?.voltageText() ?: "--"), "电流" to (dynamic?.currentText() ?: "--"))
            InfoCard("寿命", "循环" to (dynamic?.cycleCount?.toString() ?: "--"), "故障" to (dynamic?.faultCount?.toString() ?: "--"))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoCard("温度", "电芯" to (dynamic?.let { "${it.cellMinTemp}℃ - ${it.cellMaxTemp}℃" } ?: "--"), "MOS" to (dynamic?.let { "${it.mosMaxTemp}℃" } ?: "--"))
            InfoCard("电芯", "电芯数" to (state.fixed?.cellSeries?.toString() ?: "--"), "压差" to cellSpread)
        }
    }
}

@Composable
private fun InfoCard(title: String, vararg entries: Pair<String, String>) {
    val colors = MiuixTheme.colorScheme
    Card(cornerRadius = 16.dp) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = colors.onSurface, fontSize = 16.sp)
            entries.forEach { (label, value) ->
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, color = colors.onSurfaceVariantSummary, fontSize = 14.sp)
                    Text(value, color = colors.onSurfaceVariantSummary, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun FirmwareSection(state: SharedUiState) {
    SectionTitle("固件")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ValueCard("硬件", state.fixed?.hwText() ?: "--", Modifier.weight(1f))
        ValueCard("BOOT", state.fixed?.bootText() ?: "--", Modifier.weight(1f))
        ValueCard("APP", state.fixed?.appText() ?: "--", Modifier.weight(1f))
    }
}

@Composable
private fun BatterySpecSection(state: SharedUiState) {
    val fixed = state.fixed
    val battery = state.batteryCodes.firstOrNull()
    val dynamic = state.dynamic
    SectionTitle("电池规格")
    SettingsCard {
        SettingsRow("串联数量", fixed?.cellSeries?.takeIf { it > 0 }?.toString() ?: "--")
        SettingsRow("并联数量", fixed?.cellParallel?.takeIf { it > 0 }?.toString() ?: "--")
        SettingsRow("单芯容量", fixed?.let { "${it.singleCellCapacity} mAh" } ?: "--")
        SettingsRow("总电压", dynamic?.voltageText() ?: "--")
        SettingsRow("循环次数", dynamic?.cycleCount?.toString() ?: "--")
        if (battery != null) {
            val info = PbProtocol.parseBatteryCode(battery)
            SettingsRow("电池型号", info.model)
            SettingsRow("电池厂商", info.manufacturer)
            SettingsRow("电池生产日期", info.productionDate)
        }
    }
}

@Composable
private fun CellVoltageSection(state: SharedUiState) {
    SectionTitle("电芯电压")
    SettingsCard {
        val values = state.cells
        if (values == null) SettingsRow("状态", "尚未读取")
        else values.forEachIndexed { index, value ->
            val code = state.batteryCodes.getOrNull(index)
            val codeSummary = if (code == null) {
                "$value mV"
            } else {
                val info = PbProtocol.parseBatteryCode(code)
                "$value mV · $code · ${info.productionDate}"
            }
            SettingsRow("电芯 ${index + 1}", codeSummary)
        }
    }
}

@Composable
private fun RecordsSection(state: SharedUiState) {
    SectionTitle("编码与记录")
    SettingsCard {
        if (state.batteryCodes.isEmpty()) {
            SettingsRow("电池编码", "未查询")
        } else {
            state.batteryCodes.forEachIndexed { index, code ->
                SettingsRow("电池编码 ${index + 1}", code)
            }
        }
        SettingsRow("设备编码", state.productionCode.ifEmpty { "未查询" })
        SettingsRow("设备时间", state.deviceTime.ifEmpty { "未查询" })
        SettingsRow("生产时间", state.productionTime.ifEmpty { "未查询" })
    }
}

@Composable
private fun FaultSection(state: SharedUiState) {
    SectionTitle("异常记录")
    SettingsCard {
        when {
            !state.faultRecordsQueried -> SettingsRow("状态", "未查询")
            state.faultRecords.isEmpty() -> SettingsRow("状态", "暂无异常记录")
            else -> state.faultRecords.forEachIndexed { index, record ->
                SettingsRow(
                    "异常 ${index + 1} · ${record.severityText}",
                    "${record.timeText} · ${record.name} · ${record.detail}",
                )
            }
        }
    }
}

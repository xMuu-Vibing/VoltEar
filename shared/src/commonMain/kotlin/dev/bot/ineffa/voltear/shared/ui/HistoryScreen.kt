package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bot.ineffa.voltear.shared.ConnectionSnapshot
import dev.bot.ineffa.voltear.shared.SnapshotCodec
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
fun HistoryScreen(
    state: SharedUiState,
    hasBottomBar: Boolean = true,
) {
    val colors = MiuixTheme.colorScheme
    val items = state.snapshots
    val selecting = state.historySelecting
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var confirmingClear by remember { mutableStateOf(false) }

    LaunchedEffect(items.size) {
        if (items.isEmpty()) {
            state.historySelecting = false
            selected = emptySet()
        } else {
            val validIds = items.map { it.connectionId }.toSet()
            val pruned = selected.intersect(validIds)
            if (pruned.size != selected.size) selected = pruned
        }
    }
    LaunchedEffect(selecting) {
        if (!selecting) selected = emptySet()
    }

    val historyActions: (@Composable RowScope.() -> Unit)? =
        if (selecting || items.isEmpty()) null else {
            {
                IconButton(onClick = {
                    state.historySelecting = true
                    selected = emptySet()
                }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.SelectAll.toImageVector(),
                        contentDescription = "批量选择",
                        tint = colors.onSurface,
                    )
                }
                IconButton(onClick = { confirmingClear = true }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                        contentDescription = "清空历史快照",
                        tint = colors.onSurface,
                    )
                }
            }
        }

    AppLazyPage(
        title = "历史",
        subtitle = if (items.isEmpty()) "" else "共 ${items.size} 条",
        actions = historyActions,
        bottomPadding = when {
            selecting -> 136.dp
            hasBottomBar -> 104.dp
            else -> 32.dp
        },
        overlayContent = {
            if (selecting) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        FloatingToolbar(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 24.dp,
                        ) {
                            BatchActions(
                                total = items.size,
                                selected = selected,
                                onSelectAll = {
                                    selected = if (selected.size == items.size) {
                                        emptySet()
                                    } else {
                                        items.map { it.connectionId }.toSet()
                                    }
                                },
                                onCancel = {
                                    state.historySelecting = false
                                    selected = emptySet()
                                },
                                onDelete = {
                                    val ids = selected
                                    if (ids.isNotEmpty()) {
                                        state.deleteSnapshots(ids) {
                                            selected = emptySet()
                                            state.historySelecting = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        },
    ) {
        if (state.storageError.isNotEmpty()) {
            item(key = "storage-error") {
                StorageErrorBanner(
                    message = state.storageError,
                    onDismiss = { state.clearStorageError() },
                )
                Spacer(Modifier.height(10.dp))
            }
        }
        if (items.isEmpty()) {
            item(key = "empty") {
                SnapshotEmptyState()
            }
        } else {
            itemsIndexed(
                items = items,
                key = { _, snapshot -> snapshot.connectionId },
            ) { index, snapshot ->
                val isSelected = selected.contains(snapshot.connectionId)
                SnapshotRowCard(
                    snapshot = snapshot,
                    isFirst = index == 0,
                    selecting = selecting,
                    isSelected = isSelected,
                    onToggle = {
                        selected = if (isSelected) selected - snapshot.connectionId
                        else selected + snapshot.connectionId
                    },
                    onLongPress = {
                        if (!selecting) {
                            state.historySelecting = true
                            selected = setOf(snapshot.connectionId)
                        } else {
                            selected = if (isSelected) selected - snapshot.connectionId
                            else selected + snapshot.connectionId
                        }
                    },
                    onExpand = { state.openSnapshotDetail(snapshot.connectionId) },
                )
            }
        }
    }

    ConfirmDialog(
        show = confirmingClear,
        title = "清空全部历史快照？",
        summary = "共 ${items.size} 条，删除后无法恢复。",
        confirmText = "清空",
        onConfirm = {
            confirmingClear = false
            state.clearSnapshots()
        },
        onDismiss = { confirmingClear = false },
    )
}

@Composable
private fun BatchActions(
    total: Int,
    selected: Set<Long>,
    onSelectAll: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    var askDelete by remember { mutableStateOf(false) }

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            text = "已选 ${selected.size} / 共 $total 条",
            fontSize = ts.footnote1.fontSize,
            color = colors.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(
                text = if (selected.size == total && total > 0) "全不选" else "全选",
                onClick = onSelectAll,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "取消",
                onClick = onCancel,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "删除",
                enabled = selected.isNotEmpty(),
                colors = ButtonDefaults.textButtonColors(
                    color = colors.error,
                    textColor = colors.onError,
                ),
                onClick = {
                    if (selected.isNotEmpty()) askDelete = true
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    ConfirmDialog(
        show = askDelete,
        title = "删除 ${selected.size} 条记录？",
        summary = "删除后无法恢复。",
        confirmText = "删除",
        onConfirm = {
            askDelete = false
            onDelete()
        },
        onDismiss = { askDelete = false },
    )
}

@Composable
private fun StorageErrorBanner(
    message: String,
    onDismiss: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                fontSize = ts.footnote1.fontSize,
                color = colors.error,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = "关闭",
                onClick = onDismiss,
            )
        }
    }
}

@Composable
private fun SnapshotEmptyState() {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(360.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = MiuixIcons.Symbol.Notes.toImageVector(),
                contentDescription = null,
                tint = colors.onSurfaceVariantSummary.copy(alpha = 0.35f),
                modifier = Modifier.size(72.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "没有历史快照",
                fontSize = ts.body1.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "连接设备并完成查询后，快照会显示在这里",
                fontSize = ts.footnote1.fontSize,
                color = colors.onSurfaceVariantSummary.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun SnapshotRowCard(
    snapshot: ConnectionSnapshot,
    isFirst: Boolean,
    selecting: Boolean,
    isSelected: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    onExpand: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles

    if (!isFirst) Spacer(Modifier.height(8.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
        showIndication = true,
        onClick = { if (selecting) onToggle() else onExpand() },
        onLongPress = onLongPress,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                Checkbox(
                    state = if (isSelected) ToggleableState.On else ToggleableState.Off,
                    onClick = null,
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = SnapshotCodec.formatTimestamp(snapshot.connectedAt),
                    fontSize = ts.body1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = snapshotDeviceTitle(snapshot),
                    fontSize = ts.footnote1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val counts = snapshotCountsLine(snapshot)
                if (counts != null) {
                    Text(
                        text = counts,
                        fontSize = ts.footnote2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (snapshot.voltageMv > 0) {
                Spacer(Modifier.width(8.dp))
                Chip("${snapshot.soc}%")
            }
        }
    }
}

@Composable
fun SnapshotDetailScreen(
    state: SharedUiState,
    onBack: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val snapshotId = state.selectedSnapshotId
    val snapshot = snapshotId?.let { state.snapshotById(it) }

    var showShareDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exportFeedback by remember(snapshotId) { mutableStateOf("") }

    val actions: (@Composable RowScope.() -> Unit)? = if (snapshot == null) null else {
        {
            IconButton(onClick = { showShareDialog = true }) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Share.toImageVector(),
                    contentDescription = "分享",
                    tint = colors.onSurface,
                )
            }
            IconButton(onClick = { confirmDelete = true }) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                    contentDescription = "删除",
                    tint = colors.onSurface,
                )
            }
        }
    }

    if (snapshot == null) {
        AppPage(
            title = "历史快照",
            onBack = onBack,
            bottomPadding = 32.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "这条记录已经不存在了",
                    fontSize = ts.body1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    } else {
        AppPage(
            title = "历史快照",
            subtitle = SnapshotCodec.formatTimestamp(snapshot.connectedAt),
            onBack = onBack,
            actions = actions,
            bottomPadding = 32.dp,
        ) {
            if (state.storageError.isNotEmpty()) {
                StorageErrorBanner(
                    message = state.storageError,
                    onDismiss = { state.clearStorageError() },
                )
                Spacer(Modifier.height(10.dp))
            }
            if (exportFeedback.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = exportFeedback,
                        fontSize = ts.footnote1.fontSize,
                        color = colors.primary,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            SnapshotDetailContent(snapshot)
        }
    }

    WindowDialog(
        show = showShareDialog && snapshot != null,
        title = "导出这条记录",
        summary = "选择文件格式",
        onDismissRequest = { showShareDialog = false },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextButton(
                text = "Markdown",
                onClick = {
                    showShareDialog = false
                    val s = snapshot
                    if (s != null) {
                        exportFeedback = state.exportSnapshotMarkdown(s)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            TextButton(
                text = "JSON",
                onClick = {
                    showShareDialog = false
                    val s = snapshot
                    if (s != null) {
                        exportFeedback = state.exportSnapshotJson(s)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    ConfirmDialog(
        show = confirmDelete && snapshot != null,
        title = "删除这条记录？",
        summary = "删除后无法恢复。",
        confirmText = "删除",
        onConfirm = {
            val id = snapshot?.connectionId
            confirmDelete = false
            if (id != null) {
                state.deleteSnapshot(id, onDeleted = onBack)
            }
        },
        onDismiss = { confirmDelete = false },
    )
}

@Composable
private fun SnapshotDetailContent(snapshot: ConnectionSnapshot) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val hasDynamic = snapshot.voltageMv > 0
    val faultHeader = if (snapshot.faultLines.isNotEmpty()) {
        "异常记录 · 共 ${snapshot.faultLines.size} 条"
    } else {
        "异常记录"
    }

    GroupTitle("状态")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        ValueLine("电量 SOC", if (hasDynamic) "${snapshot.soc}%" else "未读取")
        ValueLine("健康度 SOH", if (hasDynamic) "${snapshot.soh}%" else "未读取")
        ValueLine(
            "容量",
            if (snapshot.fullChargeCapacity > 0) "${snapshot.remainingCapacity} / ${snapshot.fullChargeCapacity} mAh"
            else "未读取",
        )
        ValueLine("电压", if (hasDynamic) formatVoltageMv(snapshot.voltageMv) else "未读取")
        ValueLine(
            "电流",
            if (hasDynamic) {
                val stateLabel = when {
                    snapshot.currentMa > 10 -> "（充电）"
                    snapshot.currentMa < -10 -> "（放电）"
                    else -> "（静置）"
                }
                "${snapshot.currentMa} mA$stateLabel"
            } else {
                "未读取"
            },
        )
        ValueLine(
            "当时功率",
            if (hasDynamic) formatPowerW(snapshot.voltageMv, snapshot.currentMa) else "未读取",
        )
        ValueLine(
            "电芯温度",
            if (hasDynamic) {
                if (snapshot.cellMinTemp == snapshot.cellMaxTemp) "${snapshot.cellMaxTemp} ℃"
                else "${snapshot.cellMinTemp} ~ ${snapshot.cellMaxTemp} ℃"
            } else {
                "未读取"
            },
        )
        ValueLine("MOS 温度", if (hasDynamic) "${snapshot.mosMaxTemp} ℃" else "未读取")
        ValueLine("循环次数", if (hasDynamic) "${snapshot.cycleCount} 次" else "未读取")
        ValueLine("故障次数", if (hasDynamic) "${snapshot.faultCount} 次" else "未读取")
        ValueLine(
            "最后故障码",
            when {
                !hasDynamic -> "未读取"
                snapshot.lastFaultCode == 0 -> "无"
                else -> "${formatByteHex(snapshot.lastFaultCode)} ${PbProtocol.faultName(snapshot.lastFaultCode)}"
            },
        )
    }

    Spacer(Modifier.height(16.dp))
    GroupTitle(cellVoltageHeader(snapshot.cellsMv))
    Spacer(Modifier.height(8.dp))
    CellVoltageCard(cells = snapshot.cellsMv, emptyText = "未读取")

    Spacer(Modifier.height(16.dp))
    GroupTitle(faultHeader)
    Spacer(Modifier.height(8.dp))
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        when {
            snapshot.faultLines.isNotEmpty() -> {
                snapshot.faultLines.forEachIndexed { index, line ->
                    if (index > 0) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(colors.onSurfaceVariantSummary.copy(alpha = 0.14f)),
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        text = line,
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurface,
                    )
                }
            }
            snapshot.faultCount > 0 -> {
                Text(
                    text = "未获取（设备报告 ${snapshot.faultCount} 条，本次未取回明细）",
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            hasDynamic -> {
                Text(
                    text = "设备无异常记录",
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            else -> {
                Text(
                    text = "未读取",
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        }
    }

    Spacer(Modifier.height(16.dp))
    GroupTitle("电池与电芯")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        ValueLine(
            "电芯结构",
            formatCellStructure(snapshot.cellSeries, snapshot.cellParallel, emptyText = "未读取"),
        )
        ValueLine(
            "单芯容量",
            if (snapshot.singleCellCapacity > 0) "${snapshot.singleCellCapacity} mAh" else "未读取",
        )
    }
    Spacer(Modifier.height(12.dp))
    BatteryCodesCard(snapshot.batteryCodes)

    Spacer(Modifier.height(16.dp))
    GroupTitle("设备与固件")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        if (snapshot.productId == 0) {
            SettingsRow(
                title = "产品名称",
                summary = snapshot.modelLabel.ifEmpty { "未读取" },
            )
        } else {
            SettingsRow(
                title = "产品名称",
                summary = PbProtocol.productName(snapshot.productId),
            )
            ValueLine("型号", PbProtocol.modelName(snapshot.productId))
            ValueLine("产品 ID", formatProductIdHex(snapshot.productId))
        }
        ValueLine("硬件版本", snapshot.hwVersion.ifEmpty { "未读取" })
        ValueLine("BOOT 版本", snapshot.bootVersion.ifEmpty { "未读取" })
        ValueLine("APP 版本", snapshot.appVersion.ifEmpty { "未读取" })
        ValueLine("生产时间", snapshot.productionTime.ifEmpty { "未查询" })
        ValueLine("设备时间", snapshot.deviceTime.ifEmpty { "未查询" })
        SettingsRow(
            title = "生产编码",
            summary = snapshot.productionCode.ifEmpty { "未查询" },
        )
    }
}

private fun snapshotDeviceTitle(snapshot: ConnectionSnapshot): String {
    val id = snapshot.productId
    if (id == 0) return snapshot.modelLabel.ifEmpty { "未读取设备" }
    val model = PbProtocol.modelName(id)
    val cn = PbProtocol.productName(id)
    return if (cn == "酷态科移动电源") model else "$cn($model)"
}

private fun snapshotCountsLine(snapshot: ConnectionSnapshot): String? {
    if (snapshot.voltageMv <= 0) return null
    return "循环 ${snapshot.cycleCount} 次 · 异常 ${snapshot.faultCount} 条"
}

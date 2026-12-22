package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
        cornerRadius = 14.dp,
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
                    cornerRadius = 14.dp,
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

    SnapCard("状态") {
        SnapKV("电量 SOC", if (hasDynamic) "${snapshot.soc}%" else "未读取")
        SnapKV("健康度 SOH", if (hasDynamic) "${snapshot.soh}%" else "未读取")
        SnapKV(
            "电量",
            if (snapshot.fullChargeCapacity > 0) "${snapshot.remainingCapacity} / ${snapshot.fullChargeCapacity} mAh"
            else "未读取",
        )
        SnapKV("电压", if (hasDynamic) formatVoltageMv(snapshot.voltageMv) else "未读取")
        SnapKV(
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
    }

    Spacer(Modifier.height(10.dp))
    SnapCard("温度与循环") {
        SnapKV(
            "电芯温度",
            if (hasDynamic) {
                if (snapshot.cellMinTemp == snapshot.cellMaxTemp) "${snapshot.cellMaxTemp} ℃"
                else "${snapshot.cellMinTemp} ~ ${snapshot.cellMaxTemp} ℃"
            } else {
                "未读取"
            },
        )
        SnapKV("MOS 温度", if (hasDynamic) "${snapshot.mosMaxTemp} ℃" else "未读取")
        SnapKV("循环次数", if (hasDynamic) "${snapshot.cycleCount} 次" else "未读取")
        SnapKV("故障次数", if (hasDynamic) "${snapshot.faultCount} 次" else "未读取")
        SnapKV(
            "最后故障码",
            when {
                !hasDynamic -> "未读取"
                snapshot.lastFaultCode == 0 -> "无"
                else -> "${formatByteHex(snapshot.lastFaultCode)} ${PbProtocol.faultName(snapshot.lastFaultCode)}"
            },
        )
    }

    Spacer(Modifier.height(10.dp))
    SnapCard("设备") {
        if (snapshot.productId == 0) {
            SnapKV("设备", "未读取")
        } else {
            SnapKV("设备", PbProtocol.productName(snapshot.productId))
            SnapKV("型号", PbProtocol.modelName(snapshot.productId))
            SnapKV("产品 ID", formatProductIdHex(snapshot.productId))
        }
    }

    Spacer(Modifier.height(10.dp))
    SnapCard("固件") {
        SnapKV("硬件", snapshot.hwVersion.ifEmpty { "未读取" })
        SnapKV("BOOT", snapshot.bootVersion.ifEmpty { "未读取" })
        SnapKV("APP", snapshot.appVersion.ifEmpty { "未读取" })
    }

    Spacer(Modifier.height(10.dp))
    SnapCard("电池规格") {
        SnapKV(
            "电芯",
            if (snapshot.cellSeries > 0 || snapshot.cellParallel > 0) {
                "${snapshot.cellSeries} 串 ${snapshot.cellParallel} 并"
            } else {
                "未读取"
            },
        )
        SnapKV(
            "单芯容量",
            if (snapshot.singleCellCapacity > 0) "${snapshot.singleCellCapacity} mAh" else "未读取",
        )
    }

    if (snapshot.cellsMv.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        SnapCard("电芯电压") {
            snapshot.cellsMv.forEachIndexed { index, mv ->
                SnapKV("电芯 ${index + 1}", "$mv mV")
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    SnapCard("编码与记录") {
        if (snapshot.batteryCodes.isEmpty()) {
            SnapKV("电池编码", "未查询")
        } else {
            snapshot.batteryCodes.forEachIndexed { index, code ->
                if (index > 0) Spacer(Modifier.height(8.dp))
                Text(
                    text = code,
                    fontSize = ts.body1.fontSize,
                    color = colors.onSurface,
                    modifier = Modifier.padding(top = 6.dp),
                )
                val info = PbProtocol.parseBatteryCode(code)
                Spacer(Modifier.height(4.dp))
                CodeMetaRow("厂商", info.manufacturer)
                CodeMetaRow("型号", info.model)
                CodeMetaRow("生产日期", info.productionDate)
            }
        }
        SnapKV("生产编码", snapshot.productionCode.ifEmpty { "未查询" })
        SnapKV("设备时间", snapshot.deviceTime.ifEmpty { "未查询" })
        SnapKV("生产时间", snapshot.productionTime.ifEmpty { "未查询" })
    }

    if (snapshot.faultLines.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        SnapCard("异常记录") {
            snapshot.faultLines.forEachIndexed { index, line ->
                if (index > 0) Spacer(Modifier.height(6.dp))
                Text(
                    text = line,
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                    modifier = if (index == 0) Modifier.padding(top = 6.dp) else Modifier,
                )
            }
        }
    }
}

@Composable
private fun SnapCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Text(
        text = title,
        fontSize = ts.footnote1.fontSize,
        fontWeight = FontWeight.Medium,
        color = colors.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp),
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 14.dp,
        insideMargin = PaddingValues(start = 14.dp, top = 6.dp, end = 14.dp, bottom = 12.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun SnapKV(label: String, value: String) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = ts.body2.fontSize,
            color = colors.onSurfaceVariantSummary,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            fontSize = ts.body2.fontSize,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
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

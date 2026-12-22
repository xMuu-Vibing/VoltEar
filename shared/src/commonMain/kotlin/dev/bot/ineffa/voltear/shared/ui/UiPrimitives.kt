package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String = "",
    actions: (@Composable RowScope.() -> Unit)? = null,
    scrollBehavior: ScrollBehavior,
) {
    val colors = MiuixTheme.colorScheme
    TopAppBar(
        title = title,
        largeTitle = title,
        subtitle = subtitle,
        expandable = true,
        color = colors.surface,
        titleColor = colors.onSurface,
        largeTitleColor = colors.onSurface,
        subtitleColor = colors.onSurfaceVariantSummary,
        scrollBehavior = scrollBehavior,
        defaultWindowInsetsPadding = true,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Back.toImageVector(),
                        contentDescription = "返回",
                        tint = colors.onSurface,
                    )
                }
            }
        },
        actions = actions ?: {},
    )
}

@Composable
fun AppPage(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String = "",
    actions: (@Composable RowScope.() -> Unit)? = null,
    bottomPadding: Dp = 32.dp,
    isRefreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val scrollState = rememberScrollState()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        AppTopBar(
            title = title,
            onBack = onBack,
            subtitle = subtitle,
            actions = actions,
            scrollBehavior = scrollBehavior,
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val horizontalPadding = if (maxWidth >= 720.dp) 24.dp else 12.dp
            if (onRefresh != null) {
                val pullToRefreshState = rememberPullToRefreshState()
                PullToRefresh(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefresh,
                    pullToRefreshState = pullToRefreshState,
                    refreshTexts = emptyList(),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(scrollBehavior.nestedScrollConnection)
                            .verticalScroll(scrollState)
                            .padding(
                                start = horizontalPadding,
                                end = horizontalPadding,
                                top = 12.dp,
                                bottom = bottomPadding + navBottom,
                            ),
                        content = content,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollBehavior.nestedScrollConnection)
                        .verticalScroll(scrollState)
                        .padding(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = 12.dp,
                            bottom = bottomPadding + navBottom,
                        ),
                    content = content,
                )
            }
        }
    }
}

@Composable
fun AppLazyPage(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String = "",
    actions: (@Composable RowScope.() -> Unit)? = null,
    bottomPadding: Dp = 32.dp,
    listState: LazyListState = rememberLazyListState(),
    headerContent: (@Composable ColumnScope.() -> Unit)? = null,
    overlayContent: @Composable BoxScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        AppTopBar(
            title = title,
            onBack = onBack,
            subtitle = subtitle,
            actions = actions,
            scrollBehavior = scrollBehavior,
        )
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val horizontalPadding = if (maxWidth >= 720.dp) 24.dp else 12.dp
            val listBox: @Composable (Modifier) -> Unit = { boxModifier ->
                Box(modifier = boxModifier) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = 12.dp,
                            bottom = bottomPadding + navBottom,
                        ),
                        content = content,
                    )
                    overlayContent()
                }
            }
            if (headerContent != null) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = horizontalPadding, end = horizontalPadding, top = 8.dp),
                        content = headerContent,
                    )
                    listBox(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
            } else {
                listBox(Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun GroupTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Text(
        text = text,
        fontSize = ts.subtitle.fontSize,
        fontWeight = FontWeight.Medium,
        color = colors.onBackgroundVariant,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp),
    )
}

@Composable
fun SettingsCard(
    modifier: Modifier = Modifier,
    insideMargin: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = insideMargin,
        content = content,
    )
}

@Composable
fun SettingsChevron(contentDescription: String? = null) {
    Icon(
        imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
        contentDescription = contentDescription,
        modifier = Modifier.size(16.dp),
        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

@Composable
fun SettingsRow(
    title: String,
    summary: String = "",
    endActions: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val summaryText = summary.ifEmpty { null }
    when {
        onClick != null && endActions != null -> BasicComponent(
            title = title,
            summary = summaryText,
            endActions = endActions,
            onClick = onClick,
        )
        onClick != null -> BasicComponent(
            title = title,
            summary = summaryText,
            onClick = onClick,
        )
        endActions != null -> BasicComponent(
            title = title,
            summary = summaryText,
            endActions = endActions,
        )
        else -> BasicComponent(
            title = title,
            summary = summaryText,
        )
    }
}

@Composable
fun ValueLine(
    label: String,
    value: String,
    summary: String? = null,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    BasicComponent(
        title = label,
        summary = summary?.ifEmpty { null },
        endActions = {
            Text(
                text = value,
                fontSize = ts.body1.fontSize,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.End,
            )
        },
    )
}

@Composable
fun ConfirmDialog(
    show: Boolean,
    title: String,
    summary: String,
    confirmText: String = "确认",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    WindowDialog(
        show = show,
        title = title,
        summary = summary,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(
                text = "取消",
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                text = confirmText,
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.error,
                    textColor = MiuixTheme.colorScheme.onError,
                ),
            )
        }
    }
}

@Composable
fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        Column {
            Text(
                text = label,
                fontSize = ts.body2.fontSize,
                color = colors.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                fontSize = ts.title3.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
        }
    }
}

@Composable
fun ChipCard(
    label: String,
    value: String,
    chip: String,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        Column {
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
                Chip(chip)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                fontSize = ts.title3.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
            )
        }
    }
}

@Composable
fun KVCard(
    title: String,
    rows: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    chip: String? = null,
    chipContainerColor: Color = MiuixTheme.colorScheme.secondaryContainer,
    chipContentColor: Color = MiuixTheme.colorScheme.onSecondaryContainer,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = modifier,
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    fontSize = ts.body2.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                )
                if (!chip.isNullOrEmpty()) {
                    Spacer(Modifier.weight(1f))
                    Chip(
                        label = chip,
                        containerColor = chipContainerColor,
                        contentColor = chipContentColor,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            rows.forEachIndexed { index, (key, value) ->
                if (index > 0) Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = key,
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = value,
                        fontSize = ts.body1.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
fun ProgressBar(
    progress: Float,
    tint: Color,
    track: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(track, RoundedCornerShape(4.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(8.dp)
                .background(tint, RoundedCornerShape(4.dp)),
        )
    }
}

@Composable
fun Chip(
    label: String,
    containerColor: Color = MiuixTheme.colorScheme.secondaryContainer,
    contentColor: Color = MiuixTheme.colorScheme.onSecondaryContainer,
) {
    val ts = MiuixTheme.textStyles
    Box(
        modifier = Modifier
            .background(containerColor, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            fontSize = ts.footnote2.fontSize,
            color = contentColor,
        )
    }
}

@Composable
fun InfoBlock(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            fontSize = ts.footnote2.fontSize,
            color = colors.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            fontSize = ts.body1.fontSize,
            color = colors.onSurface,
        )
    }
}

@Composable
fun CodeMetaRow(
    label: String,
    value: String,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp),
    ) {
        Text(
            text = label,
            fontSize = ts.footnote2.fontSize,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.width(56.dp),
        )
        Text(
            text = value,
            fontSize = ts.body2.fontSize,
            color = colors.onSurface,
        )
    }
}

@Composable
fun CellVoltageCard(
    cells: List<Int>,
    emptyText: String = "尚未读取",
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (cells.isEmpty()) {
            Text(
                text = emptyText,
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
fun BatteryCodesCard(codes: List<String>) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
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

internal fun formatChargeState(currentMa: Int): String = when {
    currentMa > 10 -> "充电中"
    currentMa < -10 -> "放电中"
    else -> "静置"
}

internal fun deviceIdentityTexts(
    productId: Int?,
    fallbackHeadline: String,
    fallbackMeta: String,
): Pair<String, String> {
    if (productId == null) return fallbackHeadline to fallbackMeta
    val knownName = PbProtocol.knownProductName(productId)
    val headline = when {
        knownName != null -> knownName
        PbProtocol.isKnownModel(productId) -> PbProtocol.modelName(productId)
        else -> "未知型号"
    }
    val metaLine = if (knownName != null) {
        "型号 ${PbProtocol.modelName(productId)} · ${formatProductIdHex(productId)}"
    } else {
        "${PbProtocol.productName(productId)} · ${formatProductIdHex(productId)}"
    }
    return headline to metaLine
}

@Composable
fun DeviceIdentityCard(
    headline: String,
    metaLine: String,
    badge: String? = null,
    fillHeight: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = modifier,
        cornerRadius = 18.dp,
        insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = if (fillHeight) {
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight()
            } else {
                Modifier.fillMaxWidth()
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    fontSize = ts.title4.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = metaLine,
                    fontSize = ts.footnote1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            if (!badge.isNullOrEmpty()) {
                Spacer(Modifier.width(10.dp))
                Chip(badge)
            }
        }
    }
}

@Composable
fun SocOverviewRow(
    statusLabel: String,
    statusHighlighted: Boolean,
    soc: Int?,
    remainingCapacity: Int?,
    fullChargeCapacity: Int?,
    soh: Int?,
    chargeLabel: String?,
) {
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
        ) {
            Column(modifier = Modifier.fillMaxHeight()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = statusLabel,
                        fontSize = ts.body2.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = if (statusHighlighted) colors.primary else colors.onSurfaceVariantSummary,
                    )
                    if (!chargeLabel.isNullOrEmpty()) {
                        Spacer(Modifier.weight(1f))
                        Chip(chargeLabel)
                    }
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = soc?.toString() ?: "--",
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
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.height(12.dp))
                ProgressBar(
                    progress = (soc ?: 0) / 100f,
                    tint = colors.primary,
                    track = colors.secondaryContainer,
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
                value = if (remainingCapacity != null && fullChargeCapacity != null) {
                    "$remainingCapacity / $fullChargeCapacity"
                } else {
                    "--"
                },
                chip = "mAh",
                modifier = Modifier.weight(1f),
            )
            ChipCard(
                label = "健康度",
                value = soh?.let { "$it%" } ?: "--",
                chip = "SOH",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
fun TelemetryMetricsGrid(
    hasDynamic: Boolean,
    voltageMv: Int,
    currentMa: Int,
    cellMinTemp: Int,
    cellMaxTemp: Int,
    mosMaxTemp: Int,
    cycleCount: Int,
    faultCount: Int,
) {
    val colors = MiuixTheme.colorScheme
    val maxTemp = if (hasDynamic) maxOf(cellMaxTemp, mosMaxTemp) else null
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

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        KVCard(
            title = "电气",
            chip = if (hasDynamic) formatPowerW(voltageMv, currentMa) else null,
            rows = listOf(
                "电压" to (if (hasDynamic) formatVoltageMv(voltageMv) else "--"),
                "电流" to (if (hasDynamic) "$currentMa mA" else "--"),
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
                "电芯" to (if (hasDynamic) {
                    if (cellMinTemp == cellMaxTemp) "$cellMaxTemp ℃"
                    else "$cellMinTemp ~ $cellMaxTemp ℃"
                } else {
                    "--"
                }),
                "MOS" to (if (hasDynamic) "$mosMaxTemp ℃" else "--"),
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
            value = if (hasDynamic) "$cycleCount 次" else "--",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        StatCard(
            label = "故障次数",
            value = if (hasDynamic) "$faultCount 次" else "--",
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
fun FirmwareInfoSection(
    hwVersion: String,
    bootVersion: String,
    appVersion: String,
    productionTime: String,
    deviceTime: String,
    productionCode: String,
    productionCodeRaw: String = "",
    emptyVersionText: String = "--",
) {
    GroupTitle("固件与出厂信息")
    Spacer(Modifier.height(8.dp))
    SettingsCard {
        ValueLine("硬件版本", hwVersion.ifEmpty { emptyVersionText })
        ValueLine("BOOT 版本", bootVersion.ifEmpty { emptyVersionText })
        ValueLine("APP 版本", appVersion.ifEmpty { emptyVersionText })
        ValueLine("生产时间", productionTime.ifEmpty { "未查询" })
        ValueLine("设备时间", deviceTime.ifEmpty { "未查询" })
        when {
            productionCode.isNotEmpty() -> ValueLine("生产编码", productionCode)
            productionCodeRaw.isNotEmpty() -> ValueLine(
                label = "生产编码",
                value = "无法解码",
                summary = productionCodeRaw,
            )
            else -> ValueLine("生产编码", "未查询")
        }
    }
}

internal fun cellVoltageHeader(cells: List<Int>): String = when {
    cells.size >= 2 -> "电芯电压 · ${cells.size} 节 · 压差 ${cells.max() - cells.min()} mV"
    cells.size == 1 -> "电芯电压 · 1 节"
    else -> "电芯电压"
}

internal fun formatCellStructure(series: Int, parallel: Int, emptyText: String = "--"): String = when {
    series > 0 && parallel > 0 -> "$series 串 $parallel 并"
    series > 0 -> "$series 串"
    parallel > 0 -> "$parallel 并"
    else -> emptyText
}

internal fun formatVoltageMv(mv: Int): String {
    val sign = if (mv < 0) "-" else ""
    val absMv = abs(mv)
    return "$sign${absMv / 1000}.${(absMv % 1000).toString().padStart(3, '0')} V"
}

internal fun formatProductIdHex(productId: Int): String =
    "0x" + (productId and 0xFFFF).toString(16).uppercase().padStart(4, '0')

internal fun formatPowerW(voltageMv: Int, currentMa: Int): String {
    val microWatts = abs(voltageMv.toLong() * currentMa.toLong())
    val tenths = (microWatts + 50_000L) / 100_000L
    return "${tenths / 10}.${tenths % 10} W"
}

internal fun formatByteHex(code: Int): String =
    "0x" + (code and 0xFF).toString(16).uppercase().padStart(2, '0')

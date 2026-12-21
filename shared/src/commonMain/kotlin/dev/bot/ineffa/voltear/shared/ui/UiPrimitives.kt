package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AppTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    scrollBehavior: ScrollBehavior,
) {
    val colors = MiuixTheme.colorScheme
    TopAppBar(
        title = title,
        largeTitle = title,
        expandable = true,
        color = androidx.compose.ui.graphics.Color.Transparent,
        titleColor = colors.onSurface,
        largeTitleColor = colors.onSurface,
        scrollBehavior = scrollBehavior,
        defaultWindowInsetsPadding = false,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(MiuixIcons.Symbol.Back.toImageVector(), contentDescription = "返回", tint = colors.onSurface)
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
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val scrollBehavior = MiuixScrollBehavior()
        val headerHeight = if (wide) 112.dp else 144.dp
        val colors = MiuixTheme.colorScheme
        Box(Modifier.fillMaxSize()) {
            val horizontalPadding = if (wide) 24.dp else 12.dp
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = horizontalPadding,
                        end = horizontalPadding,
                        top = headerHeight + if (wide) 16.dp else 12.dp,
                        bottom = if (wide) 16.dp else 12.dp,
                    ),
                content = content,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(headerHeight)
                    .drawBehind {
                        drawRect(
                            Brush.verticalGradient(
                                listOf(
                                    colors.surface.copy(alpha = 0.96f),
                                    colors.surface.copy(alpha = 0.72f),
                                    colors.surface.copy(alpha = 0f),
                                ),
                            ),
                        )
                    }
                    .zIndex(1f),
            ) {
                AppTopBar(title, onBack, actions, scrollBehavior)
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        fontSize = MiuixTheme.textStyles.footnote2.fontSize,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp),
    )
}

@Composable
fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(vertical = 2.dp),
        content = content,
    )
}

@Composable
fun SettingsRow(title: String, summary: String = "", onClick: (() -> Unit)? = null) {
    BasicComponent(title = title, summary = summary, onClick = onClick ?: {})
}

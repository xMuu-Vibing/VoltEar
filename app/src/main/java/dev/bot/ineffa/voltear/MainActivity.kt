package dev.bot.ineffa.voltear

import android.content.Context
import android.app.Activity
import android.content.Intent
import android.widget.Toast
import android.media.midi.MidiManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import androidx.compose.ui.input.nestedscroll.nestedScroll
import top.yukonga.miuix.kmp.theme.ThemeController
import androidx.compose.runtime.mutableStateListOf
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.FloatingNavigationBar
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.DropdownImpl
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowListPopup
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.basic.ButtonDefaults

class MainActivity : ComponentActivity() {

    private val appActive = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appActive.value = true
        setContent {
            MiuixTheme(controller = remember { ThemeController() }) {
                // ── 状态栏 / 导航栏深浅色 ──────────────────────────────────
                // 之前的问题：全工程没有一行代码在运行时设置状态栏图标色，
                // 只靠 themes.xml。而 values/themes.xml（浅色）里根本没写 windowLightStatusBar，
                // 系统默认 false → 状态栏图标恒为浅色，浅色模式下就是白字压白底，几乎看不见。
                // values-night 那份写了 false 是对的，深色下浅色图标，所以深色一直正常。
                // 另一个缺口：连系统主题切换也不会重新下发图标色，切完可能留着上一次的设置。
                // 修法：跟随 Compose 的 isSystemInDarkTheme()，每次重组用 SideEffect 重新下发，
                // 深浅两态与 miuix 的 ThemeController（默认 System）口径一致。
                val sysDark = isSystemInDarkTheme()
                val hostView = LocalView.current
                if (!hostView.isInEditMode) {
                    SideEffect {
                        val win = (hostView.context as? Activity)?.window ?: return@SideEffect
                        val ctrl = WindowCompat.getInsetsController(win, hostView)
                        ctrl.isAppearanceLightStatusBars = !sysDark
                        ctrl.isAppearanceLightNavigationBars = !sysDark
                    }
                }

                var page by remember { mutableStateOf(0) }
                // 历史页的批量选择态提到这里：选择模式下底部要让位给 FloatingToolbar，
                // 底栏与工具栏同占底部一片区域，不能让它们叠在一起打架。
                var historySelecting by remember { mutableStateOf(false) }
                // 离开历史页时复位选择态。historySelecting 声明在这里、不随页面销毁，
                // 若不复位，返回键或底栏切页离开后它仍是 true，下次进历史页会一进去
                // 就是选择模式，连带底栏也被隐藏条件挡掉——等于带着脏状态跨页面残留。
                LaunchedEffect(page) {
                    if (page != 1) historySelecting = false
                }
                // 展开后详情页要看哪一条（0 表示没在详情页）
                var detailId by remember { mutableStateOf(0L) }
                // 详情页里删掉记录需要落盘，这里取一次 context 供回调使用
                val ctx = LocalContext.current
                // ── 设备连接：状态与收发编排必须放在 AnimatedContent 之外 ────────
                // 原先这些状态声明在 VoltEarScreen 内部，被页面切换动画包着。切页时
                // 旧页离场、页面内 remember 全部销毁，但底层 MIDI 端口没人 close()；
                // 切回来重建会话就抢不到端口，日志反复「openInputPort 返回空，无法发送」，
                // 界面永远停在「正在连接」。提到这里后页面只读，切页不再打断连接。
                val device = remember { DeviceController(ctx) }
                LaunchedEffect(Unit) { device.loadSnapshots() }
                val live = appActive.value
                LaunchedEffect(live) {
                    if (!live) return@LaunchedEffect
                    coroutineScope {
                        launch { device.scanLoop { true } }
                        launch { device.pollLoop { true } }
                    }
                }
                // 下拉刷新兜底：6 秒没等到回帧也把转圈收掉
                LaunchedEffect(device.refreshing) {
                    if (device.refreshing) {
                        delay(6000)
                        device.refreshing = false
                    }
                }

                // 侧滑/返回键分派：根页（设备页）不拦截，交给系统正常退出；
                // 其余页面逐级回退，不直接退出 App。
                // 注意：BackHandler 后注册者优先，所以页面内部叠加的详情层
                // （如许可全文）会先于这里被消费，无需在此感知。
                BackHandler(enabled = page != 0) {
                    page = when (page) {
                        3, 4, 5 -> 2      // 日志 / 许可 / 支持设备 → 回调试页
                        6 -> 1            // 快照详情 → 回历史页
                        else -> 0         // 历史页 / 调试页 → 回到设备页
                    }
                }

                // 根 Scaffold：miuix 的弹层（OverlayBottomSheet / OverlayDialog / Popup）
                // 都只把内容登记进 LocalDialogStates，真正渲染靠 popupHost。
                // Scaffold 的 popupHost 参数默认值就是 { MiuixPopupHost() }，
                // 且它 remember 出一个 dialogStates 实例 provide 下去——弹层与宿主读到的是同一个 list。
                // 裸 Box 下二者各拿一个默认实例（staticCompositionLocalOf 默认值每次新建），登记了也画不出来。
                Scaffold { _ ->
                Box(modifier = Modifier.fillMaxSize()) {
                    // 页面切换动画：底栏三个 Tab 之间淡入淡出，进出二级页从右侧滑。
                    // 判据是页码 3 起算二级页——0/1/2 是底栏三页，彼此平级，横滑会显得像在翻页签。
                    AnimatedContent(
                        targetState = page,
                        // 转场规则照 miuix 官方 NavTransitions.MiuixDefault 的位移设计：
                        // 出处 miuix-src/miuix-nav/src/commonMain/kotlin/top/yukonga/miuix/kmp/nav/transition/NavTransitions.kt:43-62
                        //   进入页：整幅宽度从右侧滑入（translationX = +width -> 0），不做淡入
                        //   被覆盖页：向左侧视差四分之一宽度，透明度轻降到 0.9（不是淡到透明）
                        // 驱动曲线用同一套 spring，不是固定时长的 tween。
                        transitionSpec = {
                            val fromSub = initialState >= 3
                            val toSub = targetState >= 3
                            when {
                                // 进二级页：新页整幅滑入，旧页四分之一视差 + 微降透明
                                toSub && !fromSub ->
                                    slideInHorizontally(MiuixNavSpring) { it } togetherWith
                                        (slideOutHorizontally(MiuixNavSpring) { -it / 4 } +
                                            fadeOut(MiuixNavAlphaSpring, targetAlpha = 0.9f))
                                // 退二级页：完全反向
                                fromSub && !toSub ->
                                    (slideInHorizontally(MiuixNavSpring) { -it / 4 } +
                                        fadeIn(MiuixNavAlphaSpring, initialAlpha = 0.9f)) togetherWith
                                        slideOutHorizontally(MiuixNavSpring) { it }
                                // 平级 Tab 切换：官方这一层是横向 Pager（springAnimateToPage），
                                // 本工程三页不是 Pager，改用同一 spring 驱动的淡入淡出。
                                else -> fadeIn(MiuixNavAlphaSpring) togetherWith fadeOut(MiuixNavAlphaSpring)
                            }
                        },
                        label = "pageTransition",
                    ) { p ->
                    when (p) {
                        0 -> VoltEarScreen(device = device, appActive = appActive.value)
                        1 -> SnapshotViewScreen(
                            selecting = historySelecting,
                            onSelectingChange = { historySelecting = it },
                            onExpand = { id ->
                                detailId = id
                                historySelecting = false
                                page = 6
                            },
                        )
                        2 -> DebugScreen(
                            onOpenLog = { page = 3 },
                            onOpenDevices = { page = 5 },
                            onOpenAbout = { page = 7 },
                        )
                        3 -> LogViewScreen(onBack = { page = 2 })
                        4 -> LicenseScreen(onBack = { page = 2 })
                        5 -> DeviceListScreen(onBack = { page = 2 })
                        7 -> AboutScreen(onOpenLicenses = { page = 4 }, onBack = { page = 2 })
                        else -> SnapshotDetailScreen(
                            connectionId = detailId,
                            onBack = { page = 1 },
                            onDelete = { id ->
                                SnapshotStore.delete(ctx, id)
                                page = 1
                            },
                        )
                    }
                    }

                    // 底部导航：Column 占满 + Bottom 定位（BoxScope.align 对收缩宽度的子级无效）。
                    // 二级页（日志 / 许可 / 使用说明 / 支持设备）不显示底栏，避免与返回导航混淆。
                    if (page <= 2 && !(page == 1 && historySelecting)) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            // 不传 modifier：组件内部已用 bottomPaddingValue(26dp + navBar) 在胶囊外层留底距，
                            // 且 modifier 在 squircleBackground 之后应用，任何 padding 都会撑进胶囊内部。
                            FloatingNavigationBar(
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                FloatingNavigationBarItem(
                                    selected = page == 0,
                                    onClick = { page = 0 },
                                    icon = MiuixIcons.Symbol.HomeScreen.toImageVector(),
                                    label = "设备",
                                )
                                FloatingNavigationBarItem(
                                    selected = page == 1,
                                    onClick = { page = 1 },
                                    icon = MiuixIcons.Symbol.Playlist.toImageVector(),
                                    label = "历史",
                                )
                                FloatingNavigationBarItem(
                                    selected = page >= 2,
                                    onClick = { page = 2 },
                                    icon = MiuixIcons.Symbol.Info.toImageVector(),
                                    label = "调试",
                                )
                            }
                        }
                    }
                }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        appActive.value = true
    }

    override fun onStop() {
        super.onStop()
        appActive.value = false
    }
}

object LogStore {
    val lines = mutableStateListOf<String>()
    const val MAX = 400
    fun add(line: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        lines.add(t + "  " + line)
        while (lines.size > MAX) lines.removeAt(0)
    }
    fun dump(): String = if (lines.isEmpty()) "(暂无日志)" else lines.joinToString("\n")
}

@Composable
private fun TopBarScaffold(
    title: String,
    onBack: (() -> Unit)?,
    subtitle: String = "",
    actions: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable (ScrollBehavior) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val scrollBehavior = MiuixScrollBehavior()
    Column(modifier = Modifier.fillMaxSize().background(colors.surface)) {
        TopAppBar(
            title = title,
            largeTitle = title,
            subtitle = subtitle,
            scrollBehavior = scrollBehavior,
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
        content(scrollBehavior)
    }
}

@Composable
private fun DebugScreen(
    onOpenLog: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val ctx = LocalContext.current
    val scrollState = rememberScrollState()
    // 导出/清空日志的提示文案，操作后短暂显示在对应行副标题上
    var exportMsg by remember { mutableStateOf("") }

    TopBarScaffold(title = "调试", onBack = null) { scrollBehavior ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(16.dp))

            GroupTitle("帮助")
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(vertical = 2.dp),
            ) {
                BasicComponent(
                    title = "支持的设备",
                    summary = GuideModelOrder.size.toString() + " 个已知型号",
                    onClick = onOpenDevices,
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("日志")
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(vertical = 2.dp),
            ) {
                BasicComponent(
                    title = "查看日志",
                    summary = "共 " + LogStore.lines.size + " 行",
                    onClick = onOpenLog,
                )
                BasicComponent(
                    title = "导出日志",
                    summary = if (exportMsg.isEmpty()) "调用系统分享" else exportMsg,
                    onClick = { exportMsg = shareLog(ctx) },
                )
                BasicComponent(
                    title = "清空日志",
                    summary = "当前 " + LogStore.lines.size + " 行",
                    onClick = { LogStore.lines.clear(); exportMsg = "已清空" },
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("关于")
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(vertical = 2.dp),
            ) {
                BasicComponent(
                    title = "关于 VoltEar",
                    summary = "版本信息与开源许可",
                    onClick = onOpenAbout,
                )
            }

            Spacer(Modifier.height(120.dp))
        }
    }
}


@Composable
private fun AboutScreen(onOpenLicenses: () -> Unit, onBack: () -> Unit) {
    val scrollState = rememberScrollState()

    TopBarScaffold(title = "关于", onBack = onBack) { scrollBehavior ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(16.dp))

            GroupTitle("App 版本信息")
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(vertical = 2.dp),
            ) {
                Line("版本", BuildConfig.VERSION_NAME + "（" + BuildConfig.VERSION_CODE + "）")
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("开源许可")
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(vertical = 2.dp),
            ) {
                BasicComponent(
                    title = "第三方许可",
                    summary = LibEntries.size.toString() + " 个开源库",
                    onClick = onOpenLicenses,
                )
            }

            Spacer(Modifier.height(16.dp))
            GroupTitle("协议来源")
            Spacer(Modifier.height(8.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(vertical = 8.dp),
            ) {
                Line("官方来源", "CUKTECH 官方调试页")
                Line("网址", "https://cuktech.com.cn/powerbank_support.html")
                Line("同步日期", "2026-12-22")
            }

            Spacer(Modifier.height(120.dp))
        }
    }
}

/** 一条第三方库记录：名称、版本、许可证标识。 */
private data class LibEntry(val name: String, val version: String, val license: String)

/**
 * 打进本包的第三方库清单。
 * 来源：Gradle releaseRuntimeClasspath 的 resolvedArtifacts，逐条读各自 POM 的 <licenses> 元数据，
 * 非凭记忆填写。版本号取最终解析结果（依赖冲突已由 Gradle 收敛）。
 */
private val LibEntries: List<LibEntry> = listOf(
        LibEntry("Activity", "1.9.3", "Apache-2.0"),
        LibEntry("Activity Compose", "1.9.3", "Apache-2.0"),
        LibEntry("Activity KTX", "1.9.3", "Apache-2.0"),
        LibEntry("Android Arch Core Common", "2.2.0", "Apache-2.0"),
        LibEntry("Android Arch Core Runtime", "2.2.0", "Apache-2.0"),
        LibEntry("AndroidX Autofill", "1.0.0", "Apache-2.0"),
        LibEntry("AndroidX Core", "1.16.0", "Apache-2.0"),
        LibEntry("AndroidX Core KTX", "1.16.0", "Apache-2.0"),
        LibEntry("AndroidX Core Viewtree", "1.0.0", "Apache-2.0"),
        LibEntry("AndroidX Customview Poolingcontainer", "1.0.0", "Apache-2.0"),
        LibEntry("AndroidX Emoji2", "1.4.0", "Apache-2.0"),
        LibEntry("AndroidX Graphics Path", "1.0.1", "Apache-2.0"),
        LibEntry("AndroidX Interpolator", "1.0.0", "Apache-2.0"),
        LibEntry("AndroidX NavEvent Navigationevent", "1.1.2", "Apache-2.0"),
        LibEntry("AndroidX NavEvent Navigationevent Compose", "1.1.2", "Apache-2.0"),
        LibEntry("AndroidX Profileinstaller", "1.4.0", "Apache-2.0"),
        LibEntry("AndroidX Startup Runtime", "1.1.1", "Apache-2.0"),
        LibEntry("AndroidX Tracing", "1.2.0", "Apache-2.0"),
        LibEntry("AndroidX Versionedparcelable", "1.1.1", "Apache-2.0"),
        LibEntry("Animation", "1.12.2", "Apache-2.0"),
        LibEntry("Animation Core", "1.12.2", "Apache-2.0"),
        LibEntry("Annotation", "1.9.1", "Apache-2.0"),
        LibEntry("Annotation Experimental", "1.4.1", "Apache-2.0"),
        LibEntry("Collection", "1.5.0", "Apache-2.0"),
        LibEntry("Collection KTX", "1.5.0", "Apache-2.0"),
        LibEntry("Concurrent Futures", "1.1.0", "Apache-2.0"),
        LibEntry("Foundation", "1.12.2", "Apache-2.0"),
        LibEntry("Foundation Layout", "1.12.2", "Apache-2.0"),
        LibEntry("Guava Listenablefuture", "1.0", "Apache-2.0"),
        LibEntry("JetBrains Annotations", "23.0.0", "Apache-2.0"),
        LibEntry("Jspecify", "1.0.0", "Apache-2.0"),
        LibEntry("Kotlin Stdlib", "2.4.21", "Apache-2.0"),
        LibEntry("Kotlinx Coroutines", "1.9.0", "Apache-2.0"),
        LibEntry("Kotlinx Coroutines Core", "1.9.0", "Apache-2.0"),
        LibEntry("Kotlinx Serialization Core", "1.7.3", "Apache-2.0"),
        LibEntry("Lifecycle Common", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Livedata Core", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Process", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Runtime", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Runtime Compose", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Runtime KTX", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Viewmodel", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Viewmodel KTX", "2.9.4", "Apache-2.0"),
        LibEntry("Lifecycle Viewmodel Savedstate", "2.9.4", "Apache-2.0"),
        LibEntry("Material3 Window Size Class", "1.12.0-alpha03", "Apache-2.0"),
        LibEntry("MaterialKolor Material Color Utilities", "5.0.1", "MIT"),
        LibEntry("Miuix Core", "0.9.4", "Apache-2.0"),
        LibEntry("Miuix Icons", "0.9.4", "Apache-2.0"),
        LibEntry("Miuix Shader", "0.9.4", "Apache-2.0"),
        LibEntry("Miuix Squircle", "0.9.4", "Apache-2.0"),
        LibEntry("Miuix UI", "0.9.4", "Apache-2.0"),
        LibEntry("Poko Annotations", "0.23.1", "Apache-2.0"),
        LibEntry("Runtime", "1.12.2", "Apache-2.0"),
        LibEntry("Runtime Annotation", "1.12.1", "Apache-2.0"),
        LibEntry("Runtime Retain", "1.12.1", "Apache-2.0"),
        LibEntry("Runtime Saveable", "1.12.2", "Apache-2.0"),
        LibEntry("Savedstate", "1.4.0", "Apache-2.0"),
        LibEntry("Savedstate Compose", "1.4.0", "Apache-2.0"),
        LibEntry("Savedstate KTX", "1.4.0", "Apache-2.0"),
        LibEntry("UI", "1.12.2", "Apache-2.0"),
        LibEntry("UI Geometry", "1.12.2", "Apache-2.0"),
        LibEntry("UI Graphics", "1.12.2", "Apache-2.0"),
        LibEntry("UI Text", "1.12.2", "Apache-2.0"),
        LibEntry("UI Unit", "1.12.2", "Apache-2.0"),
        LibEntry("UI Util", "1.12.2", "Apache-2.0"),
        LibEntry("Window", "1.5.0", "Apache-2.0"),
        LibEntry("Window Core", "1.5.0", "Apache-2.0"),
)

/** 从 assets 读许可证全文；读不到就如实说读不到，不假装。 */
private fun readLicenseText(ctx: Context, asset: String): String =
    try {
        ctx.assets.open(asset).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        "未能读取许可证正文（" + asset + "）：" + e.message
    }

/**
 * 单条开源库的展示行，直接用 miuix 的列表行原语 BasicComponent。
 * 之前是手搓 Column：主字 body1(16sp)、次行 footnote2(11sp)、行高靠 10dp padding 撑着，
 * 三处都比官方小一档，所以整排看着不像 miuix（成本 msg5611 指出的就是这里）。
 */
@Composable
private fun LibRow(name: String, version: String, license: String) {
    // 直接用 miuix 的列表行原语，行高/字号/内边距全部交回官方默认值：
    //   title   = headline1 (17sp) + Medium
    //   summary = body2 (14sp)
    //   heightIn(min = 56.dp)，insideMargin = 16.dp
    // 不自己画分割线——官方 example 里连排多行 BasicComponent 是不画的，
    // 靠 56dp 行高自然分开。要画也该用库里的 HorizontalDivider (dividerLine token)。
    BasicComponent(
        title = name,
        summary = "v" + version + " · " + license,
    )
}

@Composable
private fun LicenseScreen(onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    var detail by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = detail != null) { detail = null }

    Box(modifier = Modifier.fillMaxSize()) {
        TopBarScaffold(title = "第三方许可", onBack = onBack) { scrollBehavior ->
            // 滚动骨架沿用实验验证过的组合：LazyColumn + scrollBehavior 的 nestedScroll。
            // 下拉刷新已移除——许可页没有可刷新的数据源，实验期的 700ms 模拟刷新是假动作，
            // 正式版不该留一个按下去什么都不发生的交互。
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    top = 12.dp,
                    bottom = 120.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
            ) {
                // 列表头：让这堆数据有个入口交代，不是凭空开始堆。
                item {
                    Text(
                        text = "共 " + LibEntries.size + " 项开源许可（Apache-2.0 " +
                            LibEntries.count { it.license == "Apache-2.0" } + " 项 / MIT " +
                            LibEntries.count { it.license == "MIT" } + " 项）",
                        style = ts.footnote1,
                        color = colors.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 2.dp, bottom = 8.dp),
                    )
                }

                // 许可证全文入口：两种许可证各一条，收在一张卡里。
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(vertical = 2.dp),
                    ) {
                        BasicComponent(
                            title = "Apache License 2.0",
                            summary = "查看全文",
                            onClick = { detail = "apache-2.0.txt" },
                        )
                        BasicComponent(
                            title = "MIT License",
                            summary = "查看全文",
                            onClick = { detail = "mit.txt" },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    GroupTitle("库列表")
                    Spacer(Modifier.height(4.dp))
                }

                // 库清单：整张清单收进一张 Card，每行是官方 BasicComponent。
                // Card 的内边距必须留 0——BasicComponent 自己带 16dp，再叠 Card 的就成双层，
                // 行高节奏就破了。CardDefaults.InsideMargin 本来就是 0.dp。
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        Column {
                            LibEntries.forEach { e ->
                                LibRow(
                                    name = e.name,
                                    version = e.version,
                                    license = e.license,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    detail?.let { asset ->
        LicenseDetailScreen(asset = asset, onClose = { detail = null })
    }
}

@Composable
private fun LicenseDetailScreen(asset: String, onClose: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val ctx = LocalContext.current
    val scrollState = rememberScrollState()
    val body = remember(asset) { readLicenseText(ctx, asset) }

    TopBarScaffold(title = "许可证正文", onBack = onClose) { scrollBehavior ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(12.dp),
            ) {
                Text(
                    text = body,
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            Spacer(Modifier.height(120.dp))
        }
    }
}

/**
 * 历史快照页。底栏第二页，不是子页面 —— 所以没有返回箭头。
 * 快照按连接逐条留存，可整份导出成 JSON 走系统分享。
 */
@Composable
private fun SnapshotViewScreen(
    selecting: Boolean,
    onSelectingChange: (Boolean) -> Unit,
    onExpand: (Long) -> Unit,
) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    var items by remember { mutableStateOf(SnapshotStore.all()) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var confirmingClear by remember { mutableStateOf(false) }

    // 进页面时读一次盘，保证看到的是最新落盘结果
    LaunchedEffect(Unit) {
        SnapshotStore.load(ctx)
        items = SnapshotStore.all()
    }
    // 记录被删到空时退出选择模式，避免残留已不存在的选中项
    LaunchedEffect(items.size) {
        if (items.isEmpty()) {
            onSelectingChange(false)
            selected = emptySet()
        }
    }

    // 选择态下按返回键先退出选择，留在本页；不在选择态则不拦，交给根容器照常回设备页。
    // 依据：BackHandler 后注册者优先，页面内这段会先于根容器那条被消费。
    // 长按多选后按返回，Android 上的通行预期是退出多选，不是退出整个页面。
    BackHandler(enabled = selecting) {
        onSelectingChange(false)
        selected = emptySet()
    }

    // 两个操作从页面头部卡片迁到顶栏右侧。
    // 选择模式下隐藏——此时它们已被底部 FloatingToolbar 的全选/取消/删除接管，
    // 顶栏再留一份会同时存在两套批量入口，容易误触。
    // 列表为空时也隐藏：没东西可选、没东西可清。
    val historyActions: (@Composable RowScope.() -> Unit)? =
        if (selecting || items.isEmpty()) null else {
            {
                IconButton(onClick = {
                    onSelectingChange(true)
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

    TopBarScaffold(
        title = "历史",
        onBack = null,
        actions = historyActions,
    ) { sb ->
        Box(modifier = Modifier.fillMaxSize()) {
            // 历史页上限 500 条，用 LazyColumn 按需组合。
            // 许可页自 v3.34.11 起就是 LazyColumn，已真机验过能滚；旧禁令按结构适用性理解。
            // 每条记录必须是独立的 lazy item，否则 480 张卡会被一次性组合出来，
            // LazyColumn 形同摆设——成本 msg5606「会卡」的根因就是这里：
            // 之前整页只有一个 item{}，内部 forEachIndexed 把全部卡片铺完。
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(sb.nestedScrollConnection),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 140.dp),
            ) {
                if (items.isEmpty()) {
                    item(key = "empty") { SnapshotEmptyState() }
                } else {
                    itemsIndexed(items, key = { _, s -> s.connectionId }) { idx, snap ->
                        val isSel = selected.contains(snap.connectionId)
                        SnapshotRowCard(
                            snap = snap,
                            isFirst = idx == 0,
                            selecting = selecting,
                            isSelected = isSel,
                            onToggle = {
                                selected = if (isSel) selected - snap.connectionId
                                else selected + snap.connectionId
                            },
                            onExpand = { onExpand(snap.connectionId) },
                        )
                    }
                }
            }

            // 选择模式：底部换成 FloatingToolbar。
            // 与 FloatingNavigationBar 冲突的解法是「让位」——选择模式下不显示导航栏，
            // 因为此时用户意图明确是批量操作，导航栏只会挤占操作区并造成误触。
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
                                    onSelectingChange(false)
                                    selected = emptySet()
                                },
                                onDelete = {
                                    val ids = selected
                                    if (ids.isNotEmpty()) {
                                        selected = emptySet()
                                        onSelectingChange(false)
                                        SnapshotStore.deleteMany(ctx, ids)
                                        items = SnapshotStore.all()
                                    }
                                },
                            )
                        }
                    }
                }
            }

            ConfirmDialog(
                show = confirmingClear,
                title = "清空全部历史快照？",
                summary = "共 " + items.size + " 条，删除后无法恢复。",
                confirmText = "清空",
                onConfirm = {
                    confirmingClear = false
                    SnapshotStore.clear(ctx)
                    items = SnapshotStore.all()
                },
                onDismiss = { confirmingClear = false },
            )
        }
    }
}

/**
 * 批量操作栏的三个按钮。
 * 删除走确认对话框：点删除先弹 dialog 问一句，确认后才真删。
 * 不再用「点一下变小字、3 秒复位」那套，小字容易被忽略也容易误判已确认。
 */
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
            text = "已选 " + selected.size + " / 共 " + total + " 条",
            fontSize = ts.footnote1.fontSize,
            color = colors.onSurfaceVariantSummary,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(
                text = if (selected.size == total) "全不选" else "全选",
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
                onClick = {
                    if (selected.isEmpty()) return@TextButton
                    askDelete = true
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    ConfirmDialog(
        show = askDelete,
        title = "删除 " + selected.size + " 条记录？",
        summary = "删除后无法恢复。",
        confirmText = "删除",
        onConfirm = {
            askDelete = false
            onDelete()
        },
        onDismiss = { askDelete = false },
    )
}

/**
 * 通用删除确认对话框。
 * 走 WindowDialog（平台 Dialog），不需要 popup 宿主，也不会被 Sheet / Toolbar 的层级影响。
 * 删除是危险操作，确认按钮用 error 色区分。
 */
@Composable
private fun ConfirmDialog(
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

/**
 * 把全部历史快照写成一份 JSON 文件并调系统分享。
 * 落盘位置与日志一致（cacheDir/logs），复用同一个 FileProvider 配置，不用改 manifest。
 */
/**
 * 导出一条快照并调系统分享。
 * 文件名带连接时间戳，同一天导多次也不会互相覆盖。
 */
private fun shareOne(
    ctx: Context,
    connectionId: Long,
    ext: String,
    mime: String,
    baseName: String,
    content: String,
): String {
    return try {
        val dir = File(ctx.cacheDir, "logs")
        if (!dir.exists()) dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(connectionId))
        val f = File(dir, baseName + "-" + stamp + "." + ext)
        f.writeText(content)
        val uri = FileProvider.getUriForFile(ctx, BuildConfig.APPLICATION_ID + ".fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "VoltEar 连接快照")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "分享快照"))
        "已生成 " + f.name
    } catch (e: Exception) {
        "导出失败: " + e.message
    }
}

/**
 * 支持的设备型号顺序，照官方调试页 pb.expf37.su 的「支持型号」表（supportModelTable）渲染顺序。
 * 型号名与中文商品名一律从 PbProtocol.MODEL / PRODUCT_NAME 取，不在界面层另存一份，避免两处数据漂移。
 */
private val GuideModelOrder: List<Int> = listOf(
    0x2140, 0x2150, 0x2141, 0x2142, 0x2151,
    0x2102, 0x2146, 0x2147, 0x2144, 0x2145,
    0x2160, 0x2143, 0x2103, 0x2121, 0x2120,
)

/**
 * 支持的设备页。
 * 型号数据照搬官方调试页「支持型号」表：15 条，顺序与原文一致。
 * 型号名与中文名通过 PbProtocol.modelName / productName 取，与协议解析共用同一份映射。
 */
/**
 * 模糊匹配一条型号记录。
 * 查询串按空格拆词，每个词都要在「型号名 / 中文商品名 / 产品ID 十六进制」里出现（不区分大小写）。
 * 例：cp25 命中 LPB200-JD；lpb200 命中全部 LPB200 系列；2121 或 0x2121 都命中同一条。
 */
private fun matchesDeviceQuery(pid: Int, query: String): Boolean {
    val q = query.trim()
    if (q.isEmpty()) return true
    val hex = Integer.toHexString(pid)
    val model = PbProtocol.modelName(pid)
    val name = PbProtocol.productName(pid)
    val haystack = (model + " " + name + " " + hex + " 0x" + hex).lowercase()
    return q.lowercase().split(' ').filter { it.isNotEmpty() }.all { haystack.contains(it) }
}

/**
 * 支持的设备页。
 * 型号数据照搬官方调试页「支持型号」表：15 条，顺序与原文一致。
 * 型号名与中文名通过 PbProtocol.modelName / productName 取，与协议解析共用同一份映射。
 * 顶部搜索框实时过滤，不区分大小写，支持型号名 / 中文名 / 产品ID 三种关键词。
 */
@Composable
private fun DeviceListScreen(onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val scrollState = rememberScrollState()
    var query by remember { mutableStateOf("") }
    // 当前展开半浮层的型号；null = 浮层关闭
    var sheetPid by remember { mutableStateOf<Int?>(null) }
    // 浮层内容用的 pid：退出动画播放期间 sheetPid 已置空，靠它保持内容不闪
    var contentPid by remember { mutableStateOf(0) }
    LaunchedEffect(sheetPid) { sheetPid?.let { contentPid = it } }

    val matched = remember(query) {
        GuideModelOrder.filter { pid -> matchesDeviceQuery(pid, query) }
    }

    // 浮层打开时先吃掉返回键，只关浮层不退页面。
    // 后注册者优先，所以这里会先于根容器那个 BackHandler 被消费。
    BackHandler(enabled = sheetPid != null) { sheetPid = null }

    Box(modifier = Modifier.fillMaxSize()) {
        TopBarScaffold(title = "支持的设备", onBack = onBack) { scrollBehavior ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .verticalScroll(scrollState)
                    .padding(horizontal = 12.dp),
            ) {
                Spacer(Modifier.height(16.dp))
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = "搜索型号、产品名或 0x 编号",
                    singleLine = true,
                )

                Spacer(Modifier.height(12.dp))
                GroupTitle("已知型号 · 共 " + matched.size + " / " + GuideModelOrder.size)

                if (matched.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(16.dp),
                    ) {
                        Text(
                            text = "没有匹配的型号。换个关键词试试，也可以直接输入产品 ID 后四位。",
                            fontSize = ts.footnote1.fontSize,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                } else {
                    Spacer(Modifier.height(8.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                        insideMargin = PaddingValues(vertical = 2.dp),
                    ) {
                        matched.forEach { pid ->
                            BasicComponent(
                                title = PbProtocol.modelName(pid),
                                summary = PbProtocol.productName(pid),
                                endActions = {
                                    Icon(
                                        imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                                        contentDescription = "查看设备信息",
                                        modifier = Modifier.size(16.dp),
                                        tint = colors.onSurfaceVariantSummary,
                                    )
                                },
                                onClick = { sheetPid = pid },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(120.dp))
            }
        }

        // 设备详情半浮层：miuix 官方 OverlayBottomSheet。
        // 它登记进 LocalDialogStates，由根 Scaffold 的 popupHost 渲染。
        // 拖拽手柄、遮罩变暗、上滑/下滑动画、下拉关闭、返回键关闭全由组件自带。
        OverlayBottomSheet(
            show = sheetPid != null,
            title = "设备信息",
            onDismissRequest = { sheetPid = null },
        ) {
            // 排版口径：浮层内所有信息一律走同一套 InfoBlock（小标签 + 值），
            // 不再另起大字标题。此前「组件自带的居中标题」与「自写的 title3 型号名」
            // 两套标题同时出现，加上卡片里又重复一遍型号名，才显得一大一小。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
            ) {
                // 设备信息与进入方式合成同一张卡。
                // 上一版是两张卡，卡1 底 insideMargin 12 + 卡外 Spacer 12 + 卡2 顶 insideMargin 12
                // = 36dp，比卡内 12dp 大三倍，所以在浮层里看着像两块内容没有关系。
                // 现在一张卡内用 12dp 统一节拍，中间加一条细分隔线做视觉分组，不再靠间距硬撑。
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    InfoBlock("型号名", PbProtocol.modelName(contentPid))
                    Spacer(Modifier.height(12.dp))
                    InfoBlock("商品名", PbProtocol.productName(contentPid))
                    Spacer(Modifier.height(12.dp))
                    InfoBlock("产品 ID", "0x" + Integer.toHexString(contentPid).uppercase())
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(0.5.dp)
                            .background(colors.onSurfaceVariantSummary.copy(alpha = 0.18f))
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "进入读取模式",
                        fontSize = ts.footnote2.fontSize,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "连续按 5 次设备按键",
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun LogViewScreen(onBack: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val scrollState = rememberScrollState()

    TopBarScaffold(title = "日志", onBack = onBack) { scrollBehavior ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(scrollBehavior.nestedScrollConnection)
                .verticalScroll(scrollState)
                .padding(horizontal = 12.dp),
        ) {
            Spacer(Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(12.dp),
            ) {
                Text(
                    text = LogStore.dump(),
                    fontSize = ts.footnote2.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
            Spacer(Modifier.height(120.dp))
        }
    }
}

/**
 * 把当前日志写成文件，然后拉起系统分享面板。
 * 返回给界面显示的短句；真正的失败原因也带进去，不吞掉。
 */
private fun shareLog(ctx: Context): String {
    return try {
        val dir = File(ctx.cacheDir, "logs")
        if (!dir.exists()) dir.mkdirs()
        // 文件名带时间戳，避免每次导出覆盖同一个文件
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val f = File(dir, "voltear-log-" + stamp + ".txt")
        f.writeText(LogStore.dump() + "\n\n===== 历史快照 =====\n" + SnapshotStore.dumpForExport())
        val uri = FileProvider.getUriForFile(ctx, BuildConfig.APPLICATION_ID + ".fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "VoltEar 日志")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "分享日志"))
        "已调起系统分享"
    } catch (e: Exception) {
        "导出失败: " + e.message
    }
}

private fun bytesToHex(d: ByteArray): String {
    val sb = StringBuilder()
    for (b in d) {
        sb.append(String.format(Locale.US, "%02X", b.toInt() and 0xFF))
        sb.append(' ')
    }
    return sb.toString().trim()
}

@Composable
private fun VoltEarScreen(device: DeviceController, appActive: Boolean) {
    // 连接状态与收发逻辑全部在 DeviceController 里，页面只读渲染。
    // 这样切页离场不会销毁连接，也就不会出现「切回来一直卡在正在连接」。
    val status = device.status
    val fixed = device.fixed
    val dynamic = device.dynamic
    val cells = device.cells
    val raws = device.raws
    val seqCounts = device.seqCounts
    val decoded = device.decoded
    val faultRecords = device.faultRecords
    val authed = device.authed
    val refreshing = device.refreshing

    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles

    val scrollState = rememberScrollState()
    val pullToRefreshState = rememberPullToRefreshState()
    val scrollBehavior = MiuixScrollBehavior()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface)
    ) {
        // TopAppBar 自带 defaultWindowInsetsPadding（systemBars.only(Top)），
        // 这里不再自己垫 statusBars，否则双层
        TopAppBar(
            title = "VoltEar",
            largeTitle = "VoltEar",
            subtitle = status,
            scrollBehavior = scrollBehavior,
        )
    Column(modifier = Modifier.fillMaxSize().weight(1f)) {
        PullToRefresh(
            isRefreshing = refreshing,
            onRefresh = { device.doPullRefresh() },
            pullToRefreshState = pullToRefreshState,
            // 不显示任何状态文字。默认那四条是库自带的英文提示
            // （Pull down to refresh / Release to refresh / Refreshing... / Refreshed successfully），
            // 与整体中文界面不一致。传空列表后指示器照常画、手势与刷新行为一个字没改，
            // 只是文字层不再渲染。
            refreshTexts = emptyList(),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {

    Column(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .verticalScroll(scrollState)
            .padding(horizontal = 12.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                cornerRadius = 18.dp,
                insideMargin = PaddingValues(16.dp)
            ) {
                Column {
                    Text(
                        text = if (authed) "运行中" else "待机",
                        fontSize = ts.body2.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = if (authed) colors.primary else colors.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = fixed?.let { PbProtocol.modelLabel(it.productId) } ?: "未连接",
                        fontSize = ts.footnote2.fontSize,
                        color = colors.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = dynamic?.soc?.toString() ?: "--",
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.onSurface
                        )
                        Text(
                            text = "%",
                            fontSize = ts.title3.fontSize,
                            color = colors.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Bar(
                        progress = (dynamic?.soc ?: 0) / 100f,
                        tint = colors.primary,
                        track = colors.secondaryContainer
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ChipCard(
                    label = "电量",
                    value = dynamic?.let { it.remainingCapacity.toString() + " / " + it.fullChargeCapacity } ?: "--",
                    chip = "mAh",
                    modifier = Modifier.weight(1f)
                )
                ChipCard(
                    label = "健康度",
                    value = dynamic?.soh?.let { it.toString() + "%" } ?: "--",
                    chip = "SOH",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("概览")
        Spacer(Modifier.height(8.dp))

        Row(modifier = Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KVCard(
                title = "电气",
                chip = "ELEC",
                rows = listOf(
                    "电压" to (dynamic?.let { String.format(Locale.US, "%.3f V", it.voltage / 1000.0) } ?: "--"),
                    "电流" to (dynamic?.let { it.current.toString() + " mA" } ?: "--"),
                ),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            KVCard(
                title = "温度",
                chip = "TEMP",
                rows = listOf(
                    "电芯" to (dynamic?.let { if (it.cellMinTemp == it.cellMaxTemp) it.cellMaxTemp.toString() + " ℃" else it.cellMinTemp.toString() + " ~ " + it.cellMaxTemp + " ℃" } ?: "--"),
                    "MOS" to (dynamic?.let { it.mosMaxTemp.toString() + " ℃" } ?: "--"),
                ),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KVCard(
                title = "寿命",
                chip = "LIFE",
                rows = listOf(
                    "循环" to (dynamic?.let { it.cycleCount.toString() + " 次" } ?: "--"),
                    "故障" to (dynamic?.let { it.faultCount.toString() + " 次" } ?: "--"),
                ),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            KVCard(
                title = "电芯",
                chip = "CELL",
                // 原来这里是「最高/最低电压」，与下方逐条电芯电压完全重复；
                // 改成电芯数与压差——同样能判断一致性，又不与别的卡重复。
                rows = listOf(
                    "电芯数" to (if (cells.isEmpty()) "--" else cells.size.toString() + " 节"),
                    "压差" to (if (cells.size < 2) "--" else String.format(Locale.US, "%d mV", (cells.max() - cells.min()))),
                ),
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }

        Spacer(Modifier.height(16.dp))
        // 设备信息按用途拆两张卡：固件 / 电池规格。
        // 「产品 ID」那一组已删除——它对使用者没有价值，型号名在顶部状态卡里已有。
        GroupTitle("固件")
        Spacer(Modifier.height(8.dp))
        // 三项各成一张小卡，与上方「概览」那四张同款：左上小标签、下方大号值。
        // 原来挤在一张卡里分三列，虽然省纵向空间，但三项之间没有各自的边界，
        // 看得出是三个字段、却不像三样东西。
        Row(
            modifier = Modifier.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatCard("硬件", fixed?.hwText() ?: "--", modifier = Modifier.weight(1f).fillMaxHeight())
            StatCard("BOOT", fixed?.bootText() ?: "--", modifier = Modifier.weight(1f).fillMaxHeight())
            StatCard("APP", fixed?.appText() ?: "--", modifier = Modifier.weight(1f).fillMaxHeight())
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("电池规格")
        Spacer(Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(vertical = 2.dp)
        ) {
            Line("电芯", fixed?.let { it.cellSeries.toString() + " 串 " + it.cellParallel + " 并" } ?: "--")
            Line("单芯容量", fixed?.let { it.singleCellCapacity.toString() + " mAh" } ?: "--")
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("电芯电压")
        Spacer(Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
        ) {
            if (cells.isEmpty()) {
                Text(
                    text = "尚未读取",
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary
                )
            } else {
                cells.forEachIndexed { i, mv ->
                    val ratio = ((mv - 2500f) / 1700f).coerceIn(0f, 1f)
                    val barColor = when {
                        mv < 3000 -> Color(0xFFE94634)
                        mv < 3300 -> Color(0xFFFF9F0A)
                        else -> Color(0xFF34C759)
                    }
                    if (i > 0) Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "电芯" + (i + 1),
                            fontSize = ts.body2.fontSize,
                            color = colors.onSurfaceVariantSummary,
                            modifier = Modifier.width(46.dp)
                        )
                        Bar(
                            progress = ratio,
                            tint = barColor,
                            track = colors.secondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = String.format(Locale.US, "%.3f V", mv / 1000.0),
                            fontSize = ts.body2.fontSize,
                            color = colors.onSurface,
                            modifier = Modifier.padding(start = 12.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("编码与记录")
        Spacer(Modifier.height(8.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
        ) {
            // 全部改成上下排列：标签小字在上、值在下。
            // 原来用 BasicComponent 是「标签左、值右」的横排，编码本身很长（电池编码 19 位、生产编码 28 位），
            // 横排时标签与值抢同一行，值被挤成多段折行、还跟标签错位，看上去像堆在一起。
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // ── 电池编码：条数 → 编码本体 → 厂商 / 型号 / 生产日期 各占一行 ──
                run {
                    val batTxt = decoded[PbProtocol.CMD_BATTERY_CODE]
                    val batN = seqCounts[PbProtocol.CMD_BATTERY_CODE]
                    val codes = batTxt?.split("\n")?.filter { it.isNotEmpty() } ?: emptyList()
                    val head = "电池编码" + when {
                        batN != null && batN > 0 -> "  ·  " + batN + " 条"
                        batN != null -> "  ·  设备回复 0 条"
                        else -> "  ·  未查询"
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = head,
                            fontSize = ts.footnote2.fontSize,
                            color = colors.onSurfaceVariantSummary
                        )
                        Spacer(Modifier.height(6.dp))
                        if (codes.isEmpty()) {
                            Text(
                                text = batTxt ?: "未查询",
                                fontSize = ts.body1.fontSize,
                                color = colors.onSurface
                            )
                        } else {
                            codes.forEachIndexed { i, code ->
                                if (i > 0) Spacer(Modifier.height(14.dp))
                                Text(
                                    text = code,
                                    fontSize = ts.body1.fontSize,
                                    color = colors.onSurface
                                )
                                val bi = PbProtocol.parseBatteryCode(code)
                                Spacer(Modifier.height(6.dp))
                                CodeMetaRow("厂商", bi.manufacturer)
                                CodeMetaRow("型号", bi.model)
                                CodeMetaRow("生产日期", bi.productionDate)
                            }
                        }
                    }
                }

                // ── 生产编码 ──
                run {
                    val txt = decoded[PbProtocol.CMD_PRODUCTION_CODE]
                    val value: String
                    val summary: String?
                    if (txt != null) {
                        value = txt
                        summary = null
                    } else if (raws[PbProtocol.CMD_PRODUCTION_CODE] != null) {
                        value = "已收到，无法解码为文本"
                        summary = raws[PbProtocol.CMD_PRODUCTION_CODE]
                    } else {
                        value = "未查询"
                        summary = null
                    }
                    InfoBlock("生产编码", value)
                    if (summary != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = summary,
                            fontSize = ts.footnote1.fontSize,
                            color = colors.onSurfaceVariantSummary
                        )
                    }
                }

                // ── 设备时间（0x55）与生产时间（0x59）──
                InfoBlock("设备时间", decoded[PbProtocol.CMD_DEVICE_TIMESTAMP] ?: "未查询")
                InfoBlock("生产时间", decoded[PbProtocol.CMD_PRODUCTION_TIME] ?: "未查询")
            }
        }

        Spacer(Modifier.height(16.dp))
        GroupTitle("异常记录")
        Spacer(Modifier.height(8.dp))
        FaultRecordSection(records = faultRecords, seqCount = seqCounts[PbProtocol.CMD_FAULT_RECORD])

        // 底部留白：本页带浮动底栏（胶囊 52dp + 组件自带 26dp 底距 + 手势区 ≈ 100dp），
        // 原 32dp 会让最后一条异常记录被底栏压住，这里留足 120dp。
        Spacer(Modifier.height(120.dp))
    }
    }
    }
    }
}

/**
 * 空态：照系统「最近删除」那种做法，不套卡片，大图标居中，下面一行灰字。
 */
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
                color = colors.onSurfaceVariantSummary
            )
        }
    }
}

/**
 * 列表头：批量选择入口 + 清空历史。只在非批量模式下出现。
 * 从原 SnapshotSection 里拆出来，作为独立的 lazy item，
 * 这样列表滚动时它随内容一起滚，不进 480 条记录的组合路径。
 *//**
 * 单条折叠卡片：主标题=时间、副标题两行=设备名型号 / 循环与异常。
 * 拆成独立 @Composable 是本轮性能修复的核心——
 * 原来全部卡片在一个 item{} 里 forEachIndexed 铺出来，480 条等于一次性组合 480 张卡，
 * LazyColumn 完全没起作用，所以照样卡。现在每条记录是一个独立 item，滚出屏幕就回收。
 */
@Composable
private fun SnapshotRowCard(
    snap: ConnectionSnapshot,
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
        modifier = Modifier
            .fillMaxWidth()
            .clickable { if (selecting) onToggle() else onExpand() },
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selecting) {
                Checkbox(
                    state = if (isSelected) ToggleableState.On else ToggleableState.Off,
                    onClick = null,
                )
                Spacer(Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                // 主标题：时间（年月日时分秒）。成本 msg5599 要求「反过来」，时间做主标题。
                Text(
                    text = formatStampFull(snap.connectedAt),
                    fontSize = ts.body1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                // 副标题第一行：设备名称与型号
                Text(
                    text = snapDeviceTitle(snap),
                    fontSize = ts.footnote1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 副标题第二行：循环与故障数。设备没读到动态信息时这一行整行不出现，
                // 不留空行也不写 0——空行会让卡片高度忽高忽低，写 0 是编数据。
                val counts = snapCountsLine(snap)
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
        }
    }
}

/**
 * 快照详情二级页。
 * 从 Sheet 的「展开」按钮进来，跟日志页、许可页同级——有左上角返回、能全屏滚。
 * 内容复用 SnapshotDetail，与半屏 Sheet 里看到的是同一份，不会两份代码各自漂移。
 */
@Composable
private fun SnapshotDetailScreen(connectionId: Long, onBack: () -> Unit, onDelete: (Long) -> Unit) {
    val ctx = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    val snap = remember(connectionId) {
        SnapshotStore.all().firstOrNull { it.connectionId == connectionId }
    }

    // 分享格式对话框、删除确认对话框 —— 从 Sheet 右上角迁过来的两个动作，
    // 现在挂在顶栏 actions 里，行为与之前完全一致。
    var showShareMenu by remember { mutableStateOf(false) }
    var confirmDel by remember { mutableStateOf(false) }

    TopBarScaffold(
        title = "历史快照",
        // 时间从页首那张卡挪到副标题：它是对这一页的身份说明，不是内容的一部分。
        // 取完整年月日时分秒——详情页要看精确时刻。
        subtitle = snap?.let { formatStampFull(it.connectedAt) } ?: "",
        onBack = onBack,
        actions = {
            if (snap != null) {
                // 两个图标统一用 onSurface：顶栏图标属于同一层级，一艳一素看着像两个不同性质的操作。
                // 删除的危险性由确认对话框里的 error 红承担，不必在图标上再喊一次。
                IconButton(onClick = { showShareMenu = true }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Share.toImageVector(),
                        contentDescription = "分享",
                        tint = colors.onSurface,
                    )
                }
                IconButton(onClick = { confirmDel = true }) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Delete.toImageVector(),
                        contentDescription = "删除",
                        tint = colors.onSurface,
                    )
                }
            }
        },
    ) { scrollBehavior ->
        if (snap == null) {
            // 打开期间那条被删了（比如别处删掉），如实说明，不装作还在
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "这条记录已经不存在了",
                    fontSize = ts.body1.fontSize,
                    color = colors.onSurfaceVariantSummary,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                SnapshotDetail(snap)
                // 底部留白，避免最后一张卡贴住屏幕边缘
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    // 导出格式二选一 —— 与 Sheet 时期同一个对话框、同一套 shareOne 调用，只是一个字没改。
    WindowDialog(
        show = showShareMenu,
        title = "导出这条记录",
        summary = "选择文件格式",
        onDismissRequest = { showShareMenu = false },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            TextButton(
                text = "Markdown",
                onClick = {
                    showShareMenu = false
                    val s = snap
                    if (s != null) {
                        val msg = shareOne(
                            ctx, s.connectionId, "md", "text/markdown",
                            "voltear-snap", s.toMarkdown(),
                        )
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            TextButton(
                text = "JSON",
                onClick = {
                    showShareMenu = false
                    val s = snap
                    if (s != null) {
                        val msg = shareOne(
                            ctx, s.connectionId, "json", "application/json",
                            "voltear-snap", s.toJson().toString(2),
                        )
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // 单条删除确认。删完这条记录就没了，这一页没有可显示的内容，
    // 所以确认后直接退回历史页，不留一个「已经不存在的详情页」杵在那。
    ConfirmDialog(
        show = confirmDel && snap != null,
        title = "删除这条记录？",
        summary = "删除后无法恢复。",
        confirmText = "删除",
        onConfirm = {
            val id = snap?.connectionId
            confirmDel = false
            if (id != null) {
                onDelete(id)
                onBack()
            }
        },
        onDismiss = { confirmDel = false },
    )
}

/**
 * 快照详情正文：六张卡（状态 / 温度与循环 / 设备 / 电芯电压 / 电池编码 / 异常记录）。
 * 抽成独立组件是为了两处共用——半屏 Sheet 里看概览，展开后的二级页里看全屏。
 * 内容一致，只是外层容器与高度约束不同，避免两份代码各自漂移。
 */
@Composable
private fun SnapshotDetail(snap: ConnectionSnapshot) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Column(modifier = Modifier.fillMaxWidth()) {
        // 时间已移到顶栏副标题，这里不再有页首时间卡。
        // 设备中文名与型号放在「设备」卡里，与主界面一样按分组组织，
        // 不再把厂商型号生产日期拼成一行斜杠串——那种串读起来像日志，不像信息。
        // 一、状态：SOC / SOH / 电量 / 电压 / 电流
        SnapCard("状态") {
            SnapKV("电量 SOC", snap.soc.toString() + "%")
            SnapKV("健康度 SOH", snap.soh.toString() + "%")
            // 主界面「电量」卡显示的就是这两个数，快照此前完全没收
            SnapKV(
                "电量",
                if (snap.fullChargeCapacity > 0)
                    snap.remainingCapacity.toString() + " / " + snap.fullChargeCapacity + " mAh"
                else "未读取"
            )
            SnapKV("电压", String.format(Locale.US, "%.3f", snap.voltageMv / 1000.0) + " V")
            SnapKV(
                "电流",
                snap.currentMa.toString() + " mA" + when {
                    snap.currentMa > 10 -> "（充电）"
                    snap.currentMa < -10 -> "（放电）"
                    else -> ""
                }
            )
        }
        Spacer(Modifier.height(10.dp))

        // 二、温度与循环
        SnapCard("温度与循环") {
            SnapKV(
                "电芯温度",
                if (snap.cellMinTemp == snap.cellMaxTemp) snap.cellMaxTemp.toString() + " ℃"
                else snap.cellMinTemp.toString() + " ~ " + snap.cellMaxTemp + " ℃"
            )
            SnapKV("MOS 温度", snap.mosMaxTemp.toString() + " ℃")
            SnapKV("循环次数", snap.cycleCount.toString() + " 次")
            SnapKV("故障次数", snap.faultCount.toString() + " 次")
            // 最后一次故障码：0 表示设备没记过故障，不写成「0x00」当错误码
            SnapKV(
                "最后故障码",
                if (snap.lastFaultCode == 0) "无"
                else String.format(Locale.US, "0x%02X %s", snap.lastFaultCode,
                    PbProtocol.faultName(snap.lastFaultCode))
            )
        }
        Spacer(Modifier.height(10.dp))

        // 三、设备：设备名 / 型号 / 产品 ID 三项同卡。
        // 产品 ID 原先落在「编码与记录」块里，与设备信息分开，读起来要来回找，
        // 现上移到这里——它本身就是设备标识，与型号同类。
        SnapCard("设备") {
            if (snap.productId == 0) {
                SnapKV("设备", "未读取")
            } else {
                SnapKV("设备", PbProtocol.productName(snap.productId))
                SnapKV("型号", PbProtocol.modelName(snap.productId))
                SnapKV("产品 ID", String.format(Locale.US, "0x%04X", snap.productId))
            }
        }
        Spacer(Modifier.height(10.dp))

        // 四、固件：硬件 / BOOT / APP（BOOT 是 v3.34.29 新补进快照的字段）
        SnapCard("固件") {
            SnapKV("硬件", if (snap.hwVersion.isEmpty()) "未读取" else snap.hwVersion)
            SnapKV("BOOT", if (snap.bootVersion.isEmpty()) "未读取" else snap.bootVersion)
            SnapKV("APP", if (snap.appVersion.isEmpty()) "未读取" else snap.appVersion)
        }
        Spacer(Modifier.height(10.dp))

        // 五、电池规格
        SnapCard("电池规格") {
            if (snap.cellSeries > 0 || snap.cellParallel > 0) {
                SnapKV("电芯", snap.cellSeries.toString() + " 串 " + snap.cellParallel + " 并")
            } else {
                SnapKV("电芯", "未读取")
            }
            SnapKV(
                "单芯容量",
                if (snap.singleCellCapacity > 0) snap.singleCellCapacity.toString() + " mAh" else "未读取"
            )
        }

        // 六、电芯电压逐条
        if (snap.cellsMv.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            SnapCard("电芯电压") {
                snap.cellsMv.forEachIndexed { i, mv ->
                    SnapKV("电芯 " + (i + 1), mv.toString() + " mV")
                }
            }
        }

        // 七、编码与记录：电池编码分层（本体 + 厂商/型号/生产日期），
        // 再加生产编码、设备时间、生产时间三项——这三项主界面早有、快照此前完全没有。
        Spacer(Modifier.height(10.dp))
        SnapCard("编码与记录") {
            if (snap.batteryCodes.isEmpty()) {
                SnapKV("电池编码", "未查询")
            } else {
                snap.batteryCodes.forEachIndexed { i, code ->
                    if (i > 0) Spacer(Modifier.height(8.dp))
                    Text(
                        text = code,
                        fontSize = ts.body1.fontSize,
                        color = colors.onSurface,
                        // SnapCard 的 top 已按 SnapKV 的行距扣到 6dp。
                        // 这里不走 SnapKV，得自己补 6dp，否则这张卡首行会比别的卡贴顶。
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    val bi = PbProtocol.parseBatteryCode(code)
                    Spacer(Modifier.height(4.dp))
                    CodeMetaRow("厂商", bi.manufacturer)
                    CodeMetaRow("型号", bi.model)
                    CodeMetaRow("生产日期", bi.productionDate)
                }
            }
            SnapKV("生产编码", if (snap.productionCode.isEmpty()) "未查询" else snap.productionCode)
            // 产品 ID 已上移到「设备」卡，与设备名、型号放在一起，不再落在编码块里。
            SnapKV("设备时间", if (snap.deviceTime.isEmpty()) "未查询" else snap.deviceTime)
            SnapKV("生产时间", if (snap.productionTime.isEmpty()) "未查询" else snap.productionTime)
        }

        // 八、异常记录
        if (snap.faultLines.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            SnapCard("异常记录") {
                snap.faultLines.forEach { line ->
                    Text(
                        text = line,
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurfaceVariantSummary
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }
}

/** Sheet 内一张信息卡：小标题 + 若干键值行。 */
@Composable
private fun SnapCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    // 分组标题比时间戳重一档：
    // 原来用 footnote2，比副标题（时间戳 footnote1）还小，看起来时间比分类更重要，主次颠倒。
    Text(
        text = title,
        fontSize = ts.footnote1.fontSize,
        fontWeight = FontWeight.Medium,
        color = colors.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 14.dp,
        // 上 6 / 下 12：SnapKV 每行前面自带 6dp 行距 Spacer，若上下都给 12，
        // 首行就会比末行多出那 6dp，看起来上松下紧。上面减掉 6 之后，
        // 首行文字距卡顶 6+6=12dp、末行距卡底 12dp，上下才对称。
        insideMargin = PaddingValues(start = 14.dp, top = 6.dp, end = 14.dp, bottom = 12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** Sheet 内一行键值：左键灰小字、右值右对齐。 */
@Composable
private fun SnapKV(label: String, value: String) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = ts.body2.fontSize,
            color = colors.onSurfaceVariantSummary
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = value,
            fontSize = ts.body2.fontSize,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface
        )
    }
}

/** 快照时间戳：同一天只显示时分，跨天带日期。 */
/**
 * 列表卡片主标题：设备中文名(型号)，例如「酷态科 CP25 电能块（自带线）(LPB200-JD)」。
 * 中文名表只覆盖四个型号，其余型号 productName 会退化成「酷态科移动电源」——
 * 这种通用称呼没有信息量，退回只显示型号本身。
 */
private fun snapDeviceTitle(snap: ConnectionSnapshot): String {
    val id = snap.productId
    if (id == 0) return "未读取设备"
    val model = PbProtocol.modelName(id)
    val cn = PbProtocol.productName(id)
    return if (cn == "酷态科移动电源") model else cn + "(" + model + ")"
}

/**
 * 列表卡片副标题第二行：循环 N 次 · 异常 N 条。
 * voltageMv 为 0 说明 0x51 动态信息压根没读到，此时循环与异常显示 0 就是编数据，
 * 所以返回 null 表示这一行不该出现——延续「未获取不写成 0」的规矩。
 */
private fun snapCountsLine(snap: ConnectionSnapshot): String? {
    if (snap.voltageMv <= 0) return null
    return "循环 " + snap.cycleCount + " 次 · 异常 " + snap.faultCount + " 条"
}

/**
 * 列表卡片主标题用的时间格式：年月日时分秒，例如 2026/10/20 16:51:03。
 * 列表与详情页副标题共用这一个：成本 msg5599 明确要求「年月日时分秒」，
 * msg5721 又把详情页时间也提到了副标题，两处口径统一成同一种完整格式。
 */
/**
 * miuix 导航转场的驱动规格，照抄官方 miuix-nav 的 PagerNavigationSpringSpec 数值。
 * 出处：miuix-src/miuix-ui/src/commonMain/kotlin/top/yukonga/miuix/kmp/utils/PagerGestureUtils.kt:87-91
 *   spring(stiffness = 322.2f, dampingRatio = 32.31f / (2f * sqrt(322.2f)), visibilityThreshold = 0.5f)
 * 这里不带 visibilityThreshold，因为位移单位是像素（IntOffset），沿用该类型自己的阈值。
 */
private val MiuixNavSpring = spring<IntOffset>(
    stiffness = 322.2f,
    dampingRatio = 32.31f / (2f * kotlin.math.sqrt(322.2f)),
)
private val MiuixNavAlphaSpring = spring<Float>(
    stiffness = 322.2f,
    dampingRatio = 32.31f / (2f * kotlin.math.sqrt(322.2f)),
)

private fun formatStampFull(ms: Long): String {
    if (ms <= 0L) return "时间未知"
    return SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US).format(Date(ms))
}

@Composable
private fun FaultRecordSection(records: List<PbProtocol.FaultRecord>, seqCount: Int?) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles

    when {
        // seqCount 为 null：这一轮还没查过
        seqCount == null -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp)
            ) {
                Text(
                    text = "未查询",
                    fontSize = ts.body1.fontSize,
                    color = colors.onSurfaceVariantSummary
                )
            }
        }
        // -1：0x57 说「有记录」，0x58 一条没取回 —— 读取失败
        seqCount == -1 -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp)
            ) {
                Column {
                    Text(
                        text = "读取失败",
                        fontSize = ts.body1.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "命令 0x57 报告设备侧有记录，但 0x58 一条也没取回。这与「设备本来就没有记录」不是一回事。",
                        fontSize = ts.footnote1.fontSize,
                        color = colors.onSurfaceVariantSummary
                    )
                }
            }
        }
        // -2：0x57 无响应、0x58 也空 —— 状态不明，不下结论
        seqCount == -2 -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp)
            ) {
                Column {
                    Text(
                        text = "状态不明",
                        fontSize = ts.body1.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "重置指针命令 0x57 无响应，0x58 也未返回数据，无法判断设备上有没有记录。既不能算读到，也不能算没有。",
                        fontSize = ts.footnote1.fontSize,
                        color = colors.onSurfaceVariantSummary
                    )
                }
            }
        }
        // 0 条：0x57 明确答复设备侧没存过异常
        records.isEmpty() -> {
            Card(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                insideMargin = PaddingValues(14.dp)
            ) {
                Column {
                    Text(
                        text = "设备无异常记录",
                        fontSize = ts.body1.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "设备侧没有存过异常记录。",
                        fontSize = ts.footnote1.fontSize,
                        color = colors.onSurfaceVariantSummary
                    )
                }
            }
        }
        else -> {
            records.forEachIndexed { i, r ->
                if (i > 0) Spacer(Modifier.height(8.dp))
                FaultRecordCard(r)
            }
        }
    }
}

@Composable
private fun FaultRecordCard(r: PbProtocol.FaultRecord) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp)
    ) {
        Column {
            // 卡头：左上时间，右上故障名胶囊
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = r.timeText,
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary
                )
                Spacer(Modifier.weight(1f))
                Chip(r.name)
            }
            Spacer(Modifier.height(10.dp))
            // 现场数据
            Text(
                text = r.detail,
                fontSize = ts.body1.fontSize,
                color = colors.onSurface
            )
            Spacer(Modifier.height(6.dp))
            // 严重度
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "严重度",
                    fontSize = ts.footnote1.fontSize,
                    color = colors.onSurfaceVariantSummary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = r.severityText,
                    fontSize = ts.footnote1.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = if (r.severity >= 3) colors.primary else colors.onSurfaceVariantSummary
                )
            }
        }
    }
}

@Composable
private fun GroupTitle(text: String) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Text(
        text = text,
        fontSize = ts.subtitle.fontSize,
        fontWeight = FontWeight.Medium,
        color = colors.onBackgroundVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 14.dp)
    )
}

@Composable
private fun Bar(
    progress: Float,
    tint: Color,
    track: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(track, RoundedCornerShape(4.dp))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(8.dp)
                .background(tint, RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun Chip(label: String) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Box(
        modifier = Modifier
            .background(colors.secondaryContainer, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            fontSize = ts.footnote2.fontSize,
            color = colors.onSecondaryContainer
        )
    }
}

@Composable
private fun KVCard(
    title: String,
    chip: String,
    rows: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = modifier,
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp)
    ) {
        Column {
            // 卡头：左上标题 + 右上胶囊标签
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = ts.body2.fontSize,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface
                )
                Spacer(Modifier.weight(1f))
                Chip(chip)
            }
            Spacer(Modifier.height(10.dp))
            // 键值对：左键灰小字，右值高亮右对齐
            rows.forEachIndexed { i, (k, v) ->
                if (i > 0) Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = k,
                        fontSize = ts.body2.fontSize,
                        color = colors.onSurfaceVariantSummary
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = v,
                        fontSize = ts.body1.fontSize,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface
                    )
                }

            }
        }
    }
}

/**
 * 单指标小卡：左上小标签、下方大号值。与 ChipCard 同款但没有右侧胶囊标签，
 * 用于「硬件 / BOOT / APP」这类标签本身已经说明一切、不需要再挂个缩写胶囊的场合。
 */
@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp)
    ) {
        Column {
            Text(
                text = label,
                fontSize = ts.body2.fontSize,
                color = colors.onSurfaceVariantSummary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                fontSize = ts.title3.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface
            )
        }
    }
}

@Composable
private fun ChipCard(label: String, value: String, chip: String, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Card(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(14.dp)
    ) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    fontSize = ts.body2.fontSize,
                    color = colors.onSurfaceVariantSummary
                )
                Spacer(Modifier.weight(1f))
                Chip(chip)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                fontSize = ts.title3.fontSize,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface
            )
        }
    }
}

/**
 * 竖排信息块：标签在上（小字淡色）、值在下（正文字色，可自然换行）。
 * 用于浮层里承载长文本，避免 BasicComponent 的右对齐把商品名挤成两行。
 */
@Composable
private fun InfoBlock(label: String, value: String) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Column(modifier = Modifier.fillMaxWidth()) {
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

/**
 * 电池编码下的一条解释项：键（厂商 / 型号 / 生产日期）用 footnote 灰字、
 * 值用 body2 正文色。键与值同行但键有固定最小宽度，多条之间纵向对齐，
 * 避免「厂商 东莞… · 型号 506578B · 生产 2026/08/03」全挤成一段斜杠堆叠。
 */
@Composable
private fun CodeMetaRow(label: String, value: String) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    Row(modifier = Modifier.fillMaxWidth().padding(start = 2.dp)) {
        Text(
            text = label,
            fontSize = ts.footnote2.fontSize,
            color = colors.onSurfaceVariantSummary,
            modifier = Modifier.width(56.dp)
        )
        Text(
            text = value,
            fontSize = ts.body2.fontSize,
            color = colors.onSurface
        )
    }
}

@Composable
private fun Line(label: String, value: String, summary: String? = null) {
    val colors = MiuixTheme.colorScheme
    val ts = MiuixTheme.textStyles
    BasicComponent(
        title = label,
        summary = summary,
        endActions = {
            Text(
                text = value,
                fontSize = ts.body1.fontSize,
                color = colors.onSurfaceVariantSummary
            )
        }
    )
}

package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bot.ineffa.voltear.shared.ConnectionSnapshot
import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import dev.bot.ineffa.voltear.shared.MidiTransport
import dev.bot.ineffa.voltear.shared.NoOpPlatformServices
import dev.bot.ineffa.voltear.shared.PlatformServices
import dev.bot.ineffa.voltear.shared.SnapshotCodec
import dev.bot.ineffa.voltear.shared.SnapshotRepository
import dev.bot.ineffa.voltear.shared.formatClockTime
import dev.bot.ineffa.voltear.shared.protocol.CommandResult
import dev.bot.ineffa.voltear.shared.protocol.CrcPolicy
import dev.bot.ineffa.voltear.shared.protocol.FaultQueryStatus
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import dev.bot.ineffa.voltear.shared.protocol.ProtocolSession
import dev.bot.ineffa.voltear.shared.protocol.QuerySnapshot
import dev.bot.ineffa.voltear.shared.protocol.SessionDiagnostics
import dev.bot.ineffa.voltear.shared.protocol.TransportMode
import dev.bot.ineffa.voltear.shared.protocol.TransportModeOverride
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.time.Clock

enum class RootPage { DEVICE, HISTORY, DEBUG, ABOUT }
enum class DetailPage { LOGS, BATTERY_DECODER, FRAME_INSPECTOR, LICENSES, SUPPORTED_DEVICES, SNAPSHOT_DETAIL }

data class LogEntry(
    val id: Long,
    val time: String,
    val message: String,
)

class SharedUiState(
    private val transport: MidiTransport,
    private val platform: PlatformServices = NoOpPlatformServices,
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    var rootPage by mutableStateOf(RootPage.DEVICE)
    var detailPage by mutableStateOf<DetailPage?>(null)
    var selectedSnapshotId by mutableStateOf<Long?>(null)
    var historySelecting by mutableStateOf(false)
    var status by mutableStateOf("未发现设备")
    var connectionState by mutableStateOf(ProtocolSession.State.IDLE)
    var transportMode by mutableStateOf<TransportMode?>(null)
    var devices by mutableStateOf(emptyList<MidiDeviceDescriptor>())
    var fixed by mutableStateOf<PbProtocol.FixedInfo?>(null)
    var dynamic by mutableStateOf<PbProtocol.DynamicInfo?>(null)
    var cells by mutableStateOf<List<Int>>(emptyList())
    var batteryCodes by mutableStateOf(emptyList<String>())
    var productionCode by mutableStateOf("")
    var productionCodeRaw by mutableStateOf("")
    var deviceTime by mutableStateOf("")
    var productionTime by mutableStateOf("")
    var faultRecords by mutableStateOf(emptyList<PbProtocol.FaultRecord>())
    var faultQueryStatus by mutableStateOf(FaultQueryStatus.UNQUERIED)
    var isRefreshing by mutableStateOf(false)
    var isBusy by mutableStateOf(false)
    var isSendingCommand by mutableStateOf(false)
    var autoPollPaused by mutableStateOf(false)
        private set
    var manualDisconnectHold by mutableStateOf(false)
    var crcPolicy by mutableStateOf(CrcPolicy.COMPAT_STRICT_CRITICAL)
    var transportModeOverride by mutableStateOf(TransportModeOverride.AUTO)
    var diagnostics by mutableStateOf(SessionDiagnostics())
    var lastCommandResult by mutableStateOf<CommandResult?>(null)
    var connectedDeviceLabel by mutableStateOf("")
    var appActive by mutableStateOf(true)
    var exportMessage by mutableStateOf("")
    var storageError by mutableStateOf("")
    val logs = mutableStateListOf<LogEntry>()
    val snapshots = mutableStateListOf<ConnectionSnapshot>()

    private val uiScope = CoroutineScope(SupervisorJob() + mainDispatcher)
    private val repository = SnapshotRepository(platform)
    private val operationMutex = Mutex()
    private val scanWake = Channel<Unit>(Channel.CONFLATED)
    private val pollWake = Channel<Unit>(Channel.CONFLATED)

    private var started = false
    private var disposed = false
    private var scanJob: Job? = null
    private var liveRefreshJob: Job? = null
    private var refreshTimeoutJob: Job? = null
    private var pollInFlight = false
    private var blockedUntil = 0L
    private var pollPausedUntil = 0L
    private var failCount = 0
    internal val currentFailCount: Int get() = failCount
    internal val currentBlockedUntil: Long get() = blockedUntil
    @Volatile
    private var activeAttemptId = 0L
    private var backoffAttemptId = 0L
    private var closedReasonAttemptId = 0L
    private var connId = 0L
    private var connStart = 0L
    private var lastConnId = 0L
    private var nextLogId = 1L

    val session: ProtocolSession = ProtocolSession(transport, object : ProtocolSession.Listener {
        override fun onState(state: ProtocolSession.State) {
            val attemptId = activeAttemptId
            onMain {
                if (attemptId != 0L && attemptId != activeAttemptId) return@onMain
                connectionState = state
                transportMode = when (state) {
                    ProtocolSession.State.IDLE,
                    ProtocolSession.State.CONNECTING -> null
                    ProtocolSession.State.CONNECTED,
                    ProtocolSession.State.AUTHED -> session.transportMode()
                }
                status = when (state) {
                    ProtocolSession.State.IDLE -> if (manualDisconnectHold) "已手动断开" else "未连接"
                    ProtocolSession.State.CONNECTING -> "连接中"
                    ProtocolSession.State.CONNECTED -> "已连接，未认证 · ${session.transportMode().label}"
                    ProtocolSession.State.AUTHED -> "已认证 · ${session.transportMode().label}"
                }
                if (state == ProtocolSession.State.AUTHED) {
                    failCount = 0
                    blockedUntil = 0L
                    pollWake.trySend(Unit)
                }
            }
        }

        override fun onFixed(info: PbProtocol.FixedInfo) {
            onMain {
                fixed = info
                appendLog("固定信息已更新")
            }
        }

        override fun onDynamic(info: PbProtocol.DynamicInfo) {
            onMain {
                dynamic = info
                appendLog("动态信息已更新")
            }
        }

        override fun onCells(valuesMv: IntArray) {
            val snapshot = valuesMv.toList()
            onMain {
                cells = snapshot
                appendLog("收到 ${snapshot.size} 节电芯电压")
            }
        }

        override fun onQueryStarted() {
            onMain {
                batteryCodes = emptyList()
                productionCode = ""
                productionCodeRaw = ""
                deviceTime = ""
                productionTime = ""
                faultRecords = emptyList()
                faultQueryStatus = FaultQueryStatus.UNQUERIED
            }
        }

        override fun onQueryCompleted(snapshot: QuerySnapshot) {
            val attemptId = activeAttemptId
            onMain {
                if (attemptId != 0L && attemptId != activeAttemptId) return@onMain
                cancelRefreshTimeout()
                isRefreshing = false
                val connectionSnapshot = buildSnapshot(snapshot) ?: return@onMain
                uiScope.launch {
                    repository.save(connectionSnapshot)
                        .onSuccess { updated ->
                            storageError = ""
                            applySnapshots(updated)
                        }
                        .onFailure { error ->
                            val msg = "保存快照失败：${error.message ?: error::class.simpleName}"
                            storageError = msg
                            appendLog(msg)
                        }
                }
            }
        }

        override fun onCode(command: Int, value: String) {
            onMain {
                when (command) {
                    PbProtocol.CMD_BATTERY_CODE -> batteryCodes = batteryCodes + value
                    PbProtocol.CMD_PRODUCTION_CODE -> productionCode = value
                }
            }
        }

        override fun onTimestamp(command: Int, value: String) {
            onMain {
                when (command) {
                    PbProtocol.CMD_DEVICE_TIMESTAMP -> deviceTime = value
                    PbProtocol.CMD_PRODUCTION_TIME -> productionTime = value
                }
            }
        }

        override fun onFaultRecords(records: List<PbProtocol.FaultRecord>, status: FaultQueryStatus) {
            val copy = records.toList()
            onMain {
                faultRecords = copy
                faultQueryStatus = status
            }
        }

        override fun onRawFrame(frame: PbProtocol.Frame) {
            val cmdHex = frame.cmd.toString(16).uppercase()
            val prodRaw = if (frame.cmd == PbProtocol.CMD_PRODUCTION_CODE && frame.data.isNotEmpty()) {
                PbProtocol.hex(frame.data, 0, frame.data.size)
            } else {
                ""
            }
            onMain {
                if (prodRaw.isNotEmpty() && productionCodeRaw.isEmpty()) {
                    productionCodeRaw = prodRaw
                }
                appendLog("收到命令 0x$cmdHex")
            }
        }

        override fun onDiagnostics(diagnostics: SessionDiagnostics) {
            onMain {
                this@SharedUiState.diagnostics = diagnostics
            }
        }

        override fun onLog(line: String) {
            onMain { appendLog(line) }
        }

        override fun onClosed(reason: String) {
            val attemptId = activeAttemptId
            onMain {
                handleAttemptClosed(attemptId, reason)
            }
        }
    })

    fun selectRootPage(page: RootPage) {
        rootPage = page
        detailPage = null
        selectedSnapshotId = null
        if (page != RootPage.HISTORY) {
            historySelecting = false
        }
    }

    fun openDetail(page: DetailPage) {
        detailPage = page
        historySelecting = false
    }

    fun openSnapshotDetail(connectionId: Long) {
        selectedSnapshotId = connectionId
        detailPage = DetailPage.SNAPSHOT_DETAIL
        historySelecting = false
    }

    fun navigateBack(): Boolean {
        val detail = detailPage
        if (detail != null) {
            detailPage = null
            if (detail == DetailPage.SNAPSHOT_DETAIL) {
                selectedSnapshotId = null
                rootPage = RootPage.HISTORY
            }
            return true
        }
        if (rootPage == RootPage.HISTORY && historySelecting) {
            historySelecting = false
            return true
        }
        if (rootPage != RootPage.DEVICE) {
            rootPage = RootPage.DEVICE
            return true
        }
        return false
    }

    fun start() {
        if (started || disposed) return
        started = true
        uiScope.launch {
            loadSnapshots()
        }
        scanJob = uiScope.launch { scanLoop() }
        liveRefreshJob = uiScope.launch { pollLoop() }
    }

    internal suspend fun loadSnapshots() {
        val loaded = repository.load()
        applySnapshots(loaded)
    }

    fun setActive(active: Boolean) {
        appActive = active
        if (active && started && !disposed) {
            scanWake.trySend(Unit)
            pollWake.trySend(Unit)
        }
    }

    fun onUsbDeviceAttached() {
        manualDisconnectHold = false
        blockedUntil = 0L
        failCount = 0
        if (started && !disposed) {
            scanWake.trySend(Unit)
        }
    }

    fun refresh() {
        if (disposed || isBusy || operationMutex.isLocked) return
        uiScope.launch {
            if (!operationMutex.tryLock()) return@launch
            isBusy = true
            try {
                manualDisconnectHold = false
                blockedUntil = 0L
                failCount = 0
                if (session.state() == ProtocolSession.State.AUTHED) {
                    val attemptId = activeAttemptId
                    isRefreshing = true
                    pollPausedUntil = nowMs() + POLL_PAUSE_ON_REFRESH_MS
                    startRefreshTimeout()
                    try {
                        session.queryBasic()
                        if (session.state() == ProtocolSession.State.IDLE) {
                            handleAttemptClosed(attemptId, "")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        appendLog("刷新失败: ${e.message ?: e::class.simpleName}")
                        if (session.state() == ProtocolSession.State.IDLE) {
                            handleAttemptClosed(attemptId, "")
                        }
                    }
                } else {
                    isRefreshing = true
                    val preferred = scanDevicesInternal()
                    if (preferred != null) {
                        connectDeviceInternal(preferred)
                    } else if (devices.isEmpty()) {
                        status = "未发现设备"
                    }
                }
            } finally {
                cancelRefreshTimeout()
                isRefreshing = false
                isBusy = false
                operationMutex.unlock()
            }
        }
    }

    fun connectDevice(device: MidiDeviceDescriptor) {
        if (disposed || isBusy || operationMutex.isLocked) return
        uiScope.launch {
            if (!operationMutex.tryLock()) return@launch
            isBusy = true
            try {
                manualDisconnectHold = false
                blockedUntil = 0L
                failCount = 0
                connectDeviceInternal(device)
            } finally {
                isBusy = false
                operationMutex.unlock()
            }
        }
    }

    fun updateAutoPollPaused(paused: Boolean) {
        if (autoPollPaused == paused) return
        autoPollPaused = paused
        appendLog(if (paused) "已暂停自动轮询" else "已恢复自动轮询")
        if (!paused && started && !disposed) {
            pollWake.trySend(Unit)
        }
    }

    fun updateCrcPolicy(policy: CrcPolicy) {
        crcPolicy = policy
        session.setCrcPolicy(policy)
    }

    fun updateTransportModeOverride(override: TransportModeOverride) {
        transportModeOverride = override
        session.setTransportModeOverride(override)
    }

    fun disconnectSession() {
        if (disposed || operationMutex.isLocked) return
        uiScope.launch {
            if (!operationMutex.tryLock()) return@launch
            isBusy = true
            try {
                manualDisconnectHold = true
                ++activeAttemptId
                cancelRefreshTimeout()
                isRefreshing = false
                session.close("")
                appendLog("已手动断开连接")
                status = "已手动断开"
                diagnostics = session.diagnostics()
            } finally {
                isBusy = false
                operationMutex.unlock()
            }
        }
    }

    fun sendTestCommand(command: Int, payload: ByteArray? = null) {
        if (disposed || isBusy || operationMutex.isLocked) return
        val payloadCopy = payload?.copyOf()
        uiScope.launch {
            if (!operationMutex.tryLock()) return@launch
            isBusy = true
            isSendingCommand = true
            pollPausedUntil = nowMs() + DEBUG_POLL_PAUSE_MS
            try {
                lastCommandResult = session.sendRawCommand(command, payloadCopy)
                diagnostics = session.diagnostics()
            } finally {
                isSendingCommand = false
                isBusy = false
                operationMutex.unlock()
            }
        }
    }

    fun queryFaultRecordsDebug() {
        if (disposed || isBusy || operationMutex.isLocked) return
        uiScope.launch {
            if (!operationMutex.tryLock()) return@launch
            isBusy = true
            isSendingCommand = true
            pollPausedUntil = nowMs() + DEBUG_POLL_PAUSE_MS
            try {
                lastCommandResult = session.queryFaultRecordsManual()
                diagnostics = session.diagnostics()
            } finally {
                isSendingCommand = false
                isBusy = false
                operationMutex.unlock()
            }
        }
    }

    fun clearStorageError() {
        storageError = ""
    }

    fun deleteSnapshot(connectionId: Long, onDeleted: (() -> Unit)? = null) {
        if (disposed) return
        uiScope.launch {
            repository.delete(connectionId)
                .onSuccess { updated ->
                    storageError = ""
                    applySnapshots(updated)
                    onDeleted?.invoke()
                }
                .onFailure { error ->
                    val msg = "删除快照失败：${error.message ?: error::class.simpleName}"
                    storageError = msg
                    appendLog(msg)
                }
        }
    }

    fun deleteSnapshots(ids: Set<Long>, onDeleted: (() -> Unit)? = null) {
        if (disposed || ids.isEmpty()) return
        uiScope.launch {
            repository.deleteMany(ids)
                .onSuccess { updated ->
                    storageError = ""
                    applySnapshots(updated)
                    onDeleted?.invoke()
                }
                .onFailure { error ->
                    val msg = "批量删除失败：${error.message ?: error::class.simpleName}"
                    storageError = msg
                    appendLog(msg)
                }
        }
    }

    fun clearSnapshots(onCleared: (() -> Unit)? = null) {
        if (disposed) return
        uiScope.launch {
            repository.clear()
                .onSuccess { updated ->
                    storageError = ""
                    applySnapshots(updated)
                    onCleared?.invoke()
                }
                .onFailure { error ->
                    val msg = "清空历史失败：${error.message ?: error::class.simpleName}"
                    storageError = msg
                    appendLog(msg)
                }
        }
    }

    fun exportSnapshotMarkdown(snapshot: ConnectionSnapshot): String {
        val stamp = SnapshotCodec.formatFileStamp(if (snapshot.connectedAt > 0L) snapshot.connectedAt else nowMs())
        val fileName = "voltear-snap-$stamp.md"
        val result = platform.exportText(
            fileName = fileName,
            mimeType = "text/markdown",
            subject = "VoltEar 连接快照",
            content = snapshot.toMarkdown(),
        )
        return result.getOrElse { "导出失败：${it.message ?: it::class.simpleName}" }.also {
            exportMessage = it
        }
    }

    fun exportSnapshotJson(snapshot: ConnectionSnapshot): String {
        val stamp = SnapshotCodec.formatFileStamp(if (snapshot.connectedAt > 0L) snapshot.connectedAt else nowMs())
        val fileName = "voltear-snap-$stamp.json"
        val result = platform.exportText(
            fileName = fileName,
            mimeType = "application/json",
            subject = "VoltEar 连接快照",
            content = snapshot.toJsonString(pretty = true),
        )
        return result.getOrElse { "导出失败：${it.message ?: it::class.simpleName}" }.also {
            exportMessage = it
        }
    }

    fun copyText(label: String, text: String): String =
        platform.copyText(label, text)
            .getOrElse { "复制失败：${it.message ?: it::class.simpleName}" }

    fun copyLogEntry(entry: LogEntry): String {
        val text = "${entry.time}  ${entry.message}"
        return platform.copyText("VoltEar 日志", text)
            .map { "已复制 ${entry.time} 日志" }
            .getOrElse { "复制失败：${it.message ?: it::class.simpleName}" }
    }

    fun clearLogs() {
        onMain {
            logs.clear()
            exportMessage = ""
        }
    }

    fun exportLogs(): String {
        val stamp = SnapshotCodec.formatFileStamp(nowMs())
        val fileName = "voltear-log-$stamp.txt"
        val logText = if (logs.isEmpty()) {
            "(暂无日志)"
        } else {
            logs.joinToString("\n") { "${it.time}  ${it.message}" }
        }
        val content = "$logText\n\n===== 历史快照 =====\n${SnapshotCodec.exportAllText(snapshots)}"
        val result = platform.exportText(
            fileName = fileName,
            mimeType = "text/plain",
            subject = "VoltEar 日志",
            content = content,
        )
        return result.getOrElse { "导出失败：${it.message ?: it::class.simpleName}" }.also {
            exportMessage = it
        }
    }

    fun snapshotById(connectionId: Long): ConnectionSnapshot? =
        snapshots.firstOrNull { it.connectionId == connectionId }

    fun dispose() {
        if (disposed) return
        disposed = true
        cancelRefreshTimeout()
        scanJob?.cancel()
        scanJob = null
        liveRefreshJob?.cancel()
        liveRefreshJob = null
        scanWake.close()
        pollWake.close()
        uiScope.cancel()
        session.dispose()
    }

    private suspend fun scanLoop() {
        while (currentCoroutineContext().isActive && !disposed) {
            if (appActive &&
                !manualDisconnectHold &&
                session.state() == ProtocolSession.State.IDLE &&
                !isBusy &&
                !operationMutex.isLocked &&
                !pollInFlight &&
                nowMs() >= blockedUntil
            ) {
                if (operationMutex.tryLock()) {
                    isBusy = true
                    try {
                        val preferred = scanDevicesInternal()
                        if (preferred == null) {
                            if (devices.isEmpty()) {
                                status = "未发现设备"
                                failCount = 0
                            }
                        } else if (appActive &&
                            session.state() == ProtocolSession.State.IDLE &&
                            nowMs() >= blockedUntil
                        ) {
                            connectDeviceInternal(preferred)
                        }
                    } finally {
                        isBusy = false
                        operationMutex.unlock()
                    }
                }
            }
            withTimeoutOrNull(SCAN_INTERVAL_MS) {
                scanWake.receive()
            }
        }
    }

    private suspend fun pollLoop() {
        while (currentCoroutineContext().isActive && !disposed) {
            if (appActive &&
                !autoPollPaused &&
                session.state() == ProtocolSession.State.AUTHED &&
                !isBusy &&
                !operationMutex.isLocked &&
                nowMs() >= pollPausedUntil
            ) {
                val attemptId = activeAttemptId
                pollInFlight = true
                try {
                    session.queryLive()
                    if (session.state() == ProtocolSession.State.IDLE) {
                        handleAttemptClosed(attemptId, "")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    appendLog("实时轮询异常: ${e.message ?: e::class.simpleName}")
                    try {
                        session.close("通信异常，已断开")
                    } catch (_: Throwable) {
                    }
                    handleAttemptClosed(attemptId, "通信异常，已断开")
                } finally {
                    pollInFlight = false
                }
            }
            withTimeoutOrNull(POLL_INTERVAL_MS) {
                pollWake.receive()
            }
        }
    }

    private suspend fun scanDevicesInternal(): MidiDeviceDescriptor? = try {
        val list = transport.listDevices()
        devices = list
        PbProtocol.findPreferredDevice(list)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        val msg = e.message ?: e::class.simpleName ?: "未知错误"
        status = "扫描失败：$msg"
        appendLog("扫描设备失败: $msg")
        scheduleBackoff()
        null
    }

    private suspend fun connectDeviceInternal(device: MidiDeviceDescriptor) {
        clearDeviceData()
        val id = allocateConnId()
        connId = id
        connStart = id
        pollPausedUntil = 0L
        val attemptId = ++activeAttemptId
        connectedDeviceLabel = describeDevice(device)
        status = "正在连接 $connectedDeviceLabel"
        try {
            val ok = session.connect(device)
            if (!ok) {
                appendLog("连接失败: ${describeDevice(device)}")
                handleAttemptClosed(attemptId, "")
                return
            }
            failCount = 0
            blockedUntil = 0L
            session.queryBasic()
            if (session.state() == ProtocolSession.State.IDLE) {
                handleAttemptClosed(attemptId, "")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            appendLog("连接异常: ${e.message ?: e::class.simpleName}")
            try {
                session.close("连接异常，已断开")
            } catch (_: Throwable) {
            }
            handleAttemptClosed(attemptId, "连接异常，已断开")
        }
    }

    private fun clearDeviceData() {
        fixed = null
        dynamic = null
        cells = emptyList()
        batteryCodes = emptyList()
        productionCode = ""
        productionCodeRaw = ""
        deviceTime = ""
        productionTime = ""
        faultRecords = emptyList()
        faultQueryStatus = FaultQueryStatus.UNQUERIED
    }

    private fun buildSnapshot(query: QuerySnapshot): ConnectionSnapshot? {
        if (!query.hasData()) return null
        val f = query.fixed
        val d = query.dynamic
        val cid = if (connId != 0L) connId else allocateConnId().also {
            connId = it
            connStart = it
        }
        return ConnectionSnapshot(
            connectionId = cid,
            connectedAt = if (connStart != 0L) connStart else cid,
            updatedAt = nowMs(),
            modelLabel = f?.let { PbProtocol.modelLabel(it.productId) } ?: "",
            productId = f?.productId ?: 0,
            appVersion = f?.appText() ?: "",
            hwVersion = f?.hwText() ?: "",
            bootVersion = f?.bootText() ?: "",
            productionCode = query.productionCode.ifEmpty { query.productionCodeRaw },
            deviceTime = query.deviceTime,
            productionTime = query.productionTime,
            remainingCapacity = d?.remainingCapacity ?: 0,
            fullChargeCapacity = d?.fullChargeCapacity ?: 0,
            lastFaultCode = d?.lastFaultCode ?: 0,
            cellSeries = f?.cellSeries ?: 0,
            cellParallel = f?.cellParallel ?: 0,
            singleCellCapacity = f?.singleCellCapacity ?: 0,
            voltageMv = d?.voltage ?: 0,
            currentMa = d?.current ?: 0,
            soc = d?.soc ?: 0,
            soh = d?.soh ?: 0,
            cellMaxTemp = d?.cellMaxTemp ?: 0,
            cellMinTemp = d?.cellMinTemp ?: 0,
            mosMaxTemp = d?.mosMaxTemp ?: 0,
            cycleCount = d?.cycleCount ?: 0,
            faultCount = d?.faultCount ?: 0,
            cellsMv = query.cellsMv,
            batteryCodes = query.batteryCodes,
            batteryParsed = query.batteryCodes.map { code ->
                val info = PbProtocol.parseBatteryCode(code)
                "${info.manufacturer} / ${info.model} / ${info.productionDate}"
            },
            faultLines = query.faultRecords.map { "${it.timeText} ${it.name} ${it.detail}" },
        )
    }

    private fun applySnapshots(updated: List<ConnectionSnapshot>) {
        if (disposed) return
        snapshots.clear()
        snapshots.addAll(updated)
        val selected = selectedSnapshotId
        if (selected != null && updated.none { it.connectionId == selected }) {
            selectedSnapshotId = null
        }
    }

    private fun startRefreshTimeout() {
        cancelRefreshTimeout()
        refreshTimeoutJob = uiScope.launch {
            delay(REFRESH_TIMEOUT_MS)
            isRefreshing = false
        }
    }

    private fun cancelRefreshTimeout() {
        refreshTimeoutJob?.cancel()
        refreshTimeoutJob = null
    }

    private fun handleAttemptClosed(attemptId: Long, reason: String) {
        if (attemptId == 0L || attemptId != activeAttemptId) return
        if (reason.isNotEmpty() && closedReasonAttemptId != attemptId) {
            closedReasonAttemptId = attemptId
            status = reason
            appendLog(reason)
        }
        cancelRefreshTimeout()
        isRefreshing = false
        if (backoffAttemptId != attemptId) {
            backoffAttemptId = attemptId
            scheduleBackoff()
        }
    }

    private fun scheduleBackoff() {
        failCount += 1
        val waitMs = (BACKOFF_STEP_MS * failCount).coerceAtMost(BACKOFF_MAX_MS)
        blockedUntil = nowMs() + waitMs
    }

    private fun allocateConnId(): Long {
        val now = nowMs()
        val id = if (now > lastConnId) now else lastConnId + 1L
        lastConnId = id
        return id
    }

    private fun appendLog(line: String) {
        logs.add(LogEntry(id = nextLogId++, time = formatClockTime(nowMs()), message = line))
        while (logs.size > MAX_LOGS) {
            logs.removeAt(0)
        }
    }

    private fun onMain(block: () -> Unit) {
        if (disposed) return
        uiScope.launch {
            if (!disposed) block()
        }
    }

    private fun describeDevice(device: MidiDeviceDescriptor): String =
        listOf(device.manufacturer, device.product.ifEmpty { device.name })
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .ifEmpty { "USB-MIDI 设备" }

    private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()

    private companion object {
        const val MAX_LOGS = 400
        const val SCAN_INTERVAL_MS = 1_500L
        const val POLL_INTERVAL_MS = 2_000L
        const val REFRESH_TIMEOUT_MS = 6_000L
        const val POLL_PAUSE_ON_REFRESH_MS = 8_000L
        const val DEBUG_POLL_PAUSE_MS = 3_000L
        const val BACKOFF_STEP_MS = 5_000L
        const val BACKOFF_MAX_MS = 30_000L
    }
}

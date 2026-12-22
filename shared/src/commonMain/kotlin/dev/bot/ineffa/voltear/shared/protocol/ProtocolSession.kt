package dev.bot.ineffa.voltear.shared.protocol

import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import dev.bot.ineffa.voltear.shared.MidiMessageReceiver
import dev.bot.ineffa.voltear.shared.MidiTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile
import kotlin.coroutines.ContinuationInterceptor
import kotlin.time.Clock

/** 异常记录查询三态（外加未查询初态）。 */
enum class FaultQueryStatus {
    UNQUERIED,
    OK,
    READ_FAILED,
    UNKNOWN,
}

/**
 * CRC 校验失败帧处理策略：
 * - [STRICT]：所有 CRC 失败帧一律丢弃，不更新状态、不唤醒等待者。
 * - [COMPAT_STRICT_CRITICAL]：对齐官网兼容思路，只读查询帧记告警后放行，但握手/认证/写时间/故障复位等关键命令强制拒收坏帧。
 * - [COMPAT_ALLOW_ALL]：完全对齐官网 check.js，所有命令 CRC 失败均仅告警不阻断。
 */
enum class CrcPolicy {
    STRICT,
    COMPAT_STRICT_CRITICAL,
    COMPAT_ALLOW_ALL,
}

/** 一次完整全量查询（queryBasic）产出的原子快照，避免上层依赖多条分散回调拼装状态。 */
data class QuerySnapshot(
    val fixed: PbProtocol.FixedInfo? = null,
    val dynamic: PbProtocol.DynamicInfo? = null,
    val cellsMv: List<Int> = emptyList(),
    val batteryCodes: List<String> = emptyList(),
    val productionCode: String = "",
    val productionCodeRaw: String = "",
    val deviceTime: String = "",
    val productionTime: String = "",
    val faultRecords: List<PbProtocol.FaultRecord> = emptyList(),
    val faultQueryStatus: FaultQueryStatus = FaultQueryStatus.UNQUERIED,
) {
    fun hasData(): Boolean =
        fixed != null ||
            dynamic != null ||
            cellsMv.isNotEmpty() ||
            batteryCodes.isNotEmpty() ||
            productionCode.isNotEmpty() ||
            productionCodeRaw.isNotEmpty() ||
            deviceTime.isNotEmpty() ||
            productionTime.isNotEmpty() ||
            faultRecords.isNotEmpty()
}

/** 供调试界面实时展示的会话诊断快照。 */
data class SessionDiagnostics(
    val state: ProtocolSession.State = ProtocolSession.State.IDLE,
    val transportMode: TransportMode? = null,
    val rxCallbacks: Int = 0,
    val rxBytes: Long = 0L,
    val crcFailCount: Int = 0,
    val lastCrcFailCmd: Int = -1,
)

/** Shared protocol state machine. Platform code only supplies raw MIDI bytes. */
class ProtocolSession(
    private val transport: MidiTransport,
    private val listener: Listener,
    private val probeDelayMs: Long = 600L,
    private val crcPolicy: CrcPolicy = CrcPolicy.COMPAT_STRICT_CRITICAL,
    private val ktkuptInitTimeoutMs: Long = 600L,
) {
    interface Listener {
        fun onState(state: State)
        fun onFixed(info: PbProtocol.FixedInfo) {}
        fun onDynamic(info: PbProtocol.DynamicInfo) {}
        fun onCells(valuesMv: IntArray) {}
        fun onQueryStarted() {}
        fun onQueryCompleted(snapshot: QuerySnapshot) {}
        fun onCode(command: Int, value: String) {}
        fun onTimestamp(command: Int, value: String) {}
        fun onFaultRecords(records: List<PbProtocol.FaultRecord>, status: FaultQueryStatus) {}
        fun onRawFrame(frame: PbProtocol.Frame) {}
        fun onDiagnostics(diagnostics: SessionDiagnostics) {}
        fun onLog(line: String) {}
        fun onClosed(reason: String) {}
    }

    enum class State {
        IDLE,
        CONNECTING,
        CONNECTED,
        AUTHED,
    }

    private data class DispatchedFrame(
        val frame: PbProtocol.Frame,
        val fixedInfo: PbProtocol.FixedInfo? = null,
        val dynamicInfo: PbProtocol.DynamicInfo? = null,
        val cellsMv: List<Int>? = null,
        val codeText: String? = null,
        val rawHex: String? = null,
        val timestampText: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requestMutex = Mutex()
    private val closeMutex = Mutex()
    private val pendingMutex = Mutex()
    private val rxStateMutex = Mutex()
    private var parser = PbProtocol.Parser()
    private val unwrapper = PbProtocol.VendorSysexUnwrapper()

    @Volatile private var activeCrcPolicy: CrcPolicy = crcPolicy
    @Volatile private var transportOverride: TransportModeOverride = TransportModeOverride.AUTO
    @Volatile private var activeTransportMode: TransportMode = TransportMode.CH9347
    @Volatile private var pendingKtkUptInit: CompletableDeferred<Boolean>? = null
    @Volatile private var pendingCommand = -1
    @Volatile private var pendingResponse: CompletableDeferred<DispatchedFrame?>? = null
    @Volatile private var activeRxChannel: Channel<ByteArray>? = null
    @Volatile private var rxJob: Job? = null
    @Volatile private var currentState = State.IDLE
    @Volatile private var sessionOpen = false
    @Volatile private var isDisposed = false
    @Volatile private var rxCallbacks = 0
    @Volatile private var rxBytes = 0L
    @Volatile private var crcFailCountSnapshot = 0
    @Volatile private var lastCrcFailCmdSnapshot = -1
    @Volatile private var cellSeriesCount = 0

    private var timeoutStreak = 0
    private var lastFaultCount = -1

    suspend fun connect(device: MidiDeviceDescriptor): Boolean {
        if (isDisposed) return false
        close()
        if (isDisposed) return false

        setState(State.CONNECTING)
        val override = transportOverride
        val detectedMode = when (override) {
            TransportModeOverride.AUTO -> PbProtocol.detectTransportMode(device)
            TransportModeOverride.FORCE_CH9347 -> TransportMode.CH9347
            TransportModeOverride.FORCE_KTKUPT -> TransportMode.KTKUPT
        }
        rxStateMutex.withLock {
            activeTransportMode = detectedMode
            parser = PbProtocol.Parser()
            unwrapper.reset(detectedMode)
        }
        rxCallbacks = 0
        rxBytes = 0L
        crcFailCountSnapshot = 0
        lastCrcFailCmdSnapshot = -1
        cellSeriesCount = 0
        lastFaultCount = -1
        emitDiagnostics()
        pendingMutex.withLock {
            timeoutStreak = 0
            pendingKtkUptInit = null
        }

        val channel = Channel<ByteArray>(Channel.UNLIMITED)
        val rxDispatcher = currentCoroutineContext()[ContinuationInterceptor] ?: Dispatchers.Default
        val consumer = scope.launch(rxDispatcher) {
            for (bytes in channel) {
                receive(bytes)
            }
        }
        activeRxChannel = channel
        rxJob = consumer
        sessionOpen = true

        return try {
            transport.open(device, MidiMessageReceiver { bytes ->
                if (!isDisposed) {
                    channel.trySend(bytes.copyOf())
                }
            })
            if (isDisposed || !sessionOpen) {
                close()
                return false
            }

            setState(State.CONNECTED)
            val overrideNote = if (override != TransportModeOverride.AUTO) "（已强制覆写）" else ""
            listener.onLog("MIDI 通道已建立 · 识别通道模式：${detectedMode.label}$overrideNote")

            if (detectedMode == TransportMode.CH9347) {
                if (!sendCh9347InitProbe()) return false
            } else {
                val initAck = CompletableDeferred<Boolean>()
                val initRegistered = pendingMutex.withLock {
                    if (!sessionOpen || isDisposed) {
                        false
                    } else {
                        pendingKtkUptInit = initAck
                        true
                    }
                }
                if (!initRegistered) return false

                val initPacket = PbProtocol.buildKtkUptInit()
                listener.onLog("初始化探针 · KTKUPT 发 0x00 探测帧 ${PbProtocol.hex(initPacket, 0, initPacket.size)}")
                try {
                    transport.send(initPacket)
                } catch (e: CancellationException) {
                    clearPendingKtkUptInitIfCurrent(initAck)
                    throw e
                } catch (e: Throwable) {
                    clearPendingKtkUptInitIfCurrent(initAck)
                    val reason = "初始化探针发送失败: ${e.message ?: e::class.simpleName}"
                    listener.onLog(reason)
                    close(reason)
                    return false
                }

                val acked = try {
                    withTimeoutOrNull(ktkuptInitTimeoutMs) { initAck.await() } == true
                } finally {
                    clearPendingKtkUptInitIfCurrent(initAck)
                }
                if (isDisposed || !sessionOpen) return false

                if (acked) {
                    listener.onLog(
                        "初始化探针 · KTKUPT 已应答（期间接收回调 $rxCallbacks 次 / 共 ${rxBytes}B）",
                    )
                    val settleDelayMs = minOf(probeDelayMs.coerceAtLeast(0L), 300L)
                    if (settleDelayMs > 0L) {
                        delay(settleDelayMs)
                    }
                    if (isDisposed || !sessionOpen) return false
                } else if (override == TransportModeOverride.AUTO) {
                    listener.onLog("初始化探针 · KTKUPT ${ktkuptInitTimeoutMs}ms 内无应答，回退尝试 CH9347 模式")
                    rxStateMutex.withLock {
                        activeTransportMode = TransportMode.CH9347
                        unwrapper.reset(TransportMode.CH9347)
                        parser.reset()
                    }
                    emitDiagnostics()
                    if (!sendCh9347InitProbe()) return false
                } else {
                    listener.onLog(
                        "初始化探针 · 强制 KTKUPT 模式，${ktkuptInitTimeoutMs}ms 内无应答，跳过 CH9347 回退，继续握手",
                    )
                }
            }

            val nonce = PbProtocol.randomNonce()
            listener.onLog("握手 · 发 0x60 random=${PbProtocol.hex(nonce, 0, nonce.size)}")
            val handshake = request(PbProtocol.CMD_HANDSHAKE, nonce)?.frame
            if (handshake == null) {
                listener.onLog("握手无响应")
                close("握手无响应")
                return false
            }

            val responseRandom = when {
                handshake.dataLen() >= 6 -> handshake.data.copyOfRange(2, 6)
                handshake.dataLen() == 4 -> handshake.data
                else -> {
                    val reason = "握手响应长度异常: ${handshake.dataLen()}"
                    listener.onLog(reason)
                    close(reason)
                    return false
                }
            }
            val algorithm = if (handshake.dataLen() >= 6) PbProtocol.u16(handshake.data, 0) else 0
            listener.onLog(
                "握手 ← 算法ID=0x${algorithm.toHex2()} respRandom=${PbProtocol.hex(responseRandom, 0, responseRandom.size)}",
            )

            val check = PbProtocol.computeAuth(algorithm, nonce, responseRandom)
            listener.onLog("认证 · 发 0x61 check=${PbProtocol.hex(check, 0, check.size)}")
            val auth = request(PbProtocol.CMD_AUTH, check)?.frame
            if (auth == null) {
                listener.onLog("认证无响应")
                close("认证无响应")
                return false
            }
            if (auth.dataLen() < 2) {
                val reason = "认证响应长度不足: ${auth.dataLen()}"
                listener.onLog(reason)
                close(reason)
                return false
            }

            pendingMutex.withLock { timeoutStreak = 0 }
            setState(State.AUTHED)
            listener.onLog("认证通过 · 通道 ${activeTransportMode.label} · 开始查询设备信息")
            true
        } catch (e: CancellationException) {
            close()
            throw e
        } catch (error: Throwable) {
            close("连接失败: ${error.message ?: error::class.simpleName}")
            false
        }
    }

    suspend fun queryBasic(): Boolean {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) return false
        listener.onQueryStarted()
        var fixedInfo: PbProtocol.FixedInfo? = null
        var dynamicInfo: PbProtocol.DynamicInfo? = null
        var cellsMv: List<Int> = emptyList()
        var productionCode = ""
        var productionCodeRaw = ""
        var batteryCodes: List<String> = emptyList()
        var deviceTime = ""
        var productionTime = ""
        var faultRecords: List<PbProtocol.FaultRecord> = emptyList()
        var faultQueryStatus = FaultQueryStatus.UNQUERIED
        return try {
            val fixed = request(PbProtocol.CMD_FIXED_INFO, null)
            fixedInfo = fixed?.fixedInfo
            val dynamic = request(PbProtocol.CMD_DYNAMIC_INFO, null)
            dynamicInfo = dynamic?.dynamicInfo
            val cells = request(PbProtocol.CMD_CELL_VOLTAGES, null)
            cells?.cellsMv?.let { cellsMv = it }
            val prod = request(PbProtocol.CMD_PRODUCTION_CODE, null)
            prod?.codeText?.let { productionCode = it }
            prod?.rawHex?.let { productionCodeRaw = it }
            val series = fixedInfo?.cellSeries ?: cellSeriesCount
            batteryCodes = queryBatteryCodes(series)
            writeDeviceTimestamp()
            request(PbProtocol.CMD_DEVICE_TIMESTAMP, null)?.timestampText?.let { deviceTime = it }
            request(PbProtocol.CMD_PRODUCTION_TIME, null)?.timestampText?.let { productionTime = it }
            if (dynamicInfo != null && dynamicInfo.faultCount == 0) {
                lastFaultCount = 0
                faultRecords = emptyList()
                faultQueryStatus = FaultQueryStatus.OK
                listener.onFaultRecords(emptyList(), FaultQueryStatus.OK)
            } else {
                val (records, status) = queryFaultRecords(dynamicInfo?.faultCount)
                faultRecords = records
                faultQueryStatus = status
            }
            currentState == State.AUTHED && (fixed != null || dynamic != null || cells != null)
        } finally {
            listener.onQueryCompleted(
                QuerySnapshot(
                    fixed = fixedInfo,
                    dynamic = dynamicInfo,
                    cellsMv = cellsMv,
                    batteryCodes = batteryCodes,
                    productionCode = productionCode,
                    productionCodeRaw = productionCodeRaw,
                    deviceTime = deviceTime,
                    productionTime = productionTime,
                    faultRecords = faultRecords,
                    faultQueryStatus = faultQueryStatus,
                ),
            )
        }
    }

    /** 设备支持页每秒刷新的实时部分。仅在 faultCount 变化时重拉故障记录。 */
    suspend fun queryLive(): Boolean {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) return false
        val dynamic = request(PbProtocol.CMD_DYNAMIC_INFO, null)
        val cells = request(PbProtocol.CMD_CELL_VOLTAGES, null)
        val dynamicInfo = dynamic?.dynamicInfo
        if (dynamicInfo != null && dynamicInfo.faultCount != lastFaultCount) {
            if (dynamicInfo.faultCount == 0) {
                lastFaultCount = 0
                listener.onFaultRecords(emptyList(), FaultQueryStatus.OK)
            } else {
                queryFaultRecords(dynamicInfo.faultCount)
            }
        }
        return currentState == State.AUTHED && (dynamic != null || cells != null)
    }

    fun state(): State = currentState

    fun transportMode(): TransportMode = activeTransportMode

    fun crcPolicy(): CrcPolicy = activeCrcPolicy

    fun setCrcPolicy(policy: CrcPolicy) {
        activeCrcPolicy = policy
        listener.onLog("CRC 策略已切换为 ${policy.name}")
    }

    fun transportModeOverride(): TransportModeOverride = transportOverride

    fun setTransportModeOverride(override: TransportModeOverride) {
        transportOverride = override
        listener.onLog("通道模式覆写已切换为 ${override.label}")
    }

    fun diagnostics(): SessionDiagnostics = SessionDiagnostics(
        state = currentState,
        transportMode = when (currentState) {
            State.IDLE -> null
            State.CONNECTING,
            State.CONNECTED,
            State.AUTHED -> activeTransportMode
        },
        rxCallbacks = rxCallbacks,
        rxBytes = rxBytes,
        crcFailCount = crcFailCountSnapshot,
        lastCrcFailCmd = lastCrcFailCmdSnapshot,
    )

    /** 调试用单条命令发送：不计入连续超时自动断开计数。 */
    suspend fun sendRawCommand(
        command: Int,
        data: ByteArray? = null,
        timeoutMs: Long = 1500L,
    ): CommandResult {
        val cmd = command and 0xFF
        val payload = data?.copyOf() ?: ByteArray(0)
        val payloadHex = if (payload.isNotEmpty()) PbProtocol.hex(payload, 0, payload.size) else ""
        val mode = if (currentState == State.IDLE) null else activeTransportMode
        if (command !in 0..0xFF) {
            return CommandResult(
                command = command,
                requestPayloadHex = payloadHex,
                transportMode = mode,
                elapsedMs = 0L,
                success = false,
                errorMessage = "命令码超出范围（00~FF）",
            )
        }
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) {
            return CommandResult(
                command = cmd,
                requestPayloadHex = payloadHex,
                transportMode = mode,
                elapsedMs = 0L,
                success = false,
                errorMessage = "设备未认证，无法发送指令",
            )
        }
        val frameSize = PbProtocol.buildFrame(cmd, payload.takeIf { it.isNotEmpty() }).size
        if (frameSize > PbProtocol.Parser.MAX_FRAME_BODY_SIZE) {
            return CommandResult(
                command = cmd,
                requestPayloadHex = payloadHex,
                transportMode = mode,
                elapsedMs = 0L,
                success = false,
                errorMessage = "帧长度 ${frameSize}B 超过上限 ${PbProtocol.Parser.MAX_FRAME_BODY_SIZE}B",
            )
        }
        val startMs = Clock.System.now().toEpochMilliseconds()
        val dispatched = request(
            command = cmd,
            data = payload.takeIf { it.isNotEmpty() },
            timeoutMs = timeoutMs,
            countTimeoutTowardsDisconnect = false,
        )
        val elapsedMs = (Clock.System.now().toEpochMilliseconds() - startMs).coerceAtLeast(0L)
        if (dispatched == null) {
            val error = if (!sessionOpen || isDisposed || currentState != State.AUTHED) {
                "会话已断开"
            } else {
                "等待 ${timeoutMs}ms 无响应"
            }
            return CommandResult(
                command = cmd,
                requestPayloadHex = payloadHex,
                transportMode = activeTransportMode,
                elapsedMs = elapsedMs,
                success = false,
                errorMessage = error,
            )
        }
        val frame = dispatched.frame
        return CommandResult(
            command = cmd,
            requestPayloadHex = payloadHex,
            transportMode = activeTransportMode,
            elapsedMs = elapsedMs,
            success = true,
            responseFrameHex = if (frame.dataLen() > 0) PbProtocol.hex(frame.data, 0, frame.data.size) else "",
            responseDataLen = frame.dataLen(),
            crcValid = frame.crcValid,
            parsedSummary = DebugProtocolTools.formatFrameSummary(frame),
        )
    }

    /** 调试用手动读取异常记录（完整执行 0x57 重置 + 0x58 逐条拉取）。 */
    suspend fun queryFaultRecordsManual(): CommandResult {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) {
            return CommandResult(
                command = PbProtocol.CMD_FAULT_RECORD,
                requestPayloadHex = "",
                transportMode = null,
                elapsedMs = 0L,
                success = false,
                errorMessage = "设备未认证，无法读取异常记录",
            )
        }
        val startMs = Clock.System.now().toEpochMilliseconds()
        val (records, status) = queryFaultRecords(deviceFaultCount = null)
        val elapsedMs = (Clock.System.now().toEpochMilliseconds() - startMs).coerceAtLeast(0L)
        return when (status) {
            FaultQueryStatus.OK -> CommandResult(
                command = PbProtocol.CMD_FAULT_RECORD,
                requestPayloadHex = "",
                transportMode = activeTransportMode,
                elapsedMs = elapsedMs,
                success = true,
                responseDataLen = records.size,
                parsedSummary = if (records.isEmpty()) "无异常记录" else "已读取 ${records.size} 条异常记录",
            )
            FaultQueryStatus.READ_FAILED -> CommandResult(
                command = PbProtocol.CMD_FAULT_RECORD,
                requestPayloadHex = "",
                transportMode = activeTransportMode,
                elapsedMs = elapsedMs,
                success = false,
                errorMessage = "读取失败：0x57 报告有记录，但 0x58 未取回数据",
            )
            FaultQueryStatus.UNKNOWN -> CommandResult(
                command = PbProtocol.CMD_FAULT_RECORD,
                requestPayloadHex = "",
                transportMode = activeTransportMode,
                elapsedMs = elapsedMs,
                success = false,
                errorMessage = "状态不明：0x57 无响应且 0x58 未返回数据",
            )
            FaultQueryStatus.UNQUERIED -> CommandResult(
                command = PbProtocol.CMD_FAULT_RECORD,
                requestPayloadHex = "",
                transportMode = activeTransportMode,
                elapsedMs = elapsedMs,
                success = false,
                errorMessage = "会话已断开或未执行查询",
            )
        }
    }

    suspend fun close(reason: String = "") = closeMutex.withLock {
        sessionOpen = false
        val (pending, initWaiter) = pendingMutex.withLock {
            val deferred = pendingResponse
            pendingResponse = null
            pendingCommand = -1
            val init = pendingKtkUptInit
            pendingKtkUptInit = null
            timeoutStreak = 0
            deferred to init
        }
        pending?.complete(null)
        initWaiter?.complete(false)

        val channel = activeRxChannel
        activeRxChannel = null
        channel?.close()

        val job = rxJob
        rxJob = null
        job?.cancel()

        val wasState = currentState
        try {
            transport.close()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            listener.onLog("关闭传输通道异常: ${e.message ?: e::class.simpleName}")
        } finally {
            if (currentState != State.IDLE) {
                setState(State.IDLE)
                if (wasState != State.IDLE && reason.isNotEmpty()) {
                    listener.onClosed(reason)
                }
            } else {
                emitDiagnostics()
            }
        }
    }

    fun dispose() {
        if (isDisposed) return
        isDisposed = true
        sessionOpen = false

        val pending = pendingResponse
        pendingResponse = null
        pendingCommand = -1
        val initWaiter = pendingKtkUptInit
        pendingKtkUptInit = null
        pending?.complete(null)
        initWaiter?.complete(false)

        val channel = activeRxChannel
        activeRxChannel = null
        channel?.close()

        val job = rxJob
        rxJob = null
        job?.cancel()

        scope.cancel()
        transport.dispose()

        if (currentState != State.IDLE) {
            setState(State.IDLE)
        }
    }

    private suspend fun sendCh9347InitProbe(): Boolean {
        val ctrlPayload = PbProtocol.randomCtrlPayload(9)
        val ctrl = PbProtocol.buildVendorCtrl(0x55, ctrlPayload, 9)
        listener.onLog("初始化探针 · CH9347 发 0x55 控制帧 ${PbProtocol.hex(ctrl, 0, ctrl.size)}")
        try {
            transport.send(ctrl)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val reason = "初始化探针发送失败: ${e.message ?: e::class.simpleName}"
            listener.onLog(reason)
            close(reason)
            return false
        }
        if (probeDelayMs > 0L) {
            delay(probeDelayMs)
        }
        if (isDisposed || !sessionOpen) return false
        listener.onLog(
            "初始化探针 · 已等待 ${probeDelayMs.coerceAtLeast(0L)}ms · " +
                "期间接收回调 $rxCallbacks 次 / 共 ${rxBytes}B",
        )
        return true
    }

    private suspend fun clearPendingKtkUptInitIfCurrent(waiter: CompletableDeferred<Boolean>) {
        pendingMutex.withLock {
            if (pendingKtkUptInit === waiter) {
                pendingKtkUptInit = null
            }
        }
    }

    private suspend fun request(
        command: Int,
        data: ByteArray?,
        timeoutMs: Long = 1200L,
        countTimeoutTowardsDisconnect: Boolean = true,
    ): DispatchedFrame? = requestMutex.withLock {
        if (!sessionOpen || isDisposed) return@withLock null
        val frame = PbProtocol.buildFrame(command, data)
        val mode = activeTransportMode
        val packets = PbProtocol.wrapSysexPackets(frame, mode)
        val response = CompletableDeferred<DispatchedFrame?>()

        val registered = pendingMutex.withLock {
            if (!sessionOpen || isDisposed) {
                false
            } else {
                pendingCommand = command
                pendingResponse = response
                true
            }
        }
        if (!registered) return@withLock null

        try {
            for ((index, packet) in packets.withIndex()) {
                if (index > 0 && mode == TransportMode.CH9347) {
                    delay(10L)
                }
                transport.send(packet)
            }
            val totalWrapped = packets.sumOf { it.size }
            val firstPacket = packets.first()
            val framePreview = PbProtocol.hex(frame, 0, minOf(frame.size, 20)) +
                if (frame.size > 20) " …(${frame.size}B)" else ""
            val sysexPreview = PbProtocol.hex(firstPacket, 0, minOf(firstPacket.size, 24)) +
                if (firstPacket.size > 24 || packets.size > 1) " …" else ""
            val chunkInfo = if (packets.size > 1) "/${packets.size}片" else ""
            listener.onLog("TX [${mode.label}] $framePreview  → 封装 ${totalWrapped}B$chunkInfo: $sysexPreview")
        } catch (e: CancellationException) {
            clearPendingIfCurrent(response)
            throw e
        } catch (e: Throwable) {
            clearPendingIfCurrent(response)
            val reason = "发送失败: ${e.message ?: e::class.simpleName}"
            listener.onLog(reason)
            close(reason)
            return@withLock null
        }

        val startedCallbacks = rxCallbacks
        val startedBytes = rxBytes
        val result = try {
            withTimeoutOrNull(timeoutMs) { response.await() }
        } finally {
            clearPendingIfCurrent(response)
        }

        if (result == null) {
            if (!sessionOpen || isDisposed) return@withLock null
            if (countTimeoutTowardsDisconnect) {
                val streak = pendingMutex.withLock { ++timeoutStreak }
                listener.onLog(
                    "超时判定 · 命令 0x${command.toHex2()} · 等待 ${timeoutMs}ms · " +
                        "接收回调 $rxCallbacks 次(+${rxCallbacks - startedCallbacks}) / " +
                        "共 ${rxBytes}B(+${rxBytes - startedBytes})",
                )
                if (streak >= 3) {
                    listener.onLog("连续 $streak 次无响应，判定设备已退出数据模式")
                    close("连续无响应，已断开")
                }
            } else {
                listener.onLog(
                    "调试指令超时 · 命令 0x${command.toHex2()} · 等待 ${timeoutMs}ms · " +
                        "接收回调 $rxCallbacks 次(+${rxCallbacks - startedCallbacks}) / " +
                        "共 ${rxBytes}B(+${rxBytes - startedBytes})",
                )
            }
        } else if (countTimeoutTowardsDisconnect) {
            pendingMutex.withLock { timeoutStreak = 0 }
        }
        result
    }

    private suspend fun clearPendingIfCurrent(response: CompletableDeferred<DispatchedFrame?>) {
        pendingMutex.withLock {
            if (pendingResponse === response) {
                pendingResponse = null
                pendingCommand = -1
            }
        }
    }

    private suspend fun writeDeviceTimestamp() {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) return
        val now = Clock.System.now().epochSeconds
        val resp = request(
            PbProtocol.CMD_SET_TIMESTAMP,
            byteArrayOf(
                (now and 0xFF).toByte(),
                ((now shr 8) and 0xFF).toByte(),
                ((now shr 16) and 0xFF).toByte(),
                ((now shr 24) and 0xFF).toByte(),
            ),
        )?.frame
        when {
            resp == null -> listener.onLog("设备时间 · 0x56 写入无响应")
            resp.dataLen() >= 1 && (resp.data[0].toInt() and 0xFF) == 0 ->
                listener.onLog("设备时间 · 0x56 写入成功")
            else -> {
                val code = if (resp.dataLen() >= 1) "0x${(resp.data[0].toInt() and 0xFF).toHex2()}" else "无数据"
                listener.onLog("设备时间 · 0x56 写入失败（$code）")
            }
        }
    }

    private suspend fun queryBatteryCodes(series: Int): List<String> {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) return emptyList()
        val count = if (series > 0) series else 4
        val collected = ArrayList<String>(count)
        for (index in 0 until count) {
            if (!sessionOpen || isDisposed) break
            val resp = request(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(index.toByte()))
            if (resp == null) {
                listener.onLog("电池编码 · 第 $index 条无响应，停止")
                break
            }
            if (resp.frame.dataLen() == 0) {
                listener.onLog("电池编码 · 第 $index 条为空，读取结束")
                break
            }
            resp.codeText?.let { collected.add(it) }
        }
        return collected
    }

    private suspend fun queryFaultRecords(deviceFaultCount: Int?): Pair<List<PbProtocol.FaultRecord>, FaultQueryStatus> {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) {
            return emptyList<PbProtocol.FaultRecord>() to FaultQueryStatus.UNQUERIED
        }

        var resetSaidHasRecord: Boolean? = null
        val reset = request(PbProtocol.CMD_FAULT_RESET, null, timeoutMs = 2000L)?.frame
        if (!sessionOpen || isDisposed) {
            return emptyList<PbProtocol.FaultRecord>() to FaultQueryStatus.UNQUERIED
        }

        if (reset == null) {
            listener.onLog("异常记录 · 重置指针 0x57 无响应，仍继续尝试读取")
        } else if (reset.dataLen() >= 1 && (reset.data[0].toInt() and 0xFF) == 1) {
            listener.onLog("异常记录 · 0x57 返回「无记录」，设备侧没有存过异常")
            lastFaultCount = deviceFaultCount ?: 0
            listener.onFaultRecords(emptyList(), FaultQueryStatus.OK)
            return emptyList<PbProtocol.FaultRecord>() to FaultQueryStatus.OK
        } else {
            val head = if (reset.dataLen() >= 1) {
                "data[0]=0x${(reset.data[0].toInt() and 0xFF).toHex2()}"
            } else {
                "dataLen=0"
            }
            resetSaidHasRecord = true
            listener.onLog("异常记录 · 0x57 返回「有记录」（$head），开始逐条读取")
        }

        val records = ArrayList<PbProtocol.FaultRecord>()
        while (records.size < MAX_FAULT_RECORDS && sessionOpen && !isDisposed) {
            val frame = request(PbProtocol.CMD_FAULT_RECORD, null, timeoutMs = 2000L)?.frame
            if (frame == null) {
                listener.onLog("异常记录 · 第 ${records.size + 1} 条无响应，停止（已读到 ${records.size} 条）")
                break
            }
            if (frame.dataLen() == 0) break
            val record = PbProtocol.FaultRecord.tryParse(frame.data)
            if (record == null) {
                listener.onLog("异常记录 · 第 ${records.size + 1} 条长度不足 8 字节，视为读完")
                break
            }
            records.add(record)
            listener.onLog("异常记录 · 第 ${records.size} 条：${record.timeText} · ${record.name} · ${record.detail}")
        }

        val status = when {
            records.isNotEmpty() -> {
                listener.onLog("异常记录 · 读取结束，共 ${records.size} 条")
                FaultQueryStatus.OK
            }
            resetSaidHasRecord == true -> {
                listener.onLog("异常记录 · 读取失败：0x57 说有记录，0x58 却一条没取回")
                FaultQueryStatus.READ_FAILED
            }
            else -> {
                listener.onLog("异常记录 · 状态不明：0x57 无响应，0x58 也未返回数据")
                FaultQueryStatus.UNKNOWN
            }
        }
        val sorted = records.sortedByDescending { it.timeSec }
        lastFaultCount = deviceFaultCount ?: if (sorted.isNotEmpty()) sorted.size else -1
        listener.onFaultRecords(sorted, status)
        return sorted to status
    }

    private suspend fun receive(bytes: ByteArray) {
        rxCallbacks++
        rxBytes += bytes.size
        if (bytes.isEmpty()) {
            emitDiagnostics()
            listener.onLog("RX 心跳 · 第 $rxCallbacks 次回调 · 0B · 累计 ${rxBytes}B")
            return
        }
        listener.onLog(
            "RX 原始 · 第 $rxCallbacks 次回调 · ${bytes.size}B · 累计 ${rxBytes}B\n  " +
                PbProtocol.hex(bytes, 0, bytes.size),
        )

        val plain = ArrayList<ByteArray>()
        val ctrls = ArrayList<PbProtocol.VendorSysexUnwrapper.Ctrl>()
        val frames = ArrayList<PbProtocol.Frame>()
        val mode: TransportMode
        val crcFailsBefore: Int
        val crcFailsAfter: Int
        val lastCrcFailCmd: Int
        rxStateMutex.withLock {
            mode = activeTransportMode
            unwrapper.feed(bytes, 0, bytes.size, plain, ctrls)
            unwrapper.drain(plain)
            crcFailsBefore = parser.crcFailCount
            for (chunk in plain) {
                parser.feed(chunk, 0, chunk.size, frames)
            }
            crcFailsAfter = parser.crcFailCount
            lastCrcFailCmd = parser.lastCrcFailCmd
            crcFailCountSnapshot = crcFailsAfter
            lastCrcFailCmdSnapshot = lastCrcFailCmd
        }
        emitDiagnostics()
        for (ctrl in ctrls) {
            listener.onLog("RX 控制帧 · 类型 0x${ctrl.type.toHex2()} · ${ctrl.payload.size}B: ${ctrl.hex()}")
            if (mode == TransportMode.KTKUPT && ctrl.type == PbProtocol.KTKUPT_CMD_INIT) {
                val initWaiter = pendingMutex.withLock {
                    val waiter = pendingKtkUptInit
                    pendingKtkUptInit = null
                    waiter
                }
                initWaiter?.complete(true)
            }
        }
        if (crcFailsAfter > crcFailsBefore) {
            listener.onLog(
                "警告 · CRC 校验失败累计 $crcFailsAfter 次" +
                    "（本次 +${crcFailsAfter - crcFailsBefore}，最后命令 0x${lastCrcFailCmd.toHex2()}）",
            )
        }
        if (plain.isNotEmpty()) {
            val previewLen = minOf(bytes.size, 24)
            val suffix = if (bytes.size > 24) " …(${bytes.size}B)" else ""
            listener.onLog("RX ${PbProtocol.hex(bytes, 0, previewLen)}$suffix  → 净载荷 ${plain.size} 段")
        }
        val policy = activeCrcPolicy
        for (frame in frames) {
            if (!frame.crcValid) {
                val cmdHex = "0x${frame.cmd.toHex2()}"
                val reject = when (policy) {
                    CrcPolicy.STRICT -> true
                    CrcPolicy.COMPAT_STRICT_CRITICAL -> frame.cmd in CRITICAL_CRC_COMMANDS
                    CrcPolicy.COMPAT_ALLOW_ALL -> false
                }
                if (reject) {
                    listener.onLog("CRC 校验失败，已丢弃命令 $cmdHex 帧（策略=${policy.name}）")
                    continue
                }
                listener.onLog("CRC 校验失败，兼容模式放行命令 $cmdHex 帧（策略=${policy.name}）")
            }
            dispatch(frame)
        }
    }

    private suspend fun dispatch(frame: PbProtocol.Frame) {
        var fixedInfo: PbProtocol.FixedInfo? = null
        var dynamicInfo: PbProtocol.DynamicInfo? = null
        var cellsMv: List<Int>? = null
        var codeText: String? = null
        var rawHex: String? = null
        var timestampText: String? = null
        try {
            when (frame.cmd) {
                PbProtocol.CMD_FIXED_INFO -> {
                    val info = PbProtocol.FixedInfo.parse(frame.data)
                    fixedInfo = info
                    if (info.cellSeries > 0) cellSeriesCount = info.cellSeries
                    listener.onFixed(info)
                }
                PbProtocol.CMD_DYNAMIC_INFO -> {
                    val info = PbProtocol.DynamicInfo.parse(frame.data)
                    dynamicInfo = info
                    listener.onDynamic(info)
                }
                PbProtocol.CMD_CELL_VOLTAGES -> {
                    val values = IntArray(frame.dataLen() / 2) { index ->
                        PbProtocol.u16(frame.data, index * 2)
                    }
                    cellsMv = values.toList()
                    listener.onCells(values)
                }
                PbProtocol.CMD_BATTERY_CODE -> {
                    if (frame.dataLen() > 0) {
                        val value = PbProtocol.decodeCodeText(frame.data, skipSeq = true)
                        if (value.isNotEmpty()) {
                            codeText = value
                            listener.onCode(frame.cmd, value)
                        } else {
                            listener.onRawFrame(frame)
                        }
                    } else {
                        listener.onRawFrame(frame)
                    }
                }
                PbProtocol.CMD_PRODUCTION_CODE -> {
                    if (frame.dataLen() > 0) {
                        val value = PbProtocol.decodeCodeText(frame.data, skipSeq = false)
                        if (value.isNotEmpty()) {
                            codeText = value
                            listener.onCode(frame.cmd, value)
                        } else {
                            rawHex = PbProtocol.hex(frame.data, 0, frame.data.size)
                            listener.onRawFrame(frame)
                        }
                    } else {
                        listener.onRawFrame(frame)
                    }
                }
                PbProtocol.CMD_DEVICE_TIMESTAMP,
                PbProtocol.CMD_PRODUCTION_TIME -> {
                    val seconds = if (frame.dataLen() >= 4) PbProtocol.u32(frame.data, 0) else 0L
                    val text = if (seconds > 0) PbProtocol.formatTime(seconds) else "设备未设置"
                    timestampText = text
                    listener.onTimestamp(frame.cmd, text)
                }
                else -> listener.onRawFrame(frame)
            }
        } finally {
            val waiter = pendingMutex.withLock {
                if (pendingCommand == frame.cmd) {
                    pendingCommand = -1
                    val deferred = pendingResponse
                    pendingResponse = null
                    deferred
                } else {
                    null
                }
            }
            waiter?.complete(
                DispatchedFrame(
                    frame = frame,
                    fixedInfo = fixedInfo,
                    dynamicInfo = dynamicInfo,
                    cellsMv = cellsMv,
                    codeText = codeText,
                    rawHex = rawHex,
                    timestampText = timestampText,
                ),
            )
        }
    }

    private fun emitDiagnostics() {
        listener.onDiagnostics(diagnostics())
    }

    private fun setState(state: State) {
        currentState = state
        listener.onState(state)
        emitDiagnostics()
    }

    private fun Int.toHex2(): String = (this and 0xFF).toString(16).uppercase().padStart(2, '0')

    private companion object {
        const val MAX_FAULT_RECORDS = 50
        val CRITICAL_CRC_COMMANDS = setOf(
            PbProtocol.CMD_HANDSHAKE,
            PbProtocol.CMD_AUTH,
            PbProtocol.CMD_SET_TIMESTAMP,
            PbProtocol.CMD_FAULT_RESET,
        )
    }
}

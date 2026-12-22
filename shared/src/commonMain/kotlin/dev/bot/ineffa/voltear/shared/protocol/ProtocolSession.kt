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

/** Shared protocol state machine. Platform code only supplies raw MIDI bytes. */
class ProtocolSession(
    private val transport: MidiTransport,
    private val listener: Listener,
    private val probeDelayMs: Long = 600L,
) {
    interface Listener {
        fun onState(state: State)
        fun onFixed(info: PbProtocol.FixedInfo) {}
        fun onDynamic(info: PbProtocol.DynamicInfo) {}
        fun onCells(valuesMv: IntArray) {}
        fun onQueryStarted() {}
        fun onQueryCompleted() {}
        fun onCode(command: Int, value: String) {}
        fun onTimestamp(command: Int, value: String) {}
        fun onFaultRecords(records: List<PbProtocol.FaultRecord>, status: FaultQueryStatus) {}
        fun onRawFrame(frame: PbProtocol.Frame) {}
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
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requestMutex = Mutex()
    private val closeMutex = Mutex()
    private val pendingMutex = Mutex()
    private val parser = PbProtocol.Parser()
    private val unwrapper = PbProtocol.VendorSysexUnwrapper()

    @Volatile private var pendingCommand = -1
    @Volatile private var pendingResponse: CompletableDeferred<DispatchedFrame?>? = null
    @Volatile private var activeRxChannel: Channel<ByteArray>? = null
    @Volatile private var rxJob: Job? = null
    @Volatile private var currentState = State.IDLE
    @Volatile private var sessionOpen = false
    @Volatile private var isDisposed = false
    @Volatile private var rxCallbacks = 0
    @Volatile private var rxBytes = 0L
    @Volatile private var cellSeriesCount = 0

    private var timeoutStreak = 0
    private var lastFaultCount = -1

    suspend fun connect(device: MidiDeviceDescriptor): Boolean {
        if (isDisposed) return false
        close()
        if (isDisposed) return false

        setState(State.CONNECTING)
        parser.reset()
        unwrapper.reset()
        rxCallbacks = 0
        rxBytes = 0L
        cellSeriesCount = 0
        lastFaultCount = -1
        pendingMutex.withLock {
            timeoutStreak = 0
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
            listener.onLog("MIDI 通道已建立")

            val ctrlPayload = PbProtocol.randomCtrlPayload(9)
            val ctrl = PbProtocol.buildVendorCtrl(0x55, ctrlPayload, 9)
            listener.onLog("初始化探针 · 发 0x55 控制帧 ${PbProtocol.hex(ctrl, 0, ctrl.size)}")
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
            listener.onLog("认证通过 · 开始查询设备信息")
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
        return try {
            val fixed = request(PbProtocol.CMD_FIXED_INFO, null)
            val dynamic = request(PbProtocol.CMD_DYNAMIC_INFO, null)
            val cells = request(PbProtocol.CMD_CELL_VOLTAGES, null)
            request(PbProtocol.CMD_PRODUCTION_CODE, null)
            val series = fixed?.fixedInfo?.cellSeries ?: cellSeriesCount
            queryBatteryCodes(series)
            writeDeviceTimestamp()
            request(PbProtocol.CMD_DEVICE_TIMESTAMP, null)
            request(PbProtocol.CMD_PRODUCTION_TIME, null)
            val dynamicInfo = dynamic?.dynamicInfo
            if (dynamicInfo != null && dynamicInfo.faultCount == 0) {
                lastFaultCount = 0
                listener.onFaultRecords(emptyList(), FaultQueryStatus.OK)
            } else {
                queryFaultRecords(dynamicInfo?.faultCount)
            }
            currentState == State.AUTHED && (fixed != null || dynamic != null || cells != null)
        } finally {
            listener.onQueryCompleted()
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

    suspend fun close(reason: String = "") = closeMutex.withLock {
        sessionOpen = false
        val pending = pendingMutex.withLock {
            val deferred = pendingResponse
            pendingResponse = null
            pendingCommand = -1
            timeoutStreak = 0
            deferred
        }
        pending?.complete(null)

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
        pending?.complete(null)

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

    private suspend fun request(
        command: Int,
        data: ByteArray?,
        timeoutMs: Long = 1200L,
    ): DispatchedFrame? = requestMutex.withLock {
        if (!sessionOpen || isDisposed) return@withLock null
        val frame = PbProtocol.buildFrame(command, data)
        val payload = PbProtocol.wrapVendorSysex(frame)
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
            transport.send(payload)
            val framePreview = PbProtocol.hex(frame, 0, minOf(frame.size, 20)) +
                if (frame.size > 20) " …(${frame.size}B)" else ""
            val sysexPreview = PbProtocol.hex(payload, 0, minOf(payload.size, 24)) +
                if (payload.size > 24) " …" else ""
            listener.onLog("TX $framePreview  → 封装 ${payload.size}B: $sysexPreview")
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

    private suspend fun queryBatteryCodes(series: Int) {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) return
        val count = if (series > 0) series else 4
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
        }
    }

    private suspend fun queryFaultRecords(deviceFaultCount: Int?) {
        if (currentState != State.AUTHED || !sessionOpen || isDisposed) return

        var resetSaidHasRecord: Boolean? = null
        val reset = request(PbProtocol.CMD_FAULT_RESET, null, timeoutMs = 2000L)?.frame
        if (!sessionOpen || isDisposed) return

        if (reset == null) {
            listener.onLog("异常记录 · 重置指针 0x57 无响应，仍继续尝试读取")
        } else if (reset.dataLen() >= 1 && (reset.data[0].toInt() and 0xFF) == 1) {
            listener.onLog("异常记录 · 0x57 返回「无记录」，设备侧没有存过异常")
            lastFaultCount = deviceFaultCount ?: 0
            listener.onFaultRecords(emptyList(), FaultQueryStatus.OK)
            return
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
        lastFaultCount = deviceFaultCount ?: if (records.isNotEmpty()) records.size else -1
        listener.onFaultRecords(records.sortedByDescending { it.timeSec }, status)
    }

    private suspend fun receive(bytes: ByteArray) {
        rxCallbacks++
        rxBytes += bytes.size
        if (bytes.isEmpty()) {
            listener.onLog("RX 心跳 · 第 $rxCallbacks 次回调 · 0B · 累计 ${rxBytes}B")
            return
        }
        listener.onLog(
            "RX 原始 · 第 $rxCallbacks 次回调 · ${bytes.size}B · 累计 ${rxBytes}B\n  " +
                PbProtocol.hex(bytes, 0, bytes.size),
        )

        val plain = ArrayList<ByteArray>()
        val ctrls = ArrayList<PbProtocol.VendorSysexUnwrapper.Ctrl>()
        unwrapper.feed(bytes, 0, bytes.size, plain, ctrls)
        unwrapper.drain(plain)
        for (ctrl in ctrls) {
            listener.onLog("RX 控制帧 · 类型 0x${ctrl.type.toHex2()} · ${ctrl.payload.size}B: ${ctrl.hex()}")
        }

        val frames = ArrayList<PbProtocol.Frame>()
        val crcFailsBefore = parser.crcFailCount
        for (chunk in plain) {
            parser.feed(chunk, 0, chunk.size, frames)
        }
        if (parser.crcFailCount > crcFailsBefore) {
            listener.onLog(
                "警告 · CRC 校验失败累计 ${parser.crcFailCount} 次" +
                    "（本次 +${parser.crcFailCount - crcFailsBefore}，最后命令 0x${parser.lastCrcFailCmd.toHex2()}）",
            )
        }
        if (plain.isNotEmpty()) {
            val previewLen = minOf(bytes.size, 24)
            val suffix = if (bytes.size > 24) " …(${bytes.size}B)" else ""
            listener.onLog("RX ${PbProtocol.hex(bytes, 0, previewLen)}$suffix  → 净载荷 ${plain.size} 段")
        }
        for (frame in frames) {
            dispatch(frame)
        }
    }

    private suspend fun dispatch(frame: PbProtocol.Frame) {
        var fixedInfo: PbProtocol.FixedInfo? = null
        var dynamicInfo: PbProtocol.DynamicInfo? = null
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
                    listener.onCells(values)
                }
                PbProtocol.CMD_BATTERY_CODE -> {
                    if (frame.dataLen() > 0) {
                        val value = PbProtocol.decodeCodeText(frame.data, skipSeq = true)
                        if (value.isNotEmpty()) listener.onCode(frame.cmd, value)
                        else listener.onRawFrame(frame)
                    } else {
                        listener.onRawFrame(frame)
                    }
                }
                PbProtocol.CMD_PRODUCTION_CODE -> {
                    if (frame.dataLen() > 0) {
                        val value = PbProtocol.decodeCodeText(frame.data, skipSeq = false)
                        if (value.isNotEmpty()) listener.onCode(frame.cmd, value)
                        else listener.onRawFrame(frame)
                    } else {
                        listener.onRawFrame(frame)
                    }
                }
                PbProtocol.CMD_DEVICE_TIMESTAMP,
                PbProtocol.CMD_PRODUCTION_TIME -> {
                    val seconds = if (frame.dataLen() >= 4) PbProtocol.u32(frame.data, 0) else 0L
                    listener.onTimestamp(frame.cmd, if (seconds > 0) PbProtocol.formatTime(seconds) else "设备未设置")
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
            waiter?.complete(DispatchedFrame(frame, fixedInfo, dynamicInfo))
        }
    }

    private fun setState(state: State) {
        currentState = state
        listener.onState(state)
    }

    private fun Int.toHex2(): String = (this and 0xFF).toString(16).uppercase().padStart(2, '0')

    private companion object {
        const val MAX_FAULT_RECORDS = 50
    }
}

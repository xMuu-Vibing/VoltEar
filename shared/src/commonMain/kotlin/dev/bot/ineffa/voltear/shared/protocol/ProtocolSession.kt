package dev.bot.ineffa.voltear.shared.protocol

import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import dev.bot.ineffa.voltear.shared.MidiMessageReceiver
import dev.bot.ineffa.voltear.shared.MidiTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Clock

/** Shared protocol state machine. Platform code only supplies raw MIDI bytes. */
class ProtocolSession(
    private val transport: MidiTransport,
    private val listener: Listener,
) {
    interface Listener {
        fun onState(state: State)
        fun onFixed(info: PbProtocol.FixedInfo) {}
        fun onDynamic(info: PbProtocol.DynamicInfo) {}
        fun onCells(valuesMv: IntArray) {}
        fun onQueryStarted() {}
        fun onCode(command: Int, value: String) {}
        fun onTimestamp(command: Int, value: String) {}
        fun onFaultRecords(records: List<PbProtocol.FaultRecord>) {}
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requestMutex = Mutex()
    private val parser = PbProtocol.Parser()
    private val unwrapper = PbProtocol.VendorSysexUnwrapper()

    private var pendingCommand = -1
    private var pendingResponse: CompletableDeferred<PbProtocol.Frame?>? = null
    private var receiveJob: Job? = null
    private var currentState = State.IDLE

    suspend fun connect(device: MidiDeviceDescriptor): Boolean {
        close()
        setState(State.CONNECTING)
        parser.reset()
        unwrapper.reset()

        return try {
            transport.open(device, MidiMessageReceiver { bytes ->
                receiveJob = scope.launch { receive(bytes) }
            })
            setState(State.CONNECTED)
            listener.onLog("MIDI 通道已建立")

            val nonce = PbProtocol.randomNonce()
            val handshake = request(PbProtocol.CMD_HANDSHAKE, nonce)
            if (handshake == null) {
                listener.onLog("握手无响应")
                return false
            }

            val responseRandom = when (handshake.dataLen()) {
                4 -> handshake.data
                6 -> handshake.data.copyOfRange(2, 6)
                else -> {
                    listener.onLog("握手响应长度异常: ${handshake.dataLen()}")
                    return false
                }
            }
            val algorithm = if (handshake.dataLen() >= 6) PbProtocol.u16(handshake.data, 0) else 0
            val auth = request(
                PbProtocol.CMD_AUTH,
                PbProtocol.computeAuth(algorithm, nonce, responseRandom),
            )
            if (auth == null || auth.dataLen() < 2) {
                listener.onLog("认证失败")
                return false
            }

            setState(State.AUTHED)
            true
        } catch (error: Throwable) {
            close("连接失败: ${error.message ?: error::class.simpleName}")
            false
        }
    }

    suspend fun queryBasic() {
        listener.onQueryStarted()
        val fixed = request(PbProtocol.CMD_FIXED_INFO, null)
        request(PbProtocol.CMD_DYNAMIC_INFO, null)
        request(PbProtocol.CMD_CELL_VOLTAGES, null)
        request(PbProtocol.CMD_PRODUCTION_CODE, null)
        writeDeviceTimestamp()
        request(PbProtocol.CMD_DEVICE_TIMESTAMP, null)
        request(PbProtocol.CMD_PRODUCTION_TIME, null)
        queryFaultRecords()
        val series = fixed?.let { PbProtocol.FixedInfo.parse(it.data).cellSeries } ?: 0
        queryBatteryCodes(series)
    }

    /** 设备支持页每秒刷新的实时部分。静态编码和故障记录只在全量查询时读取。 */
    suspend fun queryLive() {
        request(PbProtocol.CMD_DYNAMIC_INFO, null)
        request(PbProtocol.CMD_CELL_VOLTAGES, null)
    }

    fun state(): State = currentState

    suspend fun close(reason: String = "") {
        pendingResponse?.cancel()
        pendingResponse = null
        pendingCommand = -1
        transport.close()
        receiveJob?.cancel()
        receiveJob = null
        if (currentState != State.IDLE) {
            setState(State.IDLE)
            if (reason.isNotEmpty()) listener.onClosed(reason)
        }
    }

    fun dispose() {
        scope.cancel()
    }

    private suspend fun request(command: Int, data: ByteArray?): PbProtocol.Frame? =
        requestMutex.withLock {
            val response = CompletableDeferred<PbProtocol.Frame?>()
            pendingCommand = command
            pendingResponse = response
            try {
                transport.send(PbProtocol.wrapVendorSysex(PbProtocol.buildFrame(command, data)))
                withTimeoutOrNull(1200) { response.await() }
            } finally {
                pendingCommand = -1
                pendingResponse = null
            }
        }

    private suspend fun writeDeviceTimestamp() {
        val now = Clock.System.now().epochSeconds
        request(
            PbProtocol.CMD_SET_TIMESTAMP,
            byteArrayOf(
                (now and 0xFF).toByte(),
                ((now shr 8) and 0xFF).toByte(),
                ((now shr 16) and 0xFF).toByte(),
                ((now shr 24) and 0xFF).toByte(),
            ),
        )
    }

    private suspend fun queryBatteryCodes(series: Int) {
        val count = if (series > 0) series else 4
        for (index in 0 until count) {
            val frame = request(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(index.toByte())) ?: break
            if (frame.dataLen() == 0) break
        }
    }

    private suspend fun queryFaultRecords() {
        val reset = request(PbProtocol.CMD_FAULT_RESET, null)
        if (reset != null && reset.dataLen() >= 1 && (reset.data[0].toInt() and 0xFF) == 1) {
            listener.onFaultRecords(emptyList())
            return
        }

        val records = ArrayList<PbProtocol.FaultRecord>()
        while (records.size < 50) {
            val frame = request(PbProtocol.CMD_FAULT_RECORD, null) ?: break
            if (frame.dataLen() == 0) break
            val record = PbProtocol.FaultRecord.tryParse(frame.data) ?: break
            records.add(record)
        }
        listener.onFaultRecords(records)
    }

    private suspend fun receive(bytes: ByteArray) {
        val plain = ArrayList<ByteArray>()
        unwrapper.feed(bytes, 0, bytes.size, plain)
        unwrapper.drain(plain)

        val frames = ArrayList<PbProtocol.Frame>()
        plain.forEach { chunk -> parser.feed(chunk, 0, chunk.size, frames) }
        frames.forEach(::dispatch)
    }

    private fun dispatch(frame: PbProtocol.Frame) {
        if (frame.cmd == pendingCommand) {
            pendingResponse?.complete(frame)
        }
        when (frame.cmd) {
            PbProtocol.CMD_FIXED_INFO -> listener.onFixed(PbProtocol.FixedInfo.parse(frame.data))
            PbProtocol.CMD_DYNAMIC_INFO -> listener.onDynamic(PbProtocol.DynamicInfo.parse(frame.data))
            PbProtocol.CMD_CELL_VOLTAGES -> {
                val values = IntArray(frame.dataLen() / 2) { index ->
                    PbProtocol.u16(frame.data, index * 2)
                }
                listener.onCells(values)
            }
            PbProtocol.CMD_BATTERY_CODE -> {
                val value = PbProtocol.decodeCodeText(frame.data, skipSeq = true)
                if (value.isNotEmpty()) listener.onCode(frame.cmd, value)
            }
            PbProtocol.CMD_PRODUCTION_CODE -> {
                val value = PbProtocol.decodeCodeText(frame.data, skipSeq = false)
                if (value.isNotEmpty()) listener.onCode(frame.cmd, value)
            }
            PbProtocol.CMD_DEVICE_TIMESTAMP,
            PbProtocol.CMD_PRODUCTION_TIME -> {
                val seconds = if (frame.dataLen() >= 4) PbProtocol.u32(frame.data, 0) else 0L
                listener.onTimestamp(frame.cmd, if (seconds > 0) PbProtocol.formatTime(seconds) else "设备未设置")
            }
            else -> listener.onRawFrame(frame)
        }
    }

    private fun setState(state: State) {
        currentState = state
        listener.onState(state)
    }
}

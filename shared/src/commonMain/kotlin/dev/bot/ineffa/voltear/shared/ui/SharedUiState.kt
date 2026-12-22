package dev.bot.ineffa.voltear.shared.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import dev.bot.ineffa.voltear.shared.MidiTransport
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import dev.bot.ineffa.voltear.shared.protocol.ProtocolSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class RootPage { DEVICE, HISTORY, DEBUG, ABOUT }
enum class DetailPage { LOGS, LICENSES, SUPPORTED_DEVICES }

data class SnapshotSummary(
    val id: Long,
    val title: String,
    val model: String,
    val voltage: String,
    val soc: Int,
)

class SharedUiState(
    private val transport: MidiTransport,
    val appVersion: String = "未知",
) {
    var rootPage by mutableStateOf(RootPage.DEVICE)
    var detailPage by mutableStateOf<DetailPage?>(null)
    var status by mutableStateOf("未连接")
    var devices by mutableStateOf(emptyList<MidiDeviceDescriptor>())
    var fixed by mutableStateOf<PbProtocol.FixedInfo?>(null)
    var dynamic by mutableStateOf<PbProtocol.DynamicInfo?>(null)
    var cells by mutableStateOf<IntArray?>(null)
    var batteryCodes by mutableStateOf(emptyList<String>())
    var productionCode by mutableStateOf("")
    var deviceTime by mutableStateOf("")
    var productionTime by mutableStateOf("")
    var faultRecords by mutableStateOf(emptyList<PbProtocol.FaultRecord>())
    var faultRecordsQueried by mutableStateOf(false)
    private var activeDevice: MidiDeviceDescriptor? = null
    private val stateScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var liveRefreshJob: Job? = null
    val logs = mutableStateListOf<String>()
    val snapshots = mutableStateListOf<SnapshotSummary>()

    val session = ProtocolSession(transport, object : ProtocolSession.Listener {
        override fun onState(state: ProtocolSession.State) {
            status = when (state) {
                ProtocolSession.State.IDLE -> "未连接"
                ProtocolSession.State.CONNECTING -> "连接中"
                ProtocolSession.State.CONNECTED -> "已连接，未认证"
                ProtocolSession.State.AUTHED -> "已认证"
            }
        }

        override fun onFixed(info: PbProtocol.FixedInfo) {
            fixed = info
            addLog("固定信息已更新")
        }

        override fun onDynamic(info: PbProtocol.DynamicInfo) {
            dynamic = info
            addLog("动态信息已更新")
        }

        override fun onCells(valuesMv: IntArray) {
            cells = valuesMv
            addLog("收到 ${valuesMv.size} 节电芯电压")
        }

        override fun onQueryStarted() {
            batteryCodes = emptyList()
            productionCode = ""
            deviceTime = ""
            productionTime = ""
            faultRecords = emptyList()
            faultRecordsQueried = false
        }

        override fun onCode(command: Int, value: String) {
            if (command == PbProtocol.CMD_BATTERY_CODE) {
                batteryCodes = batteryCodes + value
            } else if (command == PbProtocol.CMD_PRODUCTION_CODE) {
                productionCode = value
            }
        }

        override fun onTimestamp(command: Int, value: String) {
            if (command == PbProtocol.CMD_DEVICE_TIMESTAMP) deviceTime = value
            if (command == PbProtocol.CMD_PRODUCTION_TIME) productionTime = value
        }

        override fun onFaultRecords(records: List<PbProtocol.FaultRecord>) {
            faultRecords = records
            faultRecordsQueried = true
        }

        override fun onRawFrame(frame: PbProtocol.Frame) {
            addLog("收到命令 0x${frame.cmd.toString(16).uppercase()}")
        }

        override fun onLog(line: String) = addLog(line)
        override fun onClosed(reason: String) = addLog(reason)
    })

    suspend fun scanDevices() {
        devices = transport.listDevices()
        addLog("扫描到 ${devices.size} 个 MIDI 设备")
    }

    suspend fun refresh() {
        scanDevices()
        if (activeDevice != null) session.queryBasic()
    }

    suspend fun connectAndQuery(device: MidiDeviceDescriptor) {
        if (!session.connect(device)) return
        activeDevice = device
        session.queryBasic()
        liveRefreshJob?.cancel()
        liveRefreshJob = stateScope.launch {
            while (isActive && session.state() == ProtocolSession.State.AUTHED) {
                delay(1000)
                session.queryLive()
            }
        }
        val info = fixed
        val dynamicInfo = dynamic
        if (info != null && dynamicInfo != null) {
            snapshots.add(
                0,
                SnapshotSummary(
                    id = currentTimeMillis(),
                    title = device.name.ifEmpty { "USB-MIDI 设备" },
                    model = PbProtocol.modelLabel(info.productId),
                    voltage = dynamicInfo.voltageText(),
                    soc = dynamicInfo.soc,
                ),
            )
        }
    }

    fun addLog(line: String) {
        logs.add(line)
        if (logs.size > 400) logs.removeAt(0)
    }

    fun dispose() {
        liveRefreshJob?.cancel()
        stateScope.cancel()
        session.dispose()
    }

}

private fun currentTimeMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

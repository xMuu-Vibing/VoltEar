package dev.bot.ineffa.voltear

import android.content.Context
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * 设备页的连接状态与收发编排。
 *
 * 为什么要单独拎出来（v3.34.25 的真机修复）：
 * 这些状态原先声明在 VoltEarScreen 内部，而 VoltEarScreen 被 AnimatedContent 包着。
 * 切页时旧页离场，页面内的 remember 状态整体销毁，但底层 MIDI 端口没人 close() 释放。
 * 切回设备页状态重建、再开一次会话就抢不到端口，日志表现是反复
 * 「openInputPort 返回空，无法发送」，界面永远停在「正在连接」。
 *
 * 现在由 MainActivity 在 AnimatedContent 之外 remember 一份：
 * 页面只读渲染，切页不销毁连接；扫描与轮询也由外层 LaunchedEffect 驱动，不随页面重建。
 */
class DeviceController(private val ctx: Context) {

    var status by mutableStateOf("未发现设备")
    var fixed by mutableStateOf<PbProtocol.FixedInfo?>(null)
    var dynamic by mutableStateOf<PbProtocol.DynamicInfo?>(null)
    var cells by mutableStateOf(IntArray(0))
    var raws by mutableStateOf<Map<Int, String>>(emptyMap())
    var seqCounts by mutableStateOf<Map<Int, Int>>(emptyMap())
    // 编码类命令解码后的可读文本（0x53 去掉首字节序号，0x54 整段都是文本）
    var decoded by mutableStateOf<Map<Int, String>>(emptyMap())
    var faultRecords by mutableStateOf<List<PbProtocol.FaultRecord>>(emptyList())
    var session by mutableStateOf<PbSession?>(null)
    var authed by mutableStateOf(false)
    var refreshing by mutableStateOf(false)
    var blockedUntil by mutableStateOf(0L)
    var pollPausedUntil by mutableStateOf(0L)
    var failCount by mutableStateOf(0)

    // ── 历史快照：同一次连接内下拉刷新只更新当前条，不新增 ──
    // connId 在会话建立时打一次，整个连接生命周期内不变，
    // 这样 SnapshotStore.save 能按 connectionId 做原地替换。
    var connId by mutableStateOf(0L)
    var connStart by mutableStateOf(0L)
    var snapshots by mutableStateOf<List<ConnectionSnapshot>>(emptyList())
    // 落盘时机：每轮全量查询跑完都落一次。save() 按 connectionId 原地替换，
    // 所以同一次连接内反复刷新只会更新当前这条，不会新增历史条目；
    // 第一轮没读全的字段（例如 0x53 只读到 1 条电池编码），后续刷新读全了就覆盖补上。

    /**
     * 清空所有与「当前这台设备」绑定的数据。
     * 换设备 / 重连 / 下拉刷新时都必须调用，否则旧设备的编码会一条条往上堆。
     * —— v3.26 之前的实际故障：clearData 写了却从没被调用，且漏了 decoded，
     * 于是切到另一台设备后电池编码显示成好几台设备的叠加。
     */
    fun clearData() {
        fixed = null
        dynamic = null
        cells = IntArray(0)
        raws = emptyMap()
        seqCounts = emptyMap()
        decoded = emptyMap()
        faultRecords = emptyList()
    }

    /** 启动时把磁盘上的历史快照读回内存（只读，不触发任何协议动作）。 */
    fun loadSnapshots() {
        SnapshotStore.load(ctx)
        snapshots = SnapshotStore.all()
    }

    /** 建立一次新会话。换设备、拔插重连、失败重试都走这里。 */
    fun connect(info: MidiDeviceInfo) {
        // 每次新建会话都先清空：换设备、拔插重连都会走到这里，
        // 不清就会把上一台设备读到的编码继续往后堆。
        clearData()
        // 新会话 = 新的一次连接；connId 用作快照去重键
        connId = System.currentTimeMillis()
        connStart = connId
        val mm = ctx.getSystemService(Context.MIDI_SERVICE) as MidiManager
        val s = PbSession(mm, info, object : PbSession.Listener {
            override fun onLog(line: String) { LogStore.add(line) }
            override fun onState(st: Int, text: String) {
                status = text
                if (st == PbSession.ST_AUTHED) {
                    authed = true
                    failCount = 0
                }
            }
            override fun onFixed(f: PbProtocol.FixedInfo) { fixed = f }
            override fun onDynamic(d: PbProtocol.DynamicInfo) {
                dynamic = d
                if (refreshing) refreshing = false
            }
            override fun onCells(mv: IntArray) { cells = mv }
            override fun onRawFrame(cmd: Int, data: ByteArray) {
                val hex = bytesToHex(data)
                val prev = raws[cmd]
                raws = raws + (cmd to if (prev.isNullOrEmpty()) hex else prev + "\n" + hex)
                if (cmd == PbProtocol.CMD_BATTERY_CODE || cmd == PbProtocol.CMD_PRODUCTION_CODE) {
                    val txt = PbProtocol.decodeCodeText(data, cmd == PbProtocol.CMD_BATTERY_CODE)
                    if (txt.isNotEmpty()) {
                        val pd = decoded[cmd]
                        decoded = decoded + (cmd to if (pd.isNullOrEmpty()) txt else pd + "\n" + txt)
                    }
                }
                // 0x55 设备时间 / 0x59 生产时间：载荷就是 u32 小端秒，直接解成可读时间
                if (cmd == PbProtocol.CMD_DEVICE_TIMESTAMP || cmd == PbProtocol.CMD_PRODUCTION_TIME) {
                    if (data.size >= 4) {
                        val sec = PbProtocol.u32(data, 0)
                        val txt = if (sec > 0) PbProtocol.formatTime(sec) else "设备未设置（0）"
                        decoded = decoded + (cmd to txt)
                    } else {
                        decoded = decoded + (cmd to ("数据不足 4 字节（" + data.size + "）"))
                    }
                }
            }
            override fun onSeqDone(cmd: Int, count: Int) {
                seqCounts = seqCounts + (cmd to count)
            }
            override fun onFaultRecords(records: List<PbProtocol.FaultRecord>) {
                faultRecords = records
            }
            override fun onCodesReset() {
                // 新一轮查询开始，清掉上一轮：换设备时不清就会把两台设备的编码堆在一起
                raws = emptyMap()
                decoded = emptyMap()
                seqCounts = emptyMap()
            }
            override fun onQueryAllDone() {
                // 每轮全量查询跑完都落一次快照。save() 按 connectionId 原地替换，
                // 同一次连接内只更新这一条，不新增历史条目；第一轮没读全的
                // 字段（如 0x53 只读到 1 条电池编码），后续刷新读全后覆盖补上。
                // 旁路消费者：只读界面上已有的状态，不碰任何协议收发。
                val f = fixed
                val d = dynamic
                val codeLines = decoded[PbProtocol.CMD_BATTERY_CODE]
                    ?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()
                val snap = ConnectionSnapshot(
                    connectionId = connId,
                    connectedAt = connStart,
                    updatedAt = System.currentTimeMillis(),
                    modelLabel = if (f != null) PbProtocol.modelLabel(f.productId) else "",
                    productId = f?.productId ?: 0,
                    appVersion = f?.appText() ?: "",
                    hwVersion = f?.hwText() ?: "",
                    bootVersion = f?.bootText() ?: "",
                    // 这三项主界面走的是 decoded 映射；快照此前完全没收，故补录。
                    // 没查到时写空串，渲染层据空判「未查询」，不写「--」冒充已读。
                    productionCode = decoded[PbProtocol.CMD_PRODUCTION_CODE] ?: "",
                    deviceTime = decoded[PbProtocol.CMD_DEVICE_TIMESTAMP] ?: "",
                    productionTime = decoded[PbProtocol.CMD_PRODUCTION_TIME] ?: "",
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
                    cellsMv = cells.toList(),
                    batteryCodes = codeLines,
                    batteryParsed = codeLines.map {
                        val i = PbProtocol.parseBatteryCode(it)
                        i.manufacturer + " / " + i.model + " / " + i.productionDate
                    },
                    faultLines = faultRecords.map { it.timeText + " " + it.name + " " + it.detail },
                )
                SnapshotStore.save(ctx, snap)
                snapshots = SnapshotStore.all()
            }
            override fun onClosed(reason: String) {
                status = reason
                session = null
                authed = false
                // 断线时刷新态必须归零。
                // 原来只靠 MainActivity 那个 6 秒兜底收转圈——这 6 秒里界面会同时显示
                // 「待机／未连接」和「Refreshing...」，两句话互相矛盾；
                // 且切页会让那个 LaunchedEffect 随组合销毁，兜底直接失效、一直转下去。
                refreshing = false
                failCount = failCount + 1
                val wait = (5000L * failCount).coerceAtMost(30000L)
                blockedUntil = System.currentTimeMillis() + wait
            }
        })
        session = s
        s.start()
    }

    fun doPullRefresh() {
        blockedUntil = 0L
        failCount = 0
        val s = session
        if (s != null && s.state() == PbSession.ST_AUTHED) {
            refreshing = true
            pollPausedUntil = System.currentTimeMillis() + 8000L
            // 这里刻意不调 clearData()。
            // 原来「先清空再查询」，设备如果在查询途中掉线（EPIPE），
            // 清掉的数据再也补不回来，界面就永久变成满屏「--」——真机日志里发生的就是这件事。
            // 编码类字段的重复累积由 onCodesReset（queryAll 开头触发）单独负责，
            // fixed / dynamic / cells 都是直接赋值覆盖，本来就不会叠。
            authed = true
            s.queryAll()
        } else {
            refreshing = false
        }
    }

    /** 自动连接：前台每 1.5 秒扫一次，空闲且不在节流期就发起。由外层 LaunchedEffect 驱动。 */
    suspend fun scanLoop(isActive: () -> Boolean) {
        val mm = ctx.getSystemService(Context.MIDI_SERVICE) as? MidiManager
        while (isActive()) {
            if (session == null && System.currentTimeMillis() > blockedUntil) {
                if (mm == null) {
                    status = "本机无 MIDI 服务"
                } else {
                    val found = PbSession.findPbDevice(mm)
                    if (found == null) {
                        status = "未发现设备"
                        failCount = 0
                    } else {
                        status = "正在连接 " + PbSession.describe(found)
                        connect(found)
                    }
                }
            }
            delay(1500)
        }
    }

    /**
     * 实时刷新：每 2 秒拉一次动态信息。
     * 不依赖 authed 重启——本循环常驻，内部按当前会话状态决定发不发，
     * 这样认证完成的那一刻不会被 LaunchedEffect 的重启时序漏掉。
     */
    suspend fun pollLoop(isActive: () -> Boolean) {
        while (isActive()) {
            val s = session
            if (s != null && s.state() == PbSession.ST_AUTHED) {
                if (System.currentTimeMillis() >= pollPausedUntil) {
                    s.queryDynamic()
                }
            }
            delay(2000)
        }
    }

    /** 退出时释放端口，避免下次冷启动抢不到。 */
    fun release() {
        session?.stop()
        session = null
        refreshing = false
    }
}
/**
 * 与 MainActivity.kt 里那份逐字节一致（大写、空格分隔）。
 * 那份是文件级 private，跨文件调不到，所以这里必须自带一份；
 * 格式要保持一致，否则日志里同一类帧会出现两种写法。
 */
private fun bytesToHex(d: ByteArray): String {
    val sb = StringBuilder()
    for (b in d) {
        sb.append(String.format(java.util.Locale.US, "%02X", b.toInt() and 0xFF))
        sb.append(' ')
    }
    return sb.toString().trim()
}
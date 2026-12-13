package dev.bot.ineffa.voltear

import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.Condition
import java.util.concurrent.locks.ReentrantLock

/**
 * 与酷态科移动电源的协议会话。
 *
 * 设备挂在 MIDIStreaming 接口上，端点只吃符合规范的 SysEx，
 * 所以走 Android MIDI API：openInputPort 负责发，openOutputPort 负责收，
 * 系统 MIDI 服务自动把字节流封成事件包，App 侧只管拼 F0 ... F7。
 */
class PbSession(
    private val midiManager: MidiManager,
    private val info: MidiDeviceInfo,
    private val listener: Listener
) {

    interface Listener {
        fun onLog(line: String)
        fun onState(state: Int, text: String)
        fun onFixed(f: PbProtocol.FixedInfo)
        fun onDynamic(d: PbProtocol.DynamicInfo)
        fun onCells(mv: IntArray)
        fun onRawFrame(cmd: Int, data: ByteArray)
        fun onSeqDone(cmd: Int, count: Int)

        /** 异常记录逐条解析结果。一次查询结束时整体回调一次，空列表表示确实没有记录。 */
        fun onFaultRecords(records: List<PbProtocol.FaultRecord>)
        /** 新一轮全量查询开始：界面应清掉上一轮残留的编码/原始帧，否则会一条条堆起来。 */
        fun onCodesReset() {}
        /**
         * 一轮全量查询跑完了（成功或部分失败都会调一次）。
         * 只做通知，不参与任何收发/解析 —— 快照层是旁路消费者。
         */
        fun onQueryAllDone() {}
        fun onClosed(reason: String)
    }

    companion object {
        const val ST_IDLE = 0
        const val ST_CONNECTING = 1
        const val ST_CONNECTED = 2
        const val ST_AUTHED = 3

        private const val TIMEOUT_MS = 1200
        private const val SEND_FAIL_LIMIT = 3
        private const val HEARTBEAT_MS = 3000

        /** 在系统 MIDI 设备里找出酷态科那颗，匹配不到就退回第一个带双向端口的非虚拟设备。 */
        fun findPbDevice(mm: MidiManager?): MidiDeviceInfo? {
            if (mm == null) return null
            val all: Array<MidiDeviceInfo> = try {
                mm.devices
            } catch (e: Exception) {
                return null
            }
            var fallback: MidiDeviceInfo? = null
            for (d in all) {
                val hay = (prop(d, MidiDeviceInfo.PROPERTY_NAME) + " "
                        + prop(d, MidiDeviceInfo.PROPERTY_MANUFACTURER) + " "
                        + prop(d, MidiDeviceInfo.PROPERTY_PRODUCT)).lowercase(Locale.US)
                if (hay.contains("midimanager")) continue
                if (hay.contains("ch9347")) return d
                if (fallback == null && d.inputPortCount > 0 && d.outputPortCount > 0) {
                    fallback = d
                }
            }
            return fallback
        }

        private fun prop(d: MidiDeviceInfo, key: String): String {
            return try {
                val b: Bundle? = d.properties
                b?.getString(key) ?: ""
            } catch (e: Exception) {
                ""
            }
        }

        fun describe(d: MidiDeviceInfo?): String {
            if (d == null) return "(无)"
            return prop(d, MidiDeviceInfo.PROPERTY_NAME) +
                    " 输入端口 " + d.inputPortCount +
                    " / 输出端口 " + d.outputPortCount
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    /** 接收与握手专用线程：主线程一旦阻塞，MIDI 接收回调就永远轮不到。 */
    private var rxLooperThread: HandlerThread? = null
    private var rxHandler: Handler? = null

    @Volatile private var rxCallbacks = 0
    @Volatile private var rxBytes = 0L

    @Volatile private var midiDevice: MidiDevice? = null
    private var txPort: MidiInputPort? = null
    private var rxPort: MidiOutputPort? = null

    @Volatile private var running = false
    @Volatile private var state = ST_IDLE
    private var heartbeatThread: Thread? = null

    private val parser = PbProtocol.Parser()
    private val unwrapper = PbProtocol.VendorSysexUnwrapper()
    private val lock = ReentrantLock()
    /** 请求串行锁：同一时刻只允许一个命令在等应答。 */
    private val requestLock = Any()
    private val lockCond: Condition = lock.newCondition()
    private var pendingCmd = -1
    private var pendingFrame: PbProtocol.Frame? = null
    private var pendingDone = false
    private var timeoutStreak = 0
    /** 电芯串数，来自 0x50 固定信息的 cellSeries；0 表示还没读到。 */
    @Volatile private var cellSeriesCount = 0
    @Volatile private var sendFailStreak = 0

    fun state(): Int = state

    private fun setState(st: Int, text: String) {
        state = st
        listener.onState(st, text)
    }

    // ===================== 连接 =====================

    fun start() {
        if (running) return
        setState(ST_CONNECTING, "连接中…")
        listener.onLog("协议通道 · 走 Android MIDI API（SysEx 封装）")
        try {
            if (rxHandler == null) {
                val t = HandlerThread("pb-rx")
                t.start()
                rxLooperThread = t
                rxHandler = Handler(t.looper)
            }
            midiManager.openDevice(info, { dev ->
                if (dev == null) {
                    fail("打开 MIDI 设备失败，可能被其他应用占用")
                } else {
                    onDeviceOpened(dev)
                }
            }, rxHandler)
        } catch (e: Exception) {
            fail("打开 MIDI 设备异常: " + e.javaClass.simpleName)
        }
    }

    private fun onDeviceOpened(dev: MidiDevice) {
        try {
            if (dev.info.inputPortCount <= 0 || dev.info.outputPortCount <= 0) {
                closeQuietly(dev)
                fail("该 MIDI 设备端口不全，需要一收一发")
                return
            }
            midiDevice = dev
            val tx = dev.openInputPort(0)
            if (tx == null) {
                fail("openInputPort 返回空，无法发送")
                return
            }
            txPort = tx
            val rx = dev.openOutputPort(0)
            if (rx == null) {
                fail("openOutputPort 返回空，无法接收")
                return
            }
            rxPort = rx

            running = true
            parser.reset()
            unwrapper.reset()
            timeoutStreak = 0
            rxCallbacks = 0
            rxBytes = 0

            rx.connect(object : MidiReceiver() {
                override fun onSend(msg: ByteArray, offset: Int, count: Int, ts: Long) {
                    rxCallbacks++
                    rxBytes += count
                    if (!running) return
                    if (count <= 0) {
                        listener.onLog("RX 心跳 · 第 " + rxCallbacks + " 次回调 · 0B · 累计 " + rxBytes + "B")
                        return
                    }
                    // 观测优先：收到什么先原样打出来，不管能不能解开。
                    listener.onLog("RX 原始 · 第 " + rxCallbacks + " 次回调 · " + count + "B · 累计 " + rxBytes + "B\n  "
                            + PbProtocol.hex(msg, offset, count))

                    // 设备回来的可能是厂商 SysEx（F0 00 22 21 …），也可能直接是裸 A5 帧。
                    val plain = ArrayList<ByteArray>()
                    val ctrls = ArrayList<PbProtocol.VendorSysexUnwrapper.Ctrl>()
                    unwrapper.feed(msg, offset, count, plain, ctrls)
                    unwrapper.drain(plain)
                    for (c in ctrls) {
                        listener.onLog("RX 控制帧 · 类型 0x" + String.format(Locale.US, "%02X", c.type)
                                + " · " + c.payload.size + "B: " + c.hex())
                    }
                    val frames = ArrayList<PbProtocol.Frame>()
                    for (chunk in plain) {
                        parser.feed(chunk, 0, chunk.size, frames)
                    }
                    if (plain.isNotEmpty()) {
                        listener.onLog("RX " + PbProtocol.hex(msg, offset, Math.min(count, 24))
                                + (if (count > 24) " …(" + count + "B)" else "")
                                + "  → 净载荷 " + plain.size + " 段")
                    }
                    for (f in frames) dispatch(f)
                }
            })

            setState(ST_CONNECTED, "已连接（未认证）")
            listener.onLog("MIDI 通道已建立 · 发送端口 0 / 接收端口 0")
            listener.onLog("接收侧已就绪 · 监听输出端口 0 · 回调线程 pb-rx · 等待设备回帧")
            // 握手必须离开接收线程：request() 会阻塞到超时，若与接收回调同一条 Looper，
            // 等待期间回调永远排不上队，等于自己把自己锁死。
            Thread({ doHandshake() }, "pb-handshake").start()
        } catch (e: Exception) {
            fail("建立 MIDI 通道异常: " + e.javaClass.simpleName)
        }
    }

    // ===================== 握手认证 =====================

    private fun doHandshake() {
        // 探针：官方库 CH9347OpenDevice 内部会先发一条 0x55 控制帧再等回应。
        // 补发一条并观察是否有任何回帧。
        try {
            val ctrlPayload = PbProtocol.randomCtrlPayload(9)
            val ctrl = PbProtocol.buildVendorCtrl(0x55, ctrlPayload, 9)
            listener.onLog("初始化探针 · 发 0x55 控制帧 " + PbProtocol.hex(ctrl, 0, ctrl.size))
            txPort?.send(ctrl, 0, ctrl.size, -1)
            Thread.sleep(600)
            listener.onLog("初始化探针 · 已等待 600ms · 期间接收回调 " + rxCallbacks + " 次 / 共 " + rxBytes + "B")
        } catch (ie: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        } catch (e: Exception) {
            listener.onLog("初始化探针 · 异常 " + e.javaClass.simpleName)
        }

        val nonce = PbProtocol.randomNonce()
        listener.onLog("握手 · 发 0x60 random=" + PbProtocol.hex(nonce, 0, 4))
        val resp = request(PbProtocol.CMD_HANDSHAKE, nonce)
        if (resp == null) {
            listener.onLog("握手无响应。若设备确实已进数据模式，则可能是 SysEx 载荷格式还需微调")
            setState(ST_CONNECTED, "已连接，握手失败")
            return
        }

        val algoId: Int
        val respRandom: ByteArray
        if (resp.dataLen() >= 6) {
            algoId = PbProtocol.u16(resp.data, 0)
            respRandom = ByteArray(4)
            System.arraycopy(resp.data, 2, respRandom, 0, 4)
        } else if (resp.dataLen() == 4) {
            algoId = 0
            respRandom = resp.data
        } else {
            listener.onLog("握手响应长度异常: " + resp.dataLen() + " 字节")
            setState(ST_CONNECTED, "已连接，握手响应异常")
            return
        }
        listener.onLog("握手 ← 算法ID=0x" + String.format(Locale.US, "%02X", algoId)
                + " respRandom=" + PbProtocol.hex(respRandom, 0, 4))

        val check = PbProtocol.computeAuth(algoId, nonce, respRandom)
        listener.onLog("认证 · 发 0x61 check=" + PbProtocol.hex(check, 0, 2))
        val auth = request(PbProtocol.CMD_AUTH, check)
        if (auth == null) {
            listener.onLog("认证无响应")
            setState(ST_CONNECTED, "已连接，认证失败")
            return
        }
        if (auth.dataLen() < 2) {
            listener.onLog("认证响应长度不足: " + auth.dataLen())
            setState(ST_CONNECTED, "已连接，认证响应异常")
            return
        }
        listener.onLog("认证通过 · 开始查询设备信息")
        setState(ST_AUTHED, "已认证")
        timeoutStreak = 0
        startHeartbeat()
        queryAll()
    }

    // ===================== 发送与等待 =====================

    private fun request(cmd: Int, data: ByteArray?): PbProtocol.Frame? =
        request(cmd, data, TIMEOUT_MS)

    /**
     * 串行保护 · 对齐官方 sendProtoFrame 的「同一时刻只允许一个待响应」。
     *
     * 没有这把锁时，queryAll 线程、界面轮询、心跳三处能同时进入 request：
     * A 设 pendingCmd=0x51 开始等，B 立刻覆盖成 0x52，A 永远等不到自己的帧，
     * 1201ms 后判超时 —— 这就是 v3.24 日志里「帧收到了、净载荷也解出来了、却判超时」的成因。
     * 官方用全局 protoWaitResolve 做同样的事，这里用独立对象锁。
     */
    private fun request(cmd: Int, data: ByteArray?, timeoutMs: Int): PbProtocol.Frame? =
        synchronized(requestLock) { requestLocked(cmd, data, timeoutMs) }

    private fun requestLocked(cmd: Int, data: ByteArray?, timeoutMs: Int): PbProtocol.Frame? {
        if (!running) return null
        val frame = PbProtocol.buildFrame(cmd, data)

        lock.lock()
        try {
            pendingCmd = cmd
            pendingFrame = null
            pendingDone = false
        } finally {
            lock.unlock()
        }

        if (!sendFrame(frame)) {
            lock.lock()
            try {
                pendingCmd = -1
                pendingDone = false
            } finally {
                lock.unlock()
            }
            return null
        }

        lock.lock()
        try {
            val started = System.currentTimeMillis()
            val deadline = started + timeoutMs
            while (!pendingDone) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                try {
                    lockCond.await(left, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
            val got = if (pendingDone) pendingFrame else null
            pendingCmd = -1
            pendingDone = false
            if (got == null) {
                timeoutStreak++
                listener.onLog("超时判定 · 命令 0x" + String.format(Locale.US, "%02X", cmd)
                        + " · 实际等待 " + (System.currentTimeMillis() - started) + "ms"
                        + " · 期间接收回调 " + rxCallbacks + " 次 / 共 " + rxBytes + "B")
                if (timeoutStreak >= 3) {
                    listener.onLog("连续 " + timeoutStreak + " 次无响应，判定设备已退出数据模式")
                    close("连续无响应，已断开")
                }
            } else {
                timeoutStreak = 0
            }
            return got
        } finally {
            lock.unlock()
        }
    }

    /** 把完整帧当 SysEx 载荷发出：F0 + 帧 + F7。系统 MIDI 服务负责封成事件包。 */
    private fun sendFrame(frame: ByteArray): Boolean {
        val tx = txPort
        if (tx == null) {
            listener.onLog("发送失败 · 发送端口已关闭")
            return false
        }
        val payload = PbProtocol.wrapVendorSysex(frame)
        return try {
            tx.send(payload, 0, payload.size, -1)
            sendFailStreak = 0
            listener.onLog("TX " + PbProtocol.hex(frame, 0, Math.min(frame.size, 20))
                    + (if (frame.size > 20) " …(" + frame.size + "B)" else "")
                    + "  → 封装 " + payload.size + "B: "
                    + PbProtocol.hex(payload, 0, Math.min(payload.size, 24))
                    + (if (payload.size > 24) " …" else ""))
            true
        } catch (e: Exception) {
            val n = ++sendFailStreak
            listener.onLog("发送失败 · " + e.javaClass.simpleName
                    + (e.message?.let { " " + it } ?: "")
                    + " · 连续 " + n + " 次")
            // 端口已断（EPIPE 等）时不再空转：连续失败达阈值直接关连接，
            // 由界面层的退避逻辑重新发起连接。
            if (n >= SEND_FAIL_LIMIT) {
                listener.onLog("连续 " + n + " 次发送失败，判定端口已断开，主动关闭连接")
                postClose("发送通道断开（" + e.javaClass.simpleName + "）")
            }
            false
        }
    }

    private fun dispatch(f: PbProtocol.Frame) {
        lock.lock()
        try {
            // 命令码校验：只认自己等的那条命令。
            // 心跳线程、界面 2 秒轮询、queryAll 会同时发 0x51，
            // 若不比对命令码，先回来的帧会被任意一方抢走 ——
            // 动态信息的字节被当成电芯电压解析，温度就会读成荒唐值。
            if (pendingCmd >= 0 && !pendingDone && f.cmd == pendingCmd) {
                pendingCmd = -1
                pendingFrame = f
                pendingDone = true
                timeoutStreak = 0
                lockCond.signalAll()
            }
        } finally {
            lock.unlock()
        }
        when (f.cmd) {
            PbProtocol.CMD_FIXED_INFO -> {
                val fi = PbProtocol.FixedInfo.parse(f.data)
                // 记住电芯串数：0x53 电池编码按串数逐节问，对齐官方 detectQueryBattery
                if (fi.cellSeries > 0) cellSeriesCount = fi.cellSeries
                listener.onFixed(fi)
            }
            PbProtocol.CMD_DYNAMIC_INFO -> listener.onDynamic(PbProtocol.DynamicInfo.parse(f.data))
            PbProtocol.CMD_CELL_VOLTAGES -> {
                val count = f.dataLen() / 2
                val mv = IntArray(count)
                for (i in 0 until count) mv[i] = PbProtocol.u16(f.data, i * 2)
                listener.onCells(mv)
            }
            else -> listener.onRawFrame(f.cmd, f.data)
        }
    }

    // ===================== 查询 =====================

    /**
     * 全量查询，顺序对齐官方 detectQueryAll：
     * 0x50 → 0x51 → 0x52 → 0x54 → 0x56(写时间) → 0x55(设备时间) → 0x59(生产时间) → 0x58(异常记录) → 0x53(电池编码)。
     * 其中 0x53 的节数取自 0x50 的 cellSeries（与官方 detectQueryBattery 一致），读不到时退回 4。
     */
    fun queryAll() {
        Thread({
            // 全量查询是「重新取一份」，先通知界面清空上一轮残留
            listener.onCodesReset()
            queryOne(PbProtocol.CMD_FIXED_INFO, null, "固定信息")
            queryOne(PbProtocol.CMD_DYNAMIC_INFO, null, "动态信息")
            queryOne(PbProtocol.CMD_CELL_VOLTAGES, null, "电芯电压")
            queryOne(PbProtocol.CMD_PRODUCTION_CODE, null, "生产编码")
            writeDeviceTimestamp()
            queryOne(PbProtocol.CMD_DEVICE_TIMESTAMP, null, "设备时间")
            queryOne(PbProtocol.CMD_PRODUCTION_TIME, null, "生产时间")
            queryFaultRecords()
            val cells = if (cellSeriesCount > 0) cellSeriesCount else 4
            querySeq(PbProtocol.CMD_BATTERY_CODE, "电池编码", TIMEOUT_MS, 0, cells)
            // 全量查询收尾：通知界面落一条连接快照。纯通知，不影响任何协议逻辑。
            listener.onQueryAllDone()
        }, "pb-query-all").start()
    }

    /**
     * 写入设备时间戳（0x56）。官方每次连接都执行，用于校准设备内部时钟 ——
     * 异常记录的时间戳是设备自己走出来的，不校准就会偏。
     * 回 data[0]==0 表示成功；无响应或非 0 只记日志，不中断后续查询。
     */
    private fun writeDeviceTimestamp() {
        if (state != ST_AUTHED) return
        val now = System.currentTimeMillis() / 1000L
        val data = byteArrayOf(
            (now and 0xFF).toByte(),
            ((now shr 8) and 0xFF).toByte(),
            ((now shr 16) and 0xFF).toByte(),
            ((now shr 24) and 0xFF).toByte()
        )
        val f = request(PbProtocol.CMD_SET_TIMESTAMP, data, TIMEOUT_MS)
        if (f == null) {
            listener.onLog("设备时间 · 0x56 写入无响应")
        } else if (f.dataLen() >= 1 && (f.data[0].toInt() and 0xFF) == 0) {
            listener.onLog("设备时间 · 0x56 写入成功")
        } else {
            val code = if (f.dataLen() >= 1)
                String.format(Locale.US, "0x%02X", f.data[0].toInt() and 0xFF) else "无数据"
            listener.onLog("设备时间 · 0x56 写入失败（" + code + "）")
        }
    }

    fun queryFixed() {
        Thread({ queryOne(PbProtocol.CMD_FIXED_INFO, null, "固定信息") }, "pb-q").start()
    }

    fun queryDynamic() {
        Thread({ queryOne(PbProtocol.CMD_DYNAMIC_INFO, null, "动态信息") }, "pb-q").start()
    }

    fun queryCells() {
        Thread({ queryOne(PbProtocol.CMD_CELL_VOLTAGES, null, "电芯电压") }, "pb-q").start()
    }

    private fun queryOne(cmd: Int, data: ByteArray?, name: String) {
        if (state != ST_AUTHED) {
            listener.onLog("尚未认证，跳过" + name + "查询")
            return
        }
        val f = request(cmd, data)
        if (f == null) {
            listener.onLog(name + "查询无响应")
        }
    }

    /**
     * 带 1 字节序号的逐条查询。
     * 序号从 1 起，单条超时 timeoutMs；返回空载荷或 dataLen==0 视为读完，立即停。
     * 任何一条超时也停，并把已读到的条数如实报给上层（不补、不推测）。
     */
    /**
     * 带序号的逐条查询。startIndex 与 count 对齐官方 detectQueryBattery 的 for (i = 0; i < cellCount; i++)。
     * 说明：v3.26 之前这里是从 1 起、最多问 8 次；真机上从 1 起也读到了两条完整编码，
     * 但设备究竟按 0 还是 1 起算，伊涅芙这边无依据，故按官方改成 0 起 + 串数决定次数。
     */
    private fun querySeq(cmd: Int, name: String, timeoutMs: Int, startIndex: Int, count: Int) {
        if (state != ST_AUTHED) {
            listener.onLog("尚未认证，跳过" + name + "查询")
            return
        }
        var got = 0
        var i = startIndex
        while (i < startIndex + count) {
            val f = request(cmd, byteArrayOf(i.toByte()), timeoutMs)
            if (f == null) {
                listener.onLog(name + " · 第 " + i + " 条无响应，停止（已读到 " + got + " 条）")
                break
            }
            if (f.dataLen() == 0) {
                listener.onLog(name + " · 第 " + i + " 条为空，读取结束（共 " + got + " 条）")
                break
            }
            got++
            i++
        }
        listener.onSeqDone(cmd, got)
    }

    /**
     * 读异常记录。
     *
     * 与 0x53 电池编码不同，0x58 不接受序号参数 —— 它靠设备自己移动读取指针，
     * 所以每一次都必须发空参数帧。之前复用 querySeq 给 0x58 也塞了 1 字节序号，
     * 设备判格式不对，直接回 dataLen=0，记录一条也读不出来（v3.24 真机日志第 62 行）。
     *
     * 官方流程（inline.js detectQueryFaultRecords）：
     *   ① 先发 0x57 重置指针，返回 dataLen>=1 且 data[0]==1 → 无异常记录，直接收手
     *   ② 循环发 0x58（空参数），dataLen==0 表示读完；上限 50 条，单条 2000ms 超时
     * 本条上限沿用我方原值 16，不放大到官方的 50。
     *
     * 「设备真无记录」与「读取失败」在日志里分开打，便于真机归因。
     */
    private fun queryFaultRecords() {
        if (state != ST_AUTHED) {
            listener.onLog("尚未认证，跳过异常记录查询")
            return
        }

        // ① 先重置读取指针
        // resetSaidHasRecord 记录 0x57 的答复，用于事后区分「读取失败」与「状态不明」：
        //   true  = 0x57 明确答复有记录
        //   false = 0x57 明确答复无记录（上面已提前 return）
        //   null  = 0x57 无响应，状态未知
        var resetSaidHasRecord: Boolean? = null
        val reset = request(PbProtocol.CMD_FAULT_RESET, null, TIMEOUT_MS)
        if (reset == null) {
            listener.onLog("异常记录 · 重置指针 0x57 无响应，仍继续尝试读取")
        } else if (reset.dataLen() >= 1 && (reset.data[0].toInt() and 0xFF) == 1) {
            listener.onLog("异常记录 · 0x57 返回「无记录」，设备侧没有存过异常")
            listener.onSeqDone(PbProtocol.CMD_FAULT_RECORD, 0)
            listener.onFaultRecords(emptyList())
            return
        } else {
            val head = if (reset.dataLen() >= 1)
                "data[0]=0x" + String.format(Locale.US, "%02X", reset.data[0])
            else "dataLen=0"
            resetSaidHasRecord = true
            listener.onLog("异常记录 · 0x57 返回「有记录」（" + head + "），开始逐条读取")
        }

        // ② 空参数循环读，不塞序号
        val records = ArrayList<PbProtocol.FaultRecord>()
        // 上限对齐官方 detectQueryFaultRecords 的 while (count < 50)
        while (records.size < 50) {
            val f = request(PbProtocol.CMD_FAULT_RECORD, null, 2000)
            if (f == null) {
                listener.onLog("异常记录 · 第 " + (records.size + 1) + " 条无响应，停止（已读到 " + records.size + " 条）")
                break
            }
            if (f.dataLen() == 0) break
            val rec = PbProtocol.FaultRecord.tryParse(f.data)
            if (rec == null) {
                // dataLen < 8：官方口径视为列表读完，不是错误
                listener.onLog("异常记录 · 第 " + (records.size + 1) + " 条长度不足 8 字节，视为读完")
                break
            }
            records.add(rec)
            listener.onLog("异常记录 · 第 " + records.size + " 条：" +
                    rec.timeText + " · " + rec.name + " · " + rec.detail)
        }
        val got = records.size
        if (got > 0) {
            listener.onLog("异常记录 · 读取结束，共 " + got + " 条")
            listener.onSeqDone(PbProtocol.CMD_FAULT_RECORD, got)
        } else if (resetSaidHasRecord == true) {
            // 0x57 明确说「有记录」，0x58 却一条没取回 —— 这才是读取失败。
            // 传 -1 与「设备真无记录（0 条）」区分开，界面不会把读取失败说成没记录。
            listener.onLog("异常记录 · 读取失败：0x57 说有记录，0x58 却一条没取回（与「设备无记录」不同）")
            listener.onSeqDone(PbProtocol.CMD_FAULT_RECORD, -1)
        } else {
            // 0x57 无响应、0x58 也没数据：状态不明，不能断言设备有没有记录。
            // 传 -2，界面按「状态未知」呈现，不下「无记录」的结论。
            listener.onLog("异常记录 · 状态不明：0x57 无响应，0x58 也未返回数据，无法判断设备是否有记录")
            listener.onSeqDone(PbProtocol.CMD_FAULT_RECORD, -2)
        }
        listener.onFaultRecords(records)
    }

    // ===================== 心跳 =====================

    private fun startHeartbeat() {
        if (heartbeatThread != null) return
        val t = Thread({
            while (running && txPort != null) {
                try {
                    Thread.sleep(HEARTBEAT_MS.toLong())
                } catch (e: InterruptedException) {
                    return@Thread
                }
                if (!running) return@Thread
                var busy = false
                lock.lock()
                try { busy = pendingCmd >= 0 && !pendingDone } finally { lock.unlock() }
                if (busy) continue
                if (state == ST_AUTHED) {
                    sendFrame(PbProtocol.buildFrame(PbProtocol.CMD_DYNAMIC_INFO, null))
                }
            }
        }, "pb-heartbeat")
        heartbeatThread = t
        t.start()
    }

    // ===================== 收尾 =====================

    private fun fail(reason: String) {
        listener.onLog("失败 · " + reason)
        close(reason)
    }

    fun stop() {
        close("已手动断开")
    }

    /** 从任意线程安全地触发关闭：onClosed 会改 Compose 状态，必须回主线程。 */
    private fun postClose(reason: String) {
        val h = rxHandler
        if (h != null) {
            h.post { close(reason) }
        } else {
            close(reason)
        }
    }

    @Synchronized
    private fun close(reason: String) {
        val was = running
        running = false
        state = ST_IDLE

        try { rxPort?.close() } catch (e: Exception) { }
        rxPort = null
        try { txPort?.close() } catch (e: Exception) { }
        txPort = null
        midiDevice?.let { closeQuietly(it) }
        midiDevice = null

        heartbeatThread?.interrupt()
        heartbeatThread = null
        rxLooperThread?.let {
            it.quitSafely()
            rxLooperThread = null
            rxHandler = null
        }

        lock.lock()
        try {
            pendingCmd = -1
            pendingDone = false
            lockCond.signalAll()
        } finally {
            lock.unlock()
        }

        sendFailStreak = 0
        if (was) listener.onClosed(reason)
    }

    private fun closeQuietly(d: MidiDevice) {
        try { d.close() } catch (e: Exception) { }
    }
}
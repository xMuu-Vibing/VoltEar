package dev.bot.ineffa.voltear.shared.protocol

import kotlin.math.abs

/** 通道模式覆写策略：支持强制指定 CH9347 或 KTKUPT 以便排查协议兼容问题。 */
enum class TransportModeOverride(
    val label: String,
    val summary: String,
) {
    AUTO("自动识别", "按设备名检测，KTKUPT 无应答时自动回退 CH9347"),
    FORCE_CH9347("强制 CH9347", "始终使用 CH9347 控制探针与 SysEx 封装"),
    FORCE_KTKUPT("强制 KTKUPT", "始终使用 KTKUPT SysEx 封装，超时不回退 CH9347"),
}

/** 离线帧解码器模式。 */
enum class FrameInspectMode(val label: String) {
    AUTO("自动"),
    CH9347("CH9347"),
    KTKUPT("KTKUPT"),
    RAW_FRAME("裸帧"),
}

/** 单次测试指令执行结果。 */
data class CommandResult(
    val command: Int,
    val requestPayloadHex: String,
    val transportMode: TransportMode?,
    val elapsedMs: Long,
    val success: Boolean,
    val responseFrameHex: String = "",
    val responseDataLen: Int = 0,
    val crcValid: Boolean? = null,
    val parsedSummary: String = "",
    val errorMessage: String = "",
)

/** 自定义协议帧的组帧与 SysEx 封装预览。 */
data class CommandFramePreview(
    val rawFrameHex: String,
    val rawFrameBytes: Int,
    val sysexPacketsHex: List<String>,
    val totalWrappedBytes: Int,
)

/** 解包得到的厂商控制帧信息。 */
data class InspectedControlFrame(
    val type: Int,
    val payloadLen: Int,
    val payloadHex: String,
)

/** 解码得到的单条 A5...5A 协议帧信息。 */
data class InspectedProtocolFrame(
    val cmd: Int,
    val cmdName: String,
    val dataLen: Int,
    val dataHex: String,
    val crcValid: Boolean,
    val summary: String,
)

/** 离线帧 / SysEx 解码输出。 */
data class FrameInspectResult(
    val inputBytesCount: Int,
    val detectedModeLabel: String,
    val controlFrames: List<InspectedControlFrame>,
    val plainPayloadsHex: List<String>,
    val frames: List<InspectedProtocolFrame>,
    val inputCrc16Hex: String,
)

/** 调试与离线协议工具集（纯 Kotlin，跨平台零副作用）。 */
object DebugProtocolTools {
    const val MAX_FRAME_SIZE = PbProtocol.Parser.MAX_FRAME_BODY_SIZE

    val SAMPLE_BATTERY_CODES: List<Pair<String, String>> = listOf(
        "ATLD" to "ATLD12E5A99HHK",
        "LWN2" to "LWN2ABE5A-0AH212345ABH",
        "BAKB" to "BAKBABE5A-045M1234567",
        "EVE1" to "EVE1-1E5A-99-00-038",
    )

    val SAMPLE_CH9347_FIXED_HEX: String by lazy {
        val payload = byteArrayOf(
            0x02, 0x01, 0x03, 0x02, 0x00, 0x00, 0x05, 0x04,
            0x00, 0x00, 0x01, 0x04, 0x88.toByte(), 0x13, 0x21, 0x21,
        )
        val packet = PbProtocol.wrapVendorSysex(PbProtocol.buildFrame(PbProtocol.CMD_FIXED_INFO, payload))
        PbProtocol.hex(packet, 0, packet.size)
    }

    val SAMPLE_KTKUPT_DYNAMIC_HEX: String by lazy {
        val payload = byteArrayOf(
            0xDC.toByte(), 0x05, 0x00, 0x00,
            0xB2.toByte(), 0x3E,
            32, 29, 38,
            0x00, 0x00, 0x00,
            80, 99,
            0x10, 0x27,
            0x40, 0x1F,
            18, 0,
        )
        val packets = PbProtocol.wrapKtkUptSysexChunks(PbProtocol.buildFrame(PbProtocol.CMD_DYNAMIC_INFO, payload))
        packets.joinToString(" ") { PbProtocol.hex(it, 0, it.size) }
    }

    val SAMPLE_RAW_CELLS_HEX: String by lazy {
        val payload = byteArrayOf(
            0x46, 0x0F,
            0x4B, 0x0F,
            0x41, 0x0F,
            0x50, 0x0F,
        )
        val frame = PbProtocol.buildFrame(PbProtocol.CMD_CELL_VOLTAGES, payload)
        PbProtocol.hex(frame, 0, frame.size)
    }

    private val READ_ONLY_SAFE_COMMANDS = setOf(
        PbProtocol.CMD_FIXED_INFO,
        PbProtocol.CMD_DYNAMIC_INFO,
        PbProtocol.CMD_CELL_VOLTAGES,
        PbProtocol.CMD_BATTERY_CODE,
        PbProtocol.CMD_PRODUCTION_CODE,
        PbProtocol.CMD_DEVICE_TIMESTAMP,
        PbProtocol.CMD_FAULT_RECORD,
        PbProtocol.CMD_PRODUCTION_TIME,
    )

    private val TOKEN_SPLIT_REGEX = Regex("[\\s,;\\n\\r]+")

    fun parseHexBytes(input: String): Result<ByteArray> {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Result.success(ByteArray(0))
        val tokens = trimmed.split(TOKEN_SPLIT_REGEX).filter { it.isNotEmpty() }
        val out = ArrayList<Byte>()
        for (rawToken in tokens) {
            val withoutPrefix = if (rawToken.startsWith("0x", ignoreCase = true)) {
                rawToken.substring(2)
            } else {
                rawToken
            }
            val clean = withoutPrefix.replace(":", "").replace("-", "")
            if (clean.isEmpty()) {
                return Result.failure(IllegalArgumentException("无效的十六进制片段：$rawToken"))
            }
            if (!clean.all { it.isHexDigit() }) {
                return Result.failure(IllegalArgumentException("包含非十六进制字符：$rawToken"))
            }
            if (clean.length == 1) {
                out.add(clean.toInt(16).toByte())
            } else if (clean.length % 2 == 0) {
                var i = 0
                while (i < clean.length) {
                    out.add(clean.substring(i, i + 2).toInt(16).toByte())
                    i += 2
                }
            } else {
                return Result.failure(IllegalArgumentException("十六进制长度须为偶数：$rawToken"))
            }
        }
        return Result.success(out.toByteArray())
    }

    fun parseHexByte(input: String): Result<Int> {
        val trimmed = input.trim()
        val clean = if (trimmed.startsWith("0x", ignoreCase = true)) {
            trimmed.substring(2)
        } else {
            trimmed
        }
        if (clean.length !in 1..2 || !clean.all { it.isHexDigit() }) {
            return Result.failure(IllegalArgumentException("请输入有效的单字节命令码（00~FF）"))
        }
        return Result.success(clean.toInt(16))
    }

    fun isReadOnlySafeCommand(cmd: Int): Boolean =
        (cmd and 0xFF) in READ_ONLY_SAFE_COMMANDS

    fun commandDisplayName(cmd: Int): String = when (cmd and 0xFF) {
        PbProtocol.CMD_FIXED_INFO -> "固定信息"
        PbProtocol.CMD_DYNAMIC_INFO -> "动态信息"
        PbProtocol.CMD_CELL_VOLTAGES -> "电芯电压"
        PbProtocol.CMD_BATTERY_CODE -> "电芯编码"
        PbProtocol.CMD_PRODUCTION_CODE -> "生产编码"
        PbProtocol.CMD_DEVICE_TIMESTAMP -> "设备时间"
        PbProtocol.CMD_SET_TIMESTAMP -> "写入时间"
        PbProtocol.CMD_FAULT_RESET -> "故障指针重置"
        PbProtocol.CMD_FAULT_RECORD -> "异常记录"
        PbProtocol.CMD_PRODUCTION_TIME -> "生产时间"
        PbProtocol.CMD_HANDSHAKE -> "握手"
        PbProtocol.CMD_AUTH -> "认证"
        else -> "自定义命令"
    }

    fun formatFrameSummary(frame: PbProtocol.Frame): String {
        val data = frame.data
        return when (frame.cmd and 0xFF) {
            PbProtocol.CMD_FIXED_INFO -> {
                if (data.size < 16) {
                    "载荷长度不足（${data.size}B）"
                } else {
                    val info = PbProtocol.FixedInfo.parse(data)
                    val pidHex = formatPidHex(info.productId)
                    "${PbProtocol.modelLabel(info.productId)}（$pidHex）· 硬件 ${info.hwText()} / BOOT ${info.bootText()} / APP ${info.appText()} · ${info.cellSeries}S${info.cellParallel}P ${info.singleCellCapacity}mAh"
                }
            }
            PbProtocol.CMD_DYNAMIC_INFO -> {
                if (data.size < 20) {
                    "载荷长度不足（${data.size}B）"
                } else {
                    val info = PbProtocol.DynamicInfo.parse(data)
                    "${formatVoltageMv(info.voltage)} · ${info.currentText()} · SOC ${info.soc}% / SOH ${info.soh}% · 电芯 ${info.cellMinTemp}~${info.cellMaxTemp}℃ / MOS ${info.mosMaxTemp}℃ · 循环 ${info.cycleCount} / 故障 ${info.faultCount}"
                }
            }
            PbProtocol.CMD_CELL_VOLTAGES -> {
                val count = data.size / 2
                if (count == 0) {
                    "无电芯电压数据（${data.size}B）"
                } else {
                    val values = List(count) { i -> PbProtocol.u16(data, i * 2) }
                    val listText = values.joinToString(" / ") { "$it mV" }
                    if (values.size >= 2) {
                        "$count 节：$listText（压差 ${values.max() - values.min()} mV）"
                    } else {
                        "1 节：$listText"
                    }
                }
            }
            PbProtocol.CMD_BATTERY_CODE -> {
                if (data.isEmpty()) {
                    "空（读取结束）"
                } else {
                    val code = PbProtocol.decodeCodeText(data, skipSeq = true)
                    if (code.isEmpty()) {
                        "无法解码为文本（${data.size}B）"
                    } else {
                        val info = PbProtocol.parseBatteryCode(code)
                        "$code · ${info.manufacturer} / ${info.model} / ${info.productionDate}"
                    }
                }
            }
            PbProtocol.CMD_PRODUCTION_CODE -> {
                if (data.isEmpty()) {
                    "空"
                } else {
                    val code = PbProtocol.decodeCodeText(data, skipSeq = false)
                    if (code.isNotEmpty()) code else "不可解码文本：${PbProtocol.hex(data, 0, data.size)}"
                }
            }
            PbProtocol.CMD_DEVICE_TIMESTAMP,
            PbProtocol.CMD_PRODUCTION_TIME -> {
                val sec = if (data.size >= 4) PbProtocol.u32(data, 0) else 0L
                if (sec > 0L) PbProtocol.formatTime(sec) else "设备未设置"
            }
            PbProtocol.CMD_SET_TIMESTAMP -> {
                when {
                    data.isEmpty() -> "无返回数据"
                    (data[0].toInt() and 0xFF) == 0 -> "写入成功"
                    else -> "写入失败 (0x${(data[0].toInt() and 0xFF).toHex2()})"
                }
            }
            PbProtocol.CMD_FAULT_RESET -> {
                when {
                    data.isEmpty() -> "有记录（dataLen=0）"
                    (data[0].toInt() and 0xFF) == 1 -> "无记录 (0x01)"
                    else -> "有记录 (data[0]=0x${(data[0].toInt() and 0xFF).toHex2()})"
                }
            }
            PbProtocol.CMD_FAULT_RECORD -> {
                if (data.isEmpty()) {
                    "空（读取结束）"
                } else {
                    val record = PbProtocol.FaultRecord.tryParse(data)
                    if (record == null) {
                        "长度不足 8 字节（视为读完）"
                    } else {
                        "${record.timeText} · ${record.name} · ${record.detail}"
                    }
                }
            }
            PbProtocol.CMD_HANDSHAKE -> {
                when {
                    data.size >= 6 -> {
                        val algo = PbProtocol.u16(data, 0)
                        val nonce = PbProtocol.hex(data, 2, 4)
                        "算法 ID=0x${algo.toHex2()} · respRandom=$nonce"
                    }
                    data.size == 4 -> "respRandom=${PbProtocol.hex(data, 0, 4)}"
                    else -> "握手响应长度异常（${data.size}B）"
                }
            }
            PbProtocol.CMD_AUTH -> {
                if (data.isEmpty()) "认证响应为空"
                else "响应 ${data.size}B：${PbProtocol.hex(data, 0, data.size)}"
            }
            else -> "载荷 ${data.size} 字节"
        }
    }

    fun buildCommandPreview(
        command: Int,
        payload: ByteArray,
        mode: TransportMode,
    ): Result<CommandFramePreview> {
        if (command !in 0..0xFF) {
            return Result.failure(IllegalArgumentException("命令码超出范围（00~FF）"))
        }
        return try {
            val frame = PbProtocol.buildFrame(command, payload.takeIf { it.isNotEmpty() })
            if (frame.size > MAX_FRAME_SIZE) {
                return Result.failure(IllegalArgumentException("帧长度 ${frame.size}B 超过上限 ${MAX_FRAME_SIZE}B"))
            }
            val packets = PbProtocol.wrapSysexPackets(frame, mode)
            Result.success(
                CommandFramePreview(
                    rawFrameHex = PbProtocol.hex(frame, 0, frame.size),
                    rawFrameBytes = frame.size,
                    sysexPacketsHex = packets.map { PbProtocol.hex(it, 0, it.size) },
                    totalWrappedBytes = packets.sumOf { it.size },
                ),
            )
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        }
    }

    fun inspectRawBytes(
        hexInput: String,
        mode: FrameInspectMode,
    ): Result<FrameInspectResult> {
        val bytes = parseHexBytes(hexInput).getOrElse { return Result.failure(it) }
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("请先输入十六进制字节"))
        }
        val inputCrc = PbProtocol.crc16ccitt(bytes, 0, bytes.size, 0)
        val inputCrcHex = "0x" + inputCrc.toString(16).uppercase().padStart(4, '0')
        val result = when (mode) {
            FrameInspectMode.CH9347 -> runSysexInspect(bytes, TransportMode.CH9347, "CH9347 SysEx", inputCrcHex)
            FrameInspectMode.KTKUPT -> runSysexInspect(bytes, TransportMode.KTKUPT, "KTKUPT SysEx", inputCrcHex)
            FrameInspectMode.RAW_FRAME -> runRawInspect(bytes, "裸帧（A5...5A）", inputCrcHex)
            FrameInspectMode.AUTO -> {
                val vendorIdx = findVendorHeaderIndex(bytes)
                if (vendorIdx >= 0) {
                    val ch = runSysexInspect(bytes, TransportMode.CH9347, "CH9347 SysEx", inputCrcHex)
                    val kt = runSysexInspect(bytes, TransportMode.KTKUPT, "KTKUPT SysEx", inputCrcHex)
                    val chScore = inspectScore(ch)
                    val ktScore = inspectScore(kt)
                    val chosen = when {
                        chScore > ktScore -> ch
                        ktScore > chScore -> kt
                        else -> {
                            val typeByte = if (vendorIdx + 4 < bytes.size) bytes[vendorIdx + 4].toInt() and 0xFF else -1
                            if (typeByte == 0x00 || typeByte == 0x55) ch else kt
                        }
                    }
                    chosen.copy(detectedModeLabel = "自动识别 → ${chosen.detectedModeLabel}")
                } else {
                    val raw = runRawInspect(bytes, "裸帧（A5...5A）", inputCrcHex)
                    raw.copy(detectedModeLabel = "自动识别 → ${raw.detectedModeLabel}")
                }
            }
        }
        return Result.success(result)
    }

    private fun runSysexInspect(
        bytes: ByteArray,
        mode: TransportMode,
        label: String,
        inputCrcHex: String,
    ): FrameInspectResult {
        val unwrapper = PbProtocol.VendorSysexUnwrapper(mode)
        val parser = PbProtocol.Parser()
        val plain = ArrayList<ByteArray>()
        val ctrls = ArrayList<PbProtocol.VendorSysexUnwrapper.Ctrl>()
        val frames = ArrayList<PbProtocol.Frame>()
        unwrapper.feed(bytes, 0, bytes.size, plain, ctrls)
        unwrapper.drain(plain)
        for (chunk in plain) {
            parser.feed(chunk, 0, chunk.size, frames)
        }
        return FrameInspectResult(
            inputBytesCount = bytes.size,
            detectedModeLabel = label,
            controlFrames = ctrls.map {
                InspectedControlFrame(
                    type = it.type,
                    payloadLen = it.payload.size,
                    payloadHex = it.hex(),
                )
            },
            plainPayloadsHex = plain.map { PbProtocol.hex(it, 0, it.size) },
            frames = frames.map(::toInspectedFrame),
            inputCrc16Hex = inputCrcHex,
        )
    }

    private fun runRawInspect(
        bytes: ByteArray,
        label: String,
        inputCrcHex: String,
    ): FrameInspectResult {
        val parser = PbProtocol.Parser()
        val frames = ArrayList<PbProtocol.Frame>()
        parser.feed(bytes, 0, bytes.size, frames)
        return FrameInspectResult(
            inputBytesCount = bytes.size,
            detectedModeLabel = label,
            controlFrames = emptyList(),
            plainPayloadsHex = listOf(PbProtocol.hex(bytes, 0, bytes.size)),
            frames = frames.map(::toInspectedFrame),
            inputCrc16Hex = inputCrcHex,
        )
    }

    private fun toInspectedFrame(frame: PbProtocol.Frame): InspectedProtocolFrame =
        InspectedProtocolFrame(
            cmd = frame.cmd,
            cmdName = commandDisplayName(frame.cmd),
            dataLen = frame.dataLen(),
            dataHex = if (frame.dataLen() > 0) PbProtocol.hex(frame.data, 0, frame.data.size) else "(空)",
            crcValid = frame.crcValid,
            summary = formatFrameSummary(frame),
        )

    private fun findVendorHeaderIndex(bytes: ByteArray): Int {
        if (bytes.size < 4) return -1
        for (i in 0..bytes.size - 4) {
            if ((bytes[i].toInt() and 0xFF) == 0xF0 &&
                (bytes[i + 1].toInt() and 0xFF) == 0x00 &&
                (bytes[i + 2].toInt() and 0xFF) == 0x22 &&
                (bytes[i + 3].toInt() and 0xFF) == 0x21
            ) {
                return i
            }
        }
        return -1
    }

    private fun inspectScore(result: FrameInspectResult): Int {
        val validFrames = result.frames.count { it.crcValid }
        return validFrames * 100 + result.frames.size * 10 + result.controlFrames.size
    }

    private fun formatVoltageMv(mv: Int): String {
        val sign = if (mv < 0) "-" else ""
        val absMv = abs(mv)
        return "$sign${absMv / 1000}.${(absMv % 1000).toString().padStart(3, '0')} V"
    }

    private fun formatPidHex(pid: Int): String =
        "0x" + (pid and 0xFFFF).toString(16).uppercase().padStart(4, '0')

    private fun Int.toHex2(): String =
        (this and 0xFF).toString(16).uppercase().padStart(2, '0')

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}

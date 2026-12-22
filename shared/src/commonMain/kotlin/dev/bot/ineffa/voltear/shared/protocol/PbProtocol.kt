package dev.bot.ineffa.voltear.shared.protocol

import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.random.Random
import kotlin.time.Instant

/**
 * 酷态科移动电源私有协议层。
 *
 * 帧格式：A5 | 地址 0x0F | 命令码 | 数据长度 | 数据... | CRC16 低 | CRC16 高 | 5A
 * 帧体内遇到 0xA5 / 0x5A / 0xAA 三个字节，前面插一个 0xAA 转义；解转义反向吃掉 0xAA。
 * CRC16-CCITT，多项式 0x1021，初值 0（握手时按算法表给不同初值），
 * 覆盖范围是 地址..数据 这一段，不含帧头帧尾。
 */
private class ByteAccumulator(initialCapacity: Int = 32) {
    private var bytes = ByteArray(initialCapacity.coerceAtLeast(16))
    private var count = 0

    val size: Int get() = count

    private fun ensureCapacity(extra: Int) {
        val needed = count + extra
        if (needed <= bytes.size) return
        var newSize = bytes.size
        while (newSize < needed) {
            val doubled = newSize * 2
            newSize = if (doubled > newSize) doubled else needed
        }
        bytes = bytes.copyOf(newSize)
    }

    fun write(value: Int) {
        ensureCapacity(1)
        bytes[count++] = (value and 0xFF).toByte()
    }

    fun write(source: ByteArray, offset: Int, length: Int) {
        if (length <= 0) return
        ensureCapacity(length)
        source.copyInto(bytes, destinationOffset = count, startIndex = offset, endIndex = offset + length)
        count += length
    }

    fun toByteArray(): ByteArray = bytes.copyOf(count)

    fun reset() { count = 0 }
}

private fun hex2(value: Int): String = (value and 0xFF).toString(16).uppercase().padStart(2, '0')
private fun hex4(value: Int): String = (value and 0xFFFF).toString(16).uppercase().padStart(4, '0').let { "0x$it" }

/** USB-MIDI SysEx 通道封装模式：旧版 CH9347 与新版 KTKUPT。 */
enum class TransportMode(val label: String) {
    CH9347("CH9347"),
    KTKUPT("KTKUPT"),
}

class PbProtocol private constructor() {

    companion object {
        const val ADDR = 0x0F
        const val HEAD = 0xA5
        const val TAIL = 0x5A
        const val ESC = 0xAA

        const val CMD_FIXED_INFO = 0x50
        const val CMD_DYNAMIC_INFO = 0x51
        const val CMD_CELL_VOLTAGES = 0x52
        const val CMD_BATTERY_CODE = 0x53
        const val CMD_PRODUCTION_CODE = 0x54
        const val CMD_DEVICE_TIMESTAMP = 0x55
        /** 写入设备时间戳：u32 小端秒，回 data[0]==0 表示成功。官方每次连接都执行。 */
        const val CMD_SET_TIMESTAMP = 0x56
        /** 读取生产时间：u32 小端秒。 */
        const val CMD_PRODUCTION_TIME = 0x59
        const val CMD_FAULT_RECORD = 0x58
        /** 重置异常记录读取指针。官方流程：读 0x58 之前必发，用返回值 data[0]==1 判「确实无记录」。 */
        const val CMD_FAULT_RESET = 0x57
        const val CMD_HANDSHAKE = 0x60
        const val CMD_AUTH = 0x61

        val SUPPORTED_PRODUCT_IDS: List<Int> = listOf(
            0x2140, 0x2150, 0x2141, 0x2142, 0x2151,
            0x2102, 0x2146, 0x2147, 0x2144, 0x2145,
            0x2160, 0x2143, 0x2103, 0x2121, 0x2120,
            0x214A, 0x2170, 0x2131, 0x2171,
        )

        /**
         * 忽略虚拟设备（midimanager），优先匹配 CH9347，其次匹配 KTKUPT/CUKTECH，
         * 否则退回首个非虚拟设备。
         */
        fun findPreferredDevice(devices: List<MidiDeviceDescriptor>): MidiDeviceDescriptor? {
            var ktkuptCandidate: MidiDeviceDescriptor? = null
            var fallback: MidiDeviceDescriptor? = null
            for (device in devices) {
                val hay = "${device.name} ${device.manufacturer} ${device.product}".lowercase()
                if (hay.contains("midimanager")) continue
                if (hay.contains("ch9347")) return device
                if (ktkuptCandidate == null && (hay.contains("ktkupt") || hay.contains("cuktech"))) {
                    ktkuptCandidate = device
                }
                if (fallback == null) fallback = device
            }
            return ktkuptCandidate ?: fallback
        }

        /** 对齐官方 check-index.js：设备标识含 CH9347 用旧库，其余默认先按 KTKUPT 处理。 */
        fun detectTransportMode(device: MidiDeviceDescriptor): TransportMode {
            val hay = "${device.name} ${device.manufacturer} ${device.product}".uppercase()
            return if (hay.contains("CH9347")) TransportMode.CH9347 else TransportMode.KTKUPT
        }

        /** CRC16-CCITT，多项式 0x1021，可指定初值。 */
        fun crc16ccitt(data: ByteArray, off: Int, len: Int, init: Int): Int {
            var crc = init and 0xFFFF
            for (i in 0 until len) {
                crc = crc xor ((data[off + i].toInt() and 0xFF) shl 8)
                for (j in 0 until 8) {
                    crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x1021) and 0xFFFF
                    else (crc shl 1) and 0xFFFF
                }
            }
            return crc
        }

        /** 组一帧完整字节（含帧头帧尾与转义）。 */
        fun buildFrame(cmd: Int, data: ByteArray?): ByteArray {
            val dlen = data?.size ?: 0
            val bodyLen = 3 + dlen
            val body = ByteArray(bodyLen)
            body[0] = ADDR.toByte()
            body[1] = cmd.toByte()
            body[2] = dlen.toByte()
            if (dlen > 0 && data != null) data.copyInto(body, destinationOffset = 3, endIndex = dlen)

            val crc = crc16ccitt(body, 0, bodyLen, 0)
            val content = ByteArray(bodyLen + 2)
            body.copyInto(content, endIndex = bodyLen)
            content[bodyLen] = (crc and 0xFF).toByte()
            content[bodyLen + 1] = ((crc shr 8) and 0xFF).toByte()

            val out = ByteAccumulator(content.size * 2 + 2)
            out.write(HEAD)
            for (i in content.indices) {
                val v = content[i].toInt() and 0xFF
                if (v == HEAD || v == TAIL || v == ESC) out.write(ESC)
                out.write(v)
            }
            out.write(TAIL)
            return out.toByteArray()
        }

        // ===================== 厂商 SysEx 封装 =====================
        //
        // 设备不吃「F0 + 裸协议帧 + F7」，中间还有一层沁恒厂商 SysEx 壳 + 7 位打包。
        // 抓官方库实际发出的字节反推出来的格式：
        //
        //   F0 00 22 21 00 <len> <每2字节压成3个7位字节...> F7
        //
        // 打包规则（第 i 组，取原始字节 a=data[2i]、b=data[2i+1]）：
        //   字节1 = a & 0x7F
        //   字节2 = ((a>>7)&1) | (((b>>7)&1) << 1)
        //   字节3 = b & 0x7F

        val VENDOR_HEAD = intArrayOf(0xF0, 0x00, 0x22, 0x21, 0x00)
        const val SYSEX_END = 0xF7
        const val KTKUPT_CMD_INIT = 0x00
        const val KTKUPT_CMD_DATA = 0x11
        const val KTKUPT_CHUNK_SIZE = 32
        const val CH9347_CHUNK_SIZE = 31

        /**
         * 构造 KTKUPT 初始化探测帧：F0 00 22 21 00 00 F7。
         * 设备回同样 cmd=0x00 的 SysEx 表示就绪。
         */
        fun buildKtkUptInit(): ByteArray = byteArrayOf(
            0xF0.toByte(), 0x00, 0x22, 0x21, 0x00, KTKUPT_CMD_INIT.toByte(), SYSEX_END.toByte(),
        )

        /**
         * 构造 KTKUPT SysEx 封装帧：F0 00 22 21 <len> <cmd> <每2字节压成3个7位字节...> F7。
         * 与 CH9347 不同，头部 len 与 cmd 顺序相反，且高位字节在前：
         *   字节1 = ((a & 0x80) >> 3) | ((b & 0x80) >> 5)
         *   字节2 = a & 0x7F
         *   字节3 = b & 0x7F
         */
        fun wrapKtkUptSysex(frame: ByteArray, cmd: Int = KTKUPT_CMD_DATA): ByteArray {
            val n = frame.size
            require(n <= 127) { "KTKUPT SysEx payload exceeds 127 bytes: $n" }
            val groups = (n + 1) / 2
            val out = ByteArray(6 + groups * 3 + 1)
            var k = 0
            out[k++] = 0xF0.toByte()
            out[k++] = 0x00
            out[k++] = 0x22
            out[k++] = 0x21
            out[k++] = n.toByte()
            out[k++] = (cmd and 0x7F).toByte()
            for (g in 0 until groups) {
                val a = frame[g * 2].toInt() and 0xFF
                val b = if (g * 2 + 1 < n) frame[g * 2 + 1].toInt() and 0xFF else 0
                val hi = ((a and 0x80) shr 3) or ((b and 0x80) shr 5)
                out[k++] = hi.toByte()
                out[k++] = (a and 0x7F).toByte()
                out[k++] = (b and 0x7F).toByte()
            }
            out[k] = SYSEX_END.toByte()
            return out
        }

        /** 按 KTKUPT 32 字节分片封装 SysEx（总长上限 512 字节）。 */
        fun wrapKtkUptSysexChunks(frame: ByteArray, cmd: Int = KTKUPT_CMD_DATA): List<ByteArray> {
            require(frame.size <= 512) { "KTKUPT payload exceeds 512 bytes: ${frame.size}" }
            if (frame.isEmpty()) return listOf(wrapKtkUptSysex(frame, cmd))
            val out = ArrayList<ByteArray>((frame.size + KTKUPT_CHUNK_SIZE - 1) / KTKUPT_CHUNK_SIZE)
            var offset = 0
            while (offset < frame.size) {
                val end = minOf(offset + KTKUPT_CHUNK_SIZE, frame.size)
                out.add(wrapKtkUptSysex(frame.copyOfRange(offset, end), cmd))
                offset = end
            }
            return out
        }

        /** 按当前通道模式封装并分片协议帧。 */
        fun wrapSysexPackets(frame: ByteArray, mode: TransportMode): List<ByteArray> = when (mode) {
            TransportMode.CH9347 -> {
                if (frame.size <= CH9347_CHUNK_SIZE) {
                    listOf(wrapVendorSysex(frame))
                } else {
                    require(frame.size <= 512) { "CH9347 payload exceeds 512 bytes: ${frame.size}" }
                    val out = ArrayList<ByteArray>((frame.size + CH9347_CHUNK_SIZE - 1) / CH9347_CHUNK_SIZE)
                    var offset = 0
                    while (offset < frame.size) {
                        val end = minOf(offset + CH9347_CHUNK_SIZE, frame.size)
                        out.add(wrapVendorSysex(frame.copyOfRange(offset, end)))
                        offset = end
                    }
                    out
                }
            }
            TransportMode.KTKUPT -> wrapKtkUptSysexChunks(frame)
        }

        /**
         * 构造厂商控制帧：F0 00 22 21 <type> <len> <明文数据> F7。
         * 与协议帧不同，控制帧的数据区不打包，直接是 7 位明文。
         */
        fun buildVendorCtrl(type: Int, data: ByteArray?, dataLen: Int): ByteArray {
            val avail = data?.size ?: 0
            val n = maxOf(0, minOf(dataLen, avail))
            val out = ByteArray(6 + n + 1)
            out[0] = 0xF0.toByte()
            out[1] = 0x00
            out[2] = 0x22
            out[3] = 0x21
            out[4] = (type and 0x7F).toByte()
            out[5] = (n and 0x7F).toByte()
            if (data != null) {
                for (i in 0 until n) out[6 + i] = (data[i].toInt() and 0x7F).toByte()
            }
            out[6 + n] = SYSEX_END.toByte()
            return out
        }

        /** 随机生成控制帧载荷（每字节 1..0x7F，避免全零）。 */
        fun randomCtrlPayload(n: Int): ByteArray {
            val out = ByteArray(n)
            val r = Random.Default
            for (i in 0 until n) out[i] = (1 + r.nextInt(0x7F)).toByte()
            return out
        }

        /** 把一帧完整协议字节包成厂商 SysEx。帧长必须 <= 127 字节，否则抛出异常。 */
        fun wrapVendorSysex(frame: ByteArray): ByteArray {
            val n = frame.size
            require(n <= 127) { "Vendor SysEx payload exceeds 127 bytes: $n" }
            val groups = (n + 1) / 2
            val out = ByteArray(VENDOR_HEAD.size + 1 + groups * 3 + 1)
            var k = 0
            for (i in VENDOR_HEAD.indices) out[k++] = VENDOR_HEAD[i].toByte()
            out[k++] = n.toByte()
            for (g in 0 until groups) {
                val a = frame[g * 2].toInt() and 0xFF
                val b = if (g * 2 + 1 < n) frame[g * 2 + 1].toInt() and 0xFF else 0
                val hi = ((a shr 7) and 1) or (((b shr 7) and 1) shl 1)
                out[k++] = (a and 0x7F).toByte()
                out[k++] = hi.toByte()
                out[k++] = (b and 0x7F).toByte()
            }
            out[k] = SYSEX_END.toByte()
            return out
        }

        /**
         * 流式解封装：把设备回来的厂商 SysEx 还原成净协议字节。
         *
         * 只有一个净字节累积缓冲 raw：凡是「确认不是厂商封装」的字节都原样写进去，
         * 凡是「确认是厂商封装」的字节就按 7 位规则解包后写进去。
         * 调用方 feed 完一批就 drain 一次，拿到这一批的净载荷（可能是半帧，Parser 自己会拼）。
         * 这样裸 A5 帧和厂商封装两种形式都能走同一条路。
         */
        // ===================== 握手认证 =====================

        private fun p20(r: ByteArray) = byteArrayOf(r[1], r[0], r[3], r[2])
        private fun p21(r: ByteArray) = byteArrayOf(r[1], r[0], r[2], r[3])
        private fun p23(r: ByteArray) = byteArrayOf(r[0], r[2], r[1], r[3])

        private fun concat(a: ByteArray, b: ByteArray): ByteArray {
            val out = ByteArray(a.size + b.size)
            a.copyInto(out)
            b.copyInto(out, destinationOffset = a.size)
            return out
        }

        /**
         * 按算法 ID 算 2 字节校验值。
         * 六组算法来自官方调试页明文，未知 ID 退回 0x00。
         */
        fun computeAuth(algoId: Int, handshakeRandom: ByteArray, responseRandom: ByteArray): ByteArray {
            val init: Int
            val m: ByteArray
            when (algoId) {
                0x01 -> { init = 0x1234; m = concat(responseRandom, handshakeRandom) }
                0x02 -> { init = 0x9867; m = concat(p20(handshakeRandom), p20(responseRandom)) }
                0x03 -> { init = 0x4589; m = concat(p21(handshakeRandom), p21(responseRandom)) }
                0x05 -> { init = 0x2378; m = concat(p23(handshakeRandom), p23(responseRandom)) }
                0x06 -> { init = 0x6514; m = concat(p23(responseRandom), p23(handshakeRandom)) }
                else  -> { init = 0xA55A; m = concat(handshakeRandom, responseRandom) }
            }
            val crc = crc16ccitt(m, 0, m.size, init)
            return byteArrayOf((crc and 0xFF).toByte(), ((crc shr 8) and 0xFF).toByte())
        }

        /** 生成 4 字节非零随机数。 */
        fun randomNonce(): ByteArray {
            val r = Random.Default
            val out = ByteArray(4)
            do {
                r.nextBytes(out)
            } while (out[0].toInt() == 0 && out[1].toInt() == 0 && out[2].toInt() == 0 && out[3].toInt() == 0)
            return out
        }

        // ===================== 数值解析 =====================

        fun u16(d: ByteArray, off: Int): Int {
            if (off + 1 >= d.size) return 0
            return (d[off].toInt() and 0xFF) or ((d[off + 1].toInt() and 0xFF) shl 8)
        }

        fun i32(d: ByteArray, off: Int): Int {
            if (off + 3 >= d.size) return 0
            return (d[off].toInt() and 0xFF) or
                    ((d[off + 1].toInt() and 0xFF) shl 8) or
                    ((d[off + 2].toInt() and 0xFF) shl 16) or
                    ((d[off + 3].toInt() and 0xFF) shl 24)
        }

        /** 温度单字节有符号：大于 127 减 256。 */
        fun s8(b: Byte): Int {
            val v = b.toInt() and 0xFF
            return if (v > 127) v - 256 else v
        }

        // ===================== 产品型号 =====================

        private val MODEL: Map<Int, String> = mapOf(
            0x2140 to "LPB150N",
            0x2150 to "WPB100LS",
            0x2141 to "LPB200NS",
            0x2142 to "PB200NS",
            0x2151 to "WPB050S",
            0x2102 to "LRPB250P",
            0x2146 to "PB200SE",
            0x2147 to "WPB100PS",
            0x2144 to "LPB100M",
            0x2145 to "LPB200M",
            0x2160 to "PB100N",
            0x2143 to "LPB200L",
            0x2103 to "PB200U-NS",
            0x2121 to "LPB200-JD",
            0x2120 to "LPB200NCS",
            0x214A to "LRPB1055",
            0x2170 to "LPB260SE",
            0x2131 to "BP01S",
            0x2171 to "LRPB100N",
        )

        private val PRODUCT_NAME: Map<String, String> = mapOf(
            "LPB200NS" to "酷态科 CP24 电能块（自带线）",
            "LPB150N" to "酷态科 CP26 电能块（自带线）",
            "LPB200-JD" to "酷态科 CP25 电能块（自带线）",
            "WPB050S" to "酷态科 5 号磁吸电能卡 Air"
        )

        fun isKnownModel(productId: Int): Boolean =
            MODEL.containsKey(productId)

        fun knownProductName(productId: Int): String? =
            MODEL[productId]?.let { PRODUCT_NAME[it] }

        fun modelName(productId: Int): String =
            MODEL[productId] ?: hex4(productId)

        fun productName(productId: Int): String {
            val model = MODEL[productId] ?: return "酷态科移动电源"
            return PRODUCT_NAME[model] ?: "酷态科移动电源"
        }

        /** 型号 + 中文商品名，例如「LPB200-JD · 酷态科 CP25 电能块（自带线）」。 */
        fun modelLabel(productId: Int): String {
            val model = MODEL[productId] ?: return "未知型号（0x" + productId.toString(16).uppercase() + "）"
            val cn = PRODUCT_NAME[model]
            return if (cn == null) model else model + " · " + cn
        }

        /**
         * 把编码类命令的 payload 解成可读字符串。
         * 0x53 电池编码首字节是序号，其后为 ASCII；0x54 生产编码全是 ASCII。
         * 设备用 0xFF 填充（解封装后表现为 7F 组），遇 0 或 0xFF 即视为字符串结束。
         */
        fun decodeCodeText(data: ByteArray, skipSeq: Boolean): String {
            if (data.isEmpty()) return ""
            val start = if (skipSeq && data.size > 1) 1 else 0
            val sb = StringBuilder()
            var n = 0
            for (i in start until data.size) {
                if (n >= 28) break
                val b = data[i].toInt() and 0xFF
                if (b == 0 || b == 0xFF) break
                // 对齐官方 arrToAscii：不可打印字符打「·」继续走，不在此截断
                sb.append(if (b in 0x20..0x7E) b.toChar() else '·')
                n++
            }
            return sb.toString()
        }

        fun hex(b: ByteArray, off: Int, len: Int): String {
            val sb = StringBuilder()
            for (i in 0 until len) {
                if (i > 0) sb.append(' ')
                sb.append(hex2(b[off + i].toInt() and 0xFF))
            }
            return sb.toString()
        }

        // ===================== 异常记录（0x58）解析 =====================

        /** 故障码 → 中文名，对照官方 COMMON_FAULT_MAP。未知码原样打 hex，不猜。 */
        fun faultName(code: Int): String =
            FAULT_NAME[code] ?: "未知 (0x${hex2(code)})"

        /**
         * 严重度四级，对齐官网 fault-handler.js 的 SEVERITY_MAP：
         * critical(严重) / high(高) / medium(中) / low(低)。
         * 早先这里只有三级、且把 high 那档错标成「中」，整体低了一档，已按官网更正。
         */
        fun faultSeverity(code: Int): Int = when (code) {
            0xA2, 0xA3, 0xA6, 0xA9, 0xAA, 0xAD -> 4   // critical
            0x9D, 0x9F, 0xA0, 0xA1, 0xAC, 0xAE -> 3   // high
            0xA7 -> 2                                  // medium
            else -> 1                                  // low
        }

        /** u32 小端，用于异常记录时间戳。 */
        fun u32(d: ByteArray, off: Int): Long {
            if (off + 3 >= d.size) return 0L
            return (d[off].toLong() and 0xFFL) or
                    ((d[off + 1].toLong() and 0xFFL) shl 8) or
                    ((d[off + 2].toLong() and 0xFFL) shl 16) or
                    ((d[off + 3].toLong() and 0xFFL) shl 24)
        }

        /** 秒级时间戳 → yyyy/MM/dd HH:mm:ss。 */
        fun formatTime(sec: Long): String =
            Instant.fromEpochSeconds(sec).toLocalDateTime(TimeZone.currentSystemDefault()).let { "${it.year.toString().padStart(4, '0')}/${(it.month.ordinal + 1).toString().padStart(2, '0')}/${it.day.toString().padStart(2, '0')} ${it.hour.toString().padStart(2, '0')}:${it.minute.toString().padStart(2, '0')}:${it.second.toString().padStart(2, '0')}" }

        /**
         * 现场数据解析，按故障码分派（对照官方 FAULT_RECORD_TYPE_MAP）。
         * 温度 = s8 逐字节；电流 = i32 毫安；电压 = u16 逐 2 字节毫伏；采样断线 = 枚举。
         * 未收录的故障码原样打 hex，不猜语义。
         */
        fun parseDetail(code: Int, payload: ByteArray): String {
            if (payload.size <= 8) return "—"
            // 对齐官网 parseFaultRecord：payload[6] 是数据长度，且该长度【包含】第 7 字节的
            // 故障码，所以真正的现场数据长度要减 1。官网注释原话是「扣除类型字节，避免多
            // 读取一个补位 0」。早先这里直接吃到尾部，设备若补 0 会被当成一个 0℃ 读进来。
            //
            // 但不硬信这个字段：长度为 0（老格式没填）或算出来越界时，回退到「吃到尾部」，
            // 保持与改动前一模一样的读取结果，避免把一个本来能读的字段读空。
            val dlen = payload[6].toInt() and 0xFF
            val fieldLen = dlen - 1
            val end = if (dlen in 1..payload.size - 7) 8 + fieldLen else payload.size
            val d = payload.copyOfRange(8, end)
            return when (code) {
                0x9D, 0x9F, 0xAE -> {
                    val ts = ArrayList<Int>()
                    for (b in d) ts.add(s8(b))
                    if (ts.isEmpty()) "—"
                    else "温度 " + ts.joinToString(" ") { "$it℃" } +
                            "（最高 " + (ts.maxOrNull() ?: 0) + "℃ / 最低 " + (ts.minOrNull() ?: 0) + "℃）"
                }
                0xA0, 0xA1, 0xA6 -> "电流 " + i32(d, 0) + " mA"
                0xA2, 0xA3, 0xAC, 0xAD -> {
                    val vs = ArrayList<Int>()
                    var i = 0
                    while (i + 1 < d.size) {
                        vs.add(u16(d, i))
                        i += 2
                    }
                    if (vs.isEmpty()) "—" else "电芯电压 " + vs.joinToString(" ") { "$it mV" }
                }
                0xA7 -> if (d.isEmpty()) "—" else "断线类型 " + (
                        DISCONNECT_TYPE[d[0].toInt() and 0xFF]
                            ?: "未知 (0x${hex2(d[0].toInt() and 0xFF)})"
                        )
                else -> hex(d, 0, d.size)
            }
        }

        // ===================== 电池编码解析（对齐官方 BatteryCodeParser）=====================

        data class BatteryCodeInfo(
            val manufacturer: String,
            val model: String,
            val productionDate: String
        )

        private val BATTERY_MANUFACTURER: Map<String, String> = mapOf(
            "ATLD" to "东莞新能源科技有限公司",
            "LWN2" to "惠州锂威新能源科技有限公司",
            "LWN3" to "浙江锂威能源科技有限公司",
            "GFC1" to "惠州赣锋锂电科技有限公司",
            "EVPS" to "安徽利维能动力电池有限公司",
            "LSJY" to "天津力神聚元新能源科技有限公司",
            "EVE1" to "惠州亿纬锂能股份有限公司",
            "BAKB" to "郑州比克电池有限公司",
            "6FC1" to "惠州赣锋锂电科技有限公司"
        )

        private val BATTERY_MODEL: Map<String, String> = mapOf(
            "EVPS_C" to "ITR26/70-50E (R6)",
            "LSJY_T08" to "SP1260110SW",
            "LSJY_S93" to "SP526578SZ",
            "LSJY_T07" to "SP126280SX",
            "LSJY_T03" to "SP786288SF",
            "LSJY_T04" to "SP995662SF",
            "EVE1_038" to "136079GS3",
            "EVE1_028" to "1260B0CL",
            "EVE1_037" to "126280GS3",
            "EVE1_021" to "786288GS",
            "EVE1_022" to "995662GS",
            "EVE1_041" to "A54270GS",
            "ATLD_HHK" to "506578B",
            "6FC1_6P1" to "486578S",
            "LWN2_AH2" to "506578",
            "LWN2_AF7" to "C16280BA",
            "LWN2_AE9" to "606072A",
            "LWN3_AH8" to "5351B4",
            "LWN3_GGD" to "5351B4",
            "BAKB_045M" to "B21700CB-45M",
        )

        private const val DATE_YEAR_TABLE = "ABCDEFGHJKLMNPRSTVWXY123456789"
        private const val DATE_MONTH_TABLE = "123456789ABC"
        private const val DATE_DAY_TABLE = "123456789ABCDEFGHJKLMNPRSTVWXY0"

        private val LWN_REGEX = Regex("^LWN[23]([A-Z])([A-Z])([A-Z0-9]{3})-[A-Z0-9]([A-Z0-9]{3})[0-9]{5}[A-Z0-9]{2}[HL]$")
        private val BAKB_REGEX = Regex("^BAKB([A-Z])([A-Z])([A-Z0-9]{3})-([A-Z0-9]{4})[0-9]{7}$")

        private fun daysInMonth(year: Int, month: Int): Int = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
            else -> 0
        }

        /**
         * 生产日期码（GB/T 45565-2025 附录 A）：
         * - 年份：30 年循环，A=2020，跳过 I/O/Q/U/Z，后接 1-9（2041-2049）；
         * - 月份：1-9 / A=10 / B=11 / C=12；
         * - 日期：1-9 / A-Y（跳过 I/O/Q/U/Z）=10-30 / 0=31，并校验当月实际天数与闰年。
         * 无法解析时返回「-」。
         */
        private fun parseProductionDate(dateCode: String): String {
            val dc = dateCode.replace(Regex("\\s+"), "").uppercase()
            if (dc.length != 3) return "-"
            val yearIdx = DATE_YEAR_TABLE.indexOf(dc[0])
            val monthIdx = DATE_MONTH_TABLE.indexOf(dc[1])
            val dayIdx = DATE_DAY_TABLE.indexOf(dc[2])
            if (yearIdx < 0 || monthIdx < 0 || dayIdx < 0) return "-"
            val year = 2020 + yearIdx
            val month = monthIdx + 1
            val day = dayIdx + 1
            if (day > daysInMonth(year, month)) return "-"
            return "$year/${month.toString().padStart(2, '0')}/${day.toString().padStart(2, '0')}"
        }

        /** LSJY：优先按空格/连字符切分从第 5 段起取 2-3 位字母数字码；否则回退至官网连字符后提取逻辑。 */
        private fun lsjyModel(code: String, compact: String): String {
            val parts = code.split(Regex("[\\s-]+"))
            for (i in 4 until parts.size) {
                val part = parts[i]
                if (part.length in 2..3 && part.all { it.isLetterOrDigit() }) return part.uppercase()
            }
            val hyphenIndex = compact.indexOf('-')
            if (compact.length >= 15 && hyphenIndex > 0) {
                val afterHyphen = compact.substring(hyphenIndex + 1)
                val match = Regex("^[\\d\\s]*([A-Z0-9]{2,3})", RegexOption.IGNORE_CASE).find(afterHyphen)
                if (match != null) return match.groupValues[1].uppercase()
            }
            return ""
        }

        /** EVE1：优先按空格/连字符切分从第 5 段起取 3 位纯数字码；否则回退至官网连字符后前 3 位数字逻辑。 */
        private fun eve1Model(code: String, compact: String): String {
            val parts = code.split(Regex("[\\s-]+"))
            for (i in 4 until parts.size) {
                val part = parts[i]
                if (part.length == 3 && part.all { it.isDigit() }) return part
            }
            val hyphenIndex = compact.indexOf('-')
            if (compact.length >= 14 && hyphenIndex > 0) {
                val afterHyphen = compact.substring(hyphenIndex + 1)
                val match = Regex("^(\\d{3})").find(afterHyphen)
                if (match != null) return match.groupValues[1]
            }
            return ""
        }

        private fun parseLWNCode(upperCompact: String, mfc: String, manufacturer: String): BatteryCodeInfo {
            val match = LWN_REGEX.matchEntire(upperCompact)
                ?: return BatteryCodeInfo(manufacturer, "暂未确定", "-")
            val dateCode = match.groupValues[3]
            val modelCode = match.groupValues[4]
            val model = BATTERY_MODEL["${mfc}_$modelCode"] ?: "暂未确定"
            return BatteryCodeInfo(manufacturer, model, parseProductionDate(dateCode))
        }

        private fun parseBAKBCode(upperCompact: String, manufacturer: String): BatteryCodeInfo {
            val match = BAKB_REGEX.matchEntire(upperCompact)
                ?: return BatteryCodeInfo(manufacturer, "暂未确定", "-")
            val dateCode = match.groupValues[3]
            val modelCode = match.groupValues[4]
            val model = BATTERY_MODEL["BAKB_$modelCode"] ?: modelCode
            return BatteryCodeInfo(manufacturer, model, parseProductionDate(dateCode))
        }

        /**
         * 解析电池编码。对齐官方 BatteryCodeParser.parseBatteryCode：
         * 取前 4 位为厂商码，按厂商分派取出型号码与生产日期码，再查表得型号名。
         * 查不到的型号码原样返回；厂商码不认识时打「未知厂商(XXXX)」，不猜。
         */
        fun parseBatteryCode(code: String): BatteryCodeInfo {
            val compact = code.replace(Regex("\\s+"), "")
            if (compact.length < 4) return BatteryCodeInfo("-", "-", "-")
            val mfc = compact.substring(0, 4).uppercase()
            val manufacturer = BATTERY_MANUFACTURER[mfc] ?: ("未知厂商($mfc)")
            when (mfc) {
                "LWN2", "LWN3" -> return parseLWNCode(compact.uppercase(), mfc, manufacturer)
                "BAKB" -> return parseBAKBCode(compact.uppercase(), manufacturer)
                "GFC1" -> return BatteryCodeInfo(manufacturer, "暂未确定", "-")
            }
            val dateCode = if (compact.length >= 9) compact.substring(6, 9) else ""
            val modelCode: String = when (mfc) {
                "ATLD" -> if (compact.length >= 14) compact.substring(11, 14).uppercase() else ""
                "EVPS" -> if (compact.length >= 11) compact[10].toString().uppercase() else ""
                "6FC1" -> if (compact.length >= 13) compact.substring(10, 13).uppercase() else ""
                "LSJY" -> lsjyModel(code, compact)
                "EVE1" -> eve1Model(code, compact)
                else -> ""
            }
            val model = BATTERY_MODEL["${mfc}_$modelCode"] ?: (if (modelCode.isEmpty()) "-" else modelCode)
            return BatteryCodeInfo(manufacturer, model, parseProductionDate(dateCode))
        }

        private val FAULT_NAME: Map<Int, String> = mapOf(
            0x9D to "放电高温保护", 0x9F to "充电高温保护",
            0xA0 to "放电过流保护", 0xA1 to "充电过流保护",
            0xA2 to "欠压保护", 0xA3 to "过压保护",
            0xA6 to "短路保护", 0xA7 to "采样断线",
            0xA9 to "充电MOS失效", 0xAA to "放电MOS失效",
            0xAC to "压差失衡故障", 0xAD to "过压禁用故障", 0xAE to "温度"
        )

        private val DISCONNECT_TYPE: Map<Int, String> = mapOf(
            0x01 to "电压线断", 0x02 to "温度线断", 0x03 to "电流采样线断"
        )
    }

    // ===================== 解封装与解帧 =====================

    class VendorSysexUnwrapper(initialMode: TransportMode = TransportMode.CH9347) {

        /** 一条非业务数据控制帧（CH9347 非 0x00 如 0x55/0x2A；KTKUPT 的 0x00 初始化应答）。 */
        class Ctrl(val type: Int, val payload: ByteArray) {
            fun hex(): String = PbProtocol.hex(payload, 0, payload.size)
        }

        private var mode: TransportMode = initialMode
        private val raw = ByteAccumulator()
        private val probe = ByteAccumulator()
        private val body = ByteAccumulator()
        private var state = 0      // 0=普通 1=探测厂商头 2=第4字节 3=第5字节 4=收数据 5=等F7
        private var headIdx = 0
        private var frameType = 0
        private var needLen = 0
        private var packed = 0
        private val tmp = IntArray(3)

        fun feed(b: ByteArray, off: Int, len: Int, out: MutableList<ByteArray>) {
            feed(b, off, len, out, null)
        }

        fun feed(
            b: ByteArray,
            off: Int,
            len: Int,
            out: MutableList<ByteArray>,
            ctrl: MutableList<Ctrl>?
        ) {
            for (i in 0 until len) {
                val v = b[off + i].toInt() and 0xFF
                when (state) {
                    0 -> {
                        if (v == 0xF0) {
                            probe.reset()
                            probe.write(v)
                            headIdx = 1
                            state = 1
                        } else {
                            raw.write(v)
                        }
                    }

                    1 -> {
                        // 逐字节比对 F0 00 22 21（前 4 字节，后续 2 字节按 mode 解析）
                        if (v == (PbProtocol.VENDOR_HEAD[headIdx] and 0xFF)) {
                            probe.write(v)
                            headIdx++
                            if (headIdx == 4) state = 2
                        } else {
                            val pr = probe.toByteArray()
                            raw.write(pr, 0, pr.size)
                            if (v == 0xF0) {
                                probe.reset()
                                probe.write(v)
                                headIdx = 1
                            } else {
                                raw.write(v)
                                probe.reset()
                                state = 0
                            }
                        }
                    }

                    2 -> {
                        if (v == 0xF0) {
                            probe.reset()
                            probe.write(v)
                            headIdx = 1
                            state = 1
                        } else if (v == 0xF7) {
                            probe.reset()
                            state = 0
                        } else if (mode == TransportMode.CH9347) {
                            frameType = v and 0x7F
                            state = 3
                        } else {
                            needLen = v and 0x7F
                            state = 3
                        }
                    }

                    3 -> {
                        if (v == 0xF0) {
                            probe.reset()
                            probe.write(v)
                            headIdx = 1
                            state = 1
                        } else if (v == 0xF7) {
                            probe.reset()
                            state = 0
                        } else {
                            if (mode == TransportMode.CH9347) {
                                needLen = v and 0x7F
                            } else {
                                frameType = v and 0x7F
                            }
                            body.reset()
                            packed = 0
                            state = if (needLen == 0) 5 else 4
                        }
                    }

                    4 -> {
                        if (v == 0xF0) {
                            // 异常：没等到 F7 就来了新帧头，丢弃当前帧重来
                            state = 1
                            probe.reset()
                            probe.write(v)
                            headIdx = 1
                            body.reset()
                            packed = 0
                        } else if (v == 0xF7) {
                            finishSysEx(ctrl)
                            body.reset()
                            probe.reset()
                            packed = 0
                            state = 0
                        } else if (mode == TransportMode.CH9347) {
                            if (frameType == 0x00) {
                                // CH9347 协议帧：7 位打包 [aLo, hi, bLo]
                                tmp[packed++] = v and 0x7F
                                if (packed == 3) {
                                    val a = tmp[0]
                                    val hi = tmp[1] and 0x03
                                    val bb = tmp[2]
                                    if (body.size < needLen) body.write(a or ((hi and 1) shl 7))
                                    if (body.size < needLen) body.write(bb or (((hi shr 1) and 1) shl 7))
                                    packed = 0
                                }
                            } else {
                                // 控制帧：明文 7 位值，不打包
                                if (body.size < needLen) body.write(v and 0x7F)
                            }
                        } else {
                            // KTKUPT：7 位打包 [hi, aLo, bLo]
                            tmp[packed++] = v and 0x7F
                            if (packed == 3) {
                                val hi = tmp[0]
                                val aLo = tmp[1]
                                val bLo = tmp[2]
                                if (body.size < needLen) body.write(aLo or ((hi and 0x10) shl 3))
                                if (body.size < needLen) body.write(bLo or ((hi and 0x04) shl 5))
                                packed = 0
                            }
                        }
                    }

                    5 -> {
                        if (v == 0xF7) {
                            finishSysEx(ctrl)
                            body.reset()
                            probe.reset()
                            state = 0
                        } else if (v == 0xF0) {
                            probe.reset()
                            probe.write(v)
                            headIdx = 1
                            body.reset()
                            packed = 0
                            state = 1
                        } else {
                            body.reset()
                            probe.reset()
                            state = 0
                        }
                    }

                    else -> state = 0
                }
            }
            drain(out)
        }

        private fun finishSysEx(ctrl: MutableList<Ctrl>?) {
            val done = body.toByteArray()
            when (mode) {
                TransportMode.CH9347 -> {
                    if (frameType == 0x00) {
                        raw.write(done, 0, done.size)
                    } else if (ctrl != null) {
                        ctrl.add(Ctrl(frameType, done))
                    }
                }
                TransportMode.KTKUPT -> {
                    if (frameType == PbProtocol.KTKUPT_CMD_INIT) {
                        if (ctrl != null) ctrl.add(Ctrl(frameType, done))
                    } else {
                        raw.write(done, 0, done.size)
                    }
                }
            }
        }

        /** 把当前累积的净协议字节整体取出来。 */
        fun drain(out: MutableList<ByteArray>) {
            if (raw.size > 0) {
                out.add(raw.toByteArray())
                raw.reset()
            }
        }

        fun reset(newMode: TransportMode = this.mode) {
            mode = newMode
            state = 0; headIdx = 0; frameType = 0; needLen = 0; packed = 0
            raw.reset(); probe.reset(); body.reset()
        }
    }

    // ===================== 流式解帧 =====================

    /** 一帧解析结果；保留 crcValid 标记供会话层按 CrcPolicy 决定放行或拒收。 */
    class Frame(val cmd: Int, val data: ByteArray, val crcValid: Boolean = true) {
        fun dataLen(): Int = data.size
    }

    /**
     * 流式帧解析器。设备回来的数据是连续字节流，一包可能含半帧或多帧，
     * 所以按字节喂进来，拼出完整帧再交出去。
     */
    class Parser {
        companion object {
            const val MAX_FRAME_BODY_SIZE = 512
        }

        private val buf = ByteAccumulator()
        private var inFrame = false
        private var escaped = false

        /** 喂一批字节，能解出的帧都塞进 out。 */
        fun feed(raw: ByteArray, off: Int, len: Int, out: MutableList<Frame>) {
            for (i in 0 until len) {
                val v = raw[off + i].toInt() and 0xFF
                if (!inFrame) {
                    if (v == PbProtocol.HEAD) {
                        inFrame = true
                        escaped = false
                        buf.reset()
                    }
                    continue
                }
                if (escaped) {
                    escaped = false
                    if (buf.size >= MAX_FRAME_BODY_SIZE) {
                        reset()
                    } else {
                        buf.write(v)
                    }
                    continue
                }
                if (v == PbProtocol.HEAD) {
                    // 未转义的新帧头：丢弃残缺上一帧并立即重同步，防止丢 TAIL 连毁两帧。
                    buf.reset()
                    escaped = false
                    continue
                }
                if (v == PbProtocol.ESC) {
                    escaped = true
                    continue
                }
                if (v == PbProtocol.TAIL) {
                    inFrame = false
                    val f = decode(buf.toByteArray())
                    if (f != null) out.add(f)
                    buf.reset()
                    continue
                }
                if (buf.size >= MAX_FRAME_BODY_SIZE) {
                    reset()
                    continue
                }
                buf.write(v)
            }
        }

        fun reset() {
            inFrame = false
            escaped = false
            buf.reset()
        }
        /** CRC 校验失败累计次数与最后一次失败的命令码，供排障判断。 */
        var crcFailCount = 0
            private set
        var lastCrcFailCmd = -1
            private set

        /** 已解转义的帧体 → 帧对象。 */
        @Suppress("UNUSED_PARAMETER")
        private fun decode(body: ByteArray): Frame? {
            // 最短：地址 + 命令 + 长度 + CRC 两字节
            if (body.size < 5) return null
            val cmd = body[1].toInt() and 0xFF
            val dlen = body[2].toInt() and 0xFF
            if (body.size < 3 + dlen + 2) return null
            val crcCalc = PbProtocol.crc16ccitt(body, 0, 3 + dlen, 0)
            val crcGot = (body[3 + dlen].toInt() and 0xFF) or ((body[4 + dlen].toInt() and 0xFF) shl 8)
            val crcValid = crcCalc == crcGot
            // Parser 只做帧结构与 CRC 校验标记，保留原始帧以便排障和兼容不同设备；
            // 是否放行或丢弃坏帧由上层 ProtocolSession 的 CrcPolicy 显式决定。
            if (!crcValid) {
                crcFailCount++
                lastCrcFailCmd = cmd
            }
            val data = ByteArray(dlen)
            body.copyInto(data, destinationOffset = 0, startIndex = 3, endIndex = 3 + dlen)
            return Frame(cmd, data, crcValid = crcValid)
        }
    }



    // ===================== 解析结果对象 =====================

    /** 0x50 固定信息。 */
    data class FixedInfo(
        val hwVersion: Int = 0,
        val bootVersion: Int = 0,
        val appVersion: Int = 0,
        val cellParallel: Int = 0,
        val cellSeries: Int = 0,
        val singleCellCapacity: Int = 0,
        val productId: Int = 0,
    ) {
        fun hwText(): String = ver(hwVersion)
        fun bootText(): String = ver(bootVersion)
        fun appText(): String = ver(appVersion)

        companion object {
            fun parse(d: ByteArray): FixedInfo = FixedInfo(
                hwVersion = u16(d, 0),
                bootVersion = u16(d, 2),
                appVersion = u16(d, 6),
                cellParallel = if (d.size > 10) d[10].toInt() and 0xFF else 0,
                cellSeries = if (d.size > 11) d[11].toInt() and 0xFF else 0,
                singleCellCapacity = u16(d, 12),
                productId = u16(d, 14),
            )

            private fun ver(v: Int): String = "V" + ((v shr 8) and 0xFF) + "." + (v and 0xFF)
        }
    }

    /** 0x51 动态信息。 */
    data class DynamicInfo(
        val current: Int = 0,          // mA，正充负放
        val voltage: Int = 0,          // mV
        val cellMaxTemp: Int = 0,      // ℃（已转有符号）
        val cellMinTemp: Int = 0,
        val mosMaxTemp: Int = 0,
        val lastFaultCode: Int = 0,
        val faultCount: Int = 0,
        val soc: Int = 0,
        val soh: Int = 0,
        val fullChargeCapacity: Int = 0,   // mAh
        val remainingCapacity: Int = 0,    // mAh
        val cycleCount: Int = 0,
    ) {
        fun currentText(): String = when {
            current > 10 -> "$current mA（充电）"
            current < -10 -> "$current mA（放电）"
            else -> "$current mA（静置）"
        }

        fun voltageText(): String = "${voltage / 1000}.${(voltage % 1000).toString().padStart(3, '0')} V"

        companion object {
            fun parse(d: ByteArray): DynamicInfo = DynamicInfo(
                current = i32(d, 0),
                voltage = u16(d, 4),
                cellMaxTemp = if (d.size > 6) s8(d[6]) else 0,
                cellMinTemp = if (d.size > 7) s8(d[7]) else 0,
                mosMaxTemp = if (d.size > 8) s8(d[8]) else 0,
                lastFaultCode = if (d.size > 9) d[9].toInt() and 0xFF else 0,
                faultCount = u16(d, 10),
                soc = if (d.size > 12) d[12].toInt() and 0xFF else 0,
                soh = if (d.size > 13) d[13].toInt() and 0xFF else 0,
                fullChargeCapacity = u16(d, 14),
                remainingCapacity = u16(d, 16),
                cycleCount = u16(d, 18),
            )
        }
    }

    // ===================== 异常记录（0x58） =====================

    /**
     * 一条异常记录。字节布局对照官方 inline.js 的 detectQueryFaultRecords：
     *
     *   payload[0..3]  时间戳，u32 小端，单位秒
     *   payload[4..6]  未使用
     *   payload[7]     故障码 —— 第 8 个字节，不是第 1 个
     *   payload[8..]   该故障类型的现场数据，按故障码分派解析
     *
     * 官方要求 dataLen >= 8 才计入一条；不足视为读完，不算错误。
     */
    class FaultRecord(val payload: ByteArray) {

        /** 时间戳（秒）。 */
        val timeSec: Long get() = if (payload.size >= 4) u32(payload, 0) else 0L

        /** 故障码，取自 payload[7]。 */
        val faultCode: Int get() = if (payload.size >= 8) payload[7].toInt() and 0xFF else 0

        /** 中文故障名。 */
        val name: String get() = faultName(faultCode)

        /** 严重度 4 严重 / 3 高 / 2 中 / 1 低。 */
        val severity: Int get() = faultSeverity(faultCode)

        /** 严重度文字，对齐官网四级。 */
        val severityText: String get() = when (severity) {
            4 -> "严重"
            3 -> "高"
            2 -> "中"
            else -> "低"
        }

        /** 时间文本；时间戳读不出时打「—」，不编造。 */
        val timeText: String get() = if (timeSec <= 0) "—" else formatTime(timeSec)

        /** 现场数据解析文本。 */
        val detail: String get() = parseDetail(faultCode, payload)

        companion object {
            /** dataLen < 8 返回 null，表示列表读完，而非出错。 */
            fun tryParse(payload: ByteArray): FaultRecord? =
                if (payload.size >= 8) FaultRecord(payload) else null
        }
    }
}

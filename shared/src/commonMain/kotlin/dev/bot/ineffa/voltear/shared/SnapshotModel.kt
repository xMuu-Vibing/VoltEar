package dev.bot.ineffa.voltear.shared

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 一次连接的数据快照。全部字段均提供安全默认值，便于兼容旧数据与部分读取场景。
 */
data class ConnectionSnapshot(
    val connectionId: Long = 0L,
    val connectedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val modelLabel: String = "",
    val productId: Int = 0,
    val appVersion: String = "",
    val hwVersion: String = "",
    val bootVersion: String = "",
    val productionCode: String = "",
    val deviceTime: String = "",
    val productionTime: String = "",
    val remainingCapacity: Int = 0,
    val fullChargeCapacity: Int = 0,
    val lastFaultCode: Int = 0,
    val cellSeries: Int = 0,
    val cellParallel: Int = 0,
    val singleCellCapacity: Int = 0,
    val voltageMv: Int = 0,
    val currentMa: Int = 0,
    val soc: Int = 0,
    val soh: Int = 0,
    val cellMaxTemp: Int = 0,
    val cellMinTemp: Int = 0,
    val mosMaxTemp: Int = 0,
    val cycleCount: Int = 0,
    val faultCount: Int = 0,
    val cellsMv: List<Int> = emptyList(),
    val batteryCodes: List<String> = emptyList(),
    val batteryParsed: List<String> = emptyList(),
    val faultLines: List<String> = emptyList(),
) {
    fun summary(): String {
        val sb = StringBuilder()
        sb.append("设备: ").append(modelLabel.ifEmpty { "未读取" })
        if (productId != 0) sb.append(" (").append(formatProductIdHex(productId)).append(")")
        sb.append(" / APP ").append(appVersion.ifEmpty { "—" })
        sb.append('\n')
        if (voltageMv > 0) {
            sb.append("电压 ").append(formatVoltageV(voltageMv)).append(" V")
            sb.append(" · 电流 ").append(currentMa).append(" mA")
            sb.append(" · SOC ").append(soc).append('%')
            sb.append(" · SOH ").append(soh).append('%')
            sb.append('\n')
            sb.append("温度 电芯 ").append(cellMinTemp).append('~').append(cellMaxTemp).append("℃")
            sb.append(" · MOS ").append(mosMaxTemp).append("℃")
            sb.append(" · 循环 ").append(cycleCount).append(" 次")
            sb.append(" · 故障 ").append(faultCount).append(" 次")
        } else {
            sb.append("电压 未获取 · 电流 未获取 · SOC 未获取 · SOH 未获取")
            sb.append('\n')
            sb.append("温度 未获取 · 循环 未获取 · 故障 未获取")
        }
        if (cellsMv.isNotEmpty()) {
            sb.append("\n电芯电压: ").append(cellsMv.joinToString(" / ") { "$it mV" })
        }
        return sb.toString()
    }

    fun toMarkdown(): String {
        val sb = StringBuilder()
        sb.append("# VoltEar 连接快照\n\n")
        val timeText = if (connectedAt > 0L) SnapshotCodec.formatTimestamp(connectedAt) else "未获取"
        sb.append("- 时间：").append(timeText).append("\n\n")
        appendMarkdownBody(sb, sectionPrefix = "##")
        return sb.toString()
    }

    fun toJsonString(pretty: Boolean = true): String = SnapshotCodec.encodeOne(this, pretty)

    internal fun appendMarkdownBody(sb: StringBuilder, sectionPrefix: String) {
        val model = modelLabel.ifEmpty { "未获取" }
        val pid = if (productId != 0) "（${formatProductIdHex(productId)}）" else ""
        sb.append("- 设备：").append(model).append(pid).append('\n')
        if (appVersion.isNotEmpty() || hwVersion.isNotEmpty() || bootVersion.isNotEmpty()) {
            sb.append("- 固件：APP ").append(appVersion.ifEmpty { "未获取" })
            if (hwVersion.isNotEmpty()) sb.append(" / 硬件 ").append(hwVersion)
            if (bootVersion.isNotEmpty()) sb.append(" / BOOT ").append(bootVersion)
            sb.append('\n')
        }
        if (cellSeries > 0 || cellParallel > 0) {
            sb.append("- 电芯：").append(cellSeries).append(" 串 ").append(cellParallel).append(" 并")
            if (singleCellCapacity > 0) {
                sb.append("，单芯 ").append(singleCellCapacity).append(" mAh")
            }
            sb.append('\n')
        }
        if (productionCode.isNotEmpty()) {
            sb.append("- 生产编码：").append(productionCode).append('\n')
        }
        if (deviceTime.isNotEmpty()) {
            sb.append("- 设备时间：").append(deviceTime).append('\n')
        }
        if (productionTime.isNotEmpty()) {
            sb.append("- 生产时间：").append(productionTime).append('\n')
        }

        val hasDynamic = voltageMv > 0
        if (hasDynamic) {
            sb.append("- 电压：").append(formatVoltageV(voltageMv)).append(" V\n")
            val curDir = when {
                currentMa > 10 -> "（充电）"
                currentMa < -10 -> "（放电）"
                else -> ""
            }
            sb.append("- 电流：").append(currentMa).append(" mA").append(curDir).append('\n')
            sb.append("- SOC：").append(soc).append("% ／ SOH：").append(soh).append("%\n")
            if (remainingCapacity > 0 || fullChargeCapacity > 0) {
                val rem = if (remainingCapacity > 0) "$remainingCapacity mAh" else "未获取"
                val full = if (fullChargeCapacity > 0) "$fullChargeCapacity mAh" else "未获取"
                sb.append("- 容量：").append(rem).append(" ／ ").append(full).append('\n')
            }
            sb.append("- 温度：电芯 ").append(cellMinTemp).append('~').append(cellMaxTemp)
                .append("℃，MOS ").append(mosMaxTemp).append("℃\n")
            sb.append("- 循环：").append(cycleCount).append(" 次 ／ 故障：").append(faultCount)
                .append(" 次\n")
        } else {
            sb.append("- 电压：未获取\n")
            sb.append("- 电流：未获取\n")
            sb.append("- SOC：未获取 ／ SOH：未获取\n")
            sb.append("- 温度：未获取\n")
            sb.append("- 循环：未获取 ／ 故障：未获取\n")
        }

        if (cellsMv.isNotEmpty()) {
            sb.append('\n').append(sectionPrefix).append(" 电芯电压\n\n")
            cellsMv.forEachIndexed { index, mv ->
                sb.append("- 电芯 ").append(index + 1).append("：").append(mv).append(" mV\n")
            }
        }

        if (batteryCodes.isNotEmpty()) {
            sb.append('\n').append(sectionPrefix).append(" 电池编码\n\n")
            batteryCodes.forEachIndexed { index, code ->
                sb.append("- ").append(code).append('\n')
                val parsed = batteryParsed.getOrNull(index)
                if (!parsed.isNullOrEmpty()) {
                    val parts = parsed.split(" / ").map { it.trim() }
                    if (parts.size == 3) {
                        sb.append("  - 厂商：").append(parts[0]).append('\n')
                        sb.append("  - 型号：").append(parts[1]).append('\n')
                        sb.append("  - 生产日期：").append(parts[2]).append('\n')
                    } else {
                        sb.append("  - 解析：").append(parsed.trim()).append('\n')
                    }
                }
            }
        }

        sb.append('\n').append(sectionPrefix).append(" 异常记录\n\n")
        when {
            faultLines.isNotEmpty() -> faultLines.forEach { sb.append("- ").append(it).append('\n') }
            faultCount > 0 -> sb.append("_未获取（设备报告 ").append(faultCount)
                .append(" 条，本次未取回明细）_\n")
            hasDynamic -> sb.append("_无_\n")
            else -> sb.append("_未获取_\n")
        }
    }
}

/** Pure Kotlin JSON codec and formatting helpers for [ConnectionSnapshot]. */
object SnapshotCodec {
    fun encodeList(items: List<ConnectionSnapshot>, pretty: Boolean = false): String {
        val sb = StringBuilder()
        sb.append('[')
        if (items.isNotEmpty()) {
            if (pretty) sb.append('\n')
            items.forEachIndexed { index, snapshot ->
                if (pretty) sb.append("  ")
                appendSnapshotJson(sb, snapshot, pretty, baseIndent = if (pretty) "  " else "")
                if (index < items.lastIndex) sb.append(',')
                if (pretty) sb.append('\n')
            }
        }
        sb.append(']')
        return sb.toString()
    }

    fun encodeOne(snapshot: ConnectionSnapshot, pretty: Boolean = true): String {
        val sb = StringBuilder()
        appendSnapshotJson(sb, snapshot, pretty, baseIndent = "")
        return sb.toString()
    }

    fun decodeList(json: String?): List<ConnectionSnapshot> {
        if (json.isNullOrBlank()) return emptyList()
        return FaultTolerantJsonReader(json).readSnapshotArray()
    }

    fun formatTimestamp(epochMs: Long): String {
        if (epochMs <= 0L) return "时间未知"
        val dt = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault())
        return "${dt.year.toString().padStart(4, '0')}/" +
            "${(dt.month.ordinal + 1).toString().padStart(2, '0')}/" +
            "${dt.day.toString().padStart(2, '0')} " +
            "${dt.hour.toString().padStart(2, '0')}:" +
            "${dt.minute.toString().padStart(2, '0')}:" +
            dt.second.toString().padStart(2, '0')
    }

    fun formatFileStamp(epochMs: Long): String {
        if (epochMs <= 0L) return "00000000-000000"
        val dt = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault())
        return "${dt.year.toString().padStart(4, '0')}" +
            "${(dt.month.ordinal + 1).toString().padStart(2, '0')}" +
            "${dt.day.toString().padStart(2, '0')}-" +
            "${dt.hour.toString().padStart(2, '0')}" +
            "${dt.minute.toString().padStart(2, '0')}" +
            dt.second.toString().padStart(2, '0')
    }

    fun exportAllText(items: List<ConnectionSnapshot>): String {
        if (items.isEmpty()) return "(暂无历史快照)"
        val sb = StringBuilder()
        items.forEachIndexed { index, snapshot ->
            sb.append("--- 快照 ").append(index + 1).append(" ---\n")
            sb.append(snapshot.summary()).append('\n')
            if (snapshot.batteryCodes.isNotEmpty()) {
                sb.append("电池编码: ").append(snapshot.batteryCodes.joinToString(" | ")).append('\n')
            }
            if (snapshot.batteryParsed.isNotEmpty()) {
                sb.append("编码解析: ").append(snapshot.batteryParsed.joinToString(" | ")).append('\n')
            }
            if (snapshot.faultLines.isNotEmpty()) {
                sb.append("异常记录: ").append(snapshot.faultLines.joinToString(" ; ")).append('\n')
            }
            sb.append('\n')
        }
        return sb.toString()
    }

    fun exportAllMarkdown(items: List<ConnectionSnapshot>): String {
        val sb = StringBuilder()
        sb.append("# VoltEar 历史快照\n\n")
        sb.append("- 导出时间：").append(formatTimestamp(Clock.System.now().toEpochMilliseconds())).append('\n')
        sb.append("- 记录数：").append(items.size).append("\n\n")
        if (items.isEmpty()) {
            sb.append("_暂无历史快照。插上设备、等一轮数据查询结束后会自动记录一条。_\n")
            return sb.toString()
        }
        items.forEachIndexed { index, snapshot ->
            sb.append("---\n\n")
            sb.append("## ").append(index + 1).append(". ")
                .append(if (snapshot.connectedAt > 0L) formatTimestamp(snapshot.connectedAt) else "未获取")
                .append("\n\n")
            snapshot.appendMarkdownBody(sb, sectionPrefix = "###")
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun appendSnapshotJson(
        sb: StringBuilder,
        s: ConnectionSnapshot,
        pretty: Boolean,
        baseIndent: String,
    ) {
        val fieldIndent = if (pretty) "$baseIndent  " else ""
        val sep = if (pretty) ": " else ":"
        val nl = if (pretty) "\n" else ""
        sb.append('{').append(nl)
        var first = true
        fun fieldPrefix(name: String) {
            if (!first) sb.append(',').append(nl)
            first = false
            sb.append(fieldIndent)
            appendJsonString(sb, name)
            sb.append(sep)
        }
        fun longField(name: String, value: Long) {
            fieldPrefix(name)
            sb.append(value)
        }
        fun intField(name: String, value: Int) {
            fieldPrefix(name)
            sb.append(value)
        }
        fun stringField(name: String, value: String) {
            fieldPrefix(name)
            appendJsonString(sb, value)
        }
        fun intListField(name: String, values: List<Int>) {
            fieldPrefix(name)
            sb.append('[')
            values.forEachIndexed { i, v ->
                if (i > 0) sb.append(if (pretty) ", " else ",")
                sb.append(v)
            }
            sb.append(']')
        }
        fun stringListField(name: String, values: List<String>) {
            fieldPrefix(name)
            sb.append('[')
            values.forEachIndexed { i, v ->
                if (i > 0) sb.append(if (pretty) ", " else ",")
                appendJsonString(sb, v)
            }
            sb.append(']')
        }

        longField("connectionId", s.connectionId)
        longField("connectedAt", s.connectedAt)
        longField("updatedAt", s.updatedAt)
        stringField("modelLabel", s.modelLabel)
        intField("productId", s.productId)
        stringField("appVersion", s.appVersion)
        stringField("hwVersion", s.hwVersion)
        stringField("bootVersion", s.bootVersion)
        stringField("productionCode", s.productionCode)
        stringField("deviceTime", s.deviceTime)
        stringField("productionTime", s.productionTime)
        intField("remainingCapacity", s.remainingCapacity)
        intField("fullChargeCapacity", s.fullChargeCapacity)
        intField("lastFaultCode", s.lastFaultCode)
        intField("cellSeries", s.cellSeries)
        intField("cellParallel", s.cellParallel)
        intField("singleCellCapacity", s.singleCellCapacity)
        intField("voltageMv", s.voltageMv)
        intField("currentMa", s.currentMa)
        intField("soc", s.soc)
        intField("soh", s.soh)
        intField("cellMaxTemp", s.cellMaxTemp)
        intField("cellMinTemp", s.cellMinTemp)
        intField("mosMaxTemp", s.mosMaxTemp)
        intField("cycleCount", s.cycleCount)
        intField("faultCount", s.faultCount)
        intListField("cellsMv", s.cellsMv)
        stringListField("batteryCodes", s.batteryCodes)
        stringListField("batteryParsed", s.batteryParsed)
        stringListField("faultLines", s.faultLines)

        sb.append(nl).append(baseIndent).append('}')
    }

    private fun appendJsonString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append("\\u")
                    sb.append(ch.code.toString(16).uppercase().padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }
}

/** Snapshot store backed by [PlatformServices], serialized via [Mutex]. */
class SnapshotRepository(
    private val platform: PlatformServices,
    private val maxItems: Int = 500,
) {
    private val mutex = Mutex()
    private val items = ArrayList<ConnectionSnapshot>()

    @Volatile
    private var cached: List<ConnectionSnapshot> = emptyList()

    suspend fun load(): List<ConnectionSnapshot> = mutex.withLock {
        val decoded = SnapshotCodec.decodeList(platform.loadSnapshotsJson())
        val limit = maxItems.coerceAtLeast(0)
        items.clear()
        items.addAll(if (decoded.size > limit) decoded.take(limit) else decoded)
        cached = items.toList()
        cached
    }

    suspend fun save(snapshot: ConnectionSnapshot): Result<List<ConnectionSnapshot>> = mutex.withLock {
        val limit = maxItems.coerceAtLeast(0)
        val candidate = ArrayList(items)
        val idx = candidate.indexOfFirst { it.connectionId == snapshot.connectionId }
        if (idx >= 0) {
            candidate[idx] = snapshot
        } else if (limit > 0) {
            candidate.add(0, snapshot)
            while (candidate.size > limit) candidate.removeAt(candidate.lastIndex)
        }
        persistLocked(candidate)
    }

    suspend fun delete(connectionId: Long): Result<List<ConnectionSnapshot>> = mutex.withLock {
        val idx = items.indexOfFirst { it.connectionId == connectionId }
        if (idx < 0) return@withLock Result.success(cached)
        val candidate = ArrayList(items)
        candidate.removeAt(idx)
        persistLocked(candidate)
    }

    suspend fun deleteMany(ids: Set<Long>): Result<List<ConnectionSnapshot>> = mutex.withLock {
        if (ids.isEmpty()) return@withLock Result.success(cached)
        val candidate = ArrayList(items)
        val before = candidate.size
        candidate.removeAll { it.connectionId in ids }
        if (candidate.size == before) return@withLock Result.success(cached)
        persistLocked(candidate)
    }

    suspend fun clear(): Result<List<ConnectionSnapshot>> = mutex.withLock {
        persistLocked(emptyList())
    }

    fun current(): List<ConnectionSnapshot> = cached

    private suspend fun persistLocked(candidate: List<ConnectionSnapshot>): Result<List<ConnectionSnapshot>> {
        val encoded = try {
            SnapshotCodec.encodeList(candidate, pretty = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return Result.failure(e)
        }
        val writeResult = try {
            platform.saveSnapshotsJson(encoded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
        if (writeResult.isFailure) {
            return Result.failure(
                writeResult.exceptionOrNull() ?: IllegalStateException("快照持久化失败"),
            )
        }
        items.clear()
        items.addAll(candidate)
        cached = items.toList()
        return Result.success(cached)
    }
}

internal fun formatClockTime(epochMs: Long): String {
    val dt = Instant.fromEpochMilliseconds(epochMs).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${dt.hour.toString().padStart(2, '0')}:" +
        "${dt.minute.toString().padStart(2, '0')}:" +
        dt.second.toString().padStart(2, '0')
}

private fun formatVoltageV(mv: Int): String {
    val neg = mv < 0
    val absMv = if (mv == Int.MIN_VALUE) 2147483648L else abs(mv.toLong())
    val whole = absMv / 1000L
    val frac = (absMv % 1000L).toString().padStart(3, '0')
    return if (neg) "-$whole.$frac" else "$whole.$frac"
}

private fun formatProductIdHex(pid: Int): String =
    "0x" + (pid and 0xFFFF).toString(16).uppercase().padStart(4, '0')

private class JsonParseException(message: String) : RuntimeException(message)

private sealed interface JsonValue {
    data object Null : JsonValue
    data class Bool(val value: Boolean) : JsonValue
    data class Number(val raw: String) : JsonValue
    data class Str(val value: String) : JsonValue
    data class Arr(val items: List<JsonValue>) : JsonValue
    data class Obj(val fields: Map<String, JsonValue>) : JsonValue
}

private class FaultTolerantJsonReader(private val input: String) {
    private var pos = 0

    fun readSnapshotArray(): List<ConnectionSnapshot> {
        skipWhitespace()
        if (pos >= input.length || input[pos] != '[') return emptyList()
        pos++
        val result = ArrayList<ConnectionSnapshot>()
        while (pos < input.length) {
            skipWhitespace()
            if (pos >= input.length) break
            val ch = input[pos]
            if (ch == ']') {
                pos++
                break
            }
            if (ch == ',') {
                pos++
                continue
            }
            val elemStart = pos
            try {
                if (ch == '{') {
                    val obj = parseObject(depth = 1)
                    toSnapshot(obj)?.let(result::add)
                } else {
                    // Skip valid non-object elements (e.g. null, numbers, strings, arrays).
                    parseValue(depth = 1)
                }
            } catch (_: JsonParseException) {
                recoverToNextElement(elemStart)
                if (pos <= elemStart) pos = elemStart + 1
            }
        }
        return result
    }

    private fun toSnapshot(obj: JsonValue.Obj): ConnectionSnapshot? {
        val fields = obj.fields
        val cid = fields.longOrDefault("connectionId", 0L)
        if (cid == 0L) return null
        return ConnectionSnapshot(
            connectionId = cid,
            connectedAt = fields.longOrDefault("connectedAt", cid),
            updatedAt = fields.longOrDefault("updatedAt", cid),
            modelLabel = fields.stringOrDefault("modelLabel", ""),
            productId = fields.intOrDefault("productId", 0),
            appVersion = fields.stringOrDefault("appVersion", ""),
            hwVersion = fields.stringOrDefault("hwVersion", ""),
            bootVersion = fields.stringOrDefault("bootVersion", ""),
            productionCode = fields.stringOrDefault("productionCode", ""),
            deviceTime = fields.stringOrDefault("deviceTime", ""),
            productionTime = fields.stringOrDefault("productionTime", ""),
            remainingCapacity = fields.intOrDefault("remainingCapacity", 0),
            fullChargeCapacity = fields.intOrDefault("fullChargeCapacity", 0),
            lastFaultCode = fields.intOrDefault("lastFaultCode", 0),
            cellSeries = fields.intOrDefault("cellSeries", 0),
            cellParallel = fields.intOrDefault("cellParallel", 0),
            singleCellCapacity = fields.intOrDefault("singleCellCapacity", 0),
            voltageMv = fields.intOrDefault("voltageMv", 0),
            currentMa = fields.intOrDefault("currentMa", 0),
            soc = fields.intOrDefault("soc", 0),
            soh = fields.intOrDefault("soh", 0),
            cellMaxTemp = fields.intOrDefault("cellMaxTemp", 0),
            cellMinTemp = fields.intOrDefault("cellMinTemp", 0),
            mosMaxTemp = fields.intOrDefault("mosMaxTemp", 0),
            cycleCount = fields.intOrDefault("cycleCount", 0),
            faultCount = fields.intOrDefault("faultCount", 0),
            cellsMv = fields.intList("cellsMv"),
            batteryCodes = fields.stringList("batteryCodes"),
            batteryParsed = fields.stringList("batteryParsed"),
            faultLines = fields.stringList("faultLines"),
        )
    }

    private fun Map<String, JsonValue>.longOrDefault(key: String, default: Long): Long {
        val value = this[key] ?: return default
        return when (value) {
            is JsonValue.Number -> value.raw.toLongOrNull() ?: value.raw.toDoubleOrNull()?.toLong() ?: default
            is JsonValue.Str -> value.value.toLongOrNull() ?: default
            else -> default
        }
    }

    private fun Map<String, JsonValue>.intOrDefault(key: String, default: Int): Int {
        val value = this[key] ?: return default
        return when (value) {
            is JsonValue.Number -> value.raw.toIntOrNull() ?: value.raw.toDoubleOrNull()?.toInt() ?: default
            is JsonValue.Str -> value.value.toIntOrNull() ?: default
            else -> default
        }
    }

    private fun Map<String, JsonValue>.stringOrDefault(key: String, default: String): String {
        val value = this[key] ?: return default
        return when (value) {
            is JsonValue.Str -> value.value
            JsonValue.Null -> default
            else -> default
        }
    }

    private fun Map<String, JsonValue>.stringList(key: String): List<String> {
        val arr = this[key] as? JsonValue.Arr ?: return emptyList()
        val out = ArrayList<String>(arr.items.size)
        for (item in arr.items) {
            if (item is JsonValue.Str && item.value.isNotEmpty()) out.add(item.value)
        }
        return out
    }

    private fun Map<String, JsonValue>.intList(key: String): List<Int> {
        val arr = this[key] as? JsonValue.Arr ?: return emptyList()
        val out = ArrayList<Int>(arr.items.size)
        for (item in arr.items) {
            val n = when (item) {
                is JsonValue.Number -> item.raw.toIntOrNull() ?: item.raw.toDoubleOrNull()?.toInt()
                else -> null
            }
            if (n != null && n >= 0) out.add(n)
        }
        return out
    }

    private fun parseValue(depth: Int): JsonValue {
        if (depth > MAX_DEPTH) throw JsonParseException("Max nesting depth exceeded")
        skipWhitespace()
        if (pos >= input.length) throw JsonParseException("Unexpected end of input")
        return when (input[pos]) {
            '{' -> parseObject(depth)
            '[' -> parseArray(depth)
            '"' -> JsonValue.Str(parseString())
            't' -> parseLiteral("true", JsonValue.Bool(true))
            'f' -> parseLiteral("false", JsonValue.Bool(false))
            'n' -> parseLiteral("null", JsonValue.Null)
            '-', in '0'..'9' -> parseNumber()
            else -> throw JsonParseException("Unexpected token '${input[pos]}' at $pos")
        }
    }

    private fun parseObject(depth: Int): JsonValue.Obj {
        if (depth > MAX_DEPTH) throw JsonParseException("Max nesting depth exceeded")
        expect('{')
        val fields = LinkedHashMap<String, JsonValue>()
        skipWhitespace()
        if (pos < input.length && input[pos] == '}') {
            pos++
            return JsonValue.Obj(fields)
        }
        while (pos < input.length) {
            skipWhitespace()
            if (pos >= input.length || input[pos] != '"') {
                throw JsonParseException("Expected object key at $pos")
            }
            val key = parseString()
            skipWhitespace()
            expect(':')
            val value = parseValue(depth + 1)
            fields[key] = value
            skipWhitespace()
            if (pos >= input.length) throw JsonParseException("Unterminated object")
            when (input[pos]) {
                ',' -> {
                    pos++
                    skipWhitespace()
                    if (pos >= input.length || input[pos] == '}') {
                        throw JsonParseException("Trailing comma in object")
                    }
                }
                '}' -> {
                    pos++
                    return JsonValue.Obj(fields)
                }
                else -> throw JsonParseException("Expected ',' or '}' in object at $pos")
            }
        }
        throw JsonParseException("Unterminated object")
    }

    private fun parseArray(depth: Int): JsonValue.Arr {
        if (depth > MAX_DEPTH) throw JsonParseException("Max nesting depth exceeded")
        expect('[')
        val items = ArrayList<JsonValue>()
        skipWhitespace()
        if (pos < input.length && input[pos] == ']') {
            pos++
            return JsonValue.Arr(items)
        }
        while (pos < input.length) {
            items.add(parseValue(depth + 1))
            skipWhitespace()
            if (pos >= input.length) throw JsonParseException("Unterminated array")
            when (input[pos]) {
                ',' -> {
                    pos++
                    skipWhitespace()
                    if (pos >= input.length || input[pos] == ']') {
                        throw JsonParseException("Trailing comma in array")
                    }
                }
                ']' -> {
                    pos++
                    return JsonValue.Arr(items)
                }
                else -> throw JsonParseException("Expected ',' or ']' in array at $pos")
            }
        }
        throw JsonParseException("Unterminated array")
    }

    private fun parseString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= input.length) throw JsonParseException("Unterminated escape")
                    when (val esc = input[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) throw JsonParseException("Incomplete unicode escape")
                            val code = parseHex4(pos)
                            pos += 4
                            sb.append(code.toChar())
                        }
                        else -> throw JsonParseException("Invalid escape '\\$esc'")
                    }
                }
                else -> {
                    if (ch.code < 0x20) throw JsonParseException("Unescaped control char")
                    sb.append(ch)
                }
            }
        }
        throw JsonParseException("Unterminated string")
    }

    private fun parseHex4(start: Int): Int {
        var value = 0
        for (i in 0 until 4) {
            val ch = input[start + i]
            val digit = when (ch) {
                in '0'..'9' -> ch - '0'
                in 'a'..'f' -> ch - 'a' + 10
                in 'A'..'F' -> ch - 'A' + 10
                else -> throw JsonParseException("Invalid unicode hex '$ch'")
            }
            value = (value shl 4) or digit
        }
        return value
    }

    private fun parseLiteral(literal: String, value: JsonValue): JsonValue {
        if (!input.startsWith(literal, pos)) {
            throw JsonParseException("Expected '$literal' at $pos")
        }
        pos += literal.length
        return value
    }

    private fun parseNumber(): JsonValue.Number {
        val start = pos
        if (input[pos] == '-') pos++
        if (pos >= input.length) throw JsonParseException("Invalid number")
        if (input[pos] == '0') {
            pos++
        } else if (input[pos] in '1'..'9') {
            while (pos < input.length && input[pos] in '0'..'9') pos++
        } else {
            throw JsonParseException("Invalid number")
        }
        if (pos < input.length && input[pos] == '.') {
            pos++
            if (pos >= input.length || input[pos] !in '0'..'9') throw JsonParseException("Invalid fraction")
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
            pos++
            if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
            if (pos >= input.length || input[pos] !in '0'..'9') throw JsonParseException("Invalid exponent")
            while (pos < input.length && input[pos] in '0'..'9') pos++
        }
        return JsonValue.Number(input.substring(start, pos))
    }

    private fun recoverToNextElement(elemStart: Int) {
        var i = elemStart
        var inString = false
        var escaped = false
        var braceDepth = 0
        var bracketDepth = 0
        val startedWithObject = elemStart < input.length && input[elemStart] == '{'

        while (i < input.length) {
            val ch = input[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                i++
                continue
            }
            when (ch) {
                '"' -> inString = true
                '{' -> braceDepth++
                '}' -> {
                    if (braceDepth > 0) braceDepth--
                    if (startedWithObject && braceDepth == 0) {
                        pos = i + 1
                        return
                    }
                }
                '[' -> bracketDepth++
                ']' -> {
                    if (bracketDepth == 0 && braceDepth == 0) {
                        pos = i
                        return
                    }
                    if (bracketDepth > 0) bracketDepth--
                }
                ',' -> {
                    if (braceDepth == 0 && bracketDepth == 0) {
                        pos = i + 1
                        return
                    }
                }
            }
            i++
        }

        // Fallback when braces or quotes are unbalanced: jump to the next ", {" boundary.
        var scan = elemStart + 1
        while (scan < input.length) {
            if (input[scan] == ',') {
                var next = scan + 1
                while (next < input.length && isJsonWhitespace(input[next])) next++
                if (next < input.length && input[next] == '{') {
                    pos = scan + 1
                    return
                }
            }
            scan++
        }
        pos = input.length
    }

    private fun expect(expected: Char) {
        if (pos >= input.length || input[pos] != expected) {
            throw JsonParseException("Expected '$expected' at $pos")
        }
        pos++
    }

    private fun skipWhitespace() {
        while (pos < input.length && isJsonWhitespace(input[pos])) pos++
    }

    private fun isJsonWhitespace(ch: Char): Boolean =
        ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n'

    private companion object {
        const val MAX_DEPTH = 64
    }
}

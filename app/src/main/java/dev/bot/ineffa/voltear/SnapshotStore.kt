package dev.bot.ineffa.voltear

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 最近 N 次连接的数据快照。
 *
 * 设计取舍（为什么是 SharedPreferences + JSON 而不是 Room）：
 * 只有 10 条、单表、无查询需求，Room 要引注解处理器+建表+编译期代码生成，
 * 收益为零；SharedPreferences 存一段 JSON 字符串足够，且天然支持"字段缺失"容错。
 *
 * 不限条数（成本要求），但留一个硬上限防 SharedPreferences 被撑爆：
 * 单条 JSON 约 600 字节，MAX_ITEMS 条约 300KB，仍在 SharedPreferences 的安全范围内。
 * 超过上限才从最旧一条开始丢。
 */
object SnapshotStore {

    /** 存储层硬上限，不是业务上的「只留 N 条」。超出才丢最旧的。 */
    const val MAX = 500
    private const val PREF = "voltear_snapshots"
    private const val KEY = "items"

    /** 最新在最前。 */
    private val items = mutableListOf<ConnectionSnapshot>()
    private var loaded = false

    /** 展示用列表。items 本身就是「新的在前」，直接给快照即可。 */
    fun all(): List<ConnectionSnapshot> {
        ensureLoaded()
        return items.toList()
    }

    /** 删单条。按 connectionId 定位；找不到就什么都不做，不抛异常。 */
    fun delete(ctx: Context?, connectionId: Long) {
        ensureLoaded()
        val idx = items.indexOfFirst { it.connectionId == connectionId }
        if (idx < 0) return
        items.removeAt(idx)
        persist(ctx)
    }

    /**
     * 批量删。一次落盘，不按条反复写 SharedPreferences。
     * ids 里对不上现有记录的项直接忽略。
     */
    fun deleteMany(ctx: Context?, ids: Set<Long>) {
        ensureLoaded()
        if (ids.isEmpty()) return
        val before = items.size
        items.removeAll { ids.contains(it.connectionId) }
        if (items.size != before) persist(ctx)
    }

    /** ctx 允许为空：拿不到 Context 时只清内存态，不影响界面。 */
    fun clear(ctx: Context?) {
        ensureLoaded()
        items.clear()
        persist(ctx)
    }

    /**
     * 落一条快照。同一个 connectionId 视为同一次连接 —— 已存在则原地替换，
     * 不新增。这样下拉刷新不会把同一次连接刷成好几条。
     */
    fun save(ctx: Context?, snap: ConnectionSnapshot) {
        ensureLoaded()
        val idx = items.indexOfFirst { it.connectionId == snap.connectionId }
        if (idx >= 0) {
            items[idx] = snap
        } else {
            items.add(0, snap)
            while (items.size > MAX) items.removeAt(items.size - 1)
        }
        persist(ctx)
    }

    fun toJson(): String {
        ensureLoaded()
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        return arr.toString()
    }

    /**
     * 同一份数据渲染成 Markdown。
     * 定位：JSON 是给程序读的，Markdown 是给人读的 —— 两者内容等价，壳不同。
     */
    fun toMarkdown(): String {
        val list = all()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.append("# VoltEar 历史快照\n\n")
        sb.append("- 导出时间：").append(fmt.format(Date())).append("\n")
        sb.append("- 记录数：").append(list.size).append("\n\n")
        if (list.isEmpty()) {
            sb.append("_暂无历史快照。插上设备、等一轮数据查询结束后会自动记录一条。_\n")
            return sb.toString()
        }
        list.forEachIndexed { i, s ->
            sb.append("---\n\n")
            sb.append("## ").append(i + 1).append(". ")
                .append(fmt.format(Date(s.connectedAt))).append("\n\n")

            // 基本情况
            val model = if (s.modelLabel.isEmpty()) "未读取" else s.modelLabel
            val pid = if (s.productId != 0) "（0x" + String.format("%04X", s.productId) + "）" else ""
            sb.append("- 设备：").append(model).append(pid).append("\n")
            if (s.appVersion.isNotEmpty() || s.hwVersion.isNotEmpty()) {
                sb.append("- 固件：APP ").append(if (s.appVersion.isEmpty()) "—" else s.appVersion)
                if (s.hwVersion.isNotEmpty()) sb.append(" / 硬件 ").append(s.hwVersion)
                sb.append("\n")
            }
            if (s.cellSeries > 0 || s.cellParallel > 0) {
                sb.append("- 电芯：" ).append(s.cellSeries).append(" 串 ")
                    .append(s.cellParallel).append(" 并")
                if (s.singleCellCapacity > 0) {
                    sb.append("，单芯 ").append(s.singleCellCapacity).append(" mAh")
                }
                sb.append("\n")
            }

            // 实时指标
            sb.append("- 电压：").append(String.format("%.3f", s.voltageMv / 1000.0)).append(" V\n")
            val curDir = when {
                s.currentMa > 10 -> "（充电）"
                s.currentMa < -10 -> "（放电）"
                else -> ""
            }
            sb.append("- 电流：").append(s.currentMa).append(" mA").append(curDir).append("\n")
            sb.append("- SOC：").append(s.soc).append("% ／ SOH：").append(s.soh).append("%\n")
            sb.append("- 温度：电芯 ").append(s.cellMinTemp).append("~").append(s.cellMaxTemp)
                .append("℃，MOS ").append(s.mosMaxTemp).append("℃\n")
            sb.append("- 循环：").append(s.cycleCount).append(" 次 ／ 故障：")
                .append(s.faultCount).append(" 次\n")

            // 电芯电压
            if (s.cellsMv.isNotEmpty()) {
                sb.append("\n### 电芯电压\n\n")
                s.cellsMv.forEachIndexed { ci, mv ->
                    sb.append("- 电芯 ").append(ci + 1).append("：").append(mv).append(" mV\n")
                }
            }

            // 电池编码
            if (s.batteryCodes.isNotEmpty()) {
                sb.append("\n### 电池编码\n\n")
                s.batteryCodes.forEachIndexed { bi, code ->
                    sb.append("- `").append(code).append("`\n")
                    val parsed = s.batteryParsed.getOrNull(bi)
                    if (!parsed.isNullOrEmpty()) {
                        // 上游 format 固定为「厂商 / 型号 / 生产日期」三段，用 / 分隔。
                        // 拆出三段就分别标注；拆不开（如解析失败全为 -）就原样附一行，不硬拗。
                        val parts = parsed.split(" / ").map { it.trim() }
                        if (parts.size == 3) {
                            sb.append("  - 厂商：").append(parts[0]).append("\n")
                            sb.append("  - 型号：").append(parts[1]).append("\n")
                            sb.append("  - 生产日期：").append(parts[2]).append("\n")
                        } else {
                            sb.append("  - 解析：").append(parsed.trim()).append("\n")
                        }
                    }
                }
            }

            // 异常记录
            sb.append("\n### 异常记录\n\n")
            if (s.faultLines.isEmpty()) {
                sb.append("_无_\n")
            } else {
                s.faultLines.forEach { sb.append("- ").append(it).append("\n") }
            }
            sb.append("\n")
        }
        return sb.toString()
    }

    /** 供日志导出用：一段可读的快照概要。 */
    fun dumpForExport(): String {
        val list = all()
        if (list.isEmpty()) return "(暂无历史快照)"
        val sb = StringBuilder()
        list.forEachIndexed { i, s ->
            sb.append("--- 快照 ").append(i + 1).append(" ---\n")
            sb.append(s.summary()).append("\n")
            if (s.batteryCodes.isNotEmpty()) {
                sb.append("电池编码: ").append(s.batteryCodes.joinToString(" | ")).append("\n")
            }
            if (s.batteryParsed.isNotEmpty()) {
                sb.append("编码解析: ").append(s.batteryParsed.joinToString(" | ")).append("\n")
            }
            if (s.faultLines.isNotEmpty()) {
                sb.append("异常记录: ").append(s.faultLines.joinToString(" ; ")).append("\n")
            }
            sb.append("\n")
        }
        return sb.toString()
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        // 没有 ctx 时无法读取，留给第一次 save/all 由调用方提供 ctx 的场景；
        // 这里只在内存里工作，persist/clear 才真正落盘。
    }

    /** 启动时由 MainActivity 调一次，把磁盘上的读回内存。 */
    fun load(ctx: Context?) {
        items.clear()
        loaded = true
        val c = ctx ?: return
        val raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null) ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue      // 坏数据跳过该条，不整块崩
                val s = ConnectionSnapshot.fromJson(o) ?: continue
                items.add(s)
            }
            // 防御：磁盘上若被写坏成超过 MAX 条，截断
            while (items.size > MAX) items.removeAt(items.size - 1)
        } catch (e: Exception) {
            // 整段 JSON 都坏掉：清空内存，不抛异常影响启动
            items.clear()
        }
    }

    private fun persist(ctx: Context?) {
        val c = ctx ?: return
        try {
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putString(KEY, toJson()).apply()
        } catch (e: Exception) {
            // 序列化失败不影响内存态与界面展示
        }
    }
}

/**
 * 一次连接的数据快照。全部字段都给了安全默认值 ——
 * 老版本数据、读取失败的部分字段、手工构造的残缺数据都必须能读回来不崩。
 */
data class ConnectionSnapshot(
    /** 一次连接的唯一标识：会话建立时的毫秒时间戳。 */
    val connectionId: Long = 0L,
    val connectedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val modelLabel: String = "",
    val productId: Int = 0,
    val appVersion: String = "",
    val hwVersion: String = "",
    /** BOOT 版本，来自 0x50 的 bootVersion 字段（v3.34.29 补录）。 */
    val bootVersion: String = "",
    /** 生产编码原文（0x54），v3.34.29 补录。 */
    val productionCode: String = "",
    /** 设备时间（0x55 解出的可读时间串），v3.34.29 补录。 */
    val deviceTime: String = "",
    /** 生产时间（0x59 解出的可读时间串），v3.34.29 补录。 */
    val productionTime: String = "",
    /** 剩余容量 mAh（0x51），v3.34.29 补录。 */
    val remainingCapacity: Int = 0,
    /** 满充容量 mAh（0x51），v3.34.29 补录。 */
    val fullChargeCapacity: Int = 0,
    /** 最后一次故障码（0x51），v3.34.29 补录。0 表示无故障记录。 */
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
        sb.append("设备: ").append(if (modelLabel.isEmpty()) "未读取" else modelLabel)
        if (productId != 0) sb.append(" (0x").append(String.format("%04X", productId)).append(")")
        sb.append(" / APP ").append(if (appVersion.isEmpty()) "—" else appVersion)
        sb.append("\n")
        sb.append("电压 ").append(String.format("%.3f", voltageMv / 1000.0)).append(" V")
        sb.append(" · 电流 ").append(currentMa).append(" mA")
        sb.append(" · SOC ").append(soc).append("%")
        sb.append(" · SOH ").append(soh).append("%")
        sb.append("\n")
        sb.append("温度 电芯 ").append(cellMinTemp).append("~").append(cellMaxTemp).append("℃")
        sb.append(" · MOS ").append(mosMaxTemp).append("℃")
        sb.append(" · 循环 ").append(cycleCount).append(" 次")
        sb.append(" · 故障 ").append(faultCount).append(" 次")
        if (cellsMv.isNotEmpty()) {
            sb.append("\n电芯电压: ").append(cellsMv.joinToString(" / ") { it.toString() + " mV" })
        }
        return sb.toString()
    }

    /** 单条渲染成 Markdown。历史页每条记录各带一份，按条分享。 */
    fun toMarkdown(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.append("# VoltEar 连接快照\n\n")

        // 字段缺失时写「未获取」，不留空白也不写 null 或 0 —— 假数据比空着更容易误导。
        // 判据：connectedAt <= 0 说明这条记录连时间都没落下来，动态信息同理看 voltageMv。
        val timeText = if (connectedAt > 0) fmt.format(Date(connectedAt)) else "未获取"
        sb.append("- 时间：").append(timeText).append("\n\n")

        val model = if (modelLabel.isEmpty()) "未获取" else modelLabel
        val pid = if (productId != 0) "（0x" + String.format("%04X", productId) + "）" else ""
        sb.append("- 设备：").append(model).append(pid).append("\n")
        if (appVersion.isNotEmpty() || hwVersion.isNotEmpty()) {
            sb.append("- 固件：APP ").append(if (appVersion.isEmpty()) "未获取" else appVersion)
            if (hwVersion.isNotEmpty()) sb.append(" / 硬件 ").append(hwVersion)
            sb.append("\n")
        }
        if (cellSeries > 0 || cellParallel > 0) {
            sb.append("- 电芯：").append(cellSeries).append(" 串 ").append(cellParallel).append(" 并")
            if (singleCellCapacity > 0) sb.append("，单芯 ").append(singleCellCapacity).append(" mAh")
            sb.append("\n")
        }

        // 0x51 动态信息是否读到，用电压值判：设备工作时电压不可能为 0。
        val hasDynamic = voltageMv > 0
        if (hasDynamic) {
            sb.append("- 电压：").append(String.format("%.3f", voltageMv / 1000.0)).append(" V\n")
            val curDir = when {
                currentMa > 10 -> "（充电）"
                currentMa < -10 -> "（放电）"
                else -> ""
            }
            sb.append("- 电流：").append(currentMa).append(" mA").append(curDir).append("\n")
            sb.append("- SOC：").append(soc).append("% ／ SOH：").append(soh).append("%\n")
            sb.append("- 温度：电芯 ").append(cellMinTemp).append("~").append(cellMaxTemp)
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
            sb.append("\n## 电芯电压\n\n")
            cellsMv.forEachIndexed { ci, mv ->
                sb.append("- 电芯 ").append(ci + 1).append("：").append(mv).append(" mV\n")
            }
        }

        if (batteryCodes.isNotEmpty()) {
            sb.append("\n## 电池编码\n\n")
            batteryCodes.forEachIndexed { bi, code ->
                sb.append("- ").append(code).append("\n")
                val parsed = batteryParsed.getOrNull(bi)
                if (!parsed.isNullOrEmpty()) {
                    val parts = parsed.split(" / ").map { it.trim() }
                    if (parts.size == 3) {
                        sb.append("  - 厂商：").append(parts[0]).append("\n")
                        sb.append("  - 型号：").append(parts[1]).append("\n")
                        sb.append("  - 生产日期：").append(parts[2]).append("\n")
                    } else {
                        sb.append("  - 解析：").append(parsed.trim()).append("\n")
                    }
                }
            }
        }

        sb.append("\n## 异常记录\n\n")
        if (faultLines.isNotEmpty()) {
            faultLines.forEach { sb.append("- ").append(it).append("\n") }
        } else if (faultCount > 0) {
            sb.append("_未获取（设备报告 ").append(faultCount).append(" 条，本次未取回明细）_\n")
        } else if (hasDynamic) {
            sb.append("_无_\n")
        } else {
            sb.append("_未获取_\n")
        }
        return sb.toString()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("connectionId", connectionId)
        put("connectedAt", connectedAt)
        put("updatedAt", updatedAt)
        put("modelLabel", modelLabel)
        put("productId", productId)
        put("appVersion", appVersion)
        put("hwVersion", hwVersion)
        put("bootVersion", bootVersion)
        put("productionCode", productionCode)
        put("deviceTime", deviceTime)
        put("productionTime", productionTime)
        put("remainingCapacity", remainingCapacity)
        put("fullChargeCapacity", fullChargeCapacity)
        put("lastFaultCode", lastFaultCode)
        put("cellSeries", cellSeries)
        put("cellParallel", cellParallel)
        put("singleCellCapacity", singleCellCapacity)
        put("voltageMv", voltageMv)
        put("currentMa", currentMa)
        put("soc", soc)
        put("soh", soh)
        put("cellMaxTemp", cellMaxTemp)
        put("cellMinTemp", cellMinTemp)
        put("mosMaxTemp", mosMaxTemp)
        put("cycleCount", cycleCount)
        put("faultCount", faultCount)
        put("cellsMv", JSONArray().also { a -> cellsMv.forEach { a.put(it) } })
        put("batteryCodes", JSONArray().also { a -> batteryCodes.forEach { a.put(it) } })
        put("batteryParsed", JSONArray().also { a -> batteryParsed.forEach { a.put(it) } })
        put("faultLines", JSONArray().also { a -> faultLines.forEach { a.put(it) } })
    }

    companion object {
        private fun strArr(o: JSONObject, k: String): List<String> {
            val a = o.optJSONArray(k) ?: return emptyList()
            val out = ArrayList<String>(a.length())
            for (i in 0 until a.length()) {
                val v = a.optString(i, "")
                if (v.isNotEmpty()) out.add(v)      // 空串与 null 一律跳过，不外抛
            }
            return out
        }

        private fun intArr(o: JSONObject, k: String): List<Int> {
            val a = o.optJSONArray(k) ?: return emptyList()
            val out = ArrayList<Int>(a.length())
            for (i in 0 until a.length()) {
                val v = a.optInt(i, -1)
                if (v >= 0) out.add(v)
            }
            return out
        }

        /** 返回 null 表示这条数据不可用（比如完全没有 connectionId），调用方跳过它。 */
        fun fromJson(o: JSONObject): ConnectionSnapshot? {
            val cid = o.optLong("connectionId", 0L)
            if (cid == 0L) return null
            return ConnectionSnapshot(
                connectionId = cid,
                connectedAt = o.optLong("connectedAt", cid),
                updatedAt = o.optLong("updatedAt", cid),
                modelLabel = o.optString("modelLabel", ""),
                productId = o.optInt("productId", 0),
                appVersion = o.optString("appVersion", ""),
                hwVersion = o.optString("hwVersion", ""),
                bootVersion = o.optString("bootVersion", ""),
                productionCode = o.optString("productionCode", ""),
                deviceTime = o.optString("deviceTime", ""),
                productionTime = o.optString("productionTime", ""),
                remainingCapacity = o.optInt("remainingCapacity", 0),
                fullChargeCapacity = o.optInt("fullChargeCapacity", 0),
                lastFaultCode = o.optInt("lastFaultCode", 0),
                cellSeries = o.optInt("cellSeries", 0),
                cellParallel = o.optInt("cellParallel", 0),
                singleCellCapacity = o.optInt("singleCellCapacity", 0),
                voltageMv = o.optInt("voltageMv", 0),
                currentMa = o.optInt("currentMa", 0),
                soc = o.optInt("soc", 0),
                soh = o.optInt("soh", 0),
                cellMaxTemp = o.optInt("cellMaxTemp", 0),
                cellMinTemp = o.optInt("cellMinTemp", 0),
                mosMaxTemp = o.optInt("mosMaxTemp", 0),
                cycleCount = o.optInt("cycleCount", 0),
                faultCount = o.optInt("faultCount", 0),
                cellsMv = intArr(o, "cellsMv"),
                batteryCodes = strArr(o, "batteryCodes"),
                batteryParsed = strArr(o, "batteryParsed"),
                faultLines = strArr(o, "faultLines"),
            )
        }
    }
}
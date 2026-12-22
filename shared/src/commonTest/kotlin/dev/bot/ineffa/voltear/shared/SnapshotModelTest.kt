package dev.bot.ineffa.voltear.shared

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class InMemoryPlatformServices(initialJson: String? = null) : PlatformServices {
    var storedJson: String? = initialJson
    var saveCount: Int = 0
    var failNextSave: Throwable? = null

    override suspend fun loadSnapshotsJson(): String? = storedJson

    override suspend fun saveSnapshotsJson(json: String): Result<Unit> {
        failNextSave?.let { error ->
            return Result.failure(error)
        }
        storedJson = json
        saveCount++
        return Result.success(Unit)
    }
}

class SnapshotModelTest {

    private fun fullSnapshot(id: Long = 1700000000000L): ConnectionSnapshot = ConnectionSnapshot(
        connectionId = id,
        connectedAt = id,
        updatedAt = id + 5_000L,
        modelLabel = "LPB200-JD · 酷态科 CP25 电能块（自带线）",
        productId = 0x2121,
        appVersion = "V2.14",
        hwVersion = "V1.03",
        bootVersion = "V1.01",
        productionCode = "PROD\"A\\B\nC\tD\u0007",
        deviceTime = "2026/12/22 10:00:00",
        productionTime = "2025/06/01 08:30:00",
        remainingCapacity = 12345,
        fullChargeCapacity = 19800,
        lastFaultCode = 0xA3,
        cellSeries = 4,
        cellParallel = 1,
        singleCellCapacity = 5000,
        voltageMv = 15680,
        currentMa = -2500,
        soc = 68,
        soh = 99,
        cellMaxTemp = 31,
        cellMinTemp = 28,
        mosMaxTemp = 36,
        cycleCount = 42,
        faultCount = 1,
        cellsMv = listOf(3910, 3920, 3925, 3925),
        batteryCodes = listOf("EVPS00F6A0C12345"),
        batteryParsed = listOf("安徽利维能动力电池有限公司 / ITR26/70-50E (R6) / 2025/06/10"),
        faultLines = listOf("2026/12/20 09:00:00 过压保护 电芯电压 4300 mV"),
    )

    @Test
    fun jsonRoundTripPreservesAllFieldsAndEscapes() {
        val original = fullSnapshot()
        val compact = SnapshotCodec.encodeList(listOf(original), pretty = false)
        assertEquals(listOf(original), SnapshotCodec.decodeList(compact))

        val pretty = original.toJsonString(pretty = true)
        assertTrue(pretty.contains("\n  \"connectionId\": "))
        assertEquals(listOf(original), SnapshotCodec.decodeList("[$pretty]"))
    }

    @Test
    fun unicodeAndSpecialEscapesDecodeCorrectly() {
        val json = """
            [
              {
                "connectionId": 42,
                "modelLabel": "\u4E2D\u6587 \"quoted\" \\path\\ \nline2\r\t\b\f\/",
                "batteryCodes": ["CODE\u002D1", ""]
              }
            ]
        """.trimIndent()
        val decoded = SnapshotCodec.decodeList(json)
        assertEquals(1, decoded.size)
        val snap = decoded.single()
        assertEquals(42L, snap.connectionId)
        assertEquals(42L, snap.connectedAt)
        assertEquals(42L, snap.updatedAt)
        assertEquals("中文 \"quoted\" \\path\\ \nline2\r\t\b\u000C/", snap.modelLabel)
        assertEquals(listOf("CODE-1"), snap.batteryCodes)
    }

    @Test
    fun corruptedObjectsUnknownFieldsAndBadElementsAreSkippedSafely() {
        val json = """
            [
              {"connectionId": 1, "modelLabel": "First", "unknownObj": {"brace": "}],", "arr": [1, true, null]}},
              {"connectionId": 2, "broken": },
              "not-an-object",
              null,
              123,
              {"modelLabel": "MissingId"},
              {"connectionId": 0, "modelLabel": "ZeroId"},
              {"connectionId": 3, "modelLabel": "unterminated},
              {"connectionId": 4, "modelLabel": "Last", "voltageMv": 14800}
            ]
        """.trimIndent()
        val decoded = SnapshotCodec.decodeList(json)
        assertEquals(listOf(1L, 4L), decoded.map { it.connectionId })
        assertEquals("First", decoded[0].modelLabel)
        assertEquals("Last", decoded[1].modelLabel)
        assertEquals(14800, decoded[1].voltageMv)

        assertTrue(SnapshotCodec.decodeList(null).isEmpty())
        assertTrue(SnapshotCodec.decodeList("   ").isEmpty())
        assertTrue(SnapshotCodec.decodeList("{not-an-array}").isEmpty())
    }

    @Test
    fun markdownSingleAndAllHandleCompleteAndMissingFields() {
        val fullMd = fullSnapshot().toMarkdown()
        assertTrue(fullMd.contains("# VoltEar 连接快照"))
        assertTrue(fullMd.contains("0x2121"))
        assertTrue(fullMd.contains("15.680 V"))
        assertTrue(fullMd.contains("-2500 mA（放电）"))
        assertTrue(fullMd.contains("- 电芯 1：3910 mV"))
        assertTrue(fullMd.contains("  - 厂商：安徽利维能动力电池有限公司"))
        assertTrue(fullMd.contains("  - 型号：ITR26/70-50E (R6)"))
        assertTrue(fullMd.contains("  - 生产日期：2025/06/10"))
        assertTrue(fullMd.contains("过压保护 电芯电压 4300 mV"))

        val emptyMd = ConnectionSnapshot(connectionId = 99L).toMarkdown()
        assertTrue(emptyMd.contains("- 时间：未获取"))
        assertTrue(emptyMd.contains("- 设备：未获取"))
        assertTrue(emptyMd.contains("- 电压：未获取"))
        assertTrue(emptyMd.contains("- 电流：未获取"))
        assertTrue(emptyMd.contains("- SOC：未获取 ／ SOH：未获取"))
        assertTrue(emptyMd.contains("- 温度：未获取"))
        assertTrue(emptyMd.contains("- 循环：未获取 ／ 故障：未获取"))
        assertTrue(emptyMd.contains("_未获取_"))
        assertFalse(emptyMd.contains("0.000 V"))
        assertFalse(emptyMd.contains("0%"))

        val partialFaultMd = ConnectionSnapshot(
            connectionId = 100L,
            voltageMv = 12000,
            faultCount = 3,
        ).toMarkdown()
        assertTrue(partialFaultMd.contains("未获取（设备报告 3 条，本次未取回明细）"))

        val allMd = SnapshotCodec.exportAllMarkdown(listOf(fullSnapshot(1L), ConnectionSnapshot(connectionId = 2L)))
        assertTrue(allMd.contains("# VoltEar 历史快照"))
        assertTrue(allMd.contains("- 记录数：2"))
        assertTrue(allMd.contains("## 1. "))
        assertTrue(allMd.contains("## 2. 未获取"))
        assertTrue(SnapshotCodec.exportAllMarkdown(emptyList()).contains("暂无历史快照"))
        assertEquals("(暂无历史快照)", SnapshotCodec.exportAllText(emptyList()))
    }

    @Test
    fun timestampFormattingUsesFallbackForNonPositiveEpoch() {
        assertEquals("时间未知", SnapshotCodec.formatTimestamp(0L))
        assertEquals("时间未知", SnapshotCodec.formatTimestamp(-100L))
        val ts = SnapshotCodec.formatTimestamp(1700000000000L)
        assertTrue(Regex("""\d{4}/\d{2}/\d{2} \d{2}:\d{2}:\d{2}""").matches(ts))
        val stamp = SnapshotCodec.formatFileStamp(1700000000000L)
        assertTrue(Regex("""\d{8}-\d{6}""").matches(stamp))
    }

    @Test
    fun repositoryUpdatesInPlaceAndTrimsOldest() = runTest {
        val fake = InMemoryPlatformServices()
        val repo = SnapshotRepository(fake, maxItems = 3)

        repo.save(ConnectionSnapshot(connectionId = 10L, modelLabel = "First", voltageMv = 12000))
        repo.save(ConnectionSnapshot(connectionId = 20L, modelLabel = "Second", voltageMv = 13000))
        assertEquals(listOf(20L, 10L), repo.current().map { it.connectionId })

        // In-place update preserves order and count.
        repo.save(ConnectionSnapshot(connectionId = 10L, modelLabel = "First-Updated", voltageMv = 12500))
        assertEquals(listOf(20L, 10L), repo.current().map { it.connectionId })
        assertEquals("First-Updated", repo.current()[1].modelLabel)
        assertEquals(12500, repo.current()[1].voltageMv)

        // Exceeding maxItems trims oldest entries.
        repo.save(ConnectionSnapshot(connectionId = 30L, modelLabel = "Third"))
        repo.save(ConnectionSnapshot(connectionId = 40L, modelLabel = "Fourth"))
        assertEquals(listOf(40L, 30L, 20L), repo.current().map { it.connectionId })

        // Reload from persisted JSON retains trimmed newest-first order.
        val reloaded = SnapshotRepository(fake, maxItems = 3)
        assertEquals(listOf(40L, 30L, 20L), reloaded.load().map { it.connectionId })

        // Delete single, delete many, and clear.
        assertTrue(reloaded.delete(30L).isSuccess)
        assertEquals(listOf(40L, 20L), reloaded.current().map { it.connectionId })
        assertTrue(reloaded.deleteMany(setOf(20L, 999L)).isSuccess)
        assertEquals(listOf(40L), reloaded.current().map { it.connectionId })
        assertTrue(reloaded.clear().isSuccess)
        assertTrue(reloaded.current().isEmpty())
        assertEquals("[]", fake.storedJson)
    }

    @Test
    fun repositoryPreservesMemoryStateWhenPersistenceFails() = runTest {
        val fake = InMemoryPlatformServices()
        val repo = SnapshotRepository(fake, maxItems = 5)
        assertTrue(repo.save(ConnectionSnapshot(connectionId = 1L, modelLabel = "Saved")).isSuccess)
        assertEquals(listOf(1L), repo.current().map { it.connectionId })
        val persistedBeforeFailure = fake.storedJson

        fake.failNextSave = IllegalStateException("disk full")

        val saveFailure = repo.save(ConnectionSnapshot(connectionId = 2L, modelLabel = "Unsaved"))
        assertTrue(saveFailure.isFailure)
        assertEquals(listOf(1L), repo.current().map { it.connectionId })
        assertEquals(persistedBeforeFailure, fake.storedJson)

        val deleteFailure = repo.delete(1L)
        assertTrue(deleteFailure.isFailure)
        assertEquals(listOf(1L), repo.current().map { it.connectionId })

        val deleteManyFailure = repo.deleteMany(setOf(1L))
        assertTrue(deleteManyFailure.isFailure)
        assertEquals(listOf(1L), repo.current().map { it.connectionId })

        val clearFailure = repo.clear()
        assertTrue(clearFailure.isFailure)
        assertEquals(listOf(1L), repo.current().map { it.connectionId })
    }

    @Test
    fun licenseTextsMatchCaseInsensitively() {
        assertTrue(LicenseTexts.textOf("Apache-2.0").contains("Apache License"))
        assertTrue(LicenseTexts.textOf("apache-2.0").contains("Version 2.0"))
        assertTrue(LicenseTexts.textOf("MIT").contains("MIT License"))
        assertTrue(LicenseTexts.textOf("mit").contains("Permission is hereby granted"))
        assertTrue(LicenseTexts.textOf("GPL-3.0").contains("GPL-3.0"))
    }
}

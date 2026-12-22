package dev.bot.ineffa.voltear.shared.ui

import dev.bot.ineffa.voltear.shared.ConnectionSnapshot
import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import dev.bot.ineffa.voltear.shared.MidiMessageReceiver
import dev.bot.ineffa.voltear.shared.MidiTransport
import dev.bot.ineffa.voltear.shared.PlatformServices
import dev.bot.ineffa.voltear.shared.SnapshotCodec
import dev.bot.ineffa.voltear.shared.protocol.PbProtocol
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SharedUiStateTest {

    private class FakeTransport(
        var openError: Throwable? = null,
        var onSend: suspend (FakeTransport, ByteArray) -> Unit = { _, _ -> },
    ) : MidiTransport {
        var receiver: MidiMessageReceiver? = null

        override suspend fun listDevices(): List<MidiDeviceDescriptor> =
            listOf(MidiDeviceDescriptor(id = "1", name = "CH9347"))

        override suspend fun open(device: MidiDeviceDescriptor, receiver: MidiMessageReceiver) {
            openError?.let { throw it }
            this.receiver = receiver
        }

        override suspend fun send(data: ByteArray) {
            onSend(this, data)
        }

        override suspend fun close() {
            receiver = null
        }

        fun decodeFrame(packet: ByteArray): PbProtocol.Frame? {
            val unwrapper = PbProtocol.VendorSysexUnwrapper()
            val parser = PbProtocol.Parser()
            val plain = mutableListOf<ByteArray>()
            unwrapper.feed(packet, 0, packet.size, plain)
            val frames = mutableListOf<PbProtocol.Frame>()
            plain.forEach { chunk -> parser.feed(chunk, 0, chunk.size, frames) }
            return frames.firstOrNull()
        }

        fun emitFrame(cmd: Int, data: ByteArray?) {
            receiver?.onMessage(PbProtocol.wrapVendorSysex(PbProtocol.buildFrame(cmd, data)))
        }
    }

    private class FakePlatform(initialJson: String? = null) : PlatformServices {
        var json: String? = initialJson
        var saveFailure: Throwable? = null
        var copyFailure: Throwable? = null
        val copiedEntries = mutableListOf<Pair<String, String>>()

        override suspend fun loadSnapshotsJson(): String? = json

        override suspend fun saveSnapshotsJson(json: String): Result<Unit> {
            saveFailure?.let { return Result.failure(it) }
            this.json = json
            return Result.success(Unit)
        }

        override fun copyText(label: String, text: String): Result<String> {
            copyFailure?.let { return Result.failure(it) }
            copiedEntries.add(label to text)
            return Result.success("已复制到剪贴板")
        }
    }

    @Test
    fun connectFailureAndQueuedOnClosedBackoffOnlyOnce() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = FakeTransport(openError = IllegalStateException("port busy"))
        val state = SharedUiState(transport, FakePlatform(), mainDispatcher = dispatcher)
        try {
            state.connectDevice(MidiDeviceDescriptor(id = "1", name = "CH9347"))
            advanceUntilIdle()

            // Even though both connect failure and queued onClosed run, backoff triggers exactly once.
            assertEquals(1, state.currentFailCount)
            assertTrue(state.currentBlockedUntil > 0L)
            assertTrue(state.status.contains("port busy"))
            assertTrue(state.logs.any { it.message.contains("连接失败") })
        } finally {
            state.dispose()
        }
    }

    @Test
    fun staleAttemptCloseDoesNotOverwriteNewAttempt() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val transport = FakeTransport(openError = IllegalStateException("first failure"))
        val state = SharedUiState(transport, FakePlatform(), mainDispatcher = dispatcher)
        try {
            state.connectDevice(MidiDeviceDescriptor(id = "1", name = "CH9347"))
            advanceUntilIdle()
            assertEquals(1, state.currentFailCount)

            // Second attempt resets backoff and opens cleanly; no duplicate backoff from first attempt.
            transport.openError = IllegalStateException("second failure")
            state.connectDevice(MidiDeviceDescriptor(id = "2", name = "CH9347-2"))
            advanceUntilIdle()
            assertEquals(1, state.currentFailCount)
            assertTrue(state.status.contains("second failure"))
        } finally {
            state.dispose()
        }
    }

    @Test
    fun deleteAndClearSurfacePersistenceFailureWithoutMutatingSnapshots() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val initial = listOf(
            ConnectionSnapshot(connectionId = 100L, modelLabel = "LPB200-JD", voltageMv = 15000),
            ConnectionSnapshot(connectionId = 200L, modelLabel = "LPB150N", voltageMv = 14000),
        )
        val platform = FakePlatform(SnapshotCodec.encodeList(initial))
        val state = SharedUiState(FakeTransport(), platform, mainDispatcher = dispatcher)
        try {
            state.loadSnapshots()
            assertEquals(listOf(100L, 200L), state.snapshots.map { it.connectionId })

            platform.saveFailure = IllegalStateException("quota exceeded")
            var deleteCallbackCalled = false
            state.deleteSnapshot(100L, onDeleted = { deleteCallbackCalled = true })
            advanceUntilIdle()

            assertFalse(deleteCallbackCalled)
            assertEquals(listOf(100L, 200L), state.snapshots.map { it.connectionId })
            assertTrue(state.storageError.contains("删除快照失败"))
            assertTrue(state.storageError.contains("quota exceeded"))

            var clearCallbackCalled = false
            state.clearSnapshots(onCleared = { clearCallbackCalled = true })
            advanceUntilIdle()

            assertFalse(clearCallbackCalled)
            assertEquals(listOf(100L, 200L), state.snapshots.map { it.connectionId })
            assertTrue(state.storageError.contains("清空历史失败"))

            state.clearStorageError()
            assertEquals("", state.storageError)
        } finally {
            state.dispose()
        }
    }

    @Test
    fun queryBasicPersistsAtomicQuerySnapshotToPlatform() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val platform = FakePlatform()
        val fixedBytes = byteArrayOf(
            0x02, 0x01, 0x03, 0x02, 0x00, 0x00, 0x05, 0x04,
            0x00, 0x00, 0x01, 0x01, 0x88.toByte(), 0x13, 0x21, 0x21,
        )
        val dynamicBytes = byteArrayOf(
            0x00, 0x00, 0x00, 0x00,
            0xE0.toByte(), 0x2E,
            25, 22, 30,
            0x00, 0x00, 0x00,
            75, 99,
            0x10, 0x27,
            0x40, 0x1F,
            10, 0,
        )
        val transport = FakeTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> t.emitFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40))
                PbProtocol.CMD_AUTH -> t.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
                PbProtocol.CMD_FIXED_INFO -> t.emitFrame(PbProtocol.CMD_FIXED_INFO, fixedBytes)
                PbProtocol.CMD_DYNAMIC_INFO -> t.emitFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicBytes)
                PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                PbProtocol.CMD_PRODUCTION_CODE -> t.emitFrame(PbProtocol.CMD_PRODUCTION_CODE, "PROD999".encodeToByteArray())
                PbProtocol.CMD_BATTERY_CODE -> t.emitFrame(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(0x00) + "ATLD999".encodeToByteArray())
                PbProtocol.CMD_SET_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_SET_TIMESTAMP, byteArrayOf(0x00))
                PbProtocol.CMD_DEVICE_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_DEVICE_TIMESTAMP, byteArrayOf(10, 0, 0, 0))
                PbProtocol.CMD_PRODUCTION_TIME -> t.emitFrame(PbProtocol.CMD_PRODUCTION_TIME, byteArrayOf(20, 0, 0, 0))
            }
        }
        val state = SharedUiState(transport, platform, mainDispatcher = dispatcher)
        try {
            state.connectDevice(MidiDeviceDescriptor(id = "1", name = "CH9347"))
            advanceUntilIdle()

            assertEquals("", state.storageError)
            assertEquals(1, state.snapshots.size)
            val saved = SnapshotCodec.decodeList(platform.json).single()
            assertEquals(0x2121, saved.productId)
            assertEquals(75, saved.soc)
            assertEquals(listOf(3000), saved.cellsMv)
            assertEquals("PROD999", saved.productionCode)
            assertEquals(listOf("ATLD999"), saved.batteryCodes)
            assertEquals(PbProtocol.formatTime(10L), saved.deviceTime)
            assertEquals(PbProtocol.formatTime(20L), saved.productionTime)
        } finally {
            state.dispose()
        }
    }

    @Test
    fun logFilteringAndErrorClassificationMatchExpectedRules() {
        assertTrue(isErrorLogMessage("连接失败: CH9347"))
        assertTrue(isErrorLogMessage("握手无响应"))
        assertTrue(isErrorLogMessage("初始化探针 · KTKUPT 300ms 内无应答，回退尝试 CH9347 模式"))
        assertTrue(isErrorLogMessage("CRC 校验失败，已丢弃命令 0x60 帧"))
        assertTrue(isErrorLogMessage("实时轮询异常: timeout"))
        assertTrue(isErrorLogMessage("异常记录 · 状态不明：0x57 无响应，0x58 也未返回数据"))
        assertTrue(isErrorLogMessage("异常记录 · 读取失败：0x57 说有记录，0x58 却一条没取回"))
        assertTrue(isErrorLogMessage("连接异常，已断开"))
        assertFalse(isErrorLogMessage("异常记录 · 0x57 返回「无记录」，设备侧没有存过异常"))
        assertFalse(isErrorLogMessage("异常记录 · 读取结束，共 0 条"))
        assertFalse(isErrorLogMessage("动态信息已更新"))

        val logs = listOf(
            LogEntry(id = 1L, time = "10:00:01", message = "MIDI 通道已建立"),
            LogEntry(id = 2L, time = "10:00:02", message = "握手无响应"),
            LogEntry(id = 3L, time = "10:00:03", message = "异常记录 · 读取结束，共 0 条"),
            LogEntry(id = 4L, time = "10:01:05", message = "CRC 校验失败，已丢弃命令 0x60 帧"),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), filterLogs(logs, "", errorsOnly = false).map { it.id })
        assertEquals(listOf(2L, 4L), filterLogs(logs, "", errorsOnly = true).map { it.id })
        assertEquals(listOf(4L), filterLogs(logs, "10:01 crc", errorsOnly = true).map { it.id })
        assertEquals(listOf(1L), filterLogs(logs, "midi", errorsOnly = false).map { it.id })
        assertTrue(filterLogs(logs, "无记录", errorsOnly = true).isEmpty())
    }

    @Test
    fun copyLogEntryDelegatesToPlatformAndFormatsFeedback() {
        val dispatcher = StandardTestDispatcher()
        val platform = FakePlatform()
        val state = SharedUiState(FakeTransport(), platform, mainDispatcher = dispatcher)
        try {
            val entry = LogEntry(id = 7L, time = "12:34:56", message = "握手无响应")
            val okMessage = state.copyLogEntry(entry)
            assertEquals("已复制 12:34:56 日志", okMessage)
            assertEquals(listOf("VoltEar 日志" to "12:34:56  握手无响应"), platform.copiedEntries)

            platform.copyFailure = IllegalStateException("clipboard blocked")
            val failMessage = state.copyLogEntry(entry)
            assertEquals("复制失败：clipboard blocked", failMessage)
        } finally {
            state.dispose()
        }
    }

    @Test
    fun debugControlsPausePollHoldManualDisconnectAndSendTestCommand() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val fixedBytes = byteArrayOf(
            0x02, 0x01, 0x03, 0x02, 0x00, 0x00, 0x05, 0x04,
            0x00, 0x00, 0x01, 0x01, 0x88.toByte(), 0x13, 0x21, 0x21,
        )
        val dynamicBytes = byteArrayOf(
            0x00, 0x00, 0x00, 0x00,
            0xE0.toByte(), 0x2E,
            25, 22, 30,
            0x00, 0x00, 0x00,
            75, 99,
            0x10, 0x27,
            0x40, 0x1F,
            10, 0,
        )
        val transport = FakeTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> t.emitFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40))
                PbProtocol.CMD_AUTH -> t.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
                PbProtocol.CMD_FIXED_INFO -> t.emitFrame(PbProtocol.CMD_FIXED_INFO, fixedBytes)
                PbProtocol.CMD_DYNAMIC_INFO -> t.emitFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicBytes)
                PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                PbProtocol.CMD_PRODUCTION_CODE -> t.emitFrame(PbProtocol.CMD_PRODUCTION_CODE, "PROD999".encodeToByteArray())
                PbProtocol.CMD_BATTERY_CODE -> t.emitFrame(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(0x00) + "ATLD999".encodeToByteArray())
                PbProtocol.CMD_SET_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_SET_TIMESTAMP, byteArrayOf(0x00))
                PbProtocol.CMD_DEVICE_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_DEVICE_TIMESTAMP, byteArrayOf(10, 0, 0, 0))
                PbProtocol.CMD_PRODUCTION_TIME -> t.emitFrame(PbProtocol.CMD_PRODUCTION_TIME, byteArrayOf(20, 0, 0, 0))
            }
        }
        val state = SharedUiState(transport, FakePlatform(), mainDispatcher = dispatcher)
        try {
            state.updateAutoPollPaused(true)
            assertTrue(state.autoPollPaused)
            assertTrue(state.logs.any { it.message.contains("已暂停自动轮询") })

            state.connectDevice(MidiDeviceDescriptor(id = "1", name = "CH9347"))
            advanceUntilIdle()
            assertEquals(dev.bot.ineffa.voltear.shared.protocol.ProtocolSession.State.AUTHED, state.connectionState)
            state.sendTestCommand(PbProtocol.CMD_FIXED_INFO)
            advanceUntilIdle()

            val result = state.lastCommandResult
            assertTrue(result != null && result.success)
            assertTrue(result.parsedSummary.contains("LPB200-JD"))
            assertTrue(state.diagnostics.rxBytes > 0L)

            state.disconnectSession()
            advanceUntilIdle()
            assertTrue(state.manualDisconnectHold)
            assertEquals("已手动断开", state.status)

            state.onUsbDeviceAttached()
            assertFalse(state.manualDisconnectHold)
        } finally {
            state.dispose()
        }
    }
}

package dev.bot.ineffa.voltear.shared.protocol

import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import dev.bot.ineffa.voltear.shared.MidiMessageReceiver
import dev.bot.ineffa.voltear.shared.MidiTransport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolSessionTest {

    private val testDevice = MidiDeviceDescriptor(id = "1", name = "CH9347")

    private class FakeMidiTransport(
        var onSend: suspend (FakeMidiTransport, ByteArray) -> Unit = { _, _ -> },
    ) : MidiTransport {
        val sentPackets = mutableListOf<ByteArray>()
        var openCount = 0
        var closeCount = 0
        var disposeCount = 0
        var receiver: MidiMessageReceiver? = null
        var throwOnSend: Throwable? = null

        private val unwrapper = PbProtocol.VendorSysexUnwrapper()
        private val parser = PbProtocol.Parser()

        override suspend fun listDevices(): List<MidiDeviceDescriptor> = listOf(MidiDeviceDescriptor("1", "CH9347"))

        override suspend fun open(device: MidiDeviceDescriptor, receiver: MidiMessageReceiver) {
            openCount++
            this.receiver = receiver
            unwrapper.reset()
            parser.reset()
        }

        override suspend fun send(data: ByteArray) {
            throwOnSend?.let { throw it }
            sentPackets.add(data.copyOf())
            onSend(this, data)
        }

        override suspend fun close() {
            closeCount++
            receiver = null
        }

        override fun dispose() {
            disposeCount++
            receiver = null
        }

        fun decodeFrame(packet: ByteArray): PbProtocol.Frame? {
            val localUnwrapper = PbProtocol.VendorSysexUnwrapper()
            val localParser = PbProtocol.Parser()
            val plain = mutableListOf<ByteArray>()
            localUnwrapper.feed(packet, 0, packet.size, plain)
            val frames = mutableListOf<PbProtocol.Frame>()
            plain.forEach { chunk -> localParser.feed(chunk, 0, chunk.size, frames) }
            return frames.firstOrNull()
        }

        fun emitRaw(bytes: ByteArray) {
            receiver?.onMessage(bytes)
        }

        fun emitFrame(cmd: Int, data: ByteArray?) {
            emitRaw(PbProtocol.wrapVendorSysex(PbProtocol.buildFrame(cmd, data)))
        }

        fun emitCorruptedCrcFrame(cmd: Int, data: ByteArray?) {
            val dlen = data?.size ?: 0
            val body = ByteArray(3 + dlen)
            body[0] = PbProtocol.ADDR.toByte()
            body[1] = cmd.toByte()
            body[2] = dlen.toByte()
            if (dlen > 0 && data != null) data.copyInto(body, destinationOffset = 3, endIndex = dlen)
            val badCrc = PbProtocol.crc16ccitt(body, 0, body.size, 0) xor 0xFFFF
            val content = ByteArray(body.size + 2)
            body.copyInto(content)
            content[body.size] = (badCrc and 0xFF).toByte()
            content[body.size + 1] = ((badCrc shr 8) and 0xFF).toByte()
            val out = mutableListOf<Byte>()
            out.add(PbProtocol.HEAD.toByte())
            for (b in content) {
                val v = b.toInt() and 0xFF
                if (v == PbProtocol.HEAD || v == PbProtocol.TAIL || v == PbProtocol.ESC) {
                    out.add(PbProtocol.ESC.toByte())
                }
                out.add(b)
            }
            out.add(PbProtocol.TAIL.toByte())
            emitRaw(PbProtocol.wrapVendorSysex(out.toByteArray()))
        }

        fun emitFrameByteByByte(cmd: Int, data: ByteArray?) {
            val wrapped = PbProtocol.wrapVendorSysex(PbProtocol.buildFrame(cmd, data))
            for (b in wrapped) {
                emitRaw(byteArrayOf(b))
            }
        }
    }

    private class RecordingListener : ProtocolSession.Listener {
        val states = mutableListOf<ProtocolSession.State>()
        val logs = mutableListOf<String>()
        val closedReasons = mutableListOf<String>()
        val fixedInfos = mutableListOf<PbProtocol.FixedInfo>()
        val dynamicInfos = mutableListOf<PbProtocol.DynamicInfo>()
        val codes = mutableListOf<Pair<Int, String>>()
        val faultEvents = mutableListOf<Pair<List<PbProtocol.FaultRecord>, FaultQueryStatus>>()
        val completedSnapshots = mutableListOf<QuerySnapshot>()
        var queryStartedCount = 0
        var queryCompletedCount = 0

        override fun onState(state: ProtocolSession.State) {
            states.add(state)
        }

        override fun onFixed(info: PbProtocol.FixedInfo) {
            fixedInfos.add(info)
        }

        override fun onDynamic(info: PbProtocol.DynamicInfo) {
            dynamicInfos.add(info)
        }

        override fun onCode(command: Int, value: String) {
            codes.add(command to value)
        }

        override fun onFaultRecords(records: List<PbProtocol.FaultRecord>, status: FaultQueryStatus) {
            faultEvents.add(records to status)
        }

        override fun onQueryStarted() {
            queryStartedCount++
        }

        override fun onQueryCompleted(snapshot: QuerySnapshot) {
            completedSnapshots.add(snapshot)
            queryCompletedCount++
        }

        override fun onLog(line: String) {
            logs.add(line)
        }

        override fun onClosed(reason: String) {
            closedReasons.add(reason)
        }
    }

    private fun dynamicPayload(faultCount: Int): ByteArray = byteArrayOf(
        0x00, 0x00, 0x00, 0x00,
        0xE0.toByte(), 0x2E,
        25, 22, 30,
        0x00,
        (faultCount and 0xFF).toByte(),
        ((faultCount shr 8) and 0xFF).toByte(),
        75, 99,
        0x10, 0x27,
        0x40, 0x1F,
        10, 0,
    )

    private fun fixedPayload(cellSeries: Int = 2): ByteArray = byteArrayOf(
        0x02, 0x01, 0x03, 0x02, 0x00, 0x00, 0x05, 0x04,
        0x00, 0x00, 0x01, cellSeries.toByte(), 0x88.toByte(), 0x13, 0x21, 0x21,
    )

    private fun faultRecordPayload(timeSec: Long, code: Int): ByteArray = byteArrayOf(
        (timeSec and 0xFFL).toByte(),
        ((timeSec shr 8) and 0xFFL).toByte(),
        ((timeSec shr 16) and 0xFFL).toByte(),
        ((timeSec shr 24) and 0xFFL).toByte(),
        0x00, 0x00, 0x02, code.toByte(), 0x28,
    )

    private fun standardAutoResponder(
        handshakeReply: ByteArray = byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40),
        extra: suspend (FakeMidiTransport, PbProtocol.Frame) -> Unit = { _, _ -> },
    ): suspend (FakeMidiTransport, ByteArray) -> Unit = { transport, packet ->
        val frame = transport.decodeFrame(packet)
        if (frame != null) {
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> transport.emitFrame(PbProtocol.CMD_HANDSHAKE, handshakeReply)
                PbProtocol.CMD_AUTH -> transport.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
                else -> extra(transport, frame)
            }
        }
    }

    @Test
    fun connectSends0x55ProbeThenAuthenticatesWith6PlusBytes() = runTest {
        var sentNonce: ByteArray? = null
        var sentCheck: ByteArray? = null
        val handshakeReply = byteArrayOf(0x02, 0x00, 0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(), 0x99.toByte(), 0x88.toByte())
        val transport = FakeMidiTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeMidiTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> {
                    sentNonce = frame.data
                    t.emitFrame(PbProtocol.CMD_HANDSHAKE, handshakeReply)
                }
                PbProtocol.CMD_AUTH -> {
                    sentCheck = frame.data
                    t.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
                }
            }
        }
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            assertEquals(ProtocolSession.State.AUTHED, session.state())
            assertTrue(transport.sentPackets.size >= 3)

            // First packet must be vendor control frame 0x55 with length 9.
            val probe = transport.sentPackets[0]
            assertEquals(0xF0, probe[0].toInt() and 0xFF)
            assertEquals(0x00, probe[1].toInt() and 0xFF)
            assertEquals(0x22, probe[2].toInt() and 0xFF)
            assertEquals(0x21, probe[3].toInt() and 0xFF)
            assertEquals(0x55, probe[4].toInt() and 0xFF)
            assertEquals(9, probe[5].toInt() and 0xFF)
            assertEquals(0xF7, probe.last().toInt() and 0xFF)

            val expectedCheck = PbProtocol.computeAuth(0x02, sentNonce!!, handshakeReply.copyOfRange(2, 6))
            assertContentEquals(expectedCheck, sentCheck)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun connectAccepts4ByteHandshakeResponse() = runTest {
        var sentNonce: ByteArray? = null
        var sentCheck: ByteArray? = null
        val respRandom = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val transport = FakeMidiTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeMidiTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> {
                    sentNonce = frame.data
                    t.emitFrame(PbProtocol.CMD_HANDSHAKE, respRandom)
                }
                PbProtocol.CMD_AUTH -> {
                    sentCheck = frame.data
                    t.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
                }
            }
        }
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            assertEquals(ProtocolSession.State.AUTHED, session.state())
            assertContentEquals(PbProtocol.computeAuth(0, sentNonce!!, respRandom), sentCheck)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun handshakeAndAuthFailuresCloseBackToIdle() = runTest {
        val badLengthTransport = FakeMidiTransport(
            onSend = standardAutoResponder(handshakeReply = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)),
        )
        val badLengthListener = RecordingListener()
        val badLengthSession = ProtocolSession(badLengthTransport, badLengthListener, probeDelayMs = 0L)
        try {
            assertFalse(badLengthSession.connect(testDevice))
            assertEquals(ProtocolSession.State.IDLE, badLengthSession.state())
            assertTrue(badLengthTransport.closeCount >= 1)
            assertTrue(badLengthListener.closedReasons.isNotEmpty())
        } finally {
            badLengthSession.dispose()
        }

        val badAuthTransport = FakeMidiTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeMidiTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> t.emitFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x02, 0x03, 0x04))
                PbProtocol.CMD_AUTH -> t.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00))
            }
        }
        val badAuthListener = RecordingListener()
        val badAuthSession = ProtocolSession(badAuthTransport, badAuthListener, probeDelayMs = 0L)
        try {
            assertFalse(badAuthSession.connect(testDevice))
            assertEquals(ProtocolSession.State.IDLE, badAuthSession.state())
            assertTrue(badAuthTransport.closeCount >= 1)
            assertTrue(badAuthListener.closedReasons.isNotEmpty())
        } finally {
            badAuthSession.dispose()
        }
    }

    @Test
    fun sendExceptionClosesSession() = runTest {
        val transport = FakeMidiTransport(onSend = standardAutoResponder())
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            transport.throwOnSend = IllegalStateException("USB disconnected")

            assertFalse(session.queryLive())
            assertEquals(ProtocolSession.State.IDLE, session.state())
            assertTrue(listener.closedReasons.any { it.contains("USB disconnected") })
        } finally {
            session.dispose()
        }
    }

    @Test
    fun receiveReassemblesSplitFramesInSerialOrder() = runTest {
        val transport = FakeMidiTransport(
            onSend = standardAutoResponder { t, frame ->
                when (frame.cmd) {
                    PbProtocol.CMD_FIXED_INFO -> t.emitFrameByteByByte(PbProtocol.CMD_FIXED_INFO, fixedPayload(cellSeries = 3))
                    PbProtocol.CMD_DYNAMIC_INFO -> t.emitFrameByteByByte(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = 0))
                    PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrameByteByByte(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                }
            },
        )
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            assertTrue(session.queryLive())
            assertEquals(1, listener.dynamicInfos.size)
            assertEquals(75, listener.dynamicInfos[0].soc)
            assertEquals(0, listener.dynamicInfos[0].faultCount)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun faultQueryReportsAllThreeStatesAndSortsDescending() = runTest {
        suspend fun runFaultCase(
            faultCount: Int,
            resetReply: ByteArray?,
            recordReplies: List<ByteArray>,
        ): Pair<List<PbProtocol.FaultRecord>, FaultQueryStatus> {
            var idx = 0
            val transport = FakeMidiTransport(
                onSend = standardAutoResponder { t, frame ->
                    when (frame.cmd) {
                        PbProtocol.CMD_FIXED_INFO -> t.emitFrame(PbProtocol.CMD_FIXED_INFO, fixedPayload(cellSeries = 1))
                        PbProtocol.CMD_DYNAMIC_INFO -> t.emitFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = faultCount))
                        PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                        PbProtocol.CMD_PRODUCTION_CODE -> t.emitFrame(PbProtocol.CMD_PRODUCTION_CODE, "PROD".encodeToByteArray())
                        PbProtocol.CMD_BATTERY_CODE -> t.emitFrame(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(0x00) + "BAT1".encodeToByteArray())
                        PbProtocol.CMD_SET_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_SET_TIMESTAMP, byteArrayOf(0x00))
                        PbProtocol.CMD_DEVICE_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_DEVICE_TIMESTAMP, byteArrayOf(1, 0, 0, 0))
                        PbProtocol.CMD_PRODUCTION_TIME -> t.emitFrame(PbProtocol.CMD_PRODUCTION_TIME, byteArrayOf(1, 0, 0, 0))
                        PbProtocol.CMD_FAULT_RESET -> if (resetReply != null) t.emitFrame(PbProtocol.CMD_FAULT_RESET, resetReply)
                        PbProtocol.CMD_FAULT_RECORD -> {
                            val reply = recordReplies.getOrNull(idx++) ?: ByteArray(0)
                            t.emitFrame(PbProtocol.CMD_FAULT_RECORD, reply)
                        }
                    }
                },
            )
            val listener = RecordingListener()
            val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
            return try {
                assertTrue(session.connect(testDevice))
                assertTrue(session.queryBasic())
                assertEquals(1, listener.queryStartedCount)
                assertEquals(1, listener.queryCompletedCount)
                listener.faultEvents.last()
            } finally {
                session.dispose()
            }
        }

        // OK empty (0x57 returns data[0] == 1)
        val okEmpty = runFaultCase(faultCount = 1, resetReply = byteArrayOf(0x01), recordReplies = emptyList())
        assertEquals(FaultQueryStatus.OK, okEmpty.second)
        assertTrue(okEmpty.first.isEmpty())

        // READ_FAILED (0x57 says has records, 0x58 returns empty)
        val readFailed = runFaultCase(faultCount = 2, resetReply = byteArrayOf(0x00), recordReplies = listOf(ByteArray(0)))
        assertEquals(FaultQueryStatus.READ_FAILED, readFailed.second)
        assertTrue(readFailed.first.isEmpty())

        // UNKNOWN (0x57 times out, 0x58 returns empty)
        val unknown = runFaultCase(faultCount = 2, resetReply = null, recordReplies = listOf(ByteArray(0)))
        assertEquals(FaultQueryStatus.UNKNOWN, unknown.second)
        assertTrue(unknown.first.isEmpty())

        // OK non-empty, sorted by timeSec descending
        val okRecords = runFaultCase(
            faultCount = 3,
            resetReply = byteArrayOf(0x00),
            recordReplies = listOf(
                faultRecordPayload(100L, 0x9D),
                faultRecordPayload(300L, 0x9F),
                faultRecordPayload(200L, 0xAE),
                ByteArray(0),
            ),
        )
        assertEquals(FaultQueryStatus.OK, okRecords.second)
        assertEquals(listOf(300L, 200L, 100L), okRecords.first.map { it.timeSec })
    }

    @Test
    fun queryLiveSkipsFaultRefetchWhenFaultCountUnchanged() = runTest {
        var faultCount = 2
        var faultResetCalls = 0
        val transport = FakeMidiTransport(
            onSend = standardAutoResponder { t, frame ->
                when (frame.cmd) {
                    PbProtocol.CMD_FIXED_INFO -> t.emitFrame(PbProtocol.CMD_FIXED_INFO, fixedPayload(cellSeries = 1))
                    PbProtocol.CMD_DYNAMIC_INFO -> t.emitFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = faultCount))
                    PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                    PbProtocol.CMD_PRODUCTION_CODE -> t.emitFrame(PbProtocol.CMD_PRODUCTION_CODE, "SHORT".encodeToByteArray())
                    PbProtocol.CMD_BATTERY_CODE -> t.emitFrame(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(0x00) + "ATLD123".encodeToByteArray())
                    PbProtocol.CMD_SET_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_SET_TIMESTAMP, byteArrayOf(0x00))
                    PbProtocol.CMD_DEVICE_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_DEVICE_TIMESTAMP, byteArrayOf(1, 0, 0, 0))
                    PbProtocol.CMD_PRODUCTION_TIME -> t.emitFrame(PbProtocol.CMD_PRODUCTION_TIME, byteArrayOf(1, 0, 0, 0))
                    PbProtocol.CMD_FAULT_RESET -> {
                        faultResetCalls++
                        t.emitFrame(PbProtocol.CMD_FAULT_RESET, byteArrayOf(0x00))
                    }
                    PbProtocol.CMD_FAULT_RECORD -> t.emitFrame(PbProtocol.CMD_FAULT_RECORD, ByteArray(0))
                }
            },
        )
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            assertTrue(session.queryBasic())
            assertEquals(1, faultResetCalls)

            // Same faultCount: must NOT refetch faults.
            assertTrue(session.queryLive())
            assertEquals(1, faultResetCalls)

            // Changed faultCount: MUST refetch faults.
            faultCount = 3
            assertTrue(session.queryLive())
            assertEquals(2, faultResetCalls)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun shortCodesAreDecodedAndQueryCompletedAlwaysFires() = runTest {
        val transport = FakeMidiTransport(
            onSend = standardAutoResponder { t, frame ->
                when (frame.cmd) {
                    PbProtocol.CMD_FIXED_INFO -> t.emitFrame(PbProtocol.CMD_FIXED_INFO, fixedPayload(cellSeries = 1))
                    PbProtocol.CMD_DYNAMIC_INFO -> t.emitFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = 0))
                    PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                    PbProtocol.CMD_PRODUCTION_CODE -> t.emitFrame(PbProtocol.CMD_PRODUCTION_CODE, "PROD1234".encodeToByteArray())
                    PbProtocol.CMD_BATTERY_CODE -> t.emitFrame(PbProtocol.CMD_BATTERY_CODE, byteArrayOf(0x00) + "ATLD12345".encodeToByteArray())
                    PbProtocol.CMD_SET_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_SET_TIMESTAMP, byteArrayOf(0x00))
                    PbProtocol.CMD_DEVICE_TIMESTAMP -> t.emitFrame(PbProtocol.CMD_DEVICE_TIMESTAMP, byteArrayOf(10, 0, 0, 0))
                    PbProtocol.CMD_PRODUCTION_TIME -> t.emitFrame(PbProtocol.CMD_PRODUCTION_TIME, byteArrayOf(20, 0, 0, 0))
                }
            },
        )
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            assertTrue(session.queryBasic())
            assertTrue((PbProtocol.CMD_PRODUCTION_CODE to "PROD1234") in listener.codes)
            assertTrue((PbProtocol.CMD_BATTERY_CODE to "ATLD12345") in listener.codes)
            assertEquals(1, listener.queryStartedCount)
            assertEquals(1, listener.queryCompletedCount)
            val snap = listener.completedSnapshots.single()
            assertEquals(0x2121, snap.fixed?.productId)
            assertEquals(75, snap.dynamic?.soc)
            assertEquals(listOf(3000), snap.cellsMv)
            assertEquals("PROD1234", snap.productionCode)
            assertEquals(listOf("ATLD12345"), snap.batteryCodes)
            assertEquals(PbProtocol.formatTime(10L), snap.deviceTime)
            assertEquals(PbProtocol.formatTime(20L), snap.productionTime)
            assertTrue(snap.faultRecords.isEmpty())
            assertEquals(FaultQueryStatus.OK, snap.faultQueryStatus)

            // Idempotent dispose calls transport.dispose() once.
            session.dispose()
            session.dispose()
            assertEquals(1, transport.disposeCount)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun threeConsecutiveTimeoutsAutoCloseSession() = runTest {
        val transport = FakeMidiTransport(onSend = standardAutoResponder())
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            // queryBasic hits timeouts on fixed, dynamic, cells -> 3 consecutive timeouts close session.
            assertFalse(session.queryBasic())
            assertEquals(ProtocolSession.State.IDLE, session.state())
            assertTrue(listener.closedReasons.any { it.contains("连续无响应") })
            assertEquals(1, listener.queryCompletedCount)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun compatStrictCriticalRejectsBadHandshakeAuthAndFaultResetButAllowsReadOnly() = runTest {
        // Bad CRC on 0x60 handshake must be rejected in default COMPAT_STRICT_CRITICAL mode.
        val badHandshakeTransport = FakeMidiTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeMidiTransport
            if (frame.cmd == PbProtocol.CMD_HANDSHAKE) {
                t.emitCorruptedCrcFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40))
            }
        }
        val badHandshakeListener = RecordingListener()
        val badHandshakeSession = ProtocolSession(badHandshakeTransport, badHandshakeListener, probeDelayMs = 0L)
        try {
            assertFalse(badHandshakeSession.connect(testDevice))
            assertEquals(ProtocolSession.State.IDLE, badHandshakeSession.state())
            assertTrue(badHandshakeListener.logs.any { it.contains("已丢弃命令 0x60") })
        } finally {
            badHandshakeSession.dispose()
        }

        // Bad CRC on 0x61 auth must be rejected.
        val badAuthTransport = FakeMidiTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeMidiTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> t.emitFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40))
                PbProtocol.CMD_AUTH -> t.emitCorruptedCrcFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
            }
        }
        val badAuthListener = RecordingListener()
        val badAuthSession = ProtocolSession(badAuthTransport, badAuthListener, probeDelayMs = 0L)
        try {
            assertFalse(badAuthSession.connect(testDevice))
            assertEquals(ProtocolSession.State.IDLE, badAuthSession.state())
            assertTrue(badAuthListener.logs.any { it.contains("已丢弃命令 0x61") })
        } finally {
            badAuthSession.dispose()
        }

        // Bad CRC on 0x51 read-only query is allowed with warning; bad CRC on 0x57 fault reset is rejected.
        var faultResetSent = 0
        val mixedTransport = FakeMidiTransport(
            onSend = standardAutoResponder { t, frame ->
                when (frame.cmd) {
                    PbProtocol.CMD_DYNAMIC_INFO -> t.emitCorruptedCrcFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = 2))
                    PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                    PbProtocol.CMD_FAULT_RESET -> {
                        faultResetSent++
                        t.emitCorruptedCrcFrame(PbProtocol.CMD_FAULT_RESET, byteArrayOf(0x01))
                    }
                    PbProtocol.CMD_FAULT_RECORD -> t.emitFrame(PbProtocol.CMD_FAULT_RECORD, ByteArray(0))
                }
            },
        )
        val mixedListener = RecordingListener()
        val mixedSession = ProtocolSession(mixedTransport, mixedListener, probeDelayMs = 0L)
        try {
            assertTrue(mixedSession.connect(testDevice))
            assertTrue(mixedSession.queryLive())
            assertEquals(1, mixedListener.dynamicInfos.size)
            assertEquals(1, faultResetSent)
            assertTrue(mixedListener.logs.any { it.contains("兼容模式放行命令 0x51") })
            assertTrue(mixedListener.logs.any { it.contains("已丢弃命令 0x57") })
            assertEquals(FaultQueryStatus.UNKNOWN, mixedListener.faultEvents.last().second)
        } finally {
            mixedSession.dispose()
        }
    }

    @Test
    fun strictPolicyDropsBadReadOnlyFrameAndCompatAllowAllAcceptsBadHandshake() = runTest {
        val strictTransport = FakeMidiTransport(
            onSend = standardAutoResponder { t, frame ->
                when (frame.cmd) {
                    PbProtocol.CMD_DYNAMIC_INFO -> t.emitCorruptedCrcFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = 0))
                    PbProtocol.CMD_CELL_VOLTAGES -> t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                }
            },
        )
        val strictListener = RecordingListener()
        val strictSession = ProtocolSession(
            strictTransport,
            strictListener,
            probeDelayMs = 0L,
            crcPolicy = CrcPolicy.STRICT,
        )
        try {
            assertTrue(strictSession.connect(testDevice))
            assertTrue(strictSession.queryLive())
            assertTrue(strictListener.dynamicInfos.isEmpty())
            assertTrue(strictListener.logs.any { it.contains("已丢弃命令 0x51") })
        } finally {
            strictSession.dispose()
        }

        val compatTransport = FakeMidiTransport { t, packet ->
            val frame = t.decodeFrame(packet) ?: return@FakeMidiTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> t.emitCorruptedCrcFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40))
                PbProtocol.CMD_AUTH -> t.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
            }
        }
        val compatListener = RecordingListener()
        val compatSession = ProtocolSession(
            compatTransport,
            compatListener,
            probeDelayMs = 0L,
            crcPolicy = CrcPolicy.COMPAT_ALLOW_ALL,
        )
        try {
            assertTrue(compatSession.connect(testDevice))
            assertEquals(ProtocolSession.State.AUTHED, compatSession.state())
            assertTrue(compatListener.logs.any { it.contains("兼容模式放行命令 0x60") })
        } finally {
            compatSession.dispose()
        }
    }

    @Test
    fun connectUsesKtkUptInitHandshakeAndQueryFlow() = runTest {
        val ktkuptDevice = MidiDeviceDescriptor(id = "k1", name = "CUKTECH PB")
        val rxUnwrapper = PbProtocol.VendorSysexUnwrapper(TransportMode.KTKUPT)
        val rxParser = PbProtocol.Parser()
        val transport = FakeMidiTransport { t, packet ->
            if (packet.contentEquals(PbProtocol.buildKtkUptInit())) {
                t.emitRaw(PbProtocol.buildKtkUptInit())
                return@FakeMidiTransport
            }
            val plain = mutableListOf<ByteArray>()
            rxUnwrapper.feed(packet, 0, packet.size, plain)
            val frames = mutableListOf<PbProtocol.Frame>()
            plain.forEach { chunk -> rxParser.feed(chunk, 0, chunk.size, frames) }
            for (frame in frames) {
                when (frame.cmd) {
                    PbProtocol.CMD_HANDSHAKE -> {
                        val reply = PbProtocol.wrapKtkUptSysex(
                            PbProtocol.buildFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40)),
                        )
                        t.emitRaw(reply)
                    }
                    PbProtocol.CMD_AUTH -> {
                        val reply = PbProtocol.wrapKtkUptSysex(
                            PbProtocol.buildFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00)),
                        )
                        t.emitRaw(reply)
                    }
                    PbProtocol.CMD_DYNAMIC_INFO -> {
                        val reply = PbProtocol.wrapKtkUptSysexChunks(
                            PbProtocol.buildFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = 0)),
                        )
                        for (chunk in reply) {
                            for (b in chunk) t.emitRaw(byteArrayOf(b))
                        }
                    }
                    PbProtocol.CMD_CELL_VOLTAGES -> {
                        val reply = PbProtocol.wrapKtkUptSysex(
                            PbProtocol.buildFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B)),
                        )
                        t.emitRaw(reply)
                    }
                }
            }
        }
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L, ktkuptInitTimeoutMs = 200L)
        try {
            assertTrue(session.connect(ktkuptDevice))
            assertEquals(TransportMode.KTKUPT, session.transportMode())
            assertEquals(ProtocolSession.State.AUTHED, session.state())
            assertContentEquals(PbProtocol.buildKtkUptInit(), transport.sentPackets[0])
            assertTrue(session.queryLive())
            assertEquals(1, listener.dynamicInfos.size)
            assertEquals(75, listener.dynamicInfos[0].soc)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun connectFallsBackFromKtkUptToCh9347WhenInitTimesOut() = runTest {
        val genericDevice = MidiDeviceDescriptor(id = "g1", name = "Generic USB MIDI")
        val transport = FakeMidiTransport { t, packet ->
            if (packet.contentEquals(PbProtocol.buildKtkUptInit())) {
                return@FakeMidiTransport
            }
            val frame = t.decodeFrame(packet) ?: return@FakeMidiTransport
            when (frame.cmd) {
                PbProtocol.CMD_HANDSHAKE -> t.emitFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40))
                PbProtocol.CMD_AUTH -> t.emitFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00))
            }
        }
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L, ktkuptInitTimeoutMs = 50L)
        try {
            assertTrue(session.connect(genericDevice))
            assertEquals(TransportMode.CH9347, session.transportMode())
            assertEquals(ProtocolSession.State.AUTHED, session.state())
            assertContentEquals(PbProtocol.buildKtkUptInit(), transport.sentPackets[0])
            val second = transport.sentPackets[1]
            assertEquals(0xF0, second[0].toInt() and 0xFF)
            assertEquals(0x00, second[1].toInt() and 0xFF)
            assertEquals(0x22, second[2].toInt() and 0xFF)
            assertEquals(0x21, second[3].toInt() and 0xFF)
            assertEquals(0x55, second[4].toInt() and 0xFF)
            assertEquals(9, second[5].toInt() and 0xFF)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun runtimeCrcPolicyAndDiagnosticsUpdateLive() = runTest {
        val transport = FakeMidiTransport(
            onSend = standardAutoResponder { t, frame ->
                if (frame.cmd == PbProtocol.CMD_DYNAMIC_INFO) {
                    t.emitCorruptedCrcFrame(PbProtocol.CMD_DYNAMIC_INFO, dynamicPayload(faultCount = 0))
                } else if (frame.cmd == PbProtocol.CMD_CELL_VOLTAGES) {
                    t.emitFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
                }
            },
        )
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            assertTrue(session.queryLive())
            assertEquals(1, listener.dynamicInfos.size)
            val diagAfterCompat = session.diagnostics()
            assertTrue(diagAfterCompat.rxCallbacks >= 3)
            assertTrue(diagAfterCompat.rxBytes > 0L)
            assertEquals(1, diagAfterCompat.crcFailCount)
            assertEquals(PbProtocol.CMD_DYNAMIC_INFO, diagAfterCompat.lastCrcFailCmd)

            session.setCrcPolicy(CrcPolicy.STRICT)
            assertEquals(CrcPolicy.STRICT, session.crcPolicy())
            assertTrue(session.queryLive())
            assertEquals(1, listener.dynamicInfos.size)
            assertEquals(2, session.diagnostics().crcFailCount)
        } finally {
            session.dispose()
        }
    }

    @Test
    fun transportModeOverrideControlsCh9347AndKtkUptFallback() = runTest {
        val genericDevice = MidiDeviceDescriptor(id = "g1", name = "Generic USB MIDI")
        val chTransport = FakeMidiTransport(onSend = standardAutoResponder())
        val chSession = ProtocolSession(chTransport, RecordingListener(), probeDelayMs = 0L, ktkuptInitTimeoutMs = 50L)
        try {
            chSession.setTransportModeOverride(TransportModeOverride.FORCE_CH9347)
            assertTrue(chSession.connect(genericDevice))
            assertEquals(TransportMode.CH9347, chSession.transportMode())
            // First packet must be CH9347 0x55 control probe, not KTKUPT 0x00 init.
            assertEquals(0x55, chTransport.sentPackets[0][4].toInt() and 0xFF)
        } finally {
            chSession.dispose()
        }

        val ktUnwrapper = PbProtocol.VendorSysexUnwrapper(TransportMode.KTKUPT)
        val ktParser = PbProtocol.Parser()
        val ktTransport = FakeMidiTransport { t, packet ->
            if (packet.contentEquals(PbProtocol.buildKtkUptInit())) {
                return@FakeMidiTransport // Simulate silent init ACK.
            }
            val plain = mutableListOf<ByteArray>()
            ktUnwrapper.feed(packet, 0, packet.size, plain)
            val frames = mutableListOf<PbProtocol.Frame>()
            plain.forEach { chunk -> ktParser.feed(chunk, 0, chunk.size, frames) }
            for (frame in frames) {
                when (frame.cmd) {
                    PbProtocol.CMD_HANDSHAKE -> t.emitRaw(
                        PbProtocol.wrapKtkUptSysex(
                            PbProtocol.buildFrame(PbProtocol.CMD_HANDSHAKE, byteArrayOf(0x01, 0x00, 0x10, 0x20, 0x30, 0x40)),
                        ),
                    )
                    PbProtocol.CMD_AUTH -> t.emitRaw(
                        PbProtocol.wrapKtkUptSysex(
                            PbProtocol.buildFrame(PbProtocol.CMD_AUTH, byteArrayOf(0x00, 0x00)),
                        ),
                    )
                }
            }
        }
        val ktSession = ProtocolSession(ktTransport, RecordingListener(), probeDelayMs = 0L, ktkuptInitTimeoutMs = 50L)
        try {
            ktSession.setTransportModeOverride(TransportModeOverride.FORCE_KTKUPT)
            assertTrue(ktSession.connect(testDevice))
            assertEquals(TransportMode.KTKUPT, ktSession.transportMode())
            assertContentEquals(PbProtocol.buildKtkUptInit(), ktTransport.sentPackets[0])
            // Must NOT send CH9347 0x55 probe as second packet.
            assertFalse(ktTransport.sentPackets.any { it.size > 4 && (it[4].toInt() and 0xFF) == 0x55 })
        } finally {
            ktSession.dispose()
        }
    }

    @Test
    fun sendRawCommandReturnsSummaryAndDoesNotDisconnectOnThreeTimeouts() = runTest {
        val transport = FakeMidiTransport(
            onSend = standardAutoResponder { t, frame ->
                if (frame.cmd == PbProtocol.CMD_FIXED_INFO) {
                    t.emitFrame(PbProtocol.CMD_FIXED_INFO, fixedPayload())
                }
            },
        )
        val listener = RecordingListener()
        val session = ProtocolSession(transport, listener, probeDelayMs = 0L)
        try {
            assertTrue(session.connect(testDevice))
            val ok = session.sendRawCommand(PbProtocol.CMD_FIXED_INFO, timeoutMs = 200L)
            assertTrue(ok.success)
            assertEquals(true, ok.crcValid)
            assertTrue(ok.parsedSummary.contains("LPB200-JD"))
            assertTrue(ok.responseFrameHex.isNotEmpty())

            repeat(3) {
                val timeout = session.sendRawCommand(0x99, timeoutMs = 40L)
                assertFalse(timeout.success)
                assertTrue(timeout.errorMessage.contains("无响应"))
            }
            assertEquals(ProtocolSession.State.AUTHED, session.state())
        } finally {
            session.dispose()
        }
    }
}

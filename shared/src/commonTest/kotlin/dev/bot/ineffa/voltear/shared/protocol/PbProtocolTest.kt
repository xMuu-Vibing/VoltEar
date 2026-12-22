package dev.bot.ineffa.voltear.shared.protocol

import dev.bot.ineffa.voltear.shared.MidiDeviceDescriptor
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PbProtocolTest {

    @Test
    fun crc16ccittMatchesStandardVectors() {
        val sample = "123456789".encodeToByteArray()
        assertEquals(0x29B1, PbProtocol.crc16ccitt(sample, 0, sample.size, 0xFFFF))
        assertEquals(0x31C3, PbProtocol.crc16ccitt(sample, 0, sample.size, 0x0000))
        assertEquals(0x0000, PbProtocol.crc16ccitt(ByteArray(0), 0, 0, 0x0000))

        val padded = byteArrayOf(0xAA.toByte(), 0xBB.toByte()) + sample + byteArrayOf(0xCC.toByte())
        assertEquals(0x29B1, PbProtocol.crc16ccitt(padded, 2, sample.size, 0xFFFF))
    }

    @Test
    fun buildAndParseFrameHandlesEscapingAndChunking() {
        val payload = byteArrayOf(
            0x01,
            PbProtocol.HEAD.toByte(),
            PbProtocol.TAIL.toByte(),
            PbProtocol.ESC.toByte(),
            0x7F,
            0xFF.toByte(),
        )
        val frame1 = PbProtocol.buildFrame(PbProtocol.CMD_FIXED_INFO, payload)
        val frame2 = PbProtocol.buildFrame(PbProtocol.CMD_DYNAMIC_INFO, byteArrayOf(0x12, 0x34))
        val stream = frame1 + frame2

        val parser = PbProtocol.Parser()
        val frames = mutableListOf<PbProtocol.Frame>()
        for (i in stream.indices) {
            parser.feed(stream, i, 1, frames)
        }

        assertEquals(2, frames.size)
        assertEquals(0, parser.crcFailCount)
        assertTrue(frames[0].crcValid)
        assertTrue(frames[1].crcValid)
        assertEquals(PbProtocol.CMD_FIXED_INFO, frames[0].cmd)
        assertContentEquals(payload, frames[0].data)
        assertEquals(PbProtocol.CMD_DYNAMIC_INFO, frames[1].cmd)
        assertContentEquals(byteArrayOf(0x12, 0x34), frames[1].data)
    }

    @Test
    fun parserResyncsOnUnescapedHeadWithoutTail() {
        val truncatedFirst = byteArrayOf(
            PbProtocol.HEAD.toByte(),
            PbProtocol.ADDR.toByte(),
            PbProtocol.CMD_FIXED_INFO.toByte(),
            0x02,
            0x11,
        )
        val validSecond = PbProtocol.buildFrame(PbProtocol.CMD_CELL_VOLTAGES, byteArrayOf(0xB8.toByte(), 0x0B))
        val combined = truncatedFirst + validSecond

        val parser = PbProtocol.Parser()
        val frames = mutableListOf<PbProtocol.Frame>()
        parser.feed(combined, 0, combined.size, frames)

        assertEquals(1, frames.size)
        assertEquals(0, parser.crcFailCount)
        assertEquals(PbProtocol.CMD_CELL_VOLTAGES, frames[0].cmd)
        assertContentEquals(byteArrayOf(0xB8.toByte(), 0x0B), frames[0].data)
    }

    @Test
    fun parserEnforcesMaxFrameBodySizeAndRecovers() {
        val valid = PbProtocol.buildFrame(PbProtocol.CMD_FIXED_INFO, byteArrayOf(0x42))

        // Exactly 512 body bytes reaches decode (no overflow reset).
        val exactBody = ByteArray(PbProtocol.Parser.MAX_FRAME_BODY_SIZE)
        exactBody[0] = PbProtocol.ADDR.toByte()
        exactBody[1] = PbProtocol.CMD_FIXED_INFO.toByte()
        exactBody[2] = 0xFF.toByte()
        val exactStream = byteArrayOf(PbProtocol.HEAD.toByte()) + exactBody + byteArrayOf(PbProtocol.TAIL.toByte())
        val parserExact = PbProtocol.Parser()
        val exactOut = mutableListOf<PbProtocol.Frame>()
        parserExact.feed(exactStream, 0, exactStream.size, exactOut)
        assertEquals(1, parserExact.crcFailCount)
        assertEquals(1, exactOut.size)
        assertEquals(false, exactOut[0].crcValid)

        // 513 body bytes resets before TAIL, ignores TAIL, and recovers on next valid frame.
        val overBody = ByteArray(PbProtocol.Parser.MAX_FRAME_BODY_SIZE + 1)
        overBody[0] = PbProtocol.ADDR.toByte()
        overBody[1] = PbProtocol.CMD_FIXED_INFO.toByte()
        overBody[2] = 0xFF.toByte()
        val overStream = byteArrayOf(PbProtocol.HEAD.toByte()) + overBody + byteArrayOf(PbProtocol.TAIL.toByte()) + valid
        val parserOver = PbProtocol.Parser()
        val overOut = mutableListOf<PbProtocol.Frame>()
        parserOver.feed(overStream, 0, overStream.size, overOut)

        assertEquals(0, parserOver.crcFailCount)
        assertEquals(1, overOut.size)
        assertEquals(PbProtocol.CMD_FIXED_INFO, overOut[0].cmd)
        assertContentEquals(byteArrayOf(0x42), overOut[0].data)
    }

    @Test
    fun vendorSysexRoundTripAndLengthLimit() {
        val samples = listOf(
            ByteArray(0),
            byteArrayOf(0xA5.toByte()),
            byteArrayOf(0xA5.toByte(), 0x5A, 0xAA.toByte(), 0xFF.toByte(), 0x00),
            ByteArray(127) { (it * 3).toByte() },
        )

        for (sample in samples) {
            val wrapped = PbProtocol.wrapVendorSysex(sample)
            assertEquals(0xF0, wrapped.first().toInt() and 0xFF)
            assertEquals(0xF7, wrapped.last().toInt() and 0xFF)
            assertEquals(sample.size, wrapped[5].toInt() and 0xFF)

            val unwrapper = PbProtocol.VendorSysexUnwrapper()
            val plain = mutableListOf<ByteArray>()
            unwrapper.feed(wrapped, 0, wrapped.size, plain)
            val reassembled = plain.fold(ByteArray(0)) { acc, chunk -> acc + chunk }
            assertContentEquals(sample, reassembled)
        }

        assertFailsWith<IllegalArgumentException> {
            PbProtocol.wrapVendorSysex(ByteArray(128))
        }
    }

    @Test
    fun vendorSysexUnwrapperSeparatesControlFrames() {
        val ctrlPayload = byteArrayOf(0x01, 0x02, 0x7F)
        val ctrl = PbProtocol.buildVendorCtrl(0x55, ctrlPayload, ctrlPayload.size)
        val frame = PbProtocol.buildFrame(PbProtocol.CMD_DYNAMIC_INFO, byteArrayOf(0x09))
        val wrapped = PbProtocol.wrapVendorSysex(frame)
        val stream = ctrl + wrapped

        val unwrapper = PbProtocol.VendorSysexUnwrapper()
        val plain = mutableListOf<ByteArray>()
        val ctrls = mutableListOf<PbProtocol.VendorSysexUnwrapper.Ctrl>()
        unwrapper.feed(stream, 0, stream.size, plain, ctrls)

        assertEquals(1, ctrls.size)
        assertEquals(0x55, ctrls[0].type)
        assertContentEquals(ctrlPayload, ctrls[0].payload)
        val reassembled = plain.fold(ByteArray(0)) { acc, chunk -> acc + chunk }
        assertContentEquals(frame, reassembled)
    }

    @Test
    fun computeAuthMatchesAllSixAlgorithmsAndFallback() {
        val h = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        val r = byteArrayOf(0x55, 0x66, 0x77, 0x88.toByte())

        fun expected(init: Int, data: ByteArray): ByteArray {
            val crc = PbProtocol.crc16ccitt(data, 0, data.size, init)
            return byteArrayOf((crc and 0xFF).toByte(), ((crc shr 8) and 0xFF).toByte())
        }

        fun p20(b: ByteArray) = byteArrayOf(b[1], b[0], b[3], b[2])
        fun p21(b: ByteArray) = byteArrayOf(b[1], b[0], b[2], b[3])
        fun p23(b: ByteArray) = byteArrayOf(b[0], b[2], b[1], b[3])

        assertContentEquals(expected(0xA55A, h + r), PbProtocol.computeAuth(0x00, h, r))
        assertContentEquals(expected(0x1234, r + h), PbProtocol.computeAuth(0x01, h, r))
        assertContentEquals(expected(0x9867, p20(h) + p20(r)), PbProtocol.computeAuth(0x02, h, r))
        assertContentEquals(expected(0x4589, p21(h) + p21(r)), PbProtocol.computeAuth(0x03, h, r))
        assertContentEquals(expected(0x2378, p23(h) + p23(r)), PbProtocol.computeAuth(0x05, h, r))
        assertContentEquals(expected(0x6514, p23(r) + p23(h)), PbProtocol.computeAuth(0x06, h, r))
        // Unknown algorithm falls back to the else branch (0x00).
        assertContentEquals(PbProtocol.computeAuth(0x00, h, r), PbProtocol.computeAuth(0x99, h, r))
    }

    @Test
    fun faultParsingCoversTypesPaddingAndHexPrefix() {
        // Temperature with payload[6] = 3 (includes fault code byte), trailing 0x00 ignored.
        val tempPayload = byteArrayOf(
            0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x03,
            0x9D.toByte(), 0x37, 0xFB.toByte(), 0x00,
        )
        val tempRecord = PbProtocol.FaultRecord.tryParse(tempPayload)
        assertNotNull(tempRecord)
        assertEquals(1L, tempRecord.timeSec)
        assertEquals(0x9D, tempRecord.faultCode)
        assertEquals("放电高温保护", tempRecord.name)
        assertEquals(3, tempRecord.severity)
        assertEquals("高", tempRecord.severityText)
        assertEquals("温度 55℃ -5℃（最高 55℃ / 最低 -5℃）", tempRecord.detail)

        // payload[6] == 0 falls back to reading until end of payload.
        val tempFallback = byteArrayOf(
            0x02, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x9F.toByte(), 0x20, 0x1E,
        )
        assertEquals("温度 32℃ 30℃（最高 32℃ / 最低 30℃）", PbProtocol.parseDetail(0x9F, tempFallback))

        // Current (signed i32).
        val currentPos = byteArrayOf(0, 0, 0, 0, 0, 0, 5, 0xA0.toByte(), 0xE8.toByte(), 0x03, 0x00, 0x00)
        val currentNeg = byteArrayOf(0, 0, 0, 0, 0, 0, 5, 0xA6.toByte(), 0x0C, 0xFE.toByte(), 0xFF.toByte(), 0xFF.toByte())
        assertEquals("电流 1000 mA", PbProtocol.parseDetail(0xA0, currentPos))
        assertEquals("电流 -500 mA", PbProtocol.parseDetail(0xA6, currentNeg))

        // Cell voltages (u16 pairs).
        val voltages = byteArrayOf(0, 0, 0, 0, 0, 0, 5, 0xA2.toByte(), 0xB8.toByte(), 0x0B, 0x10, 0x0E)
        assertEquals("电芯电压 3000 mV 3600 mV", PbProtocol.parseDetail(0xA2, voltages))

        // Disconnect types (known and unknown with 0x prefix).
        val disconnectKnown = byteArrayOf(0, 0, 0, 0, 0, 0, 2, 0xA7.toByte(), 0x01)
        val disconnectUnknown = byteArrayOf(0, 0, 0, 0, 0, 0, 2, 0xA7.toByte(), 0xAB.toByte())
        assertEquals("断线类型 电压线断", PbProtocol.parseDetail(0xA7, disconnectKnown))
        assertEquals("断线类型 未知 (0xAB)", PbProtocol.parseDetail(0xA7, disconnectUnknown))

        // Unknown fault name includes 0x prefix and detail prints hex.
        assertEquals("未知 (0xAB)", PbProtocol.faultName(0xAB))
        val unknownPayload = byteArrayOf(0, 0, 0, 0, 0, 0, 3, 0xAB.toByte(), 0x11, 0x22)
        assertEquals("11 22", PbProtocol.parseDetail(0xAB, unknownPayload))

        assertNull(PbProtocol.FaultRecord.tryParse(ByteArray(7)))
    }

    @Test
    fun batteryCodeParsingAndInvalidDateHandling() {
        val atld = PbProtocol.parseBatteryCode("ATLD12E5A99HHK")
        assertEquals("东莞新能源科技有限公司", atld.manufacturer)
        assertEquals("506578B", atld.model)
        assertEquals("2024/05/10", atld.productionDate)

        val endOfYear = PbProtocol.parseBatteryCode("ATLD12FC099HHK")
        assertEquals("2025/12/31", endOfYear.productionDate)
        assertEquals("2025/12/27", PbProtocol.parseBatteryCode("ATLD12FCV99HHK").productionDate)
        assertEquals("2024/05/28", PbProtocol.parseBatteryCode("ATLD12E5W99HHK").productionDate)
        assertEquals("2041/05/10", PbProtocol.parseBatteryCode("ATLD1215A99HHK").productionDate)
        assertEquals("2024/02/29", PbProtocol.parseBatteryCode("ATLD12E2X99HHK").productionDate)

        val atldSpaced = PbProtocol.parseBatteryCode("ATLD 12 E5A 99 HHK")
        assertEquals("506578B", atldSpaced.model)
        assertEquals("2024/05/10", atldSpaced.productionDate)

        val evps = PbProtocol.parseBatteryCode("EVPS12E5A9C")
        assertEquals("安徽利维能动力电池有限公司", evps.manufacturer)
        assertEquals("ITR26/70-50E (R6)", evps.model)
        assertEquals("2024/05/10", evps.productionDate)

        val lsjy = PbProtocol.parseBatteryCode("LSJY-1E5A-99-00-T08")
        assertEquals("天津力神聚元新能源科技有限公司", lsjy.manufacturer)
        assertEquals("SP1260110SW", lsjy.model)
        assertEquals("2024/05/10", lsjy.productionDate)

        val lsjyHyphen = PbProtocol.parseBatteryCode("LSJY12E5A-00T0812345")
        assertEquals("SP1260110SW", lsjyHyphen.model)
        assertEquals("2024/05/10", lsjyHyphen.productionDate)

        val eve = PbProtocol.parseBatteryCode("EVE1-1E5A-99-00-038")
        assertEquals("惠州亿纬锂能股份有限公司", eve.manufacturer)
        assertEquals("136079GS3", eve.model)
        assertEquals("2024/05/10", eve.productionDate)

        assertEquals("1260B0CL", PbProtocol.parseBatteryCode("EVE1-1E5A-99-00-028").model)
        val eveHyphen = PbProtocol.parseBatteryCode("EVE112E5A-04112345")
        assertEquals("A54270GS", eveHyphen.model)
        assertEquals("2024/05/10", eveHyphen.productionDate)

        val lwn2Ah2 = PbProtocol.parseBatteryCode("LWN2ABE5A-0AH212345ABH")
        assertEquals("惠州锂威新能源科技有限公司", lwn2Ah2.manufacturer)
        assertEquals("506578", lwn2Ah2.model)
        assertEquals("2024/05/10", lwn2Ah2.productionDate)
        assertEquals("C16280BA", PbProtocol.parseBatteryCode("LWN2ABE5A-0AF712345ABL").model)
        assertEquals("606072A", PbProtocol.parseBatteryCode("LWN2ABE5A-0AE912345ABH").model)
        val lwn2Unknown = PbProtocol.parseBatteryCode("LWN2ABE5A-0ZZZ12345ABH")
        assertEquals("暂未确定", lwn2Unknown.model)
        assertEquals("2024/05/10", lwn2Unknown.productionDate)
        val lwn2Malformed = PbProtocol.parseBatteryCode("LWN2BADFORMAT")
        assertEquals("暂未确定", lwn2Malformed.model)
        assertEquals("-", lwn2Malformed.productionDate)

        val lwn3Ah8 = PbProtocol.parseBatteryCode("LWN3ABE5A-0AH812345ABH")
        assertEquals("浙江锂威能源科技有限公司", lwn3Ah8.manufacturer)
        assertEquals("5351B4", lwn3Ah8.model)
        assertEquals("2024/05/10", lwn3Ah8.productionDate)
        val lwn3Ggd = PbProtocol.parseBatteryCode("LWN3ABE5A-0GGD12345ABL")
        assertEquals("5351B4", lwn3Ggd.model)
        assertEquals("2024/05/10", lwn3Ggd.productionDate)

        val bakbKnown = PbProtocol.parseBatteryCode("BAKBABE5A-045M1234567")
        assertEquals("郑州比克电池有限公司", bakbKnown.manufacturer)
        assertEquals("B21700CB-45M", bakbKnown.model)
        assertEquals("2024/05/10", bakbKnown.productionDate)
        val bakbUnknown = PbProtocol.parseBatteryCode("BAKBABE5A-999Z1234567")
        assertEquals("999Z", bakbUnknown.model)
        assertEquals("2024/05/10", bakbUnknown.productionDate)
        val bakbMalformed = PbProtocol.parseBatteryCode("BAKBBADFORMAT")
        assertEquals("暂未确定", bakbMalformed.model)
        assertEquals("-", bakbMalformed.productionDate)

        val gfc1 = PbProtocol.parseBatteryCode("GFC112E5A99000")
        assertEquals("惠州赣锋锂电科技有限公司", gfc1.manufacturer)
        assertEquals("暂未确定", gfc1.model)
        assertEquals("-", gfc1.productionDate)

        val gfc = PbProtocol.parseBatteryCode("6FC112E5A96P1")
        assertEquals("惠州赣锋锂电科技有限公司", gfc.manufacturer)
        assertEquals("486578S", gfc.model)
        assertEquals("2024/05/10", gfc.productionDate)

        val unknown = PbProtocol.parseBatteryCode("XXXX12E5A99ABC")
        assertEquals("未知厂商(XXXX)", unknown.manufacturer)
        assertEquals("-", unknown.model)
        assertEquals("2024/05/10", unknown.productionDate)

        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12E0A99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12EDA99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12I5A99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD1205A99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12E5I99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12E5O99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12E5Q99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12E5U99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12E5Z99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12F2X99HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD12E4099HHK").productionDate)
        assertEquals("-", PbProtocol.parseBatteryCode("ATLD1").productionDate)
        assertEquals(PbProtocol.Companion.BatteryCodeInfo("-", "-", "-"), PbProtocol.parseBatteryCode("ATL"))
    }

    @Test
    fun fixedAndDynamicInfoAreImmutableDataClasses() {
        val fixedBytes = byteArrayOf(
            0x02, 0x01,
            0x03, 0x02,
            0x00, 0x00,
            0x05, 0x04,
            0x00, 0x00,
            0x02, 0x04,
            0x88.toByte(), 0x13,
            0x21, 0x21,
        )
        val f1 = PbProtocol.FixedInfo.parse(fixedBytes)
        val f2 = PbProtocol.FixedInfo.parse(fixedBytes)
        assertEquals(f1, f2)
        assertEquals(f1.hashCode(), f2.hashCode())
        assertEquals("V1.2", f1.hwText())
        assertEquals("V2.3", f1.bootText())
        assertEquals("V4.5", f1.appText())
        assertEquals(2, f1.cellParallel)
        assertEquals(4, f1.cellSeries)
        assertEquals(5000, f1.singleCellCapacity)
        assertEquals(0x2121, f1.productId)

        val dynBytes = byteArrayOf(
            0xDC.toByte(), 0x05, 0x00, 0x00,
            0xB2.toByte(), 0x3E,
            0x23, 0xFE.toByte(), 0x2D,
            0x9D.toByte(),
            0x03, 0x00,
            80, 98,
            0x10, 0x27,
            0x40, 0x1F,
            0x2A, 0x00,
        )
        val d1 = PbProtocol.DynamicInfo.parse(dynBytes)
        val d2 = PbProtocol.DynamicInfo.parse(dynBytes)
        assertEquals(d1, d2)
        assertEquals(d1.hashCode(), d2.hashCode())
        assertEquals("1500 mA（充电）", d1.currentText())
        assertEquals("16.050 V", d1.voltageText())
        assertEquals(35, d1.cellMaxTemp)
        assertEquals(-2, d1.cellMinTemp)
        assertEquals(45, d1.mosMaxTemp)
        assertEquals(0x9D, d1.lastFaultCode)
        assertEquals(3, d1.faultCount)
        assertEquals(80, d1.soc)
        assertEquals(98, d1.soh)
        assertEquals(10000, d1.fullChargeCapacity)
        assertEquals(8000, d1.remainingCapacity)
        assertEquals(42, d1.cycleCount)
        assertTrue(d1.copy(current = -1500).currentText().contains("放电"))
        assertTrue(d1.copy(current = 0).currentText().contains("静置"))
    }

    @Test
    fun findPreferredDeviceSkipsVirtualAndPrefersCh9347() {
        val virtual = MidiDeviceDescriptor(id = "v", name = "Android MidiManager", manufacturer = "Google")
        val other = MidiDeviceDescriptor(id = "o", name = "Generic USB MIDI", manufacturer = "Acme")
        val ch9347 = MidiDeviceDescriptor(id = "c", name = "USB Serial", product = "WCH CH9347 MIDI")
        val virtualCh9347 = MidiDeviceDescriptor(id = "vc", name = "CH9347", manufacturer = "MIDIMANAGER")

        assertNull(PbProtocol.findPreferredDevice(emptyList()))
        assertNull(PbProtocol.findPreferredDevice(listOf(virtual, virtualCh9347)))
        val ktkupt = MidiDeviceDescriptor(id = "k", name = "CUKTECH PB", manufacturer = "Zimi")
        assertEquals(ch9347, PbProtocol.findPreferredDevice(listOf(virtual, other, ktkupt, ch9347)))
        assertEquals(ktkupt, PbProtocol.findPreferredDevice(listOf(virtual, other, ktkupt)))
        assertEquals(other, PbProtocol.findPreferredDevice(listOf(virtual, other)))
        assertEquals(TransportMode.CH9347, PbProtocol.detectTransportMode(ch9347))
        assertEquals(
            TransportMode.CH9347,
            PbProtocol.detectTransportMode(MidiDeviceDescriptor(id = "c2", name = "usb ch9347 port")),
        )
        assertEquals(TransportMode.KTKUPT, PbProtocol.detectTransportMode(ktkupt))
        assertEquals(
            TransportMode.KTKUPT,
            PbProtocol.detectTransportMode(MidiDeviceDescriptor(id = "k2", name = "KTKUPT MIDI")),
        )
        assertEquals(TransportMode.KTKUPT, PbProtocol.detectTransportMode(other))
        assertEquals(19, PbProtocol.SUPPORTED_PRODUCT_IDS.size)
        assertTrue(0x2121 in PbProtocol.SUPPORTED_PRODUCT_IDS)
        assertTrue(0x214A in PbProtocol.SUPPORTED_PRODUCT_IDS)
        assertTrue(0x2170 in PbProtocol.SUPPORTED_PRODUCT_IDS)
        assertTrue(0x2131 in PbProtocol.SUPPORTED_PRODUCT_IDS)
        assertTrue(0x2171 in PbProtocol.SUPPORTED_PRODUCT_IDS)
        assertEquals("LRPB250P", PbProtocol.modelName(0x2102))
        assertEquals("PB200U-NS", PbProtocol.modelName(0x2103))
        assertEquals("LRPB1055", PbProtocol.modelName(0x214A))
        assertEquals("LPB260SE", PbProtocol.modelName(0x2170))
        assertEquals("BP01S", PbProtocol.modelName(0x2131))
        assertEquals("LRPB100N", PbProtocol.modelName(0x2171))
        assertEquals("酷态科 CP25 电能块（自带线）", PbProtocol.knownProductName(0x2121))
        assertNull(PbProtocol.knownProductName(0x2146))
        assertTrue(PbProtocol.isKnownModel(0x2146))
        assertEquals(false, PbProtocol.isKnownModel(0x9999))
    }

    @Test
    fun ktkuptSysexRoundTripChunkingAndExactBitPacking() {
        assertContentEquals(
            byteArrayOf(0xF0.toByte(), 0x00, 0x22, 0x21, 0x00, 0x00, 0xF7.toByte()),
            PbProtocol.buildKtkUptInit(),
        )
        assertContentEquals(
            byteArrayOf(0xF0.toByte(), 0x00, 0x22, 0x21, 0x02, 0x11, 0x10, 0x25, 0x5A, 0xF7.toByte()),
            PbProtocol.wrapKtkUptSysex(byteArrayOf(0xA5.toByte(), 0x5A)),
        )
        assertContentEquals(
            byteArrayOf(
                0xF0.toByte(), 0x00, 0x22, 0x21, 0x03, 0x11,
                0x04, 0x00, 0x7F, 0x10, 0x2A, 0x00, 0xF7.toByte(),
            ),
            PbProtocol.wrapKtkUptSysex(byteArrayOf(0x00, 0xFF.toByte(), 0xAA.toByte())),
        )

        val samples = listOf(
            ByteArray(0),
            byteArrayOf(0xA5.toByte()),
            byteArrayOf(0xA5.toByte(), 0x5A, 0xAA.toByte(), 0xFF.toByte(), 0x00),
            ByteArray(256) { it.toByte() },
            ByteArray(512) { (it * 7 + 3).toByte() },
        )
        for (sample in samples) {
            val chunks = PbProtocol.wrapKtkUptSysexChunks(sample)
            val stream = chunks.fold(ByteArray(0)) { acc, chunk -> acc + chunk }

            val wholeUnwrapper = PbProtocol.VendorSysexUnwrapper(TransportMode.KTKUPT)
            val wholePlain = mutableListOf<ByteArray>()
            wholeUnwrapper.feed(stream, 0, stream.size, wholePlain)
            assertContentEquals(sample, wholePlain.fold(ByteArray(0)) { acc, c -> acc + c })

            val byteUnwrapper = PbProtocol.VendorSysexUnwrapper(TransportMode.KTKUPT)
            val bytePlain = mutableListOf<ByteArray>()
            for (i in stream.indices) {
                byteUnwrapper.feed(stream, i, 1, bytePlain)
            }
            assertContentEquals(sample, bytePlain.fold(ByteArray(0)) { acc, c -> acc + c })
        }

        assertFailsWith<IllegalArgumentException> {
            PbProtocol.wrapKtkUptSysexChunks(ByteArray(513))
        }

        // Control frame (cmd == 0x00) separated into ctrls; data frames (cmd != 0x00) emitted to plain.
        val initAck = PbProtocol.buildKtkUptInit()
        val initAckWithPayload = PbProtocol.wrapKtkUptSysex(byteArrayOf(0x01, 0x82.toByte()), cmd = PbProtocol.KTKUPT_CMD_INIT)
        val dataFrame = PbProtocol.buildFrame(PbProtocol.CMD_DYNAMIC_INFO, byteArrayOf(0x09, 0xAB.toByte()))
        val wrappedData = PbProtocol.wrapKtkUptSysex(dataFrame, cmd = PbProtocol.KTKUPT_CMD_DATA)
        val customCmdData = PbProtocol.wrapKtkUptSysex(byteArrayOf(0x12, 0x34), cmd = 0x22)
        val mixed = initAck + initAckWithPayload + wrappedData + customCmdData

        val unwrapper = PbProtocol.VendorSysexUnwrapper(TransportMode.KTKUPT)
        val plain = mutableListOf<ByteArray>()
        val ctrls = mutableListOf<PbProtocol.VendorSysexUnwrapper.Ctrl>()
        unwrapper.feed(mixed, 0, mixed.size, plain, ctrls)

        assertEquals(2, ctrls.size)
        assertEquals(PbProtocol.KTKUPT_CMD_INIT, ctrls[0].type)
        assertEquals(0, ctrls[0].payload.size)
        assertEquals(PbProtocol.KTKUPT_CMD_INIT, ctrls[1].type)
        assertContentEquals(byteArrayOf(0x01, 0x82.toByte()), ctrls[1].payload)
        assertContentEquals(
            dataFrame + byteArrayOf(0x12, 0x34),
            plain.fold(ByteArray(0)) { acc, c -> acc + c },
        )
    }
}

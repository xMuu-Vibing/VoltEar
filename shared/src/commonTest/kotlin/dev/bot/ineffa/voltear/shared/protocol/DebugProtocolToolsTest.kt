package dev.bot.ineffa.voltear.shared.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DebugProtocolToolsTest {

    @Test
    fun parseHexBytesAndByteHandlePrefixesDelimitersAndErrors() {
        assertContentEquals(ByteArray(0), DebugProtocolTools.parseHexBytes("   ").getOrThrow())
        assertContentEquals(
            byteArrayOf(0xA5.toByte(), 0x0F, 0x50, 0x05, 0x5A),
            DebugProtocolTools.parseHexBytes("0xa5, 0F; 50\n5 0x5a").getOrThrow(),
        )
        assertContentEquals(
            byteArrayOf(0x01, 0x02, 0xAB.toByte()),
            DebugProtocolTools.parseHexBytes("01:02-ab").getOrThrow(),
        )
        assertTrue(DebugProtocolTools.parseHexBytes("ZZ").isFailure)
        assertTrue(DebugProtocolTools.parseHexBytes("ABC").isFailure)
        assertTrue(DebugProtocolTools.parseHexBytes("0x").isFailure)

        assertEquals(0x50, DebugProtocolTools.parseHexByte("50").getOrThrow())
        assertEquals(0x50, DebugProtocolTools.parseHexByte("0x50").getOrThrow())
        assertEquals(0x0A, DebugProtocolTools.parseHexByte("a").getOrThrow())
        assertTrue(DebugProtocolTools.parseHexByte("").isFailure)
        assertTrue(DebugProtocolTools.parseHexByte("123").isFailure)
        assertTrue(DebugProtocolTools.parseHexByte("GG").isFailure)
    }

    @Test
    fun readOnlyWhitelistProtectsWriteAndControlCommands() {
        val safe = listOf(0x50, 0x51, 0x52, 0x53, 0x54, 0x55, 0x58, 0x59)
        for (cmd in safe) {
            assertTrue(DebugProtocolTools.isReadOnlySafeCommand(cmd), "Expected 0x${cmd.toString(16)} to be safe")
        }
        val risky = listOf(0x56, 0x57, 0x60, 0x61, 0x00, 0x99, 0xFF)
        for (cmd in risky) {
            assertFalse(DebugProtocolTools.isReadOnlySafeCommand(cmd), "Expected 0x${cmd.toString(16)} to be risky")
        }
    }

    @Test
    fun buildCommandPreviewSupportsBothModesAndRejectsOversizedPayload() {
        val ch = DebugProtocolTools.buildCommandPreview(
            command = PbProtocol.CMD_FIXED_INFO,
            payload = ByteArray(0),
            mode = TransportMode.CH9347,
        ).getOrThrow()
        assertTrue(ch.rawFrameHex.startsWith("A5 0F 50 00"))
        assertEquals(1, ch.sysexPacketsHex.size)
        assertTrue(ch.sysexPacketsHex[0].startsWith("F0 00 22 21 00"))

        val kt = DebugProtocolTools.buildCommandPreview(
            command = PbProtocol.CMD_BATTERY_CODE,
            payload = byteArrayOf(0x01),
            mode = TransportMode.KTKUPT,
        ).getOrThrow()
        assertTrue(kt.rawFrameHex.startsWith("A5 0F 53 01 01"))
        assertEquals(1, kt.sysexPacketsHex.size)
        assertTrue(kt.sysexPacketsHex[0].startsWith("F0 00 22 21"))

        assertTrue(
            DebugProtocolTools.buildCommandPreview(
                command = 0x50,
                payload = ByteArray(600),
                mode = TransportMode.CH9347,
            ).isFailure,
        )
    }

    @Test
    fun inspectRawBytesAutoDetectsSysexRawControlAndBadCrc() {
        val ch = DebugProtocolTools.inspectRawBytes(
            DebugProtocolTools.SAMPLE_CH9347_FIXED_HEX,
            FrameInspectMode.AUTO,
        ).getOrThrow()
        assertTrue(ch.detectedModeLabel.contains("CH9347"))
        assertEquals(1, ch.frames.size)
        assertTrue(ch.frames[0].crcValid)
        assertEquals(PbProtocol.CMD_FIXED_INFO, ch.frames[0].cmd)
        assertTrue(ch.frames[0].summary.contains("LPB200-JD"))

        val kt = DebugProtocolTools.inspectRawBytes(
            DebugProtocolTools.SAMPLE_KTKUPT_DYNAMIC_HEX,
            FrameInspectMode.AUTO,
        ).getOrThrow()
        assertTrue(kt.detectedModeLabel.contains("KTKUPT"))
        assertEquals(1, kt.frames.size)
        assertTrue(kt.frames[0].crcValid)
        assertEquals(PbProtocol.CMD_DYNAMIC_INFO, kt.frames[0].cmd)
        assertTrue(kt.frames[0].summary.contains("80%"))

        val raw = DebugProtocolTools.inspectRawBytes(
            DebugProtocolTools.SAMPLE_RAW_CELLS_HEX,
            FrameInspectMode.AUTO,
        ).getOrThrow()
        assertTrue(raw.detectedModeLabel.contains("裸帧"))
        assertEquals(1, raw.frames.size)
        assertTrue(raw.frames[0].crcValid)
        assertTrue(raw.frames[0].summary.contains("压差 15 mV"))

        val ctrlBytes = PbProtocol.buildVendorCtrl(0x55, byteArrayOf(0x01, 0x02, 0x03), 3)
        val ctrlResult = DebugProtocolTools.inspectRawBytes(
            PbProtocol.hex(ctrlBytes, 0, ctrlBytes.size),
            FrameInspectMode.AUTO,
        ).getOrThrow()
        assertEquals(1, ctrlResult.controlFrames.size)
        assertEquals(0x55, ctrlResult.controlFrames[0].type)

        // Corrupt CRC on raw frame and verify crcValid == false.
        val validRaw = DebugProtocolTools.parseHexBytes(DebugProtocolTools.SAMPLE_RAW_CELLS_HEX).getOrThrow()
        validRaw[validRaw.size - 2] = (validRaw[validRaw.size - 2].toInt() xor 0xFF).toByte()
        val badCrc = DebugProtocolTools.inspectRawBytes(
            PbProtocol.hex(validRaw, 0, validRaw.size),
            FrameInspectMode.RAW_FRAME,
        ).getOrThrow()
        assertEquals(1, badCrc.frames.size)
        assertFalse(badCrc.frames[0].crcValid)
        assertTrue(DebugProtocolTools.inspectRawBytes("   ", FrameInspectMode.AUTO).isFailure)
    }

    @Test
    fun formatFrameSummaryCoversKeyCommands() {
        val batteryData = byteArrayOf(0x00) + "ATLD12E5A99HHK".encodeToByteArray()
        val batterySummary = DebugProtocolTools.formatFrameSummary(PbProtocol.Frame(PbProtocol.CMD_BATTERY_CODE, batteryData))
        assertTrue(batterySummary.contains("ATLD12E5A99HHK"))
        assertTrue(batterySummary.contains("506578B"))

        val faultEmpty = DebugProtocolTools.formatFrameSummary(PbProtocol.Frame(PbProtocol.CMD_FAULT_RESET, byteArrayOf(0x01)))
        assertTrue(faultEmpty.contains("无记录"))

        val faultPayload = byteArrayOf(
            0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x03,
            0x9D.toByte(), 0x37, 0xFB.toByte(),
        )
        val faultSummary = DebugProtocolTools.formatFrameSummary(PbProtocol.Frame(PbProtocol.CMD_FAULT_RECORD, faultPayload))
        assertTrue(faultSummary.contains("放电高温保护"))
        assertTrue(faultSummary.contains("55℃"))
    }
}

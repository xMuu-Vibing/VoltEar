package dev.bot.ineffa.voltear.shared

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny
import kotlin.js.js

/** Browser USB-MIDI transport backed by Web MIDI and SysEx permission. */
@OptIn(ExperimentalWasmJsInterop::class)
class WebMidiTransport : MidiTransport {
    private var access: JsAny? = null
    private var input: JsAny? = null
    private var output: JsAny? = null

    override suspend fun listDevices(): List<MidiDeviceDescriptor> {
        val midiAccess = ensureAccess()
        val count = midiInputCount(midiAccess)
        return (0 until count)
            .map { index -> midiDeviceDescriptor(midiAccess, index) }
            .filter { it.inputId.isNotEmpty() && it.outputId.isNotEmpty() }
    }

    override suspend fun open(device: MidiDeviceDescriptor, receiver: MidiMessageReceiver) {
        close()
        val midiAccess = ensureAccess()
        val inputPort = midiInputPort(midiAccess, device.inputId)
            ?: error("MIDI input is no longer available: ${device.name}")
        val outputPort = midiOutputPort(midiAccess, device.outputId)
            ?: error("MIDI output is no longer available: ${device.name}")
        input = inputPort
        output = outputPort
        attachMidiInput(inputPort) { hex ->
            if (hex.isNotEmpty()) {
                receiver.onMessage(hexToBytes(hex))
            }
        }
        try {
            suspendCoroutine<Unit> { continuation ->
                openMidiPorts(
                    input = inputPort,
                    output = outputPort,
                    onSuccess = { continuation.resume(Unit) },
                    onFailure = { message ->
                        continuation.resumeWithException(IllegalStateException(message))
                    },
                )
            }
        } catch (e: Throwable) {
            releasePorts()
            throw e
        }
    }

    override suspend fun send(data: ByteArray) {
        if (data.isEmpty()) return
        val midiOutput = output ?: error("MIDI device is not open")
        sendMidi(midiOutput, bytesToHex(data))
    }

    override suspend fun close() {
        releasePorts()
    }

    override fun dispose() {
        releasePorts()
        access = null
    }

    private fun releasePorts() {
        val currentInput = input
        val currentOutput = output
        input = null
        output = null
        if (currentInput != null) {
            detachMidiInput(currentInput)
            closeMidiPort(currentInput)
        }
        if (currentOutput != null && currentOutput !== currentInput) {
            closeMidiPort(currentOutput)
        }
    }

    private suspend fun ensureAccess(): JsAny {
        access?.let { return it }
        return suspendCoroutine { continuation ->
            requestMidiAccess(
                onSuccess = { value ->
                    access = value
                    continuation.resume(value)
                },
                onFailure = { message ->
                    continuation.resumeWithException(IllegalStateException(message))
                },
            )
        }
    }
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun requestMidiAccess(
    onSuccess: (JsAny) -> Unit,
    onFailure: (String) -> Unit,
): Unit = js(
    """(() => { if (typeof navigator === 'undefined' || typeof navigator.requestMIDIAccess !== 'function') { onFailure('Web MIDI is not supported in this browser'); return; } navigator.requestMIDIAccess({ sysex: true }).then(onSuccess).catch(error => onFailure((error && error.message) || 'Web MIDI access was denied')); })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun midiInputCount(access: JsAny): Int =
    js("Array.from(access.inputs.values()).filter(p => !p.state || p.state === 'connected').length")

@OptIn(ExperimentalWasmJsInterop::class)
private fun midiDeviceDescriptor(access: JsAny, index: Int): MidiDeviceDescriptor {
    val raw = midiDeviceFields(access, index)
    if (raw.isEmpty()) {
        return MidiDeviceDescriptor(id = "", name = "", inputId = "", outputId = "")
    }
    val fields = raw.split('\u0001')
    return MidiDeviceDescriptor(
        id = fields.getOrElse(0) { "" },
        inputId = fields.getOrElse(0) { "" },
        outputId = fields.getOrElse(1) { "" },
        name = fields.getOrElse(2) { "" },
        manufacturer = fields.getOrElse(3) { "" },
        product = fields.getOrElse(4) { "" },
    )
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun midiDeviceFields(access: JsAny, index: Int): String = js(
    """(() => { const inputs = Array.from(access.inputs.values()).filter(p => !p.state || p.state === 'connected'); const i = inputs[index]; if (!i) return ''; const outputs = Array.from(access.outputs.values()).filter(p => !p.state || p.state === 'connected'); const iName = (i.name || '').trim(); const iMfc = (i.manufacturer || '').trim(); const norm = s => (s || '').trim().toLowerCase().replace(/[\s_-]*(midi\s*)?(in|out|input|output)$/i, '').trim(); const iNorm = norm(iName); const o = outputs.find(p => p.id && p.id === i.id) || outputs.find(p => iNorm !== '' && norm(p.name) === iNorm && (p.manufacturer || '').trim() === iMfc) || outputs.find(p => (p.name || '').trim() === iName && (p.manufacturer || '').trim() === iMfc) || ((inputs.length === 1 && outputs.length === 1) ? outputs[0] : null); const oName = o ? (o.name || '').trim() : ''; const product = (oName !== '' && oName !== iName) ? oName : iName; return [i.id || '', o ? (o.id || '') : '', iName, iMfc, product].join('\u0001'); })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun midiInputPort(access: JsAny, id: String): JsAny? = js(
    """Array.from(access.inputs.values()).find(p => p.id === id) || null""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun midiOutputPort(access: JsAny, id: String): JsAny? = js(
    """Array.from(access.outputs.values()).find(p => p.id === id) || null""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun openMidiPorts(
    input: JsAny,
    output: JsAny,
    onSuccess: () -> Unit,
    onFailure: (String) -> Unit,
): Unit = js(
    """(() => { const openOne = p => (p && typeof p.open === 'function') ? Promise.resolve(p.open()) : Promise.resolve(); Promise.all(output === input ? [openOne(input)] : [openOne(input), openOne(output)]).then(() => onSuccess()).catch(error => onFailure((error && error.message) || 'Failed to open Web MIDI ports')); })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun attachMidiInput(input: JsAny, receiver: (String) -> Unit): Unit = js(
    """(() => { input.onmidimessage = event => { if (!event || !event.data) return; receiver(Array.from(event.data).map(v => v.toString(16).padStart(2, '0')).join('')); }; })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun detachMidiInput(input: JsAny): Unit = js(
    """(() => { try { input.onmidimessage = null; } catch (_) {} })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun sendMidi(output: JsAny, hex: String): Unit = js(
    """(() => { if (!hex || hex.length === 0) return; const parts = hex.match(/.{1,2}/g); if (!parts || parts.length === 0) return; output.send(new Uint8Array(parts.map(byte => parseInt(byte, 16)))); })()""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun closeMidiPort(port: JsAny): Unit = js(
    """(() => { try { if (port && typeof port.close === 'function') port.close(); } catch (_) {} })()""",
)

private fun bytesToHex(data: ByteArray): String = buildString(data.size * 2) {
    data.forEach { append((it.toInt() and 0xFF).toString(16).padStart(2, '0')) }
}

private fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { index ->
    hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
}

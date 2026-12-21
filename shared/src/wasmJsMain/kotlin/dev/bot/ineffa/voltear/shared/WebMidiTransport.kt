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
        return (0 until count).map { index ->
            midiDeviceDescriptor(midiAccess, index)
        }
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
        attachMidiInput(inputPort) { hex -> receiver.onMessage(hexToBytes(hex)) }
    }

    override suspend fun send(data: ByteArray) {
        val midiOutput = output ?: error("MIDI device is not open")
        sendMidi(midiOutput, bytesToHex(data))
    }

    override suspend fun close() {
        input?.let(::closeMidiPort)
        output?.let(::closeMidiPort)
        input = null
        output = null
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
    """navigator.requestMIDIAccess({ sysex: true }).then(onSuccess).catch(error => onFailure(error.message || 'Web MIDI access was denied'))""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun midiInputCount(access: JsAny): Int = js("Array.from(access.inputs.values()).length")

@OptIn(ExperimentalWasmJsInterop::class)
private fun midiDeviceDescriptor(access: JsAny, index: Int): MidiDeviceDescriptor {
    val fields = midiDeviceFields(access, index).split('\u0001')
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
    """(() => { const i = Array.from(access.inputs.values())[index]; const o = Array.from(access.outputs.values()).find(p => p.name === i.name && p.manufacturer === i.manufacturer); return [i.id, o ? o.id : '', i.name || '', i.manufacturer || '', i.name || ''].join('\u0001'); })()""",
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
private fun attachMidiInput(input: JsAny, receiver: (String) -> Unit): Unit = js(
    """input.onmidimessage = event => receiver(Array.from(event.data).map(v => v.toString(16).padStart(2, '0')).join(''))""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun sendMidi(output: JsAny, hex: String): Unit = js(
    """output.send(new Uint8Array(hex.match(/.{1,2}/g).map(byte => parseInt(byte, 16))))""",
)

@OptIn(ExperimentalWasmJsInterop::class)
private fun closeMidiPort(port: JsAny): Unit = js("port.close()")

private fun bytesToHex(data: ByteArray): String = buildString(data.size * 2) {
    data.forEach { append((it.toInt() and 0xFF).toString(16).padStart(2, '0')) }
}

private fun hexToBytes(hex: String): ByteArray = ByteArray(hex.length / 2) { index ->
    hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
}

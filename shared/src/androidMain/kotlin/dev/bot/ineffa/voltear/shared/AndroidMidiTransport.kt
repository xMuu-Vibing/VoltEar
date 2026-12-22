package dev.bot.ineffa.voltear.shared

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.HandlerThread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

/** Android USB-MIDI transport backed by [MidiManager]. */
class AndroidMidiTransport(context: Context) : MidiTransport {
    private val midiManager =
        requireNotNull(context.getSystemService(Context.MIDI_SERVICE) as? MidiManager) {
            "Android MIDI service is unavailable"
        }
    private val lock = Any()
    private val thread = HandlerThread("voltear-midi").also { it.start() }
    private val handler = Handler(thread.looper)

    private var device: MidiDevice? = null
    private var inputPort: MidiInputPort? = null
    private var outputPort: MidiOutputPort? = null
    private var disposed = false

    override suspend fun listDevices(): List<MidiDeviceDescriptor> =
        midiManager.devices
            .filter { it.type == MidiDeviceInfo.TYPE_USB && it.inputPortCount > 0 && it.outputPortCount > 0 }
            .map { it.toDescriptor() }

    override suspend fun open(device: MidiDeviceDescriptor, receiver: MidiMessageReceiver) {
        synchronized(lock) {
            check(!disposed) { "MIDI transport has been disposed" }
        }
        close()

        val info = midiManager.devices.firstOrNull { it.id.toString() == device.id }
            ?: error("MIDI device is no longer available: ${device.name}")

        val opened = suspendCoroutine { continuation ->
            midiManager.openDevice(info, object : MidiManager.OnDeviceOpenedListener {
                override fun onDeviceOpened(openedDevice: MidiDevice?) {
                    if (openedDevice == null) {
                        continuation.resumeWithException(IllegalStateException("Unable to open MIDI device"))
                    } else {
                        continuation.resume(openedDevice)
                    }
                }
            }, handler)
        }

        if (synchronized(lock) { disposed }) {
            runCatching { opened.close() }
            error("MIDI transport has been disposed")
        }

        val input = opened.openInputPort(0)
            ?: run {
                runCatching { opened.close() }
                error("MIDI device has no input port")
            }
        val output = opened.openOutputPort(0)
            ?: run {
                runCatching { input.close() }
                runCatching { opened.close() }
                error("MIDI device has no output port")
            }

        try {
            output.connect(object : MidiReceiver() {
                override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
                    if (count > 0) {
                        receiver.onMessage(msg.copyOfRange(offset, offset + count))
                    }
                }
            })
        } catch (e: Throwable) {
            runCatching { output.close() }
            runCatching { input.close() }
            runCatching { opened.close() }
            throw e
        }

        synchronized(lock) {
            if (disposed) {
                runCatching { output.close() }
                runCatching { input.close() }
                runCatching { opened.close() }
                error("MIDI transport has been disposed")
            }
            this.device = opened
            this.inputPort = input
            this.outputPort = output
        }
    }

    override suspend fun send(data: ByteArray) {
        if (data.isEmpty()) return
        val port = synchronized(lock) {
            check(!disposed) { "MIDI transport has been disposed" }
            inputPort
        } ?: error("MIDI device is not open")
        port.send(data, 0, data.size)
    }

    override suspend fun close() {
        closePorts()
    }

    override fun dispose() {
        val shouldQuit: Boolean
        synchronized(lock) {
            shouldQuit = !disposed
            disposed = true
        }
        closePorts()
        if (shouldQuit) {
            runCatching { thread.quitSafely() }
        }
    }

    private fun closePorts() {
        val out: MidiOutputPort?
        val inp: MidiInputPort?
        val dev: MidiDevice?
        synchronized(lock) {
            out = outputPort
            inp = inputPort
            dev = device
            outputPort = null
            inputPort = null
            device = null
        }
        runCatching { out?.close() }
        runCatching { inp?.close() }
        runCatching { dev?.close() }
    }

    private fun MidiDeviceInfo.toDescriptor(): MidiDeviceDescriptor = MidiDeviceDescriptor(
        id = id.toString(),
        name = properties.getString(MidiDeviceInfo.PROPERTY_NAME).orEmpty(),
        manufacturer = properties.getString(MidiDeviceInfo.PROPERTY_MANUFACTURER).orEmpty(),
        product = properties.getString(MidiDeviceInfo.PROPERTY_PRODUCT).orEmpty(),
    )
}

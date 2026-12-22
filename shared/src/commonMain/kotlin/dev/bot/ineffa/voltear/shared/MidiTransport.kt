package dev.bot.ineffa.voltear.shared

/** A device exposed by a platform MIDI implementation. */
data class MidiDeviceDescriptor(
    val id: String,
    val name: String,
    val manufacturer: String = "",
    val product: String = "",
    val inputId: String = id,
    val outputId: String = id,
)

/** Receives raw MIDI bytes from the currently opened device. */
fun interface MidiMessageReceiver {
    fun onMessage(data: ByteArray)
}

/** Platform boundary for Android MIDI and browser Web MIDI. */
interface MidiTransport {
    suspend fun listDevices(): List<MidiDeviceDescriptor>

    suspend fun open(device: MidiDeviceDescriptor, receiver: MidiMessageReceiver)

    suspend fun send(data: ByteArray)

    suspend fun close()

    fun dispose() {}
}

package labs.cerberus.plugins.bridge

import io.github.jaredmdobson.concentus.*
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicLong

const val SAMPLES = 1920 // 48 kHz, stereo, 20 ms

/** Callbacks only copy into bounded queues. Decoding/mixing runs on the audio worker. */
class AudioMixer(private val self: Long, private val heard: (Long) -> Unit = {}, private val clock: () -> Long = System::nanoTime) {
    private data class Input(val user: Long, val opus: ByteArray, val sequence: Int?, val time: Long)
    private data class Chunk(val pcm: ShortArray, var offset: Int, val time: Long)
    private class Speaker {
        val decoder = OpusDecoder(48000, 2)
        val chunks = ArrayDeque<Chunk>()
        var samples = 0
        var last = 0L
        var sequence: Int? = null
    }
    private val incoming = ArrayBlockingQueue<Input>(128)
    private val speakers = linkedMapOf<Long, Speaker>()
    val dropped = AtomicLong()
    val invalid = AtomicLong()
    val received = AtomicLong()
    fun offer(user: Long, opus: ByteArray, sequence: Int? = null) {
        if (user == self || user == 0L) return
        if (opus.size !in 1..1275) { invalid.incrementAndGet(); return }
        received.incrementAndGet()
        val item = Input(user, opus.copyOf(), sequence, clock())
        if (!incoming.offer(item)) { incoming.poll(); dropped.incrementAndGet(); incoming.offer(item) }
    }
    fun mix(volume: Int): ShortArray? {
        require(volume in 0..200)
        val now = clock()
        speakers.entries.removeIf { now - it.value.last > 2_000_000_000L }
        repeat(128) {
            val item = incoming.poll() ?: return@repeat
            if (now - item.time > 160_000_000L) { dropped.incrementAndGet(); return@repeat }
            if (item.user !in speakers && speakers.size >= 64) { dropped.incrementAndGet(); return@repeat }
            val speaker = speakers.getOrPut(item.user, ::Speaker)
            val previous = speaker.sequence
            if (item.sequence != null && previous != null && ((item.sequence - previous) and 65535) !in 1..32767) {
                dropped.incrementAndGet(); return@repeat
            }
            speaker.sequence = item.sequence
            speaker.last = now
            try {
                val pcm = ShortArray(5760 * 2) // Opus: 2.5..120 ms, mono or stereo.
                val count = speaker.decoder.decode(item.opus, 0, item.opus.size, pcm, 0, 5760, false) * 2
                speaker.chunks.addLast(Chunk(pcm.copyOf(count), 0, item.time)); speaker.samples += count
                while (speaker.samples > SAMPLES * 6 && speaker.chunks.isNotEmpty()) {
                    val old = speaker.chunks.removeFirst(); speaker.samples -= old.pcm.size - old.offset; dropped.incrementAndGet()
                }
            } catch (_: Exception) { invalid.incrementAndGet(); speaker.decoder.resetState() }
        }
        val sum = IntArray(SAMPLES)
        var active = false
        for ((id, speaker) in speakers) {
            while (speaker.chunks.firstOrNull()?.let { now - it.time > 160_000_000L } == true) {
                val old = speaker.chunks.removeFirst(); speaker.samples -= old.pcm.size - old.offset; dropped.incrementAndGet()
            }
            var offset = 0
            var power = 0L
            while (offset < SAMPLES && speaker.chunks.isNotEmpty()) {
                active = true
                val chunk = speaker.chunks.first()
                val length = minOf(SAMPLES - offset, chunk.pcm.size - chunk.offset)
                repeat(length) {
                    val sample = chunk.pcm[chunk.offset + it].toInt()
                    sum[offset + it] += sample; power += sample.toLong() * sample
                }
                offset += length; chunk.offset += length; speaker.samples -= length
                if (chunk.offset == chunk.pcm.size) speaker.chunks.removeFirst()
            }
            if (volume > 0 && offset > 0 && power / offset * volume * volume / 10000 > 120L * 120L) heard(id)
        }
        return if (!active || volume == 0) null else ShortArray(SAMPLES) { (sum[it].toLong() * volume / 100).coerceIn(-32768, 32767).toShort() }
    }
    fun clear() { incoming.clear(); speakers.clear() }
}

class BridgeEncoder {
    private val encoder = OpusEncoder(48000, 2, OpusApplication.OPUS_APPLICATION_AUDIO).apply { bitrate = 96000; complexity = 5 }
    fun encode(pcm: ShortArray): ByteArray {
        require(pcm.size == SAMPLES)
        val out = ByteArray(1275)
        return out.copyOf(encoder.encode(pcm, 0, 960, out, 0, out.size))
    }
}

package labs.cerberus.plugins.bridge

import io.github.jaredmdobson.concentus.*
import labs.cerberus.ts.voice.VoiceConnection
import java.nio.ByteBuffer
import kotlin.math.*
import kotlin.test.*

fun tone(hz: Double = 440.0, amplitude: Double = 5000.0, samples: Int = SAMPLES) = ShortArray(samples) { (sin((it / 2) * 2 * PI * hz / 48000) * amplitude).toInt().toShort() }
fun energy(samples: ShortArray) = samples.map { it.toDouble() * it }.average()
fun decode(packet: ByteArray): ShortArray {
    val out = ShortArray(11520)
    val count = OpusDecoder(48000, 2).decode(packet, 0, packet.size, out, 0, 5760, false)
    return out.copyOf(count * 2)
}
class FakeTs : VoiceConnection {
    override var isConnected = true
    override val clientId = 7
    override var paused = false
    override var bufferedPackets = 0
    var cleared = 0
    var listener: ((Int, ByteArray) -> Unit)? = null
    val sent = mutableListOf<ByteArray>()
    override fun move(channelId: Int, password: String?) {}
    override fun sendOpus(packet: ByteArray) { sent += packet }
    override fun clearAudio() { cleared++; bufferedPackets = 0 }
    override fun onOpus(listener: (Int, ByteArray) -> Unit): AutoCloseable { this.listener = listener; return AutoCloseable { this.listener = null } }
    override fun privateMessage(clientId: Int, message: String) = error("No messages allowed")
    override fun close() { isConnected = false }
}
class FakeDiscord : DiscordPort {
    override val selfId = 8L
    override var connected = true
    var listener: (Long, ByteArray, Int) -> Unit = { _, _, _ -> }
    var output: () -> ByteBuffer? = { null }
    override fun receive(listener: (Long, ByteArray, Int) -> Unit) { this.listener = listener }
    override fun sender(available: () -> ByteBuffer?) { output = available }
    override fun close() { connected = false }
    fun take() = output()?.let { b -> ByteArray(b.remaining()).also(b::get) }
}
class AudioTest {
    @Test fun `both directions carry decoded mixed audio and never forward own packets`() {
        val ts = FakeTs(); val discord = FakeDiscord()
        AudioRelay(ts, discord, { BridgeSettings() }).use { relay ->
            val a = BridgeEncoder().encode(tone(440.0)); val b = BridgeEncoder().encode(tone(880.0))
            ts.listener!!(7, a); discord.listener(8, b, 1)
            relay.tick(); assertNull(discord.take()); assertTrue(ts.sent.isEmpty())
            ts.listener!!(10, a); ts.listener!!(11, b)
            discord.listener(12, a, 1); discord.listener(13, b, 1)
            relay.tick()
            val outgoingDiscord = decode(assertNotNull(discord.take()))
            val outgoingTs = decode(ts.sent.single())
            assertEquals(SAMPLES, outgoingDiscord.size); assertTrue(energy(outgoingDiscord) > 500_000)
            assertTrue(energy(outgoingTs) > 500_000)
            relay.tick(); assertNull(discord.take()); assertEquals(1, ts.sent.size)
            assertEquals(2, relay.counters().discordReceived); assertEquals(2, relay.counters().teamSpeakReceived)
        }
        assertNull(ts.listener)
    }
    @Test fun `the two capture paths cannot be swapped or mixed back together`() {
        val ts = FakeTs(); val discord = FakeDiscord()
        fun power(pcm: ShortArray, hz: Double): Double {
            var re = 0.0; var im = 0.0
            for (i in 200 until 960) {
                val phase = i * 2 * PI * hz / 48000
                re += pcm[i * 2] * cos(phase); im += pcm[i * 2] * sin(phase)
            }
            return re * re + im * im
        }
        AudioRelay(ts, discord, { BridgeSettings() }).use { relay ->
            ts.listener!!(1, BridgeEncoder().encode(tone(440.0)))
            discord.listener(2, BridgeEncoder().encode(tone(2000.0)), 1)
            relay.tick()
            val discordAudio = decode(assertNotNull(discord.take()))
            val tsAudio = decode(ts.sent.single())
            assertTrue(power(discordAudio, 440.0) > power(discordAudio, 2000.0) * 10)
            assertTrue(power(tsAudio, 2000.0) > power(tsAudio, 440.0) * 10)
        }
    }
    @Test fun `per-speaker decoders add concurrent speakers and clip after gain`() {
        val a = BridgeEncoder().encode(tone(amplitude = 16000.0))
        val one = AudioMixer(99); one.offer(1, a); val base = assertNotNull(one.mix(100))
        val two = AudioMixer(99); two.offer(1, a); two.offer(2, a); val combined = assertNotNull(two.mix(200))
        assertTrue(energy(combined) > energy(base) * 2)
        assertTrue(combined.any { it == Short.MAX_VALUE || it == Short.MIN_VALUE })
    }
    @Test fun `volume zero drains audio and stale speech is discarded`() {
        var now = 0L; val mixer = AudioMixer(9) { now }
        val packet = BridgeEncoder().encode(tone())
        mixer.offer(1, packet); assertNull(mixer.mix(0)); assertNull(mixer.mix(100))
        mixer.offer(1, packet); now = 200_000_000L
        assertNull(mixer.mix(100)); assertTrue(mixer.dropped.get() > 0)
    }
    @Test fun `encoded ingress and output queues stay bounded`() {
        val ts = FakeTs(); val discord = FakeDiscord(); val packet = BridgeEncoder().encode(tone())
        AudioRelay(ts, discord, { BridgeSettings() }).use { relay ->
            repeat(300) { ts.listener!!(1, packet) }
            relay.tick(); assertTrue(relay.counters().dropped > 0)
            repeat(20) { ts.listener!!(1, packet); relay.tick() }
            assertNotNull(discord.take()); assertNotNull(discord.take()); assertNotNull(discord.take()); assertNull(discord.take())
            ts.bufferedPackets = 10; discord.listener(20, packet, 1); relay.tick()
            assertTrue(ts.cleared > 0); assertEquals(1, ts.sent.size)
        }
    }
    @Test fun `duplicate late and wrapped discord sequences are handled`() {
        val mixer = AudioMixer(9); val packet = BridgeEncoder().encode(tone())
        mixer.offer(1, packet, 65535); assertNotNull(mixer.mix(100))
        mixer.offer(1, packet, 0); assertNotNull(mixer.mix(100))
        mixer.offer(1, packet, 0); mixer.offer(1, packet, 65535)
        assertNull(mixer.mix(100)); assertEquals(2, mixer.dropped.get())
    }
    @Test fun `variable-duration mono opus is expanded and split into stereo 20ms frames`() {
        val pcm = ShortArray(1920) { (sin(it * 2 * PI * 440 / 48000) * 4000).toInt().toShort() }
        val encoder = OpusEncoder(48000, 1, OpusApplication.OPUS_APPLICATION_VOIP)
        val buffer = ByteArray(1275); val size = encoder.encode(pcm, 0, 1920, buffer, 0, buffer.size)
        val mixer = AudioMixer(9); mixer.offer(1, buffer.copyOf(size))
        val first = assertNotNull(mixer.mix(100)); val second = assertNotNull(mixer.mix(100))
        assertEquals(SAMPLES, first.size); assertTrue(energy(second) > 10000)
        assertTrue(first.indices.step(2).all { first[it] == first[it + 1] }); assertNull(mixer.mix(100))
    }
    @Test fun `invalid packets do not kill audio worker or leak into output`() {
        val mixer = AudioMixer(9); mixer.offer(1, ByteArray(1276)); mixer.offer(1, byteArrayOf(3))
        assertNull(mixer.mix(100)); assertTrue(mixer.invalid.get() >= 1)
        mixer.offer(2, BridgeEncoder().encode(tone())); assertNotNull(mixer.mix(100))
    }
    @Test fun `disconnected endpoints flush pending speech`() {
        val ts = FakeTs(); val discord = FakeDiscord(); val packet = BridgeEncoder().encode(tone())
        AudioRelay(ts, discord, { BridgeSettings() }).use { relay ->
            ts.listener!!(1, packet); discord.connected = false; relay.tick()
            discord.connected = true; relay.tick(); assertNull(discord.take())
        }
    }
}

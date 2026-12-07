package labs.cerberus.plugins.bridge

import labs.cerberus.ts.voice.VoiceConnection
import java.nio.ByteBuffer
import java.util.concurrent.*
import java.util.concurrent.atomic.*

interface DiscordPort : AutoCloseable {
    val selfId: Long
    val connected: Boolean
    val terminalFailure: Boolean get() = false
    val canDisplaySpeakers: Boolean get() = false
    fun speakerName(id: Long): String = "#$id"
    fun displaySpeakers(label: String?): CompletionStage<*> = CompletableFuture.failedFuture<Void>(UnsupportedOperationException())
    fun receive(listener: (Long, ByteArray, Int) -> Unit)
    fun sender(available: () -> ByteBuffer?)
}

data class AudioCounters(val teamSpeakReceived: Long, val discordReceived: Long, val toDiscord: Long,
    val toTeamSpeak: Long, val dropped: Long, val invalid: Long)

/** Separate capture paths: sent packets can never be fed directly into the opposite input. */
class AudioRelay(private val ts: VoiceConnection, private val discord: DiscordPort, private val volumes: () -> BridgeSettings) : AutoCloseable {
    val tsActivity = SpeakerActivity()
    val discordActivity = SpeakerActivity()
    private val tsMix = AudioMixer(ts.clientId.toLong(), heard = tsActivity::heard)
    private val discordMix = AudioMixer(discord.selfId, heard = discordActivity::heard)
    private val tsEncoder = BridgeEncoder()
    private val discordEncoder = BridgeEncoder()
    private data class Outgoing(val packet: ByteArray, val time: Long)
    private val output = ArrayBlockingQueue<Outgoing>(3)
    private val toDiscord = AtomicLong()
    private val toTs = AtomicLong()
    private val closed = AtomicBoolean()
    private val failed = AtomicBoolean()
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "discord-bridge-audio").apply { isDaemon = true } }
    private val subscription = ts.onOpus { user, opus -> if (!closed.get()) tsMix.offer(user.toLong(), opus) }
    init {
        discord.receive { user, opus, sequence -> if (!closed.get()) discordMix.offer(user, opus, sequence) }
        discord.sender {
            var next = output.poll()
            while (next != null && System.nanoTime() - next.time > 100_000_000L) next = output.poll()
            next?.let { ByteBuffer.wrap(it.packet) }
        }
    }
    val healthy get() = !failed.get() && !closed.get()
    fun start() {
        var lastTick = 0L
        worker.scheduleAtFixedRate({
            // Skip overdue scheduler catch-up calls instead of bursting old speech after a GC pause.
            val now = System.nanoTime()
            if (lastTick != 0L && now - lastTick < 10_000_000L) return@scheduleAtFixedRate
            lastTick = now
            try { tick() } catch (_: Exception) { failed.set(true) }
        }, 0, 20, TimeUnit.MILLISECONDS)
    }
    /** Public for deterministic integration tests using the real codecs and fake transport endpoints. */
    @Synchronized fun tick() {
        if (closed.get() || !discord.connected || !ts.isConnected) { output.clear(); tsMix.clear(); discordMix.clear(); tsActivity.clear(); discordActivity.clear(); return }
        val settings = volumes()
        tsMix.mix(settings.toDiscordVolume)?.let {
            val next = Outgoing(discordEncoder.encode(it), System.nanoTime())
            if (!output.offer(next)) { output.poll(); output.offer(next) }
            toDiscord.incrementAndGet()
        }
        discordMix.mix(settings.toTeamSpeakVolume)?.let {
            // Framework's TS microphone owns the clock. Never let its 400 ms queue add stale speech.
            if (ts.bufferedPackets >= 3) ts.clearAudio()
            ts.sendOpus(tsEncoder.encode(it)); toTs.incrementAndGet()
        }
    }
    fun counters() = AudioCounters(tsMix.received.get(), discordMix.received.get(), toDiscord.get(), toTs.get(),
        tsMix.dropped.get() + discordMix.dropped.get(), tsMix.invalid.get() + discordMix.invalid.get())
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        subscription.close(); worker.shutdownNow()
        synchronized(this) { output.clear(); tsMix.clear(); discordMix.clear() }
        tsActivity.clear(); discordActivity.clear()
        ts.clearAudio()
    }
}

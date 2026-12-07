package labs.cerberus.plugins.bridge

import labs.cerberus.ts.voice.VoiceProvider
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

interface BridgeLink : AutoCloseable {
    fun open()
    val healthy: Boolean
    val terminalFailure: Boolean get() = false
    fun counters(): AudioCounters? = null
    fun warnings(): List<String> = emptyList()
}

class LiveBridgeLink(private val provider: VoiceProvider, private val settings: BridgeSettings,
    private val files: BridgeFiles, private val volumes: () -> BridgeSettings) : BridgeLink {
    private var closed = false
    private val resources = mutableListOf<AutoCloseable>()
    @Volatile private var ts: labs.cerberus.ts.voice.VoiceConnection? = null
    @Volatile private var discord: JdaDiscordPort? = null
    @Volatile private var relay: AudioRelay? = null
    @Volatile private var speakers: SpeakerDisplay? = null
    private fun <T : AutoCloseable> own(item: T): T = synchronized(this) {
        if (closed) { item.close(); throw InterruptedException() }
        resources += item; item
    }
    override fun open() {
        val token = files.secret(Secret.DISCORD) ?: throw BridgeFailure("DISCORD_TOKEN_MISSING", true)
        val d = own(JdaDiscordPort()).also { discord = it }
        d.open(settings, token)
        // A separate persistent identity; never reuse any music bot's identity or connection.
        val t = own(provider.connect(settings.tsHost, settings.tsPort,
            files.directory.resolve("identity.ini").toString(), settings.nickname, files.secret(Secret.TS_SERVER))).also { ts = it }
        t.move(settings.tsChannelId, files.secret(Secret.TS_CHANNEL))
        val r = own(AudioRelay(t, d, volumes)).also { relay = it }
        val display = own(SpeakerDisplay(t, d, volumes, r.tsActivity, r.discordActivity)).also { speakers = it }
        r.start(); display.start()
    }
    override val healthy get() = ts?.isConnected == true && discord?.connected == true && relay?.healthy == true
    override val terminalFailure get() = discord?.terminalFailure == true
    override fun counters() = relay?.counters()
    override fun warnings() = speakers?.warnings().orEmpty()
    override fun close() {
        val owned = synchronized(this) { if (closed) return; closed = true; resources.asReversed().toList().also { resources.clear() } }
        runCatching { relay?.close() }
        owned.forEach { runCatching { it.close() } }
    }
}

data class BridgeStatus(val state: String, val desired: Boolean, val error: String?, val retryInSeconds: Long,
    val counters: AudioCounters?, val warnings: List<String> = emptyList())

/** Serial supervisor; each connection attempt is published before opening so Stop can cancel it. */
class BridgeService(val files: BridgeFiles, private val factory: (BridgeSettings, () -> BridgeSettings) -> BridgeLink,
    private val clock: () -> Long = System::nanoTime, startSupervisor: Boolean = true) : AutoCloseable {
    @Volatile var settings = files.load(); private set
    @Volatile private var desired = false
    @Volatile private var closed = false
    @Volatile private var active: BridgeLink? = null
    @Volatile private var state = "STOPPED"
    @Volatile private var error: String? = null
    private var nextAttempt = 0L
    private var attempts = 0
    private val busy = AtomicBoolean()
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "discord-bridge-control").apply { isDaemon = true } }
    init {
        if (startSupervisor) worker.scheduleWithFixedDelay({ supervise() }, 0, 1, TimeUnit.SECONDS)
        if (settings.autoConnect) runCatching { connect() }.onFailure { error = "CONFIGURATION_REQUIRED" }
    }
    @Synchronized fun update(value: BridgeSettings): BridgeSettings {
        check(!closed)
        value.validate()
        check(!desired || value.connectionKey() == settings.connectionKey()) { "Vor Änderung der Verbindungsziele zuerst trennen." }
        files.save(value); settings = value; return value
    }
    @Synchronized fun updateSecrets(discord: String?, server: String?, channel: String?) {
        check(!closed && !desired) { "Vor Änderung der Zugangsdaten zuerst trennen." }
        // Validate every field before the first write.
        listOf(discord, server, channel).filterNotNull().forEach { require(it.length <= 2048 && it.toByteArray(Charsets.UTF_8).size <= 4096 && it.none(Char::isISOControl)) { "Ungültiges Secret-Format." } }
        require(discord == null || discord.none(Char::isWhitespace)) { "Ungültiges Token-Format." }
        discord?.let { files.setSecret(Secret.DISCORD, it) }
        server?.let { files.setSecret(Secret.TS_SERVER, it) }
        channel?.let { files.setSecret(Secret.TS_CHANNEL, it) }
    }
    @Synchronized fun connect(): BridgeStatus {
        check(!closed); settings.validate(true)
        check(files.secret(Secret.DISCORD) != null) { "Discord-Bot-Token fehlt." }
        if (!desired) { desired = true; state = "CONNECTING"; error = null; nextAttempt = 0; attempts = 0 }
        return status()
    }
    fun disconnect(): BridgeStatus {
        val old = synchronized(this) { desired = false; state = "STOPPED"; error = null; active.also { active = null } }
        old?.close(); return status()
    }
    @Synchronized fun status() = BridgeStatus(state, desired, error,
        if (state == "RETRYING") ((nextAttempt - clock()).coerceAtLeast(0) + 999_999_999) / 1_000_000_000 else 0, active?.counters(), active?.warnings().orEmpty())
    fun supervise() {
        if (!busy.compareAndSet(false, true)) return
        try {
            val current = active
            if (current != null) {
                if (current.healthy) return
                val terminal = current.terminalFailure
                val remove = synchronized(this) { if (active !== current) false else { active = null; true } }
                if (!remove) return
                current.close()
                synchronized(this) {
                    if (desired) {
                        if (terminal) { desired = false; state = "ERROR"; error = "VOICE_DISCONNECTED_BY_SERVER" }
                        else retry("VOICE_CONNECTION_LOST")
                    }
                }
            }
            val candidate = synchronized(this) {
                if (closed || !desired || clock() < nextAttempt) return
                state = "CONNECTING"
                try { factory(settings) { settings }.also { active = it } }
                catch (_: Exception) {
                    desired = false; state = "ERROR"; error = "VOICE_PROVIDER_UNAVAILABLE"
                    return
                }
            }
            try {
                candidate.open()
                synchronized(this) {
                    if (!closed && desired && active === candidate) { state = "CONNECTED"; error = null; attempts = 0 }
                    else candidate.close()
                }
            } catch (failure: Throwable) {
                candidate.close()
                synchronized(this) {
                    if (active === candidate) {
                        active = null
                        if (desired && !closed) {
                            val known = failure as? BridgeFailure
                            if (known?.terminal == true) { desired = false; state = "ERROR"; error = known.code }
                            else retry(known?.code ?: "BRIDGE_CONNECTION_FAILED")
                        }
                    }
                }
            }
        } finally { busy.set(false) }
    }
    private fun retry(code: String) {
        state = "RETRYING"; error = code
        nextAttempt = clock() + minOf(60L, 1L shl minOf(++attempts, 6)) * 1_000_000_000
    }
    override fun close() {
        synchronized(this) { if (closed) return; closed = true }
        disconnect(); worker.shutdownNow()
        worker.awaitTermination(15, TimeUnit.SECONDS)
    }
}

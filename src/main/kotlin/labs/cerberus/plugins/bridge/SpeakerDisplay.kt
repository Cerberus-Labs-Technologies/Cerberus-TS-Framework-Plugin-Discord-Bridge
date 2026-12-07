package labs.cerberus.plugins.bridge

import labs.cerberus.ts.voice.VoiceConnection
import java.util.concurrent.*

/** Only decoded, audible frames refresh activity; no audio or names are retained on disk. */
class SpeakerActivity(private val clock: () -> Long = System::nanoTime) {
    private val last = linkedMapOf<Long, Long>()
    @Synchronized fun heard(id: Long) {
        last[id] = clock()
        while (last.size > 64) last.remove(last.keys.first())
    }
    @Synchronized fun active(): List<Long> {
        val now = clock()
        last.entries.removeIf { now - it.value >= 1_500_000_000L }
        return last.keys.sorted()
    }
    @Synchronized fun clear() = last.clear()
}

internal fun speakerLabel(prefix: String, names: List<String>, limit: Int): String? {
    if (names.isEmpty()) return null
    fun clean(value: String) = value.codePoints().filter {
        !Character.isISOControl(it) && Character.getType(it) != Character.FORMAT.toInt()
    }.limit(128).toArray().let { String(it, 0, it.size) }.trim().ifEmpty { "?" }
    fun cut(value: String, size: Int): String = if (value.codePointCount(0, value.length) <= size) value
        else value.substring(0, value.offsetByCodePoints(0, (size - 1).coerceAtLeast(0))) + "…"
    val suffix = if (names.size > 2) " +${names.size - 2}" else ""
    val budget = limit - prefix.length - suffix.length
    val visible = names.take(2).map(::clean)
    val body = if (visible.size == 1) cut(visible[0], budget)
        else cut(visible[0], (budget - 3) / 2) + " / " + cut(visible[1], budget - 3 - (budget - 3) / 2)
    return prefix + body + suffix
}

/** At most one request in flight. Subsequent refreshes retain only the latest desired value.
 * The gap is local coalescing; transport rate-limit responses remain authoritative. */
internal class NicknameDisplay(private val gap: Long, private val update: (String?) -> CompletionStage<*>,
    private val clock: () -> Long = System::nanoTime) : AutoCloseable {
    private var applied: String? = null
    private var busy = false
    private var next = Long.MIN_VALUE
    private var closed = false
    private var touched = false
    private var completion = CompletableFuture.completedFuture<Unit>(Unit)
    @Volatile var failed = false; private set
    @Synchronized fun refresh(label: String?) {
        if (closed || busy || clock() < next || applied == label) return
        busy = true; touched = true; next = clock() + gap
        val done = CompletableFuture<Unit>(); completion = done
        try {
            update(label).whenComplete { _, error ->
                synchronized(this) {
                    busy = false; failed = error != null
                    if (error == null) applied = label
                    else next = clock() + 30_000_000_000L
                }
                done.complete(Unit)
            }
        } catch (_: Exception) { busy = false; failed = true; next = clock() + 30_000_000_000L; done.complete(Unit) }
    }
    /** Restoration follows an outstanding update, so it cannot be overwritten by that update. */
    @Synchronized fun restore(): CompletableFuture<*> {
        if (closed) return completion
        closed = true
        if (!touched) return completion
        val restored = completion.thenCompose {
            try { update(null).toCompletableFuture().thenApply { Unit } }
            catch (error: Exception) { CompletableFuture.failedFuture<Unit>(error) }
        }
        completion = restored
        return restored
    }
    override fun close() { restore() }
}

/** Optional public API lookup keeps audio usable on Framework releases predating speaker names. */
internal class TeamSpeakSpeakerTarget(private val voice: VoiceConnection, private val api: Class<*> = VoiceConnection::class.java) : AutoCloseable {
    private val names = runCatching { api.getMethod("participantNames") }.getOrNull()
    private val setter = runCatching { api.getMethod("setNickname", String::class.java) }.getOrNull()
    val available = runCatching { api.getMethod("getSupportsSpeakerNames").invoke(voice) == true && names != null && setter != null }.getOrDefault(false)
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "discord-bridge-ts-name").apply { isDaemon = true } }
    fun name(id: Long): String = runCatching { (names?.invoke(voice) as? Map<*, *>)?.get(id.toInt()) as? String }.getOrNull() ?: "#$id"
    fun update(label: String?, idle: String): CompletionStage<*> = CompletableFuture.runAsync({ setter!!.invoke(voice, label ?: idle) }, worker)
    override fun close() { worker.shutdownNow() }
}

class SpeakerDisplay(private val ts: VoiceConnection, private val discord: DiscordPort,
    private val settings: () -> BridgeSettings, private val tsActivity: SpeakerActivity, private val discordActivity: SpeakerActivity) : AutoCloseable {
    private val target = TeamSpeakSpeakerTarget(ts)
    private val tsName = NicknameDisplay(2_000_000_000L, { target.update(it, settings().nickname) })
    private val discordName = NicknameDisplay(5_000_000_000L, discord::displaySpeakers)
    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "discord-bridge-speakers").apply { isDaemon = true } }
    fun start() { worker.scheduleWithFixedDelay({ runCatching { tick() } }, 0, 250, TimeUnit.MILLISECONDS) }
    fun tick() {
        val value = settings()
        val enabled = value.speakerNames && ts.isConnected && discord.connected
        if (target.available) tsName.refresh(speakerLabel("Discord: ", if (enabled && value.toTeamSpeakVolume > 0) discordActivity.active().map(discord::speakerName) else emptyList(), 30))
        if (discord.canDisplaySpeakers) discordName.refresh(speakerLabel("TS: ", if (enabled && value.toDiscordVolume > 0) tsActivity.active().map(target::name) else emptyList(), 32))
    }
    fun warnings(): List<String> = if (!settings().speakerNames) emptyList() else buildList {
        if (!target.available) add("FRAMEWORK_SPEAKER_NAMES_UNAVAILABLE")
        if (!discord.canDisplaySpeakers) add("DISCORD_NICKNAME_PERMISSION_MISSING")
        if (tsName.failed) add("TS_NICKNAME_UPDATE_FAILED")
        if (discordName.failed) add("DISCORD_NICKNAME_UPDATE_FAILED")
    }
    override fun close() {
        worker.shutdownNow(); tsActivity.clear(); discordActivity.clear()
        val restorations = listOfNotNull(if (target.available) tsName.restore() else null,
            if (discord.canDisplaySpeakers) discordName.restore() else null)
        runCatching { CompletableFuture.allOf(*restorations.toTypedArray()).get(2, TimeUnit.SECONDS) }
        target.close()
    }
}

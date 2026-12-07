package labs.cerberus.plugins.bridge

import moe.kyokobot.libdave.NativeDaveFactory
import moe.kyokobot.libdave.jda.LDJDADaveSessionFactory
import net.dv8tion.jda.api.*
import net.dv8tion.jda.api.audio.*
import net.dv8tion.jda.api.audio.hooks.ConnectionStatus
import net.dv8tion.jda.api.managers.AudioManager
import net.dv8tion.jda.api.requests.GatewayIntent
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.utils.MemberCachePolicy
import net.dv8tion.jda.api.utils.cache.CacheFlag
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

class BridgeFailure(val code: String, val terminal: Boolean = false) : RuntimeException(code)

class JdaDiscordPort : DiscordPort {
    private val closed = AtomicBoolean()
    @Volatile private var guild: Guild? = null
    private var originalNickname: String? = null
    override val canDisplaySpeakers get() = guild?.selfMember?.let {
        it.hasPermission(Permission.NICKNAME_CHANGE) || it.hasPermission(Permission.NICKNAME_MANAGE)
    } == true
    override fun speakerName(id: Long) = guild?.getMemberById(id)?.effectiveName ?: "#$id"
    override fun displaySpeakers(label: String?): CompletionStage<*> {
        val server = checkNotNull(guild)
        // Abandon queued labels rather than display an old speaker after a long rate-limit wait.
        return server.modifyNickname(server.selfMember, label ?: originalNickname).timeout(3, TimeUnit.SECONDS).submit()
    }
    @Volatile private var jda: JDA? = null
    @Volatile private var manager: AudioManager? = null
    @Volatile private var receiveAudio: (Long, ByteArray, Int) -> Unit = { _, _, _ -> }
    @Volatile private var sendAudio: () -> ByteBuffer? = { null }
    override val selfId get() = jda?.selfUser?.idLong ?: 0L
    override val connected get() = !closed.get() && jda?.status == JDA.Status.CONNECTED && manager?.connectionStatus == ConnectionStatus.CONNECTED
    override val terminalFailure get() = manager?.connectionStatus?.let { !it.shouldReconnect() && it != ConnectionStatus.NOT_CONNECTED } == true
    fun open(settings: BridgeSettings, token: String) {
        try {
            NativeDaveFactory.ensureAvailable()
        } catch (_: Throwable) { throw BridgeFailure("DAVE_NATIVE_UNAVAILABLE", true) }
        val client = try {
            JDABuilder.createLight(token, GatewayIntent.GUILD_VOICE_STATES)
                .setMemberCachePolicy(MemberCachePolicy.VOICE)
                .enableCache(CacheFlag.VOICE_STATE)
                .setAudioModuleConfig(AudioModuleConfig().withDaveSessionFactory(LDJDADaveSessionFactory(NativeDaveFactory())))
                .build()
        } catch (_: Exception) { throw BridgeFailure("DISCORD_LOGIN_FAILED", true) }
        synchronized(this) {
            if (closed.get()) { client.shutdownNow(); throw InterruptedException() }
            jda = client
        }
        await(30_000) { client.status == JDA.Status.CONNECTED }
        val guild = client.getGuildById(settings.guildId) ?: throw BridgeFailure("DISCORD_GUILD_NOT_FOUND", true)
        val channel = guild.getVoiceChannelById(settings.discordChannelId) ?: throw BridgeFailure("DISCORD_VOICE_CHANNEL_NOT_FOUND", true)
        if (!guild.selfMember.hasPermission(channel, Permission.VIEW_CHANNEL, Permission.VOICE_CONNECT, Permission.VOICE_SPEAK))
            throw BridgeFailure("DISCORD_PERMISSIONS_MISSING", true)
        this.guild = guild; originalNickname = guild.selfMember.nickname
        val audio = guild.audioManager
        synchronized(this) {
            checkOpen(); manager = audio
            audio.setSelfDeafened(false); audio.setSelfMuted(false)
            audio.isAutoReconnect = true
            audio.connectTimeout = 15_000
            audio.receivingHandler = object : AudioReceiveHandler {
                override fun canReceiveEncoded() = true
                override fun handleEncodedAudio(packet: OpusPacket) {
                    if (!closed.get()) receiveAudio(packet.userId, packet.opusAudio, packet.sequence.code)
                }
            }
            audio.sendingHandler = object : AudioSendHandler {
                private var next: ByteBuffer? = null
                override fun isOpus() = true
                override fun canProvide(): Boolean { next = sendAudio(); return next != null }
                override fun provide20MsAudio(): ByteBuffer? = next.also { next = null }
            }
            audio.openAudioConnection(channel)
        }
        await(20_000) { audio.connectionStatus == ConnectionStatus.CONNECTED }
    }
    private fun await(timeout: Long, ready: () -> Boolean) {
        val until = System.nanoTime() + timeout * 1_000_000
        while (!ready()) {
            checkOpen()
            if (jda?.status == JDA.Status.SHUTDOWN) throw BridgeFailure("DISCORD_GATEWAY_CLOSED", true)
            if (terminalFailure) throw BridgeFailure("DISCORD_VOICE_REFUSED", true)
            if (System.nanoTime() > until) throw BridgeFailure("DISCORD_CONNECTION_TIMEOUT")
            Thread.sleep(50)
        }
        checkOpen()
    }
    private fun checkOpen() { if (closed.get() || Thread.currentThread().isInterrupted) throw InterruptedException() }
    override fun receive(listener: (Long, ByteArray, Int) -> Unit) { receiveAudio = listener }
    override fun sender(available: () -> ByteBuffer?) { sendAudio = available }
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        val resources = synchronized(this) { (manager to jda).also { manager = null; jda = null; guild = null } }
        receiveAudio = { _, _, _ -> }; sendAudio = { null }
        resources.first?.let { audio ->
            runCatching { audio.receivingHandler = null; audio.sendingHandler = null; audio.closeAudioConnection() }
        }
        resources.second?.shutdownNow()
    }
}

package labs.cerberus.plugins.bridge

import java.nio.file.*
import java.nio.file.attribute.PosixFilePermissions
import java.util.Properties

data class BridgeSettings(
    val guildId: String = "", val discordChannelId: String = "",
    val tsHost: String = "localhost", val tsPort: Int = 9987, val tsChannelId: Int = 0,
    val nickname: String = "Discord Bridge", val toDiscordVolume: Int = 100,
    val toTeamSpeakVolume: Int = 100, val autoConnect: Boolean = false, val speakerNames: Boolean = true
) {
    fun validate(complete: Boolean = false): BridgeSettings {
        require(listOf(guildId, discordChannelId).all { it.isEmpty() && !complete || it.matches(Regex("[1-9][0-9]{16,19}")) }) { "Discord-IDs müssen gültige numerische IDs sein." }
        require(tsHost.length in 1..253 && tsHost.none { it.isWhitespace() || it.isISOControl() || it in "/\\" }) { "Ungültiger TeamSpeak-Host." }
        require(tsPort in 1..65535 && tsChannelId >= (if (complete) 1 else 0)) { "TeamSpeak-Port oder Channel-ID ungültig." }
        require(nickname.length in 3..30 && nickname.none(Char::isISOControl)) { "Nickname muss 3 bis 30 Zeichen enthalten." }
        require(toDiscordVolume in 0..200 && toTeamSpeakVolume in 0..200) { "Lautstärke muss zwischen 0 und 200 Prozent liegen." }
        return this
    }
    fun connectionKey() = listOf(guildId, discordChannelId, tsHost, tsPort, tsChannelId, nickname)
}

/** Fixed filenames. Secrets never enter the settings DTO, status or exception messages. */
class BridgeFiles(val directory: Path) {
    init {
        Files.createDirectories(directory)
        check(!Files.isSymbolicLink(directory)) { "Plugin-Verzeichnis darf kein Symlink sein." }
        privateMode(directory, "rwx------")
    }
    @Synchronized fun load(): BridgeSettings {
        val p = Properties()
        val path = directory.resolve("bridge.properties")
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) { safe(path); Files.newInputStream(path).use(p::load) }
        fun text(k: String, default: String) = p.getProperty(k, default)
        fun number(k: String, default: Int) = text(k, default.toString()).toIntOrNull() ?: error("Ungültige gespeicherte Bridge-Konfiguration.")
        return BridgeSettings(text("guildId", ""), text("discordChannelId", ""), text("tsHost", "localhost"),
            number("tsPort", 9987), number("tsChannelId", 0), text("nickname", "Discord Bridge"),
            number("toDiscordVolume", 100), number("toTeamSpeakVolume", 100), text("autoConnect", "false").toBooleanStrict(), text("speakerNames", "true").toBooleanStrict()).validate()
    }
    @Synchronized fun save(settings: BridgeSettings) {
        settings.validate()
        val p = Properties().apply {
            put("guildId", settings.guildId); put("discordChannelId", settings.discordChannelId)
            put("tsHost", settings.tsHost); put("tsPort", settings.tsPort.toString()); put("tsChannelId", settings.tsChannelId.toString())
            put("nickname", settings.nickname); put("toDiscordVolume", settings.toDiscordVolume.toString())
            put("toTeamSpeakVolume", settings.toTeamSpeakVolume.toString()); put("autoConnect", settings.autoConnect.toString()); put("speakerNames", settings.speakerNames.toString())
        }
        val bytes = java.io.ByteArrayOutputStream().also { p.store(it, "Cerberus Discord Bridge - no secrets") }.toByteArray()
        write("bridge.properties", bytes)
    }
    @Synchronized fun secret(name: Secret): String? {
        val path = directory.resolve(name.file)
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return null
        safe(path); privateMode(path, "rw-------")
        val bytes = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(4097) }
        check(bytes.size <= 4096) { "Secret-Datei zu groß." }
        return bytes.toString(Charsets.UTF_8).trimEnd('\r', '\n').takeIf { it.isNotEmpty() }
    }
    @Synchronized fun setSecret(name: Secret, value: String) {
        require(value.length <= 2048 && value.toByteArray(Charsets.UTF_8).size <= 4096 && value.none { it.isISOControl() }) { "Ungültiges Secret-Format." }
        if (name == Secret.DISCORD && value.isNotEmpty()) require(value.none(Char::isWhitespace)) { "Ungültiges Token-Format." }
        write(name.file, value.toByteArray(Charsets.UTF_8))
    }
    fun configured() = Secret.entries.associate { it.name to (secret(it) != null) }
    private fun safe(path: Path) {
        check(!Files.isSymbolicLink(path) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) { "Unsichere Plugin-Datei." }
    }
    private fun write(name: String, bytes: ByteArray) {
        val target = directory.resolve(name)
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) safe(target)
        val attrs = if (directory.fileSystem.supportedFileAttributeViews().contains("posix"))
            arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))) else emptyArray()
        val temp = Files.createTempFile(directory, ".bridge-", ".tmp", *attrs)
        try {
            Files.write(temp, bytes)
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) { Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING) }
        } finally { Files.deleteIfExists(temp) }
    }
    private fun privateMode(path: Path, permissions: String) {
        if (path.fileSystem.supportedFileAttributeViews().contains("posix")) Files.setPosixFilePermissions(path, PosixFilePermissions.fromString(permissions))
    }
}

enum class Secret(val file: String) {
    DISCORD("discord-token.txt"), TS_SERVER("ts-server-password.txt"), TS_CHANNEL("ts-channel-password.txt")
}

package labs.cerberus.plugins.bridge

import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

fun readyFiles(directory: Path) = BridgeFiles(directory).apply {
    save(BridgeSettings(guildId = "12345678901234567", discordChannelId = "12345678901234568", tsChannelId = 2))
    setSecret(Secret.DISCORD, "fixture-token-never-a-real-token")
}
class FakeLink : BridgeLink {
    var opened = 0; var closed = 0
    override var healthy = false
    override var terminalFailure = false
    var failure: Exception? = null
    override fun open() { opened++; failure?.let { throw it }; healthy = true }
    override fun close() { closed++; healthy = false }
}
class ServiceTest {
    @TempDir lateinit var directory: Path
    @Test fun `defaults never connect and secrets persist separately with private permissions`() {
        val files = BridgeFiles(directory)
        assertFalse(files.load().autoConnect)
        files.setSecret(Secret.DISCORD, "sensitive-fixture")
        files.save(BridgeSettings(tsChannelId = 2))
        val reloaded = BridgeFiles(directory)
        assertEquals("sensitive-fixture", reloaded.secret(Secret.DISCORD)); assertEquals(2, reloaded.load().tsChannelId)
        assertFalse(Files.readString(directory.resolve("bridge.properties")).contains("sensitive-fixture"))
        if (directory.fileSystem.supportedFileAttributeViews().contains("posix"))
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(directory.resolve(Secret.DISCORD.file)))
        BridgeService(files, { _, _ -> error("must not connect") }, startSupervisor = false).use { it.supervise(); assertEquals("STOPPED", it.status().state) }
    }
    @Test fun `secret symlinks are refused without modifying destination`() {
        val files = BridgeFiles(directory.resolve("data")); val outside = directory.resolve("outside")
        Files.writeString(outside, "untouched")
        try { Files.createSymbolicLink(files.directory.resolve(Secret.DISCORD.file), outside) }
        catch (failure: FileSystemException) {
            org.junit.jupiter.api.Assumptions.assumeFalse(System.getProperty("os.name").startsWith("Windows"), "Windows symlink privilege unavailable")
            throw failure
        }
        assertFailsWith<IllegalStateException> { files.secret(Secret.DISCORD) }
        assertFailsWith<IllegalStateException> { files.setSecret(Secret.DISCORD, "new") }
        assertEquals("untouched", Files.readString(outside))
    }
    @Test fun `connect stop reconnect and close release each owned link exactly once`() {
        val links = mutableListOf<FakeLink>()
        val service = BridgeService(readyFiles(directory), { _, _ -> FakeLink().also(links::add) }, startSupervisor = false)
        service.connect(); service.supervise(); assertEquals("CONNECTED", service.status().state)
        service.connect(); service.supervise(); assertEquals(1, links.size)
        service.disconnect(); assertEquals(1, links[0].closed)
        service.connect(); service.supervise(); assertEquals(2, links.size)
        service.close(); service.close(); assertEquals(1, links[1].closed)
        assertFalse(service.status().desired)
    }
    @Test fun `transient failures retry with backoff and terminal failures stop`() {
        var now = 0L; var attempts = 0
        val service = BridgeService(readyFiles(directory), { _, _ ->
            attempts++; FakeLink().apply { failure = if (attempts == 1) RuntimeException("secret raw error") else BridgeFailure("DISCORD_PERMISSIONS_MISSING", true) }
        }, { now }, false)
        service.use {
            it.connect(); it.supervise(); assertEquals("RETRYING", it.status().state); assertEquals(2, it.status().retryInSeconds)
            it.supervise(); assertEquals(1, attempts)
            now += 2_000_000_000; it.supervise(); assertEquals("ERROR", it.status().state)
            assertFalse(it.status().desired); assertEquals("DISCORD_PERMISSIONS_MISSING", it.status().error)
        }
    }
    @Test fun `connection loss closes old link and reconnects only after backoff`() {
        var now = 0L; val links = mutableListOf<FakeLink>()
        BridgeService(readyFiles(directory), { _, _ -> FakeLink().also(links::add) }, { now }, false).use {
            it.connect(); it.supervise(); links.single().healthy = false; it.supervise()
            assertEquals(1, links.single().closed); assertEquals("RETRYING", it.status().state)
            now += 2_000_000_000; it.supervise(); assertEquals(2, links.size); assertEquals("CONNECTED", it.status().state)
            links.last().healthy = false; links.last().terminalFailure = true; it.supervise()
            assertEquals("ERROR", it.status().state); assertFalse(it.status().desired)
        }
    }
    @Test fun `stop during connection cannot publish a stale connected state`() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1); val closed = AtomicInteger()
        val service = BridgeService(readyFiles(directory), { _, _ -> object : BridgeLink {
            override val healthy = true
            override fun open() { entered.countDown(); release.await(5, TimeUnit.SECONDS) }
            override fun close() { closed.incrementAndGet() }
        } }, startSupervisor = false)
        val thread = Thread { service.supervise() }
        service.connect(); thread.start(); assertTrue(entered.await(5, TimeUnit.SECONDS))
        service.disconnect(); release.countDown(); thread.join(5000)
        assertEquals("STOPPED", service.status().state); assertFalse(thread.isAlive); assertTrue(closed.get() >= 1)
        service.close()
    }
    @Test fun `live gain changes persist but targets and secrets require stopped connection`() {
        val files = readyFiles(directory)
        BridgeService(files, { _, _ -> FakeLink() }, startSupervisor = false).use {
            it.connect(); it.supervise()
            it.update(it.settings.copy(toDiscordVolume = 25, speakerNames = false)); assertEquals(25, files.load().toDiscordVolume); assertFalse(files.load().speakerNames)
            assertFailsWith<IllegalStateException> { it.update(it.settings.copy(tsPort = 9999)) }
            assertFailsWith<IllegalStateException> { it.updateSecrets("new", null, null) }
            it.disconnect(); it.updateSecrets("new", "password", "channel")
            assertEquals("new", files.secret(Secret.DISCORD))
        }
    }
    @Test fun `missing voice provider reports an error without killing the supervisor`() {
        var unavailable = true
        BridgeService(readyFiles(directory), { _, _ ->
            if (unavailable) error("not available") else FakeLink()
        }, startSupervisor = false).use {
            it.connect(); it.supervise()
            assertEquals("ERROR", it.status().state); assertEquals("VOICE_PROVIDER_UNAVAILABLE", it.status().error)
            unavailable = false; it.connect(); it.supervise(); assertEquals("CONNECTED", it.status().state)
        }
    }
    @Test fun `invalid settings never replace saved configuration`() {
        val files = readyFiles(directory)
        BridgeService(files, { _, _ -> FakeLink() }, startSupervisor = false).use {
            assertFailsWith<IllegalArgumentException> { it.update(it.settings.copy(toDiscordVolume = 201)) }
            assertEquals(100, files.load().toDiscordVolume)
            assertFailsWith<IllegalArgumentException> { it.updateSecrets("token with space", "new", null) }
            assertNull(files.secret(Secret.TS_SERVER))
        }
    }
}

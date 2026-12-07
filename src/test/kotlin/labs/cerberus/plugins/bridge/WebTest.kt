package labs.cerberus.plugins.bridge

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import labs.cerberus.ts.command.CommandService
import labs.cerberus.ts.event.EventBus
import labs.cerberus.ts.plugin.PluginManager
import labs.cerberus.ts.query.ConnectionConfig
import labs.cerberus.ts.service.*
import labs.cerberus.ts.teamspeak.TeamSpeakServer
import labs.cerberus.ts.web.WebInterfaceService
import org.junit.jupiter.api.io.TempDir
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.*
import java.nio.file.*
import java.util.jar.JarFile
import kotlin.test.*

class WebTest {
    @TempDir lateinit var directory: Path
    private val mapper = jacksonObjectMapper()
    @Test fun `real http API authenticates methods persists settings keeps secrets write-only and unloads routes`() {
        val files = readyFiles(directory.resolve("bridge"))
        BridgeService(files, { _, _ -> FakeLink() }, startSupervisor = false).use { service ->
            val tokens = TokenService(directory.resolve("tokens.json"))
            RestService(tokens).use { rest ->
                val registration = rest.registerController(BridgeController(service) { listOf(BridgeChannel(2, "Test")) }, "/api/plugins/discord-bridge")
                rest.start(InetSocketAddress("127.0.0.1", 0))
                val read = tokens.generate(setOf("GET /api/plugins/discord-bridge/*"))
                val admin = tokens.generate(setOf("GET /api/plugins/discord-bridge/*", "PUT /api/plugins/discord-bridge/*", "POST /api/plugins/discord-bridge/*"))
                HttpClient.newHttpClient().use { client ->
                    fun request(method: String, path: String, token: String? = admin, body: String? = null) = client.send(
                        HttpRequest.newBuilder(URI("http://127.0.0.1:${rest.port}/api/plugins/discord-bridge$path"))
                            .apply { token?.let { header("Authorization", "Bearer $it") } }
                            .header("Content-Type", "application/json").method(method, body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()).build(),
                        HttpResponse.BodyHandlers.ofString())
                    assertEquals(401, request("GET", "/settings", null).statusCode())
                    assertEquals(401, request("POST", "/connect", read).statusCode())
                    assertEquals(200, request("GET", "/channels", read).statusCode())
                    assertEquals(400, request("PUT", "/settings", body = """{"toDiscordVolume":999}""").statusCode())
                    assertEquals(400, request("POST", "/secrets", body = """{"discordToken":"sensitive fixture invalid"}""").statusCode())
                    assertEquals(400, request("POST", "/secrets", body = """{"discordToken":null,"unexpected":"raw-fixture"}""").statusCode())
                    assertEquals(200, request("POST", "/secrets", body = """{"discordToken":"private-test-value"}""").statusCode())
                    val saved = request("GET", "/settings").body()
                    assertFalse(saved.contains("private-test-value")); assertFalse(saved.contains("fixture-token"))
                    assertTrue(mapper.readTree(saved)["secrets"]["DISCORD"].asBoolean())
                    val settings = files.load().copy(toTeamSpeakVolume = 30, speakerNames = false)
                    assertEquals(200, request("PUT", "/settings", body = mapper.writeValueAsString(settings)).statusCode())
                    assertEquals(30, files.load().toTeamSpeakVolume); assertFalse(files.load().speakerNames)
                    assertEquals(200, request("POST", "/connect").statusCode()); service.supervise()
                    assertEquals("CONNECTED", mapper.readTree(request("GET", "/status").body())["state"].asText())
                    assertEquals(409, request("POST", "/secrets", body = """{"discordToken":"secret"}""").statusCode())
                    assertEquals(200, request("POST", "/disconnect").statusCode())
                    registration.close(); assertEquals(404, request("GET", "/status").statusCode())
                }
            }
        }
    }
    @Test fun `actual plugin jar registers assets without connecting and removes everything on disable`() {
        val events = EventBus()
        TeamSpeakServer(ConnectionConfig(password = "fixture"), events).use { ts ->
            RestService(TokenService(directory.resolve("tokens.json"))).use { rest ->
                WebInterfaceService(rest, emptyMap()).use { web ->
                    val services = Services()
                    services.register(CommandService::class.java, CommandService(ts, PermissionService(directory.resolve("permissions.json"))))
                    services.register(EventBus::class.java, events); services.register(TeamSpeakServer::class.java, ts)
                    services.register(RestService::class.java, rest); services.register(WebInterfaceService::class.java, web)
                    val plugins = Files.createDirectory(directory.resolve("plugins"))
                    Files.copy(Path.of(System.getProperty("plugin.jar")), plugins.resolve("bridge.jar"))
                    PluginManager(services, directory.resolve("data")).use { manager ->
                        manager.load(plugins); manager.enable()
                        assertEquals("discord-bridge", web.pages().single().plugin)
                        assertTrue(web.pages().single().module.endsWith("index.js"))
                        manager.disable("discord-bridge"); assertTrue(web.pages().isEmpty())
                        manager.enable("discord-bridge"); assertEquals(1, web.pages().size)
                    }
                    assertTrue(web.pages().isEmpty())
                }
            }
        }
    }
    @Test fun `distribution contains DAVE natives JDA web assets and no framework Kotlin or secrets`() {
        JarFile(System.getProperty("plugin.jar")).use { jar ->
            val paths = jar.entries().asSequence().map { it.name }.toList()
            assertFalse(paths.any { it.startsWith("labs/cerberus/ts/") || it.startsWith("kotlin/") || it.startsWith("org/slf4j/") || it.endsWith("-token.txt") })
            assertTrue(paths.any { it == "net/dv8tion/jda/api/JDA.class" })
            assertTrue(paths.any { it.contains("linux-x86-64") && it.endsWith(".so") })
            for (file in listOf("plugin.yml", "web/index.js", "web/style.css", "META-INF/LICENSE", "META-INF/NOTICE")) assertNotNull(jar.getEntry(file))
            val descriptor = jar.getInputStream(jar.getEntry("plugin.yml")).reader().readText()
            assertContains(descriptor, "DiscordBridgePlugin"); assertFalse(descriptor.contains("${'$'}{"))
        }
    }
}

package labs.cerberus.plugins.bridge

import labs.cerberus.ts.plugin.JavaPlugin
import labs.cerberus.ts.voice.VoiceService
import labs.cerberus.ts.web.WebPage
import labs.cerberus.ts.rest.*

class DiscordBridgePlugin : JavaPlugin() {
    private var bridge: BridgeService? = null
    override fun onEnable() {
        val files = BridgeFiles(dataFolder.toPath())
        val service = own(BridgeService(files, { settings, volumes ->
            LiveBridgeLink(getService(VoiceService::class.java).provider("ts3j"), settings, files, volumes)
        })).also { bridge = it }
        if (server.web.isAvailable) {
            server.web.registerController(BridgeController(service) {
                if (!server.teamSpeak.isConnected) emptyList() else server.teamSpeak.channels(refresh = true).map { BridgeChannel(it.id, it.name) }
            })
            server.web.registerPage(WebPage("bridge", "Discord-Sprachbrücke", "Discord und TeamSpeak live verbinden.", "index.js", "style.css", 60),
                mapOf("index.js" to "web/index.js", "style.css" to "web/style.css"))
        }
        logger.info("Discord-Sprachbrücke aktiviert. Status und Einrichtung im Webinterface.")
    }
    override fun onDisable() { bridge?.close(); bridge = null }
}

data class BridgeChannel(val id: Int, val name: String)
class SecretUpdate(val discordToken: String? = null, val tsServerPassword: String? = null, val tsChannelPassword: String? = null) {
    override fun toString() = "SecretUpdate([redacted])"
}

@RestController("")
class BridgeController(private val service: BridgeService, private val channels: () -> List<BridgeChannel>) {
    @RequestMapping(RequestMethod.GET, "/status") fun status() = service.status()
    @RequestMapping(RequestMethod.GET, "/settings") fun settings() = mapOf("settings" to service.settings, "secrets" to service.files.configured())
    @RequestMapping(RequestMethod.GET, "/channels") fun channelList() = safe { channels() }
    @RequestMapping(RequestMethod.PUT, "/settings") fun save(@RequestBody body: BridgeSettings) = safe { service.update(body) }
    @RequestMapping(RequestMethod.POST, "/secrets") fun secrets(@RequestBody body: SecretUpdate) = safe {
        service.updateSecrets(body.discordToken, body.tsServerPassword, body.tsChannelPassword)
        mapOf("saved" to true)
    }
    @RequestMapping(RequestMethod.POST, "/connect") fun connect() = safe { service.connect() }
    @RequestMapping(RequestMethod.POST, "/disconnect") fun disconnect() = safe { service.disconnect() }
    private fun <T> safe(action: () -> T): T = try { action() }
        catch (_: IllegalArgumentException) { throw RestException(400, "Ungültige Eingabe. IDs, Host, Port und Lautstärke prüfen.") }
        catch (_: IllegalStateException) { throw RestException(409, "Aktion derzeit nicht möglich. Konfiguration, Secret-Dateien und Verbindungsstatus prüfen.") }
        catch (_: Exception) { throw RestException(503, "Bridge-Dienst nicht verfügbar.") }
}

package labs.cerberus.plugins.example

import labs.cerberus.plugins.example.command.GreetingCommand
import labs.cerberus.plugins.example.listener.ConnectionListener
import labs.cerberus.plugins.example.listener.ClientListener
import labs.cerberus.plugins.example.listener.ChannelListener
import labs.cerberus.plugins.example.web.ExampleController
import labs.cerberus.ts.plugin.JavaPlugin
import labs.cerberus.ts.web.WebPage

class ExamplePlugin : JavaPlugin() {
    override fun onEnable() {
        // Existing operator configuration is preserved across uploads and activations.
        saveDefaultConfig()
        getCommand("example")!!.setExecutor(GreetingCommand {
            config.getString("greeting", "Hallo {name}!")!!
        })
        getCommand("example-reload")!!.setExecutor { sender, _, _, args ->
            if (args.isNotEmpty()) false else {
                reloadConfig()
                sender.sendMessage("Plugin-Konfiguration neu geladen.")
                true
            }
        }
        server.pluginManager.registerEvents(ConnectionListener(logger), this)
        server.pluginManager.registerEvents(ClientListener(logger), this)
        server.pluginManager.registerEvents(ChannelListener(logger), this)

        // Optional: owned tasks are cancelled automatically when the plugin is disabled.
        if (config.getBoolean("heartbeat.enabled", false)) {
            server.scheduler.runTaskTimer(this, Runnable {
                logger.info("$name ist aktiv.")
            }, 600L, 600L)
        }

        // The plugin also works when the framework's web interface is disabled.
        if (server.web.isAvailable) {
            server.web.registerController(ExampleController(this))
            server.web.registerPage(
                WebPage("status", "Beispiel-Plugin", "Status des Plugin-Templates.", "index.js", "style.css"),
                mapOf("index.js" to "web/index.js", "style.css" to "web/style.css")
            )
        }
        logger.info("$name ${description.version} aktiviert.")
    }

    override fun onDisable() {
        // Close your own executors, sockets, etc. here or register them with own(...).
        // Commands, listeners, scheduler tasks and web registrations are already owned.
        logger.info("$name deaktiviert.")
    }
}

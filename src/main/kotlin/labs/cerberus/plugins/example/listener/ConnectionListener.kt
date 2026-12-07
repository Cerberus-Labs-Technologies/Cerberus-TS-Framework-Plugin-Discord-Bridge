package labs.cerberus.plugins.example.listener

import labs.cerberus.ts.event.EventHandler
import labs.cerberus.ts.event.Listener
import labs.cerberus.ts.event.StateChanged
import labs.cerberus.ts.event.ServerConnectedEvent
import labs.cerberus.ts.event.ServerDisconnectedEvent
import java.util.logging.Logger

class ConnectionListener(private val logger: Logger) : Listener {
    @EventHandler
    fun onConnected(event: ServerConnectedEvent) {
        logger.info("TeamSpeak verbunden; Wiederverbindung: ${event.reconnect}")
    }

    @EventHandler
    fun onDisconnected(event: ServerDisconnectedEvent) {
        logger.info("TeamSpeak getrennt; beabsichtigt: ${event.intentional}")
    }

    @EventHandler
    fun onStateChanged(event: StateChanged) {
        logger.info("Bot-Status: ${event.previous} → ${event.current}")
    }
}

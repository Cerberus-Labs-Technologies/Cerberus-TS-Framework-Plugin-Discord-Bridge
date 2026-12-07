package labs.cerberus.plugins.example.listener

import labs.cerberus.ts.event.*
import java.util.logging.Logger

class ChannelListener(private val logger: Logger) : Listener {
    @EventHandler
    fun onCreate(event: ChannelCreateEvent) {
        logger.info("Channel ${event.channelId} erstellt: ${event.channel?.name}")
    }

    @EventHandler
    fun onDelete(event: ChannelDeleteEvent) {
        logger.info("Channel ${event.channelId} gelöscht.")
    }

    @EventHandler
    fun onServerEdit(event: ServerEditEvent) {
        logger.info("Server ${event.serverId} geändert: ${event.changes.keys}")
    }
}

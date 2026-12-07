package labs.cerberus.plugins.example.listener

import labs.cerberus.ts.event.*
import java.util.logging.Logger

class ClientListener(private val logger: Logger) : Listener {
    @EventHandler
    fun onJoin(event: ClientJoinEvent) {
        if (!event.client.isQueryClient) logger.info("${event.client.nickname} ist dem Server beigetreten.")
    }

    @EventHandler
    fun onMove(event: ClientMoveEvent) {
        logger.info("Client ${event.clientId}: ${event.fromChannelId} → ${event.toChannelId}")
    }

    @EventHandler
    fun onQuit(event: ClientQuitEvent) {
        logger.info("Client ${event.clientId} hat den Server verlassen (Grund: ${event.reasonId}).")
    }

    // ServerQuery does not push every client change. Enable events.poll.interval.ms for observations.
    @EventHandler
    fun onGroupsChanged(event: ClientServerGroupsChangeEvent) {
        logger.info("Gruppen von Client ${event.clientId}: ${event.groups} (${event.source})")
    }
}

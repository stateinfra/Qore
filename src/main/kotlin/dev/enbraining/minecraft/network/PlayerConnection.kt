package dev.enbraining.minecraft.network

import io.netty.channel.Channel
import org.slf4j.LoggerFactory
import java.util.UUID

class PlayerConnection(
    val channel: Channel,
    val playerName: String,
    val uuid: UUID
) {
    private val logger = LoggerFactory.getLogger(PlayerConnection::class.java)

    fun sendPacket(packet: OutboundPacket) {
        if (channel.isActive) {
            channel.writeAndFlush(packet)
        }
    }

    fun disconnect(reason: String = "Disconnected") {
        logger.info("Disconnecting player {}: {}", playerName, reason)
        channel.close()
    }

    val isActive: Boolean get() = channel.isActive
}

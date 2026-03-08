package dev.enbraining.minecraft.entity

import dev.enbraining.minecraft.network.*
import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import org.slf4j.LoggerFactory
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object PlayerManager {

    private val logger = LoggerFactory.getLogger(PlayerManager::class.java)
    private val players = ConcurrentHashMap<UUID, Player>()
    private val playersByEntityId = ConcurrentHashMap<Int, Player>()

    fun addPlayer(player: Player) {
        players[player.uuid] = player
        playersByEntityId[player.entityId] = player
        logger.info("Player {} joined (entityId={}, total={})", player.name, player.entityId, players.size)

        // Notify all players of the new player in tab list
        broadcastPacket(object : OutboundPacket {
            override val packetId = 0x44 // Player Info Update
            override fun write(buf: ByteBuf) {
                buf.writeByte(0x01 or 0x08) // Add Player | Update Listed
                writeVarInt(buf, 1)
                buf.writeLong(player.uuid.mostSignificantBits)
                buf.writeLong(player.uuid.leastSignificantBits)
                writeString(buf, player.name)
                writeVarInt(buf, 0) // 0 properties
                buf.writeBoolean(true) // listed
            }
        })
    }

    fun removePlayer(player: Player) {
        players.remove(player.uuid)
        playersByEntityId.remove(player.entityId)
        logger.info("Player {} left (total={})", player.name, players.size)

        // Remove from tab list
        broadcastPacket(object : OutboundPacket {
            override val packetId = 0x43 // Player Info Remove
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, 1)
                buf.writeLong(player.uuid.mostSignificantBits)
                buf.writeLong(player.uuid.leastSignificantBits)
            }
        })
    }

    fun getPlayer(uuid: UUID): Player? = players[uuid]
    fun getPlayer(entityId: Int): Player? = playersByEntityId[entityId]
    fun onlinePlayers(): Collection<Player> = players.values
    fun playerCount(): Int = players.size

    /** Send existing players' tab list info to a newly joined player. */
    fun sendExistingPlayersTo(newPlayer: Player) {
        val others = players.values.filter { it.uuid != newPlayer.uuid }
        if (others.isEmpty()) return

        newPlayer.sendPacket(object : OutboundPacket {
            override val packetId = 0x44
            override fun write(buf: ByteBuf) {
                buf.writeByte(0x01 or 0x08)
                writeVarInt(buf, others.size)
                for (p in others) {
                    buf.writeLong(p.uuid.mostSignificantBits)
                    buf.writeLong(p.uuid.leastSignificantBits)
                    writeString(buf, p.name)
                    writeVarInt(buf, 0)
                    buf.writeBoolean(true)
                }
            }
        })
    }

    fun broadcastPacket(packet: OutboundPacket) {
        for (player in players.values) {
            player.sendPacket(packet)
        }
    }

    fun broadcastMessage(message: String) {
        for (player in players.values) {
            player.sendSystemMessage(message)
        }
    }
}

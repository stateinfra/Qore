package dev.enbraining.minecraft.network

import dev.enbraining.minecraft.MinecraftServer
import dev.enbraining.minecraft.entity.Player
import dev.enbraining.minecraft.entity.PlayerManager
import dev.enbraining.minecraft.world.generator.BlockStates
import dev.enbraining.minecraft.world.generator.FlatChunkGenerator
import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.SimpleChannelInboundHandler
import org.slf4j.LoggerFactory
import java.util.UUID

enum class ConnectionState {
    HANDSHAKE, STATUS, LOGIN, CONFIGURATION, PLAY
}

class PacketHandler : SimpleChannelInboundHandler<RawPacket>() {
    private val logger = LoggerFactory.getLogger(PacketHandler::class.java)
    private var state = ConnectionState.HANDSHAKE
    private var playerName: String = ""
    private var playerUuid: UUID = UUID(0, 0)
    private var keepAliveScheduler: io.netty.util.concurrent.ScheduledFuture<*>? = null
    private var player: Player? = null

    override fun channelActive(ctx: ChannelHandlerContext) {
        logger.debug("New connection from {}", ctx.channel().remoteAddress())
    }

    override fun channelRead0(ctx: ChannelHandlerContext, msg: RawPacket) {
        try {
            when (state) {
                ConnectionState.HANDSHAKE -> handleHandshake(ctx, msg)
                ConnectionState.STATUS -> handleStatus(ctx, msg)
                ConnectionState.LOGIN -> handleLogin(ctx, msg)
                ConnectionState.CONFIGURATION -> handleConfiguration(ctx, msg)
                ConnectionState.PLAY -> handlePlay(ctx, msg)
            }
        } finally {
            msg.payload.release()
        }
    }

    private fun handleHandshake(ctx: ChannelHandlerContext, packet: RawPacket) {
        if (packet.packetId != 0x00) return

        val buf = packet.payload
        val protocolVersion = readVarInt(buf)
        val serverAddress = readString(buf, 255)
        val serverPort = buf.readUnsignedShort()
        val nextState = readVarInt(buf)

        logger.info(
            "Handshake: protocol={}, address={}:{}, nextState={}",
            protocolVersion, serverAddress, serverPort, nextState
        )

        state = when (nextState) {
            1 -> ConnectionState.STATUS
            2 -> ConnectionState.LOGIN
            else -> {
                logger.warn("Unknown next state: {}", nextState)
                ctx.close()
                return
            }
        }
    }

    private fun handleStatus(ctx: ChannelHandlerContext, packet: RawPacket) {
        when (packet.packetId) {
            0x00 -> { // Status Request
                val online = PlayerManager.playerCount()
                val json = """
                    {
                        "version": {"name": "1.21.11", "protocol": 774},
                        "players": {"max": 100, "online": $online, "sample": []},
                        "description": {"text": "Qore Server"},
                        "enforcesSecureChat": false
                    }
                """.trimIndent()

                ctx.writeAndFlush(object : OutboundPacket {
                    override val packetId = 0x00
                    override fun write(buf: ByteBuf) {
                        writeString(buf, json)
                    }
                })
            }
            0x01 -> { // Ping
                val payload = packet.payload.readLong()
                ctx.writeAndFlush(object : OutboundPacket {
                    override val packetId = 0x01
                    override fun write(buf: ByteBuf) {
                        buf.writeLong(payload)
                    }
                }).addListener { ctx.close() }
            }
        }
    }

    private fun handleLogin(ctx: ChannelHandlerContext, packet: RawPacket) {
        when (packet.packetId) {
            0x00 -> { // Login Start
                playerName = readString(packet.payload, 16)
                playerUuid = UUID(packet.payload.readLong(), packet.payload.readLong())

                logger.info("Player login: {} ({})", playerName, playerUuid)

                // Send Login Success (0x02)
                ctx.writeAndFlush(object : OutboundPacket {
                    override val packetId = 0x02
                    override fun write(buf: ByteBuf) {
                        buf.writeLong(playerUuid.mostSignificantBits)
                        buf.writeLong(playerUuid.leastSignificantBits)
                        writeString(buf, playerName)
                        writeVarInt(buf, 0) // Number of properties
                    }
                })
            }
            0x03 -> { // Login Acknowledged
                logger.info("Received Login Acknowledged from {}", playerName)
                state = ConnectionState.CONFIGURATION
                sendConfigurationSequence(ctx)
            }
        }
    }

    private fun sendConfigurationSequence(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x01
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:brand")
                writeString(buf, "Qore")
            }
        })

        ctx.write(object : OutboundPacket {
            override val packetId = 0x0C
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, 1)
                writeString(buf, "minecraft:vanilla")
            }
        })

        ctx.writeAndFlush(object : OutboundPacket {
            override val packetId = 0x0E
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, 1)
                writeString(buf, "minecraft")
                writeString(buf, "core")
                writeString(buf, "1.21.11")
            }
        })
    }

    private fun handleConfiguration(ctx: ChannelHandlerContext, packet: RawPacket) {
        when (packet.packetId) {
            0x07 -> { // Client Known Packs
                RegistryDataProvider.sendRegistries(ctx)

                ctx.write(object : OutboundPacket {
                    override val packetId = 0x0D
                    override fun write(buf: ByteBuf) {
                        writeVarInt(buf, 0)
                    }
                })

                ctx.writeAndFlush(object : OutboundPacket {
                    override val packetId = 0x03
                    override fun write(buf: ByteBuf) {}
                })
            }
            0x03 -> { // Acknowledge Finish Configuration
                state = ConnectionState.PLAY

                // Create Player entity
                player = Player(playerName, playerUuid, ctx)
                player!!.x = 0.5
                player!!.y = -59.0
                player!!.z = 0.5

                sendJoinSequence(ctx)
            }
            else -> {
                logger.debug("Configuration packet: 0x{}", Integer.toHexString(packet.packetId))
            }
        }
    }

    private fun sendJoinSequence(ctx: ChannelHandlerContext) {
        val p = player!!

        // 1. Login Play (0x30)
        ctx.write(object : OutboundPacket {
            override val packetId = 0x30
            override fun write(buf: ByteBuf) {
                buf.writeInt(p.entityId)
                buf.writeBoolean(false)              // Is Hardcore
                writeVarInt(buf, 1)                   // World Count
                writeString(buf, "minecraft:overworld")
                writeVarInt(buf, 100)                 // Max Players
                writeVarInt(buf, p.viewDistance)       // View Distance
                writeVarInt(buf, 10)                  // Simulation Distance
                buf.writeBoolean(false)               // Reduced Debug Info
                buf.writeBoolean(true)                // Enable Respawn Screen
                buf.writeBoolean(false)               // Do Limited Crafting
                writeVarInt(buf, 0)                   // Dimension Type
                writeString(buf, "minecraft:overworld")
                buf.writeLong(0L)                     // Hashed Seed
                buf.writeByte(1)                      // Game Mode (creative)
                buf.writeByte(0xFF.toInt())            // Previous Game Mode (-1)
                buf.writeBoolean(false)               // Is Debug
                buf.writeBoolean(true)                // Is Flat
                buf.writeBoolean(false)               // Has Death Location
                writeVarInt(buf, 0)                   // Portal Cooldown
                writeVarInt(buf, 63)                  // Sea Level
                buf.writeBoolean(false)               // Enforces Secure Chat
            }
        })

        // 2. Player Abilities (0x3E)
        ctx.write(object : OutboundPacket {
            override val packetId = 0x3E
            override fun write(buf: ByteBuf) {
                buf.writeByte(0x02 or 0x04 or 0x08)
                buf.writeFloat(0.05f)
                buf.writeFloat(0.1f)
            }
        })

        // 3. Set Held Item (0x67)
        ctx.write(object : OutboundPacket {
            override val packetId = 0x67
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, 0)
            }
        })

        // 4. Set Default Spawn Position (0x5F)
        ctx.write(object : OutboundPacket {
            override val packetId = 0x5F
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:overworld")
                val encoded = ((0L and 0x3FFFFFF) shl 38) or ((0L and 0x3FFFFFF) shl 12) or (64L and 0xFFF)
                buf.writeLong(encoded)
                buf.writeFloat(0.0f)
                buf.writeFloat(0.0f)
            }
        })

        // 5. Game Event (0x26) — start waiting for chunks
        ctx.write(object : OutboundPacket {
            override val packetId = 0x26
            override fun write(buf: ByteBuf) {
                buf.writeByte(13)
                buf.writeFloat(0.0f)
            }
        })

        ctx.flush()

        // 6. Register player and send initial chunks via Player object
        PlayerManager.addPlayer(p)
        PlayerManager.sendExistingPlayersTo(p)
        p.updateChunks(force = true)

        // 7. Synchronize Player Position (0x46)
        p.sendPacket(object : OutboundPacket {
            override val packetId = 0x46
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, 1)
                buf.writeDouble(p.x)
                buf.writeDouble(p.y)
                buf.writeDouble(p.z)
                buf.writeDouble(0.0)
                buf.writeDouble(0.0)
                buf.writeDouble(0.0)
                buf.writeFloat(0.0f)
                buf.writeFloat(0.0f)
                buf.writeInt(0)
            }
        })

        logger.info("Join sequence complete for {} (entityId={})", playerName, p.entityId)
        startKeepAlive(ctx)
    }

    private fun startKeepAlive(ctx: ChannelHandlerContext) {
        keepAliveScheduler = ctx.executor().scheduleAtFixedRate({
            if (ctx.channel().isActive) {
                val keepAliveId = System.currentTimeMillis()
                ctx.writeAndFlush(object : OutboundPacket {
                    override val packetId = 0x2B
                    override fun write(buf: ByteBuf) {
                        buf.writeLong(keepAliveId)
                    }
                })
            }
        }, 5, 15, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun handlePlay(ctx: ChannelHandlerContext, packet: RawPacket) {
        val p = player ?: return
        val buf = packet.payload

        try { handlePlayPacket(p, buf, packet.packetId) }
        catch (e: Exception) {
            logger.warn("Error handling play packet 0x{}: {}", Integer.toHexString(packet.packetId), e.message)
        }
    }

    private fun handlePlayPacket(p: Player, buf: ByteBuf, packetId: Int) {
        when (packetId) {
            0x00 -> { // Confirm Teleportation
                val teleportId = readVarInt(buf)
                logger.debug("Confirm Teleportation: id={}", teleportId)
            }

            0x06 -> { // Chat Command
                val command = readString(buf, 256)
                logger.info("{} issued command: /{}", playerName, command)
                handleCommand(p, command)
            }

            0x08 -> { // Chat Message
                val message = readString(buf, 256)
                logger.info("<{}> {}", playerName, message)
                // Broadcast to all players
                val formatted = "<${p.name}> $message"
                PlayerManager.broadcastMessage(formatted)
            }

            0x0A -> { // Chunk Batch Received
                // Flow control — client is ready for more chunks
            }

            0x1B -> { // Keep Alive
                buf.readLong()
            }

            0x1D -> { // Set Player Position
                val x = buf.readDouble()
                val y = buf.readDouble()
                val z = buf.readDouble()
                val onGround = buf.readBoolean()
                updatePlayerPosition(p, x, y, z, p.yaw, p.pitch, onGround)
            }

            0x1E -> { // Set Player Position And Rotation
                val x = buf.readDouble()
                val y = buf.readDouble()
                val z = buf.readDouble()
                val yaw = buf.readFloat()
                val pitch = buf.readFloat()
                val onGround = buf.readBoolean()
                updatePlayerPosition(p, x, y, z, yaw, pitch, onGround)
            }

            0x1F -> { // Set Player Rotation
                val yaw = buf.readFloat()
                val pitch = buf.readFloat()
                val onGround = buf.readBoolean()
                p.yaw = yaw
                p.pitch = pitch
                p.onGround = onGround
            }

            0x20 -> { // Set Player On Ground
                p.onGround = buf.readBoolean()
            }

            0x28 -> { // Player Action (digging)
                val status = readVarInt(buf)
                val position = buf.readLong()
                val face = buf.readByte().toInt()
                val sequence = readVarInt(buf)
                handleDigging(p, status, position, face, sequence)
            }

            0x3C -> { // Swing Arm
                val hand = readVarInt(buf)
                // Broadcast arm swing animation to other players
                broadcastAnimation(p, if (hand == 0) 0 else 3)
            }

            0x3F -> { // Use Item On (place block)
                val hand = readVarInt(buf)
                val position = buf.readLong()
                val face = readVarInt(buf)
                val cursorX = buf.readFloat()
                val cursorY = buf.readFloat()
                val cursorZ = buf.readFloat()
                val insideBlock = buf.readBoolean()
                val worldBorderHit = buf.readBoolean()
                val sequence = readVarInt(buf)
                handleBlockPlace(p, hand, position, face, sequence)
            }

            else -> {
                // Silently ignore unhandled packets
            }
        }
    }

    private fun updatePlayerPosition(p: Player, x: Double, y: Double, z: Double, yaw: Float, pitch: Float, onGround: Boolean) {
        p.x = x
        p.y = y
        p.z = z
        p.yaw = yaw
        p.pitch = pitch
        p.onGround = onGround

        // Load/unload chunks based on new position
        p.updateChunks()
    }

    private fun handleDigging(p: Player, status: Int, encodedPos: Long, face: Int, sequence: Int) {
        val x = (encodedPos shr 38).toInt()
        val y = (encodedPos shl 52 shr 52).toInt()
        val z = (encodedPos shl 26 shr 38).toInt()

        when (status) {
            0 -> { // Started digging (instant break in creative)
                val world = MinecraftServer.world
                world.setBlock(x, y, z, BlockStates.AIR)

                // Acknowledge + broadcast block update
                acknowledgeBlockChange(p, sequence)
                broadcastBlockUpdate(x, y, z, BlockStates.AIR)
                logger.debug("{} broke block at [{}, {}, {}]", p.name, x, y, z)
            }
            1 -> { // Cancelled digging
            }
            2 -> { // Finished digging
            }
        }
    }

    private fun handleBlockPlace(p: Player, hand: Int, encodedPos: Long, face: Int, sequence: Int) {
        if (hand != 0) return // Main hand only

        val bx = (encodedPos shr 38).toInt()
        val by = (encodedPos shl 52 shr 52).toInt()
        val bz = (encodedPos shl 26 shr 38).toInt()

        // Offset by face direction
        val (px, py, pz) = when (face) {
            0 -> Triple(bx, by - 1, bz) // Bottom
            1 -> Triple(bx, by + 1, bz) // Top
            2 -> Triple(bx, by, bz - 1) // North
            3 -> Triple(bx, by, bz + 1) // South
            4 -> Triple(bx - 1, by, bz) // West
            5 -> Triple(bx + 1, by, bz) // East
            else -> return
        }

        // For now, place stone (creative mode doesn't track inventory yet)
        val world = MinecraftServer.world
        world.setBlock(px, py, pz, BlockStates.STONE)

        acknowledgeBlockChange(p, sequence)
        broadcastBlockUpdate(px, py, pz, BlockStates.STONE)
        logger.debug("{} placed block at [{}, {}, {}]", p.name, px, py, pz)
    }

    private fun acknowledgeBlockChange(p: Player, sequence: Int) {
        p.sendPacket(object : OutboundPacket {
            override val packetId = 0x04 // Acknowledge Block Change
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, sequence)
            }
        })
    }

    private fun broadcastBlockUpdate(x: Int, y: Int, z: Int, blockState: Int) {
        for (player in PlayerManager.onlinePlayers()) {
            player.sendBlockUpdate(x, y, z, blockState)
        }
    }

    private fun broadcastAnimation(p: Player, animationId: Int) {
        val packet = object : OutboundPacket {
            override val packetId = 0x02 // Entity Animation
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, p.entityId)
                buf.writeByte(animationId)
            }
        }
        for (other in PlayerManager.onlinePlayers()) {
            if (other.uuid != p.uuid) {
                other.sendPacket(packet)
            }
        }
    }

    private fun handleCommand(p: Player, command: String) {
        val parts = command.split(" ", limit = 2)
        val cmd = parts[0].lowercase()
        val args = if (parts.size > 1) parts[1] else ""

        when (cmd) {
            "tp" -> {
                val coords = args.split(" ")
                if (coords.size >= 3) {
                    try {
                        val x = coords[0].toDouble()
                        val y = coords[1].toDouble()
                        val z = coords[2].toDouble()
                        teleportPlayer(p, x, y, z)
                        p.sendSystemMessage("Teleported to $x, $y, $z")
                    } catch (e: NumberFormatException) {
                        p.sendSystemMessage("Usage: /tp <x> <y> <z>")
                    }
                } else {
                    p.sendSystemMessage("Usage: /tp <x> <y> <z>")
                }
            }
            "gamemode" -> {
                val mode = args.trim()
                val modeId = when (mode) {
                    "survival", "0" -> 0
                    "creative", "1" -> 1
                    "adventure", "2" -> 2
                    "spectator", "3" -> 3
                    else -> {
                        p.sendSystemMessage("Usage: /gamemode <survival|creative|adventure|spectator>")
                        return
                    }
                }
                // Game Event — change game mode
                p.sendPacket(object : OutboundPacket {
                    override val packetId = 0x26
                    override fun write(buf: ByteBuf) {
                        buf.writeByte(3) // Change Game Mode
                        buf.writeFloat(modeId.toFloat())
                    }
                })
                p.sendSystemMessage("Game mode set to $mode")
            }
            "list" -> {
                val names = PlayerManager.onlinePlayers().joinToString(", ") { it.name }
                p.sendSystemMessage("Online (${PlayerManager.playerCount()}): $names")
            }
            "say" -> {
                if (args.isNotBlank()) {
                    PlayerManager.broadcastMessage("[Server] $args")
                }
            }
            "help" -> {
                p.sendSystemMessage("Commands: /tp, /gamemode, /list, /say, /help")
            }
            else -> {
                p.sendSystemMessage("Unknown command: /$cmd. Type /help for help.")
            }
        }
    }

    private fun teleportPlayer(p: Player, x: Double, y: Double, z: Double) {
        p.x = x
        p.y = y
        p.z = z
        p.sendPacket(object : OutboundPacket {
            override val packetId = 0x46
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, 2) // Teleport ID
                buf.writeDouble(x)
                buf.writeDouble(y)
                buf.writeDouble(z)
                buf.writeDouble(0.0)
                buf.writeDouble(0.0)
                buf.writeDouble(0.0)
                buf.writeFloat(p.yaw)
                buf.writeFloat(p.pitch)
                buf.writeInt(0)
            }
        })
        p.updateChunks(force = true)
    }

    override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
        logger.error("Connection error: {}", cause.message)
        ctx.close()
    }

    override fun channelInactive(ctx: ChannelHandlerContext) {
        keepAliveScheduler?.cancel(false)
        player?.let { PlayerManager.removePlayer(it) }
        logger.info("Player {} disconnected", playerName)
    }
}

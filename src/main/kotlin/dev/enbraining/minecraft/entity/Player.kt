package dev.enbraining.minecraft.entity

import dev.enbraining.minecraft.MinecraftServer
import dev.enbraining.minecraft.network.*
import dev.enbraining.minecraft.world.generator.BlockStates
import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import org.slf4j.LoggerFactory
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class Player(
    val name: String,
    uuid: UUID,
    val ctx: ChannelHandlerContext
) : Entity(uuid = uuid) {

    private val logger = LoggerFactory.getLogger("Player[$name]")

    val viewDistance = 10
    private val loadedChunks = ConcurrentHashMap.newKeySet<Long>()
    private var lastChunkX = Int.MAX_VALUE
    private var lastChunkZ = Int.MAX_VALUE

    fun sendPacket(packet: OutboundPacket) {
        if (ctx.channel().isActive) {
            ctx.writeAndFlush(packet)
        }
    }

    /**
     * Update loaded chunks based on current position.
     * Sends new chunks and unloads distant ones.
     */
    fun updateChunks(force: Boolean = false) {
        val cx = chunkX
        val cz = chunkZ
        if (!force && cx == lastChunkX && cz == lastChunkZ) return

        // Update center chunk on client
        sendPacket(object : OutboundPacket {
            override val packetId = 0x5C
            override fun write(buf: ByteBuf) {
                writeVarInt(buf, cx)
                writeVarInt(buf, cz)
            }
        })

        // Calculate desired chunks
        val desired = mutableSetOf<Long>()
        for (dx in -viewDistance..viewDistance) {
            for (dz in -viewDistance..viewDistance) {
                desired.add(chunkKey(cx + dx, cz + dz))
            }
        }

        // Unload chunks no longer in view
        val toUnload = loadedChunks.filter { it !in desired }
        for (key in toUnload) {
            loadedChunks.remove(key)
            val ux = (key shr 32).toInt()
            val uz = (key and 0xFFFFFFFFL).toInt()
            sendPacket(object : OutboundPacket {
                override val packetId = 0x25 // Forget Level Chunk
                override fun write(buf: ByteBuf) {
                    buf.writeInt(uz) // Z first, Int32
                    buf.writeInt(ux) // X second, Int32
                }
            })
        }

        // Load new chunks
        val toLoad = desired.filter { it !in loadedChunks }
        if (toLoad.isNotEmpty()) {
            // Chunk batch start
            sendPacket(object : OutboundPacket {
                override val packetId = 0x0C
                override fun write(buf: ByteBuf) {}
            })

            val chunkGen = dev.enbraining.minecraft.world.generator.FlatChunkGenerator()
            for (key in toLoad) {
                val lx = (key shr 32).toInt()
                val lz = (key and 0xFFFFFFFFL).toInt()

                // Ensure chunk exists in world
                val world = MinecraftServer.world
                val chunk = world.getOrCreateChunk(lx, lz)
                if (chunk.getBlock(0, -64, 0) == BlockStates.AIR) {
                    // Not yet populated
                    chunk.fillLayer(-64, BlockStates.BEDROCK)
                    chunk.fillLayer(-63, BlockStates.DIRT)
                    chunk.fillLayer(-62, BlockStates.DIRT)
                    chunk.fillLayer(-61, BlockStates.GRASS_BLOCK)
                }

                sendPacket(chunkGen.generateChunkPacket(lx, lz))
                loadedChunks.add(key)
            }

            // Chunk batch finished
            val count = toLoad.size
            sendPacket(object : OutboundPacket {
                override val packetId = 0x0B
                override fun write(buf: ByteBuf) {
                    writeVarInt(buf, count)
                }
            })
        }

        lastChunkX = cx
        lastChunkZ = cz
    }

    fun sendBlockUpdate(x: Int, y: Int, z: Int, blockState: Int) {
        sendPacket(object : OutboundPacket {
            override val packetId = 0x08 // Block Update
            override fun write(buf: ByteBuf) {
                // Position encoded as Long
                val encoded = ((x.toLong() and 0x3FFFFFF) shl 38) or
                        ((z.toLong() and 0x3FFFFFF) shl 12) or
                        (y.toLong() and 0xFFF)
                buf.writeLong(encoded)
                writeVarInt(buf, blockState)
            }
        })
    }

    fun sendSystemMessage(message: String) {
        sendPacket(object : OutboundPacket {
            override val packetId = 0x77 // System Chat Message
            override fun write(buf: ByteBuf) {
                // NBT text component (network NBT)
                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "text", message)
                NbtWriter.endCompound(buf)
                buf.writeBoolean(false) // not action bar
            }
        })
    }

    companion object {
        fun chunkKey(cx: Int, cz: Int): Long =
            (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
    }
}

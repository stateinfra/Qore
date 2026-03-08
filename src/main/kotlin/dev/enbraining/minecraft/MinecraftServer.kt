package dev.enbraining.minecraft

import dev.enbraining.minecraft.network.NettyServer
import dev.enbraining.minecraft.tick.TickDispatcher
import dev.enbraining.minecraft.tick.TickLoop
import dev.enbraining.minecraft.world.World
import dev.enbraining.minecraft.world.generator.BlockStates
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory

/**
 * Central server object — holds World, TickLoop, and NettyServer references.
 * Accessible as a singleton from PacketHandler and other components.
 */
object MinecraftServer {

    private val logger = LoggerFactory.getLogger(MinecraftServer::class.java)

    val world = World("minecraft:overworld")

    private val tickDispatcher = TickDispatcher()
    private val tickLoop = TickLoop(world, tickDispatcher)

    fun start(port: Int = 25565) {
        logger.info("Qore Server starting...")

        // Generate spawn chunks on region dispatchers
        runBlocking {
            world.generateSpawnChunks(3) { chunk ->
                // Flat world: bedrock at Y=-64, dirt -63/-62, grass -61
                chunk.fillLayer(-64, BlockStates.BEDROCK)
                chunk.fillLayer(-63, BlockStates.DIRT)
                chunk.fillLayer(-62, BlockStates.DIRT)
                chunk.fillLayer(-61, BlockStates.GRASS_BLOCK)
            }
        }

        // Start tick loop (20 TPS)
        tickLoop.start()
        logger.info("Tick loop started at 20 TPS")

        // Start Netty network server (blocks main thread)
        val nettyServer = NettyServer(port)
        nettyServer.start()
    }

    fun shutdown() {
        tickLoop.stop()
        world.shutdown()
        logger.info("Server shut down")
    }
}

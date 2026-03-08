package dev.enbraining.minecraft.tick

import dev.enbraining.minecraft.world.World
import kotlinx.coroutines.*
import org.slf4j.LoggerFactory

/**
 * Main server tick loop running at 20 TPS (50ms per tick).
 * Uses Virtual Threads for the scheduling loop, dispatches
 * region ticks in parallel via [TickDispatcher].
 */
class TickLoop(
    private val world: World,
    private val tickDispatcher: TickDispatcher
) {
    private val logger = LoggerFactory.getLogger(TickLoop::class.java)

    @Volatile
    private var running = false
    private var tickThread: Thread? = null
    private var tickNumber = 0L

    companion object {
        const val TICK_RATE = 20
        const val TICK_MS = 50L // 1000ms / 20 TPS
    }

    val currentTick: Long get() = tickNumber

    fun start() {
        running = true
        tickThread = Thread.ofVirtual().name("tick-loop").start {
            logger.info("Tick loop started ({}ms per tick)", TICK_MS)
            runBlocking { loopInternal() }
        }
    }

    private suspend fun loopInternal() {
        while (running) {
            val start = System.nanoTime()

            try {
                tick()
            } catch (e: Exception) {
                logger.error("Error during tick {}: {}", tickNumber, e.message, e)
            }

            tickNumber++

            val elapsed = (System.nanoTime() - start) / 1_000_000
            val sleepTime = TICK_MS - elapsed

            if (sleepTime > 0) {
                delay(sleepTime)
            } else if (elapsed > TICK_MS * 2) {
                logger.warn("Tick {} took {}ms ({}ms behind)", tickNumber - 1, elapsed, -sleepTime)
            }
        }
    }

    private suspend fun tick() {
        tickDispatcher.tickAll(world, tickNumber)
    }

    fun stop() {
        running = false
        tickThread?.interrupt()
        logger.info("Tick loop stopped at tick {}", tickNumber)
    }
}

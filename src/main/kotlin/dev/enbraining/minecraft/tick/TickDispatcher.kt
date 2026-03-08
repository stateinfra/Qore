package dev.enbraining.minecraft.tick

import dev.enbraining.minecraft.world.Region
import dev.enbraining.minecraft.world.World
import kotlinx.coroutines.*
import org.slf4j.LoggerFactory

/**
 * Dispatches tick work to each active region in parallel.
 * Each region's tick runs on its own confined CoroutineScope,
 * ensuring no cross-region data races.
 */
class TickDispatcher {

    private val logger = LoggerFactory.getLogger(TickDispatcher::class.java)

    /**
     * Tick all active regions in parallel.
     * Waits for all regions to finish before returning.
     */
    suspend fun tickAll(world: World, tickNumber: Long) {
        val regions = world.activeRegions()
        if (regions.isEmpty()) return

        val jobs = regions.map { region ->
            region.scope.launch {
                try {
                    region.tick(tickNumber)
                } catch (e: Exception) {
                    logger.error("Error ticking region [{}, {}]: {}",
                        region.regionX, region.regionZ, e.message, e)
                }
            }
        }

        jobs.joinAll()
    }
}

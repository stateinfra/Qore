package dev.enbraining.minecraft.world

import dev.enbraining.minecraft.ServerDispatchers
import kotlinx.coroutines.*
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages all regions and provides chunk access.
 * Thread-safe: region lookup is concurrent, but chunk mutations
 * are always dispatched to the owning region's scope.
 */
class World(val name: String = "minecraft:overworld") {

    private val logger = LoggerFactory.getLogger(World::class.java)
    private val regions = ConcurrentHashMap<Long, Region>()

    fun getRegion(regionX: Int, regionZ: Int): Region {
        return regions.getOrPut(Region.chunkKey(regionX, regionZ)) {
            Region(regionX, regionZ).also {
                logger.debug("Created region [{}, {}]", regionX, regionZ)
            }
        }
    }

    fun getRegionForChunk(chunkX: Int, chunkZ: Int): Region {
        return getRegion(Region.regionCoord(chunkX), Region.regionCoord(chunkZ))
    }

    fun getChunk(chunkX: Int, chunkZ: Int): Chunk? {
        val region = getRegionForChunk(chunkX, chunkZ)
        return region.getChunk(chunkX, chunkZ)
    }

    fun getOrCreateChunk(chunkX: Int, chunkZ: Int): Chunk {
        val region = getRegionForChunk(chunkX, chunkZ)
        return region.getOrCreateChunk(chunkX, chunkZ)
    }

    fun getBlock(x: Int, y: Int, z: Int): Int {
        val chunkX = x shr 4
        val chunkZ = z shr 4
        val chunk = getChunk(chunkX, chunkZ) ?: return 0
        return chunk.getBlock(x and 15, y, z and 15)
    }

    /** Set a block — must be called from the owning region's scope. */
    fun setBlock(x: Int, y: Int, z: Int, blockState: Int) {
        val chunkX = x shr 4
        val chunkZ = z shr 4
        val chunk = getOrCreateChunk(chunkX, chunkZ)
        chunk.setBlock(x and 15, y, z and 15, blockState)
    }

    /** Submit a block mutation to the correct region's dispatcher. */
    fun submitBlockChange(x: Int, y: Int, z: Int, blockState: Int): Job {
        val region = getRegionForChunk(x shr 4, z shr 4)
        return region.submit {
            setBlock(x, y, z, blockState)
        }
    }

    /** Generate flat world chunks around a center point. */
    suspend fun generateSpawnChunks(radius: Int, generator: (Chunk) -> Unit) {
        val jobs = mutableListOf<Job>()
        for (cx in -radius..radius) {
            for (cz in -radius..radius) {
                val region = getRegionForChunk(cx, cz)
                val job = region.submit {
                    val chunk = region.getOrCreateChunk(cx, cz)
                    chunk.populate(generator)
                }
                jobs.add(job)
            }
        }
        jobs.joinAll()
        logger.info("Generated {} spawn chunks (radius={})", (radius * 2 + 1) * (radius * 2 + 1), radius)
    }

    fun activeRegions(): Collection<Region> = regions.values

    fun shutdown() {
        regions.values.forEach { it.shutdown() }
        logger.info("World '{}' shut down ({} regions)", name, regions.size)
    }
}

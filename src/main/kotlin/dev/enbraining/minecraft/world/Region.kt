package dev.enbraining.minecraft.world

import dev.enbraining.minecraft.ServerDispatchers
import kotlinx.coroutines.*
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * A 32×32 chunk region. All world-state mutations within this region
 * are confined to its own [CoroutineScope] backed by [ServerDispatchers.region].
 *
 * Region coordinates: regionX = chunkX >> 5, regionZ = chunkZ >> 5
 */
class Region(val regionX: Int, val regionZ: Int) {

    private val logger = LoggerFactory.getLogger("Region[$regionX,$regionZ]")

    /** Confined scope — all chunk mutations run here. */
    val scope = CoroutineScope(
        ServerDispatchers.region + SupervisorJob() + CoroutineName("Region[$regionX,$regionZ]")
    )

    private val chunks = ConcurrentHashMap<Long, Chunk>()

    fun getChunk(chunkX: Int, chunkZ: Int): Chunk? {
        return chunks[chunkKey(chunkX, chunkZ)]
    }

    fun getOrCreateChunk(chunkX: Int, chunkZ: Int): Chunk {
        return chunks.getOrPut(chunkKey(chunkX, chunkZ)) {
            Chunk(chunkX, chunkZ)
        }
    }

    fun putChunk(chunk: Chunk) {
        chunks[chunkKey(chunk.chunkX, chunk.chunkZ)] = chunk
    }

    fun loadedChunks(): Collection<Chunk> = chunks.values

    fun chunkCount(): Int = chunks.size

    /** Run a block-mutation task confined to this region's dispatcher. */
    fun submit(block: suspend () -> Unit): Job {
        return scope.launch { block() }
    }

    /** Tick all chunks in this region. Called from TickDispatcher. */
    suspend fun tick(tickNumber: Long) {
        for (chunk in chunks.values) {
            chunk.inhabitedTime.incrementAndGet()
        }
    }

    fun shutdown() {
        scope.cancel()
    }

    companion object {
        fun regionCoord(chunkCoord: Int): Int = chunkCoord shr 5

        fun chunkKey(chunkX: Int, chunkZ: Int): Long =
            (chunkX.toLong() shl 32) or (chunkZ.toLong() and 0xFFFFFFFFL)
    }
}

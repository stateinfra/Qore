package dev.enbraining.minecraft.world

import dev.enbraining.minecraft.world.generator.BlockStates
import java.util.concurrent.atomic.AtomicInteger

/**
 * A 16x384x16 chunk (24 sections, Y=-64..319).
 * All mutations must happen on the owning Region's dispatcher.
 */
class Chunk(val chunkX: Int, val chunkZ: Int) {

    companion object {
        const val SECTIONS = 24
        const val SECTION_SIZE = 16
        const val MIN_Y = -64
    }

    /** Each section is a flat array of 4096 block state IDs (Y*256 + Z*16 + X). */
    private val sections = Array(SECTIONS) { IntArray(4096) }

    /** Number of non-air blocks per section (for block count field in chunk data). */
    private val blockCounts = IntArray(SECTIONS)

    /** Dirty flag — true when block data changed since last serialization. */
    @Volatile
    var dirty = true
        private set

    /** Tick counter for this chunk (scheduled block ticks, etc.). */
    val inhabitedTime = AtomicInteger(0)

    fun getBlock(x: Int, y: Int, z: Int): Int {
        val sectionIndex = (y - MIN_Y) / SECTION_SIZE
        val localY = (y - MIN_Y) % SECTION_SIZE
        if (sectionIndex !in 0 until SECTIONS) return BlockStates.AIR
        return sections[sectionIndex][localY * 256 + z * 16 + x]
    }

    fun setBlock(x: Int, y: Int, z: Int, blockState: Int) {
        val sectionIndex = (y - MIN_Y) / SECTION_SIZE
        val localY = (y - MIN_Y) % SECTION_SIZE
        if (sectionIndex !in 0 until SECTIONS) return

        val index = localY * 256 + z * 16 + x
        val old = sections[sectionIndex][index]
        if (old == blockState) return

        sections[sectionIndex][index] = blockState

        if (old == BlockStates.AIR && blockState != BlockStates.AIR) blockCounts[sectionIndex]++
        else if (old != BlockStates.AIR && blockState == BlockStates.AIR) blockCounts[sectionIndex]--

        dirty = true
    }

    fun getSection(index: Int): IntArray = sections[index]
    fun getBlockCount(sectionIndex: Int): Int = blockCounts[sectionIndex]

    fun markClean() {
        dirty = false
    }

    /** Populate this chunk from a generator (call once). */
    fun populate(generator: (Chunk) -> Unit) {
        generator(this)
        dirty = true
    }

    /** Bulk-set a full Y layer within a section. */
    fun fillLayer(y: Int, blockState: Int) {
        val sectionIndex = (y - MIN_Y) / SECTION_SIZE
        val localY = (y - MIN_Y) % SECTION_SIZE
        if (sectionIndex !in 0 until SECTIONS) return

        val baseIndex = localY * 256
        val section = sections[sectionIndex]
        for (i in 0 until 256) {
            val old = section[baseIndex + i]
            if (old == BlockStates.AIR && blockState != BlockStates.AIR) blockCounts[sectionIndex]++
            else if (old != BlockStates.AIR && blockState == BlockStates.AIR) blockCounts[sectionIndex]--
            section[baseIndex + i] = blockState
        }
        dirty = true
    }
}

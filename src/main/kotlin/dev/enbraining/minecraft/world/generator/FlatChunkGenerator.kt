package dev.enbraining.minecraft.world.generator

import dev.enbraining.minecraft.network.OutboundPacket
import dev.enbraining.minecraft.network.writeVarInt
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled

object BlockStates {
    const val AIR = 0
    const val STONE = 1
    const val GRASS_BLOCK = 9   // snowy=false (default state)
    const val DIRT = 10
    const val BEDROCK = 85
}

/**
 * Generates flat world chunk data packets for Minecraft 1.21.11 (protocol 774).
 *
 * Superflat layout (4 layers in section 0):
 * - Y=-64 (local y=0): bedrock
 * - Y=-63 (local y=1): dirt
 * - Y=-62 (local y=2): dirt
 * - Y=-61 (local y=3): grass_block
 * - Everything else: air
 *
 * IMPORTANT (1.21.5+ format changes):
 * - BPE=0 (single value): NO data array is sent (no length prefix, no data)
 * - BPE>0: Data array is sent WITHOUT a VarInt length prefix;
 *   the client computes the length from BPE and entry count.
 */
class FlatChunkGenerator {

    companion object {
        private const val SECTIONS_PER_CHUNK = 24
    }

    private val cachedChunkData = buildChunkSectionData()

    fun generateChunkPacket(chunkX: Int, chunkZ: Int): OutboundPacket {
        return object : OutboundPacket {
            override val packetId = 0x2C

            override fun write(buf: ByteBuf) {
                buf.writeInt(chunkX)
                buf.writeInt(chunkZ)

                // Heightmaps — MOTION_BLOCKING for flat world
                writeHeightmaps(buf)

                // Chunk data
                writeVarInt(buf, cachedChunkData.size)
                buf.writeBytes(cachedChunkData)

                // Block entities
                writeVarInt(buf, 0)

                // Light data
                writeLightData(buf)
            }
        }
    }

    private fun buildChunkSectionData(): ByteArray {
        val buf = Unpooled.buffer()
        try {
            for (sectionIndex in 0 until SECTIONS_PER_CHUNK) {
                if (sectionIndex == 0) {
                    // Section 0 (Y=-64 to Y=-49): ground layers
                    writeGroundSection(buf)
                } else {
                    // All other sections: air
                    writeSingleValueSection(buf, 0, BlockStates.AIR)
                }
            }
            val bytes = ByteArray(buf.readableBytes())
            buf.readBytes(bytes)
            return bytes
        } finally {
            buf.release()
        }
    }

    /**
     * Write a section where every block is the same (BPE=0 single-value palette).
     *
     * 1.21.5+ format: BPE=0 means NO data array at all (no length, no longs).
     */
    private fun writeSingleValueSection(buf: ByteBuf, blockCount: Int, blockStateId: Int) {
        buf.writeShort(blockCount)

        // Block states - single value
        buf.writeByte(0) // BPE = 0
        writeVarInt(buf, blockStateId)
        // No data array for BPE=0

        // Biomes - single value
        buf.writeByte(0)
        writeVarInt(buf, 0) // plains
        // No data array for BPE=0
    }

    /**
     * Ground section with mixed blocks using indirect palette (BPE=4).
     *
     * y=0: bedrock, y=1: dirt, y=2: dirt, y=3: grass_block, y=4-15: air
     * Block index = (y << 8) | (z << 4) | x  (same as (y*16+z)*16+x)
     *
     * 1.21.5+ format: Data array length VarInt is NOT sent;
     * the client computes: ceil(4096 / floor(64/4)) = ceil(4096/16) = 256 longs.
     */
    private fun writeGroundSection(buf: ByteBuf) {
        // 4 layers of 256 blocks = 1024 non-air blocks
        buf.writeShort(1024)

        // Indirect palette with BPE=4
        val bpe = 4
        buf.writeByte(bpe)

        // Palette: [0=air, 1=bedrock, 2=dirt, 3=grass_block]
        writeVarInt(buf, 4)
        writeVarInt(buf, BlockStates.AIR)
        writeVarInt(buf, BlockStates.BEDROCK)
        writeVarInt(buf, BlockStates.DIRT)
        writeVarInt(buf, BlockStates.GRASS_BLOCK)

        // Data array: 4096 entries, 4 bits each
        // 64 / 4 = 16 entries per long, 4096 / 16 = 256 longs
        // NO length VarInt prefix in 1.21.5+
        val entriesPerLong = 16
        val numLongs = 256

        // Pre-compute palette index for each y level
        val yPalette = IntArray(16)
        yPalette[0] = 1 // bedrock
        yPalette[1] = 2 // dirt
        yPalette[2] = 2 // dirt
        yPalette[3] = 3 // grass_block
        // y=4..15 stay 0 (air)

        // Pack blocks. Index order: (y*16+z)*16+x
        // Each long holds 16 consecutive entries.
        // Longs 0-15:   y=0, z=0..15 -> all bedrock (palette 1)
        // Longs 16-31:  y=1, z=0..15 -> all dirt (palette 2)
        // Longs 32-47:  y=2, z=0..15 -> all dirt (palette 2)
        // Longs 48-63:  y=3, z=0..15 -> all grass_block (palette 3)
        // Longs 64-255: y=4..15       -> all air (palette 0)

        for (longIdx in 0 until numLongs) {
            val startBlockIdx = longIdx * entriesPerLong
            val y = startBlockIdx / 256
            val paletteIdx = yPalette[y]

            val longValue = if (paletteIdx == 0) {
                0L
            } else {
                var v = 0L
                for (i in 0 until entriesPerLong) {
                    v = v or (paletteIdx.toLong() shl (i * bpe))
                }
                v
            }
            buf.writeLong(longValue)
        }

        // Biomes - single value (plains)
        buf.writeByte(0)
        writeVarInt(buf, 0)
        // No data array for BPE=0
    }

    /**
     * Write MOTION_BLOCKING heightmap.
     *
     * For 1.21.11 typed-array format:
     *   VarInt count of heightmaps
     *   For each: VarInt type + Prefixed Array of Longs
     *
     * Flat world surface at Y=-61, so heightmap value = -61 + 1 - (-64) = 4.
     * Bits per entry = ceil(log2(384 + 1)) = 9.
     * Entries per long = floor(64 / 9) = 7.
     * Number of longs = ceil(256 / 7) = 37.
     */
    private fun writeHeightmaps(buf: ByteBuf) {
        writeVarInt(buf, 1) // 1 heightmap entry

        // Type: MOTION_BLOCKING = 4
        writeVarInt(buf, 4)

        // Data: Prefixed Array of Longs (37 longs)
        val bitsPerEntry = 9
        val entriesPerLong = 7  // floor(64 / 9)
        val numLongs = 37       // ceil(256 / 7)
        val heightValue = 4L    // surface at Y=-61 → -61 + 1 - (-64) = 4

        writeVarInt(buf, numLongs)
        for (longIdx in 0 until numLongs) {
            val entriesInThisLong = minOf(entriesPerLong, 256 - longIdx * entriesPerLong)
            var v = 0L
            for (i in 0 until entriesInThisLong) {
                v = v or (heightValue shl (i * bitsPerEntry))
            }
            buf.writeLong(v)
        }
    }

    /**
     * Write light data with full-brightness sky light for all sections.
     *
     * Light sections = chunk sections + 2 (one above, one below) = 26 sections.
     * BitSet format: VarInt(count of longs) + longs.
     */
    private fun writeLightData(buf: ByteBuf) {
        val lightSectionCount = SECTIONS_PER_CHUNK + 2 // 26

        // Sky Light Mask — BitSet with all 26 bits set
        writeVarInt(buf, 1) // 1 long in the BitSet
        buf.writeLong((1L shl lightSectionCount) - 1) // bits 0..25

        // Block Light Mask — empty
        writeVarInt(buf, 0)

        // Empty Sky Light Mask — empty (we provide data for all sections)
        writeVarInt(buf, 0)

        // Empty Block Light Mask — empty
        writeVarInt(buf, 0)

        // Sky Light arrays — 26 arrays of 2048 bytes, all 0xFF (light level 15)
        writeVarInt(buf, lightSectionCount)
        val fullLight = ByteArray(2048) { 0xFF.toByte() }
        for (i in 0 until lightSectionCount) {
            writeVarInt(buf, 2048)
            buf.writeBytes(fullLight)
        }

        // Block Light arrays — none
        writeVarInt(buf, 0)
    }
}

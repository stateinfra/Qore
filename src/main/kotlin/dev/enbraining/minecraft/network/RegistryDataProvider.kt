package dev.enbraining.minecraft.network

import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandlerContext
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets

/**
 * Simple NBT writer for network NBT format (anonymous root compound).
 */
object NbtWriter {
    private const val TAG_END: Byte = 0x00
    private const val TAG_BYTE: Byte = 0x01
    private const val TAG_SHORT: Byte = 0x02
    private const val TAG_INT: Byte = 0x03
    private const val TAG_LONG: Byte = 0x04
    private const val TAG_FLOAT: Byte = 0x05
    private const val TAG_DOUBLE: Byte = 0x06
    private const val TAG_STRING: Byte = 0x08
    private const val TAG_LIST: Byte = 0x09
    private const val TAG_COMPOUND: Byte = 0x0A

    /** Start anonymous root compound (network NBT - no name) */
    fun startRootCompound(buf: ByteBuf) {
        buf.writeByte(TAG_COMPOUND.toInt())
    }

    /** Start a named compound tag inside another compound */
    fun startCompound(buf: ByteBuf, name: String) {
        buf.writeByte(TAG_COMPOUND.toInt())
        writeTagName(buf, name)
    }

    /** End a compound tag */
    fun endCompound(buf: ByteBuf) {
        buf.writeByte(TAG_END.toInt())
    }

    /**
     * Start a named list tag.
     * After calling this, write [count] elements of [elementType] WITHOUT tag headers.
     * For compound elements, write compound contents (fields + TAG_END) for each element.
     */
    fun startList(buf: ByteBuf, name: String, elementType: Byte, count: Int) {
        buf.writeByte(TAG_LIST.toInt())
        writeTagName(buf, name)
        buf.writeByte(elementType.toInt())
        buf.writeInt(count)
    }

    fun writeByte(buf: ByteBuf, name: String, value: Int) {
        buf.writeByte(TAG_BYTE.toInt())
        writeTagName(buf, name)
        buf.writeByte(value)
    }

    fun writeShort(buf: ByteBuf, name: String, value: Int) {
        buf.writeByte(TAG_SHORT.toInt())
        writeTagName(buf, name)
        buf.writeShort(value)
    }

    fun writeInt(buf: ByteBuf, name: String, value: Int) {
        buf.writeByte(TAG_INT.toInt())
        writeTagName(buf, name)
        buf.writeInt(value)
    }

    fun writeLong(buf: ByteBuf, name: String, value: Long) {
        buf.writeByte(TAG_LONG.toInt())
        writeTagName(buf, name)
        buf.writeLong(value)
    }

    fun writeFloat(buf: ByteBuf, name: String, value: Float) {
        buf.writeByte(TAG_FLOAT.toInt())
        writeTagName(buf, name)
        buf.writeFloat(value)
    }

    fun writeDouble(buf: ByteBuf, name: String, value: Double) {
        buf.writeByte(TAG_DOUBLE.toInt())
        writeTagName(buf, name)
        buf.writeDouble(value)
    }

    fun writeString(buf: ByteBuf, name: String, value: String) {
        buf.writeByte(TAG_STRING.toInt())
        writeTagName(buf, name)
        writeNbtString(buf, value)
    }

    /** Write an NBT string value (unsigned short length prefix) */
    private fun writeNbtString(buf: ByteBuf, str: String) {
        val bytes = str.toByteArray(StandardCharsets.UTF_8)
        buf.writeShort(bytes.size)
        buf.writeBytes(bytes)
    }

    /** Write a tag name (unsigned short length prefix) */
    private fun writeTagName(buf: ByteBuf, name: String) {
        writeNbtString(buf, name)
    }
}

/**
 * Provides all registry data packets for Minecraft 1.21.11 (protocol 774).
 */
object RegistryDataProvider {
    private val logger = LoggerFactory.getLogger(RegistryDataProvider::class.java)

    // Registries that are sent with 0 entries (truly optional)
    private val emptyRegistries = listOf(
        "minecraft:banner_pattern",
        "minecraft:trim_pattern",
        "minecraft:trim_material",
        "minecraft:enchantment",
        "minecraft:jukebox_song",
        "minecraft:instrument",
        "minecraft:dialog",
        "minecraft:test_environment",
        "minecraft:test_instance"
    )

    // All damage types for 1.21.11
    private val damageTypes = listOf(
        "minecraft:arrow",
        "minecraft:bad_respawn_point",
        "minecraft:cactus",
        "minecraft:campfire",
        "minecraft:cramming",
        "minecraft:dragon_breath",
        "minecraft:drown",
        "minecraft:dry_out",
        "minecraft:ender_pearl",
        "minecraft:explosion",
        "minecraft:fall",
        "minecraft:falling_anvil",
        "minecraft:falling_block",
        "minecraft:falling_stalactite",
        "minecraft:fireball",
        "minecraft:fireworks",
        "minecraft:fly_into_wall",
        "minecraft:freeze",
        "minecraft:generic",
        "minecraft:generic_kill",
        "minecraft:hot_floor",
        "minecraft:in_fire",
        "minecraft:in_wall",
        "minecraft:indirect_magic",
        "minecraft:lava",
        "minecraft:lightning_bolt",
        "minecraft:mace_smash",
        "minecraft:magic",
        "minecraft:mob_attack",
        "minecraft:mob_attack_no_aggro",
        "minecraft:mob_projectile",
        "minecraft:on_fire",
        "minecraft:out_of_world",
        "minecraft:outside_border",
        "minecraft:player_attack",
        "minecraft:player_explosion",
        "minecraft:sonic_boom",
        "minecraft:spit",
        "minecraft:spear",
        "minecraft:stalagmite",
        "minecraft:starve",
        "minecraft:sting",
        "minecraft:sweet_berry_bush",
        "minecraft:thorns",
        "minecraft:thrown",
        "minecraft:trident",
        "minecraft:unattributed_fireball",
        "minecraft:wind_charge",
        "minecraft:wither",
        "minecraft:wither_skull"
    )

    fun sendRegistries(ctx: ChannelHandlerContext) {
        // 1. minecraft:dimension_type
        sendDimensionTypeRegistry(ctx)

        // 2. minecraft:worldgen/biome
        sendBiomeRegistry(ctx)

        // 3. minecraft:damage_type
        sendDamageTypeRegistry(ctx)

        // 4. minecraft:chat_type
        sendChatTypeRegistry(ctx)

        // 5. Required non-empty registries
        sendCatVariantRegistry(ctx)
        sendChickenVariantRegistry(ctx)
        sendCowVariantRegistry(ctx)
        sendFrogVariantRegistry(ctx)
        sendPaintingVariantRegistry(ctx)
        sendPigVariantRegistry(ctx)
        sendWolfSoundVariantRegistry(ctx)
        sendWolfVariantRegistry(ctx)
        sendZombieNautilusVariantRegistry(ctx)

        // 5. Empty registries
        for (registry in emptyRegistries) {
            sendEmptyRegistry(ctx, registry)
        }

        val nonEmptyCount = 3 + 9 // dimension_type, biome, damage_type + 9 variant registries
        logger.info("Sent {} registry data packets ({} with data + {} empty)",
            nonEmptyCount + emptyRegistries.size, nonEmptyCount, emptyRegistries.size)
    }

    private fun sendEmptyRegistry(ctx: ChannelHandlerContext, registryId: String) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, registryId)
                writeVarInt(buf, 0) // 0 entries
            }
        })
    }

    // ──────────────────────────────────────────────
    // Helper: write spawn_conditions list with a single {priority: 0} compound
    // ──────────────────────────────────────────────
    private fun writeSpawnConditions(buf: ByteBuf) {
        NbtWriter.startList(buf, "spawn_conditions", 0x0A, 1) // TAG_COMPOUND, 1 element
        // compound element contents (no tag header for list elements)
        NbtWriter.writeInt(buf, "priority", 0)
        NbtWriter.endCompound(buf) // end this compound element
    }

    // ──────────────────────────────────────────────
    // Helper: write a text component compound {translate: "..."}
    // ──────────────────────────────────────────────
    private fun writeTextComponent(buf: ByteBuf, name: String, translateKey: String) {
        NbtWriter.startCompound(buf, name)
        NbtWriter.writeString(buf, "translate", translateKey)
        NbtWriter.endCompound(buf)
    }

    // ──────────────────────────────────────────────
    // 1. dimension_type — updated for 1.21.11
    // ──────────────────────────────────────────────
    private fun sendDimensionTypeRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:dimension_type")
                writeVarInt(buf, 1) // 1 entry

                // Entry: minecraft:overworld
                writeString(buf, "minecraft:overworld")
                buf.writeBoolean(true) // Has data

                // NBT data (network NBT - anonymous root compound)
                NbtWriter.startRootCompound(buf)
                NbtWriter.writeFloat(buf, "ambient_light", 0.0f)

                // attributes compound
                NbtWriter.startCompound(buf, "attributes")

                // minecraft:audio/ambient_sounds
                NbtWriter.startCompound(buf, "minecraft:audio/ambient_sounds")
                NbtWriter.startCompound(buf, "mood")
                NbtWriter.writeInt(buf, "block_search_extent", 8)
                NbtWriter.writeDouble(buf, "offset", 2.0)
                NbtWriter.writeString(buf, "sound", "minecraft:ambient.cave")
                NbtWriter.writeInt(buf, "tick_delay", 6000)
                NbtWriter.endCompound(buf) // end mood
                NbtWriter.endCompound(buf) // end minecraft:audio/ambient_sounds

                // minecraft:audio/background_music
                NbtWriter.startCompound(buf, "minecraft:audio/background_music")
                NbtWriter.startCompound(buf, "creative")
                NbtWriter.writeInt(buf, "max_delay", 24000)
                NbtWriter.writeInt(buf, "min_delay", 12000)
                NbtWriter.writeString(buf, "sound", "minecraft:music.creative")
                NbtWriter.endCompound(buf)
                NbtWriter.startCompound(buf, "default")
                NbtWriter.writeInt(buf, "max_delay", 24000)
                NbtWriter.writeInt(buf, "min_delay", 12000)
                NbtWriter.writeString(buf, "sound", "minecraft:music.game")
                NbtWriter.endCompound(buf)
                NbtWriter.endCompound(buf) // end minecraft:audio/background_music

                // minecraft:gameplay/bed_rule
                NbtWriter.startCompound(buf, "minecraft:gameplay/bed_rule")
                NbtWriter.writeString(buf, "can_set_spawn", "always")
                NbtWriter.writeString(buf, "can_sleep", "when_dark")
                NbtWriter.startCompound(buf, "error_message")
                NbtWriter.writeString(buf, "translate", "block.minecraft.bed.no_sleep")
                NbtWriter.endCompound(buf)
                NbtWriter.endCompound(buf) // end minecraft:gameplay/bed_rule

                // minecraft:gameplay/respawn_anchor_works
                NbtWriter.writeByte(buf, "minecraft:gameplay/respawn_anchor_works", 0)

                // minecraft:visual/cloud_color
                NbtWriter.writeString(buf, "minecraft:visual/cloud_color", "#ccffffff")

                // minecraft:visual/cloud_height
                NbtWriter.writeFloat(buf, "minecraft:visual/cloud_height", 192.33f)

                // minecraft:visual/fog_color
                NbtWriter.writeString(buf, "minecraft:visual/fog_color", "#c0d8ff")

                // minecraft:visual/sky_color
                NbtWriter.writeString(buf, "minecraft:visual/sky_color", "#78a7ff")

                NbtWriter.endCompound(buf) // end attributes

                NbtWriter.writeDouble(buf, "coordinate_scale", 1.0)
                NbtWriter.writeString(buf, "effects", "minecraft:overworld")
                NbtWriter.writeByte(buf, "has_ceiling", 0)
                NbtWriter.writeByte(buf, "has_skylight", 1)
                NbtWriter.writeInt(buf, "height", 384)
                NbtWriter.writeString(buf, "infiniburn", "#minecraft:infiniburn_overworld")
                NbtWriter.writeInt(buf, "logical_height", 384)
                NbtWriter.writeInt(buf, "min_y", -64)
                NbtWriter.writeInt(buf, "monster_spawn_block_light_limit", 0)

                // monster_spawn_light_level
                NbtWriter.startCompound(buf, "monster_spawn_light_level")
                NbtWriter.writeString(buf, "type", "minecraft:uniform")
                NbtWriter.writeInt(buf, "max_inclusive", 7)
                NbtWriter.writeInt(buf, "min_inclusive", 0)
                NbtWriter.endCompound(buf) // end monster_spawn_light_level

                NbtWriter.writeByte(buf, "natural", 1)

                NbtWriter.endCompound(buf) // end root
            }
        })
    }

    // ──────────────────────────────────────────────
    // 2. worldgen/biome — unchanged (was working)
    // ──────────────────────────────────────────────
    private fun sendBiomeRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:worldgen/biome")
                writeVarInt(buf, 1) // 1 entry

                // Entry: minecraft:plains
                writeString(buf, "minecraft:plains")
                buf.writeBoolean(true) // Has data

                // NBT data
                NbtWriter.startRootCompound(buf)
                NbtWriter.writeByte(buf, "has_precipitation", 1)
                NbtWriter.writeFloat(buf, "temperature", 0.8f)
                NbtWriter.writeFloat(buf, "downfall", 0.4f)

                // effects compound
                NbtWriter.startCompound(buf, "effects")
                NbtWriter.writeInt(buf, "sky_color", 7907327)
                NbtWriter.writeInt(buf, "water_fog_color", 329011)
                NbtWriter.writeInt(buf, "fog_color", 12638463)
                NbtWriter.writeInt(buf, "water_color", 4159204)

                // mood_sound compound
                NbtWriter.startCompound(buf, "mood_sound")
                NbtWriter.writeString(buf, "sound", "minecraft:ambient.cave")
                NbtWriter.writeInt(buf, "tick_delay", 6000)
                NbtWriter.writeInt(buf, "block_search_extent", 8)
                NbtWriter.writeDouble(buf, "offset", 2.0)
                NbtWriter.endCompound(buf) // end mood_sound

                NbtWriter.endCompound(buf) // end effects
                NbtWriter.endCompound(buf) // end root
            }
        })
    }

    // ──────────────────────────────────────────────
    // 3. damage_type — unchanged (was working)
    // ──────────────────────────────────────────────
    private fun sendDamageTypeRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:damage_type")
                writeVarInt(buf, damageTypes.size)

                for (damageType in damageTypes) {
                    writeString(buf, damageType) // Entry ID
                    buf.writeBoolean(true) // Has data

                    // NBT data
                    val messageId = damageType.removePrefix("minecraft:")
                    NbtWriter.startRootCompound(buf)
                    NbtWriter.writeString(buf, "message_id", messageId)
                    NbtWriter.writeString(buf, "scaling", "never")
                    NbtWriter.writeFloat(buf, "exhaustion", 0.0f)
                    NbtWriter.endCompound(buf) // end root
                }
            }
        })
    }

    // ──────────────────────────────────────────────
    // 4. Required non-empty variant registries
    // ──────────────────────────────────────────────

    private fun sendCatVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:cat_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:black")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "asset_id", "minecraft:entity/cat/black")
                writeSpawnConditions(buf)
                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendChickenVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:chicken_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:temperate")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "asset_id", "minecraft:entity/chicken/temperate_chicken")
                writeSpawnConditions(buf)
                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendCowVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:cow_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:temperate")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "asset_id", "minecraft:entity/cow/temperate_cow")
                writeSpawnConditions(buf)
                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendFrogVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:frog_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:temperate")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "asset_id", "minecraft:entity/frog/temperate_frog")
                writeSpawnConditions(buf)
                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendPaintingVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:painting_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:kebab")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "asset_id", "minecraft:kebab")
                NbtWriter.writeInt(buf, "height", 1)
                NbtWriter.writeInt(buf, "width", 1)
                writeTextComponent(buf, "title", "painting.minecraft.kebab.title")
                writeTextComponent(buf, "author", "painting.minecraft.kebab.author")
                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendPigVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:pig_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:temperate")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "asset_id", "minecraft:entity/pig/temperate_pig")
                writeSpawnConditions(buf)
                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendWolfSoundVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:wolf_sound_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:classic")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "ambient_sound", "minecraft:entity.wolf.ambient")
                NbtWriter.writeString(buf, "death_sound", "minecraft:entity.wolf.death")
                NbtWriter.writeString(buf, "growl_sound", "minecraft:entity.wolf.growl")
                NbtWriter.writeString(buf, "hurt_sound", "minecraft:entity.wolf.hurt")
                NbtWriter.writeString(buf, "pant_sound", "minecraft:entity.wolf.pant")
                NbtWriter.writeString(buf, "whine_sound", "minecraft:entity.wolf.whine")
                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendWolfVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:wolf_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:pale")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)

                // assets compound
                NbtWriter.startCompound(buf, "assets")
                NbtWriter.writeString(buf, "angry", "minecraft:entity/wolf/wolf_angry")
                NbtWriter.writeString(buf, "tame", "minecraft:entity/wolf/wolf_tame")
                NbtWriter.writeString(buf, "wild", "minecraft:entity/wolf/wolf")
                NbtWriter.endCompound(buf) // end assets

                writeSpawnConditions(buf)

                NbtWriter.endCompound(buf)
            }
        })
    }

    private fun sendZombieNautilusVariantRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:zombie_nautilus_variant")
                writeVarInt(buf, 1)

                writeString(buf, "minecraft:temperate")
                buf.writeBoolean(true)

                NbtWriter.startRootCompound(buf)
                NbtWriter.writeString(buf, "asset_id", "minecraft:entity/nautilus/zombie_nautilus")
                writeSpawnConditions(buf)
                NbtWriter.endCompound(buf)
            }
        })
    }

    // ──────────────────────────────────────────────
    // chat_type — required for chat message rendering
    // ──────────────────────────────────────────────
    private fun sendChatTypeRegistry(ctx: ChannelHandlerContext) {
        ctx.write(object : OutboundPacket {
            override val packetId = 0x07
            override fun write(buf: ByteBuf) {
                writeString(buf, "minecraft:chat_type")
                writeVarInt(buf, 1) // 1 entry

                writeString(buf, "minecraft:chat")
                buf.writeBoolean(true) // Has data

                NbtWriter.startRootCompound(buf)

                // chat decoration
                NbtWriter.startCompound(buf, "chat")
                NbtWriter.writeString(buf, "translation_key", "chat.type.text")
                NbtWriter.startList(buf, "parameters", 0x08, 2) // TAG_STRING list, 2 elements
                // List string elements (no tag header, just the string data)
                val senderBytes = "sender".toByteArray(Charsets.UTF_8)
                buf.writeShort(senderBytes.size)
                buf.writeBytes(senderBytes)
                val contentBytes = "content".toByteArray(Charsets.UTF_8)
                buf.writeShort(contentBytes.size)
                buf.writeBytes(contentBytes)
                NbtWriter.endCompound(buf) // end chat

                // narration decoration
                NbtWriter.startCompound(buf, "narration")
                NbtWriter.writeString(buf, "translation_key", "chat.type.text.narrate")
                NbtWriter.startList(buf, "parameters", 0x08, 2)
                buf.writeShort(senderBytes.size)
                buf.writeBytes(senderBytes)
                buf.writeShort(contentBytes.size)
                buf.writeBytes(contentBytes)
                NbtWriter.endCompound(buf) // end narration

                NbtWriter.endCompound(buf) // end root
            }
        })
    }
}

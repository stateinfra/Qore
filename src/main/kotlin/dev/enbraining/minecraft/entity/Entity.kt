package dev.enbraining.minecraft.entity

import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

abstract class Entity(
    val entityId: Int = nextEntityId(),
    val uuid: UUID = UUID.randomUUID()
) {
    var x: Double = 0.0
    var y: Double = 0.0
    var z: Double = 0.0
    var yaw: Float = 0.0f
    var pitch: Float = 0.0f
    var onGround: Boolean = false

    val chunkX: Int get() = (x.toInt()) shr 4
    val chunkZ: Int get() = (z.toInt()) shr 4

    open fun tick(tickNumber: Long) {}

    companion object {
        private val entityIdCounter = AtomicInteger(1)
        fun nextEntityId(): Int = entityIdCounter.getAndIncrement()
    }
}

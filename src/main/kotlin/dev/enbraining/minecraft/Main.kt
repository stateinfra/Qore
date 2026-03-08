package dev.enbraining.minecraft

import kotlinx.coroutines.*
import java.util.concurrent.Executors

object ServerDispatchers {
    val region = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors()).asCoroutineDispatcher()
    val worldGen = Dispatchers.Default
    val storage = Dispatchers.IO
    val network = Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()
    val redstone = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
}

fun main() {
    MinecraftServer.start(port = 25565)
}

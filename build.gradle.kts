plugins {
    kotlin("jvm") version "2.0.21"
    application
}

group = "dev.enbraining.qore"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
}

dependencies {
    implementation("io.netty:netty-all:4.1.107.Final")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.0")
    implementation("org.jctools:jctools-core:4.0.3")
    implementation("net.kyori:adventure-nbt:4.17.0")
    implementation("org.slf4j:slf4j-api:2.0.12")
    implementation("ch.qos.logback:logback-classic:1.5.3")
}

application {
    mainClass.set("dev.enbraining.minecraft.MainKt")
    applicationDefaultJvmArgs = listOf(
        "--enable-preview"
    )
}

tasks.jar {
    manifest {
        attributes["Main-Class"] = "dev.enbraining.minecraft.MainKt"
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
}

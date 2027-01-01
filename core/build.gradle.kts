plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}
kotlin { jvmToolchain(17) }
dependencies {
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}
tasks.test { useJUnit(); environment("SAMNET_LIVE", System.getenv("SAMNET_LIVE") ?: "");  maxHeapSize = "1g"; testLogging { showStandardStreams = true; events("passed","failed") } }

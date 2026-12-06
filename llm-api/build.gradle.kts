plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

dependencies {
    // Binario oficial de llama-server por release (P1): variante, descarga, versiones.
    api(project(":binarios"))
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("io.ktor:ktor-client-core:3.6.2")
    implementation("io.ktor:ktor-client-cio:3.6.2")

    // Tests: JUnit 5. Ver docs/TESTING.md.
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

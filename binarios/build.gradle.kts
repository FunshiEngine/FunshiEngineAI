plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

// Binarios nativos por release (llama.cpp, whisper.cpp, sherpa-onnx): detectar el
// hardware, elegir la variante, descargar, verificar, instalar, actualizar en el
// siguiente arranque y revertir versiones rotas. HTTP con el HttpClient del JDK
// (sin ktor), como voice-api.
dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    // Tests: JUnit 5. Ver docs/TESTING.md.
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

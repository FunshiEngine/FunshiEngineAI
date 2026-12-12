plugins {
    kotlin("jvm")
}

dependencies {
    // Tests: JUnit 5. Ver doc/TESTING.md.
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

tasks.test {
    useJUnitPlatform { excludeTags("perf") }
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Diagramas UML (P10): modelo, parseo de Mermaid/PlantUML, layout y escena.
// Kotlin puro, sin Compose: la vista previa y el SVG/PNG consumen la escena.

// Pruebas de rendimiento (etiqueta "perf"): imprimen tiempos y nunca fallan por
// tiempo. No corren con `test` ni en la CI: `./gradlew perfTest` antes y después.
val perfTest by tasks.registering(Test::class) {
    description = "Pruebas de rendimiento: imprimen tiempos, no fallan por tiempo."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform { includeTags("perf") }
    systemProperty("java.awt.headless", "true")
    outputs.upToDateWhen { false }
    testLogging { showStandardStreams = true }
}

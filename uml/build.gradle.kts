plugins {
    kotlin("jvm")
}

dependencies {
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

// Diagramas UML (P10): modelo, parseo de Mermaid/PlantUML, layout y escena.
// Kotlin puro, sin Compose: la vista previa y el SVG/PNG consumen la escena.

plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

dependencies {
    api(project(":llm-api"))
    // Voz: audio, dictado y locución (módulo hermano de llm-api).
    api(project(":voice-api"))
    // Assets y Pixel Art (agente pintor, puente FunshiAssets y difusión SDXL).
    api(project(":assets-api"))

    // Tests: JUnit 5. Ver doc/TESTING.md.
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.4")
}

// La version de la app (gradle.properties) entra en los recursos para que el
// worker de assets y registry/ai.json informen la misma que el instalador.
val appVersion = providers.gradleProperty("appVersion")

tasks.processResources {
    inputs.property("appVersion", appVersion)
    filesMatching("funshiengineai/version.properties") {
        expand("appVersion" to appVersion.get())
    }
}

tasks.test {
    useJUnitPlatform { excludeTags("perf") }
    systemProperty("funshi.appVersion", appVersion.get())
    // Los tests tocan AWT (render de math) y Swing: nunca un escritorio.
    systemProperty("java.awt.headless", "true")
    // Contrato con el FunshiAssets real (ContratoFunshiAssetsTest): si cambia
    // el binario, los resultados guardados no sirven.
    inputs.property("funshiAssetsExe", providers.environmentVariable("FUNSHI_ASSETS_EXE").orElse(""))
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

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

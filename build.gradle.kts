import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    kotlin("jvm") version "2.5.0" apply false
    kotlin("plugin.serialization") version "2.5.0" apply false
    kotlin("plugin.compose") version "2.5.0" apply false
    id("org.jetbrains.compose") version "1.13.0" apply false
}

/**
 * JDK del proyecto: 21 (README, "Requisitos"). Gradle puede correr con un JDK
 * más nuevo (p. ej. 25), pero TODOS los módulos compilan, testean y ejecutan
 * con un toolchain 21. Si no hay uno instalado, Gradle lo descarga
 * (foojay-resolver en settings.gradle.kts).
 */
val jdkDelProyecto = 21

subprojects {
    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinJvmProjectExtension> { jvmToolchain(jdkDelProyecto) }
    }
}

// `./gradlew perfTest`: mediciones de búsqueda, chunker y layout UML (ver doc/TESTING.md).
tasks.register("perfTest") {
    description = "Corre las pruebas de rendimiento de todos los módulos que las tienen."
    group = "verification"
    dependsOn(":backend:perfTest", ":uml:perfTest")
}

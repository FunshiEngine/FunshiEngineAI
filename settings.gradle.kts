pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
plugins {
    // Descarga el JDK del toolchain (21) si no está instalado.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "docs-chatbot"
include(":binarios", ":llm-api", ":voice-api", ":assets-api", ":backend", ":frontend", ":estructuras", ":uml")

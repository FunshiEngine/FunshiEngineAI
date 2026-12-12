package rag.config

import java.util.Properties

/**
 * Versión de FunshiEngineAI.
 *
 * Sale de `appVersion` en `gradle.properties`, la misma que usa jpackage para
 * la app empaquetada: Gradle la escribe en `funshiengineai/version.properties`
 * al copiar los recursos. Así el worker de assets y `registry/ai.json` no
 * pueden quedar con otro número que la app.
 */
object AppVersion {
    val actual: String by lazy {
        val props = Properties()
        AppVersion::class.java.getResourceAsStream("/funshiengineai/version.properties")?.use { props.load(it) }
        props.getProperty("version")?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("\$") } ?: "desconocida"
    }
}

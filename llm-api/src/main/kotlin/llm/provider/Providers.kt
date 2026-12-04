package llm.provider

import java.net.URI

/**
 * Un proveedor de APIs OpenAI-compatibles (catálogo fijo, como el `ApiProvider`
 * de LATextAI y la CLI). La clave es **una por proveedor**: todas las APIs
 * guardadas del mismo proveedor, la voz y la visión la comparten.
 */
data class ProviderSpec(
    /** "openai", "google", "nvidia"… (clave en `credentials.json`). */
    val id: String,
    val label: String,
    /** URL base por defecto ("" en `custom`). */
    val baseUrl: String,
    /** Variables de entorno estándar, en orden (respaldo si no hay clave guardada). */
    val envVars: List<String>,
    val needsKey: Boolean,
    val defaultModel: String,
    /** Tope de imagen inline en bytes (P4); 0 = sin tope conocido. */
    val maxImageBytes: Int = 0,
    /** Corre en la máquina (Ollama, LM Studio): sin clave y sin Internet. */
    val local: Boolean = false,
)

object Providers {
    const val CUSTOM = "custom"

    val all: List<ProviderSpec> = listOf(
        ProviderSpec(
            "google", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
            listOf("GEMINI_API_KEY", "GOOGLE_API_KEY"), needsKey = true, defaultModel = "gemini-3.8-flash",
        ),
        ProviderSpec(
            "openai", "OpenAI", "https://api.openai.com/v1",
            listOf("OPENAI_API_KEY"), needsKey = true, defaultModel = "gpt-4o-mini",
        ),
        ProviderSpec(
            "nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1",
            listOf("NVIDIA_API_KEY"), needsKey = true, defaultModel = "meta/llama-3.3-70b-instruct",
            // NVIDIA rechaza data URLs grandes en el cuerpo (LATextAI lo comprobó).
            maxImageBytes = 130_000,
        ),
        ProviderSpec(
            "openrouter", "OpenRouter", "https://openrouter.ai/api/v1",
            listOf("OPENROUTER_API_KEY"), needsKey = true, defaultModel = "openrouter/auto",
        ),
        ProviderSpec(
            "groq", "Groq", "https://api.groq.com/openai/v1",
            listOf("GROQ_API_KEY"), needsKey = true, defaultModel = "llama-3.3-70b-versatile",
        ),
        ProviderSpec(
            "xai", "Grok (xAI)", "https://api.x.ai/v1",
            listOf("XAI_API_KEY"), needsKey = true, defaultModel = "grok-4",
        ),
        ProviderSpec(
            "ollama", "Ollama (local)", "http://localhost:11434/v1",
            emptyList(), needsKey = false, defaultModel = "phi4-mini", local = true,
        ),
        ProviderSpec(
            "lmstudio", "LM Studio (local)", "http://localhost:1234/v1",
            emptyList(), needsKey = false, defaultModel = "local-model", local = true,
        ),
        ProviderSpec(
            CUSTOM, "Personalizado", "",
            emptyList(), needsKey = false, defaultModel = "",
        ),
    )

    fun byId(id: String): ProviderSpec? = all.firstOrNull { it.id == id }

    /**
     * Proveedor deducido de la URL (el `providerEfectivo` de la CLI): por host
     * y, en localhost, por puerto. Lo que no se reconoce es `custom`.
     */
    fun forUrl(baseUrl: String): String {
        val (host, port) = hostPort(baseUrl) ?: return CUSTOM
        return all.firstOrNull { spec ->
            val sp = hostPort(spec.baseUrl) ?: return@firstOrNull false
            if (isLoopback(host)) isLoopback(sp.first) && sp.second == port else sp.first == host
        }?.id ?: CUSTOM
    }

    /**
     * Id de la clave en `credentials.json` para [baseUrl]: el del proveedor; en
     * `custom`, `custom:<host[:puerto]>` (cada servidor propio es un servicio
     * distinto y no comparte clave con otro).
     */
    fun keyIdFor(baseUrl: String): String {
        val id = forUrl(baseUrl)
        if (id != CUSTOM) return id
        val hp = hostPort(baseUrl) ?: return CUSTOM
        return if (hp.second > 0) "$CUSTOM:${hp.first}:${hp.second}" else "$CUSTOM:${hp.first}"
    }

    /** ¿La URL apunta a esta máquina? (no hace falta clave). */
    fun isLocalUrl(baseUrl: String): Boolean = hostPort(baseUrl)?.first?.let(::isLoopback) ?: false

    private fun isLoopback(host: String) =
        host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "[::1]" || host == "0.0.0.0"

    /** Host en minúsculas y puerto explícito (-1 si no hay). */
    private fun hostPort(url: String): Pair<String, Int>? = runCatching {
        val u = URI(url.trim())
        val h = u.host?.lowercase() ?: return null
        h to u.port
    }.getOrNull()
}

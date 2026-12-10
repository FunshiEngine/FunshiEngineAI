package rag.config

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import rag.mcp.McpServerConfig
import rag.util.EscrituraAtomica

/**
 * Entrada del registro compartido del ecosistema (`<FUNSHI_HOME>/registry/<tool>.json`).
 * Cada herramienta escribe su propio archivo de forma atómica para evitar colisiones.
 */
@Serializable
data class FunshiToolRecord(
    val schemaVersion: Int = 1,
    val tool: String = "",
    val version: String = "",
    val executable: String = "",
    val dataDir: String = "",
    val command: String = "",
    val args: List<String> = emptyList(),
    val transport: String = "",
    val capabilities: List<String> = emptyList(),
)

/**
 * Resolución multiplataforma de `FUNSHI_HOME` y descubrimiento de herramientas
 * del ecosistema (`registry/mcp.json`, `registry/ai.json`).
 */
object FunshiEcosystemRegistry {
    const val FUNSHI_MCP_SERVER_ID = "funshi-engine"

    /**
     * Resuelve la raíz compartida `FUNSHI_HOME` siguiendo la misma regla que
     * `FunshiEngineOpenGL` y `FunshiEngineCLI`:
     *   1. Propiedad `-Dfunshi.home`
     *   2. Variable de entorno `FUNSHI_HOME`
     *   3. Windows: `%LOCALAPPDATA%\FunshiEngine` (respaldo `%APPDATA%\FunshiEngine`)
     *   4. Linux/macOS: `$XDG_DATA_HOME/FunshiEngine` (respaldo `$HOME/.local/share/FunshiEngine`)
     */
    fun resolveFunshiHome(
        funshiHomeProp: String? = System.getProperty("funshi.home"),
        env: (String) -> String? = System::getenv,
        osName: String = System.getProperty("os.name").orEmpty(),
        userHome: String = System.getProperty("user.home").orEmpty(),
    ): Path {
        funshiHomeProp?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return Path.of(it).toAbsolutePath().normalize()
        }
        env("FUNSHI_HOME")?.trim()?.takeIf { it.isNotEmpty() }?.let {
            return Path.of(it).toAbsolutePath().normalize()
        }
        val esWindows = osName.contains("win", ignoreCase = true)
        if (esWindows) {
            val base = env("LOCALAPPDATA")?.trim()?.takeIf { it.isNotEmpty() }
                ?: env("APPDATA")?.trim()?.takeIf { it.isNotEmpty() }
                ?: userHome
            return Path.of(base, "FunshiEngine").toAbsolutePath().normalize()
        }
        val xdg = env("XDG_DATA_HOME")?.trim()?.takeIf { it.isNotEmpty() }
        if (xdg != null) {
            return Path.of(xdg, "FunshiEngine").toAbsolutePath().normalize()
        }
        return Path.of(userHome, ".local", "share", "FunshiEngine").toAbsolutePath().normalize()
    }

    /** Publica `registry/ai.json` de forma atómica (best-effort), anunciando `--asset-worker`. */
    fun registerAi(
        funshiHome: Path = AppPaths.funshiHome,
        version: String = "",
        executable: String = currentExecutablePath(),
    ) {
        try {
            val target = funshiHome.resolve("registry").resolve("ai.json")
            val record = FunshiToolRecord(
                schemaVersion = 1,
                tool = "ai",
                version = version,
                executable = executable,
                command = executable,
                args = if (executable.isNotBlank()) listOf("--asset-worker") else emptyList(),
                transport = if (executable.isNotBlank()) "jsonl-stdio" else "",
                capabilities = listOf("pixel.agent", "pixel.diffusion", "pixel.hybrid"),
            )
            EscrituraAtomica.escribir(target, AppJson.encodeToString(record))
        } catch (_: Exception) {
            // Best-effort: nunca bloquear el arranque si la carpeta es de solo lectura.
        }
    }

    /**
     * Descubre el ejecutable `FunshiAssets` en este orden:
     *   1. Ruta manual configurada en `assets.funshiAssetsPath`.
     *   2. `<funshiHome>/registry/assets.json` (`command` / `executable`).
     *   3. Respaldo de desarrollo en el repo hermano `../FunshiEngineAssets/build/FunshiAssets(.exe)`.
     */
    fun discoverFunshiAssets(
        funshiHome: Path = AppPaths.funshiHome,
        configuredPath: String = "",
        workingDir: Path = Path.of("").toAbsolutePath().normalize(),
    ): Path? {
        configuredPath.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            val p = runCatching { Path.of(raw).toAbsolutePath().normalize() }.getOrNull()
            if (p != null && Files.isRegularFile(p)) return p
        }
        val regFile = funshiHome.resolve("registry").resolve("assets.json")
        if (Files.isRegularFile(regFile)) {
            val record = runCatching {
                AppJson.decodeFromString(FunshiToolRecord.serializer(), Files.readString(regFile))
            }.getOrNull()
            val cmd = record?.command?.ifBlank { record.executable }?.trim().orEmpty()
            if (cmd.isNotEmpty()) {
                val p = runCatching { Path.of(cmd).toAbsolutePath().normalize() }.getOrNull()
                if (p != null && Files.isRegularFile(p)) return p
            }
        }
        val exeName = if (System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)) {
            "FunshiAssets.exe"
        } else {
            "FunshiAssets"
        }
        val siblingCandidates = listOf(
            workingDir.resolve("../FunshiEngineAssets/build/$exeName").normalize(),
            workingDir.resolve("FunshiEngineAssets/build/$exeName").normalize(),
        )
        return siblingCandidates.firstOrNull { Files.isRegularFile(it) }
    }

    /**
     * Lee `<funshiHome>/registry/mcp.json` y, si apunta a un comando existente en
     * disco, devuelve la configuración lista para conectarlo por `stdio`.
     */
    fun discoverFunshiMcpServer(funshiHome: Path = AppPaths.funshiHome): McpServerConfig? {
        val file = funshiHome.resolve("registry").resolve("mcp.json")
        if (!Files.isRegularFile(file)) return null
        val record = runCatching {
            AppJson.decodeFromString(FunshiToolRecord.serializer(), Files.readString(file))
        }.getOrNull() ?: return null
        val transport = record.transport.ifBlank { "stdio" }
        if (!transport.equals("stdio", ignoreCase = true)) return null
        val cmd = record.command.ifBlank { record.executable }.trim()
        if (cmd.isEmpty()) return null
        val cmdPath = runCatching { Path.of(cmd) }.getOrNull() ?: return null
        if (!Files.isRegularFile(cmdPath)) return null
        return McpServerConfig(
            id = FUNSHI_MCP_SERVER_ID,
            name = "FunshiEngine MCP",
            transport = "stdio",
            command = cmdPath.toAbsolutePath().normalize().toString(),
            args = record.args,
            env = mapOf("FUNSHI_HOME" to funshiHome.toAbsolutePath().normalize().toString()),
            enabled = true,
        )
    }

    /**
     * Incorpora el servidor `funshi-engine` autodescubierto si el usuario no lo
     * declaró manualmente todavía. Nunca sobreescribe una configuración previa.
     */
    fun mergeDiscoveredMcp(config: AppConfig, funshiHome: Path = AppPaths.funshiHome): AppConfig {
        if (config.mcp.servers.any { it.id == FUNSHI_MCP_SERVER_ID }) return config
        val discovered = discoverFunshiMcpServer(funshiHome) ?: return config
        return config.copy(mcp = config.mcp.copy(servers = config.mcp.servers + discovered))
    }

    /**
     * Migración única no destructiva desde `~/.docs-chatbot` hacia `FUNSHI_HOME`.
     * Sólo actúa cuando el destino aún no tiene `config/app-config.json` y el
     * origen sí. Nunca pisa archivos existentes.
     */
    fun migrateLegacyDocsChatbotIfNeeded(legacyDir: Path, targetHome: Path): Boolean {
        val legacyNorm = legacyDir.toAbsolutePath().normalize()
        val targetNorm = targetHome.toAbsolutePath().normalize()
        if (legacyNorm == targetNorm) return false
        if (!Files.isRegularFile(legacyNorm.resolve("config/app-config.json"))) return false
        if (Files.isRegularFile(targetNorm.resolve("config/app-config.json"))) return false
        var copiedAny = false
        try {
            Files.walk(legacyNorm).use { stream ->
                stream.forEach { src ->
                    val rel = legacyNorm.relativize(src)
                    if (rel.toString().isEmpty()) return@forEach
                    val dst = targetNorm.resolve(rel)
                    if (Files.isDirectory(src)) {
                        Files.createDirectories(dst)
                    } else if (Files.isRegularFile(src) && !Files.exists(dst)) {
                        dst.parent?.let { Files.createDirectories(it) }
                        Files.copy(src, dst)
                        copiedAny = true
                    }
                }
            }
        } catch (_: Exception) {
            // Best-effort: si no se pudo copiar, el origen legacy permanece intacto.
        }
        return copiedAny
    }

    private fun currentExecutablePath(): String =
        runCatching { ProcessHandle.current().info().command().orElse("") }.getOrDefault("")
}

package rag.config

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.serialization.encodeToString
import llm.config.LlmConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import voice.config.SttConfig
import voice.config.VoiceConfig
import voice.config.SttProvider
import voice.config.TtsProvider

/**
 * Tests de la configuración de la app y su migración (F7 config v4, V1 config v5).
 *
 * La migración tiene que ser invisible: una config vieja migrada tiene que
 * comportarse EXACTO igual que antes (mismos topes, mismo motor, mismos
 * permisos). Si esto se rompe, el usuario ve cambios que no pidió.
 */
class ConfigMigrationTest {

    /** Config tal como quedó en v3 (sin las secciones nuevas). */
    private fun configV3(): AppConfig = AppConfig(
        llm = LlmConfig(configVersion = 3),
    )

    /** Config tal como quedó en v4 (con tools/outputs/latex/mcp, sin voz). */
    private fun configV4(): AppConfig = AppConfig(
        llm = LlmConfig(configVersion = 4),
    )

    /** Config tal como quedó en v5 (con voz, con los modelos en `models/`). */
    private fun configV5(): AppConfig = AppConfig(
        llm = LlmConfig(configVersion = 5, modelsDir = "models"),
    )

    @Test
    fun `la version actual es la 13`() {
        assertEquals(13, LlmConfig.CURRENT_CONFIG_VERSION)
    }

    @Test
    fun `una config v3 se migra a la actual`() {
        val migrada = configV3().migrated()
        assertEquals(13, migrada.llm.configVersion)
        assertEquals(32, migrada.assets.defaultSize)
        assertTrue(migrada.assets.validate().isEmpty())
    }

    @Test
    fun `una config v4 se migra a la 8`() {
        val migrada = configV4().migrated()
        assertEquals(LlmConfig.CURRENT_CONFIG_VERSION, migrada.llm.configVersion)
    }

    @Test
    fun `el aviso de voz lenta entra visible al migrar`() {
        assertEquals(false, configV4().migrated().voice.tts.avisoKokoroOculto)
    }

    @Test
    fun `la migracion no cambia los valores que ya existian`() {
        val original = configV3()
        val migrada = original.migrated()
        assertEquals(original.llm.hfRepo, migrada.llm.hfRepo)
        assertEquals(original.llm.hfFile, migrada.llm.hfFile)
        assertEquals(original.llm.temperature, migrada.llm.temperature)
        assertEquals(original.llm.maxTokens, migrada.llm.maxTokens)
        assertEquals(original.llm.chatTimeoutMs, migrada.llm.chatTimeoutMs)
        assertEquals(original.rag, migrada.rag)
    }

    @Test
    fun `la migracion agrega las secciones nuevas con los valores de antes`() {
        val migrada = configV3().migrated()
        // Los mismos valores que usaban las constantes del código.
        assertTrue(migrada.tools.enabled)
        assertEquals(60_000L, migrada.tools.timeoutMs)
        assertEquals("outputs", migrada.outputs.dir)
        assertEquals(5, migrada.outputs.maxFileMb)
        assertEquals(50, migrada.outputs.maxDownloadMb)
        assertEquals("", migrada.latex.engine)
        assertEquals(60_000L, migrada.latex.timeoutMs)
        assertEquals(1024, migrada.latex.maxDocumentKb)
        assertTrue(migrada.mcp.servers.isEmpty())
    }

    @Test
    fun `la migracion a la v5 deja la voz apagada`() {
        val migrada = configV4().migrated()
        assertFalse(migrada.voice.enabled, "la voz entra apagada: no cambia el comportamiento")
        assertEquals(SttProvider.NONE, migrada.voice.stt.provider)
        assertEquals(TtsProvider.NONE, migrada.voice.tts.provider)
    }

    @Test
    fun `la migracion a la v6 deja los modelos de texto en la carpeta de texto`() {
        val migrada = configV5().migrated()
        assertEquals("models/texto", migrada.llm.modelsDir)
    }

    @Test
    fun `la migracion a la v6 no toca la carpeta de los modelos de voz`() {
        val original = configV5()
        val migrada = original.migrated()
        assertEquals(original.voice.modelsDir, migrada.voice.modelsDir)
    }

    @Test
    fun `una config ya migrada no cambia`() {
        val v7 = AppConfig(llm = LlmConfig(configVersion = LlmConfig.CURRENT_CONFIG_VERSION))
        val otra = v7.migrated()
        assertEquals(v7.llm.configVersion, otra.llm.configVersion)
        assertEquals(v7.tools, otra.tools)
        assertEquals(v7.voice, otra.voice)
    }

    @Test
    fun `la migracion desde la version 1 conserva los arreglo viejos`() {
        val v1 = AppConfig(llm = LlmConfig(configVersion = 1))
        val migrada = v1.migrated()
        assertEquals(0L, migrada.llm.chatTimeoutMs, "v2 → v3 deja el timeout sin límite")
        assertEquals(LlmConfig.CURRENT_CONFIG_VERSION, migrada.llm.configVersion)
    }

    @Test
    fun `la v10 agrega la documentacion de FunshiEngine y agranda los fragmentos`() {
        val v9 = AppConfig(
            llm = LlmConfig(configVersion = 9),
            rag = RagConfig(githubSources = emptyList(), chunkSize = 1200, chunkOverlap = 150),
        )
        val m = v9.migrated()
        assertEquals(DOCS_FUNSHIENGINE, m.rag.githubSources)
        assertTrue(m.rag.githubSources.any { it.repo == "FunshiEngineOpenGL" && "doc/" in it.paths })
        assertEquals(1600, m.rag.chunkSize)
        assertEquals(200, m.rag.chunkOverlap)
    }

    @Test
    fun `la v10 respeta las fuentes y el tamaño que el usuario eligio`() {
        val propia = GithubSource(owner = "yo", repo = "docs")
        val v9 = AppConfig(
            llm = LlmConfig(configVersion = 9),
            rag = RagConfig(githubSources = listOf(propia), chunkSize = 900, chunkOverlap = 100),
        )
        val m = v9.migrated()
        assertEquals(listOf(propia), m.rag.githubSources)
        assertEquals(900, m.rag.chunkSize)
    }

    @Test
    fun `los prompts de Docs de fabrica viejos se reconocen y el nuevo prohibe inventar API`() {
        assertEquals(2, AppConfig.PROMPTS_DOCS_VIEJOS.size)
        val nuevo = AppConfig::class.java.getResourceAsStream("/default_system_prompt.md")!!.readBytes().toString(Charsets.UTF_8).trim()
        assertFalse(nuevo in AppConfig.PROMPTS_DOCS_VIEJOS, "el prompt nuevo no puede estar en la lista de viejos")
        assertTrue("Nunca inventes includes" in nuevo)
    }

    /** Una config v7 con claves en los cuatro lugares donde vivían. */
    private fun configV7ConClaves() = AppConfig(
        llm = LlmConfig(
            configVersion = 7,
            mode = llm.config.LlmMode.REMOTE,
            remoteBaseUrl = "https://api.openai.com/v1",
            apiKey = "sk-activa-1111",
            apiPresets = listOf(
                llm.config.ApiPreset("a", "OpenAI", "https://api.openai.com/v1", apiKey = "sk-otra-2222", model = "gpt-4o-mini"),
                llm.config.ApiPreset("b", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", apiKey = "AIza-3333", model = "gemini-3.8-flash"),
                llm.config.ApiPreset("c", "vLLM", "http://mi-vllm.lan:8000/v1", apiKey = "tok-4444", model = "qwen"),
            ),
        ),
        voice = VoiceConfig(
            stt = SttConfig(baseUrl = "https://api.groq.com/openai/v1", apiKey = "gsk-5555"),
            tts = voice.config.TtsConfig(apiKey = "sk-tts-6666"),
        ),
    )

    @Test
    fun `la migracion a la v8 junta las claves por proveedor`() {
        val claves = configV7ConClaves().clavesAMigrar()
        assertEquals(
            mapOf(
                "openai" to "sk-activa-1111", // gana la de la API activa
                "google" to "AIza-3333",
                "custom:mi-vllm.lan:8000" to "tok-4444",
                "groq" to "gsk-5555",
            ),
            claves,
        )
    }

    @Test
    fun `la migracion a la v8 no deja ninguna clave en la config`(@TempDir home: Path) {
        val migrada = configV7ConClaves().migrated(home)
        val json = AppJson.encodeToString(migrada)
        listOf("1111", "2222", "3333", "4444", "5555", "6666").forEach {
            assertFalse(json.contains(it), "quedó una clave en la config: …$it")
        }
        assertEquals(LlmConfig.CURRENT_CONFIG_VERSION, migrada.llm.configVersion)
        assertEquals(3, migrada.llm.apiPresets.size, "las APIs se conservan, sin clave")
    }

    @Test
    fun `la v9 agrega al catalogo guardado los modelos con vision sin tocar los del usuario`() {
        val propio = llm.config.ModelPreset("mio", "Mi modelo", "yo/repo-GGUF", "mio.gguf")
        // Un preset del usuario con el mismo id que uno con visión: se respeta.
        val mismoId = llm.config.ModelPreset("qwen3-vl-2b", "Mi Qwen", "yo/qwen-GGUF", "q.gguf")
        val v8 = AppConfig(llm = LlmConfig(configVersion = 8, modelCatalog = listOf(propio, mismoId)))
        val cat = v8.migrated().llm.modelCatalog
        assertEquals(listOf("mio", "qwen3-vl-2b", "qwen3-vl-4b", "qwen3-vl-8b"), cat.map { it.id })
        assertEquals("Mi Qwen", cat.first { it.id == "qwen3-vl-2b" }.label)
        assertTrue(cat.first { it.id == "qwen3-vl-4b" }.vision)
        assertFalse(cat.first { it.id == "mio" }.vision)
    }

    @Test
    fun `una config ya en v8 no tiene claves que migrar`() {
        assertTrue(AppConfig(llm = LlmConfig(configVersion = 8, apiKey = "x")).clavesAMigrar().isEmpty())
    }

    @Test
    fun `la migracion a la v7 olvida los binarios de los clones viejos`(@TempDir home: Path) {
        val v6 = AppConfig(
            llm = LlmConfig(configVersion = 6, llamaServerPath = "/viejo/app-home/llama.cpp/build/bin/llama-server"),
            voice = VoiceConfig(stt = SttConfig(whisperCliPath = "C:\\x\\whisper.cpp\\build\\bin\\Release\\whisper-cli.exe")),
        )
        val migrada = v6.migrated(home)
        assertEquals("", migrada.llm.llamaServerPath)
        assertEquals("", migrada.voice.stt.whisperCliPath)
        assertEquals("auto", migrada.llm.llamaVariante)
        assertTrue(migrada.llm.autoActualizarBinarios)
    }

    @Test
    fun `la migracion a la v7 respeta los binarios propios`(@TempDir home: Path) {
        val v6 = AppConfig(
            llm = LlmConfig(configVersion = 6, llamaServerPath = "/usr/local/bin/llama-server"),
            voice = VoiceConfig(stt = SttConfig(whisperCliPath = "/opt/whisper/whisper-cli")),
        )
        val migrada = v6.migrated(home)
        assertEquals("/usr/local/bin/llama-server", migrada.llm.llamaServerPath)
        assertEquals("/opt/whisper/whisper-cli", migrada.voice.stt.whisperCliPath)
    }

    @Test
    fun `la migracion a la v7 deja el modelo de voz relativo al app-home`(@TempDir home: Path) {
        val modelo = home.resolve("models/voz/ggml-tiny.bin")
        val v6 = AppConfig(
            llm = LlmConfig(configVersion = 6),
            voice = VoiceConfig(stt = SttConfig(whisperModelPath = modelo.toString())),
        )
        assertEquals("models/voz/ggml-tiny.bin", v6.migrated(home).voice.stt.whisperModelPath)
    }

    @Test
    fun `si el proyecto se movio el modelo de voz se busca en la carpeta nueva`(@TempDir home: Path) {
        Files.createDirectories(home.resolve("models/voz"))
        Files.writeString(home.resolve("models/voz/ggml-tiny.bin"), "x")
        // Absoluta en cualquier sistema (en Windows "/otro/..." no lo es) y que no existe.
        val vieja = home.resolveSibling("${home.fileName}-movido").resolve("app-home/models/voz/ggml-tiny.bin")
        val v6 = AppConfig(
            llm = LlmConfig(configVersion = 6),
            voice = VoiceConfig(stt = SttConfig(whisperModelPath = vieja.toString())),
        )
        assertEquals("models/voz/ggml-tiny.bin", v6.migrated(home).voice.stt.whisperModelPath)
    }

    @Test
    fun `un modelo de voz fuera del app-home que existe queda igual`(@TempDir home: Path, @TempDir fuera: Path) {
        val modelo = Files.writeString(fuera.resolve("ggml-base.bin"), "x").toString()
        val v6 = AppConfig(llm = LlmConfig(configVersion = 6), voice = VoiceConfig(stt = SttConfig(whisperModelPath = modelo)))
        assertEquals(modelo, v6.migrated(home).voice.stt.whisperModelPath)
    }

    @Test
    fun `una config v3 en json se lee con las secciones nuevas por defecto`() {
        val json = """{"llm":{"configVersion":3}}"""
        val leida = AppJson.decodeFromString<AppConfig>(json)
        assertEquals(3, leida.llm.configVersion)
        assertTrue(leida.tools.enabled)
        assertEquals("outputs", leida.outputs.dir)
        assertTrue(leida.mcp.servers.isEmpty())
        assertFalse(leida.voice.enabled, "sin sección `voice`, la voz queda apagada")
    }

    @Test
    fun `una config v4 con las secciones se lee tal cual`() {
        val json = """
            {"llm":{"configVersion":4},
             "tools":{"enabled":false,"timeoutMs":5000},
             "outputs":{"dir":"salidas","maxFileMb":2,"maxDownloadMb":10},
             "latex":{"engine":"xelatex","timeoutMs":1000,"maxDocumentKb":64},
             "mcp":{"servers":[{"id":"docs","command":"docs-server","enabled":true}]}}
        """.trimIndent()
        val leida = AppJson.decodeFromString<AppConfig>(json)
        assertEquals(false, leida.tools.enabled)
        assertEquals(5000L, leida.tools.timeoutMs)
        assertEquals("salidas", leida.outputs.dir)
        assertEquals(2, leida.outputs.maxFileMb)
        assertEquals("xelatex", leida.latex.engine)
        assertEquals(1, leida.mcp.servers.size)
        assertEquals("docs", leida.mcp.servers[0].id)
    }

    @Test
    fun `una config v5 con la seccion voice se lee tal cual`() {
        val json = """
            {"llm":{"configVersion":5},
             "voice":{"enabled":true,
                      "stt":{"provider":"WHISPER_CLI","whisperModelPath":"C:/m/ggml-base.bin"},
                      "tts":{"provider":"SYSTEM"},
                      "capture":{"sampleRate":16000,"silenceThreshold":0.05},
                      "speakAnswers":false,
                      "maxSpeakChars":800}}
        """.trimIndent()
        val leida = AppJson.decodeFromString<AppConfig>(json)
        assertTrue(leida.voice.enabled)
        assertEquals(SttProvider.WHISPER_CLI, leida.voice.stt.provider)
        assertEquals("C:/m/ggml-base.bin", leida.voice.stt.whisperModelPath)
        assertEquals(TtsProvider.SYSTEM, leida.voice.tts.provider)
        assertEquals(0.05f, leida.voice.capture.silenceThreshold)
        assertFalse(leida.voice.speakAnswers)
        assertEquals(800, leida.voice.maxSpeakChars)
    }

    @Test
    fun `la config se puede serializar y volver a leer`() {
        val config = AppConfig(
            tools = ToolsConfig(enabled = false, timeoutMs = 1234),
            outputs = OutputsConfig(dir = "salidas", maxFileMb = 3),
            latex = LatexConfig(engine = "xelatex"),
        )
        val json = AppJson.encodeToString(config)
        val leida = AppJson.decodeFromString<AppConfig>(json)
        assertEquals(config, leida)
    }

    @Test
    fun `los topes en bytes salen de los megabytes`() {
        val outputs = OutputsConfig(maxFileMb = 2, maxDownloadMb = 3)
        assertEquals(2L * 1024 * 1024, outputs.maxFileBytes)
        assertEquals(3L * 1024 * 1024, outputs.maxDownloadBytes)
    }

    @Test
    fun `un tope en cero no rompe los calculos`() {
        val outputs = OutputsConfig(maxFileMb = 0, maxDownloadMb = 0)
        assertTrue(outputs.maxFileBytes > 0, "un tope de 0 no puede dejar pasar todo")
        assertTrue(outputs.maxDownloadBytes > 0)
    }
}

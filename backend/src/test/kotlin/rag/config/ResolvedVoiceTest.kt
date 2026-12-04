package rag.config

import java.nio.file.Path
import llm.config.LlmConfig
import llm.config.LlmMode
import llm.provider.CredentialStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import voice.config.SttConfig
import voice.config.SttProvider
import voice.config.TtsConfig
import voice.config.TtsProvider
import voice.config.VoiceConfig

/**
 * Tests de la config de voz **resuelta**: sin URL propia se usa la del motor
 * activo; la clave es siempre la del proveedor de la URL (`credentials.json`).
 */
class ResolvedVoiceTest {

    @TempDir
    lateinit var home: Path

    private fun cred(vararg claves: Pair<String, String>) =
        CredentialStore(home.resolve("config/credentials.json")) { null }.also { c -> claves.forEach { c.set(it.first, it.second) } }

    @Test
    fun `sin url propia se usa la del motor activo y la clave de su proveedor`() {
        val config = AppConfig(
            llm = LlmConfig(mode = LlmMode.REMOTE, remoteBaseUrl = "https://api.openai.com/v1"),
            voice = VoiceConfig(
                stt = SttConfig(provider = SttProvider.OPENAI),
                tts = TtsConfig(provider = TtsProvider.OPENAI),
            ),
        )
        val resuelta = config.resolvedVoice(cred("openai" to "sk-secreto-1234"))
        assertEquals("https://api.openai.com/v1", resuelta.stt.baseUrl)
        assertEquals("sk-secreto-1234", resuelta.stt.apiKey)
        assertEquals("https://api.openai.com/v1", resuelta.tts.baseUrl)
        assertEquals("sk-secreto-1234", resuelta.tts.apiKey)
    }

    @Test
    fun `la url propia tiene prioridad y usa la clave de su propio proveedor`() {
        val config = AppConfig(
            llm = LlmConfig(mode = LlmMode.REMOTE, remoteBaseUrl = "https://api.openai.com/v1"),
            voice = VoiceConfig(stt = SttConfig(provider = SttProvider.OPENAI, baseUrl = "https://api.groq.com/openai/v1")),
        )
        val resuelta = config.resolvedVoice(cred("openai" to "sk-openai", "groq" to "gsk-groq"))
        assertEquals("https://api.groq.com/openai/v1", resuelta.stt.baseUrl)
        assertEquals("gsk-groq", resuelta.stt.apiKey)
    }

    @Test
    fun `en modo local la voz no hereda nada`() {
        val config = AppConfig(llm = LlmConfig(mode = LlmMode.LOCAL))
        val resuelta = config.resolvedVoice(cred("openai" to "sk-openai"))
        assertEquals("", resuelta.stt.baseUrl)
        assertEquals("", resuelta.tts.baseUrl)
        assertEquals("", resuelta.stt.apiKey)
    }
}

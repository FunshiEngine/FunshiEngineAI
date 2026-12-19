package app.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests de la preparación del texto para la voz: lo que el modelo escribe es
 * markdown y hay que quitarlo antes de leerlo en voz alta.
 */
class ChatVoiceTest {

    @Test
    fun `el markdown de negrita se quita`() {
        assertEquals("hola", plainForSpeech("**hola**"))
    }

    @Test
    fun `los enlaces se leen por su texto`() {
        assertEquals("la documentación", plainForSpeech("[la documentación](https://ejemplo.com)"))
    }

    @Test
    fun `el codigo en linea se lee sin las comillas invertidas`() {
        assertEquals("print(1)", plainForSpeech("`print(1)`"))
    }

    @Test
    fun `un bloque de codigo se reemplaza`() {
        val texto = plainForSpeech("Mirá esto:\n```kotlin\nval x = 1\n```\nlisto")
        assertFalse(texto.contains("val x = 1"), "el código no se lee: $texto")
        assertTrue(texto.contains("código"))
    }

    @Test
    fun `los titulos pierden las almohadillas`() {
        assertEquals("Resumen", plainForSpeech("## Resumen"))
    }

    @Test
    fun `las listas pierden las vinetas`() {
        assertEquals("uno dos", plainForSpeech("- uno\n- dos"))
    }

    @Test
    fun `los espacios repetidos se colapsan`() {
        assertEquals("a b", plainForSpeech("a\n\n  b"))
    }

    @Test
    fun `el modo voz acorta el endpointing sin tocar el resto`() {
        val base = voice.config.CaptureConfig(sampleRate = 48_000, silenceThreshold = 0.05f)
        val modo = ajustesModoVoz(base)
        assertEquals(1_100L, modo.silenceTimeoutMs)
        assertEquals(350L, modo.minRecordingMs)
        assertEquals(20_000L, modo.maxRecordingMs)
        assertEquals(48_000, modo.sampleRate, "la tasa del usuario se respeta")
        assertEquals(0.05f, modo.silenceThreshold, "el umbral del usuario se respeta")
    }

    @Test
    fun `el segmentador de voz emite frases completas apenas cierran y omite think y codigo`() {
        val seg = SegmentadorVoz(maxChars = 500, minCharsFrase = 10)
        assertEquals(emptyList<String>(), seg.agregar("<think>razonamiento interno"))
        assertEquals(emptyList<String>(), seg.agregar(" mas ideas</think>Primera frase "))
        val emitidas = seg.agregar("completa. Segunda frase ")
        assertEquals(listOf("Primera frase completa."), emitidas)
        // Al iniciar un bloque de código, se emite lo pendiente antes del bloque y se omite el código.
        assertEquals(listOf("Segunda frase"), seg.agregar("```kotlin\nval x = 1\n``` "))
        assertEquals(emptyList<String>(), seg.vaciar())
    }
}

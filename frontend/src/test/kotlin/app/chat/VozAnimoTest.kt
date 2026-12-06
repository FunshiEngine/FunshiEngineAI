package app.chat

import app.core.GatitoAnimo
import app.core.VozFase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Reglas del ánimo del gatito (P7): deterministas, sin modelo ni red.
 */
class VozAnimoTest {

    @Test
    fun `un error siempre pone cara triste`() {
        assertEquals(GatitoAnimo.TRISTE, animoDe(VozFase.ERROR, "hola", "¡todo bien!"))
    }

    @Test
    fun `fuera del modo no hay ánimo`() {
        assertEquals(GatitoAnimo.NEUTRA, animoDe(VozFase.INACTIVA, "¿hola?", ""))
    }

    @Test
    fun `una pregunta del usuario despierta curiosidad`() {
        assertEquals(GatitoAnimo.CURIOSA, animoDe(VozFase.PENSANDO, "¿Cómo compilo el motor?", ""))
        assertEquals(GatitoAnimo.CURIOSA, animoDe(VozFase.HABLANDO, "cómo funciona el RAG", "…"))
    }

    @Test
    fun `el entusiasmo de la respuesta alegra al gatito`() {
        assertEquals(GatitoAnimo.FELIZ, animoDe(VozFase.HABLANDO, "hola", "¡Listo, ya funciona!"))
        assertEquals(GatitoAnimo.FELIZ, animoDe(VozFase.HABLANDO, "hola", "Genial, lo resolví."))
    }

    @Test
    fun `una disculpa o un fallo lo entristece`() {
        assertEquals(GatitoAnimo.TRISTE, animoDe(VozFase.HABLANDO, "hola", "Lo siento, no pude abrirlo."))
        assertEquals(GatitoAnimo.TRISTE, animoDe(VozFase.HABLANDO, "hola", "Lamentablemente no encontré el archivo."))
    }

    @Test
    fun `una disculpa gana al signo de exclamacion`() {
        assertEquals(GatitoAnimo.TRISTE, animoDe(VozFase.HABLANDO, "hola", "¡Lo siento!"))
    }

    @Test
    fun `pensar sin pregunta se ve pensativo`() {
        assertEquals(GatitoAnimo.PENSATIVA, animoDe(VozFase.PENSANDO, "abrí el archivo", ""))
    }

    @Test
    fun `una respuesta neutra deja el animo neutro`() {
        assertEquals(GatitoAnimo.NEUTRA, animoDe(VozFase.HABLANDO, "hola", "Te muestro el archivo."))
        assertEquals(GatitoAnimo.NEUTRA, animoDe(VozFase.ESCUCHANDO, "", ""))
    }

    @Test
    fun `la histeresis evita parpadeos entre turnos`() {
        val desde = 1_000L
        assertEquals(
            GatitoAnimo.FELIZ,
            animoConHisteresis(GatitoAnimo.FELIZ, GatitoAnimo.TRISTE, desde, 2_000L),
            "antes del mínimo se mantiene el ánimo actual",
        )
        assertEquals(
            GatitoAnimo.TRISTE,
            animoConHisteresis(GatitoAnimo.FELIZ, GatitoAnimo.TRISTE, desde, 3_500L),
            "al cumplir el mínimo se aplica el nuevo",
        )
    }

    @Test
    fun `el mismo animo no se reinicia`() {
        assertEquals(
            GatitoAnimo.FELIZ,
            animoConHisteresis(GatitoAnimo.FELIZ, GatitoAnimo.FELIZ, 1_000L, 1_100L),
        )
    }
}

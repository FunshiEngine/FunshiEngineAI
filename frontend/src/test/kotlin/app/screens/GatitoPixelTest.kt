package app.screens

import app.core.GatitoAnimo
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * La cara del gatito son huecos sobre la silueta: si un ojo o la boca se sale de
 * la cabeza queda un agujero flotante. Estas pruebas fijan la geometría.
 */
class GatitoPixelTest {

    @Test
    fun `ojos y boca quedan dentro de la cabeza en todos los animos`() {
        for (animo in GatitoAnimo.values()) {
            for (cerrado in listOf(false, true)) {
                for (celda in celdasOjos(animo, cerrado)) {
                    assertTrue(dentroDeCabeza(celda), "ojo $celda fuera de la cabeza ($animo)")
                }
            }
            for (hablando in listOf(false, true)) {
                for (nivel in listOf(0f, 0.3f, 0.6f, 1f)) {
                    for (celda in celdasBoca(animo, hablando, nivel)) {
                        assertTrue(dentroDeCabeza(celda), "boca $celda fuera de la cabeza ($animo, nivel $nivel)")
                    }
                }
            }
        }
    }

    @Test
    fun `parpadear convierte los ojos en una linea`() {
        val abiertos = celdasOjos(GatitoAnimo.NEUTRA, false)
        val cerrados = celdasOjos(GatitoAnimo.NEUTRA, true)
        assertNotEquals(abiertos, cerrados)
        assertTrue(cerrados.isNotEmpty())
        assertTrue(cerrados.all { it.fila in 66..69 }, "los ojos cerrados comparten renglón")
    }

    @Test
    fun `la boca al hablar crece con el nivel`() {
        val bajo = celdasBoca(GatitoAnimo.NEUTRA, hablando = true, nivel = 0.05f).size
        val medio = celdasBoca(GatitoAnimo.NEUTRA, hablando = true, nivel = 0.6f).size
        val alto = celdasBoca(GatitoAnimo.NEUTRA, hablando = true, nivel = 1f).size
        assertTrue(bajo < medio, "bajo $bajo, medio $medio")
        assertTrue(medio < alto, "medio $medio, alto $alto")
    }

    @Test
    fun `la cola asoma a la derecha de la cabeza`() {
        for (alta in listOf(false, true)) {
            val cola = celdasCola(alta)
            assertTrue(cola.isNotEmpty())
            assertTrue(
                cola.any { it.columna > 104 },
                "la cola tiene que pasar el borde de la cabeza (máx ${cola.maxOf { it.columna }})",
            )
            assertTrue(
                cola.all { it.columna in 0 until LADO_GRILLA && it.fila in 0 until LADO_GRILLA },
                "la cola queda dentro de la grilla",
            )
        }
    }

    @Test
    fun `la cola nace en el cuerpo y asoma siempre`() {
        for (alta in listOf(false, true)) {
            val cola = celdasCola(alta)
            assertTrue(
                cola.any(::dentroDeCabeza),
                "la cola tiene que nacer pegada al cuerpo (alta=$alta)",
            )
            assertTrue(
                cola.filter { it.fila < 86 }.all { it.columna > 100 },
                "la parte alta de la cola no puede esconderse tras la cabeza (alta=$alta)",
            )
        }
    }

    @Test
    fun `cada animo cambia ojos o boca`() {
        assertNotEquals(
            celdasOjos(GatitoAnimo.FELIZ, false),
            celdasOjos(GatitoAnimo.NEUTRA, false),
        )
        assertNotEquals(
            celdasOjos(GatitoAnimo.CURIOSA, false),
            celdasOjos(GatitoAnimo.NEUTRA, false),
        )
        assertNotEquals(
            celdasBoca(GatitoAnimo.TRISTE, hablando = false, nivel = 0f),
            celdasBoca(GatitoAnimo.NEUTRA, hablando = false, nivel = 0f),
        )
        assertNotEquals(
            celdasBoca(GatitoAnimo.CURIOSA, hablando = false, nivel = 0f),
            celdasBoca(GatitoAnimo.NEUTRA, hablando = false, nivel = 0f),
        )
    }
}

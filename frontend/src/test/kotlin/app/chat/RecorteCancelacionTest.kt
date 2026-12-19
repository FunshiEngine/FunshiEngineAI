package app.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RecorteCancelacionTest {

    @Test
    fun `conserva texto completo con puntuacion terminal`() {
        val texto = "La escena quedó configurada correctamente."
        assertEquals(texto, recortarTextoInterrumpido(texto))
    }

    @Test
    fun `amputa bloque de codigo abierto sin cerrar`() {
        val bruto = "Ejemplo de uso:\n\n```kotlin\nfun main() {\n    println(\"ho"
        assertEquals("Ejemplo de uso:", recortarTextoInterrumpido(bruto))
    }

    @Test
    fun `conserva bloque de codigo cerrado y amputa solo el siguiente abierto`() {
        val bruto = "Primero:\n```kotlin\nval a = 1\n```\nSegundo:\n```kotlin\nval b = "
        assertEquals("Primero:\n```kotlin\nval a = 1\n```\nSegundo:", recortarTextoInterrumpido(bruto))
    }

    @Test
    fun `amputa bloque think abierto sin cerrar`() {
        val bruto = "Respuesta inicial.\n<think>analizando pasos internos..."
        assertEquals("Respuesta inicial.", recortarTextoInterrumpido(bruto))
    }

    @Test
    fun `amputa bloque matematico abierto`() {
        val bruto = "La ecuación es:\n\$\$x^2 + y^2"
        assertEquals("La ecuación es:", recortarTextoInterrumpido(bruto))
    }

    @Test
    fun `amputa sintaxis inline abierta en la ultima linea`() {
        assertEquals("Usá la función", recortarTextoInterrumpido("Usá la función `obtenerObj"))
        assertEquals("Recordá revisar", recortarTextoInterrumpido("Recordá revisar **el archivo impo"))
        assertEquals("Ver", recortarTextoInterrumpido("Ver [la documentación](https://ejemp"))
        assertEquals("Etiqueta", recortarTextoInterrumpido("Etiqueta <div class=\"x"))
    }

    @Test
    fun `elimina fila de tabla o encabezado incompleto al final`() {
        val tabla = "| A | B |\n|---|---|\n| 1 | 2 |\n| 3 | inconcl"
        assertEquals("| A | B |\n|---|---|\n| 1 | 2 |", recortarTextoInterrumpido(tabla))

        val encabezado = "Texto previo.\n### "
        assertEquals("Texto previo.", recortarTextoInterrumpido(encabezado))
    }

    @Test
    fun `recorta palabra partida a la mitad al interrumpir`() {
        val bruto = "El motor compila los scripts de forma automá"
        assertEquals("El motor compila los scripts de forma", recortarTextoInterrumpido(bruto))
    }

    @Test
    fun `devuelve vacio si solo habia sintaxis abierta`() {
        assertEquals("", recortarTextoInterrumpido("<think>pensando todavía"))
        assertEquals("", recortarTextoInterrumpido("```python\nimport os"))
    }
}

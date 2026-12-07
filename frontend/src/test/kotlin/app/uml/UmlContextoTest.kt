package app.uml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Contexto de la IA en la pantalla UML (P13). */
class UmlContextoTest {

    @Test
    fun `el contexto cerca cada archivo con su nombre y lenguaje`() {
        val texto = armarContexto(
            listOf(
                ArchivoContexto("Jugador.kt", "class Jugador"),
                ArchivoContexto("estados.mmd", "stateDiagram-v2"),
            ),
        )
        assertTrue("Archivo `Jugador.kt`:" in texto)
        assertTrue("```kotlin" in texto)
        assertTrue("class Jugador" in texto)
        assertTrue("```mermaid" in texto)
        assertEquals(2, Regex("```").findAll(texto).count() / 2)
    }

    @Test
    fun `se respeta el maximo de archivos`() {
        val muchos = (1..MAX_ARCHIVOS_CONTEXTO + 2).map { ArchivoContexto("f$it.kt", "x") }
        val (listos, avisos) = prepararContexto(muchos)
        assertEquals(MAX_ARCHIVOS_CONTEXTO, listos.size)
        assertTrue(avisos.any { "2 archivo" in it })
    }

    @Test
    fun `un archivo grande se recorta y se avisa`() {
        val grande = "a".repeat(MAX_BYTES_ARCHIVO + 100)
        val (listos, avisos) = prepararContexto(listOf(ArchivoContexto("grande.kt", grande)))
        assertEquals(MAX_BYTES_ARCHIVO, listos.single().contenido.length)
        assertTrue(avisos.any { "grande.kt" in it && "recortó" in it })
    }

    @Test
    fun `el total no pasa del presupuesto y el recorte respeta UTF-8`() {
        val bloque = "ñ".repeat(MAX_BYTES_ARCHIVO / 2)
        val archivos = (1..6).map { ArchivoContexto("f$it.kt", bloque) }
        val (listos, avisos) = prepararContexto(archivos)
        val total = listos.sumOf { it.contenido.toByteArray(Charsets.UTF_8).size }
        assertTrue(total <= MAX_BYTES_CONTEXTO)
        assertTrue(avisos.any { "máximo" in it })
        listos.forEach { assertEquals(it.contenido, String(it.contenido.toByteArray(Charsets.UTF_8), Charsets.UTF_8)) }
    }

    @Test
    fun `el recorte de bytes no parte caracteres multibyte`() {
        val texto = "ñ".repeat(10)
        assertEquals("ñññññ", recortarBytes(texto, 11))
        assertEquals("", prepararContexto(emptyList()).first.let { if (it.isEmpty()) "" else "hay" })
    }
}

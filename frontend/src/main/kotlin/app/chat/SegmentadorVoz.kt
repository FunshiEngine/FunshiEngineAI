package app.chat

/**
 * Segmentador incremental de texto para el modo voz.
 *
 * Recibe los deltas que va produciendo el modelo y emite frases completas en
 * cuanto cierran una oración o párrafo, para empezar la síntesis TTS sin
 * esperar a que termine toda la respuesta ni usar muletillas artificiales.
 *
 * Ignora bloques internos (`<think>...</think>`) y bloques de código cercados
 * (` ```...``` `) mientras están abiertos.
 */
internal class SegmentadorVoz(
    private val maxChars: Int = 0,
    private val minCharsFrase: Int = 18,
) {
    private val acumulado = StringBuilder()
    private var emitidos = 0
    private var enThink = false
    private var enCodigo = false
    private var topeAlcanzado = false

    fun agregar(delta: String): List<String> {
        if (delta.isEmpty() || topeAlcanzado) return emptyList()
        acumulado.append(delta)
        return extraer(forzar = false)
    }

    fun vaciar(): List<String> {
        if (topeAlcanzado) return emptyList()
        return extraer(forzar = true)
    }

    private fun extraer(forzar: Boolean): List<String> {
        val salida = mutableListOf<String>()
        while (acumulado.isNotEmpty() && !topeAlcanzado) {
            if (enThink) {
                val cierre = acumulado.indexOf("</think>", ignoreCase = true)
                if (cierre < 0) {
                    if (forzar) acumulado.clear()
                    break
                }
                acumulado.delete(0, cierre + "</think>".length)
                enThink = false
                continue
            }

            if (enCodigo) {
                val cierre = acumulado.indexOf("```")
                if (cierre < 0) {
                    if (forzar) acumulado.clear()
                    break
                }
                acumulado.delete(0, cierre + 3)
                enCodigo = false
                continue
            }

            val abreThink = acumulado.indexOf("<think", ignoreCase = true)
            if (abreThink == 0) {
                val finTag = acumulado.indexOf(">", startIndex = 6)
                if (finTag < 0) {
                    if (forzar) acumulado.clear()
                    break
                }
                acumulado.delete(0, finTag + 1)
                enThink = true
                continue
            }

            val abreCodigo = acumulado.indexOf("```")
            if (abreCodigo == 0) {
                acumulado.delete(0, 3)
                enCodigo = true
                continue
            }

            // Límite antes de un posible bloque especial que aparece más adelante.
            val limiteEspecial = listOf(abreThink, abreCodigo).filter { it > 0 }.minOrNull()
            val topeBusqueda = limiteEspecial ?: acumulado.length

            val corte = if (limiteEspecial != null) {
                limiteEspecial
            } else {
                buscarCorteOracion(topeBusqueda)
            }

            if (corte > 0) {
                val trozo = acumulado.substring(0, corte)
                acumulado.delete(0, corte)
                emitirSiCorresponde(trozo, salida)
            } else if (forzar) {
                val trozo = acumulado.toString()
                acumulado.clear()
                emitirSiCorresponde(trozo, salida)
            } else {
                break
            }
        }
        return salida
    }

    private fun buscarCorteOracion(limite: Int): Int {
        // Párrafo completo (`\n\n`) siempre cierra la frase aunque sea corta.
        val parrafo = acumulado.indexOf("\n\n")
        if (parrafo in 1 until limite) return parrafo + 2

        for (i in 0 until limite) {
            val c = acumulado[i]
            if (c == '.' || c == '!' || c == '?' || c == '…') {
                val siguiente = if (i + 1 < limite) acumulado[i + 1] else null
                // Evita cortar en decimales (3.14) o abreviaturas seguidas sin espacio.
                if (c == '.' && siguiente != null && !siguiente.isWhitespace() && siguiente != '"' && siguiente != ')') {
                    continue
                }
                if (siguiente != null && (siguiente.isWhitespace() || siguiente == '"' || siguiente == ')')) {
                    if (i + 1 >= minCharsFrase) return i + 1
                }
            }
        }
        return -1
    }

    private fun emitirSiCorresponde(trozo: String, destino: MutableList<String>) {
        val limpio = plainForSpeech(trozo).trim()
        if (limpio.isEmpty()) return
        if (maxChars > 0) {
            val restante = maxChars - emitidos
            if (restante <= 0) {
                topeAlcanzado = true
                return
            }
            if (limpio.length > restante) {
                val cortado = limpio.take(restante).trimEnd()
                if (cortado.isNotEmpty()) {
                    destino.add("$cortado…")
                    emitidos += cortado.length
                }
                topeAlcanzado = true
                return
            }
        }
        destino.add(limpio)
        emitidos += limpio.length
    }
}

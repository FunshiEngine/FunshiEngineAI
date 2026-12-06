package uml.render

import uml.layout.*

/**
 * Exportador SVG de la escena (P10).
 *
 * Usa una paleta clara fija (pensada para compartir/pegar en docs) y texto
 * seleccionable. Es determinista: la misma escena produce el mismo archivo.
 */
object SvgExporter {

    private val paleta = mapOf(
        ColorEscena.TEXTO to "#1f2328",
        ColorEscena.TITULO to "#111418",
        ColorEscena.TENUE to "#57606a",
        ColorEscena.BORDE to "#8c959f",
        ColorEscena.CAJA to "#ffffff",
        ColorEscena.CABECERA to "#eaeef2",
        ColorEscena.ACENTO to "#0969da",
        ColorEscena.NOTA to "#fff8c5",
        ColorEscena.MARCO to "#8250df",
        ColorEscena.LINEA_VIDA to "#8c959f",
        ColorEscena.ARISTA to "#57606a",
    )

    private const val FUENTE = "Inter, 'Segoe UI', Arial, sans-serif"
    private const val ALTO_LINEA = 18f
    private const val PADDING = 12f
    private const val TITULO_PAD = 8f

    fun exportar(escena: Escena): String {
        val ancho = escena.ancho.coerceAtLeast(1f)
        val alto = escena.alto.coerceAtLeast(1f)
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        sb.append("""<svg xmlns="http://www.w3.org/2000/svg" width="${ancho.fmt()}" height="${alto.fmt()}" """)
        sb.append("""viewBox="0 0 ${ancho.fmt()} ${alto.fmt()}">""").append('\n')
        sb.append(definiciones())
        sb.append("""<rect width="100%" height="100%" fill="#ffffff"/>""").append('\n')
        for (e in escena.elementos) {
            if (e is Texto) continue
            when (e) {
                is Caja -> caja(sb, e)
                is Linea -> linea(sb, e)
                is Marco -> marco(sb, e)
                is Nota -> nota(sb, e)
                is LineaVida -> {
                    sb.append("""<line x1="${e.x.fmt()}" y1="${e.desdeY.fmt()}" x2="${e.x.fmt()}" y2="${e.hastaY.fmt()}" """)
                    sb.append("""stroke="${paleta.getValue(ColorEscena.LINEA_VIDA)}" stroke-dasharray="5 5" stroke-width="1"/>""").append('\n')
                }
                else -> Unit
            }
        }
        for (e in escena.elementos) {
            when (e) {
                is Texto -> texto(sb, e)
                is Linea -> if (e.etiqueta != null) etiquetaLinea(sb, e)
                else -> Unit
            }
        }
        sb.append("</svg>")
        return sb.toString()
    }

    private fun definiciones(): String = """
        <defs>
          <marker id="flecha" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="9" markerHeight="9" orient="auto-start-reverse">
            <path d="M0,0 L10,5 L0,10 z" fill="#57606a"/>
          </marker>
          <marker id="triangulo" viewBox="0 0 12 12" refX="11" refY="6" markerWidth="12" markerHeight="12" orient="auto-start-reverse">
            <path d="M1,1 L11,6 L1,11 z" fill="#ffffff" stroke="#57606a" stroke-width="1.4"/>
          </marker>
          <marker id="rombo" viewBox="0 0 12 12" refX="11" refY="6" markerWidth="11" markerHeight="11" orient="auto-start-reverse">
            <path d="M1,6 L6,1 L11,6 L6,11 z" fill="#57606a"/>
          </marker>
          <marker id="rombo-hueco" viewBox="0 0 12 12" refX="11" refY="6" markerWidth="11" markerHeight="11" orient="auto-start-reverse">
            <path d="M1,6 L6,1 L11,6 L6,11 z" fill="#ffffff" stroke="#57606a" stroke-width="1.3"/>
          </marker>
        </defs>
    """.trimIndent() + "\n"

    private fun caja(sb: StringBuilder, c: Caja) {
        val relleno = paleta.getValue(c.relleno)
        val borde = paleta.getValue(c.borde)
        val trazo = if (c.punteado) """stroke-dasharray="6 4" """ else ""
        when (c.forma) {
            FormaCaja.RECTANGULO -> sb.append(
                """<rect x="${c.x.fmt()}" y="${c.y.fmt()}" width="${c.ancho.fmt()}" height="${c.alto.fmt()}" """ +
                    """rx="${if (c.forma == FormaCaja.RECTANGULO) minOf(c.radio, 6f).fmt() else c.radio.fmt()}" fill="$relleno" """ +
                    """stroke="$borde" $trazo/>""",
            ).append('\n')
            FormaCaja.REDONDEADO -> sb.append(
                """<rect x="${c.x.fmt()}" y="${c.y.fmt()}" width="${c.ancho.fmt()}" height="${c.alto.fmt()}" """ +
                    """rx="${c.radio.fmt()}" fill="$relleno" stroke="$borde" $trazo/>""",
            ).append('\n')
            FormaCaja.ELIPSE -> sb.append(
                """<ellipse cx="${(c.x + c.ancho / 2).fmt()}" cy="${(c.y + c.alto / 2).fmt()}" """ +
                    """rx="${(c.ancho / 2).fmt()}" ry="${(c.alto / 2).fmt()}" fill="$relleno" stroke="$borde" $trazo/>""",
            ).append('\n')
            FormaCaja.ROMBO -> sb.append(
                """<polygon points="${(c.x + c.ancho / 2).fmt()},${c.y.fmt()} ${(c.x + c.ancho).fmt()},${(c.y + c.alto / 2).fmt()} """ +
                    """${(c.x + c.ancho / 2).fmt()},${(c.y + c.alto).fmt()} ${c.x.fmt()},${(c.y + c.alto / 2).fmt()}" """ +
                    """fill="$relleno" stroke="$borde" $trazo/>""",
            ).append('\n')
            FormaCaja.HEXAGONO -> {
                val corte = minOf(c.ancho * 0.15f, 24f)
                sb.append(
                    """<polygon points="${(c.x + corte).fmt()},${c.y.fmt()} ${(c.x + c.ancho - corte).fmt()},${c.y.fmt()} """ +
                        """${(c.x + c.ancho).fmt()},${(c.y + c.alto / 2).fmt()} ${(c.x + c.ancho - corte).fmt()},${(c.y + c.alto).fmt()} """ +
                        """${(c.x + corte).fmt()},${(c.y + c.alto).fmt()} ${c.x.fmt()},${(c.y + c.alto / 2).fmt()}" """ +
                        """fill="$relleno" stroke="$borde" $trazo/>""",
                ).append('\n')
            }
        }
        if (c.conCabecera && c.titulo.isNotEmpty()) {
            val cabecera = c.titulo.size * ALTO_LINEA + 2 * TITULO_PAD
            sb.append(
                """<path d="M${c.x.fmt()},${(c.y + c.radio).fmt()} """ +
                    """Q${c.x.fmt()},${c.y.fmt()} ${(c.x + c.radio).fmt()},${c.y.fmt()} """ +
                    """L${(c.x + c.ancho - c.radio).fmt()},${c.y.fmt()} """ +
                    """Q${(c.x + c.ancho).fmt()},${c.y.fmt()} ${(c.x + c.ancho).fmt()},${(c.y + c.radio).fmt()} """ +
                    """L${(c.x + c.ancho).fmt()},${(c.y + cabecera).fmt()} L${c.x.fmt()},${(c.y + cabecera).fmt()} z" """ +
                    """fill="${paleta.getValue(ColorEscena.CABECERA)}" stroke="none"/>""",
            ).append('\n')
            sb.append(
                """<line x1="${c.x.fmt()}" y1="${(c.y + cabecera).fmt()}" x2="${(c.x + c.ancho).fmt()}" """ +
                    """y2="${(c.y + cabecera).fmt()}" stroke="$borde" stroke-width="1"/>""",
            ).append('\n')
            c.titulo.forEachIndexed { i, t ->
                val y = c.y + TITULO_PAD + (i + 1) * ALTO_LINEA - 5f
                sb.append(
                    """<text x="${(c.x + c.ancho / 2).fmt()}" y="${y.fmt()}" font-family="$FUENTE" font-size="13" """ +
                        """font-weight="600" fill="${paleta.getValue(c.colorTitulo)}" text-anchor="middle">${esc(t)}</text>""",
                ).append('\n')
            }
            c.cuerpo.forEachIndexed { i, t ->
                if (t.isBlank()) return@forEachIndexed
                val y = c.y + cabecera + PADDING + (i + 1) * ALTO_LINEA - 6f
                sb.append(
                    """<text x="${(c.x + PADDING).fmt()}" y="${y.fmt()}" font-family="$FUENTE" font-size="12.5" """ +
                        """fill="${paleta.getValue(ColorEscena.TEXTO)}">${esc(t)}</text>""",
                ).append('\n')
            }
        } else if (c.titulo.isNotEmpty()) {
            val inicio = c.y + (c.alto - c.titulo.size * ALTO_LINEA) / 2f + ALTO_LINEA - 5f
            c.titulo.forEachIndexed { i, t ->
                sb.append(
                    """<text x="${(c.x + c.ancho / 2).fmt()}" y="${(inicio + i * ALTO_LINEA).fmt()}" """ +
                        """font-family="$FUENTE" font-size="13" fill="${paleta.getValue(c.colorTitulo)}" text-anchor="middle">${esc(t)}</text>""",
                ).append('\n')
            }
        }
    }

    private fun texto(sb: StringBuilder, t: Texto) {
        val ancla = when (t.ancla) {
            Ancla.IZQUIERDA -> "start"
            Ancla.CENTRO -> "middle"
            Ancla.DERECHA -> "end"
        }
        val peso = if (t.negrita) """ font-weight="600"""" else ""
        t.fondo?.let { token ->
            val ancho = t.texto.length * t.tamano * 0.62f + 8f
            val x = when (t.ancla) {
                Ancla.IZQUIERDA -> t.x - 4f
                Ancla.CENTRO -> t.x - ancho / 2f
                Ancla.DERECHA -> t.x - ancho + 4f
            }
            sb.append(
                """<rect x="${x.fmt()}" y="${(t.y - t.tamano - 1f).fmt()}" width="${ancho.fmt()}" """ +
                    """height="${(t.tamano + 6f).fmt()}" rx="4" fill="${paleta.getValue(token)}"/>""",
            ).append('\n')
        }
        sb.append(
            """<text x="${t.x.fmt()}" y="${t.y.fmt()}" font-family="$FUENTE" font-size="${t.tamano.fmt()}" """ +
                """fill="${paleta.getValue(t.color)}" text-anchor="$ancla"$peso>${esc(t.texto)}</text>""",
        ).append('\n')
    }

    private fun linea(sb: StringBuilder, l: Linea) {
        val puntos = l.puntos.joinToString(" ") { "${it.x.fmt()},${it.y.fmt()}" }
        val marca = when (l.punta) {
            Punta.NINGUNA -> ""
            Punta.FLECHA -> """ marker-end="url(#flecha)""""
            Punta.TRIANGULO -> """ marker-end="url(#triangulo)""""
            Punta.ROMBO -> """ marker-end="url(#rombo)""""
            Punta.ROMBO_HUECO -> """ marker-end="url(#rombo-hueco)""""
        }
        val guion = if (l.punteada) """ stroke-dasharray="6 4" """ else ""
        sb.append(
            """<polyline points="$puntos" fill="none" stroke="${paleta.getValue(l.color)}" """ +
                """stroke-width="1.4"$guion$marca/>""",
        ).append('\n')
    }

    private fun etiquetaLinea(sb: StringBuilder, l: Linea) {
        val etiqueta = l.etiqueta ?: return
        val ancho = etiqueta.length * 11.5f * 0.62f + 8f
        sb.append(
            """<rect x="${(l.etiquetaX - ancho / 2f).fmt()}" y="${(l.etiquetaY - 12.5f).fmt()}" """ +
                """width="${ancho.fmt()}" height="17.5" rx="4" fill="${paleta.getValue(ColorEscena.CAJA)}"/>""",
        ).append('\n')
        sb.append(
            """<text x="${l.etiquetaX.fmt()}" y="${l.etiquetaY.fmt()}" font-family="$FUENTE" font-size="11.5" """ +
                """fill="${paleta.getValue(ColorEscena.TENUE)}" text-anchor="middle">${esc(etiqueta)}</text>""",
        ).append('\n')
    }

    private fun marco(sb: StringBuilder, m: Marco) {
        val color = paleta.getValue(ColorEscena.MARCO)
        sb.append(
            """<rect x="${m.x.fmt()}" y="${m.y.fmt()}" width="${m.ancho.fmt()}" height="${m.alto.fmt()}" """ +
                """fill="none" stroke="$color" stroke-width="1.2"/>""",
        ).append('\n')
        val anchoEtiqueta = (m.etiqueta.length * 7f + 26f).coerceAtMost(m.ancho * 0.7f)
        sb.append(
            """<path d="M${m.x.fmt()},${m.y.fmt()} h${anchoEtiqueta.fmt()} v16 h-${(anchoEtiqueta - 10f).fmt()} """ +
                """l-10,8 v-24 z" fill="$color" stroke="none"/>""",
        ).append('\n')
        sb.append(
            """<text x="${(m.x + 8).fmt()}" y="${(m.y + 13).fmt()}" font-family="$FUENTE" font-size="11" """ +
                """font-weight="600" fill="#ffffff">${esc(m.etiqueta)}</text>""",
        ).append('\n')
    }

    private fun nota(sb: StringBuilder, n: Nota) {
        sb.append(
            """<rect x="${n.x.fmt()}" y="${n.y.fmt()}" width="${n.ancho.fmt()}" height="${n.alto.fmt()}" rx="4" """ +
                """fill="${paleta.getValue(ColorEscena.NOTA)}" stroke="#d4a72c" stroke-width="1"/>""",
        ).append('\n')
        n.lineas.forEachIndexed { i, t ->
            sb.append(
                """<text x="${(n.x + PADDING).fmt()}" y="${(n.y + PADDING + ALTO_LINEA * (i + 1) - 6f).fmt()}" """ +
                    """font-family="$FUENTE" font-size="11.5" fill="${paleta.getValue(ColorEscena.TEXTO)}">${esc(t)}</text>""",
            ).append('\n')
        }
    }

    private fun esc(t: String): String = t
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}

private fun Float.fmt(): String {
    val redondeado = Math.round(this * 100f) / 100f
    return if (redondeado % 1f == 0f) redondeado.toInt().toString() else redondeado.toString()
}

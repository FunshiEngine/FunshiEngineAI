package app.uml

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import uml.layout.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Colores resueltos para pintar una escena. */
data class ColoresEscena(
    val texto: Color,
    val titulo: Color,
    val tenue: Color,
    val borde: Color,
    val caja: Color,
    val cabecera: Color,
    val acento: Color,
    val nota: Color,
    val marco: Color,
    val lineaVida: Color,
    val arista: Color,
)

fun coloresDelTema(cs: ColorScheme) = ColoresEscena(
    texto = cs.onSurface,
    titulo = cs.onSurface,
    tenue = cs.onSurfaceVariant,
    borde = cs.outline,
    caja = cs.surface,
    cabecera = cs.surfaceContainerHigh,
    acento = cs.primary,
    nota = cs.tertiaryContainer,
    marco = cs.primary,
    lineaVida = cs.outline,
    arista = cs.onSurfaceVariant,
)

/** Paleta clara, la misma que usa el SVG exportado. */
val coloresClaros = ColoresEscena(
    texto = Color(0xFF1F2328),
    titulo = Color(0xFF111418),
    tenue = Color(0xFF57606A),
    borde = Color(0xFF8C959F),
    caja = Color(0xFFFFFFFF),
    cabecera = Color(0xFFEAEEF2),
    acento = Color(0xFF0969DA),
    nota = Color(0xFFFFF8C5),
    marco = Color(0xFF8250DF),
    lineaVida = Color(0xFF8C959F),
    arista = Color(0xFF57606A),
)

private fun ColoresEscena.de(token: ColorEscena): Color = when (token) {
    ColorEscena.TEXTO -> texto
    ColorEscena.TITULO -> titulo
    ColorEscena.TENUE -> tenue
    ColorEscena.BORDE -> borde
    ColorEscena.CAJA -> caja
    ColorEscena.CABECERA -> cabecera
    ColorEscena.ACENTO -> acento
    ColorEscena.NOTA -> nota
    ColorEscena.MARCO -> marco
    ColorEscena.LINEA_VIDA -> lineaVida
    ColorEscena.ARISTA -> arista
}

private const val ALTO_LINEA = 18f
private const val PADDING = 12f
private const val TITULO_PAD = 8f

/**
 * Dibuja la escena. Si [escalaFija] es null se ajusta al tamaño disponible
 * (vista previa); si viene un valor, se usa tal cual (exportación PNG).
 *
 * [arrastrable] habilita mover la vista arrastrando y [onZoom] recibe el
 * zoom pedido con la rueda del mouse. El PNG los deja apagados.
 */
@Composable
fun EscenaCanvas(
    escena: Escena,
    colores: ColoresEscena,
    modifier: Modifier = Modifier,
    escalaFija: Float? = null,
    arrastrable: Boolean = true,
    onZoom: ((Float) -> Unit)? = null,
) {
    val medidor = rememberTextMeasurer()
    // El desplazamiento sobrevive a los cambios de zoom; se reinicia al
    // cambiar de diagrama o al volver al modo ajustado.
    var pan by remember(escena, escalaFija == null) { mutableStateOf(Offset.Zero) }
    var medidas by remember { mutableStateOf(IntSize.Zero) }
    val zoomVigente by rememberUpdatedState(onZoom)

    val gestos = Modifier
        .onSizeChanged { medidas = it }
        .then(
            if (arrastrable) {
                Modifier.pointerInput(escena, escalaFija, medidas) {
                    detectDragGestures { cambio, delta ->
                        cambio.consume()
                        pan = limitarPan(pan + delta, medidas, escena, escalaFija)
                    }
                }
            } else {
                Modifier
            },
        )
        .then(
            if (onZoom != null) {
                Modifier.pointerInput(escena, escalaFija, medidas) {
                    awaitPointerEventScope {
                        while (true) {
                            val evento = awaitPointerEvent()
                            if (evento.type != PointerEventType.Scroll) continue
                            val dy = evento.changes.firstOrNull()?.scrollDelta?.y
                            if (dy == null || dy == 0f) continue
                            evento.changes.forEach { it.consume() }
                            val actual = escalaFija ?: escalaAjustada(medidas, escena)
                            zoomVigente?.invoke(actual * if (dy < 0f) 1.12f else 1f / 1.12f)
                        }
                    }
                }
            } else {
                Modifier
            },
        )
    Canvas(modifier.then(gestos)) {
        if (escena.ancho <= 0f || escena.alto <= 0f) return@Canvas
        val escala = escalaFija ?: escalaAjustada(size.width, size.height, escena)
        val dx = (size.width - escena.ancho * escala) / 2f
        val dy = (size.height - escena.alto * escala) / 2f
        withTransform({
            translate(dx + pan.x, dy + pan.y)
            scale(escala, escala, pivot = Offset.Zero)
        }) {
            // Primero cajas y aristas; después todos los textos, para que
            // ninguna arista cruce por encima de una etiqueta.
            for (e in escena.elementos) {
                if (e !is Texto) dibujar(e, colores, medidor)
            }
            for (e in escena.elementos) {
                when {
                    e is Texto -> dibujar(e, colores, medidor)
                    e is Linea && e.etiqueta != null -> dibujarEtiquetaLinea(e, colores, medidor)
                }
            }
        }
    }
}

private fun escalaAjustada(ancho: Float, alto: Float, escena: Escena): Float =
    min(ancho / escena.ancho, alto / escena.alto).coerceIn(0.05f, 4f)

private fun escalaAjustada(medidas: IntSize, escena: Escena): Float =
    escalaAjustada(medidas.width.toFloat(), medidas.height.toFloat(), escena)

/** Evita que el arrastre saque la escena entera de la pantalla. */
private fun limitarPan(pan: Offset, medidas: IntSize, escena: Escena, escalaFija: Float?): Offset {
    if (medidas.width <= 0 || medidas.height <= 0) return pan
    val escala = escalaFija ?: escalaAjustada(medidas, escena)
    val ancho = escena.ancho * escala
    val alto = escena.alto * escala
    val dx = (medidas.width - ancho) / 2f
    val dy = (medidas.height - alto) / 2f
    val margen = 64f
    val xMin = margen - dx - ancho
    val xMax = medidas.width - margen - dx
    val yMin = margen - dy - alto
    val yMax = medidas.height - margen - dy
    return Offset(
        pan.x.coerceIn(min(xMin, xMax), max(xMin, xMax)),
        pan.y.coerceIn(min(yMin, yMax), max(yMin, yMax)),
    )
}

/** PNG de la escena, renderizado con Compose (texto nítido a 2x). */
fun renderPng(escena: Escena, escala: Float = 2f): ByteArray {
    val ancho = (escena.ancho * escala).roundToInt().coerceIn(16, 12_000)
    val alto = (escena.alto * escala).roundToInt().coerceIn(16, 12_000)
    val imagen = androidx.compose.ui.renderComposeScene(ancho, alto, Density(1f)) {
        Box(Modifier.fillMaxSize().background(Color.White)) {
            EscenaCanvas(
                escena,
                coloresClaros,
                Modifier.fillMaxSize(),
                escalaFija = escala,
                arrastrable = false,
            )
        }
    }
    return imagen.encodeToData(EncodedImageFormat.PNG)?.bytes
        ?: error("No pude codificar el PNG.")
}

// ---------------------------------------------------------------------------
// Pintado de primitivas
// ---------------------------------------------------------------------------

private fun DrawScope.dibujar(e: ElementoEscena, colores: ColoresEscena, medidor: TextMeasurer) {
    when (e) {
        is Caja -> dibujarCaja(e, colores, medidor)
        is Texto -> dibujarTexto(e, colores, medidor)
        is Linea -> dibujarLinea(e, colores, medidor)
        is Marco -> dibujarMarco(e, colores, medidor)
        is Nota -> dibujarNota(e, colores, medidor)
        is LineaVida -> drawLine(
            colores.lineaVida,
            Offset(e.x, e.desdeY),
            Offset(e.x, e.hastaY),
            strokeWidth = 1.2f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
        )
    }
}

private fun DrawScope.dibujarCaja(c: Caja, colores: ColoresEscena, medidor: TextMeasurer) {
    val relleno = colores.de(c.relleno)
    val borde = colores.de(c.borde)
    val trazo = Stroke(
        width = 1.3f,
        pathEffect = if (c.punteado) PathEffect.dashPathEffect(floatArrayOf(6f, 4f)) else null,
    )
    when (c.forma) {
        FormaCaja.RECTANGULO, FormaCaja.REDONDEADO -> drawRoundRect(
            relleno,
            Offset(c.x, c.y),
            Size(c.ancho, c.alto),
            CornerRadius(c.radio),
        )
        FormaCaja.ELIPSE -> drawOval(relleno, Offset(c.x, c.y), Size(c.ancho, c.alto))
        FormaCaja.ROMBO -> drawPath(pathRombo(c), relleno)
        FormaCaja.HEXAGONO -> drawPath(pathHexagono(c), relleno)
    }
    when (c.forma) {
        FormaCaja.RECTANGULO, FormaCaja.REDONDEADO -> drawRoundRect(
            borde,
            Offset(c.x, c.y),
            Size(c.ancho, c.alto),
            CornerRadius(c.radio),
            style = trazo,
        )
        FormaCaja.ELIPSE -> drawOval(borde, Offset(c.x, c.y), Size(c.ancho, c.alto), style = trazo)
        FormaCaja.ROMBO -> drawPath(pathRombo(c), borde, style = trazo)
        FormaCaja.HEXAGONO -> drawPath(pathHexagono(c), borde, style = trazo)
    }

    if (c.conCabecera && c.titulo.isNotEmpty()) {
        val cabecera = c.titulo.size * ALTO_LINEA + 2 * TITULO_PAD
        val r = minOf(c.radio, cabecera, c.ancho / 2f)
        val banda = Path().apply {
            moveTo(c.x, c.y + r)
            quadraticTo(c.x, c.y, c.x + r, c.y)
            lineTo(c.x + c.ancho - r, c.y)
            quadraticTo(c.x + c.ancho, c.y, c.x + c.ancho, c.y + r)
            lineTo(c.x + c.ancho, c.y + cabecera)
            lineTo(c.x, c.y + cabecera)
            close()
        }
        drawPath(banda, colores.de(ColorEscena.CABECERA))
        drawLine(borde, Offset(c.x, c.y + cabecera), Offset(c.x + c.ancho, c.y + cabecera), 1f)
        dibujarLineas(
            lineas = c.titulo,
            xCentro = c.x + c.ancho / 2f,
            yBase = c.y + TITULO_PAD + ALTO_LINEA - 5f,
            color = colores.de(c.colorTitulo),
            medidor = medidor,
            centrado = true,
            negrita = true,
        )
        dibujarLineas(
            lineas = c.cuerpo,
            xIzquierda = c.x + PADDING,
            yBase = c.y + cabecera + PADDING + ALTO_LINEA - 6f,
            color = colores.texto,
            medidor = medidor,
        )
    } else if (c.titulo.isNotEmpty()) {
        val inicio = c.y + (c.alto - c.titulo.size * ALTO_LINEA) / 2f + ALTO_LINEA - 5f
        dibujarLineas(
            lineas = c.titulo,
            xCentro = c.x + c.ancho / 2f,
            yBase = inicio,
            color = colores.de(c.colorTitulo),
            medidor = medidor,
            centrado = true,
        )
    }
}

private fun DrawScope.dibujarLineas(
    lineas: List<String>,
    medidor: TextMeasurer,
    color: Color,
    yBase: Float,
    xCentro: Float? = null,
    xIzquierda: Float? = null,
    centrado: Boolean = false,
    negrita: Boolean = false,
) {
    lineas.forEachIndexed { i, t ->
        if (t.isBlank()) return@forEachIndexed
        val estilo = TextStyle(
            color = color,
            fontSize = 13f.toSp(),
            fontFamily = FontFamily.SansSerif,
            fontWeight = if (negrita) FontWeight.SemiBold else FontWeight.Normal,
        )
        val layout = medidor.measure(AnnotatedString(t), estilo, maxLines = 1, softWrap = false)
        val ancho = layout.size.width.toFloat()
        val x = when {
            centrado && xCentro != null -> xCentro - ancho / 2f
            xIzquierda != null -> xIzquierda
            else -> 0f
        }
        drawText(layout, topLeft = Offset(x, yBase + i * ALTO_LINEA - layout.getLineBaseline(0)))
    }
}

private fun DrawScope.dibujarTexto(t: Texto, colores: ColoresEscena, medidor: TextMeasurer) {
    val estilo = TextStyle(
        color = colores.de(t.color),
        fontSize = t.tamano.toSp(),
        fontFamily = FontFamily.SansSerif,
        fontWeight = if (t.negrita) FontWeight.SemiBold else FontWeight.Normal,
    )
    val layout = medidor.measure(AnnotatedString(t.texto), estilo, maxLines = 1, softWrap = false)
    val ancho = layout.size.width.toFloat()
    val x = when (t.ancla) {
        Ancla.IZQUIERDA -> t.x
        Ancla.CENTRO -> t.x - ancho / 2f
        Ancla.DERECHA -> t.x - ancho
    }
    val top = t.y - layout.getLineBaseline(0)
    t.fondo?.let { token ->
        drawRoundRect(
            colores.de(token),
            Offset(x - 4f, top - 2f),
            Size(ancho + 8f, layout.size.height + 4f),
            CornerRadius(4f),
        )
    }
    drawText(layout, topLeft = Offset(x, top))
}

private fun DrawScope.dibujarLinea(l: Linea, colores: ColoresEscena, medidor: TextMeasurer) {
    if (l.puntos.size < 2) return
    val color = colores.de(l.color)
    val path = Path().apply {
        moveTo(l.puntos.first().x, l.puntos.first().y)
        for (p in l.puntos.drop(1)) lineTo(p.x, p.y)
    }
    drawPath(
        path,
        color,
        style = Stroke(
            width = 1.4f,
            cap = StrokeCap.Round,
            pathEffect = if (l.punteada) PathEffect.dashPathEffect(floatArrayOf(6f, 4f)) else null,
        ),
    )
    if (l.punta != Punta.NINGUNA) {
        dibujarPunta(l.punta, l.puntos[l.puntos.size - 2], l.puntos.last(), color, colores.caja)
    }
}

private fun DrawScope.dibujarEtiquetaLinea(l: Linea, colores: ColoresEscena, medidor: TextMeasurer) {
    val etiqueta = l.etiqueta ?: return
    val estilo = TextStyle(color = colores.tenue, fontSize = 11.5f.toSp(), fontFamily = FontFamily.SansSerif)
    val layout = medidor.measure(AnnotatedString(etiqueta), estilo, maxLines = 1, softWrap = false)
    val x = l.etiquetaX - layout.size.width / 2f
    val top = l.etiquetaY - layout.getLineBaseline(0)
    drawRoundRect(
        colores.de(ColorEscena.CAJA),
        Offset(x - 4f, top - 2f),
        Size(layout.size.width + 8f, layout.size.height + 4f),
        CornerRadius(4f),
    )
    drawText(layout, topLeft = Offset(x, top))
}

private fun DrawScope.dibujarPunta(
    punta: Punta,
    desde: Punto,
    hasta: Punto,
    color: Color,
    fondo: Color,
) {
    val delta = Offset(hasta.x - desde.x, hasta.y - desde.y)
    val largoDelta = delta.getDistance()
    if (largoDelta < 0.01f) return
    val dir = Offset(delta.x / largoDelta, delta.y / largoDelta)
    val perp = Offset(-dir.y, dir.x)
    val fondoPunta = Offset(hasta.x, hasta.y)
    when (punta) {
        Punta.NINGUNA -> Unit
        Punta.FLECHA -> {
            val base = fondoPunta - dir * 10f
            val p = Path().apply {
                moveTo(fondoPunta.x, fondoPunta.y)
                lineTo((base + perp * 4.5f).x, (base + perp * 4.5f).y)
                lineTo((base - perp * 4.5f).x, (base - perp * 4.5f).y)
                close()
            }
            drawPath(p, color)
        }
        Punta.TRIANGULO -> {
            val base = fondoPunta - dir * 12f
            val p = Path().apply {
                moveTo(fondoPunta.x, fondoPunta.y)
                lineTo((base + perp * 6f).x, (base + perp * 6f).y)
                lineTo((base - perp * 6f).x, (base - perp * 6f).y)
                close()
            }
            drawPath(p, fondo)
            drawPath(p, color, style = Stroke(width = 1.3f))
        }
        Punta.ROMBO, Punta.ROMBO_HUECO -> {
            val medio = fondoPunta - dir * 7f
            val atras = fondoPunta - dir * 14f
            val p = Path().apply {
                moveTo(fondoPunta.x, fondoPunta.y)
                lineTo((medio + perp * 5f).x, (medio + perp * 5f).y)
                lineTo(atras.x, atras.y)
                lineTo((medio - perp * 5f).x, (medio - perp * 5f).y)
                close()
            }
            if (punta == Punta.ROMBO) {
                drawPath(p, color)
            } else {
                drawPath(p, fondo)
                drawPath(p, color, style = Stroke(width = 1.3f))
            }
        }
    }
}

private fun DrawScope.dibujarMarco(m: Marco, colores: ColoresEscena, medidor: TextMeasurer) {
    val color = colores.marco
    drawRect(color, Offset(m.x, m.y), Size(m.ancho, m.alto), style = Stroke(width = 1.2f))
    val anchoEtiqueta = minOf(m.etiqueta.length * 7f + 26f, m.ancho * 0.7f)
    val pestaña = Path().apply {
        moveTo(m.x, m.y)
        lineTo(m.x + anchoEtiqueta, m.y)
        lineTo(m.x + anchoEtiqueta, m.y + 16f)
        lineTo(m.x + anchoEtiqueta - 10f, m.y + 16f)
        lineTo(m.x + anchoEtiqueta - 20f, m.y + 24f)
        lineTo(m.x, m.y + 24f)
        close()
    }
    drawPath(pestaña, color)
    val estilo = TextStyle(color = Color.White, fontSize = 11f.toSp(), fontWeight = FontWeight.SemiBold)
    val layout = medidor.measure(AnnotatedString(m.etiqueta), estilo, maxLines = 1, softWrap = false)
    drawText(layout, topLeft = Offset(m.x + 8f, m.y + 13f - layout.getLineBaseline(0)))
}

private fun DrawScope.dibujarNota(n: Nota, colores: ColoresEscena, medidor: TextMeasurer) {
    drawRoundRect(colores.nota, Offset(n.x, n.y), Size(n.ancho, n.alto), CornerRadius(4f))
    drawRoundRect(
        Color(0xFFD4A72C),
        Offset(n.x, n.y),
        Size(n.ancho, n.alto),
        CornerRadius(4f),
        style = Stroke(width = 1f),
    )
    val estilo = TextStyle(color = colores.texto, fontSize = 11.5f.toSp(), fontFamily = FontFamily.SansSerif)
    n.lineas.forEachIndexed { i, t ->
        val layout = medidor.measure(AnnotatedString(t), estilo, maxLines = 1, softWrap = false)
        drawText(
            layout,
            topLeft = Offset(n.x + PADDING, n.y + PADDING + ALTO_LINEA * (i + 1) - 6f - layout.getLineBaseline(0)),
        )
    }
}

private fun pathRombo(c: Caja): Path = Path().apply {
    val cx = c.x + c.ancho / 2f
    val cy = c.y + c.alto / 2f
    moveTo(cx, c.y)
    lineTo(c.x + c.ancho, cy)
    lineTo(cx, c.y + c.alto)
    lineTo(c.x, cy)
    close()
}

private fun pathHexagono(c: Caja): Path {
    val corte = minOf(c.ancho * 0.15f, 24f)
    val cy = c.y + c.alto / 2f
    return Path().apply {
        moveTo(c.x + corte, c.y)
        lineTo(c.x + c.ancho - corte, c.y)
        lineTo(c.x + c.ancho, cy)
        lineTo(c.x + c.ancho - corte, c.y + c.alto)
        lineTo(c.x + corte, c.y + c.alto)
        lineTo(c.x, cy)
        close()
    }
}

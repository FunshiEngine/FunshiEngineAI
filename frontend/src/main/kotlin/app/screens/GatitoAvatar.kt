package app.screens

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import app.core.GatitoAnimo
import app.core.VozFase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Gatito pixel-art arcade dibujado con Canvas (P7): sin imágenes ni librerías.
 *
 * Todo el gato es el color acento del usuario: la silueta son píxeles sólidos y
 * los ojos, la nariz y la boca son huecos que dejan ver el fondo. La grilla es de
 * 120 x 120 para que las curvas y los detalles se lean; la boca crece con el
 * nivel real de la voz.
 */
@Composable
fun GatitoAvatar(
    fase: VozFase,
    animo: GatitoAnimo,
    nivel: Float,
    modifier: Modifier = Modifier,
) {
    val acento = MaterialTheme.colorScheme.primary
    var ojosCerrados by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(Random.nextLong(2800L, 5600L))
            ojosCerrados = true
            kotlinx.coroutines.delay(130)
            ojosCerrados = false
        }
    }
    val transicion = rememberInfiniteTransition(label = "gatito")
    val pulso by transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400), RepeatMode.Reverse),
        label = "pulso",
    )
    val cola by transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Reverse),
        label = "cola",
    )
    // Rebote corto al hablar: le da vida sin mover la sombra del piso.
    val habla by transicion.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(460), RepeatMode.Reverse),
        label = "habla",
    )
    val nivelSeguro = nivel.coerceIn(0f, 1f)
    val hablando = fase == VozFase.HABLANDO
    val ojos = celdasOjos(animo, ojosCerrados)
    val boca = celdasBoca(animo, hablando, nivelSeguro)

    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val lado = min(size.width, size.height) * 0.89f
        val celda = lado / LADO_GRILLA
        // El gato ocupa más a la derecha (cola), así que se corre para que el
        // conjunto cabeza + cola + sombra quede centrado en el lienzo.
        val x0 = (size.width - lado) / 2f - celda * 8.45f
        val y0 = (size.height - lado) / 2f - celda * 8f

        pintarTramos(SOMBRA_CERCA, x0, y0, celda, acento.copy(alpha = 0.16f))
        pintarTramos(SOMBRA_LEJOS, x0, y0, celda, acento.copy(alpha = 0.08f))

        val salto = when {
            hablando -> celda * (0.9f + 1.7f * nivelSeguro) * sin(habla * PI.toFloat())
            fase == VozFase.PENSANDO -> celda * 0.9f * (0.5f + 0.5f * sin(pulso * 2f * PI.toFloat()))
            else -> 0f
        }
        translate(top = -salto) {
            val (izquierda, derecha) = when {
                fase == VozFase.ERROR || animo == GatitoAnimo.TRISTE -> 3 to 3
                animo == GatitoAnimo.PENSATIVA -> 3 to 0
                animo == GatitoAnimo.CURIOSA -> 0 to if (pulso > 0.55f) -3 else 0
                fase == VozFase.ESCUCHANDO -> -3 to -3
                else -> 0 to 0
            }
            pintarTramos(OREJA_IZQUIERDA, x0, y0, celda, acento, izquierda)
            pintarTramos(OREJA_DERECHA, x0, y0, celda, acento, derecha)

            pintarTramos(CABEZA, x0, y0, celda, acento)
            // Al hablar la cola se mueve al ritmo del rebote, no del vaivén lento.
            val colaAlta = if (hablando) habla > 0.5f else cola > 0.5f
            pintarTramos(if (colaAlta) COLA_ALTA else COLA_BAJA, x0, y0, celda, acento)

            tallarTramos(aTramos(ojos), x0, y0, celda)
            tallarTramos(NARIZ, x0, y0, celda)
            tallarTramos(aTramos(boca), x0, y0, celda)

            if (animo == GatitoAnimo.TRISTE || fase == VozFase.ERROR) {
                pintarGlifo(acento.copy(alpha = 0.85f), x0 + 14 * celda, y0 + 82 * celda, celda, 4f)
            }
        }

        if (hablando && animo != GatitoAnimo.TRISTE && fase != VozFase.ERROR) {
            // Dos destellos que titilan a contratiempo: alegría al conversar.
            val faseA = 0.5f + 0.5f * sin(pulso * 2f * PI.toFloat())
            val faseB = 0.5f + 0.5f * sin((pulso + 0.45f) * 2f * PI.toFloat())
            pintarDestello(acento, x0 + celda * 5f, y0 + celda * 33f, celda, 5, 0.25f + 0.55f * faseA)
            pintarDestello(acento, x0 + celda * 111f, y0 + celda * 24f, celda, 3, 0.25f + 0.55f * faseB)
        }
        if (fase == VozFase.PENSANDO) {
            // Burbujas que crecen hacia afuera y ondulan: lectura de "pensando".
            BURBUJAS.forEachIndexed { indice, burbuja ->
                val onda = sin(pulso * 2f * PI.toFloat() + indice * 0.9f)
                pintarGlifo(
                    acento.copy(alpha = 0.30f + 0.45f * (0.5f + 0.5f * onda)),
                    x0 + burbuja.columna * celda,
                    y0 + (burbuja.fila + 1.4f * onda) * celda,
                    celda,
                    burbuja.lado,
                )
            }
        }
    }
}

internal const val LADO_GRILLA = 120

internal data class Celda(val columna: Int, val fila: Int)

private data class Punto(val x: Float, val y: Float)

private data class Tramo(val fila: Int, val desde: Int, val hasta: Int)

/** Burbuja de pensamiento: crece al alejarse de la cabeza y ondula. */
private data class Burbuja(val columna: Int, val fila: Int, val lado: Float)

private val BURBUJAS = listOf(
    Burbuja(101, 33, 2f),
    Burbuja(108, 24, 3f),
    Burbuja(115, 15, 4.5f),
)

private const val OJO_IZQUIERDO_X = 42f
private const val OJO_DERECHO_X = 78f
private const val OJO_Y = 64f

private val CABEZA: List<Tramo> = aTramos(celdasCabeza())
private val OREJA_IZQUIERDA: List<Tramo> = aTramos(
    oreja(Punto(24f, 50f), Punto(54f, 50f), Punto(43f, 20f), Punto(37f, 20f)),
)
private val OREJA_DERECHA: List<Tramo> = aTramos(
    oreja(Punto(66f, 50f), Punto(96f, 50f), Punto(83f, 20f), Punto(77f, 20f)),
)
private val COLA_BAJA: List<Tramo> = aTramos(celdasCola(alta = false))
private val COLA_ALTA: List<Tramo> = aTramos(celdasCola(alta = true))
private val SOMBRA_CERCA: List<Tramo> = aTramos(elipse(62f, 113f, 43f, 4.5f))
private val SOMBRA_LEJOS: List<Tramo> = aTramos(elipse(62f, 116f, 31f, 3f))
private val NARIZ: List<Tramo> = aTramos(triangulo(Punto(55f, 78f), Punto(65f, 78f), Punto(60f, 84f)))

internal fun celdasCola(alta: Boolean): List<Celda> = if (alta) {
    curvaGorda(Punto(94f, 100f), Punto(118f, 90f), Punto(110f, 50f), 9f, 4f)
} else {
    curvaGorda(Punto(94f, 100f), Punto(120f, 96f), Punto(112f, 58f), 9f, 4f)
}

internal fun celdasOjos(animo: GatitoAnimo, cerrado: Boolean): List<Celda> {    if (cerrado) {
        return parpados(OJO_IZQUIERDO_X, 4) + parpados(OJO_DERECHO_X, 4)
    }
    return when (animo) {
        GatitoAnimo.FELIZ -> arcoGordo(OJO_IZQUIERDO_X, OJO_Y, 11f, 8f, 200f, 340f, 4f) +
            arcoGordo(OJO_DERECHO_X, OJO_Y, 11f, 8f, 200f, 340f, 4f)
        GatitoAnimo.CURIOSA -> elipse(OJO_IZQUIERDO_X, OJO_Y, 9f, 11f) +
            elipse(OJO_DERECHO_X, OJO_Y - 2f, 12f, 14f)
        GatitoAnimo.TRISTE, GatitoAnimo.PENSATIVA ->
            parpados(OJO_IZQUIERDO_X, 5) + parpados(OJO_DERECHO_X, 5)
        GatitoAnimo.NEUTRA -> elipse(OJO_IZQUIERDO_X, OJO_Y, 9f, 11f) +
            elipse(OJO_DERECHO_X, OJO_Y, 9f, 11f)
    }
}

internal fun celdasBoca(animo: GatitoAnimo, hablando: Boolean, nivel: Float): List<Celda> {
    if (hablando) {
        val fuerza = nivel.coerceIn(0f, 1f)
        return elipse(60f, 95f, 5f + 3f * fuerza, 2f + 7f * fuerza)
    }
    return when (animo) {
        GatitoAnimo.FELIZ -> elipse(60f, 94f, 8f, 6f)
        GatitoAnimo.CURIOSA -> elipse(60f, 94f, 4f, 4f)
        GatitoAnimo.TRISTE -> arcoGordo(60f, 95f, 11f, 6f, 200f, 340f, 3f)
        GatitoAnimo.PENSATIVA -> bloque(54, 91, 12, 3)
        // Boca kawaii "ω": dos arcos chicos que se juntan en el centro.
        GatitoAnimo.NEUTRA -> arcoGordo(56f, 91f, 4.5f, 4.5f, 20f, 160f, 3f) +
            arcoGordo(64f, 91f, 4.5f, 4.5f, 20f, 160f, 3f)
    }
}

internal fun dentroDeCabeza(celda: Celda): Boolean =
    dentroRedondeado(celda.columna, celda.fila, 20, 36, 100, 108, 20)

private fun celdasCabeza(): List<Celda> = buildList {
    for (fila in 36 until 108) {
        for (columna in 20 until 100) {
            if (dentroRedondeado(columna, fila, 20, 36, 100, 108, 20)) add(Celda(columna, fila))
        }
    }
}

private fun dentroRedondeado(
    columna: Int,
    fila: Int,
    x0: Int,
    y0: Int,
    x1: Int,
    y1: Int,
    radio: Int,
): Boolean {
    val x = columna + 0.5f
    val y = fila + 0.5f
    if (x < x0 || x > x1 || y < y0 || y > y1) return false
    val cercaX = when {
        x < x0 + radio -> (x0 + radio).toFloat()
        x > x1 - radio -> (x1 - radio).toFloat()
        else -> x
    }
    val cercaY = when {
        y < y0 + radio -> (y0 + radio).toFloat()
        y > y1 - radio -> (y1 - radio).toFloat()
        else -> y
    }
    val dx = x - cercaX
    val dy = y - cercaY
    return dx * dx + dy * dy <= radio * radio
}

private fun parpados(centroX: Float, alto: Int): List<Celda> = bloque((centroX - 10f).toInt(), 66, 20, alto)

private fun bloque(x: Int, y: Int, ancho: Int, alto: Int): List<Celda> = buildList {
    for (fila in y until y + alto) {
        for (columna in x until x + ancho) add(Celda(columna, fila))
    }
}

private fun triangulo(a: Punto, b: Punto, c: Punto): List<Celda> {
    val minX = minOf(a.x, b.x, c.x).toInt().coerceAtLeast(0)
    val maxX = maxOf(a.x, b.x, c.x).toInt().coerceAtMost(LADO_GRILLA - 1)
    val minY = minOf(a.y, b.y, c.y).toInt().coerceAtLeast(0)
    val maxY = maxOf(a.y, b.y, c.y).toInt().coerceAtMost(LADO_GRILLA - 1)
    val celdas = mutableListOf<Celda>()
    for (fila in minY..maxY) {
        for (columna in minX..maxX) {
            val x = columna + 0.5f
            val y = fila + 0.5f
            val d1 = (x - b.x) * (a.y - b.y) - (a.x - b.x) * (y - b.y)
            val d2 = (x - c.x) * (b.y - c.y) - (b.x - c.x) * (y - c.y)
            val d3 = (x - a.x) * (c.y - a.y) - (c.x - a.x) * (y - a.y)
            val hayNegativos = d1 < 0f || d2 < 0f || d3 < 0f
            val hayPositivos = d1 > 0f || d2 > 0f || d3 > 0f
            if (!(hayNegativos && hayPositivos)) celdas.add(Celda(columna, fila))
        }
    }
    return celdas
}

private fun oreja(baseIzq: Punto, baseDer: Punto, tipDer: Punto, tipIzq: Punto): List<Celda> {
    val puntos = listOf(baseIzq, baseDer, tipDer, tipIzq)
    val entera = poligono(puntos)
    val centro = Punto(
        puntos.fold(0f) { suma, p -> suma + p.x } / puntos.size,
        puntos.fold(0f) { suma, p -> suma + p.y } / puntos.size,
    )
    fun encoger(p: Punto) = Punto(
        centro.x + (p.x - centro.x) * 0.5f,
        centro.y + (p.y - centro.y) * 0.5f,
    )
    // La muesca sólo se talla por encima de la cabeza para no abrir un hueco en ella.
    val muesca = poligono(puntos.map(::encoger))
        .filter { it.fila < 36 }
        .toSet()
    return entera.filter { it !in muesca }
}

private fun poligono(puntos: List<Punto>): List<Celda> = buildList {
    for (i in 1 until puntos.size - 1) addAll(triangulo(puntos[0], puntos[i], puntos[i + 1]))
}

private fun elipse(centroX: Float, centroY: Float, radioX: Float, radioY: Float): List<Celda> {
    val minX = (centroX - radioX).toInt().coerceAtLeast(0)
    val maxX = (centroX + radioX).toInt().coerceAtMost(LADO_GRILLA - 1)
    val minY = (centroY - radioY).toInt().coerceAtLeast(0)
    val maxY = (centroY + radioY).toInt().coerceAtMost(LADO_GRILLA - 1)
    val celdas = mutableListOf<Celda>()
    for (fila in minY..maxY) {
        for (columna in minX..maxX) {
            val dx = (columna + 0.5f - centroX) / radioX
            val dy = (fila + 0.5f - centroY) / radioY
            if (dx * dx + dy * dy <= 1f) celdas.add(Celda(columna, fila))
        }
    }
    return celdas
}

private fun arcoGordo(
    centroX: Float,
    centroY: Float,
    radioX: Float,
    radioY: Float,
    desdeGrados: Float,
    hastaGrados: Float,
    grosor: Float,
): List<Celda> {
    val celdas = LinkedHashSet<Celda>()
    val pasos = 90
    for (paso in 0..pasos) {
        val grados = desdeGrados + (hastaGrados - desdeGrados) * paso / pasos
        val angulo = (grados * PI / 180.0).toFloat()
        disco(celdas, centroX + radioX * cos(angulo), centroY + radioY * sin(angulo), grosor / 2f)
    }
    return celdas.toList()
}

private fun curvaGorda(
    p0: Punto,
    p1: Punto,
    p2: Punto,
    grosorInicio: Float,
    grosorFin: Float = grosorInicio,
): List<Celda> {
    val celdas = LinkedHashSet<Celda>()
    val pasos = 500
    for (paso in 0..pasos) {
        val t = paso / pasos.toFloat()
        val u = 1f - t
        val x = u * u * p0.x + 2f * u * t * p1.x + t * t * p2.x
        val y = u * u * p0.y + 2f * u * t * p1.y + t * t * p2.y
        val grosor = grosorInicio + (grosorFin - grosorInicio) * t
        disco(celdas, x, y, grosor / 2f)
    }
    return celdas.toList()
}

private fun disco(destino: MutableSet<Celda>, centroX: Float, centroY: Float, radio: Float) {
    val minX = (centroX - radio).toInt().coerceAtLeast(0)
    val maxX = (centroX + radio).toInt().coerceAtMost(LADO_GRILLA - 1)
    val minY = (centroY - radio).toInt().coerceAtLeast(0)
    val maxY = (centroY + radio).toInt().coerceAtMost(LADO_GRILLA - 1)
    for (fila in minY..maxY) {
        for (columna in minX..maxX) {
            val dx = columna + 0.5f - centroX
            val dy = fila + 0.5f - centroY
            if (dx * dx + dy * dy <= radio * radio) destino.add(Celda(columna, fila))
        }
    }
}

private fun aTramos(celdas: Collection<Celda>): List<Tramo> {
    val ordenadas = celdas.sortedWith(compareBy({ it.fila }, { it.columna }))
    val tramos = mutableListOf<Tramo>()
    var actual: Tramo? = null
    for (celda in ordenadas) {
        val previo = actual
        if (previo != null && previo.fila == celda.fila && previo.hasta + 1 >= celda.columna) {
            actual = previo.copy(hasta = maxOf(previo.hasta, celda.columna))
        } else {
            if (previo != null) tramos.add(previo)
            actual = Tramo(celda.fila, celda.columna, celda.columna)
        }
    }
    if (actual != null) tramos.add(actual)
    return tramos
}

private fun DrawScope.pintarTramos(
    tramos: List<Tramo>,
    x0: Float,
    y0: Float,
    celda: Float,
    color: Color,
    desplazoFila: Int = 0,
) {
    for (tramo in tramos) {
        // Un poco de solape entre filas: sin él quedan líneas de fondo entre píxeles.
        drawRect(
            color = color,
            topLeft = Offset(x0 + tramo.desde * celda, y0 + (tramo.fila + desplazoFila) * celda),
            size = Size((tramo.hasta - tramo.desde + 1) * celda, celda + 0.8f),
        )
    }
}

private fun DrawScope.tallarTramos(tramos: List<Tramo>, x0: Float, y0: Float, celda: Float) {
    for (tramo in tramos) {
        drawRect(
            color = Color.Black,
            topLeft = Offset(x0 + tramo.desde * celda, y0 + tramo.fila * celda),
            size = Size((tramo.hasta - tramo.desde + 1) * celda, celda + 0.8f),
            blendMode = BlendMode.Clear,
        )
    }
}

private fun DrawScope.pintarGlifo(color: Color, x: Float, y: Float, celda: Float, lado: Float) {
    drawRect(color, Offset(x, y), Size(lado * celda, lado * celda))
}

/** Destello pixelado en cruz: un píxel central y cuatro brazos. */
private fun DrawScope.pintarDestello(
    color: Color,
    x: Float,
    y: Float,
    celda: Float,
    tam: Int,
    alpha: Float,
) {
    val c = color.copy(alpha = alpha)
    val medio = tam / 2
    for (i in 0 until tam) {
        drawRect(c, Offset(x + i * celda, y + medio * celda), Size(celda + 0.8f, celda + 0.8f))
        drawRect(c, Offset(x + medio * celda, y + i * celda), Size(celda + 0.8f, celda + 0.8f))
    }
}

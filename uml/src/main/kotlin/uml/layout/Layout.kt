package uml.layout

import uml.model.*
import kotlin.math.max
import kotlin.math.min

/**
 * Layout automático y construcción de la escena (P10).
 *
 * Clases, estados y flujos se ubican por capas (la herencia manda en las
 * clases; en estados/flujo, el camino más largo desde una raíz). La secuencia
 * usa columnas por participante y filas por mensaje, con marcos y notas.
 * Las medidas de texto son estimadas con un ancho fijo por carácter: alcanza
 * para que las cajas no se pisen y la vista previa use la misma geometría.
 */

private const val MARGEN = 36f
private const val HUECO_X = 76f
private const val HUECO_Y = 46f
private const val ALTO_LINEA = 18f
private const val CARACTER = 7.2f
private const val PADDING = 12f
private const val TITULO_PAD = 8f

/** Construye la escena del diagrama ya parseado. */
fun construirEscena(diagrama: UmlDiagram): Escena = when (diagrama) {
    is ClassDiagram -> escenaClases(diagrama)
    is SequenceDiagram -> escenaSecuencia(diagrama)
    is StateDiagram -> escenaEstados(diagrama)
    is FlowDiagram -> escenaFlujo(diagrama)
}

// ---------------------------------------------------------------------------
// Utilidades de texto y geometría
// ---------------------------------------------------------------------------

private fun envolver(texto: String, maximo: Int): List<String> {
    val salida = mutableListOf<String>()
    for (parrafo in texto.split('\n')) {
        val palabras = parrafo.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (palabras.isEmpty()) continue
        var linea = StringBuilder()
        for (p in palabras) {
            val extra = if (linea.isEmpty()) p.length else p.length + 1
            if (linea.length + extra > maximo && linea.isNotEmpty()) {
                salida += linea.toString()
                linea = StringBuilder(p)
            } else {
                if (linea.isNotEmpty()) linea.append(' ')
                linea.append(p)
            }
        }
        if (linea.isNotEmpty()) salida += linea.toString()
    }
    return salida.ifEmpty { listOf("") }
}

private fun recortar(texto: String, maximo: Int): String =
    if (texto.length <= maximo) texto else texto.take(maximo - 1).trimEnd() + "…"

private fun anchoTexto(etiqueta: String): Float = etiqueta.length * CARACTER

private data class Rect(val x: Float, val y: Float, val ancho: Float, val alto: Float) {
    val derecha: Float get() = x + ancho
    val abajo: Float get() = y + alto
    val cx: Float get() = x + ancho / 2f
    val cy: Float get() = y + alto / 2f
}

private fun limites(elementos: List<ElementoEscena>): Pair<Float, Float> {
    var ancho = 0f
    var alto = 0f
    for (e in elementos) {
        when (e) {
            is Caja -> { ancho = max(ancho, e.x + e.ancho); alto = max(alto, e.y + e.alto) }
            is Texto -> { ancho = max(ancho, e.x + anchoTexto(e.texto)); alto = max(alto, e.y + e.tamano) }
            is Linea -> for (p in e.puntos) {
                ancho = max(ancho, p.x)
                alto = max(alto, p.y)
            }
            is Marco -> { ancho = max(ancho, e.x + e.ancho); alto = max(alto, e.y + e.alto) }
            is Nota -> { ancho = max(ancho, e.x + e.ancho); alto = max(alto, e.y + e.alto) }
            is LineaVida -> alto = max(alto, e.hastaY)
        }
    }
    return ancho + MARGEN to alto + MARGEN
}

// ---------------------------------------------------------------------------
// Clases
// ---------------------------------------------------------------------------

private fun escenaClases(d: ClassDiagram): Escena {
    val tamanos = d.clases.associate { c ->
        val titulo = buildList {
            c.estereotipo?.let { add("«$it»") }
            addAll(envolver(c.nombre, 28))
        }
        val cuerpo = buildList {
            addAll(c.atributos.map { recortar(it, 36) })
            if (c.atributos.isNotEmpty() && c.metodos.isNotEmpty()) add("")
            addAll(c.metodos.map { recortar(it, 36) })
        }
        val chars = max(
            titulo.maxOfOrNull { it.length } ?: 0,
            cuerpo.maxOfOrNull { it.length } ?: 0,
        )
        val ancho = (chars * CARACTER + 2 * PADDING + 8).coerceIn(160f, 330f)
        val cabecera = titulo.size * ALTO_LINEA + 2 * TITULO_PAD
        val alto = cabecera + if (cuerpo.isEmpty()) 10f else cuerpo.size * ALTO_LINEA + 16f
        c.id to Pair(ancho, alto)
    }
    val ids = d.clases.map { it.id }
    val nivel = niveles(
        ids = ids,
        padres = d.relaciones
            .filter { it.tipo == RelacionTipo.HERENCIA || it.tipo == RelacionTipo.IMPLEMENTACION }
            .map { it.destino to it.origen },
    )
    val rects = ubicar(d.clases.map { it.id }, tamanos, nivel)
    val elementos = mutableListOf<ElementoEscena>()

    for (c in d.clases) {
        val r = rects[c.id] ?: continue
        val titulo = buildList {
            c.estereotipo?.let { add("«$it»") }
            addAll(envolver(c.nombre, 28))
        }
        val cuerpo = buildList {
            addAll(c.atributos.map { recortar(it, 36) })
            if (c.atributos.isNotEmpty() && c.metodos.isNotEmpty()) add("")
            addAll(c.metodos.map { recortar(it, 36) })
        }
        elementos += Caja(
            r.x, r.y, r.ancho, r.alto,
            forma = FormaCaja.REDONDEADO,
            titulo = titulo,
            conCabecera = true,
            cuerpo = cuerpo,
        )
    }

    for (rel in d.relaciones) {
        val a = rects[rel.origen] ?: continue
        val b = rects[rel.destino] ?: continue
        val (puntos, punta, tenue) = ruta(a, b, rel)
        val (mx, my) = puntoEtiqueta(puntos)
        elementos += Linea(
            puntos = puntos,
            punteada = tenue,
            punta = punta,
            etiqueta = rel.etiqueta,
            etiquetaX = mx,
            etiquetaY = my - 5f,
        )
        rel.multOrigen?.let { elementos += Texto(puntos.first().x + 8f, puntos.first().y + 12f, it, 11f) }
        rel.multDestino?.let { elementos += Texto(puntos.last().x + 8f, puntos.last().y - 8f, it, 11f) }
    }
    val (ancho, alto) = limites(elementos)
    return Escena(ancho, alto, elementos)
}

// ---------------------------------------------------------------------------
// Estados y flujo
// ---------------------------------------------------------------------------

private fun escenaEstados(d: StateDiagram): Escena {
    val tamanos = d.estados.associate { e ->
        when (e.tipo) {
            EstadoTipo.INICIO, EstadoTipo.FIN -> e.id to Pair(24f, 24f)
            else -> {
                val lineas = envolver(e.etiqueta, 22)
                val ancho = (lineas.maxOf { it.length } * CARACTER + 2 * PADDING + 10)
                    .coerceIn(120f, 260f)
                val alto = lineas.size * ALTO_LINEA + 2 * PADDING
                e.id to Pair(ancho, alto)
            }
        }
    }
    val nivel = niveles(
        ids = d.estados.map { it.id },
        padres = d.transiciones.map { it.de to it.a },
    )
    val rects = ubicar(d.estados.map { it.id }, tamanos, nivel)
    val elementos = mutableListOf<ElementoEscena>()

    for (e in d.estados) {
        val r = rects[e.id] ?: continue
        when (e.tipo) {
            EstadoTipo.INICIO -> elementos += Caja(
                r.x, r.y, r.ancho, r.alto,
                forma = FormaCaja.ELIPSE,
                relleno = ColorEscena.TITULO,
                borde = ColorEscena.TITULO,
            )
            EstadoTipo.FIN -> {
                elementos += Caja(
                    r.x, r.y, r.ancho, r.alto,
                    forma = FormaCaja.ELIPSE,
                    relleno = ColorEscena.CAJA,
                    borde = ColorEscena.TITULO,
                )
                elementos += Caja(
                    r.cx - 7f, r.cy - 7f, 14f, 14f,
                    forma = FormaCaja.ELIPSE,
                    relleno = ColorEscena.TITULO,
                    borde = ColorEscena.TITULO,
                )
            }
            else -> {
                val lineas = envolver(e.etiqueta, 22)
                elementos += Caja(
                    r.x, r.y, r.ancho, r.alto,
                    forma = FormaCaja.REDONDEADO,
                    titulo = lineas,
                    centrarCuerpo = true,
                )
            }
        }
    }

    for (t in d.transiciones) {
        val a = rects[t.de] ?: continue
        val b = rects[t.a] ?: continue
        val na = nivel[t.de] ?: 0
        val nb = nivel[t.a] ?: 0
        if (nb - na > 1) {
            val canal = rects
                .filterKeys { (nivel[it] ?: 0) in (na + 1) until nb }
                .values.maxOfOrNull { it.derecha }
                ?.plus(28f) ?: (a.derecha + 28f)
            val puntos = rutaLarga(a, b, canal)
            elementos += Linea(puntos, punta = Punta.FLECHA)
            t.etiqueta?.takeIf { it.isNotBlank() }?.let {
                elementos += Texto(canal + 8f, a.abajo + 38f, it, 11.5f, ColorEscena.TENUE)
            }
        } else {
            val (puntos, punta, tenue) = rutaRect(a, b, Punta.FLECHA, false)
            val (mx, my) = puntoEtiqueta(puntos)
            elementos += Linea(
                puntos, punteada = tenue, punta = punta,
                etiqueta = t.etiqueta, etiquetaX = mx, etiquetaY = my - 5f,
            )
        }
    }
    val (ancho, alto) = limites(elementos)
    return Escena(ancho, alto, elementos)
}

private fun escenaFlujo(d: FlowDiagram): Escena {
    val tamanos = d.nodos.associate { n ->
        val lineas = envolver(n.etiqueta, 22)
        var ancho = (lineas.maxOfOrNull { it.length } ?: 0) * CARACTER + 2 * PADDING + 12
        var alto = lineas.size * ALTO_LINEA + 2 * PADDING
        if (n.forma == FormaNodo.ROMBO) {
            ancho *= 1.35f
            alto *= 1.45f
        }
        if (n.forma == FormaNodo.CIRCULO) {
            val lado = max(ancho, alto) + 10f
            ancho = lado
            alto = lado
        }
        n.id to Pair(ancho.coerceIn(110f, 300f), alto)
    }
    val nivel = niveles(
        ids = d.nodos.map { it.id },
        padres = d.aristas.map { it.de to it.a },
    )
    val rects = ubicar(d.nodos.map { it.id }, tamanos, nivel)
    val elementos = mutableListOf<ElementoEscena>()

    for (n in d.nodos) {
        val r = rects[n.id] ?: continue
        val forma = when (n.forma) {
            FormaNodo.RECTANGULO -> FormaCaja.RECTANGULO
            FormaNodo.REDONDEADO -> FormaCaja.REDONDEADO
            FormaNodo.ESTADIO -> FormaCaja.REDONDEADO
            FormaNodo.CIRCULO -> FormaCaja.ELIPSE
            FormaNodo.ROMBO -> FormaCaja.ROMBO
            FormaNodo.HEXAGONO -> FormaCaja.HEXAGONO
            FormaNodo.CILINDRO -> FormaCaja.RECTANGULO
            FormaNodo.SUBRUTINA -> FormaCaja.RECTANGULO
        }
        val radio = if (n.forma == FormaNodo.ESTADIO) r.alto / 2f else 8f
        elementos += Caja(
            r.x, r.y, r.ancho, r.alto,
            forma = forma,
            radio = radio,
            titulo = envolver(n.etiqueta, 22),
            centrarCuerpo = true,
        )
    }

    for (a in d.aristas) {
        val de = rects[a.de] ?: continue
        val hacia = rects[a.a] ?: continue
        val nd = nivel[a.de] ?: 0
        val nh = nivel[a.a] ?: 0
        val punta = if (a.flecha) Punta.FLECHA else Punta.NINGUNA
        if (nh - nd > 1) {
            val canal = rects
                .filterKeys { (nivel[it] ?: 0) in (nd + 1) until nh }
                .values.maxOfOrNull { it.derecha }
                ?.plus(28f) ?: (de.derecha + 28f)
            val puntos = rutaLarga(de, hacia, canal)
            elementos += Linea(puntos, punteada = a.punteada, punta = punta)
            a.etiqueta?.takeIf { it.isNotBlank() }?.let {
                elementos += Texto(canal + 8f, de.abajo + 38f, it, 11.5f, ColorEscena.TENUE)
            }
        } else {
            val (puntos, p, tenue) = rutaRect(de, hacia, punta, a.punteada)
            val (mx, my) = puntoEtiqueta(puntos)
            elementos += Linea(puntos, punteada = tenue, punta = p, etiqueta = a.etiqueta, etiquetaX = mx, etiquetaY = my - 5f)
        }
    }
    val (ancho, alto) = limites(elementos)
    return Escena(ancho, alto, elementos)
}

// ---------------------------------------------------------------------------
// Capas
// ---------------------------------------------------------------------------

/** Nivel por camino más largo; los ciclos cortan la recursión. */
private fun niveles(ids: List<String>, padres: List<Pair<String, String>>): Map<String, Int> {
    val listaPadres = mutableMapOf<String, MutableList<String>>()
    for ((padre, hijo) in padres) listaPadres.getOrPut(hijo) { mutableListOf() }.add(padre)
    val memo = mutableMapOf<String, Int>()
    fun calcular(id: String, visitando: MutableSet<String>): Int {
        memo[id]?.let { return it }
        if (!visitando.add(id)) return 0
        val n = listaPadres[id].orEmpty().maxOfOrNull { calcular(it, visitando) + 1 } ?: 0
        visitando.remove(id)
        memo[id] = n
        return n
    }
    return ids.associateWith { calcular(it, mutableSetOf()) }
}

private fun ubicar(
    ids: List<String>,
    tamanos: Map<String, Pair<Float, Float>>,
    niveles: Map<String, Int>,
): Map<String, Rect> {
    if (ids.isEmpty()) return emptyMap()
    // Una capa por fila (la herencia queda arriba) y los nodos de la capa
    // repartidos en horizontal.
    val porNivel = ids.groupBy { niveles[it] ?: 0 }.toSortedMap()
    val altoNivel = porNivel.mapValues { (_, nodos) -> nodos.maxOf { tamanos.getValue(it).second } }
    val anchoNivel = porNivel.mapValues { (_, nodos) ->
        nodos.sumOf { tamanos.getValue(it).first.toDouble() }.toFloat() +
            HUECO_X * (nodos.size - 1).coerceAtLeast(0)
    }
    val anchoTotal = anchoNivel.values.maxOrNull() ?: 0f
    val resultado = mutableMapOf<String, Rect>()
    var y = MARGEN
    for ((nivel, nodos) in porNivel) {
        val alto = altoNivel.getValue(nivel)
        var x = MARGEN + (anchoTotal - anchoNivel.getValue(nivel)) / 2f
        for (id in nodos) {
            val (w, h) = tamanos.getValue(id)
            resultado[id] = Rect(x, y + (alto - h) / 2f, w, h)
            x += w + HUECO_X
        }
        y += alto + HUECO_Y
    }
    return resultado
}

// ---------------------------------------------------------------------------
// Rutas de aristas
// ---------------------------------------------------------------------------

private fun puntaDe(rel: UmlRelation): Pair<Punta, Boolean> = when (rel.tipo) {
    RelacionTipo.HERENCIA -> Punta.TRIANGULO to false
    RelacionTipo.IMPLEMENTACION -> Punta.TRIANGULO to true
    RelacionTipo.COMPOSICION -> Punta.ROMBO to false
    RelacionTipo.AGREGACION -> Punta.ROMBO_HUECO to false
    RelacionTipo.ASOCIACION -> Punta.FLECHA to false
    RelacionTipo.DEPENDENCIA -> Punta.FLECHA to true
    RelacionTipo.ENLACE -> Punta.NINGUNA to false
}

private fun ruta(a: Rect, b: Rect, rel: UmlRelation): Triple<List<Punto>, Punta, Boolean> {
    val (punta, tenue) = puntaDe(rel)
    return rutaRect(a, b, punta, tenue)
}

private fun rutaRect(a: Rect, b: Rect, punta: Punta, tenue: Boolean): Triple<List<Punto>, Punta, Boolean> {
    if (a == b) {
        val x = a.derecha
        val y = a.cy
        return Triple(
            listOf(Punto(x, y - 10f), Punto(x + 28f, y - 10f), Punto(x + 28f, y + 12f), Punto(x + 4f, y + 12f)),
            punta,
            tenue,
        )
    }
    // El destino está por debajo: sale por abajo y entra por arriba.
    if (b.y >= a.abajo) {
        val s = Punto(a.cx, a.abajo)
        val e = Punto(b.cx, b.y)
        val medio = (s.y + e.y) / 2f
        return Triple(listOf(s, Punto(s.x, medio), Punto(e.x, medio), e), punta, tenue)
    }
    // El destino está por encima (ciclo o vuelta): sale por arriba y entra por abajo.
    if (a.y >= b.abajo) {
        val s = Punto(a.cx, a.y)
        val e = Punto(b.cx, b.abajo)
        val medio = (s.y + e.y) / 2f
        return Triple(listOf(s, Punto(s.x, medio), Punto(e.x, medio), e), punta, tenue)
    }
    // Misma franja: por los costados.
    return if (b.cx >= a.cx) {
        val s = Punto(a.derecha, a.cy)
        val e = Punto(b.x, b.cy)
        val medio = (s.x + e.x) / 2f
        Triple(listOf(s, Punto(medio, s.y), Punto(medio, e.y), e), punta, tenue)
    } else {
        val s = Punto(a.x, a.cy)
        val e = Punto(b.derecha, b.cy)
        val medio = (s.x + e.x) / 2f
        Triple(listOf(s, Punto(medio, s.y), Punto(medio, e.y), e), punta, tenue)
    }
}

/**
 * Arista que salta capas: baja, corre por un canal a la derecha de las capas
 * intermedias y entra por el costado del destino, sin atravesar cajas.
 */
private fun rutaLarga(a: Rect, b: Rect, canalX: Float): List<Punto> {
    val salida = a.abajo + 26f
    return listOf(
        Punto(a.cx, a.abajo),
        Punto(a.cx, salida),
        Punto(canalX, salida),
        Punto(canalX, b.cy),
        Punto(b.derecha, b.cy),
    )
}

private fun puntoEtiqueta(puntos: List<Punto>): Pair<Float, Float> {
    val a = puntos[puntos.size / 2 - 1]
    val b = puntos[puntos.size / 2]
    return (a.x + b.x) / 2f to (a.y + b.y) / 2f
}

// ---------------------------------------------------------------------------
// Secuencia
// ---------------------------------------------------------------------------

private fun escenaSecuencia(d: SequenceDiagram): Escena {
    if (d.participantes.isEmpty()) return Escena(360f, 140f, emptyList())

    val anchoColumna = d.participantes.map { p ->
        (anchoTexto(p.nombre) + 3 * PADDING + 24f).coerceIn(150f, 260f)
    }
    val centros = mutableListOf<Float>()
    var x = MARGEN
    for (w in anchoColumna) {
        centros += x + w / 2f
        x += w + 34f
    }
    val indiceDe = d.participantes.mapIndexed { i, p -> p.id to i }.toMap()

    val altoCaja = 40f
    val yPrimerMensaje = MARGEN + altoCaja + 50f
    val paso = 52f
    val yMensaje = List(d.mensajes.size) { i -> yPrimerMensaje + i * paso }
    val yFinal = (yMensaje.lastOrNull() ?: (yPrimerMensaje - paso)) + 70f
    val derecha = (centros.lastOrNull() ?: MARGEN) + (anchoColumna.lastOrNull() ?: 0f) / 2f + MARGEN

    val elementos = mutableListOf<ElementoEscena>()

    // Marcos por detrás de todo.
    for (m in d.marcos) {
        if (m.hasta < m.desde || m.desde >= yMensaje.size || m.hasta >= yMensaje.size) continue
        val y1 = yMensaje[m.desde] - 40f
        val y2 = yMensaje[m.hasta] + 26f
        elementos += Marco(MARGEN - 12f, y1, derecha - MARGEN + 12f, y2 - y1, textoMarco(m))
        for (rama in m.ramas) {
            if (rama.indice !in yMensaje.indices) continue
            val ry = yMensaje[rama.indice] - 26f
            elementos += Linea(
                listOf(Punto(MARGEN - 12f, ry), Punto(derecha, ry)),
                punteada = true,
                color = ColorEscena.MARCO,
            )
            if (rama.etiqueta.isNotBlank()) {
                elementos += Texto(MARGEN, ry - 6f, "[${rama.etiqueta}]", 11f, ColorEscena.TENUE)
            }
        }
    }

    for ((i, p) in d.participantes.withIndex()) {
        elementos += LineaVida(centros[i], MARGEN + altoCaja, yFinal)
    }

    for ((i, m) in d.mensajes.withIndex()) {
        val y = yMensaje[i]
        val ix = indiceDe[m.de] ?: continue
        val ia = indiceDe[m.a] ?: continue
        if (ix == ia) {
            val x0 = centros[ix]
            elementos += Linea(
                listOf(Punto(x0 + 8f, y - 12f), Punto(x0 + 62f, y - 12f), Punto(x0 + 62f, y + 12f), Punto(x0 + 8f, y + 12f)),
                punteada = m.punteada,
                punta = Punta.FLECHA,
            )
            elementos += Texto(x0 + 68f, y + 4f, m.texto, 12f)
        } else {
            val de = centros[ix]
            val a = centros[ia]
            elementos += Linea(
                listOf(Punto(de, y), Punto(a, y)),
                punteada = m.punteada,
                punta = Punta.FLECHA,
            )
            elementos += Texto((de + a) / 2f, y - 8f, m.texto, 12f, ancla = Ancla.CENTRO)
        }
    }

    for (n in d.notas) {
        val y = yMensaje.getOrNull(n.indice) ?: (yFinal - 40f)
        val ix = n.sobre.firstNotNullOfOrNull { indiceDe[it] }
        val base = if (ix != null) centros[ix] else MARGEN
        val ancho = (n.texto.length * CARACTER + 2 * PADDING).coerceIn(150f, 280f)
        val nx = when (n.lado) {
            LadoNota.IZQUIERDA -> base - ancho - 20f
            LadoNota.DERECHA -> base + 20f
            LadoNota.CENTRO -> base - ancho / 2f
        }.coerceIn(MARGEN, max(MARGEN, derecha - ancho - MARGEN))
        val lineas = envolver(n.texto, 30)
        elementos += Nota(nx, y - 8f, ancho, lineas.size * ALTO_LINEA + 2 * PADDING, lineas)
    }

    for ((i, p) in d.participantes.withIndex()) {
        val ancho = anchoColumna[i]
        elementos += Caja(
            centros[i] - ancho / 2f, MARGEN, ancho, altoCaja,
            forma = FormaCaja.REDONDEADO,
            relleno = ColorEscena.CABECERA,
            borde = ColorEscena.BORDE,
            titulo = listOf(p.nombre),
            centrarCuerpo = true,
        )
    }

    val (ancho, alto) = limites(elementos)
    return Escena(max(ancho, derecha), alto, elementos)
}

private fun textoMarco(m: MarcoSecuencia): String {
    val tipo = when (m.tipo) {
        MarcoTipo.ALT -> "alt"
        MarcoTipo.OPT -> "opt"
        MarcoTipo.LOOP -> "loop"
        MarcoTipo.PAR -> "par"
        MarcoTipo.CRITICO -> "critical"
        MarcoTipo.ROTURA -> "break"
        MarcoTipo.RECT -> "rect"
    }.uppercase()
    return if (m.etiqueta.isBlank()) tipo else "$tipo [${m.etiqueta}]"
}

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
private const val HUECO_X = 96f
private const val HUECO_Y = 64f
private const val ALTO_LINEA = 18f
private const val CARACTER = 7.2f
private const val PADDING = 12f
private const val TITULO_PAD = 8f

/** Construye la escena del diagrama ya parseado. */
fun construirEscena(diagrama: UmlDiagram): Escena {
    val escena = when (diagrama) {
        is ClassDiagram -> escenaClases(diagrama)
        is SequenceDiagram -> escenaSecuencia(diagrama)
        is StateDiagram -> escenaEstados(diagrama)
        is FlowDiagram -> escenaFlujo(diagrama)
    }
    // Los canales de vuelta por la izquierda pueden dejar coordenadas
    // negativas: se corre todo para que nada quede fuera del lienzo.
    val izquierda = escena.elementos.minOfOrNull(::extremoIzquierdo) ?: MARGEN
    if (izquierda >= MARGEN) return escena
    val dx = MARGEN - izquierda
    return Escena(
        escena.ancho + dx,
        escena.alto,
        escena.elementos.map { desplazar(it, dx) },
    )
}

private fun extremoIzquierdo(e: ElementoEscena): Float = when (e) {
    is Caja -> e.x
    is Texto -> when (e.ancla) {
        Ancla.IZQUIERDA -> e.x
        Ancla.CENTRO -> e.x - anchoTexto(e.texto) / 2f
        Ancla.DERECHA -> e.x - anchoTexto(e.texto)
    }
    is Linea -> e.puntos.minOfOrNull { it.x } ?: 0f
    is Marco -> e.x
    is Nota -> e.x
    is LineaVida -> e.x
}

private fun desplazar(e: ElementoEscena, dx: Float): ElementoEscena = when (e) {
    is Caja -> e.copy(x = e.x + dx)
    is Texto -> e.copy(x = e.x + dx)
    is Linea -> e.copy(
        puntos = e.puntos.map { it.copy(x = it.x + dx) },
        etiquetaX = e.etiquetaX + dx,
    )
    is Marco -> e.copy(x = e.x + dx)
    is Nota -> e.copy(x = e.x + dx)
    is LineaVida -> e.copy(x = e.x + dx)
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

/**
 * Reserva de etiquetas: cuando dos textos caen sobre la misma franja (varias
 * transiciones entre las mismas dos filas, canales de vuelta contiguos) los
 * corre en vertical para que no se pisen.
 */
private class ZonaEtiquetas {
    private val puestas = mutableListOf<Rect>()

    fun ubicar(cx: Float, base: Float, texto: String): Pair<Float, Float> {
        val ancho = anchoTexto(texto)
        fun caja(y: Float) = Rect(cx - ancho / 2f - 2f, y - 12f, ancho + 4f, 16f)
        fun choca(y: Float): Boolean {
            val c = caja(y)
            return puestas.any { r -> c.x < r.derecha && r.x < c.derecha && c.y < r.abajo && r.y < c.abajo }
        }
        var y = base
        var intento = 0
        while (intento < 12 && choca(y)) {
            y = base + ((intento / 2) + 1) * 17f * if (intento % 2 == 0) 1f else -1f
            intento++
        }
        puestas += caja(y)
        return cx to y
    }
}

/** Separación entre canales de vuelta: alcanza para que la etiqueta de cada uno no invada el siguiente. */
private fun pasoCarril(etiquetas: List<String?>): Float {
    val ancho = etiquetas.mapNotNull { it?.takeIf { t -> t.isNotBlank() } }.maxOfOrNull { anchoTexto(it) } ?: 0f
    return max(24f, ancho + 18f)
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
    // Todas las relaciones arman las capas, no sólo la herencia: si no, un
    // diagrama de dependencias queda en una sola fila y sus flechas corren
    // por los costados atravesando las cajas del medio.
    val verticales = d.relaciones.map(::verticalDe)
    val nivel = niveles(ids = ids, padres = verticales)
    val rects = ubicarAlineado(ordenarCapas(ids, nivel, verticales), tamanos, nivel, verticales)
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

    val minX = rects.values.minOfOrNull { it.x } ?: MARGEN
    val maxX = rects.values.maxOfOrNull { it.derecha } ?: MARGEN
    val centro = (minX + maxX) / 2f
    val filaTop = rects.entries.groupBy { nivel[it.key] ?: 0 }
        .mapValues { (_, cs) -> cs.minOf { it.value.y } }
    val filaFondo = rects.entries.groupBy { nivel[it.key] ?: 0 }
        .mapValues { (_, cs) -> cs.maxOf { it.value.abajo } }
    fun salto(rel: UmlRelation): Int {
        val (arriba, abajo) = verticalDe(rel)
        return (nivel[abajo] ?: 0) - (nivel[arriba] ?: 0)
    }
    val largas = d.relaciones.count { it.origen != it.destino && salto(it) > 1 }
    val baseLarga = maxX + 10f
    val baseDer = baseLarga + largas * 12f + 18f
    val baseIzq = minX - 30f
    val paso = pasoCarril(d.relaciones.filter { it.origen != it.destino && salto(it) < 1 }.map { it.etiqueta })
    var carrilDer = 0
    var carrilIzq = 0
    var carrilLargo = 0

    // Entre dos capas contiguas, cada caja de arriba baja por su propio
    // carril horizontal, así las flechas de padres distintos no comparten
    // tramo; y las que llegan a una misma caja de abajo entran por puntos
    // distintos de su borde, ordenados para no cruzarse.
    val contiguas = d.relaciones.filter { it.origen != it.destino && salto(it) == 1 }
    val carrilDe = mutableMapOf<String, Float>()
    for ((k, rels) in contiguas.groupBy { nivel[verticalDe(it).first] ?: 0 }) {
        val superiores = rels.map { verticalDe(it).first }.distinct().sortedBy { rects.getValue(it).cx }
        val techo = filaFondo[k] ?: continue
        val piso = filaTop[k + 1] ?: continue
        superiores.forEachIndexed { i, id ->
            carrilDe[id] = techo + (piso - techo) * (i + 1) / (superiores.size + 1)
        }
    }
    val entradaDe = mutableMapOf<UmlRelation, Float>()
    for ((inferior, rels) in contiguas.groupBy { verticalDe(it).second }) {
        val r = rects.getValue(inferior)
        val porSuperior = rels.groupBy { verticalDe(it).first }.keys.sortedBy { rects.getValue(it).cx }
        porSuperior.forEachIndexed { i, sup ->
            val x = if (porSuperior.size == 1) r.cx else r.x + r.ancho * (0.2f + 0.6f * i / (porSuperior.size - 1))
            rels.filter { verticalDe(it).first == sup }.forEach { entradaDe[it] = x }
        }
    }

    val zonas = ZonaEtiquetas()
    for (rel in d.relaciones) {
        val a = rects[rel.origen] ?: continue
        val b = rects[rel.destino] ?: continue
        val (arribaId, abajoId) = verticalDe(rel)
        val arriba = rects.getValue(arribaId)
        val abajo = rects.getValue(abajoId)
        val (punta, tenue) = puntaDe(rel)
        val etiqueta = rel.etiqueta?.takeIf { it.isNotBlank() }
        // Las rutas largas y de vuelta se arman de arriba hacia abajo; si la
        // relación apunta hacia arriba se invierten para que la punta quede
        // en el destino.
        fun orientar(puntos: List<Punto>) = if (rel.origen == arribaId) puntos else puntos.reversed()
        val salto = salto(rel)
        val (puntos, ex, ey) = when {
            rel.origen == rel.destino -> {
                val puntos = rutaRect(a, b, punta, tenue).first
                val (mx, my) = puntoEtiqueta(puntos, etiqueta)
                val (ex, ey) = etiqueta?.let { zonas.ubicar(mx, my, it) } ?: (mx to my)
                Triple(puntos, ex, ey)
            }
            salto == 1 -> {
                val medio = carrilDe[arribaId] ?: ((arriba.abajo + abajo.y) / 2f)
                val xAbajo = entradaDe[rel] ?: abajo.cx
                val puntos = orientar(
                    listOf(Punto(arriba.cx, arriba.abajo), Punto(arriba.cx, medio), Punto(xAbajo, medio), Punto(xAbajo, abajo.y)),
                )
                val (mx, my) = puntoEtiqueta(puntos, etiqueta)
                val (ex, ey) = etiqueta?.let { zonas.ubicar(mx, my, it) } ?: (mx to my)
                Triple(puntos, ex, ey)
            }
            salto > 1 -> {
                // Salta capas: por un canal a la derecha de todas las cajas.
                val canal = baseLarga + carrilLargo * 12f
                carrilLargo++
                val entrada = (filaTop[nivel[abajoId] ?: 0] ?: abajo.y) - 8f
                val puntos = orientar(rutaLarga(arriba, abajo, canal, entrada))
                val (ex, ey) = etiqueta?.let { zonas.ubicar(canal + 8f + anchoTexto(it) / 2f, arriba.abajo + 38f, it) }
                    ?: (canal to arriba.abajo)
                Triple(puntos, ex, ey)
            }
            else -> {
                // Cierra un ciclo: vuelve por un canal propio a un costado.
                val aDerecha = if (kotlin.math.abs(abajo.cx - centro) < 1f) carrilDer <= carrilIzq else abajo.cx > centro
                val canal = if (aDerecha) baseDer + carrilDer * paso else baseIzq - carrilIzq * paso
                if (aDerecha) carrilDer++ else carrilIzq++
                val salida = (filaFondo[nivel[arribaId] ?: 0] ?: arriba.abajo) + 10f
                val entrada = (filaTop[nivel[abajoId] ?: 0] ?: abajo.y) - 8f
                val puntos = orientar(rutaRetorno(arriba, abajo, canal, !aDerecha, salida, entrada))
                val (ex, ey) = etiqueta?.let {
                    val x = if (aDerecha) canal + 8f + anchoTexto(it) / 2f else canal - 8f - anchoTexto(it) / 2f
                    zonas.ubicar(x, (arriba.cy + abajo.cy) / 2f, it)
                } ?: (canal to arriba.cy)
                Triple(puntos, ex, ey)
            }
        }
        elementos += Linea(
            puntos = puntos,
            punteada = tenue,
            punta = punta,
            etiqueta = rel.etiqueta,
            etiquetaX = ex,
            etiquetaY = ey,
        )
        // La multiplicidad va del lado de la línea, no dentro de la caja: si
        // la línea sale hacia arriba, el texto queda arriba del borde.
        rel.multOrigen?.let {
            val sube = puntos[1].y < puntos.first().y
            elementos += Texto(puntos.first().x + 8f, puntos.first().y + if (sube) -6f else 12f, it, 11f)
        }
        rel.multDestino?.let {
            val llegaBajando = puntos[puntos.size - 2].y < puntos.last().y
            elementos += Texto(puntos.last().x + 8f, puntos.last().y + if (llegaBajando) -8f else 14f, it, 11f)
        }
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
    val nivelBase = niveles(
        ids = d.estados.map { it.id },
        padres = d.transiciones.map { it.de to it.a },
    )
    // El estado final siempre debajo de todo: si comparte fila con estados
    // intermedios, sus flechas atraviesan el centro del diagrama.
    val nivel = nivelBase.toMutableMap()
    val filaFinal = (nivelBase.values.maxOrNull() ?: 0) + 1
    d.estados.filter { it.tipo == EstadoTipo.FIN }.forEach { nivel[it.id] = filaFinal }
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

    val minX = rects.values.minOfOrNull { it.x } ?: MARGEN
    val maxX = rects.values.maxOfOrNull { it.derecha } ?: MARGEN
    val centro = (minX + maxX) / 2f
    val filaTop = rects.entries.groupBy { nivel[it.key] ?: 0 }
        .mapValues { (_, es) -> es.minOf { it.value.y } }
    val filaFondo = rects.entries.groupBy { nivel[it.key] ?: 0 }
        .mapValues { (_, es) -> es.maxOf { it.value.abajo } }
    val largas = d.transiciones.count { (nivel[it.a] ?: 0) - (nivel[it.de] ?: 0) > 1 }
    val baseLarga = maxX + 10f
    val baseDer = baseLarga + largas * 12f + 18f
    val baseIzq = minX - 30f
    val paso = pasoCarril(
        d.transiciones
            .filter { (nivel[it.a] ?: 0) < (nivel[it.de] ?: 0) }
            .map { it.etiqueta },
    )
    val zonas = ZonaEtiquetas()
    var carrilDer = 0
    var carrilIzq = 0
    var carrilLargo = 0
    for (t in d.transiciones) {
        val a = rects[t.de] ?: continue
        val b = rects[t.a] ?: continue
        val na = nivel[t.de] ?: 0
        val nb = nivel[t.a] ?: 0
        when {
            nb < na -> {
                // Canal a la izquierda o derecha según dónde esté el destino;
                // si está centrado se alternan lados para repartir el dibujo.
                val aDerecha = if (kotlin.math.abs(b.cx - centro) < 1f) {
                    carrilDer <= carrilIzq
                } else {
                    b.cx > centro
                }
                val canal = if (aDerecha) {
                    baseDer + carrilDer * paso
                } else {
                    baseIzq - carrilIzq * paso
                }
                if (aDerecha) carrilDer++ else carrilIzq++
                val salida = (filaFondo[na] ?: a.abajo) + 10f
                val entrada = (filaTop[nb] ?: b.y) - 8f
                elementos += Linea(
                    rutaRetorno(a, b, canal, !aDerecha, salida, entrada),
                    punta = Punta.FLECHA,
                )
                t.etiqueta?.takeIf { it.isNotBlank() }?.let {
                    val ancho = anchoTexto(it)
                    val x = if (aDerecha) canal + 8f + ancho / 2f else canal - 8f - ancho / 2f
                    val (ex, ey) = zonas.ubicar(x, (a.cy + b.cy) / 2f, it)
                    elementos += Texto(ex, ey, it, 11.5f, ColorEscena.TENUE, ancla = Ancla.CENTRO, fondo = ColorEscena.CAJA)
                }
            }
            nb - na > 1 -> {
                val canal = baseLarga + carrilLargo * 12f
                carrilLargo++
                val entrada = (filaTop[nb] ?: b.y) - 8f
                val puntos = rutaLarga(a, b, canal, entrada)
                elementos += Linea(puntos, punta = Punta.FLECHA)
                t.etiqueta?.takeIf { it.isNotBlank() }?.let {
                    val (ex, ey) = zonas.ubicar(canal + 8f + anchoTexto(it) / 2f, a.abajo + 38f, it)
                    elementos += Texto(ex, ey, it, 11.5f, ColorEscena.TENUE, ancla = Ancla.CENTRO, fondo = ColorEscena.CAJA)
                }
            }
            else -> {
                val (puntos, punta, tenue) = rutaRect(a, b, Punta.FLECHA, false)
                val etiqueta = t.etiqueta
                val (mx, my) = puntoEtiqueta(puntos, etiqueta)
                val (ex, ey) = etiqueta?.takeIf { it.isNotBlank() }?.let { zonas.ubicar(mx, my, it) } ?: (mx to my)
                elementos += Linea(
                    puntos, punteada = tenue, punta = punta,
                    etiqueta = etiqueta, etiquetaX = ex, etiquetaY = ey,
                )
            }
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

    val minX = rects.values.minOfOrNull { it.x } ?: MARGEN
    val maxX = rects.values.maxOfOrNull { it.derecha } ?: MARGEN
    val centro = (minX + maxX) / 2f
    val filaTop = rects.entries.groupBy { nivel[it.key] ?: 0 }
        .mapValues { (_, es) -> es.minOf { it.value.y } }
    val filaFondo = rects.entries.groupBy { nivel[it.key] ?: 0 }
        .mapValues { (_, es) -> es.maxOf { it.value.abajo } }
    val largas = d.aristas.count { (nivel[it.a] ?: 0) - (nivel[it.de] ?: 0) > 1 }
    val baseLarga = maxX + 10f
    val baseDer = baseLarga + largas * 12f + 18f
    val baseIzq = minX - 30f
    val paso = pasoCarril(
        d.aristas
            .filter { (nivel[it.a] ?: 0) < (nivel[it.de] ?: 0) }
            .map { it.etiqueta },
    )
    val zonas = ZonaEtiquetas()
    var carrilDer = 0
    var carrilIzq = 0
    var carrilLargo = 0
    for (a in d.aristas) {
        val de = rects[a.de] ?: continue
        val hacia = rects[a.a] ?: continue
        val nd = nivel[a.de] ?: 0
        val nh = nivel[a.a] ?: 0
        val punta = if (a.flecha) Punta.FLECHA else Punta.NINGUNA
        when {
            nh < nd -> {
                val aDerecha = if (kotlin.math.abs(hacia.cx - centro) < 1f) {
                    carrilDer <= carrilIzq
                } else {
                    hacia.cx > centro
                }
                val canal = if (aDerecha) baseDer + carrilDer * paso else baseIzq - carrilIzq * paso
                if (aDerecha) carrilDer++ else carrilIzq++
                val salida = (filaFondo[nd] ?: de.abajo) + 10f
                val entrada = (filaTop[nh] ?: hacia.y) - 8f
                elementos += Linea(
                    rutaRetorno(de, hacia, canal, !aDerecha, salida, entrada),
                    punteada = a.punteada,
                    punta = punta,
                )
                a.etiqueta?.takeIf { it.isNotBlank() }?.let {
                    val ancho = anchoTexto(it)
                    val x = if (aDerecha) canal + 8f + ancho / 2f else canal - 8f - ancho / 2f
                    val (ex, ey) = zonas.ubicar(x, (de.cy + hacia.cy) / 2f, it)
                    elementos += Texto(ex, ey, it, 11.5f, ColorEscena.TENUE, ancla = Ancla.CENTRO, fondo = ColorEscena.CAJA)
                }
            }
            nh - nd > 1 -> {
                val canal = baseLarga + carrilLargo * 12f
                carrilLargo++
                val entrada = (filaTop[nh] ?: hacia.y) - 8f
                val puntos = rutaLarga(de, hacia, canal, entrada)
                elementos += Linea(puntos, punteada = a.punteada, punta = punta)
                a.etiqueta?.takeIf { it.isNotBlank() }?.let {
                    val (ex, ey) = zonas.ubicar(canal + 8f + anchoTexto(it) / 2f, de.abajo + 38f, it)
                    elementos += Texto(ex, ey, it, 11.5f, ColorEscena.TENUE, ancla = Ancla.CENTRO, fondo = ColorEscena.CAJA)
                }
            }
            else -> {
                val (puntos, p, tenue) = rutaRect(de, hacia, punta, a.punteada)
                val (mx, my) = puntoEtiqueta(puntos, a.etiqueta)
                val (ex, ey) = a.etiqueta?.takeIf { it.isNotBlank() }?.let { zonas.ubicar(mx, my, it) } ?: (mx to my)
                elementos += Linea(puntos, punteada = tenue, punta = p, etiqueta = a.etiqueta, etiquetaX = ex, etiquetaY = ey)
            }
        }
    }
    val (ancho, alto) = limites(elementos)
    return Escena(ancho, alto, elementos)
}

// ---------------------------------------------------------------------------
// Capas
// ---------------------------------------------------------------------------

/**
 * Nivel por camino más largo sobre el DAG sin aristas de retorno.
 *
 * Iterativo (pila propia y orden topológico): la versión recursiva desbordaba la pila
 * con cadenas de miles de nodos. Visita en el mismo orden, así que las aristas de
 * retorno y los niveles son los mismos que antes.
 */
internal fun niveles(ids: List<String>, padres: List<Pair<String, String>>): Map<String, Int> {
    val hijos = mutableMapOf<String, MutableList<String>>()
    for ((padre, hijo) in padres) {
        if (padre == hijo) continue
        hijos.getOrPut(padre) { mutableListOf() }.add(hijo)
    }
    // DFS: una arista que vuelve a un nodo aún en la pila es de retorno (cierra
    // un ciclo). Se excluye del cálculo de capas; si no, el ciclo haría crecer
    // los niveles sin fin o dejaría valores memoizados a medio calcular.
    val enPila = mutableSetOf<String>()
    val visitado = mutableSetOf<String>()
    val retorno = mutableSetOf<Pair<String, String>>()
    val pila = ArrayDeque<Pair<String, Int>>()   // nodo y próximo hijo a mirar
    for (raiz in ids) {
        if (raiz in visitado) continue
        enPila += raiz
        pila.addLast(raiz to 0)
        while (pila.isNotEmpty()) {
            val (id, k) = pila.removeLast()
            val lista = hijos[id].orEmpty()
            var siguiente = k
            var bajo = false
            while (siguiente < lista.size) {
                val h = lista[siguiente++]
                if (h in enPila) {
                    retorno += id to h
                } else if (h !in visitado) {
                    pila.addLast(id to siguiente)
                    enPila += h
                    pila.addLast(h to 0)
                    bajo = true
                    break
                }
            }
            if (!bajo) {
                enPila -= id
                visitado += id
            }
        }
    }

    // Camino más largo en el DAG que queda, en orden topológico (Kahn): O(V + E).
    val aristas = padres.filter { it !in retorno && it.first != it.second }
    val salientes = mutableMapOf<String, MutableList<String>>()
    val entrantes = mutableMapOf<String, Int>()
    for ((x, y) in aristas) {
        salientes.getOrPut(x) { mutableListOf() }.add(y)
        entrantes.merge(y, 1, Int::plus)
    }
    val capa = mutableMapOf<String, Int>()
    val listos = ArrayDeque<String>()
    (ids + aristas.map { it.first }).distinct().filter { (entrantes[it] ?: 0) == 0 }.forEach { listos.addLast(it) }
    while (listos.isNotEmpty()) {
        val x = listos.removeFirst()
        val nx = capa[x] ?: 0
        for (y in salientes[x].orEmpty()) {
            capa[y] = maxOf(capa[y] ?: 0, nx + 1)
            val resto = entrantes.getValue(y) - 1
            entrantes[y] = resto
            if (resto == 0) listos.addLast(y)
        }
    }
    return ids.associateWith { capa[it] ?: 0 }
}

/**
 * Como [ubicar], pero cada caja se corre hacia la media de sus vecinas de la
 * capa de arriba (las raíces, hacia sus hijas): las flechas bajan casi rectas
 * en vez de cruzar la fila. Se respeta el orden de cada capa y el hueco mínimo.
 */
private fun ubicarAlineado(
    ids: List<String>,
    tamanos: Map<String, Pair<Float, Float>>,
    niveles: Map<String, Int>,
    aristas: List<Pair<String, String>>,
): Map<String, Rect> {
    val base = ubicar(ids, tamanos, niveles).toMutableMap()
    if (base.isEmpty()) return base
    val capas = ids.groupBy { niveles[it] ?: 0 }.toSortedMap().values.toList()
    val arribaDe = mutableMapOf<String, MutableSet<String>>()
    val abajoDe = mutableMapOf<String, MutableSet<String>>()
    for ((x, y) in aristas) {
        if (x == y) continue
        val nx = niveles[x] ?: 0
        val ny = niveles[y] ?: 0
        if (ny == nx + 1) { arribaDe.getOrPut(y) { mutableSetOf() } += x; abajoDe.getOrPut(x) { mutableSetOf() } += y }
        if (nx == ny + 1) { arribaDe.getOrPut(x) { mutableSetOf() } += y; abajoDe.getOrPut(y) { mutableSetOf() } += x }
    }
    fun acomodar(capa: List<String>, deseado: (String) -> Float?) {
        val rects = capa.map { base.getValue(it) }
        val quiere = capa.mapIndexed { i, id -> deseado(id)?.let { it - rects[i].ancho / 2f } ?: rects[i].x }
        // De izquierda a derecha sin pisarse, y después se corre toda la fila
        // para que el desvío promedio respecto de lo deseado quede en cero.
        val xs = FloatArray(capa.size)
        for (i in capa.indices) {
            xs[i] = if (i == 0) quiere[i] else max(quiere[i], xs[i - 1] + rects[i - 1].ancho + HUECO_X)
        }
        val corrimiento = capa.indices.map { quiere[it] - xs[it] }.average().toFloat()
        for (i in capa.indices) base[capa[i]] = rects[i].copy(x = xs[i] + corrimiento)
    }
    for (capa in capas.drop(1)) {
        acomodar(capa) { id -> arribaDe[id]?.map { base.getValue(it).cx }?.average()?.toFloat() }
    }
    for (capa in capas.dropLast(1).reversed()) {
        acomodar(capa) { id ->
            if (arribaDe[id].isNullOrEmpty()) abajoDe[id]?.map { base.getValue(it).cx }?.average()?.toFloat() else null
        }
    }
    val izquierda = base.values.minOf { it.x }
    return base.mapValues { (_, r) -> r.copy(x = r.x - izquierda + MARGEN) }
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

/**
 * La relación vista de arriba hacia abajo: el padre, la interfaz o el todo
 * van arriba; en uso, asociación y enlace, arriba va quien usa.
 */
private fun verticalDe(rel: UmlRelation): Pair<String, String> = when (rel.tipo) {
    RelacionTipo.HERENCIA, RelacionTipo.IMPLEMENTACION,
    RelacionTipo.COMPOSICION, RelacionTipo.AGREGACION -> rel.destino to rel.origen
    RelacionTipo.ASOCIACION, RelacionTipo.DEPENDENCIA, RelacionTipo.ENLACE -> rel.origen to rel.destino
}

/**
 * Orden dentro de cada capa por baricentro: cada caja se acerca a la media de
 * sus vecinas de la capa contigua, con pasadas hacia abajo y hacia arriba.
 * Reduce los cruces entre flechas; a igual posición manda el orden del texto.
 */
internal fun ordenarCapas(
    ids: List<String>,
    nivel: Map<String, Int>,
    aristas: List<Pair<String, String>>,
): List<String> {
    val capas = ids.groupBy { nivel[it] ?: 0 }.toSortedMap().values.map { it.toMutableList() }
    if (capas.size < 2) return ids
    val vecinos = mutableMapOf<String, MutableSet<String>>()
    for ((x, y) in aristas) {
        if (x == y) continue
        vecinos.getOrPut(x) { mutableSetOf() } += y
        vecinos.getOrPut(y) { mutableSetOf() } += x
    }
    fun reordenar(capa: MutableList<String>, referencia: List<String>) {
        val posicion = referencia.withIndex().associate { (i, id) -> id to i.toFloat() }
        val actual = capa.withIndex().associate { (i, id) -> id to i.toFloat() }
        val clave = capa.associateWith { id ->
            val ps = vecinos[id].orEmpty().mapNotNull { posicion[it] }
            if (ps.isEmpty()) null else ps.average().toFloat()
        }
        // Sin vecinas en la capa de referencia, la caja conserva su lugar
        // relativo (se interpola su clave con la posición actual escalada).
        val escala = if (capa.size > 1) (referencia.size - 1).coerceAtLeast(1).toFloat() / (capa.size - 1) else 1f
        val ordenada = capa.sortedWith(compareBy({ clave[it] ?: (actual.getValue(it) * escala) }, { ids.indexOf(it) }))
        capa.clear()
        capa.addAll(ordenada)
    }
    repeat(4) {
        for (i in 1 until capas.size) reordenar(capas[i], capas[i - 1])
        for (i in capas.size - 2 downTo 0) reordenar(capas[i], capas[i + 1])
    }
    return capas.flatten()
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
 * Arista que salta capas: baja, corre por un canal a la derecha de todas las
 * cajas y entra por arriba al destino (por el hueco sobre su fila), sin
 * atravesar cajas intermedias ni las de la propia fila del destino.
 */
private fun rutaLarga(a: Rect, b: Rect, canalX: Float, entradaY: Float): List<Punto> {
    val salida = a.abajo + 26f
    return listOf(
        Punto(a.cx, a.abajo),
        Punto(a.cx, salida),
        Punto(canalX, salida),
        Punto(canalX, entradaY),
        Punto(b.cx, entradaY),
        Punto(b.cx, b.y),
    )
}

/**
 * Arista de retorno: sale por abajo del origen hacia el hueco bajo su fila,
 * corre por un canal propio a un costado (izquierda o derecha según el
 * destino), sube por el hueco sobre la fila del destino y entra por arriba.
 * Así no cruza ninguna caja, solo otras aristas.
 */
private fun rutaRetorno(
    a: Rect,
    b: Rect,
    canalX: Float,
    izquierda: Boolean,
    salidaY: Float,
    entradaY: Float,
): List<Punto> {
    val salidaX = if (izquierda) a.x + 14f else a.derecha - 14f
    val entradaX = if (izquierda) b.x + 16f else b.derecha - 16f
    return listOf(
        Punto(salidaX, a.abajo),
        Punto(salidaX, salidaY),
        Punto(canalX, salidaY),
        Punto(canalX, entradaY),
        Punto(entradaX, entradaY),
        Punto(entradaX, b.y),
    )
}

/**
 * Posición de la etiqueta: sobre el tramo medio de la línea. Si ese tramo es
 * vertical, el texto centrado quedaría atravesado por la flecha, así que se
 * corre a la derecha y se centra verticalmente.
 */
private fun puntoEtiqueta(puntos: List<Punto>, texto: String?): Pair<Float, Float> {
    val a = puntos[puntos.size / 2 - 1]
    val b = puntos[puntos.size / 2]
    val mx = (a.x + b.x) / 2f
    val my = (a.y + b.y) / 2f
    val vertical = texto != null && kotlin.math.abs(a.x - b.x) < 1f
    return if (vertical) (mx + anchoTexto(texto) / 2f + 8f) to (my + 4f) else mx to (my - 5f)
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

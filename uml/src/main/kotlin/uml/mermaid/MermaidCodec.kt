package uml.mermaid

import uml.model.*

/**
 * Parser de Mermaid (subconjunto) para la pantalla UML (P10).
 *
 * Acepta los cuatro tipos que usan los documentos de la organización:
 * `classDiagram`, `sequenceDiagram`, `stateDiagram-v2` y `graph/flowchart`.
 * Es tolerante: las líneas que no entiende se informan como avisos con su
 * número, y sólo la falta de una cabecera válida es un error.
 */

/** Un problema del diagrama, con la línea 1-based. */
data class Problema(val linea: Int, val mensaje: String)

/** Resultado del parseo: el diagrama (si la cabecera fue válida) y problemas. */
data class ResultadoMermaid(
    val diagrama: UmlDiagram?,
    val tipo: UmlKind?,
    val errores: List<Problema> = emptyList(),
    val avisos: List<Problema> = emptyList(),
) {
    val valido: Boolean get() = diagrama != null && errores.isEmpty()
}

/** Tipo de diagrama de una cabecera (`classDiagram`, `flowchart LR`…). */
fun tipoDeCabecera(linea: String): UmlKind? {
    val t = linea.trim()
    return when {
        Regex("""^classDiagram\b""").containsMatchIn(t) -> UmlKind.CLASES
        Regex("""^sequenceDiagram\b""").containsMatchIn(t) -> UmlKind.SECUENCIA
        Regex("""^stateDiagram(-v2)?\b""").containsMatchIn(t) -> UmlKind.ESTADOS
        Regex("""^(flowchart|graph)\b""").containsMatchIn(t) -> UmlKind.FLUJO
        else -> null
    }
}

/** ¿El lenguaje de un bloque de código se puede abrir en UML? */
fun esLenguajeUml(lang: String): Boolean =
    lang.lowercase() in setOf("mermaid", "mmd", "plantuml", "puml", "uml")

/**
 * Extrae el primer diagrama Mermaid de un texto: bloque ```mermaid (o ```mmd)
 * o, si no hay cercas, desde la primera cabecera reconocible hasta el final.
 * Devuelve null si no hay nada reconocible.
 */
fun extraerMermaid(texto: String): String? {
    val cercas = Regex("(?s)```\\s*([\\w+-]*)\\s*\\n(.*?)```")
    for (m in cercas.findAll(texto)) {
        val lang = m.groupValues[1].lowercase()
        val cuerpo = m.groupValues[2].trim()
        val primera = cuerpo.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (lang in setOf("mermaid", "mmd") || tipoDeCabecera(primera) != null) {
            desdePrimeraCabecera(cuerpo)?.let { return it }
        }
    }
    return desdePrimeraCabecera(texto)
}

private fun desdePrimeraCabecera(texto: String): String? {
    val lineas = texto.lines()
    val inicio = lineas.indexOfFirst {
        val t = it.trim()
        t.isNotBlank() && !t.startsWith("%%") && tipoDeCabecera(t) != null
    }
    if (inicio < 0) return null
    return lineas.drop(inicio).joinToString("\n").trim().ifBlank { null }
}

/** Punto de entrada: detecta el tipo por la primera línea y delega. */
fun parsear(texto: String): ResultadoMermaid {
    val lineas = texto.lines()
    val inicio = lineas.indexOfFirst { it.isNotBlank() && !it.trim().startsWith("%%") }
    if (inicio < 0) return ResultadoMermaid(null, null)
    val cabecera = lineas[inicio].trim()
    val tipo = tipoDeCabecera(cabecera)
        ?: return ResultadoMermaid(
            null,
            null,
            errores = listOf(
                Problema(
                    inicio + 1,
                    "La primera línea debe ser `classDiagram`, `sequenceDiagram`, " +
                        "`stateDiagram-v2`, `flowchart` o `graph`.",
                ),
            ),
        )
    return when (tipo) {
        UmlKind.CLASES -> parsearClases(lineas, inicio)
        UmlKind.SECUENCIA -> parsearSecuencia(lineas, inicio)
        UmlKind.ESTADOS -> parsearEstados(lineas, inicio)
        UmlKind.FLUJO -> parsearFlujo(lineas, inicio)
    }
}

// ---------------------------------------------------------------------------
// Clases
// ---------------------------------------------------------------------------

private val CLASE_RE =
    Regex("""^class\s+("([^"]+)"|[\w.]+)(?:~[^~]+~)?(?:\s*\[([^\]]*)])?\s*(\{)?\s*$""")

private val ESTEREOTIPO_SOLO_RE = Regex("""^<<\s*([^>]+?)\s*>>\s*([\w.]+)\s*$""")

/** Relación: izquierda, multIzq, flecha, multDer, derecha, etiqueta. */
private val RELACION_RE = Regex(
    """^\s*([\w.]+)\s*(?:"([^"]*)")?\s*""" +
        """(<\|\.\.|<\|--|\.\.\|>|--\|>|<\.\.|<--|\.\.>|-->|\*--|--\*|o--|--o|\.\.|--)\s*""" +
        """(?:"([^"]*)")?\s*([\w.]+)\s*(?::\s*(.*))?\s*$""",
)

private fun parsearClases(lineas: List<String>, desde: Int): ResultadoMermaid {
    val clases = linkedMapOf<String, UmlClass>()
    val relaciones = mutableListOf<UmlRelation>()
    val errores = mutableListOf<Problema>()
    val avisos = mutableListOf<Problema>()
    var dentroDe: String? = null

    fun crear(id: String, nombre: String = id): UmlClass =
        clases.getOrPut(id) { UmlClass(id = id, nombre = nombre) }

    var i = desde + 1
    while (i < lineas.size) {
        val cruda = lineas[i]
        val t = cruda.trim()
        val numero = i + 1
        i++
        if (t.isEmpty() || t.startsWith("%%")) continue

        if (dentroDe != null) {
            when {
                t == "}" -> dentroDe = null
                t.startsWith("<<") && t.endsWith(">>") -> {
                    val est = t.removeSurrounding("<<", ">>").trim()
                    val id = dentroDe
                    clases[id] = clases.getValue(id).copy(estereotipo = est)
                }
                else -> {
                    val id = dentroDe
                    val c = clases.getValue(id)
                    val esMetodo = t.contains("(") && t.contains(")")
                    clases[id] = if (esMetodo) c.copy(metodos = c.metodos + t)
                    else c.copy(atributos = c.atributos + t)
                }
            }
            continue
        }

        when {
            t.startsWith("class ") -> {
                val m = CLASE_RE.find(t)
                if (m == null) {
                    avisos += Problema(numero, "Declaración de clase no soportada: `$t`.")
                } else {
                    val id = m.groupValues[2].ifBlank { m.groupValues[1] }
                    val etiqueta = m.groupValues[3].trim().trim('"')
                    crear(id, etiqueta.ifBlank { id })
                    if (m.groupValues[4] == "{") dentroDe = id
                }
            }
            t.startsWith("<<") -> {
                val m = ESTEREOTIPO_SOLO_RE.find(t)
                if (m == null) avisos += Problema(numero, "Estereotipo no soportado: `$t`.")
                else {
                    val id = m.groupValues[2]
                    clases[id] = crear(id).copy(estereotipo = m.groupValues[1].trim())
                }
            }
            ignorableClase(t) -> Unit
            else -> {
                val m = RELACION_RE.find(t)
                if (m == null) {
                    avisos += Problema(numero, "Línea no soportada: `$t`.")
                } else {
                    val izq = m.groupValues[1]
                    val multIzq = m.groupValues[2].ifBlank { null }
                    val flecha = m.groupValues[3]
                    val multDer = m.groupValues[4].ifBlank { null }
                    val der = m.groupValues[5]
                    val etiqueta = m.groupValues[6].trim().ifBlank { null }
                    crear(izq)
                    crear(der)
                    relaciones += relacionDe(izq, der, flecha, etiqueta, multIzq, multDer)
                }
            }
        }
    }
    if (dentroDe != null) {
        errores += Problema(lineas.size, "Falta cerrar la clase `$dentroDe` con `}`.")
    }
    return ResultadoMermaid(
        ClassDiagram(clases.values.toList(), relaciones),
        UmlKind.CLASES,
        errores,
        avisos,
    )
}

private fun ignorableClase(t: String): Boolean =
    t.startsWith("direction ") || t.startsWith("note ") ||
        t.startsWith("classDef ") || t.startsWith("class ") && t.contains(":::") ||
        t.startsWith("style ") || t.startsWith("linkStyle ") ||
        t.startsWith("click ") || t.startsWith("cssClass ") ||
        t.startsWith("namespace ") || t == "}" || t.startsWith("accTitle") ||
        t.startsWith("accDescr")

private fun relacionDe(
    izq: String,
    der: String,
    flecha: String,
    etiqueta: String?,
    multIzq: String?,
    multDer: String?,
): UmlRelation {
    val (origen, destino, tipo) = when (flecha) {
        "<|--" -> Triple(der, izq, RelacionTipo.HERENCIA)
        "--|>" -> Triple(izq, der, RelacionTipo.HERENCIA)
        "<|.." -> Triple(der, izq, RelacionTipo.IMPLEMENTACION)
        "..|>" -> Triple(izq, der, RelacionTipo.IMPLEMENTACION)
        "*--" -> Triple(der, izq, RelacionTipo.COMPOSICION)
        "--*" -> Triple(izq, der, RelacionTipo.COMPOSICION)
        "o--" -> Triple(der, izq, RelacionTipo.AGREGACION)
        "--o" -> Triple(izq, der, RelacionTipo.AGREGACION)
        "-->" -> Triple(izq, der, RelacionTipo.ASOCIACION)
        "<--" -> Triple(der, izq, RelacionTipo.ASOCIACION)
        "..>" -> Triple(izq, der, RelacionTipo.DEPENDENCIA)
        "<.." -> Triple(der, izq, RelacionTipo.DEPENDENCIA)
        else -> Triple(izq, der, RelacionTipo.ENLACE)
    }
    return UmlRelation(
        origen = origen,
        destino = destino,
        tipo = tipo,
        etiqueta = etiqueta,
        multOrigen = if (origen == izq) multIzq else multDer,
        multDestino = if (destino == der) multDer else multIzq,
    )
}

// ---------------------------------------------------------------------------
// Secuencia
// ---------------------------------------------------------------------------

private val PARTICIPANTE_RE =
    Regex("""^(participant|actor)\s+(\S+)(?:\s+as\s+(.+))?$""", RegexOption.IGNORE_CASE)

private val MENSAJE_RE = Regex(
    """^\s*("?[\w.]+"?)\s*(-->>|->>|--x|-x|--\)|-\)|-->|->)\s*([+-]?)\s*("?[\w.]+"?)\s*:\s*(.*)$""",
)

private val NOTA_RE = Regex(
    """^note\s+(over|left of|right of)\s+([\w.,\s]+?)\s*:\s*(.*)$""",
    RegexOption.IGNORE_CASE,
)

private class MarcoAbierto(
    val tipo: MarcoTipo,
    val etiqueta: String,
    val desde: Int,
    val ramas: MutableList<RamaMarco> = mutableListOf(),
)

private fun parsearSecuencia(lineas: List<String>, desde: Int): ResultadoMermaid {
    val participantes = linkedMapOf<String, Participante>()
    val mensajes = mutableListOf<MensajeSecuencia>()
    val notas = mutableListOf<NotaSecuencia>()
    val pila = ArrayDeque<MarcoAbierto>()
    val marcos = mutableListOf<MarcoSecuencia>()
    val avisos = mutableListOf<Problema>()

    fun asegurar(id: String): String {
        if (id !in participantes) participantes[id] = Participante(id = id, nombre = id)
        return id
    }

    var i = desde + 1
    while (i < lineas.size) {
        val t = lineas[i].trim()
        val numero = i + 1
        i++
        if (t.isEmpty() || t.startsWith("%%")) continue

        val participante = PARTICIPANTE_RE.find(t)
        val mensaje = MENSAJE_RE.find(t)
        val nota = NOTA_RE.find(t)
        when {
            participante != null -> {
                val actor = participante.groupValues[1].equals("actor", true)
                val id = participante.groupValues[2].trim('"')
                val alias = participante.groupValues[3].trim().trim('"').ifBlank { id }
                participantes[id] = Participante(id, alias, actor)
            }
            mensaje != null && !t.startsWith("note", true) -> {
                val de = asegurar(mensaje.groupValues[1].trim('"'))
                val a = asegurar(mensaje.groupValues[4].trim('"'))
                val flecha = mensaje.groupValues[2]
                mensajes += MensajeSecuencia(
                    de = de,
                    a = a,
                    texto = mensaje.groupValues[5].trim(),
                    punteada = flecha.startsWith("--"),
                    activacion = mensaje.groupValues[3].isNotEmpty(),
                )
            }
            nota != null -> {
                val lado = when (nota.groupValues[1].lowercase()) {
                    "left of" -> LadoNota.IZQUIERDA
                    "right of" -> LadoNota.DERECHA
                    else -> LadoNota.CENTRO
                }
                val sobre = nota.groupValues[2].split(',')
                    .map { asegurar(it.trim().trim('"')) }
                    .filter { it.isNotBlank() }
                notas += NotaSecuencia(sobre, nota.groupValues[3].trim(), mensajes.size, lado)
            }
            else -> {
                val marco = Regex(
                    """^(alt|opt|loop|par|critical|break|rect)\b\s*(.*)$""",
                    RegexOption.IGNORE_CASE,
                ).find(t)
                when {
                    marco != null -> pila.addLast(
                        MarcoAbierto(
                            tipo = tipoDeMarco(marco.groupValues[1]),
                            etiqueta = marco.groupValues[2].trim(),
                            desde = mensajes.size,
                        ),
                    )
                    t.lowercase().startsWith("else") -> {
                        val actual = pila.lastOrNull()
                        if (actual == null) avisos += Problema(numero, "`else` sin marco abierto.")
                        else actual.ramas += RamaMarco(
                            mensajes.size,
                            t.removePrefix("else").trim().removePrefix("[").removeSuffix("]"),
                        )
                    }
                    t.equals("end", true) -> {
                        val actual = pila.removeLastOrNull()
                        if (actual == null) avisos += Problema(numero, "`end` sin marco abierto.")
                        else marcos += MarcoSecuencia(
                            actual.tipo,
                            actual.etiqueta,
                            actual.desde,
                            mensajes.size - 1,
                            actual.ramas.toList(),
                        )
                    }
                    ignorableSecuencia(t) -> Unit
                    else -> avisos += Problema(numero, "Línea no soportada: `$t`.")
                }
            }
        }
    }
    while (pila.isNotEmpty()) {
        val actual = pila.removeLast()
        marcos += MarcoSecuencia(actual.tipo, actual.etiqueta, actual.desde, mensajes.size - 1, actual.ramas.toList())
    }
    return ResultadoMermaid(
        SequenceDiagram(participantes.values.toList(), mensajes, marcos, notas),
        UmlKind.SECUENCIA,
        emptyList(),
        avisos,
    )
}

private fun tipoDeMarco(nombre: String): MarcoTipo = when (nombre.lowercase()) {
    "alt" -> MarcoTipo.ALT
    "opt" -> MarcoTipo.OPT
    "loop" -> MarcoTipo.LOOP
    "par" -> MarcoTipo.PAR
    "critical" -> MarcoTipo.CRITICO
    "break" -> MarcoTipo.ROTURA
    else -> MarcoTipo.RECT
}

private fun ignorableSecuencia(t: String): Boolean =
    t.startsWith("autonumber") || t.startsWith("title ") ||
        t.startsWith("box", true) || t.startsWith("end box", true) ||
        t.startsWith("activate ") || t.startsWith("deactivate ") ||
        t.startsWith("destroy ") || t.startsWith("link ") ||
        t.startsWith("links ") || t.startsWith("accTitle") || t.startsWith("accDescr")

// ---------------------------------------------------------------------------
// Estados
// ---------------------------------------------------------------------------

private val ESTADO_DEF_RE = Regex("""^state\s+("([^"]+)"\s+as\s+)?([\w.]+)\s*(\{)?\s*$""")
private val TRANSICION_RE = Regex("""^\s*(\[\*]|[\w.]+)\s*-->\s*(\[\*]|[\w.]+)\s*(?::\s*(.*))?$""")

private fun parsearEstados(lineas: List<String>, desde: Int): ResultadoMermaid {
    val estados = linkedMapOf<String, Estado>()
    val transiciones = mutableListOf<Transicion>()
    val avisos = mutableListOf<Problema>()

    fun asegurar(id: String): String {
        if (id == "[*]") return id
        if (id !in estados) estados[id] = Estado(id, id)
        return id
    }

    var i = desde + 1
    while (i < lineas.size) {
        val t = lineas[i].trim()
        val numero = i + 1
        i++
        if (t.isEmpty() || t.startsWith("%%")) continue
        when {
            t.startsWith("state ") -> {
                val m = ESTADO_DEF_RE.find(t)
                if (m == null) avisos += Problema(numero, "Estado no soportado: `$t`.")
                else {
                    val id = m.groupValues[3]
                    val etiqueta = m.groupValues[2].ifBlank { id }
                    estados[id] = Estado(id, etiqueta)
                }
            }
            t == "}" || t.startsWith("direction ") || t.startsWith("note ") ||
                t.startsWith("classDef ") || t.startsWith("class ") ||
                t.startsWith("style ") || t.startsWith("accTitle") || t.startsWith("accDescr") -> Unit
            else -> {
                val m = TRANSICION_RE.find(t)
                if (m == null) {
                    avisos += Problema(numero, "Línea no soportada: `$t`.")
                } else {
                    val de = asegurar(m.groupValues[1])
                    val a = asegurar(m.groupValues[2])
                    val etiqueta = m.groupValues[3].trim().ifBlank { null }
                    transiciones += Transicion(de, a, etiqueta)
                }
            }
        }
    }

    // Nodos pseudo para inicio y fin: un único nodo de cada uno, reutilizado.
    val finales = estados.values.toMutableList()
    fun pseudo(tipo: EstadoTipo): String {
        val id = when (tipo) {
            EstadoTipo.INICIO -> "__inicio"
            EstadoTipo.FIN -> "__fin"
            else -> return ""
        }
        if (finales.none { it.id == id }) {
            finales += Estado(id, if (tipo == EstadoTipo.INICIO) "inicio" else "fin", tipo)
        }
        return id
    }
    val normalizadas = transiciones.map { tr ->
        var de = tr.de
        var a = tr.a
        if (de == "[*]") de = pseudo(EstadoTipo.INICIO)
        if (a == "[*]") a = pseudo(EstadoTipo.FIN)
        Transicion(de, a, tr.etiqueta)
    }
    return ResultadoMermaid(
        StateDiagram(finales.toList(), normalizadas),
        UmlKind.ESTADOS,
        emptyList(),
        avisos,
    )
}

// ---------------------------------------------------------------------------
// Flujo / arquitectura
// ---------------------------------------------------------------------------

private val NODO_RE = Regex(
    """^([\w.]+)\s*(\(\(.*\)\)|\[\(.*\)\]|\[\[.*\]\]|\{\{.*\}\}|\[.*]|\(.*\)|\{.*\})?$""",
)

private val ETIQUETA_FLECHA_RE = Regex("""--\s+([^-|>]+?)\s+-->""", RegexOption.IGNORE_CASE)
private val ETIQUETA_PUNTEADA_RE = Regex("""-\.\s+([^.|>]+?)\s+\.->""", RegexOption.IGNORE_CASE)
private val ETIQUETA_GRUESA_RE = Regex("""==\s+([^=|>]+?)\s+==>""", RegexOption.IGNORE_CASE)

private val FLECHA_RE = Regex("""\s*(-->|---|==>|-\.->|===)\s*""")

private fun parsearFlujo(lineas: List<String>, desde: Int): ResultadoMermaid {
    val nodos = linkedMapOf<String, NodoFlujo>()
    val aristas = mutableListOf<AristaFlujo>()
    val avisos = mutableListOf<Problema>()
    val cabecera = lineas[desde]
    val direccion = if (Regex("""\b(LR|RL)\b""").containsMatchIn(cabecera)) {
        DireccionFlujo.IZQUIERDA_DERECHA
    } else {
        DireccionFlujo.ARRIBA_ABAJO
    }

    fun nodoDe(token: String): String? {
        val t = token.trim()
        if (t.isEmpty()) return null
        val m = NODO_RE.find(t) ?: return null
        val id = m.groupValues[1]
        val formaTexto = m.groupValues[2]
        if (formaTexto.isNotEmpty()) {
            val (forma, etiqueta) = formaDe(formaTexto)
            nodos[id] = NodoFlujo(id, etiqueta.ifBlank { id }, forma)
        } else {
            nodos.putIfAbsent(id, NodoFlujo(id, id))
        }
        return id
    }

    var i = desde + 1
    while (i < lineas.size) {
        val t = lineas[i].trim()
        val numero = i + 1
        i++
        if (t.isEmpty() || t.startsWith("%%")) continue
        when {
            t.startsWith("subgraph", true) || t == "end" ||
                t.startsWith("style ") || t.startsWith("classDef ") ||
                t.startsWith("class ") || t.startsWith("linkStyle ") ||
                t.startsWith("click ") || t.startsWith("direction ") ||
                t.startsWith("accTitle") || t.startsWith("accDescr") -> Unit
            !FLECHA_RE.containsMatchIn(t) -> {
                if (nodoDe(t) == null) avisos += Problema(numero, "Línea no soportada: `$t`.")
            }
            else -> {
                val normalizada = normalizarEtiquetas(t)
                val cortes = FLECHA_RE.findAll(normalizada).toList()
                if (cortes.isEmpty()) {
                    avisos += Problema(numero, "Flecha no soportada: `$t`.")
                    continue
                }
                val tramos = mutableListOf<String>()
                val flechas = mutableListOf<String>()
                var corte = 0
                for (m in cortes) {
                    tramos += normalizada.substring(corte, m.range.first)
                    flechas += m.value.trim()
                    corte = m.range.last + 1
                }
                tramos += normalizada.substring(corte)

                var anterior: List<String>? = null
                var etiquetaPendiente: String? = null
                var punteadaPendiente = false
                var flechaPendiente = true
                for (indice in tramos.indices) {
                    if (indice > 0) {
                        val flecha = flechas[indice - 1]
                        punteadaPendiente = flecha.contains('.')
                        flechaPendiente = flecha != "---"
                    }
                    var texto = tramos[indice].trim()
                    var etiqueta = etiquetaPendiente
                    etiquetaPendiente = null
                    val etiquetaInicial = Regex("""^\|([^|]*)\|\s*""").find(texto)
                    if (etiquetaInicial != null) {
                        etiqueta = etiquetaInicial.groupValues[1].trim().ifBlank { null }
                        texto = texto.substring(etiquetaInicial.value.length).trim()
                    }
                    val etiquetaFinal = Regex("""\s*\|([^|]*)\|$""").find(texto)
                    if (etiquetaFinal != null) {
                        etiquetaPendiente = etiquetaFinal.groupValues[1].trim().ifBlank { null }
                        texto = texto.substring(0, etiquetaFinal.range.first).trim()
                    }
                    val ids = texto.split('&').mapNotNull { nodoDe(it) }
                    if (ids.isEmpty()) {
                        avisos += Problema(numero, "Nodo no soportado: `$texto`.")
                    }
                    if (anterior != null && ids.isNotEmpty()) {
                        for (de in anterior) for (a in ids) {
                            if (de == a) continue
                            aristas += AristaFlujo(de, a, etiqueta, punteadaPendiente, flechaPendiente)
                        }
                    }
                    anterior = ids.ifEmpty { null }
                }
            }
        }
    }
    return ResultadoMermaid(
        FlowDiagram(nodos.values.toList(), aristas, direccion),
        UmlKind.FLUJO,
        emptyList(),
        avisos,
    )
}

/** `-- texto -->` / `-. texto .->` / `== texto ==>` a la forma `-->|texto|`. */
private fun normalizarEtiquetas(linea: String): String {
    var s = linea
    ETIQUETA_FLECHA_RE.find(s)?.let { s = s.replaceRange(it.range, "-->|${it.groupValues[1].trim()}|") }
    ETIQUETA_PUNTEADA_RE.find(s)?.let { s = s.replaceRange(it.range, "-.->|${it.groupValues[1].trim()}|") }
    ETIQUETA_GRUESA_RE.find(s)?.let { s = s.replaceRange(it.range, "==>|${it.groupValues[1].trim()}|") }
    return s
}

private fun formaDe(texto: String): Pair<FormaNodo, String> {
    val etiqueta = when {
        texto.startsWith("((") -> texto.removePrefix("((").removeSuffix("))")
        texto.startsWith("[(") -> texto.removePrefix("[(").removeSuffix(")]")
        texto.startsWith("[[") -> texto.removePrefix("[[").removeSuffix("]]")
        texto.startsWith("{{") -> texto.removePrefix("{{").removeSuffix("}}")
        texto.startsWith("[") -> texto.removePrefix("[").removeSuffix("]")
        texto.startsWith("(") -> texto.removePrefix("(").removeSuffix(")")
        texto.startsWith("{") -> texto.removePrefix("{").removeSuffix("}")
        else -> texto
    }
    val forma = when {
        texto.startsWith("((") -> FormaNodo.CIRCULO
        texto.startsWith("[(") -> FormaNodo.CILINDRO
        texto.startsWith("[[") -> FormaNodo.SUBRUTINA
        texto.startsWith("{{") -> FormaNodo.HEXAGONO
        texto.startsWith("[") -> FormaNodo.RECTANGULO
        texto.startsWith("(") -> FormaNodo.REDONDEADO
        texto.startsWith("{") -> FormaNodo.ROMBO
        else -> FormaNodo.RECTANGULO
    }
    val limpia = etiqueta.trim().trim('"').replace("<br/>", "\n").replace("<br>", "\n")
    return forma to limpia
}

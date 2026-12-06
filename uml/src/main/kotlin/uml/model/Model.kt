package uml.model

/**
 * Tipos de diagrama que entiende la pantalla UML (P10).
 *
 * Son los cuatro que ya usan los documentos de la organización en Mermaid:
 * clases, secuencia, estados y arquitectura/flujo.
 */
enum class UmlKind(
    val etiqueta: String,
    val cabecera: String,
    val ayuda: String,
) {
    CLASES("Clases", "classDiagram", "Clases, atributos, métodos y relaciones."),
    SECUENCIA("Secuencia", "sequenceDiagram", "Participantes y mensajes en el tiempo."),
    ESTADOS("Estados", "stateDiagram-v2", "Estados y transiciones."),
    FLUJO("Arquitectura", "flowchart TD", "Módulos, componentes y flujos."),
}

/** Un diagrama ya parseado. */
sealed interface UmlDiagram {
    val kind: UmlKind
}

// ---------------------------------------------------------------------------
// Clases
// ---------------------------------------------------------------------------

data class UmlClass(
    /** Identificador que usan las relaciones. */
    val id: String,
    /** Texto visible; por defecto el mismo id. */
    val nombre: String = id,
    val estereotipo: String? = null,
    val atributos: List<String> = emptyList(),
    val metodos: List<String> = emptyList(),
) {
    /** ¿Tiene algo debajo del título? (para no dibujar separadores vacíos) */
    val tieneCuerpo: Boolean get() = atributos.isNotEmpty() || metodos.isNotEmpty()
}

/** Tipo de relación, con la punta definida por el estándar UML. */
enum class RelacionTipo {
    HERENCIA,
    IMPLEMENTACION,
    COMPOSICION,
    AGREGACION,
    ASOCIACION,
    DEPENDENCIA,
    ENLACE,
}

/**
 * Relación entre dos clases.
 *
 * [origen] es la cola y [destino] la punta (donde va la flecha o el rombo).
 * Las multiplicidades se guardan por lado textual para ubicarlas junto a su
 * clase, sin importar la dirección de la flecha.
 */
data class UmlRelation(
    val origen: String,
    val destino: String,
    val tipo: RelacionTipo,
    val etiqueta: String? = null,
    val multOrigen: String? = null,
    val multDestino: String? = null,
)

data class ClassDiagram(
    val clases: List<UmlClass>,
    val relaciones: List<UmlRelation>,
) : UmlDiagram {
    override val kind: UmlKind get() = UmlKind.CLASES
}

// ---------------------------------------------------------------------------
// Secuencia
// ---------------------------------------------------------------------------

data class Participante(
    val id: String,
    val nombre: String,
    val actor: Boolean = false,
)

data class MensajeSecuencia(
    val de: String,
    val a: String,
    val texto: String,
    val punteada: Boolean = false,
    val activacion: Boolean = false,
)

enum class MarcoTipo { ALT, OPT, LOOP, PAR, CRITICO, ROTURA, RECT }

data class MarcoSecuencia(
    val tipo: MarcoTipo,
    val etiqueta: String,
    /** Índice del primer mensaje del marco (inclusive). */
    val desde: Int,
    /** Índice del último mensaje del marco (inclusive, -1 si vacío). */
    val hasta: Int,
    /** Etiquetas de las ramas `else` (en orden, con su índice de mensaje). */
    val ramas: List<RamaMarco> = emptyList(),
)

data class RamaMarco(val indice: Int, val etiqueta: String)

enum class LadoNota { IZQUIERDA, DERECHA, CENTRO }

data class NotaSecuencia(
    val sobre: List<String>,
    val texto: String,
    /** Índice del mensaje junto al que se dibuja. */
    val indice: Int,
    val lado: LadoNota = LadoNota.CENTRO,
)

data class SequenceDiagram(
    val participantes: List<Participante>,
    val mensajes: List<MensajeSecuencia>,
    val marcos: List<MarcoSecuencia> = emptyList(),
    val notas: List<NotaSecuencia> = emptyList(),
) : UmlDiagram {
    override val kind: UmlKind get() = UmlKind.SECUENCIA
}

// ---------------------------------------------------------------------------
// Estados
// ---------------------------------------------------------------------------

enum class EstadoTipo { NORMAL, INICIO, FIN, ELECCION }

data class Estado(
    val id: String,
    val etiqueta: String,
    val tipo: EstadoTipo = EstadoTipo.NORMAL,
)

data class Transicion(val de: String, val a: String, val etiqueta: String? = null)

data class StateDiagram(
    val estados: List<Estado>,
    val transiciones: List<Transicion>,
) : UmlDiagram {
    override val kind: UmlKind get() = UmlKind.ESTADOS
}

// ---------------------------------------------------------------------------
// Flujo / arquitectura
// ---------------------------------------------------------------------------

enum class FormaNodo { RECTANGULO, REDONDEADO, ESTADIO, CIRCULO, ROMBO, HEXAGONO, CILINDRO, SUBRUTINA }

data class NodoFlujo(
    val id: String,
    val etiqueta: String,
    val forma: FormaNodo = FormaNodo.RECTANGULO,
)

data class AristaFlujo(
    val de: String,
    val a: String,
    val etiqueta: String? = null,
    val punteada: Boolean = false,
    val flecha: Boolean = true,
)

enum class DireccionFlujo { ARRIBA_ABAJO, IZQUIERDA_DERECHA }

data class FlowDiagram(
    val nodos: List<NodoFlujo>,
    val aristas: List<AristaFlujo>,
    val direccion: DireccionFlujo = DireccionFlujo.ARRIBA_ABAJO,
) : UmlDiagram {
    override val kind: UmlKind get() = UmlKind.FLUJO
}

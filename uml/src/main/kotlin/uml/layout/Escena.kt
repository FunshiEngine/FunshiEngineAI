package uml.layout

/**
 * Escena de un diagrama: primitivas en coordenadas absolutas.
 *
 * Es independiente de Compose y de cualquier tema: los colores son tokens
 * semánticos que la UI (tema claro/oscuro) o el exportador (paleta clara)
 * resuelven. Así la vista previa y el PNG/SVG salen de la misma geometría.
 */

/** Token de color que resuelve cada superficie. */
enum class ColorEscena {
    TEXTO,
    TITULO,
    TENUE,
    BORDE,
    CAJA,
    CABECERA,
    ACENTO,
    NOTA,
    MARCO,
    LINEA_VIDA,
    ARISTA,
}

/** Punta de una arista. */
enum class Punta { NINGUNA, FLECHA, TRIANGULO, ROMBO, ROMBO_HUECO }

/** Alineación horizontal de un texto respecto de su x. */
enum class Ancla { IZQUIERDA, CENTRO, DERECHA }

/** Forma de una caja. */
enum class FormaCaja { RECTANGULO, REDONDEADO, ELIPSE, ROMBO, HEXAGONO }

data class Punto(val x: Float, val y: Float)

sealed interface ElementoEscena

data class Caja(
    val x: Float,
    val y: Float,
    val ancho: Float,
    val alto: Float,
    val forma: FormaCaja = FormaCaja.REDONDEADO,
    val radio: Float = 8f,
    val relleno: ColorEscena = ColorEscena.CAJA,
    val borde: ColorEscena = ColorEscena.BORDE,
    val punteado: Boolean = false,
    /** Líneas del encabezado (se dibujan en la banda superior). */
    val titulo: List<String> = emptyList(),
    val colorTitulo: ColorEscena = ColorEscena.TITULO,
    /** Si hay banda de encabezado con relleno distinto. */
    val conCabecera: Boolean = false,
    /** Líneas del cuerpo (debajo del encabezado). */
    val cuerpo: List<String> = emptyList(),
    val centrarCuerpo: Boolean = false,
) : ElementoEscena

data class Texto(
    val x: Float,
    val y: Float,
    val texto: String,
    val tamano: Float = 13f,
    val color: ColorEscena = ColorEscena.TEXTO,
    val negrita: Boolean = false,
    val ancla: Ancla = Ancla.IZQUIERDA,
    /** Si no es null, se pinta un fondo de ese color para que las aristas no corten el texto. */
    val fondo: ColorEscena? = null,
) : ElementoEscena

data class Linea(
    val puntos: List<Punto>,
    val punteada: Boolean = false,
    val color: ColorEscena = ColorEscena.ARISTA,
    val punta: Punta = Punta.NINGUNA,
    val etiqueta: String? = null,
    val etiquetaX: Float = 0f,
    val etiquetaY: Float = 0f,
) : ElementoEscena

/** Marco de secuencia (`alt`, `loop`…), con su etiqueta en la pestaña. */
data class Marco(
    val x: Float,
    val y: Float,
    val ancho: Float,
    val alto: Float,
    val etiqueta: String,
) : ElementoEscena

/** Nota amarilla de un diagrama de secuencia. */
data class Nota(
    val x: Float,
    val y: Float,
    val ancho: Float,
    val alto: Float,
    val lineas: List<String>,
) : ElementoEscena

/** Línea de vida (punteada) de un participante. */
data class LineaVida(val x: Float, val desdeY: Float, val hastaY: Float) : ElementoEscena

data class Escena(
    val ancho: Float,
    val alto: Float,
    val elementos: List<ElementoEscena>,
)

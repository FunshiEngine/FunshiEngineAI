package app.chat

import app.core.GatitoAnimo
import app.core.VozFase

/**
 * Ánimo del gatito (P7): reglas locales y deterministas.
 *
 * No hay modelo de emociones ni red: alcanza con la fase, la pregunta del
 * usuario y el tono del texto (signos y léxico) para que la carita acompañe
 * la conversación. La voz no cambia: el TTS local no acepta emoción.
 */
internal fun animoDe(
    fase: VozFase,
    textoUsuario: String,
    textoRespuesta: String,
): GatitoAnimo {
    if (fase == VozFase.ERROR) return GatitoAnimo.TRISTE
    if (fase == VozFase.INACTIVA) return GatitoAnimo.NEUTRA
    val usuario = textoUsuario.trim()
    val respuesta = textoRespuesta.trim()
    if (esPregunta(usuario)) return GatitoAnimo.CURIOSA
    if (esDisculpa(respuesta)) return GatitoAnimo.TRISTE
    if (esAlegre(respuesta) || esAlegre(usuario)) return GatitoAnimo.FELIZ
    if (fase == VozFase.PENSANDO) return GatitoAnimo.PENSATIVA
    return GatitoAnimo.NEUTRA
}

/**
 * Impide que el ánimo parpadee entre turnos: un cambio sólo se aplica si el
 * actual lleva al menos [minimoMs] (o si no hay cambio).
 */
internal fun animoConHisteresis(
    actual: GatitoAnimo,
    nuevo: GatitoAnimo,
    desdeMs: Long,
    ahoraMs: Long,
    minimoMs: Long = HISTERESIS_MS,
): GatitoAnimo {
    if (nuevo == actual) return actual
    if (ahoraMs - desdeMs < minimoMs) return actual
    return nuevo
}

/** Tiempo mínimo que un ánimo permanece a la vista (ms). */
internal const val HISTERESIS_MS = 2_500L

private val INTERROGATIVOS = listOf(
    "qué", "que", "cómo", "como", "cuál", "cual", "cuándo", "cuando",
    "dónde", "donde", "quién", "quien", "por qué", "por que", "para qué",
    "puedes", "podés", "podrías", "podrias", "sabés", "sabes",
    "hay", "tenés", "tienes",
)

private val ALEGRES = listOf(
    "genial", "gracias", "excelente", "perfecto", "buenísimo", "buenisimo",
    "me alegra", "feliz", "encantado", "funciona", "funcionó", "funciono",
    "de acuerdo", "claro que sí", "claro que si", "vale", "buenas noticias",
)

private val DISCULPAS = listOf(
    "lo siento", "disculp", "no puedo", "no pude", "no podré", "no podre",
    "error", "falló", "fallo", "lamentablemente", "no encontré", "no encontre",
    "no tengo", "no está disponible", "no esta disponible", "problema",
    "no se pudo", "no logré", "no logre",
)

private fun esPregunta(texto: String): Boolean {
    if (texto.isEmpty()) return false
    if (texto.contains('?')) return true
    val inicio = texto.lowercase().trimStart('¿', '¡', ' ')
    return INTERROGATIVOS.any { inicio.startsWith("$it ") || inicio == it }
}

private fun esAlegre(texto: String): Boolean {
    if (texto.isEmpty()) return false
    val bajo = texto.lowercase()
    return bajo.contains('!') || ALEGRES.any { bajo.contains(it) }
}

private fun esDisculpa(texto: String): Boolean {
    if (texto.isEmpty()) return false
    val bajo = texto.lowercase()
    return DISCULPAS.any { bajo.contains(it) }
}

package voice.audio

/**
 * Fuente opcional de **nivel de audio** (RMS normalizado 0..1 del último
 * bloque leído o escrito).
 *
 * Es opcional a propósito: los dobles de test y las implementaciones que no
 * expongan amplitud no la implementan, y quien pinta el avatar cae en una
 * animación procedural.
 */
interface AudioLevelSource {
    /** Última amplitud conocida (0 = silencio, 1 = máximo). */
    fun nivel(): Float
}

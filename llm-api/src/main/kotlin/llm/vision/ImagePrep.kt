package llm.vision

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Prepara imágenes para mandarlas a un modelo con visión (P4, port de
 * LATextAI): las escala a un lado máximo y las recomprime en JPEG hasta que
 * entren en el límite del proveedor (NVIDIA, por ejemplo, rechaza data URLs
 * grandes). Siempre devuelve JPEG RGB, así cualquier proveedor lo acepta.
 */
object ImagePrep {

    /** Lado máximo por defecto: suficiente para leer texto de una captura. */
    const val LADO_MAXIMO = 1600

    /** Tope por defecto cuando el proveedor no declara uno (≈ 4 MB). */
    const val BYTES_MAXIMOS = 4_000_000

    /** Extensiones que se pueden adjuntar (lo que lee ImageIO sin plugins). */
    val EXTENSIONES = setOf("png", "jpg", "jpeg", "bmp", "gif")

    /**
     * Decodifica [bytes] y devuelve un JPEG de lado ≤ [ladoMaximo] y tamaño
     * ≤ [bytesMaximos] (baja calidad y después resolución hasta lograrlo).
     *
     * @throws IllegalArgumentException si no es una imagen que se pueda leer.
     */
    fun preparar(bytes: ByteArray, ladoMaximo: Int = LADO_MAXIMO, bytesMaximos: Int = BYTES_MAXIMOS): ByteArray {
        val img = leer(bytes)
        var lado = minOf(ladoMaximo, max(img.width, img.height))
        while (true) {
            val escalada = escalar(img, lado)
            for (calidad in listOf(0.9f, 0.8f, 0.7f, 0.6f, 0.5f, 0.4f)) {
                val jpg = jpeg(escalada, calidad)
                if (jpg.size <= bytesMaximos) return jpg
            }
            if (lado <= 64) return jpeg(escalada, 0.3f)
            lado = (lado * 0.75).roundToInt()
        }
    }

    /** Gira 90° en sentido horario (para fotos que llegaron acostadas). */
    fun rotar90(jpg: ByteArray): ByteArray {
        val img = leer(jpg)
        val out = BufferedImage(img.height, img.width, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.translate(img.height, 0)
        g.rotate(Math.PI / 2)
        g.drawImage(img, 0, 0, null)
        g.dispose()
        return jpeg(out, 0.9f)
    }

    /** `data:image/jpeg;base64,…` para el campo `image_url.url`. */
    fun dataUrl(jpg: ByteArray): String = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(jpg)

    /** Ancho y alto de una imagen codificada (para la UI y los tests). */
    fun dimensiones(bytes: ByteArray): Pair<Int, Int> = leer(bytes).let { it.width to it.height }

    private fun leer(bytes: ByteArray): BufferedImage =
        ImageIO.read(ByteArrayInputStream(bytes))
            ?: throw IllegalArgumentException("No es una imagen que se pueda leer (formatos: ${EXTENSIONES.joinToString()}).")

    /** Copia en RGB (sin alfa: JPEG no lo admite) con el lado mayor = [lado]. */
    private fun escalar(img: BufferedImage, lado: Int): BufferedImage {
        val f = lado.toDouble() / max(img.width, img.height)
        val w = if (f >= 1.0) img.width else max(1, (img.width * f).roundToInt())
        val h = if (f >= 1.0) img.height else max(1, (img.height * f).roundToInt())
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        // Fondo blanco: las transparencias de un PNG no quedan negras.
        g.color = java.awt.Color.WHITE
        g.fillRect(0, 0, w, h)
        g.drawImage(img, 0, 0, w, h, null)
        g.dispose()
        return out
    }

    private fun jpeg(img: BufferedImage, calidad: Float): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val out = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(out).use { ios ->
            writer.output = ios
            val p = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = calidad
            }
            writer.write(null, IIOImage(img, null, null), p)
        }
        writer.dispose()
        return out.toByteArray()
    }
}

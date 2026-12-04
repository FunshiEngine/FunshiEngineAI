package llm.vision

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Random
import javax.imageio.ImageIO
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ImagePrepTest {

    /** PNG de [w]x[h] con ruido (comprime mal: sirve para probar el tope de bytes). */
    private fun png(w: Int, h: Int, alfa: Boolean = false): ByteArray {
        val img = BufferedImage(w, h, if (alfa) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
        val r = Random(7)
        for (y in 0 until h) for (x in 0 until w) img.setRGB(x, y, r.nextInt() or (if (alfa) 0 else 0xFF shl 24))
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun esJpeg(b: ByteArray) = b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()

    @Test
    fun `una imagen grande se escala al lado maximo y sale en JPEG`() {
        val out = ImagePrep.preparar(png(3200, 1600))
        assertTrue(esJpeg(out))
        assertEquals(1600 to 800, ImagePrep.dimensiones(out))
    }

    @Test
    fun `una imagen chica no se agranda`() {
        assertEquals(300 to 200, ImagePrep.dimensiones(ImagePrep.preparar(png(300, 200))))
    }

    @Test
    fun `respeta el tope de bytes del proveedor bajando calidad y resolucion`() {
        // Como el de NVIDIA: 130 KB. El ruido no comprime: obliga a reducir.
        val out = ImagePrep.preparar(png(1600, 1600), bytesMaximos = 130_000)
        assertTrue(out.size <= 130_000, "pesa ${out.size}")
        assertTrue(esJpeg(out))
    }

    @Test
    fun `las transparencias quedan sobre blanco`() {
        val img = BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB) // todo transparente
        val bytes = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        val out = ImageIO.read(ImagePrep.preparar(bytes).inputStream())
        val c = Color(out.getRGB(5, 5))
        assertTrue(c.red > 240 && c.green > 240 && c.blue > 240, "color $c")
    }

    @Test
    fun `rotar intercambia ancho y alto`() {
        val jpg = ImagePrep.preparar(png(400, 100))
        assertEquals(100 to 400, ImagePrep.dimensiones(ImagePrep.rotar90(jpg)))
    }

    @Test
    fun `data url y error claro con algo que no es imagen`() {
        assertTrue(ImagePrep.dataUrl(byteArrayOf(1, 2, 3)).startsWith("data:image/jpeg;base64,AQID"))
        val e = assertThrows<IllegalArgumentException> { ImagePrep.preparar("hola".toByteArray()) }
        assertTrue(e.message!!.contains("imagen"))
    }
}

class ElegirMmprojTest {
    private fun elegir(vararg n: String) = llm.catalog.ModelManager.elegirMmproj(n.toList())

    @Test
    fun `prefiere Q8_0 despues F16 y nunca F32 si hay otro`() {
        assertEquals("mmproj-X-Q8_0.gguf", elegir("X-Q4_K_M.gguf", "mmproj-X-F16.gguf", "mmproj-X-Q8_0.gguf"))
        assertEquals("mmproj-F16.gguf", elegir("mmproj-F32.gguf", "mmproj-BF16.gguf", "mmproj-F16.gguf"))
        assertEquals("sub/mmproj-raro.gguf", elegir("mmproj-F32.gguf", "sub/mmproj-raro.gguf"))
        assertEquals("mmproj-F32.gguf", elegir("mmproj-F32.gguf"))
    }

    @Test
    fun `un repo sin proyector no tiene vision`() {
        assertEquals(null, elegir("Phi-4-mini-instruct-Q4_K_M.gguf", "README.md"))
    }
}

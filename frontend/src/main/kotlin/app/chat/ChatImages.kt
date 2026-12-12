package app.chat

import app.core.UiMessage
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import llm.api.LlmGateway
import llm.config.ApiPreset
import llm.config.ChatMessage
import llm.config.LlmMode
import llm.provider.Providers
import llm.vision.ImagePrep
import rag.config.AppPaths

/**
 * Imágenes en el chat (P4).
 *
 * Al adjuntar, cada imagen se prepara una vez (JPEG, lado ≤ 1600 px) y se
 * guarda en `app-home/chats/<chat>/img/<hash>.jpg`; el mensaje guarda la ruta
 * relativa. Al enviar se convierten a data URLs, recomprimidas si el
 * proveedor tiene un tope menor (NVIDIA: 130 KB).
 */

/** Tope de imágenes por mensaje: más que esto infla el contexto sin ayudar. */
internal const val MAX_IMAGENES = 6

/** Ruta absoluta de una imagen guardada (relativa al `app-home`). */
internal fun rutaImagen(rel: String): Path = AppPaths.resolve(rel)

/** Carpeta de imágenes de un chat. */
private fun carpetaImagenes(chatId: String): Path =
    AppPaths.resolve("chats/" + chatId.replace(Regex("[^A-Za-z0-9_-]"), "_") + "/img")

/**
 * El motor activo entiende imágenes: local con `mmproj` o un modelo remoto
 * multimodal. En remoto no alcanza con que la API sea OpenAI-compatible: un
 * modelo de texto (llama, mixtral, deepseek-chat…) rechaza las imágenes.
 */
internal fun ChatViewModel.motorVe(): Boolean = when (config.llm.mode) {
    LlmMode.REMOTE -> modeloRemotoVe(models.activeApi()?.model ?: config.llm.modelName)
    LlmMode.LOCAL -> config.llm.hfMmproj.isNotBlank()
}

/**
 * ¿El modelo remoto entiende imágenes? Se reconoce por su nombre (familias
 * multimodales conocidas). Un nombre desconocido se considera sin visión:
 * es mejor avisar antes de mandar una imagen que fallar en el proveedor.
 */
internal fun modeloRemotoVe(modelo: String): Boolean {
    val m = modelo.lowercase().trim()
    if (m.isEmpty()) return false
    val marcas = listOf(
        "vision", "-vl", "vl-", "multimodal", "llava", "moondream", "pixtral",
        "minicpm-v", "internvl", "gemma-3", "gemma3", "gemini",
        "gpt-4o", "gpt-4.1", "gpt-4-turbo", "gpt-5", "grok-2-vision", "grok-4",
        "qwen2-vl", "qwen2.5-vl", "qwen3-vl", "llama-3.2-11b-vision",
        "llama-3.2-90b-vision", "llama-4", "claude-3", "claude-4",
    )
    if (marcas.any { m.contains(it) }) return true
    // o1/o3/o4 (razonamiento multimodal) como token, no como subcadena.
    return Regex("(^|[/_-])o[1-4]([-_.]|$)").containsMatchIn(m)
}

/** API configurada para responder imágenes cuando el motor no ve (o null). */
internal fun ChatViewModel.apiVision(): ApiPreset? =
    config.llm.visionApiId?.let { id -> config.llm.apiPresets.firstOrNull { it.id == id } }

/** Se pueden mandar imágenes: el motor ve o hay una API de visión. */
internal fun ChatViewModel.puedeVerImagenes(): Boolean = motorVe() || apiVision() != null

/** Mensaje claro (antes de enviar) cuando nadie puede ver la imagen. */
internal fun ChatViewModel.motivoSinVision(): String =
    "El modelo activo (${config.llm.activeModelLabel()}) no lee imágenes. " +
        "Elegí un modelo con visión en el selector de modelo (Qwen3-VL local o una API multimodal), " +
        "o configurá una API de visión en Motor y proveedores → Visión."

/** Elige la API que responde las imágenes cuando el motor no ve (null = ninguna). */
internal fun ChatViewModel.setApiVision(id: String?) {
    config = config.copy(llm = config.llm.copy(visionApiId = id)).saveLater()
    refreshLists()
}

/** Adjunta archivos de imagen (botón o arrastrar y soltar). */
internal fun ChatViewModel.adjuntarArchivos(paths: List<Path>) {
    if (!puedeVerImagenes()) {
        error = motivoSinVision()
        return
    }
    val chatId = activeChatId
    scope.launch {
        val errores = mutableListOf<String>()
        for (p in paths) {
            if (adjuntos.size >= MAX_IMAGENES) {
                errores += "Máximo $MAX_IMAGENES imágenes por mensaje."
                break
            }
            val ext = p.fileName.toString().substringAfterLast('.', "").lowercase()
            if (ext !in ImagePrep.EXTENSIONES) {
                errores += "${p.fileName}: formato no soportado (${ImagePrep.EXTENSIONES.joinToString()})."
                continue
            }
            try {
                val rel = withContext(Dispatchers.IO) { guardarImagen(chatId, Files.readAllBytes(p)) }
                if (rel !in adjuntos) adjuntos = adjuntos + rel
            } catch (e: Exception) {
                errores += "${p.fileName}: ${e.message}"
            }
        }
        if (errores.isNotEmpty()) error = errores.joinToString("\n")
    }
}

/**
 * Pega una imagen del portapapeles (Ctrl+V). Devuelve true si había imagen
 * (y la tecla se consume); con texto, el pegado normal sigue su curso.
 */
internal fun ChatViewModel.pegarImagen(): Boolean {
    val cb = try { Toolkit.getDefaultToolkit().systemClipboard } catch (_: Exception) { return false }
    // Archivos copiados desde el explorador.
    if (runCatching { cb.isDataFlavorAvailable(DataFlavor.javaFileListFlavor) }.getOrDefault(false)) {
        val files = runCatching {
            @Suppress("UNCHECKED_CAST")
            (cb.getData(DataFlavor.javaFileListFlavor) as List<java.io.File>).map { it.toPath() }
        }.getOrNull().orEmpty()
        val imgs = files.filter { it.fileName.toString().substringAfterLast('.', "").lowercase() in ImagePrep.EXTENSIONES }
        if (imgs.isNotEmpty()) {
            adjuntarArchivos(imgs)
            return true
        }
    }
    if (!runCatching { cb.isDataFlavorAvailable(DataFlavor.imageFlavor) }.getOrDefault(false)) return false
    if (!puedeVerImagenes()) {
        error = motivoSinVision()
        return true
    }
    val img = runCatching { cb.getData(DataFlavor.imageFlavor) as? java.awt.Image }.getOrNull() ?: return false
    val chatId = activeChatId
    scope.launch {
        try {
            val rel = withContext(Dispatchers.IO) { guardarImagen(chatId, png(img)) }
            if (adjuntos.size < MAX_IMAGENES && rel !in adjuntos) adjuntos = adjuntos + rel
        } catch (e: Exception) {
            error = "No pude pegar la imagen: ${e.message}"
        }
    }
    return true
}

/** Quita un adjunto pendiente (el archivo queda: puede estar en otro mensaje). */
internal fun ChatViewModel.quitarAdjunto(rel: String) {
    adjuntos = adjuntos - rel
}

/** Gira 90° un adjunto pendiente (genera un archivo nuevo). */
internal fun ChatViewModel.rotarAdjunto(rel: String) {
    val chatId = activeChatId
    scope.launch {
        try {
            val nuevo = withContext(Dispatchers.IO) {
                guardarImagen(chatId, ImagePrep.rotar90(Files.readAllBytes(rutaImagen(rel))), yaPreparada = true)
            }
            adjuntos = adjuntos.map { if (it == rel) nuevo else it }
        } catch (e: Exception) {
            error = "No pude girar la imagen: ${e.message}"
        }
    }
}

/** Prepara y guarda una imagen; devuelve su ruta relativa al `app-home`. */
private fun guardarImagen(chatId: String, bytes: ByteArray, yaPreparada: Boolean = false): String {
    val jpg = if (yaPreparada) bytes else ImagePrep.preparar(bytes)
    val hash = MessageDigest.getInstance("SHA-256").digest(jpg).joinToString("") { "%02x".format(it) }.take(24)
    val dir = carpetaImagenes(chatId)
    Files.createDirectories(dir)
    val f = dir.resolve("$hash.jpg")
    if (!Files.exists(f)) Files.write(f, jpg)
    return AppPaths.home.toAbsolutePath().relativize(f.toAbsolutePath()).toString().replace('\\', '/')
}

private fun png(img: java.awt.Image): ByteArray {
    val bi = img as? BufferedImage ?: BufferedImage(
        img.getWidth(null).coerceAtLeast(1), img.getHeight(null).coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB,
    ).also { it.createGraphics().apply { drawImage(img, 0, 0, null); dispose() } }
    return ByteArrayOutputStream().also { ImageIO.write(bi, "png", it) }.toByteArray()
}

/** Borra las imágenes de chats que ya no existen (al borrar chats o carpetas). */
internal fun borrarImagenesDe(chatIds: Collection<String>) {
    chatIds.forEach { id ->
        val dir = carpetaImagenes(id).parent
        if (Files.isDirectory(dir)) {
            Files.walk(dir).use { s -> s.sorted(Comparator.reverseOrder()).forEach { runCatching { Files.delete(it) } } }
        }
    }
}

/**
 * Historial para el modelo: sólo el **último** mensaje con imágenes las
 * conserva (como rutas; [conImagenes] las convierte al enviar). Así se puede
 * seguir preguntando por la imagen sin reenviar todas las anteriores.
 */
internal fun historialConImagenes(messages: List<UiMessage>): List<ChatMessage> {
    val validos = messages.filter { it.text.isNotEmpty() && it.text != "…" }
    val ultimo = validos.indexOfLast { it.images.isNotEmpty() }
    return validos.mapIndexed { i, m -> ChatMessage(m.role, m.text, images = if (i == ultimo) m.images else emptyList()) }
}

/** Destino de un turno con imágenes: el motor, una API de visión o nadie. */
internal data class DestinoVision(val gateway: LlmGateway?, val baseUrl: String, val nativo: Boolean)

/**
 * Elige quién responde un turno con imágenes: el motor si ve, si no la API de
 * visión configurada (con su gateway propio, que hay que cerrar al terminar).
 * `gateway == null` = el del motor.
 */
internal fun ChatViewModel.destinoVision(): DestinoVision? {
    if (motorVe()) {
        val remoto = config.llm.mode == LlmMode.REMOTE
        return DestinoVision(null, if (remoto) config.llm.remoteBaseUrl else "", remoto)
    }
    val api = apiVision() ?: return null
    return DestinoVision(llmService.remoteGateway(api.baseUrl, api.model), api.baseUrl, true)
}

/**
 * Convierte las rutas de imagen de los mensajes en data URLs con el tope del
 * proveedor de [baseUrl]; si [ve] es false, las quita (el modelo no las lee).
 */
internal fun conImagenes(messages: List<ChatMessage>, baseUrl: String, ve: Boolean): List<ChatMessage> {
    val tope = Providers.byId(Providers.forUrl(baseUrl))?.maxImageBytes?.takeIf { it > 0 } ?: 0
    return messages.map { m ->
        if (m.images.isEmpty()) m
        else if (!ve) m.copy(images = emptyList())
        else m.copy(images = m.images.mapNotNull { rel -> dataUrl(rel, tope) })
    }
}

private fun dataUrl(rel: String, tope: Int): String? {
    val f = rutaImagen(rel)
    if (!Files.exists(f)) return null
    val bytes = Files.readAllBytes(f)
    val jpg = if (tope > 0 && bytes.size > tope) ImagePrep.preparar(bytes, bytesMaximos = tope) else bytes
    return ImagePrep.dataUrl(jpg)
}

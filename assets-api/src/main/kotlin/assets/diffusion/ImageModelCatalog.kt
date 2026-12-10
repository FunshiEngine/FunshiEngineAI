package assets.diffusion

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

@Serializable
enum class ImageModelRole {
    BASE,
    VAE,
    LORA,
    LCM_LORA,
}

@Serializable
data class ImageModelPreset(
    val id: String,
    val name: String,
    val role: ImageModelRole,
    val repoId: String,
    val remoteFile: String,
    val localFileName: String,
    val sizeMb: Int,
    val license: String,
    val commercialUseAllowed: Boolean,
    val attributionRequired: Boolean,
    val notes: String,
)

@Serializable
data class ImportedLoraMetadata(
    val fileName: String,
    val source: String,
    val license: String,
    val commercialUseAllowed: Boolean,
    val attributionRequired: Boolean,
    val omitPixelArtTrigger: Boolean = false,
)

/**
 * Catálogo de modelos de difusión local (SDXL + Pixel Art XL) bajo `<app-home>/models/imagen/`.
 *
 * Nunca distribuye pesos en el repositorio: gestiona descargas oficiales desde Hugging Face
 * y permite importar manualmente `.safetensors` (como Civitai v1.1) conservando el aviso
 * de licencia correspondiente.
 */
object ImageModelCatalog {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    val presets: List<ImageModelPreset> = listOf(
        ImageModelPreset(
            id = "sdxl-base-1.0",
            name = "Stable Diffusion XL Base 1.0 (fp16)",
            role = ImageModelRole.BASE,
            repoId = "stabilityai/stable-diffusion-xl-base-1.0",
            remoteFile = "sd_xl_base_1.0.safetensors",
            localFileName = "sd_xl_base_1.0.safetensors",
            sizeMb = 6940,
            license = "CreativeML Open RAIL++-M",
            commercialUseAllowed = true,
            attributionRequired = false,
            notes = "Modelo base SDXL 1.0 (sin refiner). Recomendado GPU >= 6-8 GB VRAM.",
        ),
        ImageModelPreset(
            id = "sdxl-vae-fp16-fix",
            name = "SDXL VAE fp16-fix",
            role = ImageModelRole.VAE,
            repoId = "madebyollin/sdxl-vae-fp16-fix",
            remoteFile = "sdxl_vae.safetensors",
            localFileName = "sdxl_vae.safetensors",
            sizeMb = 335,
            license = "CreativeML Open RAIL++-M",
            commercialUseAllowed = true,
            attributionRequired = false,
            notes = "Obligatorio con Pixel Art XL para evitar imágenes negras/NaN en fp16.",
        ),
        ImageModelPreset(
            id = "pixel-art-xl-hf",
            name = "Pixel Art XL v1.0 (Hugging Face)",
            role = ImageModelRole.LORA,
            repoId = "nerijs/pixel-art-xl",
            remoteFile = "pixel-art-xl.safetensors",
            localFileName = "pixel-art-xl.safetensors",
            sizeMb = 167,
            license = "creativeml-openrail-m",
            commercialUseAllowed = true,
            attributionRequired = true,
            notes = "LoRA oficial en Hugging Face. Reducir 8x con Nearest/CellMode para pixel-perfect.",
        ),
        ImageModelPreset(
            id = "lcm-lora-sdxl",
            name = "LCM-LoRA SDXL (acelerador 8 pasos)",
            role = ImageModelRole.LCM_LORA,
            repoId = "latent-consistency/lcm-lora-sdxl",
            remoteFile = "pytorch_lora_weights.safetensors",
            localFileName = "lcm-lora-sdxl.safetensors",
            sizeMb = 393,
            license = "Apache-2.0",
            commercialUseAllowed = true,
            attributionRequired = false,
            notes = "Opcional: reduce la inferencia a 8 pasos (CFG 1.5, peso LoRA 1.2).",
        ),
    )

    fun roleDir(modelsRoot: Path, role: ImageModelRole): Path = when (role) {
        ImageModelRole.BASE -> modelsRoot.resolve("base")
        ImageModelRole.VAE -> modelsRoot.resolve("vae")
        ImageModelRole.LORA, ImageModelRole.LCM_LORA -> modelsRoot.resolve("loras")
    }

    fun presetPath(modelsRoot: Path, preset: ImageModelPreset): Path =
        roleDir(modelsRoot, preset.role).resolve(preset.localFileName)

    fun isInstalled(modelsRoot: Path, preset: ImageModelPreset): Boolean {
        val p = presetPath(modelsRoot, preset)
        return Files.isRegularFile(p) && runCatching { Files.size(p) > 1024L }.getOrDefault(false)
    }

    /**
     * Valida la cabecera binaria de un archivo `.safetensors` (8 bytes LE con longitud
     * de cabecera + objeto JSON válido). Evita importar archivos corruptos o HTML.
     */
    fun isValidSafetensorsHeader(file: Path): Boolean {
        if (!Files.isRegularFile(file)) return false
        val size = runCatching { Files.size(file) }.getOrDefault(0L)
        if (size < 16L) return false
        return runCatching {
            Files.newInputStream(file).use { input ->
                val lenBytes = ByteArray(8)
                if (input.read(lenBytes) != 8) return@runCatching false
                val headerLen = ByteBuffer.wrap(lenBytes).order(ByteOrder.LITTLE_ENDIAN).long
                if (headerLen <= 2L || headerLen > 64L * 1024L * 1024L || headerLen + 8L > size) {
                    return@runCatching false
                }
                val headerBuf = ByteArray(headerLen.toInt())
                var readTotal = 0
                while (readTotal < headerBuf.size) {
                    val n = input.read(headerBuf, readTotal, headerBuf.size - readTotal)
                    if (n <= 0) return@runCatching false
                    readTotal += n
                }
                val headerStr = String(headerBuf, StandardCharsets.UTF_8).trim()
                headerStr.startsWith("{") && headerStr.endsWith("}")
            }
        }.getOrDefault(false)
    }

    /**
     * Importa un LoRA `.safetensors` local (por ejemplo `pixel-art-xl-v1.1.safetensors`
     * descargado por el usuario desde Civitai) guardando un sidecar `.license.json`.
     */
    fun importExternalLora(
        sourceFile: Path,
        modelsRoot: Path,
        civitaiV11Notice: Boolean = true,
    ): ImportedLoraMetadata {
        require(sourceFile.fileName.toString().endsWith(".safetensors", ignoreCase = true)) {
            "Sólo se admiten archivos .safetensors."
        }
        require(isValidSafetensorsHeader(sourceFile)) {
            "El archivo no tiene una cabecera .safetensors válida."
        }
        val lorasDir = roleDir(modelsRoot, ImageModelRole.LORA)
        Files.createDirectories(lorasDir)
        val fileName = sourceFile.fileName.toString()
        val target = lorasDir.resolve(fileName)
        Files.copy(sourceFile, target, StandardCopyOption.REPLACE_EXISTING)

        val isCivitaiV11 = civitaiV11Notice || fileName.contains("v1.1", ignoreCase = true)
        val meta = ImportedLoraMetadata(
            fileName = fileName,
            source = if (isCivitaiV11) "Civitai #120096 (importado por el usuario)" else "Archivo local",
            license = if (isCivitaiV11) "Civitai (uso no comercial, atribución obligatoria a NeriJS)" else "Licencia del archivo original",
            commercialUseAllowed = !isCivitaiV11,
            attributionRequired = true,
            omitPixelArtTrigger = isCivitaiV11,
        )
        val sidecar = lorasDir.resolve("$fileName.license.json")
        Files.writeString(sidecar, json.encodeToString(meta))
        return meta
    }

    fun readLoraMetadata(lorasDir: Path, fileName: String): ImportedLoraMetadata? {
        val sidecar = lorasDir.resolve("$fileName.license.json")
        if (!Files.isRegularFile(sidecar)) return null
        return runCatching { json.decodeFromString<ImportedLoraMetadata>(Files.readString(sidecar)) }.getOrNull()
    }
}

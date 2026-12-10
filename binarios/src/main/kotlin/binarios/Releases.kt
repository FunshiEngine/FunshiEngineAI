package binarios

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Un archivo publicado en una release de GitHub. */
@Serializable
data class AssetGithub(
    val name: String,
    @SerialName("browser_download_url") val url: String = "",
    val size: Long = 0,
    /** "sha256:<hex>" (GitHub lo publica para cada asset). */
    val digest: String? = null,
) {
    /** El hash SHA-256 en hex, si la API lo publicó. */
    val sha256: String? get() = digest?.takeIf { it.startsWith("sha256:") }?.substringAfter(':')?.lowercase()
}

/** Una release de GitHub. */
@Serializable
data class ReleaseGithub(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<AssetGithub> = emptyList(),
)

private val json = Json { ignoreUnknownKeys = true }

/** Parsea la respuesta de `GET /repos/{repo}/releases`. */
fun parsearReleases(texto: String): List<ReleaseGithub> = json.decodeFromString(texto)

/** Parsea la respuesta de `GET /repos/{repo}/releases/tags/{tag}`. */
fun parsearRelease(texto: String): ReleaseGithub = json.decodeFromString(texto)

/**
 * Qué binario se gestiona y cómo se llaman sus assets. Hay uno por proyecto
 * (llama.cpp, whisper.cpp, sherpa-onnx); la política de versiones es común.
 */
interface DescriptorRelease {
    /** Carpeta y clave: "llama", "whisper", "sherpa". */
    val id: String

    /** "ggml-org/llama.cpp". */
    val repo: String

    /**
     * ¿Se usan las releases marcadas como prerelease? llama.cpp publica **todos**
     * sus builds así y whisper.cpp sus `bNNNN` con binarios: para ellos son las
     * releases oficiales, no versiones de prueba.
     */
    val aceptaPrerelease: Boolean get() = false

    /** Nombre del ejecutable sin extensión: "llama-server". */
    val ejecutable: String

    /** ¿Es una release con binarios? (llama.cpp: `bNNNN`; las demás no traen assets). */
    fun tagValido(tag: String): Boolean

    /** Orden de versiones (mayor = más nueva). */
    fun orden(tag: String): List<Int> = Regex("""\d+""").findAll(tag).map { it.value.toInt() }.toList()

    /** Variantes que sirven en este equipo, de la preferida a la de respaldo (la última suele ser "cpu"). */
    fun candidatas(perfil: PerfilHardware, plataforma: Plataforma): List<String>

    /**
     * Assets a bajar para [variante] en [release] (el primero contiene el
     * ejecutable; los demás son extras, p. ej. el runtime CUDA). null si la
     * release no publica esa variante para esta plataforma.
     */
    fun assets(release: ReleaseGithub, variante: String, plataforma: Plataforma, perfil: PerfilHardware): List<AssetGithub>?
}

/** Compara dos tags según el orden del descriptor. */
fun DescriptorRelease.compararTags(a: String, b: String): Int {
    val x = orden(a)
    val y = orden(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
        if (c != 0) return c
    }
    return 0
}

/** Busca un asset cuyo nombre case con [patron] completo. */
internal fun ReleaseGithub.asset(patron: Regex): AssetGithub? = assets.firstOrNull { patron.matches(it.name) }

/** llama.cpp: `ggml-org/llama.cpp`, una release `bNNNN` por build. */
object DescriptorLlama : DescriptorRelease {
    override val id = "llama"
    override val repo = "ggml-org/llama.cpp"
    override val aceptaPrerelease = true
    override val ejecutable = "llama-server"

    override fun tagValido(tag: String) = Regex("""b\d+""").matches(tag)

    override fun candidatas(perfil: PerfilHardware, plataforma: Plataforma): List<String> = when (plataforma.so) {
        So.MACOS -> listOf("nativa") // Metal ya viene en el binario de macOS arm64
        So.LINUX, So.WINDOWS -> buildList {
            val driver = perfil.driverNvidiaMayor
            val nvidia = perfil.gpus.any { it.vendor == VendorGpu.NVIDIA } && driver != null
            // CUDA 13 exige driver >= 580; CUDA 12 funciona desde 525 (compatibilidad menor).
            if (nvidia && plataforma.arch == Arch.X64) {
                if (driver!! >= 580) add("cuda-13")
                if (driver >= 525) add("cuda-12")
            }
            if (nvidia && plataforma.arch == Arch.ARM64 && driver!! >= 580) add("cuda-13")
            if (perfil.vulkan) add("vulkan")
            if (perfil.rocm && plataforma.arch == Arch.X64 &&
                perfil.gpus.any { it.vendor == VendorGpu.AMD && !it.integrada }
            ) add("rocm")
            add("cpu")
        }
        So.OTRO -> emptyList()
    }

    override fun assets(release: ReleaseGithub, variante: String, plataforma: Plataforma, perfil: PerfilHardware): List<AssetGithub>? {
        val t = Regex.escape(release.tag)
        val a = when (plataforma.arch) { Arch.X64 -> "x64"; Arch.ARM64 -> "arm64"; Arch.OTRA -> return null }
        val n = """(\.\d+)*"""
        return when (plataforma.so) {
            So.LINUX -> {
                val principal = when (variante) {
                    "cpu" -> Regex("llama-$t-bin-ubuntu-$a\\.tar\\.gz")
                    "vulkan" -> Regex("llama-$t-bin-ubuntu-vulkan-$a\\.tar\\.gz")
                    "cuda-12", "cuda-13" -> Regex("llama-$t-bin-ubuntu-${variante}$n-$a\\.tar\\.gz")
                    "rocm" -> Regex("llama-$t-bin-ubuntu-rocm$n-$a\\.tar\\.gz")
                    else -> return null
                }
                val main = release.asset(principal) ?: return null
                val extras = if (variante.startsWith("cuda-") &&
                    variante.removePrefix("cuda-").toInt() !in perfil.cudaRuntime
                ) {
                    // Mismo sufijo exacto que el principal (cuda-12.8 con cuda-12.8).
                    val sufijo = main.name.removePrefix("llama-${release.tag}-bin-")
                    listOf(release.asset(Regex("cudart-llama-$t-bin-${Regex.escape(sufijo)}")) ?: return null)
                } else emptyList()
                listOf(main) + extras
            }
            So.WINDOWS -> {
                val principal = when (variante) {
                    "cpu" -> Regex("llama-$t-bin-win-cpu-$a\\.zip")
                    "vulkan" -> Regex("llama-$t-bin-win-vulkan-$a\\.zip")
                    "cuda-12", "cuda-13" -> Regex("llama-$t-bin-win-${variante}$n-$a\\.zip")
                    "rocm" -> Regex("llama-$t-bin-win-rocm$n-$a\\.zip")
                    else -> return null
                }
                val main = release.asset(principal) ?: return null
                val extras = if (variante.startsWith("cuda-")) {
                    // En Windows el runtime CUDA va siempre aparte (cudart-llama-bin-win-cuda-12.4-x64.zip).
                    val cuda = main.name.substringAfter("-bin-win-").removeSuffix("-$a.zip")
                    listOf(release.asset(Regex("cudart-llama(-$t)?-bin-win-${Regex.escape(cuda)}-$a\\.zip")) ?: return null)
                } else emptyList()
                listOf(main) + extras
            }
            So.MACOS -> if (variante == "nativa") {
                listOfNotNull(release.asset(Regex("llama-$t-bin-macos-$a\\.tar\\.gz"))).ifEmpty { null }
            } else null
            So.OTRO -> null
        }
    }
}

/**
 * whisper.cpp: los binarios sólo vienen en las releases de build `bNNNN` (las
 * `vX.Y.Z` salen sin assets) y su nombre no lleva el tag.
 */
object DescriptorWhisper : DescriptorRelease {
    override val id = "whisper"
    override val repo = "ggml-org/whisper.cpp"
    override val aceptaPrerelease = true
    override val ejecutable = "whisper-cli"

    override fun tagValido(tag: String) = Regex("""b\d+""").matches(tag)

    override fun candidatas(perfil: PerfilHardware, plataforma: Plataforma): List<String> = when (plataforma.so) {
        So.WINDOWS -> buildList {
            if (plataforma.arch == Arch.X64 && perfil.gpus.any { it.vendor == VendorGpu.NVIDIA } &&
                (perfil.driverNvidiaMayor ?: 0) >= 525
            ) add("cuda-12")
            add("cpu")
        }
        So.LINUX -> listOf("cpu")
        // macOS sólo publica xcframework: se usa whisper-cli del PATH (Homebrew).
        So.MACOS, So.OTRO -> emptyList()
    }

    override fun assets(release: ReleaseGithub, variante: String, plataforma: Plataforma, perfil: PerfilHardware): List<AssetGithub>? {
        val patron = when (plataforma.so to variante) {
            So.LINUX to "cpu" -> when (plataforma.arch) {
                Arch.X64 -> Regex("whisper-bin-ubuntu-x64\\.tar\\.gz")
                Arch.ARM64 -> Regex("whisper-bin-ubuntu-arm64\\.tar\\.gz")
                Arch.OTRA -> return null
            }
            So.WINDOWS to "cpu" -> when (plataforma.arch) {
                Arch.X64 -> Regex("whisper-bin-x64\\.zip")
                Arch.ARM64 -> Regex("whisper-bin-win-cpu-arm64\\.zip")
                Arch.OTRA -> return null
            }
            So.WINDOWS to "cuda-12" -> Regex("whisper-(bin-win-cuda-12[\\d.]*-x64|cublas-12[\\d.]*-bin-x64)\\.zip")
            else -> return null
        }
        return listOfNotNull(release.asset(patron)).ifEmpty { null }
    }
}

/**
 * sherpa-onnx: `k2-fsa/sherpa-onnx`, releases `v1.X.Y` (P5: locución con
 * Kokoro y voces Piper). Se usa la variante `shared` de CPU, con las
 * librerías (`onnxruntime`, `sherpa-onnx-c-api`) en `lib/`.
 *
 * **Sólo la línea 1.x**: la 2.0 quitó espeak-ng (que viene integrado y usa el
 * `espeak-ng-data` de cada voz) y sólo fonetiza con léxicos, que no existen
 * para el español. Con la 2.x, Kokoro y Piper no hablan español
 * ("No lexicon available"). Las 1.13.x siguen llegando como actualización.
 */
object DescriptorSherpa : DescriptorRelease {
    override val id = "sherpa"
    override val repo = "k2-fsa/sherpa-onnx"
    override val ejecutable = "sherpa-onnx-offline-tts"

    override fun tagValido(tag: String) = Regex("""v1\.\d+\.\d+""").matches(tag)

    override fun candidatas(perfil: PerfilHardware, plataforma: Plataforma): List<String> = when {
        plataforma.so == So.OTRO || plataforma.arch == Arch.OTRA -> emptyList()
        else -> listOf("cpu")
    }

    override fun assets(release: ReleaseGithub, variante: String, plataforma: Plataforma, perfil: PerfilHardware): List<AssetGithub>? {
        if (variante != "cpu") return null
        val t = Regex.escape(release.tag)
        val nombre = when (plataforma.so to plataforma.arch) {
            So.LINUX to Arch.X64 -> "linux-x64-shared"
            So.LINUX to Arch.ARM64 -> "linux-aarch64-shared-cpu"
            So.WINDOWS to Arch.X64 -> "win-x64-shared-MD-Release"
            So.WINDOWS to Arch.ARM64 -> "win-arm64-shared-MD-Release"
            So.MACOS to Arch.ARM64 -> "osx-arm64-shared"
            So.MACOS to Arch.X64 -> "osx-x64-shared"
            else -> return null
        }
        return listOfNotNull(release.asset(Regex("sherpa-onnx-$t-$nombre\\.tar\\.bz2"))).ifEmpty { null }
    }
}

/**
 * stable-diffusion.cpp: `leejet/stable-diffusion.cpp`, releases `master-<num>-<hash>`
 * (P19: inferencia local de SDXL + LoRA Pixel Art XL en proceso aislado).
 */
object DescriptorStableDiffusion : DescriptorRelease {
    override val id = "sd"
    override val repo = "leejet/stable-diffusion.cpp"
    override val aceptaPrerelease = true
    override val ejecutable = "sd"

    override fun tagValido(tag: String) = Regex("""master-\d+-[0-9a-fA-F]+""").matches(tag)

    override fun orden(tag: String): List<Int> {
        val num = Regex("""master-(\d+)-""").find(tag)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return if (num != null) listOf(num) else super.orden(tag)
    }

    override fun candidatas(perfil: PerfilHardware, plataforma: Plataforma): List<String> = when (plataforma.so) {
        So.MACOS -> if (plataforma.arch == Arch.ARM64) listOf("nativa") else emptyList()
        So.WINDOWS -> buildList {
            if (plataforma.arch == Arch.X64) {
                val nvidia = perfil.gpus.any { it.vendor == VendorGpu.NVIDIA } &&
                    (perfil.driverNvidiaMayor ?: 0) >= 525
                if (nvidia) add("cuda-12")
                if (perfil.vulkan) add("vulkan")
                if (perfil.rocm && perfil.gpus.any { it.vendor == VendorGpu.AMD && !it.integrada }) add("rocm")
                add("cpu")
            }
        }
        So.LINUX -> buildList {
            if (plataforma.arch == Arch.X64) {
                if (perfil.rocm && perfil.gpus.any { it.vendor == VendorGpu.AMD && !it.integrada }) add("rocm")
                if (perfil.vulkan) add("vulkan")
                add("cpu")
            }
        }
        So.OTRO -> emptyList()
    }

    override fun assets(release: ReleaseGithub, variante: String, plataforma: Plataforma, perfil: PerfilHardware): List<AssetGithub>? {
        val hash = release.tag.substringAfterLast('-', "")
        val pref = if (hash.isNotEmpty()) "sd-master-${Regex.escape(hash)}" else "sd-master-[0-9a-fA-F]+"
        return when (plataforma.so) {
            So.LINUX -> {
                if (plataforma.arch != Arch.X64) return null
                val patron = when (variante) {
                    "cpu" -> Regex("$pref-bin-Linux-Ubuntu-[\\d.]+-x86_64\\.zip")
                    "vulkan" -> Regex("$pref-bin-Linux-Ubuntu-[\\d.]+-x86_64-vulkan\\.zip")
                    "rocm" -> Regex("$pref-bin-Linux-Ubuntu-[\\d.]+-x86_64-rocm-[\\d.]+\\.zip")
                    else -> return null
                }
                listOfNotNull(release.asset(patron)).ifEmpty { null }
            }
            So.WINDOWS -> {
                if (plataforma.arch != Arch.X64) return null
                val patron = when (variante) {
                    "cpu" -> Regex("$pref-bin-win-cpu-x64\\.zip")
                    "vulkan" -> Regex("$pref-bin-win-vulkan-x64\\.zip")
                    "cuda-12" -> Regex("$pref-bin-win-cuda12-x64\\.zip")
                    "rocm" -> Regex("$pref-bin-win-rocm-[\\d.]+-x64\\.zip")
                    else -> return null
                }
                val main = release.asset(patron) ?: return null
                val extras = if (variante == "cuda-12") {
                    listOfNotNull(release.asset(Regex("cudart-sd-bin-win-cu12-x64\\.zip")))
                } else emptyList()
                listOf(main) + extras
            }
            So.MACOS -> {
                if (variante != "nativa" || plataforma.arch != Arch.ARM64) return null
                listOfNotNull(release.asset(Regex("$pref-bin-Darwin-macOS-[\\d.]+-arm64\\.zip"))).ifEmpty { null }
            }
            So.OTRO -> null
        }
    }
}

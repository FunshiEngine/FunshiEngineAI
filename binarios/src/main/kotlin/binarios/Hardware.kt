package binarios

import java.nio.file.Path

/** Fabricante de una GPU. */
enum class VendorGpu { NVIDIA, AMD, INTEL, APPLE, OTRO }

/** Una GPU del equipo. */
data class Gpu(val nombre: String, val vendor: VendorGpu, val integrada: Boolean)

/**
 * Lo que importa del equipo para elegir la variante de un binario.
 *
 * @property vulkan hay cargador Vulkan y al menos un dispositivo real (no el
 *   rasterizador por software `llvmpipe`/`lavapipe`).
 * @property driverNvidia versión del driver NVIDIA ("580.65.06") o null.
 * @property cudaRuntime versiones mayores del runtime CUDA instaladas en el
 *   sistema (cudart + cublas), p. ej. {12}. Si falta, la variante CUDA de
 *   llama.cpp necesita además el asset `cudart-…`.
 * @property rocm ROCm instalado con un agente GPU (`gfx…`).
 */
data class PerfilHardware(
    val gpus: List<Gpu> = emptyList(),
    val vulkan: Boolean = false,
    val driverNvidia: String? = null,
    val cudaRuntime: Set<Int> = emptySet(),
    val rocm: Boolean = false,
) {
    /** Versión mayor del driver NVIDIA (580 de "580.65.06"). */
    val driverNvidiaMayor: Int? get() = driverNvidia?.substringBefore('.')?.trim()?.toIntOrNull()

    /** Texto corto para la UI: "AMD Radeon Graphics (RADV RENOIR), integrada · Vulkan". */
    fun resumen(): String {
        if (gpus.isEmpty()) return "Sin GPU detectada"
        val g = gpus.joinToString(" + ") { it.nombre + if (it.integrada) ", integrada" else "" }
        val extras = buildList {
            if (vulkan) add("Vulkan")
            driverNvidia?.let { add("driver NVIDIA $it") }
            if (cudaRuntime.isNotEmpty()) add("CUDA " + cudaRuntime.sorted().joinToString("/"))
            if (rocm) add("ROCm")
        }
        return if (extras.isEmpty()) g else "$g · ${extras.joinToString(" · ")}"
    }
}

/**
 * Detecta GPUs, Vulkan, CUDA y ROCm **antes** de descargar nada, para bajar
 * una variante que funcione en este equipo. Nunca lanza: lo que no se puede
 * averiguar se toma como "no disponible" (y se cae a la variante CPU).
 */
class DetectorHardware(
    private val sistema: Sistema = SistemaReal,
    private val plataforma: Plataforma = Plataforma.actual(),
) {

    fun detectar(): PerfilHardware = when (plataforma.so) {
        So.LINUX -> linux()
        So.WINDOWS -> windows()
        So.MACOS -> macos()
        So.OTRO -> PerfilHardware()
    }

    private fun linux(): PerfilHardware {
        val vk = sistema.ejecutar(listOf("vulkaninfo", "--summary"), 8_000)
            ?.takeIf { it.codigo == 0 }?.texto?.let(::parsearVulkaninfo).orEmpty()
        val gpus = vk.ifEmpty {
            sistema.ejecutar(listOf("lspci"))?.texto?.let(::parsearLspci).orEmpty()
        }
        val ldconfig = sistema.ejecutar(listOf("ldconfig", "-p"))?.texto
            ?: sistema.ejecutar(listOf("/sbin/ldconfig", "-p"))?.texto
            ?: ""
        // Con vulkaninfo, "hay un dispositivo real" ya es la prueba. Sin él:
        // cargador instalado + un ICD del fabricante de alguna GPU.
        val vulkan = vk.isNotEmpty() || (
            ldconfig.contains("libvulkan.so.1") && gpus.any { tieneIcd(it.vendor) }
            )
        return PerfilHardware(
            gpus = gpus,
            vulkan = vulkan,
            driverNvidia = driverNvidia(),
            cudaRuntime = parsearCudaRuntime(ldconfig),
            rocm = sistema.existe(Path.of("/opt/rocm")) &&
                (sistema.ejecutar(listOf("rocminfo"), 8_000)?.texto?.contains(Regex("""\bgfx\d""")) == true),
        )
    }

    private fun windows(): PerfilHardware {
        val nombres = sistema.ejecutar(
            listOf(
                "powershell", "-NoProfile", "-Command",
                "Get-CimInstance Win32_VideoController | ForEach-Object { \$_.Name }",
            ),
            10_000,
        )?.texto.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        val gpus = nombres.map { Gpu(it, vendorDe(it), esIntegrada(it)) }
        val sys32 = Path.of(System.getenv("SystemRoot") ?: "C:\\Windows", "System32")
        return PerfilHardware(
            gpus = gpus,
            vulkan = gpus.isNotEmpty() && sistema.existe(sys32.resolve("vulkan-1.dll")),
            driverNvidia = driverNvidia(),
            // En Windows el runtime CUDA casi nunca está en el PATH: se baja el cudart de la release.
            cudaRuntime = emptySet(),
        )
    }

    private fun macos(): PerfilHardware = if (plataforma.arch == Arch.ARM64) {
        PerfilHardware(gpus = listOf(Gpu("Apple Silicon", VendorGpu.APPLE, integrada = true)))
    } else {
        PerfilHardware()
    }

    private fun driverNvidia(): String? =
        sistema.ejecutar(listOf("nvidia-smi", "--query-gpu=driver_version", "--format=csv,noheader"))
            ?.takeIf { it.codigo == 0 }?.texto?.lines()?.firstOrNull { it.isNotBlank() }?.trim()

    private fun tieneIcd(vendor: VendorGpu): Boolean {
        val archivos = listOf("/usr/share/vulkan/icd.d", "/etc/vulkan/icd.d")
            .flatMap { sistema.listar(Path.of(it)) }
        val prefijo = when (vendor) {
            VendorGpu.NVIDIA -> "nvidia"
            VendorGpu.AMD -> "radeon"
            VendorGpu.INTEL -> "intel"
            else -> return false
        }
        return archivos.any { it.startsWith(prefijo) }
    }

    companion object {
        private val compartidos = java.util.concurrent.ConcurrentHashMap<Pair<Sistema, Plataforma>, PerfilHardware>()

        /**
         * Perfil del equipo detectado **una vez por proceso** (O3): antes cada pantalla,
         * cada generación y cada gestor de binarios volvía a correr `vulkaninfo`,
         * `lspci`, `nvidia-smi`… [forzar] vuelve a detectar (botón "Actualizar").
         * No se guarda en disco: un cambio de driver no cambiaría una huella barata.
         */
        fun compartido(
            plataforma: Plataforma = Plataforma.actual(),
            forzar: Boolean = false,
            sistema: Sistema = SistemaReal,
        ): PerfilHardware {
            val clave = sistema to plataforma
            if (forzar) compartidos.remove(clave)
            return compartidos.computeIfAbsent(clave) { DetectorHardware(sistema, plataforma).detectar() }
        }

        /**
         * `vulkaninfo --summary`: un bloque por dispositivo con `deviceType` y
         * `deviceName`. Los de tipo CPU (llvmpipe, lavapipe) no cuentan.
         */
        fun parsearVulkaninfo(texto: String): List<Gpu> {
            val gpus = mutableListOf<Gpu>()
            var tipo: String? = null
            for (linea in texto.lines()) {
                val l = linea.trim()
                when {
                    l.startsWith("deviceType") -> tipo = l.substringAfter('=').trim()
                    l.startsWith("deviceName") -> {
                        val nombre = l.substringAfter('=').trim()
                        val t = tipo.orEmpty()
                        if (t.endsWith("INTEGRATED_GPU") || t.endsWith("DISCRETE_GPU") || t.endsWith("VIRTUAL_GPU")) {
                            gpus += Gpu(nombre, vendorDe(nombre), integrada = t.endsWith("INTEGRATED_GPU"))
                        }
                        tipo = null
                    }
                }
            }
            return gpus.distinctBy { it.nombre }
        }

        /** `lspci`: controladores VGA / 3D / Display. */
        fun parsearLspci(texto: String): List<Gpu> = texto.lines()
            .filter { l ->
                l.contains("VGA compatible controller") || l.contains("3D controller") ||
                    l.contains("Display controller")
            }
            .map { l ->
                val nombre = l.substringAfter("controller").trimStart(':', ' ').trim()
                Gpu(nombre, vendorDe(nombre), esIntegrada(nombre))
            }

        /** Majors de CUDA con cudart y cublas presentes en `ldconfig -p`. */
        fun parsearCudaRuntime(ldconfig: String): Set<Int> {
            fun majors(lib: String) = Regex("""$lib\.so\.(\d+)""").findAll(ldconfig)
                .mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()
            return majors("libcudart") intersect majors("libcublas")
        }

        fun vendorDe(nombre: String): VendorGpu {
            val n = nombre.lowercase()
            return when {
                listOf("nvidia", "geforce", "quadro", "tesla", "rtx").any { it in n } -> VendorGpu.NVIDIA
                listOf("amd", "radeon", "radv", "ati ").any { it in n } -> VendorGpu.AMD
                "intel" in n -> VendorGpu.INTEL
                "apple" in n -> VendorGpu.APPLE
                else -> VendorGpu.OTRO
            }
        }

        /** Heurística para lspci/Windows (vulkaninfo ya lo dice sin adivinar). */
        fun esIntegrada(nombre: String): Boolean {
            val n = nombre.lowercase()
            if ("intel" in n && "arc" !in n) return true
            val apusAmd = listOf(
                "renoir", "cezanne", "lucienne", "barcelo", "rembrandt", "phoenix", "hawk point",
                "raphael", "picasso", "raven", "vega mobile", "radeon graphics", "radeon(tm) graphics",
            )
            return apusAmd.any { it in n }
        }
    }
}

package binarios

import java.nio.file.Path
import kotlin.io.path.invariantSeparatorsPathString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Detección de hardware y elección de variante/asset con nombres reales de GitHub. */
class HardwareYVariantesTest {

    private fun recurso(nombre: String) = javaClass.getResource("/$nombre")!!.readText()

    private val llama = parsearReleases(recurso("releases-llama.cpp.json"))
    private val whisper = parsearReleases(recurso("releases-whisper.cpp.json"))
    private val linux = Plataforma(So.LINUX, Arch.X64)
    private val windows = Plataforma(So.WINDOWS, Arch.X64)

    /**
     * Sistema falso: responde por el primer elemento del comando. Las rutas se
     * comparan con `/` para que las de Linux sirvan también corriendo en Windows.
     */
    private class SistemaFalso(
        val salidas: Map<String, Salida> = emptyMap(),
        val existentes: Set<String> = emptySet(),
        val carpetas: Map<String, List<String>> = emptyMap(),
    ) : Sistema {
        override fun ejecutar(cmd: List<String>, timeoutMs: Long) = salidas[cmd.first()]
        override fun existe(ruta: Path) = ruta.invariantSeparatorsPathString in existentes
        override fun listar(dir: Path) = carpetas[dir.invariantSeparatorsPathString].orEmpty()
    }

    private val vulkaninfoRadeon = """
        Devices:
        ========
        GPU0:
        	apiVersion         = 1.4.354
        	deviceType         = PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU
        	deviceName         = AMD Radeon Graphics (RADV RENOIR)
        	driverName         = radv
        GPU1:
        	apiVersion         = 1.4.354
        	deviceType         = PHYSICAL_DEVICE_TYPE_CPU
        	deviceName         = llvmpipe (LLVM 21.1.8, 256 bits)
        	driverName         = llvmpipe
    """.trimIndent()

    @Test
    fun `plataforma desde las propiedades de la JVM`() {
        assertEquals(Plataforma(So.LINUX, Arch.X64), Plataforma.de("Linux", "amd64"))
        assertEquals(Plataforma(So.WINDOWS, Arch.X64), Plataforma.de("Windows 11", "amd64"))
        assertEquals(Plataforma(So.MACOS, Arch.ARM64), Plataforma.de("Mac OS X", "aarch64"))
    }

    @Test
    fun `vulkaninfo cuenta la iGPU y descarta llvmpipe`() {
        val gpus = DetectorHardware.parsearVulkaninfo(vulkaninfoRadeon)
        assertEquals(1, gpus.size)
        assertEquals(VendorGpu.AMD, gpus[0].vendor)
        assertTrue(gpus[0].integrada)
    }

    @Test
    fun `equipo con Radeon integrada y Vulkan prefiere la variante vulkan`() {
        val perfil = DetectorHardware(
            SistemaFalso(salidas = mapOf("vulkaninfo" to Salida(0, vulkaninfoRadeon))), linux,
        ).detectar()
        assertTrue(perfil.vulkan)
        assertEquals(listOf("vulkan", "cpu"), DescriptorLlama.candidatas(perfil, linux))
    }

    @Test
    fun `sin vulkaninfo se usa lspci mas el ICD del fabricante`() {
        val sis = SistemaFalso(
            salidas = mapOf(
                "lspci" to Salida(0, "08:00.0 VGA compatible controller: Advanced Micro Devices, Inc. [AMD/ATI] Cezanne [Radeon Vega Series]"),
                "ldconfig" to Salida(0, "\tlibvulkan.so.1 (libc6,x86-64) => /usr/lib/x86_64-linux-gnu/libvulkan.so.1"),
            ),
            carpetas = mapOf("/usr/share/vulkan/icd.d" to listOf("radeon_icd.json", "lvp_icd.json")),
        )
        val perfil = DetectorHardware(sis, linux).detectar()
        assertTrue(perfil.vulkan)
        assertTrue(perfil.gpus.single().integrada)
    }

    @Test
    fun `sin cargador Vulkan no se ofrece vulkan`() {
        val sis = SistemaFalso(
            salidas = mapOf("lspci" to Salida(0, "00:02.0 VGA compatible controller: Intel Corporation UHD Graphics 620")),
            carpetas = mapOf("/usr/share/vulkan/icd.d" to listOf("intel_icd.json")),
        )
        val perfil = DetectorHardware(sis, linux).detectar()
        assertFalse(perfil.vulkan)
        assertEquals(listOf("cpu"), DescriptorLlama.candidatas(perfil, linux))
    }

    @Test
    fun `NVIDIA con driver 580 prefiere CUDA 13 y luego 12`() {
        val perfil = PerfilHardware(
            gpus = listOf(Gpu("NVIDIA GeForce RTX 4070", VendorGpu.NVIDIA, false)),
            vulkan = true, driverNvidia = "580.65.06",
        )
        assertEquals(listOf("cuda-13", "cuda-12", "vulkan", "cpu"), DescriptorLlama.candidatas(perfil, linux))
    }

    @Test
    fun `NVIDIA con driver viejo no recibe CUDA 13`() {
        val perfil = PerfilHardware(
            gpus = listOf(Gpu("NVIDIA GeForce GTX 1660", VendorGpu.NVIDIA, false)), driverNvidia = "535.183.01",
        )
        assertEquals(listOf("cuda-12", "cpu"), DescriptorLlama.candidatas(perfil, linux))
    }

    @Test
    fun `runtime CUDA detectado en ldconfig`() {
        val ld = "libcudart.so.12 (libc6,x86-64) => x\nlibcublas.so.12 (libc6,x86-64) => y\nlibcudart.so.13 => z"
        assertEquals(setOf(12), DetectorHardware.parsearCudaRuntime(ld))
    }

    @Test
    fun `asset vulkan de Linux con el nombre real`() {
        val rel = llama.first()
        val a = DescriptorLlama.assets(rel, "vulkan", linux, PerfilHardware())!!
        assertEquals(listOf("llama-${rel.tag}-bin-ubuntu-vulkan-x64.tar.gz"), a.map { it.name })
        assertTrue(a.single().sha256!!.length == 64, "GitHub publica el sha256")
    }

    @Test
    fun `asset CPU de Linux no confunde con vulkan ni cuda`() {
        val rel = llama.first()
        val a = DescriptorLlama.assets(rel, "cpu", linux, PerfilHardware())!!
        assertEquals("llama-${rel.tag}-bin-ubuntu-x64.tar.gz", a.single().name)
    }

    @Test
    fun `CUDA en Linux sin runtime instalado agrega el cudart de la misma version`() {
        val rel = llama.first()
        val a = DescriptorLlama.assets(rel, "cuda-12", linux, PerfilHardware())!!
        assertEquals(2, a.size)
        assertTrue(a[0].name.matches(Regex("llama-${rel.tag}-bin-ubuntu-cuda-12\\.\\d+-x64\\.tar\\.gz")), a[0].name)
        assertEquals("cudart-" + a[0].name, a[1].name)
    }

    @Test
    fun `CUDA en Linux con runtime instalado no baja cudart`() {
        val rel = llama.first()
        val a = DescriptorLlama.assets(rel, "cuda-12", linux, PerfilHardware(cudaRuntime = setOf(12)))!!
        assertEquals(1, a.size)
    }

    @Test
    fun `CUDA en Windows siempre trae su cudart`() {
        val rel = llama.first()
        val a = DescriptorLlama.assets(rel, "cuda-12", windows, PerfilHardware())!!
        assertEquals(2, a.size)
        assertTrue(a[1].name.startsWith("cudart-llama"), a[1].name)
    }

    @Test
    fun `whisper toma sólo las releases de build con binarios`() {
        assertFalse(DescriptorWhisper.tagValido("v1.9.6"))
        val rel = whisper.first { DescriptorWhisper.tagValido(it.tag) }
        val a = DescriptorWhisper.assets(rel, "cpu", linux, PerfilHardware())!!
        assertEquals("whisper-bin-ubuntu-x64.tar.gz", a.single().name)
    }

    @Test
    fun `una variante inexistente no tiene assets`() {
        assertNull(DescriptorLlama.assets(llama.first(), "cuda-99", linux, PerfilHardware()))
    }

    @Test
    fun `orden de tags numérico`() {
        assertTrue(DescriptorLlama.compararTags("b12969", "b9999") > 0)
        assertTrue(DescriptorLlama.compararTags("b12963", "b12969") < 0)
    }
}

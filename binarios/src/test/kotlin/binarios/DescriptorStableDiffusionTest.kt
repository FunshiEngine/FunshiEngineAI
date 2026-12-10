package binarios

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DescriptorStableDiffusionTest {

    @Test
    fun `reconoce tags reales y ordena por numero de build`() {
        assertTrue(DescriptorStableDiffusion.tagValido("master-1218-1f84309"))
        assertFalse(DescriptorStableDiffusion.tagValido("v1.0.0"))
        assertTrue(DescriptorStableDiffusion.compararTags("master-1218-1f84309", "master-1217-e3a0da8") > 0)
    }

    @Test
    fun `elige variantes y assets reales en Linux y Windows`() {
        val release = ReleaseGithub(
            tag = "master-1218-1f84309",
            assets = listOf(
                AssetGithub("sd-master-1f84309-bin-Linux-Ubuntu-24.04-x86_64.zip"),
                AssetGithub("sd-master-1f84309-bin-Linux-Ubuntu-24.04-x86_64-vulkan.zip"),
                AssetGithub("sd-master-1f84309-bin-win-cuda12-x64.zip"),
                AssetGithub("cudart-sd-bin-win-cu12-x64.zip"),
                AssetGithub("sd-master-1f84309-bin-win-cpu-x64.zip"),
                AssetGithub("sd-master-1f84309-bin-Darwin-macOS-26.7.2-arm64.zip"),
            ),
        )

        val linuxVulkan = PerfilHardware(
            gpus = listOf(Gpu("Radeon Vega", VendorGpu.AMD, integrada = true)),
            vulkan = true,
        )
        val platLinux = Plataforma(So.LINUX, Arch.X64)
        assertEquals(listOf("vulkan", "cpu"), DescriptorStableDiffusion.candidatas(linuxVulkan, platLinux))
        val assetsLinux = DescriptorStableDiffusion.assets(release, "vulkan", platLinux, linuxVulkan)
        assertNotNull(assetsLinux)
        assertEquals("sd-master-1f84309-bin-Linux-Ubuntu-24.04-x86_64-vulkan.zip", assetsLinux!!.single().name)

        val winNvidia = PerfilHardware(
            gpus = listOf(Gpu("RTX 4060", VendorGpu.NVIDIA, integrada = false)),
            vulkan = true,
            driverNvidia = "560.70",
        )
        val platWin = Plataforma(So.WINDOWS, Arch.X64)
        assertEquals(listOf("cuda-12", "vulkan", "cpu"), DescriptorStableDiffusion.candidatas(winNvidia, platWin))
        val assetsWin = DescriptorStableDiffusion.assets(release, "cuda-12", platWin, winNvidia)
        assertNotNull(assetsWin)
        assertEquals(2, assetsWin!!.size)
        assertEquals("sd-master-1f84309-bin-win-cuda12-x64.zip", assetsWin[0].name)
        assertEquals("cudart-sd-bin-win-cu12-x64.zip", assetsWin[1].name)

        val platMac = Plataforma(So.MACOS, Arch.ARM64)
        val assetsMac = DescriptorStableDiffusion.assets(release, "nativa", platMac, PerfilHardware())
        assertNotNull(assetsMac)
        assertEquals("sd-master-1f84309-bin-Darwin-macOS-26.7.2-arm64.zip", assetsMac!!.single().name)
    }
}

package binarios

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** sherpa-onnx (P5): tags y assets con los nombres reales de la release v1.13.8. */
class DescriptorSherpaTest {

    private val tag = "v1.13.8"
    private val nombres = listOf(
        "linux-x64-shared", "linux-x64-shared-lib", "linux-x64-shared-no-tts",
        "linux-aarch64-shared-cpu", "linux-aarch64-shared-gpu-onnxruntime-1.18.0",
        "win-x64-shared-MD-Release", "win-x64-shared-MD-Release-lib", "win-x64-shared-MD-Debug",
        "win-x64-shared-MT-Release", "win-arm64-shared-MD-Release",
        "osx-arm64-shared", "osx-arm64-shared-no-tts", "osx-x64-shared", "osx-universal2-shared",
    ).map { AssetGithub("sherpa-onnx-$tag-$it.tar.bz2", size = 1) }
    private val rel = ReleaseGithub(tag, assets = nombres + AssetGithub("sherpa-onnx-$tag.tar.bz2"))

    private fun asset(so: So, arch: Arch) = DescriptorSherpa.assets(rel, "cpu", Plataforma(so, arch), PerfilHardware())?.single()?.name

    @Test
    fun `solo las releases 1_x tienen binarios que hablan espanol`() {
        assertTrue(DescriptorSherpa.tagValido("v1.13.8"))
        // La 2.x quitó espeak-ng: sin léxico en español, Kokoro y Piper no lo hablan.
        assertFalse(DescriptorSherpa.tagValido("v2.0.3"))
        assertFalse(DescriptorSherpa.tagValido("tts-models"))
        assertFalse(DescriptorSherpa.tagValido("asr-models"))
        assertFalse(DescriptorSherpa.tagValido("react-fa"))
    }

    @Test
    fun `elige el paquete shared con TTS de cada plataforma`() {
        assertEquals("sherpa-onnx-v1.13.8-linux-x64-shared.tar.bz2", asset(So.LINUX, Arch.X64))
        assertEquals("sherpa-onnx-v1.13.8-linux-aarch64-shared-cpu.tar.bz2", asset(So.LINUX, Arch.ARM64))
        assertEquals("sherpa-onnx-v1.13.8-win-x64-shared-MD-Release.tar.bz2", asset(So.WINDOWS, Arch.X64))
        assertEquals("sherpa-onnx-v1.13.8-win-arm64-shared-MD-Release.tar.bz2", asset(So.WINDOWS, Arch.ARM64))
        assertEquals("sherpa-onnx-v1.13.8-osx-arm64-shared.tar.bz2", asset(So.MACOS, Arch.ARM64))
        assertEquals("sherpa-onnx-v1.13.8-osx-x64-shared.tar.bz2", asset(So.MACOS, Arch.X64))
    }

    @Test
    fun `sin plataforma conocida no hay variante`() {
        assertTrue(DescriptorSherpa.candidatas(PerfilHardware(), Plataforma(So.OTRO, Arch.X64)).isEmpty())
        assertNull(DescriptorSherpa.assets(rel, "cuda-12", Plataforma(So.LINUX, Arch.X64), PerfilHardware()))
    }

    @Test
    fun `las versiones se ordenan por numero`() {
        assertTrue(DescriptorSherpa.compararTags("v1.13.10", "v1.13.8") > 0)
        assertTrue(DescriptorSherpa.compararTags("v1.12.0", "v1.13.0") < 0)
    }
}

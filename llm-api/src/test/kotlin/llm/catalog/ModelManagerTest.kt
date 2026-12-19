package llm.catalog

import java.nio.file.Files
import java.nio.file.Path
import llm.config.LlmConfig
import llm.config.ModelPreset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class ModelManagerTest {

    @Test
    fun `uninstallModel borra gguf, part y mmproj exclusivo y reasigna activo`(@TempDir home: Path) {
        val p1 = ModelPreset(
            id = "m1",
            label = "Modelo 1",
            repo = "org/m1",
            file = "m1.gguf",
            mmproj = "mmproj-Q8_0.gguf",
        )
        val p2 = ModelPreset(
            id = "m2",
            label = "Modelo 2",
            repo = "org/m2",
            file = "m2.gguf",
        )
        var cfg = LlmConfig(
            hfRepo = p1.repo,
            hfFile = p1.file,
            hfMmproj = p1.mmproj,
            modelCatalog = listOf(p1, p2),
        )
        val mgr = ModelManager({ cfg }, home) { cfg = it }
        Files.createDirectories(mgr.modelsDir())
        val f1 = mgr.modelsDir().resolve(p1.file)
        val f1Part = mgr.modelsDir().resolve(p1.file + ".part")
        val f2 = mgr.modelsDir().resolve(p2.file)
        val mm1 = ModelManager.mmprojPath(mgr.modelsDir(), p1.repo, p1.mmproj)
        Files.createDirectories(mm1.parent)
        Files.write(f1, ByteArray(100))
        Files.write(f1Part, ByteArray(25))
        Files.write(mm1, ByteArray(50))
        Files.write(f2, ByteArray(80))

        val res = mgr.uninstallModel("m1", removeFromCatalog = false)

        assertTrue(res.removed)
        assertTrue(res.wasActive)
        assertEquals(175L, res.freedBytes)
        assertFalse(Files.exists(f1))
        assertFalse(Files.exists(f1Part))
        assertFalse(Files.exists(mm1))
        assertTrue(Files.exists(f2))
        // Conservado en catálogo, pero activo reasignado al otro modelo descargado.
        assertEquals(2, cfg.modelCatalog.size)
        assertEquals(p2.repo, cfg.hfRepo)
        assertEquals(p2.file, cfg.hfFile)
    }

    @Test
    fun `uninstallModel conserva mmproj compartido y limpia activo si no quedan modelos`(@TempDir home: Path) {
        val p1 = ModelPreset(id = "a", label = "A", repo = "org/shared", file = "a.gguf", mmproj = "mmproj-F16.gguf")
        val p2 = ModelPreset(id = "b", label = "B", repo = "org/shared", file = "b.gguf", mmproj = "mmproj-F16.gguf")
        var cfg = LlmConfig(
            hfRepo = p1.repo,
            hfFile = p1.file,
            hfMmproj = p1.mmproj,
            modelCatalog = listOf(p1, p2),
        )
        val mgr = ModelManager({ cfg }, home) { cfg = it }
        Files.createDirectories(mgr.modelsDir())
        val fa = mgr.modelsDir().resolve("a.gguf")
        val mm = ModelManager.mmprojPath(mgr.modelsDir(), p1.repo, p1.mmproj)
        Files.createDirectories(mm.parent)
        Files.write(fa, ByteArray(64))
        Files.write(mm, ByteArray(32))

        val res = mgr.uninstallModel("a", removeFromCatalog = true)

        assertTrue(res.removed)
        assertEquals(64L, res.freedBytes)
        assertFalse(Files.exists(fa))
        assertTrue(Files.exists(mm), "mmproj compartido con p2 no se borra")
        assertEquals("", cfg.hfRepo)
        assertEquals("", cfg.hfFile)
        assertEquals(1, cfg.modelCatalog.size)
    }
}

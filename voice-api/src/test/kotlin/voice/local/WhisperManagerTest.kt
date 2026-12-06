package voice.local

import binarios.Instalada
import binarios.Registro
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import voice.config.SttConfig
import voice.config.VoiceConfig

/**
 * whisper-cli: ruta propia → binario oficial instalado en `<app-home>/bin/whisper`
 * → PATH. Ya no se clona ni se compila nada.
 */
class WhisperManagerTest {

    private fun manager(home: Path, cfg: VoiceConfig = VoiceConfig()) = WhisperManager({ cfg }, home)

    /** Simula una instalación oficial (lo que deja el gestor tras descargar). */
    private fun instalarOficial(home: Path): Path {
        val base = home.resolve("bin/whisper")
        val exe = Files.createDirectories(base.resolve("b5907-cpu/build/bin")).resolve("whisper-cli")
        Files.writeString(exe, "#!/bin/sh")
        Files.writeString(exe.resolveSibling("libwhisper.so"), "")
        Registro.escribir(
            base,
            Registro(activa = Instalada("b5907", "cpu", dir = "b5907-cpu", ejecutable = "b5907-cpu/build/bin/whisper-cli")),
        )
        return exe
    }

    @Test
    fun `una ruta propia que no existe no devuelve nada`(@TempDir home: Path) {
        val cfg = VoiceConfig(stt = SttConfig(whisperCliPath = home.resolve("no-existe").toString()))
        assertEquals(null, manager(home, cfg).findBinary())
    }

    @Test
    fun `una ruta propia válida manda sobre el oficial`(@TempDir home: Path) {
        instalarOficial(home)
        val propio = Files.writeString(home.resolve("mi-whisper"), "x")
        val m = manager(home, VoiceConfig(stt = SttConfig(whisperCliPath = propio.toString())))
        assertEquals(propio.toString(), m.findBinary())
        assertFalse(m.esOficial())
    }

    @Test
    fun `sin ruta propia se usa el oficial instalado, con sus librerías en el entorno`(@TempDir home: Path) {
        val exe = instalarOficial(home)
        val m = manager(home)
        val listo = m.listo()!!
        assertEquals(exe.toAbsolutePath().normalize(), listo.ejecutable.toAbsolutePath().normalize())
        assertTrue(m.esOficial())
        val libs = listo.entorno.values.single()
        assertTrue(libs.startsWith(exe.parent.toAbsolutePath().toString()), libs)
    }

    @Test
    fun `el registro guarda la ruta relativa al app-home`(@TempDir home: Path) {
        instalarOficial(home)
        val texto = Files.readString(home.resolve("bin/whisper/installed.json"))
        assertFalse(texto.contains(home.toString()))
    }
}

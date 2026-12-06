package binarios

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Sólo los fallos propios del binario culpan a la versión. */
class FallosTest {

    @Test
    fun `librerías faltantes culpan al binario`() {
        val log = "llama-server: error while loading shared libraries: libllama-server-impl.so: cannot open shared object file"
        assertEquals(CausaFallo.BINARIO, clasificarFallo(127, log))
    }

    @Test
    fun `instrucción ilegal y segfault sin otra explicación culpan al binario`() {
        assertEquals(CausaFallo.BINARIO, clasificarFallo(132, "main: build = 12969"))
        assertEquals(CausaFallo.BINARIO, clasificarFallo(139, ""))
    }

    @Test
    fun `no poder ejecutarlo culpa al binario`() {
        assertEquals(CausaFallo.BINARIO, clasificarFallo(null, "Permission denied"))
    }

    @Test
    fun `GLIBC demasiado viejo culpa a la versión (una más vieja puede servir)`() {
        val log = "/lib/x86_64-linux-gnu/libc.so.6: version `GLIBC_2.38' not found (required by ./llama-server)"
        assertEquals(CausaFallo.BINARIO, clasificarFallo(1, log))
    }

    @Test
    fun `Vulkan sin dispositivo es problema de la variante, aunque aborte`() {
        assertEquals(CausaFallo.VARIANTE_GPU, clasificarFallo(134, "ggml_vulkan: No devices found."))
        assertEquals(CausaFallo.VARIANTE_GPU, clasificarFallo(1, "CUDA driver version is insufficient for CUDA runtime version"))
    }

    @Test
    fun `un modelo roto no culpa al binario aunque haya segfault`() {
        assertEquals(CausaFallo.MODELO, clasificarFallo(139, "gguf_init_from_file_impl: invalid magic characters"))
        assertEquals(CausaFallo.MODELO, clasificarFallo(1, "llama_model_load: error loading model: unknown model architecture: 'qwen9'"))
    }

    @Test
    fun `memoria, puerto y opciones no son de la versión`() {
        assertEquals(CausaFallo.RECURSOS, clasificarFallo(137, ""))
        assertEquals(CausaFallo.RECURSOS, clasificarFallo(1, "ggml_backend_cpu_buffer_type_alloc_buffer: failed to allocate buffer"))
        assertEquals(CausaFallo.PUERTO, clasificarFallo(1, "couldn't bind HTTP server socket, hostname: 127.0.0.1, port: 8080"))
        assertEquals(CausaFallo.CONFIG, clasificarFallo(1, "error: invalid argument: --jinjaa"))
    }

    @Test
    fun `salida rara sin señales queda desconocida`() {
        assertEquals(CausaFallo.DESCONOCIDO, clasificarFallo(1, "algo raro pasó"))
    }
}

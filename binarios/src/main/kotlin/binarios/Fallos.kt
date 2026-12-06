package binarios

/**
 * Por qué falló un binario al arrancar. Sólo [BINARIO] es culpa de la versión
 * (y la marca como rota); [VARIANTE_GPU] descarta la variante en este equipo;
 * el resto no toca las versiones.
 */
enum class CausaFallo(val descripcion: String, val culpaDeLaVersion: Boolean) {
    BINARIO("el binario no arranca (librerías, instrucción ilegal o caída al iniciar)", true),
    VARIANTE_GPU("la variante de GPU no pudo inicializarse en este equipo", false),
    MODELO("el modelo no se pudo cargar", false),
    RECURSOS("no hay memoria suficiente", false),
    PUERTO("el puerto está ocupado", false),
    CONFIG("una opción de la configuración no es válida", false),
    DESCONOCIDO("causa desconocida", false),
}

/**
 * Clasifica un fallo de arranque a partir del código de salida y de la cola
 * del log. Función pura: el orden importa (una GPU que no inicia suele
 * terminar en abort, y un modelo corrupto puede terminar en segfault: esas
 * señales sólo culpan al binario si no hay otra explicación en el log).
 *
 * @param codigo código de salida del proceso; null si ni siquiera se pudo ejecutar.
 */
fun clasificarFallo(codigo: Int?, log: String): CausaFallo {
    val l = log.lowercase()
    fun hay(vararg senales: String) = senales.any { it in l }

    if (codigo == null) return CausaFallo.BINARIO
    if (hay(
            "ggml_vulkan: no devices", "vkcreateinstance", "failed to initialize vulkan",
            "error_incompatible_driver", "vk_error", "no cuda-capable device",
            "cuda driver version is insufficient", "ggml_cuda_init: failed", "cuda error",
            "failed to initialize cuda", "hip error", "rocblas", "hiperrornodevice",
        )
    ) return CausaFallo.VARIANTE_GPU
    if (hay(
            "failed to load model", "error loading model", "invalid magic", "unknown model architecture",
            "gguf_init_from_file", "failed to open gguf", "model file not found",
        )
    ) return CausaFallo.MODELO
    if (codigo == 137 || hay("failed to allocate", "out of memory", "cannot allocate memory", "bad_alloc")) {
        return CausaFallo.RECURSOS
    }
    if (hay("couldn't bind", "address already in use", "failed to bind")) return CausaFallo.PUERTO
    if (hay("error: invalid argument", "unknown argument", "error: unrecognized", "invalid option")) {
        return CausaFallo.CONFIG
    }
    if (hay(
            "error while loading shared libraries", "symbol lookup error", "undefined symbol",
            "cannot execute binary file", "exec format error", "illegal instruction", "not found (required by",
        )
    ) return CausaFallo.BINARIO
    // 132 = SIGILL, 134 = SIGABRT, 135 = SIGBUS, 139 = SIGSEGV (128 + señal).
    // En Windows: 0xC000001D (instrucción ilegal), 0xC0000005 (acceso), 0xC0000135 (falta una DLL).
    if (codigo in setOf(132, 134, 135, 139, -1073741795, -1073741819, -1073741515)) return CausaFallo.BINARIO
    return CausaFallo.DESCONOCIDO
}

package rag.assets

import java.nio.file.Path
import kotlin.system.exitProcess

/**
 * Lanza el worker igual que `FunshiEngineAI --asset-worker` (ver `app/Main.kt`),
 * pero desde el classpath de los tests: el backend no depende del frontend.
 */
object AssetWorkerProceso {
    @JvmStatic
    fun main(args: Array<String>) {
        exitProcess(AssetWorkerMain.run(args))
    }

    /**
     * `java -cp <classpath> rag.assets.AssetWorkerProceso --asset-worker` con `app.home` propio.
     *
     * La JVM arranca como en Windows aunque corra en Linux: stdout con una
     * codificación que no es UTF-8 y fin de línea `\r\n`. Así las pruebas
     * comprueban en cualquier sistema que el worker igual responde en UTF-8 y
     * con `\n`.
     */
    fun commandLine(appHome: Path): List<String> {
        val exe = if (System.getProperty("os.name").orEmpty().lowercase().contains("win")) "java.exe" else "java"
        val java = Path.of(System.getProperty("java.home"), "bin", exe).toString()
        return listOf(
            java,
            "-Dapp.home=$appHome",
            "-Djava.awt.headless=true",
            "-Dstdout.encoding=ISO-8859-1",
            "-Dline.separator=\r\n",
            "-cp", System.getProperty("java.class.path"),
            AssetWorkerProceso::class.java.name,
            "--asset-worker",
        )
    }
}

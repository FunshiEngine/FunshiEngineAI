package llm.provider

import java.nio.file.Files
import java.nio.file.Path

/**
 * Referencias en valores de configuración, como en la CLI:
 * - `{env:VAR}` → el valor de la variable de entorno `VAR` ("" si no existe);
 * - `{file:ruta}` → el contenido del archivo, sin espacios a los lados. Admite
 *   `~/` y rutas relativas a [baseDir] (la carpeta de la config).
 *
 * Así la clave no queda escrita en ningún archivo de la app.
 */
object ConfigRefs {
    private val REF = Regex("""\{(env|file):([^}]+)}""")

    fun isReference(value: String): Boolean = REF.containsMatchIn(value)

    fun resolve(value: String, baseDir: Path, env: (String) -> String? = System::getenv): String =
        REF.replace(value) { m ->
            val arg = m.groupValues[2].trim()
            when (m.groupValues[1]) {
                "env" -> env(arg).orEmpty()
                else -> readFile(arg, baseDir)
            }
        }.trim()

    private fun readFile(arg: String, baseDir: Path): String {
        val path = when {
            arg.startsWith("~/") -> Path.of(System.getProperty("user.home"), arg.removePrefix("~/"))
            else -> Path.of(arg).let { if (it.isAbsolute) it else baseDir.resolve(it) }
        }
        return runCatching { Files.readString(path).trim() }.getOrDefault("")
    }
}
